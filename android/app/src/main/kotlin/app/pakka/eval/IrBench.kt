package app.pakka.eval

import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.PatternBudget
import app.pakka.ir.IrCap
import app.pakka.ir.IrHal
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * A4 Steps 2–3, the IR bench: one frame sent [run]'s `n` times straight to the HAL, timing each call. The return lag
 * is (return − start) − the frame's length; its median becomes the port's `returnLagNs`. The bench allows frames up
 * to the framework's 2 s, past the kernel's inferred cap, so the AC session can see whether a long frame arrives
 * (TEST_PLAN D3). The caller runs it off the main thread: each HAL call blocks for the frame's length.
 */
class IrBench(private val hal: IrHal, private val nanoTime: () -> Long = System::nanoTime) {
    data class Send(val startNs: Long, val returnNs: Long, val error: String?)

    data class Result(val frame: String, val durationUs: Long, val sends: List<Send>) {
        val errors: Int get() = sends.count { it.error != null }

        val lagsNs: List<Long> get() = sends.filter { it.error == null }.map { it.returnNs - it.startNs - durationUs * 1_000L }

        /** The middle lag (the mean of the two middle ones for an even count); null if nothing went out. */
        val medianLagNs: Long?
            get() {
                val s = lagsNs.sorted()
                if (s.isEmpty()) return null
                return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
            }

        /** One JSON line for the trace file. Times are monotonic ms; lags ms with 3 decimals. */
        fun traceLine(tapTs: Long): String {
            fun ms(ns: Long) = String.format(Locale.ROOT, "%.3f", ns / 1e6)
            val ok = sends.filter { it.error == null }
            return buildString {
                append("{\"tap_ts\":").append(tapTs).append(",\"path\":\"ir_bench\",\"frame\":\"").append(frame.filter { it.isLetterOrDigit() || it in "_ -" })
                append("\",\"duration_us\":").append(durationUs).append(",\"n\":").append(sends.size).append(",\"errors\":").append(errors)
                append(",\"error_kinds\":[").append(sends.mapNotNull { it.error }.distinct().joinToString(",") { "\"$it\"" }).append(']')
                append(",\"tx_start_ms\":[").append(ok.joinToString(",") { (it.startNs / 1_000_000).toString() }).append(']')
                append(",\"tx_return_ms\":[").append(ok.joinToString(",") { (it.returnNs / 1_000_000).toString() }).append(']')
                append(",\"lag_ms\":[").append(lagsNs.joinToString(",") { ms(it) }).append(']')
                append(",\"lag_ms_median\":").append(medianLagNs?.let { ms(it) } ?: "null").append('}')
            }
        }
    }

    suspend fun run(frame: String, p: IrPattern, n: Int, gapMs: Long = 300): Result {
        val refused = PatternBudget.check(p, hal.carrierRanges(), IrCap.FRAMEWORK_US)
        val sends = ArrayList<Send>()
        repeat(n) { i ->
            if (i > 0 && gapMs > 0) delay(gapMs)
            if (refused != null) {
                val now = nanoTime()
                sends += Send(now, now, refused)
                return@repeat
            }
            val start = nanoTime()
            val error = try {
                hal.transmit(p.carrierHz, p.timingsUs)
                null
            } catch (e: RuntimeException) {
                e.javaClass.simpleName
            }
            sends += Send(start, nanoTime(), error)
        }
        return Result(frame, p.durationUs, sends)
    }
}
