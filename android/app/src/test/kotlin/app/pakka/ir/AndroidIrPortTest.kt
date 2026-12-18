package app.pakka.ir

import app.pakka.core.ir.Encoders
import app.pakka.eval.IrBench
import app.pakka.core.ir.IrPattern
import app.pakka.core.model.AcState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A HAL on a fake monotonic clock: a transmit takes the pattern's length plus [lagNs], as LIRC's blocking write does. */
internal class FakeHal(
    var clockNs: Long = 1_000_000_000L,
    var lagNs: Long = 3_000_000,
    var ranges: List<IntRange> = listOf(30_000..60_000),
    var emitter: Boolean = true,
) : IrHal {
    val calls = ArrayList<Pair<Int, IntArray>>()
    var rangeCalls = 0
    var throwing: RuntimeException? = null

    override fun hasEmitter() = emitter

    override fun carrierRanges(): List<IntRange> {
        rangeCalls++
        return ranges
    }

    override fun transmit(hz: Int, pattern: IntArray) {
        calls += hz to pattern
        throwing?.let { throw it }
        clockNs += pattern.sumOf { it.toLong() } * 1_000L + lagNs
    }
}

class AndroidIrPortTest {
    private val nec = IrPattern(38_000, intArrayOf(9_000, 4_500, 560, 560, 560, 1_690, 560))   // 7 entries, 17.43 ms

    private fun port(hal: FakeHal, capUs: Long = 500_000, lagNs: Long = 3_000_000) =
        AndroidIrPort(hal, capUs, lagNs, nanoTime = { hal.clockNs })

    @Test
    fun eachDocumentedExceptionIsAFailedSendNeverACrash() {
        for (e in listOf(IllegalArgumentException("x"), IllegalStateException("x"), UnsupportedOperationException("x"), SecurityException("x"))) {
            val hal = FakeHal().apply { throwing = e }
            val t = port(hal).transmit(nec)
            assertFalse(t.ok)
            assertEquals(e.javaClass.simpleName, t.error)
            assertEquals(1, hal.calls.size)
        }
    }

    @Test
    fun aPatternThatFailsTheBudgetNeverReachesTheHal() {
        val hal = FakeHal()
        val p = port(hal, capUs = 10_000)
        assertEquals("too_long", p.transmit(nec).error)
        assertEquals("carrier", port(hal).transmit(IrPattern(20_000, nec.timingsUs)).error)
        assertEquals("even_length", port(hal).transmit(IrPattern(38_000, intArrayOf(9_000, 4_500))).error)
        assertEquals("empty", port(hal).transmit(IrPattern(38_000, IntArray(0))).error)
        assertTrue(hal.calls.isEmpty())
    }

    @Test
    fun oneHalCallPerFrameWithTheFramesOwnCarrierAndTimings() {
        val hal = FakeHal()
        val p = port(hal)
        val frame = Encoders.byId("LG").encode(AcState.COMFORT)
        assertTrue(p.transmit(frame).ok)
        assertTrue(p.transmit(nec).ok)
        assertEquals(2, hal.calls.size)
        assertEquals(frame.carrierHz, hal.calls[0].first)
        assertTrue(frame.timingsUs.contentEquals(hal.calls[0].second))
        assertTrue(nec.timingsUs.contentEquals(hal.calls[1].second))
    }

    @Test
    fun theEndIsTheReturnMinusTheMeasuredLagAndNeverBeforeTheFrameCouldEnd() {
        val hal = FakeHal(lagNs = 3_000_000)
        val t = port(hal, lagNs = 3_000_000).transmit(nec)
        assertEquals(nec.durationUs * 1_000L, t.endNs - t.startNs)
        assertEquals(hal.clockNs - 3_000_000, t.endNs)
        // A slow call (lag 40 ms against 3 ms measured): the extra time is counted before the end.
        hal.lagNs = 40_000_000
        val slow = port(hal, lagNs = 3_000_000).transmit(nec)
        assertEquals(hal.clockNs - 3_000_000, slow.endNs)
        // A lag set too high never puts the end before start + duration.
        hal.lagNs = 1_000_000
        val early = port(hal, lagNs = 50_000_000).transmit(nec)
        assertEquals(early.startNs + nec.durationUs * 1_000L, early.endNs)
        // No lag measured yet: the end is the return.
        val raw = port(hal, lagNs = 0).transmit(nec)
        assertEquals(hal.clockNs, raw.endNs)
    }

