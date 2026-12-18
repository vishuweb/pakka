package app.pakka.ui.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pakka.core.power.DrillCheck
import app.pakka.setup.SetupCopy
import app.pakka.ui.theme.SetupColors

/**
 * A10 Step 3 (FR-PWR-6): the power-cut check. [passed] is the saved result (null: never run); [state] the running
 * drill's, or its last result. Recovery stays off unless it passes.
 */
@Composable
fun DrillScreen(passed: Boolean?, state: DrillCheck.Result?, onStart: () -> Unit, onClose: () -> Unit) {
    val c = SetupColors
    Column(
        Modifier.fillMaxSize().background(c.surface).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button("Back", onClose)
            Text("Power-cut check", 24, FontWeight.SemiBold)
        }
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
            BasicText(
                if (state == null) "Start" else "Check again",
                Modifier.heightIn(min = 56.dp).background(c.mango, RoundedCornerShape(6.dp)).border(2.dp, c.ink, RoundedCornerShape(6.dp))
                    .clickable(role = Role.Button, onClick = onStart).padding(horizontal = 16.dp, vertical = 14.dp),
                style = TextStyle(color = c.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
            )
        }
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

@Preview(widthDp = 380, heightDp = 700)
@Composable
private fun DrillScreenPreview() {
    DrillScreen(passed = null, state = DrillCheck.Result.CUT_SEEN, onStart = {}, onClose = {})
}
