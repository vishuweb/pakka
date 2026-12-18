package app.pakka.eval

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

/** One reading of the battery gauge: `CURRENT_NOW` (µA, or mA on some phones), voltage, charge counter, temperature. */
data class BatterySample(val tMs: Long, val currentUa: Long?, val voltageMv: Int?, val chargeUah: Long?, val tempDeciC: Int?, val plugged: Boolean)

/** Research 05 §Q6: block energy E = Σ V·I·Δt; J/action per pair = (E_active − P_idle·T_active) / N; mean ± t·s/√n. */
object Energy {
    /** How to turn the gauge's number into discharge µA: gauges disagree on the sign, and some report mA. */
    data class Gauge(val sign: Int, val scale: Long) {
        fun dischargeUa(raw: Long) = sign * raw * scale
        override fun toString() = (if (sign < 0) "discharge negative" else "discharge positive") + if (scale == 1L) ", µA" else ", mA (×1000)"
    }

    /** From the block's median reading taken on battery: a phone draws well over 10 mA, so a smaller number is mA. */
    fun gauge(samples: List<BatterySample>): Gauge {
        val c = samples.mapNotNull { it.currentUa }.sorted()
        if (c.isEmpty()) return Gauge(-1, 1)
        val median = c[c.size / 2]
        return Gauge(if (median > 0) 1 else -1, if (abs(median) < 10_000) 1_000 else 1)
    }

    fun joules(samples: List<BatterySample>, g: Gauge): Double {
        var e = 0.0
        for (i in 0 until samples.size - 1) {
            val a = samples[i]
            val dt = (samples[i + 1].tMs - a.tMs) / 1000.0
            val ua = a.currentUa ?: continue
            val mv = a.voltageMv ?: continue
            e += mv / 1000.0 * g.dischargeUa(ua) / 1e6 * dt
        }
        return e
    }

    /** The charge counter's drop × the mean voltage (the cross-check); null without counter readings. */
    fun chargeJoules(samples: List<BatterySample>): Double? {
        val q = samples.filter { it.chargeUah != null }
        if (q.size < 2) return null
        val v = samples.mapNotNull { it.voltageMv }.average().takeIf { !it.isNaN() } ?: return null
        val dUah = q.first().chargeUah!! - q.last().chargeUah!!
        return dUah * 3.6e-3 * v / 1000.0
    }

    data class Interval(val mean: Double, val half: Double, val n: Int) {
        override fun toString() = String.format(Locale.ROOT, "%.2f ± %.2f (n=%d, 95%%)", mean, half, n)
    }

    private val T975 = doubleArrayOf(Double.NaN, 12.706, 4.303, 3.182, 2.776, 2.571, 2.447, 2.365, 2.306, 2.262, 2.228)

    fun ci95(xs: List<Double>): Interval {
        val n = xs.size
        val mean = xs.average()
        if (n < 2) return Interval(mean, Double.NaN, n)
        val s = sqrt(xs.sumOf { (it - mean) * (it - mean) } / (n - 1))
        val t = if (n - 1 < T975.size) T975[n - 1] else 1.96
        return Interval(mean, t * s / sqrt(n.toDouble()), n)
    }

    /** Nearest rank. */
    fun percentile(xs: List<Long>, p: Double): Long? {
        if (xs.isEmpty()) return null
        val s = xs.sorted()
        return s[(ceil(p / 100.0 * s.size).toInt() - 1).coerceIn(0, s.size - 1)]
    }
}

fun interface BatteryProbe {
    fun sample(): BatterySample
}

/**
 * A18 Step 1 (FR-EVAL-1): [pairs] pairs of idle and active blocks of [blockMs], in alternating order (idle first in odd
 * pairs, active first in even ones), the gauge read every [sampleMs]; each active block runs [actionsPerBlock]
 * actions spread over it. Run it on battery, 40–80 %, airplane mode, fixed brightness; [settleMs] waits first.
 */
