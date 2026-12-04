package mx.ipn.upiicsa.connect.desktop.adapters.os.windows

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.mapNotNull
import mx.ipn.upiicsa.connect.desktop.adapters.process.InteractiveProcess
import mx.ipn.upiicsa.connect.desktop.adapters.process.InteractiveProcessLauncher
import mx.ipn.upiicsa.connect.desktop.adapters.process.SystemInteractiveProcessLauncher
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsNotificationOutboundPort
import mx.ipn.upiicsa.connect.shared.model.NotificationResolutionAction
import mx.ipn.upiicsa.connect.shared.model.PhoneNotificationItem
import java.util.concurrent.ConcurrentHashMap

/**
 * Adaptador exclusivo de Windows: un proceso residente de PowerShell muestra toasts WinRT con botones «Responder»,
 * «Marcar como leída» y «Descartar» y reporta sus pulsaciones (ver [WindowsToastHostScript]). Sin PowerShell (por
 * ejemplo, en pruebas fuera de Windows) registra las notificaciones solo en memoria.
 */
class WindowsWinRtNotificationAdapter(
    private val launcher: InteractiveProcessLauncher? = null
) : OsNotificationOutboundPort {

    private val memoryLog = mutableListOf<String>()
    private val phoneIdsByTag = ConcurrentHashMap<String, String>()

    // [DECISIÓN TÉCNICA]: PowerShell tarda alrededor de un segundo en arrancar; un único proceso residente evita ese costo por toast y es el único modo de recibir el evento Activated de un toast.
    private val host: InteractiveProcess? by lazy {
        launcher?.start(WindowsToastScripts.command(WindowsToastHostScript.hostScript()))
    }

    /**
     * Mecanismo efectivo con el que se muestran las notificaciones.
     */
    val backendLabel: String
        get() = if (launcher != null) "Toast WinRT con botones (PowerShell residente)" else "Memoria (sin notificaciones del sistema)"

    /**
     * Muestra la notificación del teléfono como toast con botones; un toast con la misma etiqueta se reemplaza.
     */
    override suspend fun publishPhoneNotification(item: PhoneNotificationItem) {
        val activeHost = host
        if (activeHost == null) {
            // [DECISIÓN TÉCNICA]: Fuera de Windows la notificación queda solo en el panel de la app.
            synchronized(memoryLog) { memoryLog += "${item.appName} - ${item.senderTitle}: ${item.messageBody}" }
            return
        }
        val tag = WindowsToastScripts.tagFor(item.notificationId)
        phoneIdsByTag[tag] = item.notificationId
        val xml = WindowsToastHostScript.toastXmlWithActions("${item.appName}: ${item.senderTitle}", item.messageBody, item.supportsInlineReply)
        activeHost.sendLine(WindowsToastHostScript.showCommand(tag, xml))
    }

    /**
     * Retira el toast de la notificación ya resuelta desde la PC.
     */
    override suspend fun dispatchResolutionFeedback(action: NotificationResolutionAction) {
        val notificationId = when (action) {
            is NotificationResolutionAction.QuickReply -> action.notificationId
            is NotificationResolutionAction.MarkAsRead -> action.notificationId
            is NotificationResolutionAction.Dismiss -> action.notificationId
        }
        val tag = WindowsToastScripts.tagFor(notificationId)
        phoneIdsByTag.remove(tag)
        host?.sendLine(WindowsToastHostScript.removeCommand(tag))
    }

    /**
     * Traduce los botones pulsados en los toasts a resoluciones del teléfono.
     */
    override fun systemActions(): Flow<NotificationResolutionAction> {
        val activeHost = host ?: return emptyFlow()
        return activeHost.output.mapNotNull { line ->
            val action = WindowsToastHostScript.parseAction(line) ?: return@mapNotNull null
            val notificationId = phoneIdsByTag[action.tag] ?: return@mapNotNull null
            when (action.argument) {
                WindowsToastHostScript.ARG_READ -> NotificationResolutionAction.MarkAsRead(notificationId)
                WindowsToastHostScript.ARG_DISMISS -> NotificationResolutionAction.Dismiss(notificationId)
                else -> action.replyText.takeIf { it.isNotBlank() }?.let { NotificationResolutionAction.QuickReply(notificationId, it) }
            }
        }
    }

    companion object {
        /**
         * Construye el adaptador con el proceso residente de PowerShell.
         */
        fun forHost(launcher: InteractiveProcessLauncher = SystemInteractiveProcessLauncher()): WindowsWinRtNotificationAdapter =
            WindowsWinRtNotificationAdapter(launcher)
    }
}
