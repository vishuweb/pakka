package app.pakka.core.ir.tv

import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.IrTestData.golden
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Plan 1 C3 Step 4, the rest: Sony SIRC, RC6 with its toggle, RC-MM; and the Sony TV and Tata Play box. */
class ProtocolsTest {
    /** A SIRC frame's bits, read from its marks (1200 µs = 1), in send order. */
    private fun sircValue(p: IrPattern, nbits: Int = 12): Long =
        (0 until nbits).fold(0L) { acc, i -> (acc shl 1) or (if (p.timingsUs[2 + 2 * i] > 900) 1L else 0L) }

    /** An RC6 frame back to its bits (start bit first), one half-unit (444 µs) at a time. */
    private fun rc6Bits(p: IrPattern, nbits: Int): Long {
        val halves = ArrayList<Boolean>()
        p.timingsUs.forEachIndexed { i, us -> repeat(us / 444) { halves += i % 2 == 0 } }
        var pos = 8   // past the 6-unit mark and 2-unit space
        var v = 0L
        for (i in 0 until nbits + 1) {
            val w = if (i == 4) 2 else 1   // the trailer is the 4th bit after the start bit
            v = (v shl 1) or (if (halves.getOrElse(pos) { false }) 1L else 0L)
            pos += 2 * w
        }
        return v
    }

    /** ir_Sony_test.cpp, TestSendSony.SendDataOnly: sendSony(0xA90, 12), three copies, exact µs. */
    @Test
    fun sircGoldenTimings() {
        assertEquals(golden("sony_a90.txt"), Sirc.frame(0xA90L))
        assertEquals(40_000, Sirc.frame(0xA90L).carrierHz)
    }

    /** ir_Sony_test.cpp, TestEncodeSony: encodeSony(12, command 21, address 1) = 0xA90. */
    @Test
    fun sircEncoding() {
        assertEquals(0xA90L, Sirc.encode(1, 21))
        assertEquals(0xFFFL, Sirc.encode(0x1F, 0x7F))
        assertEquals(0L, Sirc.encode(0, 0))
    }

    /** Research 02 §2.5: Sony TVs have discrete power, 0x750 on and 0xF50 off. */
    @Test
    fun sonyTvCodes() {
        assertTrue(SonyTv.discretePower)
        assertEquals(0x750L, sircValue(SonyTv.power(true)))
        assertEquals(0xF50L, sircValue(SonyTv.power(false)))
        assertEquals(0xA90L, sircValue(SonyTv.power(null)))
        assertEquals(0x490L, sircValue(SonyTv.key(TvKey.VOL_UP)))
        assertEquals(0xC90L, sircValue(SonyTv.key(TvKey.VOL_DOWN)))
        assertEquals(0x290L, sircValue(SonyTv.key(TvKey.MUTE)))
        assertEquals(0xA50L, sircValue(SonyTv.key(TvKey.INPUT)))
        assertEquals(0x010L, sircValue(SonyTv.key(TvKey.DIGIT_1)))
        assertEquals(0x810L, sircValue(SonyTv.key(TvKey.DIGIT_2)))
        assertEquals(0x910L, sircValue(SonyTv.key(TvKey.DIGIT_0)))
        assertTrue(SonyTv in TvEncoders.all)
        assertEquals(SonyTv, TvEncoders.byId("SONY_TV"))
    }

    /** ir_RC5_RC6_test.cpp, TestSendRC6.SendMode0DataOnly (0x15555) and Send36BitDataOnly (0xC800F740C), exact µs. */
    @Test
    fun rc6GoldenTimings() {
        assertEquals(golden("rc6_15555.txt"), Rc6.frame(0x15555L, 20))
        assertEquals(golden("rc6_c800f740c.txt"), Rc6.frame(0xC800F740CL, 36))
    }

    /**
     * The Tata Play box (research 02 §2.5, the 2017 LIRC config): LIRC writes RC6 bits inverted, start bit included,
     * as pre_data 0x1FFF (16 bits) and a 9-bit code. Inverted, power 0x1F3 is start 1, mode 6, command 0x0C.
     */
    @Test
    fun tataPlayCodesMatchTheLircConfig() {
        fun lirc(code: Int) = ((0x1FFFL shl 9) or code.toLong()).inv() and 0x1FFFFFFL
        fun sent(p: IrPattern) = rc6Bits(p, 24) and 0x1EFFFFFL   // the trailer (toggle) aside
        val box = StbEncoders.byId("TATA_PLAY")
        assertFalse(box.discretePower, "its power is a toggle")
        assertEquals(lirc(0x1F3) and 0x1EFFFFFL, sent(box.power(null)))
        assertEquals(lirc(0x1EF) and 0x1EFFFFFL, sent(box.key(TvKey.VOL_UP)))
        assertEquals(lirc(0x1EE) and 0x1EFFFFFL, sent(box.key(TvKey.VOL_DOWN)))
        assertEquals(lirc(0x1F2) and 0x1EFFFFFL, sent(box.key(TvKey.MUTE)))
        assertEquals(lirc(0x1FF) and 0x1EFFFFFL, sent(box.key(TvKey.DIGIT_0)))
        assertEquals(lirc(0x1FE) and 0x1EFFFFFL, sent(box.key(TvKey.DIGIT_1)))
        assertEquals(lirc(0x1F6) and 0x1EFFFFFL, sent(box.key(TvKey.DIGIT_9)))
        assertEquals(36_000, box.power(null).carrierHz)
    }

    /** Research 02 §2.5: the trailer bit flips on each new press, so two presses of one key are two presses. */
    @Test
    fun rc6FlipsItsToggleOnEachPress() {
        val box = Rc6Box("T", device = 0, sub = 0, powerCommand = 0x0C, keys = mapOf(TvKey.DIGIT_1 to 0x01))
        val a = box.key(TvKey.DIGIT_1)
        val b = box.key(TvKey.DIGIT_1)
        val c = box.key(TvKey.DIGIT_1)
        assertNotEquals(a, b)
        assertEquals(a, c)
        assertEquals(1L, (rc6Bits(a, 24) xor rc6Bits(b, 24)) shr 20, "only the trailer differs")
        assertEquals(Rc6.mode6x20(0, 0, 0x01, toggle = true), rc6Bits(a, 24) and 0xFFFFFFL, "the first press has the toggle set")
    }

    @Test
    fun aBoxKeyWithNoKnownCodeIsRefused() {
        val r = runCatching { StbEncoders.byId("TATA_PLAY").key(TvKey.INPUT) }
        assertTrue(r.isFailure, "no code was published for the box's input key")
    }

    /** ir_RCMM_test.cpp, TestSendRCMM.SendDataOnly: sendRCMM(0xe0a600) and (0x28e0a600, 32), exact µs. */
    @Test
    fun rcmmGoldenTimings() {
        assertEquals(golden("rcmm_e0a600.txt"), RcMm.frame(0xE0A600L))
        assertEquals(golden("rcmm_28e0a600.txt"), RcMm.frame(0x28E0A600L, 32))
    }
}
