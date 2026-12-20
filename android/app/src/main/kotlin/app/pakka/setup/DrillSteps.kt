package app.pakka.setup

import app.pakka.core.power.DrillCheck

/**
 * W1: the power-cut check as four numbered steps, from the drill's state (null before Start). Done steps are filled
 * numbers, never ticks: a tick is kept for a display reading. The switchboard picture follows the drill: on until the
 * phone sees the cut, then off, with a hint which way to flip it. A failure sends the child back to step 1 (the same
 * supply), since that is what it found wrong.
 */
object DrillSteps {
    enum class Mark { DONE, NOW, LATER }

    /** Which way the picture's chevron points the child: switch off now, or back on. */
    enum class Hint { TURN_OFF, TURN_ON }

    data class Step(val n: Int, val title: String, val detail: String?, val mark: Mark)

    data class View(val steps: List<Step>, val switchOn: Boolean, val hint: Hint?, val note: String?)

    val TITLES = listOf("Same supply", "Press Start", "Switch off for a minute", "Switch on")

    // Step 1 names the inverter socket and step 3 the board's main switch: switching off only the AC's own socket
    // leaves the charger powered, and the check fails. "About a minute" is well over DrillCheck's 10 s blip limit.
    val DETAILS = listOf(
        "Plug the phone's charger into the same board as the AC, not into an inverter socket.",
        null,
        "Switch off the power to that board (its main switch or MCB) and wait about a minute.",
        null,
    )

    fun view(state: DrillCheck.Result?): View {
        val (marks, on, hint) = when (state) {
            null -> Triple(listOf(Mark.NOW, Mark.NOW, Mark.LATER, Mark.LATER), true, null)
            DrillCheck.Result.WAITING -> Triple(listOf(Mark.DONE, Mark.DONE, Mark.NOW, Mark.LATER), true, Hint.TURN_OFF)
            DrillCheck.Result.CUT_SEEN -> Triple(listOf(Mark.DONE, Mark.DONE, Mark.DONE, Mark.NOW), false, Hint.TURN_ON)
            DrillCheck.Result.PASSED -> Triple(List(4) { Mark.DONE }, true, null)
            DrillCheck.Result.FAILED -> Triple(listOf(Mark.NOW, Mark.LATER, Mark.LATER, Mark.LATER), true, null)
        }
        val steps = TITLES.indices.map { i -> Step(i + 1, TITLES[i], DETAILS[i], marks[i]) }
        return View(steps, on, hint, state?.let { SetupCopy.DRILL.getValue(it) })
    }

    /** The status line on the check's own screen: "Power-cut check: " and the shared words (G7). */
    fun status(passed: Boolean?): String = "Power-cut check: " + SetupCopy.powerCut(passed)
}
