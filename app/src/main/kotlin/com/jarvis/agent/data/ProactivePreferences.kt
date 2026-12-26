package com.jarvis.agent.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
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

private val Context.proactiveDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_proactive_prefs"
)

data class ProactiveState(
    val loaded: Boolean = false,
    // Feature 1: Morning Briefing
    val morningBriefingEnabled: Boolean = true,
    val morningStartHour: Int = ProactivePreferences.DEFAULT_MORNING_START_HOUR,
    val morningEndHour: Int = ProactivePreferences.DEFAULT_MORNING_END_HOUR,
    val lastBriefingDate: String = "",
    // Feature 2: Thermal / Diagnostics Watchdog
    val watchdogEnabled: Boolean = true,
    val tempThresholdCelsius: Float = ProactivePreferences.DEFAULT_TEMP_THRESHOLD_C,
    val lastThermalAlertMs: Long = 0L,
    // Feature 3: VIP DND Gatekeeper (empty by default for public builds)
    val vipContacts: List<String> = emptyList(),
    val repeatCallerBreakthrough: Boolean = true
)

/**
 * DataStore-backed configuration for proactive Morning Briefing, Thermal Diagnostics Watchdog,
 * and VIP DND Gatekeeper. Ships completely empty of personal data so public builds stay clean.
 */
