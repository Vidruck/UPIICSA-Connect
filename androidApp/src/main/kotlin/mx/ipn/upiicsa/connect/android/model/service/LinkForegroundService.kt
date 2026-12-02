package mx.ipn.upiicsa.connect.android.model.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import mx.ipn.upiicsa.connect.android.MainActivity
import mx.ipn.upiicsa.connect.android.R
import mx.ipn.upiicsa.connect.android.model.media.MediaProjectionHolder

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

    /**
     * Declara si la cámara y el micrófono están en uso para promover el servicio con esos tipos (Android 11+).
     */
    fun setMediaCapabilities(camera: Boolean, microphone: Boolean)

    /**
     * Inicia la proyección para capturar el audio interno con el consentimiento (`resultCode`, `data`) del usuario;
     * retorna `null` si el sistema no la entregó a tiempo.
     */
    suspend fun startProjection(resultCode: Int, data: Intent): MediaProjection?

    /**
     * Detiene la proyección activa.
     */
    fun stopProjection()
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
        send(
            Intent(context, LinkForegroundService::class.java)
                .setAction(LinkForegroundService.ACTION_SHOW)
                .putExtra(LinkForegroundService.EXTRA_TITLE, title)
                .putExtra(LinkForegroundService.EXTRA_TEXT, text)
        )
    }

    /**
     * Actualiza los tipos del servicio en primer plano.
     */
    override fun setMediaCapabilities(camera: Boolean, microphone: Boolean) {
        send(
            Intent(context, LinkForegroundService::class.java)
                .setAction(LinkForegroundService.ACTION_CAPABILITIES)
                .putExtra(LinkForegroundService.EXTRA_CAMERA, camera)
                .putExtra(LinkForegroundService.EXTRA_MICROPHONE, microphone)
        )
    }

    /**
     * Entrega el consentimiento al servicio, que se promueve como `mediaProjection` antes de obtener la proyección.
     */
    override suspend fun startProjection(resultCode: Int, data: Intent): MediaProjection? {
        MediaProjectionHolder.clear()
        send(
            Intent(context, LinkForegroundService::class.java)
                .setAction(LinkForegroundService.ACTION_PROJECTION)
                .putExtra(LinkForegroundService.EXTRA_RESULT_CODE, resultCode)
                .putExtra(LinkForegroundService.EXTRA_RESULT_DATA, data)
        )
        return withTimeoutOrNull(PROJECTION_TIMEOUT_MS) { MediaProjectionHolder.projection.filterNotNull().first() }
    }

    /**
     * Detiene la proyección y retira el tipo `mediaProjection` del servicio.
     */
    override fun stopProjection() {
        MediaProjectionHolder.clear()
        send(Intent(context, LinkForegroundService::class.java).setAction(LinkForegroundService.ACTION_STOP_PROJECTION))
    }

    /**
     * Entrega la orden al servicio con `startForegroundService`.
     */
    private fun send(intent: Intent) {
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

    private companion object {
        const val PROJECTION_TIMEOUT_MS = 5_000L
    }
}

/**
 * Servicio en primer plano de tipo `connectedDevice` que mantiene el proceso con prioridad alta mientras existe el
 * enlace con el ordenador y muestra la notificación de estado con el PIN y la acción «Desconectar».
 */
class LinkForegroundService : Service() {

    private var title: String = ""
    private var text: String = ""
    private var cameraInUse = false
    private var microphoneInUse = false
    private var projectionInUse = false

    /**
     * Servicio iniciado, no enlazado.
     */
    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Muestra o actualiza la notificación de estado, o reenvía la desconexión pedida desde la notificación.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                LinkServiceBridge.requestDisconnect()
                return START_NOT_STICKY
            }
            ACTION_CAPABILITIES -> {
                cameraInUse = intent.getBooleanExtra(EXTRA_CAMERA, false)
                microphoneInUse = intent.getBooleanExtra(EXTRA_MICROPHONE, false)
            }
            ACTION_PROJECTION -> projectionInUse = true
            ACTION_STOP_PROJECTION -> projectionInUse = false
            else -> {
                title = intent?.getStringExtra(EXTRA_TITLE) ?: getString(R.string.app_name)
                text = intent?.getStringExtra(EXTRA_TEXT).orEmpty()
            }
        }
        if (!promote()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_PROJECTION) {
            obtainProjection(intent)
        }
        return START_NOT_STICKY
    }

    /**
     * Llama a `startForeground` con los tipos en uso; si Android rechaza los tipos de medios (por ejemplo, desde segundo
     * plano), reintenta solo con `connectedDevice` para no perder el enlace.
     */
    private fun promote(): Boolean {
        val notification = buildNotification(title.ifEmpty { getString(R.string.app_name) }, text)
        for (type in listOf(currentTypes(), baseType()).distinct()) {
            try {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
                return true
            } catch (error: RuntimeException) {
                // [DECISIÓN TÉCNICA]: Android 12+/14 puede rechazar el primer plano o un tipo de medio; se intenta el tipo base antes de rendirse.
                projectionInUse = false
            }
        }
        return false
    }

    /**
     * Tipo base del servicio (`connectedDevice` desde Android 10).
     */
    private fun baseType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0

    /**
     * Tipos según los medios en uso (cámara y micrófono desde Android 11; proyección desde Android 10).
     */
    private fun currentTypes(): Int {
        var types = baseType()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && projectionInUse) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (cameraInUse) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            if (microphoneInUse || projectionInUse) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        return types
    }

    /**
     * Obtiene la proyección después de promover el servicio (obligatorio en Android 14) y la publica en el proceso.
     */
    private fun obtainProjection(intent: Intent) {
        val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        } ?: return
        val manager = getSystemService(MediaProjectionManager::class.java) ?: return
        val projection = try {
            manager.getMediaProjection(intent.getIntExtra(EXTRA_RESULT_CODE, 0), data)
        } catch (error: RuntimeException) {
            null
        } ?: return
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                MediaProjectionHolder.forget(projection)
            }
        }, Handler(Looper.getMainLooper()))
        MediaProjectionHolder.publish(projection)
    }

    /**
     * Detiene la proyección si el servicio termina.
     */
    override fun onDestroy() {
        MediaProjectionHolder.clear()
        super.onDestroy()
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
        const val ACTION_CAPABILITIES = "mx.ipn.upiicsa.connect.android.action.MEDIOS"
        const val ACTION_PROJECTION = "mx.ipn.upiicsa.connect.android.action.PROYECCION"
        const val ACTION_STOP_PROJECTION = "mx.ipn.upiicsa.connect.android.action.DETENER_PROYECCION"
        const val EXTRA_CAMERA = "camara"
        const val EXTRA_MICROPHONE = "microfono"
        const val EXTRA_RESULT_CODE = "codigo_resultado"
        const val EXTRA_RESULT_DATA = "datos_resultado"
        const val EXTRA_TITLE = "titulo"
        const val EXTRA_TEXT = "texto"
        private const val CHANNEL_ID = "estado_enlace"
        private const val NOTIFICATION_ID = 4780
    }
}
