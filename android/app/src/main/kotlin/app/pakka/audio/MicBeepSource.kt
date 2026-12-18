package app.pakka.audio

import app.pakka.core.audio.BeepDetector
import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.dsp.ToneOnsetDetector
import app.pakka.dock.BeepSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections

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
) : BeepSource {
    private class Session(val events: MutableList<BeepEvent>, val heardUpToNs: MutableStateFlow<Long>, val job: Job)

    @Volatile
    private var session: Session? = null

    override suspend fun arm() {
        session?.job?.cancel()
        val events = Collections.synchronizedList(ArrayList<BeepEvent>())
        val upTo = MutableStateFlow(Long.MIN_VALUE)
        val open = CompletableDeferred<Unit>()
        val job = scope.launch {
            try {
                hub.window(maxMs, purpose) { frames ->
                    val d = detector()
                    open.complete(Unit)
                    try {
                        frames.collect { f ->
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
        session = Session(events, upTo, job)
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
        return synchronized(s.events) { s.events.filter { it.onsetNs in afterNs..endNs } }
    }

    companion object {
        /** The detector seeds its noise floor from the first 0.5 s. */
        const val LEAD_MS = 600L

        /** The detector gives a beep out once a 300 ms pulse gap has passed. */
        private const val TAIL_MS = 400L
    }
}
