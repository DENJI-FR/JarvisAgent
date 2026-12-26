package com.jarvis.agent.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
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

enum class JarvisThemePreset(
    val id: String,
    val displayName: String,
    val shortName: String,
    val subtitle: String,
    val badge: String,
    val defaultOpacity: Float,
    val defaultCornerRadiusDp: Float,
    val defaultBlurDp: Float,
    val defaultGradientGlow: Boolean
) {
    STARK_HUD(
        id = "stark_hud",
        displayName = "Default Stark HUD",
        shortName = "Stark HUD",
        subtitle = "Obsidian grid · Cyan Arc Reactor core",
        badge = "HUD",
        defaultOpacity = 0.84f,
        defaultCornerRadiusDp = 16f,
        defaultBlurDp = 6f,
        defaultGradientGlow = false
    ),
    ONE_UI_VIBRANT(
        id = "one_ui_vibrant",
        displayName = "One UI 9 Vibrant",
        shortName = "One UI 9",
        subtitle = "Squircle depth · Vibrant gradients · One-hand",
        badge = "VIBRANT",
        defaultOpacity = 0.94f,
        defaultCornerRadiusDp = 26f,
        defaultBlurDp = 8f,
        defaultGradientGlow = true
    ),
    NOTHING_FROSTED_GLASS(
        id = "nothing_frosted",
        displayName = "Nothing OS 5.0 Glass",
        shortName = "Nothing 5.0",
        subtitle = "Frosted glass · 1dp hairline · Red dot-matrix",
        badge = "FROSTED",
        defaultOpacity = 0.44f,
        defaultCornerRadiusDp = 22f,
        defaultBlurDp = 18f,
        defaultGradientGlow = false
    );

    companion object {
        fun fromId(id: String?): JarvisThemePreset =
            entries.firstOrNull { it.id == id } ?: STARK_HUD
    }
}

enum class OneUiGradientPreset(
    val id: String,
    val label: String,
    val primaryArgb: Long,
    val secondaryArgb: Long
) {
    ELECTRIC_BLUE("electric_blue", "Electric Blue", 0xFF3B82F6L, 0xFF06B6D4L),
    CORAL_PULSE("coral_pulse", "Coral", 0xFFFF5E6CL, 0xFFFFB86CL),
    VIOLET_NOVA("violet_nova", "Violet", 0xFF8B5CF6L, 0xFFEC4899L),
    EMERALD_SPARK("emerald_spark", "Emerald", 0xFF10B981L, 0xFF22D3EEL);

    companion object {
        fun fromId(id: String?): OneUiGradientPreset =
            entries.firstOrNull { it.id == id } ?: ELECTRIC_BLUE
    }
}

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
    val themePreset: JarvisThemePreset = JarvisThemePreset.STARK_HUD,
    val gradientPreset: OneUiGradientPreset = OneUiGradientPreset.ELECTRIC_BLUE,
    val glassBlurIntensityDp: Float = 6f,
    val cardOpacity: Float = 0.84f,
    val cornerRadiusDp: Float = 16f,
    val vibrantGradientGlow: Boolean = false,
    val customAccentArgb: Long? = null,
    val useDynamicColor: Boolean = false,
    val fontFamily: AppFontFamily = AppFontFamily.MODERN_SANS,
    val micSensitivity: MicSensitivity = MicSensitivity.FAR_FIELD_TABLE,
    val pauseWakeOnLowBattery: Boolean = true,
    val reactiveGlyphEnabled: Boolean = true,
    val glyphVibe: GlyphVibe = GlyphVibe.ARC_RIPPLE
)

