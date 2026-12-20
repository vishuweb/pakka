package app.pakka.ui.debug

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.pakka.core.alerts.FaultType
import app.pakka.trace.TraceSummary
import app.pakka.ui.theme.PakkaButton
import app.pakka.ui.theme.PakkaCard
import app.pakka.ui.theme.PakkaField
import app.pakka.ui.theme.PakkaIconButton
import app.pakka.ui.theme.PakkaIcons
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.PakkaTextButton
import app.pakka.ui.theme.PakkaTheme
import app.pakka.ui.theme.SetupColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What the overlay shows besides the traces. */
data class DebugInfo(
    val thermalHeadroom: Float?,
    val demoActive: Boolean,
    val demoSwitchedOn: Boolean,
    val hasIrEmitter: Boolean,
    val offTime: String?,
    val acFamily: String? = null,   // "LG (paired, 1 copy)", "GREE (forced)"; null: none
    val ir: String? = null,         // "longest frame 500 ms (inferred) · lag 3.2 ms"; null in demo mode
    val alerts: String = "off (talking remote only)",
    val acAlert: String = "Alerts: not set up",   // beside Unplug: whether a failed AC command can alert the child
    val display: String = "not set up (no camera use)",
    val testSet: String? = null,   // null: not the eval build
    val eval: String? = null,      // the eval runners' state; null: not the eval build
    val model: String = "not loaded",
    val modelNote: String? = null,
    val devices: String = "TV none · fan none",
    val acUnplugged: Boolean = false,   // the virtual AC unplugged (demo mode only; never saved)
    val relayUrl: String? = null,      // the alert server's address in effect (saved, else built in); null: none
    val relayBot: String? = null,      // the Telegram bot in effect, without @
    val relayRegistered: Boolean = false,
    val relayBuilt: String = "",       // the address built into this APK; empty: none
    val relayBuiltBot: String = "",    // the bot built into this APK; empty: none
    val relaySavedUrl: String = "",    // what Developer saved; empty: nothing (the built-in one applies)
    val relaySavedBot: String = "",
)

/**
 * FR-UI-3: the Developer screen, reached from Settings (O1): the last ten traces (path, outcome, stage times, tool
 * calls) and the test tools. Release builds show it only after 7 taps on Settings › Version, and [onHide] (release
 * builds only) locks it again. The family's tasks (pairing, alerts, the display and power-cut checks, set up again)
 * are rows in Settings; here their raw status keeps the developer detail. Controls for tasks not built yet are shown
 * as such.
 */
