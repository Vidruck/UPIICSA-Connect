package mx.ipn.upiicsa.connect.desktop.adapters.audio

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Decodificador de paquetes Opus a PCM de 16 bits.
 */
interface OpusPacketDecoder : AutoCloseable {

    /**
     * Decodifica un paquete; retorna `null` si el paquete es inválido.
     */
    fun decode(packet: ByteArray): ShortArray?
}

/**
 * Crea decoders para una frecuencia y cantidad de canales; `null` si la biblioteca no está disponible.
 */
fun interface OpusDecoderFactory {

    /**
     * Nuevo decodificador independiente (uno por flujo de audio).
     */
    fun create(sampleRateHz: Int, channels: Int): OpusPacketDecoder?
}

/**
 * Funciones de `libopus` usadas por el escritorio (cargada en tiempo de ejecución con JNA).
 */
@Suppress("FunctionName")
interface LibOpus : Library {

    /**
     * Crea el estado del decodificador.
     */
    fun opus_decoder_create(sampleRate: Int, channels: Int, error: IntByReference): Pointer?

    /**
     * Decodifica un paquete en `pcm`; retorna muestras por canal o un código negativo de error.
     */
    fun opus_decode(decoder: Pointer, data: ByteArray, length: Int, pcm: ShortArray, frameSize: Int, decodeFec: Int): Int

    /**
     * Libera el estado del decodificador.
     */
    fun opus_decoder_destroy(decoder: Pointer)
}

/**
 * Implementación con `libopus` del sistema (paquete `libopus0` en Debian/Ubuntu; `opus.dll` junto a la app en Windows).
 * Si no se encuentra, el escritorio anuncia que no acepta Opus y el teléfono envía PCM.
 */
object JnaOpusDecoderFactory : OpusDecoderFactory {

    private val library: LibOpus? by lazy {
        runCatching { Native.load("opus", LibOpus::class.java) }.getOrNull()
    }

    /**
     * Indica si `libopus` pudo cargarse.
     */
    val isAvailable: Boolean
        get() = library != null

    /**
     * Crea un decodificador o retorna `null` sin biblioteca o ante error de configuración.
     */
    override fun create(sampleRateHz: Int, channels: Int): OpusPacketDecoder? {
        val lib = library ?: return null
        val error = IntByReference()
        val state = lib.opus_decoder_create(sampleRateHz, channels, error) ?: return null
        if (error.value != 0) {
            lib.opus_decoder_destroy(state)
            return null
        }
        return object : OpusPacketDecoder {
            private val buffer = ShortArray(MAX_FRAME_SAMPLES * channels)
            private val closed = AtomicBoolean(false)

            override fun decode(packet: ByteArray): ShortArray? {
                if (closed.get()) {
                    return null
                }
                val samples = lib.opus_decode(state, packet, packet.size, buffer, MAX_FRAME_SAMPLES, 0)
                return if (samples > 0) buffer.copyOf(samples * channels) else null
            }

            override fun close() {
                if (closed.compareAndSet(false, true)) {
                    lib.opus_decoder_destroy(state)
                }
            }
        }
    }

    /**
     * 120 ms a 48 kHz, el paquete Opus más largo posible.
     */
    private const val MAX_FRAME_SAMPLES = 5_760
}
