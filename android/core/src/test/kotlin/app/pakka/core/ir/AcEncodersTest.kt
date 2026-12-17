package app.pakka.core.ir

import app.pakka.core.ir.IrTestData.bits
import app.pakka.core.ir.IrTestData.capture
import app.pakka.core.ir.IrTestData.golden
import app.pakka.core.ir.IrTestData.lsbBytes
import app.pakka.core.ir.IrTestData.msbBytes
import app.pakka.core.ir.IrTestData.msbValue
import app.pakka.core.ir.IrTestData.outsideTolerance
import app.pakka.core.model.AcField
import app.pakka.core.model.AcMode
import app.pakka.core.model.AcState
import app.pakka.core.model.FanLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Our adapters over the vendored codec (plan 1 C3 Steps 2, 3 and 5). The codec's own vector tests
 * compare it with IRremoteESP8266 v2.9.0 message by message; these tests check that our states
 * reach it correctly, against the upstream tests named on each case.
 */
class AcEncodersTest {
    private fun cool(t: Int, fan: FanLevel = FanLevel.AUTO, swing: Boolean = false) =
        AcState(power = true, mode = AcMode.COOL, tempC = t, fan = fan, swing = swing, sleep = false)

    // ---- Step 2: golden timings and real captures ----

    /** ir_LG_test.cpp, TestSendLG2.SendDataOnly: 0x880094D is Cool 24 C, maximum fan. */
    @Test
    fun lg2GoldenTimings() {
        assertEquals(golden("lg2_ac_880094d.txt"), Encoders.byId("LG2").encode(cool(24, FanLevel.HIGH)))
    }

    /** ir_LG_test.cpp, TestDecodeLG2.RealLG2Example (issue #548): a real remote, 0x880094D. */
    @Test
    fun lg2RealCaptureWithinTolerance() {
        val ours = Encoders.byId("LG2").encode(cool(24, FanLevel.HIGH)).timingsUs
        assertEquals(emptyList(), outsideTolerance(ours, capture("lg2_real.txt")))
    }

    /** ir_LG_test.cpp, TestDecodeLG2.Issue1008: a real remote, 0x8800347, Cool 18 C, fan 4 (Maximum). */
    @Test
    fun lg2SecondRealCaptureWithinTolerance() {
        val ours = Encoders.byId("LG2").encode(cool(18, FanLevel.HIGH)).timingsUs
        assertEquals(emptyList(), outsideTolerance(ours, capture("lg2_issue1008.txt")))
        assertEquals(0x8800347L, msbValue(bits(ours, 2, 28, 1000)))
    }

    /**
     * ir_Voltas_test.cpp, TestDecodeVoltas.RealExample: model 122LZF, Dry 24 C, fan Low, swing off,
     * state {0x33,0x84,0x88,0x18,0x3B,0x3B,0x3B,0x11,0x00,0xE6}. That remote also had WiFi on
     * (byte 2 bit 3) and the display light off (byte 8 bit 5). IRac sends WiFi off and the codec
     * keeps the display on, so exactly those two bits and the checksum (~sum of bytes 0-8) differ.
     */
    @Test
    fun voltasStateBytesAndRealCapture() {
        val state = AcState(power = true, mode = AcMode.DRY, tempC = 24, fan = FanLevel.LOW, swing = false, sleep = false)
        val ours = Encoders.byId("VOLTAS_122LZF").encode(state).timingsUs
        val upstream = listOf(0x33, 0x84, 0x88, 0x18, 0x3B, 0x3B, 0x3B, 0x11, 0x00, 0xE6)
        val expected = upstream.toMutableList()
        expected[2] = expected[2] and 0x08.inv()
        expected[8] = expected[8] or 0x20
        expected[9] = expected.take(9).sum().inv() and 0xFF
        assertEquals(0xE6, upstream.take(9).sum().inv() and 0xFF, "checksum rule")
        assertEquals(expected, msbBytes(bits(ours, 0, 80, 1500)))
        // The capture differs from our frame only in those bits (spaces of bits 20, 66 and the checksum).
        val bad = outsideTolerance(ours, capture("voltas_real.txt"))
        val badBits = bad.map { (it - 1) / 2 }
        assertTrue(bad.all { it % 2 == 1 }, "only spaces differ: $bad")
        assertTrue(badBits.all { it == 20 || it == 66 || it in 72..79 }, "bits $badBits")
    }

    /**
     * ir_Gree_test.cpp, TestDecodeGree.NormalRealExample (issue #386): YAW1F, Cool 26 C, fan Low,
     * state {0x19,0x0A,0x60,0x50,0x02,0x23,0x00,0xF0}. That remote held the vane at a fixed
     * position (byte 4) and showed the outside temperature (byte 5 bits 0-1); with swing off and
     * no display setting ours has vane 0 and display 0. Every other byte matches.
     */
    @Test
    fun greeStateBytes() {
        val ours = Encoders.byId("GREE").encode(cool(26, FanLevel.LOW)).timingsUs
        val got = lsbBytes(bits(ours, 2, 32, 1000)) + lsbBytes(bits(ours, 74, 32, 1000))
        val upstream = listOf(0x19, 0x0A, 0x60, 0x50, 0x02, 0x23, 0x00, 0xF0)
        for (i in listOf(0, 1, 2, 3, 6)) assertEquals(upstream[i], got[i], "byte $i")
        assertEquals(0x00, got[4], "vane: last position")
        assertEquals(upstream[5] and 0x03.inv(), got[5], "display temperature not set")
        assertEquals(139, ours.size)
        assertEquals(139, capture("gree_real.txt").size)
    }

