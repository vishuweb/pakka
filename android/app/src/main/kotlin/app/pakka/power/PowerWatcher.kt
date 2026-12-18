package app.pakka.power

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * A10 Step 2 (FR-PWR-1): whether the dock's charger has power. The power broadcasts come first; the sticky
 * BATTERY_CHANGED, read every [pollMs], is the backstop (research 05 Day-1 check 3). Repeats are dropped downstream
 * ([app.pakka.core.power.PlugEdges]). Start and stop are idempotent.
 */
class PowerWatcher(
    private val context: Context,
    private val scope: CoroutineScope,
    private val pollMs: Long = 5_000,
    private val onPlug: (Boolean) -> Unit,
) {
    private var poll: Job? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> onPlug(true)
                Intent.ACTION_POWER_DISCONNECTED -> onPlug(false)
            }
        }
    }

    @Synchronized
    fun start() {
        if (poll != null) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        poll = scope.launch {
            while (isActive) {
                plugged()?.let(onPlug)
                delay(pollMs)
            }
        }
    }

    @Synchronized
    fun stop() {
        poll?.cancel() ?: return
        poll = null
        runCatching { context.unregisterReceiver(receiver) }
    }

    /** The sticky battery status: on any charger, or null if unknown. */
    fun plugged(): Boolean? =
        ContextCompat.registerReceiver(context, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
            ?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)?.takeIf { it >= 0 }?.let { it != 0 }
}
