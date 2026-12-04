package mx.ipn.upiicsa.connect.shared.protocol

import mx.ipn.upiicsa.connect.shared.model.ConnectionDirection
import mx.ipn.upiicsa.connect.shared.model.NotificationResolutionAction

/**
 * Origen de un contenido sincronizado, equivalente a `ContentOrigin` de core-rust/src/protocol.rs.
 */
enum class ContentOrigin(val wireId: Int) {
    DESKTOP(1),
    MOBILE(2)
}

/**
 * Flujo de audio al que pertenece un bloque PCM, equivalente a `AudioStreamKind` de core-rust/src/protocol.rs.
 */
enum class AudioStreamKind(val wireId: Int) {
    MUSIC_MODE(1),
    MICROPHONE(2)
}

/**
 * Mensajes de aplicación tipados que viajan dentro de la carga útil de una trama, equivalentes a `ChannelMessage` en Rust.
 */
sealed class ChannelMessage {
    /**
     * Respuesta rápida en línea a una notificación.
     */
    data class NotificationReply(val notificationId: String, val replyText: String) : ChannelMessage()
    /**
     * Orden de marcar una notificación como leída.
     */
    data class NotificationMarkRead(val notificationId: String) : ChannelMessage()
    /**
     * Orden de descartar una notificación.
     */
    data class NotificationDismiss(val notificationId: String) : ChannelMessage()

    /**
     * Notificación publicada en el teléfono que se espeja hacia el ordenador.
     */
    data class NotificationPosted(
        val notificationId: String,
        val appName: String,
        val packageName: String,
        val senderTitle: String,
        val messageBody: String,
        val supportsInlineReply: Boolean
    ) : ChannelMessage()
    /**
     * Texto del portapapeles compartido con su origen.
     */
    data class ClipboardText(val origin: ContentOrigin, val text: String) : ChannelMessage()
    /**
     * Orden de activar o detener cámara y micrófono remotos.
     */
    data class CameraMicCommand(
        val cameraEnabled: Boolean,
        val microphoneEnabled: Boolean,
        val useBackCamera: Boolean
    ) : ChannelMessage()
    /**
     * Orden de Music Mode con ganancia en milésimas.
     */
    data class MusicModeCommand(val enabled: Boolean, val gainMilli: Int) : ChannelMessage()
    /**
     * Saludo inicial de enlace con dirección, nombre del equipo, PIN y versión del formato de mensajes.
     */
    data class HandshakeHello(
        val direction: ConnectionDirection,
        val deviceName: String,
        val pairingPin: Int,
        val protocolVersion: Int = ChannelMessageCodec.PROTOCOL_VERSION
    ) : ChannelMessage()
    /**
     * Latido periódico con marca de tiempo para medir latencia.
     */
    data class Heartbeat(val timestampMs: Long) : ChannelMessage()

    /**
     * Bloque de audio PCM de 16 bits con signo (little-endian) del teléfono: Music Mode o micrófono remoto.
     */
    class AudioPcmChunk(
        val stream: AudioStreamKind,
        val sequence: Long,
        val sampleRateHz: Int,
        val channels: Int,
        val pcm: ByteArray
    ) : ChannelMessage() {

        /**
         * Igualdad por contenido (incluido el arreglo de muestras).
         */
        override fun equals(other: Any?): Boolean = other is AudioPcmChunk && stream == other.stream &&
            sequence == other.sequence && sampleRateHz == other.sampleRateHz && channels == other.channels &&
            pcm.contentEquals(other.pcm)

        /**
         * Código hash coherente con [equals].
         */
        override fun hashCode(): Int = ((stream.hashCode() * 31 + sequence.hashCode()) * 31 + sampleRateHz) * 31 + pcm.contentHashCode()

        /**
         * Representación breve sin volcar las muestras.
         */
        override fun toString(): String = "AudioPcmChunk($stream, seq=$sequence, ${sampleRateHz}Hz, ${channels}ch, ${pcm.size} B)"
    }

    /**
     * Cuadro de la cámara del teléfono comprimido en JPEG.
     */
    class VideoFrame(val sequence: Long, val width: Int, val height: Int, val jpeg: ByteArray) : ChannelMessage() {

