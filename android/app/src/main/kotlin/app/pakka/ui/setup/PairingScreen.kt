package app.pakka.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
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
import app.pakka.setup.SetupCopy
import app.pakka.ui.theme.PakkaAction
import app.pakka.ui.theme.PakkaButton
import app.pakka.ui.theme.PakkaChipRow
import app.pakka.ui.theme.PakkaProgress
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.PakkaTheme
import app.pakka.ui.theme.SetupColors
import kotlinx.coroutines.launch

/** Brand chips: the label shown and the hint passed to pairing (it raises families whose id starts with it). */
private val BRANDS = listOf("Not sure" to null, "LG" to "LG", "Voltas" to "VOLTAS", "Daikin" to "DAIKIN", "Samsung" to "SAMSUNG",
    "Midea" to "MIDEA", "Gree" to "GREE")

/** The pairing screen's main button: start, done, or check the placement again. */
internal enum class PairingMain { START, DONE, CHECK_AGAIN }

/** The pairing screen's bottom bar: its [main] button (none while pairing runs), "Stop pairing", and "Done" as text. */
internal data class PairingBar(val main: PairingMain?, val stop: Boolean, val doneAsText: Boolean)

/**
 * G2: "Start pairing" before it starts; only "Stop pairing" while it runs; then "Done", except after a placement
 * check that asks to tilt or move the dock, where "Check again" is the main button and "Done" a text button.
 */
internal fun pairingBar(started: Boolean, shown: PairingProgress): PairingBar {
    if (!started) return PairingBar(PairingMain.START, stop = false, doneAsText = false)
    val placement = when (shown) {
        is PairingProgress.Finished -> shown.outcome.placement
        is PairingProgress.PlacementChecked -> shown.outcome.placement
        else -> return PairingBar(main = null, stop = true, doneAsText = false)
    }
    return when (placement?.verdict) {
        Placement.TILT, Placement.MOVE -> PairingBar(PairingMain.CHECK_AGAIN, stop = false, doneAsText = true)
        else -> PairingBar(PairingMain.DONE, stop = false, doneAsText = false)
    }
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
    val ready = acWasOn != null && canSend && !listening
    val checkAgain = { before = progress; onCheckAgain(acWasOn == true) }
    val bar = pairingBar(started, shown)
    val main = when (bar.main) {
        PairingMain.START -> PakkaAction(
            "Start pairing", enabled = ready,
            hint = "Answer whether the AC is on, so it can be put back after.".takeIf { acWasOn == null },
        ) {
            started = true
            before = progress
            onStart(brand, acWasOn == true, heard?.let { BeepCalibration.setTemplate(it) })
        }
        PairingMain.DONE -> PakkaAction("Done", onClick = onClose)
        PairingMain.CHECK_AGAIN -> PakkaAction("Check again", onClick = checkAgain)
        null -> null
    }
    val others = listOfNotNull(
        PakkaAction("Stop pairing", onClick = onStop).takeIf { bar.stop },
        PakkaAction("Done", onClick = onClose).takeIf { bar.doneAsText },
    )

    PakkaScreen("Pair the AC", onBack = onClose, backEnabled = !running, spacing = 12.dp, main = main, others = others) {
        val t = MaterialTheme.typography
        when {
            !started -> {
                if (!canSend) Text("This phone has no IR emitter, so it can pair only the virtual AC in demo mode.", t.bodyMedium, c.fault)
                if (demo) Text("Demo: the virtual AC hides a random family, and pairing has to find it.", t.bodyMedium, c.inkSoft)
                Text("AC brand", t.titleMedium)
                Chips(BRANDS.map { it.first }, BRANDS.indexOfFirst { it.second == brand }) { brand = BRANDS[it].second }
                Text("Is the AC on now?", t.titleMedium)
                Chips(listOf("Yes, on", "No, off"), when (acWasOn) { true -> 0; false -> 1; null -> -1 }) { acWasOn = it == 0 }
                if (!demo) {
                    Text("Press the AC remote's temperature button 3 times.", t.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        PakkaButton(if (listening) "Listening…" else "Listen") {
                            if (!listening) {
                                listening = true
                                scope.launch {
                                    heard = runCatching { onCalibrate() }.getOrDefault(emptyList())
                                    listening = false
                                }
                            }
                        }
                        heard?.let { h ->
                            val set = BeepCalibration.setTemplate(h)
                            Text(
                                if (set != null) "Heard ${h.size} beeps. The AC's beep is learned." else "Heard ${h.size} beeps. Pairing will learn it instead.",
                                t.bodyMedium, if (set != null) c.pass else c.inkSoft,
                            )
                        }
                    }
                }
            }
            else -> Progress(shown)
        }
    }
}

