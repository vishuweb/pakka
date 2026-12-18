package app.pakka.core.vision.digits

import app.pakka.core.model.DisplayRead
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Finds the display again after the phone moved (plan 2 A11 Step 3; research 04 §2.4): tries the calibrated sample
 * points moved by every shift within ±[radius] px and keeps the shifts where the reader sees two clean digits (any
 * value 00–99, so the AC may show anything). Coarse grid at half a segment stroke, then 1 px around the best. The
 * answer is the middle of the best plateau. Refused (null) if nothing reads cleanly (a dark display, noise, moved
 * too far) or if two clean places lie apart (a second number on the panel): a wrong place would let a wrong number
 * pass as the AC's, so the caller falls back to the beep. O((2R/step)² · D · S · k) samples.
 */
object Relocator {
    data class Shift(val dx: Float, val dy: Float, val margin: Float)

    /** A hit must have at least this margin; the answer at least [ACCEPT]. */
    const val HIT = 0.2f
    const val ACCEPT = 0.3f

    /** Another clean place at least this good (× the best) and more than half a digit away: ambiguous. */
    const val RIVAL = 0.8f

    fun find(reader: SegmentReader, p: Grey, radius: Int): Shift? {
        val q = reader.geom.quad
        val heightPx = (hypot(q[3].x - q[0].x, q[3].y - q[0].y) + hypot(q[2].x - q[1].x, q[2].y - q[1].y)) / 2
        val widthPx = (hypot(q[1].x - q[0].x, q[1].y - q[0].y) + hypot(q[2].x - q[3].x, q[2].y - q[3].y)) / 2
        val stroke = heightPx / 10f
        val step = (stroke / 2f).roundToInt().coerceIn(1, 4)
        val apart = widthPx / reader.geom.digits / 2f

        val hits = ArrayList<Shift>()
        var dy = -radius
        while (dy <= radius) {
            var dx = -radius
            while (dx <= radius) {
                score(reader, p, dx.toFloat(), dy.toFloat())?.let { hits += it }
                dx += step
            }
            dy += step
        }
        val coarse = hits.maxByOrNull { it.margin } ?: return null
        if (hits.any { it.margin >= RIVAL * coarse.margin && dist(it, coarse) > apart }) return null

        val fine = ArrayList<Shift>()
        for (fy in -step..step) for (fx in -step..step) {
            score(reader, p, coarse.dx + fx, coarse.dy + fy)?.let { fine += it }
        }
        val best = fine.maxByOrNull { it.margin } ?: return null
        if (best.margin < ACCEPT) return null
        val plateau = fine.filter { it.margin >= 0.95f * best.margin }
        return Shift(plateau.map { it.dx }.average().toFloat(), plateau.map { it.dy }.average().toFloat(), best.margin)
    }

    private fun score(reader: SegmentReader, p: Grey, dx: Float, dy: Float): Shift? {
        val r = reader.readAt(p, dx, dy, 0..99) as? DisplayRead.Value ?: return null
        return if (r.margin >= HIT) Shift(dx, dy, r.margin) else null
    }

    private fun dist(a: Shift, b: Shift) = hypot(a.dx - b.dx, a.dy - b.dy)
}
