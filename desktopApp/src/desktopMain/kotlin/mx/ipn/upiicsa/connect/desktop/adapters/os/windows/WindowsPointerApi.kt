package mx.ipn.upiicsa.connect.desktop.adapters.os.windows

import com.sun.jna.Library
import com.sun.jna.Native

/**
 * Funciones de `user32.dll` para mover el puntero y simular el botón izquierdo (retorno táctil del monitor secundario).
 */
@Suppress("FunctionName")
internal interface User32PointerLibrary : Library {

    /**
     * Coloca el puntero en coordenadas absolutas de la pantalla.
     */
    fun SetCursorPos(x: Int, y: Int): Boolean

    /**
     * Genera un evento de ratón (`MOUSEEVENTF_LEFTDOWN` / `MOUSEEVENTF_LEFTUP`).
     */
    fun mouse_event(flags: Int, dx: Int, dy: Int, data: Int, extraInfo: Long)

    /**
     * Métrica del sistema (0 ancho y 1 alto de la pantalla principal).
     */
    fun GetSystemMetrics(index: Int): Int
}

/**
 * Acceso perezoso a `user32.dll`; `null` fuera de Windows.
 */
internal object WindowsPointerApi {

    /**
     * Biblioteca cargada o `null`.
     */
    val user32: User32PointerLibrary? by lazy {
        runCatching { Native.load("user32", User32PointerLibrary::class.java) }.getOrNull()
    }

    /**
     * Bandera de botón izquierdo presionado.
     */
    const val LEFT_DOWN = 0x0002

    /**
     * Bandera de botón izquierdo soltado.
     */
    const val LEFT_UP = 0x0004
}
