package app.pakka.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.dsp.BeepTemplate
import app.pakka.core.pairing.PairingResult
import app.pakka.core.verify.OutcomeLevel
import app.pakka.pairing.BeepCalibration
import app.pakka.pairing.PairingOutcome
import app.pakka.pairing.PairingProgress
import app.pakka.pairing.Placement
import app.pakka.pairing.PlacementResult
import app.pakka.ui.theme.PakkaButton
import app.pakka.ui.theme.PakkaChipRow
import app.pakka.ui.theme.PakkaProgress
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.PakkaTextButton
import app.pakka.ui.theme.PakkaTheme
import app.pakka.ui.theme.SetupColors
import kotlinx.coroutines.launch

/** Brand chips: the label shown and the hint passed to pairing (it raises families whose id starts with it). */
private val BRANDS = listOf("Not sure" to null, "LG" to "LG", "Voltas" to "VOLTAS", "Daikin" to "DAIKIN", "Samsung" to "SAMSUNG",
    "Midea" to "MIDEA", "Gree" to "GREE")

/** A family id as the child reads it. */
fun familyName(id: String): String = when {
    id.startsWith("LG") -> "LG"
    id.startsWith("VOLTAS") -> "Voltas"
    id.startsWith("DAIKIN") -> "Daikin"
    id.startsWith("SAMSUNG") -> "Samsung"
    id == "MIDEA" -> "Midea"
    id == "GREE" -> "Gree"
    id == "COOLIX" -> "Coolix"
    else -> id
}

/**
 * Setup step 6 (A13): beep calibration, then pairing, then the placement check (UI-UX §5 setup copy). Reached from
 * the debug overlay until the setup wizard (A16) exists. The child answers "is the AC on now?" so it can be put
 * back (the display reading, A11, will replace the question). Each probe is announced with the earcon.
 */
@Composable
fun PairingScreen(
    progress: PairingProgress,
    demo: Boolean,
    canSend: Boolean,
    onCalibrate: suspend () -> List<BeepEvent>,
    onStart: (brandHint: String?, acWasOn: Boolean, setTemplate: BeepTemplate?) -> Unit,
    onCheckAgain: (acWasOn: Boolean) -> Unit,
    onStop: () -> Unit,
    onClose: () -> Unit,
) {
    val c = SetupColors
    var started by remember { mutableStateOf(false) }
    // The driver keeps its last progress; until it moves on, a fresh start shows "Starting…", not the old result.
    var before by remember { mutableStateOf<PairingProgress?>(null) }
    val shown = if (started && progress === before) PairingProgress.Idle else progress
    var brand by remember { mutableStateOf<String?>(null) }
    var acWasOn by remember { mutableStateOf<Boolean?>(null) }
    var heard by remember { mutableStateOf<List<BeepEvent>?>(null) }
    var listening by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val running = started && shown !is PairingProgress.Finished && shown !is PairingProgress.PlacementChecked

    PakkaScreen("Pair the AC", onBack = onClose, backEnabled = !running, spacing = 12.dp, actions = { if (running) PakkaTextButton("Stop pairing", onClick = onStop) }) {
        when {
            !started -> {
                if (!canSend) Text("This phone has no IR emitter, so it can pair only the virtual AC in demo mode.", 15, color = c.fault)
                if (demo) Text("Demo: the virtual AC hides a random family, and pairing has to find it.", 15, color = c.inkSoft)
                Text("AC brand", 16, FontWeight.Medium)
                Chips(BRANDS.map { it.first }, BRANDS.indexOfFirst { it.second == brand }) { brand = BRANDS[it].second }
                Text("Is the AC on now?", 16, FontWeight.Medium)
                Chips(listOf("Yes, on", "No, off"), when (acWasOn) { true -> 0; false -> 1; null -> -1 }) { acWasOn = it == 0 }
                if (!demo) {
                    Text("Press the AC remote's temperature button 3 times.", 16, FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(if (listening) "Listening…" else "Listen") {
                            if (!listening) {
                                listening = true
                                scope.launch {
                                    heard = runCatching { onCalibrate() }.getOrDefault(emptyList())
                                    listening = false
                                }
                            }
                        }
                        heard?.let { h ->
                            val t = BeepCalibration.setTemplate(h)
                            Text(
                                if (t != null) "Heard ${h.size} beeps. The AC's beep is learned." else "Heard ${h.size} beeps. Pairing will learn it instead.",
                                14, color = if (t != null) c.pass else c.inkSoft,
                            )
                        }
                    }
                }
                val ready = acWasOn != null && canSend && !listening
                Button("Start pairing", enabled = ready) {
                    started = true
                    before = progress
                    onStart(brand, acWasOn == true, heard?.let { BeepCalibration.setTemplate(it) })
                }
                if (acWasOn == null) Text("Answer whether the AC is on, so it can be put back after.", 13, color = c.inkSoft)
            }
            else -> Progress(shown, onCheckAgain = { before = progress; onCheckAgain(acWasOn == true) }, onDone = onClose)
        }
    }
}

