package mx.ipn.upiicsa.connect.android.viewmodel

import android.content.Context
import android.content.Intent
import android.os.Build
import android.view.Surface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mx.ipn.upiicsa.connect.android.model.AndroidDeviceRepository
import mx.ipn.upiicsa.connect.android.model.AndroidKeystoreIdentityRepository
import mx.ipn.upiicsa.connect.android.model.AndroidLanDiscoveryRepository
import mx.ipn.upiicsa.connect.android.model.AndroidMediaStreamRepository
import mx.ipn.upiicsa.connect.android.model.AndroidNotificationBridgeRepository
import mx.ipn.upiicsa.connect.android.model.AndroidPairingRepository
import mx.ipn.upiicsa.connect.android.model.AndroidSocketLinkRepository
import mx.ipn.upiicsa.connect.android.model.AndroidSystemClipboardRepository
import mx.ipn.upiicsa.connect.android.model.AndroidSystemNotificationRepository
import mx.ipn.upiicsa.connect.android.model.NotificationBridgeSource
import mx.ipn.upiicsa.connect.android.model.DesktopLinkEvent
import mx.ipn.upiicsa.connect.android.model.LanDesktop
import mx.ipn.upiicsa.connect.android.model.media.AndroidAudioCapture
import mx.ipn.upiicsa.connect.android.model.media.AndroidCameraCapture
import mx.ipn.upiicsa.connect.android.model.media.AndroidDisplayDecoder
import mx.ipn.upiicsa.connect.android.model.media.AndroidH264CameraCapture
import mx.ipn.upiicsa.connect.android.model.media.MediaProjectionHolder
import mx.ipn.upiicsa.connect.android.model.media.RealMediaStreamer
import mx.ipn.upiicsa.connect.android.model.nativecore.AndroidNativeCoreLoader
import mx.ipn.upiicsa.connect.android.model.permissions.AndroidPermissionRepository
import mx.ipn.upiicsa.connect.android.model.permissions.AppPermission
import mx.ipn.upiicsa.connect.android.model.permissions.PermissionChecker
import mx.ipn.upiicsa.connect.android.model.permissions.PermissionPurpose
import mx.ipn.upiicsa.connect.android.model.permissions.PermissionRequest
import mx.ipn.upiicsa.connect.android.model.permissions.PermissionRules
import mx.ipn.upiicsa.connect.android.model.permissions.PermissionStatus
import mx.ipn.upiicsa.connect.android.model.service.AndroidLinkForegroundRepository
import mx.ipn.upiicsa.connect.android.model.service.LinkForegroundController
import mx.ipn.upiicsa.connect.shared.link.DeviceIdentityProvider
import mx.ipn.upiicsa.connect.shared.link.IdentityProofCrypto
import mx.ipn.upiicsa.connect.shared.link.InMemoryDeviceIdentity
import mx.ipn.upiicsa.connect.shared.link.InMemoryTrustedPeerStore
import mx.ipn.upiicsa.connect.shared.link.TrustedPeerRepository
import mx.ipn.upiicsa.connect.shared.link.UpiicsaLinkDefaults
import mx.ipn.upiicsa.connect.shared.model.ActivityCategory
import mx.ipn.upiicsa.connect.shared.model.ActivityLogEntry
import mx.ipn.upiicsa.connect.shared.model.ClipboardHistoryEntry
import mx.ipn.upiicsa.connect.shared.model.ConnectionDirection
import mx.ipn.upiicsa.connect.shared.model.ConnectionStatus
import mx.ipn.upiicsa.connect.shared.model.LinkFeatureToggles
import mx.ipn.upiicsa.connect.shared.model.LinkTelemetry
import mx.ipn.upiicsa.connect.shared.model.NotificationResolutionAction
import mx.ipn.upiicsa.connect.shared.model.PhoneNotificationItem
import mx.ipn.upiicsa.connect.shared.model.RemoteDeviceDescriptor
import mx.ipn.upiicsa.connect.shared.model.SecondaryDisplayConfig
import mx.ipn.upiicsa.connect.shared.model.ThemePreference
import mx.ipn.upiicsa.connect.shared.model.TransportType
import mx.ipn.upiicsa.connect.shared.model.TrustedPeerInfo
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import mx.ipn.upiicsa.connect.shared.util.DisplayFormatters

/**
 * Pestañas de navegación de la app móvil (independientes de iconos o recursos de UI).
 */
enum class AndroidTab(val label: String) {
    ENLACE("Enlace"),
    AVISOS("Avisos"),
    PORTAPAPELES("Portapapeles"),
    MULTIMEDIA("Multimedia"),
    PANTALLA("Pantalla")
}

/**
 * Representa el estado único e inmutable consumido por la vista Compose en el patrón MVVM de Android.
 */
data class AndroidConnectionUiState(
    val status: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val direction: ConnectionDirection = ConnectionDirection.MOBILE_TO_DESKTOP,
    val preferredTransport: TransportType = TransportType.USB_CABLE,
    val themePreference: ThemePreference = ThemePreference.SYSTEM_AUTO,
    val selectedTab: AndroidTab = AndroidTab.ENLACE,
    val availableDesktops: List<RemoteDeviceDescriptor> = emptyList(),
    val isScanning: Boolean = false,
    val connectedDesktop: RemoteDeviceDescriptor? = null,
    val activeTransport: TransportType? = null,
    val pairingPin: Int? = null,
    val pairingVerified: Boolean = false,
    val pairingConfirmedHere: Boolean = false,
    val pairingConfirmedByDesktop: Boolean = false,
    val requiresPinConfirmation: Boolean = false,
    val featureToggles: LinkFeatureToggles = LinkFeatureToggles(),
    val notifications: List<PhoneNotificationItem> = emptyList(),
    val clipboardText: String = "",
    val clipboardHistory: List<ClipboardHistoryEntry> = emptyList(),
    val linkTelemetry: LinkTelemetry = LinkTelemetry(),
    val musicModePeakLevel: Float = 0f,
    val microphoneLevel: Float = 0f,
    val frameTick: Long = 0L,
    val activityLog: List<ActivityLogEntry> = emptyList(),
    val coreEngineLabel: String = "",
    val useRealLink: Boolean = true,
    val localFingerprintShort: String = "",
    val peerTrusted: Boolean = false,
    val peerFingerprintShort: String? = null,
    val trustedPeers: List<TrustedPeerInfo> = emptyList(),
    val notificationAccessGranted: Boolean = false,
    val permissionStatus: Map<AppPermission, PermissionStatus> = emptyMap(),
    val pendingPermissionRequest: PermissionRequest? = null,
    val pendingProjectionRequest: Boolean = false,
    val displayFullscreen: Boolean = false,
    val statusMessage: String = "Listo para enlazar con ordenador Windows o GNU/Linux"
) {
    /**
     * Cantidad de notificaciones que aún no se resuelven desde el ordenador.
     */
    val pendingNotificationCount: Int
        get() = notifications.count { !it.isResolved }

    /**
     * Por Wi-Fi no se envían datos del usuario hasta que ambos equipos confirman el PIN (por USB, `adb` ya está
     * autorizado por el usuario).
     */
    val userDataAllowed: Boolean
        get() = !requiresPinConfirmation || (pairingConfirmedHere && pairingConfirmedByDesktop)

    /**
     * Estado de un permiso para la vista (sin consultar aún: no solicitado).
     */
    fun statusOf(permission: AppPermission): PermissionStatus = permissionStatus[permission] ?: PermissionStatus.NOT_REQUESTED
}

