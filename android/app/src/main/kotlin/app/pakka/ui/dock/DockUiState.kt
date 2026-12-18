package app.pakka.ui.dock

import app.pakka.core.model.Plan

/**
 * One class per row of UI-UX §4.2 that the Round 2 shots use. The power-cut, Chup and
 * model-loading rows come later. Night is a policy, not a state: [render] takes it separately.
 */
sealed interface DockUiState {
    data class IdleDay(val setpoint: Int?) : DockUiState

    /** [acOff]: after the off-time, an AC-off glyph and no number. */
    data class IdleNight(val setpoint: Int?, val acOff: Boolean) : DockUiState

    /** [segments] left of the 4-segment listen bar. */
    data class Listening(val segments: Int) : DockUiState

    data class ReadBack(val plan: Plan) : DockUiState

    data class WaitingYes(val plan: Plan) : DockUiState

    data class Sending(val device: DeviceGlyph, val target: Int?) : DockUiState

    /** Heard by its beep (the AC), or by its sound changing (the TV, FR-TV-3, with no digit). */
    data class Acknowledged(val value: Int?, val device: DeviceGlyph = DeviceGlyph.AC) : DockUiState

    data class Verified(val value: Int) : DockUiState

    /** [level]: fan pips, or the AC setpoint, sent but not confirmed. */
    data class SentUnconfirmed(val device: DeviceGlyph, val level: Int?) : DockUiState

    data class Failed(val device: DeviceGlyph) : DockUiState

    /** Face down (FR-PRIV-4): overrides every other state; nothing is drawn. */
    data object Chup : DockUiState

    data class SetupNeeded(val qr: String) : DockUiState
}
