package app.pakka.ui.setup

import app.pakka.core.model.AcState
import app.pakka.core.pairing.PairingResult
import app.pakka.core.verify.OutcomeLevel
import app.pakka.pairing.PairingDriver
import app.pakka.pairing.PairingEta
import app.pakka.pairing.PairingOutcome
import app.pakka.pairing.PairingProgress
import app.pakka.pairing.Placement
import app.pakka.pairing.PlacementResult
import app.pakka.setup.SetupCopy
import app.pakka.ui.dock.StateGlyph

/** How a pairing result is coloured: SUCCESS (the pass green) only for a display reading. */
enum class ResultTone { SUCCESS, NORMAL, FAULT }

/** The result screen's buttons. NEXT closes pairing; CHECK_AGAIN runs the placement check again; PAIR_AGAIN goes back to the form. */
enum class ResultButton { NEXT, CHECK_AGAIN, PAIR_AGAIN }

/** Where the phone stands, in words: the big line, the English for the child, and a note when the runner acts on it. */
data class PlacementView(val words: String, val english: String, val note: String?)

/**
 * P1: what the result screen shows. [mark] is the dock's own glyph (the tick only for a display reading, the sound
 * wave for a beep); [markLabel] is what TalkBack reads for it. [title] is the Hinglish headline, [line] what confirmed
 * it, [gloss] the one English line for the child.
 */
data class PairingResultView(
    val mark: StateGlyph?,
    val markLabel: String?,
    val tone: ResultTone,
    val title: String,
    val line: String?,
    val gloss: String?,
    val placement: PlacementView?,
    val primary: ResultButton,
    val secondary: ResultButton?,
)

/** P2: one stage of pairing while it runs. [count] says how far along it is, with an upper bound on the time left. */
data class PairingProgressView(val title: String, val count: String?, val doing: String)

/**
 * The pairing screen's words (P1, P5, P2). No raw family id, probability or try count reaches the result: the trace
 * keeps those. A beep confirms only that the AC received the code, so a beep pairing never gets the tick or the green.
 * In demo mode the virtual AC answers, and every result says it is simulated.
 */
object PairingCopy {
    private const val SIMULATED = " (virtual AC, simulated)"

    /** The result for [p] once pairing or a placement check has ended; null while it runs. */
    fun resultOf(p: PairingProgress, demo: Boolean): PairingResultView? = when (p) {
        is PairingProgress.Finished -> result(p.outcome, demo)
        is PairingProgress.PlacementChecked -> placementOnly(p.outcome, demo)
        else -> null
    }

    fun result(o: PairingOutcome, demo: Boolean): PairingResultView {
        val tail = if (demo) SIMULATED else ""
        return when (val r = o.result) {
            is PairingResult.Paired -> {
                val brand = SetupCopy.acName(r.id)
                val title = "Mil gaya: $brand" // Draft: Hindi review
                val (first, second) = buttons(o.placement)
                val placement = o.placement?.let(::placement)
                val shown = o.shownC
                when {
                    o.confirm == OutcomeLevel.VERIFIED && shown != null -> PairingResultView(
                        StateGlyph.DISPLAY_TICK, "The AC's display showed $shown", ResultTone.SUCCESS, title,
                        "AC ke screen pe $shown aaya", // Draft: Hindi review
                        "Found it: $brand. The AC's display showed $shown.$tail", placement, first, second,
                    )
                    o.confirm == OutcomeLevel.ACKNOWLEDGED -> PairingResultView(
                        StateGlyph.SOUND_WAVE, "The AC beeped", ResultTone.NORMAL, title,
                        "AC ne beep kiya", // Draft: Hindi review
                        "Found it: $brand. The AC beeped, so it received the code.$tail", placement, first, second,
                    )
                    else -> PairingResultView(null, null, ResultTone.NORMAL, title, null, "Found it: $brand.$tail", placement, first, second)
                }
            }
            PairingResult.Unsupported -> PairingResultView(
                null, null, ResultTone.NORMAL,
                "Yeh AC abhi supported nahi hai", // Draft: Hindi review
                null, "This AC isn't supported yet. TV and fan still work.$tail", null, ResultButton.NEXT, ResultButton.PAIR_AGAIN,
            )
            is PairingResult.Aborted -> PairingResultView(
                null, null, ResultTone.FAULT, "Pairing stopped", null,
                MAY_NOT_BE_AS_IT_WAS + tail, null, ResultButton.NEXT, ResultButton.PAIR_AGAIN,
            )
        }
    }

