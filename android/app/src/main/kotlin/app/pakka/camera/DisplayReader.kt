package app.pakka.camera

import app.pakka.core.model.DisplayRead
import app.pakka.core.vision.digits.Grey
import app.pakka.core.vision.digits.GreyPlane
import app.pakka.core.vision.digits.Pt
import app.pakka.core.vision.digits.Relocator
import app.pakka.core.vision.digits.SegmentReader
import app.pakka.dock.DisplaySource
import app.pakka.dock.FrameUse
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * C2: the display check as the family sees it. [On] carries the number the AC showed when the box was set up (not a
 * claim about the AC now). [NeedsSetting]: the box can't be used (the camera's picture size changed, or the phone moved
 * and the display hasn't been found again), so every read gives no evidence until it is set up again.
 */
sealed interface DisplayCheck {
    data object Off : DisplayCheck
    data class On(val shown: Int) : DisplayCheck
    data object NeedsSetting : DisplayCheck
}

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
    private val capture: DisplayCapture? = null,
) : DisplaySource {
    private class Frame(val ts: Long, val read: DisplayRead?, val patch: GreyPatch?)

    private val lock = Any()        // frames and the camera running
    private val stateLock = Any()   // the crop and the moved flag: looking for a moved display can take a while
    private val frames = ArrayDeque<Frame>()
    private val arrivals = MutableStateFlow(0L)

    @Volatile private var feed: FrameFeed? = null
    @Volatile private var cal: CropCalibration? = store.load()
    @Volatile private var reader: SegmentReader? = cal?.reader()
    @Volatile private var note: String? = null
    @Volatile private var running = false
    @Volatile private var sizeWrong = false
    @Volatile private var moved = false   // written under [stateLock]; read without it by [displayCheck]
    private var lastTryNs = Long.MIN_VALUE
    private var idleJob: Job? = null
    private var seen = 0    // frames read since the last finish(), under [lock]
    private var saved = 0   // of them kept for the test set, under [lock]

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
            sizeWrong = false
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
            moved = false
            sizeWrong = false
            note = null
        }
        stopNow()
    }

    /** A crop is saved (wizard step 12's list). */
    fun isSetUp(): Boolean = synchronized(stateLock) { cal != null }

    /**
     * C2: Off, On (what the display showed at setup), or Needs setting again; for the setup and Settings screens. Read
     * on the main thread, so it takes no lock: the camera thread holds [stateLock] while it looks for a moved display.
     * A status line a frame behind is fine.
     */
    fun displayCheck(): DisplayCheck {
        val c = cal ?: return DisplayCheck.Off
        return if (sizeWrong || moved) DisplayCheck.NeedsSetting else DisplayCheck.On(c.shown)
    }

    /** The developer's view, with the reader's last note. */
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
                if (d is FrameRule.Decision.Done) {
                    keep(notBeforeNs, d.read)
                    return d.read
                }
                val waitMs = ((deadline - clock()) / 1_000_000L).coerceIn(1L, 200L)
                withTimeoutOrNull(waitMs) { arrivals.first { it > seen } }
            }
        } finally {
            scheduleStop()
        }
    }

    override fun finish(): FrameUse {
        idleJob?.cancel()
        val use = synchronized(lock) { FrameUse(seen, saved).also { seen = 0; saved = 0 } }
        stopNow()
        return use
    }

    private fun onFrame(ts: Long, grey: Grey, gravity: FloatArray?) {
        val keep = capture?.on() == true
        val (read, patch) = synchronized(stateLock) {
            val r = look(ts, grey, gravity)
            r to if (keep) cal?.let { GreyPatch.around(grey, it) } else null
        }
        synchronized(lock) {
            frames.addLast(Frame(ts, read, patch))
            while (frames.size > MAX_FRAMES) frames.removeFirst()
            seen++
        }
        arrivals.value = arrivals.value + 1
    }

    /** A18 Step 3 (eval build, with consent): up to [MAX_SHOT_FRAMES] of the read's frames, spread over its window. */
    private suspend fun keep(notBeforeNs: Long, decision: DisplayRead?) {
        val cap = capture ?: return
        val c = cal ?: return
        val window = synchronized(lock) { frames.filter { it.ts >= notBeforeNs && it.patch != null } }
        if (window.isEmpty()) return
        val n = window.size
        val pick = (0 until minOf(n, MAX_SHOT_FRAMES)).map { i ->
            if (n <= MAX_SHOT_FRAMES) i else Math.round(i * (n - 1) / (MAX_SHOT_FRAMES - 1).toDouble()).toInt()
        }.distinct().map { window[it] }
        val shot = DisplayShot(notBeforeNs, decision, pick.map { ShotFrame(it.ts, it.read, requireNotNull(it.patch)) }, c)
        val kept = try {
            cap.save(shot)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("test set: display not saved: ${e.javaClass.simpleName}")
            0
        }
        synchronized(lock) { saved += kept }
    }

    /** One frame: null when it can't count (wrong size, or moved and not found yet). Called under [stateLock]. */
    private fun look(ts: Long, grey: Grey, gravity: FloatArray?): DisplayRead? {
        val c = cal ?: return null
        var r = reader ?: return null
        sizeWrong = grey.w != c.frameW || grey.h != c.frameH
        if (sizeWrong) {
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
        const val MAX_SHOT_FRAMES = 6
        const val RELOCATE_EVERY_NS = 1_000_000_000L
    }
}

