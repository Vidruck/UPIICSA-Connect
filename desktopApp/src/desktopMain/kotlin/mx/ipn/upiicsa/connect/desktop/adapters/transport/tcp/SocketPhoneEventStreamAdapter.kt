package mx.ipn.upiicsa.connect.desktop.adapters.transport.tcp

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import mx.ipn.upiicsa.connect.desktop.adapters.audio.OpusDecoderFactory
import mx.ipn.upiicsa.connect.desktop.adapters.audio.OpusPacketDecoder
import mx.ipn.upiicsa.connect.desktop.domain.PhoneEvent
import mx.ipn.upiicsa.connect.desktop.ports.outbound.DesktopIdentityOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.PhoneEventStreamOutboundPort
import mx.ipn.upiicsa.connect.shared.link.DesktopPairing
import mx.ipn.upiicsa.connect.shared.link.IdentityProofCrypto
import mx.ipn.upiicsa.connect.shared.link.IdentityRole
import mx.ipn.upiicsa.connect.shared.link.UpiicsaLinkDefaults
import mx.ipn.upiicsa.connect.shared.model.PhoneNotificationItem
import mx.ipn.upiicsa.connect.shared.model.RemoteDeviceDescriptor
import mx.ipn.upiicsa.connect.shared.model.SecondaryDisplayConfig
import mx.ipn.upiicsa.connect.shared.model.TransportType
import mx.ipn.upiicsa.connect.shared.protocol.AudioStreamKind
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessageCodec
import mx.ipn.upiicsa.connect.shared.protocol.ContentOrigin
import mx.ipn.upiicsa.connect.shared.protocol.PcmConversions
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Convierte los mensajes recibidos por el socket del teléfono en [PhoneEvent] y mantiene el enlace vivo con latidos:
 * el ordenador envía `Heartbeat(t)`, el teléfono lo devuelve y la latencia se estima como la mitad del viaje redondo.
 */
