package app.pakka.tv

import android.content.Context
import androidx.core.content.edit

/** The TV, set-top box and fan picked at setup (A14, wizard step 8), by encoder id; null when there is none. */
interface DevicesStore {
    fun tv(): String?
    fun stb(): String?
    fun fan(): String?

    /** Picking a device (again) clears its test. */
    fun setTv(id: String?)
    fun setStb(id: String?)
    fun setFan(id: String?)

    /** The child saw the device react to the wizard's test. */
    fun tvTested(): Boolean
    fun stbTested(): Boolean
    fun fanTested(): Boolean
    fun setTvTested(ok: Boolean)
    fun setStbTested(ok: Boolean)
    fun setFanTested(ok: Boolean)

    /** Favourite channels (FR-TV-1): slot 1–5 to the channel number's digits. */
    fun favourites(): Map<Int, String>
    fun setFavourite(slot: Int, digits: String?)

    /** "Does your fan beep?" (wizard step 8); null if not asked. Not used yet: no fan beep is learned (FR-FAN-2). */
    fun fanBeeps(): Boolean?
    fun setFanBeeps(beeps: Boolean)
}

class PrefsDevicesStore(context: Context) : DevicesStore {
    private val prefs = context.getSharedPreferences("pakka_devices", Context.MODE_PRIVATE)

    override fun tv(): String? = prefs.getString(TV, null)
    override fun stb(): String? = prefs.getString(STB, null)
    override fun fan(): String? = prefs.getString(FAN, null)
    override fun setTv(id: String?) = prefs.edit { putString(TV, id); remove(TV_OK) }
    override fun setStb(id: String?) = prefs.edit { putString(STB, id); remove(STB_OK) }
    override fun setFan(id: String?) = prefs.edit { putString(FAN, id); remove(FAN_OK); remove(FAN_BEEPS) }
    override fun tvTested(): Boolean = prefs.getBoolean(TV_OK, false)
    override fun stbTested(): Boolean = prefs.getBoolean(STB_OK, false)
    override fun fanTested(): Boolean = prefs.getBoolean(FAN_OK, false)
    override fun setTvTested(ok: Boolean) = prefs.edit { putBoolean(TV_OK, ok) }
    override fun setStbTested(ok: Boolean) = prefs.edit { putBoolean(STB_OK, ok) }
    override fun setFanTested(ok: Boolean) = prefs.edit { putBoolean(FAN_OK, ok) }

    override fun favourites(): Map<Int, String> =
        (1..5).mapNotNull { slot -> prefs.getString("$FAV$slot", null)?.let { slot to it } }.toMap()

    override fun setFavourite(slot: Int, digits: String?) {
        require(slot in 1..5) { "favourite slot $slot" }
        prefs.edit { if (digits == null) remove("$FAV$slot") else putString("$FAV$slot", digits) }
    }
    override fun fanBeeps(): Boolean? = if (prefs.contains(FAN_BEEPS)) prefs.getBoolean(FAN_BEEPS, false) else null
    override fun setFanBeeps(beeps: Boolean) = prefs.edit { putBoolean(FAN_BEEPS, beeps) }

    private companion object {
        const val TV = "tv"
        const val STB = "stb"
        const val STB_OK = "stb_tested"
        const val FAV = "fav_"
        const val FAN = "fan"
        const val TV_OK = "tv_tested"
        const val FAN_OK = "fan_tested"
        const val FAN_BEEPS = "fan_beeps"
    }
}
