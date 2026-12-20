package app.pakka.core.audio.dsp

import app.pakka.core.audio.BeepEvent
import kotlin.math.abs

/** What one kind of beep from this AC sounds like: tone, length of one pulse, number of pulses. */
data class BeepTemplate(val freqHz: Int, val durationMs: Int, val count: Int) {
    /**
     * The tone within [freqTol] and the pulse length within [durTol]; the pulses may be one more than learned, since
     * two copies of a frame can make the AC beep twice in a row (20 Dec, LG). Far more pulses (LG's five, "not
     * supported") never match.
     */
    fun matches(e: BeepEvent, freqTol: Double = 0.02, durTol: Double = 0.30): Boolean =
        e.count in count..count + 1 &&
            abs(e.freqHz - freqHz) <= freqTol * freqHz &&
            abs(e.durationMs - durationMs) <= durTol * durationMs

    /** How far [e] is from this template, in default tolerances (0 = exact); an extra pulse costs more than any tone. */
    internal fun distance(e: BeepEvent): Double =
        abs(e.freqHz - freqHz) / (0.02 * freqHz) + abs(e.durationMs - durationMs) / (0.30 * durationMs) +
            10.0 * abs(e.count - count)

    companion object {
        /**
         * From repeated presses of one button: the most common pulse count (the lower one on a tie), then the median
         * tone and pulse length of the events with that count, so one stray event does not skew it. Null if none.
         */
        fun learn(events: List<BeepEvent>): BeepTemplate? {
            if (events.isEmpty()) return null
            val count = events.groupingBy { it.count }.eachCount()
                .entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })
                .first().key
            val same = events.filter { it.count == count }
            return BeepTemplate(median(same.map { it.freqHz }), median(same.map { it.durationMs }), count)
        }

        private fun median(v: List<Int>): Int {
            val s = v.sorted()
            val m = s.size / 2
            return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m] + 1) / 2
        }
    }
}
