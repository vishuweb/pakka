package app.pakka.core.vision.digits

import app.pakka.core.model.DisplayRead
import kotlin.math.abs
import kotlin.math.min

/**
 * Reads a two-digit seven-segment display from one grey plane (plan 1 C9; research 04 §3): the mean grey of each
 * segment's samples, an Otsu split of those 14 values into lit and unlit, and a 7-bit table. The threshold is half-way
 * between the two classes' medians, so one segment caught half-way (a frame mid-change) sits on the threshold
 * instead of pulling its class towards it. Per frame O(D × S × k) bilinear samples, microseconds.
 *
 * [offRef] is the unlit-segment level and [setupContrast] the lit-minus-unlit level, both measured at setup
 * ([calibrate]). The result is:
 * - **Dark** if no segment is lit clearly above the unlit level (display off or dimmed far down): "can't read",
 *   never "AC off".
 * - **Invalid** if lit and unlit don't separate cleanly, the unlit segments or the digit holes are bright (the
 *   camera isn't looking at the digits: noise, glare, a moved phone), the pattern isn't two digits in the table
 *   (codes, a dead segment, mid-change), or the value is outside 16–32.
 * - **Value** otherwise, with the margin: the weakest segment's distance from the threshold, over lit − unlit
 *   (0 to about 0.5). The caller decides how many frames and what margin it needs.
 * A pattern is read only as the table says: a near miss is never rounded to the closest digit.
 */
class SegmentReader(val geom: DigitGeometry, val offRef: Float, val setupContrast: Float) {
    init {
        require(setupContrast > 0f)
    }

    /** The 14 segment means and the 4 hole means; null if the geometry doesn't fit the plane. */
    class Levels(val segments: FloatArray, val gaps: FloatArray)

    /** Levels with every sample moved by ([dx], [dy]) px: the same as a geometry shifted that far, without re-solving. */
    fun levels(p: Grey, dx: Float = 0f, dy: Float = 0f): Levels? {
        if (!geom.fits(p.w, p.h, dx, dy)) return null
        return Levels(means(p, geom.samplePoints, dx, dy), means(p, geom.gapPoints, dx, dy))
    }

    fun read(p: Grey): DisplayRead = readAt(p, 0f, 0f, 16..32)

    /** [read] with the samples moved by ([dx], [dy]), accepting values in [range] (re-location accepts any two digits). */
    fun readAt(p: Grey, dx: Float, dy: Float, range: IntRange): DisplayRead {
        val lv = levels(p, dx, dy) ?: return DisplayRead.Invalid
        val v = lv.segments
        val split = otsu(v)
        if (split.hi - offRef < DARK * setupContrast) return DisplayRead.Dark
        val spread = split.hi - split.lo
        if (spread < MIN_CONTRAST * setupContrast) return DisplayRead.Invalid
        if (split.lo - offRef > MAX_OFF_RISE * setupContrast) return DisplayRead.Invalid
        if (lv.gaps.any { it > split.lo + 0.5f * spread }) return DisplayRead.Invalid
        var margin = Float.MAX_VALUE
        for (x in v) margin = min(margin, abs(x - split.tau))
        margin /= spread
        if (margin < MIN_MARGIN) return DisplayRead.Invalid
        var value = 0
        for (d in 0 until geom.digits) {
            var bits = 0
            for (s in 0 until 7) if (v[d * 7 + s] > split.tau) bits = bits or (1 shl s)
            val digit = LUT[bits]
            if (digit < 0) return DisplayRead.Invalid
            value = value * 10 + digit
        }
        if (value !in range) return DisplayRead.Invalid
        return DisplayRead.Value(value, margin)
    }

    /** The same reader looking at [g] (after re-location). */
    fun withGeometry(g: DigitGeometry) = SegmentReader(g, offRef, setupContrast)

    private fun means(p: Grey, pts: FloatArray, dx: Float, dy: Float): FloatArray {
        val n = pts.size / 2 / geom.k
        return FloatArray(n) { g ->
            var sum = 0f
            for (i in 0 until geom.k) {
                val j = (g * geom.k + i) * 2
                sum += p.at(pts[j] + dx, pts[j + 1] + dy)
            }
            sum / geom.k
        }
    }

    private class Split(val tau: Float, val lo: Float, val hi: Float)

