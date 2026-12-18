package app.pakka.audio

import app.pakka.core.audio.AudioFrame
import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.dsp.Synth
import app.pakka.core.privacy.Receipt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MicBeepSourceTest {
    /** 20 ms frames of [audio], each read 20 ms of virtual time after the last, stamped on the same clock. */
    private class SynthRecorder(private val scope: TestScope, private val audio: DoubleArray) : Recorder {
        private val shorts = Synth.toShorts(audio)
        private var i = 0
        override fun start() { i = 0 }
        override fun stop() {}
        override suspend fun read(): AudioFrame? {
            val t0 = scope.testScheduler.currentTime * 1_000_000L
            delay(20)
            if (i >= shorts.size) return null
            val n = minOf(320, shorts.size - i)
            return AudioFrame(shorts.copyOfRange(i, i + n), Synth.SR, t0).also { i += n }
        }
    }

    private class FakeCapture(var on: Boolean = true) : AudioCapture {
        val clips = mutableListOf<AudioClip>()
        override fun on() = on
        override suspend fun save(clip: AudioClip) { clips += clip }
    }

    private fun TestScope.source(audio: DoubleArray, capture: AudioCapture? = null): Pair<MicBeepSource, AudioHub> {
        val io = StandardTestDispatcher(testScheduler)
        val hub = AudioHub(backgroundScope, io, { SynthRecorder(this, audio) }, receipt = { Receipt() }, now = { testScheduler.currentTime })
        return MicBeepSource(hub, backgroundScope, capture = capture) to hub
    }

    private fun room(ms: Int) = Synth.noise(ms, -60.0)

    @Test
    fun aBeepAfterTheFrameIsHeardWithItsOnsetOnTheFrameClock() = runTest {
        val audio = room(6_000)
        // arm at 0 opens the mic and waits out the lead; the frame "ends" 50 ms later; the AC beeps 300 ms after that.
        Synth.put(audio, Synth.sine(2_700.0, 120, -20.0), MicBeepSource.LEAD_MS.toInt() + 50 + 300)
        val (src, hub) = source(audio)
        src.arm()
        val endNs = (testScheduler.currentTime + 50) * 1_000_000L
        delay(50)
        val heard = src.beeps(afterNs = endNs, windowMs = 1_200)
        assertEquals(1, heard.size, "$heard")
        val delayMs = (heard[0].onsetNs - endNs) / 1_000_000.0
        assertTrue(abs(delayMs - 300) < 10, "onset $delayMs ms after the frame")
        assertTrue(abs(heard[0].freqHz - 2_700) < 60)
        assertEquals(0, hub.openWindows, "the mic closes after the window")
    }

    @Test
    fun nothingHeardGivesNoBeepsAndClosesTheMic() = runTest {
        val (src, hub) = source(room(6_000))
        src.arm()
        val endNs = testScheduler.currentTime * 1_000_000L
        assertEquals(emptyList(), src.beeps(endNs, 1_200))
        assertEquals(0, hub.openWindows)
    }

    @Test
    fun aBeepBeforeTheWindowIsNotCounted() = runTest {
        val audio = room(6_000)
        Synth.put(audio, Synth.sine(2_700.0, 120, -20.0), MicBeepSource.LEAD_MS.toInt() + 20)
        val (src, _) = source(audio)
        src.arm()
        delay(400)
        val endNs = testScheduler.currentTime * 1_000_000L
        assertEquals(emptyList(), src.beeps(endNs, 1_200))
    }

    /**
     * Pulses (length to gap after it) of a 2.7 kHz, -20 dB sine starting [onsetMs] after a 50 ms frame that follows
     * [MicBeepSource.arm]; returns the frame's time and what a 1.2 s window from it hears.
     */
    private suspend fun TestScope.heardFrom(onsetMs: Int, vararg pulses: Pair<Int, Int>): Pair<Long, List<BeepEvent>> {
        val audio = room(8_000)   // longer than the window, so the window is closed by beeps(), not by the audio ending
        var at = MicBeepSource.LEAD_MS.toInt() + 50 + onsetMs
        for ((len, gap) in pulses) {
            Synth.put(audio, Synth.sine(2_700.0, len, -20.0), at)
            at += len + gap
        }
        val (src, hub) = source(audio)
        src.arm()
        val endNs = (testScheduler.currentTime + 50) * 1_000_000L
        delay(50)
        val heard = src.beeps(afterNs = endNs, windowMs = 1_200)
        assertEquals(0, hub.openWindows, "the mic closes after the window")
        return endNs to heard
    }

    private fun assertOneBeepAt(onsetMs: Int, endNs: Long, heard: List<BeepEvent>): BeepEvent {
        assertEquals(1, heard.size, "$heard")
        val delayMs = (heard[0].onsetNs - endNs) / 1_000_000.0
        assertTrue(abs(delayMs - onsetMs) < 10, "onset $delayMs ms after the frame")
        return heard[0]
    }

    @Test
    fun aBeepThatStartsLateInTheWindowIsKept() = runTest {
        val (endNs, heard) = heardFrom(1_150, 200 to 0)
        assertOneBeepAt(1_150, endNs, heard)
    }

    @Test
    fun aDoubleBeepLateInTheWindowIsOneBeep() = runTest {
        val (endNs, heard) = heardFrom(1_000, 100 to 150, 100 to 0)
        assertEquals(2, assertOneBeepAt(1_000, endNs, heard).count)
    }

    @Test
    fun aLongStopBeepIsKept() = runTest {
        val (endNs, heard) = heardFrom(800, 700 to 0)
        assertOneBeepAt(800, endNs, heard)
    }

    @Test
    fun withoutArmItListensToNothing() = runTest {
        val (src, hub) = source(room(6_000))
        assertEquals(emptyList(), src.beeps(0, 1_200))
        assertEquals(0, hub.openWindows)
    }

    @Test
    fun aConsentedCaptureGetsTheWindowsSoundAndItsBeeps() = runTest {
        val audio = room(6_000)
        Synth.put(audio, Synth.sine(2_700.0, 120, -20.0), MicBeepSource.LEAD_MS.toInt() + 50 + 300)
        val cap = FakeCapture()
        val (src, _) = source(audio, cap)
        src.arm()
        val endNs = (testScheduler.currentTime + 50) * 1_000_000L
        delay(50)
        val heard = src.beeps(afterNs = endNs, windowMs = 1_200)
        val clip = cap.clips.single()
        assertEquals(heard, clip.beeps)
        assertEquals(endNs, clip.afterNs)
        assertEquals(1_200, clip.windowMs)
        assertEquals(Synth.SR, clip.sampleRate)
        assertEquals(0L, clip.startNs, "starts at the mic's first frame")
        assertTrue(clip.pcm.size >= (MicBeepSource.LEAD_MS + 50 + 1_200) * Synth.SR / 1_000, "covers the lead and the window: ${clip.pcm.size}")
        assertContentEquals(Synth.toShorts(audio).copyOfRange(0, clip.pcm.size), clip.pcm, "the mic's own samples")
    }

    @Test
    fun withoutConsentNoSoundIsKept() = runTest {
        val cap = FakeCapture(on = false)
        val (src, _) = source(room(3_000), cap)
        src.arm()
        src.beeps(afterNs = testScheduler.currentTime * 1_000_000L, windowMs = 500)
        assertEquals(emptyList(), cap.clips)
    }
}
