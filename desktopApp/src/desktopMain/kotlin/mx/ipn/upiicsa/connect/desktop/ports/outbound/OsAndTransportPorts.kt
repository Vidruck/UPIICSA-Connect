package mx.ipn.upiicsa.connect.desktop.ports.outbound

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import mx.ipn.upiicsa.connect.desktop.domain.PhoneEvent
import mx.ipn.upiicsa.connect.shared.link.DeviceIdentityProvider
import mx.ipn.upiicsa.connect.shared.link.TrustedPeerRepository
import mx.ipn.upiicsa.connect.shared.model.ConnectionDirection
import mx.ipn.upiicsa.connect.shared.model.NotificationResolutionAction
import mx.ipn.upiicsa.connect.shared.model.PhoneNotificationItem
import mx.ipn.upiicsa.connect.shared.model.RemoteDeviceDescriptor
import mx.ipn.upiicsa.connect.shared.model.SecondaryDisplayConfig
import mx.ipn.upiicsa.connect.shared.model.TransportType
import mx.ipn.upiicsa.connect.shared.protocol.ServiceChannel

/**
 * Puerto de salida de transporte físico que oculta los detalles de USB, Wi-Fi LAN y Bluetooth RFCOMM.
 */
interface DeviceTransportOutboundPort {

    /**
     * Lista dispositivos detectados por cable USB (prioridad 1) y redes inalámbricas (prioridad 2).
     */
    suspend fun discoverDevices(): List<RemoteDeviceDescriptor>

    /**
     * Abre el canal lógico de comunicación hacia el dispositivo seleccionado.
     */
    suspend fun connect(
        device: RemoteDeviceDescriptor,
        transport: TransportType,
        direction: ConnectionDirection
    ): Boolean

    /**
     * Cierra el canal físico activo.
     */
    suspend fun disconnect()

    /**
     * Envía una trama etiquetada por el canal lógico indicado hacia Android.
     */
    suspend fun sendChannelPayload(channel: ServiceChannel, payload: ByteArray): Boolean

    /**
     * Dispositivo alternativo al que reconectar si cae el enlace con `device` (por ejemplo, Wi-Fi tras perder el USB).
     */
    fun fallbackFor(device: RemoteDeviceDescriptor): RemoteDeviceDescriptor? = null
}

/**
 * Puerto de salida exclusivo para notificaciones nativas del sistema operativo de escritorio.
 */
interface OsNotificationOutboundPort {

    /**
     * Muestra en el sistema anfitrión una notificación espejada proveniente del teléfono.
     */
    suspend fun publishPhoneNotification(item: PhoneNotificationItem)

    /**
     * Notifica al adaptador del sistema operativo la resolución aplicada por el usuario desde la PC.
     */
    suspend fun dispatchResolutionFeedback(action: NotificationResolutionAction)

    /**
     * Resoluciones elegidas por el usuario con los botones de la notificación del sistema (vacío si el S.O. no los admite).
     */
    fun systemActions(): Flow<NotificationResolutionAction> = emptyFlow()
}

/**
 * Puerto de salida para las preferencias persistentes del escritorio.
 */
interface DesktopPreferencesOutboundPort {

    /**
     * Indica si el usuario eligió iniciar con el enlace real por cable USB.
     */
    fun isRealLinkPreferred(): Boolean

    /**
     * Guarda la elección del modo de enlace; retorna `false` si no se pudo persistir.
     */
    fun setRealLinkPreferred(enabled: Boolean): Boolean

    /**
     * Indica si el usuario permitió conexiones por Wi-Fi en la red local (apagado por omisión).
     */
    fun isWifiLinkAllowed(): Boolean = false

    /**
     * Guarda el permiso de conexiones por Wi-Fi; retorna `false` si no se pudo persistir.
     */
    fun setWifiLinkAllowed(enabled: Boolean): Boolean = false
}

/**
 * Puerto de salida exclusivo para el portapapeles del sistema operativo de escritorio.
 */
interface OsClipboardOutboundPort {

    /**
     * Escribe texto en el portapapeles nativo del sistema operativo.
     */
    suspend fun writeClipboardText(text: String)

