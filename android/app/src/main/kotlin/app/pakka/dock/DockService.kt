package app.pakka.dock

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import app.pakka.PakkaApp

/**
 * A10 Step 1: keeps the dock running and owns the power watcher (research 05 §3). Started from the visible dock as a
 * plain service, then promoted to a foreground service: with the microphone type only when mic access is given (the
 * restore window may need it with the screen off), otherwise connectedDevice. If promotion is refused it stays a
 * started service, so a refusal never stops the dock.
 */
class DockService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promote()
        (application as PakkaApp).container.powerWatcher.start()
        return START_STICKY
    }

    override fun onDestroy() {
        (application as PakkaApp).container.powerWatcher.stop()
        super.onDestroy()
    }

    private fun promote() {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Dock", NotificationManager.IMPORTANCE_MIN))
            val n = Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle("Pakka dock is on")
                .setContentText("The mic opens only when needed; the dock's receipt counts each time.")
                .setOngoing(true)
                .build()
            val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                (if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
            startForeground(ID, n, types)
        } catch (e: Exception) {
            Log.w(TAG, "not promoted to a foreground service", e)
        }
    }

    private companion object {
        const val TAG = "DockService"
        const val CHANNEL = "dock"
        const val ID = 1
    }
}