/**
 * ViewModel MVVM que coordina repositorios Android sin contener referencias visuales a Activity o Composables.
 */
class AndroidConnectionViewModel(
    private val deviceRepository: AndroidDeviceRepository,
    private val notificationRepository: NotificationBridgeSource,
    private val mediaStreamRepository: AndroidMediaStreamRepository,
    private val pairingRepository: AndroidPairingRepository,
    private val socketLinkRepository: AndroidSocketLinkRepository,
    private val systemNotificationRepository: AndroidSystemNotificationRepository? = null,
    private val systemClipboardRepository: AndroidSystemClipboardRepository? = null,
    private val permissionChecker: PermissionChecker = PermissionChecker { true },
    private val linkForeground: LinkForegroundController? = null,
    private val realMedia: RealMediaStreamer? = null,
    private val lanDiscovery: AndroidLanDiscoveryRepository? = null,
    private val displayDecoder: AndroidDisplayDecoder? = null,
    private val identityProvider: DeviceIdentityProvider? = null,
    private val trustedPeerRepository: TrustedPeerRepository? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val notificationAccessChecker: (() -> Boolean)? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AndroidConnectionUiState(
            coreEngineLabel = deviceRepository.coreEngineLabel(),
            localFingerprintShort = identityProvider?.shortFingerprint.orEmpty(),
            trustedPeers = trustedPeerRepository?.listTrusted().orEmpty()
        )
    )
    val uiState: StateFlow<AndroidConnectionUiState> = _uiState.asStateFlow()

    private var sessionJobs: List<Job> = emptyList()
    private var notificationMirrorJob: Job? = null
    private var musicJob: Job? = null
    private var microphoneJob: Job? = null
    private var frameJob: Job? = null
    private var lastClipboardFromDesktop: String? = null
    private var pendingPermissionAction: (() -> Unit)? = null
    private var realMusicJob: Job? = null
    private var realCameraJob: Job? = null
    private var lanDiscoveryJob: Job? = null
    private val lanDesktops = mutableMapOf<String, LanDesktop>()
    private val manualDesktops = mutableMapOf<String, LanDesktop>()

    @Volatile
    private var pendingPeerIdentity: DesktopLinkEvent.PeerIdentityVerified? = null

    init {
        refreshPermissions()
        cargarEstadoInicial()
        linkForeground?.let { controller ->
            viewModelScope.launch { controller.disconnectRequests().collect { disconnectDesktop() } }
        }
    }

    /**
     * Retira la notificación de estado cuando la Activity termina definitivamente (el enlace se cierra con el ámbito).
     */
    override fun onCleared() {
        MediaProjectionHolder.clear()
        displayDecoder?.release()
        linkForeground?.stop()
        socketLinkRepository.disconnect()
        super.onCleared()
    }

    /**
     * Ejecuta `action` si los permisos de `purpose` están concedidos; si faltan, deja una solicitud pendiente para que la
     * vista abra el diálogo del sistema y reanuda la acción con [onPermissionsResult].
     */
    private fun withPermissions(purpose: PermissionPurpose, action: () -> Unit) {
        val missing = PermissionRules.missing(purpose, permissionChecker::isGranted)
        if (missing.isEmpty()) {
            action()
            return
        }
        val blocked = missing.filter { _uiState.value.statusOf(it) == PermissionStatus.PERMANENTLY_DENIED }
        if (blocked.isNotEmpty()) {
            if (purpose.required) {
                _uiState.update { state ->
                    state.copy(statusMessage = "Permiso de ${blocked.joinToString { it.label }} bloqueado: concédelo en los ajustes de la app")
                        .withLog(ActivityCategory.SYSTEM, "Función bloqueada por permiso denegado: ${purpose.label}")
                }
            } else {
                action()
            }
            return
        }
        pendingPermissionAction = action
        _uiState.update { it.copy(pendingPermissionRequest = PermissionRequest(purpose, missing)) }
    }

    /**
     * Recibe la respuesta del diálogo de permisos: `shouldShowRationale` distingue la negación simple de la permanente.
     */
    fun onPermissionsResult(granted: Map<AppPermission, Boolean>, shouldShowRationale: Map<AppPermission, Boolean>) {
        val request = _uiState.value.pendingPermissionRequest ?: return
        val statuses = request.permissions.associateWith { permission ->
            PermissionRules.statusAfterResult(granted[permission] == true, shouldShowRationale[permission] == true)
        }
        val allGranted = statuses.values.all { it == PermissionStatus.GRANTED }
        val action = pendingPermissionAction
        pendingPermissionAction = null
        _uiState.update { state ->
            val message = if (allGranted) {
                state.statusMessage
            } else if (request.purpose.required) {
                "Sin permiso de ${statuses.filterValues { it != PermissionStatus.GRANTED }.keys.joinToString { it.label }}: ${request.purpose.label} no se activó"
            } else {
                "Sin permiso de notificaciones: el enlace funciona, pero sin notificación de estado"
            }
            state.copy(
                permissionStatus = state.permissionStatus + statuses,
                pendingPermissionRequest = null,
                statusMessage = message
            ).withLog(ActivityCategory.SYSTEM, if (allGranted) "Permisos concedidos: ${request.purpose.label}" else "Permisos denegados: ${request.purpose.label}")
        }
        if (allGranted || !request.purpose.required) {
            action?.invoke()
        }
    }

    /**
     * Vuelve a pedir los permisos de una función tras una negación simple.
     */
    fun retryPermissions(purpose: PermissionPurpose) {
        withPermissions(purpose) {
            _uiState.update { it.copy(statusMessage = "Permisos de ${purpose.label} concedidos; vuelve a activar la función") }
        }
    }

    /**
     * Sincroniza el estado de los permisos con el sistema (por ejemplo, al volver de los ajustes de la app).
     */
    private fun refreshPermissions() {
        _uiState.update { state ->
            state.copy(permissionStatus = AppPermission.entries.associateWith { permission ->
                when {
                    permissionChecker.isGranted(permission) -> PermissionStatus.GRANTED
                    state.statusOf(permission) == PermissionStatus.GRANTED -> PermissionStatus.NOT_REQUESTED
                    else -> state.statusOf(permission)
                }
            })
        }
    }

    /**
     * Carga los equipos disponibles y las notificaciones activas al iniciar la pantalla móvil.
     */
    fun cargarEstadoInicial() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, status = ConnectionStatus.SEARCHING) }
            val desktops = if (_uiState.value.useRealLink) {
                listOf(socketLinkRepository.usbDesktop) + (lanDesktops.values + manualDesktops.values).map { it.toDescriptor() }
            } else {
                deviceRepository.scanAvailableDesktops()
            }
            val notifs = notificationSource().loadActiveNotifications()
            _uiState.update { state ->
                state.copy(
                    availableDesktops = desktops,
                    notifications = notifs,
                    isScanning = false,
                    status = if (state.connectedDesktop != null) ConnectionStatus.CONNECTED else ConnectionStatus.DISCONNECTED,
                    statusMessage = if (state.connectedDesktop != null) state.statusMessage else "${desktops.size} ordenador(es) disponible(s)"
                )
            }
        }
        refreshLanDiscovery()
    }

    /**
     * Busca ordenadores en la red Wi-Fi mientras el enlace real esté activo y los agrega a la lista.
     */
    private fun refreshLanDiscovery() {
        val discovery = lanDiscovery
        if (!_uiState.value.useRealLink || discovery == null) {
            lanDiscoveryJob?.cancel()
            lanDiscoveryJob = null
            lanDesktops.clear()
            return
        }
        if (lanDiscoveryJob?.isActive == true) {
            return
        }
        lanDiscoveryJob = viewModelScope.launch {
            discovery.desktops().collect { found ->
                lanDesktops.clear()
                found.forEach { lanDesktops[it.toDescriptor().deviceId] = it }
                publishDesktopList()
            }
        }
    }

    /**
     * Publica la lista de ordenadores: USB, encontrados por DNS-SD y agregados a mano.
     */
    private fun publishDesktopList() {
        _uiState.update { state ->
            state.copy(availableDesktops = listOf(socketLinkRepository.usbDesktop) + (lanDesktops.values + manualDesktops.values).map { it.toDescriptor() })
        }
    }

    /**
     * Agrega un ordenador por su IP (y puerto opcional) para conectarse por Wi-Fi cuando el descubrimiento no lo encuentra.
     */
    fun addManualDesktop(address: String) {
        val desktop = LanDesktop.parseManual(address, UpiicsaLinkDefaults.LAN_TCP_PORT)
        if (desktop == null) {
            _uiState.update { it.copy(statusMessage = "Dirección no válida: use una IP como 192.168.1.20 o 192.168.1.20:47801") }
            return
        }
        manualDesktops[desktop.toDescriptor().deviceId] = desktop
        publishDesktopList()
        _uiState.update { state ->
            state.copy(statusMessage = "Ordenador ${desktop.host} agregado; pulse Conectar en la PC sobre «Teléfono por Wi-Fi» y luego aquí")
                .withLog(ActivityCategory.CONNECTION, "Ordenador agregado a mano: ${desktop.host}:${desktop.port}")
        }
    }

    /**
     * Registra que el usuario comprobó que el PIN coincide y lo comunica al ordenador.
     */
    fun confirmPairing() {
        viewModelScope.launch { socketLinkRepository.confirmPairing() }
        _uiState.update { state ->
            state.copy(pairingConfirmedHere = true, statusMessage = if (state.pairingConfirmedByDesktop) "PIN confirmado en ambos equipos" else "Esperando confirmación en el ordenador")
                .withLog(ActivityCategory.CONNECTION, "PIN confirmado en el teléfono")
        }
        persistTrustedPeerIfConfirmed()
    }

    /**
     * Elimina un ordenador de confianza guardado en el teléfono.
     */
    fun revokeTrustedPeer(fingerprint: String) {
        trustedPeerRepository?.revoke(fingerprint)
        _uiState.update { state ->
            state.copy(trustedPeers = trustedPeerRepository?.listTrusted().orEmpty())
                .withLog(ActivityCategory.CONNECTION, "Equipo olvidado de la lista de confianza")
        }
    }

    /**
     * Actualiza permisos y lee cambios recientes del portapapeles al regresar la app a primer plano.
     */
    fun refreshSystemAccess() {
        refreshPermissions()
        val granted = notificationAccessChecker?.invoke() ?: (systemNotificationRepository?.isAccessGranted() == true)
        val state = _uiState.value
        val newlyGranted = granted && !state.notificationAccessGranted
        if (granted != state.notificationAccessGranted) {
            _uiState.update { it.copy(notificationAccessGranted = granted) }
            if (state.useRealLink) {
                if (socketLinkRepository.isConnected && newlyGranted) {
                    // [DECISIÓN TÉCNICA]: Solo se reinicia el espejo de notificaciones; reiniciar todos los flujos cancelaba la lectura del socket (lo que lo cierra) y la nueva lectura sobre el socket cerrado cerraba la app (B-20).
                    restartNotificationMirroring()
                } else if (!socketLinkRepository.isConnected) {
                    cargarEstadoInicial()
                }
            }
        }
        if (state.useRealLink && socketLinkRepository.isConnected && state.featureToggles.syncClipboard) {
            val currentClip = systemClipboardRepository?.read()?.trim().orEmpty()
            if (currentClip.isNotBlank()) {
                viewModelScope.launch { publishPhoneClipboardChange(currentClip) }
            }
        }
    }

    /**
     * Cambia la pestaña visible.
     */
    fun selectTab(tab: AndroidTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    /**
     * Cambia la dirección de emparejamiento entre Móvil -> Ordenador y Ordenador -> Móvil.
     */
    fun setConnectionDirection(direction: ConnectionDirection) {
        _uiState.update { it.copy(direction = direction) }
    }

    /**
     * Establece la preferencia de medio de transporte manteniendo el cable USB como primera opción recomendada.
     */
    fun setPreferredTransport(transport: TransportType) {
        _uiState.update { it.copy(preferredTransport = transport) }
    }

    /**
     * Cambia la preferencia de tema claro, oscuro o automático del sistema.
     */
    fun setThemePreference(preference: ThemePreference) {
        _uiState.update { it.copy(themePreference = preference) }
    }

    /**
     * Alterna entre el ordenador simulado y el enlace real por cable USB (`adb reverse` hacia `127.0.0.1:47800`).
     */
    fun setRealLinkEnabled(enabled: Boolean) {
        if (_uiState.value.connectedDesktop != null) {
            disconnectDesktop()
        }
        _uiState.update { state ->
            state.copy(useRealLink = enabled)
                .withLog(ActivityCategory.CONNECTION, if (enabled) "Modo de enlace real por USB" else "Modo de enlace simulado")
        }
        cargarEstadoInicial()
    }

    /**
     * Conecta el dispositivo Android con el ordenador seleccionado usando el transporte prioritario disponible.
     */
    fun connectToDesktop(desktop: RemoteDeviceDescriptor) {
        if (_uiState.value.useRealLink) {
            withPermissions(PermissionPurpose.STATUS_NOTIFICATION) { connectRealDesktop(desktop) }
            return
        }
        viewModelScope.launch {
            val current = _uiState.value
            _uiState.update { it.copy(status = ConnectionStatus.PAIRING, statusMessage = "Emparejando con ${desktop.deviceName}…") }
            val chosen = deviceRepository.connectToDesktop(
                desktop = desktop,
                requestedTransport = current.preferredTransport,
                direction = current.direction
            )
            val pin = pairingRepository.pairingPinFor(desktop.deviceId)
            _uiState.update { state ->
                state.copy(
                    status = ConnectionStatus.CONNECTED,
                    connectedDesktop = desktop,
                    activeTransport = chosen,
                    pairingPin = pin,
                    statusMessage = "Enlazado a ${desktop.deviceName} vía ${chosen.displayLabel}"
                ).withLog(ActivityCategory.CONNECTION, "Enlace con ${desktop.deviceName} vía ${chosen.shortLabel}")
            }
            startSessionStreams(chosen)
        }
    }

    /**
     * Cierra la sesión actual con el equipo de escritorio y detiene flujos activos.
     */
    fun disconnectDesktop() {
        viewModelScope.launch {
            stopAllStreams()
            linkForeground?.stop()
            socketLinkRepository.disconnect()
            deviceRepository.disconnectDesktop()
            pendingPeerIdentity = null
            _uiState.update { state ->
                state.copy(
                    status = ConnectionStatus.DISCONNECTED,
                    connectedDesktop = null,
                    activeTransport = null,
                    pairingPin = null,
                    pairingVerified = false,
                    pairingConfirmedHere = false,
                    pairingConfirmedByDesktop = false,
                    peerTrusted = false,
                    peerFingerprintShort = null,
                    musicModePeakLevel = 0f,
                    microphoneLevel = 0f,
                    linkTelemetry = LinkTelemetry(),
                    featureToggles = LinkFeatureToggles(),
                    displayFullscreen = false,
                    statusMessage = "Desconectado del ordenador"
                ).withLog(ActivityCategory.CONNECTION, "Sesión finalizada")
            }
        }
    }

    /**
     * Activa o desactiva la sincronización automática de notificaciones hacia el ordenador.
     */
    fun toggleNotificationBridge(enabled: Boolean) {
        _uiState.update { state ->
            state.copy(
                featureToggles = state.featureToggles.copy(syncNotifications = enabled),
                statusMessage = if (enabled) "Puente de notificaciones activo" else "Puente de notificaciones pausado"
            ).withLog(ActivityCategory.NOTIFICATION, if (enabled) "Puente de notificaciones activo" else "Puente pausado")
        }
    }

    /**
     * Simula o procesa la resolución de una notificación móvil ordenada desde el escritorio.
     */
    fun simulateResolveFromDesktop(action: NotificationResolutionAction) {
        viewModelScope.launch {
            val updated = notificationSource().resolveNotificationFromDesktop(action)
            _uiState.update { state ->
                state.copy(
                    notifications = updated,
                    statusMessage = "Notificación resuelta remotamente sin interrumpir flujo"
                ).withLog(ActivityCategory.NOTIFICATION, "Resolución recibida desde la PC")
            }
        }
    }

    /**
     * Activa o pausa el portapapeles compartido.
     */
    fun toggleClipboardSync(enabled: Boolean) {
        _uiState.update { state ->
            state.copy(featureToggles = state.featureToggles.copy(syncClipboard = enabled))
                .withLog(ActivityCategory.CLIPBOARD, if (enabled) "Portapapeles compartido activo" else "Portapapeles pausado")
        }
    }

    /**
     * Lee el portapapeles actual del sistema Android y lo envía al ordenador conectado.
     */
    fun sendSystemClipboardToDesktop() {
        val text = systemClipboardRepository?.read()?.trim().orEmpty()
        if (text.isBlank()) {
            _uiState.update { state ->
                state.copy(statusMessage = "El portapapeles del teléfono está vacío o restringido")
                    .withLog(ActivityCategory.CLIPBOARD, "Portapapeles del sistema vacío o no accesible")
            }
            return
        }
        val state = _uiState.value
        if (socketLinkRepository.isConnected) {
            if (text == state.clipboardText || text == lastClipboardFromDesktop) {
                _uiState.update { it.copy(statusMessage = "El portapapeles del teléfono ya estaba sincronizado") }
                return
            }
            viewModelScope.launch { publishPhoneClipboardChange(text) }
        } else {
            syncClipboard(text)
        }
    }

    /**
     * Sincroniza texto desde el portapapeles de Android hacia la sesión conectada.
     */
    fun syncClipboard(text: String) {
        if (text.isBlank()) {
            return
        }
        viewModelScope.launch {
            val synced = deviceRepository.syncClipboardFromMobile(text)
            if (socketLinkRepository.isConnected) {
                socketLinkRepository.publishClipboard(synced)
            }
            _uiState.update { state ->
                state.copy(
                    clipboardText = synced,
                    clipboardHistory = (listOf(ClipboardHistoryEntry(synced, fromMobile = true, epochMillis = clock())) + state.clipboardHistory).take(8),
                    statusMessage = "Portapapeles enviado al ordenador (${synced.length} caracteres)"
                ).withLog(ActivityCategory.CLIPBOARD, "Texto enviado al ordenador (${synced.length} caracteres)")
            }
        }
    }

    /**
     * Activa o desactiva Music Mode para reproducir el audio del teléfono en la tarjeta de sonido del PC.
     */
    fun toggleMusicMode(enabled: Boolean) {
        when {
            enabled -> withPermissions(PermissionPurpose.MUSIC_MODE) {
                if (usesRealMedia()) requestProjection() else applyMusicMode(true)
            }
            realMusicJob != null -> stopRealMusic("Music Mode detenido", notifyDesktop = true)
            else -> applyMusicMode(false)
        }
    }

    /**
     * Indica si los medios deben capturarse de verdad (enlace real abierto y capturas disponibles).
     */
    private fun usesRealMedia(): Boolean =
        realMedia != null && _uiState.value.useRealLink && socketLinkRepository.isConnected && _uiState.value.userDataAllowed

    /**
     * Pide a la vista el consentimiento de captura del sistema (Android 10+), necesario para el audio interno.
     */
    private fun requestProjection() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            _uiState.update { it.copy(statusMessage = "Music Mode real requiere Android 10 o posterior") }
            return
        }
        _uiState.update { it.copy(pendingProjectionRequest = true) }
    }

    /**
     * Recibe la respuesta del diálogo «Iniciar grabación o transmisión» y, si se aceptó, inicia la captura real.
     */
    fun onProjectionResult(accepted: Boolean, resultCode: Int, data: Intent?) {
        _uiState.update { it.copy(pendingProjectionRequest = false) }
        val media = realMedia
        val controller = linkForeground
        if (!accepted || data == null || media == null || controller == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            _uiState.update { state ->
                state.copy(statusMessage = "Captura del audio del teléfono cancelada")
                    .withLog(ActivityCategory.MEDIA, "Consentimiento de captura rechazado")
            }
            return
        }
        viewModelScope.launch {
            val projection = controller.startProjection(resultCode, data)
            if (projection == null) {
                _uiState.update { it.copy(statusMessage = "Android no entregó la captura de audio; inténtalo de nuevo") }
                return@launch
            }
            val config = _uiState.value.featureToggles.musicMode.copy(enabled = true, activeTrackTitle = "Audio del teléfono en la tarjeta de sonido de la PC")
            socketLinkRepository.sendMedia(ChannelMessage.MusicModeCommand(true, (config.gainBoostFactor * 1000).toInt()))
            _uiState.update { state ->
                state.copy(featureToggles = state.featureToggles.copy(musicMode = config), statusMessage = "Music Mode real: el audio del teléfono suena en la PC")
                    .withLog(ActivityCategory.MEDIA, "Music Mode real activo")
            }
            realMusicJob?.cancel()
            realMusicJob = viewModelScope.launch {
                try {
                    media.music(projection).collect { level ->
                        _uiState.update { it.copy(musicModePeakLevel = level, frameTick = it.frameTick + 1) }
                    }
                    stopRealMusic("La captura de audio terminó", notifyDesktop = true)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    stopRealMusic("Music Mode se detuvo: ${error.message ?: error::class.simpleName}", notifyDesktop = true)
                }
            }
            refreshFrameClock()
        }
    }

    /**
     * Detiene la captura real de Music Mode y, si `notifyDesktop`, avisa al ordenador.
     */
    private fun stopRealMusic(reason: String, notifyDesktop: Boolean) {
        realMusicJob?.cancel()
        realMusicJob = null
        linkForeground?.stopProjection()
        if (notifyDesktop) {
            viewModelScope.launch { socketLinkRepository.sendMedia(ChannelMessage.MusicModeCommand(false, 0)) }
        }
        _uiState.update { state ->
            state.copy(
                featureToggles = state.featureToggles.copy(musicMode = state.featureToggles.musicMode.copy(enabled = false, activeTrackTitle = "Sin reproducción activa")),
                musicModePeakLevel = 0f,
                statusMessage = reason
            ).withLog(ActivityCategory.MEDIA, reason)
        }
        refreshFrameClock()
    }

    /**
     * Configura Music Mode una vez resueltos los permisos.
     */
    private fun applyMusicMode(enabled: Boolean) {
        viewModelScope.launch {
            val updatedConfig = _uiState.value.featureToggles.musicMode.copy(
                enabled = enabled,
                activeTrackTitle = if (enabled) "Reproduciendo en tarjeta de sonido PC" else "Sin reproducción activa"
            )
            val metrics = mediaStreamRepository.configureMusicModeCapture(updatedConfig)
            _uiState.update { state ->
                state.copy(
                    featureToggles = state.featureToggles.copy(musicMode = updatedConfig),
                    musicModePeakLevel = metrics?.peakNormalized ?: 0f,
                    statusMessage = if (enabled) "Music Mode activo: audio dirigido a PC" else "Music Mode detenido"
                ).withLog(ActivityCategory.MEDIA, if (enabled) "Music Mode activo" else "Music Mode detenido")
            }
            musicJob?.cancel()
            musicJob = if (enabled) {
                viewModelScope.launch {
                    mediaStreamRepository.musicLevelStream(updatedConfig.gainBoostFactor).collect { level ->
                        _uiState.update { it.copy(musicModePeakLevel = level) }
                    }
                }
            } else {
                null
            }
            refreshFrameClock()
        }
    }

    /**
     * Habilita o deshabilita el envío de cámara y micrófono del teléfono para videollamadas en el portátil.
     */
    fun toggleCameraAndMic(enabled: Boolean, useBackCamera: Boolean) {
        when {
            enabled -> withPermissions(PermissionPurpose.CAMERA_MIC) {
                if (usesRealMedia()) startRealCameraMic(useBackCamera) else applyCameraAndMic(true, useBackCamera)
            }
            realCameraJob != null -> stopRealCameraMic("Cámara y micrófono detenidos", notifyDesktop = true)
            else -> applyCameraAndMic(false, useBackCamera)
        }
    }

    /**
     * Inicia (o reinicia con otra cámara) la transmisión real de cámara y micrófono hacia el ordenador.
     */
    private fun startRealCameraMic(useBackCamera: Boolean) {
        val media = realMedia ?: return
        realCameraJob?.cancel()
        linkForeground?.setMediaCapabilities(camera = true, microphone = true)
        viewModelScope.launch { socketLinkRepository.sendMedia(ChannelMessage.CameraMicCommand(true, true, useBackCamera)) }
        _uiState.update { state ->
            state.copy(
                featureToggles = state.featureToggles.copy(
                    remoteCameraMic = state.featureToggles.remoteCameraMic.copy(
                        cameraEnabled = true, microphoneEnabled = true, useBackCamera = useBackCamera,
                        resolutionLabel = if (socketLinkRepository.desktopCodecs.h264) "1280×720 H.264 @ 30 fps" else "640×480 JPEG @ 15 fps"
                    )
                ),
                statusMessage = "Cámara ${if (useBackCamera) "trasera" else "frontal"} y micrófono transmitiendo a la PC"
            ).withLog(ActivityCategory.MEDIA, "Cámara y micrófono reales activos")
        }
        realCameraJob = viewModelScope.launch {
            try {
                media.cameraAndMicrophone(useBackCamera, cameraEnabled = true, microphoneEnabled = true)
                    .collect { level ->
                        _uiState.update { it.copy(microphoneLevel = level, frameTick = it.frameTick + 1) }
                    }
                stopRealCameraMic("La cámara se cerró", notifyDesktop = true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                stopRealCameraMic("Cámara detenida: ${error.message ?: error::class.simpleName}", notifyDesktop = true)
            }
        }
        refreshFrameClock()
    }

    /**
     * Detiene la transmisión real de cámara y micrófono y, si `notifyDesktop`, avisa al ordenador.
     */
    private fun stopRealCameraMic(reason: String, notifyDesktop: Boolean) {
        realCameraJob?.cancel()
        realCameraJob = null
        linkForeground?.setMediaCapabilities(camera = false, microphone = false)
        if (notifyDesktop) {
            viewModelScope.launch { socketLinkRepository.sendMedia(ChannelMessage.CameraMicCommand(false, false, false)) }
        }
        _uiState.update { state ->
            state.copy(
                featureToggles = state.featureToggles.copy(
                    remoteCameraMic = state.featureToggles.remoteCameraMic.copy(cameraEnabled = false, microphoneEnabled = false)
                ),
                microphoneLevel = 0f,
                statusMessage = reason
            ).withLog(ActivityCategory.MEDIA, reason)
        }
        refreshFrameClock()
    }

    /**
     * Configura la cámara y el micrófono remotos una vez resueltos los permisos.
     */
    private fun applyCameraAndMic(enabled: Boolean, useBackCamera: Boolean) {
        viewModelScope.launch {
            val updatedConfig = mediaStreamRepository.configureCameraMicStream(
                _uiState.value.featureToggles.remoteCameraMic.copy(
                    cameraEnabled = enabled,
                    microphoneEnabled = enabled,
                    useBackCamera = useBackCamera
                )
            )
            _uiState.update { state ->
                state.copy(
                    featureToggles = state.featureToggles.copy(remoteCameraMic = updatedConfig),
                    microphoneLevel = if (enabled) state.microphoneLevel else 0f,
                    statusMessage = if (enabled) "Cámara y micrófono remotos activos" else "Cámara y micrófono detenidos"
                ).withLog(ActivityCategory.MEDIA, if (enabled) "Cámara y micrófono activos" else "Cámara y micrófono detenidos")
            }
            microphoneJob?.cancel()
            microphoneJob = if (enabled) {
                viewModelScope.launch {
                    mediaStreamRepository.microphoneLevelStream().collect { level ->
                        _uiState.update { it.copy(microphoneLevel = level) }
                    }
                }
            } else {
                null
            }
            refreshFrameClock()
        }
    }

    /**
     * Activa o desactiva el modo Monitor Secundario para utilizar este dispositivo Android como pantalla extendida.
     */
    fun toggleSecondaryDisplay(enabled: Boolean) {
        if (displayDecoder != null && _uiState.value.useRealLink && socketLinkRepository.isConnected && _uiState.value.userDataAllowed) {
            val config = _uiState.value.featureToggles.secondaryDisplay.copy(enabled = enabled)
            viewModelScope.launch {
                socketLinkRepository.sendMedia(
                    ChannelMessage.DisplayCommand(enabled, config.widthPx, config.heightPx, config.targetFps, config.touchInputReturnEnabled)
                )
            }
            applyRealDisplay(config, if (enabled) "Mostrando la pantalla del ordenador" else "Monitor secundario desactivado")
            return
        }
        viewModelScope.launch {
            val updatedConfig = mediaStreamRepository.configureSecondaryDisplayReceiver(
                _uiState.value.featureToggles.secondaryDisplay.copy(enabled = enabled)
            )
            _uiState.update { state ->
                state.copy(
                    featureToggles = state.featureToggles.copy(secondaryDisplay = updatedConfig),
                    statusMessage = if (enabled) "Dispositivo listo como monitor secundario" else "Monitor secundario desactivado"
                ).withLog(ActivityCategory.DISPLAY, if (enabled) "Receptor de pantalla activo" else "Receptor de pantalla detenido")
            }
            refreshFrameClock()
        }
    }

    /**
     * Actualiza el estado del monitor real: con `enabled` la vista cambia a pantalla completa.
     */
    private fun applyRealDisplay(config: SecondaryDisplayConfig, message: String) {
        _uiState.update { state ->
            state.copy(
                featureToggles = state.featureToggles.copy(secondaryDisplay = config),
                displayFullscreen = config.enabled,
                statusMessage = message
            ).withLog(ActivityCategory.DISPLAY, message)
        }
    }

    /**
     * Conecta o desconecta la superficie de la vista a pantalla completa con el decodificador.
     */
    fun onDisplaySurface(surface: Surface?) {
        if (surface == null) displayDecoder?.detach() else displayDecoder?.attach(surface)
    }

    /**
     * Envía un toque normalizado (0..1) al ordenador; `action`: 0 presionar, 1 mover, 2 soltar.
     */
    fun sendTouch(action: Int, x: Float, y: Float) {
        if (!_uiState.value.featureToggles.secondaryDisplay.touchInputReturnEnabled) {
            return
        }
        viewModelScope.launch {
            socketLinkRepository.sendMedia(
                ChannelMessage.TouchInput(action, (x.coerceIn(0f, 1f) * 10_000).toInt(), (y.coerceIn(0f, 1f) * 10_000).toInt())
            )
        }
    }

    /**
     * Inicia los flujos ligados a la sesión: telemetría, portapapeles del ordenador y notificaciones nuevas.
     */
    private fun startSessionStreams(transport: TransportType) {
        sessionJobs.forEach { it.cancel() }
        notificationMirrorJob?.cancel()
        notificationMirrorJob = null
        sessionJobs = listOf(
            viewModelScope.launch {
                deviceRepository.linkTelemetryStream(transport).collect { telemetry ->
                    _uiState.update { it.copy(linkTelemetry = telemetry) }
                }
            },
            viewModelScope.launch {
                deviceRepository.clipboardFromDesktopStream().collect { text ->
                    _uiState.update { state ->
                        if (!state.featureToggles.syncClipboard) {
                            state
                        } else {
                            state.copy(
                                clipboardText = text,
                                clipboardHistory = (listOf(ClipboardHistoryEntry(text, fromMobile = false, epochMillis = clock())) + state.clipboardHistory).take(8)
                            ).withLog(ActivityCategory.CLIPBOARD, "Texto recibido del ordenador")
                        }
                    }
                }
            },
            viewModelScope.launch {
                notificationRepository.incomingNotifications().collect { item ->
                    _uiState.update { state ->
                        if (!state.featureToggles.syncNotifications) {
                            state
                        } else {
                            state.copy(
                                notifications = (listOf(item) + state.notifications.filterNot { it.notificationId == item.notificationId })
                                    .take(MAX_NOTIFICATIONS)
                            )
                                .withLog(ActivityCategory.NOTIFICATION, "${item.appName} espejada al ordenador")
                        }
                    }
                }
            }
        )
    }

    /**
     * Abre el enlace real con el ordenador por TCP y arranca los flujos de la sesión real.
     */
    private fun connectRealDesktop(desktop: RemoteDeviceDescriptor) {
        val lan = lanDesktops[desktop.deviceId] ?: manualDesktops[desktop.deviceId]
        val medium = if (lan != null) TransportType.WIFI_LAN else TransportType.USB_CABLE
        pendingPeerIdentity = null
        viewModelScope.launch {
            _uiState.update { it.copy(status = ConnectionStatus.PAIRING, statusMessage = "Conectando con el ordenador por ${medium.shortLabel}…") }
            val error = if (lan != null) {
                socketLinkRepository.connect(_uiState.value.direction, targetHost = lan.host, targetPort = lan.port, medium = TransportType.WIFI_LAN)
            } else {
                socketLinkRepository.connect(_uiState.value.direction)
            }
            if (error != null) {
                _uiState.update { state ->
                    state.copy(
                        status = ConnectionStatus.ERROR,
                        statusMessage = "$error. Inicie el escritorio con enlace real y pulse Conectar en la PC."
                    ).withLog(ActivityCategory.CONNECTION, "Falla del enlace real: $error")
                }
                return@launch
            }
            _uiState.update { state ->
                state.copy(
                    status = ConnectionStatus.CONNECTED,
                    connectedDesktop = desktop,
                    activeTransport = medium,
                    pairingPin = null,
                    pairingVerified = false,
                    pairingConfirmedHere = false,
                    pairingConfirmedByDesktop = false,
                    peerTrusted = false,
                    peerFingerprintShort = null,
                    requiresPinConfirmation = medium == TransportType.WIFI_LAN,
                    linkTelemetry = LinkTelemetry(signalQualityPercent = 100),
                    statusMessage = "Enlazado por ${medium.displayLabel}; compara el PIN con el ordenador"
                ).withLog(ActivityCategory.CONNECTION, "Enlace real abierto con ${desktop.deviceName} (${medium.shortLabel})")
            }
            linkForeground?.show("Enlazado con el ordenador por ${medium.shortLabel}", "Esperando el PIN del ordenador…")
            startRealSessionStreams()
        }
    }

    /**
     * Procesa los eventos del ordenador y espeja las notificaciones del teléfono mientras el enlace real siga abierto.
     */
    private fun startRealSessionStreams() {
        sessionJobs.forEach { it.cancel() }
        restartNotificationMirroring()
        sessionJobs = listOf(
            viewModelScope.launch {
                socketLinkRepository.events().collect { event -> applyDesktopLinkEvent(event) }
            }
        ) + listOfNotNull(systemClipboardRepository?.let { clipboard ->
            viewModelScope.launch {
                clipboard.changes().collect { text -> publishPhoneClipboardChange(text) }
            }
        })
    }

    /**
     * Reinicia solo el espejo de notificaciones del enlace real sin tocar la lectura del socket, que debe recolectarse
     * una sola vez por conexión.
     */
    private fun restartNotificationMirroring() {
        notificationMirrorJob?.cancel()
        notificationMirrorJob = viewModelScope.launch {
            _uiState.first { it.userDataAllowed || it.status != ConnectionStatus.CONNECTED }
            // [DECISIÓN TÉCNICA]: Se releen las notificaciones activas al confirmar el PIN; las publicadas durante la espera no pasaron por el flujo de nuevas.
            val active = notificationSource().loadActiveNotifications().filterNot { it.isResolved }.take(MAX_NOTIFICATIONS)
            _uiState.update { it.copy(notifications = active) }
            if (_uiState.value.featureToggles.syncNotifications) {
                active.forEach { socketLinkRepository.publishNotification(it) }
            }
            notificationSource().incomingNotifications().collect { item ->
                if (_uiState.value.featureToggles.syncNotifications) {
                    socketLinkRepository.publishNotification(item)
                    _uiState.update { state ->
                        state.copy(
                            notifications = (listOf(item) + state.notifications.filterNot { it.notificationId == item.notificationId })
                                .take(MAX_NOTIFICATIONS)
                        )
                            .withLog(ActivityCategory.NOTIFICATION, "${item.appName} espejada al ordenador")
                    }
                }
            }
        }
    }

    /**
     * Envía al ordenador el texto copiado en el teléfono, salvo que sea el mismo que acaba de llegar desde la PC.
     */
    private suspend fun publishPhoneClipboardChange(text: String) {
        val state = _uiState.value
        if (!state.featureToggles.syncClipboard || !state.userDataAllowed || text == lastClipboardFromDesktop || text == state.clipboardText) {
            return
        }
        socketLinkRepository.publishClipboard(text)
        _uiState.update { current ->
            current.copy(
                clipboardText = text,
                clipboardHistory = (listOf(ClipboardHistoryEntry(text, fromMobile = true, epochMillis = clock())) + current.clipboardHistory).take(8)
            ).withLog(ActivityCategory.CLIPBOARD, "Copia del teléfono enviada al ordenador (${text.length} caracteres)")
        }
    }

    /**
     * Fuente de notificaciones vigente: la del sistema con el enlace real (si existe) y la simulada en otro caso.
     */
    private fun notificationSource(): NotificationBridgeSource =
        systemNotificationRepository?.takeIf { _uiState.value.useRealLink } ?: notificationRepository

    /**
     * Aplica al estado un evento recibido del ordenador por el enlace real.
     */
    private suspend fun applyDesktopLinkEvent(event: DesktopLinkEvent) {
        when (event) {
            is DesktopLinkEvent.Hello -> {
                _uiState.update { state ->
                    state.copy(direction = event.direction, pairingPin = event.pairingPin)
                        .withLog(ActivityCategory.CONNECTION, "Saludo recibido de ${event.desktopName} (${event.direction.displayLabel})")
                }
                linkForeground?.show(
                    "Enlazado con ${event.desktopName}",
                    "PIN ${DisplayFormatters.pairingPin(event.pairingPin)} · ${_uiState.value.activeTransport?.shortLabel ?: "USB"}. Toca para abrir la app."
                )
            }
            is DesktopLinkEvent.ClipboardFromDesktop -> {
                if (_uiState.value.featureToggles.syncClipboard) {
                    lastClipboardFromDesktop = event.text
                    systemClipboardRepository?.write(event.text)
                }
                _uiState.update { state ->
                    if (!state.featureToggles.syncClipboard) {
                        state
                    } else {
                        state.copy(
                            clipboardText = event.text,
                            clipboardHistory = (listOf(ClipboardHistoryEntry(event.text, fromMobile = false, epochMillis = clock())) + state.clipboardHistory).take(8)
                        ).withLog(ActivityCategory.CLIPBOARD, "Texto recibido del ordenador")
                    }
                }
            }
            is DesktopLinkEvent.Resolution -> {
                val updated = notificationSource().resolveNotificationFromDesktop(event.action)
                _uiState.update { state ->
                    state.copy(notifications = updated).withLog(ActivityCategory.NOTIFICATION, "Resolución recibida desde la PC")
                }
            }
            is DesktopLinkEvent.DisplayChunk -> displayDecoder?.feed(event.nal, event.width, event.height)
            is DesktopLinkEvent.DisplayRequested -> if (_uiState.value.userDataAllowed) {
                applyRealDisplay(
                    event.config,
                    if (event.config.enabled) "El ordenador compartió su pantalla" else "El ordenador detuvo el monitor secundario"
                )
            }
            DesktopLinkEvent.DesktopConfirmed -> {
                _uiState.update { state ->
                    state.copy(pairingConfirmedByDesktop = true, statusMessage = if (state.pairingConfirmedHere) "PIN confirmado en ambos equipos" else "El ordenador confirmó el PIN: confírmalo aquí")
                        .withLog(ActivityCategory.CONNECTION, "PIN confirmado en el ordenador")
                }
                persistTrustedPeerIfConfirmed()
            }
            is DesktopLinkEvent.PeerIdentityVerified -> {
                pendingPeerIdentity = event
                val shortFp = IdentityProofCrypto.formatShortFingerprint(event.fingerprint)
                _uiState.update { state ->
                    if (event.alreadyTrusted) {
                        state.copy(
                            peerTrusted = true,
                            peerFingerprintShort = shortFp,
                            pairingConfirmedHere = true,
                            pairingConfirmedByDesktop = true,
                            statusMessage = "Ordenador de confianza verificado (${event.deviceName})"
                        ).withLog(ActivityCategory.CONNECTION, "Ordenador de confianza verificado ($shortFp)")
                    } else {
                        state.copy(peerFingerprintShort = shortFp)
                            .withLog(ActivityCategory.CONNECTION, "Identidad del ordenador verificada ($shortFp)")
                    }
                }
                if (!event.alreadyTrusted) {
                    persistTrustedPeerIfConfirmed()
                }
            }
            is DesktopLinkEvent.Paired -> {
                _uiState.update { state ->
                    state.copy(pairingPin = event.pairingPin, pairingVerified = true, statusMessage = "Emparejamiento verificado: compara el PIN con el ordenador")
                        .withLog(ActivityCategory.CONNECTION, "Emparejamiento ECDH verificado")
                }
                linkForeground?.show(
                    "Enlazado con el ordenador",
                    "PIN verificado ${DisplayFormatters.pairingPin(event.pairingPin)} · ${_uiState.value.activeTransport?.shortLabel ?: "USB"}. Toca para abrir la app."
                )
            }
            is DesktopLinkEvent.MusicModeRequested -> when {
                !event.enabled && realMusicJob != null -> stopRealMusic("El ordenador detuvo Music Mode", notifyDesktop = false)
                event.enabled && realMusicJob == null ->
                    _uiState.update { it.copy(statusMessage = "El ordenador pidió Music Mode: actívalo en la pestaña Multimedia") }
                else -> Unit
            }
            is DesktopLinkEvent.CameraMicRequested -> when {
                !event.cameraEnabled && !event.microphoneEnabled && realCameraJob != null ->
                    stopRealCameraMic("El ordenador detuvo la cámara y el micrófono", notifyDesktop = false)
                (event.cameraEnabled || event.microphoneEnabled) && realCameraJob == null ->
                    _uiState.update { it.copy(statusMessage = "El ordenador pidió la cámara: actívala en la pestaña Multimedia") }
                else -> Unit
            }
            DesktopLinkEvent.Heartbeat -> _uiState.update { state ->
                state.copy(linkTelemetry = state.linkTelemetry.copy(framesReceived = state.linkTelemetry.framesReceived + 1))
            }
            is DesktopLinkEvent.Closed -> {
                val wasUsb = _uiState.value.activeTransport == TransportType.USB_CABLE
                val fallback = (lanDesktops.values + manualDesktops.values).firstOrNull()?.toDescriptor()?.takeIf { wasUsb }
                pendingPeerIdentity = null
                _uiState.update { state ->
                    state.copy(
                        status = ConnectionStatus.DISCONNECTED,
                        connectedDesktop = null,
                        activeTransport = null,
                        pairingPin = null,
                        pairingVerified = false,
                        pairingConfirmedHere = false,
                        pairingConfirmedByDesktop = false,
                        peerTrusted = false,
                        peerFingerprintShort = null,
                        linkTelemetry = LinkTelemetry(),
                        featureToggles = LinkFeatureToggles(),
                        displayFullscreen = false,
                        musicModePeakLevel = 0f,
                        microphoneLevel = 0f,
                        statusMessage = event.reason
                    ).withLog(ActivityCategory.CONNECTION, "Enlace real cerrado: ${event.reason}")
                }
                linkForeground?.stop()
                stopAllStreams()
                if (fallback != null) {
                    _uiState.update { it.copy(statusMessage = "Cable desconectado: reconectando por Wi-Fi…") }
                    viewModelScope.launch {
                        delay(FALLBACK_DELAY_MS)
                        connectRealDesktop(fallback)
                    }
                }
            }
        }
    }

    /**
     * Persiste el ordenador en el almacén de confianza cuando ambos equipos confirmaron el PIN SAS.
     */
    private fun persistTrustedPeerIfConfirmed() {
        val peer = pendingPeerIdentity ?: return
        val store = trustedPeerRepository ?: return
        val current = _uiState.value
        if (!current.pairingConfirmedHere || !current.pairingConfirmedByDesktop || current.peerTrusted) {
            return
        }
        val saved = store.trust(
            TrustedPeerInfo(
                fingerprint = peer.fingerprint,
                deviceId = peer.deviceId,
                deviceName = current.connectedDesktop?.deviceName ?: peer.deviceName,
                pairedAtMillis = clock()
            ),
            peer.publicKey
        )
        if (!saved) {
            return
        }
        val shortFp = IdentityProofCrypto.formatShortFingerprint(peer.fingerprint)
        _uiState.update { state ->
            state.copy(
                peerTrusted = true,
                peerFingerprintShort = shortFp,
                trustedPeers = store.listTrusted()
            ).withLog(ActivityCategory.CONNECTION, "Ordenador guardado como equipo de confianza ($shortFp)")
        }
    }

    /**
     * Mantiene el reloj de cuadros solo mientras alguna vista previa animada lo necesite.
     */
    private fun refreshFrameClock() {
        val state = _uiState.value
        val toggles = state.featureToggles
        val needsClock = !state.useRealLink &&
            (toggles.musicMode.enabled || toggles.remoteCameraMic.cameraEnabled || toggles.secondaryDisplay.enabled)
        if (needsClock && frameJob?.isActive != true) {
            frameJob = viewModelScope.launch {
                mediaStreamRepository.frameTicks().collect { tick -> _uiState.update { it.copy(frameTick = tick) } }
            }
        } else if (!needsClock) {
            frameJob?.cancel()
            frameJob = null
        }
    }

    /**
     * Cancela todos los flujos de sesión y multimedia.
     */
    private fun stopAllStreams() {
        (sessionJobs + listOfNotNull(notificationMirrorJob, musicJob, microphoneJob, frameJob, realMusicJob, realCameraJob)).forEach { it.cancel() }
        notificationMirrorJob = null
        if (realMusicJob != null) {
            linkForeground?.stopProjection()
        }
        realMusicJob = null
        realCameraJob = null
        sessionJobs = emptyList()
        musicJob = null
        microphoneJob = null
        frameJob = null
    }

    /**
     * Agrega una entrada a la bitácora de actividad conservando las 40 más recientes.
     */
    private fun AndroidConnectionUiState.withLog(category: ActivityCategory, message: String): AndroidConnectionUiState =
        copy(activityLog = (activityLog + ActivityLogEntry(clock(), category, message)).takeLast(40))

    companion object {
        private const val FALLBACK_DELAY_MS = 1_500L
        private const val MAX_NOTIFICATIONS = 30

        /**
         * Construye una instancia por defecto del ViewModel inyectando los repositorios de la capa Model; sin `context`
         * (pruebas) se omiten las integraciones con el sistema Android.
         */
        fun createDefault(context: Context? = null): AndroidConnectionViewModel {
            val rustCore = AndroidNativeCoreLoader.loadOrDummy()
            val keystore = context?.let { AndroidKeystoreIdentityRepository(it) }
            val identity: DeviceIdentityProvider = keystore ?: InMemoryDeviceIdentity.generate("android")
            val trustedPeers: TrustedPeerRepository = keystore ?: InMemoryTrustedPeerStore()
            val socketLink = AndroidSocketLinkRepository(rustCore, identity = identity, trustedPeers = trustedPeers)
            return AndroidConnectionViewModel(
                deviceRepository = AndroidDeviceRepository(rustCore),
                notificationRepository = AndroidNotificationBridgeRepository(),
                mediaStreamRepository = AndroidMediaStreamRepository(rustCore),
                pairingRepository = AndroidPairingRepository(rustCore, identity),
                socketLinkRepository = socketLink,
                systemNotificationRepository = context?.let { AndroidSystemNotificationRepository(it) },
                systemClipboardRepository = context?.let { AndroidSystemClipboardRepository(it) },
                permissionChecker = context?.let { AndroidPermissionRepository(it) } ?: PermissionChecker { true },
                linkForeground = context?.let { AndroidLinkForegroundRepository(it) },
                realMedia = context?.let { RealMediaStreamer(socketLink, AndroidAudioCapture(), AndroidCameraCapture(it), AndroidH264CameraCapture(it)) },
                lanDiscovery = context?.let { AndroidLanDiscoveryRepository(it) },
                displayDecoder = context?.let { AndroidDisplayDecoder() },
                identityProvider = identity,
                trustedPeerRepository = trustedPeers
            )
        }

        /**
         * Fábrica compatible con `viewModel()` para que el ViewModel sobreviva a cambios de configuración.
         */
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { createDefault(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]) }
        }
    }
}
