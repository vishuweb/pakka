package app.pakka.core.vision.digits

import kotlin.math.abs

/** A point in pixels (or canonical display units). */
data class Pt(val x: Float, val y: Float)

/**
 * A plane-to-plane perspective map, fixed by four point pairs (plan 1 C9). [fromQuads] solves the 8 × 8 system
 * directly with partial pivoting; no library.
 */
class Homography private constructor(private val h: DoubleArray) {
    fun map(p: Pt): Pt {
        val x = p.x.toDouble()
        val y = p.y.toDouble()
        val w = h[6] * x + h[7] * y + 1.0
        return Pt(((h[0] * x + h[1] * y + h[2]) / w).toFloat(), ((h[3] * x + h[4] * y + h[5]) / w).toFloat())
    }

    companion object {
        /** The map taking each of [src] to the matching [dst] (four points each, no three in a line). */
        fun fromQuads(src: List<Pt>, dst: List<Pt>): Homography {
            require(src.size == 4 && dst.size == 4) { "four points each" }
            val a = Array(8) { DoubleArray(9) }
            for (i in 0 until 4) {
                val x = src[i].x.toDouble()
                val y = src[i].y.toDouble()
                val u = dst[i].x.toDouble()
                val v = dst[i].y.toDouble()
                a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
                a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
            }
            return Homography(solve(a))
        }

        /** Gaussian elimination on an 8 × 9 augmented matrix. */
        private fun solve(a: Array<DoubleArray>): DoubleArray {
            val n = 8
            for (c in 0 until n) {
                var p = c
                for (r in c + 1 until n) if (abs(a[r][c]) > abs(a[p][c])) p = r
                require(abs(a[p][c]) > 1e-9) { "the points don't fix a perspective map" }
                val t = a[c]; a[c] = a[p]; a[p] = t
                for (r in 0 until n) {
                    if (r == c) continue
                    val f = a[r][c] / a[c][c]
                    if (f == 0.0) continue
                    for (k in c..n) a[r][k] -= f * a[c][k]
                }
            }
            return DoubleArray(n) { a[it][n] / a[it][it] }
        }
    }
}

/** Grey levels 0–255 the reader can sample: a [GreyPlane], or the camera's Y plane in place (no copy). */
interface Grey {
    val w: Int
    val h: Int

    /** Bilinear grey level at ([x], [y]); the caller keeps 0 ≤ x < w − 1 and 0 ≤ y < h − 1. */
    fun at(x: Float, y: Float): Float
}

/** One grey (luminance) plane, as the camera's Y plane: unsigned bytes, [rowStride] bytes per row. */
class GreyPlane(override val w: Int, override val h: Int, val rowStride: Int, val data: ByteArray) : Grey {
    init {
        require(w > 1 && h > 1 && rowStride >= w && data.size >= (h - 1) * rowStride + w) { "plane ${w}x$h stride $rowStride" }
    }

    override fun at(x: Float, y: Float): Float {
        val x0 = x.toInt()
        val y0 = y.toInt()
        val fx = x - x0
        val fy = y - y0
        val i = y0 * rowStride + x0
        val p00 = data[i].toInt() and 0xFF
        val p10 = data[i + 1].toInt() and 0xFF
        val p01 = data[i + rowStride].toInt() and 0xFF
        val p11 = data[i + rowStride + 1].toInt() and 0xFF
        return (p00 * (1 - fx) + p10 * fx) * (1 - fy) + (p01 * (1 - fx) + p11 * fx) * fy
    }
}