        /**
         * Igualdad por contenido (incluida la imagen).
         */
        override fun equals(other: Any?): Boolean = other is VideoFrame && sequence == other.sequence &&
            width == other.width && height == other.height && jpeg.contentEquals(other.jpeg)

        /**
         * Código hash coherente con [equals].
         */
        override fun hashCode(): Int = ((sequence.hashCode() * 31 + width) * 31 + height) * 31 + jpeg.contentHashCode()

        /**
         * Representación breve sin volcar la imagen.
         */
        override fun toString(): String = "VideoFrame(seq=$sequence, ${width}x$height, ${jpeg.size} B)"
    }

    /**
     * Compromiso del teléfono: SHA-256 de su clave pública y su nonce, enviado antes de conocer la clave del ordenador.
     */
    class PairingCommit(val commitment: ByteArray) : ChannelMessage() {

        /**
         * Igualdad por contenido.
         */
        override fun equals(other: Any?): Boolean = other is PairingCommit && commitment.contentEquals(other.commitment)

        /**
         * Código hash coherente con [equals].
         */
        override fun hashCode(): Int = commitment.contentHashCode()
    }

    /**
     * Clave pública ECDH P-256 (X.509) y nonce aleatorio de un extremo.
     */
    class PairingKey(val publicKey: ByteArray, val nonce: ByteArray) : ChannelMessage() {

        /**
         * Igualdad por contenido.
         */
        override fun equals(other: Any?): Boolean =
            other is PairingKey && publicKey.contentEquals(other.publicKey) && nonce.contentEquals(other.nonce)

        /**
         * Código hash coherente con [equals].
         */
        override fun hashCode(): Int = publicKey.contentHashCode() * 31 + nonce.contentHashCode()
    }

    /**
     * Confirmación del usuario de que el PIN coincide en ambos equipos.
     */
    data class PairingConfirm(val confirmed: Boolean) : ChannelMessage()

    /**
     * Códecs que el ordenador puede recibir; el teléfono usa H.264/Opus solo si se anuncian aquí.
     */
    data class CodecSupport(val h264: Boolean, val opus: Boolean) : ChannelMessage()

    /**
     * Orden de monitor secundario en ambos sentidos: activar o detener el espejo con resolución, tasa y retorno táctil.
     */
    data class DisplayCommand(val enabled: Boolean, val width: Int, val height: Int, val fps: Int, val touchReturn: Boolean) : ChannelMessage()

    /**
     * Unidad NAL H.264 (Annex B, con código de inicio) de la pantalla del ordenador hacia la tablet.
     */
    class DisplayVideoChunk(val sequence: Long, val width: Int, val height: Int, val data: ByteArray) : ChannelMessage() {

        /**
         * Igualdad por contenido.
         */
        override fun equals(other: Any?): Boolean = other is DisplayVideoChunk && sequence == other.sequence &&
            width == other.width && height == other.height && data.contentEquals(other.data)

        /**
         * Código hash coherente con [equals].
         */
        override fun hashCode(): Int = sequence.hashCode() * 31 + data.contentHashCode()

        /**
         * Representación breve sin volcar los datos.
         */
        override fun toString(): String = "DisplayVideoChunk(seq=$sequence, ${width}x$height, ${data.size} B)"
    }

    /**
     * Toque en la tablet: acción (0 presionar, 1 mover, 2 soltar) y coordenadas normalizadas en diezmilésimas (0..10000).
     */
    data class TouchInput(val action: Int, val xTenThousandths: Int, val yTenThousandths: Int) : ChannelMessage()

    /**
     * Unidad de acceso H.264 (Annex B) de la cámara; `rotationDegrees` es el giro horario necesario para verla derecha.
     */
    class EncodedVideoFrame(
        val sequence: Long,
        val keyFrame: Boolean,
        val rotationDegrees: Int,
        val width: Int,
        val height: Int,
        val data: ByteArray
    ) : ChannelMessage() {

        /**
         * Igualdad por contenido.
         */
        override fun equals(other: Any?): Boolean = other is EncodedVideoFrame && sequence == other.sequence &&
            keyFrame == other.keyFrame && rotationDegrees == other.rotationDegrees && width == other.width &&
            height == other.height && data.contentEquals(other.data)

        /**
         * Código hash coherente con [equals].
         */
        override fun hashCode(): Int = (sequence.hashCode() * 31 + rotationDegrees) * 31 + data.contentHashCode()

        /**
         * Representación breve sin volcar los datos.
         */
        override fun toString(): String = "EncodedVideoFrame(seq=$sequence, clave=$keyFrame, ${rotationDegrees}°, ${width}x$height, ${data.size} B)"
    }

