package app.pakka.dock

import app.pakka.core.input.TapAction
import app.pakka.ui.dock.DockUiState
import kotlin.test.Test
import kotlin.test.assertEquals

class DockViewModelTest {
    @Test
    fun startListenSubmitsATapAndOtherTapsGoToTheRunningAction() {
        val submitted = mutableListOf<ActionRequest>()
        val taps = mutableListOf<TapAction>()
        val route = TapRoute(submit = { submitted += it }, tap = { taps += it; true })
        route(TapAction.START_LISTEN)
        route(TapAction.YES)
        route(TapAction.END_SPEECH)
        route(TapAction.IGNORE)
        assertEquals(listOf<ActionRequest>(ActionRequest.Tap), submitted)
        assertEquals(listOf(TapAction.YES, TapAction.END_SPEECH), taps)
    }

    @Test
    fun chupOverridesEveryState() {
        assertEquals(DockUiState.Chup, withChup(DockUiState.Acknowledged(26), chup = true))
        assertEquals(DockUiState.Chup, withChup(DockUiState.Listening(4), chup = true))
        assertEquals(DockUiState.Acknowledged(26), withChup(DockUiState.Acknowledged(26), chup = false))
    }

    @Test
    fun aNewPressAlsoReachesPowerCutRecovery() {
        var presses = 0
        val route = TapRoute(submit = {}, tap = { true }, onPress = { presses++ })
        route(TapAction.START_LISTEN)
        route(TapAction.YES)
        route(TapAction.IGNORE)
        assertEquals(1, presses, "only a new press can cancel the restore's announce")
    }

    /** D6: 'Phir se' is a new request, so like a listen it also reaches power-cut recovery. */
    @Test
    fun phirSeIsANewRequestAndAPress() {
        var presses = 0
        val submitted = mutableListOf<ActionRequest>()
        val taps = mutableListOf<TapAction>()
        val route = TapRoute(submit = { submitted += it }, tap = { taps += it; true }, onPress = { presses++ })
        route(TapAction.RETRY)
        assertEquals(listOf<ActionRequest>(ActionRequest.Retry), submitted)
        assertEquals(1, presses)
        assertEquals(emptyList(), taps)
    }

    /** D10: in the power-back window a press only stops the restore: nothing is submitted, so no listen starts. */
    @Test
    fun aCancelReachesPowerCutRecoveryAndStartsNothing() {
        var presses = 0
        val submitted = mutableListOf<ActionRequest>()
        val taps = mutableListOf<TapAction>()
        val route = TapRoute(submit = { submitted += it }, tap = { taps += it; true }, onPress = { presses++ })
        route(TapAction.CANCEL)
        assertEquals(1, presses)
        assertEquals(emptyList(), submitted)
        assertEquals(emptyList(), taps)
    }
}
