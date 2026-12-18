package app.pakka.camera

import app.pakka.core.model.DisplayRead
import app.pakka.core.vision.digits.DigitGeometry
import app.pakka.core.vision.digits.Grey
import app.pakka.core.vision.digits.SegmentReader
import app.pakka.core.vision.digits.SevenSegRaster
import app.pakka.dock.FrameUse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A11 with a fake camera: rendered frames (simulated images) pushed every 100 ms of virtual time. */
class DisplayReaderTest {
    private class FakeFeed : FrameFeed {
        var sink: ((Long, Grey, FloatArray?) -> Unit)? = null
        var starts = 0
        var stops = 0
        override fun start(sink: (Long, Grey, FloatArray?) -> Unit) { this.sink = sink; starts++ }
        override fun stop() { sink = null; stops++ }
    }

    private class MemStore(var saved: CropCalibration?) : CropStore {
        override fun load() = saved
        override fun save(c: CropCalibration) { saved = c }
        override fun clear() { saved = null }
    }

    private class FakeCapture(var on: Boolean = true) : DisplayCapture {
        val shots = mutableListOf<DisplayShot>()
        override fun on() = on
        override suspend fun save(shot: DisplayShot): Int {
            shots += shot
            return shot.frames.size
        }
    }

    private val quad = SevenSegRaster.quad()
    private val setup = SevenSegRaster.Scene(quad, seed = 1)
    private val level = floatArrayOf(0f, 0f, 9.81f)
    private val tilted = floatArrayOf(0f, 0.5f, 9.8f)   // about 3°

    private val cal: CropCalibration = run {
        val r = assertNotNull(SegmentReader.calibrate(DigitGeometry(quad), SevenSegRaster.render("25", setup), 25))
        CropCalibration(240, 160, 0, quad, r.offRef, r.setupContrast, 2f, 20_000_000L, 200, 0.5f, level.toList(), 25, 0L)
    }

    private inner class Rig(scope: TestScope, stored: CropCalibration? = cal, capture: DisplayCapture? = null) {
        val feed = FakeFeed()
        val store = MemStore(stored)
        val clock = { scope.testScheduler.currentTime * 1_000_000L }
        val reader = DisplayReader(store, scope.backgroundScope, clock, idleStopMs = 15_000, capture = capture).also { it.attach(feed) }

        /** Pushes [frame] with [gravity] every 100 ms from now for [ms]. */
        fun frames(scope: CoroutineScope, ms: Long, gravity: FloatArray = level, frame: (Int) -> Grey) = scope.launch {
            var i = 0
            while (i * 100L <= ms) {
                feed.sink?.invoke(clock(), frame(i), gravity)
                i++
                delay(100)
            }
        }
    }

    @Test
    fun notSetUpMeansNoEvidenceAndNoCamera() = runTest {
        val r = Rig(this, stored = null)
        r.reader.prepare()
        assertNull(r.reader.read(500_000_000L))
        assertEquals(0, r.feed.starts)
    }

    @Test
    fun readsTheNewValueAndIgnoresFramesBeforeTheWindow() = runTest {
        val r = Rig(this)
        r.reader.prepare()
        assertEquals(1, r.feed.starts)
        val old = SevenSegRaster.render("24", setup.copy(seed = 2))
        val new = SevenSegRaster.render("26", setup.copy(seed = 3))
        r.frames(this, 2_000) { i -> if (i < 7) old else new }   // the display changes at 0.7 s
        val got = r.reader.read(notBeforeNs = 650_000_000L)
        assertEquals(26, assertIs<DisplayRead.Value>(got, "$got").tempC)
    }

    @Test
    fun aDarkDisplayIsDarkAtTheDeadline() = runTest {
        val r = Rig(this)
        r.reader.prepare()
        val dark = SevenSegRaster.render("26", setup.copy(brightness = 0.05f, seed = 4))
        r.frames(this, 4_000) { dark }
        assertEquals(DisplayRead.Dark, r.reader.read(500_000_000L))
        assertTrue(testScheduler.currentTime in 3_000L..3_200L, "gave up at the deadline: ${testScheduler.currentTime}")
    }

    @Test
    fun noFramesAtAllIsNoEvidence() = runTest {
        val r = Rig(this)
        r.reader.prepare()
        assertNull(r.reader.read(500_000_000L))
    }

    @Test
    fun aMovedPhoneIsRelocatedAndTheNewPlaceIsKept() = runTest {
        val r = Rig(this)
        r.reader.prepare()
        val moved = SevenSegRaster.render("26", setup.copy(shiftX = 50f, seed = 5))
        r.frames(this, 2_000, gravity = tilted) { moved }
        val got = r.reader.read(500_000_000L)
        assertEquals(26, assertIs<DisplayRead.Value>(got, "$got").tempC)
        val saved = assertNotNull(r.store.saved)
        assertTrue(abs(saved.quad[0].x - quad[0].x - 50f) <= 1f, "${saved.quad[0]} vs ${quad[0]}")
        assertEquals(tilted.toList(), saved.gravity)
        assertTrue("moved" in r.reader.status(), r.reader.status())
    }

