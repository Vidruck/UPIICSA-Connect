package mx.ipn.upiicsa.connect.desktop.adapters.os.linux

import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessPipe
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessPipeLauncher
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessRunner
import mx.ipn.upiicsa.connect.shared.protocol.PcmConversions

/**
 * Micrófono virtual de GNU/Linux: sumidero nulo de PipeWire/PulseAudio (`pactl`) expuesto como fuente de captura y
 * alimentado por `pacat` con el PCM del teléfono.
 */
class LinuxVirtualMicrophone(
    private val launcher: ProcessPipeLauncher?,
    private val runner: ProcessRunner?,
    private val sampleRateHz: Int
) {

    private var pipe: ProcessPipe? = null
    private val modules = mutableListOf<String>()

    /**
     * Indica si el micrófono virtual está recibiendo audio.
     */
    val isOpen: Boolean
        get() = pipe?.isAlive == true

    /**
     * Crea el sumidero y la fuente virtuales y arranca `pacat`; retorna `false` si falta alguna herramienta.
     */
    fun open(): Boolean {
        val activeRunner = runner ?: return false
        for (command in listOf(LinuxVirtualMediaCommands.loadMicSink(), LinuxVirtualMediaCommands.loadMicSource())) {
            val result = activeRunner.run(command, null, TIMEOUT_MS)
            val index = result?.takeIf { it.succeeded }?.stdout?.trim()?.takeIf { it.isNotEmpty() }
            if (index == null) {
                close()
                return false
            }
            modules += index
        }
        val started = launcher?.start(LinuxVirtualMediaCommands.micFeed(sampleRateHz))
        if (started == null) {
            close()
            return false
        }
        pipe = started
        return true
    }

    /**
     * Entrega muestras en `s16le`; las atrasadas se descartan.
     */
    fun push(samples: ShortArray) {
        if (samples.isNotEmpty()) {
            pipe?.offer(PcmConversions.shortsToLittleEndian(samples))
        }
    }

    /**
     * Detiene `pacat` y descarga los módulos en orden inverso; siempre retorna `true`.
     */
    fun close(): Boolean {
        pipe?.close()
        pipe = null
        modules.asReversed().forEach { runner?.run(LinuxVirtualMediaCommands.unloadModule(it), null, TIMEOUT_MS) }
        modules.clear()
        return true
    }

    private companion object {
        const val TIMEOUT_MS = 3_000L
    }
}
