package app.pakka.ui

import app.pakka.ui.dock.Segments
import app.pakka.ui.theme.DockDimens
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Upright, the dock's number is sized to the phone's width so it never runs off the screen. */
class PortraitLayoutTest {
    private fun widthOf(digits: Int, heightMm: Float) =
        heightMm * (digits * Segments.WIDTH + (digits - 1) * DockDimens.DIGIT_GAP)

    @Test
    fun onA69mmPhoneTwoDigitsFitTheWidth() {
        val content = 69f - 2 * DockDimens.MARGIN_MM
        val h = DockDimens.portraitDigitMm(content, 2)
        assertTrue(h > 35f, "the number stays big: $h mm")
        assertTrue(widthOf(2, h) <= content + 0.01f)
    }

    @Test
    fun threeDigitsShrinkToFitToo() {
        val h = DockDimens.portraitDigitMm(49f, 3)
        assertTrue(widthOf(3, h) <= 49.01f)
        assertTrue(h < DockDimens.portraitDigitMm(49f, 2))
    }

    @Test
    fun onAWidePhoneTheDigitsStopAtTheNarrowSize() {
        assertEquals(DockDimens.DIGIT_NARROW_MM, DockDimens.portraitDigitMm(200f, 2))
    }

    @Test
    fun theListenBarAndFanPipsShrinkToAnUprightPhone() {
        val content = 69f - 2 * DockDimens.MARGIN_MM
        val bar = DockDimens.fitScale(content, DockDimens.LISTEN_BAR_MM)
        val pips = DockDimens.fitScale(content, DockDimens.PIPS_MM)
        assertTrue(DockDimens.LISTEN_BAR_MM * bar <= content + 0.01f)
        assertTrue(DockDimens.PIPS_MM * pips <= content + 0.01f)
        // All four segments and all five pips are drawn, each still big enough to see across the room.
        assertTrue(16f * bar >= 10f, "segment ${16f * bar} mm")
        assertTrue(12f * pips >= 7.5f, "pip ${12f * pips} mm")
    }

    @Test
    fun onAWideScreenNothingGrows() {
        assertEquals(1f, DockDimens.fitScale(120f, DockDimens.PIPS_MM))
        assertEquals(1f, DockDimens.fitScale(0f, DockDimens.PIPS_MM))
    }

    @Test
    fun theDigitsNeverOverflowTheirBox() {
        // Upright with the rail and receipt: 44 mm wide but only 28 mm of height left for the number.
        val h = DockDimens.fitDigitMm(DockDimens.portraitDigitMm(44f, 2), 44f, 28f, 2)
        assertEquals(28f, h)
        assertTrue(widthOf(2, h) <= 44.01f)
        // Landscape, plenty of room: the size asked for.
        assertEquals(DockDimens.DIGIT_MM, DockDimens.fitDigitMm(DockDimens.DIGIT_MM, 100f, 80f, 2))
    }
}
