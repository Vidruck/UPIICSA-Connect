package mx.ipn.upiicsa.connect.android.model.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import mx.ipn.upiicsa.connect.android.MainActivity
import mx.ipn.upiicsa.connect.android.R

/**
 * Contrato de la capa Model para mantener el enlace vivo en segundo plano con una notificación de estado.
 */
interface LinkForegroundController {

    /**
     * Inicia (o actualiza) el servicio en primer plano con el texto de estado indicado.
     */
    fun show(title: String, text: String)

    /**
     * Detiene el servicio y retira la notificación de estado.
     */
    fun stop()

    /**
     * Pulsaciones de «Desconectar» en la notificación de estado.
     */
    fun disconnectRequests(): Flow<Unit>
}

/**
 * Canal de proceso entre el servicio y el repositorio: el servicio no conoce al ViewModel.
 */
object LinkServiceBridge {

    private val requests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * Flujo de solicitudes de desconexión originadas en la notificación.
     */
    val disconnectRequests: Flow<Unit> = requests.asSharedFlow()

    /**
     * Publica una solicitud de desconexión sin suspender (llamado desde el hilo principal del servicio).
     */
    fun requestDisconnect() {
        requests.tryEmit(Unit)
    }
}

/**
 * Implementación real (capa Model) que arranca y detiene [LinkForegroundService] con intents explícitos.
 */
class AndroidLinkForegroundRepository(private val context: Context) : LinkForegroundController {

    /**
     * Arranca el servicio con `startForegroundService`; si Android lo impide (app en segundo plano), se ignora.
     */
    override fun show(title: String, text: String) {
        val intent = Intent(context, LinkForegroundService::class.java)
            .setAction(LinkForegroundService.ACTION_SHOW)
            .putExtra(LinkForegroundService.EXTRA_TITLE, title)
            .putExtra(LinkForegroundService.EXTRA_TEXT, text)
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (error: IllegalStateException) {
            // [DECISIÓN TÉCNICA]: Android 12+ prohíbe iniciar servicios en primer plano desde segundo plano; el enlace sigue activo sin notificación.
            return
        }
    }

    /**
     * Detiene el servicio si estaba en ejecución.
     */
    override fun stop() {
        context.stopService(Intent(context, LinkForegroundService::class.java))
    }

    /**
     * Solicitudes de desconexión de la notificación de estado.
     */
    override fun disconnectRequests(): Flow<Unit> = LinkServiceBridge.disconnectRequests
}

/**
 * Servicio en primer plano de tipo `connectedDevice` que mantiene el proceso con prioridad alta mientras existe el
 * enlace con el ordenador y muestra la notificación de estado con el PIN y la acción «Desconectar».
 */
class LinkForegroundService : Service() {

    /**
     * Servicio iniciado, no enlazado.
     */
    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Muestra o actualiza la notificación de estado, o reenvía la desconexión pedida desde la notificación.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            LinkServiceBridge.requestDisconnect()
            return START_NOT_STICKY
        }
        val notification = buildNotification(
            title = intent?.getStringExtra(EXTRA_TITLE) ?: getString(R.string.app_name),
            text = intent?.getStringExtra(EXTRA_TEXT).orEmpty()
        )
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
        } catch (error: RuntimeException) {
            // [DECISIÓN TÉCNICA]: Si el sistema rechaza el primer plano (restricciones de Android 12+/14), el servicio se detiene sin cerrar la app.
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /**
     * Construye la notificación persistente; con `POST_NOTIFICATIONS` denegado Android la oculta del panel, pero el
     * servicio sigue siendo válido y visible en el administrador de tareas.
     */
    private fun buildNotification(title: String, text: String): Notification {
        ensureChannel()
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val disconnect = PendingIntent.getService(
            this, 1,
            Intent(this, LinkForegroundService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_enlace)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp)
            .addAction(0, getString(R.string.accion_desconectar), disconnect)
            .build()
    }

    /**
     * Crea el canal de importancia baja (sin sonido) la primera vez.
     */
    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.canal_enlace_nombre), NotificationManager.IMPORTANCE_LOW).apply {
                    description = getString(R.string.canal_enlace_descripcion)
                    setShowBadge(false)
                }
            )
        }
    }

    companion object {
        const val ACTION_SHOW = "mx.ipn.upiicsa.connect.android.action.MOSTRAR_ENLACE"
        const val ACTION_DISCONNECT = "mx.ipn.upiicsa.connect.android.action.DESCONECTAR"
        const val EXTRA_TITLE = "titulo"
        const val EXTRA_TEXT = "texto"
        private const val CHANNEL_ID = "estado_enlace"
        private const val NOTIFICATION_ID = 4780
    }
}
