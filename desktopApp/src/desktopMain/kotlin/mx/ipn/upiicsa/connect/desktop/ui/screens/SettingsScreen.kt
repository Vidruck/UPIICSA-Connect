package mx.ipn.upiicsa.connect.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mx.ipn.upiicsa.connect.desktop.ui.DesktopPanelController
import mx.ipn.upiicsa.connect.desktop.ui.DesktopPanelLocalState
import mx.ipn.upiicsa.connect.desktop.ui.ScreenColumn
import mx.ipn.upiicsa.connect.shared.model.ThemePreference
import mx.ipn.upiicsa.connect.shared.ui.components.MetricTile
import mx.ipn.upiicsa.connect.shared.ui.components.SectionCard
import mx.ipn.upiicsa.connect.shared.ui.components.ServiceToggleRow
import mx.ipn.upiicsa.connect.shared.ui.components.UpiicsaWordmark
import mx.ipn.upiicsa.connect.shared.ui.theme.UpiicsaThemeTokens

/**
 * Ajustes: tema visual, información del núcleo nativo y datos del proyecto.
 */
@Composable
fun SettingsScreen(controller: DesktopPanelController, local: DesktopPanelLocalState) {
    val tokens = UpiicsaThemeTokens.extendedColors
    val core by controller.coreInfo.collectAsState()
    ScreenColumn {
        SectionCard(title = "Apariencia", subtitle = "Identidad visual UPIICSA - IPN adaptable", icon = Icons.Rounded.Palette) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemePreference.entries.forEach { preference ->
                    FilterChip(
                        selected = local.themePreference == preference,
                        onClick = { controller.setThemePreference(preference) },
                        leadingIcon = {
                            Icon(
                                imageVector = when (preference) {
                                    ThemePreference.SYSTEM_AUTO -> Icons.Rounded.BrightnessAuto
                                    ThemePreference.LIGHT -> Icons.Rounded.LightMode
                                    ThemePreference.DARK -> Icons.Rounded.DarkMode
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = { Text(preference.displayLabel) }
                    )
                }
            }
        }
        SectionCard(title = "Núcleo nativo", subtitle = "core-rust: transporte, protocolo, DSP y CRC32", icon = Icons.Rounded.Memory) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MetricTile(
                    icon = Icons.Rounded.Memory,
                    label = "Versión del core",
                    value = core.version,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    icon = Icons.Rounded.Info,
                    label = if (core.nativeBacked) "Binario Rust cargado vía JNA" else "Simulación Kotlin (sin binario)",
                    value = if (core.nativeBacked) "Nativo" else "Simulado",
                    accent = if (core.nativeBacked) tokens.success else tokens.warning,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = "Los instaladores incluyen el binario nativo; en desarrollo compile core-rust (./gradlew :desktopApp:buildRustCore) o indique la ruta con " +
                    "-Dupiicsa.core.lib.path / UPIICSA_CORE_LIB.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        SectionCard(title = "Enlace con el teléfono", subtitle = "Activo: ${core.linkMode.label}", icon = Icons.Rounded.Usb) {
            ServiceToggleRow(
                icon = Icons.Rounded.Usb,
                title = "Enlace real por cable USB",
                subtitle = when {
                    core.linkMode.lockedByEnvironment -> "Fijado al iniciar con UPIICSA_ENLACE / -Dupiicsa.enlace"
                    core.realLinkPreferred != core.linkMode.realActive -> "Reinicie la app para aplicar el cambio"
                    else -> "Se aplica al iniciar la app"
                },
                checked = core.realLinkPreferred,
                onCheckedChange = controller::setRealLinkPreferred,
                enabled = !core.linkMode.lockedByEnvironment
            )
            ServiceToggleRow(
                icon = Icons.Rounded.Wifi,
                title = "Permitir conexión por Wi-Fi (red local)",
                subtitle = when {
                    core.wifiAllowed != core.linkMode.wifiActive -> "Reinicie la app para aplicar el cambio"
                    core.linkMode.wifiActive -> "Escuchando en el puerto 47801; el teléfono la encuentra solo. Exige confirmar el PIN"
                    else -> "Apagado: solo cable USB"
                },
                checked = core.wifiAllowed,
                onCheckedChange = controller::setWifiLinkAllowed,
                enabled = core.realLinkPreferred
            )
            Text(
                text = "El enlace real viene activo por omisión (portapapeles y notificaciones del sistema). Desactívalo si deseas probar la app en modo simulado sin teléfono. " +
                    "Conecte el teléfono por USB con depuración activada, pulse Conectar aquí y luego en la app Android.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        SectionCard(
            title = "Identidad y equipos de confianza",
            subtitle = if (core.localFingerprintShort.isBlank()) "Identidad persistente EC P-256" else "Huella local: ${core.localFingerprintShort}",
            icon = Icons.Rounded.VerifiedUser
        ) {
            if (core.trustedPeers.isEmpty()) {
                Text(
                    text = "Aún no hay teléfonos guardados. Tras confirmar el PIN en ambos equipos por primera vez, el teléfono se recordará automáticamente.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    core.trustedPeers.forEach { peer ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(peer.deviceName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${peer.deviceId} · ${peer.fingerprint.take(16).uppercase().chunked(4).joinToString("-")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(onClick = { controller.revokeTrustedPeer(peer.fingerprint) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("  Olvidar")
                            }
                        }
                    }
                }
            }
        }
        SectionCard(title = "Acerca de", icon = Icons.Rounded.Info) {
            UpiicsaWordmark(subtitle = "Escritorio ${controller.platformLabel} · Versión 1.0.1")
            Text(
                text = "Plataforma de convergencia entre equipos de escritorio Windows / GNU/Linux y dispositivos Android. " +
                    "Todos los derechos reservados al equipo desarrollador.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
