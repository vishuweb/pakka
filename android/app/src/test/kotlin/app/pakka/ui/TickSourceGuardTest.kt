package app.pakka.ui

import app.pakka.ui.theme.PakkaDark
import app.pakka.ui.theme.PakkaLight
import androidx.compose.ui.graphics.Color
import java.io.File
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * S7-5: a tick means a display reading, so no setup or settings screen draws one. A chosen chip shows by its fill and
 * an unchosen one by its edge, each at least 3:1 on the card it sits on.
 */
class TickSourceGuardTest {
    @Test
    fun noSetupScreenDrawsATick() {
        val files = listOf("ui/setup", "ui/settings", "ui/theme").flatMap { d ->
            File(MAIN, d).walkTopDown().filter { it.extension == "kt" }.toList()
        }
        assertTrue(files.size > 5, "the sources are found")
        val tick = Regex("""PakkaIcons\.Check\b|Icons\.[A-Za-z.]*\.Check\b""")
        for (f in files) assertFalse(tick.containsMatchIn(codeOnly(f.readText())), "${f.name} draws a tick")
        val chip = File(MAIN, "ui/theme/PakkaComponents.kt").readText()
        assertTrue("selectedContainerColor" in chip && "colorScheme.outline" in chip, "the chip is filled when chosen, edged when not")
    }

    @Test
    fun theChosenFillAndTheEdgeAreEachAtLeast3To1OnTheCard() {
        for (s in listOf(PakkaLight, PakkaDark)) {
            val card = s.surfaceContainerHighest
            assertTrue(contrast(s.primary, card) >= 3.0, "the chosen fill on the card: ${contrast(s.primary, card)}")
            assertTrue(contrast(s.outline, card) >= 3.0, "an unchosen chip's edge on the card: ${contrast(s.outline, card)}")
            assertTrue(contrast(s.onPrimary, s.primary) >= 4.5, "the chosen chip's label")
        }
    }

    private fun contrast(a: Color, b: Color): Double {
        fun lin(v: Float): Double = if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        fun lum(c: Color) = 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
        val (hi, lo) = listOf(lum(a), lum(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }
}
