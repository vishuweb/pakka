package app.pakka.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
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

/** Setup wizard and child view (daytime, handheld). */
object SetupColors {
    val ink = Color(0xFF14213D)
    val inkSoft = Color(0xFF4A5468)
    val surface = Color(0xFFFFFFFF)
    val panel = Color(0xFFEEF0F3)
    val outline = Color(0xFF7A8496)
    val mango = Color(0xFFFFC93C)
    val pass = Color(0xFF0B7A7A)
    val fault = Color(0xFFB3261E)
}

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
}

/** Physical millimetres to dp, from the panel's real density (`ydpi`), not the nominal 160 dpi. */
@Composable
fun mm(v: Float): Dp {
    val ydpi = LocalContext.current.resources.displayMetrics.ydpi
    return with(LocalDensity.current) { (v / 25.4f * ydpi).toDp() }
}
