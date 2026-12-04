package mx.ipn.upiicsa.connect.android.model.permissions

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * Permisos peligrosos que la app solicita en tiempo de ejecución, con la explicación que se muestra al usuario.
 */
enum class AppPermission(val manifestName: String, val label: String, val rationale: String, val minSdk: Int) {
    CAMERA(
        manifestName = "android.permission.CAMERA",
        label = "Cámara",
        rationale = "Se usa solo para enviar la imagen al ordenador como webcam mientras activas «Transmitir cámara y micrófono».",
        minSdk = Build.VERSION_CODES.M
    ),
    MICROPHONE(
        manifestName = "android.permission.RECORD_AUDIO",
        label = "Micrófono",
        rationale = "Se usa para el micrófono remoto y para capturar el audio del teléfono en Music Mode; nada se graba.",
        minSdk = Build.VERSION_CODES.M
    ),
    NOTIFICATIONS(
        manifestName = "android.permission.POST_NOTIFICATIONS",
        label = "Notificaciones",
        rationale = "Muestra la notificación de estado del enlace con el PIN y el botón «Desconectar». Sin él, el enlace funciona igual.",
        minSdk = Build.VERSION_CODES.TIRAMISU
    )
}

/**
 * Estado de un permiso desde el punto de vista de la interfaz.
 */
enum class PermissionStatus {
    GRANTED,
    NOT_REQUESTED,
    DENIED,
    PERMANENTLY_DENIED
}

/**
 * Función de la app que necesita permisos; `required` indica si la función se cancela cuando se niegan.
 */
enum class PermissionPurpose(val permissions: List<AppPermission>, val label: String, val required: Boolean) {
    CAMERA_MIC(listOf(AppPermission.CAMERA, AppPermission.MICROPHONE), "cámara y micrófono remotos", required = true),
    MUSIC_MODE(listOf(AppPermission.MICROPHONE), "Music Mode", required = true),
    STATUS_NOTIFICATION(listOf(AppPermission.NOTIFICATIONS), "la notificación de estado del enlace", required = false)
}

/**
 * Solicitud pendiente que la vista debe lanzar con `ActivityResultContracts.RequestMultiplePermissions`.
 */
data class PermissionRequest(val purpose: PermissionPurpose, val permissions: List<AppPermission>)

/**
 * Reglas puras (probadas en la JVM) para interpretar el resultado del diálogo de permisos del sistema.
 */
object PermissionRules {

    /**
     * Estado tras responder el diálogo: si Android ya no mostraría la justificación, el usuario eligió «No volver a
     * preguntar» (o lo negó dos veces) y solo puede concederse desde los ajustes de la app.
     */
    fun statusAfterResult(granted: Boolean, shouldShowRationale: Boolean): PermissionStatus = when {
        granted -> PermissionStatus.GRANTED
        shouldShowRationale -> PermissionStatus.DENIED
        else -> PermissionStatus.PERMANENTLY_DENIED
    }

    /**
     * Permisos de `purpose` que aún faltan según `isGranted`.
     */
    fun missing(purpose: PermissionPurpose, isGranted: (AppPermission) -> Boolean): List<AppPermission> =
        purpose.permissions.filterNot(isGranted)
}

/**
 * Consulta de permisos concedidos; permite sustituir el sistema Android en pruebas JVM.
 */
fun interface PermissionChecker {

    /**
     * Indica si el permiso está concedido (o no aplica en esta versión de Android).
     */
    fun isGranted(permission: AppPermission): Boolean
}

/**
 * Implementación real (capa Model) con `ContextCompat.checkSelfPermission`.
 */
class AndroidPermissionRepository(private val context: Context) : PermissionChecker {

    /**
     * Un permiso introducido en una versión posterior a la del dispositivo se considera concedido.
     */
    override fun isGranted(permission: AppPermission): Boolean =
        Build.VERSION.SDK_INT < permission.minSdk ||
            ContextCompat.checkSelfPermission(context, permission.manifestName) == PackageManager.PERMISSION_GRANTED
}
