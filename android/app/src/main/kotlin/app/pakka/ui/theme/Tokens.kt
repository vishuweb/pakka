package app.pakka.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/** UI-UX §3.1 and §3.6. The dock background is true black in both palettes. */
@Immutable
data class DockPalette(
    val digit: Color,
    val idle: Color,
    val glyph: Color,
    val receipt: Color,
    val fault: Color,
    val brightness: Float,
)

val DockBlack = Color(0xFF000000)

/** [DockPalette.brightness] is replaced by the level chosen at setup ("read 26 from the pillow"). */
val NightDock = DockPalette(
    digit = Color(0xFFE08A00),
    idle = Color(0xFF8F5A00),
    glyph = Color(0xFFC27400),
    receipt = Color(0xFFA86A1A),
    fault = Color(0xFFE0533D),
    brightness = 0.02f,
)

val DayDock = DockPalette(
    digit = Color(0xFFFFB21E),
    idle = Color(0xFFFFB21E),
    glyph = Color(0xFFF0A420),
    receipt = Color(0xFFD09A4A),
    fault = Color(0xFFFF6A50),
    brightness = 0.4f,
)

val LocalDockPalette = staticCompositionLocalOf { NightDock }

/**
 * Setup and settings screens: Material 3 roles from [PakkaTheme], so dynamic colour and dark mode reach every
 * screen. Read inside composables only. [pass] stays green (success must not take the wallpaper's hue).
 */
object SetupColors {
    val ink: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurface
    val inkSoft: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val surface: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surface
    val panel: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceContainer
    val outline: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outline
    val mango: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
    val pass: Color @Composable @ReadOnlyComposable get() =
        if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) PassDark else PassLight
    val fault: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.error
}

private val PassLight = Color(0xFF146C2E)
private val PassDark = Color(0xFF6DD58C)

/** UI-UX §3.3 and §3.4: dock sizes in physical millimetres. */
object DockDimens {
    const val DIGIT_MM = 55f
    const val DIGIT_NARROW_MM = 48f
    const val NARROW_BELOW_MM = 140f
    const val STATE_GLYPH_MM = 22f
    const val DEVICE_GLYPH_MM = 16f
    const val MODIFIER_MM = 10f
    const val RECEIPT_MM = 6f
    const val CROSS_MM = 40f
    const val MARGIN_TOP_MM = 6f
    const val MARGIN_MM = 10f
    const val GUTTER_MM = 4f
    const val LEFT_RAIL_MM = 32f
    const val RIGHT_RAIL_MM = 24f

    /** Gap between digits as a share of the digit height (BigNumber). */
    const val DIGIT_GAP = 0.12f

    /**
     * Portrait (the phone upright): the digits' height so [digits] of them fit across [widthMm] of content,
     * never above the narrow size. A 69 mm-wide phone leaves 49 mm, so "26" is about 39 mm tall.
     */
    fun portraitDigitMm(widthMm: Float, digits: Int): Float {
        val n = digits.coerceAtLeast(1)
        return minOf(DIGIT_NARROW_MM, widthMm / (n * DIGIT_WIDTH + (n - 1) * DIGIT_GAP))
    }

    /** Digit width as a share of its height; the same as `Segments.WIDTH`. */
    const val DIGIT_WIDTH = 0.56f

    /** The listen bar's full width: 4 segments of 16 mm and 3 gaps of 3 mm. */
    const val LISTEN_BAR_MM = 73f

    /** The fan pips' full width: 5 pips of 12 mm and 4 gaps of 4 mm. */
    const val PIPS_MM = 76f

    /** How much a view [naturalMm] wide must shrink to fit [availMm]; 1 when it fits (it never grows). */
    fun fitScale(availMm: Float, naturalMm: Float): Float = if (availMm <= 0f) 1f else minOf(1f, availMm / naturalMm)

    /** The digits' height: [wantMm], but never taller than [heightMm] or wider than [widthMm] of their box. */
    fun fitDigitMm(wantMm: Float, widthMm: Float, heightMm: Float, digits: Int): Float {
        val n = digits.coerceAtLeast(1)
        return minOf(wantMm, heightMm, widthMm / (n * DIGIT_WIDTH + (n - 1) * DIGIT_GAP))
    }
}

/** Physical millimetres to dp, from the panel's real density (`ydpi`), not the nominal 160 dpi. */
@Composable
fun mm(v: Float): Dp {
    val ydpi = LocalContext.current.resources.displayMetrics.ydpi
    return with(LocalDensity.current) { (v / 25.4f * ydpi).toDp() }
}
