package mx.ipn.upiicsa.connect.desktop.adapters.process

import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Entrada estándar de un programa de larga duración (por ejemplo `ffmpeg` o `pacat`) que recibe un flujo binario.
 */
interface ProcessPipe : Closeable {

    /**
     * Indica si el programa sigue en ejecución.
     */
    val isAlive: Boolean

    /**
     * Encola `bytes` sin bloquear; retorna `false` si se descartaron porque el programa va atrasado o terminó.
     */
    fun offer(bytes: ByteArray): Boolean
}

/**
 * Lanza programas que leen de su entrada estándar; las pruebas sustituyen la implementación para no ejecutar nada.
 */
fun interface ProcessPipeLauncher {

    /**
     * Inicia `command` sin shell; retorna `null` si el programa no existe.
     */
    fun start(command: List<String>): ProcessPipe?
}

/**
 * Implementación real: un hilo propio escribe en el proceso desde una cola acotada que descarta lo atrasado, para que
 * un `ffmpeg` lento nunca frene el enlace con el teléfono.
 */
class SystemProcessPipeLauncher(private val queueCapacity: Int = 8) : ProcessPipeLauncher {

    /**
     * Lanza el proceso descartando su salida y arranca el hilo escritor.
     */
    override fun start(command: List<String>): ProcessPipe? {
        val process = try {
            ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
        } catch (error: IOException) {
            return null
        }
        return SystemProcessPipe(process, ArrayBlockingQueue(queueCapacity))
    }

    /**
     * Tubería sobre un [Process] con hilo escritor dedicado.
     */
    private class SystemProcessPipe(
        private val process: Process,
        private val queue: ArrayBlockingQueue<ByteArray>
    ) : ProcessPipe {

        @Volatile
        private var closed = false

        private val writer = Thread({ drain() }, "upiicsa-pipe-${process.pid()}").apply {
            isDaemon = true
            start()
        }

        override val isAlive: Boolean
            get() = !closed && process.isAlive

        /**
         * Encola el bloque si hay espacio.
         */
        override fun offer(bytes: ByteArray): Boolean = isAlive && queue.offer(bytes)

        /**
         * Copia los bloques encolados a la entrada estándar hasta cerrar la tubería o terminar el proceso.
         */
        private fun drain() {
            val stdin = process.outputStream
            try {
                while (!closed && process.isAlive) {
                    val next = queue.poll(POLL_MS, TimeUnit.MILLISECONDS) ?: continue
                    stdin.write(next)
                    stdin.flush()
                }
            } catch (error: IOException) {
                closed = true
            } catch (error: InterruptedException) {
                closed = true
            }
        }

        /**
         * Cierra la entrada estándar y termina el proceso.
         */
        override fun close() {
            closed = true
            writer.interrupt()
            runCatching { process.outputStream.close() }
            if (!process.waitFor(EXIT_WAIT_MS, TimeUnit.MILLISECONDS)) {
                process.destroy()
                if (!process.waitFor(FORCE_WAIT_MS, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                }
            }
        }

        private companion object {
            const val POLL_MS = 200L
            const val EXIT_WAIT_MS = 1_000L
            const val FORCE_WAIT_MS = 500L
        }
    }
}
