package app.pakka.audio

import app.pakka.core.audio.AudioFrame
import app.pakka.core.audio.BeepDetector
import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.dsp.ToneOnsetDetector
import app.pakka.dock.BeepSource
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The AC's beeps through the microphone (FR-VER-1). [arm] opens a [purpose] window on the shared mic before the
 * transmit and waits [LEAD_MS], so the detector's noise floor is set before the beep can come; [beeps] waits until
 * the frames have covered the window (plus the detector's pulse gap), closes the mic and returns the beeps whose
 * onset falls in it. Frame times are CLOCK_MONOTONIC (`AudioRecord.getTimestamp`), so the IR port's transmit
 * times must be on the same clock (`System.nanoTime`).
 */
class MicBeepSource(
    private val hub: AudioHub,
    private val scope: CoroutineScope,
    private val detector: () -> BeepDetector = { ToneOnsetDetector() },
    private val maxMs: Long = 6_000,
    private val purpose: MicPurpose = MicPurpose.VERIFY,
    private val capture: AudioCapture? = null,
) : BeepSource {
    /** The window's samples, kept only for the eval build's test set (A18 Step 3). Written by the window's one collector. */
    private class Pcm {
        var startNs = Long.MIN_VALUE
        var rate = 0
        var size = 0
        val chunks = ArrayList<ShortArray>()

        fun add(f: AudioFrame) {
            if (startNs == Long.MIN_VALUE) {
                startNs = f.t0Ns
                rate = f.sampleRate
            }
            chunks += f.samples.copyOf()
            size += f.samples.size
        }

        fun all(): ShortArray {
            val out = ShortArray(size)
            var at = 0
            for (c in chunks) {
                c.copyInto(out, at)
                at += c.size
            }
            return out
        }
    }

    private class Session(val events: MutableList<BeepEvent>, val heardUpToNs: MutableStateFlow<Long>, val job: Job, val pcm: Pcm?)

    @Volatile
    private var session: Session? = null

    override suspend fun arm() {
        session?.job?.cancel()
        val events = Collections.synchronizedList(ArrayList<BeepEvent>())
        val upTo = MutableStateFlow(Long.MIN_VALUE)
        val open = CompletableDeferred<Unit>()
        val pcm = if (capture?.on() == true) Pcm() else null
        val job = scope.launch {
            try {
                hub.window(maxMs, purpose) { frames ->
                    val d = detector()
                    open.complete(Unit)
                    try {
                        frames.collect { f ->
                            pcm?.add(f)
                            events += d.feed(f)
                            upTo.value = f.t0Ns + f.samples.size * 1_000_000_000L / f.sampleRate
                        }
                    } finally {
                        // beeps() ends the window by cancelling it, so the flush must run on cancel too, or a beep the detector still holds is lost.
                        events += d.flush()
                    }
                }
            } catch (e: Exception) {
                open.completeExceptionally(e)
                throw e
            }
        }
        session = Session(events, upTo, job, pcm)
        try {
            open.await()
        } catch (e: Exception) {
            // The mic could not open: the send goes ahead and verification hears nothing (FAILED, then one retry).
            session = null
            return
        }
        delay(LEAD_MS)
    }

    override suspend fun beeps(afterNs: Long, windowMs: Long): List<BeepEvent> {
        val s = session ?: return emptyList()
        session = null
        val endNs = afterNs + windowMs * 1_000_000L
        withTimeoutOrNull(windowMs + TAIL_MS + 1_000) { s.heardUpToNs.first { it >= endNs + TAIL_MS * 1_000_000L } }
        s.job.cancelAndJoin()   // the mic is closed when this returns
        val heard = synchronized(s.events) { s.events.filter { it.onsetNs in afterNs..endNs } }
        val p = s.pcm
        if (p != null && p.size > 0) {
            try {
                capture?.save(AudioClip(p.startNs, p.rate, p.all(), afterNs, windowMs, heard))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // the test set is best effort: a failed write never changes the check
            }
        }
        return heard
    }

    companion object {
        /** The detector seeds its noise floor from the first 0.5 s. */
        const val LEAD_MS = 600L

        /** The detector gives a beep out once a 300 ms pulse gap has passed. */
        private const val TAIL_MS = 400L
    }
}

/** A18 Step 3: the eval build's consented test-set capture of verify windows (the sound around each beep check). */
interface AudioCapture {
    /** True only while capture is switched on with the AC owner's OK. */
    fun on(): Boolean

    suspend fun save(clip: AudioClip)
}

/** One verify window's sound: 16-bit mono [pcm] from [startNs] (the mic's clock), the send's end, the window and the beeps heard. */
class AudioClip(val startNs: Long, val sampleRate: Int, val pcm: ShortArray, val afterNs: Long, val windowMs: Long, val beeps: List<BeepEvent>)

