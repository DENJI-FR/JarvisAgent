package com.jarvis.agent.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.jarvis.agent.agent.ChatEntry
import com.jarvis.agent.agent.ToolCallRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.encryptedChatDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_encrypted_chats"
)

data class AppEncryptionState(
    val loaded: Boolean = false,
    val encryptionEnabled: Boolean = true,
    val blockScreenshots: Boolean = true,
    val encryptedRecordCount: Int = 0,
    val cipherHealthy: Boolean = true
)

@Serializable
private data class PersistedToolCall(
    val name: String,
    val argsJson: String,
    val resultSummary: String,
    val rawResultJson: String,
    val success: Boolean
)

@Serializable
private data class PersistedChatEntry(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val toolCalls: List<PersistedToolCall> = emptyList(),
    val isError: Boolean = false,
    val needsApiKeyAction: Boolean = false
)

/**
 * DataStore + Tink AES256-GCM encrypted persistence for user chats, commands, tool calls,
 * and assistant replies. Includes Settings toggles for encryption at rest and screenshot /
 * Recents thumbnail blocking (FLAG_SECURE).
 */
class EncryptedChatStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val cipher = AppCipher.getInstance(appContext)
    private val ioMutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    private val _state = MutableStateFlow(AppEncryptionState())
    val state: StateFlow<AppEncryptionState> = _state.asStateFlow()

    suspend fun loadEntriesAndSettings(): List<ChatEntry> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val prefs = try {
                appContext.encryptedChatDataStore.data.first()
            } catch (_: Throwable) {
                _state.value = AppEncryptionState(
                    loaded = true,
                    encryptionEnabled = true,
                    blockScreenshots = true,
                    encryptedRecordCount = 0,
                    cipherHealthy = cipher.isHealthy
                )
                return@withLock emptyList()
            }

            val encEnabled = prefs[KEY_ENCRYPTION_ENABLED] ?: true
            val blockShots = prefs[KEY_BLOCK_SCREENSHOTS] ?: true

            val rawJson = if (encEnabled) {
                val encPayload = prefs[KEY_ENCRYPTED_PAYLOAD]
                if (!encPayload.isNullOrBlank()) {
                    cipher.decrypt(encPayload, ASSOCIATED_DATA)
                } else {
                    // One-time migration if legacy plaintext existed before encryption was turned ON.
                    val plain = prefs[KEY_PLAIN_PAYLOAD]
                    if (!plain.isNullOrBlank()) {
                        val reEncrypted = cipher.encrypt(plain, ASSOCIATED_DATA)
                        if (reEncrypted != null) {
                            runCatching {
                                appContext.encryptedChatDataStore.edit { edit ->
                                    edit[KEY_ENCRYPTED_PAYLOAD] = reEncrypted
                                    edit.remove(KEY_PLAIN_PAYLOAD)
                                }
                            }
                        }
                    }
                    plain
                }
            } else {
                prefs[KEY_PLAIN_PAYLOAD] ?: prefs[KEY_ENCRYPTED_PAYLOAD]?.let {
                    cipher.decrypt(it, ASSOCIATED_DATA)
                }
            }

            val decoded = decodeEntries(rawJson)
            _state.value = AppEncryptionState(
                loaded = true,
                encryptionEnabled = encEnabled,
                blockScreenshots = blockShots,
                encryptedRecordCount = decoded.size,
                cipherHealthy = cipher.isHealthy
            )
            decoded
        }
    }

    suspend fun saveEntries(entries: List<ChatEntry>) = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val current = _state.value
            val trimmed = entries.takeLast(MAX_PERSISTED_ENTRIES)
            val serialized = encodeEntries(trimmed)

            try {
                if (current.encryptionEnabled) {
                    val ciphertext = cipher.encrypt(serialized, ASSOCIATED_DATA)
                    if (ciphertext != null) {
                        appContext.encryptedChatDataStore.edit { prefs ->
                            prefs[KEY_ENCRYPTION_ENABLED] = true
                            prefs[KEY_ENCRYPTED_PAYLOAD] = ciphertext
                            prefs.remove(KEY_PLAIN_PAYLOAD)
                        }
                    } else {
                        // Never downgrade encrypted chats to plaintext if Keystore is unavailable.
                        appContext.encryptedChatDataStore.edit { prefs ->
                            prefs[KEY_ENCRYPTION_ENABLED] = true
                            prefs.remove(KEY_PLAIN_PAYLOAD)
                        }
                    }
                } else {
                    appContext.encryptedChatDataStore.edit { prefs ->
                        prefs[KEY_ENCRYPTION_ENABLED] = false
                        prefs[KEY_PLAIN_PAYLOAD] = serialized
                        prefs.remove(KEY_ENCRYPTED_PAYLOAD)
                    }
                }
            } catch (_: Throwable) {
                // Keep in-memory session running smoothly if DataStore write fails transiently.
            }

            _state.value = _state.value.copy(
                encryptedRecordCount = trimmed.size,
                cipherHealthy = cipher.isHealthy
            )
        }
    }

    suspend fun setEncryptionEnabled(enabled: Boolean, currentEntries: List<ChatEntry>) {
        withContext(Dispatchers.IO) {
            _state.value = _state.value.copy(encryptionEnabled = enabled)
            try {
                appContext.encryptedChatDataStore.edit { prefs ->
                    prefs[KEY_ENCRYPTION_ENABLED] = enabled
                }
            } catch (_: Throwable) {
                // Safe fallback.
            }
        }
        saveEntries(currentEntries)
    }

    suspend fun setBlockScreenshots(enabled: Boolean) = withContext(Dispatchers.IO) {
        _state.value = _state.value.copy(blockScreenshots = enabled)
        runCatching {
            appContext.encryptedChatDataStore.edit { prefs ->
                prefs[KEY_BLOCK_SCREENSHOTS] = enabled
            }
        }
    }

    suspend fun wipeAllChats() = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            runCatching {
                appContext.encryptedChatDataStore.edit { prefs ->
                    prefs.remove(KEY_ENCRYPTED_PAYLOAD)
                    prefs.remove(KEY_PLAIN_PAYLOAD)
                }
            }
            _state.value = _state.value.copy(encryptedRecordCount = 0)
        }
    }

    private fun encodeEntries(entries: List<ChatEntry>): String {
        val dtoList = entries.map { entry ->
            when (entry) {
                is ChatEntry.User -> PersistedChatEntry(
                    id = entry.id,
                    isUser = true,
                    text = entry.text
                )
                is ChatEntry.Assistant -> PersistedChatEntry(
                    id = entry.id,
                    isUser = false,
                    text = entry.text,
                    toolCalls = entry.toolCalls.map {
                        PersistedToolCall(
                            name = it.name,
                            argsJson = it.argsJson,
                            resultSummary = it.resultSummary,
                            rawResultJson = it.rawResultJson,
                            success = it.success
                        )
                    },
                    isError = entry.isError,
                    needsApiKeyAction = entry.needsApiKeyAction
                )
            }
        }
        return json.encodeToString(dtoList)
    }

    private fun decodeEntries(rawJson: String?): List<ChatEntry> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return try {
            json.decodeFromString<List<PersistedChatEntry>>(rawJson).map { dto ->
                if (dto.isUser) {
                    ChatEntry.User(id = dto.id, text = dto.text)
                } else {
                    ChatEntry.Assistant(
                        id = dto.id,
                        text = dto.text,
                        toolCalls = dto.toolCalls.map {
                            ToolCallRecord(
                                name = it.name,
                                argsJson = it.argsJson,
                                resultSummary = it.resultSummary,
                                rawResultJson = it.rawResultJson,
                                success = it.success
                            )
                        },
                        isError = dto.isError,
                        needsApiKeyAction = dto.needsApiKeyAction
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    companion object {
        const val DATASTORE_FILE = "datastore/jarvis_encrypted_chats.preferences_pb"
        private const val MAX_PERSISTED_ENTRIES = 120
        private val ASSOCIATED_DATA = "com.jarvis.agent:chat_history:v1".toByteArray(Charsets.UTF_8)

        private val KEY_ENCRYPTION_ENABLED = booleanPreferencesKey("app_encryption_enabled")
        private val KEY_BLOCK_SCREENSHOTS = booleanPreferencesKey("block_screenshots_enabled")
        private val KEY_ENCRYPTED_PAYLOAD = stringPreferencesKey("encrypted_chat_payload")
        private val KEY_PLAIN_PAYLOAD = stringPreferencesKey("plain_chat_payload")

        @Volatile
        private var instance: EncryptedChatStore? = null

        fun getInstance(context: Context): EncryptedChatStore {
            return instance ?: synchronized(this) {
                instance ?: EncryptedChatStore(context.applicationContext).also { instance = it }
            }
        }
    }
}
