package app.pakka.ui.dock

import app.pakka.core.input.Pick
import app.pakka.core.model.Plan

/**
 * One class per row of UI-UX §4.2 that the Round 2 shots use. The power-cut, Chup and
 * model-loading rows come later. Night is a policy, not a state: [render] takes it separately.
 */
sealed interface DockUiState {
    /**
     * [setpoint]: the AC's last setting that it confirmed, or null. [acOff]: the AC confirmed an off. [offAtMs]: a
     * pending off-time. All three show on the bedside clock (D-31). [bedtime]: the "Sone ka time" tile (D11), only by
     * day ([app.pakka.ui.dock.bedtimeTileShown]); night idle has none.
     */
    data class IdleDay(val setpoint: Int?, val offAtMs: Long? = null, val acOff: Boolean = false, val bedtime: Boolean = false) : DockUiState

    /** As [IdleDay], in the night palette. */
    data class IdleNight(val setpoint: Int?, val acOff: Boolean, val offAtMs: Long? = null) : DockUiState

    /**
     * [segments] left of the 4-segment listen window; 0 once the mic has closed and the request is worked out.
     * [words]: what the recogniser has heard so far, in Latin script (D3); null until it hears a word it knows.
     */
    data class Listening(val segments: Int, val words: String? = null) : DockUiState

    data class ReadBack(val plan: Plan) : DockUiState

    data class WaitingYes(val plan: Plan) : DockUiState

    data class Sending(val device: DeviceGlyph, val target: Int?) : DockUiState

    /** Heard by its beep (the AC), or by its sound changing (the TV, FR-TV-3, with no digit). */
    data class Acknowledged(val value: Int?, val device: DeviceGlyph = DeviceGlyph.AC) : DockUiState

    data class Verified(val value: Int) : DockUiState

    /** [level]: fan pips, or the AC setpoint, sent but not confirmed. */
    /** [seen]: not heard, but the parent said the AC changed ('AC badal gaya' on a failure). */
    data class SentUnconfirmed(val device: DeviceGlyph, val level: Int?, val seen: Boolean = false) : DockUiState

    data class Failed(val device: DeviceGlyph) : DockUiState

    /** Face down (FR-PRIV-4): overrides every other state; nothing is drawn. */
    data object Chup : DockUiState

    /**
     * D10: the power came back and the AC will be sent [setpoint] again at [resendAtMs]; shown from [shownAtMs] (power-cut
     * recovery's announce, by day). A press stops it.
     */
    data class PowerBack(val setpoint: Int, val shownAtMs: Long, val resendAtMs: Long) : DockUiState

    /** D5: a second miss in a row; the devices set up, as pictures to tap ([choices], at least two). */
    data class Picking(val choices: List<Pick>) : DockUiState

    /** D9: nothing set up can do this. [qr] is for a future setup link; null shows the phone-with-wrench glyph. */
    data class SetupNeeded(val qr: String? = null) : DockUiState
}
