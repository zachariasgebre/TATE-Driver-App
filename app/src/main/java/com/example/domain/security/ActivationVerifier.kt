package com.example.domain.security

import android.util.Base64
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.PublicKey
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone
import java.util.UUID
import org.json.JSONObject

enum class ActivationFailureReason {
    INVALID_FORMAT,
    INVALID_SIGNATURE,
    INSTALLATION_MISMATCH,
    EXPIRED,
    TOKEN_ALREADY_USED,
    ALREADY_ACTIVATED,
}

data class VerifiedActivationPayload(
    val schemaVersion: Int,
    val tokenId: String,
    val installationId: String,
    val platform: String,
    val issuedAtUtc: String,
    val issuedAtEpochSec: Long,
    val expiresAtUtc: String?,
    val expiresAtEpochSec: Long?,
    val status: String,
    val keyId: String,
)

sealed interface ActivationVerificationResult {
    data class Valid(val payload: VerifiedActivationPayload) : ActivationVerificationResult
    data class Invalid(val reason: ActivationFailureReason) : ActivationVerificationResult
}

/**
 * Verifies offline activation tokens signed by the developer's private Ed25519 key
 * (Windows Developer Activation Manager contract).
 * Only the public Ed25519 verification key is embedded in the driver application.
 *
 * Token format:
 *   TATE1.<base64url(canonical_utf8_json_payload)>.<base64url(ed25519_signature)>
 *
 * Signed message (exact ASCII bytes):
 *   TATE1.<base64url_payload>
 *
 * Payload JSON schema v1:
 *   {
 *     "schema_version": 1,
 *     "token_id": "<UUID>",
 *     "installation_id": "<UUID>",
 *     "platform": "android",
 *     "issued_at_utc": "<ISO-8601 UTC/offset timestamp>",
 *     "expires_at_utc": "<ISO-8601 UTC/offset timestamp>" | null,
 *     "status": "authorized",
 *     "key_id": "tate-ed25519-..."
 *   }
 */
object ActivationVerifier {

    const val TOKEN_PREFIX = "TATE1"
    const val SUPPORTED_SCHEMA_VERSION = 1
    const val EXPECTED_PLATFORM = "android"
    const val EXPECTED_STATUS = "authorized"
    private const val CLOCK_SKEW_TOLERANCE_SECONDS = 300L
    private const val BASE64_URL_FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    private const val MAX_KEY_ID_LENGTH = 128

    private val BASE64_URL_REGEX = Regex("^[A-Za-z0-9_-]+$")
    private val ISO_8601_REGEX = Regex(
        "^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})(?:\\.(\\d{1,9}))?(Z|[+-]\\d{2}:\\d{2}|[+-]\\d{4})$"
    )
    private val REQUIRED_JSON_FIELDS = listOf(
        "schema_version",
        "token_id",
        "installation_id",
        "platform",
        "issued_at_utc",
        "expires_at_utc",
        "status",
        "key_id",
    )

    // Public Ed25519 SubjectPublicKeyInfo (X.509 DER, 44 bytes, Base64) from Windows Developer Tool.
    // Private signing key stays exclusively in the external Developer Desktop Tool and is NEVER embedded here.
    const val EMBEDDED_PUBLIC_KEY_BASE64 =
        "MCowBQYDK2VwAyEAKOsr1Y3caAdChH8Zr/1n5Twqg3IjGCBb/sqruIEafHU="
    const val EMBEDDED_KEY_ID = "tate-ed25519-ab0065d1a99e"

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

        val payloadPart = parts[1]
        val signaturePart = parts[2]

