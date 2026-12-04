package mx.ipn.upiicsa.connect.android.model.media

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Size
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Cuadro de cámara comprimido en JPEG.
 */
class CameraJpeg(val width: Int, val height: Int, val jpeg: ByteArray)

/**
 * Captura de cámara con Camera2 (capa Model): `ImageReader` en YUV 4:2:0 a ~640×480, limitado a `maxFps` y comprimido a
 * JPEG en un hilo propio. Requiere `CAMERA`, verificado antes por el ViewModel.
 */
class AndroidCameraCapture(
    private val context: Context,
    private val target: Size = Size(640, 480),
    private val maxFps: Int = 15,
    private val jpegQuality: Int = 70
) {

    /**
     * Cuadros de la cámara trasera o frontal; la cámara se cierra al cancelar la recolección.
     */
    @SuppressLint("MissingPermission")
    fun jpegFrames(useBackCamera: Boolean): Flow<CameraJpeg> = callbackFlow {
        val manager = context.getSystemService(CameraManager::class.java)
            ?: throw IllegalStateException("Cámara no disponible")
        val wantedFacing = if (useBackCamera) CameraCharacteristics.LENS_FACING_BACK else CameraCharacteristics.LENS_FACING_FRONT
        val cameraId = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == wantedFacing
        } ?: manager.cameraIdList.firstOrNull() ?: throw IllegalStateException("El dispositivo no tiene cámara")
        val size = chooseSize(manager.getCameraCharacteristics(cameraId))
        val thread = HandlerThread("upiicsa-camara").apply { start() }
        val handler = Handler(thread.looper)
        val lock = Any()
        val closed = AtomicBoolean(false)
        var reader: ImageReader? = null
        var device: CameraDevice? = null
        var session: CameraCaptureSession? = null
        fun releaseAll() {
            if (!closed.compareAndSet(false, true)) {
                return
            }
            val currentSession: CameraCaptureSession?
            val currentDevice: CameraDevice?
            synchronized(lock) {
                currentSession = session
                currentDevice = device
                session = null
                device = null
            }
            runCatching { currentSession?.close() }
            runCatching { currentDevice?.close() }
            runCatching { reader?.close() }
            runCatching { thread.quitSafely() }
        }
        try {
            val activeReader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 2)
            reader = activeReader
            val minIntervalMs = 1_000L / maxFps
            var lastFrameMs = 0L
            activeReader.setOnImageAvailableListener({ source ->
                if (closed.get()) {
                    return@setOnImageAvailableListener
                }
                val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastFrameMs >= minIntervalMs) {
                        lastFrameMs = now
                        trySend(CameraJpeg(image.width, image.height, toJpeg(image)))
                    }
                } finally {
                    image.close()
                }
            }, handler)
            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    synchronized(lock) {
                        if (closed.get()) {
                            runCatching { camera.close() }
                            return
                        }
                        device = camera
                    }
                    @Suppress("DEPRECATION")
                    camera.createCaptureSession(listOf(activeReader.surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(captureSession: CameraCaptureSession) {
                            synchronized(lock) {
                                if (closed.get()) {
                                    runCatching { captureSession.close() }
                                    return
                                }
                                session = captureSession
                            }
                            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply { addTarget(activeReader.surface) }
                            runCatching { captureSession.setRepeatingRequest(request.build(), null, handler) }
                                .onFailure { close(it) }
                        }

                        override fun onConfigureFailed(captureSession: CameraCaptureSession) {
                            close(IllegalStateException("No se pudo configurar la cámara"))
                        }
                    }, handler)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    close()
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    close(IllegalStateException("Error de cámara ($error)"))
                }
            }, handler)
        } catch (error: Throwable) {
            releaseAll()
            throw error
        }
        awaitClose { releaseAll() }
    }

    /**
     * Tamaño YUV soportado más cercano (en área) al objetivo.
     */
    private fun chooseSize(characteristics: CameraCharacteristics): Size {
        val sizes = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(ImageFormat.YUV_420_888)
            .orEmpty()
        val targetArea = target.width * target.height
        return sizes.minByOrNull { kotlin.math.abs(it.width * it.height - targetArea) } ?: target
    }

    /**
     * Convierte el cuadro YUV a NV21 y lo comprime a JPEG.
     */
    private fun toJpeg(image: Image): ByteArray {
        val nv21 = YuvConversion.toNv21(
            width = image.width,
            height = image.height,
            planes = image.planes.map { plane ->
                YuvConversion.Plane(plane.buffer, plane.rowStride, plane.pixelStride)
            }
        )
        val output = ByteArrayOutputStream(nv21.size / 4)
        YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
            .compressToJpeg(Rect(0, 0, image.width, image.height), jpegQuality, output)
        return output.toByteArray()
    }
}
