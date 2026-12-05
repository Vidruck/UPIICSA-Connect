package mx.ipn.upiicsa.connect.shared.link

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mx.ipn.upiicsa.connect.shared.model.TransportType
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessageCodec
import mx.ipn.upiicsa.connect.shared.protocol.ChannelProtocolException
import mx.ipn.upiicsa.connect.shared.protocol.FrameReassembler
import mx.ipn.upiicsa.connect.shared.protocol.RustCoreBridgeContract
import mx.ipn.upiicsa.connect.shared.protocol.ServiceChannel
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Valores por omisión del enlace real por TCP compartidos entre escritorio y Android.
 */
object UpiicsaLinkDefaults {

    /**
     * Puerto TCP del servidor de escritorio (también usado en `adb reverse tcp:47800 tcp:47800`).
     */
    const val TCP_PORT = 47800

    /**
     * Puerto TCP de la escucha por Wi-Fi en la red local (solo si el usuario lo permite en el escritorio).
     */
    const val LAN_TCP_PORT = 47801

    /**
     * Tipo de servicio DNS-SD con el que el escritorio se anuncia en la red local.
     */
    const val MDNS_SERVICE_TYPE = "_upiicsa._tcp"

    /**
     * Intervalo entre latidos enviados por el ordenador.
     */
    const val HEARTBEAT_INTERVAL_MS = 1_000L

    /**
     * Tiempo sin latidos tras el cual el enlace se considera caído (igual a `LinkSupervisorConfig` en Rust).
     */
    const val HEARTBEAT_TIMEOUT_MS = 3_000L

    /**
     * Tiempo máximo para establecer la conexión TCP.
     */
    const val CONNECT_TIMEOUT_MS = 5_000
}

/**
 * Canal bidireccional de mensajes [ChannelMessage] sobre un socket TCP: cada mensaje viaja como `UpiicsaFrame`
 * serializada por el core y las lecturas parciales se reensamblan con [FrameReassembler].
 */
