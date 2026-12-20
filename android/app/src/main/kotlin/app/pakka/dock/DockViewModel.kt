package app.pakka.dock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.pakka.core.input.DockPhase
import app.pakka.core.input.Pick
import app.pakka.core.input.TapAction
import app.pakka.ui.dock.DockUiState
import app.pakka.ui.dock.ReceiptView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Where a tap goes (FR-IN-4): START_LISTEN is a new request; YES and END_SPEECH belong to the running action. */
class TapRoute(
    private val submit: (ActionRequest) -> Unit,
    private val tap: (TapAction) -> Boolean,
    private val onPress: () -> Unit = {},
) {
    operator fun invoke(a: TapAction) {
        when (a) {
            TapAction.START_LISTEN -> {
                onPress()   // power-cut recovery: a press during its announce cancels the restore (FR-PWR-4)
                submit(ActionRequest.Tap)
            }
            // D6: 'Phir se' is a new request too, so like a listen it also reaches power-cut recovery.
            TapAction.RETRY -> {
                onPress()
                submit(ActionRequest.Retry)
            }
            // D10: in the power-back window a press only stops the restore; nothing is submitted, so no listen starts.
            TapAction.CANCEL -> onPress()
            TapAction.YES, TapAction.END_SPEECH -> tap(a)
            TapAction.IGNORE -> Unit
        }
    }
}

/** Chup overrides every other state (UI-UX §7). */
fun withChup(s: DockUiState, chup: Boolean): DockUiState = if (chup) DockUiState.Chup else s

class DockViewModel(
    private val runner: ActionRunner,
    onPress: () -> Unit = {},
    chup: StateFlow<Boolean> = MutableStateFlow(false),
) : ViewModel() {
    val ui: StateFlow<DockUiState> =
        combine(runner.ui, chup, ::withChup).stateIn(viewModelScope, SharingStarted.Eagerly, withChup(runner.ui.value, chup.value))
    val chupOn: StateFlow<Boolean> = chup
    val night: StateFlow<Boolean> = runner.nightNow
    val receipt: StateFlow<ReceiptView?> = runner.receipt
    val phase: DockPhase get() = runner.phase.value

    private val route = TapRoute(runner::submit, runner.taps::tryEmit, onPress)

    fun onTapAction(a: TapAction) = route(a)

    /** Back on the dock, or 'Phir boliye': see [ActionRunner.back]. */
    fun back(): Boolean = runner.back()

    /** 'AC badal gaya': the parent saw the AC change after a failure. */
    fun seen() = runner.submit(ActionRequest.Seen)

    /** D5: a picture tapped, already through the tap gate. */
    fun onPick(p: Pick) = runner.pick(p)

    /** D11: the bedtime tile tapped at idle, already through the tap gate: the bedtime plan's read-back, then the yes. */
    fun onBedtime() = runner.submit(ActionRequest.Bedtime)
}
