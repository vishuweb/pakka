package app.pakka

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Re-arms the off-time after a boot, an app update, a clock or time-zone change, or a change in the exact-alarm
 * permission. It is exported (the system sends these), so it acts only on the actions in its manifest filter.
 * Restarting the dock after boot comes with A10 Step 1.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!handles(intent.action)) return
        (context.applicationContext as PakkaApp).container.offTime.rearm()
    }

    companion object {
        private val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
        )

        fun handles(action: String?): Boolean = action in ACTIONS
    }
}
