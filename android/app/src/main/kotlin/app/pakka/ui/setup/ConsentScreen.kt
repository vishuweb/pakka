package app.pakka.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.pakka.alerts.HomeLabel
import app.pakka.alerts.Registration
import app.pakka.alerts.RelayAccount
import app.pakka.core.alerts.FaultType
import app.pakka.ui.dock.QrCode
import app.pakka.ui.theme.PakkaAction
import app.pakka.ui.theme.PakkaChipRow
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

    val account = view.account
    // Before registering, "Register" is the main button. After, "Done" only closes the screen: each alert type is
    // still switched on only by the parent's own "Haan" chip.
    val main = if (account == null) {
        PakkaAction(if (busy) "Registering…" else "Register", enabled = !busy && url.isNotBlank()) {
            act { onRegister(label, url, bot.ifBlank { null }) }
        }
    } else {
        PakkaAction("Done", enabled = !busy, onClick = onClose)
    }
    val others = if (account == null) emptyList() else listOf(PakkaAction("Turn alerts off (talking remote only)", enabled = !busy) { act { onOff() } })

    PakkaScreen("Alerts", onBack = onClose, backEnabled = !busy, spacing = 12.dp, main = main, others = others) {
        val t = MaterialTheme.typography
        Text("AC, TV and fan control works offline; only alerts need data. Not an emergency service: call 112.", t.bodyMedium, c.inkSoft)
        if (account == null) {
            Text("1. Register this home", t.titleMedium)
            Text("Who is this Pakka for? Only this word is stored, never a name.", t.bodyMedium)
            PakkaChipRow(HomeLabel.entries.map(::labelName), HomeLabel.entries.indexOf(label)) { label = HomeLabel.entries[it] }
            Field("Relay address", url, "https://…", KeyboardType.Uri) { url = it }
            Field("Telegram bot (optional)", bot, "bot name, without @", KeyboardType.Ascii) { bot = it }
        } else {
            Text("Registered as ${labelName(account.label)}", t.titleMedium, c.pass)
            childLink(view)?.let { link ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    QrCode(link, sizeMm = 28f)
                    Column(Modifier.width(360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("The child scans this with their own phone.", t.bodyMedium)
                        if (view.botName != null && account.registration.linkCode.isNotEmpty()) {
                            Text("It opens the bot; Start links the chat (code ${account.registration.linkCode}, once, within 24 h).", t.bodySmall, c.inkSoft)
                        }
                        if (account.registration.childUrl.isNotEmpty()) Text("Open faults: ${account.registration.childUrl}", t.bodySmall, c.inkSoft)
                    }
                }
            }
            Text("2. The parent approves each alert", t.titleMedium)
            AlertTypes(account.label, view.allowed, enabled = !busy) { type, on ->
                act { onAllowed(if (on) view.allowed + type else view.allowed - type) }
            }
            if (view.waiting > 0) Text("${view.waiting} alert(s) waiting on the phone for the relay.", t.bodyMedium, c.inkSoft)
        }
        note?.let { Text(it, t.bodyMedium, if (it.startsWith("Saved") || it.startsWith("Registered") || it.startsWith("Alerts are off")) c.pass else c.fault) }
    }
}

@Composable
private fun Field(label: String, value: String, hint: String, type: KeyboardType, onChange: (String) -> Unit) = PakkaField(label, value, hint, type, onChange)

@Composable
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)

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
