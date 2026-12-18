package app.pakka.core.ir.tv

import app.pakka.core.ir.IrPattern

/**
 * Philips RC6, 36 kHz, 444 µs unit: a 6-unit mark and 2-unit space, a start bit (always 1), then the bits MSB first
 * in Manchester code (a 1 is mark then space, a 0 space then mark). The 4th bit after the start bit, the trailer, is
 * double width and holds the toggle. One frame, no repeat.
 */
object Rc6 {
    private const val UNIT = 444

    /** [data]: the 3 mode bits, the trailer, then the payload; [nbits] counts them all (24 for RC6-6-20). */
    fun frame(data: Long, nbits: Int): IrPattern {
        val t = ArrayList<Int>(4 + 2 * nbits)
        fun add(mark: Boolean, us: Int) {
            // Two halves of the same level side by side are one longer mark or space.
            if (t.size % 2 == (if (mark) 1 else 0)) t[t.size - 1] += us else t.add(us)
        }
        add(true, 6 * UNIT)
        add(false, 2 * UNIT)
        add(true, UNIT)
        add(false, UNIT)
        for (i in 0 until nbits) {
            val w = if (i == 3) 2 * UNIT else UNIT
            val one = (data ushr (nbits - 1 - i)) and 1L == 1L
            add(one, w)
            add(!one, w)
        }
        if (t.size % 2 == 0) t.removeAt(t.size - 1)   // a closing space is the gap
        return IrPattern(36_000, t.toIntArray())
    }

    /** RC6 mode 6, 20-bit payload (RC6-6-20): device, sub-device and command, with the trailer [toggle]. */
    fun mode6x20(device: Int, sub: Int, command: Int, toggle: Boolean): Long =
        (0b110L shl 21) or ((if (toggle) 1L else 0L) shl 20) or
            ((device and 0xFF).toLong() shl 12) or ((sub and 0xF).toLong() shl 8) or (command and 0xFF).toLong()
}
