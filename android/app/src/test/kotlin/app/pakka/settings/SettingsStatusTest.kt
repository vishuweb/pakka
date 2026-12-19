package app.pakka.settings

import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SettingsStatusTest {
    @Test
    fun acRowSaysHowTheAcWasChecked() {
        assertEquals("Voltas, checked by beep", SettingsStatus.ac("VOLTAS", forced = false, demo = false))
        assertEquals("Gree, picked by hand (not checked)", SettingsStatus.ac("GREE", forced = true, demo = false))
        assertEquals("Virtual AC (demo)", SettingsStatus.ac(null, forced = false, demo = true))
        assertEquals("Not paired yet", SettingsStatus.ac(null, forced = false, demo = false))
        assertEquals("LG, checked by beep (demo)", SettingsStatus.ac("LG2", forced = false, demo = true))
    }

    @Test
    fun alertsRowCountsTheKindsTheParentApproved() {
        assertEquals("Off", SettingsStatus.alerts(null, 0))
        assertEquals("Waiting for Maa's Haan", SettingsStatus.alerts("Maa", 0))
        assertEquals("On for 1 kind", SettingsStatus.alerts("Maa", 1))
        assertEquals("On for 2 kinds", SettingsStatus.alerts("Nani", 2))
    }

    @Test
    fun displayRowIsOffOrWhatTheDisplayShowed() {
        assertEquals("Off", SettingsStatus.display(null, demo = false))
        assertEquals("On (showed 26)", SettingsStatus.display(26, demo = false))
        assertEquals("Not used in demo mode", SettingsStatus.display(26, demo = true))
    }

    @Test
    fun powerCutRowSaysWhetherRecoveryIsOn() {
        assertEquals("Not done", SettingsStatus.powerCut(null))
        assertEquals("Passed: recovery after a power cut is on", SettingsStatus.powerCut(true))
        assertEquals("Didn't pass: recovery after a power cut is off", SettingsStatus.powerCut(false))
    }

    @Test
    fun nightRowReadsTheNightHours() {
        assertEquals("10 pm to 6 am", SettingsStatus.night(LocalTime.of(22, 0), LocalTime.of(6, 0)))
        assertEquals("8:30 pm to 6 am", SettingsStatus.night(LocalTime.of(20, 30), LocalTime.of(6, 0)))
        assertEquals("12 am to 12:05 pm", SettingsStatus.night(LocalTime.MIDNIGHT, LocalTime.of(12, 5)))
    }

    /** Settings is for the family: plain words, none of the developer's, and never the word that only a display reading earns. */
    @Test
    fun settingsWordsHaveNoDeveloperWordsAndNoPakka() {
        val words = listOf(
            SettingsStatus.ac("VOLTAS", false, false), SettingsStatus.ac("GREE", true, true), SettingsStatus.ac(null, false, true),
            SettingsStatus.ac(null, false, false),
            SettingsStatus.alerts(null, 0), SettingsStatus.alerts("Maa", 0), SettingsStatus.alerts("Maa", 1), SettingsStatus.alerts("Maa", 3),
            SettingsStatus.display(null, false), SettingsStatus.display(26, false), SettingsStatus.display(null, true),
            SettingsStatus.powerCut(null), SettingsStatus.powerCut(true), SettingsStatus.powerCut(false),
            SettingsStatus.night(LocalTime.of(22, 0), LocalTime.of(6, 0)),
            SettingsCopy.TITLE, SettingsCopy.AC, SettingsCopy.ALERTS, SettingsCopy.DISPLAY, SettingsCopy.POWER_CUT, SettingsCopy.NIGHT,
            SettingsCopy.SETUP_AGAIN, SettingsCopy.SETUP_AGAIN_NOTE, SettingsCopy.DEVELOPER, SettingsCopy.DEVELOPER_NOTE,
            SettingsCopy.version("0.1.0"), DevUnlock.ALREADY_ON,
        ) + (0..6).mapNotNull { DevUnlock.note(it) }
        for (w in words) {
            for (banned in listOf("family", "relay", "crop", "frame", "probe", "ir emitter", "this build", "pakka")) {
                assertFalse(banned in w.lowercase(), "\"$w\" has \"$banned\"")
            }
        }
    }
}
