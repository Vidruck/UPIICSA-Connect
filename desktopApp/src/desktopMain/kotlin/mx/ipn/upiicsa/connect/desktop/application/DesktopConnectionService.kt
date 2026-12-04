package mx.ipn.upiicsa.connect.desktop.application

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import mx.ipn.upiicsa.connect.desktop.domain.DesktopSessionAggregate
import mx.ipn.upiicsa.connect.desktop.domain.DesktopSessionState
import mx.ipn.upiicsa.connect.desktop.domain.PhoneEvent
import mx.ipn.upiicsa.connect.desktop.ports.inbound.CoreRuntimeInfo
import mx.ipn.upiicsa.connect.desktop.ports.inbound.DesktopUseCases
import mx.ipn.upiicsa.connect.desktop.ports.inbound.LinkModeInfo
import mx.ipn.upiicsa.connect.desktop.ports.outbound.DesktopIdentityOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.DesktopPreferencesOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.DeviceTransportOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsAudioSinkOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsClipboardOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsNotificationOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsVirtualCameraMicOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.OsVirtualDisplayOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.PhoneEventStreamOutboundPort
import mx.ipn.upiicsa.connect.shared.model.ActivityCategory
import mx.ipn.upiicsa.connect.shared.model.ConnectionDirection
import mx.ipn.upiicsa.connect.shared.model.ConnectionStatus
import mx.ipn.upiicsa.connect.shared.model.NotificationResolutionAction
import mx.ipn.upiicsa.connect.shared.model.PhoneNotificationItem
import mx.ipn.upiicsa.connect.shared.model.RemoteDeviceDescriptor
import mx.ipn.upiicsa.connect.shared.model.SecondaryDisplayConfig
import mx.ipn.upiicsa.connect.shared.model.TransportType
import mx.ipn.upiicsa.connect.shared.model.TrustedPeerInfo
import mx.ipn.upiicsa.connect.shared.link.IdentityProofCrypto
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessageCodec
import mx.ipn.upiicsa.connect.shared.protocol.ContentOrigin
import mx.ipn.upiicsa.connect.shared.protocol.RustCoreBridgeContract
import mx.ipn.upiicsa.connect.shared.protocol.ServiceChannel
import mx.ipn.upiicsa.connect.shared.util.DisplayFormatters
import kotlin.math.roundToInt

/**
 * Servicio de aplicación hexagonal que orquesta los casos de uso de escritorio mediante puertos segregados sin acoplarse al S.O.
 */
