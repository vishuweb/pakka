package app.pakka.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.pakka.core.power.DrillCheck
import app.pakka.setup.DrillSteps
import app.pakka.setup.SetupCopy
import app.pakka.ui.theme.PakkaAction
import app.pakka.ui.theme.PakkaBusy
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.PakkaTheme
import app.pakka.ui.theme.SetupColors

/** The power-cut check's buttons: start it, close the screen, or run it again. */
internal enum class DrillMain { START, DONE, CHECK_AGAIN }

/**
 * G2: the main button and the text button under it. None while the check waits for the power to go off and come
 * back. After a pass, "Done" is the main button; after a failure, "Check again".
 */
internal fun drillBar(state: DrillCheck.Result?): Pair<DrillMain?, DrillMain?> = when (state) {
    null -> DrillMain.START to null
    DrillCheck.Result.WAITING, DrillCheck.Result.CUT_SEEN -> null to null
    DrillCheck.Result.PASSED -> DrillMain.DONE to DrillMain.CHECK_AGAIN
    DrillCheck.Result.FAILED -> DrillMain.CHECK_AGAIN to DrillMain.DONE
}

/**
 * A10 Step 3 (FR-PWR-6), W1: the power-cut check as an intro, the switchboard picture and four numbered steps
 * ([DrillSteps]). [passed] is the saved result (null: never run); [state] the running drill's, or its last result.
 * After a cut the phone does nothing on its own unless this passes. No green and no tick here: a pass is reported in
 * plain words, since the tick and the green are kept for a display reading.
 */
@Composable
fun DrillScreen(passed: Boolean?, state: DrillCheck.Result?, onStart: () -> Unit, onClose: () -> Unit) {
    val c = SetupColors
    fun action(m: DrillMain) = when (m) {
        DrillMain.START -> PakkaAction("Start", onClick = onStart)
        DrillMain.DONE -> PakkaAction("Done", onClick = onClose)
        DrillMain.CHECK_AGAIN -> PakkaAction("Check again", onClick = onStart)
    }
    val (main, other) = drillBar(state)
    val v = DrillSteps.view(state)
    // P1-15: a buzz for the result the drill reports, never for Start or the waiting.
    val feel = rememberSetupHaptics()
    FeelOnChange(state, feel) { _, now -> drillFeel(now) }
    PakkaScreen("Power-cut check", onBack = onClose, main = main?.let(::action), others = listOfNotNull(other?.let(::action))) {
        val t = MaterialTheme.typography
        Text(SetupCopy.DRILL_HOW, t.bodyLarge, c.inkSoft)
        Text(SetupCopy.DRILL_MIC, t.bodyMedium, c.inkSoft)
        SwitchboardPicture(v.switchOn, v.hint, Modifier.align(Alignment.CenterHorizontally))
        v.steps.forEach { StepRow(it) }
        // One live region for the whole check, carrying the note's words itself: TalkBack reads a region whose words
        // change, not one that has just appeared, so the step from waiting to the result is read out.
        v.note?.let { note ->
            Box(Modifier.clearAndSetSemantics { contentDescription = note; liveRegion = LiveRegionMode.Polite }) {
                // P1-14: the busy bar only while the check really waits for the power to go off or come back.
                if (state == DrillCheck.Result.WAITING || state == DrillCheck.Result.CUT_SEEN) {
                    PakkaBusy(note, style = t.titleMedium, color = c.ink)
                } else {
                    androidx.compose.material3.Text(note, color = if (state == DrillCheck.Result.FAILED) c.fault else c.ink, style = t.titleMedium)
                }
            }
        }
        Text(DrillSteps.status(passed), t.bodyMedium, c.inkSoft)
    }
}

/** One step: a number badge (filled when done, ringed when now, outlined when later; never a tick), its title and detail. */
@Composable
private fun StepRow(step: DrillSteps.Step) {
    val s = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val state = when (step.mark) {
        DrillSteps.Mark.DONE -> "done"
        DrillSteps.Mark.NOW -> "now"
        DrillSteps.Mark.LATER -> "not yet"
    }
    Row(
        Modifier.semantics(mergeDescendants = true) { stateDescription = state },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        val badge = when (step.mark) {
            DrillSteps.Mark.DONE -> Modifier.background(s.primary, CircleShape)
            DrillSteps.Mark.NOW -> Modifier.border(2.dp, s.primary, CircleShape)
            DrillSteps.Mark.LATER -> Modifier.border(1.dp, s.outline, CircleShape)
        }
        val number = when (step.mark) {
            DrillSteps.Mark.DONE -> s.onPrimary
            DrillSteps.Mark.NOW -> s.primary
            DrillSteps.Mark.LATER -> s.onSurfaceVariant
        }
        Box(Modifier.size(32.dp).then(badge), contentAlignment = Alignment.Center) { Text("${step.n}", t.labelLarge, number) }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val title = if (step.mark == DrillSteps.Mark.NOW) t.titleMedium.copy(fontWeight = FontWeight.SemiBold) else t.titleMedium
            Text(step.title, title, if (step.mark == DrillSteps.Mark.LATER) s.onSurfaceVariant else s.onSurface)
            step.detail?.let { Text(it, t.bodyMedium, SetupColors.inkSoft) }
        }
    }
}

@Composable
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)

@Preview(widthDp = 380, heightDp = 800)
@Composable
private fun DrillScreenPreview() {
    PakkaTheme {
        DrillScreen(passed = null, state = DrillCheck.Result.WAITING, onStart = {}, onClose = {})
    }
}
