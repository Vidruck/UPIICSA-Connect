package mx.ipn.upiicsa.connect.desktop.adapters.process

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Lanza un programa de larga duración (por ejemplo `gdbus monitor`) y entrega cada línea de su salida estándar.
 * Las implementaciones de prueba emiten líneas fijas para no depender del sistema anfitrión.
 */
fun interface ProcessLineStreamer {

    /**
     * Flujo de líneas de `command`; termina cuando el programa finaliza y lo detiene al cancelarse la recolección.
     */
    fun lines(command: List<String>): Flow<String>
}

/**
 * Implementación real basada en [ProcessBuilder]; los argumentos viajan como lista, sin shell.
 */
class SystemProcessLineStreamer : ProcessLineStreamer {

    /**
     * Lee la salida en el grupo de E/S; si el programa no existe, el flujo termina sin emitir.
     */
    override fun lines(command: List<String>): Flow<String> = flow {
        val process = try {
            ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        } catch (error: IOException) {
            return@flow
        }
        process.outputStream.close()
        emitAll(ExistingProcessLines.of(process))
    }
}

/**
 * Lectura cancelable de la salida estándar de un proceso ya iniciado.
 */
object ExistingProcessLines {

    /**
     * Flujo de líneas de `process` en el grupo de E/S; cancelar la recolección destruye el proceso.
     */
    fun of(process: Process): Flow<String> = flow {
        coroutineScope {
            // [DECISIÓN TÉCNICA]: La lectura bloqueante no responde a la cancelación; destruir el proceso la desbloquea y evita monitores huérfanos de D-Bus.
            val watcher = launch {
                try {
                    awaitCancellation()
                } finally {
                    process.destroy()
                }
            }
            try {
                val reader = process.inputStream.bufferedReader()
                while (true) {
                    val line = reader.readLine() ?: break
                    emit(line)
                }
            } catch (error: IOException) {
                process.destroy()
            }
            watcher.cancel()
        }
    }.flowOn(Dispatchers.IO)
}
