package com.jarvis.agent.agent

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
 */
class CommandAliasStore private constructor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    private val _customAliases = MutableStateFlow<List<CommandAlias>>(emptyList())
    val customAliases: StateFlow<List<CommandAlias>> = _customAliases.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun initialize() {
        if (loaded) return
        val raw = try {
            context.aliasDataStore.data.first()[KEY_ALIASES_JSON]
        } catch (_: Exception) {
            null
        }
        if (!raw.isNullOrBlank()) {
            val decoded = try {
                json.decodeFromString<List<CommandAlias>>(raw)
            } catch (_: Exception) {
                emptyList()
            }
            _customAliases.value = decoded.filter { it.phrase.isNotBlank() && it.targetCommand.isNotBlank() }
        }
        loaded = true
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
            context.aliasDataStore.edit { prefs ->
                prefs[KEY_ALIASES_JSON] = encoded
            }
        } catch (_: Exception) {
            // Keep in-memory list active if DataStore write fails transiently.
        }
    }

    companion object {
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
