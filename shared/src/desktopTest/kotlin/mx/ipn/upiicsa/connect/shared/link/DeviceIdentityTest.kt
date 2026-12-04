package mx.ipn.upiicsa.connect.shared.link

import mx.ipn.upiicsa.connect.shared.model.TrustedPeerInfo
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Pruebas de verificación ECDSA de identidad persistente y gestión de equipos de confianza.
 */
class DeviceIdentityTest {

    /**
     * Verifica firma válida, rechazo de manipulación, rechazo de reflexión de rol y almacén de confianza.
     */
    @Test
    fun pruebaDeIdentidadYAlmacenDeConfianza() {
        val phoneIdentity = InMemoryDeviceIdentity.generate("android")
        val transcript = ByteArray(32) { it.toByte() }
        val proof = IdentityProofCrypto.buildProof(phoneIdentity, "Pixel 8", transcript, IdentityRole.PHONE)

        val verified = IdentityProofCrypto.verifyProof(proof, transcript, IdentityRole.PHONE)
        assertNotNull(verified)
        assertEquals(phoneIdentity.deviceId, verified.deviceId)
        assertEquals(phoneIdentity.fingerprint, verified.fingerprint)

        assertNull(IdentityProofCrypto.verifyProof(proof, transcript, IdentityRole.DESKTOP))
        assertNull(IdentityProofCrypto.verifyProof(proof, ByteArray(32) { 0x55 }, IdentityRole.PHONE))

        val tamperedSig = proof.signature.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 0xFF).toByte() }
        val tampered = ChannelMessage.IdentityProof(proof.deviceId, proof.deviceName, proof.publicKey, tamperedSig)
        assertNull(IdentityProofCrypto.verifyProof(tampered, transcript, IdentityRole.PHONE))

        val store = InMemoryTrustedPeerStore()
        assertFalse(store.isTrusted(verified.fingerprint, verified.publicKey))
        val info = TrustedPeerInfo(verified.fingerprint, verified.deviceId, verified.deviceName, 1_700_000_000_000L)
        assertTrue(store.trust(info, verified.publicKey))
        assertTrue(store.isTrusted(verified.fingerprint, verified.publicKey))
        assertFalse(store.isTrusted(verified.fingerprint, verified.publicKey.copyOf().also { it[0] = 0 }))
        assertEquals(listOf(info), store.listTrusted())
        assertTrue(store.revoke(verified.fingerprint))
        assertFalse(store.isTrusted(verified.fingerprint, verified.publicKey))
    }
}
