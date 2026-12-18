package app.pakka.core.ir.tv

import app.pakka.core.ir.IrPattern

/**
 * Sony SIRC, 40 kHz, 600 µs unit: a 2400 µs header, then pulse-width bits sent LSB first (1200 µs mark for a 1,
 * 600 µs for a 0, each followed by a 600 µs space). A Sony remote sends each press at least 3 times, one frame
 * every 45 ms; the TV acts only on a repeated frame, so all copies go in one pattern.
 */
object Sirc {
    private const val UNIT = 600
    private const val PERIOD_US = 45_000
    const val COPIES = 3

    /** [data] in send order, its first bit sent being the MSB (as Sony codes are usually written: power 0xA90). */
    fun frame(data: Long, nbits: Int = 12, copies: Int = COPIES): IrPattern {
        val one = IntArray(2 + 2 * nbits)
        one[0] = 4 * UNIT
        one[1] = UNIT
        for (i in 0 until nbits) {
            val bit = (data ushr (nbits - 1 - i)) and 1L == 1L
            one[2 + 2 * i] = if (bit) 2 * UNIT else UNIT
            one[3 + 2 * i] = UNIT
        }
        // The frame's last space is part of the gap; the gap pads each copy to the 45 ms period.
        val gap = PERIOD_US - one.dropLast(1).sum()
        val t = IntArray(copies * one.size - 1)
        for (c in 0 until copies) {
            one.copyInto(t, c * one.size, 0, one.size - 1)
            if (c < copies - 1) t[c * one.size + one.size - 1] = gap
        }
        return IrPattern(40_000, t)
    }

    /** SIRC-12: a 7-bit command and a 5-bit address, both LSB first on air. */
    fun encode(address: Int, command: Int): Long =
        reverseBits(((address and 0x1F) shl 7) or (command and 0x7F), 12).toLong()
}
