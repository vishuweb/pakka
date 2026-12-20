package app.pakka.core.verify

import app.pakka.core.audio.BeepKind
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.DisplayRead
import app.pakka.core.model.Step

/** FR-VER-3. Only VERIFIED may say "pakka" (FR-VER-5). */
enum class OutcomeLevel { VERIFIED, ACKNOWLEDGED, SENT, FAILED }

/**
 * What was seen and heard after one send. [beep] is the OK beep heard in the window and named by the templates
 * (null if none); [errorBeep] an error pattern; [display] the segment reader's result (null if not read);
 * [soundChange] whether TV sound started or stopped within 4 s (null if not measured).
 */
data class Evidence(val beep: BeepKind?, val errorBeep: Boolean, val display: DisplayRead?, val soundChange: Boolean?)

/** Which confirmation channels this device has: a display crop, a learned beep, TV sound. */
data class Channels(val hasDisplay: Boolean, val hasBeep: Boolean, val hasSound: Boolean)

object Verifier {
    /**
     * The outcome of one send, in this order:
     * 1. An error beep is FAILED.
     * 2. The display counts only for an AC target in COOL with power on (other modes often show room temperature):
     *    the target temperature is VERIFIED, any other number is FAILED. After OFF, a lit number is FAILED.
     *    Dark or Invalid is no evidence. Nothing else can give VERIFIED.
     * 3. With a beep channel: an OK beep is ACKNOWLEDGED, unless it points the wrong way (STOP after ON, START after
     *    OFF), which is FAILED; nothing heard is FAILED.
     * 4. TV power and volume: a change in TV sound is ACKNOWLEDGED (FR-TV-3).
     * 5. Otherwise SENT: no channel gave evidence either way.
     */
    fun decide(step: Step, ev: Evidence, ch: Channels): OutcomeLevel {
        if (ev.errorBeep) return OutcomeLevel.FAILED

        val target = (step as? Step.AcSet)?.target
        val shown = ev.display as? DisplayRead.Value
        if (ch.hasDisplay && target != null && shown != null) {
            if (!target.power) return OutcomeLevel.FAILED
            if (target.mode == AcMode.COOL) {
                return if (shown.tempC == target.tempC) OutcomeLevel.VERIFIED else OutcomeLevel.FAILED
            }
        }

        if (ch.hasBeep) {
            val heard = ev.beep ?: return OutcomeLevel.FAILED
            if (target != null) {
                if (target.power && heard == BeepKind.STOP) return OutcomeLevel.FAILED
                if (!target.power && heard == BeepKind.START) return OutcomeLevel.FAILED
            }
            return OutcomeLevel.ACKNOWLEDGED
        }

        if (ch.hasSound && (step is Step.TvPower || step is Step.TvVolume) && ev.soundChange == true) {
            return OutcomeLevel.ACKNOWLEDGED
        }
        return OutcomeLevel.SENT
    }
}

object RetryPolicy {
    /**
     * FR-VER-4 and FR-AC-5: exactly one retry, after a FAILED first send ([attempt] counts sends so far, from 1).
     * Never for a toggle frame, and not after an error beep (the AC heard and refused; the same frame gets the same
     * answer). At [night] the rule is the same: at most one retry, and never a question to the parent (FR-NIGHT-2).
     */
    @Suppress("UNUSED_PARAMETER")
    fun shouldRetry(level: OutcomeLevel, ev: Evidence, attempt: Int, night: Boolean, toggle: Boolean): Boolean =
        level == OutcomeLevel.FAILED && attempt == 1 && !toggle && !ev.errorBeep
}

/** The beep to listen for: AC off -> STOP; AC on from off or unknown -> START; other AC changes -> SET; non-AC -> null. */
fun expectedBeep(step: Step, before: AcState?): BeepKind? = when (step) {
    is Step.AcSet -> when {
        !step.target.power -> BeepKind.STOP
        before == null || !before.power -> BeepKind.START
        else -> BeepKind.SET
    }
    is Step.AcOffAt -> BeepKind.SET
    else -> null
}

/** FR-VER-1: a beep counts only if its onset is in [end + fromMs, end + toMs] of the transmit. */
data class VerifyWindow(val fromMs: Int = 80, val toMs: Int = 1_200) {
    fun contains(txEndNs: Long, onsetNs: Long): Boolean {
        val d = onsetNs - txEndNs
        return d >= fromMs * 1_000_000L && d <= toMs * 1_000_000L
    }

    companion object {
        /**
         * How long before the transmit call returns a beep may start. The call returns about 20 ms after the IR ends,
         * and a real LG beeps 0-50 ms after the call returns (raw audio, 20 Dec): the 80 ms floor dropped 7 of 9.
         */
        const val EARLY_MS = 50
    }
}
