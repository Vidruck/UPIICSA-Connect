package mx.ipn.upiicsa.connect.android.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.media.projection.MediaProjectionManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import mx.ipn.upiicsa.connect.android.model.permissions.AppPermission
import mx.ipn.upiicsa.connect.android.model.permissions.PermissionPurpose
import mx.ipn.upiicsa.connect.android.model.permissions.PermissionRequest
import mx.ipn.upiicsa.connect.android.model.permissions.PermissionStatus
import mx.ipn.upiicsa.connect.android.viewmodel.AndroidConnectionUiState
import mx.ipn.upiicsa.connect.shared.ui.components.SectionCard

/**
 * Lanza el diálogo de permisos del sistema cuando el ViewModel deja una solicitud pendiente y le devuelve el resultado
 * junto con `shouldShowRequestPermissionRationale` (solo la vista tiene acceso a la Activity).
 */
@Composable
fun PermissionRequestEffect(
    request: PermissionRequest?,
    onResult: (Map<AppPermission, Boolean>, Map<AppPermission, Boolean>) -> Unit
) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val activity = context.findActivity()
        val permissions = request?.permissions.orEmpty()
        val granted = permissions.associateWith { results[it.manifestName] == true }
        val rationale = permissions.associateWith { permission ->
            activity?.shouldShowRequestPermissionRationale(permission.manifestName) == true
        }
        onResult(granted, rationale)
    }
    LaunchedEffect(request) {
        if (request != null) {
            launcher.launch(request.permissions.map { it.manifestName }.toTypedArray())
        }
    }
}

/**
 * Abre el diálogo del sistema «Iniciar grabación o transmisión» cuando el ViewModel lo solicita (Music Mode real) y le
 * devuelve el resultado; el `Intent` de respuesta se entrega al servicio en primer plano para obtener la proyección.
 */
@Composable
fun ProjectionRequestEffect(pending: Boolean, onResult: (Boolean, Int, Intent?) -> Unit) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        onResult(result.resultCode == Activity.RESULT_OK, result.resultCode, result.data)
    }
    LaunchedEffect(pending) {
        val manager = context.getSystemService(MediaProjectionManager::class.java)
        if (pending && manager != null) {
            launcher.launch(manager.createScreenCaptureIntent())
        } else if (pending) {
            onResult(false, Activity.RESULT_CANCELED, null)
        }
    }
}

/**
 * Tarjeta del caso de permiso denegado: explica para qué se usa y ofrece reintentar o abrir los ajustes de la app
 * cuando Android ya no muestra el diálogo.
 */
@Composable
fun PermissionDeniedCard(uiState: AndroidConnectionUiState, purpose: PermissionPurpose, onRetry: (PermissionPurpose) -> Unit) {
    val denied = purpose.permissions.filter {
        val status = uiState.statusOf(it)
        status == PermissionStatus.DENIED || status == PermissionStatus.PERMANENTLY_DENIED
    }
    if (denied.isEmpty()) {
        return
    }
    val permanent = denied.any { uiState.statusOf(it) == PermissionStatus.PERMANENTLY_DENIED }
    val context = LocalContext.current
    SectionCard(
        title = "Permiso necesario: ${denied.joinToString { it.label }}",
        subtitle = if (permanent) "Denegado permanentemente" else "Denegado",
        icon = Icons.Rounded.Lock,
        accent = MaterialTheme.colorScheme.error
    ) {
        denied.forEach { permission ->
            Text(permission.rationale, style = MaterialTheme.typography.bodyMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (permanent) {
                Button(onClick = { context.openAppSettings() }) { Text("Abrir ajustes de la app") }
            } else {
                Button(onClick = { onRetry(purpose) }) { Text("Conceder permiso") }
                OutlinedButton(onClick = { context.openAppSettings() }) { Text("Ajustes") }
            }
        }
    }
}

/**
 * Abre la pantalla de información de la app, donde el usuario puede conceder permisos denegados permanentemente.
 */
private fun Context.openAppSettings() {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        startActivity(intent)
    } catch (error: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * Obtiene la Activity que aloja la composición desenvolviendo los `ContextWrapper`.
 */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
