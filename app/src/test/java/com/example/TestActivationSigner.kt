package com.example

import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import org.json.JSONObject

/**
 * Ephemeral test-only Ed25519 keypair and token signer mimicking the exact
 * Windows Developer Activation Manager (C#/.NET) format strictly for unit/Robolectric tests.
 * Production builds NEVER include a private signing key.
 */
object TestActivationSigner {
    private const val BASE64_URL_FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    const val DEFAULT_KEY_ID = "tate-ed25519-test-key"

    fun generateKeyPair(): KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    fun signToken(
        keyPair: KeyPair,
        installationId: String,
        issuedAtSec: Long = System.currentTimeMillis() / 1000L - 60L,
        expiresAtSec: Long? = System.currentTimeMillis() / 1000L + 365L * 86_400L,
        tokenId: String = UUID.randomUUID().toString(),
        platform: String = "android",
        status: String = "authorized",
        schemaVersion: Int = 1,
        keyId: String = DEFAULT_KEY_ID,
        issuedAtUtcOverride: String? = null,
        expiresAtUtcOverride: String? = null,
    ): String {
        val json = JSONObject().apply {
            put("schema_version", schemaVersion)
            put("token_id", tokenId)
            put("installation_id", installationId)
            put("platform", platform)
            put("issued_at_utc", issuedAtUtcOverride ?: formatDotNetIso8601Utc(issuedAtSec))
            if (expiresAtUtcOverride != null) {
                put("expires_at_utc", expiresAtUtcOverride)
            } else if (expiresAtSec != null) {
                put("expires_at_utc", formatDotNetIso8601Utc(expiresAtSec))
            } else {
                put("expires_at_utc", JSONObject.NULL)
            }
            put("status", status)
            put("key_id", keyId)
        }
        return signRawJsonToken(keyPair, json.toString())
    }

    fun signRawJsonToken(
        keyPair: KeyPair,
        canonicalJson: String,
        prefix: String = "TATE1",
    ): String {
        val payloadBytes = canonicalJson.toByteArray(StandardCharsets.UTF_8)
        val payloadBase64Url = Base64.encodeToString(payloadBytes, BASE64_URL_FLAGS)
        val signingInput = "$prefix.$payloadBase64Url".toByteArray(StandardCharsets.US_ASCII)
        val sig = Signature.getInstance("Ed25519").apply {
            initSign(keyPair.private)
            update(signingInput)
        }.sign()
        val sigBase64Url = Base64.encodeToString(sig, BASE64_URL_FLAGS)
        return "$prefix.$payloadBase64Url.$sigBase64Url"
    }

    /** Formats epoch seconds with .NET-style 7 fractional digits and +00:00 offset. */
    fun formatDotNetIso8601Utc(epochSec: Long, sevenDigitFraction: String = "5778784"): String {
        val cal = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = epochSec * 1000L
        }
        return String.format(
            Locale.US,
            "%04d-%02d-%02dT%02d:%02d:%02d.%s+00:00",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
            cal.get(Calendar.SECOND),
            sevenDigitFraction,
        )
    }
}
