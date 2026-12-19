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

/** One mark on the receipt line and the number after it, if any. */
data class ReceiptItem(val kind: Kind, val text: String?) {
    enum class Kind { MIC, CAMERA, BIN, CLOUD }
}

/**
 * The receipt line's marks, in order: mic and its seconds, camera and its photo count, the bin only once a photo was
 * taken (each is deleted after reading), and the cloud with the number of sends over the internet, 0 included. A
 * count, not a struck-out mark: at this size one reads as a failure.
 */
fun receiptItems(r: ReceiptView): List<ReceiptItem> = buildList {
    add(ReceiptItem(ReceiptItem.Kind.MIC, "${r.micSeconds} s"))
    add(ReceiptItem(ReceiptItem.Kind.CAMERA, "${r.frames}"))
    if (r.frames > 0) add(ReceiptItem(ReceiptItem.Kind.BIN, null))
    add(ReceiptItem(ReceiptItem.Kind.CLOUD, "${r.networkSends}"))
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

/** An outline cloud (three bumps on a flat base): sends over the internet. Not an arrow, the dock's "sent" mark. */
internal fun DrawScope.cloudIcon(c: Color) {
    val w = size.width
    val h = size.height
    val line = thin()
    drawArc(c, 90f, 180f, false, Offset(w * 0.05f, h * 0.45f), Size(w * 0.35f, h * 0.35f), style = line)
    drawArc(c, 180f, 180f, false, Offset(w * 0.225f, h * 0.15f), Size(w * 0.55f, h * 0.6f), style = line)
    drawArc(c, 270f, 180f, false, Offset(w * 0.6f, h * 0.45f), Size(w * 0.35f, h * 0.35f), style = line)
    drawLine(c, Offset(w * 0.225f, h * 0.8f), Offset(w * 0.775f, h * 0.8f), strokeWidth = h * 0.1f, cap = StrokeCap.Round)
}
