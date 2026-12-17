package com.example

import android.util.Base64
import com.example.domain.security.ActivationFailureReason
import com.example.domain.security.ActivationVerificationResult
import com.example.domain.security.ActivationVerifier
import com.example.domain.security.CryptoManager
import com.example.domain.security.Ed25519Verifier
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CryptoAndActivationTest {

    @Test
    fun `PBKDF2 and AES-GCM encrypt decrypt roundtrip`() {
        val salt = CryptoManager.generateSalt()
        val key = CryptoManager.deriveKeyFromSecret("4321", salt)
        val secret = "super-secret-report-key".toByteArray(StandardCharsets.UTF_8)

        val encrypted = CryptoManager.encryptAesGcm(secret, key)
        val decrypted = CryptoManager.decryptAesGcm(encrypted, key)
        assertArrayEquals(secret, decrypted)
    }

    @Test
    fun `RSA-OAEP hybrid seal and unseal roundtrip`() {
        val pair = CryptoManager.generateRsaKeyPair()
        val payload = "{\"tbAmt\":120.0}".toByteArray(StandardCharsets.UTF_8)
        val sealed = CryptoManager.sealWithRsaPublicKey(payload, pair.public)
        val unsealed = CryptoManager.unsealWithRsaPrivateKey(sealed, pair.private)
        assertArrayEquals(payload, unsealed)
    }

    @Test
    fun `RFC 8032 Ed25519 test vector 1 verifies correctly and rejects altered bytes`() {
        // RFC 8032 Section 7.1 TEST 1 (empty message)
        val pubHex = "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a"
        val sigHex =
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"

        val pubBytes = hexToBytes(pubHex)
        val sigBytes = hexToBytes(sigHex)

        assertTrue(Ed25519Verifier.verifyRaw(ByteArray(0), sigBytes, pubBytes))
        assertFalse(Ed25519Verifier.verifyRaw("x".toByteArray(), sigBytes, pubBytes))

        val tamperedSig = sigBytes.copyOf().apply { this[0] = (this[0].toInt() xor 0x01).toByte() }
        assertFalse(Ed25519Verifier.verifyRaw(ByteArray(0), tamperedSig, pubBytes))
    }

    @Test
    fun `embedded Ed25519 public key loads cleanly and verifier validates signed expiring tokens`() {
        assertNotNull(ActivationVerifier.defaultPublicKey())
        assertEquals("Ed25519", ActivationVerifier.defaultPublicKey().algorithm)

        val testPair: KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val installationId = "550e8400-e29b-41d4-a716-446655440000"
        val nowSec = 1_797_365_600L

        fun signToken(instId: String, issued: Long, expires: Long, tokenId: String): String {
            val payloadBytes = "$instId|$issued|$expires|$tokenId".toByteArray(StandardCharsets.UTF_8)
            val sig = Signature.getInstance("Ed25519").apply {
                initSign(testPair.private)
                update(payloadBytes)
            }.sign()
            val flags = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            return "TATE1.${Base64.encodeToString(payloadBytes, flags)}.${Base64.encodeToString(sig, flags)}"
        }

        val validToken = signToken(installationId, nowSec - 60, nowSec + 86_400, "TOK-0001")
        assertTrue(
            ActivationVerifier.verifyTokenDetailed(validToken, installationId, testPair.public, nowSec)
                is ActivationVerificationResult.Valid
        )

        // Wrong installation ID
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INSTALLATION_MISMATCH),
            ActivationVerifier.verifyTokenDetailed(validToken, "6ba7b810-9dad-41d1-80b4-00c04fd430c8", testPair.public, nowSec),
        )

        // Expired token
        val expiredToken = signToken(installationId, nowSec - 10_000, nowSec - 10, "TOK-EXP1")
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.EXPIRED),
            ActivationVerifier.verifyTokenDetailed(expiredToken, installationId, testPair.public, nowSec),
        )

        // Altered token / invalid signature (deterministically flip a middle byte of the signature)
        val parts = validToken.split(".")
        val sigChars = parts[2].toCharArray()
        sigChars[10] = if (sigChars[10] == 'A') 'B' else 'A'
        val alteredToken = "${parts[0]}.${parts[1]}.${String(sigChars)}"
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE),
            ActivationVerifier.verifyTokenDetailed(alteredToken, installationId, testPair.public, nowSec),
        )

        // Default embedded production key rejects tokens signed by unrelated keys
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE),
            ActivationVerifier.verifyTokenDetailed(validToken, installationId, ActivationVerifier.defaultPublicKey(), nowSec),
        )
    }

    private fun hexToBytes(hex: String): ByteArray {
        val result = ByteArray(hex.length / 2)
        for (i in result.indices) {
            result[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return result
    }
}
