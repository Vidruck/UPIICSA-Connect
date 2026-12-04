package mx.ipn.upiicsa.connect.android.model

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import mx.ipn.upiicsa.connect.shared.link.UpiicsaLinkDefaults
import mx.ipn.upiicsa.connect.shared.model.RemoteDeviceDescriptor
import mx.ipn.upiicsa.connect.shared.model.TransportType
import java.util.concurrent.ConcurrentHashMap

/**
 * Ordenador anunciado en la red local.
 */
data class LanDesktop(val name: String, val host: String, val port: Int) {

    /**
     * Descriptor para la lista de ordenadores de la pestaña Enlace.
     */
    fun toDescriptor(): RemoteDeviceDescriptor = RemoteDeviceDescriptor(
        deviceId = "$ID_PREFIX$host:$port",
        deviceName = "$name (Wi-Fi)",
        modelName = "Red local · $host",
        androidSdkVersion = null,
        availableTransports = listOf(TransportType.WIFI_LAN),
        preferredTransport = TransportType.WIFI_LAN
    )

    companion object {
        /**
         * Prefijo de los identificadores de ordenadores encontrados por Wi-Fi.
         */
        const val ID_PREFIX = "lan:"

        private val hostPattern = Regex("""^[A-Za-z0-9.\-]{1,253}$""")

        /**
         * Interpreta una dirección escrita por el usuario (`192.168.1.20` o `192.168.1.20:47801`); `null` si no es válida.
         * Sirve cuando el ordenador está en otra subred y el anuncio DNS-SD (multicast) no llega.
         */
        fun parseManual(address: String, defaultPort: Int): LanDesktop? {
            val text = address.trim()
            val host = text.substringBeforeLast(':').takeIf { ':' in text } ?: text
            val port = if (':' in text) text.substringAfterLast(':').toIntOrNull() ?: return null else defaultPort
            if (!hostPattern.matches(host) || port !in 1..65_535) {
                return null
            }
            return LanDesktop("Ordenador $host", host, port)
        }
    }
}

/**
 * Descubrimiento (capa Model) de ordenadores con UPIICSA-Connect en la red Wi-Fi mediante DNS-SD (`NsdManager`), sin
 * escribir direcciones IP. Emite la lista vigente cada vez que aparece o desaparece un equipo.
 */
class AndroidLanDiscoveryRepository(private val context: Context) {

    /**
     * Lista viva de ordenadores; la búsqueda se detiene al cancelar la recolección.
     */
    fun desktops(): Flow<List<LanDesktop>> = callbackFlow {
        val manager = context.getSystemService(NsdManager::class.java)
        if (manager == null) {
            close()
            return@callbackFlow
        }
        val found = ConcurrentHashMap<String, LanDesktop>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit

            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                close()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val host = info.host?.hostAddress ?: return
                        found[info.serviceName] = LanDesktop(info.serviceName, host, info.port)
                        trySend(found.values.sortedBy { it.name })
                    }
                })
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                found.remove(serviceInfo.serviceName)
                trySend(found.values.sortedBy { it.name })
            }
        }
        manager.discoverServices("${UpiicsaLinkDefaults.MDNS_SERVICE_TYPE}.", NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose { runCatching { manager.stopServiceDiscovery(listener) } }
    }
}
