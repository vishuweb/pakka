package app.pakka.core.ir

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class IrPatternTest {
    private val ranges = listOf(30_000..40_000)
    private val capUs = 2_000_000L

    /** 9000, 4500, 32 x (560, 560 or 1690), 560: 67 entries, starts and ends with a mark. */
    private fun necFrame(): IntArray {
        val out = ArrayList<Int>()
        out += 9000; out += 4500
        repeat(32) { i -> out += 560; out += if (i % 2 == 0) 560 else 1690 }
        out += 560
        return out.toIntArray()
    }

    private fun check(p: IrPattern, cap: Long = capUs) = PatternBudget.check(p, ranges, cap)

    @Test fun `NEC frame with 67 entries is ok`() {
        val t = necFrame()
        assertEquals(67, t.size)
        assertNull(check(IrPattern(38_000, t)))
    }

    @Test fun `a trailing gap makes the count even and is rejected`() {
        val t = necFrame() + 40_000
        assertEquals(68, t.size)
        assertEquals("even_length", check(IrPattern(38_000, t)))
    }

    @Test fun `empty pattern`() = assertEquals("empty", check(IrPattern(38_000, IntArray(0))))

    @Test fun `a zero entry is not positive`() {
        val t = necFrame().also { it[10] = 0 }
        assertEquals("non_positive", check(IrPattern(38_000, t)))
    }

    @Test fun `1025 entries is too many`() {
        val t = IntArray(1_025) { 100 }
        assertEquals("too_many_entries", check(IrPattern(38_000, t)))
    }

    @Test fun `carrier outside every range`() =
        assertEquals("carrier", check(IrPattern(56_000, necFrame())))

    @Test fun `pattern longer than the cap`() {
        val t = intArrayOf(1_000_000, 100_000, 1_000_000)   // 2.1 s, odd count
        assertEquals("too_long", check(IrPattern(38_000, t)))
    }

    @Test fun `first failing rule wins in the documented order`() {
        // empty beats everything; even length beats a zero entry
        assertEquals("even_length", check(IrPattern(56_000, intArrayOf(0, 100))))
    }

    @Test fun `patterns with equal contents are equal`() {
        val a = IrPattern(38_000, necFrame())
        val b = IrPattern(38_000, necFrame())
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, IrPattern(36_000, necFrame()))
        assertNotEquals(a, IrPattern(38_000, necFrame().also { it[0] = 1 }))
    }

    @Test fun `duration is the sum of the entries`() =
        assertEquals(3L, IrPattern(38_000, intArrayOf(1, 1, 1)).durationUs)

    @Test fun `fake port advances its clock by the duration plus the return lag and records the pattern`() {
        val port = FakeIrPort(clockNs = 1_000, returnLagNs = 2_000_000)
        val p = IrPattern(38_000, intArrayOf(1_000, 500, 1_000))   // 2.5 ms
        val tx = port.transmit(p)
        assertEquals(1_000L, tx.startNs)
        assertEquals(1_000L + 2_500_000L, tx.endNs)
        assertEquals(true, tx.ok)
        assertEquals(1_000L + 2_500_000L + 2_000_000L, port.clockNs)
        assertEquals(listOf(p), port.sent)
    }
}
