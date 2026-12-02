package mx.ipn.upiicsa.connect.desktop.adapters.process

import kotlinx.coroutines.flow.Flow
import java.io.BufferedWriter
import java.io.Closeable
import java.io.IOException

/**
 * Programa residente con el que se conversa por líneas: órdenes por la entrada estándar y avisos por la salida.
 */
interface InteractiveProcess : Closeable {

    /**
     * Envía una línea de orden; retorna `false` si el programa ya terminó.
     */
    fun sendLine(line: String): Boolean

    /**
     * Líneas que el programa escribe en su salida estándar (debe recolectarse una sola vez).
     */
    val output: Flow<String>
}

/**
 * Lanza programas interactivos; las pruebas sustituyen la implementación para no ejecutar nada.
 */
fun interface InteractiveProcessLauncher {

    /**
     * Inicia `command` sin shell; retorna `null` si el programa no existe.
     */
    fun start(command: List<String>): InteractiveProcess?
}

/**
 * Implementación real basada en [ProcessBuilder]: la salida se lee con [ExistingProcessLines] y la entrada se escribe
 * de forma sincronizada.
 */
class SystemInteractiveProcessLauncher : InteractiveProcessLauncher {

    /**
     * Lanza el proceso descartando su salida de error.
     */
    override fun start(command: List<String>): InteractiveProcess? {
        val process = try {
            ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        } catch (error: IOException) {
            return null
        }
        return SystemInteractiveProcess(process)
    }

    /**
     * Proceso interactivo sobre [Process].
     */
    private class SystemInteractiveProcess(private val process: Process) : InteractiveProcess {

        private val writer: BufferedWriter = process.outputStream.bufferedWriter(Charsets.UTF_8)

        override val output: Flow<String> = ExistingProcessLines.of(process)

        /**
         * Escribe la línea y vacía el búfer para que el programa la reciba de inmediato.
         */
        override fun sendLine(line: String): Boolean = synchronized(writer) {
            if (!process.isAlive) {
                return false
            }
            try {
                writer.write(line)
                writer.newLine()
                writer.flush()
                true
            } catch (error: IOException) {
                false
            }
        }

        /**
         * Cierra la entrada estándar (el programa termina su bucle) y lo detiene si no sale a tiempo.
         */
        override fun close() {
            runCatching { writer.close() }
            if (!process.waitFor(EXIT_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroy()
            }
        }

        private companion object {
            const val EXIT_WAIT_MS = 2_000L
        }
    }
}
