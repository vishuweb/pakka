package app.pakka.core.vision.digits

/**
 * Where to sample, in image pixels, mapped once per calibration (plan 1 C9). In canonical units each digit is a
 * 40 × 70 box, digits 12 apart; [quad] is where that canonical rectangle lies in the image (top left, top right,
 * bottom right, bottom left). Each segment a..g is sampled at [k] points along its centre line, away from the
 * corners where segments meet: [samplePoints] holds D × 7 × k (x, y) pairs, digit by digit, segment by segment.
 * [gapPoints] holds k points across each of the two holes of each digit (D × 2 × k pairs): on a display they are
 * never lit, so a lit hole means the reader isn't looking at the digits.
 */
class DigitGeometry(val quad: List<Pt>, val digits: Int = 2, val k: Int = 9) {
    val samplePoints: FloatArray
    val gapPoints: FloatArray

    init {
        require(quad.size == 4 && digits >= 1 && k >= 2)
        val h = Homography.fromQuads(canonicalQuad(digits), quad)
        samplePoints = FloatArray(digits * 7 * k * 2)
        gapPoints = FloatArray(digits * 2 * k * 2)
        var n = 0
        var g = 0
        for (d in 0 until digits) {
            val x0 = d * (DIGIT_W + GAP)
            for (s in 0 until 7) {
                val (ax, ay, bx, by) = SEGMENTS[s]
                for (i in 0 until k) {
                    val t = i / (k - 1f)
                    val p = h.map(Pt(x0 + ax + (bx - ax) * t, ay + (by - ay) * t))
                    samplePoints[n++] = p.x
                    samplePoints[n++] = p.y
                }
            }
            for (hole in HOLES_Y) for (i in 0 until k) {
                val p = h.map(Pt(x0 + 15f + 10f * i / (k - 1f), hole))
                gapPoints[g++] = p.x
                gapPoints[g++] = p.y
            }
        }
    }

    /** Does every point, moved by ([dx], [dy]), fall inside a [w] × [h] plane with room for bilinear sampling. */
    fun fits(w: Int, h: Int, dx: Float = 0f, dy: Float = 0f): Boolean {
        fun ok(a: FloatArray): Boolean {
            for (i in a.indices step 2) {
                val x = a[i] + dx
                val y = a[i + 1] + dy
                if (!(x >= 0f && x < w - 1 && y >= 0f && y < h - 1)) return false
            }
            return true
        }
        return ok(samplePoints) && ok(gapPoints)
    }

    /** The same display moved by ([dx], [dy]) pixels (re-location): every sample point moves by exactly that much. */
    fun shifted(dx: Float, dy: Float) = DigitGeometry(quad.map { Pt(it.x + dx, it.y + dy) }, digits, k)

    companion object {
        const val DIGIT_W = 40f
        const val HEIGHT = 70f
        const val GAP = 12f

        fun width(digits: Int) = digits * DIGIT_W + (digits - 1) * GAP

        fun canonicalQuad(digits: Int) = listOf(Pt(0f, 0f), Pt(width(digits), 0f), Pt(width(digits), HEIGHT), Pt(0f, HEIGHT))

        /** Centre lines of a..g in a digit box: from (x, y) to (x, y). */
        private val SEGMENTS = listOf(
            floatArrayOf(10f, 5f, 30f, 5f), floatArrayOf(35f, 10f, 35f, 30f), floatArrayOf(35f, 40f, 35f, 60f),
            floatArrayOf(10f, 65f, 30f, 65f), floatArrayOf(5f, 40f, 5f, 60f), floatArrayOf(5f, 10f, 5f, 30f),
            floatArrayOf(10f, 35f, 30f, 35f),
        )

        private val HOLES_Y = floatArrayOf(20f, 50f)

        private operator fun FloatArray.component4() = this[3]
    }
}
