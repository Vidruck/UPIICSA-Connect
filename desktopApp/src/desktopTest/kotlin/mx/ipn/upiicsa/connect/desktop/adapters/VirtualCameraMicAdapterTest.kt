package mx.ipn.upiicsa.connect.desktop.adapters

import kotlinx.coroutines.runBlocking
import mx.ipn.upiicsa.connect.desktop.adapters.os.linux.LinuxV4l2CameraMicAdapter
import mx.ipn.upiicsa.connect.desktop.adapters.os.linux.LinuxVirtualMediaCommands
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessPipe
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessResult
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tubería falsa que guarda lo recibido.
 */
private class RecordingPipe(val command: List<String>) : ProcessPipe {
    val received = mutableListOf<ByteArray>()
    var closed = false

    override val isAlive: Boolean
        get() = !closed

    /**
     * Guarda el bloque recibido.
     */
    override fun offer(bytes: ByteArray): Boolean {
        received += bytes
        return true
    }

    /**
     * Marca la tubería como cerrada.
     */
    override fun close() {
        closed = true
    }
}

/**
 * Pruebas de la cámara y el micrófono virtuales de GNU/Linux con procesos falsos (sin ffmpeg, pactl ni v4l2loopback).
 */
class VirtualCameraMicAdapterTest {

    /**
     * Verifica la secuencia ffmpeg/pactl/pacat al activar y desactivar, y el formato s16le del micrófono.
     */
    @Test
    fun activaYDesactivaDispositivosVirtuales() = runBlocking {
        val pipes = mutableListOf<RecordingPipe>()
        var nextModule = 40
        val runner = RecordingProcessRunner { command ->
            if (command[1] == "load-module") ProcessResult(0, "${nextModule++}\n", "") else ProcessResult(0, "", "")
        }
        val adapter = LinuxV4l2CameraMicAdapter(
            launcher = { command -> RecordingPipe(command).also { pipes += it } },
            runner = runner,
            findCameraDevice = { "/dev/video9" }
        )

        assertTrue(adapter.enableVirtualDevices(enableCamera = true, enableMicrophone = true))
        assertEquals(LinuxVirtualMediaCommands.cameraFeed("/dev/video9"), pipes[0].command)
        assertEquals(LinuxVirtualMediaCommands.micFeed(48_000), pipes[1].command)
        assertEquals(listOf(LinuxVirtualMediaCommands.loadMicSink(), LinuxVirtualMediaCommands.loadMicSource()), runner.calls.map { it.first })

        adapter.pushVideoFrame(byteArrayOf(1, 2))
        adapter.pushMicAudio(shortArrayOf(0x0102, -1))
        assertTrue(pipes[0].received.single().contentEquals(byteArrayOf(1, 2)))
        assertTrue(pipes[1].received.single().contentEquals(byteArrayOf(0x02, 0x01, -1, -1)))

        assertTrue(adapter.enableVirtualDevices(enableCamera = false, enableMicrophone = false))
        assertTrue(pipes.all { it.closed })
        assertEquals(
            listOf(LinuxVirtualMediaCommands.unloadModule("41"), LinuxVirtualMediaCommands.unloadModule("40")),
            runner.calls.drop(2).map { it.first }
        )
    }

    /**
     * Verifica que sin dispositivo v4l2loopback ni herramientas la cámara no quede lista y no se lance nada.
     */
    @Test
    fun sinHerramientasNoQuedaListo() = runBlocking {
        val adapter = LinuxV4l2CameraMicAdapter()
        assertFalse(adapter.enableVirtualDevices(enableCamera = true, enableMicrophone = false))
        adapter.pushVideoFrame(byteArrayOf(1))
        assertEquals(1L, adapter.injectedVideoFrames)
    }

