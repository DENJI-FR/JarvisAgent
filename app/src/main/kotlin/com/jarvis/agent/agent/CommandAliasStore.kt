package com.jarvis.agent.agent

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.jarvis.agent.security.AppCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.aliasDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_command_aliases"
)

@Serializable
data class CommandAlias(
    val phrase: String,
    val targetCommand: String,
    val isBuiltIn: Boolean = false
)

/**
 * Local DataStore-backed custom phrase aliases so users can teach instant shortcuts
 * (e.g., "bedtime" -> "lockdown" or "night lights" -> "glyph off") via chat or the HUD tab.
 * Encrypts saved aliases with Tink AES256-GCM when app encryption is enabled.
 */
class CommandAliasStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val cipher = AppCipher.getInstance(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    private val _customAliases = MutableStateFlow<List<CommandAlias>>(emptyList())
    val customAliases: StateFlow<List<CommandAlias>> = _customAliases.asStateFlow()

    @Volatile
    private var loaded = false

    @Volatile
    var encryptionEnabled: Boolean = true

    suspend fun initialize() {
        if (loaded) return
        val rawStored = try {
            appContext.aliasDataStore.data.first()[KEY_ALIASES_JSON]
        } catch (_: Throwable) {
            null
        }
        if (!rawStored.isNullOrBlank()) {
            val rawJson = if (rawStored.startsWith(ENC_PREFIX)) {
                cipher.decrypt(rawStored.removePrefix(ENC_PREFIX), ALIAS_AAD)
            } else {
                rawStored
            }
            if (!rawJson.isNullOrBlank()) {
                val decoded = try {
                    json.decodeFromString<List<CommandAlias>>(rawJson)
                } catch (_: Throwable) {
                    emptyList()
                }
                val clean = decoded.filter { it.phrase.isNotBlank() && it.targetCommand.isNotBlank() }
                _customAliases.value = clean
                // Silently migrate legacy plaintext aliases to encrypted ciphertext when encryption is ON.
                if (encryptionEnabled && !rawStored.startsWith(ENC_PREFIX) && clean.isNotEmpty()) {
                    persist(clean)
                }
            }
        }
        loaded = true
    }

    suspend fun reEncryptIfNeeded(enabled: Boolean) {
        encryptionEnabled = enabled
        if (!loaded) {
            initialize()
        } else {
            persist(_customAliases.value)
        }
    }

    fun resolve(normalizedPhrase: String): String? {
        val clean = normalize(normalizedPhrase)
        if (clean.isEmpty()) return null
        _customAliases.value.firstOrNull { normalize(it.phrase) == clean }?.let {
            return it.targetCommand
        }
        return null
    }

    suspend fun addAlias(phrase: String, targetCommand: String): Boolean {
        initialize()
        val cleanPhrase = normalize(phrase)
        val cleanTarget = targetCommand.trim()
        if (cleanPhrase.isEmpty() || cleanTarget.isEmpty()) return false
        if (cleanPhrase == normalize(cleanTarget)) return false

        val updated = _customAliases.value
            .filterNot { normalize(it.phrase) == cleanPhrase } +
            CommandAlias(phrase = cleanPhrase, targetCommand = cleanTarget, isBuiltIn = false)

        persist(updated.sortedBy { it.phrase })
        return true
    }

    suspend fun removeAlias(phrase: String): Boolean {
        initialize()
        val cleanPhrase = normalize(phrase)
        val existing = _customAliases.value
        val updated = existing.filterNot { normalize(it.phrase) == cleanPhrase }
        if (updated.size == existing.size) return false
        persist(updated)
        return true
    }

    fun addAliasAsync(phrase: String, targetCommand: String) {
        scope.launch { addAlias(phrase, targetCommand) }
    }

    fun removeAliasAsync(phrase: String) {
        scope.launch { removeAlias(phrase) }
    }

    private suspend fun persist(list: List<CommandAlias>) {
        _customAliases.value = list
        try {
            val encoded = json.encodeToString(list)
            val storedValue = if (encryptionEnabled) {
                val ciphertext = cipher.encrypt(encoded, ALIAS_AAD)
                if (ciphertext != null) "$ENC_PREFIX$ciphertext" else return
            } else {
                encoded
            }
            appContext.aliasDataStore.edit { prefs ->
                prefs[KEY_ALIASES_JSON] = storedValue
            }
        } catch (_: Throwable) {
            // Keep in-memory list active if DataStore write fails transiently.
        }
    }

    companion object {
        private const val ENC_PREFIX = "ENC:v1:"
        private val ALIAS_AAD = "com.jarvis.agent:command_aliases:v1".toByteArray(Charsets.UTF_8)
        private val KEY_ALIASES_JSON = stringPreferencesKey("custom_aliases_json")

        val BUILT_IN_ALIASES: List<CommandAlias> = listOf(
            CommandAlias("lockdown", "GLOBAL_ACTION_LOCK_SCREEN", isBuiltIn = true),
            CommandAlias("lock screen", "GLOBAL_ACTION_LOCK_SCREEN", isBuiltIn = true),
            CommandAlias("turn off screen", "GLOBAL_ACTION_LOCK_SCREEN", isBuiltIn = true),
            CommandAlias("screen band karo", "GLOBAL_ACTION_LOCK_SCREEN", isBuiltIn = true),
            CommandAlias("lock phone", "GLOBAL_ACTION_LOCK_SCREEN", isBuiltIn = true)
        )

        fun normalize(raw: String): String = raw
            .trim()
            .lowercase()
            .trimEnd('.', '!', ',', ';', '?', '।')
            .replace(Regex("\\s+"), " ")

        @Volatile
        private var instance: CommandAliasStore? = null

        fun getInstance(context: Context): CommandAliasStore {
            return instance ?: synchronized(this) {
                instance ?: CommandAliasStore(context.applicationContext).also { instance = it }
            }
        }
    }
}
