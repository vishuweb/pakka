package app.pakka.schedule

import app.pakka.dock.OffTimer

/** The phone's alarm service, as the scheduler needs it. */
interface AlarmPort {
    /** Exact alarms allowed (SCHEDULE_EXACT_ALARM granted). */
    fun canExact(): Boolean

    /** Never deferred, wakes the phone from Doze, survives the process. */
    fun setAlarmClock(atEpochMs: Long)

    /** No-permission fallback: an exact alarm with a listener, which fires only while the dock's process lives. */
    fun setWhileAlive(atEpochMs: Long)

    fun cancel()
}

/** Where the off-time survives a reboot or a killed process. */
interface OffTimeStore {
    var atMs: Long?
}

/**
 * The off-time alarm (A10 Step 4, D-05, research 05 §4): `setAlarmClock` when exact alarms are allowed, otherwise
 * an [AlarmPort.setWhileAlive] listener. The time is stored, so [rearm] can set it again after a boot, a time or
 * time-zone change or a permission change. An off-time missed by up to [lateOkMs] (the phone was rebooting) is sent
 * at once; one missed by more is dropped, since turning the AC off hours late would surprise the parent.
 */
class OffTimeScheduler(
    private val store: OffTimeStore,
    private val alarms: AlarmPort,
    private val now: () -> Long,
    private val fire: () -> Unit,
    private val lateOkMs: Long = 30 * 60_000L,
) : OffTimer {
    enum class Mode { ALARM_CLOCK, WHILE_ALIVE }

    /** How the current off-time is armed, for the debug overlay; null when none is set. */
    @Volatile
    var mode: Mode? = null
        private set

    /** The stored off-time, for the debug overlay. */
    override fun pendingAt(): Long? = store.atMs

    @Synchronized
    override fun schedule(atEpochMs: Long) {
        store.atMs = atEpochMs
        arm(atEpochMs)
    }

    @Synchronized
    override fun cancel() {
        store.atMs = null
        mode = null
        alarms.cancel()
    }

    /** After a boot, a clock change or a permission change. */
    @Synchronized
    fun rearm() {
        val at = store.atMs ?: return
        val n = now()
        when {
            at > n -> arm(at)
            n - at <= lateOkMs -> fireNow()
            else -> cancel()
        }
    }

    /** The alarm went off. A stale alarm well before the stored time only re-arms; a second delivery does nothing. */
    @Synchronized
    fun fired() {
        val at = store.atMs ?: return
        if (at > now() + EARLY_MS) {
            arm(at)
            return
        }
        fireNow()
    }

    private fun fireNow() {
        store.atMs = null
        mode = null
        alarms.cancel()
        fire()
    }

    private fun arm(at: Long) {
        alarms.cancel()
        if (alarms.canExact()) {
            alarms.setAlarmClock(at)
            mode = Mode.ALARM_CLOCK
        } else {
            alarms.setWhileAlive(at)
            mode = Mode.WHILE_ALIVE
        }
    }

    private companion object {
        const val EARLY_MS = 60_000L
    }
}
