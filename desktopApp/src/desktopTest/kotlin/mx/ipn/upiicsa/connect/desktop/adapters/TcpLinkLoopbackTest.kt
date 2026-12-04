package mx.ipn.upiicsa.connect.desktop.adapters

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mx.ipn.upiicsa.connect.desktop.adapters.audio.OpusDecoderFactory
import mx.ipn.upiicsa.connect.desktop.adapters.audio.OpusPacketDecoder
import mx.ipn.upiicsa.connect.desktop.adapters.process.ProcessResult
import mx.ipn.upiicsa.connect.desktop.adapters.transport.tcp.AdbDeviceBridge
import mx.ipn.upiicsa.connect.desktop.adapters.transport.tcp.SocketPhoneEventStreamAdapter
import mx.ipn.upiicsa.connect.desktop.adapters.transport.tcp.TcpLinkSession
import mx.ipn.upiicsa.connect.desktop.adapters.transport.tcp.TcpLinkTransportAdapter
import mx.ipn.upiicsa.connect.desktop.application.DesktopConnectionService
import mx.ipn.upiicsa.connect.desktop.domain.DesktopSessionAggregate
import mx.ipn.upiicsa.connect.desktop.ports.outbound.DesktopIdentityOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsAudioSinkOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsClipboardOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsNotificationOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsVirtualCameraMicOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsVirtualDisplayOutboundPort
import mx.ipn.upiicsa.connect.shared.link.DeviceIdentityProvider
import mx.ipn.upiicsa.connect.shared.link.FrameSocketChannel
import mx.ipn.upiicsa.connect.shared.link.IdentityProofCrypto
import mx.ipn.upiicsa.connect.shared.link.IdentityRole
import mx.ipn.upiicsa.connect.shared.link.InMemoryDeviceIdentity
import mx.ipn.upiicsa.connect.shared.link.InMemoryTrustedPeerStore
import mx.ipn.upiicsa.connect.shared.link.PhonePairing
import mx.ipn.upiicsa.connect.shared.link.TrustedPeerRepository
import mx.ipn.upiicsa.connect.shared.model.ConnectionDirection
import mx.ipn.upiicsa.connect.shared.model.ConnectionStatus
import mx.ipn.upiicsa.connect.shared.model.NotificationResolutionAction
import mx.ipn.upiicsa.connect.shared.model.PhoneNotificationItem
import mx.ipn.upiicsa.connect.shared.model.RemoteDeviceDescriptor
import mx.ipn.upiicsa.connect.shared.model.SecondaryDisplayConfig
import mx.ipn.upiicsa.connect.shared.model.TransportType
import mx.ipn.upiicsa.connect.shared.protocol.AudioStreamKind
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import mx.ipn.upiicsa.connect.shared.protocol.PcmConversions
import mx.ipn.upiicsa.connect.shared.protocol.ContentOrigin
import mx.ipn.upiicsa.connect.shared.protocol.DummyRustCoreBridge
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Prueba extremo a extremo del enlace real por TCP en bucle local: el servicio de escritorio con sus adaptadores reales
 * y un cliente JVM que actúa como la app Android usando el mismo `FrameSocketChannel` compartido.
 */
class TcpLinkLoopbackTest {

    /**
     * Puertos del sistema operativo en memoria para observar lo que el servicio publica.
     */
    private class InMemoryOs : OsNotificationOutboundPort, OsClipboardOutboundPort, OsVirtualDisplayOutboundPort,
        OsVirtualCameraMicOutboundPort, OsAudioSinkOutboundPort {
        val published = mutableListOf<PhoneNotificationItem>()

        @Volatile
        var clipboard = ""
        val videoFrames = java.util.concurrent.CopyOnWriteArrayList<ByteArray>()
        val micSamples = java.util.concurrent.CopyOnWriteArrayList<Short>()
        val musicSamples = java.util.concurrent.CopyOnWriteArrayList<Short>()

        /**
         * Registra la notificación espejada.
         */
        override suspend fun publishPhoneNotification(item: PhoneNotificationItem) {
            published += item
        }

        /**
         * Sin efecto en la prueba.
         */
        override suspend fun dispatchResolutionFeedback(action: NotificationResolutionAction) = Unit

        /**
         * Guarda el texto escrito en el portapapeles simulado.
         */
        override suspend fun writeClipboardText(text: String) {
            clipboard = text
        }

        /**
         * Devuelve el texto del portapapeles simulado.
         */
        override suspend fun readClipboardText(): String = clipboard

        /**
         * Sin efecto en la prueba.
         */
        override suspend fun startVirtualDisplay(config: SecondaryDisplayConfig): Boolean = true

        /**
         * Sin efecto en la prueba.
         */
        override suspend fun stopVirtualDisplay() = Unit

        /**
         * Cuadro vacío.
         */
        override suspend fun captureCurrentFrame(): ByteArray = ByteArray(0)

        /**
         * Sin efecto en la prueba.
         */
        override suspend fun enableVirtualDevices(enableCamera: Boolean, enableMicrophone: Boolean): Boolean = true

        /**
         * Registra el cuadro de cámara recibido.
         */
        override suspend fun pushVideoFrame(frameBytes: ByteArray) {
            videoFrames += frameBytes
        }

        /**
         * Registra las muestras del micrófono recibidas.
         */
        override suspend fun pushMicAudio(pcmSamples: ShortArray) {
            micSamples += pcmSamples.toList()
        }

        /**
         * Sin efecto en la prueba.
         */
        override suspend fun openMusicModeSink(sampleRateHz: Int): Boolean = true

        /**
         * Registra las muestras de Music Mode reproducidas.
         */
        override suspend fun writePcmSamples(samples: ShortArray) {
            musicSamples += samples.toList()
        }

        /**
         * Sin efecto en la prueba.
         */
        override suspend fun closeMusicModeSink() = Unit
    }

