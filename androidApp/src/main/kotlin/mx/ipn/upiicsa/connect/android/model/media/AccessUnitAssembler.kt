package mx.ipn.upiicsa.connect.android.model.media

/**
 * Agrupa unidades NAL H.264 (Annex B) en unidades de acceso completas (lógica pura, probada en la JVM).
 *
 * `x264` con `-tune zerolatency` divide cada cuadro en varias rebanadas; si cada rebanada se entrega al decodificador
 * como un cuadro distinto solo se dibuja una franja de la imagen. Un cuadro nuevo empieza con SPS/PPS/AUD o con una
 * rebanada cuyo `first_mb_in_slice` es 0 (primer bit del encabezado en 1); entonces se entrega el anterior.
 */
class AccessUnitAssembler(
    private val maxBufferedBytes: Int = DEFAULT_MAX_BUFFERED_BYTES
) {

    private val pending = mutableListOf<ByteArray>()
    private var pendingBytes = 0
    private var pendingHasSlice = false
    private var pendingIsConfig = false

    /**
     * Descarta las unidades parciales acumuladas para reiniciar en el siguiente cuadro completo.
     */
    fun reset() {
        pending.clear()
        pendingBytes = 0
        pendingHasSlice = false
        pendingIsConfig = false
    }

    /**
     * Agrega una unidad NAL; retorna el cuadro anterior completo (bytes y si es configuración SPS/PPS) cuando esta
     * unidad empieza uno nuevo, o `null` si aún no hay nada que entregar.
     */
    fun add(nal: ByteArray): Pair<ByteArray, Boolean>? {
        if (nal.size <= START_CODE_BYTES || nal.size > maxBufferedBytes) {
            if (nal.size > maxBufferedBytes) {
                reset()
            }
            return null
        }
        val type = nal[START_CODE_BYTES].toInt() and TYPE_MASK
        val isSlice = type == NAL_SLICE || type == NAL_IDR
        val isConfig = type == NAL_SPS || type == NAL_PPS
        val firstSliceOfFrame = isSlice && nal.size > START_CODE_BYTES + 1 && (nal[START_CODE_BYTES + 1].toInt() and FIRST_BIT) != 0
        val startsNew = pending.isNotEmpty() && (
            (isConfig && !pendingIsConfig) || type == NAL_AUD || (firstSliceOfFrame && pendingHasSlice) || (isSlice && pendingIsConfig)
            )
        val ready = if (startsNew) flush() else null
        if (pendingBytes + nal.size > maxBufferedBytes) {
            reset()
        }
        pending += nal
        pendingBytes += nal.size
        pendingHasSlice = pendingHasSlice || isSlice
        pendingIsConfig = pending.size == 1 && isConfig || (pendingIsConfig && isConfig)
        return ready
    }

    /**
     * Concatena y vacía las unidades acumuladas.
     */
    private fun flush(): Pair<ByteArray, Boolean> {
        val bytes = ByteArray(pendingBytes)
        var offset = 0
        pending.forEach { part ->
            part.copyInto(bytes, offset)
            offset += part.size
        }
        val result = bytes to pendingIsConfig
        reset()
        return result
    }

    private companion object {
        const val DEFAULT_MAX_BUFFERED_BYTES = 4 * 1024 * 1024
        const val START_CODE_BYTES = 4
        const val TYPE_MASK = 0x1F
        const val FIRST_BIT = 0x80
        const val NAL_SLICE = 1
        const val NAL_IDR = 5
        const val NAL_SPS = 7
        const val NAL_PPS = 8
        const val NAL_AUD = 9
    }
}
