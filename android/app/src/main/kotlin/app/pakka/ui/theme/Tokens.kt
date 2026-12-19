package app.pakka.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/** UI-UX §3.1 and §3.6. The dock background is true black; [brightness] sets the window brightness by night and day. */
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

/**
 * Dock design A, the bedside clock (D-31). By day: warm white text, amber for the button, green for "pakka" and for
 * the "Haan" pill. At night everything is one dim red (kinder to eyes adjusted to the dark); success, beep, sent and
 * failure still differ by glyph and word. Contrast on black: day text 17:1, muted 6.6:1; night text 5.7:1, muted
 * 4.6:1. Night results at 5.7:1 are below UI-UX §6's 7.8:1: one red cannot reach it (D-31).
 */
@Immutable
data class BedsidePalette(
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val success: Color,
    val onSuccess: Color,
    val fault: Color,
    val line: Color,
    val demoDigits: Color,
)

val DayBedside = BedsidePalette(
    text = Color(0xFFF3E9D6),
    muted = Color(0xFF9A8F7D),
    accent = Color(0xFFFFB21E),
    onAccent = Color(0xFF000000),
    success = Color(0xFF6DD58C),
    onSuccess = Color(0xFF00210B),
    fault = Color(0xFFFF6A50),
    line = Color(0xFF4A3F2E),
    demoDigits = Color(0xFF7FE3FF),
)

val NightBedside = BedsidePalette(
    text = Color(0xFFE5543A),
    muted = Color(0xFFC84E36),
    accent = Color(0xFFE5543A),
    onAccent = Color(0xFF000000),
    success = Color(0xFFE5543A),
    onSuccess = Color(0xFF000000),
    fault = Color(0xFFE5543A),
    line = Color(0xFF6E2618),
    demoDigits = Color(0xFFC84E36),
)

fun bedsidePalette(night: Boolean) = if (night) NightBedside else DayBedside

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
    const val MARGIN_TOP_MM = 6f

    /** Gap between digits as a share of the digit height (SegmentDigits). */
    const val DIGIT_GAP = 0.12f

    /** Digit width as a share of its height; the same as `Segments.WIDTH`. */
    const val DIGIT_WIDTH = 0.56f
}

/** Physical millimetres to dp, from the panel's real density (`ydpi`), not the nominal 160 dpi. */
@Composable
fun mm(v: Float): Dp {
    val ydpi = LocalContext.current.resources.displayMetrics.ydpi
    return with(LocalDensity.current) { (v / 25.4f * ydpi).toDp() }
}
