package app.pakka.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.SystemClock
import android.util.Range
import android.util.Size
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.applyCamera2InteropAsync
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import app.pakka.core.vision.digits.Grey
import app.pakka.core.vision.digits.GreyPlane
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.abs

/** Camera settings: [setup] lets autofocus run (setup); otherwise focus is locked at [focusDiopters] if known. */
data class CameraSettings(val zoom: Float, val exposureNs: Long?, val iso: Int?, val focusDiopters: Float?, val setup: Boolean)

/**
 * A11 Step 1: CameraX `ImageAnalysis` only (no preview, no capture, nothing written to storage) on the back camera,
 * asking for about 4000 × 3000, newest frame only. With the `MANUAL_SENSOR` capability: auto exposure off, 20 ms
 * (a multiple of 10 ms for India's 100 Hz flicker, longer than an LED display's scan) at the ISO setup chose; without
 * it, auto exposure turned down. Focus locked at the distance autofocus found at setup; a fixed zoom. Frames taken
 * before the settings apply are dropped (a capture callback marks the first frame with them; 1.5 s at most). The Y
 * plane goes to the sink in place and the frame is closed at once. Sensor times are moved to `System.nanoTime`'s base.
 */
class DisplayCamera(private val context: Context, private val owner: LifecycleOwner) : FrameFeed {
    class Snapshot(val plane: GreyPlane, val rotation: Int)