    /** ir_Coolix_test.cpp, TestCoolixACClass.Issue624HandleSpecialStatesBetter: Cool 24 C, fan Auto = 0xB2BF40. */
    @Test
    fun coolixCool24() {
        val ours = Encoders.byId("COOLIX").encode(cool(24)).timingsUs
        val b = msbBytes(bits(ours, 2, 48, 1000))
        assertEquals(listOf(0xB2, 0xBF, 0x40), listOf(b[0], b[2], b[4]))
        assertEquals(listOf(0xB2 xor 0xFF, 0xBF xor 0xFF, 0x40 xor 0xFF), listOf(b[1], b[3], b[5]))
    }

    // ---- Step 3: safety flags ----

    @Test
    fun toggleOnlyFamiliesAreNeverSwept() {
        val toggles = setOf("WHIRLPOOL", "DAIKIN64", "DAIKIN128", "HITACHI_AC1", "PANASONIC_AC32")
        assertEquals(toggles, Encoders.toggleOnly)
        val swept = Encoders.sweepable(Long.MAX_VALUE).map { it.id }
        assertTrue(swept.none { it in toggles })
        assertTrue(Encoders.all.none { it.isToggle || it.id in toggles })
    }

    @Test
    fun coolixAndMideaAreSweptWithSwingUntouched() {
        for (id in listOf("COOLIX", "MIDEA")) {
            val e = Encoders.byId(id)
            assertTrue(e in Encoders.sweepable(Long.MAX_VALUE), id)
            assertFalse(AcField.SWING in e.supports, id)
            assertEquals(e.encode(cool(26)), e.encode(cool(26, swing = true)), "$id never sends the swing toggle")
        }
    }

    @Test
    fun sweepableDropsFamiliesLongerThanTheCap() {
        val daikin = Encoders.byId("DAIKIN280")
        assertTrue(daikin.frameMs > 300)
        val cap = 300_000L
        val swept = Encoders.sweepable(cap)
        assertFalse(daikin in swept)
        assertTrue(swept.all { it.encode(AcState.COMFORT).durationUs <= cap })
        assertTrue(Encoders.byId("LG") in swept)
        assertTrue(Encoders.sweepable(108_000).map { it.id }.containsAll(listOf("LG", "LG2")))
    }

    @Test
    fun lgSupportsAndDiscreteOff() {
        for (id in listOf("LG", "LG2")) {
            val lg = Encoders.byId(id)
            assertFalse(AcField.SLEEP in lg.supports)
            assertFalse(AcField.OFF_TIMER in lg.supports)
            val off = assertNotNull(lg.discreteOff)
            assertEquals(0x88C0051L, msbValue(bits(off.timingsUs, 2, 28, 1000)), id)
        }
    }

    @Test
    fun coolixDiscreteOff() {
        val off = assertNotNull(Encoders.byId("COOLIX").discreteOff).timingsUs
        val b = msbBytes(bits(off, 2, 48, 1000))
        assertEquals(0xB27BE0L, ((b[0] shl 16) or (b[2] shl 8) or b[4]).toLong())
    }

    // ---- Every encoder ----

    @Test
    fun everyEncoderCoversTheAllowedRangeAndPassesTheBudget() {
        assertEquals(
            listOf("LG", "LG2", "VOLTAS", "VOLTAS_122LZF", "DAIKIN280", "COOLIX", "MIDEA", "GREE", "SAMSUNG_AC"),
            Encoders.all.map { it.id },
        )
        for (e in Encoders.all) {
            assertTrue(setOf(AcField.POWER, AcField.MODE, AcField.TEMP).all { it in e.supports }, e.id)
            assertFalse(AcField.SLEEP in e.supports, "${e.id}: no sleep field yet")
            val frames = (18..30).map { e.encode(cool(it)) }
            assertEquals(13, frames.toSet().size, "${e.id}: every temperature 18-30 gives its own frame")
            for (mode in AcMode.entries) {
                val p = e.encode(AcState.COMFORT.copy(mode = mode))
                assertEquals(null, PatternBudget.check(p, listOf(30_000..60_000), 2_000_000), "${e.id} $mode")
            }
            val comfort = e.encode(AcState.COMFORT)
            assertEquals(e.carrierHz, comfort.carrierHz)
            assertEquals(((comfort.durationUs + 999) / 1000).toInt(), e.frameMs)
            assertNotEquals(comfort, e.discreteOff, e.id)
            assertEquals(e.encode(AcState.COMFORT.copy(power = false)), e.discreteOff, e.id)
        }
    }

    @Test
    fun fanLevelsMapLowToHighest() {
        // LG2 has four speeds; HIGH is the top one (TestDecodeLG2.Issue1008 above), LOW the bottom.
        val lg = Encoders.byId("LG2")
        val frames = FanLevel.entries.map { lg.encode(cool(24, it)) }
        assertEquals(4, frames.toSet().size)
        assertTrue(AcField.FAN in lg.supports)
    }

    @Test
    fun unknownIdFails() {
        kotlin.test.assertFailsWith<IllegalArgumentException> { Encoders.byId("NOPE") }
    }
}