    /**
     * Paquete de audio Opus de 20 ms (Music Mode o micrófono).
     */
    class EncodedAudioChunk(
        val stream: AudioStreamKind,
        val sequence: Long,
        val sampleRateHz: Int,
        val channels: Int,
        val data: ByteArray
    ) : ChannelMessage() {

        /**
         * Igualdad por contenido.
         */
        override fun equals(other: Any?): Boolean = other is EncodedAudioChunk && stream == other.stream &&
            sequence == other.sequence && sampleRateHz == other.sampleRateHz && channels == other.channels &&
            data.contentEquals(other.data)

        /**
         * Código hash coherente con [equals].
         */
        override fun hashCode(): Int = (stream.hashCode() * 31 + sequence.hashCode()) * 31 + data.contentHashCode()

        /**
         * Representación breve sin volcar los datos.
         */
        override fun toString(): String = "EncodedAudioChunk($stream, seq=$sequence, ${data.size} B)"
    }

    /**
     * Mensaje cifrado con AES-256-GCM tras el emparejamiento; `ciphertext` ocupa el resto de la carga útil.
     */
    class Sealed(val ciphertext: ByteArray) : ChannelMessage() {

        /**
         * Igualdad por contenido.
         */
        override fun equals(other: Any?): Boolean = other is Sealed && ciphertext.contentEquals(other.ciphertext)

        /**
         * Código hash coherente con [equals].
         */
        override fun hashCode(): Int = ciphertext.contentHashCode()
    }

    /**
     * Prueba de identidad persistente ECDSA (P-256) sobre la transcripción del emparejamiento; viaja cifrada.
     */
    class IdentityProof(
        val deviceId: String,
        val deviceName: String,
        val publicKey: ByteArray,
        val signature: ByteArray
    ) : ChannelMessage() {

        /**
         * Igualdad por contenido.
         */
        override fun equals(other: Any?): Boolean = other is IdentityProof && deviceId == other.deviceId &&
            deviceName == other.deviceName && publicKey.contentEquals(other.publicKey) &&
            signature.contentEquals(other.signature)

        /**
         * Código hash coherente con [equals].
         */
        override fun hashCode(): Int =
            ((deviceId.hashCode() * 31 + deviceName.hashCode()) * 31 + publicKey.contentHashCode()) * 31 +
                signature.contentHashCode()

        /**
         * Representación breve sin volcar claves ni firma.
         */
        override fun toString(): String = "IdentityProof(id=$deviceId, name=$deviceName, pub=${publicKey.size} B)"
    }

    /**
     * Canal lógico por el que debe enviarse el mensaje.
     */
    val channel: ServiceChannel
        get() = when (this) {
            is NotificationReply, is NotificationMarkRead, is NotificationDismiss, is NotificationPosted -> ServiceChannel.NOTIFICATION_RESOLUTION
            is ClipboardText -> ServiceChannel.CLIPBOARD_SYNC
            is CameraMicCommand, is VideoFrame, is EncodedVideoFrame -> ServiceChannel.WEBCAM_MIC_STREAM
            is MusicModeCommand -> ServiceChannel.MUSIC_MODE_AUDIO
            is DisplayCommand, is DisplayVideoChunk, is TouchInput -> ServiceChannel.SECONDARY_DISPLAY_VIDEO
            is AudioPcmChunk -> if (stream == AudioStreamKind.MUSIC_MODE) ServiceChannel.MUSIC_MODE_AUDIO else ServiceChannel.WEBCAM_MIC_STREAM
            is EncodedAudioChunk -> if (stream == AudioStreamKind.MUSIC_MODE) ServiceChannel.MUSIC_MODE_AUDIO else ServiceChannel.WEBCAM_MIC_STREAM
            is HandshakeHello, is Heartbeat, is PairingCommit, is PairingKey, is PairingConfirm, is CodecSupport, is IdentityProof, is Sealed -> ServiceChannel.SESSION_CONTROL
        }

