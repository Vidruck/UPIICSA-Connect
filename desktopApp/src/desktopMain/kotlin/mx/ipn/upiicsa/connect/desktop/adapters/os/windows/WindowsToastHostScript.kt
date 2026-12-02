package mx.ipn.upiicsa.connect.desktop.adapters.os.windows

import java.util.Base64

/**
 * Protocolo por líneas entre la app y el proceso residente de PowerShell que muestra toasts con botones y reporta sus
 * pulsaciones. Todo el contenido variable viaja en Base64 para que nunca se interprete como código.
 *
 * Órdenes (entrada estándar): `MOSTRAR <etiqueta> <xml-base64>` y `RETIRAR <etiqueta>`.
 * Avisos (salida estándar): `ACCION <etiqueta> <argumento> <respuesta-base64>`.
 */
object WindowsToastHostScript {

    /**
     * Argumento del botón «Responder».
     */
    const val ARG_REPLY = "responder"

    /**
     * Argumento del botón «Marcar como leída».
     */
    const val ARG_READ = "leida"

    /**
     * Argumento del botón «Descartar».
     */
    const val ARG_DISMISS = "descartar"

    /**
     * Acción decodificada de una línea del proceso residente.
     */
    data class ToastAction(val tag: String, val argument: String, val replyText: String)

    private val actionPattern = Regex("""^ACCION ([0-9a-f]{16}) (responder|leida|descartar)(?: ([A-Za-z0-9+/=]*))?$""")

    /**
     * Bloque `<actions>` del toast: caja de respuesta solo si la app del teléfono la admite.
     */
    fun actionsXml(supportsInlineReply: Boolean): String = buildString {
        append("<actions>")
        if (supportsInlineReply) {
            append("<input id=\"respuesta\" type=\"text\" placeHolderContent=\"Responder desde el ordenador\"/>")
            append("<action content=\"Responder\" arguments=\"$ARG_REPLY\" hint-inputId=\"respuesta\"/>")
        }
        append("<action content=\"Marcar como leída\" arguments=\"$ARG_READ\"/>")
        append("<action content=\"Descartar\" arguments=\"$ARG_DISMISS\"/>")
        append("</actions>")
    }

    /**
     * Documento del toast con botones (título y cuerpo escapados por [WindowsToastScripts.xmlEscape]).
     */
    fun toastXmlWithActions(title: String, body: String, supportsInlineReply: Boolean): String =
        WindowsToastScripts.toastXml(title, body).replace("</toast>", actionsXml(supportsInlineReply) + "</toast>")

    /**
     * Orden para mostrar un toast.
     */
    fun showCommand(tag: String, xml: String): String =
        "MOSTRAR $tag ${Base64.getEncoder().encodeToString(xml.toByteArray(Charsets.UTF_8))}"

    /**
     * Orden para retirar un toast.
     */
    fun removeCommand(tag: String): String = "RETIRAR $tag"

    /**
     * Interpreta un aviso del proceso residente; `null` si la línea no es una acción válida.
     */
    fun parseAction(line: String): ToastAction? {
        val match = actionPattern.find(line.trim()) ?: return null
        val reply = runCatching { String(Base64.getDecoder().decode(match.groupValues[3]), Charsets.UTF_8) }.getOrNull() ?: return null
        return ToastAction(match.groupValues[1], match.groupValues[2], reply)
    }

    /**
     * Script del proceso residente: lee órdenes sin bloquear la cola de eventos de WinRT y escribe cada activación.
     */
    fun hostScript(): String = "\$ErrorActionPreference = 'Continue'\n" +
        "[Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] | Out-Null\n" +
        "[Windows.Data.Xml.Dom.XmlDocument, Windows.Data.Xml.Dom.XmlDocument, ContentType = WindowsRuntime] | Out-Null\n" +
        "\$notifier = [Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier('${WindowsToastScripts.POWERSHELL_APP_ID}')\n" +
        "\$utf8 = [System.Text.Encoding]::UTF8\n" +
        "\$pending = [Console]::In.ReadLineAsync()\n" +
        "while (\$true) {\n" +
        "  foreach (\$ev in @(Get-Event -ErrorAction SilentlyContinue)) {\n" +
        "    \$tag = \$ev.SourceIdentifier.Substring(8)\n" +
        "    \$args2 = ''; \$reply = ''\n" +
        "    try { \$args2 = \$ev.SourceEventArgs.Arguments } catch { }\n" +
        "    try { \$reply = [string]\$ev.SourceEventArgs.UserInput['respuesta'] } catch { }\n" +
        "    [Console]::Out.WriteLine('ACCION ' + \$tag + ' ' + \$args2 + ' ' + [Convert]::ToBase64String(\$utf8.GetBytes(\$reply)))\n" +
        "    [Console]::Out.Flush()\n" +
        "    Remove-Event -EventIdentifier \$ev.EventIdentifier\n" +
        "  }\n" +
        "  if (-not \$pending.Wait(200)) { continue }\n" +
        "  \$line = \$pending.Result\n" +
        "  if (\$null -eq \$line) { break }\n" +
        "  \$parts = \$line.Split(' ')\n" +
        "  if (\$parts[0] -eq 'MOSTRAR' -and \$parts.Length -eq 3) {\n" +
        "    \$xml = New-Object Windows.Data.Xml.Dom.XmlDocument\n" +
        "    \$xml.LoadXml(\$utf8.GetString([Convert]::FromBase64String(\$parts[2])))\n" +
        "    \$toast = New-Object Windows.UI.Notifications.ToastNotification \$xml\n" +
        "    \$toast.Tag = \$parts[1]; \$toast.Group = 'upiicsa-connect'\n" +
        "    Unregister-Event -SourceIdentifier ('upiicsa-' + \$parts[1]) -ErrorAction SilentlyContinue\n" +
        "    Register-ObjectEvent -InputObject \$toast -EventName Activated -SourceIdentifier ('upiicsa-' + \$parts[1]) | Out-Null\n" +
        "    \$notifier.Show(\$toast)\n" +
        "  } elseif (\$parts[0] -eq 'RETIRAR' -and \$parts.Length -eq 2) {\n" +
        "    Unregister-Event -SourceIdentifier ('upiicsa-' + \$parts[1]) -ErrorAction SilentlyContinue\n" +
        "    [Windows.UI.Notifications.ToastNotificationManager]::History.Remove(\$parts[1], 'upiicsa-connect', '${WindowsToastScripts.POWERSHELL_APP_ID}')\n" +
        "  }\n" +
        "  \$pending = [Console]::In.ReadLineAsync()\n" +
        "}\n"
}