    /**
     * Lee el texto actual almacenado en el portapapeles nativo del sistema operativo.
     */
    suspend fun readClipboardText(): String
}

/**
 * Puerto de salida exclusivo para la gestión del monitor virtual secundario en el sistema operativo.
 */
interface OsVirtualDisplayOutboundPort {

    /**
     * Crea o habilita un monitor virtual secundario con la resolución y tasa indicadas.
     */
    suspend fun startVirtualDisplay(config: SecondaryDisplayConfig): Boolean

    /**
     * Libera el monitor virtual secundario del sistema operativo.
     */
    suspend fun stopVirtualDisplay()

    /**
     * Captura un cuadro codificado del escritorio virtual para enviarlo a Android.
     */
    suspend fun captureCurrentFrame(): ByteArray

    /**
     * Flujo de unidades NAL H.264 de la pantalla compartida mientras el monitor está activo (vacío si no hay captura real).
     */
    fun encodedStream(config: SecondaryDisplayConfig): Flow<ByteArray> = emptyFlow()

    /**
     * Mueve o pulsa el puntero en la posición normalizada (`x`, `y` entre 0 y 1) de la pantalla compartida;
     * `action`: 0 presionar, 1 mover, 2 soltar.
     */
    suspend fun injectPointer(action: Int, x: Double, y: Double) = Unit
}

/**
 * Puerto de salida exclusivo para exponer la cámara y micrófono del móvil como dispositivos virtuales en el portátil.
 */
interface OsVirtualCameraMicOutboundPort {

    /**
     * Activa los dispositivos virtuales de webcam y entrada de micrófono en el sistema operativo.
     */
    suspend fun enableVirtualDevices(enableCamera: Boolean, enableMicrophone: Boolean): Boolean

    /**
     * Inyecta un cuadro de video proveniente de la cámara del teléfono en el dispositivo virtual del PC.
     */
    suspend fun pushVideoFrame(frameBytes: ByteArray)

    /**
     * Inyecta muestras de audio del micrófono del teléfono hacia la entrada virtual de videollamadas.
     */
    suspend fun pushMicAudio(pcmSamples: ShortArray)

    /**
     * Indica si el adaptador puede recibir H.264 (por ejemplo, `ffmpeg` y `v4l2loopback` presentes).
     */
    fun supportsH264(): Boolean = false

    /**
     * Inyecta una unidad de acceso H.264 girando la imagen `rotationDegrees` en sentido horario.
     */
    suspend fun pushH264Frame(data: ByteArray, keyFrame: Boolean, rotationDegrees: Int) = Unit
}

/**
 * Puerto de salida exclusivo para reproducir el flujo de audio de Music Mode en la tarjeta de sonido del ordenador.
 */
interface OsAudioSinkOutboundPort {

    /**
     * Abre el sumidero de audio nativo de baja latencia a la frecuencia especificada.
     */
    suspend fun openMusicModeSink(sampleRateHz: Int): Boolean

    /**
     * Envía muestras PCM procesadas por el core DSP directamente hacia la tarjeta de sonido del PC.
     */
    suspend fun writePcmSamples(samples: ShortArray)

    /**
     * Cierra el sumidero de audio al desactivar Music Mode.
     */
    suspend fun closeMusicModeSink()
}

/**
 * Puerto de salida que entrega como flujo los eventos producidos por el teléfono conectado (notificaciones, audio, video, latidos).
 */
interface PhoneEventStreamOutboundPort {

    /**
     * Flujo frío de eventos del dispositivo indicado sobre el medio activo; se cancela al cerrar la sesión.
     */
    fun events(device: RemoteDeviceDescriptor, transport: TransportType): Flow<PhoneEvent>
}

/**
 * Puerto de salida para la identidad criptográfica persistente del escritorio y el almacén de teléfonos confiables.
 */
interface DesktopIdentityOutboundPort {

    /**
     * Identidad EC P-256 persistente del ordenador local.
     */
    fun localIdentity(): DeviceIdentityProvider

    /**
     * Almacén de teléfonos confiables recordados entre sesiones.
     */
    fun trustedPeers(): TrustedPeerRepository
}
