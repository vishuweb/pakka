package app.pakka.core.ir.tv

import app.pakka.core.ir.IrPattern

/** Header, then MSB-first bits as (mark, space) pairs, then a closing mark; no trailing gap. */
internal fun pulseDistance(
    carrierHz: Int, hdrMark: Int, hdrSpace: Int, bitMark: Int, oneSpace: Int, zeroSpace: Int, data: Long, nbits: Int,
): IrPattern {
    val t = IntArray(2 + 2 * nbits + 1)
    t[0] = hdrMark
    t[1] = hdrSpace
    for (i in 0 until nbits) {
        val one = (data ushr (nbits - 1 - i)) and 1L == 1L
        t[2 + 2 * i] = bitMark
        t[3 + 2 * i] = if (one) oneSpace else zeroSpace
    }
    t[t.size - 1] = bitMark
    return IrPattern(carrierHz, t)
}

internal fun reverseBits(v: Int, n: Int): Int {
    var r = 0
    for (i in 0 until n) if ((v ushr i) and 1 == 1) r = r or (1 shl (n - 1 - i))
    return r
}
