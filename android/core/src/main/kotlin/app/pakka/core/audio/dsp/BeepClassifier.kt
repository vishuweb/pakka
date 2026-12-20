package app.pakka.core.audio.dsp

import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.BeepKind
import kotlin.math.abs

/**
 * Names a beep by the learned templates; null when none matches (for example LG's five beeps, "not supported").
 *
 * Measured on the first real AC (an LG, 20 Dec): its beeps came 3,832-3,936 Hz and 43-146 ms long, so a match allows
 * [FREQ_TOL] on the tone and [DUR_TOL] on the length, wider than [BeepTemplate.matches]' defaults; the pulses may be
 * one more than learned. The templates are [settled] first.
 */
class BeepClassifier(learned: Map<BeepKind, BeepTemplate>) {
    val templates: Map<BeepKind, BeepTemplate> = settled(learned)

    /**
     * The kind [e] matches; [expected] wins whenever it matches at all. On the LG every beep had one tone and lengths
     * of 43-146 ms, so a long "set" beep sat nearer the 262 ms STOP than the 90 ms START, and a right answer was read
     * as the wrong way round (20 Dec).
     */
    fun classify(e: BeepEvent, expected: BeepKind? = null): BeepKind? {
        val fits = templates.entries.filter { it.value.matches(e, FREQ_TOL, DUR_TOL) }
        if (expected != null && fits.any { it.key == expected }) return expected
        return fits.minByOrNull { it.value.distance(e) }?.key
    }

    companion object {
        const val FREQ_TOL = 0.03
        const val DUR_TOL = 0.75

        /** Templates closer than this in tone are one buzzer; one further than [APART] from both was learned wrong. */
        private const val SAME = 0.03
        private const val APART = 0.10

        /**
         * An AC has one buzzer, so its beeps share a tone. When two templates agree on the tone and the third is far
         * from both, the third was learned from another sound (on the LG, Pakka's own announcement, at 1.6 kHz, was
         * learned as SET): it takes the agreed tone and the shorter agreeing length, and keeps its own pulse count.
         * Anything else is left as learned.
         */
        fun settled(t: Map<BeepKind, BeepTemplate>): Map<BeepKind, BeepTemplate> {
            if (t.size != 3) return t
            for ((odd, o) in t) {
                val pair = t.filterKeys { it != odd }.values.toList()
                val (a, b) = pair
                if (rel(a.freqHz, b.freqHz) > SAME) continue
                if (rel(o.freqHz, a.freqHz) <= APART || rel(o.freqHz, b.freqHz) <= APART) continue
                val tone = (a.freqHz + b.freqHz) / 2
                val len = minOf(a.durationMs, b.durationMs)
                return t + (odd to BeepTemplate(tone, len, o.count))
            }
            return t
        }

        private fun rel(x: Int, y: Int): Double = abs(x - y).toDouble() / maxOf(x, y)
    }
}