    @Test
    fun carrierRangesComeFromTheHalAndAreAskedOnceWhenKnown() {
        val hal = FakeHal(ranges = listOf(30_000..40_000, 56_000..57_000))
        val p = port(hal)
        assertEquals(listOf(30_000..40_000, 56_000..57_000), p.carrierRanges())
        p.carrierRanges()
        p.transmit(nec)
        assertEquals(1, hal.rangeCalls)
    }

    @Test
    fun aHalThatReportsNoCarriersRefusesEveryFrameAndAsksAgainLater() {
        val hal = FakeHal(ranges = emptyList())
        val p = port(hal)
        assertEquals("carrier", p.transmit(nec).error)
        assertTrue(hal.calls.isEmpty())
        hal.ranges = listOf(30_000..60_000)
        assertTrue(p.transmit(nec).ok)
    }

    @Test
    fun theKernelVersionGivesTheInferredLongestFrame() {
        assertEquals(500_000, IrCap.inferUs("6.1.75-android14-11-g2c1d"))
        assertEquals(500_000, IrCap.inferUs("6.6.30-android15-8-gabc"))
        assertEquals(1_000_000, IrCap.inferUs("6.12.23-android16-5-g123"))
        assertEquals(1_000_000, IrCap.inferUs("6.18.2-android17-0-g9"))
        assertEquals(1_000_000, IrCap.inferUs("7.1.0"))
        assertEquals(500_000, IrCap.inferUs("7.0.3"))
        assertEquals(500_000, IrCap.inferUs("5.10.198-android12-9"))
        assertEquals(500_000, IrCap.inferUs(""))
        assertEquals(500_000, IrCap.inferUs(null))
        assertEquals(500_000, IrCap.inferUs("garbage"))
    }

    @Test
    fun everyAcFamilyFitsTheSmallerCapSoNoneIsSkippedOnAnOldKernel() {
        assertEquals(Encoders.sweepable(Long.MAX_VALUE).map { it.id }, Encoders.sweepable(500_000).map { it.id })
    }

    @Test
    fun theBenchMeasuresTheReturnLagAndItsMedian() = kotlinx.coroutines.test.runTest {
        val hal = FakeHal(lagNs = 3_000_000)
        val r = IrBench(hal, nanoTime = { hal.clockNs }).run("NEC", nec, n = 5, gapMs = 200)
        assertEquals(5, hal.calls.size)
        assertEquals(List(5) { 3_000_000L }, r.lagsNs)
        assertEquals(3_000_000L, r.medianLagNs)
        assertEquals(0, r.errors)
        val line = r.traceLine(tapTs = 1_766_000_000_000L)
        assertTrue("\"path\":\"ir_bench\"" in line && "\"frame\":\"NEC\"" in line && "\"lag_ms_median\":3.000" in line, line)
    }

    @Test
    fun theBenchCountsFailedSendsAndLeavesThemOutOfTheLag() = kotlinx.coroutines.test.runTest {
        val hal = object : IrHal {
            var clockNs = 0L
            var n = 0
            override fun hasEmitter() = true
            override fun carrierRanges() = listOf(30_000..60_000)
            override fun transmit(hz: Int, pattern: IntArray) {
                n++
                if (n == 2) throw IllegalStateException("busy")
                clockNs += pattern.sumOf { it.toLong() } * 1_000L + n * 1_000_000L
            }
        }
        val r = IrBench(hal, nanoTime = { hal.clockNs }).run("NEC", nec, n = 4, gapMs = 0)
        assertEquals(1, r.errors)
        assertEquals(listOf(1_000_000L, 3_000_000L, 4_000_000L), r.lagsNs)
        assertEquals(3_000_000L, r.medianLagNs)
        assertTrue("\"errors\":1" in r.traceLine(0), r.traceLine(0))
    }

    @Test
    fun theBenchRefusesWhatTheFrameworkWouldAndTriesLongFramesUpToTwoSeconds() = kotlinx.coroutines.test.runTest {
        val hal = FakeHal()
        val long = IrPattern(38_000, intArrayOf(600_000, 100, 600_000))   // 1.2 s: over any kernel's cap, under the framework's
        val r = IrBench(hal, nanoTime = { hal.clockNs }).run("long", long, n = 1, gapMs = 0)
        assertEquals(1, hal.calls.size)
        assertEquals(0, r.errors)
        val tooLong = IrPattern(38_000, intArrayOf(1_500_000, 100, 600_000))
        val refused = IrBench(hal, nanoTime = { hal.clockNs }).run("too long", tooLong, n = 2, gapMs = 0)
        assertEquals(1, hal.calls.size)
        assertEquals(2, refused.errors)
        assertNull(refused.medianLagNs)
    }
}
