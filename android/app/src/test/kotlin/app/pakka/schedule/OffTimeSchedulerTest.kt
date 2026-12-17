package app.pakka.schedule

import app.pakka.BootReceiver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OffTimeSchedulerTest {
    private class FakeAlarms(var exact: Boolean) : AlarmPort {
        val log = mutableListOf<String>()
        override fun canExact() = exact
        override fun setAlarmClock(atEpochMs: Long) { log += "clock $atEpochMs" }
        override fun setWhileAlive(atEpochMs: Long) { log += "listener $atEpochMs" }
        override fun cancel() { log += "cancel" }
    }

    private class MemStore : OffTimeStore {
        override var atMs: Long? = null
    }

    private val hour = 3_600_000L
    private var now = 1_000 * hour
    private var fired = 0

    private fun rig(exact: Boolean = true, store: MemStore = MemStore()): Triple<OffTimeScheduler, FakeAlarms, MemStore> {
        val a = FakeAlarms(exact)
        return Triple(OffTimeScheduler(store, a, now = { now }, fire = { fired++ }), a, store)
    }

    @Test
    fun anOffTimeIsAnAlarmClockWhenExactAlarmsAreAllowed() {
        val (s, a, store) = rig()
        s.schedule(now + 6 * hour)
        assertEquals("clock ${now + 6 * hour}", a.log.last())
        assertEquals(now + 6 * hour, store.atMs)
        assertEquals(OffTimeScheduler.Mode.ALARM_CLOCK, s.mode)
    }

    @Test
    fun withoutThePermissionItFallsBackToAListenerWhileTheDockRuns() {
        val (s, a, _) = rig(exact = false)
        s.schedule(now + 6 * hour)
        assertEquals("listener ${now + 6 * hour}", a.log.last())
        assertEquals(OffTimeScheduler.Mode.WHILE_ALIVE, s.mode)
    }

    @Test
    fun aNewOffTimeReplacesTheOldOne() {
        val (s, a, store) = rig()
        s.schedule(now + 6 * hour)
        s.schedule(now + 2 * hour)
        assertEquals(listOf("cancel", "clock ${now + 6 * hour}", "cancel", "clock ${now + 2 * hour}"), a.log)
        assertEquals(now + 2 * hour, store.atMs)
    }

    @Test
    fun afterABootAFutureOffTimeIsArmedAgain() {
        val store = MemStore().apply { atMs = now + hour }
        val (s, a, _) = rig(store = store)
        s.rearm()
        assertEquals("clock ${now + hour}", a.log.last())
        assertEquals(0, fired)
    }

    @Test
    fun anOffTimeMissedByUpTo30MinutesFiresOnceOnRearm() {
        val store = MemStore().apply { atMs = now - 10 * 60_000L }
        val (s, _, _) = rig(store = store)
        s.rearm()
        s.rearm()
        assertEquals(1, fired)
        assertNull(store.atMs)
    }

    @Test
    fun anOffTimeMissedByHoursIsDroppedNotSentLate() {
        val store = MemStore().apply { atMs = now - 2 * hour }
        val (s, _, _) = rig(store = store)
        s.rearm()
        assertEquals(0, fired)
        assertNull(store.atMs)
    }

    @Test
    fun grantingThePermissionLaterMovesToTheAlarmClock() {
        val (s, a, _) = rig(exact = false)
        s.schedule(now + 6 * hour)
        a.exact = true
        s.rearm()
        assertEquals("clock ${now + 6 * hour}", a.log.last())
    }

    @Test
    fun theAlarmFiresTheOffOnceEvenIfDeliveredTwice() {
        val (s, _, store) = rig()
        s.schedule(now + hour)
        now += hour
        s.fired()
        s.fired()
        assertEquals(1, fired)
        assertNull(store.atMs)
    }

    @Test
    fun anEarlyStaleAlarmDoesNotFireAndReArms() {
        val (s, a, _) = rig()
        s.schedule(now + 6 * hour)
        now += hour
        s.fired()
        assertEquals(0, fired)
        assertEquals("clock ${now + 5 * hour}", a.log.last())
    }

    @Test
    fun cancelClearsTheOffTime() {
        val (s, a, store) = rig()
        s.schedule(now + hour)
        s.cancel()
        assertNull(store.atMs)
        assertEquals("cancel", a.log.last())
        now += hour
        s.fired()
        assertEquals(0, fired)
    }

    @Test
    fun theBootReceiverActsOnlyOnItsFilterActions() {
        for (a in listOf(
            "android.intent.action.BOOT_COMPLETED", "android.intent.action.MY_PACKAGE_REPLACED", "android.intent.action.TIME_SET",
            "android.intent.action.TIMEZONE_CHANGED", "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
        )) assertTrue(BootReceiver.handles(a), a)
        assertFalse(BootReceiver.handles("android.intent.action.SCREEN_ON"))
        assertFalse(BootReceiver.handles("app.pakka.OFF_TIME"))
        assertFalse(BootReceiver.handles(null))
    }
}
