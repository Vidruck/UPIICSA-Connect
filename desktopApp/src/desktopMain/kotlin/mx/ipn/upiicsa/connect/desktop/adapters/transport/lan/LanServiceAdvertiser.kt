package mx.ipn.upiicsa.connect.desktop.adapters.transport.lan

import mx.ipn.upiicsa.connect.shared.link.UpiicsaLinkDefaults
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import javax.jmdns.JmDNS
import javax.jmdns.ServiceInfo

/**
 * Anuncia el escritorio en la red local por DNS-SD/mDNS (`_upiicsa._tcp`) con JmDNS para que la app Android lo
 * encuentre con `NsdManager` sin escribir direcciones IP. Solo se usa si el usuario permitió el Wi-Fi.
 */
class LanServiceAdvertiser private constructor(private val jmdns: JmDNS) : Closeable {

    /**
     * Retira el anuncio y libera los hilos de JmDNS.
     */
    override fun close() {
        runCatching {
            jmdns.unregisterAllServices()
            jmdns.close()
        }
    }

    companion object {
        /**
         * Nombre visible del servicio a partir del nombre del equipo.
         */
        fun serviceName(hostName: String): String = "UPIICSA-Connect ($hostName)".take(MAX_NAME_CHARS)

        /**
         * Registra el servicio en `port`; retorna `null` si no hay red disponible.
         */
        fun start(port: Int): LanServiceAdvertiser? = try {
            val address = InetAddress.getLocalHost()
            val jmdns = JmDNS.create(address)
            jmdns.registerService(
                ServiceInfo.create("${UpiicsaLinkDefaults.MDNS_SERVICE_TYPE}.local.", serviceName(address.hostName), port, "UPIICSA-Connect")
            )
            LanServiceAdvertiser(jmdns)
        } catch (error: IOException) {
            null
        }

        private const val MAX_NAME_CHARS = 63
    }
}