class FrameSocketChannel(
    private val socket: Socket,
    private val rustCore: RustCoreBridgeContract,
    private val medium: TransportType
) : Closeable {

    private val output = BufferedOutputStream(socket.getOutputStream())
    private val writeLock = Mutex()
    private var nextSequence = 1L

    @Volatile
    private var cipher: FrameCipher? = null

    @Volatile
    private var peerSealing = false

    /**
     * Mensajes con trama íntegra pero contenido no decodificable (descartados sin cerrar el enlace).
     */
    @Volatile
    var malformedMessages: Long = 0L
        private set

    /**
     * Indica si el socket sigue abierto.
     */
    val isOpen: Boolean
        get() = !socket.isClosed

    /**
     * Indica si el canal ya cifra los mensajes salientes.
     */
    val isEncrypted: Boolean
        get() = cipher != null

    /**
     * Activa el cifrado AES-256-GCM tras el emparejamiento. Desde aquí todo mensaje sale sellado salvo saludo,
     * emparejamiento y latidos ([ChannelMessageCodec.PLAINTEXT_TAGS]); al recibir el primer mensaje sellado del otro
     * extremo, cualquier otro mensaje en claro se descarta.
     */
    suspend fun enableEncryption(frameCipher: FrameCipher) {
        writeLock.withLock { cipher = frameCipher }
    }

    /**
     * Serializa el mensaje como trama del core y lo escribe en el socket de forma exclusiva.
     */
    suspend fun send(message: ChannelMessage) = sendRaw(message.channel, ChannelMessageCodec.encode(message))

    /**
     * Envía una carga útil ya codificada por el canal lógico indicado (por ejemplo, cuadros del monitor secundario).
     */
    suspend fun sendRaw(channel: ServiceChannel, payload: ByteArray) {
        withContext(Dispatchers.IO) {
            writeLock.withLock {
                val active = cipher
                val firstTag = payload.firstOrNull()?.toInt()?.and(0xFF)
                val wire = if (active != null && firstTag !in ChannelMessageCodec.PLAINTEXT_TAGS) {
                    ChannelMessageCodec.encode(ChannelMessage.Sealed(active.seal(payload, channelAad(channel))))
                } else {
                    payload
                }
                val frame = rustCore.encodeFrame(medium, channel, nextSequence, wire)
                nextSequence = (nextSequence + 1) and 0xFFFFFFFFL
                output.write(frame)
                output.flush()
            }
        }
    }

    /**
     * Flujo de mensajes entrantes; termina cuando el par cierra la conexión. Debe recolectarse una sola vez.
     * Cancelar la recolección cierra el socket, porque una lectura bloqueante de `java.net` no responde a la cancelación.
     */
    fun incoming(): Flow<ChannelMessage> = flow {
        coroutineScope {
            // [DECISIÓN TÉCNICA]: El vigilante cierra el socket en IO al cancelarse el ámbito para desbloquear `read` incluso sobre recolectores de un solo hilo; sin él, el hilo quedaría bloqueado hasta que el par cerrara.
            val watcher = launch(Dispatchers.IO) {
                try {
                    awaitCancellation()
                } finally {
                    close()
                }
            }
            // [DECISIÓN TÉCNICA]: Un socket ya cerrado termina el flujo como un cierre normal del par en lugar de lanzar `SocketException` al recolector (B-20).
            val input = try {
                socket.getInputStream()
            } catch (error: IOException) {
                watcher.cancel()
                return@coroutineScope
            }
            val reassembler = FrameReassembler(rustCore)
            val chunk = ByteArray(READ_CHUNK_BYTES)
            while (true) {
                // [DECISIÓN TÉCNICA]: Solo `input.read` salta a Dispatchers.IO en lugar de usar `.flowOn(Dispatchers.IO)`, porque `.flowOn` interpone un búfer y puede intentar descifrar `Sealed(IdentityProof)` antes de que el recolector ejecute `enableEncryption` al recibir `PairingKey`.
                val read = withContext(Dispatchers.IO) {
                    try {
                        input.read(chunk)
                    } catch (error: IOException) {
                        -1
                    }
                }
                if (read < 0) {
                    break
                }
                reassembler.feed(chunk, read)
                for (frame in reassembler.drainValidFrames()) {
                    val message = try {
                        unseal(frame.channel, frame.payload, ChannelMessageCodec.decode(frame.payload))
                    } catch (error: ChannelProtocolException) {
                        null
                    }
                    if (message == null) {
                        malformedMessages++
                    }
                    if (message != null) {
                        emit(message)
                    }
                }
            }
            watcher.cancel()
        }
    }

    /**
     * Descifra un mensaje sellado o valida uno en claro: tras el primer mensaje sellado del otro extremo solo se aceptan
     * en claro el saludo, el emparejamiento y los latidos. Retorna `null` si debe descartarse.
     */
    private fun unseal(channel: ServiceChannel, payload: ByteArray, message: ChannelMessage): ChannelMessage? {
        if (message !is ChannelMessage.Sealed) {
            val tag = payload.first().toInt() and 0xFF
            return message.takeIf { !peerSealing || tag in ChannelMessageCodec.PLAINTEXT_TAGS }
        }
        val active = cipher ?: return null
        val plain = active.open(message.ciphertext, channelAad(channel)) ?: return null
        peerSealing = true
        return ChannelMessageCodec.decodeOrNull(plain)?.takeIf { it !is ChannelMessage.Sealed }
    }

    /**
     * Cierra el socket; las lecturas pendientes terminan y el flujo [incoming] se completa.
     */
    override fun close() {
        runCatching { socket.close() }
    }

    companion object {
        private const val READ_CHUNK_BYTES = 16 * 1024
        private val CHANNEL_AADS = ServiceChannel.entries.associateWith { channel -> byteArrayOf(channel.wireId.toByte()) }

        /**
         * Arreglo AAD preasignado por canal lógico para evitar asignaciones en cada trama cifrada.
         */
        private fun channelAad(channel: ServiceChannel): ByteArray =
            CHANNEL_AADS.getValue(channel)

        /**
         * Abre una conexión TCP hacia el ordenador (por ejemplo `127.0.0.1` cuando existe `adb reverse`).
         */
        suspend fun connect(
            host: String,
            port: Int,
            rustCore: RustCoreBridgeContract,
            medium: TransportType,
            timeoutMs: Int = UpiicsaLinkDefaults.CONNECT_TIMEOUT_MS
        ): FrameSocketChannel = withContext(Dispatchers.IO) {
            val socket = Socket()
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            } catch (error: IOException) {
                socket.close()
                throw error
            }
            FrameSocketChannel(socket, rustCore, medium)
        }
    }
}
