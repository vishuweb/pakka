package app.pakka.demo

import app.pakka.core.audio.BeepEvent
import app.pakka.core.ir.IrPattern
import app.pakka.core.ir.IrPort
import app.pakka.core.ir.TxTiming
import app.pakka.dock.BeepSource

/**
 * The IR port in demo mode: frames go to the [VirtualAc], and its beeps come back from [beeps], never from the
 * real mic. [pause] blocks for the frame's length, as a real IR transmit does.
 */
class DemoIrPort(
    private val ac: VirtualAc,
    private val clock: () -> Long = System::nanoTime,
    private val pause: (Long) -> Unit = Thread::sleep,
) : IrPort, BeepSource {
    override fun carrierRanges(): List<IntRange> = listOf(30_000..60_000)

    override fun transmit(p: IrPattern): TxTiming {
        val start = clock()
        pause((p.durationUs + 999) / 1_000)
        val end = start + p.durationUs * 1_000L
        ac.receive(p, end)
        return TxTiming(start, end, ok = true)
    }

    override suspend fun beeps(afterNs: Long, windowMs: Long): List<BeepEvent> = ac.beeps(afterNs, windowMs)
}