class DesktopConnectionService(
    private val aggregate: DesktopSessionAggregate,
    private val rustCore: RustCoreBridgeContract,
    private val transportPort: DeviceTransportOutboundPort,
    private val notificationPort: OsNotificationOutboundPort,
    private val clipboardPort: OsClipboardOutboundPort,
    private val virtualDisplayPort: OsVirtualDisplayOutboundPort,
    private val virtualCameraMicPort: OsVirtualCameraMicOutboundPort,
    private val audioSinkPort: OsAudioSinkOutboundPort,
    private val phoneEventPort: PhoneEventStreamOutboundPort,
    private val localDeviceId: String = "pc-upiicsa-escritorio",
    private val linkMode: LinkModeInfo = LinkModeInfo(),
    private val preferencesPort: DesktopPreferencesOutboundPort? = null,
    private val identityPort: DesktopIdentityOutboundPort? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val clipboardPollIntervalMs: Long = 1_000L
) : DesktopUseCases {

    private val mutex = Mutex()
    private val mutableSessionState = MutableStateFlow(aggregate.snapshot())
    private val mutableCameraPreviewJpeg = MutableStateFlow<ByteArray?>(null)

    override val sessionState: StateFlow<DesktopSessionState> = mutableSessionState.asStateFlow()
    override val cameraPreviewJpeg: StateFlow<ByteArray?> = mutableCameraPreviewJpeg.asStateFlow()

    @Volatile
    private var lastClipboardFromPhone: String? = null

    @Volatile
    private var connectAttempt = 0

    @Volatile
    private var pendingPeerIdentity: PhoneEvent.PeerIdentityVerified? = null

    private var lastPreviewUpdateMs = 0L
    private var pendingDisplayFrames = 0L

    /**
     * Describe el núcleo nativo inyectado (binario Rust vía JNA o simulación Kotlin).
     */
    override fun coreRuntimeInfo(): CoreRuntimeInfo =
        CoreRuntimeInfo(
            version = rustCore.coreVersion(),
            nativeBacked = rustCore.isNativeBacked,
            linkModeLabel = linkMode.label,
            linkMode = linkMode,
            realLinkPreferred = preferencesPort?.isRealLinkPreferred() ?: linkMode.realActive,
            wifiAllowed = preferencesPort?.isWifiLinkAllowed() ?: linkMode.wifiActive,
            localFingerprintShort = identityPort?.localIdentity()?.shortFingerprint.orEmpty(),
            trustedPeers = identityPort?.trustedPeers()?.listTrusted().orEmpty()
        )

    /**
     * Olvida un teléfono de confianza por su huella criptográfica y devuelve el estado actualizado.
     */
    override fun revokeTrustedPeer(fingerprint: String): CoreRuntimeInfo {
        identityPort?.trustedPeers()?.revoke(fingerprint)
        return coreRuntimeInfo()
    }

    /**
     * Guarda el permiso de conexiones por Wi-Fi.
     */
    override fun setWifiLinkAllowed(enabled: Boolean): CoreRuntimeInfo {
        preferencesPort?.setWifiLinkAllowed(enabled)
        return coreRuntimeInfo()
    }

    /**
     * Persiste la preferencia de enlace para el próximo arranque y retorna la información actualizada.
     */
    override fun setRealLinkPreferred(enabled: Boolean): CoreRuntimeInfo {
        preferencesPort?.setRealLinkPreferred(enabled)
        return coreRuntimeInfo()
    }

    /**
     * Consulta los dispositivos disponibles ordenando primero los accesibles por cable USB.
     */
    override suspend fun discoverAvailableDevices(): List<RemoteDeviceDescriptor> {
        mutate { beginDiscovery() }
        val devices = transportPort.discoverDevices().sortedBy { it.preferredTransport.priorityRank }
        mutate {
            finishDiscovery(devices.size)
            log(clock(), ActivityCategory.CONNECTION, "Búsqueda completada: ${devices.size} dispositivo(s)")
        }
        return devices
    }

    /**
     * Negocia el mejor medio mediante el núcleo Rust, deriva el PIN de emparejamiento y abre la sesión con el dispositivo.
     */
    override suspend fun connectToDevice(
        device: RemoteDeviceDescriptor,
        preferredTransport: TransportType?,
        direction: ConnectionDirection
    ): DesktopSessionState {
        val chosenTransport = preferredTransport?.takeIf { device.availableTransports.contains(it) }
            ?: rustCore.selectBestTransport(
                usbAvailable = device.availableTransports.contains(TransportType.USB_CABLE),
                wifiAvailable = device.availableTransports.contains(TransportType.WIFI_LAN),
                bluetoothAvailable = device.availableTransports.contains(TransportType.BLUETOOTH)
            )
            ?: TransportType.USB_CABLE

        val attempt = synchronized(this) { ++connectAttempt }
        pendingPeerIdentity = null
        mutableCameraPreviewJpeg.value = null
        mutate { markConnecting("Esperando a ${device.deviceName} por ${chosenTransport.shortLabel}…") }
        if (!transportPort.connect(device, chosenTransport, direction)) {
            if (attempt != connectAttempt) {
                // [DECISIÓN TÉCNICA]: Un intento más reciente reemplazó a este; su resultado decide el estado.
                return aggregate.snapshot()
            }
            return mutate {
                reportFailure("No fue posible enlazar con ${device.deviceName}")
                log(clock(), ActivityCategory.CONNECTION, "Falla al enlazar ${device.deviceName}")
            }
        }
        val pin = rustCore.derivePairingPin(localDeviceId, device.deviceId, clock() / PIN_ROTATION_MS)
        val state = mutate {
            establishConnection(
                device, chosenTransport, direction, pin,
                requiresPinConfirmation = linkMode.realActive && chosenTransport == TransportType.WIFI_LAN
            )
            log(
                clock(),
                ActivityCategory.CONNECTION,
                "Enlace ${direction.displayLabel} con ${device.deviceName} vía ${chosenTransport.shortLabel} " +
                    "(PIN ${DisplayFormatters.pairingPin(pin)})"
            )
        }
        sendMessage(ChannelMessage.HandshakeHello(direction, "UPIICSA-Connect Escritorio", pin))
        return state
    }

    /**
     * Detiene todos los flujos activos de periféricos virtuales y cierra el canal físico.
     */
    override suspend fun disconnect(): DesktopSessionState {
        virtualDisplayPort.stopVirtualDisplay()
        virtualCameraMicPort.enableVirtualDevices(enableCamera = false, enableMicrophone = false)
        audioSinkPort.closeMusicModeSink()
        transportPort.disconnect()
        pendingPeerIdentity = null
        mutableCameraPreviewJpeg.value = null
        return mutate {
            terminateConnection()
            log(clock(), ActivityCategory.CONNECTION, "Sesión finalizada y periféricos virtuales liberados")
        }
    }

    /**
     * Publica en el sistema operativo anfitrión las notificaciones espejadas desde Android.
     */
    override suspend fun syncIncomingNotifications(items: List<PhoneNotificationItem>): DesktopSessionState {
        for (item in items) {
            if (!item.isResolved) {
                notificationPort.publishPhoneNotification(item)
            }
        }
        return mutate { upsertNotifications(items) }
    }

    /**
     * Registra la confirmación del PIN en el ordenador y la envía al teléfono por el canal cifrado.
     */
    override suspend fun confirmPairing(): DesktopSessionState {
        sendMessage(ChannelMessage.PairingConfirm(true))
        val updated = mutate {
            confirmPairingBy(here = true)
            log(clock(), ActivityCategory.CONNECTION, "PIN confirmado en el ordenador")
        }
        return persistTrustedPeerIfConfirmed(updated)
    }

    /**
     * Ejecuta la resolución de una notificación móvil desde la PC y la envía por el transporte prioritario.
     */
    override suspend fun resolveNotification(action: NotificationResolutionAction): DesktopSessionState {
        notificationPort.dispatchResolutionFeedback(action)
        sendMessage(ChannelMessage.fromResolution(action))
        val (targetId, summary) = when (action) {
            is NotificationResolutionAction.QuickReply -> action.notificationId to "Respondida: \"${action.replyText}\""
            is NotificationResolutionAction.MarkAsRead -> action.notificationId to "Marcada como leída"
            is NotificationResolutionAction.Dismiss -> action.notificationId to "Descartada desde PC"
        }
        return mutate {
            markNotificationResolved(targetId, summary)
            log(clock(), ActivityCategory.NOTIFICATION, summary)
        }
    }

    /**
     * Activa o pausa el espejo automático de notificaciones del teléfono.
     */
    override suspend fun setNotificationMirroring(enabled: Boolean): DesktopSessionState = mutate {
        updateFeatures { it.copy(syncNotifications = enabled) }
        log(clock(), ActivityCategory.NOTIFICATION, if (enabled) "Espejo de notificaciones activo" else "Espejo de notificaciones pausado")
    }

    /**
     * Sincroniza texto hacia el portapapeles del sistema operativo anfitrión y hacia Android.
     */
    override suspend fun pushClipboardText(text: String): DesktopSessionState {
        if (text.isBlank()) {
            return aggregate.snapshot()
        }
        clipboardPort.writeClipboardText(text)
        sendMessage(ChannelMessage.ClipboardText(ContentOrigin.DESKTOP, text))
        return mutate {
            updateClipboard(text, fromMobile = false, epochMillis = clock())
            log(clock(), ActivityCategory.CLIPBOARD, "Texto enviado al teléfono (${text.length} caracteres)")
        }
    }

    /**
     * Obtiene el contenido actual del portapapeles nativo del equipo de escritorio.
     */
    override suspend fun pullOsClipboardText(): String {
        return clipboardPort.readClipboardText()
    }

    /**
     * Activa o pausa la sincronización automática del portapapeles.
     */
    override suspend fun setClipboardSync(enabled: Boolean): DesktopSessionState = mutate {
        updateFeatures { it.copy(syncClipboard = enabled) }
        log(clock(), ActivityCategory.CLIPBOARD, if (enabled) "Portapapeles compartido activo" else "Portapapeles compartido pausado")
    }

    /**
     * Configura el monitor virtual secundario y envía un cuadro inicial de comprobación cuando está activo.
     */
    override suspend fun toggleSecondaryDisplay(config: SecondaryDisplayConfig): DesktopSessionState =
        applySecondaryDisplay(config, notifyPhone = true)

    /**
     * Inicia o detiene el monitor secundario y, si `notifyPhone`, envía la orden a la tablet.
     */
    private suspend fun applySecondaryDisplay(config: SecondaryDisplayConfig, notifyPhone: Boolean): DesktopSessionState {
        val ready = if (config.enabled) {
            virtualDisplayPort.startVirtualDisplay(config).also { started ->
                if (started && !linkMode.realActive) {
                    transportPort.sendChannelPayload(ServiceChannel.SECONDARY_DISPLAY_VIDEO, virtualDisplayPort.captureCurrentFrame())
                }
            }
        } else {
            virtualDisplayPort.stopVirtualDisplay()
            true
        }
        if (!ready) {
            return mutate { log(clock(), ActivityCategory.DISPLAY, "No se pudo capturar la pantalla (requiere X11 o Windows con ffmpeg)") }
        }
        if (notifyPhone) {
            sendMessage(ChannelMessage.DisplayCommand(config.enabled, config.widthPx, config.heightPx, config.targetFps, config.touchInputReturnEnabled))
        }
        return mutate {
            updateFeatures { it.copy(secondaryDisplay = config) }
            log(
                clock(),
                ActivityCategory.DISPLAY,
                if (config.enabled) {
                    "Monitor secundario ${config.widthPx}×${config.heightPx} @ ${config.targetFps} fps"
                } else {
                    "Monitor secundario desactivado"
                }
            )
        }
    }

    /**
     * Activa o desactiva la cámara y micrófono virtuales del portátil alimentados por el móvil.
     */
    override suspend fun toggleVirtualCameraAndMic(
        enableCamera: Boolean,
        enableMicrophone: Boolean,
        useBackCamera: Boolean
    ): DesktopSessionState = applyCameraAndMic(enableCamera, enableMicrophone, useBackCamera, notifyPhone = true)

    /**
     * Abre o cierra los dispositivos virtuales y actualiza la sesión; `notifyPhone` es falso cuando la orden vino del
     * propio teléfono (evita el eco).
     */
    private suspend fun applyCameraAndMic(
        enableCamera: Boolean,
        enableMicrophone: Boolean,
        useBackCamera: Boolean,
        notifyPhone: Boolean
    ): DesktopSessionState {
        virtualCameraMicPort.enableVirtualDevices(enableCamera, enableMicrophone)
        if (notifyPhone) {
            sendMessage(ChannelMessage.CameraMicCommand(enableCamera, enableMicrophone, useBackCamera))
        }
        return mutate {
            updateFeatures { toggles ->
                toggles.copy(
                    remoteCameraMic = toggles.remoteCameraMic.copy(
                        cameraEnabled = enableCamera,
                        microphoneEnabled = enableMicrophone,
                        useBackCamera = useBackCamera,
                        resolutionLabel = if (linkMode.realActive) REAL_CAMERA_LABEL else toggles.remoteCameraMic.resolutionLabel
                    )
                )
            }
            if (!enableCamera) {
                mutableCameraPreviewJpeg.value = null
            }
            if (!enableMicrophone) {
                updateMediaTelemetry { it.copy(microphoneLevel = 0f) }
            }
            log(
                clock(),
                ActivityCategory.MEDIA,
                "Cámara ${if (enableCamera) "activa" else "apagada"} · Micrófono ${if (enableMicrophone) "activo" else "apagado"}"
            )
        }
    }

    /**
     * Habilita Music Mode abriendo la tarjeta de sonido del PC; los bloques PCM llegan después por el flujo del teléfono.
     */
    override suspend fun toggleMusicMode(
        enabled: Boolean,
        gainBoostFactor: Float,
        trackTitle: String
    ): DesktopSessionState = applyMusicMode(enabled, gainBoostFactor, trackTitle, notifyPhone = true)

    /**
     * Abre o cierra la tarjeta de sonido y actualiza la sesión; `notifyPhone` es falso cuando la orden vino del teléfono.
     */
    private suspend fun applyMusicMode(
        enabled: Boolean,
        gainBoostFactor: Float,
        trackTitle: String,
        notifyPhone: Boolean
    ): DesktopSessionState {
        val wasEnabled = aggregate.snapshot().featureToggles.musicMode.enabled
        if (enabled && !wasEnabled) {
            audioSinkPort.openMusicModeSink(sampleRateHz = MUSIC_SAMPLE_RATE_HZ)
        } else if (!enabled) {
            audioSinkPort.closeMusicModeSink()
        }
        if (notifyPhone) {
            sendMessage(ChannelMessage.MusicModeCommand(enabled, (gainBoostFactor * 1000).roundToInt()))
        }
        return mutate {
            updateFeatures { toggles ->
                toggles.copy(
                    musicMode = toggles.musicMode.copy(
                        enabled = enabled,
                        gainBoostFactor = gainBoostFactor,
                        activeTrackTitle = trackTitle
                    )
                )
            }
            if (!enabled) {
                updateMediaTelemetry { it.copy(musicLevel = 0f) }
            }
            log(
                clock(),
                ActivityCategory.MEDIA,
                if (enabled) {
                    "Music Mode activo (ganancia ${DisplayFormatters.decimal(gainBoostFactor)}x)"
                } else {
                    "Music Mode detenido"
                }
            )
        }
    }

    /**
     * Aplica un evento del teléfono respetando los interruptores activos; se ignora si no hay sesión conectada.
     */
    override suspend fun processPhoneEvent(event: PhoneEvent): DesktopSessionState {
        val current = aggregate.snapshot()
        if (current.status != ConnectionStatus.CONNECTED) {
            return current
        }
        val toggles = current.featureToggles
        if (!current.userDataAllowed && event.carriesUserData()) {
            return current
        }
        return when (event) {
            is PhoneEvent.IncomingNotification -> {
                if (!toggles.syncNotifications) {
                    return current
                }
                notificationPort.publishPhoneNotification(event.item)
                mutate {
                    addIncomingNotification(event.item)
                    log(clock(), ActivityCategory.NOTIFICATION, "${event.item.appName}: ${event.item.senderTitle}")
                }
            }
            is PhoneEvent.ClipboardFromPhone -> {
                if (!toggles.syncClipboard) {
                    return current
                }
                lastClipboardFromPhone = event.text
                clipboardPort.writeClipboardText(event.text)
                mutate {
                    updateClipboard(event.text, fromMobile = true, epochMillis = clock())
                    log(clock(), ActivityCategory.CLIPBOARD, "Texto recibido del teléfono (${event.text.length} caracteres)")
                }
            }
            is PhoneEvent.MusicPcmBlock -> {
                if (!toggles.musicMode.enabled) {
                    return mutate { updateMediaTelemetry { it.copy(musicLevel = 0f) } }
                }
                val metrics = rustCore.processMusicModePcm(event.samples, toggles.musicMode.gainBoostFactor)
                audioSinkPort.writePcmSamples(event.samples)
                mutate {
                    if (toggles.musicMode.activeTrackTitle != event.trackTitle) {
                        updateFeatures { it.copy(musicMode = it.musicMode.copy(activeTrackTitle = event.trackTitle)) }
                    }
                    updateMediaTelemetry { it.copy(musicLevel = metrics.peakNormalized.coerceIn(0f, 1f)) }
                }
            }
            is PhoneEvent.MicrophonePcmBlock -> {
                if (!toggles.remoteCameraMic.microphoneEnabled) {
                    return current
                }
                virtualCameraMicPort.pushMicAudio(event.samples)
                mutate { updateMediaTelemetry { it.copy(microphoneLevel = event.level.coerceIn(0f, 1f)) } }
            }
            is PhoneEvent.CameraFrame -> {
                if (!toggles.remoteCameraMic.cameraEnabled) {
                    return current
                }
                virtualCameraMicPort.pushVideoFrame(event.encodedFrame)
                val now = clock()
                if (isJpegFrame(event.encodedFrame) && now - lastPreviewUpdateMs >= PREVIEW_MIN_INTERVAL_MS) {
                    lastPreviewUpdateMs = now
                    mutableCameraPreviewJpeg.value = event.encodedFrame
                }
                mutate {
                    updateLinkTelemetry { it.copy(framesReceived = it.framesReceived + 1) }
                    updateMediaTelemetry { it.copy(cameraFramesReceived = it.cameraFramesReceived + 1) }
                }
            }
            is PhoneEvent.CameraH264Frame -> {
                if (!toggles.remoteCameraMic.cameraEnabled) {
                    return current
                }
                virtualCameraMicPort.pushH264Frame(event.data, event.keyFrame, event.rotationDegrees)
                mutate {
                    updateLinkTelemetry { it.copy(framesReceived = it.framesReceived + 1) }
                    updateMediaTelemetry { it.copy(cameraFramesReceived = it.cameraFramesReceived + 1) }
                }
            }
            is PhoneEvent.DisplayVsync -> {
                if (!toggles.secondaryDisplay.enabled) {
                    return current
                }
                val frame = virtualDisplayPort.captureCurrentFrame()
                transportPort.sendChannelPayload(ServiceChannel.SECONDARY_DISPLAY_VIDEO, frame)
                mutate {
                    updateLinkTelemetry { it.copy(framesSent = it.framesSent + 1) }
                    updateMediaTelemetry { it.copy(displayFramesSent = it.displayFramesSent + 1) }
                }
            }
            is PhoneEvent.LinkClosed -> {
                mutate { log(clock(), ActivityCategory.CONNECTION, "Enlace cerrado: ${event.reason}") }
                val fallback = current.activeDevice?.takeIf { current.activeTransport == TransportType.USB_CABLE }?.let(transportPort::fallbackFor)
                val closed = disconnect()
                if (fallback == null) {
                    closed
                } else {
                    mutate { log(clock(), ActivityCategory.CONNECTION, "Esperando que el teléfono se reconecte por Wi-Fi") }
                    connectToDevice(fallback, TransportType.WIFI_LAN, current.direction)
                }
            }
            is PhoneEvent.PairingVerified -> mutate {
                confirmPairing(event.pin)
                log(clock(), ActivityCategory.CONNECTION, "Emparejamiento ECDH verificado (PIN ${DisplayFormatters.pairingPin(event.pin)})")
            }
            is PhoneEvent.PhoneDisplayChanged ->
                if (toggles.secondaryDisplay.enabled == event.config.enabled) current else applySecondaryDisplay(event.config, notifyPhone = false)
            is PhoneEvent.TouchInput -> {
                if (toggles.secondaryDisplay.enabled && toggles.secondaryDisplay.touchInputReturnEnabled) {
                    virtualDisplayPort.injectPointer(event.action, event.x, event.y)
                }
                current
            }
            is PhoneEvent.PhoneConfirmedPairing -> {
                val updated = mutate {
                    confirmPairingBy(here = false)
                    log(clock(), ActivityCategory.CONNECTION, "PIN confirmado en el teléfono")
                }
                persistTrustedPeerIfConfirmed(updated)
            }
            is PhoneEvent.PeerIdentityVerified -> handlePeerIdentityVerified(event)
            is PhoneEvent.PhoneMusicModeChanged ->
                if (toggles.musicMode.enabled == event.enabled) {
                    current
                } else {
                    applyMusicMode(event.enabled, toggles.musicMode.gainBoostFactor, PHONE_MUSIC_TITLE, notifyPhone = false)
                }
            is PhoneEvent.PhoneCameraMicChanged -> applyCameraAndMic(
                event.cameraEnabled, event.microphoneEnabled, event.useBackCamera, notifyPhone = false
            )
            is PhoneEvent.LinkHeartbeat -> mutate {
                updateLinkTelemetry {
                    it.copy(
                        latencyMs = event.latencyMs,
                        signalQualityPercent = event.signalQualityPercent,
                        framesReceived = it.framesReceived + 1
                    )
                }
            }
        }
    }

    /**
     * Suscribe el flujo de eventos del teléfono a la sesión activa; al cambiar o cerrar la sesión el flujo anterior se cancela.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    override suspend fun runPhoneEventLoop() {
        sessionState
            .map { Triple(it.activeDevice, it.activeTransport, it.sessionEpoch) }
            .distinctUntilChanged()
            .flatMapLatest { (device, transport, _) ->
                if (device == null || transport == null) emptyFlow() else phoneEventPort.events(device, transport)
            }
            .collect { event -> processPhoneEvent(event) }
    }

    /**
     * Vigila el portapapeles del ordenador mientras haya sesión conectada con portapapeles compartido y envía al teléfono
     * cada texto nuevo copiado en la PC (suspende indefinidamente).
     */
    override suspend fun runClipboardWatchLoop() {
        var lastSeen: String? = null
        while (true) {
            delay(clipboardPollIntervalMs)
            val state = aggregate.snapshot()
            if (state.status != ConnectionStatus.CONNECTED || !state.featureToggles.syncClipboard || !state.userDataAllowed) {
                lastSeen = null
                continue
            }
            val text = clipboardPort.readClipboardText()
            // [DECISIÓN TÉCNICA]: La primera lectura de cada sesión solo fija la referencia; lo copiado antes de conectar no se envía al teléfono.
            val changed = lastSeen != null && text != lastSeen
            lastSeen = text
            // [DECISIÓN TÉCNICA]: Se compara con el estado leído después del portapapeles: si el texto acaba de llegar del teléfono, no se devuelve (evita el eco).
            val fresh = aggregate.snapshot()
            if (changed && text.isNotBlank() && text != fresh.sharedClipboardText && text != lastClipboardFromPhone) {
                pushClipboardText(text)
            }
        }
    }

    /**
     * Transmite la pantalla capturada a la tablet mientras el monitor secundario esté activo (suspende indefinidamente).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    override suspend fun runDisplayStreamLoop() {
        var sequence = 0L
        sessionState
            .map { state ->
                state.featureToggles.secondaryDisplay.takeIf { state.status == ConnectionStatus.CONNECTED && it.enabled && state.userDataAllowed }
            }
            .distinctUntilChanged()
            .flatMapLatest { config -> if (config == null) emptyFlow() else virtualDisplayPort.encodedStream(config).map { config to it } }
            .collect { (config, nal) ->
                sendMessage(ChannelMessage.DisplayVideoChunk(sequence++, config.widthPx, config.heightPx, nal))
                val type = if (nal.size > 4) nal[4].toInt() and NAL_TYPE_MASK else 0
                if (type == NAL_SLICE || type == NAL_IDR) {
                    pendingDisplayFrames++
                }
                // [DECISIÓN TÉCNICA]: El contador de cuadros se publica por lotes para no recalcular la interfaz con cada unidad NAL.
                if (pendingDisplayFrames >= DISPLAY_COUNTER_BATCH) {
                    val frames = pendingDisplayFrames
                    pendingDisplayFrames = 0
                    mutate { updateMediaTelemetry { it.copy(displayFramesSent = it.displayFramesSent + frames) } }
                }
            }
    }

    /**
     * Aplica las resoluciones elegidas en la notificación del sistema solo si la notificación sigue pendiente en la sesión.
     */
    override suspend fun runNotificationActionLoop() {
        notificationPort.systemActions().collect { action ->
            val targetId = when (action) {
                is NotificationResolutionAction.QuickReply -> action.notificationId
                is NotificationResolutionAction.MarkAsRead -> action.notificationId
                is NotificationResolutionAction.Dismiss -> action.notificationId
            }
            val pending = aggregate.snapshot().notifications.any { it.notificationId == targetId && !it.isResolved }
            if (pending) {
                resolveNotification(action)
            }
        }
    }

    /**
     * Codifica un mensaje de protocolo, lo envía por su canal lógico y contabiliza la trama si el transporte la acepta.
     */
    private suspend fun sendMessage(message: ChannelMessage) {
        val sent = transportPort.sendChannelPayload(message.channel, ChannelMessageCodec.encode(message))
        if (sent) {
            mutate { updateLinkTelemetry { it.copy(framesSent = it.framesSent + 1) } }
        }
    }

    /**
     * Registra la identidad verificada del teléfono; si ya es de confianza, confirma el emparejamiento sin pedir PIN.
     */
    private suspend fun handlePeerIdentityVerified(event: PhoneEvent.PeerIdentityVerified): DesktopSessionState {
        pendingPeerIdentity = event
        val shortFp = IdentityProofCrypto.formatShortFingerprint(event.fingerprint)
        val updated = mutate {
            markPeerTrusted(shortFp, event.deviceId, autoConfirm = event.alreadyTrusted)
            log(
                clock(),
                ActivityCategory.CONNECTION,
                if (event.alreadyTrusted) {
                    "Equipo de confianza verificado (${event.deviceName} · $shortFp)"
                } else {
                    "Identidad del teléfono verificada ($shortFp)"
                }
            )
        }
        return if (event.alreadyTrusted) updated else persistTrustedPeerIfConfirmed(updated)
    }

    /**
     * Guarda el teléfono en el almacén persistente una vez que ambos extremos confirmaron el PIN SAS.
     */
    private suspend fun persistTrustedPeerIfConfirmed(state: DesktopSessionState): DesktopSessionState {
        val peer = pendingPeerIdentity ?: return state
        val store = identityPort?.trustedPeers() ?: return state
        if (!state.pairingConfirmedHere || !state.pairingConfirmedByPhone || state.peerTrusted) {
            return state
        }
        val saved = store.trust(
            TrustedPeerInfo(
                fingerprint = peer.fingerprint,
                deviceId = peer.deviceId,
                deviceName = state.activeDevice?.deviceName ?: peer.deviceName,
                pairedAtMillis = clock()
            ),
            peer.publicKey
        )
        if (!saved) {
            return state
        }
        val shortFp = IdentityProofCrypto.formatShortFingerprint(peer.fingerprint)
        return mutate {
            markPeerTrusted(shortFp, peer.deviceId, autoConfirm = true)
            log(clock(), ActivityCategory.CONNECTION, "Teléfono guardado como equipo de confianza ($shortFp)")
        }
    }

    /**
     * Comprueba si el arreglo comienza con los bytes SOI de una imagen JPEG.
     */
    private fun isJpegFrame(bytes: ByteArray): Boolean =
        bytes.size > 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()

    /**
     * Aplica una transición sobre el agregado de forma exclusiva y publica el nuevo estado observable.
     */
    private suspend fun mutate(transition: DesktopSessionAggregate.() -> DesktopSessionState): DesktopSessionState =
        mutex.withLock {
            aggregate.transition().also { mutableSessionState.value = it }
        }

    private companion object {
        const val MUSIC_SAMPLE_RATE_HZ = 48_000
        const val REAL_CAMERA_LABEL = "Cámara del teléfono (H.264 1280×720 o JPEG 640×480)"
        const val NAL_TYPE_MASK = 0x1F
        const val NAL_SLICE = 1
        const val NAL_IDR = 5
        const val DISPLAY_COUNTER_BATCH = 15L
        const val PHONE_MUSIC_TITLE = "Audio del teléfono (Music Mode)"
        const val PIN_ROTATION_MS = 30_000L
        const val PREVIEW_MIN_INTERVAL_MS = 80L
    }
}
