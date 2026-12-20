package app.pakka.ui.setup

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.pakka.alerts.AlertsCopy
import app.pakka.alerts.HomeLabel
import app.pakka.alerts.Registration
import app.pakka.alerts.RelayAccount
import app.pakka.alerts.RelaySetup
import app.pakka.core.alerts.FaultType
import app.pakka.ui.dock.QrCode
import app.pakka.ui.theme.PakkaAction
import app.pakka.ui.theme.PakkaBusy
import app.pakka.ui.theme.PakkaChipRow
import app.pakka.ui.theme.PakkaConfirmDialog
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.PakkaTextButton
import app.pakka.ui.theme.PakkaTheme
import app.pakka.ui.theme.SetupColors
import kotlinx.coroutines.launch

/**
 * What the alerts screen shows. [relayUrl] and [botName] are the values in effect: built into the APK, or set under
 * Developer (A1). [waiting]: alerts on the phone not yet taken by the relay.
 */
data class AlertsView(val relayUrl: String?, val botName: String?, val account: RelayAccount?, val allowed: Set<FaultType>, val waiting: Int)

/** The alerts screen's fixed lines (A6). */
object ConsentCopy {
    const val OFFLINE = "AC, TV and fan control works offline; only alerts need data."

    /** The one 112 line on the alerts screen, at the top: seen before Register and before any Haan. */
    const val EMERGENCY = "Not an emergency service: call 112. Elderline 14567 (8 am–8 pm)."

    const val OFF_BUTTON = "Turn alerts off"
    const val OFF_TITLE = "Turn alerts off?"
    const val OFF_CONFIRM = "Turn off"
    const val OFF_KEEP = "Keep alerts on"

    /**
     * What turning alerts off does, as AppContainer.alertsOff does it; the server's delete is best effort. [who]: the
     * home's label; [tapper]: who taps Haan ([whoSaysHaan]).
     */
    fun offBody(who: String, tapper: String = who) =
        "You will stop getting alerts about $who. This phone forgets the alert setup, drops any alerts still waiting, and " +
            "asks the alert server to delete this home. AC, TV and fan control keeps working. To turn alerts on again, " +
            "register again, and $tapper taps Haan for each alert again."

    /**
     * Registered, but the parent has said Haan to no alert yet, so nothing is sent (phone test, 19 Dec: this looked
     * like "on"). Shown right above the Haan buttons. [who]: who taps Haan ([whoSaysHaan]).
     */
    fun noneOn(who: String) = "No alert is on yet. Nothing is sent until $who taps Haan on one below."

    /**
     * A result note in plain ink rather than red: exactly a save, a registration, or alerts turned off. Never green.
     * Anything else is the fault colour, including "Alerts are off on this phone …" when the server's delete failed.
     */
    fun isOkNote(note: String) = note in setOf(AlertsCopy.SAVED, RelaySetup.REGISTERED, AlertsCopy.OFF)

    /** In the tapped card while its change is sent. */
    const val SAVING = "Saving…"

    /** Beside the QR, when it opens the Telegram chat: what to do, and the one-time, 24 h rule with its way out. */
    const val QR_SCAN = "Scan this with your phone's camera. It opens Pakka's chat in Telegram: tap Start there. " +
        "This QR works once, within 24 hours of registering."
    const val QR_AGAIN = "If it no longer works: tap Turn alerts off below, register again, and the parent taps Haan again."

    /** Beside the QR, when there is no Telegram chat to open and it opens the status page. */
    const val QR_PAGE = "Scan this with your phone's camera. It opens the status page with the open faults."

    const val COPY_LINK = "Copy the status-page link"
    const val COPIED = "Copied."

    /** The status page, named but never drawn: anyone near the phone could photograph the link. */
    fun statusPage(who: String) = "Status page for the child: the open faults about $who"

    /** The first step's heading, before and after registering, so the steps always run 1, 2. */
    fun stepOne(account: RelayAccount?) = account?.let { "1. Registered as ${labelName(it.label)}" } ?: "1. Register this home"

