package app.pakka.fan

import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.fan.AtombergFan
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A14 Step 3: FR-FAN-1 and -2 on Atomberg's codes. */
class FanControllerTest {
    private class Rig(val allow: Boolean = true, val txOk: Boolean = true) {
        val sent = mutableListOf<IrPattern>()
        val c = FanController(acquire = { allow }, transmit = { sent += it; txOk })
    }

    @Test
    fun aSpeedSendsThatSpeedsCode() = runTest {
        val r = Rig()
        assertTrue(r.c.speed(AtombergFan, 2))
        assertEquals(listOf(AtombergFan.speed(2)), r.sent)
    }

    @Test
    fun onSendsASpeedNeverThePowerToggle() = runTest {
        val r = Rig()
        assertTrue(r.c.power(AtombergFan, on = true, lastLevel = 4))
        assertEquals(listOf(AtombergFan.speed(4)), r.sent)
    }

    @Test
    fun offSendsThePowerKeyOnce() = runTest {
        val r = Rig()
        assertTrue(r.c.power(AtombergFan, on = false, lastLevel = 3))
        assertEquals(listOf(AtombergFan.power()), r.sent)
    }

    @Test
    fun theRateLimitOrAFailedTransmitMeansNotSent() = runTest {
        val refused = Rig(allow = false)
        assertFalse(refused.c.speed(AtombergFan, 2))
        assertTrue(refused.sent.isEmpty())
        assertFalse(Rig(txOk = false).c.power(AtombergFan, on = false, lastLevel = 3))
    }
}
