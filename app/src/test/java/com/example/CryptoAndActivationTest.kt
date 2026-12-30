package com.example

import android.util.Base64
import com.example.domain.security.ActivationFailureReason
import com.example.domain.security.ActivationVerificationResult
import com.example.domain.security.ActivationVerifier
import com.example.domain.security.CryptoManager
import com.example.domain.security.Ed25519Verifier
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.Signature
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CryptoAndActivationTest {

    private val installationId = "550e8400-e29b-41d4-a716-446655440000"
    private val otherInstallationId = "6ba7b810-9dad-41d1-80b4-00c04fd430c8"
    private val tokenId = "f47ac10b-58cc-4372-a567-0e02b2c3d479"
    private val nowSec = 1_798_490_400L // 2026-12-28T20:40:00Z
    private val flags = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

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
    fun `embedded Ed25519 public key matches Windows Developer Tool 44-byte X509 SPKI key`() {
        val expectedSpkiBase64 = "MCowBQYDK2VwAyEAKOsrlY3caAdChH8Zr/ln5Twqg3IjGCBb/sqruIEafHU="
        val expectedSpkiBytes = Base64.decode(expectedSpkiBase64, Base64.NO_WRAP)
        val expectedRawHex = "28eb2b958ddc680742847f19aff967e53c2a83722318205bfecaabb8811a7c75"
        val expectedRawSha256 = "ab0065d1a99e3f7693645c656a5f16161f0c7618367cb0e66a86e1a5195e3c19"
        val previousWrongKeyBase64 = "MCowBQYDK2VwAyEAKOsr1Y3caAdChH8Zr/1n5Twqg3IjGCBb/sqruIEafHU="
        val oldKeyBase64 = "MCowBQYDK2VwAyEAw/Z6c7lhEm0fGnVlQ5yL4Y00enOjNlw4N5D4oj6cSAk="

        val embedded = ActivationVerifier.defaultPublicKey()
        assertNotNull(embedded)
        assertEquals("Ed25519", embedded.algorithm)
        assertEquals("X.509", embedded.format)
        assertEquals(44, embedded.encoded.size)
        assertArrayEquals(expectedSpkiBytes, embedded.encoded)
        assertEquals(expectedSpkiBase64, ActivationVerifier.EMBEDDED_PUBLIC_KEY_BASE64)
        assertEquals("tate-ed25519-ab0065d1a99e", ActivationVerifier.EMBEDDED_KEY_ID)

        val extractedRaw = Ed25519Verifier.extractRawPublicKey(embedded.encoded)
        assertNotNull(extractedRaw)
        assertEquals(32, extractedRaw!!.size)
        assertArrayEquals(hexToBytes(expectedRawHex), extractedRaw)

        val actualRawSha256 = java.security.MessageDigest.getInstance("SHA-256")
            .digest(extractedRaw)
            .joinToString("") { "%02x".format(it) }
        assertEquals(expectedRawSha256, actualRawSha256)
        assertTrue(ActivationVerifier.EMBEDDED_KEY_ID.endsWith(actualRawSha256.take(12)))

        // Previous mistaken keys are no longer trusted as defaultPublicKey
        assertFalse(embedded.encoded.contentEquals(Base64.decode(previousWrongKeyBase64, Base64.NO_WRAP)))
        assertFalse(embedded.encoded.contentEquals(Base64.decode(oldKeyBase64, Base64.NO_WRAP)))

        // Corrupted SPKI header or wrong length is rejected
        val badHeader = expectedSpkiBytes.copyOf().apply { this[0] = 0x31 }
        assertTrue(Ed25519Verifier.extractRawPublicKey(badHeader) == null)
        assertTrue(Ed25519Verifier.extractRawPublicKey(ByteArray(43)) == null)
    }

    @Test
    fun `embedded Ed25519 public key loads cleanly and verifies Windows Developer Tool token format`() {
        assertNotNull(ActivationVerifier.defaultPublicKey())
        assertEquals("Ed25519", ActivationVerifier.defaultPublicKey().algorithm)

        val testPair: KeyPair = TestActivationSigner.generateKeyPair()
        val exactDotNetJson =
            """{"schema_version":1,"token_id":"$tokenId","installation_id":"$installationId","platform":"android","issued_at_utc":"2026-12-28T20:39:45.5778784+00:00","expires_at_utc":null,"status":"authorized","key_id":"${ActivationVerifier.EMBEDDED_KEY_ID}"}"""

        val validToken = TestActivationSigner.signRawJsonToken(testPair, exactDotNetJson)
        val result = ActivationVerifier.verifyTokenDetailed(validToken, installationId, testPair.public, nowSec)
        assertTrue(result is ActivationVerificationResult.Valid)
        val payload = (result as ActivationVerificationResult.Valid).payload
        assertEquals(1, payload.schemaVersion)
        assertEquals(tokenId, payload.tokenId)
        assertEquals(installationId, payload.installationId)
        assertEquals("android", payload.platform)
        assertEquals("authorized", payload.status)
        assertEquals("tate-ed25519-ab0065d1a99e", payload.keyId)
        assertEquals("2026-12-28T20:39:45.5778784+00:00", payload.issuedAtUtc)
        assertNull(payload.expiresAtUtc)
        assertNull(payload.expiresAtEpochSec)

        // Uppercase installation ID matches case-insensitively per RFC 4122 UUID
        assertTrue(
            ActivationVerifier.verifyTokenDetailed(
                validToken,
                installationId.uppercase(),
                testPair.public,
                nowSec,
            ) is ActivationVerificationResult.Valid
        )

        // Old legacy pipe format is rejected
        val legacyPayload = "$installationId|${nowSec - 60}|${nowSec + 86400}|TOK-OLD"
            .toByteArray(StandardCharsets.UTF_8)
        val legacySig = Signature.getInstance("Ed25519").apply {
            initSign(testPair.private)
            update(legacyPayload)
        }.sign()
        val legacyToken = "TATE1.${Base64.encodeToString(legacyPayload, flags)}.${Base64.encodeToString(legacySig, flags)}"
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE),
            ActivationVerifier.verifyTokenDetailed(legacyToken, installationId, testPair.public, nowSec),
        )

        // Signature computed over raw decoded JSON bytes (old Android behavior) is rejected
        val rawJsonBytes = exactDotNetJson.toByteArray(StandardCharsets.UTF_8)
        val rawJsonSig = Signature.getInstance("Ed25519").apply {
            initSign(testPair.private)
            update(rawJsonBytes)
        }.sign()
        val wrongMessageToken =
            "TATE1.${Base64.encodeToString(rawJsonBytes, flags)}.${Base64.encodeToString(rawJsonSig, flags)}"
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE),
            ActivationVerifier.verifyTokenDetailed(wrongMessageToken, installationId, testPair.public, nowSec),
        )

        // Default embedded production key rejects tokens signed by unrelated test key
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE),
            ActivationVerifier.verifyTokenDetailed(validToken, installationId, ActivationVerifier.defaultPublicKey(), nowSec),
        )
    }

    @Test
    fun `rejects invalid structure, bad Base64URL, tampered payload, tampered signature, and wrong installation ID`() {
        val testPair = TestActivationSigner.generateKeyPair()
        val validToken = TestActivationSigner.signToken(
            keyPair = testPair,
            installationId = installationId,
            issuedAtSec = nowSec - 60,
            expiresAtSec = nowSec + 86_400,
            tokenId = tokenId,
        )
        val parts = validToken.split(".")

        // Invalid token structure
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed("TATE1.onlytwo", installationId, testPair.public, nowSec),
        )
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed("TATE2.${parts[1]}.${parts[2]}", installationId, testPair.public, nowSec),
        )
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed("TATE1.${parts[1]}.${parts[2]}.extra", installationId, testPair.public, nowSec),
        )

        // Invalid Base64URL payload (contains padding '=' or '+')
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed("TATE1.${parts[1]}=.${parts[2]}", installationId, testPair.public, nowSec),
        )
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed("TATE1.bad+payload!.${parts[2]}", installationId, testPair.public, nowSec),
        )

        // Invalid Base64URL signature
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed("TATE1.${parts[1]}.${parts[2]}=", installationId, testPair.public, nowSec),
        )
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed("TATE1.${parts[1]}.bad/sig!", installationId, testPair.public, nowSec),
        )

        // Valid Base64URL signature with wrong byte length
        val shortSig = Base64.encodeToString(ByteArray(32), flags)
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE),
            ActivationVerifier.verifyTokenDetailed("TATE1.${parts[1]}.$shortSig", installationId, testPair.public, nowSec),
        )

        // Modified payload
        val payChars = parts[1].toCharArray()
        payChars[12] = if (payChars[12] == 'A') 'B' else 'A'
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE),
            ActivationVerifier.verifyTokenDetailed("TATE1.${String(payChars)}.${parts[2]}", installationId, testPair.public, nowSec),
        )

        // Modified signature
        val sigChars = parts[2].toCharArray()
        sigChars[10] = if (sigChars[10] == 'A') 'B' else 'A'
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE),
            ActivationVerifier.verifyTokenDetailed("TATE1.${parts[1]}.${String(sigChars)}", installationId, testPair.public, nowSec),
        )

        // Wrong installation ID
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INSTALLATION_MISMATCH),
            ActivationVerifier.verifyTokenDetailed(validToken, otherInstallationId, testPair.public, nowSec),
        )
    }

    @Test
    fun `validates expiry, null expiry, clock skew, platform, status, schema_version, UUIDs, and missing fields`() {
        val testPair = TestActivationSigner.generateKeyPair()

        // Valid non-expiring token (expires_at_utc = null)
        val nonExpiring = TestActivationSigner.signToken(
            keyPair = testPair,
            installationId = installationId,
            issuedAtSec = nowSec - 60,
            expiresAtSec = null,
            tokenId = tokenId,
        )
        assertTrue(
            ActivationVerifier.verifyTokenDetailed(nonExpiring, installationId, testPair.public, nowSec + 10_000_000L)
                is ActivationVerificationResult.Valid
        )

        // Valid expiring token with non-UTC offset (+03:00 EAT)
        val offsetToken = TestActivationSigner.signToken(
            keyPair = testPair,
            installationId = installationId,
            issuedAtUtcOverride = "2026-12-28T23:39:45.5778784+03:00", // = 20:39:45Z
            expiresAtUtcOverride = "2026-12-28T23:45:00.0000000+03:00", // = 20:45:00Z
            tokenId = tokenId,
        )
        assertTrue(
            ActivationVerifier.verifyTokenDetailed(offsetToken, installationId, testPair.public, nowSec)
                is ActivationVerificationResult.Valid
        )

        // Expired token
        val expiredToken = TestActivationSigner.signToken(
            keyPair = testPair,
            installationId = installationId,
            issuedAtSec = nowSec - 10_000,
            expiresAtSec = nowSec - 10,
            tokenId = tokenId,
        )
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.EXPIRED),
            ActivationVerifier.verifyTokenDetailed(expiredToken, installationId, testPair.public, nowSec),
        )

        // Clock skew: issued more than 300s in the future rejected
        val futureToken = TestActivationSigner.signToken(
            keyPair = testPair,
            installationId = installationId,
            issuedAtSec = nowSec + 301,
            expiresAtSec = nowSec + 86_400,
            tokenId = tokenId,
        )
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed(futureToken, installationId, testPair.public, nowSec),
        )

        // Wrong platform
        val wrongPlatform = TestActivationSigner.signToken(
            keyPair = testPair,
            installationId = installationId,
            issuedAtSec = nowSec - 60,
            expiresAtSec = null,
            tokenId = tokenId,
            platform = "ios",
        )
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed(wrongPlatform, installationId, testPair.public, nowSec),
        )

        // Wrong status
        val wrongStatus = TestActivationSigner.signToken(
            keyPair = testPair,
            installationId = installationId,
            issuedAtSec = nowSec - 60,
            expiresAtSec = null,
            tokenId = tokenId,
            status = "revoked",
        )
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed(wrongStatus, installationId, testPair.public, nowSec),
        )

        // Unsupported schema_version
        val badSchema = TestActivationSigner.signToken(
            keyPair = testPair,
            installationId = installationId,
            issuedAtSec = nowSec - 60,
            expiresAtSec = null,
            tokenId = tokenId,
            schemaVersion = 2,
        )
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed(badSchema, installationId, testPair.public, nowSec),
        )

        // Non-integer schema_version ("1")
        val stringSchemaJson =
            """{"schema_version":"1","token_id":"$tokenId","installation_id":"$installationId","platform":"android","issued_at_utc":"2026-12-28T20:39:45.5778784+00:00","expires_at_utc":null,"status":"authorized","key_id":"tate-ed25519-1"}"""
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed(
                TestActivationSigner.signRawJsonToken(testPair, stringSchemaJson),
                installationId,
                testPair.public,
                nowSec,
            ),
        )

        // Missing required JSON fields (omitting key_id and omitting expires_at_utc)
        val missingKeyIdJson =
            """{"schema_version":1,"token_id":"$tokenId","installation_id":"$installationId","platform":"android","issued_at_utc":"2026-12-28T20:39:45.5778784+00:00","expires_at_utc":null,"status":"authorized"}"""
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed(
                TestActivationSigner.signRawJsonToken(testPair, missingKeyIdJson),
                installationId,
                testPair.public,
                nowSec,
            ),
        )
        val missingExpiresJson =
            """{"schema_version":1,"token_id":"$tokenId","installation_id":"$installationId","platform":"android","issued_at_utc":"2026-12-28T20:39:45.5778784+00:00","status":"authorized","key_id":"tate-ed25519-1"}"""
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed(
                TestActivationSigner.signRawJsonToken(testPair, missingExpiresJson),
                installationId,
                testPair.public,
                nowSec,
            ),
        )

        // Invalid UUID format for token_id
        val badTokenId = TestActivationSigner.signToken(
            keyPair = testPair,
            installationId = installationId,
            issuedAtSec = nowSec - 60,
            expiresAtSec = null,
            tokenId = "NOT-A-UUID",
        )
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed(badTokenId, installationId, testPair.public, nowSec),
        )

        // Invalid ISO-8601 timestamp
        val badTimestamp = TestActivationSigner.signToken(
            keyPair = testPair,
            installationId = installationId,
            issuedAtUtcOverride = "2026-02-30T20:39:45+00:00",
            expiresAtSec = null,
            tokenId = tokenId,
        )
        assertEquals(
            ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT),
            ActivationVerifier.verifyTokenDetailed(badTimestamp, installationId, testPair.public, nowSec),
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
