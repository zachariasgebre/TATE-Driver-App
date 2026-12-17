package com.example.domain.security

import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object CryptoManager {

    private const val AES_ALGORITHM = "AES"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val RSA_OAEP_TRANSFORMATION = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 100_000
    private const val AES_KEY_SIZE_BITS = 256
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val SALT_LENGTH_BYTES = 16

    private val recoveryAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray()
    private val secureRandom = SecureRandom()

    fun generateSalt(): ByteArray {
        val salt = ByteArray(SALT_LENGTH_BYTES)
        secureRandom.nextBytes(salt)
        return salt
    }

    fun generateRandomAesKey(): SecretKey {
        val keyGen = KeyGenerator.getInstance(AES_ALGORITHM)
        keyGen.init(AES_KEY_SIZE_BITS, secureRandom)
        return keyGen.generateKey()
    }

    fun aesKeyFromBytes(bytes: ByteArray): SecretKey = SecretKeySpec(bytes, AES_ALGORITHM)

    fun deriveKeyFromSecret(secret: String, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(secret.toCharArray(), salt, PBKDF2_ITERATIONS, AES_KEY_SIZE_BITS)
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
        val encoded = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(encoded, AES_ALGORITHM)
    }

    fun encryptAesGcm(plaintext: ByteArray, key: SecretKey): ByteArray {
        val iv = ByteArray(GCM_IV_LENGTH_BYTES)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)
        return ByteBuffer.allocate(iv.size + ciphertext.size)
            .put(iv)
            .put(ciphertext)
            .array()
    }

    fun decryptAesGcm(ivAndCiphertext: ByteArray, key: SecretKey): ByteArray {
        require(ivAndCiphertext.size > GCM_IV_LENGTH_BYTES) { "Invalid ciphertext payload" }
        val iv = ivAndCiphertext.copyOfRange(0, GCM_IV_LENGTH_BYTES)
        val ciphertext = ivAndCiphertext.copyOfRange(GCM_IV_LENGTH_BYTES, ivAndCiphertext.size)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    fun generateRsaKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048, secureRandom)
        return generator.generateKeyPair()
    }

    fun encodeRsaPublicKey(publicKey: PublicKey): String =
        Base64.encodeToString(publicKey.encoded, Base64.NO_WRAP)

    fun decodeRsaPublicKey(base64: String): PublicKey {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        return KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(bytes))
    }

    fun decodeRsaPrivateKey(bytes: ByteArray): PrivateKey {
        return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(bytes))
    }

    fun sealWithRsaPublicKey(plaintext: ByteArray, publicKey: PublicKey): String {
        val ephemeralAes = generateRandomAesKey()
        val encryptedBody = encryptAesGcm(plaintext, ephemeralAes)
        val rsaCipher = Cipher.getInstance(RSA_OAEP_TRANSFORMATION)
        rsaCipher.init(Cipher.ENCRYPT_MODE, publicKey)
        val wrappedAesKey = rsaCipher.doFinal(ephemeralAes.encoded)

        val buffer = ByteBuffer.allocate(4 + wrappedAesKey.size + encryptedBody.size)
            .putInt(wrappedAesKey.size)
            .put(wrappedAesKey)
            .put(encryptedBody)
        return Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
    }

    fun unsealWithRsaPrivateKey(sealedBase64: String, privateKey: PrivateKey): ByteArray {
        val raw = Base64.decode(sealedBase64, Base64.NO_WRAP)
        val buffer = ByteBuffer.wrap(raw)
        val wrappedKeyLen = buffer.getInt()
        require(wrappedKeyLen in 1..1024 && wrappedKeyLen <= buffer.remaining()) {
            "Corrupted sealed envelope"
        }
        val wrappedAesKey = ByteArray(wrappedKeyLen)
        buffer.get(wrappedAesKey)
        val encryptedBody = ByteArray(buffer.remaining())
        buffer.get(encryptedBody)

        val rsaCipher = Cipher.getInstance(RSA_OAEP_TRANSFORMATION)
        rsaCipher.init(Cipher.DECRYPT_MODE, privateKey)
        val aesKeyBytes = rsaCipher.doFinal(wrappedAesKey)
        return decryptAesGcm(encryptedBody, aesKeyFromBytes(aesKeyBytes))
    }

    fun generateRecoveryCode(): String {
        val groups = (0 until 3).map {
            (0 until 4).map {
                recoveryAlphabet[secureRandom.nextInt(recoveryAlphabet.size)]
            }.joinToString("")
        }
        return "TATE-${groups.joinToString("-")}"
    }

    fun normalizeRecoveryCode(input: String): String =
        input.trim().uppercase().replace(" ", "")

    fun encodeBase64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    fun decodeBase64(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)

    fun sha256Hex(input: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }
}