    companion object {
        /**
         * Convierte una acción de resolución de notificación del dominio en su mensaje de protocolo.
         */
        fun fromResolution(action: NotificationResolutionAction): ChannelMessage = when (action) {
            is NotificationResolutionAction.QuickReply -> NotificationReply(action.notificationId, action.replyText)
            is NotificationResolutionAction.MarkAsRead -> NotificationMarkRead(action.notificationId)
            is NotificationResolutionAction.Dismiss -> NotificationDismiss(action.notificationId)
        }
    }
}

/**
 * Tipos de falla al decodificar un mensaje, equivalentes a `ProtocolError` en Rust.
 */
enum class ProtocolErrorKind {
    EMPTY_PAYLOAD,
    UNKNOWN_TAG,
    TRUNCATED,
    TEXT_TOO_LONG,
    INVALID_UTF8,
    INVALID_ENUM_VALUE,
    TRAILING_BYTES
}

/**
 * Excepción lanzada por el códec cuando una carga útil no respeta el formato binario del protocolo.
 */
class ChannelProtocolException(val kind: ProtocolErrorKind) : Exception("Mensaje de protocolo inválido: $kind")

/**
 * Códec binario en Kotlin puro compatible byte a byte con core-rust/src/protocol.rs (textos con prefijo u16 big-endian).
 */
object ChannelMessageCodec {

    /**
     * Versión del formato de mensajes (igual a `PROTOCOL_VERSION` de protocol.rs); ambos extremos deben coincidir.
     */
    const val PROTOCOL_VERSION = 3

    /**
     * Longitud máxima de un bloque binario de audio o video (igual a `MAX_BLOB_BYTES` y al límite de la trama).
     */
    const val MAX_BLOB_BYTES = 4 * 1024 * 1024


    private const val TAG_NOTIFICATION_REPLY = 0x10
    private const val TAG_NOTIFICATION_MARK_READ = 0x11
    private const val TAG_NOTIFICATION_DISMISS = 0x12
    private const val TAG_NOTIFICATION_POSTED = 0x13
    private const val TAG_CLIPBOARD_TEXT = 0x20
    private const val TAG_CAMERA_MIC_COMMAND = 0x30
    private const val TAG_VIDEO_FRAME = 0x31
    private const val TAG_ENCODED_VIDEO_FRAME = 0x32
    private const val TAG_DISPLAY_VIDEO_CHUNK = 0x33
    private const val TAG_DISPLAY_COMMAND = 0x34
    private const val TAG_TOUCH_INPUT = 0x70
    private const val TAG_MUSIC_MODE_COMMAND = 0x40
    private const val TAG_AUDIO_PCM_CHUNK = 0x41
    private const val TAG_ENCODED_AUDIO_CHUNK = 0x42
    private const val TAG_HANDSHAKE_HELLO = 0x50
    private const val TAG_PAIRING_COMMIT = 0x51
    private const val TAG_PAIRING_KEY = 0x52
    private const val TAG_PAIRING_CONFIRM = 0x53
    private const val TAG_CODEC_SUPPORT = 0x54
    private const val TAG_IDENTITY_PROOF = 0x55

    /**
     * Etiqueta de [ChannelMessage.Sealed].
     */
    const val TAG_SEALED = 0x7F

    /**
     * Etiquetas que viajan siempre en claro (saludo, emparejamiento y latidos), incluso con el canal cifrado.
     */
    val PLAINTEXT_TAGS: Set<Int> = setOf(0x50, 0x51, 0x52, 0x60)
    private const val TAG_HEARTBEAT = 0x60
    private const val MAX_TEXT_BYTES = 0xFFFF

