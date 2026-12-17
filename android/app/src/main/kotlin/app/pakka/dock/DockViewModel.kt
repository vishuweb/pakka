package app.pakka.dock

import androidx.lifecycle.ViewModel
import app.pakka.core.input.DockPhase
import app.pakka.core.input.TapAction
import app.pakka.ui.dock.DockUiState
import app.pakka.ui.dock.ReceiptView
import kotlinx.coroutines.flow.StateFlow

/** Where a tap goes (FR-IN-4): START_LISTEN is a new request; YES and END_SPEECH belong to the running action. */
class TapRoute(private val submit: (ActionRequest) -> Unit, private val tap: (TapAction) -> Boolean) {
    operator fun invoke(a: TapAction) {
        when (a) {
            TapAction.START_LISTEN -> submit(ActionRequest.Tap)
            TapAction.YES, TapAction.END_SPEECH -> tap(a)
            TapAction.IGNORE -> Unit
        }
    }
}

class DockViewModel(private val runner: ActionRunner) : ViewModel() {
    val ui: StateFlow<DockUiState> = runner.ui
    val night: StateFlow<Boolean> = runner.nightNow
    val receipt: StateFlow<ReceiptView?> = runner.receipt
    val phase: DockPhase get() = runner.phase.value

    private val route = TapRoute(runner::submit, runner.taps::tryEmit)

    fun onTapAction(a: TapAction) = route(a)
}
