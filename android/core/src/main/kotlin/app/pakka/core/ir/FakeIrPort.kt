package app.pakka.core.ir

/**
 * A test double for [IrPort]. Lives in `src/main` so the app's tests can use it too.
 * Each transmit starts at the current clock, ends after the pattern duration, and the clock
 * then moves on by [returnLagNs] to model the time the call takes to return.
 */
class FakeIrPort(
    var clockNs: Long = 0,
    val returnLagNs: Long = 2_000_000,
    private val ranges: List<IntRange> = listOf(30_000..60_000),
) : IrPort {
    val sent: MutableList<IrPattern> = mutableListOf()

    override fun carrierRanges(): List<IntRange> = ranges

    override fun transmit(p: IrPattern): TxTiming {
        val start = clockNs
        val end = start + p.durationUs * 1_000L
        clockNs = end + returnLagNs
        sent += p
        return TxTiming(startNs = start, endNs = end, ok = true)
    }
}
