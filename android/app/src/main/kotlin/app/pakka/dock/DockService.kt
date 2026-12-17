package app.pakka.dock

import android.app.Service
import android.content.Intent
import android.os.IBinder

/** Placeholder: the foreground service that keeps the dock alive is added in a later task. */
class DockService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
