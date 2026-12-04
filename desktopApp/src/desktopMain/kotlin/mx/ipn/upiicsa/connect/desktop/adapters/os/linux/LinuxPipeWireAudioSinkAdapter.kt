package mx.ipn.upiicsa.connect.desktop.adapters.os.linux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mx.ipn.upiicsa.connect.desktop.adapters.audio.JavaSoundLineOpener
import mx.ipn.upiicsa.connect.desktop.adapters.audio.JavaSoundPcmWriter
import mx.ipn.upiicsa.connect.desktop.adapters.process.ExecutableLocator
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessPipe
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessPipeLauncher
import mx.ipn.upiicsa.connect.desktop.adapters.process.SystemProcessPipeLauncher
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsAudioSinkOutboundPort
import mx.ipn.upiicsa.connect.shared.protocol.PcmConversions

/**
 * Adaptador exclusivo de GNU/Linux que reproduce Music Mode en la salida de audio predeterminada. Prefiere `pacat`
 * (PipeWire o PulseAudio), porque con PipeWire el dispositivo ALSA de hardware queda ocupado y Java Sound no ve
 * ninguna salida; si no hay `pacat` usa Java Sound (ALSA). Sin ninguno (pruebas) contabiliza las muestras en memoria.
 */
class LinuxPipeWireAudioSinkAdapter(
    private val writer: JavaSoundPcmWriter? = null,
    private val launcher: ProcessPipeLauncher? = null
) : OsAudioSinkOutboundPort {

    @Volatile
    private var memorySinkOpen: Boolean = false

    @Volatile
    private var memorySampleCount: Long = 0

    @Volatile
    private var pipe: ProcessPipe? = null

    /**
     * Mecanismo efectivo de reproducción.
     */
    val backendLabel: String
        get() = when {
            pipe?.isAlive == true -> "pacat (PipeWire/PulseAudio)"
            writer?.isOpen == true -> "Java Sound (ALSA)"
            else -> "Memoria (sin reproducción)"
        }

    /**
     * Abre la salida: primero `pacat` hacia el servidor de sonido, después Java Sound.
     */
    override suspend fun openMusicModeSink(sampleRateHz: Int): Boolean = withContext(Dispatchers.IO) {
        pipe?.close()
        pipe = null
        writer?.close()
        pipe = launcher?.start(playbackCommand(sampleRateHz))
        val opened = pipe != null || (writer != null && writer.open(sampleRateHz))
        // [DECISIÓN TÉCNICA]: Sin servidor de sonido ni tarjeta (servidores, CI) Music Mode sigue funcionando y solo se contabilizan las muestras.
        memorySinkOpen = !opened
        opened || (writer == null && launcher == null)
    }

    /**
     * Entrega muestras PCM procesadas a la salida activa.
     */
    override suspend fun writePcmSamples(samples: ShortArray) {
        val activePipe = pipe
        when {
            activePipe != null -> activePipe.offer(PcmConversions.shortsToLittleEndian(samples))
            writer?.isOpen == true -> writer.write(samples)
            memorySinkOpen -> memorySampleCount += samples.size
        }
    }

    /**
     * Cierra la salida al detener Music Mode.
     */
    override suspend fun closeMusicModeSink() {
        memorySinkOpen = false
        memorySampleCount = 0
        withContext(Dispatchers.IO) {
            pipe?.close()
            pipe = null
            writer?.close()
        }
    }

    companion object {
        /**
         * Comando `pacat` de reproducción mono de 16 bits con un búfer de 80 ms.
         */
        fun playbackCommand(sampleRateHz: Int): List<String> = listOf(
            "pacat", "--playback", "--format=s16le", "--rate=$sampleRateHz", "--channels=1", "--latency-msec=80",
            "--client-name=UPIICSA-Connect", "--stream-name=Music Mode"
        )

        /**
         * Construye el adaptador con `pacat` si existe y Java Sound como respaldo.
         */
        fun forHost(environment: Map<String, String> = System.getenv()): LinuxPipeWireAudioSinkAdapter =
            LinuxPipeWireAudioSinkAdapter(
                writer = JavaSoundPcmWriter(JavaSoundLineOpener(listOf("default", "pipewire", "pulse"))),
                launcher = SystemProcessPipeLauncher(queueCapacity = 16).takeIf { ExecutableLocator.isOnPath("pacat", environment["PATH"]) }
            )
    }
}
