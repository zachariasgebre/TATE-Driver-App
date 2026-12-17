package com.example.domain.security

import android.content.Context
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.UUID

interface InstallationIdentityStore {
    fun getOrCreateInstallationId(): String
    fun getExistingInstallationId(): String?
    fun ensurePersisted(installationId: String)
}

object UuidV4Generator {
    private val secureRandom = SecureRandom()

    fun generate(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        // RFC 4122 version 4 & variant 1 (DCE 1.1)
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
        val buffer = ByteBuffer.wrap(bytes)
        val msb = buffer.long
        val lsb = buffer.long
        return UUID(msb, lsb).toString()
    }
}

/**
 * Persists the installation's cryptographically random UUID v4 inside private application storage,
 * sealed with Android Keystore when available. Cleared automatically on app data wipe or uninstall.
 * Never reads restricted hardware identifiers (IMEI, serial number, phone number, etc.).
 */
class ProtectedInstallationIdentityStore(
    context: Context,
    private val keystoreManager: KeystoreManager,
    private val prefsName: String = PREFS_NAME,
) : InstallationIdentityStore {

    private val appContext = context.applicationContext
    private val prefs by lazy {
        appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    }

    @Synchronized
    override fun getExistingInstallationId(): String? {
        val sealedB64 = prefs.getString(KEY_SEALED_ID, null)
        val ivB64 = prefs.getString(KEY_SEALED_IV, null)
        if (!sealedB64.isNullOrBlank() && !ivB64.isNullOrBlank()) {
            val unwrapped = try {
                val payload = KeystoreWrappedPayload(
                    ciphertext = CryptoManager.decodeBase64(sealedB64),
                    iv = CryptoManager.decodeBase64(ivB64),
                )
                keystoreManager.unwrapWithKeystore(AndroidKeystoreManager.IDENTITY_KEY_ALIAS, payload)
                    ?.let { String(it, StandardCharsets.UTF_8) }
            } catch (_: Exception) {
                null
            }
            if (unwrapped != null && ActivationVerifier.isValidUuidV4(unwrapped)) {
                return unwrapped
            }
        }
        val plainFallback = prefs.getString(KEY_FALLBACK_ID, null)
        if (!plainFallback.isNullOrBlank() && ActivationVerifier.isValidUuidV4(plainFallback)) {
            return plainFallback
        }
        return null
    }

    @Synchronized
    override fun getOrCreateInstallationId(): String {
        getExistingInstallationId()?.let { return it }
        val freshUuid = UuidV4Generator.generate()
        persistUuid(freshUuid)
        return freshUuid
    }

    @Synchronized
    override fun ensurePersisted(installationId: String) {
        if (!ActivationVerifier.isValidUuidV4(installationId)) return
        if (getExistingInstallationId() == installationId) return
        persistUuid(installationId)
    }

    private fun persistUuid(uuid: String) {
        val editor = prefs.edit()
        val wrapped = try {
            keystoreManager.wrapWithKeystore(
                AndroidKeystoreManager.IDENTITY_KEY_ALIAS,
                uuid.toByteArray(StandardCharsets.UTF_8),
            )
        } catch (_: Exception) {
            null
        }
        if (wrapped != null) {
            editor.putString(KEY_SEALED_ID, CryptoManager.encodeBase64(wrapped.ciphertext))
            editor.putString(KEY_SEALED_IV, CryptoManager.encodeBase64(wrapped.iv))
            editor.remove(KEY_FALLBACK_ID)
        } else {
            editor.putString(KEY_FALLBACK_ID, uuid)
        }
        editor.commit()
    }

    companion object {
        const val PREFS_NAME = "tate_protected_identity"
        private const val KEY_SEALED_ID = "sealed_installation_uuid"
        private const val KEY_SEALED_IV = "sealed_installation_iv"
        private const val KEY_FALLBACK_ID = "private_installation_uuid"
    }
}

class InMemoryInstallationIdentityStore(
    initialId: String? = null,
) : InstallationIdentityStore {
    private var storedId: String? = initialId?.takeIf { ActivationVerifier.isValidUuidV4(it) }

    @Synchronized
    override fun getOrCreateInstallationId(): String {
        storedId?.let { return it }
        val fresh = UuidV4Generator.generate()
        storedId = fresh
        return fresh
    }

    @Synchronized
    override fun getExistingInstallationId(): String? = storedId

    @Synchronized
    override fun ensurePersisted(installationId: String) {
        if (ActivationVerifier.isValidUuidV4(installationId)) {
            storedId = installationId
        }
    }
}