class ProactivePreferences private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(ProactiveState())
    val state: StateFlow<ProactiveState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun initialize() {
        if (loaded) return
        try {
            val prefs = appContext.proactiveDataStore.data.first()
            val rawVips = prefs[KEY_VIP_CONTACTS_JSON]
            val vipList = if (!rawVips.isNullOrBlank()) {
                runCatching { json.decodeFromString<List<String>>(rawVips) }
                    .getOrNull()
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.distinctBy { it.lowercase() }
                    .orEmpty()
            } else {
                emptyList()
            }

            _state.value = ProactiveState(
                loaded = true,
                morningBriefingEnabled = prefs[KEY_BRIEFING_ENABLED] ?: true,
                morningStartHour = (prefs[KEY_MORNING_START_HOUR] ?: DEFAULT_MORNING_START_HOUR).coerceIn(0, 23),
                morningEndHour = (prefs[KEY_MORNING_END_HOUR] ?: DEFAULT_MORNING_END_HOUR).coerceIn(0, 23),
                lastBriefingDate = prefs[KEY_LAST_BRIEFING_DATE].orEmpty(),
                watchdogEnabled = prefs[KEY_WATCHDOG_ENABLED] ?: true,
                tempThresholdCelsius = (prefs[KEY_TEMP_THRESHOLD_C] ?: DEFAULT_TEMP_THRESHOLD_C)
                    .coerceIn(MIN_TEMP_THRESHOLD_C, MAX_TEMP_THRESHOLD_C),
                lastThermalAlertMs = prefs[KEY_LAST_THERMAL_ALERT_MS] ?: 0L,
                vipContacts = vipList,
                repeatCallerBreakthrough = prefs[KEY_REPEAT_CALLER_BREAKTHROUGH] ?: true
            )
        } catch (_: Throwable) {
            _state.value = _state.value.copy(loaded = true)
        }
        loaded = true
    }

    fun setMorningBriefingEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(morningBriefingEnabled = enabled)
        scope.launch {
            runCatching {
                appContext.proactiveDataStore.edit { it[KEY_BRIEFING_ENABLED] = enabled }
            }
        }
    }

    fun setMorningWindow(startHour: Int, endHour: Int) {
        val safeStart = startHour.coerceIn(0, 23)
        val safeEnd = endHour.coerceIn(0, 23)
        _state.value = _state.value.copy(
            morningStartHour = safeStart,
            morningEndHour = safeEnd
        )
        scope.launch {
            runCatching {
                appContext.proactiveDataStore.edit {
                    it[KEY_MORNING_START_HOUR] = safeStart
                    it[KEY_MORNING_END_HOUR] = safeEnd
                }
            }
        }
    }

    suspend fun markBriefingDelivered(dateIso: String) {
        _state.value = _state.value.copy(lastBriefingDate = dateIso)
        runCatching {
            appContext.proactiveDataStore.edit { it[KEY_LAST_BRIEFING_DATE] = dateIso }
        }
    }

    fun setWatchdogEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(watchdogEnabled = enabled)
        scope.launch {
            runCatching {
                appContext.proactiveDataStore.edit { it[KEY_WATCHDOG_ENABLED] = enabled }
            }
        }
    }

    fun setTempThresholdCelsius(threshold: Float) {
        val clamped = threshold.coerceIn(MIN_TEMP_THRESHOLD_C, MAX_TEMP_THRESHOLD_C)
        _state.value = _state.value.copy(tempThresholdCelsius = clamped)
        scope.launch {
            runCatching {
                appContext.proactiveDataStore.edit { it[KEY_TEMP_THRESHOLD_C] = clamped }
            }
        }
    }

    suspend fun markThermalAlertSent(timestampMs: Long) {
        _state.value = _state.value.copy(lastThermalAlertMs = timestampMs)
        runCatching {
            appContext.proactiveDataStore.edit { it[KEY_LAST_THERMAL_ALERT_MS] = timestampMs }
        }
    }

    fun setRepeatCallerBreakthrough(enabled: Boolean) {
        _state.value = _state.value.copy(repeatCallerBreakthrough = enabled)
        scope.launch {
            runCatching {
                appContext.proactiveDataStore.edit { it[KEY_REPEAT_CALLER_BREAKTHROUGH] = enabled }
            }
        }
    }

    fun addVipContact(raw: String) {
        val cleaned = raw.trim().take(MAX_VIP_LENGTH)
        if (cleaned.isEmpty()) return
        val current = _state.value.vipContacts
        if (current.any { it.equals(cleaned, ignoreCase = true) }) return
        val updated = (current + cleaned).take(MAX_VIP_COUNT)
        _state.value = _state.value.copy(vipContacts = updated)
        persistVips(updated)
    }

    fun removeVipContact(entry: String) {
        val updated = _state.value.vipContacts.filterNot { it.equals(entry, ignoreCase = true) }
        _state.value = _state.value.copy(vipContacts = updated)
        persistVips(updated)
    }

    fun clearVipContacts() {
        _state.value = _state.value.copy(vipContacts = emptyList())
        persistVips(emptyList())
    }

    private fun persistVips(list: List<String>) {
        scope.launch {
            runCatching {
                val encoded = json.encodeToString(list)
                appContext.proactiveDataStore.edit { prefs ->
                    if (list.isEmpty()) prefs.remove(KEY_VIP_CONTACTS_JSON)
                    else prefs[KEY_VIP_CONTACTS_JSON] = encoded
                }
            }
        }
    }

    companion object {
        const val DEFAULT_MORNING_START_HOUR = 6
        const val DEFAULT_MORNING_END_HOUR = 11
        const val DEFAULT_TEMP_THRESHOLD_C = 41.0f
        const val MIN_TEMP_THRESHOLD_C = 36.0f
        const val MAX_TEMP_THRESHOLD_C = 48.0f
        const val THERMAL_COOLDOWN_MS = 30L * 60L * 1000L

        private const val MAX_VIP_LENGTH = 60
        private const val MAX_VIP_COUNT = 50

        private val KEY_BRIEFING_ENABLED = booleanPreferencesKey("morning_briefing_enabled")
        private val KEY_MORNING_START_HOUR = intPreferencesKey("morning_start_hour")
        private val KEY_MORNING_END_HOUR = intPreferencesKey("morning_end_hour")
        private val KEY_LAST_BRIEFING_DATE = stringPreferencesKey("last_briefing_date")
        private val KEY_WATCHDOG_ENABLED = booleanPreferencesKey("watchdog_enabled")
        private val KEY_TEMP_THRESHOLD_C = floatPreferencesKey("temp_threshold_celsius")
        private val KEY_LAST_THERMAL_ALERT_MS = longPreferencesKey("last_thermal_alert_ms")
        private val KEY_VIP_CONTACTS_JSON = stringPreferencesKey("vip_contacts_json")
        private val KEY_REPEAT_CALLER_BREAKTHROUGH = booleanPreferencesKey("repeat_caller_breakthrough")

        @Volatile
        private var instance: ProactivePreferences? = null

        fun getInstance(context: Context): ProactivePreferences {
            return instance ?: synchronized(this) {
                instance ?: ProactivePreferences(context.applicationContext).also { instance = it }
            }
        }
    }
}
