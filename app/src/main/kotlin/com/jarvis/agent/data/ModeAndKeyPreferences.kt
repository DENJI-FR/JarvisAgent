package com.jarvis.agent.data

import android.content.Context
import android.view.KeyEvent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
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

private val Context.modesAndKeyDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_modes_and_essential_key"
)

enum class EssentialKeyTriggerMode(val id: String, val label: String) {
    SINGLE_PRESS("single", "Single Press"),
    LONG_PRESS("long", "Long Press"),
    DOUBLE_PRESS("double", "Double Press");

    companion object {
        fun fromId(id: String?): EssentialKeyTriggerMode =
            entries.firstOrNull { it.id == id } ?: SINGLE_PRESS
    }
}

data class AudioSnapshot(
    val interruptionFilter: Int? = null,
    val ringVolume: Int? = null,
    val notificationVolume: Int? = null,
    val musicVolume: Int? = null
)

data class ModesAndKeyState(
    val loaded: Boolean = false,
    val gamingModeActive: Boolean = false,
    val studyModeActive: Boolean = false,
    val studyBlockedPackages: List<String> = ModeAndKeyPreferences.DEFAULT_STUDY_BLOCKED_PACKAGES,
    val audioSnapshot: AudioSnapshot = AudioSnapshot(),
    val essentialKeyEnabled: Boolean = false,
    val essentialKeyOnlyMode: Boolean = false,
    val essentialKeyCode: Int = KeyEvent.KEYCODE_UNKNOWN,
    val essentialKeyScanCode: Int = 0,
    val essentialKeyTriggerMode: EssentialKeyTriggerMode = EssentialKeyTriggerMode.SINGLE_PRESS,
    val detectingEssentialKey: Boolean = false,
    val essentialKeyNote: String = "",
    val lastKeyEventDebug: String = "",
    val voiceBargeInEnabled: Boolean = true
) {
    val hasDetectedKey: Boolean
        get() = essentialKeyScanCode > 0 ||
            (essentialKeyCode != KeyEvent.KEYCODE_UNKNOWN && essentialKeyCode > 0)
}

/**
 * DataStore-backed preferences for Gaming Mode, Study Mode (Focus Lock) + blocked app list,
 * saved DND/audio restore snapshot, and Nothing Phone (3a) Essential Key hardware trigger settings.
 */
