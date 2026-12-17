// SPDX-License-Identifier: MIT
package app.airremote.ircodec.pakka

import app.airremote.ircodec.AcState
import app.airremote.ircodec.FanSpeed
import app.airremote.ircodec.IrFrame
import app.airremote.ircodec.Mode
import app.airremote.ircodec.VerticalVane
import app.airremote.ircodec.catalog.Catalog
import app.airremote.ircodec.irac.CoolixAc
import app.airremote.ircodec.irac.GreeAc
import app.airremote.ircodec.irac.IrSend
import app.airremote.ircodec.protocol.Daikin
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/**
 * Cross-check of the codec against the upstream library's own test strings.
 *
 * Each file in `golden/` holds an `IRsendTest::outputStr()` string copied from the IRremoteESP8266
 * v2.9.0 tests (the first line of the file names the test file and line). The strings are parsed
 * the way plan 1 C3 says: adjacent marks and spaces are merged and the final gap is dropped. The
 * codec's frame must match entry for entry, in microseconds.
 */
class GoldenTimingsTest {
    private fun golden(name: String): Pair<Int, IntArray> {
        val s = javaClass.getResourceAsStream("/golden/$name")!!.bufferedReader().readLines()
            .first { !it.startsWith("#") && it.isNotBlank() }.trim()
        val head = Regex("""^f(\d+)d\d+""").find(s)!!
        val out = ArrayList<Int>()
        for (t in Regex("""([ms])(\d+)""").findAll(s.substring(head.value.length))) {
            val isMark = t.groupValues[1] == "m"
            val d = t.groupValues[2].toInt()
            if (out.isEmpty()) {
                check(isMark) { "a pattern starts with a mark" }
                out.add(d)
            } else if ((out.size % 2 == 1) == isMark) {
                out[out.size - 1] = out.last() + d
            } else {
                out.add(d)
            }
        }
        if (out.size % 2 == 0) out.removeAt(out.size - 1)
        return head.groupValues[1].toInt() to out.toIntArray()
    }

    private fun check(name: String, frame: IrFrame) {
        val (hz, pattern) = golden(name)
        assertEquals(hz, frame.carrierHz, "$name carrier")
        assertContentEquals(pattern, frame.pattern, "$name timings")
    }

    /**
     * ir_LG_test.cpp, `TestDecodeLG, Issue620`: the code 0x8808721 is a real capture (Cool 22 C,
     * medium fan). Bit 15 is an unused bit that the upstream `setRaw()` keeps, and the checksum
     * nibble counts it. The codec sets that bit to 0, so exactly bit 15 and the checksum's bit 3
     * differ; every other entry is equal.
     */
    @Test
    fun lgGe6711MatchesExceptTheUnusedBit() {
        val (hz, expected) = golden("lg_ac_8808721.txt")
        val got = Catalog.encoder("lg-ge6711ar2853m")!!
            .encode(AcState(true, Mode.COOL, 22, FanSpeed.SPEED_3, VerticalVane.STOP))
        assertEquals(hz, got.carrierHz)
        assertEquals(expected.size, got.pattern.size)
        // Header = 2 entries, then (mark, space) per bit, MSB first of 28 bits.
        fun spaceOf(bit: Int) = 2 + 2 * (27 - bit) + 1
        val differ = expected.indices.filter { expected[it] != got.pattern[it] }
        assertEquals(listOf(spaceOf(15), spaceOf(3)).sorted(), differ)
    }

    /** ir_LG_test.cpp, `TestSendLG2, SendDataOnly`: Cool 24 C. Exact match. */
    @Test
    fun lg2() {
        val frame = Catalog.encoder("lg-akb75215403")!!
            .encode(AcState(true, Mode.COOL, 24, FanSpeed.SPEED_4, VerticalVane.STOP))
        check("lg2_ac_880094d.txt", frame)
    }

    /** ir_Coolix_test.cpp, `TestSendCoolix, SendDataOnly` and `SendWithRepeats` (the default is one repeat). */
    @Test
    fun coolixOneRepeat() {
        val tx = IrSend()
        CoolixAc.sendCoolix(tx, 0xAA55AA, 24, 1)
        check("coolix_aa55aa.txt", tx.toFrame())
        check("coolix_aa55aa_rep1.txt", tx.toFrame())
    }

    /** ir_Gree_test.cpp, `TestSendGreeChars, SendData`. */
    @Test
    fun gree() {
        val tx = IrSend()
        GreeAc.sendGree(
            tx,
            intArrayOf(0x12, 0x34, 0x56, 0x78, 0x90, 0xAB, 0xCD, 0xEF).map { it.toByte() }.toByteArray(),
        )
        check("gree_12345678.txt", tx.toFrame())
    }

    /** ir_Daikin_test.cpp, `TestSendDaikin, SendDataOnly` (the 280-bit protocol, `DAIKIN`). */
    @Test
    fun daikin280() {
        val state = intArrayOf(
            0x11, 0xDA, 0x27, 0x00, 0xC5, 0x00, 0x00, 0xD7,
            0x11, 0xDA, 0x27, 0xF0, 0x00, 0x00, 0x00, 0x20, 0x11,
            0xDA, 0x27, 0x00, 0x00, 0x41, 0x1E, 0x00, 0xB0, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0xC0, 0x00, 0x00, 0xE3,
        ).map { it.toByte() }.toByteArray()
        check("daikin280_state.txt", Daikin.frame(state))
    }
}
