package app.pakka.setup

import app.pakka.core.power.DrillCheck
import app.pakka.setup.DrillSteps.Hint
import app.pakka.setup.DrillSteps.Mark
import app.pakka.ui.setup.DrillMain
import app.pakka.ui.setup.drillBar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** W1: the power-cut check as four numbered steps, with the switchboard picture following the drill. */
class DrillStepsTest {
    private fun marks(state: DrillCheck.Result?) = DrillSteps.view(state).steps.map { it.mark }

    @Test
    fun beforeStartStepsOneAndTwoAreNowAndTheButtonIsStart() {
        val v = DrillSteps.view(null)
        assertEquals(listOf(Mark.NOW, Mark.NOW, Mark.LATER, Mark.LATER), marks(null))
        assertEquals(listOf(1, 2, 3, 4), v.steps.map { it.n })
        assertEquals(DrillSteps.TITLES, v.steps.map { it.title })
        assertEquals(DrillSteps.DETAILS, v.steps.map { it.detail })
        assertTrue(v.switchOn)
        assertNull(v.hint)
        assertNull(v.note)
        assertEquals(DrillMain.START to null, drillBar(null))
    }

    @Test
    fun waitingPointsAtSwitchingOffWithThePowerStillOn() {
        val v = DrillSteps.view(DrillCheck.Result.WAITING)
        assertEquals(listOf(Mark.DONE, Mark.DONE, Mark.NOW, Mark.LATER), marks(DrillCheck.Result.WAITING))
        assertTrue(v.switchOn)
        assertEquals(Hint.TURN_OFF, v.hint)
        assertEquals("Waiting for the power to go off (up to 3 minutes).", v.note)
        assertEquals(null to null, drillBar(DrillCheck.Result.WAITING), "no button while it waits")
    }

    @Test
    fun aSeenCutPointsAtSwitchingOnWithThePowerOff() {
        val v = DrillSteps.view(DrillCheck.Result.CUT_SEEN)
        assertEquals(listOf(Mark.DONE, Mark.DONE, Mark.DONE, Mark.NOW), marks(DrillCheck.Result.CUT_SEEN))
        assertFalse(v.switchOn)
        assertEquals(Hint.TURN_ON, v.hint)
        assertEquals("The phone saw the power go off. Switch it back on.", v.note)
        assertEquals(null to null, drillBar(DrillCheck.Result.CUT_SEEN))
    }

    @Test
    fun aPassAndAFailOfferCheckAgainAndAFailGoesBackToStepOne() {
        val pass = DrillSteps.view(DrillCheck.Result.PASSED)
        assertTrue(pass.steps.all { it.mark == Mark.DONE })
        assertTrue(pass.switchOn)
        assertNull(pass.hint)
        assertEquals(SetupCopy.DRILL.getValue(DrillCheck.Result.PASSED), pass.note)
        val fail = DrillSteps.view(DrillCheck.Result.FAILED)
        assertEquals(listOf(Mark.NOW, Mark.LATER, Mark.LATER, Mark.LATER), marks(DrillCheck.Result.FAILED))
        assertTrue(fail.switchOn)
        assertNull(fail.hint)
        assertTrue("does nothing on its own" in fail.note!!, fail.note)
        assertTrue(DrillMain.CHECK_AGAIN in drillBar(DrillCheck.Result.PASSED).toList())
        assertTrue(DrillMain.CHECK_AGAIN in drillBar(DrillCheck.Result.FAILED).toList())
    }

    @Test
    fun theStepAsksForLongerThanABlip() {
        assertTrue(DrillCheck(0).blipMs < 60_000)
        assertTrue("a minute" in DrillSteps.TITLES[2])
        assertTrue("about a minute" in DrillSteps.DETAILS[2]!!)
    }

    /** G7: one shared set of words for the power-cut check's result (screen, finish list, Settings). */
    @Test
    fun theResultWordsAreSharedAndSayWhatHappensAfterACut() {
        assertEquals("Passed", SetupCopy.powerCut(true))
        assertEquals("Failed: after a power cut, the phone does nothing on its own", SetupCopy.powerCut(false))
        assertEquals("Not done yet: after a power cut, the phone does nothing on its own", SetupCopy.powerCut(null))
        assertEquals("Power-cut check: Passed", DrillSteps.status(true))
        assertEquals("Power-cut check: Not done yet: after a power cut, the phone does nothing on its own", DrillSteps.status(null))
    }

    @Test
    fun theStepCopyHasNoBannedWordsNoPakkaNoCrop() {
        val banned = listOf(
            "first", "zero-touch", "most ACs", "always valid", "DPDP", "proves", "all offline", "obeyed", "record", "safe",
            "Pakka", "crop", "frame", "recovery",
        )
        val all = DrillSteps.TITLES + DrillSteps.DETAILS.filterNotNull() + SetupCopy.DRILL_HOW + SetupCopy.DRILL.values +
            listOf(true, false, null).map(SetupCopy::powerCut)
        for (s in all) for (b in banned) assertFalse(s.contains(b, ignoreCase = true), "\"$b\" in \"$s\"")
        assertEquals(
            "After a power cut the AC can be turned back on, but only if the phone's charger and the AC lose power together. " +
                "This check tests that.",
            SetupCopy.DRILL_HOW,
        )
    }
}
