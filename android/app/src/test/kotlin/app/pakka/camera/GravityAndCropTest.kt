package app.pakka.camera

import app.pakka.core.vision.digits.Pt
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GravityAndCropTest {
    private fun tilt(deg: Double): FloatArray {
        val r = Math.toRadians(deg)
        return floatArrayOf(0f, (9.81 * sin(r)).toFloat(), (9.81 * cos(r)).toFloat())
    }

    @Test
    fun gravityMovedMeansMoreThanOneDegree() {
        assertTrue(abs(GravityGuard.angleDeg(tilt(0.0), tilt(3.0)) - 3.0) < 0.01)
        assertFalse(GravityGuard.moved(tilt(10.0), tilt(10.8)))
        assertTrue(GravityGuard.moved(tilt(10.0), tilt(11.2)))
        assertFalse(GravityGuard.moved(null, tilt(5.0)), "no reference: can't tell")
        assertFalse(GravityGuard.moved(tilt(5.0), floatArrayOf(0f, 0f, 0f)), "no reading: can't tell")
    }

    private val cal = CropCalibration(
        frameW = 4000, frameH = 3000, rotation = 90,
        quad = listOf(Pt(1800.5f, 1400f), Pt(2100f, 1390.25f), Pt(2105f, 1600f), Pt(1795f, 1610f)),
        offRef = 31.5f, contrast = 160.25f, zoom = 2f, exposureNs = 20_000_000L, iso = 400, focusDiopters = 0.45f,
        gravity = listOf(0.1f, 9.7f, 1.2f), shown = 25, setAtMs = 1_797_580_000_000L,
    )

    @Test
    fun theCropIsStoredAsNumbersAndReadBackExactly() {
        val s = cal.encode()
        assertEquals(cal, CropCalibration.decode(s))
        assertFalse(Regex("[^-0-9a-z.,;=|]").containsMatchIn(s), "plain numbers only: $s")
        val auto = cal.copy(exposureNs = null, iso = null, focusDiopters = null, gravity = null)
        assertEquals(auto, CropCalibration.decode(auto.encode()))
        assertNull(CropCalibration.decode("v0;nonsense"))
        assertNull(CropCalibration.decode(s.replace("q=", "x=")))
    }

    @Test
    fun uprightAndSensorCoordinatesRoundTripForEveryRotation() {
        for (rot in listOf(0, 90, 180, 270)) {
            val u = Upright(rot, 400, 300)
            val p = Pt(10f, 20f)
            val up = u.fromRaw(p)
            val back = u.toRaw(up)
            assertTrue(abs(back.x - p.x) < 1e-4 && abs(back.y - p.y) < 1e-4, "rot $rot: $p -> $up -> $back")
            assertEquals(if (rot % 180 == 0) 400 to 300 else 300 to 400, u.w to u.h, "rot $rot")
        }
        // Turned 90° clockwise: the raw top-left corner is the upright top-right.
        assertEquals(Pt(300f, 0f), Upright(90, 400, 300).fromRaw(Pt(0f, 0f)))
    }
}
