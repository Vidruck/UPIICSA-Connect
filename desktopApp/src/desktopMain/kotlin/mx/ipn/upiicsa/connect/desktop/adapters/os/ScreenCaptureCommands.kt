package mx.ipn.upiicsa.connect.desktop.adapters.os

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessByteStreamer
import mx.ipn.upiicsa.connect.shared.model.SecondaryDisplayConfig
import mx.ipn.upiicsa.connect.shared.protocol.AnnexBSplitter

/**
 * Rectángulo de la pantalla compartida en píxeles del escritorio.
 */
data class ScreenRegion(val x: Int, val y: Int, val width: Int, val height: Int) {

    /**
     * Convierte una posición normalizada (0..1) en coordenadas absolutas del escritorio.
     */
    fun toAbsolute(normalizedX: Double, normalizedY: Double): Pair<Int, Int> =
        (x + (normalizedX.coerceIn(0.0, 1.0) * (width - 1)).toInt()) to (y + (normalizedY.coerceIn(0.0, 1.0) * (height - 1)).toInt())

    companion object {
        private val pattern = Regex("""^(\d+)x(\d+)\+(\d+)\+(\d+)$""")

        /**
         * Interpreta `ANCHOxALTO+X+Y` (por ejemplo, la variable `UPIICSA_PANTALLA_REGION` para elegir un monitor).
         */
        fun parse(value: String?): ScreenRegion? {
            val match = pattern.find(value?.trim().orEmpty()) ?: return null
            val (w, h, x, y) = match.destructured
            return ScreenRegion(x.toInt(), y.toInt(), w.toInt(), h.toInt())
        }
    }
}

/**
 * Parámetros de `ffmpeg` comunes a GNU/Linux y Windows para codificar la pantalla en H.264 de baja latencia, escalada
 * a la resolución de la tablet y con SPS/PPS repetidos para que el decodificador pueda unirse en cualquier momento.
 */
object ScreenCaptureCommands {

    /**
     * Argumentos de salida H.264 hacia la salida estándar.
     */
    fun encoderArguments(config: SecondaryDisplayConfig): List<String> = listOf(
        "-vf", "scale=${config.widthPx}:${config.heightPx}:force_original_aspect_ratio=decrease,pad=${config.widthPx}:${config.heightPx}:(ow-iw)/2:(oh-ih)/2",
        "-c:v", "libx264", "-preset", "ultrafast", "-tune", "zerolatency", "-pix_fmt", "yuv420p",
        "-g", config.targetFps.toString(), "-bf", "0", "-x264-params", "repeat-headers=1",
        "-f", "h264", "pipe:1"
    )

    /**
     * Ejecuta la captura y separa la salida en unidades NAL completas.
     */
    fun nalUnits(streamer: ProcessByteStreamer, command: List<String>): Flow<ByteArray> = flow {
        val splitter = AnnexBSplitter()
        streamer.bytes(command).collect { chunk -> splitter.feed(chunk).forEach { emit(it) } }
    }
}
