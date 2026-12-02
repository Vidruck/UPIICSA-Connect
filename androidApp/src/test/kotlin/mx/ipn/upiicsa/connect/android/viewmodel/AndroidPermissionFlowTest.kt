package mx.ipn.upiicsa.connect.android.viewmodel

import android.content.Intent
import android.media.projection.MediaProjection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import mx.ipn.upiicsa.connect.android.model.AndroidDeviceRepository
import mx.ipn.upiicsa.connect.android.model.AndroidMediaStreamRepository
import mx.ipn.upiicsa.connect.android.model.AndroidNotificationBridgeRepository
import mx.ipn.upiicsa.connect.android.model.AndroidPairingRepository
import mx.ipn.upiicsa.connect.android.model.AndroidSocketLinkRepository
import mx.ipn.upiicsa.connect.android.model.permissions.AppPermission
import mx.ipn.upiicsa.connect.android.model.permissions.PermissionChecker
import mx.ipn.upiicsa.connect.android.model.permissions.PermissionPurpose
import mx.ipn.upiicsa.connect.android.model.permissions.PermissionRules
import mx.ipn.upiicsa.connect.android.model.permissions.PermissionStatus
import mx.ipn.upiicsa.connect.android.model.service.LinkForegroundController
import mx.ipn.upiicsa.connect.shared.model.ConnectionStatus
import mx.ipn.upiicsa.connect.shared.protocol.DummyRustCoreBridge
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Controlador falso del servicio en primer plano que registra las llamadas.
 */
private class RecordingForegroundController : LinkForegroundController {

    val calls = mutableListOf<String>()
    val requests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /**
     * Registra la notificación de estado mostrada.
     */
    override fun show(title: String, text: String) {
        calls += "show:$title"
    }

    /**
     * Registra la detención del servicio.
     */
    override fun stop() {
        calls += "stop"
    }

    /**
     * Solicitudes de desconexión simuladas.
     */
    override fun disconnectRequests(): Flow<Unit> = requests

    /**
     * Registra los tipos de medios declarados.
     */
    override fun setMediaCapabilities(camera: Boolean, microphone: Boolean) {
        calls += "medios:$camera,$microphone"
    }

    /**
     * Sin proyección en la JVM.
     */
    override suspend fun startProjection(resultCode: Int, data: Intent): MediaProjection? = null

    /**
     * Registra la detención de la proyección.
     */
    override fun stopProjection() {
        calls += "detener-proyeccion"
    }
}

/**
 * Pruebas JVM del flujo de permisos en tiempo de ejecución (concedido, denegado y denegado permanentemente).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AndroidPermissionFlowTest {

    private val core = DummyRustCoreBridge()
    private val granted = mutableSetOf<AppPermission>()

    /**
     * Configura el despachador principal para el ViewModel.
     */
    @BeforeTest
    fun configurarMain() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    /**
     * Restaura el despachador principal.
     */
    @AfterTest
    fun restaurarMain() {
        Dispatchers.resetMain()
    }

    /**
     * Crea el ViewModel con un verificador de permisos controlado por la prueba.
     */
    private fun viewModel(controller: LinkForegroundController? = null) = AndroidConnectionViewModel(
        deviceRepository = AndroidDeviceRepository(core),
        notificationRepository = AndroidNotificationBridgeRepository(),
        mediaStreamRepository = AndroidMediaStreamRepository(core),
        pairingRepository = AndroidPairingRepository(core),
        socketLinkRepository = AndroidSocketLinkRepository(core, port = 1),
        permissionChecker = PermissionChecker { it in granted },
        linkForeground = controller
    )

    /**
     * Verifica la interpretación del resultado del diálogo del sistema.
     */
    @Test
    fun reglasDeEstado() {
        assertEquals(PermissionStatus.GRANTED, PermissionRules.statusAfterResult(granted = true, shouldShowRationale = false))
        assertEquals(PermissionStatus.DENIED, PermissionRules.statusAfterResult(granted = false, shouldShowRationale = true))
        assertEquals(PermissionStatus.PERMANENTLY_DENIED, PermissionRules.statusAfterResult(granted = false, shouldShowRationale = false))
        granted += AppPermission.CAMERA
        assertEquals(listOf(AppPermission.MICROPHONE), PermissionRules.missing(PermissionPurpose.CAMERA_MIC) { it in granted })
    }

    /**
     * Verifica que activar la cámara sin permisos deje una solicitud pendiente y que al concederlos se active.
     */
    @Test
    fun camaraSeActivaTrasConcederPermisos() {
        val vm = viewModel()
        vm.toggleCameraAndMic(enabled = true, useBackCamera = false)
        val request = vm.uiState.value.pendingPermissionRequest
        assertEquals(PermissionPurpose.CAMERA_MIC, request?.purpose)
        assertFalse(vm.uiState.value.featureToggles.remoteCameraMic.cameraEnabled)

        granted += listOf(AppPermission.CAMERA, AppPermission.MICROPHONE)
        vm.onPermissionsResult(
            granted = mapOf(AppPermission.CAMERA to true, AppPermission.MICROPHONE to true),
            shouldShowRationale = emptyMap()
        )

        assertNull(vm.uiState.value.pendingPermissionRequest)
        assertTrue(vm.uiState.value.featureToggles.remoteCameraMic.cameraEnabled)
        assertEquals(PermissionStatus.GRANTED, vm.uiState.value.statusOf(AppPermission.CAMERA))
    }

    /**
     * Verifica el caso denegado permanentemente: la función no se activa y no se vuelve a abrir el diálogo.
     */
    @Test
    fun denegadoPermanentementeNoActivaNiVuelveAPreguntar() {
        val vm = viewModel()
        vm.toggleMusicMode(enabled = true)
        vm.onPermissionsResult(
            granted = mapOf(AppPermission.MICROPHONE to false),
            shouldShowRationale = mapOf(AppPermission.MICROPHONE to false)
        )
        assertFalse(vm.uiState.value.featureToggles.musicMode.enabled)
        assertEquals(PermissionStatus.PERMANENTLY_DENIED, vm.uiState.value.statusOf(AppPermission.MICROPHONE))

        vm.toggleMusicMode(enabled = true)
        assertNull(vm.uiState.value.pendingPermissionRequest)
        assertTrue(vm.uiState.value.statusMessage.contains("bloqueado"))
    }

    /**
     * Verifica que negar las notificaciones no impida intentar el enlace (permiso opcional).
     */
    @Test
    fun notificacionesDenegadasNoBloqueanElEnlace() {
        val controller = RecordingForegroundController()
        val vm = viewModel(controller)
        vm.setRealLinkEnabled(true)
        vm.connectToDesktop(vm.uiState.value.availableDesktops.firstOrNull() ?: AndroidSocketLinkRepository(core).usbDesktop)
        assertEquals(PermissionPurpose.STATUS_NOTIFICATION, vm.uiState.value.pendingPermissionRequest?.purpose)

        vm.onPermissionsResult(
            granted = mapOf(AppPermission.NOTIFICATIONS to false),
            shouldShowRationale = mapOf(AppPermission.NOTIFICATIONS to true)
        )
        assertEquals(PermissionStatus.DENIED, vm.uiState.value.statusOf(AppPermission.NOTIFICATIONS))
        assertTrue(vm.uiState.value.status in setOf(ConnectionStatus.PAIRING, ConnectionStatus.ERROR))
        assertTrue(controller.calls.none { it.startsWith("show") })
    }
}
