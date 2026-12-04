package mx.ipn.upiicsa.connect.android.model

import android.os.Build
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import mx.ipn.upiicsa.connect.shared.link.DeviceIdentityProvider
import mx.ipn.upiicsa.connect.shared.link.FrameSocketChannel
import mx.ipn.upiicsa.connect.shared.link.IdentityProofCrypto
import mx.ipn.upiicsa.connect.shared.link.IdentityRole
import mx.ipn.upiicsa.connect.shared.link.PhonePairing
import mx.ipn.upiicsa.connect.shared.link.TrustedPeerRepository
import mx.ipn.upiicsa.connect.shared.link.UpiicsaLinkDefaults
import mx.ipn.upiicsa.connect.shared.model.ConnectionDirection
import mx.ipn.upiicsa.connect.shared.model.NotificationResolutionAction
import mx.ipn.upiicsa.connect.shared.model.PhoneNotificationItem
import mx.ipn.upiicsa.connect.shared.model.RemoteDeviceDescriptor
import mx.ipn.upiicsa.connect.shared.model.SecondaryDisplayConfig
import mx.ipn.upiicsa.connect.shared.model.TransportType
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessageCodec
import mx.ipn.upiicsa.connect.shared.protocol.ContentOrigin
import mx.ipn.upiicsa.connect.shared.protocol.RustCoreBridgeContract
import java.io.IOException

/**
 * Evento recibido del ordenador por el enlace real.
 */
sealed class DesktopLinkEvent {

    /**
     * Saludo del ordenador con el PIN y la dirección efectiva fijada para la sesión.
     */
    data class Hello(
        val desktopName: String,
        val pairingPin: Int,
        val direction: ConnectionDirection = ConnectionDirection.DESKTOP_TO_MOBILE
    ) : DesktopLinkEvent()

    /**
     * Emparejamiento ECDH concluido: `pairingPin` es el código SAS que también muestra el ordenador.
     */
    data class Paired(val pairingPin: Int) : DesktopLinkEvent()

    /**
     * Identidad persistente ECDSA verificada del ordenador conectado.
     */
    class PeerIdentityVerified(
        val deviceId: String,
        val deviceName: String,
        val fingerprint: String,
        val publicKey: ByteArray,
        val alreadyTrusted: Boolean
    ) : DesktopLinkEvent()

    /**
     * Unidad NAL H.264 de la pantalla del ordenador.
     */
    class DisplayChunk(val nal: ByteArray, val width: Int, val height: Int) : DesktopLinkEvent()

    /**
     * El ordenador activó o detuvo el monitor secundario.
     */
    data class DisplayRequested(val config: SecondaryDisplayConfig) : DesktopLinkEvent()

    /**
     * El usuario confirmó en el ordenador que el PIN coincide.
     */
    data object DesktopConfirmed : DesktopLinkEvent()

    /**
     * Texto copiado en el ordenador.
     */
    data class ClipboardFromDesktop(val text: String) : DesktopLinkEvent()

    /**
     * Resolución de notificación ordenada desde el ordenador.
     */
    data class Resolution(val action: NotificationResolutionAction) : DesktopLinkEvent()

    /**
     * Latido del ordenador ya devuelto (eco); cuenta las tramas recibidas.
     */
    data object Heartbeat : DesktopLinkEvent()

    /**
     * El ordenador cerró la conexión o el socket falló.
     */
    data class Closed(val reason: String) : DesktopLinkEvent()

    /**
     * El ordenador activó o detuvo Music Mode desde su panel.
     */
    data class MusicModeRequested(val enabled: Boolean) : DesktopLinkEvent()

    /**
     * El ordenador activó o detuvo la cámara y el micrófono remotos desde su panel.
     */
    data class CameraMicRequested(val cameraEnabled: Boolean, val microphoneEnabled: Boolean, val useBackCamera: Boolean) : DesktopLinkEvent()
}

/**
 * Repositorio (capa Model) del enlace real con el ordenador por TCP. Con el cable USB y `adb reverse` activo en la PC,
 * el teléfono alcanza el servidor de escritorio en `127.0.0.1:47800`.
 */
