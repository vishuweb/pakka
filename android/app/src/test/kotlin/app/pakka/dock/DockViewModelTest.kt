package app.pakka.dock

import app.pakka.core.input.TapAction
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
}
