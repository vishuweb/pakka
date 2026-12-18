package app.pakka.ui.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pakka.trace.TraceSummary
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
    val display: String = "not set up (no camera use)",
    val testSet: String? = null,   // null: not the eval build
    val eval: String? = null,      // the eval runners' state; null: not the eval build
    val model: String = "not loaded",
    val modelNote: String? = null,
    val devices: String = "TV none · fan none",
)

/**
 * FR-UI-3: the debug overlay, opened by a long press on the dock. The last ten traces (path, outcome, stage times,
 * tool calls) and the debug controls. Controls for tasks not built yet are shown as such.
 */
@Composable
fun DebugOverlay(
    traces: List<String>,
    info: DebugInfo,
    onDemo: (Boolean) -> Unit,
    onGallery: () -> Unit,
    onExport: () -> Unit,
    onPair: () -> Unit,
    onBench: () -> Unit,
    onForce: (String?) -> Unit,
    onAlerts: () -> Unit,
    onCrop: () -> Unit,
    onSetup: () -> Unit,
    onDrill: () -> Unit,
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
    onClose: () -> Unit,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val c = SetupColors
    Column(Modifier.fillMaxSize().background(c.surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Debug", 20, FontWeight.SemiBold)
            Spacer()
            Button("Refresh", onRefresh)
            Button("Close", onClose)
        }
        val thermal = info.thermalHeadroom?.takeIf { !it.isNaN() }?.let { "%.2f".format(it) } ?: "not reported"
        Text("Thermal headroom $thermal · IR emitter ${if (info.hasIrEmitter) "yes" else "no"} · off-time ${info.offTime ?: "none"}", 14)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val demo = when {
                !info.hasIrEmitter -> "Demo mode: on (no IR emitter)"
                info.demoActive -> "Demo mode: on"
                else -> "Demo mode: off"
            }
            Text(demo, 14)
            if (info.hasIrEmitter) {
                Button(if (info.demoSwitchedOn) "Switch off" else "Switch on") { onDemo(!info.demoSwitchedOn) }
                if (info.demoSwitchedOn != info.demoActive) Text("(after a restart)", 12)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button("States gallery", onGallery)
            Button("Export trace", onExport)
            if (info.hasIrEmitter) Button("IR bench", onBench)
            info.ir?.let { Text("IR: $it", 12, color = c.inkSoft) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("AC: ${info.acFamily ?: "not paired"}", 14)
            Button("Pair the AC", onPair)
            Text("Alerts: ${info.alerts}", 14)
            Button("Alerts", onAlerts)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Display: ${info.display}", 14)
            Button("Display crop", onCrop)
            Button("Set up again", onSetup)
            Button("Power-cut check", onDrill)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Force a family:", 13)
            families.forEach { id -> Button(id) { onForce(id) } }
            Button("Forget") { onForce(null) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(info.devices + ":", 13)
            tvs.forEach { id -> Button(id) { onTv(id) } }
            Button("No TV") { onTv(null) }
            fans.forEach { id -> Button(id) { onFan(id) } }
            Button("No fan") { onFan(null) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Model: ${info.model}", 14)
            Button("Pick the model file", onPickModel)
            revisions.forEachIndexed { i, r -> Button("Download $r (Wi-Fi)") { onDownload(i) } }
        }
        info.modelNote?.let { Text(it, 12, color = c.inkSoft) }
        info.testSet?.let { status ->
            // A18 Step 3: only the eval build has this row. Switching on is a second step after the consent text.
            var asking by remember { mutableStateOf(false) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Test set (eval build): $status", 14)
                if (status.startsWith("on")) Button("Switch off") { onTestSet(false) } else if (!asking) Button("Switch on…") { asking = true }
            }
            if (evalActions.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Eval:", 13)
                    evalActions.forEachIndexed { i, a -> Button(a) { onEval(i) } }
                }
                info.eval?.let { Text(it, 12, color = c.inkSoft) }
            }
            if (asking && !status.startsWith("on")) {
                Text(TEST_SET_CONSENT, 13)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button("The AC owner agreed: switch on") { asking = false; onTestSet(true) }
                    Button("Cancel") { asking = false }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            var typed by remember { mutableStateOf("") }
            Text("Typed command:", 14)
            BasicTextField(
                typed, { typed = it }, singleLine = true,
                textStyle = TextStyle(color = c.ink, fontSize = 15.sp),
                modifier = Modifier.weight(1f).border(1.dp, c.outline, RoundedCornerShape(4.dp)).padding(8.dp),
            )
            Button("Send typed") {
                onTyped(typed.trim())
                typed = ""
            }
        }
        Text("Last ${traces.size} actions, newest first", 14, FontWeight.Medium)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(traces) { line ->
                val s = TraceSummary.of(line)
                val at = Regex("\"tap_ts\":(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull()
                    ?.let { TIME.format(Instant.ofEpochMilli(it).atZone(zone)) } ?: "?"
                Column(Modifier.fillMaxWidth().border(1.dp, c.outline, RoundedCornerShape(4.dp)).padding(6.dp)) {
                    Text(
                        "$at · ${s.path ?: "?"} · ${s.verify ?: "nothing sent"}${if (s.simulated) " (simulated)" else ""} · " +
                            "total ${s.totalMs ?: "?"} ms · IR ${s.irMs ?: "-"} ms · beep +${s.beepDelays.ifEmpty { "-" }} ms · retries ${s.retries ?: 0}",
                        13,
                    )
                    s.calls?.let { Text("model: $it", 12, color = c.inkSoft) }
                    s.readback?.takeIf { it.isNotEmpty() }?.let { Text("read-back: $it", 12, color = c.inkSoft) }
                }
            }
        }
    }
}

private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

private const val TEST_SET_CONSENT =
    "While this is on, every display check saves up to 6 small grey pictures of the AC display and the area around " +
        "it, and every beep check saves its few seconds of sound, in this phone's folder " +
        "Android/data/app.pakka.eval/files/testset/. Nothing is uploaded. Switch on only with the AC owner's OK and with " +
        "no people in the camera's view. The dock shows \"Test-set capture on\" while it is on. Uninstalling the eval app " +
        "deletes the folder."

@Composable
private fun Text(text: String, size: Int, weight: FontWeight = FontWeight.Normal, color: Color = SetupColors.ink) =
    BasicText(text, style = TextStyle(color = color, fontSize = size.sp, fontWeight = weight))

@Composable
private fun Button(label: String, onClick: () -> Unit) =
    BasicText(
        label,
        Modifier.border(1.dp, SetupColors.ink, RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        style = TextStyle(color = SetupColors.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium),
    )

@Composable
private fun androidx.compose.foundation.layout.RowScope.Spacer() = androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))

@Preview(widthDp = 720, heightDp = 340)
@Composable
private fun DebugOverlayPreview() {
    DebugOverlay(
        traces = listOf(
            "{\"tap_ts\":1797582600000,\"path\":\"grammar\",\"readback\":\"ac n26 haan_ho_to_button\",\"ir_ms\":51,\"verify\":\"ACKNOWLEDGED\",\"total_ms\":9200,\"beep_delay_ms\":[300],\"retries\":0,\"simulated\":true}",
        ),
        info = DebugInfo(0.31f, demoActive = true, demoSwitchedOn = false, hasIrEmitter = false, offTime = "04:00", acFamily = "VOLTAS (paired, 1 copy)"),
        onDemo = {}, onGallery = {}, onExport = {}, onPair = {}, onBench = {}, onForce = {}, onAlerts = {}, onCrop = {}, onSetup = {}, onDrill = {}, onTestSet = {}, evalActions = emptyList(), onEval = {}, onTyped = {}, onPickModel = {}, revisions = listOf("7fa1d78", "ee5aff3"), onDownload = {}, families = listOf("LG", "VOLTAS", "GREE"), onRefresh = {}, onClose = {},
    )
}