    /**
     * Codifica un mensaje en su representación binaria de protocolo.
     */
    fun encode(message: ChannelMessage): ByteArray {
        val out = ByteWriter()
        when (message) {
            is ChannelMessage.NotificationReply -> {
                out.byte(TAG_NOTIFICATION_REPLY)
                out.text(message.notificationId)
                out.text(message.replyText)
            }
            is ChannelMessage.NotificationMarkRead -> {
                out.byte(TAG_NOTIFICATION_MARK_READ)
                out.text(message.notificationId)
            }
            is ChannelMessage.NotificationDismiss -> {
                out.byte(TAG_NOTIFICATION_DISMISS)
                out.text(message.notificationId)
            }
            is ChannelMessage.NotificationPosted -> {
                out.byte(TAG_NOTIFICATION_POSTED)
                out.text(message.notificationId)
                out.text(message.appName)
                out.text(message.packageName)
                out.text(message.senderTitle)
                out.text(message.messageBody)
                out.flag(message.supportsInlineReply)
            }
            is ChannelMessage.ClipboardText -> {
                out.byte(TAG_CLIPBOARD_TEXT)
                out.byte(message.origin.wireId)
                out.text(message.text)
            }
            is ChannelMessage.CameraMicCommand -> {
                out.byte(TAG_CAMERA_MIC_COMMAND)
                out.flag(message.cameraEnabled)
                out.flag(message.microphoneEnabled)
                out.flag(message.useBackCamera)
            }
            is ChannelMessage.MusicModeCommand -> {
                out.byte(TAG_MUSIC_MODE_COMMAND)
                out.flag(message.enabled)
                out.u16(message.gainMilli.coerceIn(0, 0xFFFF))
            }
            is ChannelMessage.HandshakeHello -> {
                out.byte(TAG_HANDSHAKE_HELLO)
                out.byte(if (message.direction == ConnectionDirection.DESKTOP_TO_MOBILE) 1 else 2)
                out.text(message.deviceName)
                out.u32(message.pairingPin.toLong())
                out.u16(message.protocolVersion.coerceIn(0, 0xFFFF))
            }
            is ChannelMessage.Heartbeat -> {
                out.byte(TAG_HEARTBEAT)
                out.u64(message.timestampMs)
            }
            is ChannelMessage.AudioPcmChunk -> {
                out.byte(TAG_AUDIO_PCM_CHUNK)
                out.byte(message.stream.wireId)
                out.u32(message.sequence)
                out.u32(message.sampleRateHz.toLong())
                out.byte(message.channels)
                out.blob(message.pcm)
            }
            is ChannelMessage.VideoFrame -> {
                out.byte(TAG_VIDEO_FRAME)
                out.u32(message.sequence)
                out.u16(message.width.coerceIn(0, 0xFFFF))
                out.u16(message.height.coerceIn(0, 0xFFFF))
                out.blob(message.jpeg)
            }
            is ChannelMessage.PairingCommit -> {
                out.byte(TAG_PAIRING_COMMIT)
                out.blob(message.commitment)
            }
            is ChannelMessage.PairingKey -> {
                out.byte(TAG_PAIRING_KEY)
                out.blob(message.publicKey)
                out.blob(message.nonce)
            }
            is ChannelMessage.PairingConfirm -> {
                out.byte(TAG_PAIRING_CONFIRM)
                out.flag(message.confirmed)
            }
            is ChannelMessage.DisplayCommand -> {
                out.byte(TAG_DISPLAY_COMMAND)
                out.flag(message.enabled)
                out.u16(message.width.coerceIn(0, 0xFFFF))
                out.u16(message.height.coerceIn(0, 0xFFFF))
                out.byte(message.fps.coerceIn(0, 0xFF))
                out.flag(message.touchReturn)
            }
            is ChannelMessage.DisplayVideoChunk -> {
                out.byte(TAG_DISPLAY_VIDEO_CHUNK)
                out.u32(message.sequence)
                out.u16(message.width.coerceIn(0, 0xFFFF))
                out.u16(message.height.coerceIn(0, 0xFFFF))
                out.blob(message.data)
            }
            is ChannelMessage.TouchInput -> {
                out.byte(TAG_TOUCH_INPUT)
                out.byte(message.action)
                out.u16(message.xTenThousandths.coerceIn(0, 10_000))
                out.u16(message.yTenThousandths.coerceIn(0, 10_000))
            }
            is ChannelMessage.CodecSupport -> {
                out.byte(TAG_CODEC_SUPPORT)
                out.flag(message.h264)
                out.flag(message.opus)
            }
            is ChannelMessage.EncodedVideoFrame -> {
                out.byte(TAG_ENCODED_VIDEO_FRAME)
                out.u32(message.sequence)
                out.flag(message.keyFrame)
                out.u16(message.rotationDegrees)
                out.u16(message.width.coerceIn(0, 0xFFFF))
                out.u16(message.height.coerceIn(0, 0xFFFF))
                out.blob(message.data)
            }
            is ChannelMessage.EncodedAudioChunk -> {
                out.byte(TAG_ENCODED_AUDIO_CHUNK)
                out.byte(message.stream.wireId)
                out.u32(message.sequence)
                out.u32(message.sampleRateHz.toLong())
                out.byte(message.channels)
                out.blob(message.data)
            }
            is ChannelMessage.Sealed -> {
                out.byte(TAG_SEALED)
                out.raw(message.ciphertext)
            }
            is ChannelMessage.IdentityProof -> {
                out.byte(TAG_IDENTITY_PROOF)
                out.text(message.deviceId)
                out.text(message.deviceName)
                out.blob(message.publicKey)
                out.blob(message.signature)
            }
        }
        return out.toByteArray()
    }

