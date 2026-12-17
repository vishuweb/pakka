// SPDX-License-Identifier: LGPL-2.1-only
//
// Common A/C settings from IRremoteESP8266 v2.9.0 (`stdAc` in src/IRsend.h) and helpers from
// src/IRutils.cpp.
//   Copyright 2017-2021 David Conran
// Original: https://github.com/crankyoldgit/IRremoteESP8266 (GNU LGPL v2.1).
//
// Modified 2026 by AirRemote contributors: translated to Kotlin enums and extension functions.
package app.airremote.ircodec.irac

/** `stdAc::opmode_t`. [code] is the C++ enum value. */
internal enum class StdMode(
    val code: Int,
) {
    OFF(-1),
    AUTO(0),
    COOL(1),
    HEAT(2),
    DRY(3),
    FAN(4),
    ;

    companion object {
        fun of(code: Int) = entries.first { it.code == code }
    }
}

/** `stdAc::fanspeed_t`. */
internal enum class StdFan(
    val code: Int,
) {
    AUTO(0),
    MIN(1),
    LOW(2),
    MEDIUM(3),
    HIGH(4),
    MAX(5),
    MEDIUM_HIGH(6),
    ;

    companion object {
        fun of(code: Int) = entries.first { it.code == code }
    }
}

/** `stdAc::swingv_t`. */
internal enum class StdSwingV(
    val code: Int,
) {
    OFF(-1),
    AUTO(0),
    HIGHEST(1),
    HIGH(2),
    MIDDLE(3),
    LOW(4),
    LOWEST(5),
    UPPER_MIDDLE(6),
    ;

    companion object {
        fun of(code: Int) = entries.first { it.code == code }
    }
}

/** `stdAc::swingh_t`. */
internal enum class StdSwingH(
    val code: Int,
) {
    OFF(-1),
    AUTO(0),
    LEFT_MAX(1),
    LEFT(2),
    MIDDLE(3),
    RIGHT(4),
    RIGHT_MAX(5),
    WIDE(6),
}

/**
 * The arguments AirRemote passes to an `IRac::<protocol>()` method. Every other argument
 * (quiet, turbo, econo, filter, clean, beep, sleep, clock, horizontal swing, iFeel) is fixed per
 * protocol, see each port.
 *
 * The previous-state fields are only read by the few protocols whose IRac method takes them.
 */
internal data class StdIn(
    val power: Boolean,
    val mode: StdMode,
    val degrees: Int,
    val fan: StdFan,
    val swingv: StdSwingV,
    /** `prev->power`, or `!power` without a previous state (Samsung, Sharp). */
    val prevPower: Boolean = !power,
    /** `prev->swingv`, or off without a previous state (LG, Sharp). */
    val prevSwingv: StdSwingV = StdSwingV.OFF,
    /** Hitachi AC1 power toggle: the power changed since the previous state. */
    val powerToggle: Boolean = false,
    /** Hitachi AC1 swing toggle: the swing changed since the previous state. */
    val swingToggle: Boolean = false,
)

/** The `kNoTempValue` sentinel. */
internal const val NO_TEMP_VALUE = -100.0f

/** `sumBytes()`: 8-bit sum of [count] bytes from [from], plus [init]. */
internal fun ByteArray.sumBytes(
    from: Int,
    count: Int,
    init: Int = 0,
): Int {
    var sum = init
    for (i in from until from + count) sum += u8(i)
    return sum and 0xFF
}

/** `xorBytes()`. */
internal fun ByteArray.xorBytes(
    from: Int,
    count: Int,
    init: Int = 0,
): Int {
    var x = init
    for (i in from until from + count) x = x xor u8(i)
    return x and 0xFF
}

/** `sumNibbles()` over bytes: sum of both nibbles of every byte, plus [init], 8 bits. */
internal fun ByteArray.sumNibbles(
    from: Int,
    count: Int,
    init: Int = 0,
): Int {
    var sum = init
    for (i in from until from + count) sum += (u8(i) ushr 4) + (u8(i) and 0xF)
    return sum and 0xFF
}

/** `sumNibbles()` over a uint64: sum of the low [nibbles] nibbles plus [init]. */
internal fun sumNibbles(
    data: Long,
    nibbles: Int = 16,
    init: Int = 0,
    nibbleOnly: Boolean = true,
): Int {
    var sum = init.toLong()
    var copy = data
    repeat(minOf(nibbles, 16)) {
        sum += copy and 0xF
        copy = copy ushr 4
    }
    return (sum and if (nibbleOnly) 0xF else 0xFF).toInt()
}

