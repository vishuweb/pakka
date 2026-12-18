package app.pakka.tv

import android.content.Context
import androidx.core.content.edit

/** The TV and fan picked at setup (A14), by encoder id; null when there is none. */
interface DevicesStore {
    fun tv(): String?
    fun fan(): String?
    fun setTv(id: String?)
    fun setFan(id: String?)
}

class PrefsDevicesStore(context: Context) : DevicesStore {
    private val prefs = context.getSharedPreferences("pakka_devices", Context.MODE_PRIVATE)

    override fun tv(): String? = prefs.getString(TV, null)
    override fun fan(): String? = prefs.getString(FAN, null)
    override fun setTv(id: String?) = prefs.edit { putString(TV, id) }
    override fun setFan(id: String?) = prefs.edit { putString(FAN, id) }

    private companion object {
        const val TV = "tv"
        const val FAN = "fan"
    }
}
