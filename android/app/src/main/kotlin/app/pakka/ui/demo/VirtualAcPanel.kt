package app.pakka.ui.demo

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import app.pakka.core.model.AcState
import app.pakka.demo.DemoMode
import app.pakka.ui.dock.SegmentDigits
import app.pakka.ui.theme.mm

private val DemoAmber = Color(0xFFFFC93C)
private val PanelLine = Color(0xFF7A8496)
private val PanelText = Color(0xFFB8C0CC)

/**
 * Demo mode's strip at the top of every screen (D-19): the banner, the label under a result, and the virtual AC's
 * own display, so a viewer sees the AC change. A virtual AC is never shown as real.
 */
@Composable
fun DemoStrip(ac: AcState, resultLabel: String?, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Label(DemoMode.BANNER, DemoAmber, 14.sp, FontWeight.SemiBold)
            if (resultLabel != null) Label(resultLabel, DemoAmber, 12.sp)
        }
        VirtualAcPanel(ac)
    }
}

/** The virtual AC's indoor-unit display: the setpoint when on, dark when off. */
@Composable
fun VirtualAcPanel(ac: AcState, modifier: Modifier = Modifier) {
    val label = if (ac.power) "Virtual AC: on, ${ac.mode.name.lowercase()}, ${ac.tempC} degrees" else "Virtual AC: off"
    Row(
        modifier
            .border(1.dp, PanelLine, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Label("Virtual AC", PanelText, 11.sp)
        Box(Modifier.size(width = mm(14f), height = mm(8f)), contentAlignment = Alignment.Center) {
            if (ac.power) SegmentDigits(ac.tempC, 7f, Color(0xFF7FE3FF))
        }
        if (ac.power) Label("${ac.mode.name} · ${ac.fan.name}", PanelText, 11.sp)
    }
}

@Composable
private fun Label(text: String, color: Color, size: TextUnit, weight: FontWeight = FontWeight.Normal) =
    BasicText(text, style = TextStyle(color = color, fontSize = size, fontWeight = weight))

@Preview(widthDp = 420, heightDp = 60, backgroundColor = 0xFF000000, showBackground = true)
@Composable
private fun DemoStripPreview() {
    DemoStrip(AcState.COMFORT, DemoMode.SIMULATED)
}
