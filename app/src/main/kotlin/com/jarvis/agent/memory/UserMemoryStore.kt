package com.jarvis.agent.memory

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.userMemoryDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_user_memory"
)

/**
 * Local, on-device personalization memory backed by Jetpack DataStore.
 * Starts completely empty so public builds never ship personal facts.
 * Saved memories are injected strictly into the Gemini system prompt on each request.
 */
class UserMemoryStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    private val _memories = MutableStateFlow<Map<String, String>>(emptyMap())
    val memories: StateFlow<Map<String, String>> = _memories.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun initialize() {
        if (loaded) return
        try {
            val raw = appContext.userMemoryDataStore.data.first()[KEY_MEMORIES_JSON]
            if (!raw.isNullOrBlank()) {
                val decoded = runCatching {
                    json.decodeFromString<Map<String, String>>(raw)
                }.getOrNull().orEmpty()
                _memories.value = decoded
                    .filter { it.key.isNotBlank() && it.value.isNotBlank() }
                    .toSortedMap(String.CASE_INSENSITIVE_ORDER)
            }
        } catch (_: Throwable) {
            // Keep clean empty map if DataStore fails transiently.
        }
        loaded = true
    }

    suspend fun save(key: String, value: String): Boolean {
        initialize()
        val cleanKey = normalizeKey(key)
        val cleanVal = value.trim().take(MAX_VALUE_LENGTH)
        if (cleanKey.isEmpty() || cleanVal.isEmpty()) return false

        val updated = _memories.value.toMutableMap()
        // Replace existing key case-insensitively.
        updated.keys.firstOrNull { it.equals(cleanKey, ignoreCase = true) }?.let { updated.remove(it) }
        updated[cleanKey] = cleanVal

        persist(updated.toSortedMap(String.CASE_INSENSITIVE_ORDER))
        return true
    }

    suspend fun delete(key: String): Boolean {
        initialize()
        val cleanKey = normalizeKey(key)
        if (cleanKey.isEmpty()) return false
        val updated = _memories.value.toMutableMap()
        val matched = updated.keys.firstOrNull { it.equals(cleanKey, ignoreCase = true) } ?: return false
        updated.remove(matched)
        persist(updated.toSortedMap(String.CASE_INSENSITIVE_ORDER))
        return true
    }

    fun deleteAsync(key: String) {
        scope.launch { delete(key) }
    }

    suspend fun clearAll() {
        initialize()
        persist(emptyMap())
    }

    fun clearAllAsync() {
        scope.launch { clearAll() }
    }

    /**
     * Formats stored facts for dynamic injection into GeminiAgentClient's system instruction.
     * Returns empty string when no memories are stored yet.
     */
    fun formatForSystemPrompt(): String {
        val current = _memories.value
        if (current.isEmpty()) return ""
        val pairs = current.entries.joinToString("; ") { "${it.key}: ${it.value}" }
        return "[KNOWN FACTS ABOUT THE USER]: $pairs"
    }

    private suspend fun persist(map: Map<String, String>) {
        _memories.value = map
        runCatching {
            val encoded = json.encodeToString(map)
            appContext.userMemoryDataStore.edit { prefs ->
                if (map.isEmpty()) {
                    prefs.remove(KEY_MEMORIES_JSON)
                } else {
                    prefs[KEY_MEMORIES_JSON] = encoded
                }
            }
        }
    }

    private fun normalizeKey(raw: String): String =
        raw.trim()
            .lowercase()
            .replace(Regex("\\s+"), "_")
            .replace(Regex("[^a-z0-9_\\-]"), "")
            .take(MAX_KEY_LENGTH)

    companion object {
        private const val MAX_KEY_LENGTH = 48
        private const val MAX_VALUE_LENGTH = 240
        private val KEY_MEMORIES_JSON = stringPreferencesKey("user_memories_json")

        @Volatile
        private var instance: UserMemoryStore? = null

        fun getInstance(context: Context): UserMemoryStore {
            return instance ?: synchronized(this) {
                instance ?: UserMemoryStore(context.applicationContext).also { instance = it }
            }
        }
    }
}
