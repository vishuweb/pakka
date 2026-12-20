package app.pakka.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

/*
 * Material 3 colours from Pakka amber for the setup and settings screens; light or dark follows the phone. Type is
 * [PakkaTypography] (the Material 3 roles in Mukta), motion is Material's standard scheme. The parent's dock keeps its
 * own palette ([BedsidePalette]).
 *
 * The schemes are Material's classic core palettes from the seed #FFB21E (HCT hue 76.9, chroma 57.3, tone 78):
 * primary at the seed's own chroma, secondary 16, tertiary hue + 60 at chroma 24, neutral 6, neutral variant 8, with
 * the standard M3 role tones. Error is Material's standard red. Every role is set, so nothing falls back to the
 * baseline purple. Light mode's main button is a deep golden brown with white text: amber itself can't carry white
 * text, and as text on cream it reads at only 1.7:1.
 */

/** The seed: the dock's button amber (UI-UX day.amber), so setup and the dock share one accent. */
val PakkaAmber = Color(0xFFFFB21E)

val PakkaLight = lightColorScheme(
    primary = Color(0xFF805600), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDDB0), onPrimaryContainer = Color(0xFF281800),
    inversePrimary = Color(0xFFFFBA44),
    secondary = Color(0xFF6F5B40), onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF9DEBB), onSecondaryContainer = Color(0xFF261904),
    tertiary = Color(0xFF506441), onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD2EABD), onTertiaryContainer = Color(0xFF0E2004),
    background = Color(0xFFFFF8F3), onBackground = Color(0xFF201B13),
    surface = Color(0xFFFFF8F3), onSurface = Color(0xFF201B13),
    surfaceVariant = Color(0xFFEFE0CF), onSurfaceVariant = Color(0xFF4F4539),
    surfaceTint = Color(0xFF805600),
    inverseSurface = Color(0xFF362F27), inverseOnSurface = Color(0xFFFBEFE2),
    error = Color(0xFFB3261E), onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
    outline = Color(0xFF817567), outlineVariant = Color(0xFFD2C4B4), scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFF8F3), surfaceDim = Color(0xFFE4D8CC),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFEF2E5),
    surfaceContainer = Color(0xFFF8ECDF), surfaceContainerHigh = Color(0xFFF2E6DA),
    surfaceContainerHighest = Color(0xFFEDE1D4),
    primaryFixed = Color(0xFFFFDDB0), primaryFixedDim = Color(0xFFFFBA44),
    onPrimaryFixed = Color(0xFF281800), onPrimaryFixedVariant = Color(0xFF614000),
    secondaryFixed = Color(0xFFF9DEBB), secondaryFixedDim = Color(0xFFDCC3A1),
    onSecondaryFixed = Color(0xFF261904), onSecondaryFixedVariant = Color(0xFF55442A),
    tertiaryFixed = Color(0xFFD2EABD), tertiaryFixedDim = Color(0xFFB6CEA3),
    onTertiaryFixed = Color(0xFF0E2004), onTertiaryFixedVariant = Color(0xFF394C2B),
)

val PakkaDark = darkColorScheme(
    primary = Color(0xFFFFBA44), onPrimary = Color(0xFF442C00),
    primaryContainer = Color(0xFF614000), onPrimaryContainer = Color(0xFFFFDDB0),
    inversePrimary = Color(0xFF805600),
    secondary = Color(0xFFDCC3A1), onSecondary = Color(0xFF3D2E16),
    secondaryContainer = Color(0xFF55442A), onSecondaryContainer = Color(0xFFF9DEBB),
    tertiary = Color(0xFFB6CEA3), onTertiary = Color(0xFF233517),
    tertiaryContainer = Color(0xFF394C2B), onTertiaryContainer = Color(0xFFD2EABD),
    background = Color(0xFF18130B), onBackground = Color(0xFFEDE1D4),
    surface = Color(0xFF18130B), onSurface = Color(0xFFEDE1D4),
    surfaceVariant = Color(0xFF4F4539), onSurfaceVariant = Color(0xFFD2C4B4),
    surfaceTint = Color(0xFFFFBA44),
    inverseSurface = Color(0xFFEDE1D4), inverseOnSurface = Color(0xFF362F27),
    error = Color(0xFFF2B8B5), onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18), onErrorContainer = Color(0xFFF9DEDC),
    outline = Color(0xFF9B8F80), outlineVariant = Color(0xFF4F4539), scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF3F382F), surfaceDim = Color(0xFF18130B),
    surfaceContainerLowest = Color(0xFF120D07), surfaceContainerLow = Color(0xFF201B13),
    surfaceContainer = Color(0xFF241F17), surfaceContainerHigh = Color(0xFF2F2921),
    surfaceContainerHighest = Color(0xFF3A342B),
    primaryFixed = Color(0xFFFFDDB0), primaryFixedDim = Color(0xFFFFBA44),
    onPrimaryFixed = Color(0xFF281800), onPrimaryFixedVariant = Color(0xFF614000),
    secondaryFixed = Color(0xFFF9DEBB), secondaryFixedDim = Color(0xFFDCC3A1),
    onSecondaryFixed = Color(0xFF261904), onSecondaryFixedVariant = Color(0xFF55442A),
    tertiaryFixed = Color(0xFFD2EABD), tertiaryFixedDim = Color(0xFFB6CEA3),
    onTertiaryFixed = Color(0xFF0E2004), onTertiaryFixedVariant = Color(0xFF394C2B),
)

@Composable
fun PakkaTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    // Whether the phone's animations are on, for every screen under the theme (motion plan P1-01).
    CompositionLocalProvider(LocalAnimationsOn provides rememberAnimationsOn()) {
        // Material's standard motion, made explicit (motion plan P1-12). Never the expressive scheme: its springs overshoot.
        MaterialTheme(
            colorScheme = if (dark) PakkaDark else PakkaLight,
            motionScheme = MotionScheme.standard(),
            typography = PakkaTypography,
            content = content,
        )
    }
}