    /**
     * Verifica la búsqueda del dispositivo v4l2loopback en un sysfs simulado.
     */
    @Test
    fun localizaDispositivoLoopback() {
        val root = Files.createTempDirectory("v4l").toFile()
        try {
            File(root, "video0").apply { mkdirs() }.resolve("name").writeText("Integrated Camera\n")
            File(root, "video4").apply { mkdirs() }.resolve("name").writeText("Dummy video device (0x0000)\n")
            assertEquals("/dev/video4", LinuxVirtualMediaCommands.findLoopbackDevice(root))
            assertNull(LinuxVirtualMediaCommands.findLoopbackDevice(File(root, "inexistente")))
        } finally {
            root.deleteRecursively()
        }
    }

    /**
     * Verifica que H.264 reinicie ffmpeg con el formato y giro correctos y espere un cuadro clave tras el reinicio.
     */
    @Test
    fun h264ConGiroEsperaCuadroClave() = runBlocking {
        val pipes = mutableListOf<RecordingPipe>()
        val adapter = LinuxV4l2CameraMicAdapter(
            launcher = { command -> RecordingPipe(command).also { pipes += it } },
            findCameraDevice = { "/dev/video9" }
        )
        assertTrue(adapter.supportsH264())
        adapter.enableVirtualDevices(enableCamera = true, enableMicrophone = false)
        adapter.pushH264Frame(byteArrayOf(1), keyFrame = false, rotationDegrees = 270)
        adapter.pushH264Frame(byteArrayOf(2), keyFrame = true, rotationDegrees = 270)
        adapter.pushH264Frame(byteArrayOf(3), keyFrame = false, rotationDegrees = 270)
        assertEquals(2, pipes.size)
        assertTrue(pipes[0].closed)
        assertEquals(LinuxVirtualMediaCommands.cameraFeed("/dev/video9", h264 = true, rotationDegrees = 270), pipes[1].command)
        assertTrue(pipes[1].command.contains("transpose=2,format=yuv420p"))
        assertEquals(listOf(2, 3), pipes[1].received.map { it.single().toInt() })
        assertEquals(listOf("transpose=1", "transpose=1"), LinuxVirtualMediaCommands.rotationFilters(180))
    }

    /**
     * Verifica la decodificación Opus con libopus del sistema (se omite si no está instalada).
     */
    @Test
    fun decodificaOpusConLibopus() {
        org.junit.Assume.assumeTrue(mx.ipn.upiicsa.connect.desktop.adapters.audio.JnaOpusDecoderFactory.isAvailable)
        val decoder = assertNotNull(mx.ipn.upiicsa.connect.desktop.adapters.audio.JnaOpusDecoderFactory.create(48_000, 1))
        // [DUMMY-PRUEBAS]: Paquete Opus mínimo de silencio (TOC de 20 ms CELT) usado solo para verificar el enlace con libopus.
        val samples = assertNotNull(decoder.decode(byteArrayOf(0xF8.toByte(), 0xFF.toByte(), 0xFE.toByte())))
        assertEquals(960, samples.size)
        decoder.close()
        decoder.close()
        assertNull(decoder.decode(byteArrayOf(0xF8.toByte(), 0xFF.toByte(), 0xFE.toByte())))
    }

    /**
     * Regresión P0: si pacat no arranca al habilitar el micrófono virtual, se descargan los módulos ya cargados.
     */
    @Test
    fun microfonoDescargaModulosSiPacatFalla() = runBlocking {
        var nextModule = 40
        val runner = RecordingProcessRunner { command ->
            if (command[1] == "load-module") ProcessResult(0, "${nextModule++}\n", "") else ProcessResult(0, "", "")
        }
        val adapter = LinuxV4l2CameraMicAdapter(
            launcher = { null },
            runner = runner,
            findCameraDevice = { null }
        )
        assertFalse(adapter.enableVirtualDevices(enableCamera = false, enableMicrophone = true))
        assertEquals(
            listOf(
                LinuxVirtualMediaCommands.loadMicSink(),
                LinuxVirtualMediaCommands.loadMicSource(),
                LinuxVirtualMediaCommands.unloadModule("41"),
                LinuxVirtualMediaCommands.unloadModule("40")
            ),
            runner.calls.map { it.first }
        )
    }
}
