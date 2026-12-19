package app.pakka.ui.debug

import app.pakka.core.alerts.FaultType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** S7-12: the Developer screen says exactly when unplugging the virtual AC can lead to an alert. */
class UnplugNoteTest {
    @Test
    fun theUnplugNoteSaysAnAlertNeedsAFailedCommandAndAHaan() {
        assertTrue("Haan" in UNPLUG_NOTE && "not the charger alert" in UNPLUG_NOTE, UNPLUG_NOTE)
        assertTrue("next AC command fails" in UNPLUG_NOTE && "6 am" in UNPLUG_NOTE)
        assertFalse("gets a real alert" in UNPLUG_NOTE, "unplugging alone raises nothing")
    }

    @Test
    fun theAcAlertLineHasItsThreeCases() {
        assertEquals("Alerts: not set up", acAlertLine(registered = false, allowed = setOf(FaultType.AC_NOT_RESPONDING)))
        assertEquals("AC alert: on", acAlertLine(registered = true, allowed = setOf(FaultType.AC_NOT_RESPONDING)))
        assertEquals("AC alert: off (the parent hasn't said Haan)", acAlertLine(registered = true, allowed = setOf(FaultType.POWER_RESTORE_FAILED)))
    }
}
