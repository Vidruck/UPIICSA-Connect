package mx.ipn.upiicsa.connect.shared.link

import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Pruebas del emparejamiento ECDH P-256 con compromiso y código SAS de 6 dígitos.
 */
class PairingHandshakeTest {

    /**
     * Verifica que ambos extremos obtengan el mismo código en un intercambio honesto.
     */
    @Test
    fun intercambioHonestoProduceElMismoCodigo() {
        val phone = PhonePairing()
        val desktop = DesktopPairing()
        val desktopKey = assertNotNull(desktop.onCommit(phone.commit()))
        val (phoneKey, phoneOutcome) = assertNotNull(phone.onDesktopKey(desktopKey))
        val desktopOutcome = assertNotNull(desktop.onPhoneKey(phoneKey))
        assertEquals(phoneOutcome.pin, desktopOutcome.pin)
        assertTrue(phoneOutcome.pin in 0..999_999)
        assertContentEquals(phoneOutcome.keys.phoneToDesktop, desktopOutcome.keys.phoneToDesktop)
        assertContentEquals(phoneOutcome.keys.desktopToPhone, desktopOutcome.keys.desktopToPhone)
        assertFalse(phoneOutcome.keys.phoneToDesktop.contentEquals(phoneOutcome.keys.desktopToPhone))
    }

    /**
     * Verifica que una clave revelada distinta de la comprometida se rechace (intermediario que cambia la clave).
     */
    @Test
    fun claveQueNoCoincideConElCompromisoSeRechaza() {
        val phone = PhonePairing()
        val desktop = DesktopPairing()
        val desktopKey = assertNotNull(desktop.onCommit(phone.commit()))
        assertNotNull(phone.onDesktopKey(desktopKey))
        val impostor = PairingKeyMaterial.generate()
        assertNull(desktop.onPhoneKey(ChannelMessage.PairingKey(impostor.publicKey, impostor.nonce)))
    }

    /**
     * Verifica que un intermediario con sus propias claves produzca códigos distintos en cada lado.
     */
    @Test
    fun intermediarioProduceCodigosDistintos() {
        val phone = PhonePairing()
        val desktop = DesktopPairing()
        val mitmToDesktop = PhonePairing()
        val mitmToPhone = DesktopPairing()
        val keyForPhone = assertNotNull(mitmToPhone.onCommit(phone.commit()))
        val (phoneKey, phoneOutcome) = assertNotNull(phone.onDesktopKey(keyForPhone))
        val phoneSas = phoneOutcome.pin
        val mitmSasWithPhone = assertNotNull(mitmToPhone.onPhoneKey(phoneKey)).pin
        val keyFromDesktop = assertNotNull(desktop.onCommit(mitmToDesktop.commit()))
        val (mitmKey, _) = assertNotNull(mitmToDesktop.onDesktopKey(keyFromDesktop))
        val desktopSas = assertNotNull(desktop.onPhoneKey(mitmKey)).pin
        assertEquals(phoneSas, mitmSasWithPhone)
        assertNotEquals(phoneSas, desktopSas, "Probabilidad de coincidencia 1 en 10^6")
    }

    /**
     * Verifica el rechazo de claves basura, compromisos repetidos y claves sin compromiso previo.
     */
    @Test
    fun rechazaEntradasInvalidas() {
        val desktop = DesktopPairing()
        assertNull(desktop.onPhoneKey(ChannelMessage.PairingKey(byteArrayOf(1), byteArrayOf(2))))
        val commit = PhonePairing().commit()
        assertNotNull(desktop.onCommit(commit))
        assertNull(desktop.onCommit(commit))
        assertNull(PhonePairing().onDesktopKey(ChannelMessage.PairingKey(byteArrayOf(0x30, 1, 2), ByteArray(16))))
        assertNull(DesktopPairing().onCommit(ChannelMessage.PairingCommit(byteArrayOf(1, 2, 3))))
    }

    /**
     * Verifica el cifrado AES-GCM: ida y vuelta, rechazo de alteraciones, de canal cambiado y de repeticiones.
     */
    @Test
    fun cifradoDeTramas() {
        val keys = SessionKeys(ByteArray(32) { 1 }, ByteArray(32) { 2 })
        val phone = keys.phoneCipher()
        val desktop = keys.desktopCipher()
        val first = phone.seal("hola".encodeToByteArray(), byteArrayOf(2))
        val second = phone.seal("hola".encodeToByteArray(), byteArrayOf(2))
        assertFalse(first.contentEquals(second), "Nonces distintos producen cifrados distintos")
        assertEquals("hola", desktop.open(first, byteArrayOf(2))?.decodeToString())
        assertNull(desktop.open(first, byteArrayOf(2)), "Repetición rechazada")
        val tampered = second.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertNull(desktop.open(tampered, byteArrayOf(2)))
        assertNull(desktop.open(second, byteArrayOf(3)), "Canal cambiado rechazado")
        assertEquals("hola", desktop.open(second, byteArrayOf(2))?.decodeToString())
        assertEquals(32, Hkdf.derive(byteArrayOf(1), byteArrayOf(2), byteArrayOf(3)).size)
    }
}
