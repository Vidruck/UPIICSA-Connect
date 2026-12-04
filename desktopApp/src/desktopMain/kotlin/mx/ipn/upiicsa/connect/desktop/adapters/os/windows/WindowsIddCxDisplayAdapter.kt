package mx.ipn.upiicsa.connect.desktop.adapters.os.windows

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import mx.ipn.upiicsa.connect.desktop.adapters.os.ScreenCaptureCommands
import mx.ipn.upiicsa.connect.desktop.adapters.os.ScreenRegion
import mx.ipn.upiicsa.connect.desktop.adapters.process.ExecutableLocator
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessByteStreamer
import mx.ipn.upiicsa.connect.desktop.adapters.process.SystemProcessByteStreamer
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsVirtualDisplayOutboundPort
import mx.ipn.upiicsa.connect.shared.model.SecondaryDisplayConfig

/**
 * Adaptador exclusivo de Windows del monitor secundario por espejo: `ffmpeg -f gdigrab` captura el escritorio (o la
 * región de `UPIICSA_PANTALLA_REGION`) en H.264 y los toques de la tablet mueven y pulsan el puntero con `user32.dll`.
 * La pantalla extendida real requiere un controlador IddCx y queda pendiente. Sin `ffmpeg` conserva el modo simulado.
 */
class WindowsIddCxDisplayAdapter(
    private val streamer: ProcessByteStreamer? = null,
    private val regionOverride: ScreenRegion? = null
) : OsVirtualDisplayOutboundPort {

    private var activeConfig: SecondaryDisplayConfig? = null
    private var region: ScreenRegion? = null

    /**
     * Prepara la captura con la geometría de la pantalla principal.
     */
    override suspend fun startVirtualDisplay(config: SecondaryDisplayConfig): Boolean {
        activeConfig = config
        if (streamer == null) {
            // [DUMMY-PRUEBAS]: Sin ffmpeg (simulador o pruebas) el monitor queda solo en memoria.
            return true
        }
        region = regionOverride ?: WindowsPointerApi.user32?.let { ScreenRegion(0, 0, it.GetSystemMetrics(0), it.GetSystemMetrics(1)) }
        return region != null
    }

    /**
     * Detiene el monitor; la captura termina al cancelarse [encodedStream].
     */
    override suspend fun stopVirtualDisplay() {
        activeConfig = null
    }

    /**
     * Cuadro sintético del modo simulado (la captura real usa [encodedStream]).
     */
    override suspend fun captureCurrentFrame(): ByteArray {
        val current = activeConfig ?: return ByteArray(0)
        // [DUMMY-PRUEBAS]: Encabezado sintético de cuadro para el teléfono simulado.
        return "WIN_IDDCX_FRAME:${current.widthPx}x${current.heightPx}@${current.targetFps}".encodeToByteArray()
    }

    /**
     * Unidades NAL H.264 del escritorio capturado con `gdigrab`.
     */
    override fun encodedStream(config: SecondaryDisplayConfig): Flow<ByteArray> {
        val activeStreamer = streamer ?: return emptyFlow()
        val area = region ?: return emptyFlow()
        return ScreenCaptureCommands.nalUnits(activeStreamer, captureCommand(config, area))
    }

    /**
     * Mueve el puntero y presiona o suelta el botón izquierdo.
     */
    override suspend fun injectPointer(action: Int, x: Double, y: Double) {
        val user32 = WindowsPointerApi.user32 ?: return
        val (px, py) = (region ?: return).toAbsolute(x, y)
        user32.SetCursorPos(px, py)
        when (action) {
            0 -> user32.mouse_event(WindowsPointerApi.LEFT_DOWN, 0, 0, 0, 0)
            2 -> user32.mouse_event(WindowsPointerApi.LEFT_UP, 0, 0, 0, 0)
        }
    }

    /**
     * Comando `ffmpeg` de captura GDI de la región indicada.
     */
    fun captureCommand(config: SecondaryDisplayConfig, area: ScreenRegion): List<String> = listOf(
        "ffmpeg", "-hide_banner", "-loglevel", "error", "-f", "gdigrab", "-draw_mouse", "1",
        "-framerate", config.targetFps.toString(), "-offset_x", area.x.toString(), "-offset_y", area.y.toString(),
        "-video_size", "${area.width}x${area.height}", "-i", "desktop"
    ) + ScreenCaptureCommands.encoderArguments(config)

    companion object {
        /**
         * Construye el adaptador si `ffmpeg` está instalado; si no, simulado.
         */
        fun forHost(environment: Map<String, String> = System.getenv()): WindowsIddCxDisplayAdapter =
            if (ExecutableLocator.isOnPath("ffmpeg", environment["PATH"]) || ExecutableLocator.isOnPath("ffmpeg.exe", environment["PATH"])) {
                WindowsIddCxDisplayAdapter(SystemProcessByteStreamer(), ScreenRegion.parse(environment["UPIICSA_PANTALLA_REGION"]))
            } else {
                WindowsIddCxDisplayAdapter()
            }
    }
}
