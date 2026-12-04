package mx.ipn.upiicsa.connect.android.model.media

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import androidx.annotation.RequiresApi
import mx.ipn.upiicsa.connect.shared.protocol.PcmConversions
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Codificador Opus por `MediaCodec` (Android 10+): recibe bloques PCM de 16 bits y devuelve paquetes de 20 ms. Se usa
 * por Wi-Fi cuando el ordenador anuncia `libopus`; por USB se envía PCM, que tiene menos latencia.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class AndroidOpusEncoder(
    private val sampleRateHz: Int = AndroidAudioCapture.SAMPLE_RATE_HZ,
    channels: Int = 1,
    bitRate: Int = 64_000
) : AutoCloseable {

    private val codec: MediaCodec = createCodec(sampleRateHz, channels, bitRate)
    private val info = MediaCodec.BufferInfo()
    private val closed = AtomicBoolean(false)
    private var presentationUs = 0L

    /**
     * Entrega `samples` al codificador y retorna los paquetes Opus disponibles (sin los encabezados de configuración).
     */
    fun encode(samples: ShortArray): List<ByteArray> {
        if (closed.get()) {
            return emptyList()
        }
        val inputIndex = codec.dequeueInputBuffer(INPUT_TIMEOUT_US)
        if (inputIndex >= 0) {
            val bytes = PcmConversions.shortsToLittleEndian(samples)
            val input = codec.getInputBuffer(inputIndex)
            if (input == null || bytes.size > input.capacity()) {
                codec.queueInputBuffer(inputIndex, 0, 0, presentationUs, 0)
            } else {
                input.clear()
                input.put(bytes)
                codec.queueInputBuffer(inputIndex, 0, bytes.size, presentationUs, 0)
                presentationUs += samples.size * 1_000_000L / sampleRateHz
            }
        }
        val packets = mutableListOf<ByteArray>()
        while (true) {
            val outputIndex = codec.dequeueOutputBuffer(info, 0)
            if (outputIndex < 0) {
                break
            }
            val buffer = codec.getOutputBuffer(outputIndex)
            if (buffer != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                packets += ByteArray(info.size).also {
                    buffer.limit(info.offset + info.size)
                    buffer.position(info.offset)
                    buffer.get(it)
                }
            }
            codec.releaseOutputBuffer(outputIndex, false)
        }
        return packets
    }

    /**
     * Libera el codificador de forma idempotente.
     */
    override fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }

    private companion object {
        const val INPUT_TIMEOUT_US = 10_000L

        /**
         * Configura e inicia `MediaCodec` liberándolo de inmediato si falla antes de completar el constructor.
         */
        fun createCodec(sampleRateHz: Int, channels: Int, bitRate: Int): MediaCodec {
            val created = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
            return try {
                created.configure(
                    MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, sampleRateHz, channels).apply {
                        setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                    },
                    null, null, MediaCodec.CONFIGURE_FLAG_ENCODE
                )
                created.start()
                created
            } catch (error: Throwable) {
                runCatching { created.release() }
                throw error
            }
        }
    }
}
