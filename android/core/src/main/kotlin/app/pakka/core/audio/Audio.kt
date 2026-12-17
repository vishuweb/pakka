package app.pakka.core.audio

/** A block of 16-bit mono PCM. [t0Ns] is the monotonic time of samples[0] (AudioRecord.getTimestamp, TIMEBASE_MONOTONIC). */
data class AudioFrame(val samples: ShortArray, val sampleRate: Int, val t0Ns: Long) {
    override fun equals(other: Any?): Boolean =
        other is AudioFrame && sampleRate == other.sampleRate && t0Ns == other.t0Ns && samples.contentEquals(other.samples)

    override fun hashCode(): Int = (samples.contentHashCode() * 31 + sampleRate) * 31 + t0Ns.hashCode()
}

/**
 * One beep as heard. [onsetNs] is on the frame clock; [durationMs] is the mean length of one pulse;
 * [count] is the number of pulses (pulses of one tone with gaps of 300 ms or less are one beep: "beep-beep" is 2).
 */
data class BeepEvent(val onsetNs: Long, val durationMs: Int, val freqHz: Int, val count: Int)

/** One learned template per kind (research 03): START "beep-beep", SET "beep", STOP the long beep. */
enum class BeepKind { START, SET, STOP }

interface BeepDetector {
    fun feed(frame: AudioFrame): List<BeepEvent>

    /** The stream has ended (the mic window closed): returns any beep still held back waiting for a next pulse. */
    fun flush(): List<BeepEvent>
}
