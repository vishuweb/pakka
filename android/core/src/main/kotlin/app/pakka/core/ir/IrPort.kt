package app.pakka.core.ir

/** Implemented by the Android IR adapter and by [FakeIrPort] in tests. */
interface IrPort {
    fun carrierRanges(): List<IntRange>

    /** Blocks until sent. Returns monotonic start and end times in ns. */
    fun transmit(p: IrPattern): TxTiming
}

data class TxTiming(val startNs: Long, val endNs: Long, val ok: Boolean, val error: String? = null)
