package mx.ipn.upiicsa.connect.desktop.ports.inbound

import kotlinx.coroutines.flow.StateFlow
import mx.ipn.upiicsa.connect.desktop.domain.DesktopSessionState
import mx.ipn.upiicsa.connect.desktop.domain.PhoneEvent
import mx.ipn.upiicsa.connect.shared.model.ConnectionDirection
import mx.ipn.upiicsa.connect.shared.model.NotificationResolutionAction
import mx.ipn.upiicsa.connect.shared.model.PhoneNotificationItem
import mx.ipn.upiicsa.connect.shared.model.RemoteDeviceDescriptor
import mx.ipn.upiicsa.connect.shared.model.SecondaryDisplayConfig
import mx.ipn.upiicsa.connect.shared.model.TransportType
import mx.ipn.upiicsa.connect.shared.model.TrustedPeerInfo

/**
 * Puerto de entrada para descubrir, enlazar y desconectar dispositivos Android desde el ordenador o aceptar conexiones entrantes.
 */
interface ConnectDeviceUseCase {

    /**
     * Explora dispositivos disponibles priorizando cable USB y secundariamente Wi-Fi/Bluetooth.
     */
    suspend fun discoverAvailableDevices(): List<RemoteDeviceDescriptor>

    /**
     * Establece una sesión activa con el dispositivo seleccionado en la dirección y medio especificados.
     */
    suspend fun connectToDevice(
        device: RemoteDeviceDescriptor,
        preferredTransport: TransportType?,
        direction: ConnectionDirection
    ): DesktopSessionState

    /**
     * Finaliza la conexión activa con el dispositivo remoto.
     */
    suspend fun disconnect(): DesktopSessionState

    /**
     * Registra que el usuario comprobó que el PIN coincide en ambos equipos y lo notifica al teléfono.
     */
    suspend fun confirmPairing(): DesktopSessionState
}

/**
 * Puerto de entrada dedicado exclusivamente al espejo y resolución remota de notificaciones móviles en la PC.
 */
interface NotificationResolutionUseCase {

    /**
     * Carga o actualiza el lote de notificaciones provenientes del teléfono.
     */
    suspend fun syncIncomingNotifications(items: List<PhoneNotificationItem>): DesktopSessionState

    /**
     * Resuelve una notificación del teléfono directamente desde el ordenador sin cambiar de dispositivo.
     */
    suspend fun resolveNotification(action: NotificationResolutionAction): DesktopSessionState

    /**
     * Activa o pausa el espejo automático de notificaciones del teléfono.
     */
    suspend fun setNotificationMirroring(enabled: Boolean): DesktopSessionState
}

/**
 * Puerto de entrada para la sincronización bidireccional del portapapeles entre escritorio y Android.
 */
interface ClipboardSyncUseCase {

    /**
     * Envía texto del portapapeles local hacia el dispositivo conectado o aplica texto recibido desde Android.
     */
    suspend fun pushClipboardText(text: String): DesktopSessionState

    /**
     * Lee el contenido actual del portapapeles nativo del sistema operativo de escritorio.
     */
    suspend fun pullOsClipboardText(): String

    /**
     * Activa o pausa la sincronización automática del portapapeles.
     */
    suspend fun setClipboardSync(enabled: Boolean): DesktopSessionState
}

/**
 * Puerto de entrada para habilitar o ajustar el dispositivo Android/tablet como monitor secundario de la PC.
 */
interface SecondaryMonitorUseCase {

    /**
     * Activa o desactiva la extensión de pantalla virtual hacia el dispositivo Android conectado.
     */
    suspend fun toggleSecondaryDisplay(config: SecondaryDisplayConfig): DesktopSessionState
}

/**
 * Puerto de entrada para usar cámara y micrófono del teléfono como dispositivos virtuales para videollamadas en el portátil.
 */
interface VirtualCameraMicUseCase {

    /**
     * Habilita o deshabilita el puente de cámara y micrófono remoto por USB o inalámbrico.
     */
    suspend fun toggleVirtualCameraAndMic(
        enableCamera: Boolean,
        enableMicrophone: Boolean,
        useBackCamera: Boolean
    ): DesktopSessionState
}

