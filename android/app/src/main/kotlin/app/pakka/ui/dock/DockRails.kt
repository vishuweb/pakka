package app.pakka.ui.dock

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import app.pakka.ui.theme.PakkaMotion
import kotlin.math.cos
import kotlin.math.sin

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

internal fun DrawScope.drawOffBar(c: Color) {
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

/**
 * A state glyph. [progress] (0 to 1, even in time) draws the evidence marks in (motion plan P1-06): the tick's frame
 * fades in over its first [frameShare], then the tick's stroke draws; the sound wave draws left to right; the cross
 * draws one stroke, then the other, starting before the first ends. Each stroke eases out. At 1 every glyph is whole,
 * which is how every other glyph is always drawn.
 */
internal fun DrawScope.drawState(g: StateGlyph, c: Color, progress: Float = 1f, frameShare: Float = tickFrameShare(night = false)) {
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
            val t = drawn(progress)
            if (t > 0f) drawPath(trimmed(p, t), c, style = stroke())
        }
        StateGlyph.DISPLAY_TICK -> {
            val frame = if (frameShare <= 0f) 1f else (progress / frameShare).coerceIn(0f, 1f)
            drawRoundRect(c, Offset(0f, h * 0.15f), Size(w, h * 0.7f), CornerRadius(h * 0.06f), style = stroke(), alpha = frame)
            val p = Path().apply {
                moveTo(w * 0.25f, h * 0.5f)
                lineTo(w * 0.43f, h * 0.68f)
                lineTo(w * 0.76f, h * 0.32f)
            }
            val t = if (frameShare >= 1f) 1f else drawn((progress - frameShare) / (1f - frameShare))
            if (t > 0f) drawPath(trimmed(p, t), c, style = Stroke(width = h * 0.1f, cap = StrokeCap.Round))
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
            // Stroke 1 over the first 57% of the time, stroke 2 from 43%: 200 ms each, 150 ms apart, by day.
            val a = drawn(progress / CROSS_STROKE)
            val b = drawn((progress - (1f - CROSS_STROKE)) / CROSS_STROKE)
            val s1 = Offset(w * 0.15f, h * 0.15f)
            val s2 = Offset(w * 0.85f, h * 0.15f)
            if (a > 0f) drawLine(c, s1, lerp(s1, Offset(w * 0.85f, h * 0.85f), a), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
            if (b > 0f) drawLine(c, s2, lerp(s2, Offset(w * 0.15f, h * 0.85f), b), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
        }
        StateGlyph.RETRY -> {
            // D6: a 300° ring open at the top, with an arrowhead at its open end: "again", never a tick.
            val r = w * 0.34f
            val ctr = Offset(w / 2, h / 2)
            drawArc(c, RETRY_START, RETRY_SWEEP, false, Offset(ctr.x - r, ctr.y - r), Size(2 * r, 2 * r), style = stroke())
            val end = Math.toRadians((RETRY_START + RETRY_SWEEP).toDouble())
            val tip = Offset(ctr.x + (cos(end) * r).toFloat(), ctr.y + (sin(end) * r).toFloat())
            val along = Offset(-sin(end).toFloat(), cos(end).toFloat())   // clockwise, the way the ring runs
            val across = Offset(-along.y, along.x)
            val len = w * 0.24f
            val back = tip - along * (len * 0.35f)
            val head = Path().apply {
                moveTo(tip.x + along.x * len * 0.65f, tip.y + along.y * len * 0.65f)
                lineTo(back.x + across.x * len * 0.5f, back.y + across.y * len * 0.5f)
                lineTo(back.x - across.x * len * 0.5f, back.y - across.y * len * 0.5f)
                close()
            }
            drawPath(head, c)
        }
    }
}

/** The 'Phir se' ring: from 30° past 12 o'clock, round 300°, so the gap is at the top. */
private const val RETRY_START = -60f
private const val RETRY_SWEEP = 300f

/** Each cross stroke takes this share of the cross's time. */
private const val CROSS_STROKE = 0.57f

/** How much of a stroke is drawn at [t] (0 to 1, even in time): eased out, emphasised (P1-06's draw token). */
private fun drawn(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return if (x >= 1f) 1f else PakkaMotion.EmphDecel.transform(x)
}

/** The first [fraction] of [p]'s length; [p] itself when whole. */
private fun trimmed(p: Path, fraction: Float): Path {
    if (fraction >= 1f) return p
    val pm = PathMeasure()
    pm.setPath(p, false)
    return Path().also { pm.getSegment(0f, pm.length * fraction, it, true) }
}