    /** P5: GOOD and TILT keep Next as the main button; MOVE makes "Check again" the main one. */
    private fun buttons(p: PlacementResult?): Pair<ResultButton, ResultButton?> = when (p?.verdict) {
        null, Placement.GOOD -> ResultButton.NEXT to null
        Placement.TILT -> ResultButton.NEXT to ResultButton.CHECK_AGAIN
        Placement.MOVE -> ResultButton.CHECK_AGAIN to ResultButton.NEXT
    }

    /** P5: the placement in words, never as a beep count (the trace keeps it). Judged by beeps, so never green. */
    fun placement(p: PlacementResult): PlacementView = when (p.verdict) {
        Placement.GOOD -> PlacementView(
            "Achhi jagah", // Draft: Hindi review
            "Good spot: the AC beeped every time.", null,
        )
        // The runner saves 2 copies of each AC command after a tilt verdict, so the note says what really happens.
        Placement.TILT -> PlacementView(
            "Stand ko AC ki taraf jhukaiye", // Draft: Hindi review
            "Tilt the stand up, towards the AC, then check again.", "Until then, each AC command is sent twice.",
        )
        Placement.MOVE -> PlacementView(
            "Jagah badliye: phone ki peeth AC ki taraf", // Draft: Hindi review
            "Move the phone so its back faces the AC, then check again.", null,
        )
    }

    /** A stopped run isn't put back, so the AC can be left on at 25 or 26 °C (or as a probe left it). */
    private const val MAY_NOT_BE_AS_IT_WAS = "The AC may not be as it was. Check it with its remote."

    /**
     * P5: the result of "Check again", the placement check alone. Null placement means it was stopped: the sends so
     * far turned the AC on at 25 or 26 °C and it was not put back, so it warns as a stopped pairing does.
     */
    fun placementOnly(o: PairingOutcome, demo: Boolean): PairingResultView {
        val tail = if (demo) SIMULATED else ""
        val p = o.placement ?: return PairingResultView(
            null, null, ResultTone.FAULT, "Check stopped", null, MAY_NOT_BE_AS_IT_WAS + tail, null, ResultButton.NEXT, null,
        )
        val v = placement(p)
        val (first, second) = buttons(p)
        return PairingResultView(null, null, ResultTone.NORMAL, v.words, null, v.english + (v.note?.let { " $it" } ?: "") + tail, null, first, second)
    }

    /** The line after the remote's presses were listened to. A learned beep is still only a beep, so it is plain text. */
    fun calibration(heard: Int, learned: Boolean): String {
        val beeps = if (heard == 1) "1 beep" else "$heard beeps"
        return "Heard $beeps. " + if (learned) "The AC's beep is learned." else "Pairing will learn it instead."
    }

    /** P2: the stage while pairing runs; null once it has ended (the result screen takes over). */
    fun progress(p: PairingProgress, acWasOn: Boolean): PairingProgressView? = when (p) {
        PairingProgress.Idle -> PairingProgressView("Getting ready", null, "Keep the back of the phone towards the AC.")
        is PairingProgress.Trying -> PairingProgressView(
            "Finding the AC's code",
            "Try ${p.probe} of ${p.budget} at most · " + timeLeft(PairingEta.msLeft(p) ?: 0),
            if (p.bestId == null) "Sending each AC code once and listening for the AC's beep."
            else "Sending a few likely codes and listening for the AC's beep.",
        )
        is PairingProgress.Confirming -> PairingProgressView(
            "Checking the code",
            timeLeft(PairingEta.msLeft(p) ?: 0).replaceFirstChar { it.uppercase() },
            "Sending only the ${SetupCopy.acName(p.id)} code: one degree cooler, then back.",
        )
        PairingProgress.Restoring -> PairingProgressView(
            // What putBack really sends: the comfort setting, or the family's off frame.
            "Putting the AC back", null, if (acWasOn) "Setting the AC to ${AcState.COMFORT.tempC} again." else "Turning the AC off again.",
        )
        is PairingProgress.PlacementCheck -> PairingProgressView(
            "Checking where the phone stands",
            "Check ${p.sent + 1} of ${PairingDriver.PLACEMENT_SENDS} · " + timeLeft(PairingEta.msLeft(p) ?: 0),
            "Sending a command every few seconds and listening for each beep.",
        )
        is PairingProgress.Finished, is PairingProgress.PlacementChecked -> null
    }

    /** An upper bound, rounded up to whole minutes. */
    fun timeLeft(ms: Long): String = if (ms < 60_000) "under a minute left" else "under ${ms / 60_000 + 1} minutes left"
}
