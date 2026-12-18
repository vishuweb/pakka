package app.pakka.camera

import android.content.Context
import androidx.core.content.edit
import app.pakka.core.vision.digits.DigitGeometry
import app.pakka.core.vision.digits.Pt
import app.pakka.core.vision.digits.SegmentReader

/**
 * The display crop set at setup (A11 Step 2; research 04 §2.4), kept as numbers only, never pixels: the camera frame
 * size and rotation, the four corners in sensor pixels, the unlit level and contrast, zoom, manual exposure and focus
 * (null: automatic), the gravity vector, and the value the AC showed.
 */
data class CropCalibration(
    val frameW: Int,
    val frameH: Int,
    val rotation: Int,
    val quad: List<Pt>,
    val offRef: Float,
    val contrast: Float,
    val zoom: Float,
    val exposureNs: Long?,
    val iso: Int?,
    val focusDiopters: Float?,
    val gravity: List<Float>?,
    val shown: Int,
    val setAtMs: Long,
) {
    fun reader() = SegmentReader(DigitGeometry(quad), offRef, contrast)

    fun encode(): String = buildString {
        append("v1;w=$frameW;h=$frameH;rot=$rotation;q=")
        append(quad.joinToString(",") { "${it.x},${it.y}" })
        append(";off=$offRef;c=$contrast;zoom=$zoom")
        exposureNs?.let { append(";exp=$it") }
        iso?.let { append(";iso=$it") }
        focusDiopters?.let { append(";focus=$it") }
        gravity?.let { g -> append(";g=" + g.joinToString(",")) }
        append(";shown=$shown;at=$setAtMs")
    }.lowercase()

    companion object {
        fun decode(s: String): CropCalibration? = runCatching {
            val parts = s.split(';')
            if (parts.firstOrNull() != "v1") return null
            val m = parts.drop(1).associate { p -> p.substringBefore('=') to p.substringAfter('=', "") }
            val q = m.getValue("q").split(',').map { it.toFloat() }
            if (q.size != 8) return null
            val g = m["g"]?.split(',')?.map { it.toFloat() }
            if (g != null && g.size != 3) return null
            CropCalibration(
                frameW = m.getValue("w").toInt(), frameH = m.getValue("h").toInt(), rotation = m.getValue("rot").toInt(),
                quad = q.chunked(2).map { Pt(it[0], it[1]) }, offRef = m.getValue("off").toFloat(),
                contrast = m.getValue("c").toFloat(), zoom = m.getValue("zoom").toFloat(),
                exposureNs = m["exp"]?.toLong(), iso = m["iso"]?.toInt(), focusDiopters = m["focus"]?.toFloat(), gravity = g,
                shown = m.getValue("shown").toInt(), setAtMs = m.getValue("at").toLong(),
            )
        }.getOrNull()
    }
}

interface CropStore {
    fun load(): CropCalibration?
    fun save(c: CropCalibration)
    fun clear()
}

class PrefsCropStore(context: Context) : CropStore {
    private val prefs = context.getSharedPreferences("pakka_display", Context.MODE_PRIVATE)
    override fun load() = prefs.getString(KEY, null)?.let { CropCalibration.decode(it) }
    override fun save(c: CropCalibration) = prefs.edit { putString(KEY, c.encode()) }
    override fun clear() = prefs.edit { remove(KEY) }

    private companion object {
        const val KEY = "crop"
    }
}

/**
 * Sensor frames come in the sensor's orientation; [rotation] (0, 90, 180, 270, clockwise) turns them upright for the
 * setup screen. [w] × [h] is the upright size.
 */
class Upright(val rotation: Int, private val rawW: Int, private val rawH: Int) {
    val w = if (rotation % 180 == 0) rawW else rawH
    val h = if (rotation % 180 == 0) rawH else rawW

    fun fromRaw(p: Pt): Pt = when (rotation) {
        90 -> Pt(rawH - p.y, p.x)
        180 -> Pt(rawW - p.x, rawH - p.y)
        270 -> Pt(p.y, rawW - p.x)
        else -> p
    }

    fun toRaw(p: Pt): Pt = when (rotation) {
        90 -> Pt(p.y, rawH - p.x)
        180 -> Pt(rawW - p.x, rawH - p.y)
        270 -> Pt(rawW - p.y, p.x)
        else -> p
    }
}
