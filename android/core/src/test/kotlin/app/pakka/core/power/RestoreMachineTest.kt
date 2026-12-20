package app.pakka.core.power

import app.pakka.core.model.AcState
import app.pakka.core.power.RestoreAction.Announce
import app.pakka.core.power.RestoreAction.Final
import app.pakka.core.power.RestoreAction.LogOnly
import app.pakka.core.power.RestoreAction.RescheduleOff
import app.pakka.core.power.RestoreAction.Resend
import app.pakka.core.power.RestoreAction.StartListen
import app.pakka.core.power.RestoreAction.StopListen
import app.pakka.core.power.RestoreEvent.Back
import app.pakka.core.power.RestoreEvent.Beep
import app.pakka.core.power.RestoreEvent.Lost
import app.pakka.core.power.RestoreEvent.Tap
import app.pakka.core.power.RestoreEvent.Tick
import app.pakka.core.verify.OutcomeLevel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** C12 (FR-PWR-2 to FR-PWR-6): what the dock does after a power cut. Times are from power return, as m:ss. */
class RestoreMachineTest {
    private val on = AcState.COMFORT.copy(tempC = 24)
    private val back = 1_000_000L
    private fun at(min: Int, s: Int) = back + (min * 60 + s) * 1_000L

    private fun machine(last: AcState? = on, night: Boolean = false, enabled: Boolean = true) =
        RestoreMachine(enabled = enabled, lastConfirmed = { last }, night = { night })

    /** A cut of [cutS] seconds ending at [back], then a tick every second up to [untilS] after power return, with [extra] events. */
    private fun run(m: RestoreMachine, cutS: Int = 60, untilS: Int = 400, extra: Map<Long, RestoreEvent> = emptyMap()): List<Pair<Long, RestoreAction>> {
        val out = ArrayList<Pair<Long, RestoreAction>>()
        fun feed(e: RestoreEvent) = m.on(e).forEach { out += e.atMs to it }
        feed(Lost(back - cutS * 1_000L))
        feed(Back(back))
        for (t in back..back + untilS * 1_000L step 1_000L) {
            extra[t]?.let(::feed)
            feed(Tick(t))
        }
        return out
    }

    private fun List<Pair<Long, RestoreAction>>.of(a: RestoreAction) = filter { it.second == a }.map { it.first }
    private fun List<Pair<Long, RestoreAction>>.resends() = filter { it.second is Resend }.map { it.first }

    @Test
    fun aCutOf10sOrLessIsOnlyLogged() {
        for (s in listOf(9, 10)) {
            val out = run(machine(), cutS = s)
            assertEquals(listOf(LogOnly(LogOnly.Why.SHORT_CUT)), out.map { it.second }, "cut of $s s")
        }
    }

    @Test
    fun aLongerCutStartsListening3sAfterPowerReturns() {
        val out = run(machine(), untilS = 10)
        assertEquals(listOf(at(0, 3)), out.of(StartListen))
    }

    @Test
    fun aBeepBeforeTheResendMeansTheAcRestartedByItself() {
        val out = run(machine(), extra = mapOf(at(2, 10) to Beep(at(2, 10))))
        assertEquals(listOf(StartListen, StopListen, LogOnly(LogOnly.Why.RESTARTED_BY_ITSELF)), out.map { it.second })
        assertEquals(at(2, 10), out.last().first)
    }

    @Test
    fun byDayItAnnouncesAt430ResendsAt500AndABeepBefore600IsAcknowledged() {
        val out = run(machine(), extra = mapOf(at(5, 20) to Beep(at(5, 20))))
        assertEquals(listOf(at(4, 30)), out.of(Announce(at(5, 0))), "the announce carries when the resend is due (D10)")
        assertEquals(listOf(at(5, 0)), out.resends())
        assertEquals(Resend(on), out.first { it.second is Resend }.second, "the last confirmed full state")
        assertEquals(listOf(at(5, 0)), out.of(RescheduleOff))
        assertEquals(listOf(at(5, 20)), out.of(Final(OutcomeLevel.ACKNOWLEDGED)))
        assertEquals(listOf(at(5, 20)), out.of(StopListen))
    }

    @Test
    fun aTapDuringTheAnnounceCancelsAndNothingIsSent() {
        val out = run(machine(), extra = mapOf(at(4, 40) to Tap(at(4, 40))))
        assertTrue(out.resends().isEmpty())
        assertEquals(listOf(at(4, 40)), out.of(LogOnly(LogOnly.Why.CANCELLED)))
        assertEquals(listOf(at(4, 40)), out.of(StopListen))
    }

