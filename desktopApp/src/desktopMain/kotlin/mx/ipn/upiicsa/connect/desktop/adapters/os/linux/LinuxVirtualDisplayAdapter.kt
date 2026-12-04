package mx.ipn.upiicsa.connect.desktop.adapters.os.linux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext
import mx.ipn.upiicsa.connect.desktop.adapters.os.ScreenCaptureCommands
import mx.ipn.upiicsa.connect.desktop.adapters.os.ScreenRegion
import mx.ipn.upiicsa.connect.desktop.adapters.process.ExecutableLocator
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessByteStreamer
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessPipe
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessPipeLauncher
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessRunner
import mx.ipn.upiicsa.connect.desktop.adapters.process.SystemProcessByteStreamer
import mx.ipn.upiicsa.connect.desktop.adapters.process.SystemProcessPipeLauncher
import mx.ipn.upiicsa.connect.desktop.adapters.process.SystemProcessRunner
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsVirtualDisplayOutboundPort
import mx.ipn.upiicsa.connect.shared.model.SecondaryDisplayConfig

/**
 * Adaptador exclusivo de GNU/Linux (X11) del monitor secundario por espejo: `ffmpeg -f x11grab` captura la pantalla
 * (o la región de `UPIICSA_PANTALLA_REGION`), la codifica en H.264 y la tablet la muestra; los toques vuelven como
 * movimientos y clics con `xdotool`. Una pantalla extendida real requiere EVDI y queda pendiente; en Wayland la captura
 * requiere el portal de PipeWire (pendiente). Sin herramientas conserva el comportamiento simulado.
 */
class LinuxVirtualDisplayAdapter(
    private val streamer: ProcessByteStreamer? = null,
    private val runner: ProcessRunner? = null,
    private val display: String = ":0",
    private val regionOverride: ScreenRegion? = null,
    private val pointerPipeLauncher: ProcessPipeLauncher? = null
) : OsVirtualDisplayOutboundPort {

    private var activeConfig: SecondaryDisplayConfig? = null
    private var region: ScreenRegion? = null
    private var pointerPipe: ProcessPipe? = null

    /**
     * Prepara la captura y obtiene la geometría de la pantalla para el retorno táctil.
     */
    override suspend fun startVirtualDisplay(config: SecondaryDisplayConfig): Boolean {
        activeConfig = config
        if (streamer == null) {
            // [DUMMY-PRUEBAS]: Sin ffmpeg/xdotool (simulador o pruebas) el monitor queda solo en memoria.
            return true
        }
        region = regionOverride ?: withContext(Dispatchers.IO) { screenGeometry() }
        if (region != null && pointerPipeLauncher != null && pointerPipe?.isAlive != true) {
            pointerPipe = withContext(Dispatchers.IO) { pointerPipeLauncher.start(listOf("xdotool", "-")) }
        }
        return region != null
    }

    /**
     * Detiene el monitor y cierra el proceso residente de `xdotool`; la captura termina al cancelarse [encodedStream].
     */
    override suspend fun stopVirtualDisplay() {
        activeConfig = null
        pointerPipe?.close()
        pointerPipe = null
    }

    /**
     * Cuadro sintético del modo simulado (la captura real usa [encodedStream]).
     */
    override suspend fun captureCurrentFrame(): ByteArray {
        val current = activeConfig ?: return ByteArray(0)
        // [DUMMY-PRUEBAS]: Encabezado sintético de cuadro para el teléfono simulado.
        return "LINUX_EVDI_FRAME:${current.widthPx}x${current.heightPx}@${current.targetFps}".encodeToByteArray()
    }

    /**
     * Unidades NAL H.264 de la pantalla capturada con `x11grab`.
     */
    override fun encodedStream(config: SecondaryDisplayConfig): Flow<ByteArray> {
        val activeStreamer = streamer ?: return emptyFlow()
        val area = region ?: return emptyFlow()
        return ScreenCaptureCommands.nalUnits(activeStreamer, captureCommand(config, area))
    }

    /**
     * Mueve el puntero y presiona o suelta el botón izquierdo con `xdotool`.
     */
    override suspend fun injectPointer(action: Int, x: Double, y: Double) {
        val (px, py) = (region ?: return).toAbsolute(x, y)
        val pipe = pointerPipe?.takeIf { it.isAlive }
            ?: pointerPipeLauncher?.let { launcher ->
                withContext(Dispatchers.IO) { launcher.start(listOf("xdotool", "-")) }.also { pointerPipe = it }
            }
        if (pipe != null) {
            val suffix = when (action) {
                0 -> " mousedown 1"
                2 -> " mouseup 1"
                else -> ""
            }
            pipe.offer("mousemove $px $py$suffix\n".encodeToByteArray())
            return
        }
        val activeRunner = runner ?: return
        val command = mutableListOf("xdotool", "mousemove", px.toString(), py.toString())
        when (action) {
            0 -> command += listOf("mousedown", "1")
            2 -> command += listOf("mouseup", "1")
        }
        withContext(Dispatchers.IO) { activeRunner.run(command, null, TIMEOUT_MS) }
    }

    /**
     * Comando `ffmpeg` de captura X11 de la región indicada.
     */
    fun captureCommand(config: SecondaryDisplayConfig, area: ScreenRegion): List<String> = listOf(
        "ffmpeg", "-hide_banner", "-loglevel", "error", "-f", "x11grab", "-draw_mouse", "1",
        "-framerate", config.targetFps.toString(), "-video_size", "${area.width}x${area.height}",
        "-i", "$display+${area.x},${area.y}"
    ) + ScreenCaptureCommands.encoderArguments(config)

    /**
     * Tamaño de la pantalla X11 con `xdotool getdisplaygeometry` («ancho alto»).
     */
    private fun screenGeometry(): ScreenRegion? {
        val output = runner?.run(listOf("xdotool", "getdisplaygeometry"), null, TIMEOUT_MS)?.takeIf { it.succeeded }?.stdout
        val parts = output?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toIntOrNull() } ?: return null
        return if (parts.size == 2) ScreenRegion(0, 0, parts[0], parts[1]) else null
    }

    companion object {
        private const val TIMEOUT_MS = 3_000L

        /**
         * Construye el adaptador si hay sesión X11, `ffmpeg` y `xdotool`; en Wayland o sin herramientas, simulado.
         */
        fun forHost(environment: Map<String, String> = System.getenv()): LinuxVirtualDisplayAdapter {
            val path = environment["PATH"]
            val x11 = !environment["DISPLAY"].isNullOrBlank() && environment["XDG_SESSION_TYPE"] != "wayland"
            val tools = ExecutableLocator.isOnPath("ffmpeg", path) && ExecutableLocator.isOnPath("xdotool", path)
            return if (x11 && tools) {
                LinuxVirtualDisplayAdapter(
                    SystemProcessByteStreamer(), SystemProcessRunner(), environment.getValue("DISPLAY"),
                    ScreenRegion.parse(environment["UPIICSA_PANTALLA_REGION"]), SystemProcessPipeLauncher(queueCapacity = 32)
                )
            } else {
                LinuxVirtualDisplayAdapter()
            }
        }
    }
}
