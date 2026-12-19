package app.pakka.dock

import android.content.Context
import androidx.core.content.edit

/** The dock's own choices, set in Settings and kept on the phone. */
interface DockPrefs {
    /** D11: the "Sone ka time" tile on the idle dock, from the evening start until night mode. Off by default. */
    fun bedtimeTile(): Boolean
    fun setBedtimeTile(on: Boolean)
}

class PrefsDockPrefs(context: Context) : DockPrefs {
    private val prefs = context.getSharedPreferences("pakka_dock", Context.MODE_PRIVATE)

    override fun bedtimeTile(): Boolean = prefs.getBoolean(KEY_BEDTIME_TILE, false)

    override fun setBedtimeTile(on: Boolean) = prefs.edit { putBoolean(KEY_BEDTIME_TILE, on) }

    private companion object {
        const val KEY_BEDTIME_TILE = "bedtime_tile"
    }
}
