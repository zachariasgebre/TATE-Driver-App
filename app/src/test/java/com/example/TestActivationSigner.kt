package com.example

import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature

/**
 * Ephemeral test-only Ed25519 keypair and token signer used strictly by unit/Robolectric tests.
 * Production builds NEVER include a private signing key.
 */
object TestActivationSigner {
    fun generateKeyPair(): KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    fun signToken(
        keyPair: KeyPair,
        installationId: String,
        issuedAtSec: Long = System.currentTimeMillis() / 1000L - 60L,
        expiresAtSec: Long = System.currentTimeMillis() / 1000L + 365L * 86_400L,
        tokenId: String = "TEST-${System.nanoTime()}",
    ): String {
        val payloadBytes = "$installationId|$issuedAtSec|$expiresAtSec|$tokenId"
            .toByteArray(StandardCharsets.UTF_8)
        val sig = Signature.getInstance("Ed25519").apply {
            initSign(keyPair.private)
            update(payloadBytes)
        }.sign()
        val flags = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        return "TATE1.${Base64.encodeToString(payloadBytes, flags)}.${Base64.encodeToString(sig, flags)}"
    }
}