/**
 * Single DataStore-backed preferences manager for the v3.00 Multi-Theme Engine
 * (Stark HUD / One UI 9 Vibrant / Nothing OS 5.0 Frosted Glass), glass surface controls,
 * accent/font customization, far-field mic sensitivity, battery-safe wake word throttling,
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
            val preset = JarvisThemePreset.fromId(prefs[KEY_THEME_PRESET])
            _state.value = CustomizationState(
                themePreset = preset,
                gradientPreset = OneUiGradientPreset.fromId(prefs[KEY_GRADIENT_PRESET]),
                glassBlurIntensityDp = (prefs[KEY_GLASS_BLUR_DP] ?: preset.defaultBlurDp).coerceIn(0f, 28f),
                cardOpacity = (prefs[KEY_CARD_OPACITY] ?: preset.defaultOpacity).coerceIn(0.22f, 1.0f),
                cornerRadiusDp = (prefs[KEY_CORNER_RADIUS_DP] ?: preset.defaultCornerRadiusDp).coerceIn(4f, 36f),
                vibrantGradientGlow = prefs[KEY_GRADIENT_GLOW] ?: preset.defaultGradientGlow,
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

    fun selectThemePreset(preset: JarvisThemePreset) {
        _state.value = _state.value.copy(
            themePreset = preset,
            cardOpacity = preset.defaultOpacity,
            cornerRadiusDp = preset.defaultCornerRadiusDp,
            glassBlurIntensityDp = preset.defaultBlurDp,
            vibrantGradientGlow = preset.defaultGradientGlow,
            customAccentArgb = null,
            useDynamicColor = false
        )
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs[KEY_THEME_PRESET] = preset.id
                    prefs[KEY_CARD_OPACITY] = preset.defaultOpacity
                    prefs[KEY_CORNER_RADIUS_DP] = preset.defaultCornerRadiusDp
                    prefs[KEY_GLASS_BLUR_DP] = preset.defaultBlurDp
                    prefs[KEY_GRADIENT_GLOW] = preset.defaultGradientGlow
                    prefs.remove(KEY_CUSTOM_ACCENT_ARGB)
                    prefs[KEY_DYNAMIC_COLOR] = false
                }
            }
        }
    }

    fun setGradientPreset(gradient: OneUiGradientPreset) {
        _state.value = _state.value.copy(
            gradientPreset = gradient,
            customAccentArgb = null,
            useDynamicColor = false
        )
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs[KEY_GRADIENT_PRESET] = gradient.id
                    prefs.remove(KEY_CUSTOM_ACCENT_ARGB)
                    prefs[KEY_DYNAMIC_COLOR] = false
                }
            }
        }
    }

    fun setGlassBlurIntensity(blurDp: Float) {
        val clamped = blurDp.coerceIn(0f, 28f)
        _state.value = _state.value.copy(glassBlurIntensityDp = clamped)
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs[KEY_GLASS_BLUR_DP] = clamped
                }
            }
        }
    }

    fun setCardOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.22f, 1.0f)
        _state.value = _state.value.copy(cardOpacity = clamped)
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs[KEY_CARD_OPACITY] = clamped
                }
            }
        }
    }

    fun setCornerRadius(radiusDp: Float) {
        val clamped = radiusDp.coerceIn(4f, 36f)
        _state.value = _state.value.copy(cornerRadiusDp = clamped)
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs[KEY_CORNER_RADIUS_DP] = clamped
                }
            }
        }
    }

    fun setVibrantGradientGlow(enabled: Boolean) {
        _state.value = _state.value.copy(vibrantGradientGlow = enabled)
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs[KEY_GRADIENT_GLOW] = enabled
                }
            }
        }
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
        val preset = _state.value.themePreset
        _state.value = _state.value.copy(
            customAccentArgb = null,
            useDynamicColor = false,
            glassBlurIntensityDp = preset.defaultBlurDp,
            cardOpacity = preset.defaultOpacity,
            cornerRadiusDp = preset.defaultCornerRadiusDp,
            vibrantGradientGlow = preset.defaultGradientGlow
        )
        scope.launch {
            runCatching {
                context.themePrefsDataStore.edit { prefs ->
                    prefs.remove(KEY_CUSTOM_ACCENT_ARGB)
                    prefs[KEY_DYNAMIC_COLOR] = false
                    prefs[KEY_GLASS_BLUR_DP] = preset.defaultBlurDp
                    prefs[KEY_CARD_OPACITY] = preset.defaultOpacity
                    prefs[KEY_CORNER_RADIUS_DP] = preset.defaultCornerRadiusDp
                    prefs[KEY_GRADIENT_GLOW] = preset.defaultGradientGlow
                }
            }
        }
    }

    companion object {
        private val KEY_THEME_PRESET = stringPreferencesKey("theme_preset")
        private val KEY_GRADIENT_PRESET = stringPreferencesKey("one_ui_gradient_preset")
        private val KEY_GLASS_BLUR_DP = floatPreferencesKey("glass_blur_dp")
        private val KEY_CARD_OPACITY = floatPreferencesKey("card_opacity")
        private val KEY_CORNER_RADIUS_DP = floatPreferencesKey("corner_radius_dp")
        private val KEY_GRADIENT_GLOW = booleanPreferencesKey("vibrant_gradient_glow")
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