/** `reverseBits()`: reverses the low [nbits] bits of [input], keeping the higher ones. */
internal fun reverseBits(
    input: Long,
    nbits: Int,
): Long {
    if (nbits <= 1) return input
    val bits = minOf(nbits, 64)
    var output = 0L
    var data = input
    repeat(bits) {
        output = (output shl 1) or (data and 1)
        data = data ushr 1
    }
    return if (bits == 64) output else (data shl bits) or output
}

/** `invertBytePairs()`: every odd byte becomes the inverse of the byte before it. */
internal fun ByteArray.invertBytePairs(
    from: Int,
    length: Int,
) {
    var i = from + 1
    while (i < from + length) {
        this[i] = this[i - 1].toInt().inv().toByte()
        i += 2
    }
}

/** `uint8ToBcd()`. */
internal fun uint8ToBcd(value: Int): Int = if (value > 99) 255 else ((value / 10) shl 4) or (value % 10)

/** `celsiusToFahrenheit()`. */
internal fun celsiusToFahrenheit(deg: Float): Float = deg * 9.0f / 5.0f + 32.0f

/** `fahrenheitToCelsius()`. */
internal fun fahrenheitToCelsius(deg: Float): Float = (deg - 32.0f) * 5.0f / 9.0f

/** `countBits()` over bytes. */
internal fun ByteArray.countBits(
    from: Int,
    length: Int,
    ones: Boolean = true,
    init: Int = 0,
): Int {
    var count = init
    for (i in from until from + length) {
        val c = Integer.bitCount(u8(i))
        count += if (ones) c else 8 - c
    }
    return count
}

/** `countBits()` over the low [nbits] of a value. */
internal fun countBits(
    data: Long,
    nbits: Int,
    ones: Boolean = true,
    init: Int = 0,
): Int {
    val masked = if (nbits >= 64) data else data and ((1L shl nbits) - 1)
    val c = java.lang.Long.bitCount(masked)
    return init + if (ones) c else nbits - c
}

/** Bitfield access over a byte array: [offset] is the bit inside byte [index], LSB = 0. */
internal fun ByteArray.bits(
    index: Int,
    offset: Int,
    width: Int,
): Int = (u8(index) ushr offset) and ((1 shl width) - 1)

internal fun ByteArray.setBits(
    index: Int,
    offset: Int,
    width: Int,
    value: Int,
) {
    val mask = ((1 shl width) - 1) shl offset
    this[index] = ((u8(index) and mask.inv()) or ((value shl offset) and mask)).toByte()
}

internal fun ByteArray.bit(
    index: Int,
    offset: Int,
): Boolean = bits(index, offset, 1) == 1

internal fun ByteArray.setBit(
    index: Int,
    offset: Int,
    on: Boolean,
) = setBits(index, offset, 1, if (on) 1 else 0)

internal fun ByteArray.set(
    index: Int,
    value: Int,
) {
    this[index] = value.toByte()
}

/** Byte array from unsigned values. */
internal fun bytesOf(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

/** A uint64 state with bitfield access, LSB = bit 0. */
internal class U64(
    var raw: Long = 0L,
) {
    operator fun get(
        offset: Int,
        width: Int,
    ): Int = ((raw ushr offset) and mask(width)).toInt()

    operator fun set(
        offset: Int,
        width: Int,
        value: Int,
    ) = setLong(offset, width, value.toLong())

    fun setLong(
        offset: Int,
        width: Int,
        value: Long,
    ) {
        val m = mask(width) shl offset
        raw = (raw and m.inv()) or ((value shl offset) and m)
    }

    fun bit(offset: Int): Boolean = get(offset, 1) == 1

    fun setBit(
        offset: Int,
        on: Boolean,
    ) = set(offset, 1, if (on) 1 else 0)

    private fun mask(width: Int): Long = if (width >= 64) -1L else (1L shl width) - 1
}

/** C++ `std::min(std::max(value, lo), hi)` on uint8_t after a float to integer conversion. */
internal fun Int.clamp(
    lo: Int,
    hi: Int,
): Int = maxOf(lo, minOf(hi, this))
