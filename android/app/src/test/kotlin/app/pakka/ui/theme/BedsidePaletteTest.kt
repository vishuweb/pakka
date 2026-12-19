package app.pakka.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The dock's colours (D-31, D-32), checked from the hex values, not by eye. */
class BedsidePaletteTest {
    /** WCAG 2 contrast of [c] on the dock's true black, from the sRGB relative luminance. */
    private fun onBlack(c: Color): Double {
        fun lin(v: Float): Double = if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        val l = 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
        return (l + 0.05) / 0.05
    }

    @Test
    fun nightResultsMeetTheNightResultContrast() {
        for ((name, c) in listOf("result" to NightBedside.result, "success" to NightBedside.success, "fault" to NightBedside.fault)) {
            val ratio = onBlack(c)
            assertTrue(ratio >= 7.8, "night $name is $ratio:1 on black, below UI-UX §6's 7.8:1")
        }
    }

    @Test
    fun nightIdleAndQuestionsStayTheDimRed() {
        val dim = Color(0xFFE5543A)
        assertEquals(dim, NightBedside.text)
        assertEquals(dim, NightBedside.accent)
        assertEquals(dim, NightBedside.yes, "the Haan pill is a question, not a result")
        assertEquals(Color(0xFFC84E36), NightBedside.muted)
        assertTrue(onBlack(dim) < 7.8, "the dim red is the quieter colour")
    }

    @Test
    fun theDayLookIsUnchanged() {
        assertEquals(DayBedside.text, DayBedside.result)
        assertEquals(Color(0xFF6DD58C), DayBedside.success)
        assertEquals(DayBedside.success, DayBedside.yes)
        assertEquals(Color(0xFF00210B), DayBedside.onYes)
        assertEquals(Color(0xFFFF6A50), DayBedside.fault)
    }
}
