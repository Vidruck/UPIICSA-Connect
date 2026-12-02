package mx.ipn.upiicsa.connect.android.model.media

import android.media.projection.MediaProjection
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import mx.ipn.upiicsa.connect.android.model.AndroidSocketLinkRepository
import mx.ipn.upiicsa.connect.shared.model.TransportType
import mx.ipn.upiicsa.connect.shared.protocol.AudioStreamKind
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import mx.ipn.upiicsa.connect.shared.protocol.PcmConversions

/**
 * Proyección multimedia vigente del proceso; la publica el servicio en primer plano tras obtener el consentimiento.
 */
object MediaProjectionHolder {

    private val current = MutableStateFlow<MediaProjection?>(null)

    /**
     * Proyección activa o `null`.
     */
    val projection: StateFlow<MediaProjection?> = current.asStateFlow()

    /**
     * Publica una nueva proyección, deteniendo la anterior.
     */
    fun publish(projection: MediaProjection) {
        current.value?.stop()
        current.value = projection
    }

    /**
     * Detiene y olvida la proyección activa.
     */
    fun clear() {
        current.value?.stop()
        current.value = null
    }

    /**
     * Olvida la proyección que el sistema ya detuvo (sin volver a detenerla).
     */
    fun forget(projection: MediaProjection) {
        if (current.value === projection) {
            current.value = null
        }
    }
}

/**
 * Envía al ordenador los medios reales del teléfono (capa Model) y emite el nivel para los medidores de la vista.
 */
class RealMediaStreamer(
    private val link: AndroidSocketLinkRepository,
    private val audio: AndroidAudioCapture,
    private val camera: AndroidCameraCapture,
    private val h264Camera: AndroidH264CameraCapture? = null
) {

    /**
     * Opus solo por Wi-Fi (por USB sobra ancho de banda y el PCM tiene menos latencia), con Android 10+ y si el
     * ordenador lo anunció; si el codificador no puede crearse se usa PCM.
     */
    private fun opusEncoderOrNull(): AndroidOpusEncoder? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && link.desktopCodecs.opus && link.activeMedium == TransportType.WIFI_LAN) {
            runCatching { AndroidOpusEncoder() }.getOrNull()
        } else {
            null
        }

    /**
     * Envía un bloque de audio como Opus (si hay codificador) o como PCM.
     */
    private suspend fun sendAudio(stream: AudioStreamKind, sequence: Long, samples: ShortArray, encoder: AndroidOpusEncoder?) {
        if (encoder == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            link.sendMedia(
                ChannelMessage.AudioPcmChunk(stream, sequence, AndroidAudioCapture.SAMPLE_RATE_HZ, 1, PcmConversions.shortsToLittleEndian(samples))
            )
            return
        }
        encoder.encode(samples).forEach { packet ->
            link.sendMedia(ChannelMessage.EncodedAudioChunk(stream, sequence, AndroidAudioCapture.SAMPLE_RATE_HZ, 1, packet))
        }
    }

    /**
     * Music Mode: audio interno del teléfono hacia la tarjeta de sonido de la PC.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun music(projection: MediaProjection): Flow<Float> = flow {
        var sequence = 0L
        val encoder = opusEncoderOrNull()
        try {
            audio.playback(projection).collect { samples ->
                sendAudio(AudioStreamKind.MUSIC_MODE, sequence++, samples, encoder)
                emit(PcmConversions.peakLevel(samples))
            }
        } finally {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) encoder?.close()
        }
    }

    /**
     * Cámara (cuadros JPEG) y micrófono hacia los dispositivos virtuales del ordenador; emite el nivel del micrófono.
     */
    fun cameraAndMicrophone(useBackCamera: Boolean, cameraEnabled: Boolean, microphoneEnabled: Boolean): Flow<Float> = channelFlow {
        if (cameraEnabled) {
            launch { streamCamera(useBackCamera) }
        }
        if (microphoneEnabled) {
            var sequence = 0L
            val encoder = opusEncoderOrNull()
            try {
                audio.microphone().collect { samples ->
                    sendAudio(AudioStreamKind.MICROPHONE, sequence++, samples, encoder)
                    send(PcmConversions.peakLevel(samples))
                }
            } finally {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) encoder?.close()
            }
        }
    }

    /**
     * Envía la cámara en H.264 si el ordenador lo acepta; si el codificador falla, continúa con JPEG.
     */
    private suspend fun streamCamera(useBackCamera: Boolean) {
        var sequence = 0L
        val encoded = h264Camera?.takeIf { link.desktopCodecs.h264 }
        if (encoded != null) {
            try {
                encoded.frames(useBackCamera).collect { frame ->
                    link.sendMedia(
                        ChannelMessage.EncodedVideoFrame(sequence++, frame.keyFrame, frame.rotationDegrees, frame.width, frame.height, frame.data)
                    )
                }
                return
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // [DECISIÓN TÉCNICA]: Algunos equipos no aceptan la combinación cámara + codificador; se continúa con JPEG, que siempre funciona.
                sequence = 0L
            }
        }
        camera.jpegFrames(useBackCamera).collect { frame ->
            link.sendMedia(ChannelMessage.VideoFrame(sequence++, frame.width, frame.height, frame.jpeg))
        }
    }
}
