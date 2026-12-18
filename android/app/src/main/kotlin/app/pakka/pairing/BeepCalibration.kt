package app.pakka.pairing

import app.pakka.audio.AudioHub
import app.pakka.audio.MicPurpose
import app.pakka.core.audio.BeepDetector
import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.dsp.BeepTemplate
import app.pakka.core.audio.dsp.ToneOnsetDetector

/**
 * A13 Step 1, beep calibration: the child presses the AC remote's temperature button [PRESSES] times while the mic
 * listens, and the beeps become this AC's SET template. The START and STOP templates come from beeps heard during
 * pairing itself, at the times their commands were sent (FR-PAIR-7).
 */
object BeepCalibration {
    const val PRESSES = 3
    const val LISTEN_MS = 12_000L

    /** Listens on the shared mic for [ms] (a CALIBRATION window) and returns every beep heard. */
    suspend fun record(hub: AudioHub, ms: Long = LISTEN_MS, detector: () -> BeepDetector = { ToneOnsetDetector() }): List<BeepEvent> =
        hub.window(ms, MicPurpose.CALIBRATION) { frames ->
            val d = detector()
            val events = ArrayList<BeepEvent>()
            try {
                frames.collect { events += d.feed(it) }
            } finally {
                events += d.flush()
            }
            events
        }

    /** The SET template, or null unless at least two presses gave beeps of the same kind. */
    fun setTemplate(events: List<BeepEvent>): BeepTemplate? {
        val t = BeepTemplate.learn(events) ?: return null
        return t.takeIf { events.count { it.count == t.count } >= 2 }
    }
}
