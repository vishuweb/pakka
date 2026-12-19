package app.pakka.ui.setup

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import app.pakka.core.power.DrillCheck
import app.pakka.setup.SetupCopy
import app.pakka.ui.theme.PakkaAction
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
 * A10 Step 3 (FR-PWR-6): the power-cut check. [passed] is the saved result (null: never run); [state] the running
 * drill's, or its last result. Recovery stays off unless it passes.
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
    PakkaScreen("Power-cut check", onBack = onClose, main = main?.let(::action), others = listOfNotNull(other?.let(::action))) {
        val t = MaterialTheme.typography
        Text(SetupCopy.DRILL_HOW, t.bodyLarge)
        Text(
            "Power-cut recovery: " + when (passed) {
                true -> "on"
                false -> "off (the check failed)"
                null -> "off (check not run)"
            },
            t.titleMedium, if (passed == true) c.pass else c.inkSoft,
        )
        state?.let { s ->
            val color = when (s) {
                DrillCheck.Result.PASSED -> c.pass
                DrillCheck.Result.FAILED -> c.fault
                else -> c.ink
            }
            Text(SetupCopy.DRILL.getValue(s), t.titleMedium, color)
        }
    }
}

@Composable
private fun Text(text: String, style: TextStyle = MaterialTheme.typography.bodyLarge, color: Color = SetupColors.ink) = PakkaText(text, style, color)

@Preview(widthDp = 380, heightDp = 700)
@Composable
private fun DrillScreenPreview() {
    PakkaTheme {
        DrillScreen(passed = null, state = DrillCheck.Result.CUT_SEEN, onStart = {}, onClose = {})
    }
}
