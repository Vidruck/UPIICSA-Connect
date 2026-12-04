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

    private val cameraLock = Any()
    private var cameraPipe: ProcessPipe? = null
    private var cameraDevice: String? = null
    private var cameraFormat: Pair<Boolean, Int> = false to 0
    private var awaitingKeyFrame = false
    private val microphone = LinuxVirtualMicrophone(launcher, runner, micSampleRateHz)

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
        val cameraReady = synchronized(cameraLock) {
            if (enableCamera) cameraPipe?.isAlive == true || openCamera() else closeCamera()
        }
        val micReady = if (enableMicrophone) microphone.isOpen || microphone.open() else microphone.close()
        cameraReady && micReady
    }

    /**
     * Entrega un cuadro JPEG a `ffmpeg`; los cuadros atrasados se descartan.
     */
    override suspend fun pushVideoFrame(frameBytes: ByteArray) {
        if (frameBytes.isEmpty()) {
            return
        }
        val pipe = synchronized(cameraLock) {
            switchCameraFormat(h264 = false, rotationDegrees = 0)
            cameraPipe
        }
        pipe?.offer(frameBytes)
        injectedVideoFrames++
    }

    /**
     * Indica si hay `ffmpeg` y un dispositivo `v4l2loopback` para recibir H.264.
     */
    override fun supportsH264(): Boolean = launcher != null && findCameraDevice() != null

    /**
     * Entrega H.264 a `ffmpeg`; tras reiniciarlo (cambio de formato o de giro) espera un cuadro clave para no mostrar basura.
     */
    override suspend fun pushH264Frame(data: ByteArray, keyFrame: Boolean, rotationDegrees: Int) {
        val pipe = synchronized(cameraLock) {
            switchCameraFormat(h264 = true, rotationDegrees = rotationDegrees)
            if (awaitingKeyFrame && !keyFrame) {
                return
            }
            awaitingKeyFrame = false
            cameraPipe
        }
        pipe?.offer(data)
        injectedVideoFrames++
    }

    /**
     * Reinicia `ffmpeg` si cambia el formato de entrada o el giro mientras la cámara está activa.
     */
    private fun switchCameraFormat(h264: Boolean, rotationDegrees: Int) {
        val device = cameraDevice ?: return
        if (cameraFormat == (h264 to rotationDegrees) && cameraPipe?.isAlive == true) {
            return
        }
        cameraPipe?.close()
        cameraFormat = h264 to rotationDegrees
        cameraPipe = launcher?.start(LinuxVirtualMediaCommands.cameraFeed(device, h264, rotationDegrees))
        awaitingKeyFrame = h264
    }

    /**
     * Entrega muestras del micrófono del teléfono a `pacat` en `s16le`.
     */
    override suspend fun pushMicAudio(pcmSamples: ShortArray) {
        microphone.push(pcmSamples)
    }

    /**
     * Inicia `ffmpeg` hacia el primer dispositivo `v4l2loopback`.
     */
    private fun openCamera(): Boolean {
        val device = findCameraDevice() ?: return false
        cameraDevice = device
        cameraFormat = false to 0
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
        cameraDevice = null
        return true
    }

    companion object {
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
