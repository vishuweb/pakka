package app.pakka.camera

import app.pakka.core.model.DisplayRead
import app.pakka.core.vision.digits.DigitGeometry
import app.pakka.core.vision.digits.GreyPlane
import app.pakka.core.vision.digits.Homography
import app.pakka.core.vision.digits.Pt
import app.pakka.core.vision.digits.SegmentReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

fun CropCalibration.settings() = CameraSettings(zoom, exposureNs, iso, focusDiopters, setup = false)

/**
 * A11 Step 2, the logic behind the crop screen (UI-UX §4.3 step 7): a picture at the chosen zoom with autofocus
 * running; the box the child dragged, fitted within ±4 px; ISO halved or doubled (at most three times) while the lit
 * digits clip or are dim; then a fresh frame read with the new crop, and the straightened crop shown, which is all
 * the reader ever looks at. Pictures stay in memory and are dropped when the screen closes.
 */
class CropSetup(private val camera: DisplayCamera, private val reader: DisplayReader, private val now: () -> Long = System::currentTimeMillis) {
    sealed interface Check {
        data class Reads(val read: DisplayRead, val cal: CropCalibration, val straight: GreyPlane) : Check
        data class NoFit(val why: String) : Check
    }

    private var zoom = reader.calibration?.zoom ?: 2f
    private var iso = reader.calibration?.iso ?: 200

    suspend fun picture(zoom: Float): DisplayCamera.Snapshot? {
        this.zoom = zoom
        camera.configure(CameraSettings(zoom, EXPOSURE_NS, iso, null, setup = true))
        delay(SETTLE_MS)
        return camera.grab()
    }

    suspend fun check(snap: DisplayCamera.Snapshot, quadRaw: List<Pt>, shown: Int): Check = withContext(Dispatchers.Default) {
        var r = SegmentReader.calibrateNear(quadRaw, snap.plane, shown, r = 4)
            ?: return@withContext Check.NoFit("Pakka can't see $shown clearly inside the box. Put the box right around the two digits, or zoom in.")
        var readIso = iso   // the ISO that r's levels were measured at
        if (camera.manualSensor) {
            for (step in 0 until 3) {
                val lit = r.offRef + r.setupContrast
                val next = when {
                    lit > 245f -> iso / 2
                    lit < 110f -> iso * 2
                    else -> break
                }
                val range = camera.isoRange
                val clamped = range?.clamp(next) ?: next.coerceIn(50, 3200)
                if (clamped == iso) break
                iso = clamped
                camera.configure(CameraSettings(zoom, EXPOSURE_NS, iso, null, setup = true))
                delay(SETTLE_MS)
                val again = camera.grab() ?: break
                r = SegmentReader.calibrate(r.geom, again.plane, shown) ?: break
                readIso = iso
            }
            if (iso != readIso) {   // the last try failed: back to the ISO the levels came from
                iso = readIso
                camera.configure(CameraSettings(zoom, EXPOSURE_NS, iso, null, setup = true))
                delay(SETTLE_MS)
            }
        }
        val fresh = camera.grab() ?: return@withContext Check.NoFit("The camera gave no picture. Try again.")
        val manual = camera.manualSensor
        val cal = CropCalibration(
            frameW = fresh.plane.w, frameH = fresh.plane.h, rotation = fresh.rotation, quad = r.geom.quad,
            offRef = r.offRef, contrast = r.setupContrast, zoom = zoom,
            exposureNs = if (manual) EXPOSURE_NS else null, iso = if (manual) iso else null,
            focusDiopters = camera.focusFound, gravity = camera.gravityNow()?.toList(), shown = shown, setAtMs = now(),
        )
        Check.Reads(r.read(fresh.plane), cal, straighten(fresh.plane, r.geom.quad))
    }

    fun save(cal: CropCalibration) {
        reader.calibrated(cal)
        camera.configure(cal.settings())
    }

    /** Screen closed: back to the saved crop's settings, and the camera off unless the reader is using it. */
    fun close() {
        reader.calibration?.let { camera.configure(it.settings()) }
        camera.releaseSetup()
    }

    companion object {
        const val EXPOSURE_NS = 20_000_000L
        const val SETTLE_MS = 1_200L

        /** The digits and a little of the panel around them, straightened: 3 px per canonical unit. */
        fun straighten(p: GreyPlane, quad: List<Pt>): GreyPlane {
            val margin = 10f
            val scale = 3
            val cw = DigitGeometry.width(2) + 2 * margin
            val chh = DigitGeometry.HEIGHT + 2 * margin
            val w = (cw * scale).toInt()
            val h = (chh * scale).toInt()
            val toImage = Homography.fromQuads(DigitGeometry.canonicalQuad(2), quad)
            val out = ByteArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                val q = toImage.map(Pt(x / scale.toFloat() - margin, y / scale.toFloat() - margin))
                if (q.x >= 0 && q.y >= 0 && q.x < p.w - 1 && q.y < p.h - 1) out[y * w + x] = p.at(q.x, q.y).toInt().toByte()
            }
            return GreyPlane(w, h, w, out)
        }
    }
}
