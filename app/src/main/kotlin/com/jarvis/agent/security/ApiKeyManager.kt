package com.jarvis.agent.security

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.GeneralSecurityException
import java.util.concurrent.TimeUnit

private val Context.apiKeyDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_secure_keys"
)

data class ApiKeyState(
    val loaded: Boolean = false,
    val hasKey: Boolean = false,
    val maskedKey: String? = null
)

data class ApiKeyValidationResult(
    val isValid: Boolean,
    val message: String,
    val httpCode: Int? = null
)

/**
 * BYOK encrypted credential store using Jetpack DataStore + Google Tink (AES256_GCM)
 * wrapped by Android Keystore (`android-keystore://jarvis_master_key`).
 *
 * Security invariants:
 * - Plaintext API keys are NEVER written to disk, SharedPreferences, BuildConfig, or Logcat.
 * - Only Base64-encoded AEAD ciphertext (bound with AAD) is stored in DataStore.
 * - Plaintext is decrypted in memory solely for the duration of an official Gemini API request.
 */
class ApiKeyManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val dataStore = appContext.apiKeyDataStore
    private val cryptoMutex = Mutex()

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var aeadInstance: Aead? = null

    private val _state = MutableStateFlow(ApiKeyState())
    val state: StateFlow<ApiKeyState> = _state.asStateFlow()

    /**
     * Loads key availability and masked display form (`AIza••••...xxxx`) without exposing plaintext.
     * If the Android Keystore master key was invalidated, unreadable ciphertext is safely cleared.
     */
    suspend fun initialize(): ApiKeyState = withContext(Dispatchers.IO) {
        val decrypted = readAndDecryptInternal()
        val updated = if (!decrypted.isNullOrBlank()) {
            ApiKeyState(
                loaded = true,
                hasKey = true,
                maskedKey = maskApiKey(decrypted)
            )
        } else {
            ApiKeyState(loaded = true, hasKey = false, maskedKey = null)
        }
        _state.value = updated
        updated
    }

    suspend fun hasApiKey(): Boolean {
        val current = _state.value
        if (current.loaded) return current.hasKey
        return initialize().hasKey
    }

    suspend fun getApiKey(): String? = withContext(Dispatchers.IO) {
        readAndDecryptInternal()?.takeIf { it.isNotBlank() }
    }

    suspend fun getMaskedKey(): String? {
        val current = _state.value
        if (current.loaded) return current.maskedKey
        return initialize().maskedKey
    }

    /**
     * Encrypts [rawKey] with Tink AES256-GCM before storing Base64 ciphertext in DataStore.
     */
    suspend fun saveApiKey(rawKey: String) = withContext(Dispatchers.IO) {
        val trimmed = rawKey.trim()
        require(trimmed.isNotEmpty()) { "API key cannot be empty." }

        val aead = getOrCreateAead()
            ?: throw IllegalStateException("Android Keystore encryption is unavailable on this device.")
        val plainBytes = trimmed.toByteArray(Charsets.UTF_8)
        val encoded = try {
            val cipherBytes = aead.encrypt(plainBytes, ASSOCIATED_DATA)
            Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
        } finally {
            plainBytes.fill(0)
        }

        dataStore.edit { prefs ->
            prefs[KEY_API_KEY_CIPHERTEXT] = encoded
        }

        _state.value = ApiKeyState(
            loaded = true,
            hasKey = true,
            maskedKey = maskApiKey(trimmed)
        )
    }

    /**
     * Permanently removes the encrypted Gemini API key from DataStore.
     */
    suspend fun clearApiKey() = withContext(Dispatchers.IO) {
        dataStore.edit { prefs ->
            prefs.remove(KEY_API_KEY_CIPHERTEXT)
        }
        _state.value = ApiKeyState(loaded = true, hasKey = false, maskedKey = null)
    }

    /**
     * Verifies [rawKey] directly against the official Gemini API endpoint without consuming tokens
     * and without logging or transmitting the key anywhere else.
     */
    suspend fun validateApiKey(rawKey: String): ApiKeyValidationResult = withContext(Dispatchers.IO) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            return@withContext ApiKeyValidationResult(
                isValid = false,
                message = "Please enter your Gemini API key."
            )
        }
        if (trimmed.length < MIN_KEY_LENGTH || trimmed.any { it.isWhitespace() }) {
            return@withContext ApiKeyValidationResult(
                isValid = false,
                message = "That doesn't look like a valid Gemini API key (remove spaces and paste the full key)."
            )
        }

        val request = Request.Builder()
            .url(VALIDATION_URL)
            .addHeader("x-goog-api-key", trimmed)
            .get()
            .build()

        return@withContext try {
            validationHttpClient.newCall(request).execute().use { response ->
                val code = response.code
                val body = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> ApiKeyValidationResult(
                        isValid = true,
                        message = "Key verified with Gemini API.",
                        httpCode = code
                    )
                    code == 400 || code == 401 || code == 403 -> ApiKeyValidationResult(
                        isValid = false,
                        message = "Gemini rejected this key (HTTP $code). Double-check or generate a new key in AI Studio.",
                        httpCode = code
                    )
                    code == 429 -> ApiKeyValidationResult(
                        isValid = true,
                        message = "Key accepted (rate limit currently reached, try sending in a moment).",
                        httpCode = code
                    )
                    else -> {
                        val apiError = extractSafeError(body)
                        ApiKeyValidationResult(
                            isValid = false,
                            message = "Validation returned HTTP $code: $apiError",
                            httpCode = code
                        )
                    }
                }
            }
        } catch (_: Exception) {
            ApiKeyValidationResult(
                isValid = false,
                message = "Couldn't reach the Gemini API. Check your internet connection and try again."
            )
        }
    }

    private suspend fun readAndDecryptInternal(): String? {
        val encoded = try {
            dataStore.data.first()[KEY_API_KEY_CIPHERTEXT]
        } catch (_: Exception) {
            null
        } ?: return null

        if (encoded.isBlank()) return null

        return try {
            val cipherBytes = Base64.decode(encoded, Base64.NO_WRAP)
            val aead = getOrCreateAead() ?: return null
            val plainBytes = aead.decrypt(cipherBytes, ASSOCIATED_DATA)
            try {
                String(plainBytes, Charsets.UTF_8).trim()
            } finally {
                plainBytes.fill(0)
            }
        } catch (_: GeneralSecurityException) {
            // Master key invalidated or corrupted ciphertext — clear cleanly so user re-enters.
            runCatching { clearApiKey() }
            null
        } catch (_: IllegalArgumentException) {
            runCatching { clearApiKey() }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun getOrCreateAead(): Aead? {
        aeadInstance?.let { return it }
        return cryptoMutex.withLock {
            aeadInstance?.let { return@withLock it }
            try {
                AeadConfig.register()
                val keysetHandle = try {
                    buildKeysetHandle()
                } catch (_: Throwable) {
                    // Recover cleanly if Android Keystore key was reset (e.g. device lock change).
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
                aead
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun buildKeysetHandle() = AndroidKeysetManager.Builder()
        .withSharedPref(appContext, KEYSET_PREF_KEY, KEYSET_PREF_FILE)
        .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
        .withMasterKeyUri(MASTER_KEY_URI)
        .build()
        .keysetHandle

    private fun maskApiKey(key: String): String {
        val clean = key.trim()
        return if (clean.length > 10) {
            "${clean.take(4)}••••...${clean.takeLast(4)}"
        } else {
            "••••${clean.takeLast(2)}"
        }
    }

    private fun extractSafeError(rawBody: String): String {
        return try {
            val root = json.parseToJsonElement(rawBody).jsonObject
            root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                ?.take(140)
                ?: "Unexpected error"
        } catch (_: Exception) {
            "Unexpected error"
        }
    }

    companion object {
        const val AI_STUDIO_URL = "https://aistudio.google.com/apikey"

        private const val MASTER_KEY_URI = "android-keystore://jarvis_master_key"
        private const val KEYSET_PREF_FILE = "jarvis_tink_keyset_prefs"
        private const val KEYSET_PREF_KEY = "jarvis_gemini_keyset"
        private const val MIN_KEY_LENGTH = 20
        private const val VALIDATION_URL = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1"

        private val KEY_API_KEY_CIPHERTEXT = stringPreferencesKey("gemini_api_key_ct")
        private val ASSOCIATED_DATA = "com.jarvis.agent:gemini_api_key:v1".toByteArray(Charsets.UTF_8)

        private val validationHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(6, TimeUnit.SECONDS)
                .build()
        }

        @Volatile
        private var instance: ApiKeyManager? = null

        fun getInstance(context: Context): ApiKeyManager {
            return instance ?: synchronized(this) {
                instance ?: ApiKeyManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