    companion object {
        /** Lit no more than this × setup contrast above unlit: Dark. */
        const val DARK = 0.15f

        /** Lit minus unlit below this × setup contrast: Invalid (a display dimmed to 35% still passes). */
        const val MIN_CONTRAST = 0.2f

        /** Unlit segments brighter than the setup's unlit level by this × setup contrast: Invalid. */
        const val MAX_OFF_RISE = 0.5f

        /** A segment this close to the split (over lit − unlit): Invalid. */
        const val MIN_MARGIN = 0.15f

        /** The weakest lit segment must clear the brightest unlit one by this × contrast at setup. */
        const val SETUP_SEPARATION = 0.5f

        /** Grey levels: below this, setup contrast is too low to trust. */
        const val MIN_SETUP_CONTRAST = 30f

        /** Bits a..g → digit, or −1. Includes the common font variants of 6, 7 and 9, which can't be another digit. */
        private val LUT = IntArray(128) { -1 }.also { t ->
            intArrayOf(0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F).forEachIndexed { d, b -> t[b] = d }
            t[0x7C] = 6
            t[0x27] = 7
            t[0x67] = 9
        }

        private val PATTERN = intArrayOf(0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F)

        /** The median of sorted [s] from [from] to [to] (exclusive). */
        private fun median(s: FloatArray, from: Int, to: Int): Float {
            val n = to - from
            return if (n % 2 == 1) s[from + n / 2] else (s[from + n / 2 - 1] + s[from + n / 2]) / 2f
        }

        /**
         * Otsu's split of a few values (the cut between sorted neighbours with the largest between-class variance);
         * lo and hi are the classes' medians and the threshold is half-way between them.
         */
        private fun otsu(v: FloatArray): Split {
            val s = v.sortedArray()
            val n = s.size
            val total = s.sum()
            var best = -1f
            var cut = 1
            var left = 0f
            for (i in 1 until n) {
                left += s[i - 1]
                val m0 = left / i
                val m1 = (total - left) / (n - i)
                val score = i.toFloat() * (n - i) * (m1 - m0) * (m1 - m0)
                if (score > best) { best = score; cut = i }
            }
            val lo = median(s, 0, cut)
            val hi = median(s, cut, n)
            return Split((lo + hi) / 2f, lo, hi)
        }

        /**
         * Setup: the display shows [shown] (the child confirms it). Measures the unlit level and the contrast from
         * the segments that should be lit and unlit. Null if the image doesn't fit that value clearly: the weakest
         * lit segment doesn't clear the brightest unlit one by half the contrast, a hole is lit, or the contrast is
         * under [MIN_SETUP_CONTRAST] grey levels. Needs at least one unlit segment (not "88").
         */
        fun calibrate(geom: DigitGeometry, p: Grey, shown: Int): SegmentReader? {
            if (!geom.fits(p.w, p.h)) return null
            val digits = shown.toString().padStart(geom.digits, '0')
            if (digits.length != geom.digits) return null
            val probe = SegmentReader(geom, 0f, 1f)
            val lv = probe.levels(p) ?: return null
            val on = ArrayList<Float>()
            val off = ArrayList<Float>()
            digits.forEachIndexed { d, c ->
                val bits = PATTERN[c - '0']
                for (s in 0 until 7) (if ((bits shr s) and 1 == 1) on else off) += lv.segments[d * 7 + s]
            }
            if (off.isEmpty() || on.isEmpty()) return null
            val offRef = off.average().toFloat()
            val contrast = on.average().toFloat() - offRef
            if (contrast < MIN_SETUP_CONTRAST) return null
            if (on.min() - off.max() < SETUP_SEPARATION * contrast) return null
            if (lv.gaps.any { it > offRef + 0.25f * contrast }) return null
            return SegmentReader(geom, offRef, contrast)
        }

        /** Setup with a hand-dragged [quad]: tries it moved by up to [r] px each way and keeps the best fit. */
        fun calibrateNear(quad: List<Pt>, p: Grey, shown: Int, r: Int = 3): SegmentReader? {
            var best: SegmentReader? = null
            var bestScore = -1f
            for (dy in -r..r) for (dx in -r..r) {
                val g = DigitGeometry(quad.map { Pt(it.x + dx, it.y + dy) })
                val c = calibrate(g, p, shown) ?: continue
                val lv = c.levels(p) ?: continue
                val score = separation(lv.segments, shown, g.digits) / c.setupContrast + c.setupContrast / 255f
                if (score > bestScore) { bestScore = score; best = c }
            }
            return best
        }

        /** Weakest lit minus brightest unlit, for the value shown. */
        private fun separation(v: FloatArray, shown: Int, digits: Int): Float {
            var minOn = Float.MAX_VALUE
            var maxOff = -Float.MAX_VALUE
            shown.toString().padStart(digits, '0').forEachIndexed { d, c ->
                val bits = PATTERN[c - '0']
                for (s in 0 until 7) {
                    val x = v[d * 7 + s]
                    if ((bits shr s) and 1 == 1) minOn = min(minOn, x) else maxOff = maxOf(maxOff, x)
                }
            }
            return minOn - maxOff
        }
    }
}
