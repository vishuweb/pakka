package app.pakka.audio

import app.pakka.core.audio.AudioFrame
import app.pakka.core.privacy.Receipt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Plan 2 A5 (review focus 1): the mic is open only inside windows. */
@OptIn(ExperimentalCoroutinesApi::class)
class AudioHubTest {
    /** Emits a 100 ms frame every 100 ms of virtual time while started. */
    private class FakeRecorder(private val scope: TestScope) : Recorder {
        var starts = 0
        var stops = 0
        var open = false
        /** When set, the next [start] throws, as when another app or a call holds the mic. */
        var failNextStart = false
        override fun start() {
            starts++
            if (failNextStart) {
                failNextStart = false
                throw IllegalStateException("mic busy")
            }
            open = true
        }
        override fun stop() { stops++; open = false }
        override suspend fun read(): AudioFrame {
            delay(100)
            return AudioFrame(ShortArray(1600), 16_000, scope.testScheduler.currentTime * 1_000_000)
        }
    }

    private fun TestScope.hub(rec: FakeRecorder, receipt: Receipt) =
        AudioHub(backgroundScope, StandardTestDispatcher(testScheduler), { rec }, { receipt }, { testScheduler.currentTime })

    @Test
    fun aWindowOpensAndClosesTheRecorderAndCountsMicTime() = runTest {
        val rec = FakeRecorder(this)
        val receipt = Receipt()
        val hub = hub(rec, receipt)
        assertTrue(!rec.open)
        val got = hub.window(3_000, MicPurpose.LISTEN) { frames -> frames.toList().size }
        assertTrue(got in 28..30, "frames until maxMs: $got")
        assertEquals(1, rec.starts)
        assertEquals(1, rec.stops)
        assertEquals(3L, receipt.micSeconds)
    }

    @Test
    fun nestedWindowsShareOneRecorderAndCloseItWhenTheLastEnds() = runTest {
        val rec = FakeRecorder(this)
        val receipt = Receipt()
        val hub = hub(rec, receipt)
        hub.window(5_000, MicPurpose.VERIFY) { _ ->
            delay(1_000)
            hub.window(2_000, MicPurpose.YES) { inner -> inner.first() }
            assertTrue(rec.open, "the outer window still holds the mic")
            delay(500)
        }
        assertEquals(1, rec.starts)
        assertEquals(1, rec.stops)
        assertTrue(!rec.open)
        assertEquals(2L, receipt.micSeconds, "1.6 s open once, rounded up, not counted twice")
    }

    @Test
    fun aWindowClosesOnException() = runTest {
        val rec = FakeRecorder(this)
        val hub = hub(rec, Receipt())
        assertFailsWith<IllegalStateException> {
            hub.window(4_000, MicPurpose.LISTEN) { _ -> delay(200); error("boom") }
        }
        assertTrue(!rec.open)
        assertEquals(1, rec.stops)
    }

    @Test
    fun aWindowClosesOnMaxMsEvenIfTheBlockKeepsRunning() = runTest {
        val rec = FakeRecorder(this)
        val receipt = Receipt()
        val hub = hub(rec, receipt)
        val job = launch {
            hub.window(1_000, MicPurpose.CALIBRATION) { _ -> delay(10_000) }
        }
        delay(1_500)
        assertTrue(!rec.open, "closed at maxMs")
        job.join()
        assertEquals(1L, receipt.micSeconds)
        assertEquals(1, rec.stops)
    }

    @Test
    fun noRecorderWithoutAWindow() = runTest {
        val rec = FakeRecorder(this)
        hub(rec, Receipt())
        advanceUntilIdle()
        assertEquals(0, rec.starts)
    }

    @Test
    fun windowsOneAfterAnotherEachOpenTheMic() = runTest {
        val rec = FakeRecorder(this)
        val receipt = Receipt()
        val hub = hub(rec, receipt)
        hub.window(500, MicPurpose.LISTEN) { it.toList() }
        delay(10_000)
        hub.window(500, MicPurpose.YES) { it.toList() }
        assertEquals(2, rec.starts)
        assertEquals(2, rec.stops)
        assertEquals(1L, receipt.micSeconds, "2 × 0.5 s")
    }

    @Test
    fun aFailedStartLeavesNoWindowOpenAndTheNextWindowOpensTheMic() = runTest {
        val rec = FakeRecorder(this)
        val receipt = Receipt()
        val hub = hub(rec, receipt)
        rec.failNextStart = true
        val e = assertFailsWith<IllegalStateException> {
            hub.window(1_000, MicPurpose.LISTEN) { it.toList() }
        }
        assertEquals("mic busy", e.message)
        assertEquals(0, hub.openWindows, "a failed start leaves no window open")
        assertEquals(0L, receipt.micSeconds, "no mic time for a mic that never opened")

        val got = hub.window(1_000, MicPurpose.LISTEN) { frames -> frames.toList().size }
        assertTrue(got in 8..10, "the next window gets frames: $got")
        assertEquals(2, rec.starts, "the next window starts a new recorder")
        assertEquals(0, hub.openWindows)
        assertTrue(!rec.open)
        assertEquals(1L, receipt.micSeconds)
    }

    private fun TestScope.mutedHub(rec: FakeRecorder, receipt: Receipt, chup: () -> Boolean) =
        AudioHub(backgroundScope, StandardTestDispatcher(testScheduler), { rec }, { receipt }, { testScheduler.currentTime }, muted = chup)

    @Test
    fun inChupAWindowGetsNoFramesAndNeverStartsTheMic() = runTest {
        val rec = FakeRecorder(this)
        val receipt = Receipt()
        val hub = mutedHub(rec, receipt) { true }
        assertEquals(0, hub.window(3_000, MicPurpose.LISTEN) { frames -> frames.toList().size })
        assertEquals(0, rec.starts)
        assertEquals(0L, receipt.micSeconds)
        assertEquals(0, hub.openWindows)
    }

    @Test
    fun chupClosesAnOpenMicAtOnceAndCountsItsTimeOnce() = runTest {
        val rec = FakeRecorder(this)
        val receipt = Receipt()
        var chup = false
        val hub = mutedHub(rec, receipt) { chup }
        hub.window(5_000, MicPurpose.POWER_RESTORE) { _ ->
            delay(1_000)
            chup = true
            hub.cut()
            assertTrue(!rec.open, "chup closes the mic now, not at the window's end")
            delay(1_000)
        }
        assertEquals(1, rec.starts)
        assertEquals(1, rec.stops)
        assertEquals(1L, receipt.micSeconds)
    }

    @Test
    fun afterChupEndsTheNextWindowOpensTheMicAgain() = runTest {
        val rec = FakeRecorder(this)
        var chup = false
        val hub = mutedHub(rec, Receipt()) { chup }
        hub.window(5_000, MicPurpose.POWER_RESTORE) { _ ->
            delay(500)
            chup = true
            hub.cut()
            delay(500)
            chup = false
            val n = hub.window(1_000, MicPurpose.LISTEN) { inner -> inner.toList().size }
            assertTrue(n > 0, "the mic opened again for the new window: $n frames")
        }
        assertEquals(2, rec.starts)
        assertEquals(2, rec.stops)
        assertTrue(!rec.open)
    }
}
