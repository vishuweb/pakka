package app.pakka.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** G5: the setup colours come from Pakka amber, light and dark, and every pair that carries text reads (WCAG AA). */
class PakkaColorsTest {
    private val schemes = listOf("light" to PakkaLight, "dark" to PakkaDark)

    private fun ratio(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun surfaces(s: ColorScheme) = listOf(
        "surface" to s.surface,
        "surfaceContainerLowest" to s.surfaceContainerLowest,
        "surfaceContainerLow" to s.surfaceContainerLow,
        "surfaceContainer" to s.surfaceContainer,
        "surfaceContainerHigh" to s.surfaceContainerHigh,
        "surfaceContainerHighest" to s.surfaceContainerHighest,
    )

    /** HSV hue in degrees. */
    private fun hue(c: Color): Float {
        val mx = max(c.red, max(c.green, c.blue))
        val mn = min(c.red, min(c.green, c.blue))
        val d = mx - mn
        if (d == 0f) return 0f
        val h = when (mx) {
            c.red -> 60f * (((c.green - c.blue) / d) % 6f)
            c.green -> 60f * ((c.blue - c.red) / d + 2f)
            else -> 60f * ((c.red - c.green) / d + 4f)
        }
        return if (h < 0f) h + 360f else h
    }

    @Test
    fun everyTextPairMeetsAaInLightAndDark() {
        val low = mutableListOf<String>()
        for ((name, s) in schemes) {
            val pairs = mutableListOf(
                "onPrimary/primary" to (s.onPrimary to s.primary),
                "onPrimaryContainer/primaryContainer" to (s.onPrimaryContainer to s.primaryContainer),
                "onSecondaryContainer/secondaryContainer" to (s.onSecondaryContainer to s.secondaryContainer),
                "onError/error" to (s.onError to s.error),
                "onErrorContainer/errorContainer" to (s.onErrorContainer to s.errorContainer),
                "inverseOnSurface/inverseSurface" to (s.inverseOnSurface to s.inverseSurface),
            )
            for ((sn, bg) in surfaces(s)) {
                pairs += "onSurface/$sn" to (s.onSurface to bg)
                pairs += "onSurfaceVariant/$sn" to (s.onSurfaceVariant to bg)
                pairs += "primary/$sn" to (s.primary to bg)
                pairs += "error/$sn" to (s.error to bg)
            }
            for ((pn, p) in pairs) {
                val r = ratio(p.first, p.second)
                if (r < 4.5) low += "$name $pn: ${"%.2f".format(r)}"
            }
        }
        assertEquals(emptyList(), low)
    }

    @Test
    fun outlinesMeetThreeToOne() {
        for ((name, s) in schemes) {
            assertTrue(ratio(s.outline, s.surface) >= 3.0, "$name outline on surface")
            assertTrue(ratio(s.outline, s.surfaceContainer) >= 3.0, "$name outline on surfaceContainer")
        }
    }

    @Test
    fun passGreenReadsOnEverySurface() {
        for ((sn, bg) in surfaces(PakkaLight)) assertTrue(ratio(PassLight, bg) >= 4.5, "light pass on $sn")
        for ((sn, bg) in surfaces(PakkaDark)) assertTrue(ratio(PassDark, bg) >= 4.5, "dark pass on $sn")
    }

    @Test
    fun theAccentIsPakkaAmber() {
        val amber = hue(PakkaAmber)
        assertTrue(abs(amber - 39.5f) < 0.5f, "PakkaAmber's hue is $amber")
        for ((name, s) in schemes) {
            val h = hue(s.primary)
            assertTrue(abs(h - amber) <= 4f, "$name primary hue $h is not Pakka amber's $amber")
        }
    }

    /** Source check: the wallpaper (dynamic colour) no longer sets the setup colours. */
    @Test
    fun theWallpaperNoLongerPicksTheColours() {
        val theme = File("src/main/kotlin/app/pakka/ui/theme")
        val files = theme.walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(files.size >= 4, "run from the app module")
        val hits = files.filter { f -> f.readText().let { "dynamicLightColorScheme" in it || "dynamicDarkColorScheme" in it } }.map { it.name }
        assertEquals(emptyList(), hits)
    }
}