    /**
     * Decodifica una carga útil binaria; lanza [ChannelProtocolException] si el formato es inválido.
     */
    fun decode(bytes: ByteArray): ChannelMessage {
        if (bytes.isEmpty()) {
            throw ChannelProtocolException(ProtocolErrorKind.EMPTY_PAYLOAD)
        }
        val reader = ByteReader(bytes, start = 1)
        val message = when (bytes[0].toInt() and 0xFF) {
            TAG_NOTIFICATION_REPLY -> ChannelMessage.NotificationReply(reader.text(), reader.text())
            TAG_NOTIFICATION_MARK_READ -> ChannelMessage.NotificationMarkRead(reader.text())
            TAG_NOTIFICATION_DISMISS -> ChannelMessage.NotificationDismiss(reader.text())
            TAG_NOTIFICATION_POSTED -> ChannelMessage.NotificationPosted(
                reader.text(), reader.text(), reader.text(), reader.text(), reader.text(), reader.flag()
            )
            TAG_CLIPBOARD_TEXT -> {
                val origin = when (reader.u8()) {
                    1 -> ContentOrigin.DESKTOP
                    2 -> ContentOrigin.MOBILE
                    else -> throw ChannelProtocolException(ProtocolErrorKind.INVALID_ENUM_VALUE)
                }
                ChannelMessage.ClipboardText(origin, reader.text())
            }
            TAG_CAMERA_MIC_COMMAND -> ChannelMessage.CameraMicCommand(reader.flag(), reader.flag(), reader.flag())
            TAG_MUSIC_MODE_COMMAND -> ChannelMessage.MusicModeCommand(reader.flag(), reader.u16())
            TAG_HANDSHAKE_HELLO -> {
                val direction = when (reader.u8()) {
                    1 -> ConnectionDirection.DESKTOP_TO_MOBILE
                    2 -> ConnectionDirection.MOBILE_TO_DESKTOP
                    else -> throw ChannelProtocolException(ProtocolErrorKind.INVALID_ENUM_VALUE)
                }
                ChannelMessage.HandshakeHello(direction, reader.text(), reader.u32().toInt(), reader.u16())
            }
            TAG_HEARTBEAT -> ChannelMessage.Heartbeat(reader.u64())
            TAG_AUDIO_PCM_CHUNK -> {
                val streamId = reader.u8()
                val stream = AudioStreamKind.entries.firstOrNull { it.wireId == streamId }
                    ?: throw ChannelProtocolException(ProtocolErrorKind.INVALID_ENUM_VALUE)
                val sequence = reader.u32()
                val sampleRate = reader.u32().toInt()
                val channels = reader.u8().takeIf { it == 1 || it == 2 }
                    ?: throw ChannelProtocolException(ProtocolErrorKind.INVALID_ENUM_VALUE)
                ChannelMessage.AudioPcmChunk(stream, sequence, sampleRate, channels, reader.blob())
            }
            TAG_VIDEO_FRAME -> ChannelMessage.VideoFrame(reader.u32(), reader.u16(), reader.u16(), reader.blob())
            TAG_PAIRING_COMMIT -> ChannelMessage.PairingCommit(reader.blob())
            TAG_PAIRING_KEY -> ChannelMessage.PairingKey(reader.blob(), reader.blob())
            TAG_PAIRING_CONFIRM -> ChannelMessage.PairingConfirm(reader.flag())
            TAG_CODEC_SUPPORT -> ChannelMessage.CodecSupport(reader.flag(), reader.flag())
            TAG_DISPLAY_COMMAND -> ChannelMessage.DisplayCommand(reader.flag(), reader.u16(), reader.u16(), reader.u8(), reader.flag())
            TAG_DISPLAY_VIDEO_CHUNK -> ChannelMessage.DisplayVideoChunk(reader.u32(), reader.u16(), reader.u16(), reader.blob())
            TAG_TOUCH_INPUT -> {
                val action = reader.u8().takeIf { it in 0..2 } ?: throw ChannelProtocolException(ProtocolErrorKind.INVALID_ENUM_VALUE)
                val x = reader.u16()
                val y = reader.u16()
                if (x > 10_000 || y > 10_000) {
                    throw ChannelProtocolException(ProtocolErrorKind.INVALID_ENUM_VALUE)
                }
                ChannelMessage.TouchInput(action, x, y)
            }
            TAG_ENCODED_VIDEO_FRAME -> {
                val sequence = reader.u32()
                val keyFrame = reader.flag()
                val rotation = reader.u16().takeIf { it in setOf(0, 90, 180, 270) }
                    ?: throw ChannelProtocolException(ProtocolErrorKind.INVALID_ENUM_VALUE)
                ChannelMessage.EncodedVideoFrame(sequence, keyFrame, rotation, reader.u16(), reader.u16(), reader.blob())
            }
            TAG_ENCODED_AUDIO_CHUNK -> {
                val streamId = reader.u8()
                val stream = AudioStreamKind.entries.firstOrNull { it.wireId == streamId }
                    ?: throw ChannelProtocolException(ProtocolErrorKind.INVALID_ENUM_VALUE)
                val sequence = reader.u32()
                val sampleRate = reader.u32().toInt()
                val channels = reader.u8().takeIf { it == 1 || it == 2 }
                    ?: throw ChannelProtocolException(ProtocolErrorKind.INVALID_ENUM_VALUE)
                ChannelMessage.EncodedAudioChunk(stream, sequence, sampleRate, channels, reader.blob())
            }
            TAG_SEALED -> ChannelMessage.Sealed(reader.rest())
            TAG_IDENTITY_PROOF -> ChannelMessage.IdentityProof(reader.text(), reader.text(), reader.blob(), reader.blob())
            else -> throw ChannelProtocolException(ProtocolErrorKind.UNKNOWN_TAG)
        }
        reader.finish()
        return message
    }

