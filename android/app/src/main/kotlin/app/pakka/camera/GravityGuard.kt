package app.pakka.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.acos
import kotlin.math.sqrt

/** A11 Step 3: the phone has moved if gravity, as the phone sees it, turned more than [MOVED_DEG] since setup. */
object GravityGuard {
    const val MOVED_DEG = 1.0

    fun angleDeg(a: FloatArray, b: FloatArray): Double {
        val na = sqrt((a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).toDouble())
        val nb = sqrt((b[0] * b[0] + b[1] * b[1] + b[2] * b[2]).toDouble())
        if (na < 1e-3 || nb < 1e-3) return 0.0
        val cos = ((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]) / (na * nb)).coerceIn(-1.0, 1.0)
        return Math.toDegrees(acos(cos))
    }

    /** False when either vector is missing or zero: without a reading, nothing is known to have moved. */
    fun moved(ref: FloatArray?, now: FloatArray?): Boolean =
        ref != null && now != null && angleDeg(ref, now) > MOVED_DEG
}

/** The `TYPE_GRAVITY` sensor while the camera runs: [latest] is a running average of the last readings. */
class GravitySensor(context: Context) : SensorEventListener {
    private val sm = context.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)

    @Volatile
    private var avg: FloatArray? = null

    fun start() {
        avg = null
        sensor?.let { sm?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
    }

    fun stop() = sm?.unregisterListener(this) ?: Unit

    fun latest(): FloatArray? = avg?.copyOf()

    override fun onSensorChanged(e: SensorEvent) {
        val a = avg
        avg = if (a == null) e.values.copyOf(3) else FloatArray(3) { 0.8f * a[it] + 0.2f * e.values[it] }
    }

    override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
}
