package app.pakka.ui.dock

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import app.pakka.core.privacy.Receipt
import app.pakka.ui.theme.DockDimens
import app.pakka.ui.theme.Mukta
import app.pakka.ui.theme.mm

/** What one action used, for the receipt rail. [label] is the accessibility text (UI-UX §5.4). */
data class ReceiptView(val micSeconds: Long, val frames: Int, val networkSends: Int, val label: String) {
    companion object {
        fun of(r: Receipt) = ReceiptView(r.micSeconds, r.frames, r.networkSends, r.line())
    }
}

/** Right rail: three icon-plus-value groups (mic seconds, frames deleted, alerts sent). */
@Composable
fun ReceiptRail(r: ReceiptView, color: Color, modifier: Modifier = Modifier) {
    val icon = mm(DockDimens.RECEIPT_MM)
    val text = TextStyle(fontFamily = Mukta, color = color, fontSize = mmSp(DockDimens.RECEIPT_MM))
    Column(
        modifier.clearAndSetSemantics { contentDescription = r.label },
        verticalArrangement = Arrangement.spacedBy(mm(2f)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(mm(1.5f))) {
            Canvas(Modifier.size(icon)) { micIcon(color) }
            BasicText("${r.micSeconds} s", style = text)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(mm(1.5f))) {
            Canvas(Modifier.size(icon)) { cameraIcon(color) }
            BasicText("${r.frames}", style = text)
            Canvas(Modifier.size(icon)) { binIcon(color) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(mm(1.5f))) {
            Canvas(Modifier.size(icon)) { sendIcon(color, crossed = r.networkSends == 0) }
            if (r.networkSends > 0) BasicText("${r.networkSends}", style = text)
        }
    }
}

/** Text size for a cap height of about [mmValue] millimetres. */
@Composable
private fun mmSp(mmValue: Float): TextUnit {
    val dp = mm(mmValue * 1.4f)
    return with(androidx.compose.ui.platform.LocalDensity.current) { dp.toSp() }.let { if (it.value.isNaN()) 14.sp else it }
}

private fun DrawScope.thin() = Stroke(width = size.minDimension * 0.1f, cap = StrokeCap.Round)

private fun DrawScope.micIcon(c: Color) {
    val w = size.width
    val h = size.height
    drawRoundRect(c, Offset(w * 0.35f, 0f), Size(w * 0.3f, h * 0.6f), CornerRadius(w * 0.15f))
    drawArc(c, 0f, 180f, false, Offset(w * 0.2f, h * 0.25f), Size(w * 0.6f, h * 0.5f), style = thin())
    drawLine(c, Offset(w / 2, h * 0.78f), Offset(w / 2, h), strokeWidth = h * 0.1f)
}

private fun DrawScope.cameraIcon(c: Color) {
    val w = size.width
    val h = size.height
    drawRoundRect(c, Offset(0f, h * 0.25f), Size(w, h * 0.65f), CornerRadius(h * 0.1f), style = thin())
    drawCircle(c, h * 0.2f, Offset(w / 2, h * 0.58f), style = thin())
}

private fun DrawScope.binIcon(c: Color) {
    val w = size.width
    val h = size.height
    drawLine(c, Offset(w * 0.1f, h * 0.18f), Offset(w * 0.9f, h * 0.18f), strokeWidth = h * 0.1f)
    drawRect(c, Offset(w * 0.22f, h * 0.28f), Size(w * 0.56f, h * 0.68f), style = thin())
}

private fun DrawScope.sendIcon(c: Color, crossed: Boolean) {
    val w = size.width
    val h = size.height
    drawLine(c, Offset(w * 0.1f, h * 0.9f), Offset(w * 0.9f, h * 0.1f), strokeWidth = h * 0.1f, cap = StrokeCap.Round)
    drawLine(c, Offset(w * 0.45f, h * 0.1f), Offset(w * 0.9f, h * 0.1f), strokeWidth = h * 0.1f, cap = StrokeCap.Round)
    drawLine(c, Offset(w * 0.9f, h * 0.1f), Offset(w * 0.9f, h * 0.55f), strokeWidth = h * 0.1f, cap = StrokeCap.Round)
    if (crossed) {
        // Prohibition sign over the arrow: nothing left the phone.
        drawCircle(c, size.minDimension * 0.46f, Offset(w / 2, h / 2), style = thin())
        drawLine(c, Offset(w * 0.18f, h * 0.18f), Offset(w * 0.82f, h * 0.82f), strokeWidth = h * 0.1f, cap = StrokeCap.Round)
    }
}