    private val main = ContextCompat.getMainExecutor(context)
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "display-camera") }
    private val gravity = GravitySensor(context)

    @Volatile private var sink: ((Long, Grey, FloatArray?) -> Unit)? = null
    @Volatile private var grabber: CompletableDeferred<Snapshot>? = null
    @Volatile private var settledNs = Long.MAX_VALUE
    @Volatile private var firstNs = Long.MIN_VALUE
    @Volatile private var realtimeTs = false
    @Volatile var settings = CameraSettings(2f, EXPOSURE_NS, 200, null, setup = false)
        private set

    /** What the camera can do and did, for setup and the overlay. */
    @Volatile var manualSensor = false
        private set
    @Volatile var isoRange: Range<Int>? = null
        private set
    @Volatile var focusFound: Float? = null
        private set
    @Volatile var lastError: String? = null
        private set
    @Volatile var frameSize: Size? = null
        private set

    private var minFocus = 0f
    private var camera: Camera? = null
    private var analysis: ImageAnalysis? = null
    private var provider: ProcessCameraProvider? = null

    fun hasPermission() = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    fun gravityNow(): FloatArray? = gravity.latest()

    override fun start(sink: (Long, Grey, FloatArray?) -> Unit) {
        this.sink = sink
        main.execute { bind() }
    }

    override fun stop() {
        sink = null
        if (grabber == null) main.execute { unbind() }
    }

    /** New settings; applied at once if the camera is running. */
    fun configure(s: CameraSettings) {
        settings = s
        main.execute { camera?.let { apply(it) } }
    }

    /** Setup only: one frame copied into memory (never to storage), or null if none came within [timeoutMs]. */
    suspend fun grab(timeoutMs: Long = 5_000): Snapshot? {
        val d = CompletableDeferred<Snapshot>()
        grabber = d
        main.execute { bind() }
        return try {
            withTimeoutOrNull(timeoutMs) { d.await() }
        } finally {
            grabber = null
        }
    }

    /** The screen's rotation (Surface.ROTATION_*); null until the activity reports one. */
    @Volatile
    private var screenRotation: Int? = null

    /**
     * The phone was turned: later pictures report the new rotation. CameraX fixes it when the use case is built,
     * and the activity handles rotation itself (configChanges), so nothing else would update it.
     */
    fun setRotation(surfaceRotation: Int) {
        main.execute {
            screenRotation = surfaceRotation
            analysis?.targetRotation = surfaceRotation
        }
    }

    /** Setup closed: the camera goes off unless the reader is using it. */
    fun releaseSetup() {
        if (sink == null) main.execute { unbind() }
    }

    fun close() {
        sink = null
        main.execute {
            unbind()
            worker.shutdown()
        }
    }

    private fun bind() {
        if (analysis != null) return
        if (!hasPermission()) {
            lastError = "no camera permission"
            return
        }
        if (owner.lifecycle.currentState == Lifecycle.State.DESTROYED) return
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val p = runCatching { future.get() }.getOrElse {
                lastError = it.javaClass.simpleName
                return@addListener
            }
            if (analysis != null || (sink == null && grabber == null)) return@addListener
            provider = p
            val a = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy(Size(4000, 3000), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                        .setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
                        .build(),
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                .build()
            screenRotation?.let { a.targetRotation = it }
            a.setAnalyzer(worker, ::analyze)
            try {
                val cam = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, a)
                camera = cam
                analysis = a
                val ch = Camera2Interop.getCameraCharacteristics(cam.cameraInfo)
                manualSensor = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                    ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true
                realtimeTs = ch.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
                isoRange = ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                minFocus = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                aeMin = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)?.lower ?: 0
                gravity.start()
                lastError = null
                apply(cam)
            } catch (e: Exception) {
                lastError = e.javaClass.simpleName
                analysis = null
                camera = null
            }
        }, main)
    }

    private var aeMin = 0

    private fun apply(cam: Camera) {
        val s = settings
        settledNs = Long.MAX_VALUE
        firstNs = Long.MIN_VALUE
        cam.cameraControl.setZoomRatio(s.zoom)
        val manual = manualSensor && s.exposureNs != null && s.iso != null
        cam.cameraControl.applyCamera2InteropAsync {
            if (manual) {
                val iso = isoRange?.clamp(s.iso) ?: s.iso!!
                setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, s.exposureNs!!)
                setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso)
                setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, maxOf(s.exposureNs, FRAME_NS))
            } else {
                setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
                setCaptureRequestOption(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, aeMin)
            }
            val focus = s.focusDiopters
            if (!s.setup && focus != null && minFocus > 0f) {
                setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focus.coerceIn(0f, minFocus))
            } else {
                setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            }
            setRepeatingCaptureCallback(worker, results)
        }
    }

    private val results = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            val ts = result.get(CaptureResult.SENSOR_TIMESTAMP) ?: return
            result.get(CaptureResult.LENS_FOCUS_DISTANCE)?.let { focusFound = it }
            if (settledNs != Long.MAX_VALUE) return
            val s = settings
            val ok = if (manualSensor && s.exposureNs != null && s.iso != null) {
                val e = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                e != null && abs(e - s.exposureNs) <= s.exposureNs / 10
            } else {
                when (result.get(CaptureResult.CONTROL_AE_STATE)) {
                    null, CameraMetadata.CONTROL_AE_STATE_CONVERGED, CameraMetadata.CONTROL_AE_STATE_LOCKED,
                    CameraMetadata.CONTROL_AE_STATE_FLASH_REQUIRED -> true
                    else -> false
                }
            }
            if (ok) settledNs = ts
        }
    }

    private fun analyze(image: ImageProxy) {
        try {
            val ts = image.imageInfo.timestamp
            if (firstNs == Long.MIN_VALUE) firstNs = ts
            if (settledNs == Long.MAX_VALUE && ts - firstNs > SETTLE_MAX_NS) settledNs = ts
            if (ts < settledNs) return
            frameSize = Size(image.width, image.height)
            val y = image.planes[0]
            val grey = YPlane(y.buffer, image.width, image.height, y.rowStride, y.pixelStride)
            grabber?.let { g ->
                grabber = null
                g.complete(Snapshot(grey.copy(), image.imageInfo.rotationDegrees))
            }
            val nano = if (realtimeTs) ts - (SystemClock.elapsedRealtimeNanos() - System.nanoTime()) else ts
            sink?.invoke(nano, grey, gravity.latest())
        } catch (e: RuntimeException) {
            lastError = e.javaClass.simpleName
        } finally {
            image.close()
        }
    }

    private fun unbind() {
        analysis?.let { a ->
            a.clearAnalyzer()
            runCatching { provider?.unbind(a) }
        }
        analysis = null
        camera = null
        gravity.stop()
        settledNs = Long.MAX_VALUE
    }

    private companion object {
        const val EXPOSURE_NS = 20_000_000L
        const val FRAME_NS = 33_333_333L
        const val SETTLE_MAX_NS = 1_500_000_000L
    }
}

/** The camera's Y plane read in place: valid only until the frame is closed. */
class YPlane(
    private val buf: ByteBuffer,
    override val w: Int,
    override val h: Int,
    private val rowStride: Int,
    private val pixelStride: Int,
) : Grey {
    private fun px(x: Int, y: Int) = buf.get(y * rowStride + x * pixelStride).toInt() and 0xFF

    override fun at(x: Float, y: Float): Float {
        val x0 = x.toInt()
        val y0 = y.toInt()
        val fx = x - x0
        val fy = y - y0
        return (px(x0, y0) * (1 - fx) + px(x0 + 1, y0) * fx) * (1 - fy) + (px(x0, y0 + 1) * (1 - fx) + px(x0 + 1, y0 + 1) * fx) * fy
    }

    /** A copy in memory, for setup. */
    fun copy(): GreyPlane {
        val out = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) out[y * w + x] = buf.get(y * rowStride + x * pixelStride)
        return GreyPlane(w, h, w, out)
    }
}
