package app.pakka.core.audio.dsp

import app.pakka.core.audio.AudioFrame
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/** RMS level of everything fed since [reset], in dB relative to full-scale peak (a full-scale sine reads −3). */
class LevelMeter {
    private var sumSq = 0.0
    private var count = 0L

    fun feed(f: AudioFrame) {
        for (s in f.samples) {
            val v = s.toDouble()
            sumSq += v * v
        }
        count += f.samples.size
    }

    fun dbfs(): Double {
        if (count == 0L || sumSq == 0.0) return FLOOR_DB
        return max(FLOOR_DB, 20 * log10(sqrt(sumSq / count) / FULL_SCALE))
    }

    fun reset() {
        sumSq = 0.0
        count = 0
    }

    companion object {
        /** Reported for silence (or nothing fed). */
        const val FLOOR_DB = -120.0
        private const val FULL_SCALE = 32767.0
    }
}
