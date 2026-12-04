package mx.ipn.upiicsa.connect.desktop.domain

import mx.ipn.upiicsa.connect.shared.model.PhoneNotificationItem
import mx.ipn.upiicsa.connect.shared.model.SecondaryDisplayConfig

/**
 * Eventos entrantes producidos por el teléfono Android conectado y recibidos por el escritorio a través del transporte.
 */
sealed class PhoneEvent {

    /**
     * Nueva notificación capturada en el teléfono para espejarse en el ordenador.
     */
    data class IncomingNotification(val item: PhoneNotificationItem) : PhoneEvent()

    /**
     * Texto copiado en el teléfono que debe aplicarse al portapapeles del ordenador.
     */
    data class ClipboardFromPhone(val text: String) : PhoneEvent()

    /**
     * Bloque PCM de Music Mode capturado en el teléfono junto con el título de la pista en reproducción.
     */
    class MusicPcmBlock(val sequenceId: Long, val samples: ShortArray, val trackTitle: String) : PhoneEvent()

    /**
     * Bloque PCM del micrófono del teléfono para la entrada virtual de videollamadas.
     */
    class MicrophonePcmBlock(val samples: ShortArray, val level: Float) : PhoneEvent()

    /**
     * Cuadro de video codificado de la cámara del teléfono para la webcam virtual.
     */
    class CameraFrame(val frameIndex: Long, val encodedFrame: ByteArray) : PhoneEvent()

    /**
     * Unidad de acceso H.264 de la cámara del teléfono con el giro necesario para verla derecha.
     */
    class CameraH264Frame(val frameIndex: Long, val data: ByteArray, val keyFrame: Boolean, val rotationDegrees: Int) : PhoneEvent()

    /**
     * Latido periódico con métricas de calidad del enlace medidas por el teléfono.
     */
    data class LinkHeartbeat(val latencyMs: Int, val signalQualityPercent: Int) : PhoneEvent()

    /**
     * Señal de sincronía vertical del monitor secundario: el dispositivo está listo para recibir el siguiente cuadro.
     */
    data class DisplayVsync(val frameIndex: Long) : PhoneEvent()

    /**
     * El enlace físico con el teléfono se cerró (desconexión del par o latidos vencidos); la sesión debe finalizar.
     */
    data class LinkClosed(val reason: String) : PhoneEvent()

    /**
     * El emparejamiento ECDH concluyó: `pin` es el código SAS de 6 dígitos que ambos equipos deben mostrar.
     */
    data class PairingVerified(val pin: Int) : PhoneEvent()

    /**
     * El usuario confirmó en el teléfono que el PIN coincide.
     */
    data object PhoneConfirmedPairing : PhoneEvent()

    /**
     * El usuario activó o detuvo el monitor secundario desde la tablet.
     */
    data class PhoneDisplayChanged(val config: SecondaryDisplayConfig) : PhoneEvent()

    /**
     * Toque en la tablet sobre la pantalla compartida (coordenadas normalizadas 0..1).
     */
    data class TouchInput(val action: Int, val x: Double, val y: Double) : PhoneEvent()

    /**
     * Indica si el evento lleva datos del usuario (notificaciones, portapapeles, audio o video), que por Wi-Fi solo se
     * aceptan tras confirmar el PIN en ambos equipos.
     */
    fun carriesUserData(): Boolean = this is IncomingNotification || this is ClipboardFromPhone || this is MusicPcmBlock ||
        this is MicrophonePcmBlock || this is CameraFrame || this is CameraH264Frame || this is TouchInput

    /**
     * El usuario activó o detuvo Music Mode desde el teléfono.
     */
    data class PhoneMusicModeChanged(val enabled: Boolean) : PhoneEvent()

    /**
     * El usuario activó o detuvo la cámara y el micrófono remotos desde el teléfono.
     */
    data class PhoneCameraMicChanged(val cameraEnabled: Boolean, val microphoneEnabled: Boolean, val useBackCamera: Boolean) : PhoneEvent()

    /**
     * Prueba de identidad persistente ECDSA verificada del teléfono conectado.
     */
    class PeerIdentityVerified(
        val deviceId: String,
        val deviceName: String,
        val fingerprint: String,
        val publicKey: ByteArray,
        val alreadyTrusted: Boolean
    ) : PhoneEvent()
}