@Composable
private fun Progress(p: PairingProgress, onCheckAgain: () -> Unit, onDone: () -> Unit) {
    val c = SetupColors
    when (p) {
        PairingProgress.Idle -> Text("Starting…", 18)
        is PairingProgress.Trying -> {
            Text("Finding the AC's code", 20, FontWeight.SemiBold)
            Text("Try ${p.probe}", 16)
            p.bestId?.let { Text("Best match: ${familyName(it)} ($it)", 16) }
            Bar(p.bestP.toFloat())
        }
        is PairingProgress.Confirming -> {
            Text("Checking ${familyName(p.id)} alone", 20, FontWeight.SemiBold)
            Text("Try ${p.attempt}: one degree down, then back.", 16)
        }
        PairingProgress.Restoring -> Text("Putting the AC back as it was", 18)
        is PairingProgress.PlacementCheck -> {
            Text("Checking where the dock stands", 20, FontWeight.SemiBold)
            Text("${p.beeps} of ${p.sent} beeps so far (5 sends, 3 s apart)", 16)
            Bar(p.sent / 5f)
        }
        is PairingProgress.Finished -> Result(p.outcome, onCheckAgain, onDone)
        is PairingProgress.PlacementChecked -> {
            p.outcome.placement?.let { Placement(it, onCheckAgain) } ?: Text("Check stopped.", 18, color = c.inkSoft)
            Button("Done", onClick = onDone)
        }
    }
}

@Composable
private fun Result(o: PairingOutcome, onCheckAgain: () -> Unit, onDone: () -> Unit) {
    val c = SetupColors
    when (val r = o.result) {
        is PairingResult.Paired -> {
            val how = if (o.confirm == OutcomeLevel.VERIFIED) "The AC display changed." else "The AC beeped for it."
            Text("Found it: ${familyName(r.id)}. $how", 22, FontWeight.SemiBold, color = c.pass)
            Text("${r.id}, ${"%.1f".format(r.p * 100)}% after ${o.probes} tries", 14, color = c.inkSoft)
            o.placement?.let { Placement(it, onCheckAgain) }
        }
        PairingResult.Unsupported -> Text("This AC isn't supported yet. TV and fan still work.", 20, FontWeight.SemiBold)
        is PairingResult.Aborted -> Text("Pairing stopped. The AC may not be as it was: check it with its remote.", 18, color = c.fault)
    }
    Button("Done", onClick = onDone)
}

@Composable
private fun Placement(p: PlacementResult, onCheckAgain: () -> Unit) {
    val c = SetupColors
    when (p.verdict) {
        Placement.GOOD -> Text("${p.beeps} of ${p.sends} beeps. The dock is in a good place.", 18, color = c.pass)
        Placement.TILT -> {
            Text("${p.beeps} of ${p.sends} beeps. Tilt the stand up, towards the AC, then check again.", 18)
            Text("Until then each AC command goes out twice.", 14, color = c.inkSoft)
            Button("Check again", onClick = onCheckAgain)
        }
        Placement.MOVE -> {
            Text("${p.beeps} of ${p.sends} beeps. Move the dock where it can see the AC, then check again.", 18, color = c.fault)
            Button("Check again", onClick = onCheckAgain)
        }
    }
}

@Composable
private fun Bar(fraction: Float) = PakkaProgress(fraction)

@Composable
private fun Chips(labels: List<String>, selected: Int, onPick: (Int) -> Unit) = PakkaChipRow(labels, selected, onPick = onPick)

@Composable
private fun Text(text: String, size: Int, weight: FontWeight = FontWeight.Normal, color: Color = SetupColors.ink) = PakkaText(text, size, weight, color)

@Composable
private fun Button(label: String, enabled: Boolean = true, onClick: () -> Unit) = PakkaButton(label, enabled, onClick = onClick)

@Preview(widthDp = 720, heightDp = 340)
@Composable
private fun PairingFormPreview() {
    PakkaTheme {
        PairingScreen(PairingProgress.Idle, demo = true, canSend = true, onCalibrate = { emptyList() }, onStart = { _, _, _ -> },
            onCheckAgain = {}, onStop = {}, onClose = {})
    }
}

@Preview(widthDp = 720, heightDp = 340)
@Composable
private fun PairingResultPreview() {
    PakkaTheme {
        Column(Modifier.background(SetupColors.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Result(
                PairingOutcome(PairingResult.Paired("VOLTAS", 0.996), 3, PlacementResult(4), emptyMap(), emptyList(), emptyList(), OutcomeLevel.ACKNOWLEDGED),
                onCheckAgain = {}, onDone = {},
            )
        }
    }
}
