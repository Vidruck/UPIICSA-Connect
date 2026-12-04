package mx.ipn.upiicsa.connect.shared.link

import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Par de claves ECDH P-256 efímero (uno por sesión) y nonce aleatorio de 16 bytes de un extremo del emparejamiento.
 */
class PairingKeyMaterial(val keyPair: KeyPair, val nonce: ByteArray) {

    /**
     * Clave pública codificada en X.509 (`SubjectPublicKeyInfo`), formato aceptado por JDK 17 y Android 8+.
     */
    val publicKey: ByteArray
        get() = keyPair.public.encoded

    companion object {
        /**
         * Genera claves nuevas con el generador seguro del sistema.
         */
        fun generate(random: SecureRandom = SecureRandom()): PairingKeyMaterial {
            val generator = KeyPairGenerator.getInstance("EC")
            generator.initialize(ECGenParameterSpec("secp256r1"), random)
            return PairingKeyMaterial(generator.generateKeyPair(), ByteArray(NONCE_BYTES).also(random::nextBytes))
        }

        /**
         * Tamaño del nonce.
         */
        const val NONCE_BYTES = 16
    }
}

/**
 * Primitivas del emparejamiento por comparación numérica: compromiso SHA-256 y código SAS de 6 dígitos derivado con
 * HMAC-SHA256 del secreto ECDH y de la transcripción (claves y nonces de ambos extremos en orden fijo).
 */
object PairingCrypto {

    private val SAS_LABEL = "UPIICSA-SAS-v1".encodeToByteArray()

    /**
     * Compromiso del teléfono sobre su clave pública y su nonce.
     */
    fun commitment(publicKey: ByteArray, nonce: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(publicKey + nonce)

    /**
     * Código de 6 dígitos (0..999 999) que ambos usuarios comparan y claves de sesión AES-256 derivadas con HKDF del
     * mismo secreto; `null` si la clave del otro extremo es inválida.
     */
    fun derive(
        own: PairingKeyMaterial,
        peerPublicKey: ByteArray,
        phoneKey: ChannelMessage.PairingKey,
        desktopKey: ChannelMessage.PairingKey
    ): PairingOutcome? = try {
        val peer = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(peerPublicKey))
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(own.keyPair.private)
        agreement.doPhase(peer, true)
        val secret = agreement.generateSecret()
        val transcript = MessageDigest.getInstance("SHA-256").digest(phoneKey.publicKey + desktopKey.publicKey + phoneKey.nonce + desktopKey.nonce)
        val keys = SessionKeys(
            phoneToDesktop = Hkdf.derive(secret, transcript, "UPIICSA-telefono-a-ordenador".encodeToByteArray()),
            desktopToPhone = Hkdf.derive(secret, transcript, "UPIICSA-ordenador-a-telefono".encodeToByteArray())
        )
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        mac.update(SAS_LABEL)
        mac.update(phoneKey.publicKey)
        mac.update(desktopKey.publicKey)
        mac.update(phoneKey.nonce)
        mac.update(desktopKey.nonce)
        val digest = mac.doFinal()
        val value = ((digest[0].toLong() and 0xFF) shl 24) or ((digest[1].toLong() and 0xFF) shl 16) or
            ((digest[2].toLong() and 0xFF) shl 8) or (digest[3].toLong() and 0xFF)
        PairingOutcome((value % 1_000_000L).toInt(), keys, transcript)
    } catch (error: GeneralSecurityException) {
        null
    } catch (error: IllegalArgumentException) {
        null
    }
}

/**
 * Lado del teléfono (iniciador): envía primero el compromiso, recibe la clave del ordenador y solo entonces revela la
 * suya, de modo que un intermediario no puede elegir claves para forzar el mismo código en ambos equipos.
 */
class PhonePairing(private val material: PairingKeyMaterial = PairingKeyMaterial.generate()) {

    private val ownKey = ChannelMessage.PairingKey(material.publicKey, material.nonce)

    /**
     * Mensaje de compromiso inicial.
     */
    fun commit(): ChannelMessage.PairingCommit = ChannelMessage.PairingCommit(PairingCrypto.commitment(ownKey.publicKey, ownKey.nonce))

    /**
     * Procesa la clave del ordenador: retorna la clave propia a revelar y el resultado (PIN y claves), o `null` si la
     * clave es inválida.
     */
    fun onDesktopKey(desktopKey: ChannelMessage.PairingKey): Pair<ChannelMessage.PairingKey, PairingOutcome>? {
        val outcome = PairingCrypto.derive(material, desktopKey.publicKey, ownKey, desktopKey) ?: return null
        return ownKey to outcome
    }
}

/**
 * Lado del ordenador (respondedor): guarda el compromiso del teléfono, responde con su clave y verifica que la clave
 * revelada después coincida con el compromiso antes de calcular el código.
 */
class DesktopPairing(private val material: PairingKeyMaterial = PairingKeyMaterial.generate()) {

    private val ownKey = ChannelMessage.PairingKey(material.publicKey, material.nonce)
    private var phoneCommitment: ByteArray? = null

    /**
     * Registra el compromiso y retorna la clave propia; un segundo compromiso en la misma sesión se rechaza (`null`).
     */
    fun onCommit(commit: ChannelMessage.PairingCommit): ChannelMessage.PairingKey? {
        if (phoneCommitment != null || commit.commitment.size != COMMITMENT_BYTES) {
            return null
        }
        phoneCommitment = commit.commitment
        return ownKey
    }

    /**
     * Verifica la clave revelada por el teléfono y retorna el PIN y las claves; `null` si no hubo compromiso, si no
     * coincide (posible intermediario) o si la clave es inválida.
     */
    fun onPhoneKey(phoneKey: ChannelMessage.PairingKey): PairingOutcome? {
        val expected = phoneCommitment ?: return null
        if (!MessageDigest.isEqual(expected, PairingCrypto.commitment(phoneKey.publicKey, phoneKey.nonce))) {
            return null
        }
        return PairingCrypto.derive(material, phoneKey.publicKey, phoneKey, ownKey)
    }

    private companion object {
        const val COMMITMENT_BYTES = 32
    }
}
