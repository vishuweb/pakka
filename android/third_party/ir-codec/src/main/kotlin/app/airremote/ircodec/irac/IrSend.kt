// SPDX-License-Identifier: LGPL-2.1-only
//
// Port of the timing generation in IRremoteESP8266 v2.9.0 `IRsend` (src/IRsend.cpp),
// `IRtimer` (src/IRtimer.cpp) and the recording done by `IRsendTest` (test/IRsend_test.h).
//   Copyright 2009 Ken Shirriff
//   Copyright 2015 Mark Szabo
//   Copyright 2017,2019 David Conran
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: records marks and spaces into a list exactly the way
// the library's IRsendTest does (including zero-length entries and its 16-bit mark limit), with
// a simulated clock for message-time padding, instead of driving a GPIO pin.
package app.airremote.ircodec.irac

import app.airremote.ircodec.IrFrame

/** Records what an IRremoteESP8266 `IRsend` would transmit. */
internal class IrSend {
    /** IRsendTest `output[]`: even indexes are marks, odd indexes are spaces. */
    private val output = ArrayList<Long>(512).apply { add(0L) }

    /** IRsendTest `freq[]`, one entry per recorded duration. */
    private val freqs = ArrayList<Int>(512).apply { add(0) }
    private var last = 0
    private var freq = DEFAULT_FREQ
    private var now = 0L

    /** `IRsend::enableIROut()`: values below 1000 are kHz. */
    fun enableIROut(
        frequency: Int,
        @Suppress("UNUSED_PARAMETER") duty: Int = 50,
    ) {
        freq = if (frequency < 1000) frequency * 1000 else frequency
    }

    /** `IRsendTest::mark()`. The library passes marks as uint16_t. */
    fun mark(usec: Int) {
        val time = (usec and 0xFFFF).toLong()
        now += time
        if (last and 1 == 1) {
            last++
            output.add(time)
            freqs.add(freq)
        } else {
            output[last] = output[last] + time
            freqs[last] = freq
        }
    }

    /** `IRsendTest::space()`. */
    fun space(usec: Long) {
        val time = usec and 0xFFFF_FFFFL
        now += time
        if (last and 1 == 1) {
            output[last] = output[last] + time
            freqs[last] = freq
        } else {
            last++
            output.add(time)
            freqs.add(freq)
        }
    }

    fun space(usec: Int) = space(usec.toLong())

    /** Current simulated time, for `IRtimer`. */
    fun timer(): Long = now

    /** `IRtimer::elapsed()` since [start]. */
    fun elapsed(start: Long): Long = now - start

    /** `IRsend::sendData()`. [data] is a uint64_t. */
    fun sendData(
        oneMark: Int,
        oneSpace: Int,
        zeroMark: Int,
        zeroSpace: Int,
        data: Long,
        nbits: Int,
        msbFirst: Boolean = true,
    ) {
        if (nbits == 0) return
        if (msbFirst) {
            var bits = nbits
            while (bits > 64) {
                mark(zeroMark)
                space(zeroSpace)
                bits--
            }
            for (bit in bits - 1 downTo 0) {
                if ((data ushr bit) and 1L == 1L) {
                    mark(oneMark)
                    space(oneSpace)
                } else {
                    mark(zeroMark)
                    space(zeroSpace)
                }
            }
        } else {
            var value = data
            repeat(nbits) {
                if (value and 1L == 1L) {
                    mark(oneMark)
                    space(oneSpace)
                } else {
                    mark(zeroMark)
                    space(zeroSpace)
                }
                value = value ushr 1
            }
        }
    }

    /** `IRsend::sendGeneric()` for an integer value, with an optional minimum message time. */
    fun sendGeneric(
        headerMark: Int,
        headerSpace: Int,
        oneMark: Int,
        oneSpace: Int,
        zeroMark: Int,
        zeroSpace: Int,
        footerMark: Int,
        gap: Int,
        data: Long,
        nbits: Int,
        frequency: Int,
        msbFirst: Boolean,
        repeat: Int,
        duty: Int,
        mesgTime: Int = 0,
    ) {
        enableIROut(frequency, duty)
        for (r in 0..repeat) {
            val start = timer()
            if (headerMark != 0) mark(headerMark)
            if (headerSpace != 0) space(headerSpace)
            sendData(oneMark, oneSpace, zeroMark, zeroSpace, data, nbits, msbFirst)
            if (footerMark != 0) mark(footerMark)
            val elapsed = elapsed(start)
            if (elapsed >= mesgTime) space(gap) else space(maxOf(gap.toLong(), mesgTime - elapsed))
        }
    }

