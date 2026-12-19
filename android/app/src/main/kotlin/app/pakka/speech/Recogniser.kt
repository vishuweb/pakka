package app.pakka.speech

import app.pakka.core.audio.AudioFrame
import app.pakka.core.nlu.IntentGrammar
import org.vosk.Model
import org.vosk.Recognizer

/** One speech decoder (Vosk in the app, a fake in tests). */
interface Decoder {
    /** True at an endpoint: [result] then holds that part. */
    fun accept(frame: AudioFrame): Boolean
    fun result(): String
    fun finalResult(): String
    fun reset()

    /** The words so far, as Vosk's `{"partial" : "..."}` (D3); none from a decoder that has no partial results. */
    fun partial(): String = ""
}

object Recogniser {
    /** The Vosk grammar: every phrase-table word plus `[unk]`, so anything else becomes `[unk]`. */
    fun grammarJson(g: IntentGrammar): String =
        (g.vocabulary() + "[unk]").joinToString(",", "[", "]") { "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" }

    private val TEXT = Regex("\"text\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

    /** The `text` of a Vosk result, without `[unk]` tokens. */
    fun textOf(json: String): String {
        val raw = TEXT.find(json)?.groupValues?.get(1) ?: return ""
        return raw.split(' ').filter { it.isNotBlank() && it != "[unk]" }.joinToString(" ")
    }

    private val PARTIAL = Regex("\"partial\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")

    /** The words so far in a Vosk partial result (D3), without `[unk]` tokens; a final result gives none. */
    fun partialOf(json: String): String {
        val raw = PARTIAL.find(json)?.groupValues?.get(1) ?: return ""
        return raw.split(' ').filter { it.isNotBlank() && it != "[unk]" }.joinToString(" ")
    }
}

/** Vosk in grammar mode, fed from our own audio frames (not Vosk's SpeechService). Text is Devanagari. */
class VoskDecoder(model: Model, grammar: IntentGrammar, sampleRate: Float = 16_000f) : Decoder {
    private val rec = Recognizer(model, sampleRate, Recogniser.grammarJson(grammar))

    override fun accept(frame: AudioFrame): Boolean = rec.acceptWaveForm(frame.samples, frame.samples.size)
    override fun result(): String = rec.result
    override fun finalResult(): String = rec.finalResult
    override fun reset() = rec.reset()
    override fun partial(): String = rec.partialResult
}
