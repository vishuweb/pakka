package app.pakka.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import app.pakka.PakkaApp
import app.pakka.dock.DockActivity

/** [AlarmPort] on AlarmManager. The alarm clock's broadcast goes to [OffTimeReceiver]; the listener calls [onFire]. */
class AndroidAlarms(private val context: Context, private val onFire: () -> Unit) : AlarmPort {
    private val am = context.getSystemService(AlarmManager::class.java)
    private val listener = AlarmManager.OnAlarmListener { onFire() }

    // Android 11 needs no permission for exact alarms.
    override fun canExact(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()

    override fun setAlarmClock(atEpochMs: Long) {
        val show = PendingIntent.getActivity(
            context, 0, Intent(context, DockActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(atEpochMs, show), operation())
        } catch (e: SecurityException) {
            // The permission was withdrawn between the check and the call.
            setWhileAlive(atEpochMs)
        }
    }

    override fun setWhileAlive(atEpochMs: Long) {
        am.setExact(AlarmManager.RTC_WAKEUP, atEpochMs, TAG, listener, Handler(Looper.getMainLooper()))
    }

    override fun cancel() {
        am.cancel(operation())
        am.cancel(listener)
    }

    private fun operation(): PendingIntent = PendingIntent.getBroadcast(
        context, REQUEST, Intent(context, OffTimeReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val ACTION = "app.pakka.OFF_TIME"
        private const val TAG = "pakka:off-time"
        private const val REQUEST = 4
    }
}

/** The off-time alarm clock fired. Not exported: only our own PendingIntent reaches it. */
class OffTimeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AndroidAlarms.ACTION) return
        (context.applicationContext as PakkaApp).container.offTime.fired()
    }
}

/** The off-time in the app's preferences. */
class PrefsOffTimeStore(context: Context) : OffTimeStore {
    private val prefs = context.getSharedPreferences("pakka", Context.MODE_PRIVATE)

    override var atMs: Long?
        get() = prefs.getLong(KEY, -1L).takeIf { it >= 0 }
        set(v) {
            prefs.edit().apply { if (v == null) remove(KEY) else putLong(KEY, v) }.apply()
        }

    private companion object {
        const val KEY = "off_at_ms"
    }
}
