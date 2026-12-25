package com.jarvis.agent.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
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

private val Context.themePrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_theme_and_hardware_prefs"
)

enum class AppFontFamily(val id: String, val label: String, val sample: String) {
    DOT_MATRIX("dot_matrix", "Dot-Matrix / Space Tech", "SYS // READY"),
    MODERN_SANS("modern_sans", "Modern Sans", "Clean & Crisp"),
    SHARP_CONDENSED("sharp_condensed", "Sharp Condensed", "STARK HUD"),
    CLASSIC_MONO("classic_mono", "Classic Mono", "> run_protocol()"),
    ROUNDED_FRIENDLY("rounded_friendly", "Rounded Friendly", "Smooth Modern");

    companion object {
        fun fromId(id: String?): AppFontFamily =
            entries.firstOrNull { it.id == id } ?: MODERN_SANS
    }
}

enum class MicSensitivity(
    val id: String,
    val label: String,
    val rmsMultiplier: Double,
    val minRmsFloor: Double,
    val softwareGain: Float,
    val porcupineSensitivity: Float
) {
    CLOSE(
        id = "close",
        label = "Close",
        rmsMultiplier = 4.2,
        minRmsFloor = 820.0,
        softwareGain = 1.0f,
        porcupineSensitivity = 0.55f
    ),
    BALANCED(
        id = "balanced",
        label = "Balanced",
        rmsMultiplier = 3.2,
        minRmsFloor = 460.0,
        softwareGain = 1.45f,
        porcupineSensitivity = 0.68f
    ),
    FAR_FIELD_TABLE(
        id = "far_field",
        label = "Far-Field / Table",
        rmsMultiplier = 2.2,
        minRmsFloor = 210.0,
        softwareGain = 2.25f,
        porcupineSensitivity = 0.80f
    );

    companion object {
        fun fromId(id: String?): MicSensitivity =
            entries.firstOrNull { it.id == id } ?: FAR_FIELD_TABLE
    }
}

enum class GlyphVibe(val id: String, val label: String) {
    ARC_RIPPLE("arc_ripple", "Arc Ripple"),
    EQUALIZER_BOUNCE("equalizer_bounce", "Equalizer Bounce"),
    COMET_SWEEP("comet_sweep", "Comet Sweep"),
    CLASSIC_PULSE("classic_pulse", "Classic Pulse");

    companion object {
        fun fromId(id: String?): GlyphVibe =
            entries.firstOrNull { it.id == id } ?: ARC_RIPPLE
    }
}

data class CustomizationState(
    val customAccentArgb: Long? = null,
    val useDynamicColor: Boolean = false,
    val fontFamily: AppFontFamily = AppFontFamily.MODERN_SANS,
    val micSensitivity: MicSensitivity = MicSensitivity.FAR_FIELD_TABLE,
    val pauseWakeOnLowBattery: Boolean = true,
    val reactiveGlyphEnabled: Boolean = true,
    val glyphVibe: GlyphVibe = GlyphVibe.ARC_RIPPLE
)

/**
 * Single DataStore-backed preferences manager for v2.45 customization,
 * far-field microphone sensitivity, battery-safe wake word throttling,
 * and toggleable reactive Glyph animations.
 */
class ThemePreferences private constructor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(CustomizationState())
    val state: StateFlow<CustomizationState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun initialize() {
        if (loaded) return
        try {
            val prefs = context.themePrefsDataStore.data.first()
            _state.value = CustomizationState(
                customAccentArgb = prefs[KEY_CUSTOM_ACCENT_ARGB],
                useDynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: false,
                fontFamily = AppFontFamily.fromId(prefs[KEY_FONT_FAMILY]),
                micSensitivity = MicSensitivity.fromId(prefs[KEY_MIC_SENSITIVITY]),
                pauseWakeOnLowBattery = prefs[KEY_PAUSE_LOW_BATTERY] ?: true,
                reactiveGlyphEnabled = prefs[KEY_REACTIVE_GLYPH] ?: true,
                glyphVibe = GlyphVibe.fromId(prefs[KEY_GLYPH_VIBE])
            )
        } catch (_: Exception) {
            // Keep clean defaults if DataStore fails transiently.
        }
        loaded = true
    }

    fun setCustomAccent(argb: Long?) {
        _state.value = _state.value.copy(
            customAccentArgb = argb,
            useDynamicColor = if (argb != null) false else _state.value.useDynamicColor
        )
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    if (argb == null) {
                        prefs.remove(KEY_CUSTOM_ACCENT_ARGB)
                    } else {
                        prefs[KEY_CUSTOM_ACCENT_ARGB] = argb
                        prefs[KEY_DYNAMIC_COLOR] = false
                    }
                }
            }
        }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        _state.value = _state.value.copy(useDynamicColor = enabled)
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs[KEY_DYNAMIC_COLOR] = enabled
                }
            }
        }
    }

    fun setFontFamily(font: AppFontFamily) {
        _state.value = _state.value.copy(fontFamily = font)
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs[KEY_FONT_FAMILY] = font.id
                }
            }
        }
    }

    fun setMicSensitivity(sensitivity: MicSensitivity) {
        _state.value = _state.value.copy(micSensitivity = sensitivity)
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs[KEY_MIC_SENSITIVITY] = sensitivity.id
                }
            }
        }
    }

    fun setPauseWakeOnLowBattery(enabled: Boolean) {
        _state.value = _state.value.copy(pauseWakeOnLowBattery = enabled)
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs[KEY_PAUSE_LOW_BATTERY] = enabled
                }
            }
        }
    }

    fun setReactiveGlyphEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(reactiveGlyphEnabled = enabled)
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs[KEY_REACTIVE_GLYPH] = enabled
                }
            }
        }
    }

    fun setGlyphVibe(vibe: GlyphVibe) {
        _state.value = _state.value.copy(glyphVibe = vibe)
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs[KEY_GLYPH_VIBE] = vibe.id
                }
            }
        }
    }

    fun resetToMatrixDefault() {
        _state.value = _state.value.copy(
            customAccentArgb = null,
            useDynamicColor = false
        )
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs.remove(KEY_CUSTOM_ACCENT_ARGB)
                    prefs[KEY_DYNAMIC_COLOR] = false
                }
            }
        }
    }

    companion object {
        private val KEY_CUSTOM_ACCENT_ARGB = longPreferencesKey("custom_accent_argb")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        private val KEY_FONT_FAMILY = stringPreferencesKey("app_font_family")
        private val KEY_MIC_SENSITIVITY = stringPreferencesKey("mic_sensitivity")
        private val KEY_PAUSE_LOW_BATTERY = booleanPreferencesKey("pause_wake_low_battery")
        private val KEY_REACTIVE_GLYPH = booleanPreferencesKey("reactive_glyph_enabled")
        private val KEY_GLYPH_VIBE = stringPreferencesKey("glyph_vibe")

        @Volatile
        private var instance: ThemePreferences? = null

        fun getInstance(context: Context): ThemePreferences {
            return instance ?: synchronized(this) {
                instance ?: ThemePreferences(context.applicationContext).also { instance = it }
            }
        }
    }
}