    /**
     * Variante tolerante de [decode] que devuelve `null` ante cualquier carga útil inválida.
     */
    fun decodeOrNull(bytes: ByteArray): ChannelMessage? = try {
        decode(bytes)
    } catch (error: ChannelProtocolException) {
        null
    }

    /**
     * Acumulador de bytes en orden big-endian.
     */
    private class ByteWriter {
        private var buffer = ByteArray(64)
        private var size = 0

        /**
         * Garantiza espacio para `extra` bytes duplicando la capacidad (sin cajas por byte, apto para audio y video).
         */
        private fun ensure(extra: Int) {
            if (size + extra > buffer.size) {
                buffer = buffer.copyOf(maxOf(buffer.size * 2, size + extra))
            }
        }

        /**
         * Agrega un byte sin signo.
         */
        fun byte(value: Int) {
            ensure(1)
            buffer[size++] = value.toByte()
        }

        /**
         * Agrega bytes sin prefijo.
         */
        fun raw(values: ByteArray) {
            ensure(values.size)
            values.copyInto(buffer, size)
            size += values.size
        }

        /**
         * Agrega un bloque binario precedido por su longitud u32.
         */
        fun blob(values: ByteArray) {
            if (values.size > MAX_BLOB_BYTES) {
                throw ChannelProtocolException(ProtocolErrorKind.TEXT_TOO_LONG)
            }
            u32(values.size.toLong())
            raw(values)
        }

