package mx.ipn.upiicsa.connect.shared.link

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Claves AES-256 de la sesión, una por sentido, derivadas del secreto ECDH verificado.
 */
class SessionKeys(val phoneToDesktop: ByteArray, val desktopToPhone: ByteArray) {

    /**
     * Cifrador para el teléfono (envía con la clave teléfono→ordenador).
     */
    fun phoneCipher(): FrameCipher = FrameCipher(sendKey = phoneToDesktop, receiveKey = desktopToPhone)

    /**
     * Cifrador para el ordenador (envía con la clave ordenador→teléfono).
     */
    fun desktopCipher(): FrameCipher = FrameCipher(sendKey = desktopToPhone, receiveKey = phoneToDesktop)
}

/**
 * Resultado del emparejamiento: PIN SAS que comparan los usuarios, claves de la sesión y transcripción compartida.
 */
class PairingOutcome(val pin: Int, val keys: SessionKeys, val transcript: ByteArray = ByteArray(0))

/**
 * HKDF-SHA256 (RFC 5869) mínimo para derivar las claves de sesión.
 */
object Hkdf {

    /**
     * Extrae una clave pseudoaleatoria de `ikm` con `salt` y la expande a `length` bytes con `info`.
     */
    fun derive(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): ByteArray {
        val prk = hmac(salt, ikm)
        val out = ByteArray(length)
        var previous = ByteArray(0)
        var produced = 0
        var counter = 1
        while (produced < length) {
            previous = hmac(prk, previous + info + byteArrayOf(counter.toByte()))
            val take = minOf(previous.size, length - produced)
            previous.copyInto(out, produced, 0, take)
            produced += take
            counter++
        }
        return out
    }

    /**
     * HMAC-SHA256.
     */
    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)
}

/**
 * Cifrado autenticado AES-256-GCM de las cargas útiles. El nonce de 96 bits es un contador por sentido que empieza en
 * cero y nunca se repite dentro de la sesión (las claves son nuevas en cada emparejamiento); el canal lógico va como
 * dato asociado para que no pueda cambiarse sin invalidar la etiqueta. TCP entrega en orden, así que el receptor
 * conoce el contador esperado: una trama reordenada, repetida o alterada falla la verificación.
 */
class FrameCipher(sendKey: ByteArray, receiveKey: ByteArray) {

    private val sendSpec = SecretKeySpec(sendKey, "AES")
    private val receiveSpec = SecretKeySpec(receiveKey, "AES")
    private var sendCounter = 0L
    private var receiveCounter = 0L

    /**
     * Cifra `plaintext` (llamar siempre bajo el mismo candado que la escritura del socket para conservar el orden).
     */
    @Synchronized
    fun seal(plaintext: ByteArray, associatedData: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, sendSpec, GCMParameterSpec(TAG_BITS, nonce(sendCounter++)))
        cipher.updateAAD(associatedData)
        return cipher.doFinal(plaintext)
    }

    /**
     * Descifra y verifica; retorna `null` si la etiqueta no coincide (alteración, repetición o desorden).
     */
    @Synchronized
    fun open(ciphertext: ByteArray, associatedData: ByteArray): ByteArray? = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, receiveSpec, GCMParameterSpec(TAG_BITS, nonce(receiveCounter)))
        cipher.updateAAD(associatedData)
        cipher.doFinal(ciphertext).also { receiveCounter++ }
    } catch (error: GeneralSecurityException) {
        null
    }

    /**
     * Nonce de 12 bytes: 4 en cero y el contador de 64 bits.
     */
    private fun nonce(counter: Long): ByteArray = ByteBuffer.allocate(NONCE_BYTES).putInt(0).putLong(counter).array()

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val NONCE_BYTES = 12
    }
}
