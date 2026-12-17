package app.pakka.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/** The dock theme: night or day palette. There is no dynamic colour. */
@Composable
fun DockTheme(night: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDockPalette provides if (night) NightDock else DayDock, content = content)
}