@Composable
fun DebugOverlay(
    traces: List<String>,
    info: DebugInfo,
    onDemo: (Boolean) -> Unit,
    onGallery: () -> Unit,
    onExport: () -> Unit,
    onBench: () -> Unit,
    onForce: (String?) -> Unit,
    onTestSet: (Boolean) -> Unit,
    evalActions: List<String>,
    onEval: (Int) -> Unit,
    onTyped: (String) -> Unit,
    onPickModel: () -> Unit,
    revisions: List<String>,
    onDownload: (Int) -> Unit,
    families: List<String>,
    onRefresh: () -> Unit,
    tvs: List<String> = emptyList(),
    fans: List<String> = emptyList(),
    onTv: (String?) -> Unit = {},
    onFan: (String?) -> Unit = {},
    onUnplug: (Boolean) -> Unit = {},
    onHide: (() -> Unit)? = null,
    onRelay: (url: String, bot: String) -> String = { _, _ -> "" },
    onClose: () -> Unit,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val c = SetupColors
    val t = MaterialTheme.typography
    PakkaScreen(
        "Developer", onBack = onClose, scrollable = false, spacing = 8.dp,
        actions = { PakkaIconButton(PakkaIcons.Refresh, "Refresh", onClick = onRefresh) },
    ) {
        // One scrolling list: in portrait the controls alone are taller than the screen, and each row wraps
        // its buttons instead of pushing them off the edge.
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val thermal = info.thermalHeadroom?.takeIf { !it.isNaN() }?.let { "%.2f".format(it) } ?: "not reported"
                    Text("Thermal headroom $thermal · IR emitter ${if (info.hasIrEmitter) "yes" else "no"} · off-time ${info.offTime ?: "none"}", t.bodyMedium)
                    Line {
                        val demo = when {
                            !info.hasIrEmitter -> "Demo mode: on (no IR emitter)"
                            info.demoActive -> "Demo mode: on"
                            else -> "Demo mode: off"
                        }
                        Text(demo, t.bodyMedium)
                        if (info.hasIrEmitter) {
                            Tonal(if (info.demoSwitchedOn) "Switch off" else "Switch on") { onDemo(!info.demoSwitchedOn) }
                            if (info.demoSwitchedOn != info.demoActive) Text("(after a restart)", t.bodySmall)
                        }
                    }
                    if (info.demoActive) {
                        // The demo's failure path: unplugged, the virtual AC stops answering, so the dock reports a failure.
                        Line {
                            Text(if (info.acUnplugged) "Virtual AC: unplugged (commands fail)" else "Virtual AC: plugged in", t.bodyMedium)
                            Tonal(if (info.acUnplugged) "Plug in" else "Unplug") { onUnplug(!info.acUnplugged) }
                            Text(info.acAlert, t.bodySmall, color = c.inkSoft)
                        }
                        Text(UNPLUG_NOTE, t.bodySmall, color = c.inkSoft)
                    }
                    Line {
                        Tonal("States gallery", onGallery)
                        Tonal("Export trace", onExport)
                        if (info.hasIrEmitter) Tonal("IR bench", onBench)
                        info.ir?.let { Text("IR: $it", t.bodySmall, color = c.inkSoft) }
                    }
                    // The family's rows are in Settings; their raw status (copies, camera error, frame size) stays here.
                    Text("AC: ${info.acFamily ?: "not paired"} · Alerts: ${info.alerts} · Display: ${info.display}", t.bodySmall, color = c.inkSoft)
                    Relay(info, onRelay)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Force a family:", t.bodySmall)
                        families.forEach { id -> Tonal(id) { onForce(id) } }
                        Tonal("Forget") { onForce(null) }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(info.devices + ":", t.bodySmall)
                        tvs.forEach { id -> Tonal(id) { onTv(id) } }
                        Tonal("No TV") { onTv(null) }
                        fans.forEach { id -> Tonal(id) { onFan(id) } }
                        Tonal("No fan") { onFan(null) }
                    }
                    Line {
                        Text("Model: ${info.model}", t.bodyMedium)
                        Tonal("Pick the model file", onPickModel)
                        revisions.forEachIndexed { i, r -> Tonal("Download $r (Wi-Fi)") { onDownload(i) } }
                    }
                    info.modelNote?.let { Text(it, t.bodySmall, color = c.inkSoft) }
                    info.testSet?.let { status ->
                        // A18 Step 3: only the eval build has this row. Switching on is a second step after the consent text.
                        var asking by remember { mutableStateOf(false) }
                        Line {
                            Text("Test set (eval build): $status", t.bodyMedium)
                            if (status.startsWith("on")) Tonal("Switch off") { onTestSet(false) } else if (!asking) Tonal("Switch on…") { asking = true }
                        }
                        if (evalActions.isNotEmpty()) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Eval:", t.bodySmall)
                                evalActions.forEachIndexed { i, a -> Tonal(a) { onEval(i) } }
                            }
                            info.eval?.let { Text(it, t.bodySmall, color = c.inkSoft) }
                        }
                        if (asking && !status.startsWith("on")) {
                            AlertDialog(
                                onDismissRequest = { asking = false },
                                title = { androidx.compose.material3.Text("Switch on the test set?") },
                                text = { androidx.compose.material3.Text(TEST_SET_CONSENT) },
                                confirmButton = { PakkaTextButton("The AC owner agreed: switch on") { asking = false; onTestSet(true) } },
                                dismissButton = { PakkaTextButton("Cancel") { asking = false } },
                            )
                        }
                    }
                    var typed by remember { mutableStateOf("") }
                    Text("Typed command", t.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            typed, { typed = it }, Modifier.weight(1f), singleLine = true,
                            textStyle = t.bodyMedium, shape = MaterialTheme.shapes.small,
                        )
                        Tonal("Send typed") {
                            onTyped(typed.trim())
                            typed = ""
                        }
                    }
                    Text("Last ${traces.size} actions, newest first", t.titleSmall)
                }
            }
            items(traces) { line ->
                val s = TraceSummary.of(line)
                val at = Regex("\"tap_ts\":(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull()
                    ?.let { TIME.format(Instant.ofEpochMilli(it).atZone(zone)) } ?: "?"
                PakkaCard(spacing = 2.dp) {
                    Text(
                        "$at · ${s.path ?: "?"} · ${s.verify ?: "nothing sent"}${if (s.simulated) " (simulated)" else ""} · " +
                            "total ${s.totalMs ?: "?"} ms · IR ${s.irMs ?: "-"} ms · beep +${s.beepDelays.ifEmpty { "-" }} ms · retries ${s.retries ?: 0}",
                        t.bodySmall,
                    )
                    s.calls?.let { Text("model: $it", t.bodySmall, color = c.inkSoft) }
                    s.readback?.takeIf { it.isNotEmpty() }?.let { Text("read-back: $it", t.bodySmall, color = c.inkSoft) }
                }
            }
            if (onHide != null) item { Tonal("Hide Developer", onHide) }
        }
    }
}

