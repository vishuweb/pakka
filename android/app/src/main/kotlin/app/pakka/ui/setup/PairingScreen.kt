package app.pakka.ui.setup

import androidx.activity.compose.BackHandler
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.pakka.core.audio.BeepEvent
import app.pakka.core.audio.dsp.BeepTemplate
import app.pakka.core.pairing.PairingResult
import app.pakka.core.verify.OutcomeLevel
import app.pakka.pairing.BeepCalibration
import app.pakka.pairing.PairingOutcome
import app.pakka.pairing.PairingProgress
import app.pakka.pairing.PlacementResult
import app.pakka.ui.dock.drawState
import app.pakka.ui.theme.PakkaAction
import app.pakka.ui.theme.PakkaActionBar
import app.pakka.ui.theme.PakkaBusy
import app.pakka.ui.theme.PakkaButton
import app.pakka.ui.theme.PakkaCard
import app.pakka.ui.theme.PakkaChipRow
import app.pakka.ui.theme.PakkaMotion
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.StepBarView
import app.pakka.ui.theme.PakkaTheme
import app.pakka.ui.theme.SetupColors
import kotlinx.coroutines.launch
import androidx.compose.material3.Text as M3Text

/** Brand chips: the label shown and the hint passed to pairing (it raises families whose id starts with it). */
private val BRANDS = listOf("Not sure" to null, "LG" to "LG", "Voltas" to "VOLTAS", "Daikin" to "DAIKIN", "Samsung" to "SAMSUNG",
    "Midea" to "MIDEA", "Gree" to "GREE")

/** The pairing form's bottom bar: "Start pairing", then only "Stop pairing" while it runs; the result has its own (P1). */
internal enum class PairingBar { START, STOP, NONE }

/** G2 and P1: what the form's bar offers for [shown]. Once pairing or a placement check ends, the result screen takes over. */
internal fun pairingBar(started: Boolean, shown: PairingProgress): PairingBar = when {
    !started -> PairingBar.START
    shown is PairingProgress.Finished || shown is PairingProgress.PlacementChecked -> PairingBar.NONE
    else -> PairingBar.STOP
}

/**
 * P1-15: true while pairing or its placement check runs. They run from the stand (D-34) with nobody holding the phone,
 * and the mic listens after each send, so nothing buzzes then; the result may, once the mic has closed.
 */
internal fun pairingListens(started: Boolean, shown: PairingProgress): Boolean = pairingBar(started, shown) == PairingBar.STOP

/**
 * Setup step 6 (A13): beep calibration, then pairing, then the placement check (UI-UX §5 setup copy), from the setup
 * wizard and from Settings. The child answers "is the AC on now?" so it can be put back (the display reading, A11,
 * will replace the question). Each probe is announced with the earcon. The result is a full screen of its own
 * ([PairingCopy]); its main button reads [doneLabel] ("Next" in the wizard, "Done" from Settings).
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
    doneLabel: String = "Next",
    stepBar: StepBarView? = null,
) {
    val c = SetupColors
    var started by remember { mutableStateOf(false) }
    // The driver keeps its last progress; until it moves on, a fresh start shows "Getting ready", not the old result.
    var before by remember { mutableStateOf<PairingProgress?>(null) }
    val shown = if (started && progress === before) PairingProgress.Idle else progress
    var brand by remember { mutableStateOf<String?>(null) }
    var acWasOn by remember { mutableStateOf<Boolean?>(null) }
    var heard by remember { mutableStateOf<List<BeepEvent>?>(null) }
    var listening by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // P1-15: one buzz for how pairing ended (after the mic has closed), none while it runs from the stand.
    val listens = pairingListens(started, shown)
    val feel = rememberSetupHaptics(onStand = { listens })
    FeelOnChange((shown as? PairingProgress.Finished)?.takeIf { started }, feel) { _, now -> now?.let { pairingFeel(it.outcome.result) } }

    val result = if (started) PairingCopy.resultOf(shown, demo) else null
    if (result != null) {
        PairingResultScreen(
            result, doneLabel,
            onNext = onClose,
            onCheckAgain = { before = progress; onCheckAgain(acWasOn == true) },
            // Back to the form, with the brand and "is the AC on" kept.
            onPairAgain = { started = false },
        )
        return
    }

    val bar = pairingBar(started, shown)
    val ready = acWasOn != null && canSend && !listening
    val main = if (bar == PairingBar.START) {
        PakkaAction(
            "Start pairing", enabled = ready,
            hint = "Answer whether the AC is on, so it can be put back after.".takeIf { acWasOn == null },
        ) {
            started = true
            before = progress
            onStart(brand, acWasOn == true, heard?.let { BeepCalibration.setTemplate(it) })
        }
    } else null
    val others = listOfNotNull(PakkaAction("Stop pairing", onClick = onStop).takeIf { bar == PairingBar.STOP })

    PakkaScreen("Pair the AC", onBack = onClose, backEnabled = !started, spacing = 12.dp, main = main, others = others, stepBar = stepBar) {
        val t = MaterialTheme.typography
        when {
            !started -> {
                if (!canSend) Text("This phone can't work as a remote, so it can pair only the virtual AC in demo mode.", t.bodyMedium, c.fault)
                if (demo) Text("Demo: the virtual AC acts like a random AC brand, and pairing has to find which one.", t.bodyMedium, c.inkSoft)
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
                            // A learned beep is still a beep, not a display reading: plain text, never the pass green.
                            Text(PairingCopy.calibration(h.size, learned = BeepCalibration.setTemplate(h) != null), t.bodyMedium, c.inkSoft)
                        }
                    }
                }
            }
            else -> PairingCopy.progress(shown, acWasOn == true)?.let { Progress(it) }
        }
    }
}

/**
 * P2: the stage, how far along it is, and what is being sent, with a busy bar that only says "still working". None of
 * it is a live region: the mic opens for the AC's beep right after a stage begins (putting the AC back opens it at
 * once), and TalkBack reading the stage aloud would land in that window. TalkBack users hear it when they focus it;
 * the result is announced when it appears, after the mic has closed.
 */
