package mx.ipn.upiicsa.connect.desktop.adapters.os.linux

import java.io.File

/**
 * Construye los comandos (sin shell) de la cámara virtual `v4l2loopback` y del micrófono virtual de PipeWire/PulseAudio,
 * y localiza el dispositivo `/dev/video*` creado por `v4l2loopback`.
 */
object LinuxVirtualMediaCommands {

    /**
     * Nombre del sumidero nulo que recibe el audio del teléfono.
     */
    const val MIC_SINK = "upiicsa_mic"

    /**
     * Nombre de la fuente que las apps de videollamada ven como micrófono.
     */
    const val MIC_SOURCE = "upiicsa_mic_fuente"

    /**
     * `ffmpeg` decodifica el flujo MJPEG (JPEG concatenados) o H.264 (Annex B), lo gira `rotationDegrees` en sentido
     * horario y lo escribe como YUV 4:2:0 en el dispositivo virtual.
     */
    fun cameraFeed(device: String, h264: Boolean = false, rotationDegrees: Int = 0): List<String> =
        listOf(
            "ffmpeg", "-hide_banner", "-loglevel", "error", "-fflags", "nobuffer", "-f", if (h264) "h264" else "mjpeg",
            "-i", "pipe:0", "-vf", (rotationFilters(rotationDegrees) + "format=yuv420p").joinToString(","), "-f", "v4l2", device
        )

    /**
     * Filtros `transpose` de `ffmpeg` equivalentes a un giro horario.
     */
    fun rotationFilters(rotationDegrees: Int): List<String> = when (rotationDegrees) {
        90 -> listOf("transpose=1")
        180 -> listOf("transpose=1", "transpose=1")
        270 -> listOf("transpose=2")
        else -> emptyList()
    }

    /**
     * Carga el sumidero nulo `upiicsa_mic`.
     */
    fun loadMicSink(): List<String> =
        listOf("pactl", "load-module", "module-null-sink", "sink_name=$MIC_SINK", "sink_properties=device.description=UPIICSA-Connect-Salida-Mic")

    /**
     * Expone el monitor del sumidero como fuente de captura «Micrófono UPIICSA-Connect».
     */
    fun loadMicSource(): List<String> =
        listOf(
            "pactl", "load-module", "module-remap-source", "master=$MIC_SINK.monitor", "source_name=$MIC_SOURCE",
            "source_properties=device.description=Microfono-UPIICSA-Connect"
        )

    /**
     * Descarga un módulo por su índice.
     */
    fun unloadModule(index: String): List<String> = listOf("pactl", "unload-module", index)

    /**
     * `pacat` reproduce en el sumidero el PCM de 16 bits mono recibido por la entrada estándar.
     */
    fun micFeed(sampleRateHz: Int): List<String> =
        listOf("pacat", "--playback", "--device=$MIC_SINK", "--format=s16le", "--rate=$sampleRateHz", "--channels=1", "--latency-msec=60")

    /**
     * Busca el primer dispositivo de `v4l2loopback` en sysfs (por su nombre «Dummy video device», «loopback» o «UPIICSA»).
     */
    fun findLoopbackDevice(sysfsRoot: File = File("/sys/class/video4linux")): String? =
        sysfsRoot.listFiles().orEmpty()
            .filter { it.name.startsWith("video") }
            .sortedBy { it.name.removePrefix("video").toIntOrNull() ?: Int.MAX_VALUE }
            .firstOrNull { entry ->
                val name = runCatching { File(entry, "name").readText().trim().lowercase() }.getOrDefault("")
                name.contains("loopback") || name.contains("dummy video") || name.contains("upiicsa")
            }
            ?.let { "/dev/${it.name}" }
}
