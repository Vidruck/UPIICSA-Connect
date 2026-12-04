package mx.ipn.upiicsa.connect.shared.protocol

import mx.ipn.upiicsa.connect.shared.model.ConnectionDirection
import mx.ipn.upiicsa.connect.shared.model.NotificationResolutionAction
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * Pruebas del códec Kotlin y su compatibilidad byte a byte con core-rust/src/protocol.rs.
 */
class ChannelMessageCodecTest {

    /**
     * Verifica la ida y vuelta de todos los tipos de mensaje.
     */
    @Test
    fun idaYVueltaDeTodosLosMensajes() {
        val mensajes = listOf(
            ChannelMessage.NotificationReply("notif-1", "Voy en camino | llego 14:30"),
            ChannelMessage.NotificationMarkRead("notif-2"),
            ChannelMessage.NotificationDismiss("notif-3"),
            ChannelMessage.NotificationPosted("notif-4", "WhatsApp", "com.whatsapp", "Equipo UPIICSA", "¿Llegas a la reunión?", true),
            ChannelMessage.ClipboardText(ContentOrigin.MOBILE, "Código: ñandú ✓"),
            ChannelMessage.CameraMicCommand(cameraEnabled = true, microphoneEnabled = false, useBackCamera = true),
            ChannelMessage.MusicModeCommand(enabled = true, gainMilli = 1150),
            ChannelMessage.HandshakeHello(ConnectionDirection.MOBILE_TO_DESKTOP, "Pixel 8 Pro", 482_913),
            ChannelMessage.Heartbeat(1_700_000_000_123L),
            ChannelMessage.AudioPcmChunk(AudioStreamKind.MUSIC_MODE, 9, 48_000, 2, byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7)),
            ChannelMessage.VideoFrame(3, 1280, 720, byteArrayOf(-1, -40, -1, -39)),
            ChannelMessage.PairingCommit(ByteArray(32) { 7 }),
            ChannelMessage.PairingKey(byteArrayOf(0x30, 0x59, 1, 2), ByteArray(16) { 9 }),
            ChannelMessage.PairingConfirm(true),
            ChannelMessage.CodecSupport(h264 = true, opus = false),
            ChannelMessage.DisplayCommand(true, 1920, 1080, 60, true),
            ChannelMessage.DisplayVideoChunk(8, 1920, 1080, byteArrayOf(0, 0, 0, 1, 0x65)),
            ChannelMessage.TouchInput(1, 5_000, 10_000),
            ChannelMessage.EncodedVideoFrame(4, true, 270, 1280, 720, byteArrayOf(0, 0, 0, 1, 0x67)),
            ChannelMessage.EncodedAudioChunk(AudioStreamKind.MICROPHONE, 2, 48_000, 1, byteArrayOf(-4, -1, -2)),
            ChannelMessage.Sealed(byteArrayOf(1, 2, 3, 4, 5)),
            ChannelMessage.IdentityProof("android-abc123", "Pixel 8 Pro", byteArrayOf(0x30, 0x59, 1, 2), byteArrayOf(0x30, 0x45, 3, 4))
        )
        for (mensaje in mensajes) {
            assertEquals(mensaje, ChannelMessageCodec.decode(ChannelMessageCodec.encode(mensaje)))
        }
    }

    /**
     * Verifica los mismos vectores binarios fijados en la prueba Rust `prueba_vector_binario_compartido_con_kotlin`.
     */
    @Test
    fun vectoresBinariosCompartidosConRust() {
        val respuesta = ChannelMessageCodec.encode(ChannelMessage.NotificationReply("n1", "Ok"))
        assertContentEquals(byteArrayOf(0x10, 0, 2, 'n'.code.toByte(), '1'.code.toByte(), 0, 2, 'O'.code.toByte(), 'k'.code.toByte()), respuesta)
        val musica = ChannelMessageCodec.encode(ChannelMessage.MusicModeCommand(true, 1150))
        assertContentEquals(byteArrayOf(0x40, 1, 0x04, 0x7E), musica)
        val aviso = ChannelMessageCodec.encode(ChannelMessage.NotificationPosted("n1", "Wa", "w", "Al", "Hi", true))
        val esperado = listOf(0x13, 0, 2, 'n', '1', 0, 2, 'W', 'a', 0, 1, 'w', 0, 2, 'A', 'l', 0, 2, 'H', 'i', 1)
            .map { if (it is Char) it.code.toByte() else (it as Int).toByte() }
            .toByteArray()
        assertContentEquals(esperado, aviso)
        val saludo = ChannelMessageCodec.encode(ChannelMessage.HandshakeHello(ConnectionDirection.MOBILE_TO_DESKTOP, "Px", 482_913, 1))
        assertContentEquals(byteArrayOf(0x50, 2, 0, 2, 'P'.code.toByte(), 'x'.code.toByte(), 0, 0x07, 0x5E, 0x61, 0, 1), saludo)
    }

    /**
     * Verifica los vectores multimedia fijados en la prueba Rust `prueba_vectores_multimedia_compartidos_con_kotlin`.
     */
    @Test
    fun vectoresMultimediaCompartidosConRust() {
        val audio = ChannelMessage.AudioPcmChunk(AudioStreamKind.MICROPHONE, 7, 48_000, 1, byteArrayOf(1, 2, 3, 4))
        assertContentEquals(
            byteArrayOf(0x41, 2, 0, 0, 0, 7, 0, 0, 0xBB.toByte(), 0x80.toByte(), 1, 0, 0, 0, 4, 1, 2, 3, 4),
            ChannelMessageCodec.encode(audio)
        )
        assertEquals(ServiceChannel.WEBCAM_MIC_STREAM, audio.channel)
        assertEquals(audio, ChannelMessageCodec.decode(ChannelMessageCodec.encode(audio)))
        val cuadro = ChannelMessage.VideoFrame(1, 640, 480, byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        assertContentEquals(
            byteArrayOf(0x31, 0, 0, 0, 1, 0x02, 0x80.toByte(), 0x01, 0xE0.toByte(), 0, 0, 0, 2, 0xFF.toByte(), 0xD8.toByte()),
            ChannelMessageCodec.encode(cuadro)
        )
        assertEquals(
            ProtocolErrorKind.INVALID_ENUM_VALUE,
            assertFailsWith<ChannelProtocolException> {
                ChannelMessageCodec.decode(byteArrayOf(0x41, 1, 0, 0, 0, 0, 0, 0, 0xBB.toByte(), 0x80.toByte(), 3, 0, 0, 0, 0))
            }.kind
        )
        assertEquals(
            ProtocolErrorKind.TEXT_TOO_LONG,
            assertFailsWith<ChannelProtocolException> {
                ChannelMessageCodec.decode(byteArrayOf(0x31, 0, 0, 0, 1, 0, 1, 0, 1, -1, -1, -1, -1))
            }.kind
        )
        assertContentEquals(
            byteArrayOf(0x52, 0, 0, 0, 1, 0xAA.toByte(), 0, 0, 0, 2, 0xBB.toByte(), 0xCC.toByte()),
            ChannelMessageCodec.encode(ChannelMessage.PairingKey(byteArrayOf(0xAA.toByte()), byteArrayOf(0xBB.toByte(), 0xCC.toByte())))
        )
        assertContentEquals(byteArrayOf(0x51, 0, 0, 0, 2, 1, 2), ChannelMessageCodec.encode(ChannelMessage.PairingCommit(byteArrayOf(1, 2))))
        assertContentEquals(byteArrayOf(0x53, 1), ChannelMessageCodec.encode(ChannelMessage.PairingConfirm(true)))
        assertContentEquals(byteArrayOf(0x7F, 0xAB.toByte(), 0xCD.toByte()), ChannelMessageCodec.encode(ChannelMessage.Sealed(byteArrayOf(0xAB.toByte(), 0xCD.toByte()))))
        assertContentEquals(
            byteArrayOf(0x32, 0, 0, 0, 1, 1, 0, 90, 0, 2, 0, 3, 0, 0, 0, 1, 7),
            ChannelMessageCodec.encode(ChannelMessage.EncodedVideoFrame(1, true, 90, 2, 3, byteArrayOf(7)))
        )
        assertContentEquals(
            byteArrayOf(0x42, 1, 0, 0, 0, 1, 0, 0, 0xBB.toByte(), 0x80.toByte(), 2, 0, 0, 0, 1, 9),
            ChannelMessageCodec.encode(ChannelMessage.EncodedAudioChunk(AudioStreamKind.MUSIC_MODE, 1, 48_000, 2, byteArrayOf(9)))
        )
        assertContentEquals(byteArrayOf(0x54, 1, 1), ChannelMessageCodec.encode(ChannelMessage.CodecSupport(true, true)))
        assertEquals(
            ProtocolErrorKind.INVALID_ENUM_VALUE,
            assertFailsWith<ChannelProtocolException> {
                ChannelMessageCodec.decode(byteArrayOf(0x32, 0, 0, 0, 1, 1, 0, 45, 0, 2, 0, 3, 0, 0, 0, 0))
            }.kind
        )
        assertContentEquals(byteArrayOf(0x70, 2, 0, 1, 0, 2), ChannelMessageCodec.encode(ChannelMessage.TouchInput(2, 1, 2)))
        assertContentEquals(byteArrayOf(0x34, 1, 0, 2, 0, 3, 60, 0), ChannelMessageCodec.encode(ChannelMessage.DisplayCommand(true, 2, 3, 60, false)))
        assertEquals(
            ProtocolErrorKind.INVALID_ENUM_VALUE,
            assertFailsWith<ChannelProtocolException> { ChannelMessageCodec.decode(byteArrayOf(0x70, 0, 0x27, 0x11, 0, 0)) }.kind
        )
        assertContentEquals(
            byteArrayOf(0x55, 0, 3, 'i'.code.toByte(), 'd'.code.toByte(), '1'.code.toByte(), 0, 2, 'P'.code.toByte(), 'x'.code.toByte(), 0, 0, 0, 2, 1, 2, 0, 0, 0, 1, 3),
            ChannelMessageCodec.encode(ChannelMessage.IdentityProof("id1", "Px", byteArrayOf(1, 2), byteArrayOf(3)))
        )
        assertEquals(3, ChannelMessageCodec.PROTOCOL_VERSION)
    }

    /**
     * Verifica el rechazo de cargas útiles malformadas con el tipo de error esperado.
     */
    @Test
    fun rechazoDeMensajesMalformados() {
        val casos = mapOf(
            byteArrayOf() to ProtocolErrorKind.EMPTY_PAYLOAD,
            byteArrayOf(0x99.toByte()) to ProtocolErrorKind.UNKNOWN_TAG,
            byteArrayOf(0x11, 0, 5, 'a'.code.toByte()) to ProtocolErrorKind.TRUNCATED,
            byteArrayOf(0x11, 0, 2, 0xFF.toByte(), 0xFE.toByte()) to ProtocolErrorKind.INVALID_UTF8,
            byteArrayOf(0x30, 1, 2, 0) to ProtocolErrorKind.INVALID_ENUM_VALUE,
            byteArrayOf(0x11, 0, 1, 'a'.code.toByte(), 0) to ProtocolErrorKind.TRAILING_BYTES
        )
        for ((bytes, esperado) in casos) {
            val error = assertFailsWith<ChannelProtocolException> { ChannelMessageCodec.decode(bytes) }
            assertEquals(esperado, error.kind)
        }
        assertNull(ChannelMessageCodec.decodeOrNull(byteArrayOf(0x60, 1)))
    }

    /**
     * Verifica la conversión de acciones de dominio en mensajes y su canal lógico.
     */
    @Test
    fun conversionDeAccionesDeResolucion() {
        val mensaje = ChannelMessage.fromResolution(NotificationResolutionAction.Dismiss("x"))
        assertEquals(ChannelMessage.NotificationDismiss("x"), mensaje)
        assertEquals(ServiceChannel.NOTIFICATION_RESOLUTION, mensaje.channel)
        assertEquals(ServiceChannel.SESSION_CONTROL, ChannelMessage.Heartbeat(1).channel)
    }
}
