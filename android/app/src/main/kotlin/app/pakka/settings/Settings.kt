package app.pakka.settings

import android.content.Context
import androidx.core.content.edit
import app.pakka.camera.DisplayCheck
import app.pakka.core.alerts.FaultType
import app.pakka.setup.SetupCopy
import app.pakka.ui.setup.ALERT_TEXT
import java.time.LocalTime

/**
 * O1: the words on the Settings screen's rows. Plain words for the family: what each part does now, never a family
 * id, an address or a test detail (those are on the Developer screen). Nothing here is green, a tick or "Pakka".
 */
object SettingsStatus {
    /**
     * [id]: the paired or forced AC family, null if none. "Checked by beep" only for a real pairing, which the AC's
     * beep confirmed; a family picked in Developer was never checked. In demo mode the virtual AC answers.
     */
    fun ac(id: String?, forced: Boolean, demo: Boolean): String = when {
        id == null && demo -> "Virtual AC (demo)"
        id == null -> "Not paired yet"
        else -> SetupCopy.acName(id) + (if (forced) ", picked by hand (not checked)" else ", checked by beep") + if (demo) " (demo)" else ""
    }

    /**
     * [label]: who taps Haan for the registered home ("Maa"; "the parent" for a home labelled Ghar), null when alerts
     * are off; [approved]: the kinds the parent said Haan to.
     */
    fun alerts(label: String?, approved: Int): String = when {
        label == null -> "Off"
        approved <= 0 -> "Waiting for $label's Haan"
        approved == 1 -> "On for 1 kind"
        else -> "On for $approved kinds"
    }

    /** The approved kinds Pakka really sends: a Haan for one it never raises yet turns nothing on (S7-12). */
    fun sentKinds(allowed: Set<FaultType>): Int = allowed.count { ALERT_TEXT.getValue(it).raisedYet }

    /**
     * The display check's words, the same as on its own screen (C2): "On" carries the number the display showed when
     * the check was set up, and says nothing about the room.
     */
    fun display(check: DisplayCheck, demo: Boolean): String = if (demo) "Not used in demo mode" else SetupCopy.displayCheck(check)

    /** [passed]: the power-cut check's result, null if it was never run; the same words as its screen (G7). */
    fun powerCut(passed: Boolean?): String = SetupCopy.powerCut(passed)

    /**
     * D11: the bedtime button's row: "Off", or when on the hours the dock shows it, from the evening start [from] until
     * night mode [until] ("On · 8 pm to 10 pm").
     */
    fun bedtime(on: Boolean, from: LocalTime, until: LocalTime): String = if (on) "On · ${night(from, until)}" else "Off"

    /** The night hours in use: "10 pm to 6 am"; minutes only when they aren't zero ("8:30 pm"). */
    fun night(start: LocalTime, end: LocalTime): String = "${clock(start)} to ${clock(end)}"

    internal fun clock(t: LocalTime): String {
        val h = (t.hour % 12).let { if (it == 0) 12 else it }
        val m = if (t.minute == 0) "" else ":" + t.minute.toString().padStart(2, '0')
        return "$h$m ${if (t.hour < 12) "am" else "pm"}"
    }
}

/** The Settings screen's fixed words. */
object SettingsCopy {
    const val TITLE = "Settings"
    const val AC = "AC"
    const val ALERTS = "Alerts"
    const val DISPLAY = "Display check"
    const val POWER_CUT = "Power-cut check"
    const val NIGHT = "Night"
    const val SETUP_AGAIN = "Set up again"
    const val SETUP_AGAIN_NOTE = "Shows the first-run steps again; what is set up stays until you change it"
    const val ABOUT_NOTE = "What Pakka does and doesn't, with the words to say to the parent"
    const val DEVELOPER = "Developer"
    const val DEVELOPER_NOTE = "Traces, test tools and the alert server address"

    /** D11: the switch for the dock's "Sone ka time" tile. */
    const val BEDTIME = "Bedtime button"

    /** D11: under the switch: what the tile does, from the evening start [from] until night mode [until]. */
    fun bedtimeDetail(from: LocalTime, until: LocalTime): String {
        val start = SettingsStatus.clock(from)
        val end = SettingsStatus.clock(until)
        return "Shows a \"Sone ka time\" button on the dock from $start to $end. One press reads the bedtime plan out loud, " +
            "for example \"TV band, pankha 2, AC 26 sone wala, 4 baje band. Haan ho to button phir dabaiye.\" " +
            "Nothing is sent until a second press. Only the AC, TV and fan set up here are used. " +
            "After $end, a press with no words offers the same plan."
    }

    fun version(name: String) = "Version $name"
}

/**
 * Seven quick taps on the Version row turn on Developer in a release build, like Android's build-number unlock. A gap
 * longer than [gapMs] between taps starts the count again; once unlocked, every tap returns 0.
 */
class DevUnlock(private val needed: Int = 7, private val gapMs: Long = 2_000) {
    private var count = 0
    private var last: Long? = null
    private var unlocked = false

    /** Taps still needed after this one; 0 means unlock now (and stays 0). */
    fun tap(nowMs: Long): Int {
        if (unlocked) return 0
        val prev = last
        if (prev != null && nowMs - prev > gapMs) count = 0
        last = nowMs
        count++
        val left = (needed - count).coerceAtLeast(0)
        if (left == 0) unlocked = true
        return left
    }

    companion object {
        const val ALREADY_ON = "Developer is already on"

        /** The Version row's note after a tap: nothing while more than 4 taps remain, then a count down. */
        fun note(left: Int): String? = when {
            left > 4 -> null
            left <= 0 -> "Developer is on"
            left == 1 -> "1 more tap to turn on Developer"
            else -> "$left more taps to turn on Developer"
        }
    }
}

/** Debug and eval builds always show Developer (the eval runners are needed at the AC session, D-28); release after the unlock. */
object DevOptions {
    fun visible(buildType: String, unlocked: Boolean) = buildType != "release" || unlocked
}

/** Whether Developer was unlocked on this phone. It persists, so phone screenshots don't need the 7 taps each time. */
interface DevOptionsStore {
    var unlocked: Boolean
}

class PrefsDevOptions(context: Context) : DevOptionsStore {
    private val prefs = context.getSharedPreferences("pakka_dev", Context.MODE_PRIVATE)

    override var unlocked: Boolean
        get() = prefs.getBoolean(KEY_UNLOCKED, false)
        set(v) = prefs.edit { putBoolean(KEY_UNLOCKED, v) }

    private companion object {
        const val KEY_UNLOCKED = "unlocked"
    }
}
