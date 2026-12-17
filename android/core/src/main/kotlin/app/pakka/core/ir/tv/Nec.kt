package app.pakka.core.ir.tv

import app.pakka.core.ir.IrPattern

/**
 * NEC and NEC-extended, 38 kHz, 560 µs tick (timings as IRremoteESP8266 `sendNEC`). One frame,
 * no repeat code.
 */
object Nec {
    private const val TICK = 560

    fun frame(data: Long, nbits: Int = 32): IrPattern =
        pulseDistance(38_000, 16 * TICK, 8 * TICK, TICK, 3 * TICK, TICK, data, nbits)

    /** Address and command (LSB first on air) into the 32-bit value; an address above 0xFF is extended NEC. */
    fun encode(address: Int, command: Int): Long {
        val c = reverseBits(command and 0xFF, 8)
        val cmd = (c shl 8) or (c xor 0xFF)
        return if (address > 0xFF) {
            (reverseBits(address and 0xFFFF, 16).toLong() shl 16) or cmd.toLong()
        } else {
            val a = reverseBits(address, 8)
            (a.toLong() shl 24) or ((a xor 0xFF).toLong() shl 16) or cmd.toLong()
        }
    }
}
