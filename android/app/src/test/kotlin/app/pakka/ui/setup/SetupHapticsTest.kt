package app.pakka.ui.setup

import app.pakka.core.pairing.PairingResult
import app.pakka.pairing.PairingOutcome
import app.pakka.pairing.PairingProgress
import app.pakka.pairing.PlacementResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** P1-15: setup haptics only while the child holds the phone, with the mic closed, and at most one per 300 ms. */
class SetupHapticsTest {
    @Test
    fun aFeelIsAllowedOnlyWithTheMicClosedOffTheStandAndNotTooSoon() {
        assertTrue(feelAllowed(micOpen = false, onStand = false, sinceLastMs = 300))
        assertTrue(feelAllowed(micOpen = false, onStand = false, sinceLastMs = Long.MAX_VALUE))
        assertFalse(feelAllowed(micOpen = true, onStand = false, sinceLastMs = 10_000), "the mic would hear it")
        assertFalse(feelAllowed(micOpen = false, onStand = true, sinceLastMs = 10_000), "nobody holds a phone on its stand")
        assertFalse(feelAllowed(micOpen = false, onStand = false, sinceLastMs = 299), "at most one per 300 ms")
    }

    /** Compared by name, so the test needs no platform haptics. */
    @Test
    fun eachFeelHasItsOwnNamedEffectAndOnlyAPassConfirms() {
        val names = Feel.entries.associateWith { feelType(it).toString() }
        assertEquals(
            mapOf(
                Feel.PASS to "Confirm", Feel.FAIL to "Reject", Feel.ON to "ToggleOn", Feel.OFF to "ToggleOff",
                Feel.PICK to "SegmentTick", Feel.GRAB to "GestureThresholdActivate", Feel.RELEASE to "GestureEnd",
            ),
            names,
        )
        assertEquals(listOf(Feel.PASS), names.filterValues { it == "Confirm" }.keys.toList())
        assertEquals(listOf(Feel.FAIL), names.filterValues { it == "Reject" }.keys.toList())
    }

    /** A saved alert change: what was added buzzes On, what was taken away Off; the first load says nothing. */
    @Test
    fun anAlertChangeFeelsOnOrOff() {
        assertEquals(Feel.ON, alertFeel(setOf("a"), setOf("a", "b")))
        assertEquals(Feel.OFF, alertFeel(setOf("a", "b"), setOf("a")))
        assertEquals(null, alertFeel(setOf("a"), setOf("a")))
    }

    /** The power-cut check buzzes only for its result, never while it waits. */
    @Test
    fun theDrillFeelsOnlyItsResult() {
        assertEquals(Feel.PASS, drillFeel(app.pakka.core.power.DrillCheck.Result.PASSED))
        assertEquals(Feel.FAIL, drillFeel(app.pakka.core.power.DrillCheck.Result.FAILED))
        assertEquals(null, drillFeel(app.pakka.core.power.DrillCheck.Result.WAITING))
        assertEquals(null, drillFeel(app.pakka.core.power.DrillCheck.Result.CUT_SEEN))
        assertEquals(null, drillFeel(null))
    }

    /**
     * Pairing and its placement check listen from the stand (D-34), so nothing buzzes while they run: the phone counts
     * as on its stand. The result buzzes once, after the mic has closed: Pass for a found AC, Fail otherwise.
     */
    @Test
    fun pairingBuzzesOnlyForItsResultNeverWhileItListens() {
        assertEquals(Feel.PASS, pairingFeel(PairingResult.Paired("LG", 0.99)))
        assertEquals(Feel.FAIL, pairingFeel(PairingResult.Unsupported))
        assertEquals(Feel.FAIL, pairingFeel(PairingResult.Aborted("stopped")))
        val running = listOf(
            PairingProgress.Idle, PairingProgress.Trying(1, null, 0.0, 15), PairingProgress.Confirming("LG", 1, 1, 15),
            PairingProgress.Restoring, PairingProgress.PlacementCheck(0, 0),
        )
        for (p in running) assertTrue(pairingListens(started = true, shown = p), "$p")
        val o = PairingOutcome(PairingResult.Paired("LG", 0.99), 1, PlacementResult(5), emptyMap(), emptyList(), emptyList(), null)
        for (p in listOf(PairingProgress.Finished(o), PairingProgress.PlacementChecked(o))) assertFalse(pairingListens(true, p), "$p")
        assertFalse(pairingListens(started = false, shown = PairingProgress.Idle), "the form, before Start")
    }
}