/** A18 Step 3: the eval build's consented test-set capture of display reads (spec A0). Release and debug have none. */
interface DisplayCapture {
    /** True only while capture is switched on with the AC owner's OK. */
    fun on(): Boolean

    /** Saves one read's frames; returns how many were saved. */
    suspend fun save(shot: DisplayShot): Int
}

/** One display read for the test set: the decision and some of the frames it came from. */
class DisplayShot(val notBeforeNs: Long, val decision: DisplayRead?, val frames: List<ShotFrame>, val cal: CropCalibration)

class ShotFrame(val ts: Long, val read: DisplayRead?, val patch: GreyPatch)

/** The grey pixels around the display box in one frame, copied out of the camera's buffer (row-major, [w] × [h]). */
class GreyPatch(val x0: Int, val y0: Int, val w: Int, val h: Int, val pixels: ByteArray) {
    fun pixel(x: Int, y: Int): Int = pixels[y * w + x].toInt() and 0xFF

    companion object {
        /** The box with a quarter of its size around it, inside the frame; null for a frame of another size. */
        fun around(grey: Grey, c: CropCalibration): GreyPatch? {
            if (grey.w != c.frameW || grey.h != c.frameH) return null
            val minX = c.quad.minOf { it.x }
            val maxX = c.quad.maxOf { it.x }
            val minY = c.quad.minOf { it.y }
            val maxY = c.quad.maxOf { it.y }
            val m = 0.25f * maxOf(maxX - minX, maxY - minY)
            val x0 = floor(minX - m).toInt().coerceIn(0, grey.w - 2)
            val y0 = floor(minY - m).toInt().coerceIn(0, grey.h - 2)
            val x1 = ceil(maxX + m).toInt().coerceIn(x0, grey.w - 2)
            val y1 = ceil(maxY + m).toInt().coerceIn(y0, grey.h - 2)
            val w = x1 - x0 + 1
            val h = y1 - y0 + 1
            val px = ByteArray(w * h)
            if (grey is GreyPlane) {
                for (y in 0 until h) System.arraycopy(grey.data, (y0 + y) * grey.rowStride + x0, px, y * w, w)
            } else {
                for (y in 0 until h) for (x in 0 until w) px[y * w + x] = grey.at((x0 + x).toFloat(), (y0 + y).toFloat()).toInt().toByte()
            }
            return GreyPatch(x0, y0, w, h, px)
        }
    }
}

/** NFR-7: above 0.85 thermal headroom, no camera burst. The display gives no evidence, so the beep decides. */
class HotGatedDisplay(private val inner: DisplaySource, private val hot: () -> Boolean) : DisplaySource {
    override fun prepare() {
        if (!hot()) inner.prepare()
    }

    override suspend fun read(notBeforeNs: Long): DisplayRead? = if (hot()) null else inner.read(notBeforeNs)

    override fun finish(): FrameUse = inner.finish()
}
