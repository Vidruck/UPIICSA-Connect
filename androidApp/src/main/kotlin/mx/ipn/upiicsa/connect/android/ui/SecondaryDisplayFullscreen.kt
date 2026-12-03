package mx.ipn.upiicsa.connect.android.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Pantalla del ordenador a pantalla completa (modo inmersivo): un `SurfaceView` recibe la superficie del decodificador
 * y los toques se envían normalizados (0..1) como presionar / mover / soltar. «Atrás» o el botón cierran el monitor.
 */
@Composable
fun SecondaryDisplayFullscreen(
    videoWidth: Int,
    videoHeight: Int,
    onSurface: (Surface?) -> Unit,
    onTouch: (Int, Float, Float) -> Unit,
    onExit: () -> Unit
) {
    ImmersiveMode()
    LandscapeOrientation()
    BackHandler(onBack = onExit)
    Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { context ->
                SurfaceView(context).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = onSurface(holder.surface)

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

                        override fun surfaceDestroyed(holder: SurfaceHolder) = onSurface(null)
                    })
                }
            },
            // [DECISIÓN TÉCNICA]: La superficie conserva la relación de aspecto del video (con bandas negras) para que la imagen no se deforme y las coordenadas del toque coincidan con lo dibujado.
            modifier = Modifier
                .aspectRatio(videoWidth.coerceAtLeast(1).toFloat() / videoHeight.coerceAtLeast(1).toFloat())
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        onTouch(ACTION_DOWN, down.position.x / size.width, down.position.y / size.height)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val x = change.position.x / size.width
                            val y = change.position.y / size.height
                            if (!change.pressed) {
                                onTouch(ACTION_UP, x, y)
                                break
                            }
                            onTouch(ACTION_MOVE, x, y)
                        }
                    }
                }
        )
        FilledTonalIconButton(onClick = onExit, modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Salir del monitor secundario")
        }
    }
}

/**
 * Gira la pantalla a horizontal mientras se muestra el escritorio y restaura la orientación al salir.
 */
@Composable
private fun LandscapeOrientation() {
    val view = LocalView.current
    DisposableEffect(view) {
        val activity = view.context as? Activity
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}

/**
 * Oculta las barras del sistema mientras la pantalla compartida está visible y las restaura al salir.
 */
@Composable
private fun ImmersiveMode() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

private const val ACTION_DOWN = 0
private const val ACTION_MOVE = 1
private const val ACTION_UP = 2