class SocketPhoneEventStreamAdapter(
    private val session: TcpLinkSession,
    private val clock: () -> Long = System::currentTimeMillis,
    private val heartbeatIntervalMs: Long = UpiicsaLinkDefaults.HEARTBEAT_INTERVAL_MS,
    private val heartbeatTimeoutMs: Long = UpiicsaLinkDefaults.HEARTBEAT_TIMEOUT_MS,
    private val opusDecoders: OpusDecoderFactory? = null,
    private val h264Supported: () -> Boolean = { false },
    private val identityPort: DesktopIdentityOutboundPort? = null
) : PhoneEventStreamOutboundPort {

    /**
     * Flujo de eventos del teléfono conectado; emite [PhoneEvent.LinkClosed] al cerrarse el socket, vencer los latidos o
     * recibir un saludo con otra versión de protocolo.
     */
    override fun events(device: RemoteDeviceDescriptor, transport: TransportType): Flow<PhoneEvent> = channelFlow {
        val link = session.activeChannel()
        if (link == null) {
            send(PhoneEvent.LinkClosed("No hay un teléfono conectado al servidor TCP"))
            return@channelFlow
        }
        val pairing = DesktopPairing()
        val decoders = mutableMapOf<AudioStreamKind, OpusPacketDecoder?>()
        var sessionTranscript: ByteArray? = null
        try {
            link.send(ChannelMessage.CodecSupport(h264 = h264Supported(), opus = opusDecoders != null))
        } catch (error: IOException) {
            link.close()
        }
        val lastInbound = AtomicLong(clock())
        val closeReason = AtomicReference("El teléfono cerró la conexión")
        val heartbeats = launch {
            while (isActive) {
                delay(heartbeatIntervalMs)
                if (clock() - lastInbound.get() > heartbeatTimeoutMs) {
                    closeReason.set("Sin latidos del teléfono durante ${heartbeatTimeoutMs / 1000} s")
                    link.close()
                    break
                }
                try {
                    link.send(ChannelMessage.Heartbeat(clock()))
                } catch (error: IOException) {
                    link.close()
                    break
                }
            }
        }
        try {
            link.incoming().collect { message ->
                lastInbound.set(clock())
                if (message is ChannelMessage.HandshakeHello && message.protocolVersion != ChannelMessageCodec.PROTOCOL_VERSION) {
                    closeReason.set(
                        "Versión de protocolo incompatible (teléfono v${message.protocolVersion}, " +
                            "ordenador v${ChannelMessageCodec.PROTOCOL_VERSION}); actualice ambas apps"
                    )
                    link.close()
                } else if (message is ChannelMessage.PairingCommit) {
                    val reply = pairing.onCommit(message)
                    if (reply == null) {
                        closeReason.set("Emparejamiento rechazado: compromiso inválido o repetido")
                        link.close()
                    } else {
                        try {
                            link.send(reply)
                        } catch (error: IOException) {
                            link.close()
                        }
                    }
                } else if (message is ChannelMessage.PairingKey) {
                    val outcome = pairing.onPhoneKey(message)
                    if (outcome == null) {
                        closeReason.set("Emparejamiento rechazado: la clave del teléfono no coincide con su compromiso (posible intermediario)")
                        link.close()
                    } else {
                        sessionTranscript = outcome.transcript
                        link.enableEncryption(outcome.keys.desktopCipher())
                        if (identityPort != null) {
                            try {
                                val proof = IdentityProofCrypto.buildProof(
                                    identity = identityPort.localIdentity(),
                                    deviceName = "UPIICSA-Connect Escritorio",
                                    transcript = outcome.transcript,
                                    role = IdentityRole.DESKTOP
                                )
                                link.send(proof)
                            } catch (error: IOException) {
                                link.close()
                            }
                        }
                        send(PhoneEvent.PairingVerified(outcome.pin))
                    }
                } else if (message is ChannelMessage.IdentityProof) {
                    val transcript = sessionTranscript
                    val verified = if (transcript != null && link.isEncrypted) {
                        IdentityProofCrypto.verifyProof(message, transcript, IdentityRole.PHONE)
                    } else {
                        null
                    }
                    if (verified == null) {
                        closeReason.set("Identidad del teléfono inválida; posible suplantación")
                        link.close()
                    } else {
                        val alreadyTrusted = identityPort?.trustedPeers()?.isTrusted(verified.fingerprint, verified.publicKey) == true
                        if (alreadyTrusted) {
                            try {
                                link.send(ChannelMessage.PairingConfirm(true))
                            } catch (error: IOException) {
                                link.close()
                            }
                        }
                        send(
                            PhoneEvent.PeerIdentityVerified(
                                deviceId = verified.deviceId,
                                deviceName = verified.deviceName,
                                fingerprint = verified.fingerprint,
                                publicKey = verified.publicKey,
                                alreadyTrusted = alreadyTrusted
                            )
                        )
                    }
                } else if (message is ChannelMessage.PairingConfirm) {
                    if (message.confirmed && link.isEncrypted) {
                        send(PhoneEvent.PhoneConfirmedPairing)
                    }
                } else if (message is ChannelMessage.EncodedAudioChunk) {
                    val decoder = decoders.getOrPut(message.stream) { opusDecoders?.create(message.sampleRateHz, message.channels) }
                    decoder?.decode(message.data)?.let { samples -> send(pcmEvent(message.stream, message.sequence, samples)) }
                } else {
                    toPhoneEvent(message)?.let { send(it) }
                }
            }
        } finally {
            heartbeats.cancel()
            decoders.values.forEach { decoder -> runCatching { decoder?.close() } }
            decoders.clear()
            session.closeChannel(link)
        }
        send(PhoneEvent.LinkClosed(closeReason.get()))
    }

    /**
     * Traduce un mensaje de protocolo en el evento de dominio equivalente; `null` para mensajes que el escritorio no consume.
     */
    private fun toPhoneEvent(message: ChannelMessage): PhoneEvent? = when (message) {
        is ChannelMessage.NotificationPosted -> PhoneEvent.IncomingNotification(
            PhoneNotificationItem(
                notificationId = message.notificationId,
                appName = message.appName,
                packageName = message.packageName,
                senderTitle = message.senderTitle,
                messageBody = message.messageBody,
                timestampLabel = TIME_LABEL.format(Instant.ofEpochMilli(clock())),
                supportsInlineReply = message.supportsInlineReply
            )
        )
        is ChannelMessage.ClipboardText ->
            if (message.origin == ContentOrigin.MOBILE) PhoneEvent.ClipboardFromPhone(message.text) else null
        is ChannelMessage.Heartbeat -> {
            val roundTrip = clock() - message.timestampMs
            if (roundTrip in 0..heartbeatTimeoutMs) {
                PhoneEvent.LinkHeartbeat(latencyMs = (roundTrip / 2).toInt(), signalQualityPercent = USB_SIGNAL_QUALITY)
            } else {
                null
            }
        }
        is ChannelMessage.AudioPcmChunk -> pcmEvent(message.stream, message.sequence, PcmConversions.littleEndianToShorts(message.pcm))
        is ChannelMessage.VideoFrame -> PhoneEvent.CameraFrame(message.sequence, message.jpeg)
        is ChannelMessage.EncodedVideoFrame ->
            PhoneEvent.CameraH264Frame(message.sequence, message.data, message.keyFrame, message.rotationDegrees)
        is ChannelMessage.MusicModeCommand -> PhoneEvent.PhoneMusicModeChanged(message.enabled)
        is ChannelMessage.DisplayCommand -> PhoneEvent.PhoneDisplayChanged(
            SecondaryDisplayConfig(message.enabled, message.width, message.height, message.fps, message.touchReturn)
        )
        is ChannelMessage.TouchInput -> PhoneEvent.TouchInput(message.action, message.xTenThousandths / 10_000.0, message.yTenThousandths / 10_000.0)
        is ChannelMessage.CameraMicCommand ->
            PhoneEvent.PhoneCameraMicChanged(message.cameraEnabled, message.microphoneEnabled, message.useBackCamera)
        else -> null
    }

    /**
     * Evento de audio según el flujo (Music Mode o micrófono).
     */
    private fun pcmEvent(stream: AudioStreamKind, sequence: Long, samples: ShortArray): PhoneEvent =
        if (stream == AudioStreamKind.MUSIC_MODE) {
            PhoneEvent.MusicPcmBlock(sequence, samples, PHONE_AUDIO_TITLE)
        } else {
            PhoneEvent.MicrophonePcmBlock(samples, PcmConversions.peakLevel(samples))
        }

    private companion object {
        const val PHONE_AUDIO_TITLE = "Audio del teléfono (Music Mode)"
        const val USB_SIGNAL_QUALITY = 100
        val TIME_LABEL: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    }
}
