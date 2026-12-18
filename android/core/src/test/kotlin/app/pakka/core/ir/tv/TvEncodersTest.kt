package app.pakka.core.ir.tv

import app.pakka.core.ir.IrTestData.bits
import app.pakka.core.ir.IrTestData.golden
import app.pakka.core.ir.IrTestData.msbValue
import app.pakka.core.ir.PatternBudget
import kotlin.test.Test
import kotlin.test.assertEquals

/** Plan 1 C3 Step 4, NEC and Samsung32 now (the 18 Dec TV check). */
class TvEncodersTest {
    private fun value(p: app.pakka.core.ir.IrPattern) = msbValue(bits(p.timingsUs, 2, 32, 1000))

    /** ir_NEC_test.cpp, TestSendNEC.SendDataOnly: sendNEC(0xAA00FF55), exact µs. */
    @Test
    fun lgAndSamsungHaveDiscretePowerCodes() {
        TvEncoders.all.forEach { assertEquals(true, it.discretePower, it.id) }
    }

    @Test
    fun necGoldenTimings() {
        assertEquals(golden("nec_aa00ff55.txt"), Nec.frame(0xAA00FF55L))
    }

    /** ir_Samsung_test.cpp, TestSendSamsung.SendDataOnly: sendSAMSUNG(0xE0E09966), exact µs. */
    @Test
    fun samsungGoldenTimings() {
        assertEquals(golden("samsung_e0e09966.txt"), Samsung32.frame(0xE0E09966L))
    }

    /** ir_NEC_test.cpp, TestDecodeNEC (encodeNEC(0x1, 0x2)) and TestEncodeNEC (extended 0x159, 0x16). */
    @Test
    fun necEncoding() {
        assertEquals(0x807F40BFL, Nec.encode(0x1, 0x2))
        assertEquals(0x9A806897L, Nec.encode(0x159, 0x16))
        assertEquals(Nec.encode(0x1, 0x2), Nec.encode(0x1, 0xF02))
    }

    /** ir_Samsung_test.cpp, TestDecodeSamsung: encodeSAMSUNG(0x07, 0x99) = 0xE0E09966. */
    @Test
    fun samsungEncoding() {
        assertEquals(0xE0E09966L, Samsung32.encode(0x07, 0x99))
    }

    @Test
    fun lgTvDiscretePower() {
        assertEquals(0x20DF23DCL, value(LgTv.power(true)))
        assertEquals(0x20DFA35CL, value(LgTv.power(false)))
        assertEquals(0x20DF10EFL, value(LgTv.power(null)))
        assertEquals(0x20DF40BFL, value(LgTv.key(TvKey.VOL_UP)))
        assertEquals(0x20DFC03FL, value(LgTv.key(TvKey.VOL_DOWN)))
        assertEquals(0x20DF8877L, value(LgTv.key(TvKey.DIGIT_1)))
        assertEquals(0x20DF08F7L, value(LgTv.key(TvKey.DIGIT_0)))
    }

    @Test
    fun samsungTvDiscretePower() {
        assertEquals(0xE0E09966L, value(SamsungTv.power(true)))
        assertEquals(0xE0E019E6L, value(SamsungTv.power(false)))
        assertEquals(0xE0E040BFL, value(SamsungTv.power(null)))
        assertEquals(0xE0E0E01FL, value(SamsungTv.key(TvKey.VOL_UP)))
        assertEquals(0xE0E0D02FL, value(SamsungTv.key(TvKey.VOL_DOWN)))
        assertEquals(0xE0E020DFL, value(SamsungTv.key(TvKey.DIGIT_1)))
        assertEquals(0xE0E08877L, value(SamsungTv.key(TvKey.DIGIT_0)))
    }

    @Test
    fun everyTvFramePassesTheBudget() {
        val carriers = mapOf("LG_TV" to 38_000, "SAMSUNG_TV" to 38_000, "SONY_TV" to 40_000)
        assertEquals(carriers.keys.toList(), TvEncoders.all.map { it.id })
        for (tv in TvEncoders.all) {
            val frames = listOf(true, false, null).map { tv.power(it) } + TvKey.entries.map { tv.key(it) }
            for (f in frames) {
                assertEquals(carriers[tv.id], f.carrierHz)
                assertEquals(if (tv.id == "SONY_TV") 3 * 26 - 1 else 67, f.timingsUs.size, tv.id)
                assertEquals(null, PatternBudget.check(f, listOf(30_000..60_000), 200_000))
            }
            assertEquals(frames.size, frames.toSet().size, "${tv.id}: every key has its own code")
        }
    }

    @Test
    fun everyBoxFramePassesTheBudget() {
        assertEquals(listOf("TATA_PLAY"), StbEncoders.all.map { it.id })
        for (box in StbEncoders.all) {
            val frames = listOf(box.power(null)) + TvKey.entries.filter { it != TvKey.INPUT }.map { box.key(it) }
            for (f in frames) {
                assertEquals(36_000, f.carrierHz)
                assertEquals(null, PatternBudget.check(f, listOf(30_000..60_000), 200_000))
            }
        }
    }
}