    private val core = DummyRustCoreBridge()
    private val session = TcpLinkSession(core, requestedPort = 0)
    private val os = InMemoryOs()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val service = DesktopConnectionService(
        aggregate = DesktopSessionAggregate(),
        rustCore = core,
        transportPort = TcpLinkTransportAdapter(
            session,
            AdbDeviceBridge(runner = { _, _, _ -> ProcessResult(0, "List of devices attached\n", "") }),
            acceptTimeoutMs = 5_000
        ),
        notificationPort = os,
        clipboardPort = os,
        virtualDisplayPort = os,
        virtualCameraMicPort = os,
        audioSinkPort = os,
        phoneEventPort = SocketPhoneEventStreamAdapter(session, heartbeatIntervalMs = 100, heartbeatTimeoutMs = 2_000),
        localDeviceId = "pc-loopback"
    )

    /**
     * Libera el servidor y las corrutinas de la prueba.
     */
    @AfterTest
    fun liberar() {
        scope.cancel()
        session.close()
    }

    /**
     * Recorre saludo, PIN, latidos, notificación entrante, respuesta, portapapeles en ambos sentidos y cierre del enlace.
     */
    @Test
    fun enlaceRealCompletoEnBucleLocal() = runBlocking {
        withTimeout(20_000) {
            val port = session.listen()
            scope.launch { service.runPhoneEventLoop() }

            val desktopConnect = scope.async {
                service.connectToDevice(TELEFONO_LOOPBACK, TransportType.USB_CABLE, ConnectionDirection.MOBILE_TO_DESKTOP)
            }
            val phone = connectPhone(port)
            val fromDesktop = Channel<ChannelMessage>(Channel.UNLIMITED)
            scope.launch {
                phone.incoming().collect { message ->
                    if (message is ChannelMessage.Heartbeat) {
                        phone.send(message)
                    } else if (message !is ChannelMessage.CodecSupport) {
                        fromDesktop.send(message)
                    }
                }
            }

            val connected = desktopConnect.await()
            assertEquals(ConnectionStatus.CONNECTED, connected.status)
            val hello = fromDesktop.receive() as ChannelMessage.HandshakeHello
            assertEquals(connected.pairingPin, hello.pairingPin)

            phone.send(ChannelMessage.NotificationPosted("n-1", "WhatsApp", "com.whatsapp", "Equipo", "¿Listos?", true))
            service.sessionState.first { state -> state.notifications.any { it.notificationId == "n-1" } }
            assertEquals("Equipo", os.published.single().senderTitle)

            service.resolveNotification(NotificationResolutionAction.QuickReply("n-1", "Sí, en 5 min"))
            assertEquals(ChannelMessage.NotificationReply("n-1", "Sí, en 5 min"), fromDesktop.receive())

            phone.send(ChannelMessage.ClipboardText(ContentOrigin.MOBILE, "Texto desde el teléfono"))
            service.sessionState.first { it.sharedClipboardText == "Texto desde el teléfono" }
            assertEquals("Texto desde el teléfono", os.clipboard)

            service.pushClipboardText("Texto desde la PC")
            assertEquals(ChannelMessage.ClipboardText(ContentOrigin.DESKTOP, "Texto desde la PC"), fromDesktop.receive())

            service.sessionState.first { it.linkTelemetry.framesReceived >= 3 }

            phone.close()
            val closed = service.sessionState.first { it.status == ConnectionStatus.DISCONNECTED }
            assertTrue(closed.activityLog.any { it.message.startsWith("Enlace cerrado") })
        }
    }

