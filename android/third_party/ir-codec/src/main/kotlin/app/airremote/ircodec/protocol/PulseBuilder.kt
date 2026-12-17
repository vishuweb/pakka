// SPDX-License-Identifier: LGPL-2.1-only
//
// Port of the timing generation in IRremoteESP8266 `IRsend::sendGeneric()` and
// `IRsend::sendData()` (src/IRsend.cpp) and `sumBytes()` (src/IRutils.cpp), v2.9.0.
// Copyright 2009 Ken Shirriff
// Copyright 2015 Mark Szabo
// Copyright 2017,2019 David Conran (IRsend.cpp)
// Copyright 2017-2021 David Conran (IRutils.cpp, sumBytes)
// Modified 2026 by AirRemote contributors: emits a microsecond IntArray instead of driving
// a GPIO, merging adjacent marks or spaces the same way the library's IRsendTest does.
package app.airremote.ircodec.protocol

internal class PulseBuilder {
    private val out = ArrayList<Int>(640)

    fun mark(micros: Int) = append(micros, isMark = true)

    fun space(micros: Int) = append(micros, isMark = false)

    private fun append(micros: Int, isMark: Boolean) {
        if (micros <= 0) return
        val lastIsMark = out.size % 2 == 1
        when {
            out.isEmpty() && !isMark -> return

            // A leading space carries no information.
            out.isNotEmpty() && lastIsMark == isMark -> out[out.size - 1] += micros

            else -> out.add(micros)
        }
    }

    /** `IRsend::sendData()` with LSB first, as every protocol here uses. */
    fun dataLsbFirst(timing: BitTiming, value: Long, bits: Int) {
        var data = value
        repeat(bits) {
            if (data and 1L == 1L) {
                mark(timing.oneMark)
                space(timing.oneSpace)
            } else {
                mark(timing.zeroMark)
                space(timing.zeroSpace)
            }
            data = data ushr 1
        }
    }

    /** `IRsend::sendGeneric()` for a byte array, LSB first. */
    fun generic(timing: BitTiming, bytes: ByteArray, from: Int = 0, count: Int = bytes.size - from) {
        mark(timing.headerMark)
        space(timing.headerSpace)
        for (i in from until from + count) dataLsbFirst(timing, (bytes[i].toInt() and 0xFF).toLong(), 8)
        mark(timing.footerMark)
        space(timing.gap)
    }

    /** `IRsend::sendGeneric()` for an integer value, LSB first. */
    fun generic(timing: BitTiming, value: Long, bits: Int) {
        mark(timing.headerMark)
        space(timing.headerSpace)
        dataLsbFirst(timing, value, bits)
        mark(timing.footerMark)
        space(timing.gap)
    }

    /** Returns the pattern with the trailing gap removed, so it ends on a mark. */
    fun build(): IntArray {
        val size = if (out.size % 2 == 0) out.size - 1 else out.size
        return IntArray(size) { out[it] }
    }
}

internal data class BitTiming(
    val headerMark: Int,
    val headerSpace: Int,
    val oneMark: Int,
    val oneSpace: Int,
    val zeroMark: Int,
    val zeroSpace: Int,
    val footerMark: Int,
    val gap: Int,
)

/** IRremoteESP8266 `sumBytes()`: 8-bit sum of a byte range. */
internal fun ByteArray.sumBytes(from: Int, count: Int): Byte {
    var sum = 0
    for (i in from until from + count) sum += this[i].toInt() and 0xFF
    return sum.toByte()
}

/** Writes [width] bits of [value] into byte [index] starting at bit [offset] (LSB = 0). */
internal fun ByteArray.setBits(index: Int, offset: Int, width: Int, value: Int) {
    val mask = ((1 shl width) - 1) shl offset
    val current = this[index].toInt() and 0xFF
    this[index] = ((current and mask.inv()) or ((value shl offset) and mask)).toByte()
}

internal fun ByteArray.getBits(index: Int, offset: Int, width: Int): Int =
    ((this[index].toInt() and 0xFF) ushr offset) and ((1 shl width) - 1)
