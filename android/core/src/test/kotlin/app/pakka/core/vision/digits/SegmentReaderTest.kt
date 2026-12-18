package app.pakka.core.vision.digits

import app.pakka.core.model.DisplayRead
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Plan 1 C9: the seven-segment reader on rendered displays (simulated images, not camera frames). */
class SegmentReaderTest {
    private val quad = SevenSegRaster.quad()
    private val setup = SevenSegRaster.Scene(quad, seed = 1)
    private fun text(n: Int) = n.toString().padStart(2, '0')

    /** Calibrated as at setup: the display shows 25 and the child confirms it. */
    private val reader = assertNotNull(SegmentReader.calibrate(DigitGeometry(quad), SevenSegRaster.render("25", setup), shown = 25))

    @Test
    fun homographyMapsTheFourCornersAndIsExactInBetween() {
        val src = listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f))
        val dst = listOf(Pt(10f, 20f), Pt(110f, 30f), Pt(100f, 120f), Pt(5f, 100f))
        val h = Homography.fromQuads(src, dst)
        src.zip(dst).forEach { (s, d) ->
            val m = h.map(s)
            assertTrue(abs(m.x - d.x) < 1e-3 && abs(m.y - d.y) < 1e-3, "$s -> $m, want $d")
        }
        val back = Homography.fromQuads(dst, src)
        val p = Pt(0.3f, 0.7f)
        val round = back.map(h.map(p))
        assertTrue(abs(round.x - p.x) < 1e-4 && abs(round.y - p.y) < 1e-4, "$round")
        val identity = Homography.fromQuads(src, src).map(Pt(0.25f, 0.5f))
        assertTrue(abs(identity.x - 0.25f) < 1e-5 && abs(identity.y - 0.5f) < 1e-5)
        assertFailsWith<IllegalArgumentException> { Homography.fromQuads(src, List(4) { Pt(1f, 1f) }) }
    }

    @Test
    fun theGeometryHas126SamplePoints() {
        val g = DigitGeometry(quad)
        assertEquals(126 * 2, g.samplePoints.size)
        assertEquals(2 * 2 * 9 * 2, g.gapPoints.size)
    }

    @Test
    fun everyValueFrom16To32ReadsBackExactlyThroughA10DegreeView() {
        for (n in 16..32) {
            val r = reader.read(SevenSegRaster.render(text(n), setup.copy(seed = 100L + n)))
            val v = assertIs<DisplayRead.Value>(r, "$n read as $r")
            assertEquals(n, v.tempC)
            assertTrue(v.margin >= 0.35f, "$n margin ${v.margin}")
        }
    }

    @Test
    fun smallBlurredDigitsAbout21PxTallStillReadEveryValue() {
        val q = SevenSegRaster.quad(scale = 0.3f)   // 21 px digits; Day 1 check 2 wants at least 20 px
        val s = SevenSegRaster.Scene(q, blurSigma = 1.5f, noiseSigma = 10f, seed = 3)
        val small = assertNotNull(SegmentReader.calibrate(DigitGeometry(q), SevenSegRaster.render("25", s), shown = 25))
        for (n in 16..32) {
            val r = small.read(SevenSegRaster.render(text(n), s.copy(seed = 300L + n)))
            assertEquals(n, assertIs<DisplayRead.Value>(r, "$n read as $r").tempC)
            assertTrue((r as DisplayRead.Value).margin >= 0.2f, "$n margin ${r.margin}")
        }
    }

    @Test
    fun aDisplayAtTenPercentIsDarkAndAtThirtyFivePercentStillReads() {
        assertEquals(DisplayRead.Dark, reader.read(SevenSegRaster.render("26", setup.copy(brightness = 0.10f, seed = 7))))
        assertEquals(DisplayRead.Dark, reader.read(SevenSegRaster.render("26", setup.copy(brightness = 0f, seed = 8))))
        val dim = reader.read(SevenSegRaster.render("26", setup.copy(brightness = 0.35f, seed = 9)))
        assertEquals(26, assertIs<DisplayRead.Value>(dim, "$dim").tempC)
    }

    @Test
    fun randomNoiseIsInvalid() {
        for (seed in 1L..50L) {
            assertEquals(DisplayRead.Invalid, reader.read(SevenSegRaster.noise(240, 160, seed)), "seed $seed")
        }
    }

    @Test
    fun aDeadSegmentReadsAsTheTableSaysNeverAsANearGuess() {
        // An 8 without its centre bar is a 0: "28" reads 20.
        val r = reader.read(SevenSegRaster.render("28", setup.copy(dead = setOf(1 to 6), seed = 11)))
        assertEquals(20, assertIs<DisplayRead.Value>(r, "$r").tempC)
        // A 6 without its lower right is no digit: "26" is not read as 26.
        assertEquals(DisplayRead.Invalid, reader.read(SevenSegRaster.render("26", setup.copy(dead = setOf(1 to 2), seed = 12))))
    }

    @Test
    fun aSegmentCaughtHalfWayIsInvalidNotTheNearerDigit() {
        // The 6's segment b half lit: 6 or 8? Neither is read (a mid-change frame).
        for (seed in 30L..39L) {
            assertEquals(DisplayRead.Invalid, reader.read(SevenSegRaster.render("26", setup.copy(half = setOf(1 to 1), seed = seed))), "seed $seed")
        }
    }

    @Test
    fun glareInADigitsHoleIsInvalid() {
        val glare = listOf(Triple(72f, 50f, 6f))   // the second digit's lower hole
        assertEquals(DisplayRead.Invalid, reader.read(SevenSegRaster.render("26", setup.copy(spots = glare, seed = 14))))
    }

    @Test
    fun aWashedOutPanelIsInvalid() {
        assertEquals(DisplayRead.Invalid, reader.read(SevenSegRaster.render("26", setup.copy(wash = 110f, seed = 15))))
        val r = reader.read(SevenSegRaster.render("26", setup.copy(wash = 40f, seed = 16)))
        assertEquals(26, assertIs<DisplayRead.Value>(r, "a little light on the panel still reads: $r").tempC)
    }

    @Test
    fun codesAndValuesOutside16To32AreInvalid() {
        for (t in listOf("--", "E1", "88", "12", "35")) {
            assertEquals(DisplayRead.Invalid, reader.read(SevenSegRaster.render(t, setup.copy(seed = t.hashCode().toLong()))), t)
        }
    }

    @Test
    fun aFiftyPixelShiftOfTheWholeImageIsInvalid() {
        for (dx in listOf(50f, -50f)) {
            assertEquals(DisplayRead.Invalid, reader.read(SevenSegRaster.render("26", setup.copy(shiftX = dx, seed = 13))), "dx $dx")
        }
    }

    @Test
    fun aGeometryOutsideTheFrameIsInvalid() {
        val off = SegmentReader(DigitGeometry(SevenSegRaster.quad(cx = 230f)), reader.offRef, reader.setupContrast)
        assertEquals(DisplayRead.Invalid, off.read(SevenSegRaster.render("26", setup)))
    }

    @Test
    fun calibrationRefusesAFlatImageAndFindsAQuadDraggedThreePixelsOff() {
        val flat = GreyPlane(240, 160, 240, ByteArray(240 * 160) { 40 })
        assertNull(SegmentReader.calibrate(DigitGeometry(quad), flat, shown = 25))
        val dragged = quad.map { Pt(it.x + 3f, it.y - 2f) }
        val best = assertNotNull(SegmentReader.calibrateNear(dragged, SevenSegRaster.render("25", setup), shown = 25))
        val r = best.read(SevenSegRaster.render("24", setup.copy(seed = 21)))
        assertEquals(24, assertIs<DisplayRead.Value>(r, "$r").tempC)
    }
}