    /**
     * Verifica que Music Mode, la cámara y el micrófono activados en el teléfono lleguen a los puertos del escritorio.
     */
    @Test
    fun mediosDelTelefonoLleganAlEscritorio() = runBlocking {
        withTimeout(20_000) {
            val port = session.listen()
            scope.launch { service.runPhoneEventLoop() }
            val desktopConnect = scope.async {
                service.connectToDevice(TELEFONO_LOOPBACK, TransportType.USB_CABLE, ConnectionDirection.MOBILE_TO_DESKTOP)
            }
            val phone = connectPhone(port)
            scope.launch { phone.incoming().collect { message -> if (message is ChannelMessage.Heartbeat) phone.send(message) } }
            assertEquals(ConnectionStatus.CONNECTED, desktopConnect.await().status)

            phone.send(ChannelMessage.MusicModeCommand(enabled = true, gainMilli = 1000))
            service.sessionState.first { it.featureToggles.musicMode.enabled }
            phone.send(ChannelMessage.AudioPcmChunk(AudioStreamKind.MUSIC_MODE, 1, 48_000, 1, PcmConversions.shortsToLittleEndian(shortArrayOf(100, -100, 2000))))
            service.sessionState.first { it.mediaTelemetry.musicLevel > 0f }
            assertEquals(listOf<Short>(115, -115, 2300), os.musicSamples.toList(), "Ganancia DSP por omisión de 1.15x")

            phone.send(ChannelMessage.CameraMicCommand(cameraEnabled = true, microphoneEnabled = true, useBackCamera = false))
            service.sessionState.first { it.featureToggles.remoteCameraMic.cameraEnabled }
            phone.send(ChannelMessage.VideoFrame(1, 640, 480, byteArrayOf(-1, -40, -1, -39)))
            phone.send(ChannelMessage.AudioPcmChunk(AudioStreamKind.MICROPHONE, 1, 48_000, 1, PcmConversions.shortsToLittleEndian(shortArrayOf(7, 8))))
            service.sessionState.first { it.mediaTelemetry.cameraFramesReceived == 1L && it.mediaTelemetry.microphoneLevel > 0f }
            assertTrue(os.videoFrames.single().contentEquals(byteArrayOf(-1, -40, -1, -39)))
            assertEquals(listOf<Short>(7, 8), os.micSamples.toList())

            phone.send(ChannelMessage.MusicModeCommand(enabled = false, gainMilli = 1000))
            service.sessionState.first { !it.featureToggles.musicMode.enabled }
            phone.close()
        }
    }

    /**
     * Verifica el emparejamiento ECDH extremo a extremo: el escritorio sustituye el PIN provisional por el código SAS.
     */
    @Test
    fun emparejamientoEcdhVerificaElPin() = runBlocking {
        withTimeout(20_000) {
            val port = session.listen()
            scope.launch { service.runPhoneEventLoop() }
            val desktopConnect = scope.async {
                service.connectToDevice(TELEFONO_LOOPBACK, TransportType.USB_CABLE, ConnectionDirection.MOBILE_TO_DESKTOP)
            }
            val phone = connectPhone(port)
            val pairing = PhonePairing()
            val phonePin = CompletableDeferred<Int>()
            scope.launch {
                phone.incoming().collect { message ->
                    when (message) {
                        is ChannelMessage.Heartbeat -> phone.send(message)
                        is ChannelMessage.PairingKey -> {
                            val (ownKey, outcome) = assertNotNull(pairing.onDesktopKey(message))
                            phone.send(ownKey)
                            phone.enableEncryption(outcome.keys.phoneCipher())
                            phonePin.complete(outcome.pin)
                        }
                        else -> Unit
                    }
                }
            }
            assertEquals(ConnectionStatus.CONNECTED, desktopConnect.await().status)
            assertFalse(service.sessionState.value.pairingVerified)
            phone.send(pairing.commit())
            val verified = service.sessionState.first { it.pairingVerified }
            assertEquals(phonePin.await(), verified.pairingPin)
            phone.send(ChannelMessage.PairingConfirm(true))
            service.confirmPairing()
            val confirmed = service.sessionState.first { it.pairingConfirmedByPhone }
            assertTrue(confirmed.pairingConfirmedHere && confirmed.userDataAllowed)
            phone.send(ChannelMessage.ClipboardText(ContentOrigin.MOBILE, "cifrado de extremo a extremo"))
            service.sessionState.first { it.sharedClipboardText == "cifrado de extremo a extremo" }
            phone.close()
        }
    }

