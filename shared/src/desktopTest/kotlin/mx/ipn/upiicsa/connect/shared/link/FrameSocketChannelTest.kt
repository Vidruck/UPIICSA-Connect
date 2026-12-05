package mx.ipn.upiicsa.connect.shared.link

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mx.ipn.upiicsa.connect.shared.model.TransportType
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessageCodec
import mx.ipn.upiicsa.connect.shared.protocol.ContentOrigin
import mx.ipn.upiicsa.connect.shared.protocol.DummyRustCoreBridge
import mx.ipn.upiicsa.connect.shared.protocol.ServiceChannel
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pruebas del canal de sockets compartido entre escritorio y Android.
 */
class FrameSocketChannelTest {

    private val core = DummyRustCoreBridge()

    /**
     * Verifica que cancelar la recolección (por ejemplo con `first`) cierre el socket en lugar de bloquear el hilo lector.
     */
    @Test
    fun cancelarLaRecoleccionCierraElSocket(): Unit = runBlocking {
        ServerSocket().use { server ->
            server.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
            withTimeout(5_000) {
                val accepted = async(Dispatchers.IO) { server.accept() }
                val client = FrameSocketChannel.connect("127.0.0.1", server.localPort, core, TransportType.USB_CABLE)
                val peer = FrameSocketChannel(accepted.await(), core, TransportType.USB_CABLE)
                peer.send(ChannelMessage.Heartbeat(7L))
                assertEquals(ChannelMessage.Heartbeat(7L), client.incoming().first())
                assertFalse(client.isOpen)
                peer.close()
            }
        }
    }

    /**
     * Verifica (B-20) que volver a recolectar sobre un socket ya cerrado termine el flujo vacío en lugar de lanzar
     * `SocketException` al recolector, que en Android corre en el hilo principal.
     */
    @Test
    fun recolectarTrasElCierreTerminaSinExcepcion(): Unit = runBlocking {
        ServerSocket().use { server ->
            server.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
            withTimeout(5_000) {
                val accepted = async(Dispatchers.IO) { server.accept() }
                val client = FrameSocketChannel.connect("127.0.0.1", server.localPort, core, TransportType.USB_CABLE)
                val peer = FrameSocketChannel(accepted.await(), core, TransportType.USB_CABLE)
                client.close()
                assertEquals(emptyList(), client.incoming().toList())
                peer.close()
            }
        }
    }

    /**
     * Verifica el canal cifrado: los mensajes de datos viajan sellados, los latidos en claro y, tras el primer mensaje
     * sellado, un mensaje de datos en claro (inyectado) se descarta.
     */
    @Test
    fun canalCifradoTrasElEmparejamiento(): Unit = runBlocking {
        ServerSocket().use { server ->
            server.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
            withTimeout(5_000) {
                val accepted = async(Dispatchers.IO) { server.accept() }
                val socket = Socket(InetAddress.getLoopbackAddress(), server.localPort)
                val phone = FrameSocketChannel(socket, core, TransportType.WIFI_LAN)
                val attacker = FrameSocketChannel(socket, core, TransportType.WIFI_LAN)
                val desktop = FrameSocketChannel(accepted.await(), core, TransportType.WIFI_LAN)
                val keys = SessionKeys(ByteArray(32) { 3 }, ByteArray(32) { 4 })
                phone.enableEncryption(keys.phoneCipher())
                desktop.enableEncryption(keys.desktopCipher())
                val received = async { desktop.incoming().take(3).toList() }
                phone.send(ChannelMessage.ClipboardText(ContentOrigin.MOBILE, "secreto"))
                attacker.sendRaw(ServiceChannel.CLIPBOARD_SYNC, ChannelMessageCodec.encode(ChannelMessage.ClipboardText(ContentOrigin.MOBILE, "inyectado")))
                phone.send(ChannelMessage.Heartbeat(5L))
                phone.send(ChannelMessage.ClipboardText(ContentOrigin.MOBILE, "segundo"))
                assertEquals(
                    listOf(
                        ChannelMessage.ClipboardText(ContentOrigin.MOBILE, "secreto"),
                        ChannelMessage.Heartbeat(5L),
                        ChannelMessage.ClipboardText(ContentOrigin.MOBILE, "segundo")
                    ),
                    received.await()
                )
                assertTrue(phone.isEncrypted)
                phone.close()
                desktop.close()
            }
        }
    }

    /**
     * Regresión P1: cifrado y descifrado bidireccional concurrente reutilizando los objetos `Cipher` por sentido.
     */
    @Test
    fun cifradoBidireccionalReutilizaCipher() = runBlocking {
        val keys = SessionKeys(ByteArray(32) { 7 }, ByteArray(32) { 9 })
        val phoneCipher = keys.phoneCipher()
        val desktopCipher = keys.desktopCipher()
        val sendJob = async(Dispatchers.Default) {
            (0 until 40).map { index ->
                val aad = byteArrayOf(ServiceChannel.CLIPBOARD_SYNC.wireId.toByte())
                phoneCipher.seal("msg-$index".encodeToByteArray(), aad)
            }
        }
        val reverseJob = async(Dispatchers.Default) {
            (0 until 40).map { index ->
                val aad = byteArrayOf(ServiceChannel.NOTIFICATION_RESOLUTION.wireId.toByte())
                desktopCipher.seal("ack-$index".encodeToByteArray(), aad)
            }
        }
        val forward = sendJob.await()
        val reverse = reverseJob.await()
        forward.forEachIndexed { index, sealed ->
            val opened = desktopCipher.open(sealed, byteArrayOf(ServiceChannel.CLIPBOARD_SYNC.wireId.toByte()))
            assertEquals("msg-$index", opened?.decodeToString())
        }
        reverse.forEachIndexed { index, sealed ->
            val opened = phoneCipher.open(sealed, byteArrayOf(ServiceChannel.NOTIFICATION_RESOLUTION.wireId.toByte()))
            assertEquals("ack-$index", opened?.decodeToString())
        }
    }
}
