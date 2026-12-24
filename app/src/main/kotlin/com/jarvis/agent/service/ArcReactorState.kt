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
 * and ArcReactorWallpaperService so the live wallpaper reacts in real time.
 */
object ArcReactorState {

    private const val PREFS_NAME = "jarvis_wallpaper_prefs"
    private const val KEY_THEME = "arc_reactor_theme"

    private val _mode = MutableStateFlow(ReactorMode.IDLE)
    val mode: StateFlow<ReactorMode> = _mode.asStateFlow()

    private val _theme = MutableStateFlow(ReactorTheme.CYAN)
    val theme: StateFlow<ReactorTheme> = _theme.asStateFlow()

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
}