/**
 * A1: the alert server's address and the bot, for a build without them or hall mode (http to the laptop). Editable
 * only while alerts are off: once registered, the device token must not go to another host.
 */
@Composable
private fun Relay(info: DebugInfo, onRelay: (url: String, bot: String) -> String) {
    val t = MaterialTheme.typography
    val c = SetupColors
    Text("Alert server (relay)", t.titleSmall)
    if (info.relayRegistered) {
        Text("Registered at ${info.relayUrl ?: "?"}. To change it, turn alerts off in Settings › Alerts first.", t.bodyMedium)
    } else {
        // Prefilled with what was saved here only, so Save without an edit never turns the built-in value into a saved one.
        var url by remember(info.relaySavedUrl, info.relaySavedBot) { mutableStateOf(info.relaySavedUrl) }
        var bot by remember(info.relaySavedUrl, info.relaySavedBot) { mutableStateOf(info.relaySavedBot) }
        var saved by remember { mutableStateOf<String?>(null) }
        PakkaField("Relay address", url, "https://… (blank: the built-in one)", KeyboardType.Uri) { url = it }
        PakkaField("Telegram bot (optional)", bot, "bot name, without @ (blank: the built-in one)", KeyboardType.Ascii) { bot = it }
        Tonal("Save") { saved = onRelay(url, bot) }
        saved?.let { Text(it, t.bodySmall, color = c.inkSoft) }
    }
    Text("Built in: ${info.relayBuilt.ifEmpty { "none" }} · bot ${info.relayBuiltBot.ifEmpty { "none" }}", t.bodySmall, color = c.inkSoft)
}

/** A label and its buttons; wraps to the next line when the screen is narrow (portrait). */
@Composable
private fun Line(content: @Composable FlowRowScope.() -> Unit) = FlowRow(
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
    itemVerticalAlignment = Alignment.CenterVertically,
    content = content,
)

/** What unplugging the virtual AC really leads to (S7-12): an alert only after a failed command, and only with a Haan. */
internal const val UNPLUG_NOTE =
    "Unplugged, the virtual AC ignores every command, so the next AC command fails ('AC ne jawab nahi diya'). Only " +
        "then can Telegram get an alert: 'AC jawab nahi de raha', and only if the parent tapped Haan for it. From 10 pm " +
        "to 6 am it waits until 6 am. This is not the charger alert, which Pakka doesn't send yet."

/** Beside Unplug: whether a failed AC command can alert the child right now. */
internal fun acAlertLine(registered: Boolean, allowed: Set<FaultType>): String = when {
    !registered -> "Alerts: not set up"
    FaultType.AC_NOT_RESPONDING in allowed -> "AC alert: on"
    else -> "AC alert: off (the parent hasn't said Haan)"
}

private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

private const val TEST_SET_CONSENT =
    "While this is on, every display check saves up to 6 small grey pictures of the AC display and the area around " +
        "it, and every beep check saves its few seconds of sound, in this phone's folder " +
        "Android/data/app.pakka.eval/files/testset/. Nothing is uploaded. Switch on only with the AC owner's OK and with " +
        "no people in the camera's view. The dock shows \"Test-set capture on\" while it is on. Uninstalling the eval app " +
        "deletes the folder."

@Composable
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)

@Composable
private fun Tonal(label: String, onClick: () -> Unit) = PakkaButton(label, onClick = onClick)

@Composable
private fun androidx.compose.foundation.layout.RowScope.Spacer() = androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))

@Preview(widthDp = 720, heightDp = 340)
@Composable
private fun DebugOverlayPreview() {
    PakkaTheme {
        DebugOverlay(
            traces = listOf(
                "{\"tap_ts\":1797582600000,\"path\":\"grammar\",\"readback\":\"ac n26 haan_ho_to_button\",\"ir_ms\":51,\"verify\":\"ACKNOWLEDGED\",\"total_ms\":9200,\"beep_delay_ms\":[300],\"retries\":0,\"simulated\":true}",
            ),
            info = DebugInfo(0.31f, demoActive = true, demoSwitchedOn = false, hasIrEmitter = false, offTime = "04:00", acFamily = "VOLTAS (paired, 1 copy)"),
            onDemo = {}, onGallery = {}, onExport = {}, onBench = {}, onForce = {}, onTestSet = {}, evalActions = emptyList(), onEval = {}, onTyped = {}, onPickModel = {}, revisions = listOf("7fa1d78", "ee5aff3"), onDownload = {}, families = listOf("LG", "VOLTAS", "GREE"), onRefresh = {}, onHide = {}, onClose = {},
        )
    }
}
