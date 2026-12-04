package mx.ipn.upiicsa.connect.shared.link

import mx.ipn.upiicsa.connect.shared.model.TrustedPeerInfo
import mx.ipn.upiicsa.connect.shared.protocol.ChannelMessage
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap

/**
 * Rol del extremo dentro de la prueba de identidad para impedir ataques de reflexión de firma.
 */
enum class IdentityRole(val wireByte: Byte) {
    DESKTOP(1),
    PHONE(2)
}

/**
 * Datos de identidad verificados criptográficamente del otro extremo tras completar el canal cifrado.
 */
class VerifiedPeerIdentity(
    val deviceId: String,
    val deviceName: String,
    val fingerprint: String,
    val publicKey: ByteArray
)

/**
 * Proveedor de identidad criptográfica persistente del equipo local (EC P-256).
 */
interface DeviceIdentityProvider {

    /**
     * Identificador estable derivado de la huella de la clave pública persistente.
     */
    val deviceId: String

    /**
     * Huella SHA-256 completa (64 caracteres hexadecimales en minúsculas) de [publicKeyEncoded].
     */
    val fingerprint: String

    /**
     * Resumen legible de la huella (primeros 16 dígitos hex agrupados) para mostrar en interfaz.
     */
    val shortFingerprint: String

    /**
     * Clave pública codificada en X.509 (`SubjectPublicKeyInfo`).
     */
    val publicKeyEncoded: ByteArray

    /**
     * Firma [data] con `SHA256withECDSA` usando la clave privada persistente del equipo.
     */
    fun sign(data: ByteArray): ByteArray
}

/**
 * Almacén de dispositivos cuya identidad persistente fue confirmada por el usuario y se recuerda entre sesiones.
 */
interface TrustedPeerRepository {

    /**
     * Lista todos los equipos de confianza guardados.
     */
    fun listTrusted(): List<TrustedPeerInfo>

    /**
     * Comprueba que la huella y los bytes exactos de la clave pública correspondan a un equipo de confianza.
     */
    fun isTrusted(fingerprint: String, publicKeyEncoded: ByteArray): Boolean

    /**
     * Registra o actualiza un equipo de confianza; retorna `false` si no pudo persistirse.
     */
    fun trust(peer: TrustedPeerInfo, publicKeyEncoded: ByteArray): Boolean

    /**
     * Elimina la confianza de un equipo por su huella.
     */
    fun revoke(fingerprint: String): Boolean
}

/**
 * Primitivas criptográficas para firmar y verificar la prueba de identidad sobre la transcripción del emparejamiento.
 */
object IdentityProofCrypto {

    private val PROOF_PREFIX = "UPIICSA-ID-PROOF-v1".encodeToByteArray()

    /**
     * Calcula la huella SHA-256 en hexadecimal minúsculas de una clave pública codificada en X.509.
     */
    fun fingerprintOf(publicKeyEncoded: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(publicKeyEncoded)
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xFF) }

    /**
     * Formatea los primeros 16 caracteres de una huella en bloques de 4 separados por guion.
     */
    fun formatShortFingerprint(fingerprint: String): String =
        fingerprint.take(16).uppercase().chunked(4).joinToString("-")

    /**
     * Construye el bloque exacto a firmar vinculando el rol del emisor y la transcripción de la sesión actual.
     */
    fun payloadToSign(transcript: ByteArray, role: IdentityRole): ByteArray =
        PROOF_PREFIX + byteArrayOf(role.wireByte) + transcript

    /**
     * Genera el mensaje [ChannelMessage.IdentityProof] firmado por la identidad persistente local.
     */
    fun buildProof(
        identity: DeviceIdentityProvider,
        deviceName: String,
        transcript: ByteArray,
        role: IdentityRole
    ): ChannelMessage.IdentityProof {
        val signature = identity.sign(payloadToSign(transcript, role))
        return ChannelMessage.IdentityProof(
            deviceId = identity.deviceId,
            deviceName = deviceName,
            publicKey = identity.publicKeyEncoded,
            signature = signature
        )
    }

    /**
     * Verifica la firma ECDSA de [proof] sobre [transcript] y [expectedRole]; retorna `null` si es inválida.
     */
    fun verifyProof(
        proof: ChannelMessage.IdentityProof,
        transcript: ByteArray,
        expectedRole: IdentityRole
    ): VerifiedPeerIdentity? {
        if (proof.deviceId.isBlank() || proof.publicKey.isEmpty() || proof.signature.isEmpty()) {
            return null
        }
        return try {
            val publicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(proof.publicKey))
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            verifier.update(payloadToSign(transcript, expectedRole))
            if (!verifier.verify(proof.signature)) {
                return null
            }
            val fingerprint = fingerprintOf(proof.publicKey)
            VerifiedPeerIdentity(
                deviceId = proof.deviceId,
                deviceName = proof.deviceName,
                fingerprint = fingerprint,
                publicKey = proof.publicKey
            )
        } catch (error: GeneralSecurityException) {
            null
        } catch (error: IllegalArgumentException) {
            null
        }
    }
}

/**
 * Identidad EC P-256 en memoria para pruebas JVM o respaldo cuando el almacén seguro del sistema no está disponible.
 */
class InMemoryDeviceIdentity(
    private val keyPair: KeyPair,
    idPrefix: String = "upiicsa"
) : DeviceIdentityProvider {

    override val publicKeyEncoded: ByteArray = keyPair.public.encoded
    override val fingerprint: String = IdentityProofCrypto.fingerprintOf(publicKeyEncoded)
    override val shortFingerprint: String = IdentityProofCrypto.formatShortFingerprint(fingerprint)
    override val deviceId: String = "$idPrefix-${fingerprint.take(12)}"

    /**
     * Firma los datos indicados con `SHA256withECDSA`.
     */
    override fun sign(data: ByteArray): ByteArray =
        Signature.getInstance("SHA256withECDSA").apply {
            initSign(keyPair.private)
            update(data)
        }.sign()

    companion object {
        /**
         * Genera una identidad EC P-256 nueva en memoria.
         */
        fun generate(idPrefix: String = "upiicsa"): InMemoryDeviceIdentity {
            val generator = KeyPairGenerator.getInstance("EC")
            generator.initialize(ECGenParameterSpec("secp256r1"))
            return InMemoryDeviceIdentity(generator.generateKeyPair(), idPrefix)
        }
    }
}

/**
 * Almacén en memoria de equipos de confianza para pruebas unitarias.
 */
class InMemoryTrustedPeerStore : TrustedPeerRepository {

    private val entries = ConcurrentHashMap<String, Pair<TrustedPeerInfo, ByteArray>>()

    /**
     * Lista los equipos ordenados del más reciente al más antiguo.
     */
    override fun listTrusted(): List<TrustedPeerInfo> =
        entries.values.map { it.first }.sortedByDescending { it.pairedAtMillis }

    /**
     * Verifica coincidencia de huella y clave pública exacta.
     */
    override fun isTrusted(fingerprint: String, publicKeyEncoded: ByteArray): Boolean {
        val stored = entries[fingerprint] ?: return false
        return stored.second.contentEquals(publicKeyEncoded)
    }

    /**
     * Guarda el equipo de confianza en memoria.
     */
    override fun trust(peer: TrustedPeerInfo, publicKeyEncoded: ByteArray): Boolean {
        entries[peer.fingerprint] = peer to publicKeyEncoded.copyOf()
        return true
    }

    /**
     * Revoca la confianza de un equipo por su huella.
     */
    override fun revoke(fingerprint: String): Boolean = entries.remove(fingerprint) != null
}
