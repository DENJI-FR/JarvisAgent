package com.jarvis.agent.service

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ReactorMode(val label: String) {
    IDLE("STANDBY"),
    LISTENING("LISTENING"),
    PROCESSING("PROCESSING"),
    SPEAKING("SPEAKING")
}

enum class ReactorTheme(val id: String, val label: String) {
    CYAN("cyan", "Classic Cyan"),
    WHITE("white", "Crisp White");

    companion object {
        fun fromId(id: String?): ReactorTheme =
            entries.firstOrNull { it.id == id } ?: CYAN
    }
}

/**
 * Shared in-process state bridging MainActivity, JarvisSession, WakeWordService,
 * JarvisNowBarService, ChatScreen Arc Reactor background, and ArcReactorWallpaperService.
 */
object ArcReactorState {

    private const val PREFS_NAME = "jarvis_wallpaper_prefs"
    private const val KEY_THEME = "arc_reactor_theme"
    private const val KEY_CHAT_OPACITY = "arc_reactor_chat_opacity"

    const val MIN_CHAT_OPACITY = 0.15f
    const val MAX_CHAT_OPACITY = 1.0f
    const val DEFAULT_CHAT_OPACITY = 0.58f

    private val _mode = MutableStateFlow(ReactorMode.IDLE)
    val mode: StateFlow<ReactorMode> = _mode.asStateFlow()

    private val _theme = MutableStateFlow(ReactorTheme.CYAN)
    val theme: StateFlow<ReactorTheme> = _theme.asStateFlow()

    private val _chatOpacity = MutableStateFlow(DEFAULT_CHAT_OPACITY)
    val chatOpacity: StateFlow<Float> = _chatOpacity.asStateFlow()

    @Volatile
    private var themeLoaded = false

    fun setMode(mode: ReactorMode) {
        _mode.value = mode
    }

    fun loadTheme(context: Context): ReactorTheme {
        if (!themeLoaded) {
            synchronized(this) {
                if (!themeLoaded) {
                    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    _theme.value = ReactorTheme.fromId(prefs.getString(KEY_THEME, null))
                    _chatOpacity.value = prefs
                        .getFloat(KEY_CHAT_OPACITY, DEFAULT_CHAT_OPACITY)
                        .coerceIn(MIN_CHAT_OPACITY, MAX_CHAT_OPACITY)
                    themeLoaded = true
                }
            }
        }
        return _theme.value
    }

    fun setTheme(context: Context, theme: ReactorTheme) {
        themeLoaded = true
        _theme.value = theme
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME, theme.id)
            .apply()
    }

    fun setChatOpacity(context: Context, opacity: Float) {
        themeLoaded = true
        val clamped = opacity.coerceIn(MIN_CHAT_OPACITY, MAX_CHAT_OPACITY)
        _chatOpacity.value = clamped
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_CHAT_OPACITY, clamped)
            .apply()
    }
}
