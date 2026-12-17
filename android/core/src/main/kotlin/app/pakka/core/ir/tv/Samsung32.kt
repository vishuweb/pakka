package app.pakka.core.ir.tv

import app.pakka.core.ir.IrPattern

/** Samsung32, 38 kHz, 560 µs tick (timings as IRremoteESP8266 `sendSAMSUNG`). One frame, no repeat. */
object Samsung32 {
    private const val TICK = 560

    fun frame(data: Long): IrPattern = pulseDistance(38_000, 8 * TICK, 8 * TICK, TICK, 3 * TICK, TICK, data, 32)

    /** Customer code twice, then command and its inverse, each LSB first on air. */
    fun encode(customer: Int, command: Int): Long {
        val cu = reverseBits(customer and 0xFF, 8).toLong()
        val co = reverseBits(command and 0xFF, 8).toLong()
        return (cu shl 24) or (cu shl 16) or (co shl 8) or (co xor 0xFF)
    }
}
