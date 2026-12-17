// SPDX-License-Identifier: LGPL-2.1-only
package app.airremote.ircodec

/**
 * An IR transmission ready for `ConsumerIrManager.transmit(carrierHz, pattern)`.
 *
 * [pattern] alternates on (mark) and off (space) durations in microseconds, starts with a mark
 * and ends with a mark, so it always has an odd length. The trailing inter-frame gap a
 * microcontroller would wait out is dropped because the phone HAL does not need it.
 */
class IrFrame(
    val carrierHz: Int,
    pattern: IntArray,
) {
    private val timings: IntArray = pattern.copyOf()

    init {
        require(carrierHz > 0) { "carrierHz must be positive" }
        require(timings.isNotEmpty() && timings.size % 2 == 1) {
            "pattern must start and end with a mark"
        }
        require(timings.all { it > 0 }) { "pattern durations must be positive" }
    }

    /** A copy of the mark/space durations in microseconds. */
    val pattern: IntArray get() = timings.copyOf()

    /** Total on-air time in microseconds. */
    val durationMicros: Long get() = timings.fold(0L) { acc, t -> acc + t }

    override fun equals(other: Any?): Boolean =
        other is IrFrame && other.carrierHz == carrierHz && other.timings.contentEquals(timings)

    override fun hashCode(): Int = 31 * carrierHz + timings.contentHashCode()

    override fun toString(): String =
        "IrFrame(carrierHz=$carrierHz, ${timings.size} timings, ${durationMicros}us)"
}
