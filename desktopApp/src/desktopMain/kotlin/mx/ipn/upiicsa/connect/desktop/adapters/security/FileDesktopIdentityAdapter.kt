package mx.ipn.upiicsa.connect.desktop.adapters.security

import mx.ipn.upiicsa.connect.desktop.adapters.preferences.FileDesktopPreferencesAdapter
import mx.ipn.upiicsa.connect.desktop.ports.outbound.DesktopIdentityOutboundPort
import mx.ipn.upiicsa.connect.shared.link.DeviceIdentityProvider
import mx.ipn.upiicsa.connect.shared.link.IdentityProofCrypto
import mx.ipn.upiicsa.connect.shared.link.TrustedPeerRepository
import mx.ipn.upiicsa.connect.shared.model.TrustedPeerInfo
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Properties

/**
 * Persiste la identidad criptográfica EC P-256 del escritorio (`identidad.properties` con permisos 0600 en POSIX)
 * y la lista de teléfonos de confianza (`equipos-confiables.properties`) en la carpeta de configuración del usuario.
 */
class FileDesktopIdentityAdapter(
    private val directory: Path = FileDesktopPreferencesAdapter.defaultFile().parent
) : DesktopIdentityOutboundPort {

    private val identityFile: Path = directory.resolve(IDENTITY_FILE)
    private val trustedFile: Path = directory.resolve(TRUSTED_FILE)

    private val cachedIdentity: DeviceIdentityProvider by lazy { loadOrCreateIdentity() }
    private val trustedStore: TrustedPeerRepository by lazy { FileTrustedPeerStore(trustedFile) }

    /**
     * Identidad EC P-256 persistente del equipo de escritorio.
     */
    override fun localIdentity(): DeviceIdentityProvider = cachedIdentity

    /**
     * Repositorio persistente de teléfonos confiables.
     */
    override fun trustedPeers(): TrustedPeerRepository = trustedStore

    /**
     * Carga el par EC existente desde disco o genera uno nuevo y lo guarda de forma segura.
     */
    @Synchronized
    private fun loadOrCreateIdentity(): DeviceIdentityProvider {
        val loaded = readStoredKeyPair()
        if (loaded != null) {
            return StoredDesktopIdentity(loaded)
        }
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val generated = generator.generateKeyPair()
        persistKeyPair(generated)
        return StoredDesktopIdentity(generated)
    }

    /**
     * Lee las claves PKCS#8 y X.509 desde `identidad.properties`; devuelve `null` si faltan o están dañadas.
     */
    private fun readStoredKeyPair(): KeyPair? = try {
        if (!Files.isRegularFile(identityFile)) {
            null
        } else {
            val props = Properties().apply { Files.newInputStream(identityFile).use { load(it) } }
            val pubText = props.getProperty(KEY_PUBLIC) ?: return null
            val privText = props.getProperty(KEY_PRIVATE) ?: return null
            val decoder = Base64.getDecoder()
            val factory = KeyFactory.getInstance("EC")
            val publicKey = factory.generatePublic(X509EncodedKeySpec(decoder.decode(pubText)))
            val privateKey = factory.generatePrivate(PKCS8EncodedKeySpec(decoder.decode(privText)))
            KeyPair(publicKey, privateKey)
        }
    } catch (error: Exception) {
        null
    }

    /**
     * Guarda el par EC en disco y restringe permisos a lectura/escritura solo para el propietario en POSIX.
     */
    private fun persistKeyPair(pair: KeyPair) {
        try {
            Files.createDirectories(directory)
            val encoder = Base64.getEncoder()
            val props = Properties().apply {
                setProperty(KEY_PUBLIC, encoder.encodeToString(pair.public.encoded))
                setProperty(KEY_PRIVATE, encoder.encodeToString(pair.private.encoded))
            }
            Files.newOutputStream(identityFile).use { props.store(it, "Identidad criptográfica de UPIICSA-Connect (escritorio)") }
            runCatching {
                Files.setPosixFilePermissions(identityFile, PosixFilePermissions.fromString("rw-------"))
            }
        } catch (error: IOException) {
            // [DECISIÓN TÉCNICA]: Si el directorio no es escribible (entorno restringido), la sesión continúa con la identidad en memoria.
        }
    }

    /**
     * Implementación de [DeviceIdentityProvider] respaldada por el par EC P-256 cargado.
     */
    private class StoredDesktopIdentity(private val pair: KeyPair) : DeviceIdentityProvider {
        private val privateKey: PrivateKey = pair.private
        override val publicKeyEncoded: ByteArray = pair.public.encoded
        override val fingerprint: String = IdentityProofCrypto.fingerprintOf(publicKeyEncoded)
        override val shortFingerprint: String = IdentityProofCrypto.formatShortFingerprint(fingerprint)
        override val deviceId: String = "pc-${fingerprint.take(12)}"

        /**
         * Firma `data` con `SHA256withECDSA`.
         */
        override fun sign(data: ByteArray): ByteArray =
            Signature.getInstance("SHA256withECDSA").apply {
                initSign(privateKey)
                update(data)
            }.sign()
    }

    /**
     * Almacén de equipos de confianza respaldado por un archivo `.properties`.
     */
    private class FileTrustedPeerStore(private val file: Path) : TrustedPeerRepository {

        /**
         * Lista todos los teléfonos de confianza guardados.
         */
        @Synchronized
        override fun listTrusted(): List<TrustedPeerInfo> {
            val props = load()
            val fingerprints = props.stringPropertyNames()
                .filter { it.startsWith(PREFIX_ID) }
                .map { it.removePrefix(PREFIX_ID) }
            return fingerprints.mapNotNull { fp ->
                val deviceId = props.getProperty("$PREFIX_ID$fp") ?: return@mapNotNull null
                val name = props.getProperty("$PREFIX_NAME$fp") ?: return@mapNotNull null
                val at = props.getProperty("$PREFIX_AT$fp")?.toLongOrNull() ?: 0L
                TrustedPeerInfo(fp, deviceId, name, at)
            }.sortedByDescending { it.pairedAtMillis }
        }

        /**
         * Comprueba huella y clave pública exacta contra el archivo persistido.
         */
        @Synchronized
        override fun isTrusted(fingerprint: String, publicKeyEncoded: ByteArray): Boolean {
            val encoded = load().getProperty("$PREFIX_PUB$fingerprint") ?: return false
            val storedBytes = runCatching { Base64.getDecoder().decode(encoded) }.getOrNull() ?: return false
            return storedBytes.contentEquals(publicKeyEncoded)
        }

        /**
         * Persiste o actualiza un teléfono de confianza.
         */
        @Synchronized
        override fun trust(peer: TrustedPeerInfo, publicKeyEncoded: ByteArray): Boolean {
            val props = load()
            val fp = peer.fingerprint
            props.setProperty("$PREFIX_ID$fp", peer.deviceId)
            props.setProperty("$PREFIX_NAME$fp", peer.deviceName)
            props.setProperty("$PREFIX_AT$fp", peer.pairedAtMillis.toString())
            props.setProperty("$PREFIX_PUB$fp", Base64.getEncoder().encodeToString(publicKeyEncoded))
            return save(props)
        }

        /**
         * Elimina la confianza de un teléfono por su huella.
         */
        @Synchronized
        override fun revoke(fingerprint: String): Boolean {
            val props = load()
            val existed = props.remove("$PREFIX_ID$fingerprint") != null
            props.remove("$PREFIX_NAME$fingerprint")
            props.remove("$PREFIX_AT$fingerprint")
            props.remove("$PREFIX_PUB$fingerprint")
            return save(props) && existed
        }

        /**
         * Carga propiedades desde disco; retorna vacío si falta o está dañado.
         */
        private fun load(): Properties = Properties().apply {
            try {
                if (Files.isRegularFile(file)) {
                    Files.newInputStream(file).use { load(it) }
                }
            } catch (error: Exception) {
                clear()
            }
        }

        /**
         * Guarda propiedades en disco creando el directorio padre si hace falta.
         */
        private fun save(props: Properties): Boolean = try {
            file.parent?.let { Files.createDirectories(it) }
            Files.newOutputStream(file).use { props.store(it, "Teléfonos de confianza UPIICSA-Connect") }
            true
        } catch (error: IOException) {
            false
        }

        private companion object {
            const val PREFIX_ID = "id."
            const val PREFIX_NAME = "name."
            const val PREFIX_AT = "at."
            const val PREFIX_PUB = "pub."
        }
    }

    private companion object {
        const val IDENTITY_FILE = "identidad.properties"
        const val TRUSTED_FILE = "equipos-confiables.properties"
        const val KEY_PUBLIC = "public_x509"
        const val KEY_PRIVATE = "private_pkcs8"
    }
}
