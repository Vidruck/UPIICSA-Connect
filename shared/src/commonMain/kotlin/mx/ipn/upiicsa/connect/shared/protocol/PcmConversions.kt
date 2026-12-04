package mx.ipn.upiicsa.connect.shared.protocol

import kotlin.math.abs

/**
 * Conversiones del PCM de 16 bits que viaja en `AudioPcmChunk` (little-endian, como `AudioRecord` y `s16le`).
 */
object PcmConversions {

    /**
     * Convierte muestras en bytes little-endian.
     */
    fun shortsToLittleEndian(samples: ShortArray, count: Int = samples.size): ByteArray {
        val out = ByteArray(count * 2)
        for (index in 0 until count) {
            val sample = samples[index].toInt()
            out[index * 2] = (sample and 0xFF).toByte()
            out[index * 2 + 1] = (sample shr 8 and 0xFF).toByte()
        }
        return out
    }

    /**
     * Convierte bytes little-endian en muestras; un byte impar sobrante se ignora.
     */
    fun littleEndianToShorts(bytes: ByteArray): ShortArray {
        val out = ShortArray(bytes.size / 2)
        for (index in out.indices) {
            out[index] = ((bytes[index * 2].toInt() and 0xFF) or (bytes[index * 2 + 1].toInt() shl 8)).toShort()
        }
        return out
    }

    /**
     * Pico normalizado (0..1) para los medidores de nivel.
     */
    fun peakLevel(samples: ShortArray, count: Int = samples.size): Float {
        var peak = 0
        for (index in 0 until count) {
            peak = maxOf(peak, abs(samples[index].toInt()))
        }
        return (peak / 32_768f).coerceIn(0f, 1f)
    }
}