    /**
     * Verifica que un teléfono con otra versión de protocolo sea desconectado con un motivo legible.
     */
    @Test
    fun saludoConOtraVersionDeProtocoloCierraElEnlace() = runBlocking {
        withTimeout(20_000) {
            val port = session.listen()
            scope.launch { service.runPhoneEventLoop() }
            val desktopConnect = scope.async {
                service.connectToDevice(TELEFONO_LOOPBACK, TransportType.USB_CABLE, ConnectionDirection.MOBILE_TO_DESKTOP)
            }
            val phone = connectPhone(port)
            phone.send(ChannelMessage.HandshakeHello(ConnectionDirection.MOBILE_TO_DESKTOP, "Teléfono antiguo", 0, protocolVersion = 99))
            assertEquals(ConnectionStatus.CONNECTED, desktopConnect.await().status)

            val closed = service.sessionState.first { it.status == ConnectionStatus.DISCONNECTED }
            assertTrue(closed.activityLog.any { it.message.contains("Versión de protocolo incompatible (teléfono v99") })
            phone.close()
        }
    }

    /**
     * Verifica la autenticación de identidad persistente: la primera vez guarda el teléfono al confirmar el PIN y la
     * segunda sesión se confirma automáticamente sin intervención del usuario.
     */
    @Test
    fun identidadPersistenteAutenticaYReconectaAutomaticamente(): Unit = runBlocking {
        val desktopIdentity = InMemoryDeviceIdentity.generate("pc")
        val trustedStore = InMemoryTrustedPeerStore()
        val identityPort = object : DesktopIdentityOutboundPort {
            override fun localIdentity(): DeviceIdentityProvider = desktopIdentity
            override fun trustedPeers(): TrustedPeerRepository = trustedStore
        }
        val phoneIdentity = InMemoryDeviceIdentity.generate("android")
        val idSession = TcpLinkSession(core, requestedPort = 0)
        val idService = DesktopConnectionService(
            aggregate = DesktopSessionAggregate(),
            rustCore = core,
            transportPort = TcpLinkTransportAdapter(idSession, AdbDeviceBridge(runner = { _, _, _ -> null })),
            notificationPort = os,
            clipboardPort = os,
            virtualDisplayPort = os,
            virtualCameraMicPort = os,
            audioSinkPort = os,
            phoneEventPort = SocketPhoneEventStreamAdapter(idSession, identityPort = identityPort),
            localDeviceId = desktopIdentity.deviceId,
            identityPort = identityPort
        )
        val idScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            withTimeout(20_000) {
                val port = idSession.listen()
                idScope.launch { idService.runPhoneEventLoop() }

                val connect1 = idScope.async {
                    idService.connectToDevice(TELEFONO_LOOPBACK, TransportType.USB_CABLE, ConnectionDirection.MOBILE_TO_DESKTOP)
                }
                val phone1 = connectPhone(port)
                val pairing1 = PhonePairing()
                idScope.launch {
                    phone1.incoming().collect { message ->
                        when (message) {
                            is ChannelMessage.Heartbeat -> phone1.send(message)
                            is ChannelMessage.PairingKey -> {
                                val (ownKey, outcome) = assertNotNull(pairing1.onDesktopKey(message))
                                phone1.send(ownKey)
                                phone1.enableEncryption(outcome.keys.phoneCipher())
                                phone1.send(IdentityProofCrypto.buildProof(phoneIdentity, "Pixel Test", outcome.transcript, IdentityRole.PHONE))
                            }
                            else -> Unit
                        }
                    }
                }
                assertEquals(ConnectionStatus.CONNECTED, connect1.await().status)
                phone1.send(pairing1.commit())
                idService.sessionState.first { it.peerFingerprintShort != null }
                assertFalse(idService.sessionState.value.peerTrusted)

                phone1.send(ChannelMessage.PairingConfirm(true))
                idService.confirmPairing()
                val trustedState = idService.sessionState.first { it.peerTrusted }
                assertTrue(trustedStore.isTrusted(phoneIdentity.fingerprint, phoneIdentity.publicKeyEncoded))
                assertTrue(trustedState.userDataAllowed)
                phone1.close()
                idService.sessionState.first { it.status == ConnectionStatus.DISCONNECTED }

                val connect2 = idScope.async {
                    idService.connectToDevice(TELEFONO_LOOPBACK, TransportType.USB_CABLE, ConnectionDirection.MOBILE_TO_DESKTOP)
                }
                val phone2 = connectPhone(port)
                val pairing2 = PhonePairing()
                val autoConfirmed = CompletableDeferred<Boolean>()
                idScope.launch {
                    phone2.incoming().collect { message ->
                        when (message) {
                            is ChannelMessage.Heartbeat -> phone2.send(message)
                            is ChannelMessage.PairingKey -> {
                                val (ownKey, outcome) = assertNotNull(pairing2.onDesktopKey(message))
                                phone2.send(ownKey)
                                phone2.enableEncryption(outcome.keys.phoneCipher())
                                phone2.send(IdentityProofCrypto.buildProof(phoneIdentity, "Pixel Test", outcome.transcript, IdentityRole.PHONE))
                            }
                            is ChannelMessage.PairingConfirm -> if (message.confirmed) autoConfirmed.complete(true)
                            else -> Unit
                        }
                    }
                }
                assertEquals(ConnectionStatus.CONNECTED, connect2.await().status)
                phone2.send(pairing2.commit())
                val reconnected = idService.sessionState.first { it.peerTrusted }
                assertTrue(reconnected.pairingConfirmedHere && reconnected.pairingConfirmedByPhone)
                assertTrue(autoConfirmed.await())
                phone2.close()
            }
        } finally {
            idScope.cancel()
            idSession.close()
        }
    }

    /**
     * Verifica que sin teléfono la conexión falle tras el tiempo de espera en lugar de bloquearse.
     */
    @Test
    fun conexionSinTelefonoFallaPorTiempo() = runBlocking {
        val fastTransport = TcpLinkTransportAdapter(
            session,
            AdbDeviceBridge(runner = { _, _, _ -> null }),
            acceptTimeoutMs = 300
        )
        withTimeout(5_000) {
            val accepted = fastTransport.connect(TELEFONO_LOOPBACK, TransportType.USB_CABLE, ConnectionDirection.MOBILE_TO_DESKTOP)
            assertEquals(false, accepted)
        }
    }

    /**
     * Regresión P0: al cancelar el flujo de eventos del teléfono se cierran los decodificadores nativos abiertos.
     */
    @Test
    fun cancelarEventosCierraDecodificadoresOpus() = runBlocking {
        var decoderCloses = 0
        val received = CompletableDeferred<Boolean>()
        val opusSession = TcpLinkSession(core)
        val adapter = SocketPhoneEventStreamAdapter(
            session = opusSession,
            opusDecoders = OpusDecoderFactory { _, _ ->
                object : OpusPacketDecoder {
                    override fun decode(packet: ByteArray): ShortArray = shortArrayOf(12, -12)
                    override fun close() {
                        decoderCloses++
                    }
                }
            }
        )
        try {
            withTimeout(10_000) {
                val port = opusSession.listen()
                val waiting = async(Dispatchers.IO) { opusSession.awaitPhone(TransportType.USB_CABLE, 5_000) }
                val phone = connectPhone(port)
                assertNotNull(waiting.await())
                val collector = launch {
                    adapter.events(TELEFONO_LOOPBACK, TransportType.USB_CABLE).collect { event ->
                        if (event is mx.ipn.upiicsa.connect.desktop.domain.PhoneEvent.MusicPcmBlock) {
                            received.complete(true)
                        }
                    }
                }
                phone.send(ChannelMessage.EncodedAudioChunk(AudioStreamKind.MUSIC_MODE, 1L, 48_000, 1, byteArrayOf(1, 2, 3)))
                assertTrue(received.await())
                collector.cancel()
                collector.join()
                assertEquals(1, decoderCloses)
                phone.close()
            }
        } finally {
            opusSession.close()
        }
    }

    /**
     * Conecta el cliente que actúa como teléfono reintentando mientras el servidor empieza a aceptar.
     */
    private suspend fun connectPhone(port: Int): FrameSocketChannel {
        repeat(50) {
            try {
                return FrameSocketChannel.connect("127.0.0.1", port, core, TransportType.USB_CABLE)
            } catch (error: IOException) {
                delay(50)
            }
        }
        error("El servidor de escritorio no aceptó la conexión")
    }

    private companion object {
        val TELEFONO_LOOPBACK = RemoteDeviceDescriptor(
            deviceId = "loopback-telefono",
            deviceName = "Teléfono de prueba (loopback)",
            modelName = "JVM",
            androidSdkVersion = null,
            availableTransports = listOf(TransportType.USB_CABLE),
            preferredTransport = TransportType.USB_CABLE
        )
    }
}
