package mx.ipn.upiicsa.connect.shared.protocol

/**
 * Separa un flujo H.264 Annex B (bytes de `ffmpeg` leídos en trozos arbitrarios) en unidades NAL completas, cada una
 * con un código de inicio de 4 bytes, para enviarlas una por mensaje y que el decodificador Android las reciba enteras.
 */
class AnnexBSplitter(private val maxBufferedBytes: Int = 8 * 1024 * 1024) {

    private var buffer = ByteArray(INITIAL_CAPACITY)
    private var size = 0
    private var nextScanIndex = 0
    private val starts = mutableListOf<Int>()

    /**
     * Agrega bytes y retorna las unidades NAL que quedaron completas (la última se conserva hasta ver el siguiente inicio).
     */
    fun feed(chunk: ByteArray, length: Int = chunk.size): List<ByteArray> {
        require(length in 0..chunk.size) { "Longitud fuera de rango: $length" }
        if (length == 0) {
            return emptyList()
        }
        append(chunk, length)
        scanNewStartCodes()
        if (starts.size < 2) {
            if (size > maxBufferedBytes) {
                reset()
            }
            return emptyList()
        }
        val units = ArrayList<ByteArray>(starts.size - 1)
        for (index in 0 until starts.lastIndex) {
            val from = starts[index]
            val to = starts[index + 1]
            val dataStart = skipStartCode(from)
            val payloadLen = to - dataStart
            if (payloadLen > 0) {
                val nal = ByteArray(START_CODE.size + payloadLen)
                START_CODE.copyInto(nal)
                buffer.copyInto(nal, destinationOffset = START_CODE.size, startIndex = dataStart, endIndex = to)
                units += nal
            }
        }
        compactTail(starts.last())
        return units
    }

    /**
     * Agrega los primeros `length` bytes de `chunk` al búfer reutilizable creciendo solo si hace falta.
     */
    private fun append(chunk: ByteArray, length: Int) {
        val required = size + length
        if (required > buffer.size) {
            buffer = buffer.copyOf(maxOf(required, buffer.size * 2))
        }
        chunk.copyInto(buffer, destinationOffset = size, startIndex = 0, endIndex = length)
        size = required
    }

    /**
     * Explora únicamente bytes nuevos buscando códigos de inicio `00 00 01` (con cero previo para 4 bytes).
     */
    private fun scanNewStartCodes() {
        while (nextScanIndex + 2 < size) {
            if (buffer[nextScanIndex].toInt() == 0 && buffer[nextScanIndex + 1].toInt() == 0 && buffer[nextScanIndex + 2].toInt() == 1) {
                starts += if (nextScanIndex > 0 && buffer[nextScanIndex - 1].toInt() == 0) nextScanIndex - 1 else nextScanIndex
                nextScanIndex += 3
            } else {
                nextScanIndex++
            }
        }
    }

    /**
     * Conserva el último inicio al principio del búfer desplazando el cursor de escaneo sin perder alineación.
     */
    private fun compactTail(lastStart: Int) {
        val remaining = size - lastStart
        if (lastStart > 0 && remaining > 0) {
            buffer.copyInto(buffer, destinationOffset = 0, startIndex = lastStart, endIndex = size)
        }
        size = remaining
        nextScanIndex = (nextScanIndex - lastStart).coerceAtLeast(0)
        starts.clear()
        starts += 0
        if (size <= INITIAL_CAPACITY && buffer.size > SHRINK_THRESHOLD_BYTES) {
            buffer = buffer.copyOf(INITIAL_CAPACITY)
        }
    }

    /**
     * Vacía la acumulación y contrae el búfer si creció por encima del umbral.
     */
    private fun reset() {
        size = 0
        nextScanIndex = 0
        starts.clear()
        if (buffer.size > SHRINK_THRESHOLD_BYTES) {
            buffer = ByteArray(INITIAL_CAPACITY)
        }
    }

    /**
     * Posición del primer byte de datos después del código de inicio que empieza en `from`.
     */
    private fun skipStartCode(from: Int): Int = if (buffer[from + 2].toInt() == 1) from + 3 else from + 4

    private companion object {
        const val INITIAL_CAPACITY = 64 * 1024
        const val SHRINK_THRESHOLD_BYTES = 1024 * 1024
        val START_CODE = byteArrayOf(0, 0, 0, 1)
    }
}
