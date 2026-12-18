package app.pakka.privacy

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import app.pakka.core.privacy.ChupDetector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A17 Step 1 (FR-PRIV-4): the accelerometer and proximity sensor into [ChupDetector]. [onChange] runs on the main
 * thread when chup starts or ends. A phone with neither sensor never enters chup.
 */
class ChupSensor(context: Context, private val onChange: (Boolean) -> Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val detector = ChupDetector()
    private val _on = MutableStateFlow(false)
    val on: StateFlow<Boolean> = _on.asStateFlow()
    private var started = false

    fun start() {
        if (started) return
        val sm = sensors ?: return
        started = true
        listOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_PROXIMITY).forEach { type ->
            sm.getDefaultSensor(type)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        }
    }

    fun stop() {
        if (!started) return
        started = false
        sensors?.unregisterListener(this)
    }

    override fun onSensorChanged(e: SensorEvent) {
        val now = SystemClock.elapsedRealtime()
        val changed = when (e.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> detector.accel(e.values[2], now)
            // Most proximity sensors report only "near" (0) or their maximum range.
            Sensor.TYPE_PROXIMITY -> detector.proximity(e.values[0] < minOf(e.sensor.maximumRange, NEAR_CM), now)
            else -> null
        } ?: return
        _on.value = changed
        onChange(changed)
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private companion object {
        const val NEAR_CM = 5f
    }
}
