package app.pakka.ui.demo

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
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
import app.pakka.ui.theme.DockDimens
import app.pakka.ui.theme.DockPalette
import app.pakka.ui.theme.LocalDockPalette
import app.pakka.ui.theme.mm
import kotlin.math.max
import kotlin.math.min

private val DemoAmber = Color(0xFFFFC93C)
private val PanelLine = Color(0xFF7A8496)
private val PanelText = Color(0xFFB8C0CC)
private val AcCyan = Color(0xFF7FE3FF)

data class DemoColors(val label: Color, val line: Color, val acDigits: Color)

/** Where the demo strip sits and how it looks: its own band above the dock, in the night palette at night. */
object DemoLayout {
    /** Height of the demo band at the top of the dock. */
    const val STRIP_MM = 10f
    private const val MIN_DIGIT_MM = 20f

    /** The centre digits' height: [baseMm] out of demo mode, else what fits under the band, never below 20 mm. */
    fun digitMm(baseMm: Float, contentHeightMm: Float, demo: Boolean): Float =
        if (!demo) baseMm else max(MIN_DIGIT_MM, min(baseMm, contentHeightMm - STRIP_MM - DockDimens.GUTTER_MM))

    fun colors(night: Boolean, palette: DockPalette): DemoColors =
        if (night) DemoColors(label = palette.receipt, line = palette.idle, acDigits = palette.idle)
        else DemoColors(label = DemoAmber, line = PanelLine, acDigits = AcCyan)
}

/**
 * Demo mode's strip at the top of every screen (D-19): the banner, the label under a result, and the virtual AC's
 * own display, so a viewer sees the AC change. A virtual AC is never shown as real.
 */
@Composable
fun DemoStrip(ac: AcState, resultLabel: String?, modifier: Modifier = Modifier, night: Boolean = false, portrait: Boolean = false) {
    val c = DemoLayout.colors(night, LocalDockPalette.current)
    if (portrait) {
        // Upright the band is too narrow for one line: the banner above, the virtual AC's display below.
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Label(DemoMode.BANNER, c.label, 14.sp, FontWeight.SemiBold)
            if (resultLabel != null) Label(resultLabel, c.label, 12.sp)
            VirtualAcPanel(ac, night = night)
        }
        return
    }
    Row(
        modifier.height(mm(DemoLayout.STRIP_MM)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Label(DemoMode.BANNER, c.label, 14.sp, FontWeight.SemiBold)
            if (resultLabel != null) Label(resultLabel, c.label, 12.sp)
        }
        VirtualAcPanel(ac, night = night)
    }
}

/** The virtual AC's indoor-unit display: the setpoint when on, dark when off. */
@Composable
fun VirtualAcPanel(ac: AcState, modifier: Modifier = Modifier, night: Boolean = false) {
    val c = DemoLayout.colors(night, LocalDockPalette.current)
    val text = if (night) c.line else PanelText
    val label = if (ac.power) "Virtual AC: on, ${ac.mode.name.lowercase()}, ${ac.tempC} degrees" else "Virtual AC: off"
    Row(
        modifier
            .border(1.dp, c.line, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Label("Virtual AC", text, 11.sp)
        Box(Modifier.size(width = mm(14f), height = mm(8f)), contentAlignment = Alignment.Center) {
            if (ac.power) SegmentDigits(ac.tempC, 7f, c.acDigits)
        }
        if (ac.power) Label("${ac.mode.name} · ${ac.fan.name}", text, 11.sp)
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