class AndroidSocketLinkRepository(
    private val rustCore: RustCoreBridgeContract,
    private val host: String = LOOPBACK_HOST,
    private val port: Int = UpiicsaLinkDefaults.TCP_PORT,
    private val identity: DeviceIdentityProvider? = null,
    private val trustedPeers: TrustedPeerRepository? = null
) {

    @Volatile
    private var channel: FrameSocketChannel? = null

    @Volatile
    private var pairing: PhonePairing? = null

    @Volatile
    private var sessionTranscript: ByteArray? = null

    @Volatile
    private var localDeviceName: String = Build.MODEL ?: "Android"

    /**
     * Códecs que el ordenador anunció en esta sesión (H.264 y Opus).
     */
    @Volatile
    var desktopCodecs: ChannelMessage.CodecSupport = ChannelMessage.CodecSupport(h264 = false, opus = false)
        private set

    /**
     * Medio de la conexión vigente.
     */
    @Volatile
    var activeMedium: TransportType = TransportType.USB_CABLE
        private set

    /**
     * Descriptor del ordenador alcanzable por el túnel USB.
     */
    val usbDesktop: RemoteDeviceDescriptor = RemoteDeviceDescriptor(
        deviceId = "pc-adb-reverse",
        deviceName = "Ordenador por cable USB (adb reverse)",
        modelName = "Escritorio UPIICSA-Connect",
        androidSdkVersion = null,
        availableTransports = listOf(TransportType.USB_CABLE),
        preferredTransport = TransportType.USB_CABLE
    )

    /**
     * Abre la conexión TCP y envía el saludo del teléfono; retorna el error legible si no fue posible.
     */
    suspend fun connect(
        direction: ConnectionDirection,
        deviceName: String = Build.MODEL ?: "Android",
        targetHost: String = host,
        targetPort: Int = port,
        medium: TransportType = TransportType.USB_CABLE
    ): String? {
        disconnect()
        desktopCodecs = ChannelMessage.CodecSupport(h264 = false, opus = false)
        activeMedium = medium
        sessionTranscript = null
        localDeviceName = deviceName
        return try {
            val link = FrameSocketChannel.connect(targetHost, targetPort, rustCore, medium)
            channel = link
            link.send(ChannelMessage.HandshakeHello(direction, deviceName, pairingPin = 0))
            val session = PhonePairing()
            pairing = session
            link.send(session.commit())
            null
        } catch (error: IOException) {
            disconnect()
            "No se pudo abrir $targetHost:$targetPort (${error.message ?: error::class.simpleName})"
        }
    }

    /**
     * Flujo de eventos del ordenador; devuelve cada latido como eco para que la PC mida la latencia. Un saludo con otra
     * versión de protocolo cierra el enlace con el motivo correspondiente.
     */
    fun events(): Flow<DesktopLinkEvent> = flow {
        val link = channel
        if (link == null) {
            emit(DesktopLinkEvent.Closed("Sin conexión con el ordenador"))
            return@flow
        }
        var closeReason = "El ordenador cerró la conexión"
        link.incoming().collect { message ->
            when (message) {
                is ChannelMessage.Heartbeat -> {
                    sendQuietly(message)
                    emit(DesktopLinkEvent.Heartbeat)
                }
                is ChannelMessage.HandshakeHello ->
                    if (message.protocolVersion == ChannelMessageCodec.PROTOCOL_VERSION) {
                        emit(DesktopLinkEvent.Hello(message.deviceName, message.pairingPin, message.direction))
                    } else {
                        closeReason = "Versión de protocolo incompatible (ordenador v${message.protocolVersion}, " +
                            "teléfono v${ChannelMessageCodec.PROTOCOL_VERSION}); actualice ambas apps"
                        link.close()
                    }
                is ChannelMessage.ClipboardText ->
                    if (message.origin == ContentOrigin.DESKTOP) emit(DesktopLinkEvent.ClipboardFromDesktop(message.text))
                is ChannelMessage.NotificationReply ->
                    emit(DesktopLinkEvent.Resolution(NotificationResolutionAction.QuickReply(message.notificationId, message.replyText)))
                is ChannelMessage.NotificationMarkRead ->
                    emit(DesktopLinkEvent.Resolution(NotificationResolutionAction.MarkAsRead(message.notificationId)))
                is ChannelMessage.NotificationDismiss ->
                    emit(DesktopLinkEvent.Resolution(NotificationResolutionAction.Dismiss(message.notificationId)))
                is ChannelMessage.PairingKey -> {
                    val result = pairing?.onDesktopKey(message)
                    pairing = null
                    if (result == null) {
                        closeReason = "Emparejamiento rechazado: clave del ordenador inválida o inesperada"
                        link.close()
                    } else {
                        sendQuietly(result.first)
                        link.enableEncryption(result.second.keys.phoneCipher())
                        sessionTranscript = result.second.transcript
                        if (identity != null) {
                            sendQuietly(
                                IdentityProofCrypto.buildProof(
                                    identity = identity,
                                    deviceName = localDeviceName,
                                    transcript = result.second.transcript,
                                    role = IdentityRole.PHONE
                                )
                            )
                        }
                        emit(DesktopLinkEvent.Paired(result.second.pin))
                    }
                }
                is ChannelMessage.IdentityProof -> {
                    val transcript = sessionTranscript
                    val verified = if (transcript != null && link.isEncrypted) {
                        IdentityProofCrypto.verifyProof(message, transcript, IdentityRole.DESKTOP)
                    } else {
                        null
                    }
                    if (verified == null) {
                        closeReason = "Identidad del ordenador inválida; posible suplantación"
                        link.close()
                    } else {
                        val alreadyTrusted = trustedPeers?.isTrusted(verified.fingerprint, verified.publicKey) == true
                        if (alreadyTrusted) {
                            sendQuietly(ChannelMessage.PairingConfirm(true))
                        }
                        emit(
                            DesktopLinkEvent.PeerIdentityVerified(
                                deviceId = verified.deviceId,
                                deviceName = verified.deviceName,
                                fingerprint = verified.fingerprint,
                                publicKey = verified.publicKey,
                                alreadyTrusted = alreadyTrusted
                            )
                        )
                    }
                }
                is ChannelMessage.CodecSupport -> desktopCodecs = message
                is ChannelMessage.DisplayVideoChunk -> emit(DesktopLinkEvent.DisplayChunk(message.data, message.width, message.height))
                is ChannelMessage.DisplayCommand -> emit(
                    DesktopLinkEvent.DisplayRequested(
                        SecondaryDisplayConfig(message.enabled, message.width, message.height, message.fps, message.touchReturn)
                    )
                )
                is ChannelMessage.PairingConfirm ->
                    if (message.confirmed && link.isEncrypted) emit(DesktopLinkEvent.DesktopConfirmed)
                is ChannelMessage.MusicModeCommand -> emit(DesktopLinkEvent.MusicModeRequested(message.enabled))
                is ChannelMessage.CameraMicCommand ->
                    emit(DesktopLinkEvent.CameraMicRequested(message.cameraEnabled, message.microphoneEnabled, message.useBackCamera))
                else -> Unit
            }
        }
        channel = null
        emit(DesktopLinkEvent.Closed(closeReason))
    }

    /**
     * Espeja una notificación del teléfono hacia el ordenador.
     */
    suspend fun publishNotification(item: PhoneNotificationItem) {
        sendQuietly(
            ChannelMessage.NotificationPosted(
                notificationId = item.notificationId,
                appName = item.appName,
                packageName = item.packageName,
                senderTitle = item.senderTitle,
                messageBody = item.messageBody,
                supportsInlineReply = item.supportsInlineReply
            )
        )
    }

    /**
     * Envía al ordenador el texto copiado en el teléfono.
     */
    suspend fun publishClipboard(text: String) {
        sendQuietly(ChannelMessage.ClipboardText(ContentOrigin.MOBILE, text))
    }

    /**
     * Comunica al ordenador que el usuario comprobó que el PIN coincide (viaja cifrado).
     */
    suspend fun confirmPairing() {
        sendQuietly(ChannelMessage.PairingConfirm(true))
    }

    /**
     * Envía un mensaje multimedia u orden de servicio; las fallas cierran el enlace y se notifican en [events].
     */
    suspend fun sendMedia(message: ChannelMessage) {
        sendQuietly(message)
    }

    /**
     * Indica si hay una conexión abierta con el ordenador.
     */
    val isConnected: Boolean
        get() = channel?.isOpen == true

    /**
     * Cierra la conexión con el ordenador.
     */
    fun disconnect() {
        channel?.close()
        channel = null
    }

    /**
     * Envía un mensaje ignorando fallas de escritura; el cierre se detecta en [events].
     */
    private suspend fun sendQuietly(message: ChannelMessage) {
        val link = channel ?: return
        try {
            link.send(message)
        } catch (error: IOException) {
            link.close()
        }
    }

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
    }
}
