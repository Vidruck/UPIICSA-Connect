package mx.ipn.upiicsa.connect.desktop.adapters.os.linux

/**
 * Señal emitida por el servidor de notificaciones del escritorio cuando el usuario interactúa con una notificación.
 */
sealed class FreedesktopSignal {

    /**
     * El usuario pulsó el botón de acción `actionKey` en la notificación `desktopId`.
     */
    data class ActionInvoked(val desktopId: Long, val actionKey: String) : FreedesktopSignal()

    /**
     * El usuario respondió en línea (extensión `inline-reply` de KDE Plasma) a la notificación `desktopId`.
     */
    data class Replied(val desktopId: Long, val text: String) : FreedesktopSignal()
}

/**
 * Interpreta la salida de `gdbus monitor` del servidor `org.freedesktop.Notifications`.
 */
object FreedesktopSignalParser {

    private val signalPattern = Regex("""org\.freedesktop\.Notifications\.(ActionInvoked|NotificationReplied) \(uint32 (\d+), (['"])((?:\\.|(?!\3).)*)\3\)""")

    /**
     * Interpreta una línea de `gdbus monitor`; retorna `null` si no es una señal de acción o respuesta.
     */
    fun parseSignal(line: String): FreedesktopSignal? {
        val match = signalPattern.find(line) ?: return null
        val desktopId = match.groupValues[2].toLongOrNull() ?: return null
        val text = gvariantUnescape(match.groupValues[4])
        return when (match.groupValues[1]) {
            "ActionInvoked" -> FreedesktopSignal.ActionInvoked(desktopId, text)
            else -> FreedesktopSignal.Replied(desktopId, text)
        }
    }

    /**
     * Revierte el escapado de cadenas que `gdbus` aplica al imprimir valores.
     */
    fun gvariantUnescape(value: String): String = buildString {
        var index = 0
        while (index < value.length) {
            val char = value[index]
            if (char != '\\' || index + 1 >= value.length) {
                append(char)
                index++
                continue
            }
            val next = value[index + 1]
            when (next) {
                'n' -> append('\n')
                't' -> append('\t')
                'r' -> append('\r')
                'u' -> {
                    val code = value.substring(index + 2, minOf(index + 6, value.length)).toIntOrNull(16)
                    if (code != null) {
                        append(code.toChar())
                        index += 4
                    } else {
                        append(next)
                    }
                }
                else -> append(next)
            }
            index += 2
        }
    }
}
