package app.pakka.ui.dock

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.pakka.ui.theme.DockDimens
import app.pakka.ui.theme.mm
import kotlin.math.cos
import kotlin.math.sin

/** Left rail: device glyphs with their modifiers, then the state glyph (UI-UX §4.1). */
@Composable
fun LeftRail(items: List<RailItem>, state: StateGlyph?, glyph: Color, fault: Color, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(mm(DockDimens.GUTTER_MM))) {
        if (items.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(mm(3f)), verticalAlignment = Alignment.Top) {
                for (item in items) RailDevice(item, glyph, compact = items.size > 1)
            }
        }
        if (state != null) StateIcon(state, if (state == StateGlyph.CROSS) fault else glyph)
    }
}

@Composable
private fun RailDevice(item: RailItem, color: Color, compact: Boolean) {
    val size = mm(if (compact) 11f else DockDimens.DEVICE_GLYPH_MM)
    Column(
        Modifier.semantics { contentDescription = describe(item) },
        verticalArrangement = Arrangement.spacedBy(mm(1.5f)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(size)) {
            drawDevice(item.device, color)
            if (item.off) drawOffBar(color)
        }
        val mods = item.moon || item.clockHour != null || item.pips != null
        if (mods) {
            Row(horizontalArrangement = Arrangement.spacedBy(mm(1.5f))) {
                val m = mm(if (compact) 7f else DockDimens.MODIFIER_MM)
                if (item.moon) Canvas(Modifier.size(m)) { drawMoon(color) }
                item.clockHour?.let { h -> Canvas(Modifier.size(m)) { drawClock(h, color) } }
                item.pips?.let { p -> Canvas(Modifier.size(m * 1.6f, m * 0.5f)) { drawPips(p, color) } }
            }
        }
    }
}

@Composable
fun StateIcon(g: StateGlyph, color: Color) {
    Canvas(Modifier.size(mm(DockDimens.STATE_GLYPH_MM)).semantics { contentDescription = g.name.lowercase() }) {
        drawState(g, color)
    }
}

private fun describe(i: RailItem): String = buildString {
    append(i.device.name.lowercase())
    if (i.off) append(", off")
    i.pips?.let { append(", fan $it") }
    if (i.moon) append(", sleep")
    i.clockHour?.let { append(", off at $it") }
}

private fun DrawScope.stroke() = Stroke(width = size.minDimension * 0.08f, cap = StrokeCap.Round)

internal fun DrawScope.drawDevice(d: DeviceGlyph, c: Color) {
    val w = size.width
    val h = size.height
    when (d) {
        DeviceGlyph.AC, DeviceGlyph.AC_OFF -> {
            // Indoor unit: a wide body with an outlet slot, three air lines below.
            drawRoundRect(c, Offset(0f, h * 0.12f), Size(w, h * 0.42f), CornerRadius(h * 0.08f), style = stroke())
            drawLine(c, Offset(w * 0.15f, h * 0.44f), Offset(w * 0.85f, h * 0.44f), strokeWidth = h * 0.06f)
            if (d == DeviceGlyph.AC) {
                for (k in 0..2) {
                    val x = w * (0.3f + 0.2f * k)
                    drawLine(c, Offset(x, h * 0.64f), Offset(x - w * 0.05f, h * 0.9f), strokeWidth = h * 0.06f, cap = StrokeCap.Round)
                }
            } else {
                drawLine(c, Offset(w * 0.1f, h * 0.95f), Offset(w * 0.9f, h * 0.02f), strokeWidth = h * 0.08f, cap = StrokeCap.Round)
            }
        }
        DeviceGlyph.TV -> {
            drawRoundRect(c, Offset(0f, h * 0.1f), Size(w, h * 0.62f), CornerRadius(h * 0.05f), style = stroke())
            drawLine(c, Offset(w * 0.5f, h * 0.72f), Offset(w * 0.5f, h * 0.86f), strokeWidth = h * 0.07f)
            drawLine(c, Offset(w * 0.28f, h * 0.88f), Offset(w * 0.72f, h * 0.88f), strokeWidth = h * 0.07f, cap = StrokeCap.Round)
        }
        DeviceGlyph.FAN -> {
            val ctr = Offset(w / 2, h / 2)
            drawCircle(c, h * 0.08f, ctr)
            for (k in 0..2) {
                val a = Math.toRadians(90.0 + 120.0 * k)
                val tip = Offset(ctr.x + (cos(a) * w * 0.44).toFloat(), ctr.y - (sin(a) * h * 0.44).toFloat())
                val side = Math.toRadians(90.0 + 120.0 * k + 35)
                val ctrl = Offset(ctr.x + (cos(side) * w * 0.42).toFloat(), ctr.y - (sin(side) * h * 0.42).toFloat())
                val p = Path().apply {
                    moveTo(ctr.x, ctr.y)
                    quadraticTo(ctrl.x, ctrl.y, tip.x, tip.y)
                    quadraticTo((ctr.x + tip.x) / 2, (ctr.y + tip.y) / 2, ctr.x, ctr.y)
                }
                drawPath(p, c)
            }
        }
        DeviceGlyph.PHONE_WRENCH -> {
            drawRoundRect(c, Offset(w * 0.12f, 0f), Size(w * 0.46f, h), CornerRadius(w * 0.08f), style = stroke())
            // Wrench: a handle with an open ring at the top right.
            drawLine(c, Offset(w * 0.5f, h * 0.82f), Offset(w * 0.86f, h * 0.38f), strokeWidth = w * 0.1f, cap = StrokeCap.Round)
            drawArc(c, -60f, 280f, false, Offset(w * 0.72f, h * 0.14f), Size(w * 0.26f, w * 0.26f), style = Stroke(width = w * 0.08f))
        }
    }
}

