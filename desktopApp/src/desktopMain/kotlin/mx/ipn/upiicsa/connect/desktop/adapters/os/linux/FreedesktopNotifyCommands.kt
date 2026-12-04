package mx.ipn.upiicsa.connect.desktop.adapters.os.linux

/**
 * Construye las invocaciones de `gdbus` hacia `org.freedesktop.Notifications`. Cada argumento viaja como literal de
 * texto GVariant escapado y en una posición propia de la lista (sin shell), por lo que el contenido de una notificación
 * del teléfono no puede alterar el comando.
 */
object FreedesktopNotifyCommands {

    private const val APP_NAME = "UPIICSA-Connect"
    private const val ICON_NAME = "phone"
    private const val MAX_TEXT_CHARS = 1_000
    private val baseCall = listOf(
        "gdbus", "call", "--session",
        "--dest", "org.freedesktop.Notifications",
        "--object-path", "/org/freedesktop/Notifications"
    )
    private val replyIdPattern = Regex("""uint32 (\d+)""")

    /**
     * Clave de acción para marcar como leída.
     */
    const val ACTION_MARK_READ = "upiicsa-leida"

    /**
     * Clave de acción para descartar.
     */
    const val ACTION_DISMISS = "upiicsa-descartar"

    /**
     * Clave estándar de respuesta en línea que KDE Plasma muestra como campo de texto.
     */
    const val ACTION_INLINE_REPLY = "inline-reply"

    /**
     * Acciones (clave, etiqueta) que se ofrecen en la notificación; la respuesta en línea solo si la app la admite.
     */
    fun resolutionActions(supportsInlineReply: Boolean): List<Pair<String, String>> =
        listOfNotNull(
            (ACTION_INLINE_REPLY to "Responder").takeIf { supportsInlineReply },
            ACTION_MARK_READ to "Marcar como leída",
            ACTION_DISMISS to "Descartar"
        )

    /**
     * Comando `Notify`; `replacesId` distinto de cero reemplaza una notificación ya mostrada y `actions` agrega botones.
     */
    fun notify(
        summary: String,
        body: String,
        replacesId: Long,
        expireTimeoutMs: Int,
        actions: List<Pair<String, String>> = emptyList()
    ): List<String> =
        baseCall + listOf(
            "--method", "org.freedesktop.Notifications.Notify",
            gvariantString(APP_NAME),
            "uint32 $replacesId",
            gvariantString(ICON_NAME),
            gvariantString(summary.take(MAX_TEXT_CHARS)),
            gvariantString(markupEscape(body.take(MAX_TEXT_CHARS))),
            actionsLiteral(actions),
            if (actions.any { it.first == ACTION_INLINE_REPLY }) {
                "@a{sv} {'x-kde-reply-placeholder-text': <${gvariantString("Responder desde el ordenador")}>}"
            } else {
                "@a{sv} {}"
            },
            "int32 $expireTimeoutMs"
        )

    /**
     * Comando `CloseNotification` para retirar una notificación del centro de notificaciones.
     */
    fun close(notificationId: Long): List<String> =
        baseCall + listOf("--method", "org.freedesktop.Notifications.CloseNotification", "uint32 $notificationId")

    /**
     * Comando de larga duración que imprime las señales del servidor de notificaciones del bus de sesión.
     */
    fun monitor(): List<String> =
        listOf("gdbus", "monitor", "--session", "--dest", "org.freedesktop.Notifications", "--object-path", "/org/freedesktop/Notifications")

    /**
     * Arreglo GVariant `as` con pares clave/etiqueta intercalados, como exige la especificación de notificaciones.
     */
    private fun actionsLiteral(actions: List<Pair<String, String>>): String =
        if (actions.isEmpty()) "@as []" else actions.flatMap { listOf(it.first, it.second) }.joinToString(", ", "[", "]") { gvariantString(it) }

    /**
     * Extrae el identificador de la respuesta de `Notify`, por ejemplo `(uint32 42,)`.
     */
    fun parseNotifyReply(stdout: String): Long? =
        replyIdPattern.find(stdout)?.groupValues?.get(1)?.toLongOrNull()

    /**
     * Escribe `value` como literal de cadena GVariant entre comillas simples, escapando comillas, barras y controles.
     */
    fun gvariantString(value: String): String = buildString {
        append('\'')
        for (char in value) {
            when {
                char == '\\' -> append("\\\\")
                char == '\'' -> append("\\'")
                char == '\n' -> append("\\n")
                char == '\t' -> append("\\t")
                char == '\r' -> append("\\r")
                char.code < 0x20 || char.code == 0x7F -> append("\\u%04x".format(char.code))
                else -> append(char)
            }
        }
        append('\'')
    }

    /**
     * Escapa el subconjunto de marcado que los servidores de notificaciones interpretan en el cuerpo.
     */
    fun markupEscape(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