    @Test
    fun aMovedPhoneThatCantBeRelocatedGivesNoEvidence() = runTest {
        val r = Rig(this)
        r.reader.prepare()
        val darkMoved = SevenSegRaster.render("26", setup.copy(shiftX = 50f, brightness = 0.05f, seed = 6))
        r.frames(this, 4_000, gravity = tilted) { darkMoved }
        assertNull(r.reader.read(500_000_000L), "capped at ACKNOWLEDGED: the beep decides")
        assertEquals(cal, r.store.saved, "nothing saved")
    }

    @Test
    fun aDifferentFrameSizeIsNoEvidence() = runTest {
        val r = Rig(this, stored = cal.copy(frameW = 4000, frameH = 3000))
        r.reader.prepare()
        r.frames(this, 4_000) { SevenSegRaster.render("26", setup) }
        assertNull(r.reader.read(500_000_000L))
        assertTrue("size" in r.reader.status(), r.reader.status())
    }

    @Test
    fun theCameraStopsWhenIdleAndForgettingTheCropStopsIt() = runTest {
        val r = Rig(this)
        r.reader.prepare()
        delay(14_000)
        assertEquals(0, r.feed.stops)
        delay(2_000)
        assertEquals(1, r.feed.stops)
        r.reader.prepare()
        assertEquals(2, r.feed.starts)
        r.reader.forget()
        assertNull(r.store.saved)
        assertEquals(2, r.feed.stops)
        assertNotEquals(0, r.reader.status().length)
    }

    @Test
    fun finishStopsTheCameraAndCountsTheFramesItRead() = runTest {
        val r = Rig(this)
        r.reader.prepare()
        val f = SevenSegRaster.render("24", setup.copy(seed = 2))
        r.frames(this, 400) { f }.join()
        assertEquals(FrameUse(5, 0), r.reader.finish())
        assertEquals(1, r.feed.stops, "the camera stops when the action ends")
        assertEquals(FrameUse.NONE, r.reader.finish(), "counted once")
        assertEquals(1, r.feed.stops)
    }

    @Test
    fun aConsentedCaptureGetsTheReadsOwnFramesFromItsWindow() = runTest {
        val cap = FakeCapture()
        val r = Rig(this, capture = cap)
        r.reader.prepare()
        val old = SevenSegRaster.render("24", setup.copy(seed = 2))
        val new = SevenSegRaster.render("26", setup.copy(seed = 3))
        val job = r.frames(this, 3_000) { i -> if (i < 7) old else new }
        val got = assertIs<DisplayRead.Value>(r.reader.read(1_000_000_000L))
        assertEquals(26, got.tempC)
        val shot = cap.shots.single()
        assertEquals(got, shot.decision)
        assertEquals(1_000_000_000L, shot.notBeforeNs)
        assertTrue(shot.frames.isNotEmpty() && shot.frames.all { it.ts >= 1_000_000_000L }, "only the window's frames")
        for (f in shot.frames) {
            val p = f.patch
            assertTrue(quad.all { it.x >= p.x0 && it.x < p.x0 + p.w && it.y >= p.y0 && it.y < p.y0 + p.h }, "the patch holds the box")
            assertEquals(new.at((p.x0 + 5).toFloat(), (p.y0 + 3).toFloat()), p.pixel(5, 3).toFloat(), "the frame's own pixels")
        }
        job.cancel()
        assertEquals(shot.frames.size, r.reader.finish().saved)
    }

    @Test
    fun aCaptureKeepsAtMostSixFramesAndAlwaysTheLast() = runTest {
        val cap = FakeCapture()
        val r = Rig(this, capture = cap)
        r.reader.prepare()
        val dark = SevenSegRaster.render("26", setup.copy(brightness = 0.05f, seed = 4))
        r.frames(this, 4_000) { dark }
        assertEquals(DisplayRead.Dark, r.reader.read(500_000_000L))
        val shot = cap.shots.single()
        assertEquals(6, shot.frames.size)
        assertEquals(shot.frames.map { it.ts }.sorted().distinct(), shot.frames.map { it.ts })
        assertTrue(shot.frames.last().ts >= 2_900_000_000L, "the newest frame at the deadline: ${shot.frames.last().ts}")
        assertTrue(shot.frames.first().ts < 1_000_000_000L, "spread over the window: ${shot.frames.first().ts}")
    }

    @Test
    fun withoutConsentNothingIsKept() = runTest {
        val cap = FakeCapture(on = false)
        val r = Rig(this, capture = cap)
        r.reader.prepare()
        val f = SevenSegRaster.render("26", setup.copy(seed = 3))
        r.frames(this, 2_000) { f }
        assertEquals(26, assertIs<DisplayRead.Value>(r.reader.read(500_000_000L)).tempC)
        assertEquals(emptyList(), cap.shots)
        assertEquals(0, r.reader.finish().saved)
    }
}
