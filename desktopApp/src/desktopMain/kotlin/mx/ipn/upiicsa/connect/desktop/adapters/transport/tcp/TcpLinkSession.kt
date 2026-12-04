package mx.ipn.upiicsa.connect.desktop.adapters.transport.tcp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mx.ipn.upiicsa.connect.shared.link.FrameSocketChannel
import mx.ipn.upiicsa.connect.shared.link.UpiicsaLinkDefaults
import mx.ipn.upiicsa.connect.shared.model.TransportType
import mx.ipn.upiicsa.connect.shared.protocol.RustCoreBridgeContract
import java.io.Closeable
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketException
import java.net.SocketTimeoutException

/**
 * Servidor TCP del ordenador que acepta un único teléfono a la vez y comparte el canal activo
 * entre el adaptador de transporte y el adaptador de eventos del teléfono.
 */
class TcpLinkSession(
    private val rustCore: RustCoreBridgeContract,
    private val requestedPort: Int = UpiicsaLinkDefaults.TCP_PORT,
    private val bindAddress: InetAddress = InetAddress.getLoopbackAddress(),
    private val lanPort: Int? = null
) : Closeable {

    private var serverSocket: ServerSocket? = null
    private var boundPort: Int? = null
    private var lanServerSocket: ServerSocket? = null

    /**
     * Indica si se aceptan teléfonos por Wi-Fi en la red local.
     */
    val lanEnabled: Boolean
        get() = lanPort != null

    @Volatile
    private var channel: FrameSocketChannel? = null

    /**
     * Abre el socket de escucha si aún no existe y retorna el puerto efectivo (útil cuando se solicita el puerto 0).
     */
    @Synchronized
    fun listen(): Int {
        val server = serverSocket ?: ServerSocket().apply {
            reuseAddress = true
            // [DECISIÓN TÉCNICA]: Solo se escucha en loopback: el cable USB llega por `adb reverse` y no se expone un puerto sin mTLS en la LAN.
            bind(InetSocketAddress(bindAddress, boundPort ?: requestedPort), 1)
        }.also {
            serverSocket = it
            // [DECISIÓN TÉCNICA]: Al reabrir tras cancelar una espera se conserva el puerto efectivo (el túnel adb reverse y las pruebas con puerto 0 apuntan a él).
            boundPort = it.localPort
        }
        return server.localPort
    }

    /**
     * Abre la escucha en todas las interfaces para Wi-Fi y retorna el puerto efectivo; `null` si el Wi-Fi no se permitió.
     */
    @Synchronized
    fun listenLan(): Int? {
        val port = lanPort ?: return null
        val server = lanServerSocket ?: ServerSocket().apply {
            reuseAddress = true
            // [DECISIÓN TÉCNICA]: Por Wi-Fi solo se escucha si el usuario lo permitió; el canal se cifra tras el emparejamiento y no circulan datos hasta confirmar el PIN en ambos equipos.
            bind(InetSocketAddress(port), 1)
        }.also { lanServerSocket = it }
        return server.localPort
    }

    /**
     * Espera a que el teléfono se conecte (máximo `timeoutMs`) reemplazando cualquier canal anterior; `null` si no llegó.
     * Con `TransportType.WIFI_LAN` espera en el puerto de la red local.
     */
    suspend fun awaitPhone(medium: TransportType, timeoutMs: Int): FrameSocketChannel? = withContext(Dispatchers.IO) {
        closeChannel()
        if (medium == TransportType.WIFI_LAN) {
            restartLan()
        }
        val server = if (medium == TransportType.WIFI_LAN) {
            listenLan() ?: return@withContext null
            checkNotNull(lanServerSocket)
        } else {
            listen()
            checkNotNull(serverSocket)
        }
        server.soTimeout = timeoutMs
        try {
            val socket = server.accept()
            socket.tcpNoDelay = true
            FrameSocketChannel(socket, rustCore, medium).also { channel = it }
        } catch (error: SocketTimeoutException) {
            null
        } catch (error: SocketException) {
            // [DECISIÓN TÉCNICA]: Un intento de conexión más reciente cerró el socket de escucha para cancelar esta espera.
            null
        }
    }

    /**
     * Cierra los sockets de escucha para cancelar una espera en curso y descartar conexiones viejas encoladas (por
     * ejemplo, intentos fallidos por Wi-Fi); la siguiente espera los vuelve a abrir.
     */
    @Synchronized
    fun restartServers() {
        serverSocket?.close()
        serverSocket = null
        lanServerSocket?.close()
        lanServerSocket = null
    }

    /**
     * Vacía la cola de conexiones Wi-Fi no aceptadas (intentos viejos o sondeos de la red) reabriendo su socket.
     */
    @Synchronized
    private fun restartLan() {
        lanServerSocket?.close()
        lanServerSocket = null
    }

    /**
     * Canal activo si sigue abierto.
     */
    fun activeChannel(): FrameSocketChannel? = channel?.takeIf { it.isOpen }

    /**
     * Cierra el canal con el teléfono manteniendo el servidor a la escucha; si [expected] no es nulo, evita cerrar un
     * canal nuevo aceptado entretanto y cierra únicamente esa instancia obsoleta.
     */
    @Synchronized
    fun closeChannel(expected: FrameSocketChannel? = null) {
        if (expected != null && channel !== expected) {
            expected.close()
            return
        }
        channel?.close()
        channel = null
    }

    /**
     * Cierra el canal y el servidor.
     */
    @Synchronized
    override fun close() {
        closeChannel()
        serverSocket?.close()
        serverSocket = null
        lanServerSocket?.close()
        lanServerSocket = null
    }
}
