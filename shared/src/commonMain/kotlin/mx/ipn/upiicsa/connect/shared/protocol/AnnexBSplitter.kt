package mx.ipn.upiicsa.connect.shared.protocol

/**
 * Separa un flujo H.264 Annex B (bytes de `ffmpeg` leídos en trozos arbitrarios) en unidades NAL completas, cada una
 * con un código de inicio de 4 bytes, para enviarlas una por mensaje y que el decodificador Android las reciba enteras.
 */
class AnnexBSplitter(private val maxBufferedBytes: Int = 8 * 1024 * 1024) {

    private var buffer = ByteArray(0)

    /**
     * Agrega bytes y retorna las unidades NAL que quedaron completas (la última se conserva hasta ver el siguiente inicio).
     */
    fun feed(chunk: ByteArray, length: Int = chunk.size): List<ByteArray> {
        buffer += chunk.copyOf(length)
        val starts = startCodes(buffer)
        if (starts.size < 2) {
            if (buffer.size > maxBufferedBytes) {
                buffer = ByteArray(0)
            }
            return emptyList()
        }
        val units = starts.zipWithNext { from, to -> withStartCode(buffer.copyOfRange(skipStartCode(buffer, from), to)) }
        buffer = buffer.copyOfRange(starts.last(), buffer.size)
        return units.filter { it.size > START_CODE.size }
    }

    /**
     * Posiciones de los códigos de inicio `00 00 01` (incluido el cero previo de `00 00 00 01`).
     */
    private fun startCodes(bytes: ByteArray): List<Int> {
        val positions = mutableListOf<Int>()
        var index = 0
        while (index + 2 < bytes.size) {
            if (bytes[index].toInt() == 0 && bytes[index + 1].toInt() == 0 && bytes[index + 2].toInt() == 1) {
                positions += if (index > 0 && bytes[index - 1].toInt() == 0) index - 1 else index
                index += 3
            } else {
                index++
            }
        }
        return positions
    }

    /**
     * Posición del primer byte de datos después del código de inicio que empieza en `from`.
     */
    private fun skipStartCode(bytes: ByteArray, from: Int): Int = if (bytes[from + 2].toInt() == 1) from + 3 else from + 4

    /**
     * Antepone el código de inicio de 4 bytes.
     */
    private fun withStartCode(payload: ByteArray): ByteArray = START_CODE + payload

    private companion object {
        val START_CODE = byteArrayOf(0, 0, 0, 1)
    }
}
