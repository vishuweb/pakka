package app.pakka.ui.settings

import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.pakka.settings.DevUnlock
import app.pakka.settings.SettingsCopy
import app.pakka.ui.theme.PakkaIcons
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaTheme

/** What the Settings rows say, from [app.pakka.settings.SettingsStatus]. [developer]: show the Developer row. */
data class SettingsView(
    val ac: String,
    val alerts: String,
    val display: String,
    val powerCut: String,
    val night: String,
    val version: String,
    val developer: Boolean,
)

/**
 * O1: the family's Settings, opened from the dock. One plain list in the Google Settings style: each row has an icon,
 * its name and what it is set to now, and a chevron when it opens a screen. Night is information only. Seven quick
 * taps on Version turn on the Developer row in a release build ([DevUnlock]); debug and eval builds always show it.
 * Neutral colours only: no green, no tick.
 */
@Composable
fun SettingsScreen(
    view: SettingsView,
    onAc: () -> Unit,
    onAlerts: () -> Unit,
    onDisplay: () -> Unit,
    onPowerCut: () -> Unit,
    onSetupAgain: () -> Unit,
    onDeveloper: () -> Unit,
    onUnlock: () -> Unit,
    onClose: () -> Unit,
    now: () -> Long = SystemClock::uptimeMillis,
) {
    PakkaScreen(SettingsCopy.TITLE, onBack = onClose, spacing = 0.dp) {
        SettingsRow(PakkaIcons.AcUnit, SettingsCopy.AC, view.ac, onAc)
        SettingsRow(PakkaIcons.Notifications, SettingsCopy.ALERTS, view.alerts, onAlerts)
        SettingsRow(PakkaIcons.Visibility, SettingsCopy.DISPLAY, view.display, onDisplay)
        SettingsRow(PakkaIcons.PowerSettingsNew, SettingsCopy.POWER_CUT, view.powerCut, onPowerCut)
        SettingsRow(PakkaIcons.Bedtime, SettingsCopy.NIGHT, view.night, onClick = null)
        // Not a page to come back from: the setup steps take over until they finish.
        SettingsRow(PakkaIcons.RestartAlt, SettingsCopy.SETUP_AGAIN, SettingsCopy.SETUP_AGAIN_NOTE, onSetupAgain, chevron = false)
        if (view.developer) SettingsRow(PakkaIcons.Code, SettingsCopy.DEVELOPER, SettingsCopy.DEVELOPER_NOTE, onDeveloper)
        val unlock = remember { DevUnlock() }
        var note by remember { mutableStateOf<String?>(null) }
        SettingsRow(PakkaIcons.Info, SettingsCopy.version(view.version), note, chevron = false, onClick = {
            note = if (view.developer) {
                DevUnlock.ALREADY_ON
            } else {
                val left = unlock.tap(now())
                if (left == 0) onUnlock()
                DevUnlock.note(left)
            }
        })
    }
}

/**
 * One row. With [onClick] the whole row is one button for TalkBack ("AC, Voltas, checked by beep, button"); without,
 * it is read as one item and does nothing.
 */
@Composable
private fun SettingsRow(icon: ImageVector, title: String, status: String?, onClick: (() -> Unit)?, chevron: Boolean = onClick != null) {
    val row = if (onClick != null) {
        Modifier.clip(MaterialTheme.shapes.large).clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier.semantics(mergeDescendants = true) {}
    }
    ListItem(
        headlineContent = { Text(title) },
        modifier = row,
        supportingContent = status?.let { s -> { Text(s) } },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = if (chevron) {
            { Icon(PakkaIcons.ChevronRight, contentDescription = null) }
        } else null,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun SettingsPreview() {
    PakkaTheme {
        SettingsScreen(
            SettingsView(
                ac = "Voltas, checked by beep", alerts = "Waiting for Maa's Haan", display = "On (showed 26)",
                powerCut = "Passed: recovery after a power cut is on", night = "10 pm to 6 am", version = "0.1.0", developer = true,
            ),
            onAc = {}, onAlerts = {}, onDisplay = {}, onPowerCut = {}, onSetupAgain = {}, onDeveloper = {}, onUnlock = {}, onClose = {},
        )
    }
}
