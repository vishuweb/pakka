package app.pakka.ui.setup

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.pakka.alerts.HomeLabel
import app.pakka.alerts.Registration
import app.pakka.alerts.RelayAccount
import app.pakka.core.alerts.FaultType
import app.pakka.ui.dock.QrCode
import app.pakka.ui.theme.PakkaButton
import app.pakka.ui.theme.PakkaChip
import app.pakka.ui.theme.PakkaField
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.PakkaTheme
import app.pakka.ui.theme.SetupColors
import kotlinx.coroutines.launch

/** What the alerts screen shows. [waiting]: alerts on the phone not yet taken by the relay. */
data class AlertsView(val relayUrl: String?, val botName: String?, val account: RelayAccount?, val allowed: Set<FaultType>, val waiting: Int)

/** The child's link: the Telegram bot with the link code if the bot's name is set, else the status page. */
fun childLink(v: AlertsView): String? {
    val r = v.account?.registration ?: return null
    val bot = v.botName
    return if (bot != null && r.linkCode.isNotEmpty()) "https://t.me/$bot?start=${r.linkCode}" else r.childUrl.takeIf { it.isNotEmpty() }
}

/**
 * A15 Step 3, the one consent screen for Round 2 (spec §11.1), from the debug overlay until the setup wizard (A16).
 * The child registers the home on the relay (a label, never a name) and scans the QR for the alerts; then the parent
 * approves each alert type with their own tap ([AlertTypes]). Without this, Pakka is a talking remote only: no alerts and
 * no network use. "Turn alerts off" forgets the account here and deletes the home on the relay.
 */
@Composable
fun ConsentScreen(
    view: AlertsView,
    onRegister: suspend (label: HomeLabel, url: String, bot: String?) -> String?,
    onAllowed: suspend (Set<FaultType>) -> String?,
    onOff: suspend () -> String,
    onClose: () -> Unit,
    defaultLabel: HomeLabel = HomeLabel.MAA,
) {
    val c = SetupColors
    var label by remember { mutableStateOf(view.account?.label ?: defaultLabel) }
    var url by remember { mutableStateOf(view.relayUrl.orEmpty()) }
    var bot by remember { mutableStateOf(view.botName.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun act(block: suspend () -> String?) {
        busy = true
        note = null
        scope.launch {
            note = block()
            busy = false
        }
    }

    PakkaScreen("Alerts", onBack = onClose, backEnabled = !busy, spacing = 12.dp) {
        Text("AC, TV and fan control works offline; only alerts need data. Not an emergency service: call 112.", 14, color = c.inkSoft)
        val account = view.account
        if (account == null) {
            Text("1. Register this home", 18, FontWeight.SemiBold)
            Text("Who is this Pakka for? Only this word is stored, never a name.", 14)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HomeLabel.entries.forEach { l -> Chip(labelName(l), l == label) { label = l } }
            }
            Field("Relay address", url, "https://…", KeyboardType.Uri) { url = it }
            Field("Telegram bot (optional)", bot, "bot name, without @", KeyboardType.Ascii) { bot = it }
            Button(if (busy) "Registering…" else "Register", enabled = !busy && url.isNotBlank()) {
                act { onRegister(label, url, bot.ifBlank { null }) }
            }
        } else {
            Text("Registered as ${labelName(account.label)}", 18, FontWeight.SemiBold, color = c.pass)
            childLink(view)?.let { link ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    QrCode(link, sizeMm = 28f)
                    Column(Modifier.width(360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("The child scans this with their own phone.", 15)
                        if (view.botName != null && account.registration.linkCode.isNotEmpty()) {
                            Text("It opens the bot; Start links the chat (code ${account.registration.linkCode}, once, within 24 h).", 13, color = c.inkSoft)
                        }
                        if (account.registration.childUrl.isNotEmpty()) Text("Open faults: ${account.registration.childUrl}", 12, color = c.inkSoft)
                    }
                }
            }
            Text("2. The parent approves each alert", 18, FontWeight.SemiBold)
            AlertTypes(account.label, view.allowed, enabled = !busy) { type, on ->
                act { onAllowed(if (on) view.allowed + type else view.allowed - type) }
            }
            if (view.waiting > 0) Text("${view.waiting} alert(s) waiting on the phone for the relay.", 14, color = c.inkSoft)
            Button("Turn alerts off (talking remote only)", enabled = !busy) { act { onOff() } }
        }
        note?.let { Text(it, 15, color = if (it.startsWith("Saved") || it.startsWith("Registered") || it.startsWith("Alerts are off")) c.pass else c.fault) }
    }
}

@Composable
private fun Field(label: String, value: String, hint: String, type: KeyboardType, onChange: (String) -> Unit) = PakkaField(label, value, hint, type, onChange)

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) = PakkaChip(label, on, onClick = onClick)

@Composable
private fun Text(text: String, size: Int, weight: FontWeight = FontWeight.Normal, color: Color = SetupColors.ink) = PakkaText(text, size, weight, color)

@Composable
private fun Button(label: String, enabled: Boolean = true, onClick: () -> Unit) = PakkaButton(label, enabled, onClick = onClick)

@Preview(widthDp = 720, heightDp = 600)
@Composable
private fun ConsentRegisteredPreview() {
    PakkaTheme {
        ConsentScreen(
            AlertsView(
                "https://relay.example", "PakkaAlertBot",
                RelayAccount(HomeLabel.MAA, Registration("h1", "t", "K7PX2M9Q", "https://relay.example/c/x")),
                setOf(FaultType.AC_NOT_RESPONDING), waiting = 0,
            ),
            onRegister = { _, _, _ -> null }, onAllowed = { null }, onOff = { "" }, onClose = {},
        )
    }
}
