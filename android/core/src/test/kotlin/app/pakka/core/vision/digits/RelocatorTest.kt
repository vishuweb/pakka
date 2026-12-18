package app.pakka.core.vision.digits

import app.pakka.core.model.DisplayRead
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Plan 2 A11 Step 3's re-location, on rendered displays (simulated images). */
class RelocatorTest {
    private val quad = SevenSegRaster.quad()
    private val setup = SevenSegRaster.Scene(quad, seed = 1)
    private val reader = assertNotNull(SegmentReader.calibrate(DigitGeometry(quad), SevenSegRaster.render("25", setup), shown = 25))

    @Test
    fun findsTheDigitsAfterTheWholeViewMovesFiftyPixels() {
        for ((dx, dy) in listOf(50f to 0f, -50f to 0f, 30f to 40f, -40f to -35f)) {
            val moved = SevenSegRaster.render("26", setup.copy(shiftX = dx, shiftY = dy, seed = 2))
            assertEquals(DisplayRead.Invalid, reader.read(moved), "before re-location ($dx, $dy)")
            val found = assertNotNull(Relocator.find(reader, moved, radius = 80), "($dx, $dy)")
            assertTrue(abs(found.dx - dx) <= 1f && abs(found.dy - dy) <= 1f, "($dx, $dy) found (${found.dx}, ${found.dy})")
            val r = reader.withGeometry(reader.geom.shifted(found.dx, found.dy)).read(moved)
            assertEquals(26, assertIs<DisplayRead.Value>(r, "$r").tempC)
        }
    }

    @Test
    fun aDarkDisplayOrNoiseIsNotFound() {
        assertNull(Relocator.find(reader, SevenSegRaster.render("26", setup.copy(shiftX = 40f, brightness = 0.05f, seed = 3)), radius = 80))
        assertNull(Relocator.find(reader, SevenSegRaster.noise(240, 160, 4), radius = 80))
    }

    @Test
    fun movedFurtherThanTheSearchIsNotFound() {
        assertNull(Relocator.find(reader, SevenSegRaster.render("26", setup.copy(shiftX = 70f, seed = 5)), radius = 40))
    }

    @Test
    fun twoDisplaysInViewAreAmbiguousAndNotFound() {
        // A second number on the same panel, 100 px to the right (some ACs show room and set temperature).
        val two = SevenSegRaster.render("26", setup.copy(w = 320, seed = 6, second = 110f to "24"))
        assertEquals(24, assertIs<DisplayRead.Value>(reader.withGeometry(reader.geom.shifted(110f, 0f)).read(two)).tempC, "both are in view")
        assertNull(Relocator.find(reader, two, radius = 120))
    }
}