    @Test
    fun aTapBeforeTheAnnounceIsAnOrdinaryCommandNotACancel() {
        val out = run(machine(), extra = mapOf(at(1, 0) to Tap(at(1, 0))))
        assertEquals(listOf(at(5, 0)), out.resends().take(1))
    }

    @Test
    fun atNightThereIsNoAnnounceButStillTheResend() {
        val out = run(machine(night = true), extra = mapOf(at(5, 2) to Beep(at(5, 2))))
        assertTrue(out.none { it.second is Announce })
        assertEquals(listOf(at(5, 0)), out.resends())
        assertEquals(listOf(at(5, 2)), out.of(Final(OutcomeLevel.ACKNOWLEDGED)))
    }

    @Test
    fun withTheAcLastOffOrUnknownTheMicNeverOpensAndNothingIsSent() {
        for (last in listOf(on.copy(power = false), null)) {
            val out = run(machine(last = last))
            assertEquals(listOf(LogOnly(LogOnly.Why.NOTHING_TO_RESTORE)), out.map { it.second }, "last = $last")
        }
    }

    @Test
    fun noBeepBy600RetriesOnceThenFails() {
        val out = run(machine())
        assertEquals(listOf(at(5, 0), at(6, 0)), out.resends())
        assertEquals(1, out.of(RescheduleOff).size, "the off-time is rescheduled once")
        assertEquals(listOf(at(6, 3)), out.of(Final(OutcomeLevel.FAILED)))
        assertEquals(listOf(at(6, 3)), out.of(StopListen))
        assertEquals(StopListen to Final(OutcomeLevel.FAILED), out.takeLast(2).let { it[0].second to it[1].second })
    }

    @Test
    fun aBeepInTheRetryWindowIsAcknowledged() {
        val out = run(machine(), extra = mapOf(at(6, 2) to Beep(at(6, 2))))
        assertEquals(listOf(at(6, 2)), out.of(Final(OutcomeLevel.ACKNOWLEDGED)))
        assertTrue(out.of(Final(OutcomeLevel.FAILED)).isEmpty())
    }

    @Test
    fun whenTheDrillFailedEveryCutIsOnlyLogged() {
        val m = machine(enabled = false)
        val out = run(m, extra = mapOf(at(2, 0) to Beep(at(2, 0)), at(4, 40) to Tap(at(4, 40))))
        assertEquals(listOf(LogOnly(LogOnly.Why.DISABLED)), out.map { it.second })
    }

    @Test
    fun powerFlappingWithinTheDebounceCountsFromTheLastReturn() {
        val m = machine()
        val out = ArrayList<Pair<Long, RestoreAction>>()
        fun feed(e: RestoreEvent) = m.on(e).forEach { out += e.atMs to it }
        feed(Lost(back - 60_000))
        feed(Back(back - 5_000))
        feed(Tick(back - 4_000))
        feed(Lost(back - 3_500))   // the supply drops again before 3 s of steady power
        feed(Back(back))
        for (t in back - 3_000..at(4, 31) step 1_000L) feed(Tick(t))
        assertEquals(listOf(at(0, 3)), out.of(StartListen))
        assertEquals(listOf(at(4, 30)), out.of(Announce(at(5, 0))), "the announce carries when the resend is due (D10)")
    }

    @Test
    fun aNewCutDuringTheRestoreClosesTheMicAndStartsOver() {
        val m = machine()
        val out = ArrayList<Pair<Long, RestoreAction>>()
        fun feed(e: RestoreEvent) = m.on(e).forEach { out += e.atMs to it }
        feed(Lost(back - 60_000))
        feed(Back(back))
        feed(Tick(at(0, 3)))
        feed(Lost(at(1, 0)))
        assertEquals(listOf(StartListen, StopListen), out.map { it.second })
        feed(Back(at(2, 0)))
        feed(Tick(at(2, 3)))
        assertEquals(StartListen, out.last().second)
    }

    @Test
    fun nextAtSaysWhenTheNextTickIsDue() {
        val m = machine()
        assertNull(m.nextAt())
        m.on(Lost(back - 60_000))
        assertNull(m.nextAt(), "nothing is due during the cut")
        m.on(Back(back))
        assertEquals(at(0, 3), m.nextAt())
        m.on(Tick(at(0, 3)))
        assertEquals(at(4, 30), m.nextAt())
        m.on(Tick(at(4, 30)))
        assertEquals(at(5, 0), m.nextAt())
        m.on(Tick(at(5, 0)))
        assertEquals(at(6, 0), m.nextAt())
        m.on(Tick(at(6, 0)))
        assertEquals(at(6, 3), m.nextAt())
        m.on(Tick(at(6, 3)))
        assertNull(m.nextAt())
    }
}
