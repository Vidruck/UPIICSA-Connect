package mx.ipn.upiicsa.connect.shared.link

import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import kotlin.test.Test
import kotlin.test.assertEquals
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
        val (phoneKey, phoneSas) = assertNotNull(phone.onDesktopKey(desktopKey))
        val desktopSas = assertNotNull(desktop.onPhoneKey(phoneKey))
        assertEquals(phoneSas, desktopSas)
        assertTrue(phoneSas in 0..999_999)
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
        val (phoneKey, phoneSas) = assertNotNull(phone.onDesktopKey(keyForPhone))
        val mitmSasWithPhone = assertNotNull(mitmToPhone.onPhoneKey(phoneKey))
        val keyFromDesktop = assertNotNull(desktop.onCommit(mitmToDesktop.commit()))
        val (mitmKey, _) = assertNotNull(mitmToDesktop.onDesktopKey(keyFromDesktop))
        val desktopSas = assertNotNull(desktop.onPhoneKey(mitmKey))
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
}
