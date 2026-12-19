package app.pakka.ui.dock

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import app.pakka.core.privacy.Receipt

/**
 * What one action used, for the receipt line. [label] is the accessibility text (UI-UX §5.4). [shown]: the line shows
 * for about 10 s after a result, then fades out and keeps its room (D12); the trace keeps the full record.
 */
data class ReceiptView(val micSeconds: Long, val frames: Int, val networkSends: Int, val label: String, val shown: Boolean = true) {
    companion object {
        fun of(r: Receipt) = ReceiptView(r.micSeconds, r.frames, r.networkSends, r.line())
    }
}

private fun DrawScope.thin() = Stroke(width = size.minDimension * 0.1f, cap = StrokeCap.Round)

internal fun DrawScope.micIcon(c: Color) {
    val w = size.width
    val h = size.height
    drawRoundRect(c, Offset(w * 0.35f, 0f), Size(w * 0.3f, h * 0.6f), CornerRadius(w * 0.15f))
    drawArc(c, 0f, 180f, false, Offset(w * 0.2f, h * 0.25f), Size(w * 0.6f, h * 0.5f), style = thin())
    drawLine(c, Offset(w / 2, h * 0.78f), Offset(w / 2, h), strokeWidth = h * 0.1f)
}

internal fun DrawScope.cameraIcon(c: Color) {
    val w = size.width
    val h = size.height
    drawRoundRect(c, Offset(0f, h * 0.25f), Size(w, h * 0.65f), CornerRadius(h * 0.1f), style = thin())
    drawCircle(c, h * 0.2f, Offset(w / 2, h * 0.58f), style = thin())
}

internal fun DrawScope.binIcon(c: Color) {
    val w = size.width
    val h = size.height
    drawLine(c, Offset(w * 0.1f, h * 0.18f), Offset(w * 0.9f, h * 0.18f), strokeWidth = h * 0.1f)
    drawRect(c, Offset(w * 0.22f, h * 0.28f), Size(w * 0.56f, h * 0.68f), style = thin())
}

internal fun DrawScope.sendIcon(c: Color, crossed: Boolean) {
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
