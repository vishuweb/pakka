package app.pakka.speech

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpeechPartsTest {
    @Test
    fun resultText() {
        assertEquals("सो रहा हूँ", Recogniser.textOf("{\n  \"text\" : \"सो रहा हूँ\"\n}"))
        assertEquals("", Recogniser.textOf("{\"text\" : \"\"}"))
        assertEquals("", Recogniser.textOf("{\"partial\" : \"सो\"}"))
        assertEquals("", Recogniser.textOf("{\"text\" : \"[unk]\"}"), "unknown words alone are nothing")
        assertEquals("एसी बंद", Recogniser.textOf("{\"text\" : \"[unk] एसी बंद\"}"))
    }

    /** D3: Vosk's words so far, as {"partial" : "..."}, without `[unk]`. */
    @Test
    fun partialText() {
        assertEquals("एसी चौबीस", Recogniser.partialOf("{\n  \"partial\" : \"एसी [unk] चौबीस\"\n}"))
        assertEquals("", Recogniser.partialOf("{\"text\" : \"एसी चौबीस\"}"), "a final result is not a partial")
        assertEquals("", Recogniser.partialOf("{\"partial\" : \"\"}"))
        assertEquals("", Recogniser.partialOf("{\"partial\" : \"[unk]\"}"))
    }

    @Test
    fun listenClock() {
        val c = ListenClock(windowMs = 4_000)
        assertFalse(c.shouldStop(3_999, VadState.NONE, everSpoke = false))
        assertTrue(c.shouldStop(4_000, VadState.NONE, everSpoke = false), "no speech: the window ends")
        assertFalse(c.shouldStop(4_500, VadState.SPEECH, everSpoke = true), "speech running: keep listening")
        assertTrue(c.shouldStop(2_000, VadState.ENDED, everSpoke = true), "end of speech")
        assertTrue(c.shouldStop(4_000 + ListenClock.EXTEND_MS, VadState.SPEECH, everSpoke = true), "hard cap")
    }

    @Test
    fun vadStates() {
        var speaking = false
        var ended = false
        val vad = Vad(object : SpeechDetector {
            override fun accept(samples: FloatArray) = Unit
            override fun speaking() = speaking
            override fun segmentEnded() = ended
            override fun reset() = Unit
        })
        val f = app.pakka.core.audio.AudioFrame(ShortArray(320), 16_000, 0)
        assertEquals(VadState.NONE, vad.feed(f))
        speaking = true
        assertEquals(VadState.SPEECH, vad.feed(f))
        speaking = false
        ended = true
        assertEquals(VadState.ENDED, vad.feed(f))
    }
}
