package com.example.domain.security

import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.PublicKey
import java.util.UUID

enum class ActivationFailureReason {
    INVALID_FORMAT,
    INVALID_SIGNATURE,
    INSTALLATION_MISMATCH,
    EXPIRED,
    TOKEN_ALREADY_USED,
    ALREADY_ACTIVATED,
}

data class VerifiedActivationPayload(
    val installationId: String,
    val issuedAtEpochSec: Long,
    val expiresAtEpochSec: Long,
    val tokenId: String,
)

sealed interface ActivationVerificationResult {
    data class Valid(val payload: VerifiedActivationPayload) : ActivationVerificationResult
    data class Invalid(val reason: ActivationFailureReason) : ActivationVerificationResult
}

/**
 * Verifies offline activation tokens signed by the developer's private Ed25519 key.
 * Only the public Ed25519 verification key is embedded in the driver application.
 *
 * Token format: TATE1.<base64urlPayload>.<base64urlEd25519Signature>
 * Payload format (UTF-8): <installationUuidV4>|<issuedAtEpochSec>|<expiresAtEpochSec>|<tokenId>
 */
object ActivationVerifier {

    const val TOKEN_PREFIX = "TATE1"
    private const val CLOCK_SKEW_TOLERANCE_SECONDS = 300L

    // Public Ed25519 SubjectPublicKeyInfo (X.509 DER, 44 bytes, Base64).
    // Private signing key stays exclusively in the external Developer Desktop Tool and is NEVER embedded here.
    private const val EMBEDDED_PUBLIC_KEY_BASE64 =
        "MCowBQYDK2VwAyEAw/Z6c7lhEm0fGnVlQ5yL4Y00enOjNlw4N5D4oj6cSAk="

    fun defaultPublicKey(): PublicKey {
        val keyBytes = Base64.decode(EMBEDDED_PUBLIC_KEY_BASE64, Base64.NO_WRAP)
        return Ed25519Verifier.publicKeyFromEncoded(keyBytes)
    }

    fun verifyToken(
        token: String,
        installationId: String,
        publicKey: PublicKey = defaultPublicKey(),
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): Boolean = verifyTokenDetailed(
        token = token,
        installationId = installationId,
        publicKey = publicKey,
        nowEpochSeconds = nowEpochSeconds,
    ) is ActivationVerificationResult.Valid

    fun verifyTokenDetailed(
        token: String,
        installationId: String,
        publicKey: PublicKey = defaultPublicKey(),
        nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
    ): ActivationVerificationResult {
        val normalizedToken = token.trim().replace(Regex("\\s+"), "")
        val parts = normalizedToken.split(".")
        if (parts.size != 3 || parts[0] != TOKEN_PREFIX) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT)
        }

        val payloadBytes = try {
            Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        } catch (_: Exception) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT)
        }

        val sigBytes = try {
            Base64.decode(parts[2], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        } catch (_: Exception) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT)
        }

        if (sigBytes.size != 64) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE)
        }

        val payloadText = String(payloadBytes, StandardCharsets.UTF_8)
        val fields = payloadText.split("|")
        if (fields.size < 4) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT)
        }

        val tokenInstallId = fields[0].trim()
        val issuedAtSec = fields[1].toLongOrNull()
            ?: return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT)
        val expiresAtSec = fields[2].toLongOrNull()
            ?: return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT)
        val tokenId = fields[3].trim()

        if (tokenInstallId.isEmpty() || tokenId.length < 4 || issuedAtSec <= 0L || expiresAtSec < issuedAtSec) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT)
        }

        // Verify cryptographic Ed25519 signature before trusting any claim semantics
        if (!Ed25519Verifier.verify(payloadBytes, sigBytes, publicKey)) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE)
        }

        if (!tokenInstallId.equals(installationId.trim(), ignoreCase = false)) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INSTALLATION_MISMATCH)
        }

        if (nowEpochSeconds > expiresAtSec) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.EXPIRED)
        }

        if (issuedAtSec > nowEpochSeconds + CLOCK_SKEW_TOLERANCE_SECONDS) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT)
        }

        return ActivationVerificationResult.Valid(
            VerifiedActivationPayload(
                installationId = tokenInstallId,
                issuedAtEpochSec = issuedAtSec,
                expiresAtEpochSec = expiresAtSec,
                tokenId = tokenId,
            )
        )
    }

    fun isValidUuidV4(value: String): Boolean {
        return try {
            val parsed = UUID.fromString(value.trim())
            parsed.version() == 4 && parsed.toString().equals(value.trim(), ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }
}