private fun DrawScope.drawOffBar(c: Color) {
    drawLine(c, Offset(0f, size.height * 0.95f), Offset(size.width, size.height * 0.05f), strokeWidth = size.height * 0.1f, cap = StrokeCap.Round)
}

internal fun DrawScope.drawMoon(c: Color) {
    val r = size.minDimension * 0.45f
    val ctr = Offset(size.width / 2, size.height / 2)
    val p = Path().apply {
        addOval(Rect(ctr, r))
        val cut = Path().apply { addOval(Rect(Offset(ctr.x + r * 0.55f, ctr.y - r * 0.35f), r * 0.85f)) }
        op(this, cut, androidx.compose.ui.graphics.PathOperation.Difference)
    }
    drawPath(p, c)
}

/** A clock face with the hour hand at [hour] (the off-time). */
internal fun DrawScope.drawClock(hour: Int, c: Color) {
    val r = size.minDimension * 0.44f
    val ctr = Offset(size.width / 2, size.height / 2)
    drawCircle(c, r, ctr, style = Stroke(width = r * 0.16f))
    val a = Math.toRadians(90.0 - 30.0 * (hour % 12))
    drawLine(c, ctr, Offset(ctr.x + (cos(a) * r * 0.62).toFloat(), ctr.y - (sin(a) * r * 0.62).toFloat()), strokeWidth = r * 0.18f, cap = StrokeCap.Round)
    drawLine(c, ctr, Offset(ctr.x, ctr.y - r * 0.8f), strokeWidth = r * 0.1f, cap = StrokeCap.Round)
}

private fun DrawScope.drawPips(level: Int, c: Color) {
    val r = size.height * 0.4f
    val step = size.width / 5
    for (i in 0 until 5) {
        val ctr = Offset(step * i + step / 2, size.height / 2)
        if (i < level) drawCircle(c, r, ctr) else drawCircle(c, r * 0.85f, ctr, style = Stroke(width = r * 0.3f))
    }
}

internal fun DrawScope.drawState(g: StateGlyph, c: Color) {
    val w = size.width
    val h = size.height
    when (g) {
        StateGlyph.MIC -> {
            drawRoundRect(c, Offset(w * 0.34f, h * 0.05f), Size(w * 0.32f, h * 0.52f), CornerRadius(w * 0.16f))
            drawArc(c, 0f, 180f, false, Offset(w * 0.2f, h * 0.2f), Size(w * 0.6f, h * 0.55f), style = stroke())
            drawLine(c, Offset(w / 2, h * 0.76f), Offset(w / 2, h * 0.94f), strokeWidth = h * 0.08f)
        }
        StateGlyph.BUTTON_RING -> {
            drawCircle(c, w * 0.22f, Offset(w / 2, h / 2))
            drawCircle(c, w * 0.44f, Offset(w / 2, h / 2), style = stroke())
        }
        StateGlyph.IR_ARCS -> {
            drawCircle(c, w * 0.08f, Offset(w * 0.15f, h / 2))
            for (k in 1..3) {
                val r = w * 0.25f * k
                drawArc(c, -45f, 90f, false, Offset(w * 0.15f - r, h / 2 - r), Size(2 * r, 2 * r), style = stroke())
            }
        }
        StateGlyph.SOUND_WAVE -> {
            val p = Path()
            val n = 48
            for (i in 0..n) {
                val x = w * i / n
                val y = h / 2 - (sin(i * Math.PI * 4 / n) * h * 0.3 * sin(i * Math.PI / n)).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            drawPath(p, c, style = stroke())
        }
        StateGlyph.DISPLAY_TICK -> {
            drawRoundRect(c, Offset(0f, h * 0.15f), Size(w, h * 0.7f), CornerRadius(h * 0.06f), style = stroke())
            val p = Path().apply {
                moveTo(w * 0.25f, h * 0.5f)
                lineTo(w * 0.43f, h * 0.68f)
                lineTo(w * 0.76f, h * 0.32f)
            }
            drawPath(p, c, style = Stroke(width = h * 0.1f, cap = StrokeCap.Round))
        }
        StateGlyph.OUTLINED_ARROW -> {
            val p = Path().apply {
                moveTo(w * 0.1f, h * 0.38f)
                lineTo(w * 0.55f, h * 0.38f)
                lineTo(w * 0.55f, h * 0.15f)
                lineTo(w * 0.92f, h * 0.5f)
                lineTo(w * 0.55f, h * 0.85f)
                lineTo(w * 0.55f, h * 0.62f)
                lineTo(w * 0.1f, h * 0.62f)
                close()
            }
            drawPath(p, c, style = stroke())
        }
        StateGlyph.CROSS -> {
            drawLine(c, Offset(w * 0.15f, h * 0.15f), Offset(w * 0.85f, h * 0.85f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
            drawLine(c, Offset(w * 0.85f, h * 0.15f), Offset(w * 0.15f, h * 0.85f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
        }
    }
}
