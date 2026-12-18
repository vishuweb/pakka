package app.pakka.ui.dock

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import app.pakka.ui.theme.mm
import app.pakka.ui.theme.DockDimens

/** Digits drawn as Canvas segments, sized in millimetres (UI-UX §3.2: no ghost segments). */
@Composable
fun SegmentDigits(value: Int, heightMm: Float, color: Color, modifier: Modifier = Modifier) {
    val h = mm(heightMm)
    val w = h * Segments.WIDTH
    val gap = h * DockDimens.DIGIT_GAP
    Row(modifier.semantics { contentDescription = value.toString() }) {
        value.toString().forEachIndexed { i, c ->
            if (i > 0) Spacer(Modifier.width(gap))
            SegmentDigit(c.digitToInt(), w, h, color)
        }
    }
}

@Composable
private fun SegmentDigit(digit: Int, w: Dp, h: Dp, color: Color) {
    val on = Segments.of(digit)
    Canvas(Modifier.size(w, h)) {
        for (s in on) drawSegment(s, color)
    }
}

/** One segment as a hexagon with bevelled ends. */
private fun DrawScope.drawSegment(s: Segment, color: Color) {
    val w = size.width
    val h = size.height
    val t = h * Segments.THICKNESS
    val half = t / 2
    val gap = t * 0.12f
    val midY = h / 2
    fun horizontal(y: Float) = Path().apply {
        moveTo(half + gap, y)
        lineTo(t + gap, y - half)
        lineTo(w - t - gap, y - half)
        lineTo(w - half - gap, y)
        lineTo(w - t - gap, y + half)
        lineTo(t + gap, y + half)
        close()
    }
    fun vertical(x: Float, y0: Float, y1: Float) = Path().apply {
        moveTo(x, y0 + gap)
        lineTo(x + half, y0 + half + gap)
        lineTo(x + half, y1 - half - gap)
        lineTo(x, y1 - gap)
        lineTo(x - half, y1 - half - gap)
        lineTo(x - half, y0 + half + gap)
        close()
    }
    val path = when (s) {
        Segment.A -> horizontal(half)
        Segment.G -> horizontal(midY)
        Segment.D -> horizontal(h - half)
        Segment.F -> vertical(half, half, midY)
        Segment.B -> vertical(w - half, half, midY)
        Segment.E -> vertical(half, midY, h - half)
        Segment.C -> vertical(w - half, midY, h - half)
    }
    drawPath(path, color)
}

/** The 4-segment listen bar: one segment empties each second (UI-UX §3.5 `listen`). */
@Composable
fun ListenBar(segments: Int, color: Color, modifier: Modifier = Modifier, scale: Float = 1f) {
    val segH = mm(10f * scale)
    val segW = mm(16f * scale)
    val gap = mm(3f * scale)
    Row(modifier.semantics { contentDescription = "listening, $segments of 4" }) {
        repeat(4) { i ->
            if (i > 0) Spacer(Modifier.width(gap))
            Canvas(Modifier.size(segW, segH)) {
                if (i < segments) {
                    drawRect(color)
                } else {
                    drawRect(color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = size.height * 0.08f))
                }
            }
        }
    }
}

/** Fan level as pips (a level, not a digit). */
@Composable
fun BigPips(level: Int, color: Color, modifier: Modifier = Modifier, scale: Float = 1f) {
    val d = mm(12f * scale)
    val gap = mm(4f * scale)
    Row(modifier.semantics { contentDescription = "fan $level of 5" }) {
        repeat(5) { i ->
            if (i > 0) Spacer(Modifier.width(gap))
            Canvas(Modifier.size(d)) {
                val r = size.minDimension / 2
                if (i < level) {
                    drawCircle(color, r)
                } else {
                    drawCircle(color, r * 0.92f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = r * 0.16f))
                }
            }
        }
    }
}

/** The failure cross that replaces the number (40 mm). */
@Composable
fun BigCross(color: Color, modifier: Modifier = Modifier, sizeMm: Float = app.pakka.ui.theme.DockDimens.CROSS_MM) {
    val s = mm(sizeMm)
    Canvas(modifier.size(s).semantics { contentDescription = "failed" }) {
        val t = size.width * 0.14f
        drawLine(color, Offset(t, t), Offset(size.width - t, size.height - t), strokeWidth = t)
        drawLine(color, Offset(size.width - t, t), Offset(t, size.height - t), strokeWidth = t)
    }
}

@Composable
internal fun VSpace(mmValue: Float) = Spacer(Modifier.height(mm(mmValue)))
