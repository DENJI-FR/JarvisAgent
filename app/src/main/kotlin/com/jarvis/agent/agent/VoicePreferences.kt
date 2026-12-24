package com.jarvis.agent.agent

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class VoicePreset(
    val id: String,
    val label: String,
    val subtitle: String
) {
    BRITISH_BUTLER(
        id = "british_butler",
        label = "OG British Butler",
        subtitle = "Recommended · en-GB male voice"
    ),
    INDIAN_ENGLISH(
        id = "indian_english",
        label = "Indian English",
        subtitle = "en-IN voice"
    ),
    HINDI(
        id = "hindi",
        label = "Hindi",
        subtitle = "hi-IN Devanagari voice"
    ),
    CUSTOM(
        id = "custom",
        label = "Custom Picker",
        subtitle = "Browse all installed TTS voices"
    );

    companion object {
        fun fromId(id: String?): VoicePreset =
            entries.firstOrNull { it.id == id } ?: BRITISH_BUTLER
    }
}

data class VoiceOption(
    val name: String,
    val displayLabel: String,
    val localeTag: String,
    val isLocal: Boolean,
    val quality: Int
)

data class VoiceSettings(
    val preset: VoicePreset = VoicePreset.BRITISH_BUTLER,
    val customVoiceName: String? = null,
    val pitch: Float = VoiceSettingsStore.DEFAULT_PITCH,
    val speechRate: Float = VoiceSettingsStore.DEFAULT_SPEECH_RATE
)

/**
 * Persists selected TTS voice preset, custom voice ID, pitch, and speech rate,
 * and resolves the best matching on-device Voice for both MainActivity and WakeWordService.
 */
