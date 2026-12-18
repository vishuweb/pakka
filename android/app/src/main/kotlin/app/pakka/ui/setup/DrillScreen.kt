package app.pakka.ui.setup

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import app.pakka.core.power.DrillCheck
import app.pakka.setup.SetupCopy
import app.pakka.ui.theme.PakkaButton
import app.pakka.ui.theme.PakkaPrimary
import app.pakka.ui.theme.PakkaScreen
import app.pakka.ui.theme.PakkaText
import app.pakka.ui.theme.PakkaTheme
import app.pakka.ui.theme.SetupColors

/**
 * A10 Step 3 (FR-PWR-6): the power-cut check. [passed] is the saved result (null: never run); [state] the running
 * drill's, or its last result. Recovery stays off unless it passes.
 */
@Composable
fun DrillScreen(passed: Boolean?, state: DrillCheck.Result?, onStart: () -> Unit, onClose: () -> Unit) {
    val c = SetupColors
    PakkaScreen("Power-cut check", onBack = onClose) {
        Text(SetupCopy.DRILL_HOW, 17)
        Text(
            "Power-cut recovery: " + when (passed) {
                true -> "on"
                false -> "off (the check failed)"
                null -> "off (check not run)"
            },
            16, FontWeight.SemiBold, if (passed == true) c.pass else c.inkSoft,
        )
        state?.let { s ->
            val color = when (s) {
                DrillCheck.Result.PASSED -> c.pass
                DrillCheck.Result.FAILED -> c.fault
                else -> c.ink
            }
            Text(SetupCopy.DRILL.getValue(s), 18, FontWeight.SemiBold, color)
        }
        if (state == null || state == DrillCheck.Result.PASSED || state == DrillCheck.Result.FAILED) {
            PakkaPrimary(if (state == null) "Start" else "Check again", onClick = onStart)
        }
    }
}

@Composable
private fun Text(text: String, size: Int, weight: FontWeight = FontWeight.Normal, color: Color = SetupColors.ink) = PakkaText(text, size, weight, color)

@Composable
private fun Button(label: String, onClick: () -> Unit) = PakkaButton(label, onClick = onClick)

@Preview(widthDp = 380, heightDp = 700)
@Composable
private fun DrillScreenPreview() {
    PakkaTheme {
        DrillScreen(passed = null, state = DrillCheck.Result.CUT_SEEN, onStart = {}, onClose = {})
    }
}
