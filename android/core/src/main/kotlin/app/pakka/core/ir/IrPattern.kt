package app.pakka.core.ir

/**
 * One IR transmission: a carrier and alternating mark/space durations in microseconds.
 * A valid pattern starts and ends with a mark, so it has an odd number of entries.
 */
class IrPattern(val carrierHz: Int, val timingsUs: IntArray) {
    val durationUs: Long get() = timingsUs.sumOf { it.toLong() }

    override fun equals(other: Any?): Boolean =
        other is IrPattern && carrierHz == other.carrierHz && timingsUs.contentEquals(other.timingsUs)

    override fun hashCode(): Int = 31 * carrierHz + timingsUs.contentHashCode()

    override fun toString(): String = "IrPattern(${carrierHz} Hz, ${timingsUs.size} entries, ${durationUs} us)"
}
