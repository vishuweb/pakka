package app.pakka.core.audio.dsp

import app.pakka.core.audio.AudioFrame
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Synthetic test audio at 16 kHz. Levels in dBFS: a sine's peak, or white noise's RMS, relative to 32767. */
object Synth {
    const val SR = 16_000
    private const val FS = 32767.0

    fun samples(ms: Int) = SR * ms / 1000
    private fun amp(dbfs: Double) = FS * 10.0.pow(dbfs / 20)

    fun silence(ms: Int) = DoubleArray(samples(ms))

    fun noise(ms: Int, dbfs: Double, seed: Int = 1): DoubleArray {
        val r = Random(seed)
        val a = amp(dbfs) * kotlin.math.sqrt(3.0)   // uniform noise in [-a, a] has RMS a / sqrt(3)
        return DoubleArray(samples(ms)) { (r.nextDouble() * 2 - 1) * a }
    }

    fun sine(freqHz: Double, ms: Int, dbfs: Double): DoubleArray {
        val a = amp(dbfs)
        return DoubleArray(samples(ms)) { a * sin(2 * PI * freqHz * it / SR) }
    }

    /** A fan or blower: 100 Hz and its harmonics up to 3 kHz, falling 1/k, slowly wobbling, over a little broadband noise. */
    fun fanHum(ms: Int, dbfs: Double = -30.0, seed: Int = 2): DoubleArray {
        val a = amp(dbfs)
        val r = Random(seed)
        val phases = DoubleArray(31) { r.nextDouble() * 2 * PI }
        val out = noise(ms, dbfs - 25, seed + 1)
        for (i in out.indices) {
            val t = i.toDouble() / SR
            val wobble = 1 + 0.05 * sin(2 * PI * 0.3 * t)
            for (k in 1..30) out[i] += a / k * wobble * sin(2 * PI * 100.0 * k * t + phases[k])
        }
        return out
    }

    /** Adds [x] into [base] starting at [atMs]. */
    fun put(base: DoubleArray, x: DoubleArray, atMs: Int): DoubleArray {
        val o = samples(atMs)
        for (i in x.indices) if (o + i < base.size) base[o + i] += x[i]
        return base
    }

    fun toShorts(x: DoubleArray) = ShortArray(x.size) { x[it].coerceIn(-32768.0, 32767.0).toInt().toShort() }

    /** Splits [x] into frames of varying size (like AudioRecord reads) on a clock starting at [t0Ns]. */
    fun frames(x: DoubleArray, t0Ns: Long = 0, sizes: IntArray = intArrayOf(320, 256, 640, 160)): List<AudioFrame> {
        val s = toShorts(x)
        val out = ArrayList<AudioFrame>()
        var i = 0
        var k = 0
        while (i < s.size) {
            val n = minOf(sizes[k++ % sizes.size], s.size - i)
            out += AudioFrame(s.copyOfRange(i, i + n), SR, t0Ns + i * 1_000_000_000L / SR)
            i += n
        }
        return out
    }
}
