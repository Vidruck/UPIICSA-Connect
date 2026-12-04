package mx.ipn.upiicsa.connect.android.model

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import mx.ipn.upiicsa.connect.shared.link.DeviceIdentityProvider
import mx.ipn.upiicsa.connect.shared.link.IdentityProofCrypto
import mx.ipn.upiicsa.connect.shared.link.InMemoryDeviceIdentity
import mx.ipn.upiicsa.connect.shared.link.TrustedPeerRepository
import mx.ipn.upiicsa.connect.shared.model.TrustedPeerInfo
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/**
 * Identidad criptográfica EC P-256 persistida en `AndroidKeyStore` (clave privada no exportable) y almacén local de
 * ordenadores de confianza en `SharedPreferences`.
 */
class AndroidKeystoreIdentityRepository(context: Context) : DeviceIdentityProvider, TrustedPeerRepository {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val delegate: DeviceIdentityProvider by lazy { loadOrCreateIdentity() }

    override val deviceId: String
        get() = delegate.deviceId

    override val fingerprint: String
        get() = delegate.fingerprint

    override val shortFingerprint: String
        get() = delegate.shortFingerprint

    override val publicKeyEncoded: ByteArray
        get() = delegate.publicKeyEncoded

    /**
     * Firma [data] con `SHA256withECDSA` usando la clave almacenada en AndroidKeyStore.
     */
    override fun sign(data: ByteArray): ByteArray = delegate.sign(data)

    /**
     * Lista todos los ordenadores de confianza registrados en este teléfono.
     */
    @Synchronized
    override fun listTrusted(): List<TrustedPeerInfo> {
        val all = prefs.all
        val fingerprints = all.keys.filter { it.startsWith(PREFIX_ID) }.map { it.removePrefix(PREFIX_ID) }
        return fingerprints.mapNotNull { fp ->
            val id = prefs.getString("$PREFIX_ID$fp", null) ?: return@mapNotNull null
            val name = prefs.getString("$PREFIX_NAME$fp", null) ?: return@mapNotNull null
            val at = prefs.getLong("$PREFIX_AT$fp", 0L)
            TrustedPeerInfo(fp, id, name, at)
        }.sortedByDescending { it.pairedAtMillis }
    }

    /**
     * Verifica si la huella y los bytes exactos de la clave pública pertenecen a un ordenador confiable.
     */
    @Synchronized
    override fun isTrusted(fingerprint: String, publicKeyEncoded: ByteArray): Boolean {
        val encoded = prefs.getString("$PREFIX_PUB$fingerprint", null) ?: return false
        val storedBytes = runCatching { Base64.getDecoder().decode(encoded) }.getOrNull() ?: return false
        return storedBytes.contentEquals(publicKeyEncoded)
    }

    /**
     * Registra un ordenador como dispositivo de confianza para reconexiones automáticas futuras.
     */
    @Synchronized
    override fun trust(peer: TrustedPeerInfo, publicKeyEncoded: ByteArray): Boolean =
        prefs.edit()
            .putString("$PREFIX_ID${peer.fingerprint}", peer.deviceId)
            .putString("$PREFIX_NAME${peer.fingerprint}", peer.deviceName)
            .putLong("$PREFIX_AT${peer.fingerprint}", peer.pairedAtMillis)
            .putString("$PREFIX_PUB${peer.fingerprint}", Base64.getEncoder().encodeToString(publicKeyEncoded))
            .commit()

    /**
     * Revoca la confianza de un ordenador por su huella.
     */
    @Synchronized
    override fun revoke(fingerprint: String): Boolean {
        val existed = prefs.contains("$PREFIX_ID$fingerprint")
        val saved = prefs.edit()
            .remove("$PREFIX_ID$fingerprint")
            .remove("$PREFIX_NAME$fingerprint")
            .remove("$PREFIX_AT$fingerprint")
            .remove("$PREFIX_PUB$fingerprint")
            .commit()
        return saved && existed
    }

    /**
     * Obtiene la clave de AndroidKeyStore o la genera la primera vez; usa respaldo en memoria si el entorno no tiene KeyStore.
     */
    @Synchronized
    private fun loadOrCreateIdentity(): DeviceIdentityProvider = try {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
            generator.initialize(spec)
            generator.generateKeyPair()
        }
        val certificate = keyStore.getCertificate(KEY_ALIAS)
        val privateKey = keyStore.getKey(KEY_ALIAS, null) as PrivateKey
        KeystoreDeviceIdentity(certificate.publicKey.encoded, privateKey)
    } catch (error: Exception) {
        // [DECISIÓN TÉCNICA]: Si el proveedor AndroidKeyStore no está disponible (p. ej. pruebas sin emulador), respalda en memoria sin cerrar la app.
        InMemoryDeviceIdentity.generate("android")
    }

    /**
     * Identidad respaldada por clave privada de `AndroidKeyStore`.
     */
    private class KeystoreDeviceIdentity(
        override val publicKeyEncoded: ByteArray,
        private val privateKey: PrivateKey
    ) : DeviceIdentityProvider {
        override val fingerprint: String = IdentityProofCrypto.fingerprintOf(publicKeyEncoded)
        override val shortFingerprint: String = IdentityProofCrypto.formatShortFingerprint(fingerprint)
        override val deviceId: String = "android-${fingerprint.take(12)}"

        /**
         * Firma los bytes usando `SHA256withECDSA` respaldado por el hardware/KeyStore del dispositivo.
         */
        override fun sign(data: ByteArray): ByteArray =
            Signature.getInstance("SHA256withECDSA").apply {
                initSign(privateKey)
                update(data)
            }.sign()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "upiicsa_connect_identity_ec_v1"
        const val PREFS_NAME = "upiicsa_equipos_confiables"
        const val PREFIX_ID = "id."
        const val PREFIX_NAME = "name."
        const val PREFIX_AT = "at."
        const val PREFIX_PUB = "pub."
    }
}
