package app.pakka.camera

import app.pakka.core.model.DisplayRead
import app.pakka.core.vision.digits.Grey
import app.pakka.core.vision.digits.Pt
import app.pakka.core.vision.digits.Relocator
import app.pakka.core.vision.digits.SegmentReader
import app.pakka.dock.DisplaySource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

/** Camera frames for the reader (A11 Step 1): [DisplayCamera] on the phone, a fake in tests. */
interface FrameFeed {
    /**
     * Starts frames to [sink], on a background thread: the sensor time in `System.nanoTime`'s base, the grey plane
     * (valid only during the call; never kept) and the latest gravity vector (null if unknown).
     */
    fun start(sink: (Long, Grey, FloatArray?) -> Unit)

    fun stop()
}

/**
 * The display channel for the runner (A11): reads every camera frame as it arrives and keeps only the result and its
 * time, never pixels. [read] answers from the frames taken from `notBeforeNs` on, by [FrameRule], within [windowMs].
 * The camera starts at [prepare] (the tap, so it has settled when the IR goes out) and stops [idleStopMs] after the
 * last use. If gravity says the phone moved (more than 1°), each frame first looks for the display again
 * ([Relocator], at most once per second); found, the new place is saved; not found, the frames give no evidence, so
 * the beep decides and nothing can be VERIFIED. No crop set up, no camera attached, or a different frame size: null.
 */
class DisplayReader(
    private val store: CropStore,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val idleStopMs: Long = 15_000,
    private val windowMs: Long = 2_500,
    private val log: (String) -> Unit = {},
) : DisplaySource {
    private class Frame(val ts: Long, val read: DisplayRead?)

    private val lock = Any()        // frames and the camera running
    private val stateLock = Any()   // the crop and the moved flag: looking for a moved display can take a while
    private val frames = ArrayDeque<Frame>()
    private val arrivals = MutableStateFlow(0L)

    @Volatile private var feed: FrameFeed? = null
    @Volatile private var cal: CropCalibration? = store.load()
    @Volatile private var reader: SegmentReader? = cal?.reader()
    @Volatile private var note: String? = null
    @Volatile private var running = false
    private var moved = false
    private var lastTryNs = Long.MIN_VALUE
    private var idleJob: Job? = null

    val calibration: CropCalibration? get() = cal

    fun attach(f: FrameFeed) {
        feed = f
    }

    fun detach(f: FrameFeed) {
        if (feed !== f) return
        stopNow()
        feed = null
    }

    /** Setup saved a new crop. */
    fun calibrated(c: CropCalibration) {
        store.save(c)
        synchronized(stateLock) {
            cal = c
            reader = c.reader()
            moved = false
            note = null
        }
        synchronized(lock) { frames.clear() }
    }

    /** The camera is off for the display: no crop, no frames. */
    fun forget() {
        store.clear()
        synchronized(stateLock) {
            cal = null
            reader = null
            note = null
        }
        stopNow()
    }

    fun status(): String {
        val c = cal ?: return "not set up (no camera use)"
        return "set up (showed ${c.shown})" + (note?.let { " · $it" } ?: "") + if (running) " · camera on" else ""
    }

    override fun prepare() {
        if (reader == null) return
        val f = feed ?: return
        synchronized(lock) {
            if (!running) {
                running = true
                f.start(::onFrame)
            }
        }
        scheduleStop()
    }

    override suspend fun read(notBeforeNs: Long): DisplayRead? {
        if (reader == null || feed == null) return null
        prepare()
        val deadline = notBeforeNs + windowMs * 1_000_000L
        try {
            while (true) {
                val seen = arrivals.value
                val reads = synchronized(lock) { frames.filter { it.ts >= notBeforeNs }.mapNotNull { it.read } }
                val d = FrameRule.decide(reads, final = clock() >= deadline)
                if (d is FrameRule.Decision.Done) return d.read
                val waitMs = ((deadline - clock()) / 1_000_000L).coerceIn(1L, 200L)
                withTimeoutOrNull(waitMs) { arrivals.first { it > seen } }
            }
        } finally {
            scheduleStop()
        }
    }

    private fun onFrame(ts: Long, grey: Grey, gravity: FloatArray?) {
        val read = synchronized(stateLock) { look(ts, grey, gravity) }
        synchronized(lock) {
            frames.addLast(Frame(ts, read))
            while (frames.size > MAX_FRAMES) frames.removeFirst()
        }
        arrivals.value = arrivals.value + 1
    }

    /** One frame: null when it can't count (wrong size, or moved and not found yet). Called under [stateLock]. */
    private fun look(ts: Long, grey: Grey, gravity: FloatArray?): DisplayRead? {
        val c = cal ?: return null
        var r = reader ?: return null
        if (grey.w != c.frameW || grey.h != c.frameH) {
            note = "frame size changed (${grey.w}×${grey.h}, set up at ${c.frameW}×${c.frameH}): set up the crop again"
            return null
        }
        if (!moved && GravityGuard.moved(c.gravity?.toFloatArray(), gravity)) {
            moved = true
            note = "moved: looking for the display"
            log("display: the phone moved; looking for the display")
        }
        if (moved) {
            if (lastTryNs != Long.MIN_VALUE && ts - lastTryNs < RELOCATE_EVERY_NS) return null
            lastTryNs = ts
            val radius = (c.frameW * 0.04f * c.zoom).toInt().coerceIn(60, 240)
            val s = Relocator.find(r, grey, radius) ?: return null
            val nc = c.copy(quad = c.quad.map { Pt(it.x + s.dx, it.y + s.dy) }, gravity = gravity?.toList() ?: c.gravity)
            store.save(nc)
            cal = nc
            r = nc.reader()
            reader = r
            moved = false
            note = String.format(Locale.ROOT, "moved and found again (%+.0f, %+.0f px)", s.dx, s.dy)
            log("display: $note")
        }
        return r.read(grey)
    }

    private fun scheduleStop() {
        idleJob?.cancel()
        idleJob = scope.launch {
            delay(idleStopMs)
            stopNow()
        }
    }

    private fun stopNow() {
        synchronized(lock) {
            if (running) {
                running = false
                feed?.stop()
            }
            frames.clear()
        }
    }

    private companion object {
        const val MAX_FRAMES = 64
        const val RELOCATE_EVERY_NS = 1_000_000_000L
    }
}

/** NFR-7: above 0.85 thermal headroom, no camera burst. The display gives no evidence, so the beep decides. */
class HotGatedDisplay(private val inner: DisplaySource, private val hot: () -> Boolean) : DisplaySource {
    override fun prepare() {
        if (!hot()) inner.prepare()
    }

    override suspend fun read(notBeforeNs: Long): DisplayRead? = if (hot()) null else inner.read(notBeforeNs)
}
