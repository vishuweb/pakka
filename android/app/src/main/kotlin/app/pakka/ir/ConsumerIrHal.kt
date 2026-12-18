package app.pakka.ir

import android.content.Context
import android.hardware.ConsumerIrManager

/** The real emitter. Needs `TRANSMIT_IR` (a normal permission, granted at install). */
class ConsumerIrHal(context: Context) : IrHal {
    private val manager: ConsumerIrManager? = context.getSystemService(ConsumerIrManager::class.java)

    override fun hasEmitter(): Boolean = manager?.hasIrEmitter() == true

    override fun carrierRanges(): List<IntRange> = try {
        manager?.carrierFrequencies?.map { it.minFrequency..it.maxFrequency }.orEmpty()
    } catch (e: RuntimeException) {
        emptyList()
    }

    override fun transmit(hz: Int, pattern: IntArray) {
        val m = manager ?: throw UnsupportedOperationException("no IR emitter")
        m.transmit(hz, pattern)
    }
}
