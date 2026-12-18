package app.pakka.eval

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A18 Step 1 (FR-EVAL-1, research 05 §Q6), with a fake battery gauge on virtual time. */
class EnergyTest {
    private fun s(t: Long, ua: Long, mv: Int = 4_000, uah: Long? = null, plugged: Boolean = false) = BatterySample(t, ua, mv, uah, 300, plugged)

    @Test
    fun blockEnergyIsVoltageTimesCurrentOverTime() {
        // 0.5 A at 4 V for 10 s = 20 J; Android's sign: discharge is negative.
        val block = (0..10).map { s(it * 1_000L, -500_000) }
        val g = Energy.gauge(block)
        assertEquals(20.0, Energy.joules(block, g), 1e-9)
        // A gauge that says discharge is positive, in mA: the same 20 J.
        val odd = (0..10).map { s(it * 1_000L, 500) }
        assertEquals(20.0, Energy.joules(odd, Energy.gauge(odd)), 1e-9)
        // The charge counter cross-check: 5,556 µAh less at 4 V is about 80 J.
        assertEquals(80.0, Energy.chargeJoules(listOf(s(0, -1, uah = 2_000_000), s(10_000, -1, uah = 1_994_444))) ?: 0.0, 0.1)
    }

    @Test
    fun theIntervalIsTheMeanPlusOrMinusTTimesSOverRootN() {
        val ci = Energy.ci95(listOf(7.0, 8.0, 7.5, 8.5, 7.2, 7.8))
        assertEquals(7.666_666, ci.mean, 1e-5)
        val sd = kotlin.math.sqrt(listOf(7.0, 8.0, 7.5, 8.5, 7.2, 7.8).sumOf { (it - ci.mean) * (it - ci.mean) } / 5)
        assertEquals(2.571 * sd / kotlin.math.sqrt(6.0), ci.half, 1e-9)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L).let { Energy.percentile(it, 50.0) }, 3L)
        assertEquals(10L, Energy.percentile((1L..10L).toList(), 95.0))
    }

    /** 0.3 A idle; each action draws 1 A more for 2 s, at 3.85 V: 7.7 J per action. */
    private class Rig(time: () -> Long) {
        var busy = false
        val probe = BatteryProbe { BatterySample(time(), if (busy) -1_300_000 else -300_000, 3_850, null, 310, plugged = false) }
    }

    @Test
    fun sixAlternatingPairsGiveJoulesPerActionWithAnInterval() = runTest {
        val r = Rig { testScheduler.currentTime }
        val order = mutableListOf<String>()
        val runner = BatteryRunner(
            probe = r.probe,
            action = { _ ->
                r.busy = true
                delay(2_000)
                r.busy = false
                2_000L
            },
            clock = { testScheduler.currentTime },
            blockMs = 60_000, actionsPerBlock = 3, settleMs = 0,
            onBlock = { order += it },
        )
        val report = runner.run()
        assertEquals(listOf("pair 1 idle", "pair 1 active", "pair 2 active", "pair 2 idle"), order.take(4), "alternating order")
        assertEquals(12, order.size)
        assertEquals(6, report.perAction.size)
        assertTrue(report.perAction.all { abs(it - 7.7) < 0.8 }, "${report.perAction}")
        assertTrue(abs(report.ci.mean - 7.7) < 0.5, "${report.ci}")
        assertEquals(2_000L, report.p50LatencyMs)
        assertEquals(18, report.actions)
        assertFalse(report.plugged)
        assertTrue(report.samples.size in 700..740, "1 Hz for 12 minutes: ${report.samples.size}")
        assertTrue("J/action" in report.summary("phone X · build Y") && "phone X · build Y" in report.summary("phone X · build Y"))
    }

    @Test
    fun aChargerMakesTheRunInvalid() = runTest {
        val probe = BatteryProbe { BatterySample(testScheduler.currentTime, 200_000, 4_200, null, 300, plugged = true) }
        val report = BatteryRunner(probe, { 1L }, clock = { testScheduler.currentTime }, pairs = 1, blockMs = 10_000, actionsPerBlock = 1, settleMs = 0).run()
        assertTrue(report.plugged)
        assertTrue("INVALID" in report.summary("x"), report.summary("x"))
    }
}