    /** `IRsend::sendGeneric()` for a byte array. */
    fun sendGeneric(
        headerMark: Int,
        headerSpace: Int,
        oneMark: Int,
        oneSpace: Int,
        zeroMark: Int,
        zeroSpace: Int,
        footerMark: Int,
        gap: Int,
        data: ByteArray,
        nbytes: Int,
        frequency: Int,
        msbFirst: Boolean,
        repeat: Int,
        duty: Int,
        offset: Int = 0,
    ) {
        enableIROut(frequency, duty)
        for (r in 0..repeat) {
            if (headerMark != 0) mark(headerMark)
            if (headerSpace != 0) space(headerSpace)
            for (i in 0 until nbytes) {
                sendData(oneMark, oneSpace, zeroMark, zeroSpace, data.u8(offset + i).toLong(), 8, msbFirst)
            }
            if (footerMark != 0) mark(footerMark)
            space(gap)
        }
    }

    /** `IRsend::sendManchesterData()`. */
    fun sendManchesterData(
        halfPeriod: Int,
        data: Long,
        nbits: Int,
        msbFirst: Boolean = true,
        geThomas: Boolean = true,
    ) {
        if (nbits == 0) return
        var bits = nbits
        val copy = if (geThomas) data else data.inv()
        if (msbFirst) {
            if (bits > 64) {
                sendManchesterData(halfPeriod, 0L, bits - 64, msbFirst, geThomas)
                bits = 64
            }
            for (bit in bits - 1 downTo 0) {
                if ((copy ushr bit) and 1L == 1L) {
                    mark(halfPeriod)
                    space(halfPeriod)
                } else {
                    space(halfPeriod)
                    mark(halfPeriod)
                }
            }
        } else {
            var value = copy
            repeat(nbits) {
                if (value and 1L == 1L) {
                    mark(halfPeriod)
                    space(halfPeriod)
                } else {
                    space(halfPeriod)
                    mark(halfPeriod)
                }
                value = value ushr 1
            }
        }
    }

    /** `IRsend::sendManchester()`. */
    fun sendManchester(
        headerMark: Int,
        headerSpace: Int,
        halfPeriod: Int,
        footerMark: Int,
        gap: Int,
        data: Long,
        nbits: Int,
        frequency: Int,
        msbFirst: Boolean,
        repeat: Int,
        duty: Int,
        geThomas: Boolean = true,
    ) {
        enableIROut(frequency, duty)
        for (r in 0..repeat) {
            if (headerMark != 0) mark(headerMark)
            if (headerSpace != 0) space(headerSpace)
            sendManchesterData(halfPeriod, data, nbits, msbFirst, geThomas)
            if (footerMark != 0) mark(footerMark)
            if (gap != 0) space(gap)
        }
    }

    /** Durations exactly as IRsendTest recorded them, `output[0..last]`. */
    fun recorded(): LongArray = LongArray(last + 1) { output[it] }

    /** Number of recorded durations and their FNV-1a hash, as written by the vector generator. */
    fun fingerprint(): Pair<Int, Long> {
        var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
        for (i in 0..last) {
            val v = output[i]
            for (b in 0 until 4) {
                h = h xor ((v ushr (8 * b)) and 0xFF)
                h *= 0x100000001b3L
            }
        }
        return (last + 1) to h
    }

    /** Distinct carrier frequencies used, in order, ignoring zero-length entries. */
    fun frequencies(): List<Int> {
        val result = ArrayList<Int>(1)
        for (i in 0..last) {
            if (output[i] == 0L) continue
            if (result.lastOrNull() != freqs[i]) result.add(freqs[i])
        }
        return result
    }

    /**
     * The recording as an [IrFrame]: zero-length entries are folded into their neighbours (a
     * zero mark between two spaces is one longer space), leading spaces and the trailing gap are
     * dropped.
     */
    fun toFrame(): IrFrame {
        val merged = ArrayList<Long>(last + 1)
        for (i in 0..last) {
            val time = output[i]
            if (time == 0L) continue
            val isMark = i % 2 == 0
            if (merged.isEmpty()) {
                if (isMark) merged.add(time)
            } else if ((merged.size % 2 == 1) == isMark) {
                merged[merged.size - 1] = merged.last() + time
            } else {
                merged.add(time)
            }
        }
        if (merged.size % 2 == 0) merged.removeAt(merged.size - 1)
        val carriers = frequencies().distinct()
        check(carriers.size == 1) { "a frame needs exactly one carrier, got $carriers" }
        return IrFrame(carriers.single(), IntArray(merged.size) { Math.toIntExact(merged[it]) })
    }

    private companion object {
        const val DEFAULT_FREQ = 38_000
    }
}

/** Unsigned byte at [index]. */
internal fun ByteArray.u8(index: Int): Int = this[index].toInt() and 0xFF

/** Hex of a byte array, as the vector generator prints it. */
internal fun ByteArray.hex(length: Int = size): String =
    buildString(length * 2) { for (i in 0 until length) append("%02X".format(this@hex.u8(i))) }

/** Hex of an integer state, as the vector generator prints it. */
internal fun Long.hex16(): String = "%016X".format(this)
