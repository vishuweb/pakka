package app.pakka.ir

import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.IrPort
import app.pakka.core.ir.PatternBudget
import app.pakka.core.ir.TxTiming

/**
 * The IR port on a phone (FR-AC-5). One [IrHal] call per frame, one at a time. A frame that fails [PatternBudget]
 * (carrier, odd length, at most 1,023 entries, at most [capUs]) never reaches the HAL; the exceptions the HAL is
 * documented to throw come back as `TxTiming(ok = false, error = <class>)`, never as a crash. A normal return is not
 * delivery: verification decides that.
 *
 * Times are `System.nanoTime()` (CLOCK_MONOTONIC, the clock of the mic frames' `AudioRecord.getTimestamp`), taken
 * before the call and after it returns. The frame's end is the return minus [returnLagNs] (the median overhead the
 * bench measured), and never earlier than start + the frame's length. With no lag measured yet, the end is the return.
 */
class AndroidIrPort(
    val hal: IrHal,
    val capUs: Long,
    returnLagNs: Long,
    private val nanoTime: () -> Long = System::nanoTime,
) : IrPort {
    /** Set from the bench (A4 Step 3) without a restart. */
    @Volatile
    var returnLagNs: Long = returnLagNs.coerceAtLeast(0)
        set(v) {
            field = v.coerceAtLeast(0)
        }

    private val lock = Any()

    @Volatile
    private var ranges: List<IntRange> = emptyList()

    /** Asked of the HAL until it reports some, then kept. */
    override fun carrierRanges(): List<IntRange> {
        if (ranges.isEmpty()) ranges = hal.carrierRanges()
        return ranges
    }

    override fun transmit(p: IrPattern): TxTiming = synchronized(lock) {
        val refused = PatternBudget.check(p, carrierRanges(), capUs)
        if (refused != null) {
            val now = nanoTime()
            return TxTiming(now, now, ok = false, error = refused)
        }
        val start = nanoTime()
        val error = try {
            hal.transmit(p.carrierHz, p.timingsUs)
            null
        } catch (e: IllegalArgumentException) {
            e.javaClass.simpleName
        } catch (e: IllegalStateException) {
            e.javaClass.simpleName
        } catch (e: UnsupportedOperationException) {
            e.javaClass.simpleName
        } catch (e: SecurityException) {
            e.javaClass.simpleName
        }
        val returned = nanoTime()
        if (error != null) return TxTiming(start, returned, ok = false, error = error)
        val end = maxOf(start + p.durationUs * 1_000L, returned - returnLagNs)
        TxTiming(start, end, ok = true)
    }
}