/** What pairing is doing, then its result. "Done" and "Check again" are in the bottom bar ([pairingBar]). */
@Composable
private fun Progress(p: PairingProgress) {
    val c = SetupColors
    val t = MaterialTheme.typography
    when (p) {
        PairingProgress.Idle -> Text("Starting…", t.bodyLarge)
        is PairingProgress.Trying -> {
            Text("Finding the AC's code", t.titleLarge)
            Text("Try ${p.probe}", t.bodyLarge)
            p.bestId?.let { Text("Best match: ${SetupCopy.acName(it)} ($it)", t.bodyLarge) }
            Bar(p.bestP.toFloat())
        }
        is PairingProgress.Confirming -> {
            Text("Checking ${SetupCopy.acName(p.id)} alone", t.titleLarge)
            Text("Try ${p.attempt}: one degree down, then back.", t.bodyLarge)
        }
        PairingProgress.Restoring -> Text("Putting the AC back as it was", t.bodyLarge)
        is PairingProgress.PlacementCheck -> {
            Text("Checking where the dock stands", t.titleLarge)
            Text("${p.beeps} of ${p.sent} beeps so far (5 sends, 3 s apart)", t.bodyLarge)
            Bar(p.sent / 5f)
        }
        is PairingProgress.Finished -> Result(p.outcome)
        is PairingProgress.PlacementChecked ->
            p.outcome.placement?.let { Placement(it) } ?: Text("Check stopped.", t.bodyLarge, c.inkSoft)
    }
}

@Composable
private fun Result(o: PairingOutcome) {
    val c = SetupColors
    val t = MaterialTheme.typography
    when (val r = o.result) {
        is PairingResult.Paired -> {
            val how = if (o.confirm == OutcomeLevel.VERIFIED) "The AC display changed." else "The AC beeped for it."
            Text("Found it: ${SetupCopy.acName(r.id)}. $how", t.headlineSmall, c.pass)
            Text("${r.id}, ${"%.1f".format(r.p * 100)}% after ${o.probes} tries", t.bodyMedium, c.inkSoft)
            o.placement?.let { Placement(it) }
        }
        PairingResult.Unsupported -> Text("This AC isn't supported yet. TV and fan still work.", t.titleLarge)
        is PairingResult.Aborted -> Text("Pairing stopped. The AC may not be as it was: check it with its remote.", t.bodyLarge, c.fault)
    }
}

@Composable
private fun Placement(p: PlacementResult) {
    val c = SetupColors
    val t = MaterialTheme.typography
    when (p.verdict) {
        Placement.GOOD -> Text("${p.beeps} of ${p.sends} beeps. The dock is in a good place.", t.bodyLarge, c.pass)
        Placement.TILT -> {
            Text("${p.beeps} of ${p.sends} beeps. Tilt the stand up, towards the AC, then check again.", t.bodyLarge)
            Text("Until then each AC command goes out twice.", t.bodyMedium, c.inkSoft)
        }
        Placement.MOVE -> Text("${p.beeps} of ${p.sends} beeps. Move the dock where it can see the AC, then check again.", t.bodyLarge, c.fault)
    }
}

@Composable
private fun Bar(fraction: Float) = PakkaProgress(fraction)

@Composable
private fun Chips(labels: List<String>, selected: Int, onPick: (Int) -> Unit) = PakkaChipRow(labels, selected, onPick = onPick)

@Composable
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)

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
            Result(PairingOutcome(PairingResult.Paired("VOLTAS", 0.996), 3, PlacementResult(4), emptyMap(), emptyList(), emptyList(), OutcomeLevel.ACKNOWLEDGED))
        }
    }
}