    /** The QR's lines; never the link code, which the QR carries. */
    fun qrCaption(v: AlertsView): List<String> {
        val r = v.account?.registration ?: return emptyList()
        return if (v.botName != null && r.linkCode.isNotEmpty()) listOf(QR_SCAN, QR_AGAIN) else listOf(QR_PAGE)
    }

    /** The line inside one alert's card: "Saving…" while its change is sent, then the result, in that card only. */
    fun cardLine(type: FaultType, pending: FaultType?, note: Pair<FaultType, String>?): String? = when {
        pending == type -> SAVING
        note?.first == type -> note.second
        else -> null
    }
}

/**
 * Copies [text] marked sensitive, so Android shows no preview of it (EXTRA_IS_SENSITIVE from API 33; the same key is
 * honoured from API 30 on some phones).
 */
private fun copySensitive(context: Context, label: String, text: String) {
    val clip = ClipData.newPlainText(label, text)
    val key = if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE"
    clip.description.extras = PersistableBundle().apply { putBoolean(key, true) }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}

/** The child's link: the Telegram bot with the link code if the bot's name is set, else the status page. */
fun childLink(v: AlertsView): String? {
    val r = v.account?.registration ?: return null
    val bot = v.botName
    return if (bot != null && r.linkCode.isNotEmpty()) "https://t.me/$bot?start=${r.linkCode}" else r.childUrl.takeIf { it.isNotEmpty() }
}

/**
 * A15 Step 3, the one consent screen for Round 2 (spec §11.1), from Settings and the setup wizard (A16). The child
 * registers the home on the relay (a label, never a name) at the address built into the APK or set under Developer,
 * and scans the QR for the alerts; then the parent approves each alert type with their own tap ([AlertTypes]).
 * Without this, Pakka is a talking remote only: no alerts and no network use. "Turn alerts off" asks first, then
 * forgets the account here and deletes the home on the relay.
 */