        /**
         * Agrega un booleano como 0 o 1.
         */
        fun flag(value: Boolean) = byte(if (value) 1 else 0)

        /**
         * Agrega un entero u16 big-endian.
         */
        fun u16(value: Int) {
            byte(value shr 8 and 0xFF)
            byte(value and 0xFF)
        }

        /**
         * Agrega un entero u32 big-endian.
         */
        fun u32(value: Long) {
            for (shift in intArrayOf(24, 16, 8, 0)) {
                byte((value shr shift and 0xFF).toInt())
            }
        }

        /**
         * Agrega un entero u64 big-endian.
         */
        fun u64(value: Long) {
            for (shift in 56 downTo 0 step 8) {
                byte((value ushr shift and 0xFF).toInt())
            }
        }

        /**
         * Agrega un texto UTF-8 precedido por su longitud u16.
         */
        fun text(value: String) {
            val encoded = value.encodeToByteArray()
            if (encoded.size > MAX_TEXT_BYTES) {
                throw ChannelProtocolException(ProtocolErrorKind.TEXT_TOO_LONG)
            }
            u16(encoded.size)
            raw(encoded)
        }

        /**
         * Devuelve el contenido acumulado.
         */
        fun toByteArray(): ByteArray = buffer.copyOf(size)
    }

    /**
     * Lector secuencial con verificación de límites.
     */
    private class ByteReader(private val bytes: ByteArray, start: Int) {
        private var position = start

        /**
         * Lee un byte sin signo o reporta truncamiento.
         */
        fun u8(): Int {
            if (position >= bytes.size) {
                throw ChannelProtocolException(ProtocolErrorKind.TRUNCATED)
            }
            return bytes[position++].toInt() and 0xFF
        }

        /**
         * Lee un booleano estricto (0 o 1).
         */
        fun flag(): Boolean = when (u8()) {
            0 -> false
            1 -> true
            else -> throw ChannelProtocolException(ProtocolErrorKind.INVALID_ENUM_VALUE)
        }

        /**
         * Lee un entero u16 big-endian.
         */
        fun u16(): Int = (u8() shl 8) or u8()

        /**
         * Lee un entero u32 big-endian como Long sin signo.
         */
        fun u32(): Long = (u16().toLong() shl 16) or u16().toLong()

        /**
         * Lee un entero u64 big-endian.
         */
        fun u64(): Long = (u32() shl 32) or u32()

        /**
         * Lee un texto UTF-8 prefijado por longitud u16 validando su codificación.
         */
        fun text(): String {
            val length = u16()
            if (position + length > bytes.size) {
                throw ChannelProtocolException(ProtocolErrorKind.TRUNCATED)
            }
            val raw = bytes.copyOfRange(position, position + length)
            position += length
            return try {
                raw.decodeToString(throwOnInvalidSequence = true)
            } catch (error: CharacterCodingException) {
                throw ChannelProtocolException(ProtocolErrorKind.INVALID_UTF8)
            }
        }

        /**
         * Consume los bytes restantes.
         */
        fun rest(): ByteArray = bytes.copyOfRange(position, bytes.size).also { position = bytes.size }

        /**
         * Lee un bloque binario prefijado por longitud u32 sin exceder [MAX_BLOB_BYTES].
         */
        fun blob(): ByteArray {
            val length = u32()
            if (length > MAX_BLOB_BYTES) {
                throw ChannelProtocolException(ProtocolErrorKind.TEXT_TOO_LONG)
            }
            if (position + length > bytes.size) {
                throw ChannelProtocolException(ProtocolErrorKind.TRUNCATED)
            }
            val raw = bytes.copyOfRange(position, position + length.toInt())
            position += length.toInt()
            return raw
        }

        /**
         * Verifica que no queden bytes sin consumir.
         */
        fun finish() {
            if (position != bytes.size) {
                throw ChannelProtocolException(ProtocolErrorKind.TRAILING_BYTES)
            }
        }
    }
}
