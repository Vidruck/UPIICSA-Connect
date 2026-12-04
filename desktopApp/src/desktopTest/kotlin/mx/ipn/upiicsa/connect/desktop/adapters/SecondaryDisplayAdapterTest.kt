package mx.ipn.upiicsa.connect.desktop.adapters

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import mx.ipn.upiicsa.connect.desktop.adapters.os.ScreenRegion
import mx.ipn.upiicsa.connect.desktop.adapters.os.linux.LinuxVirtualDisplayAdapter
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessResult
import mx.ipn.upiicsa.connect.shared.model.SecondaryDisplayConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pruebas del monitor secundario por espejo en GNU/Linux con procesos falsos (sin ffmpeg, xdotool ni X11).
 */
class SecondaryDisplayAdapterTest {

    private val config = SecondaryDisplayConfig(enabled = true, widthPx = 1280, heightPx = 800, targetFps = 30)

    /**
     * Verifica la geometría con xdotool, el comando de captura, la separación NAL y el retorno táctil.
     */
    @Test
    fun capturaYRetornoTactil() = runBlocking {
        val runner = RecordingProcessRunner { command ->
            if (command.last() == "getdisplaygeometry") ProcessResult(0, "1920 1080\n", "") else ProcessResult(0, "", "")
        }
        var launched: List<String> = emptyList()
        val adapter = LinuxVirtualDisplayAdapter(
            streamer = { command -> launched = command; flowOf(byteArrayOf(0, 0, 0, 1, 0x67, 1), byteArrayOf(0, 0, 0, 1, 0x68, 2, 0, 0, 0, 1)) },
            runner = runner,
            display = ":1"
        )
        assertTrue(adapter.startVirtualDisplay(config))
        val nals = adapter.encodedStream(config).toList()
        assertEquals(listOf(listOf<Byte>(0, 0, 0, 1, 0x67, 1), listOf<Byte>(0, 0, 0, 1, 0x68, 2)), nals.map { it.toList() })
        assertTrue(launched.containsAll(listOf("x11grab", "1920x1080", ":1+0,0", "libx264", "repeat-headers=1")))
        assertTrue(launched.any { it.startsWith("scale=1280:800") })

        adapter.injectPointer(0, 0.5, 1.0)
        assertEquals(listOf("xdotool", "mousemove", "959", "1079", "mousedown", "1"), runner.calls.last().first)
        adapter.injectPointer(2, 0.0, 0.0)
        assertEquals(listOf("xdotool", "mousemove", "0", "0", "mouseup", "1"), runner.calls.last().first)
    }

    /**
     * Verifica la región elegida con UPIICSA_PANTALLA_REGION.
     */
    @Test
    fun regionPersonalizada() {
        assertEquals(ScreenRegion(1920, 0, 2560, 1440), ScreenRegion.parse("2560x1440+1920+0"))
        assertEquals(null, ScreenRegion.parse("invalida"))
        assertEquals(1920 + 2559 to 1439, ScreenRegion(1920, 0, 2560, 1440).toAbsolute(1.0, 1.0))
    }
}
