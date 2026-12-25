package com.jarvis.agent.security

import android.content.Context
import android.util.Base64
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.GeneralSecurityException

/**
 * Shared Google Tink (AES256-GCM) cipher backed by Android Keystore for encrypting
 * on-device chats, command histories, and custom command aliases.
 *
 * Security notes:
 * - Plaintext is never written to disk when encryption is enabled.
 * - Handles Keystore invalidation or corrupted keysets gracefully without crashing startup.
 */
class AppCipher private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val mutex = Mutex()

    @Volatile
    private var aeadInstance: Aead? = null

    @Volatile
    var isHealthy: Boolean = true
        private set

    suspend fun encrypt(plaintext: String, associatedData: ByteArray): String? {
        return try {
            val aead = getOrCreateAead() ?: return null
            val plainBytes = plaintext.toByteArray(Charsets.UTF_8)
            try {
                val cipherBytes = aead.encrypt(plainBytes, associatedData)
                Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            } finally {
                plainBytes.fill(0)
            }
        } catch (_: Throwable) {
            isHealthy = false
            null
        }
    }

    suspend fun decrypt(ciphertextB64: String, associatedData: ByteArray): String? {
        if (ciphertextB64.isBlank()) return null
        return try {
            val aead = getOrCreateAead() ?: return null
            val cipherBytes = Base64.decode(ciphertextB64, Base64.NO_WRAP)
            val plainBytes = aead.decrypt(cipherBytes, associatedData)
            try {
                String(plainBytes, Charsets.UTF_8)
            } finally {
                plainBytes.fill(0)
            }
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: Throwable) {
            isHealthy = false
            null
        }
    }

    private suspend fun getOrCreateAead(): Aead? {
        aeadInstance?.let { return it }
        return mutex.withLock {
            aeadInstance?.let { return@withLock it }
            try {
                AeadConfig.register()
                val keysetHandle = try {
                    buildKeysetHandle()
                } catch (_: Throwable) {
                    // Recover cleanly if Android Keystore master key was invalidated (e.g. lock screen change).
                    runCatching {
                        appContext.getSharedPreferences(KEYSET_PREF_FILE, Context.MODE_PRIVATE)
                            .edit()
                            .clear()
                            .apply()
                    }
                    buildKeysetHandle()
                }
                val aead = keysetHandle.getPrimitive(Aead::class.java)
                aeadInstance = aead
                isHealthy = true
                aead
            } catch (_: Throwable) {
                isHealthy = false
                null
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun buildKeysetHandle() = AndroidKeysetManager.Builder()
        .withSharedPref(appContext, KEYSET_PREF_KEY, KEYSET_PREF_FILE)
        .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
        .withMasterKeyUri(MASTER_KEY_URI)
        .build()
        .keysetHandle

    companion object {
        const val KEYSET_PREF_FILE = "jarvis_app_cipher_keyset_prefs"
        private const val KEYSET_PREF_KEY = "jarvis_data_keyset"
        private const val MASTER_KEY_URI = "android-keystore://jarvis_app_cipher_master_key"

        @Volatile
        private var instance: AppCipher? = null

        fun getInstance(context: Context): AppCipher {
            return instance ?: synchronized(this) {
                instance ?: AppCipher(context.applicationContext).also { instance = it }
            }
        }
    }
}