/**
 * Puerto de entrada para activar Music Mode y reproducir el audio del teléfono en la tarjeta de sonido de la PC.
 */
interface MusicModeUseCase {

    /**
     * Inicia o detiene el flujo Music Mode descargando la reproducción multimedia al teléfono.
     */
    suspend fun toggleMusicMode(
        enabled: Boolean,
        gainBoostFactor: Float,
        trackTitle: String
    ): DesktopSessionState
}

/**
 * Información del núcleo nativo en uso (versión, si está respaldado por el binario Rust o por la simulación Kotlin) y modo de enlace con el teléfono.
 */
data class CoreRuntimeInfo(
    val version: String,
    val nativeBacked: Boolean,
    val linkModeLabel: String,
    val linkMode: LinkModeInfo = LinkModeInfo(),
    val realLinkPreferred: Boolean = true,
    val wifiAllowed: Boolean = false,
    val localFingerprintShort: String = "",
    val trustedPeers: List<TrustedPeerInfo> = emptyList()
)

/**
 * Modo de enlace con el teléfono.
 */
data class LinkModeInfo(
    val label: String = "Simulado (teléfono virtual)",
    val realActive: Boolean = false,
    val lockedByEnvironment: Boolean = false,
    val wifiActive: Boolean = false
)

/**
 * Puerto de entrada para observar la sesión y procesar los eventos entrantes del teléfono conectado.
 */
interface SessionObservationUseCase {

    /**
     * Flujo observable del estado de la sesión para la capa de presentación.
     */
    val sessionState: StateFlow<DesktopSessionState>

    /**
     * Último cuadro JPEG recibido de la cámara del teléfono para vista previa en vivo (`null` si no hay cuadro).
     */
    val cameraPreviewJpeg: StateFlow<ByteArray?>

    /**
     * Describe el núcleo nativo activo.
     */
    fun coreRuntimeInfo(): CoreRuntimeInfo

    /**
     * Elimina un equipo de confianza por su huella criptográfica y retorna la información actualizada.
     */
    fun revokeTrustedPeer(fingerprint: String): CoreRuntimeInfo

    /**
     * Guarda si el escritorio debe iniciar con el enlace real; se aplica al reiniciar la app.
     */
    fun setRealLinkPreferred(enabled: Boolean): CoreRuntimeInfo

    /**
     * Guarda si se aceptan conexiones por Wi-Fi en la red local; se aplica al reiniciar la app.
     */
    fun setWifiLinkAllowed(enabled: Boolean): CoreRuntimeInfo

    /**
     * Aplica un evento recibido del teléfono a la sesión y a los adaptadores del sistema operativo.
     */
    suspend fun processPhoneEvent(event: PhoneEvent): DesktopSessionState

    /**
     * Escucha de forma continua los eventos del teléfono mientras haya una sesión activa (suspende indefinidamente).
     */
    suspend fun runPhoneEventLoop()

    /**
     * Envía al teléfono el texto que el usuario copie en el ordenador mientras el portapapeles compartido esté activo
     * (suspende indefinidamente).
     */
    suspend fun runClipboardWatchLoop()

    /**
     * Aplica las resoluciones que el usuario elija con los botones de la notificación del sistema operativo
     * (suspende indefinidamente).
     */
    suspend fun runNotificationActionLoop()

    /**
     * Transmite la pantalla capturada a la tablet mientras el monitor secundario esté activo (suspende indefinidamente).
     */
    suspend fun runDisplayStreamLoop()
}

/**
 * Fachada que agrupa todos los puertos de entrada consumidos por el adaptador conductor (interfaz gráfica).
 */
interface DesktopUseCases :
    ConnectDeviceUseCase,
    NotificationResolutionUseCase,
    ClipboardSyncUseCase,
    SecondaryMonitorUseCase,
    VirtualCameraMicUseCase,
    MusicModeUseCase,
    SessionObservationUseCase