        val payloadBytes = decodeBase64UrlStrict(payloadPart)
            ?: return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT)

        val sigBytes = decodeBase64UrlStrict(signaturePart)
            ?: return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT)

        if (sigBytes.size != 64) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE)
        }

        // Verify cryptographic Ed25519 signature over the exact ASCII signing input
        // "TATE1.<base64url_payload>" before parsing or trusting any JSON claim.
        val signedMessageBytes = "${parts[0]}.$payloadPart".toByteArray(StandardCharsets.US_ASCII)
        if (!Ed25519Verifier.verify(signedMessageBytes, sigBytes, publicKey)) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_SIGNATURE)
        }

        val payload = parseAndValidatePayload(payloadBytes)
            ?: return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT)

        val expectedInstallationId = installationId.trim()
        if (!payload.installationId.equals(expectedInstallationId, ignoreCase = true)) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INSTALLATION_MISMATCH)
        }

        val expiresAt = payload.expiresAtEpochSec
        if (expiresAt != null && nowEpochSeconds > expiresAt) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.EXPIRED)
        }

        if (payload.issuedAtEpochSec > nowEpochSeconds + CLOCK_SKEW_TOLERANCE_SECONDS) {
            return ActivationVerificationResult.Invalid(ActivationFailureReason.INVALID_FORMAT)
        }

        return ActivationVerificationResult.Valid(payload)
    }

    private fun decodeBase64UrlStrict(encoded: String): ByteArray? {
        if (encoded.isEmpty() || !BASE64_URL_REGEX.matches(encoded)) return null
        if (encoded.length % 4 == 1) return null
        return try {
            val decoded = Base64.decode(encoded, BASE64_URL_FLAGS)
            val reencoded = Base64.encodeToString(decoded, BASE64_URL_FLAGS)
            if (reencoded == encoded) decoded else null
        } catch (_: Exception) {
            null
        }
    }

    private fun parseAndValidatePayload(payloadBytes: ByteArray): VerifiedActivationPayload? {
        val payloadText = try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(payloadBytes))
                .toString()
        } catch (_: CharacterCodingException) {
            return null
        }

        val trimmed = payloadText.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return null
        }

        val obj = try {
            JSONObject(trimmed)
        } catch (_: Exception) {
            return null
        }

        for (field in REQUIRED_JSON_FIELDS) {
            if (!obj.has(field)) return null
        }

        val schemaVersion = parseStrictInt(obj, "schema_version") ?: return null
        if (schemaVersion != SUPPORTED_SCHEMA_VERSION) return null

        val rawTokenId = parseStrictNonBlankString(obj, "token_id") ?: return null
        if (!isValidUuid(rawTokenId)) return null
        val normalizedTokenId = rawTokenId.lowercase()

        val rawInstallationId = parseStrictNonBlankString(obj, "installation_id") ?: return null
        if (!isValidUuid(rawInstallationId)) return null
        val normalizedInstallationId = rawInstallationId.lowercase()

        val platform = parseStrictNonBlankString(obj, "platform") ?: return null
        if (platform != EXPECTED_PLATFORM) return null

        val status = parseStrictNonBlankString(obj, "status") ?: return null
        if (status != EXPECTED_STATUS) return null

        val keyId = parseStrictNonBlankString(obj, "key_id") ?: return null
        if (keyId.length > MAX_KEY_ID_LENGTH) return null

        val issuedAtUtc = parseStrictNonBlankString(obj, "issued_at_utc") ?: return null
        val issuedAt = parseIso8601Timestamp(issuedAtUtc) ?: return null
        if (issuedAt.epochSecond <= 0L) return null

        val expiresAtUtc: String?
        val expiresAt: ParsedIsoTimestamp?
        if (obj.isNull("expires_at_utc")) {
            expiresAtUtc = null
            expiresAt = null
        } else {
            val rawExpires = parseStrictNonBlankString(obj, "expires_at_utc") ?: return null
            val parsedExpires = parseIso8601Timestamp(rawExpires) ?: return null
            if (parsedExpires.compareTo(issuedAt) < 0) return null
            expiresAtUtc = rawExpires
            expiresAt = parsedExpires
        }

        return VerifiedActivationPayload(
            schemaVersion = schemaVersion,
            tokenId = normalizedTokenId,
            installationId = normalizedInstallationId,
            platform = platform,
            issuedAtUtc = issuedAtUtc,
            issuedAtEpochSec = issuedAt.epochSecond,
            expiresAtUtc = expiresAtUtc,
            expiresAtEpochSec = expiresAt?.epochSecond,
            status = status,
            keyId = keyId,
        )
    }

    private fun parseStrictInt(obj: JSONObject, key: String): Int? {
        if (obj.isNull(key)) return null
        val value = obj.opt(key) ?: return null
        return when (value) {
            is Int -> value
            is Long -> if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else null
            else -> null
        }
    }

    private fun parseStrictNonBlankString(obj: JSONObject, key: String): String? {
        if (obj.isNull(key)) return null
        val value = obj.opt(key)
        if (value !is String) return null
        val trimmed = value.trim()
        return trimmed.takeIf { it.isNotEmpty() }
    }

    private data class ParsedIsoTimestamp(
        val epochSecond: Long,
        val nanoOfSecond: Int,
    ) : Comparable<ParsedIsoTimestamp> {
        override fun compareTo(other: ParsedIsoTimestamp): Int {
            val secCmp = epochSecond.compareTo(other.epochSecond)
            return if (secCmp != 0) secCmp else nanoOfSecond.compareTo(other.nanoOfSecond)
        }
    }

    /**
     * Parses RFC 3339 / ISO-8601 timestamps with optional 1–9 fractional second digits
     * (including .NET DateTimeOffset 7-digit ticks such as 2026-12-28T20:39:45.5778784+00:00)
     * across Android API 24+ without requiring java.time desugaring.
     */
    private fun parseIso8601Timestamp(input: String): ParsedIsoTimestamp? {
        val match = ISO_8601_REGEX.matchEntire(input) ?: return null
        return try {
            val year = match.groupValues[1].toInt()
            val month = match.groupValues[2].toInt()
            val day = match.groupValues[3].toInt()
            val hour = match.groupValues[4].toInt()
            val minute = match.groupValues[5].toInt()
            val second = match.groupValues[6].toInt()
            val fractionRaw = match.groupValues[7]
            val offsetRaw = match.groupValues[8]

            if (month !in 1..12 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
                return null
            }

            val offsetSeconds = if (offsetRaw == "Z") {
                0L
            } else {
                val sign = if (offsetRaw[0] == '+') 1L else -1L
                val digits = offsetRaw.substring(1).replace(":", "")
                val offHour = digits.substring(0, 2).toInt()
                val offMinute = digits.substring(2, 4).toInt()
                if (offHour !in 0..23 || offMinute !in 0..59) return null
                sign * (offHour * 3600L + offMinute * 60L)
            }

            val nanos = if (fractionRaw.isEmpty()) {
                0
            } else {
                fractionRaw.padEnd(9, '0').toInt()
            }

            val cal = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
                isLenient = false
                clear()
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month - 1)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, second)
                set(Calendar.MILLISECOND, 0)
            }
            val localEpochSec = Math.floorDiv(cal.timeInMillis, 1000L)
            val utcEpochSec = localEpochSec - offsetSeconds
            ParsedIsoTimestamp(utcEpochSec, nanos)
        } catch (_: Exception) {
            null
        }
    }

    fun isValidUuid(value: String): Boolean {
        val trimmed = value.trim()
        return try {
            val parsed = UUID.fromString(trimmed)
            parsed.toString().equals(trimmed, ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }

    fun isValidUuidV4(value: String): Boolean {
        val trimmed = value.trim()
        return try {
            val parsed = UUID.fromString(trimmed)
            parsed.version() == 4 && parsed.toString().equals(trimmed, ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }
}
