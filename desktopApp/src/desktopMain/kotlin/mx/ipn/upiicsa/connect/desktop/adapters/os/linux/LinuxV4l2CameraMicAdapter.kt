package mx.ipn.upiicsa.connect.desktop.adapters.os.linux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mx.ipn.upiicsa.connect.desktop.adapters.process.ExecutableLocator
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessPipe
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessPipeLauncher
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessRunner
import mx.ipn.upiicsa.connect.desktop.adapters.process.SystemProcessPipeLauncher
import mx.ipn.upiicsa.connect.desktop.adapters.process.SystemProcessRunner
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsVirtualCameraMicOutboundPort
import mx.ipn.upiicsa.connect.shared.protocol.PcmConversions

/**
 * Adaptador exclusivo de GNU/Linux: la cámara del teléfono alimenta un dispositivo `v4l2loopback` mediante `ffmpeg`
 * y su micrófono un sumidero nulo de PipeWire/PulseAudio (`pactl` + `pacat`) expuesto como fuente de captura. Sin las
 * herramientas o sin el módulo del kernel, los cuadros y muestras solo se contabilizan en memoria.
 */
class LinuxV4l2CameraMicAdapter(
    private val launcher: ProcessPipeLauncher? = null,
    private val runner: ProcessRunner? = null,
    private val findCameraDevice: () -> String? = { null },
    private val micSampleRateHz: Int = 48_000
) : OsVirtualCameraMicOutboundPort {

    private var cameraPipe: ProcessPipe? = null
    private var micPipe: ProcessPipe? = null
    private val micModules = mutableListOf<String>()

    /**
     * Cuadros entregados (o contabilizados en memoria) desde que se activó la cámara.
     */
    @Volatile
    var injectedVideoFrames: Long = 0L
        private set

    /**
     * Abre o cierra los dispositivos virtuales; retorna `true` si los solicitados quedaron listos en el sistema.
     */
    override suspend fun enableVirtualDevices(enableCamera: Boolean, enableMicrophone: Boolean): Boolean = withContext(Dispatchers.IO) {
        val cameraReady = if (enableCamera) cameraPipe?.isAlive == true || openCamera() else closeCamera()
        val micReady = if (enableMicrophone) micPipe?.isAlive == true || openMicrophone() else closeMicrophone()
        cameraReady && micReady
    }

    /**
     * Entrega un cuadro JPEG a `ffmpeg`; los cuadros atrasados se descartan.
     */
    override suspend fun pushVideoFrame(frameBytes: ByteArray) {
        if (frameBytes.isEmpty()) {
            return
        }
        cameraPipe?.offer(frameBytes)
        injectedVideoFrames++
    }

    /**
     * Entrega muestras del micrófono del teléfono a `pacat` en `s16le`.
     */
    override suspend fun pushMicAudio(pcmSamples: ShortArray) {
        if (pcmSamples.isNotEmpty()) {
            micPipe?.offer(PcmConversions.shortsToLittleEndian(pcmSamples))
        }
    }

    /**
     * Inicia `ffmpeg` hacia el primer dispositivo `v4l2loopback`.
     */
    private fun openCamera(): Boolean {
        val device = findCameraDevice() ?: return false
        cameraPipe = launcher?.start(LinuxVirtualMediaCommands.cameraFeed(device))
        injectedVideoFrames = 0
        return cameraPipe != null
    }

    /**
     * Detiene `ffmpeg`; siempre retorna `true` (apagar no puede fallar).
     */
    private fun closeCamera(): Boolean {
        cameraPipe?.close()
        cameraPipe = null
        return true
    }

    /**
     * Crea el sumidero y la fuente virtuales y arranca `pacat`.
     */
    private fun openMicrophone(): Boolean {
        val activeRunner = runner ?: return false
        for (command in listOf(LinuxVirtualMediaCommands.loadMicSink(), LinuxVirtualMediaCommands.loadMicSource())) {
            val result = activeRunner.run(command, null, TIMEOUT_MS)
            val index = result?.takeIf { it.succeeded }?.stdout?.trim()?.takeIf { it.isNotEmpty() }
            if (index == null) {
                closeMicrophone()
                return false
            }
            micModules += index
        }
        micPipe = launcher?.start(LinuxVirtualMediaCommands.micFeed(micSampleRateHz))
        return micPipe != null
    }

    /**
     * Detiene `pacat` y descarga los módulos en orden inverso.
     */
    private fun closeMicrophone(): Boolean {
        micPipe?.close()
        micPipe = null
        micModules.asReversed().forEach { runner?.run(LinuxVirtualMediaCommands.unloadModule(it), null, TIMEOUT_MS) }
        micModules.clear()
        return true
    }

    companion object {
        private const val TIMEOUT_MS = 3_000L

        /**
         * Construye el adaptador con las herramientas disponibles en el equipo (`ffmpeg`, `pactl`, `pacat`).
         */
        fun forHost(environment: Map<String, String> = System.getenv()): LinuxV4l2CameraMicAdapter {
            val path = environment["PATH"]
            val hasCameraTools = ExecutableLocator.isOnPath("ffmpeg", path)
            val hasMicTools = ExecutableLocator.isOnPath("pactl", path) && ExecutableLocator.isOnPath("pacat", path)
            return LinuxV4l2CameraMicAdapter(
                launcher = if (hasCameraTools || hasMicTools) SystemProcessPipeLauncher() else null,
                runner = if (hasMicTools) SystemProcessRunner() else null,
                findCameraDevice = { if (hasCameraTools) LinuxVirtualMediaCommands.findLoopbackDevice() else null }
            )
        }
    }
}