@Composable
private fun Progress(v: PairingProgressView) {
    val t = MaterialTheme.typography
    Text(v.title, t.titleLarge)
    v.count?.let { Text(it, t.titleMedium) }
    PakkaBusy(v.doing)
}

/**
 * P1: pairing's result, full screen with no top bar. The dock's own glyph in a circle (the tick and the pass green only
 * for a display reading; the sound wave in the accent for a beep), the Hinglish headline, what confirmed it, one
 * English line for the child, and P5's placement card. The body fades in once. System Back does what Next does.
 */
@Composable
private fun PairingResultScreen(
    v: PairingResultView,
    doneLabel: String,
    onNext: () -> Unit,
    onCheckAgain: () -> Unit,
    onPairAgain: () -> Unit,
) {
    BackHandler { onNext() }
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    fun action(b: ResultButton) = when (b) {
        ResultButton.NEXT -> PakkaAction(doneLabel, onClick = onNext)
        ResultButton.CHECK_AGAIN -> PakkaAction("Check again", onClick = onCheckAgain)
        ResultButton.PAIR_AGAIN -> PakkaAction("Pair again", onClick = onPairAgain)
    }
    val markColor = when (v.tone) {
        ResultTone.SUCCESS -> SetupColors.pass
        ResultTone.NORMAL -> s.primary
        ResultTone.FAULT -> s.error
    }
    val appear = remember { MutableTransitionState(false).apply { targetState = true } }
    // A new pane: TalkBack reads its title as it appears. The mic has closed by then.
    Surface(Modifier.fillMaxSize().semantics { paneTitle = v.title }, color = s.surface) {
        Column(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val fill = maxHeight
                // The plain overload, not the enclosing Column's (that one would add a vertical expand).
                androidx.compose.animation.AnimatedVisibility(appear, enter = PakkaMotion.reveal(), exit = ExitTransition.None) {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = fill)
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    ) {
                        v.mark?.let { mark ->
                            Box(
                                Modifier.size(120.dp).background(s.surfaceContainerHigh, CircleShape)
                                    .semantics { v.markLabel?.let { contentDescription = it } },
                                contentAlignment = Alignment.Center,
                            ) { Canvas(Modifier.size(64.dp)) { drawState(mark, markColor) } }
                        }
                        Text(v.title, t.headlineMedium, center = true, heading = true)
                        v.line?.let { Text(it, t.titleLarge, center = true) }
                        v.gloss?.let { Text(it, t.bodyLarge, if (v.tone == ResultTone.FAULT) s.error else s.onSurfaceVariant, center = true) }
                        v.placement?.let { p ->
                            PakkaCard {
                                Text(p.words, t.titleLarge.copy(fontWeight = FontWeight.SemiBold))
                                Text(p.english, t.bodyLarge)
                                p.note?.let { Text(it, t.bodyMedium, s.onSurfaceVariant) }
                            }
                        }
                    }
                }
            }
            PakkaActionBar(action(v.primary), listOfNotNull(v.secondary?.let(::action)))
        }
    }
}

@Composable
private fun Chips(labels: List<String>, selected: Int, onPick: (Int) -> Unit) = PakkaChipRow(labels, selected, onPick = onPick)

@Composable
private fun Text(
    text: String,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = SetupColors.ink,
    center: Boolean = false,
    heading: Boolean = false,
) = M3Text(
    text,
    Modifier.then(if (center) Modifier.fillMaxWidth() else Modifier).semantics {
        if (heading) heading()
    },
    color = color, style = style, textAlign = if (center) TextAlign.Center else TextAlign.Unspecified,
)

@Preview(widthDp = 720, heightDp = 340)
@Composable
private fun PairingFormPreview() {
    PakkaTheme {
        PairingScreen(PairingProgress.Idle, demo = true, canSend = true, onCalibrate = { emptyList() }, onStart = { _, _, _ -> },
            onCheckAgain = {}, onStop = {}, onClose = {})
    }
}

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun PairingResultPreview() {
    PakkaTheme {
        val o = PairingOutcome(PairingResult.Paired("VOLTAS", 0.996), 3, PlacementResult(5), emptyMap(), emptyList(), emptyList(), OutcomeLevel.ACKNOWLEDGED)
        PairingResultScreen(PairingCopy.result(o, demo = false), "Next", onNext = {}, onCheckAgain = {}, onPairAgain = {})
    }
}
