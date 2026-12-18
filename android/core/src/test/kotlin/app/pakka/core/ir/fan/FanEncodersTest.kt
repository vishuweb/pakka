package app.pakka.core.ir.fan

import app.pakka.core.ir.tv.Nec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A14 Step 3: Atomberg's codes (research 02 §2.5), extended NEC, address 0xF300. To confirm on a real fan. */
class FanEncodersTest {
    @Test
    fun atombergSpeedsAreExtendedNecAtAddressF300() {
        val commands = listOf(0x8B, 0x90, 0x8A, 0x93, 0x88)
        assertEquals(5, AtombergFan.levels)
        commands.forEachIndexed { i, c ->
            assertEquals(Nec.frame(Nec.encode(0xF300, c)), AtombergFan.speed(i + 1), "speed ${i + 1}")
        }
        // Address bytes 0x00 then 0xF3 on air (LSB first), command 0x8B and its inverse.
        assertEquals(0x00CFD12EL, Nec.encode(0xF300, 0x8B))
    }

    @Test
    fun atombergPowerIsItsToggleKey() {
        assertEquals(Nec.frame(Nec.encode(0xF300, 0x91)), AtombergFan.power())
    }

    @Test
    fun speedsOutsideOneToFiveAreRefused() {
        assertFailsWith<IllegalArgumentException> { AtombergFan.speed(0) }
        assertFailsWith<IllegalArgumentException> { AtombergFan.speed(6) }
    }

    @Test
    fun fansAreFoundById() {
        assertEquals(AtombergFan, FanEncoders.byId("ATOMBERG_FAN"))
        assertFailsWith<IllegalArgumentException> { FanEncoders.byId("NOPE") }
    }
}
