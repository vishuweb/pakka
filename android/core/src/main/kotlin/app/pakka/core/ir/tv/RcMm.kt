package app.pakka.core.ir.tv

import app.pakka.core.ir.IrPattern

/**
 * Philips RC-MM, 36 kHz: a 416 µs mark and 277 µs space, then 2-bit symbols MSB first, each a 166 µs mark and a
 * space of 277, 444, 611 or 777 µs for 00, 01, 10 or 11, then a closing 166 µs mark. Airtel DTH uses it (research
 * 02 §2.5); its key codes aren't known yet, so no device uses this until a box's codes are captured. The 166 µs
 * marks are 6 carrier cycles: whether a phone's emitter can make them is a device check.
 */
object RcMm {
    private val SPACES = intArrayOf(277, 444, 611, 777)

    fun frame(data: Long, nbits: Int = 24): IrPattern {
        require(nbits % 2 == 0 && nbits in 12..32) { "RC-MM sends 12, 24 or 32 bits" }
        val n = nbits / 2
        val t = IntArray(2 + 2 * n + 1)
        t[0] = 416
        t[1] = 277
        for (i in 0 until n) {
            t[2 + 2 * i] = MARK
            t[3 + 2 * i] = SPACES[((data ushr (nbits - 2 - 2 * i)) and 3L).toInt()]
        }
        t[t.size - 1] = MARK
        return IrPattern(36_000, t)
    }

    private const val MARK = 166
}
