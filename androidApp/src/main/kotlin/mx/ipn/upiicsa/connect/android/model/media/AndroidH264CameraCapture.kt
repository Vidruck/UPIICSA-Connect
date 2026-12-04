package mx.ipn.upiicsa.connect.android.model.media

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Unidad de acceso H.264 (Annex B) con el giro horario necesario para ver la imagen derecha.
 */
class H264Frame(val data: ByteArray, val keyFrame: Boolean, val rotationDegrees: Int, val width: Int, val height: Int)

/**
 * Captura de cámara codificada por hardware (capa Model): Camera2 dibuja directamente en la superficie de entrada de
 * un codificador `MediaCodec` AVC (sin copiar cuadros en la CPU). Los parámetros SPS/PPS se anteponen a cada cuadro
 * clave para que el ordenador pueda empezar a decodificar en cualquier momento. Requiere `CAMERA`.
 */
class AndroidH264CameraCapture(
    private val context: Context,
    private val target: Size = Size(1280, 720),
    private val frameRate: Int = 30,
    private val bitRate: Int = 2_500_000
) {

    /**
     * Cuadros codificados; cámara, codificador e hilo se liberan al cancelar la recolección.
     */
    @SuppressLint("MissingPermission")
    fun frames(useBackCamera: Boolean): Flow<H264Frame> = callbackFlow {
        val manager = context.getSystemService(CameraManager::class.java) ?: throw IllegalStateException("Cámara no disponible")
        val wantedFacing = if (useBackCamera) CameraCharacteristics.LENS_FACING_BACK else CameraCharacteristics.LENS_FACING_FRONT
        val cameraId = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == wantedFacing
        } ?: manager.cameraIdList.firstOrNull() ?: throw IllegalStateException("El dispositivo no tiene cámara")
        val characteristics = manager.getCameraCharacteristics(cameraId)
        // [DECISIÓN TÉCNICA]: Con el teléfono en vertical el giro necesario es la orientación del sensor (frontal y trasera); el ordenador lo aplica con ffmpeg.
        val rotation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val size = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(MediaCodec::class.java).orEmpty()
            .minByOrNull { kotlin.math.abs(it.width * it.height - target.width * target.height) } ?: target
        val lock = Any()
        val closed = AtomicBoolean(false)
        var codec: MediaCodec? = null
        var inputSurface: Surface? = null
        var thread: HandlerThread? = null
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
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { inputSurface?.release() }
            runCatching { thread?.quitSafely() }
        }
        try {
            val activeCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec = activeCodec
            activeCodec.configure(
                MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.width, size.height).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                    setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                },
                null, null, MediaCodec.CONFIGURE_FLAG_ENCODE
            )
            val surface = activeCodec.createInputSurface()
            inputSurface = surface
            val activeThread = HandlerThread("upiicsa-h264").apply { start() }
            thread = activeThread
            val handler = Handler(activeThread.looper)
            var parameterSets: ByteArray? = null
            activeCodec.setCallback(object : MediaCodec.Callback() {
                override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = Unit

                override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                    if (closed.get()) {
                        return
                    }
                    runCatching {
                        val buffer = codec.getOutputBuffer(index)
                        if (buffer != null && info.size > 0) {
                            val bytes = ByteArray(info.size)
                            buffer.limit(info.offset + info.size)
                            buffer.position(info.offset)
                            buffer.get(bytes)
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                                parameterSets = bytes
                            } else {
                                val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
                                val data = parameterSets?.takeIf { key }?.plus(bytes) ?: bytes
                                trySend(H264Frame(data, key, rotation, size.width, size.height))
                            }
                        }
                        codec.releaseOutputBuffer(index, false)
                    }
                }

                override fun onError(codec: MediaCodec, error: MediaCodec.CodecException) {
                    close(error)
                }

                override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) = Unit
            }, handler)
            activeCodec.start()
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
                    camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(captureSession: CameraCaptureSession) {
                            synchronized(lock) {
                                if (closed.get()) {
                                    runCatching { captureSession.close() }
                                    return
                                }
                                session = captureSession
                            }
                            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply { addTarget(surface) }
                            runCatching { captureSession.setRepeatingRequest(request.build(), null, handler) }.onFailure { close(it) }
                        }

                        override fun onConfigureFailed(captureSession: CameraCaptureSession) {
                            close(IllegalStateException("No se pudo configurar la cámara para H.264"))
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
    }.buffer(capacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
}
