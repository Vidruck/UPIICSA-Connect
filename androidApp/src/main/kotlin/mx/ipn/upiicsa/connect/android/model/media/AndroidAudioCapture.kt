package mx.ipn.upiicsa.connect.android.model.media

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

/**
 * Captura de audio PCM de 16 bits mono a 48 kHz (capa Model): micrófono con `AudioRecord` y audio interno del teléfono
 * con `AudioPlaybackCaptureConfiguration` (Android 10+). Requiere `RECORD_AUDIO`, verificado antes por el ViewModel.
 */
class AndroidAudioCapture(
    private val sampleRateHz: Int = SAMPLE_RATE_HZ,
    private val frameSamples: Int = FRAME_SAMPLES
) {

    /**
     * Bloques de 20 ms del micrófono; la grabación se libera al cancelar la recolección.
     */
    @SuppressLint("MissingPermission")
    fun microphone(): Flow<ShortArray> = recordLoop {
        AudioRecord(MediaRecorder.AudioSource.MIC, sampleRateHz, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferBytes())
    }

    /**
     * Bloques de 20 ms del audio que reproducen las apps del teléfono (música, juegos, video) mediante la proyección
     * autorizada por el usuario; las apps que prohíben la captura no se incluyen.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    @SuppressLint("MissingPermission")
    fun playback(projection: MediaProjection): Flow<ShortArray> = recordLoop {
        val config = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        AudioRecord.Builder()
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRateHz)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes())
            .setAudioPlaybackCaptureConfig(config)
            .build()
    }

    /**
     * Búfer interno: el mínimo del dispositivo o cuatro bloques, lo que sea mayor.
     */
    private fun bufferBytes(): Int = maxOf(
        AudioRecord.getMinBufferSize(sampleRateHz, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT),
        frameSamples * 2 * 4
    )

    /**
     * Bucle de lectura bloqueante en el grupo de E/S; termina si `read` reporta error (por ejemplo, proyección detenida).
     */
    private fun recordLoop(create: () -> AudioRecord): Flow<ShortArray> = flow {
        val record = create()
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("No se pudo iniciar la captura de audio")
        }
        try {
            record.startRecording()
            val buffer = ShortArray(frameSamples)
            while (currentCoroutineContext().isActive) {
                val read = record.read(buffer, 0, frameSamples)
                if (read < 0) {
                    break
                }
                if (read > 0) {
                    emit(buffer.copyOf(read))
                }
            }
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        /**
         * Frecuencia de muestreo compartida con la tarjeta de sonido del escritorio.
         */
        const val SAMPLE_RATE_HZ = 48_000

        /**
         * 20 ms a 48 kHz.
         */
        const val FRAME_SAMPLES = 960
    }
}
