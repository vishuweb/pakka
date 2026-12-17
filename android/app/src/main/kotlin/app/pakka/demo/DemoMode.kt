package app.pakka.demo

import app.pakka.ui.dock.DockUiState

/** D-19: a phone without an IR emitter starts in demo mode; an IR phone can switch it on by hand (debug overlay, A9). */
object DemoMode {
    const val BANNER = "Demo: virtual AC"
    const val SIMULATED = "Simulated result"

    fun on(hasIrEmitter: Boolean, switchedOn: Boolean): Boolean = !hasIrEmitter || switchedOn

    /** The on-screen label under a result in demo mode; null for states that aren't results. */
    fun resultLabel(s: DockUiState): String? = when (s) {
        is DockUiState.Acknowledged, is DockUiState.Verified, is DockUiState.SentUnconfirmed, is DockUiState.Failed -> SIMULATED
        else -> null
    }
}