@Composable
fun ConsentScreen(
    view: AlertsView,
    onRegister: suspend (label: HomeLabel) -> String?,
    onAllowed: suspend (Set<FaultType>) -> String?,
    onOff: suspend () -> String,
    onClose: () -> Unit,
    defaultLabel: HomeLabel = HomeLabel.MAA,
) {
    val c = SetupColors
    var label by remember { mutableStateOf(view.account?.label ?: defaultLabel) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    var confirmOff by remember { mutableStateOf(false) }
    // S7-9: the alert whose Haan or Nahi is being sent, and the last result, shown in that alert's own card.
    var pending by remember { mutableStateOf<FaultType?>(null) }
    var cardNote by remember { mutableStateOf<Pair<FaultType, String>?>(null) }
    var copied by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feel = rememberSetupHaptics()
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
        PakkaAction(
            if (busy) "Registering…" else "Register", enabled = !busy && view.relayUrl != null,
            hint = RelaySetup.MISSING.takeIf { view.relayUrl == null },
        ) { act { onRegister(label) } }
    } else {
        PakkaAction("Done", enabled = !busy, onClick = onClose)
    }
    val others = if (account == null) emptyList() else listOf(PakkaAction(ConsentCopy.OFF_BUTTON, enabled = !busy) { confirmOff = true })

    PakkaScreen("Alerts", onBack = onClose, backEnabled = !busy, spacing = 12.dp, main = main, others = others) {
        val t = MaterialTheme.typography
        Text(ConsentCopy.OFFLINE, t.bodyMedium, c.inkSoft)
        Text(ConsentCopy.EMERGENCY, t.titleSmall, c.fault)
        Text(ConsentCopy.stepOne(account), t.titleMedium)
        if (account == null) {
            Text("Who is this Pakka for? Only this word is stored, never a name.", t.bodyMedium)
            PakkaChipRow(HomeLabel.entries.map(::labelName), HomeLabel.entries.indexOf(label)) { label = HomeLabel.entries[it] }
            // P1-14: only while the registration is really on its way.
            if (busy) PakkaBusy("Registering this home on the alert server")
        } else {
            val who = labelName(account.label)
            childLink(view)?.let { link ->
                // Upright there is no room beside the QR, so its text wraps under it at full width; on its side they share a row.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    QrCode(link, sizeMm = 28f, description = "QR code for your phone: alerts about $who")
                    Column(Modifier.widthIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        ConsentCopy.qrCaption(view).forEachIndexed { i, line ->
                            if (i == 0) Text(line, t.bodyMedium) else Text(line, t.bodySmall, c.inkSoft)
                        }
                    }
                }
            }
            // The status page is named and can be copied, but its link is never drawn.
            val page = account.registration.childUrl
            if (page.isNotEmpty()) {
                Text(ConsentCopy.statusPage(who), t.bodyMedium)
                PakkaTextButton(ConsentCopy.COPY_LINK) {
                    copySensitive(context, "Pakka status page", page)
                    copied = true
                }
                if (copied) Text(ConsentCopy.COPIED, t.bodySmall, c.inkSoft)
            }
            Text("2. The parent approves each alert", t.titleMedium)
            if (view.allowed.isEmpty()) Text(ConsentCopy.noneOn(whoSaysHaan(account.label)), t.titleSmall)
            // Every chip stays off while a change is sent: two at once would each send a list built from the same old one.
            AlertTypes(account.label, view.allowed, enabled = !busy, pending = pending, note = cardNote) { type, on ->
                busy = true
                pending = type
                cardNote = null
                note = null
                val asked = if (on) view.allowed + type else view.allowed - type
                scope.launch {
                    val r = onAllowed(asked)
                    if (r != null && !ConsentCopy.isOkNote(r)) feel(Feel.FAIL)
                    cardNote = r?.let { type to it }
                    pending = null
                    busy = false
                }
            }
            if (view.waiting > 0) Text("${view.waiting} alert(s) waiting on this phone to be sent.", t.bodyMedium, c.inkSoft)
        }
        note?.let { Text(it, t.bodyMedium, if (ConsentCopy.isOkNote(it)) c.ink else c.fault) }
    }
    // Nothing happens until "Turn off": "Keep alerts on" or a tap outside leaves the account and the Haan choices as they are.
    if (confirmOff && account != null) {
        PakkaConfirmDialog(
            ConsentCopy.OFF_TITLE, ConsentCopy.offBody(labelName(account.label), whoSaysHaan(account.label)), ConsentCopy.OFF_CONFIRM, ConsentCopy.OFF_KEEP,
            onConfirm = { confirmOff = false; act { onOff() } },
            onDismiss = { confirmOff = false },
        )
    }
}

@Composable
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)

private val previewView = AlertsView(
    "https://alerts.example", "ExampleHomeBot",
    RelayAccount(HomeLabel.MAA, Registration("h1", "t", "K7PX2M9Q", "https://alerts.example/c/x")),
    setOf(FaultType.AC_NOT_RESPONDING), waiting = 0,
)

@Preview(widthDp = 720, heightDp = 600)
@Composable
private fun ConsentRegisteredPreview() {
    PakkaTheme {
        ConsentScreen(previewView, onRegister = { null }, onAllowed = { null }, onOff = { "" }, onClose = {})
    }
}

/** Upright: the QR's text sits under the QR at full width instead of being squeezed beside it. */
@Preview(widthDp = 360, heightDp = 800)
@Composable
private fun ConsentRegisteredUprightPreview() {
    PakkaTheme {
        ConsentScreen(previewView.copy(allowed = emptySet()), onRegister = { null }, onAllowed = { null }, onOff = { "" }, onClose = {})
    }
}

/** No address built in or saved: Register is off, and the line above it says why. */
@Preview(widthDp = 360, heightDp = 800)
@Composable
private fun ConsentNoAddressPreview() {
    PakkaTheme {
        ConsentScreen(AlertsView(null, null, null, emptySet(), 0), onRegister = { null }, onAllowed = { null }, onOff = { "" }, onClose = {})
    }
}
