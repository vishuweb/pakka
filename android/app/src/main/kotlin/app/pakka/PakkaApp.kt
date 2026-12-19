package app.pakka

import android.app.Application

class PakkaApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.startAlerts()
        container.rearmOffTime()
    }
}