class BatteryRunner(
    private val probe: BatteryProbe,
    private val action: suspend (Int) -> Long?,
    private val clock: () -> Long,
    private val pairs: Int = 6,
    private val blockMs: Long = 300_000,
    private val actionsPerBlock: Int = 10,
    private val sampleMs: Long = 1_000,
    private val settleMs: Long = 600_000,
    private val onBlock: (String) -> Unit = {},
) {
    data class Block(val pair: Int, val active: Boolean, val samples: List<BatterySample>, val latencies: List<Long?>) {
        val ms: Long get() = if (samples.size < 2) 0 else samples.last().tMs - samples.first().tMs
    }

    class Report(val blocks: List<Block>, val gauge: Energy.Gauge) {
        val samples: List<BatterySample> get() = blocks.flatMap { it.samples }
        val plugged: Boolean get() = samples.any { it.plugged }
        val actions: Int get() = blocks.filter { it.active }.sumOf { it.latencies.size }

        /** J per action for each pair. */
        val perAction: List<Double>
            get() = blocks.groupBy { it.pair }.values.mapNotNull { b ->
                val idle = b.firstOrNull { !it.active } ?: return@mapNotNull null
                val act = b.firstOrNull { it.active } ?: return@mapNotNull null
                if (idle.ms == 0L || act.latencies.isEmpty()) return@mapNotNull null
                val pIdle = Energy.joules(idle.samples, gauge) / (idle.ms / 1000.0)
                (Energy.joules(act.samples, gauge) - pIdle * act.ms / 1000.0) / act.latencies.size
            }
        val ci: Energy.Interval get() = Energy.ci95(perAction)
        private val latencies: List<Long> get() = blocks.flatMap { it.latencies }.filterNotNull()
        val p50LatencyMs: Long? get() = Energy.percentile(latencies, 50.0)
        val p95LatencyMs: Long? get() = Energy.percentile(latencies, 95.0)
        val tempRiseC: Double?
            get() {
                val t = samples.mapNotNull { it.tempDeciC }
                return if (t.isEmpty()) null else (t.max() - t.first()) / 10.0
            }

        fun summary(header: String): String = buildString {
            append(header).append('\n')
            if (plugged) append("INVALID: the phone was on a charger during the run; measure on battery.\n")
            append("gauge: $gauge\n")
            append("J/action: $ci; per pair ").append(perAction.joinToString(", ") { String.format(Locale.ROOT, "%.2f", it) }).append('\n')
            append("actions: $actions, failed ${blocks.flatMap { it.latencies }.count { it == null }}; latency p50 ${p50LatencyMs ?: "-"} ms, p95 ${p95LatencyMs ?: "-"} ms\n")
            append("temperature rise: ${tempRiseC?.let { String.format(Locale.ROOT, "%.1f °C", it) } ?: "-"}\n")
            for (b in blocks) {
                val e = Energy.joules(b.samples, gauge)
                val q = Energy.chargeJoules(b.samples)
                append(String.format(Locale.ROOT, "pair %d %s: %.1f J over %.0f s", b.pair, if (b.active) "active" else "idle", e, b.ms / 1000.0))
                append(if (q != null) String.format(Locale.ROOT, " (charge counter: %.1f J)", q) else "").append('\n')
            }
        }

        fun csv(): String = buildString {
            append("t_ms,pair,block,current_raw,voltage_mv,charge_uah,temp_c,plugged\n")
            for (b in blocks) for (s in b.samples) {
                append("${s.tMs},${b.pair},${if (b.active) "active" else "idle"},${s.currentUa ?: ""},${s.voltageMv ?: ""},${s.chargeUah ?: ""},")
                append("${s.tempDeciC?.let { it / 10.0 } ?: ""},${s.plugged}\n")
            }
        }
    }

    suspend fun run(): Report {
        if (settleMs > 0) {
            onBlock("settling")
            delay(settleMs)
        }
        val blocks = ArrayList<Block>()
        var n = 0
        for (p in 1..pairs) {
            val order = if (p % 2 == 1) listOf(false, true) else listOf(true, false)
            for (active in order) {
                onBlock("pair $p ${if (active) "active" else "idle"}")
                val samples = ArrayList<BatterySample>()
                val latencies = ArrayList<Long?>()
                val start = clock()
                coroutineScope {
                    val sampler = launch {
                        while (true) {
                            samples += probe.sample()
                            delay(sampleMs)
                        }
                    }
                    if (active) {
                        for (i in 0 until actionsPerBlock) {
                            val at = start + i * blockMs / actionsPerBlock
                            val wait = at - clock()
                            if (wait > 0) delay(wait)
                            latencies += runCatching { action(n++) }.getOrNull()
                        }
                    }
                    val left = start + blockMs - clock()
                    if (left > 0) delay(left)
                    samples += probe.sample()
                    sampler.cancel()
                }
                blocks += Block(p, active, samples, latencies)
            }
        }
        return Report(blocks, Energy.gauge(blocks.flatMap { it.samples }))
    }
}