class VoiceSettingsStore private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<VoiceSettings> = _settings.asStateFlow()

    private fun loadSettings(): VoiceSettings = VoiceSettings(
        preset = VoicePreset.fromId(prefs.getString(KEY_PRESET, null)),
        customVoiceName = prefs.getString(KEY_CUSTOM_VOICE, null)?.takeIf { it.isNotBlank() },
        pitch = prefs.getFloat(KEY_PITCH, DEFAULT_PITCH).coerceIn(MIN_PITCH, MAX_PITCH),
        speechRate = prefs.getFloat(KEY_RATE, DEFAULT_SPEECH_RATE).coerceIn(MIN_RATE, MAX_RATE)
    )

    fun setPreset(preset: VoicePreset) {
        prefs.edit().putString(KEY_PRESET, preset.id).apply()
        _settings.value = _settings.value.copy(preset = preset)
    }

    fun setCustomVoice(voiceName: String) {
        prefs.edit()
            .putString(KEY_PRESET, VoicePreset.CUSTOM.id)
            .putString(KEY_CUSTOM_VOICE, voiceName)
            .apply()
        _settings.value = _settings.value.copy(
            preset = VoicePreset.CUSTOM,
            customVoiceName = voiceName
        )
    }

    fun setPitch(pitch: Float) {
        val clamped = pitch.coerceIn(MIN_PITCH, MAX_PITCH)
        prefs.edit().putFloat(KEY_PITCH, clamped).apply()
        _settings.value = _settings.value.copy(pitch = clamped)
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(MIN_RATE, MAX_RATE)
        prefs.edit().putFloat(KEY_RATE, clamped).apply()
        _settings.value = _settings.value.copy(speechRate = clamped)
    }

    fun resetDefaults() {
        prefs.edit()
            .putString(KEY_PRESET, VoicePreset.BRITISH_BUTLER.id)
            .putFloat(KEY_PITCH, DEFAULT_PITCH)
            .putFloat(KEY_RATE, DEFAULT_SPEECH_RATE)
            .apply()
        _settings.value = _settings.value.copy(
            preset = VoicePreset.BRITISH_BUTLER,
            pitch = DEFAULT_PITCH,
            speechRate = DEFAULT_SPEECH_RATE
        )
    }

    /**
     * Configures [tts] using the saved voice profile, pitch, and speech rate.
     * Devanagari replies automatically switch to a hi-IN voice so Hindi reads naturally.
     */
    fun applyToTts(
        tts: TextToSpeech,
        replyText: String,
        selectedLanguage: AppLanguage,
        forcePreset: VoicePreset? = null
    ) {
        val current = _settings.value
        val activePreset = forcePreset ?: current.preset
        val voices = safeVoices(tts)
        val isDevanagari = AppLanguage.containsDevanagari(replyText)

        val chosenVoice = when {
            isDevanagari -> bestVoiceForLocale(voices, language = "hi", country = "IN")
            activePreset == VoicePreset.HINDI -> bestVoiceForLocale(voices, language = "hi", country = "IN")
            activePreset == VoicePreset.INDIAN_ENGLISH -> bestVoiceForLocale(voices, language = "en", country = "IN")
            activePreset == VoicePreset.CUSTOM -> {
                val explicit = voices.firstOrNull { it.name == current.customVoiceName }
                explicit ?: when (selectedLanguage) {
                    AppLanguage.HINDI_IN -> bestVoiceForLocale(voices, language = "hi", country = "IN")
                    else -> pickBritishButlerVoice(voices)
                }
            }
            activePreset == VoicePreset.BRITISH_BUTLER -> {
                if (selectedLanguage == AppLanguage.HINDI_IN) {
                    bestVoiceForLocale(voices, language = "hi", country = "IN")
                } else {
                    pickBritishButlerVoice(voices)
                }
            }
            else -> null
        }

        if (chosenVoice != null) {
            try {
                tts.voice = chosenVoice
            } catch (_: Throwable) {
                applyFallbackLocale(tts, activePreset, isDevanagari, selectedLanguage)
            }
        } else {
            applyFallbackLocale(tts, activePreset, isDevanagari, selectedLanguage)
        }

        tts.setPitch(current.pitch.coerceIn(MIN_PITCH, MAX_PITCH))
        tts.setSpeechRate(current.speechRate.coerceIn(MIN_RATE, MAX_RATE))
    }

    /** Returns a friendly description of the currently resolved voice name for the UI. */
    fun resolveActiveLabel(tts: TextToSpeech?): String {
        val current = _settings.value
        val voices = tts?.let(::safeVoices).orEmpty()
        return when (current.preset) {
            VoicePreset.BRITISH_BUTLER -> {
                val v = pickBritishButlerVoice(voices)
                if (v != null) formatVoiceLabel(v) else "en-GB (system default)"
            }
            VoicePreset.INDIAN_ENGLISH -> {
                val v = bestVoiceForLocale(voices, "en", "IN")
                if (v != null) formatVoiceLabel(v) else "en-IN (system default)"
            }
            VoicePreset.HINDI -> {
                val v = bestVoiceForLocale(voices, "hi", "IN")
                if (v != null) formatVoiceLabel(v) else "hi-IN (system default)"
            }
            VoicePreset.CUSTOM -> {
                val v = voices.firstOrNull { it.name == current.customVoiceName }
                if (v != null) formatVoiceLabel(v) else "Select a voice below"
            }
        }
    }

    private fun applyFallbackLocale(
        tts: TextToSpeech,
        preset: VoicePreset,
        isDevanagari: Boolean,
        selectedLanguage: AppLanguage
    ) {
        val target = when {
            isDevanagari || preset == VoicePreset.HINDI || selectedLanguage == AppLanguage.HINDI_IN ->
                AppLanguage.LOCALE_HI_IN
            preset == VoicePreset.BRITISH_BUTLER -> Locale.UK
            else -> AppLanguage.LOCALE_EN_IN
        }
        val result = tts.setLanguage(target)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(AppLanguage.LOCALE_EN_IN)
        }
    }

    companion object {
        const val DEFAULT_PITCH = 0.90f
        const val DEFAULT_SPEECH_RATE = 1.05f
        const val MIN_PITCH = 0.60f
        const val MAX_PITCH = 1.40f
        const val MIN_RATE = 0.70f
        const val MAX_RATE = 1.60f
        const val PREVIEW_LINE = "All systems online, sir. Ready when you are."

        private const val PREFS_NAME = "jarvis_voice_prefs"
        private const val KEY_PRESET = "voice_preset"
        private const val KEY_CUSTOM_VOICE = "custom_voice_name"
        private const val KEY_PITCH = "voice_pitch"
        private const val KEY_RATE = "voice_rate"

        private val PREFERRED_UK_MALE_EXACT = listOf(
            "en-gb-x-gbd-local",
            "en-gb-x-rjs-local",
            "en-gb-x-gbd-network",
            "en-gb-x-rjs-network"
        )
        private val UK_MALE_HINTS = listOf("gbd", "rjs", "gbb", "male", "daniel", "george", "arthur", "oliver", "brian")

        @Volatile
        private var instance: VoiceSettingsStore? = null

        fun getInstance(context: Context): VoiceSettingsStore {
            return instance ?: synchronized(this) {
                instance ?: VoiceSettingsStore(context.applicationContext).also { instance = it }
            }
        }

        fun enumerateVoiceOptions(tts: TextToSpeech?): List<VoiceOption> {
            if (tts == null) return emptyList()
            return safeVoices(tts)
                .filter { v ->
                    val lang = v.locale?.language?.lowercase().orEmpty()
                    lang == "en" || lang == "hi"
                }
                .sortedWith(
                    compareByDescending<Voice> { it.locale?.toLanguageTag().equals("en-GB", ignoreCase = true) }
                        .thenByDescending { it.locale?.toLanguageTag().equals("en-IN", ignoreCase = true) }
                        .thenByDescending { it.locale?.toLanguageTag().equals("hi-IN", ignoreCase = true) }
                        .thenByDescending { !it.isNetworkConnectionRequired }
                        .thenByDescending { it.quality }
                        .thenBy { it.name }
                )
                .map { voice ->
                    VoiceOption(
                        name = voice.name,
                        displayLabel = formatVoiceLabel(voice),
                        localeTag = voice.locale?.toLanguageTag().orEmpty(),
                        isLocal = !voice.isNetworkConnectionRequired,
                        quality = voice.quality
                    )
                }
        }

        private fun safeVoices(tts: TextToSpeech): List<Voice> = try {
            tts.voices?.toList().orEmpty()
        } catch (_: Throwable) {
            emptyList()
        }

        private fun pickBritishButlerVoice(voices: List<Voice>): Voice? {
            if (voices.isEmpty()) return null
            for (preferred in PREFERRED_UK_MALE_EXACT) {
                voices.firstOrNull { it.name.equals(preferred, ignoreCase = true) }?.let { return it }
            }
            val ukVoices = voices.filter { v ->
                v.locale?.language.equals("en", ignoreCase = true) &&
                    v.locale?.country.equals("GB", ignoreCase = true)
            }
            if (ukVoices.isEmpty()) return null

            val maleUk = ukVoices.filter { v ->
                val lower = v.name.lowercase()
                UK_MALE_HINTS.any { hint -> lower.contains(hint) }
            }
            val pool = maleUk.ifEmpty { ukVoices }
            return pool.sortedWith(
                compareByDescending<Voice> { !it.isNetworkConnectionRequired }
                    .thenByDescending { it.quality }
            ).firstOrNull()
        }

        private fun bestVoiceForLocale(voices: List<Voice>, language: String, country: String): Voice? {
            val exact = voices.filter { v ->
                v.locale?.language.equals(language, ignoreCase = true) &&
                    v.locale?.country.equals(country, ignoreCase = true)
            }
            val pool = exact.ifEmpty {
                voices.filter { v -> v.locale?.language.equals(language, ignoreCase = true) }
            }
            return pool.sortedWith(
                compareByDescending<Voice> { !it.isNetworkConnectionRequired }
                    .thenByDescending { it.quality }
            ).firstOrNull()
        }

        private fun formatVoiceLabel(voice: Voice): String {
            val tag = voice.locale?.toLanguageTag().orEmpty()
            val mode = if (voice.isNetworkConnectionRequired) "Net" else "Local"
            val shortName = voice.name
                .replace("-language", "")
                .replace("en-gb-x-gbd", "UK Male (GBD)")
                .replace("en-gb-x-rjs", "UK Male (RJS)")
                .replace("en-in-x-", "IN ")
                .replace("hi-in-x-", "HI ")
            return "$shortName · $tag · $mode"
        }
    }
}
