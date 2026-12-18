package app.pakka.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pakka.alerts.HomeLabel
import app.pakka.setup.Profile
import app.pakka.setup.SetupCopy
import app.pakka.setup.SetupFlow
import app.pakka.setup.SetupStep
import app.pakka.ui.theme.SetupColors

/**
 * A16 (Round 2): the first-run setup for the child. The short consent screen (what Pakka does and doesn't, with the
 * Hinglish lines to read out to the parent), the microphone disclosure right before the system prompt (FR-PRIV-5),
 * who Pakka is for (or the demo profile), then the placement note and the setup screens built so far: pairing (A13),
 * the display crop with its own camera disclosure (A11) and alerts (A15). The full wizard and teach-back are final-only.
 */
@Composable
fun SetupWizard(
    step: SetupStep,
    onStep: (SetupStep) -> Unit,
    micGranted: Boolean,
    micAnswers: Int,
    profile: Profile?,
    onAskMic: () -> Unit,
    onProfile: (Profile) -> Unit,
    onPair: () -> Unit,
    onCrop: () -> Unit,
    onAlerts: () -> Unit,
    onDrill: () -> Unit,
    onFinish: () -> Unit,
) {
    // The step lives in the activity, so the wizard resumes where it was after pairing, crop or alerts.
    val now by rememberUpdatedState(step)
    val granted by rememberUpdatedState(micGranted)
    val next = { onStep(SetupFlow({ granted }, now).next()) }
    val back = { onStep(SetupFlow({ granted }, now).back()) }
    var asked by remember { mutableStateOf<Int?>(null) }
    // The system prompt answered (either way): move on from the mic step.
    LaunchedEffect(micAnswers) {
        if (now == SetupStep.MIC && asked != null && micAnswers != asked) {
            asked = null
            next()
        }
    }
    Page(
        title = when (step) {
            SetupStep.ABOUT -> "What Pakka does"
            SetupStep.MIC -> "Microphone"
            SetupStep.PROFILE -> "Who is Pakka for?"
            SetupStep.NEXT_STEPS -> "Set up the AC"
        },
        onBack = if (step == SetupStep.ABOUT) null else back,
    ) {
        when (step) {
            SetupStep.ABOUT -> {
                Text("Read this with the parent. Each line has the words to say to them.", 15, color = SetupColors.inkSoft)
                SetupCopy.ABOUT.forEach { l ->
                    Column(Modifier.border(1.dp, SetupColors.outline, RoundedCornerShape(6.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(l.english, 17)
                        Text(l.hinglish, 15, color = SetupColors.inkSoft)
                    }
                }
                Primary("We read it together: continue", next)
            }
            SetupStep.MIC -> {
                Text(SetupCopy.MIC, 17)
                if (micGranted) {
                    Text("Microphone access is on.", 16, FontWeight.SemiBold, color = SetupColors.pass)
                    Primary("Continue", next)
                } else {
                    Primary("Ask for microphone access") {
                        asked = micAnswers
                        onAskMic()
                    }
                    Button("Not now", next)
                }
            }
            SetupStep.PROFILE -> {
                var label by remember { mutableStateOf(profile?.label ?: Profile.DEMO.label) }
                Text("Alerts name the parent by this word only, never by name.", 15, color = SetupColors.inkSoft)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HomeLabel.entries.forEach { l -> Chip(l.name.lowercase().replaceFirstChar { it.uppercase() }, l == label) { label = l } }
                }
                Primary("Continue") {
                    onProfile(Profile(label))
                    next()
                }
                Button("Use the demo profile (Maa)") {
                    onProfile(Profile.DEMO)
                    next()
                }
                Text("TV, set-top box and fan setup come in a later build.", 14, color = SetupColors.inkSoft)
            }
            SetupStep.NEXT_STEPS -> {
                Text(SetupCopy.PLACEMENT, 17)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button("Pair the AC", onPair)
                    Button("Display check", onCrop)
                    Button("Alerts", onAlerts)
                    Button("Power-cut check", onDrill)
                }
                Text("Each can be done now or later from the dock (long press). Without pairing, the dock asks for it.", 14, color = SetupColors.inkSoft)
                Primary("Finish: go to the dock", onFinish)
            }
        }
    }
}

/** The microphone disclosure alone, when setup is done but access was never given (FR-PRIV-5: never a bare prompt). */
@Composable
fun MicDisclosure(micAnswers: Int, onAskMic: () -> Unit, onDone: () -> Unit) {
    var asked by remember { mutableStateOf<Int?>(null) }
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(micAnswers) {
        if (asked != null && micAnswers != asked) {
            asked = null
            done()
        }
    }
    Page("Microphone", onBack = null) {
        Text(SetupCopy.MIC, 17)
        Primary("Ask for microphone access") {
            asked = micAnswers
            onAskMic()
        }
        Button("Not now", onDone)
    }
}

@Composable
private fun Page(title: String, onBack: (() -> Unit)?, body: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(SetupColors.surface).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            onBack?.let { Button("Back", it) }
            Text(title, 24, FontWeight.SemiBold)
        }
        body()
    }
}

@Composable
private fun Text(text: String, size: Int, weight: FontWeight = FontWeight.Normal, color: Color = SetupColors.ink) =
    BasicText(text, style = TextStyle(color = color, fontSize = size.sp, fontWeight = weight))

@Composable
private fun Button(label: String, onClick: () -> Unit) =
    BasicText(
        label,
        Modifier.heightIn(min = 48.dp).border(1.dp, SetupColors.ink, RoundedCornerShape(6.dp)).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        style = TextStyle(color = SetupColors.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium),
    )

/** UI-UX §4.3: the main action is mango with a 2 dp ink border. */
@Composable
private fun Primary(label: String, onClick: () -> Unit) =
    BasicText(
        label,
        Modifier.heightIn(min = 56.dp).background(SetupColors.mango, RoundedCornerShape(6.dp)).border(2.dp, SetupColors.ink, RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        style = TextStyle(color = SetupColors.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    )

@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) =
    BasicText(
        label,
        Modifier.heightIn(min = 48.dp).border(if (on) 2.dp else 1.dp, if (on) SetupColors.ink else SetupColors.outline, RoundedCornerShape(14.dp))
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        style = TextStyle(color = SetupColors.ink, fontSize = 16.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal),
    )

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun SetupWizardPreview() {
    SetupWizard(SetupStep.ABOUT, {}, false, 0, null, {}, {}, {}, {}, {}, {}, {})
}
