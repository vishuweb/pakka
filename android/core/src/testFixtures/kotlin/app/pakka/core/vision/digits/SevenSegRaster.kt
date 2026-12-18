package app.pakka.core.vision.digits

import java.util.Random
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws a two-digit seven-segment display into a grey plane, the way the camera would see it: a dark display window
 * in a light AC body, unlit segments faintly visible ("ghost"), lit segments at [Scene.brightness] of full, seen
 * through [Scene.quad] (perspective), then blurred and with Gaussian noise. Its segment rectangles are a little
 * different from the reader's sample lines on purpose (stroke 7, inset ends), so the test isn't a copy of the reader.
 */
object SevenSegRaster {
    const val BODY = 150f
    const val WINDOW = 22f
    const val GHOST = 34f
    const val LIT = 230f

    data class Scene(
        val quad: List<Pt>,
        val w: Int = 240,
        val h: Int = 160,
        val brightness: Float = 1f,
        val blurSigma: Float = 1f,
        val noiseSigma: Float = 6f,
        val seed: Long = 1,
        val dead: Set<Pair<Int, Int>> = emptySet(),   // (digit, segment a..g = 0..6) that never light
        val shiftX: Float = 0f,
        val shiftY: Float = 0f,
        val second: Pair<Float, String>? = null,     // another display this many px to the right, showing this text
        val half: Set<Pair<Int, Int>> = emptySet(),   // segments caught half-way (a frame mid-change)
        val spots: List<Triple<Float, Float, Float>> = emptyList(),   // glare: canonical centre x, y and radius, lit
        val wash: Float = 0f,                         // grey added over the whole window (sun on the panel)
    )

    /** Segment rectangles in a 40 × 70 digit box: x0, y0, x1, y1 for a..g. */
    private val RECTS = arrayOf(
        floatArrayOf(7f, 1.5f, 33f, 8.5f), floatArrayOf(31.5f, 7f, 38.5f, 33f), floatArrayOf(31.5f, 37f, 38.5f, 63f),
        floatArrayOf(7f, 61.5f, 33f, 68.5f), floatArrayOf(1.5f, 37f, 8.5f, 63f), floatArrayOf(1.5f, 7f, 8.5f, 33f),
        floatArrayOf(7f, 31.5f, 33f, 38.5f),
    )

    private val PATTERN = mapOf(
        '0' to 0x3F, '1' to 0x06, '2' to 0x5B, '3' to 0x4F, '4' to 0x66, '5' to 0x6D, '6' to 0x7D, '7' to 0x07,
        '8' to 0x7F, '9' to 0x6F, '-' to 0x40, 'E' to 0x79, ' ' to 0,
    )

    /** A display quad centred at ([cx], [cy]), [scale] px per canonical unit, rotated [rotDeg] with a keystone. */
    fun quad(cx: Float = 120f, cy: Float = 80f, scale: Float = 0.6f, rotDeg: Float = 10f, keystone: Float = 0.85f): List<Pt> {
        val w = DigitGeometry.width(2) * scale / 2
        val h = DigitGeometry.HEIGHT * scale / 2
        val r = Math.toRadians(rotDeg.toDouble())
        return listOf(Pt(-w, -h), Pt(w, -h * keystone), Pt(w, h * keystone), Pt(-w, h)).map { p ->
            Pt((p.x * cos(r) - p.y * sin(r)).toFloat() + cx, (p.x * sin(r) + p.y * cos(r)).toFloat() + cy)
        }
    }

    fun render(text: String, s: Scene): GreyPlane {
        require(text.length == 2)
        val toCanon = Homography.fromQuads(s.quad, DigitGeometry.canonicalQuad(2))
        val bits = text.map { PATTERN.getValue(it) }
        val toCanon2 = s.second?.let { (dx, _) -> Homography.fromQuads(s.quad.map { Pt(it.x + dx, it.y) }, DigitGeometry.canonicalQuad(2)) }
        val bits2 = s.second?.second?.map { PATTERN.getValue(it) }
        val img = FloatArray(s.w * s.h)
        val sub = 3
        for (y in 0 until s.h) for (x in 0 until s.w) {
            var sum = 0f
            for (j in 0 until sub) for (i in 0 until sub) {
                val px = Pt(x - s.shiftX + (i + 0.5f) / sub, y - s.shiftY + (j + 0.5f) / sub)
                val c = toCanon.map(px)
                var v = level(c.x, c.y, bits, s)
                if (toCanon2 != null && bits2 != null && v == BODY) {
                    val c2 = toCanon2.map(px)
                    v = level(c2.x, c2.y, bits2, s)
                }
                sum += v
            }
            img[y * s.w + x] = sum / (sub * sub)
        }
        val blurred = blur(img, s.w, s.h, s.blurSigma)
        val rnd = Random(s.seed)
        val out = ByteArray(s.w * s.h) { k -> (blurred[k] + rnd.nextGaussian().toFloat() * s.noiseSigma).roundToInt().coerceIn(0, 255).toByte() }
        return GreyPlane(s.w, s.h, s.w, out)
    }

    /** Uniform random bytes: nothing like a display. */
    fun noise(w: Int, h: Int, seed: Long): GreyPlane {
        val out = ByteArray(w * h)
        Random(seed).nextBytes(out)
        return GreyPlane(w, h, w, out)
    }

    private fun level(cx: Float, cy: Float, bits: List<Int>, s: Scene): Float {
        val total = DigitGeometry.width(2)
        if (cx < -10 || cy < -10 || cx > total + 10 || cy > DigitGeometry.HEIGHT + 10) return BODY
        for ((sx, sy, r) in s.spots) if ((cx - sx) * (cx - sx) + (cy - sy) * (cy - sy) <= r * r) return LIT
        return s.wash + inWindow(cx, cy, bits, s)
    }

    private fun inWindow(cx: Float, cy: Float, bits: List<Int>, s: Scene): Float {
        val pitch = DigitGeometry.DIGIT_W + DigitGeometry.GAP
        val d = floor(cx / pitch).toInt()
        if (d !in 0..1) return WINDOW
        val lx = cx - d * pitch
        for (seg in 0..6) {
            val r = RECTS[seg]
            if (lx >= r[0] && lx <= r[2] && cy >= r[1] && cy <= r[3]) {
                if ((d to seg) in s.half) return GHOST + 0.5f * s.brightness * (LIT - GHOST)
                val on = (bits[d] shr seg) and 1 == 1 && (d to seg) !in s.dead
                return if (on) GHOST + s.brightness * (LIT - GHOST) else GHOST
            }
        }
        return WINDOW
    }

    private fun blur(src: FloatArray, w: Int, h: Int, sigma: Float): FloatArray {
        if (sigma <= 0f) return src
        val r = (3 * sigma).toInt().coerceAtLeast(1)
        val k = FloatArray(2 * r + 1) { i -> exp(-((i - r) * (i - r)) / (2 * sigma * sigma)) }
        val ks = k.sum()
        val tmp = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var a = 0f
            for (i in -r..r) a += k[i + r] * src[y * w + (x + i).coerceIn(0, w - 1)]
            tmp[y * w + x] = a / ks
        }
        val out = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var a = 0f
            for (i in -r..r) a += k[i + r] * tmp[(y + i).coerceIn(0, h - 1) * w + x]
            out[y * w + x] = a / ks
        }
        return out
    }
}
