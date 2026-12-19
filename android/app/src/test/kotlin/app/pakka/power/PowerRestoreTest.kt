package app.pakka.power

import app.pakka.core.model.AcState
import app.pakka.core.power.DrillCheck
import app.pakka.core.power.RestoreAction
import app.pakka.core.verify.OutcomeLevel
import app.pakka.dock.ActionRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A10 Steps 2–3: the charger, the restore machine, the mic and the runner put together, in virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
class PowerRestoreTest {
    private class MemDrill(var v: Boolean? = null) : DrillStore {
        override fun passed() = v
        override fun save(passed: Boolean, atMs: Long) { v = passed }
    }

    private inner class Rig(scope: TestScope, drill: MemDrill = MemDrill(true), private val beepAtMs: Long? = null) {
        val clock = { scope.testScheduler.currentTime }
        val sent = mutableListOf<Pair<Long, RestoreAction>>()
        val micMs = mutableListOf<Long>()
        val opened = mutableListOf<Long>()
        val closed = mutableListOf<Long>()
        val store = drill
        val p = PowerRestore(
            scope = scope.backgroundScope, clock = clock, store = drill,
            lastConfirmed = { AcState.COMFORT }, night = { false },
            listen = { onBeep ->
                opened += clock()
                try {
                    beepAtMs?.let { at -> delay(at - clock()); onBeep(clock()) }
                    awaitCancellation()
                } finally {
                    closed += clock()
                }
            },
            submit = { r ->
                sent += clock() to (r as ActionRequest.Restore).a
                micMs += r.micMs
            },
        )

        fun actions() = sent.map { it.second }
    }

    @Test
    fun aMinuteLongCutRunsTheWholeRestoreAndClosesTheMic() = runTest {
        val r = Rig(this)
        r.p.plug(true)
        advanceTimeBy(1_000); r.p.plug(false)
        advanceTimeBy(60_000); r.p.plug(true)
        val back = currentTime
        advanceTimeBy(7 * 60_000L)
        assertEquals(listOf(back + 3_000), r.opened)
        assertEquals(
            listOf(
                RestoreAction.Announce(back + 300_000), RestoreAction.Resend(AcState.COMFORT), RestoreAction.RescheduleOff,
                RestoreAction.Resend(AcState.COMFORT), RestoreAction.Final(OutcomeLevel.FAILED),
            ),
            r.actions(),
        )
        assertEquals(listOf(back + 270_000, back + 300_000, back + 300_000, back + 360_000, back + 363_000), r.sent.map { it.first })
        assertEquals(listOf(back + 363_000), r.closed)
        assertEquals(listOf(0L, 0L, 0L, 0L, 360_000L), r.micMs, "the window's mic time goes with the step after it closes (FR-PRIV-2)")
    }

    @Test
    fun theAcsOwnBeepClosesTheMicAndNothingIsSent() = runTest {
        val r = Rig(this, beepAtMs = 1_000 + 60_000 + 130_000)
        r.p.plug(true)
        advanceTimeBy(1_000); r.p.plug(false)
        advanceTimeBy(60_000); r.p.plug(true)
        advanceTimeBy(7 * 60_000L)
        assertEquals(listOf(RestoreAction.LogOnly(RestoreAction.LogOnly.Why.RESTARTED_BY_ITSELF)), r.actions())
        assertEquals(listOf(61_000L + 130_000), r.closed)
    }

    @Test
    fun aTapDuringTheAnnounceCancels() = runTest {
        val r = Rig(this)
        r.p.plug(true)
        advanceTimeBy(1_000); r.p.plug(false)
        advanceTimeBy(60_000); r.p.plug(true)
        val back = currentTime
        advanceTimeBy(280_000); r.p.tap()
        advanceTimeBy(5 * 60_000L)
        assertEquals(listOf(RestoreAction.Announce(back + 300_000), RestoreAction.LogOnly(RestoreAction.LogOnly.Why.CANCELLED)), r.actions())
        assertEquals(1, r.closed.size)
    }

    @Test
    fun withoutAPassedDrillTheMicNeverOpens() = runTest {
        for (d in listOf(MemDrill(null), MemDrill(false))) {
            val r = Rig(this, d)
            r.p.plug(true)
            advanceTimeBy(1_000); r.p.plug(false)
            advanceTimeBy(60_000); r.p.plug(true)
            advanceTimeBy(7 * 60_000L)
            assertTrue(r.opened.isEmpty(), "drill ${d.v}")
            assertEquals(listOf(RestoreAction.LogOnly(RestoreAction.LogOnly.Why.DISABLED)), r.actions())
        }
    }

    @Test
    fun aPassedDrillTurnsRecoveryOnAndIsSaved() = runTest {
        val r = Rig(this, MemDrill(null))
        r.p.plug(true)
        val result = CompletableDeferred<DrillCheck.Result>()
        launch { result.complete(r.p.drill(timeoutMs = 180_000)) }
        advanceTimeBy(20_000); r.p.plug(false)
        advanceTimeBy(60_000); r.p.plug(true)
        runCurrent()
        assertEquals(DrillCheck.Result.PASSED, result.await())
        assertEquals(true, r.store.v)
        assertTrue(r.opened.isEmpty(), "the drill's own cut doesn't start a restore")
        // A later cut now restores.
        advanceTimeBy(60_000); r.p.plug(false)
        advanceTimeBy(60_000); r.p.plug(true)
        advanceTimeBy(10_000)
        assertEquals(1, r.opened.size)
    }

    @Test
    fun checkingAgainWhileRecoveryIsOnNeverRestoresTheDrillsOwnCut() = runTest {
        val r = Rig(this, MemDrill(true))
        r.p.plug(true)
        val result = CompletableDeferred<DrillCheck.Result>()
        launch { result.complete(r.p.drill(timeoutMs = 180_000)) }
        advanceTimeBy(20_000); r.p.plug(false)
        advanceTimeBy(60_000); r.p.plug(true)
        advanceTimeBy(7 * 60_000L)
        assertEquals(DrillCheck.Result.PASSED, result.await())
        assertTrue(r.opened.isEmpty() && r.sent.isEmpty(), "${r.sent}")
    }

    @Test
    fun stoppingTheDrillWhileThePowerIsOffNeverRestoresThatCut() = runTest {
        val r = Rig(this, MemDrill(true))
        r.p.plug(true)
        launch { runCatching { r.p.drill(timeoutMs = 180_000) } }
        advanceTimeBy(20_000); r.p.plug(false)
        advanceTimeBy(10_000); r.p.stopDrill()
        advanceTimeBy(50_000); r.p.plug(true)
        advanceTimeBy(7 * 60_000L)
        assertTrue(r.opened.isEmpty() && r.sent.isEmpty(), "${r.sent}")
    }

    @Test
    fun aDrillWithNoCutFailsAndRecoveryStaysOff() = runTest {
        val r = Rig(this, MemDrill(null))
        r.p.plug(true)
        val result = CompletableDeferred<DrillCheck.Result>()
        launch { result.complete(r.p.drill(timeoutMs = 180_000)) }
        advanceTimeBy(181_000)
        assertEquals(DrillCheck.Result.FAILED, result.await())
        assertEquals(false, r.store.v)
    }
}
