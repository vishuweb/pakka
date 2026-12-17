package app.pakka.ui

import androidx.compose.ui.graphics.Color
import app.pakka.ui.demo.DemoLayout
import app.pakka.ui.theme.DayDock
import app.pakka.ui.theme.DockDimens
import app.pakka.ui.theme.NightDock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The demo strip has its own band above the dock and follows the night palette. */
class DemoLayoutTest {
    @Test
    fun outOfDemoModeTheDigitsAreUnchanged() {
        assertEquals(55f, DemoLayout.digitMm(55f, 52f, demo = false))
    }

    @Test
    fun onA68mmPhoneTheDigitsShrinkToFitUnderTheBand() {
        val d = DemoLayout.digitMm(55f, 52f, demo = true)
        assertEquals(38f, d)
        assertTrue(d + DemoLayout.STRIP_MM + DockDimens.GUTTER_MM <= 52f)
    }

    @Test
    fun onATallPhoneTheDigitsStayFullSize() {
        assertEquals(55f, DemoLayout.digitMm(55f, 80f, demo = true))
    }

    @Test
    fun theDigitsNeverGoBelow20mm() {
        assertEquals(20f, DemoLayout.digitMm(55f, 25f, demo = true))
    }

    @Test
    fun atNightTheStripUsesTheNightPalette() {
        val c = DemoLayout.colors(night = true, palette = NightDock)
        assertEquals(NightDock.receipt, c.label)
        assertEquals(NightDock.idle, c.line)
        assertEquals(NightDock.idle, c.acDigits)
    }

    @Test
    fun byDayTheStripKeepsItsColours() {
        val c = DemoLayout.colors(night = false, palette = DayDock)
        assertEquals(Color(0xFFFFC93C), c.label)
        assertEquals(Color(0xFF7A8496), c.line)
        assertEquals(Color(0xFF7FE3FF), c.acDigits)
    }
}