class ModeAndKeyPreferences private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow(ModesAndKeyState())
    val state: StateFlow<ModesAndKeyState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun initialize() {
        if (loaded) return
        try {
            val prefs = appContext.modesAndKeyDataStore.data.first()
            val rawBlocked = prefs[KEY_STUDY_BLOCKED_JSON]
            val blockedList = if (!rawBlocked.isNullOrBlank()) {
                runCatching { json.decodeFromString<List<String>>(rawBlocked) }
                    .getOrNull()
                    ?.map { it.trim().lowercase() }
                    ?.filter { it.isNotEmpty() }
                    ?.distinct()
                    ?.takeIf { it.isNotEmpty() }
                    ?: DEFAULT_STUDY_BLOCKED_PACKAGES
            } else {
                DEFAULT_STUDY_BLOCKED_PACKAGES
            }

            _state.value = ModesAndKeyState(
                loaded = true,
                gamingModeActive = prefs[KEY_GAMING_ACTIVE] ?: false,
                studyModeActive = prefs[KEY_STUDY_ACTIVE] ?: false,
                studyBlockedPackages = blockedList,
                audioSnapshot = AudioSnapshot(
                    interruptionFilter = prefs[KEY_SAVED_DND_FILTER],
                    ringVolume = prefs[KEY_SAVED_RING_VOL],
                    notificationVolume = prefs[KEY_SAVED_NOTIF_VOL],
                    musicVolume = prefs[KEY_SAVED_MUSIC_VOL]
                ),
                essentialKeyEnabled = prefs[KEY_ESSENTIAL_ENABLED] ?: false,
                essentialKeyOnlyMode = prefs[KEY_ESSENTIAL_ONLY] ?: false,
                essentialKeyCode = prefs[KEY_ESSENTIAL_KEY_CODE] ?: KeyEvent.KEYCODE_UNKNOWN,
                essentialKeyScanCode = prefs[KEY_ESSENTIAL_SCAN_CODE] ?: 0,
                essentialKeyTriggerMode = EssentialKeyTriggerMode.fromId(prefs[KEY_ESSENTIAL_TRIGGER_MODE]),
                voiceBargeInEnabled = prefs[KEY_VOICE_BARGE_IN] ?: true
            )
        } catch (_: Throwable) {
            _state.value = _state.value.copy(loaded = true)
        }
        loaded = true
    }

    fun setGamingModeActive(active: Boolean) {
        _state.value = _state.value.copy(gamingModeActive = active)
        scope.launch {
            runCatching {
                appContext.modesAndKeyDataStore.edit { it[KEY_GAMING_ACTIVE] = active }
            }
        }
    }

    fun setStudyModeActive(active: Boolean) {
        _state.value = _state.value.copy(studyModeActive = active)
        scope.launch {
            runCatching {
                appContext.modesAndKeyDataStore.edit { it[KEY_STUDY_ACTIVE] = active }
            }
        }
    }

    fun saveAudioSnapshot(snapshot: AudioSnapshot) {
        _state.value = _state.value.copy(audioSnapshot = snapshot)
        scope.launch {
            runCatching {
                appContext.modesAndKeyDataStore.edit { prefs ->
                    snapshot.interruptionFilter?.let { prefs[KEY_SAVED_DND_FILTER] = it }
                    snapshot.ringVolume?.let { prefs[KEY_SAVED_RING_VOL] = it }
                    snapshot.notificationVolume?.let { prefs[KEY_SAVED_NOTIF_VOL] = it }
                    snapshot.musicVolume?.let { prefs[KEY_SAVED_MUSIC_VOL] = it }
                }
            }
        }
    }

    fun clearAudioSnapshot() {
        _state.value = _state.value.copy(audioSnapshot = AudioSnapshot())
        scope.launch {
            runCatching {
                appContext.modesAndKeyDataStore.edit { prefs ->
                    prefs.remove(KEY_SAVED_DND_FILTER)
                    prefs.remove(KEY_SAVED_RING_VOL)
                    prefs.remove(KEY_SAVED_NOTIF_VOL)
                    prefs.remove(KEY_SAVED_MUSIC_VOL)
                }
            }
        }
    }

    fun addBlockedPackage(pkg: String) {
        val clean = pkg.trim().lowercase()
        if (clean.isEmpty() || !clean.contains('.')) return
        val current = _state.value.studyBlockedPackages
        if (current.contains(clean)) return
        persistBlockedPackages(current + clean)
    }

    fun removeBlockedPackage(pkg: String) {
        val clean = pkg.trim().lowercase()
        val updated = _state.value.studyBlockedPackages.filterNot { it == clean }
        persistBlockedPackages(updated)
    }

    fun resetBlockedPackages() {
        persistBlockedPackages(DEFAULT_STUDY_BLOCKED_PACKAGES)
    }

    private fun persistBlockedPackages(list: List<String>) {
        _state.value = _state.value.copy(studyBlockedPackages = list)
        scope.launch {
            runCatching {
                val encoded = json.encodeToString(list)
                appContext.modesAndKeyDataStore.edit { prefs ->
                    prefs[KEY_STUDY_BLOCKED_JSON] = encoded
                }
            }
        }
    }

    fun setEssentialKeyEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(
            essentialKeyEnabled = enabled,
            essentialKeyNote = if (enabled && !_state.value.hasDetectedKey) {
                "Tap 'Detect Essential Key' and press the physical button once."
            } else {
                ""
            }
        )
        scope.launch {
            runCatching {
                appContext.modesAndKeyDataStore.edit { it[KEY_ESSENTIAL_ENABLED] = enabled }
            }
        }
    }

    fun setEssentialKeyOnlyMode(onlyMode: Boolean) {
        _state.value = _state.value.copy(
            essentialKeyOnlyMode = onlyMode,
            essentialKeyEnabled = if (onlyMode) true else _state.value.essentialKeyEnabled
        )
        scope.launch {
            runCatching {
                appContext.modesAndKeyDataStore.edit { prefs ->
                    prefs[KEY_ESSENTIAL_ONLY] = onlyMode
                    if (onlyMode) prefs[KEY_ESSENTIAL_ENABLED] = true
                }
            }
        }
    }

    fun setEssentialKeyTriggerMode(mode: EssentialKeyTriggerMode) {
        _state.value = _state.value.copy(essentialKeyTriggerMode = mode)
        scope.launch {
            runCatching {
                appContext.modesAndKeyDataStore.edit { it[KEY_ESSENTIAL_TRIGGER_MODE] = mode.id }
            }
        }
    }

    fun startDetectingEssentialKey() {
        _state.value = _state.value.copy(
            detectingEssentialKey = true,
            essentialKeyNote = "Press your physical Essential Key once now…"
        )
    }

    fun cancelDetectingEssentialKey() {
        _state.value = _state.value.copy(
            detectingEssentialKey = false,
            essentialKeyNote = ""
        )
    }

    fun recordLastKeyEvent(source: String, keyCode: Int, scanCode: Int, action: Int) {
        val actionLabel = when (action) {
            KeyEvent.ACTION_DOWN -> "DOWN"
            KeyEvent.ACTION_UP -> "UP"
            else -> action.toString()
        }
        _state.value = _state.value.copy(
            lastKeyEventDebug = "Last key ($source): keyCode=$keyCode, scanCode=$scanCode, action=$actionLabel"
        )
    }

    fun saveDetectedEssentialKey(keyCode: Int, scanCode: Int) {
        _state.value = _state.value.copy(
            essentialKeyEnabled = true,
            essentialKeyCode = keyCode,
            essentialKeyScanCode = scanCode,
            detectingEssentialKey = false,
            essentialKeyNote = "Detected: keyCode=$keyCode, scanCode=$scanCode"
        )
        scope.launch {
            runCatching {
                appContext.modesAndKeyDataStore.edit { prefs ->
                    prefs[KEY_ESSENTIAL_ENABLED] = true
                    prefs[KEY_ESSENTIAL_KEY_CODE] = keyCode
                    prefs[KEY_ESSENTIAL_SCAN_CODE] = scanCode
                }
            }
        }
    }

    fun clearDetectedEssentialKey() {
        _state.value = _state.value.copy(
            essentialKeyCode = KeyEvent.KEYCODE_UNKNOWN,
            essentialKeyScanCode = 0,
            essentialKeyEnabled = false,
            detectingEssentialKey = false,
            essentialKeyNote = "Saved Essential Key cleared."
        )
        scope.launch {
            runCatching {
                appContext.modesAndKeyDataStore.edit { prefs ->
                    prefs.remove(KEY_ESSENTIAL_KEY_CODE)
                    prefs.remove(KEY_ESSENTIAL_SCAN_CODE)
                    prefs[KEY_ESSENTIAL_ENABLED] = false
                }
            }
        }
    }

    fun setVoiceBargeInEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(voiceBargeInEnabled = enabled)
        scope.launch {
            runCatching {
                appContext.modesAndKeyDataStore.edit { prefs ->
                    prefs[KEY_VOICE_BARGE_IN] = enabled
                }
            }
        }
    }

    companion object {
        val DEFAULT_STUDY_BLOCKED_PACKAGES: List<String> = listOf(
            "com.google.android.youtube",
            "com.instagram.android",
            "com.pubg.imobile",
            "com.tencent.ig",
            "com.dts.freefireth",
            "com.dts.freefiremax",
            "com.activision.callofduty.shooter",
            "com.supercell.clashofclans",
            "com.supercell.clashroyale",
            "com.supercell.brawlstars",
            "com.roblox.client",
            "com.innersloth.spacemafia",
            "com.kiloo.subwaysurf",
            "com.king.candycrushsaga",
            "com.mojang.minecraftpe",
            "com.kurogame.wutheringwaves.global",
            "com.miHoYo.GenshinImpact".lowercase()
        )

        val COMMON_DISTRACTION_PRESETS: List<Pair<String, String>> = listOf(
            "YouTube" to "com.google.android.youtube",
            "Instagram" to "com.instagram.android",
            "BGMI" to "com.pubg.imobile",
            "Free Fire" to "com.dts.freefireth",
            "COD Mobile" to "com.activision.callofduty.shooter",
            "Clash of Clans" to "com.supercell.clashofclans",
            "Wuthering Waves" to "com.kurogame.wutheringwaves.global",
            "Snapchat" to "com.snapchat.android",
            "Reddit" to "com.reddit.frontpage",
            "X / Twitter" to "com.twitter.android"
        )

        private val KEY_GAMING_ACTIVE = booleanPreferencesKey("gaming_mode_active")
        private val KEY_STUDY_ACTIVE = booleanPreferencesKey("study_mode_active")
        private val KEY_STUDY_BLOCKED_JSON = stringPreferencesKey("study_blocked_packages_json")
        private val KEY_SAVED_DND_FILTER = intPreferencesKey("saved_dnd_filter")
        private val KEY_SAVED_RING_VOL = intPreferencesKey("saved_ring_vol")
        private val KEY_SAVED_NOTIF_VOL = intPreferencesKey("saved_notif_vol")
        private val KEY_SAVED_MUSIC_VOL = intPreferencesKey("saved_music_vol")
        private val KEY_ESSENTIAL_ENABLED = booleanPreferencesKey("essential_key_enabled")
        private val KEY_ESSENTIAL_ONLY = booleanPreferencesKey("essential_key_only_mode")
        private val KEY_ESSENTIAL_KEY_CODE = intPreferencesKey("essential_key_code")
        private val KEY_ESSENTIAL_SCAN_CODE = intPreferencesKey("essential_key_scan_code")
        private val KEY_ESSENTIAL_TRIGGER_MODE = stringPreferencesKey("essential_key_trigger_mode")
        private val KEY_VOICE_BARGE_IN = booleanPreferencesKey("voice_barge_in_enabled")

        @Volatile
        private var instance: ModeAndKeyPreferences? = null

        fun getInstance(context: Context): ModeAndKeyPreferences {
            return instance ?: synchronized(this) {
                instance ?: ModeAndKeyPreferences(context.applicationContext).also { instance = it }
            }
        }
    }
}
