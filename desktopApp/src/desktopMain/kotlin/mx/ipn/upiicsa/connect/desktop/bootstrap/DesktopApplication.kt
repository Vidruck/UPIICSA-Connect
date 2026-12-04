package mx.ipn.upiicsa.connect.desktop.bootstrap

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberWindowState
import mx.ipn.upiicsa.connect.desktop.adapters.os.OsAdapterFactory
import mx.ipn.upiicsa.connect.desktop.ports.inbound.DesktopUseCases
import mx.ipn.upiicsa.connect.desktop.ui.DesktopControlPanelScreen
import mx.ipn.upiicsa.connect.desktop.ui.DesktopPanelController
import mx.ipn.upiicsa.connect.shared.model.DesktopOsPlatform
import mx.ipn.upiicsa.connect.shared.ui.components.UpiicsaBrandPainter

/**
 * Raíz de composición del escritorio: único punto que conoce la fábrica de adaptadores y arranca la ventana principal.
 */
fun main() {
    val platform = OsAdapterFactory.detectHostPlatform()
    val service = OsAdapterFactory.createDesktopService(platform)
    val cleanedUp = AtomicBoolean(false)
    val cleanup = {
        if (cleanedUp.compareAndSet(false, true)) {
            runBlocking { withTimeoutOrNull(SHUTDOWN_TIMEOUT_MS) { runCatching { service.disconnect() } } }
        }
    }
    Runtime.getRuntime().addShutdownHook(Thread(cleanup, "upiicsa-shutdown"))
    try {
        runApplication(platform, service)
    } finally {
        cleanup()
    }
    // [DECISIÓN TÉCNICA]: JmDNS y otros hilos de biblioteca no son demonios; al cerrar la ventana se termina el proceso explícitamente tras liberar túneles y módulos de audio.
    exitProcess(0)
}

/**
 * Ventana, bandeja y ciclo de vida de la interfaz del escritorio.
 */
private fun runApplication(platform: DesktopOsPlatform, service: DesktopUseCases) = application {
    val scope = rememberCoroutineScope()
    val controller = remember { DesktopPanelController(service, scope, platform.name.replace('_', '/')) }
    val icon = remember { UpiicsaBrandPainter() }
    var visible by remember { mutableStateOf(true) }

    LaunchedEffect(controller) { controller.start() }

    if (isTraySupported) {
        Tray(
            icon = icon,
            tooltip = "UPIICSA-Connect",
            onAction = { visible = true },
            menu = {
                Item("Mostrar panel", onClick = { visible = true })
                Item("Salir", onClick = ::exitApplication)
            }
        )
    }

    Window(
        onCloseRequest = { if (isTraySupported) visible = false else exitApplication() },
        visible = visible,
        title = "UPIICSA-Connect · ${platform.name.replace('_', '/')}",
        icon = icon,
        state = rememberWindowState(size = DpSize(1320.dp, 860.dp))
    ) {
        DesktopControlPanelScreen(controller)
    }
}

private const val SHUTDOWN_TIMEOUT_MS = 3_000L
