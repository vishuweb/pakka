package app.pakka.speech

import app.pakka.audio.AudioHub
import app.pakka.audio.Recorder
import app.pakka.core.audio.AudioFrame
import app.pakka.core.privacy.Receipt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Plan 2 A7: the listen window ends on the end of speech, on a tap, or at the window. */
@OptIn(ExperimentalCoroutinesApi::class)
class VoskListenerTest {
    /** 20 ms frames every 20 ms of virtual time; [loudMs] says which frames carry speech. */
    private class Mic(val scope: TestScope, val loud: (Long) -> Boolean) : Recorder {
        override fun start() = Unit
        override fun stop() = Unit
        override suspend fun read(): AudioFrame {
            delay(20)
            val t = scope.testScheduler.currentTime
            return AudioFrame(ShortArray(320) { if (loud(t)) 8_000 else 0 }, 16_000, t * 1_000_000)
        }
    }

    /** Speech = any loud sample; a segment ends after 800 ms of quiet following speech. */
    private class FakeDetector : SpeechDetector {
        private var spoke = false
        private var quietMs = 0
        private var ended = false
        override fun accept(samples: FloatArray) {
            val loud = samples.any { it > 0.1f }
            if (loud) { spoke = true; quietMs = 0 } else if (spoke) { quietMs += samples.size / 16; if (quietMs >= 800) { ended = true; spoke = false } }
        }
        override fun speaking() = spoke
        override fun segmentEnded(): Boolean = ended.also { ended = false }
        override fun reset() { spoke = false; quietMs = 0; ended = false }
    }

    /** Returns [text] as the final result (Vosk's JSON) once it has heard any loud frame. */
    private class FakeDecoder(val text: String) : Decoder {
        var heard = false
        override fun accept(frame: AudioFrame): Boolean { if (frame.samples.any { it != 0.toShort() }) heard = true; return false }
        override fun result(): String = "{\"text\" : \"\"}"
        override fun finalResult(): String = "{\"text\" : \"${if (heard) text else ""}\"}"
        override fun reset() { heard = false }
    }

    /** Its words so far grow with the loud frames heard: "एसी" at first, "एसी चौबीस" after 25 loud frames (D3). */
    private class GrowingDecoder : Decoder {
        var loudFrames = 0
        override fun accept(frame: AudioFrame): Boolean { if (frame.samples.any { it != 0.toShort() }) loudFrames++; return false }
        override fun result(): String = "{\"text\" : \"\"}"
        override fun finalResult(): String = "{\"text\" : \"${if (loudFrames > 0) "एसी चौबीस" else ""}\"}"
        override fun partial(): String = "{\"partial\" : \"${when { loudFrames == 0 -> ""; loudFrames < 25 -> "एसी [unk]"; else -> "एसी चौबीस" }}\"}"
        override fun reset() { loudFrames = 0 }
    }

    private fun TestScope.listener(loud: (Long) -> Boolean, receipt: Receipt = Receipt(), decoder: Decoder = FakeDecoder("सो रहा हूँ")) = VoskListener(
        AudioHub(backgroundScope, StandardTestDispatcher(testScheduler), { Mic(this, loud) }, { receipt }, { testScheduler.currentTime }),
        decoder,
        Vad(FakeDetector()),
        now = { testScheduler.currentTime },
    )

    @Test
    fun silenceForTheWholeWindowIsSilence() = runTest {
        val start = testScheduler.currentTime
        val r = listener({ false }).listen(4_000)
        assertIs<ListenResult.Silence>(r)
        assertTrue(testScheduler.currentTime - start in 3_900..4_100)
    }

    @Test
    fun speechEndsTheWindowAfter800msOfQuiet() = runTest {
        val start = testScheduler.currentTime
        val r = listener({ it in 500..1_500 }).listen(4_000)
        assertIs<ListenResult.Heard>(r)
        assertEquals("सो रहा हूँ", r.text)
        val took = testScheduler.currentTime - start
        assertTrue(took in 2_200..2_500, "ended at $took ms, not at the 4 s window")
        assertTrue(r.pcm.isNotEmpty(), "the audio is kept in memory for the model path")
    }

    @Test
    fun speechThatStartsLateMayRunPastTheWindowUpToTheCap() = runTest {
        val start = testScheduler.currentTime
        val r = listener({ it in 3_500..5_000 }).listen(4_000)
        assertIs<ListenResult.Heard>(r)
        val took = testScheduler.currentTime - start
        assertTrue(took in 5_700..6_000, "ended after the speech, at $took ms")
    }

    @Test
    fun endlessNoiseStopsAtTheCap() = runTest {
        val start = testScheduler.currentTime
        listener({ true }).listen(4_000)
        val took = testScheduler.currentTime - start
        assertTrue(took <= 4_000 + ListenClock.EXTEND_MS + 100, "capped at $took ms")
    }

    @Test
    fun aTapEndsSpeechAtOnce() = runTest {
        val l = listener({ it >= 300 })
        val start = testScheduler.currentTime
        val job = backgroundScope.async { l.listen(8_000) }
        delay(1_000)
        l.endOfSpeech()
        val r = job.await()
        assertIs<ListenResult.Heard>(r)
        assertTrue(testScheduler.currentTime - start in 1_000..1_100)
    }

    @Test
    fun wordsArriveWhileListeningOnlyWhenTheyChange() = runTest {
        val words = mutableListOf<Pair<Long, String>>()
        val r = listener({ it in 500..1_500 }, decoder = GrowingDecoder()).listen(4_000) { words += testScheduler.currentTime to it }
        assertEquals(listOf("एसी", "एसी चौबीस"), words.map { it.second })
        assertTrue(words.zipWithNext().all { (a, b) -> b.first - a.first >= 200 }, "at most one update each 200 ms: $words")
        assertIs<ListenResult.Heard>(r)
        assertEquals("एसी चौबीस", r.text, "the result is the final text, as before")
    }

    @Test
    fun micTimeGoesToTheReceipt() = runTest {
        val receipt = Receipt()
        listener({ false }, receipt).listen(4_000)
        assertEquals(4L, receipt.micSeconds)
    }
}
