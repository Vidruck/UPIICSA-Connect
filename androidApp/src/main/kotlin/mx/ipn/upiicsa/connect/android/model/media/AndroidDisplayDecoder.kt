package mx.ipn.upiicsa.connect.android.model.media

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface

/**
 * Decodificador H.264 por hardware (capa Model) de la pantalla del ordenador hacia una `Surface` a pantalla completa.
 * Todo el trabajo ocurre en un hilo propio; las unidades NAL se descartan hasta recibir un SPS para no mostrar basura.
 */
class AndroidDisplayDecoder {

    private val thread = HandlerThread("upiicsa-monitor").apply { start() }
    private val handler = Handler(thread.looper)
    private var surface: Surface? = null
    private var codec: MediaCodec? = null
    private var size: Pair<Int, Int>? = null
    private var waitingForParameters = true
    private var presentationUs = 0L
    private val info = MediaCodec.BufferInfo()
    private val accessUnit = AccessUnitAssembler()

    /**
     * Cuadros mostrados desde que se conectó la superficie.
     */
    @Volatile
    var renderedFrames: Long = 0L
        private set

    /**
     * Conecta la superficie donde se dibuja (al crearse el `SurfaceView`).
     */
    fun attach(target: Surface) {
        handler.post {
            releaseCodec()
            surface = target
        }
    }

    /**
     * Desconecta la superficie (al destruirse el `SurfaceView`).
     */
    fun detach() {
        handler.post {
            releaseCodec()
            surface = null
        }
    }

    /**
     * Encola una unidad NAL (con código de inicio) de un video `width`×`height`.
     */
    fun feed(nal: ByteArray, width: Int, height: Int) {
        handler.post { decode(nal, width, height) }
    }

    /**
     * Libera el decodificador y el hilo.
     */
    fun release() {
        handler.post {
            releaseCodec()
            thread.quitSafely()
        }
    }

    /**
     * Agrupa las unidades NAL en cuadros completos (x264 divide cada cuadro en varias rebanadas) y decodifica cada uno.
     */
    private fun decode(nal: ByteArray, width: Int, height: Int) {
        accessUnit.add(nal)?.let { (frame, config) -> decodeUnit(frame, config, width, height) }
    }

    /**
     * Crea el decodificador si cambió el tamaño, entrega el cuadro y dibuja los listos.
     */
    private fun decodeUnit(nal: ByteArray, codecConfig: Boolean, width: Int, height: Int) {
        val target = surface ?: return
        if (codec == null || size != width to height) {
            releaseCodec()
            codec = runCatching {
                MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                    configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height), target, null, 0)
                    start()
                }
            }.getOrNull() ?: return
            size = width to height
            waitingForParameters = true
        }
        val active = codec ?: return
        if (waitingForParameters && !codecConfig) {
            return
        }
        waitingForParameters = false
        try {
            val index = active.dequeueInputBuffer(INPUT_TIMEOUT_US)
            if (index >= 0) {
                active.getInputBuffer(index)?.apply {
                    clear()
                    put(nal)
                }
                active.queueInputBuffer(index, 0, nal.size, presentationUs, if (codecConfig) MediaCodec.BUFFER_FLAG_CODEC_CONFIG else 0)
                if (!codecConfig) {
                    presentationUs += FRAME_US
                }
            }
            while (true) {
                val output = active.dequeueOutputBuffer(info, 0)
                if (output < 0) {
                    break
                }
                active.releaseOutputBuffer(output, true)
                renderedFrames++
            }
        } catch (error: IllegalStateException) {
            releaseCodec()
        }
    }

    /**
     * Detiene y libera el decodificador actual.
     */
    private fun releaseCodec() {
        codec?.let { runCatching { it.stop() }; it.release() }
        codec = null
        size = null
    }

    private companion object {
        const val INPUT_TIMEOUT_US = 5_000L
        const val FRAME_US = 16_666L
    }
}
