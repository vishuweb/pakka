package app.pakka.speech

import app.pakka.audio.AudioHub
import app.pakka.audio.MicPurpose
import kotlinx.coroutines.flow.transformWhile
import java.io.ByteArrayOutputStream

sealed interface ListenResult {
    data object Silence : ListenResult

    /** [pcm]: 16-bit little-endian mono audio, kept in memory only, for the model path (A12). */
    class Heard(val text: String, val pcm: ByteArray) : ListenResult {
        override fun toString(): String = "Heard($text, ${pcm.size} bytes)"
    }
}

/** The action runner (A8) tests fake it. */
interface Listener {
    suspend fun listen(windowMs: Long): ListenResult

    /** A tap during listening (FR-IN-4): end of speech now. */
    fun endOfSpeech() {}
}

/**
 * When a listen window ends (FR-IN-1): with no speech, at the window (4, 6 or 8 s); once speech
 * has started it runs on until the end of speech, but never more than [EXTEND_MS] past the
 * window, so a sentence that starts at 3.5 s isn't cut off.
 */
class ListenClock(val windowMs: Long) {
    fun shouldStop(elapsedMs: Long, state: VadState, everSpoke: Boolean): Boolean = when {
        state == VadState.ENDED -> true
        elapsedMs >= windowMs + EXTEND_MS -> true
        elapsedMs >= windowMs && !everSpoke -> true
        else -> false
    }

    companion object {
        const val EXTEND_MS = 4_000L
    }
}

/** Listens through the shared mic: Vosk for the words, the VAD for the end of speech. */
class VoskListener(
    private val hub: AudioHub,
    private val decoder: Decoder,
    private val vad: Vad,
    private val now: () -> Long,
) : Listener {
    @Volatile private var endNow = false

    override fun endOfSpeech() {
        endNow = true
    }

    override suspend fun listen(windowMs: Long): ListenResult {
        endNow = false
        decoder.reset()
        vad.reset()
        val clock = ListenClock(windowMs)
        val parts = ArrayList<String>()
        val pcm = ByteArrayOutputStream()
        var everSpoke = false
        val start = now()
        hub.window(windowMs + ListenClock.EXTEND_MS, MicPurpose.LISTEN) { frames ->
            frames.transformWhile { f ->
                for (s in f.samples) { pcm.write(s.toInt() and 0xFF); pcm.write((s.toInt() shr 8) and 0xFF) }
                if (decoder.accept(f)) parts += Recogniser.textOf(decoder.result())
                val state = vad.feed(f)
                if (state == VadState.SPEECH) everSpoke = true
                emit(Unit)
                !(endNow || clock.shouldStop(now() - start, state, everSpoke))
            }.collect {}
        }
        parts += Recogniser.textOf(decoder.finalResult())
        val text = parts.filter { it.isNotBlank() }.joinToString(" ").trim()
        return if (text.isEmpty()) ListenResult.Silence else ListenResult.Heard(text, pcm.toByteArray())
    }
}
