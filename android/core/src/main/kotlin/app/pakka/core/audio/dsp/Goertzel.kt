package app.pakka.core.audio.dsp

import kotlin.math.PI
import kotlin.math.cos

/**
 * The power of one frequency over [n] samples, as the mean square of that sinusoid: a sine of amplitude a reads a²/2.
 * [hann] windows the block, for better rejection of other tones. Without it, a tone that fills part of the block
 * reads in proportion to the part filled (amplitude, not power), which is what [ToneOnsetDetector] uses to time onsets.
 */
class Goertzel(val freqHz: Double, val sampleRate: Int, val n: Int, val hann: Boolean = true) {
    init {
        require(n > 0 && sampleRate > 0) { "n and sampleRate must be positive" }
    }

    private val coeff = 2 * cos(2 * PI * freqHz / sampleRate)
    private val window: DoubleArray? = if (hann) DoubleArray(n) { 0.5 - 0.5 * cos(2 * PI * it / n) } else null
    private val norm: Double = (if (hann) n / 2.0 else n.toDouble()).let { 2.0 / (it * it) }

    fun power(x: ShortArray, off: Int): Double {
        require(off >= 0 && off + n <= x.size) { "block $off..${off + n} outside 0..${x.size}" }
        val w = window
        var s1 = 0.0
        var s2 = 0.0
        for (i in 0 until n) {
            val v = if (w == null) x[off + i].toDouble() else x[off + i] * w[i]
            val s0 = v + coeff * s1 - s2
            s2 = s1
            s1 = s0
        }
        return (s1 * s1 + s2 * s2 - coeff * s1 * s2) * norm
    }
}
