package app.linesikeep.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import kotlin.math.abs

/** One Camera2 output supplies both the displayed square and the decoder. Never persist frames. */
internal class NextcloudCamera(
    private val context: Context,
    private val rotation: Int,
    private val onFrame: (Bitmap, Int, Boolean) -> Unit,
    private val onResult: (NextcloudLogin) -> Unit,
    private val onError: (Int) -> Unit,
) : AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Handler(HandlerThread("Nextcloud QR").apply { start() }.looper)
    @Volatile private var closed = false
    private var device: CameraDevice? = null
    private var reader: ImageReader? = null
    private var capture: CameraCaptureSession? = null
    private var nextFrame = 0L

    private fun cameraTask(action: () -> Unit) {
        worker.post {
            if (closed) return@post
            try { action() } catch (_: Exception) { unavailable() }
        }
    }

    private fun unavailable() = finish { onError(R.string.nextcloud_scanner_unavailable) }

    private fun finish(result: () -> Unit) {
        main.post {
            if (!closed) {
                close()
                result()
            }
        }
    }

    fun start() = cameraTask {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            finish { onError(R.string.nextcloud_scanner_denied) }
            return@cameraTask
        }
        val manager = checkNotNull(context.getSystemService(CameraManager::class.java))
        val cameras = manager.cameraIdList.associateWith(manager::getCameraCharacteristics)
        val (id, info) = cameras.entries.firstOrNull {
            it.value[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_BACK
        } ?: cameras.entries.first()
        val outputs = checkNotNull(info[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP])
        val size = outputs.getOutputSizes(ImageFormat.YUV_420_888).minBy { abs(maxOf(it.width, it.height) - 960) }
        val front = info[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_FRONT
        val sensor = info[CameraCharacteristics.SENSOR_ORIENTATION] ?: 0
        val degrees = (sensor + rotation * (if (front) 90 else -90) + 360) % 360
        val stream = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
        reader = stream
        stream.setOnImageAvailableListener({ process(it, degrees, front) }, worker)
        // These callbacks can arrive after dismissal. The main looper outlives the camera thread.
        manager.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                if (closed) { camera.close(); return }
                device = camera
                cameraTask { configure(camera, stream, info) }
            }
            override fun onDisconnected(camera: CameraDevice) { camera.close(); unavailable() }
            override fun onError(camera: CameraDevice, error: Int) = onDisconnected(camera)
        }, main)
    }

    @Suppress("DEPRECATION") // The list-based overload works on API 26 and 27.
    private fun configure(camera: CameraDevice, stream: ImageReader, info: CameraCharacteristics) {
        val surface = stream.surface
        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
            val focus = CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            if (info[CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES]?.contains(focus) == true) {
                set(CaptureRequest.CONTROL_AF_MODE, focus)
            }
        }.build()
        camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(session: CameraCaptureSession) {
                if (closed) { session.close(); return }
                capture = session
                cameraTask { session.setRepeatingRequest(request, null, worker) }
            }
            override fun onConfigureFailed(session: CameraCaptureSession) { session.close(); unavailable() }
        }, main)
    }

    private fun process(stream: ImageReader, degrees: Int, front: Boolean) {
        if (closed) return
        try {
            val frame = stream.acquireLatestImage()?.use { image ->
                val now = SystemClock.elapsedRealtime()
                if (now < nextFrame) return
                nextFrame = now + 120
                val y = image.planes.first()
                nextcloudFrame(y.buffer, image.width, image.height, y.rowStride)
            } ?: return
            val code = readNextcloudQr(frame)
            if (code != null) {
                val login = parseNextcloudLogin(code)
                finish { if (login != null) onResult(login) else onError(R.string.nextcloud_scanner_invalid) }
                return
            }
            val preview = Bitmap.createBitmap(frame.renderThumbnail(), frame.thumbnailWidth, frame.thumbnailHeight, Bitmap.Config.ARGB_8888)
            main.post { if (!closed) onFrame(preview, degrees, front) }
        } catch (_: Exception) { unavailable() }
    }

    override fun close() {
        if (closed) return
        closed = true
        worker.post {
            capture?.close()
            device?.close()
            reader?.close()
            worker.looper.quitSafely()
        }
    }
}
