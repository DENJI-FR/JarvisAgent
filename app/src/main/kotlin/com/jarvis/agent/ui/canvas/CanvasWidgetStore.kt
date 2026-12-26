package com.jarvis.agent.ui.canvas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private val Context.hudCanvasDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_hud_canvas"
)

/**
 * Local Jetpack DataStore persistence for the customizable, lockable HUD Canvas playground.
 * Stores widget positions, sizes, z-order, styling, internal image copies, layout settings,
 * bottom tab ordering, and lock state safely on-device.
 */
class CanvasWidgetStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _state = MutableStateFlow(HudCanvasState())
    val state: StateFlow<HudCanvasState> = _state.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun initialize() {
        if (loaded) return
        try {
            val raw = appContext.hudCanvasDataStore.data.first()[KEY_CANVAS_JSON]
            if (!raw.isNullOrBlank()) {
                val decoded = runCatching {
                    json.decodeFromString<HudCanvasState>(raw)
                }.getOrNull()
                if (decoded != null) {
                    val sanitizedWidgets = decoded.widgets.map { w ->
                        w.copy(
                            xFraction = w.xFraction.coerceIn(0f, 0.85f),
                            yDp = w.yDp.coerceIn(0f, MAX_CANVAS_HEIGHT_DP),
                            widthFraction = w.widthFraction.coerceIn(0.26f, 1.0f),
                            heightDp = w.heightDp.coerceIn(64f, 480f),
                            cornerRadiusDp = w.cornerRadiusDp.coerceIn(0f, 40f),
                            opacity = w.opacity.coerceIn(0.15f, 1.0f)
                        )
                    }
                    _state.value = decoded.copy(
                        loaded = true,
                        widgets = sanitizedWidgets,
                        settings = decoded.settings.copy(
                            bottomTabOrder = decoded.settings.normalizedTabOrder(),
                            cardTranslucency = decoded.settings.cardTranslucency.coerceIn(0.25f, 1.0f),
                            globalCornerRadiusDp = decoded.settings.globalCornerRadiusDp.coerceIn(4f, 32f)
                        )
                    )
                    loaded = true
                    return
                }
            }
        } catch (_: Throwable) {
            // Fall back safely to default layout.
        }
        _state.value = HudCanvasState(loaded = true)
        loaded = true
    }

    fun setLayoutLocked(locked: Boolean) {
        updateSettings { it.copy(isLayoutLocked = locked) }
    }

    fun toggleLayoutLock(): Boolean {
        val next = !_state.value.settings.isLayoutLocked
        setLayoutLocked(next)
        return next
    }

    fun updateSettings(transform: (HudLayoutSettings) -> HudLayoutSettings) {
        val current = _state.value
        val updatedSettings = transform(current.settings).let { s ->
            s.copy(
                bottomTabOrder = s.normalizedTabOrder(),
                cardTranslucency = s.cardTranslucency.coerceIn(0.25f, 1.0f),
                globalCornerRadiusDp = s.globalCornerRadiusDp.coerceIn(4f, 32f)
            )
        }
        val next = current.copy(loaded = true, settings = updatedSettings)
        _state.value = next
        persistAsync(next)
    }

    fun moveTabOrder(tab: AppTabId, delta: Int) {
        updateSettings { s ->
            val list = s.normalizedTabOrder().toMutableList()
            val idx = list.indexOf(tab)
            val target = idx + delta
            if (idx >= 0 && target in list.indices) {
                val moved = list.removeAt(idx)
                list.add(target, moved)
            }
            s.copy(bottomTabOrder = list)
        }
    }

    fun addWidget(
        type: CanvasWidgetType,
        imagePath: String? = null,
        title: String = "",
        shortcutCommand: String = ""
    ) {
        val current = _state.value
        val maxZ = current.widgets.maxOfOrNull { it.zIndex } ?: 0
        val nextY = ((current.widgets.maxOfOrNull { it.yDp + it.heightDp } ?: 0f) + 14f)
            .coerceAtMost(MAX_CANVAS_HEIGHT_DP - type.defaultHeightDp)
        val item = CanvasWidgetItem(
            id = "w_${UUID.randomUUID().toString().take(8)}",
            type = type,
            xFraction = if (type.defaultWidthFraction >= 0.9f) 0.02f else 0.04f,
            yDp = nextY.coerceAtLeast(12f),
            widthFraction = type.defaultWidthFraction,
            heightDp = type.defaultHeightDp,
            zIndex = maxZ + 1,
            title = title.ifBlank { type.displayName },
            shortcutCommand = shortcutCommand.ifBlank {
                if (type == CanvasWidgetType.QUICK_SHORTCUT) "battery status" else ""
            },
            imagePath = imagePath,
            cornerRadiusDp = current.settings.globalCornerRadiusDp,
            opacity = if (type == CanvasWidgetType.CUSTOM_IMAGE) 0.96f else current.settings.cardTranslucency
        )
        val next = current.copy(loaded = true, widgets = current.widgets + item)
        _state.value = next
        persistAsync(next)
    }

    fun updateWidget(id: String, persistImmediately: Boolean = true, transform: (CanvasWidgetItem) -> CanvasWidgetItem) {
        val current = _state.value
        val updated = current.widgets.map { widget ->
            if (widget.id == id) {
                transform(widget).let { w ->
                    w.copy(
                        xFraction = w.xFraction.coerceIn(0f, (1f - w.widthFraction).coerceAtLeast(0f)),
                        yDp = w.yDp.coerceIn(0f, MAX_CANVAS_HEIGHT_DP),
                        widthFraction = w.widthFraction.coerceIn(0.26f, 1.0f),
                        heightDp = w.heightDp.coerceIn(64f, 480f),
                        cornerRadiusDp = w.cornerRadiusDp.coerceIn(0f, 40f),
                        opacity = w.opacity.coerceIn(0.15f, 1.0f)
                    )
                }
            } else {
                widget
            }
        }
        val next = current.copy(loaded = true, widgets = updated)
        _state.value = next
        if (persistImmediately) {
            persistAsync(next)
        }
    }

    fun commitCurrentState() {
        persistAsync(_state.value)
    }

    fun bringToFront(id: String) {
        val current = _state.value
        val maxZ = current.widgets.maxOfOrNull { it.zIndex } ?: 0
        val target = current.widgets.firstOrNull { it.id == id } ?: return
        if (target.zIndex == maxZ && current.widgets.count { it.zIndex == maxZ } == 1) return
        val updated = current.widgets.map { w ->
            if (w.id == id) w.copy(zIndex = maxZ + 1) else w
        }
        val next = current.copy(loaded = true, widgets = updated)
        _state.value = next
        persistAsync(next)
    }

    fun removeWidget(id: String) {
        val current = _state.value
        val removed = current.widgets.firstOrNull { it.id == id }
        val next = current.copy(
            loaded = true,
            widgets = current.widgets.filterNot { it.id == id }
        )
        _state.value = next
        persistAsync(next)
        removed?.imagePath?.let { path ->
            scope.launch { runCatching { File(path).delete() } }
        }
    }

    fun resetDefaultLayout() {
        val oldImages = _state.value.widgets.mapNotNull { it.imagePath }
        val fresh = HudCanvasState(
            loaded = true,
            widgets = defaultCanvasWidgets(),
            settings = HudLayoutSettings(isLayoutLocked = true)
        )
        _state.value = fresh
        persistAsync(fresh)
        scope.launch {
            oldImages.forEach { path -> runCatching { File(path).delete() } }
        }
    }

    /**
     * Copies a gallery image picked via PickVisualMedia into app-internal storage,
     * downscaling oversized bitmaps safely so widgets never break or OOM if the source moves.
     */
    suspend fun importImageFromUri(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(appContext.filesDir, IMAGE_DIR_NAME).apply { mkdirs() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > MAX_IMAGE_DIM_PX) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return@withContext null

            val targetFile = File(dir, "widget_${UUID.randomUUID().toString().take(10)}.jpg")
            FileOutputStream(targetFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
            }
            if (!bitmap.isRecycled) bitmap.recycle()
            targetFile.absolutePath
        }.getOrNull()
    }

    private fun persistAsync(snapshot: HudCanvasState) {
        scope.launch {
            runCatching {
                val encoded = json.encodeToString(snapshot)
                appContext.hudCanvasDataStore.edit { prefs ->
                    prefs[KEY_CANVAS_JSON] = encoded
                }
            }
        }
    }

    companion object {
        const val MAX_CANVAS_HEIGHT_DP = 1400f
        private const val IMAGE_DIR_NAME = "canvas_images"
        private const val MAX_IMAGE_DIM_PX = 1440
        private val KEY_CANVAS_JSON = stringPreferencesKey("hud_canvas_state_json")

        @Volatile
        private var instance: CanvasWidgetStore? = null

        fun getInstance(context: Context): CanvasWidgetStore {
            return instance ?: synchronized(this) {
                instance ?: CanvasWidgetStore(context.applicationContext).also { instance = it }
            }
        }
    }
}
