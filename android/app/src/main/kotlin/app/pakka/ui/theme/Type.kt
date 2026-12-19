package app.pakka.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.pakka.R

/** Mukta (OFL-1.1) for all text, Hindi and Latin; weights 400, 500, 600 (UI-UX §3.2). */
val Mukta = FontFamily(
    Font(R.font.mukta_regular, FontWeight.Normal),
    Font(R.font.mukta_medium, FontWeight.Medium),
    Font(R.font.mukta_semibold, FontWeight.SemiBold),
)

/**
 * The setup and settings type scale (G4, D-32): the Material 3 roles, all in Mukta. Sizes are one step above the
 * Material baseline because Mukta's x-height (0.468 em) is smaller than Roboto's (0.528 em). No letter spacing:
 * Material's tracking was tuned for Roboto and spaces Devanagari clusters badly. Built from the baseline, so its
 * line-height style and platform style are kept. The dock keeps its own millimetre sizes.
 */
val PakkaTypography: Typography = Typography().let { b ->
    fun TextStyle.m(size: Int, line: Int, weight: FontWeight) =
        copy(fontFamily = Mukta, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = 0.sp)
    fun TextStyle.mukta() = copy(fontFamily = Mukta)
    b.copy(
        displayLarge = b.displayLarge.m(57, 68, FontWeight.Normal),
        displayMedium = b.displayMedium.m(45, 56, FontWeight.Normal),
        displaySmall = b.displaySmall.m(36, 46, FontWeight.Normal),
        headlineLarge = b.headlineLarge.m(32, 42, FontWeight.SemiBold),
        headlineMedium = b.headlineMedium.m(28, 38, FontWeight.SemiBold),
        headlineSmall = b.headlineSmall.m(26, 34, FontWeight.SemiBold),
        titleLarge = b.titleLarge.m(24, 32, FontWeight.SemiBold),
        titleMedium = b.titleMedium.m(19, 26, FontWeight.SemiBold),
        titleSmall = b.titleSmall.m(16, 22, FontWeight.Medium),
        bodyLarge = b.bodyLarge.m(18, 28, FontWeight.Normal),
        bodyMedium = b.bodyMedium.m(16, 24, FontWeight.Normal),
        bodySmall = b.bodySmall.m(14, 20, FontWeight.Normal),
        labelLarge = b.labelLarge.m(16, 22, FontWeight.Medium),
        labelMedium = b.labelMedium.m(14, 20, FontWeight.Medium),
        labelSmall = b.labelSmall.m(13, 18, FontWeight.Medium),
        displayLargeEmphasized = b.displayLargeEmphasized.mukta(),
        displayMediumEmphasized = b.displayMediumEmphasized.mukta(),
        displaySmallEmphasized = b.displaySmallEmphasized.mukta(),
        headlineLargeEmphasized = b.headlineLargeEmphasized.mukta(),
        headlineMediumEmphasized = b.headlineMediumEmphasized.mukta(),
        headlineSmallEmphasized = b.headlineSmallEmphasized.mukta(),
        titleLargeEmphasized = b.titleLargeEmphasized.mukta(),
        titleMediumEmphasized = b.titleMediumEmphasized.mukta(),
        titleSmallEmphasized = b.titleSmallEmphasized.mukta(),
        bodyLargeEmphasized = b.bodyLargeEmphasized.mukta(),
        bodyMediumEmphasized = b.bodyMediumEmphasized.mukta(),
        bodySmallEmphasized = b.bodySmallEmphasized.mukta(),
        labelLargeEmphasized = b.labelLargeEmphasized.mukta(),
        labelMediumEmphasized = b.labelMediumEmphasized.mukta(),
        labelSmallEmphasized = b.labelSmallEmphasized.mukta(),
    )
}
