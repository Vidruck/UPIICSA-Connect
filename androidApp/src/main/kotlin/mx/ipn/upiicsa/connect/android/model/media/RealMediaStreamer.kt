package mx.ipn.upiicsa.connect.android.model.media

import android.media.projection.MediaProjection
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import mx.ipn.upiicsa.connect.android.model.AndroidSocketLinkRepository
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
    private val camera: AndroidCameraCapture
) {

    /**
     * Music Mode: audio interno del teléfono hacia la tarjeta de sonido de la PC.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun music(projection: MediaProjection): Flow<Float> = flow {
        var sequence = 0L
        audio.playback(projection).collect { samples ->
            link.sendMedia(
                ChannelMessage.AudioPcmChunk(
                    AudioStreamKind.MUSIC_MODE, sequence++, AndroidAudioCapture.SAMPLE_RATE_HZ, 1, PcmConversions.shortsToLittleEndian(samples)
                )
            )
            emit(PcmConversions.peakLevel(samples))
        }
    }

    /**
     * Cámara (cuadros JPEG) y micrófono hacia los dispositivos virtuales del ordenador; emite el nivel del micrófono.
     */
    fun cameraAndMicrophone(useBackCamera: Boolean, cameraEnabled: Boolean, microphoneEnabled: Boolean): Flow<Float> = channelFlow {
        if (cameraEnabled) {
            launch {
                var sequence = 0L
                camera.jpegFrames(useBackCamera).collect { frame ->
                    link.sendMedia(ChannelMessage.VideoFrame(sequence++, frame.width, frame.height, frame.jpeg))
                }
            }
        }
        if (microphoneEnabled) {
            var sequence = 0L
            audio.microphone().collect { samples ->
                link.sendMedia(
                    ChannelMessage.AudioPcmChunk(
                        AudioStreamKind.MICROPHONE, sequence++, AndroidAudioCapture.SAMPLE_RATE_HZ, 1, PcmConversions.shortsToLittleEndian(samples)
                    )
                )
                send(PcmConversions.peakLevel(samples))
            }
        }
    }
}
