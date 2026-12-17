package app.pakka.speech

import android.content.res.AssetManager
import app.pakka.core.audio.AudioFrame
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.VadModelConfig

enum class VadState { SPEECH, ENDED, NONE }

/** A voice-activity detector (Silero in the app, a fake in tests). */
interface SpeechDetector {
    fun accept(samples: FloatArray)
    fun speaking(): Boolean
    /** True once per finished speech segment. */
    fun segmentEnded(): Boolean
    fun reset()
}

/** Speech, end of speech (after [SileroDetector]'s 0.8 s of silence) or nothing, per frame. */
class Vad(private val detector: SpeechDetector) {
    fun feed(frame: AudioFrame): VadState {
        detector.accept(FloatArray(frame.samples.size) { frame.samples[it] / 32768f })
        return when {
            detector.segmentEnded() -> VadState.ENDED
            detector.speaking() -> VadState.SPEECH
            else -> VadState.NONE
        }
    }

    fun reset() = detector.reset()
}

/** Silero VAD through sherpa-onnx. End of speech after [endSilenceMs] of silence (0.25 s cuts off slow speakers). */
class SileroDetector(assets: AssetManager, endSilenceMs: Int = 800, sampleRate: Int = 16_000) : SpeechDetector {
    private val vad = com.k2fsa.sherpa.onnx.Vad(
        assets,
        VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = "silero_vad.onnx",
                threshold = 0.5f,
                minSilenceDuration = endSilenceMs / 1000f,
                minSpeechDuration = 0.25f,
                windowSize = 512,
                maxSpeechDuration = 10f,
            ),
            sampleRate = sampleRate,
            numThreads = 1,
            provider = "cpu",
        ),
    )

    override fun accept(samples: FloatArray) = vad.acceptWaveform(samples)
    override fun speaking(): Boolean = vad.isSpeechDetected()

    override fun segmentEnded(): Boolean {
        if (vad.empty()) return false
        while (!vad.empty()) vad.pop()
        return true
    }

    override fun reset() {
        vad.reset()
        vad.clear()
    }
}
