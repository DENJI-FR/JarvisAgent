package com.jarvis.agent.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

@Serializable
data class ScreenElement(
    val text: String = "",
    val contentDescription: String = "",
    val className: String,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val boundsCenterX: Int,
    val boundsCenterY: Int
)

class JarvisAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var lastPackageName: String = ""
        private set

    @Volatile
    var lastEventTimeMs: Long = 0L
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        _instance.value = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (!pkg.isNullOrBlank()) {
            lastPackageName = pkg
        }
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                lastEventTimeMs = System.currentTimeMillis()
            }
        }
    }

    override fun onInterrupt() {
        // No ongoing speech/feedback queue to interrupt.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        _instance.compareAndSet(this, null)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _instance.compareAndSet(this, null)
        super.onDestroy()
    }

    fun getScreenSize(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            val point = Point()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealSize(point)
            point.x.coerceAtLeast(1) to point.y.coerceAtLeast(1)
        }
    }

    /**
     * Traverses the active window node tree, strips invisible/empty/off-screen nodes,
     * prioritizes interactive elements, and caps output at [MAX_ELEMENTS].
     */
    fun getScreenElements(): List<ScreenElement> {
        val root = getActiveRootNode() ?: return emptyList()
        val (screenW, screenH) = getScreenSize()
        val screenBounds = Rect(0, 0, screenW, screenH)
        val interactive = mutableListOf<ScreenElement>()
        val informational = mutableListOf<ScreenElement>()
        try {
            collectElements(root, screenBounds, interactive, informational, depth = 0)
        } finally {
            safeRecycle(root)
        }
        val combined = ArrayList<ScreenElement>(MAX_ELEMENTS)
        for (el in interactive) {
            if (combined.size >= MAX_ELEMENTS) break
            combined.add(el)
        }
        for (el in informational) {
            if (combined.size >= MAX_ELEMENTS) break
            combined.add(el)
        }
        return combined
    }

    /**
     * Finds the best matching node by text or contentDescription, climbs to a clickable
     * ancestor when needed, and performs ACTION_CLICK (falling back to a coordinate tap).
     */
    suspend fun clickNodeByText(query: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return false
        val root = getActiveRootNode() ?: return false

        val bestMatch = try {
            findBestMatchingNode(root, trimmed)
        } finally {
            safeRecycle(root)
        } ?: return false

        val matchNode = bestMatch.node
        val clickableTarget = findClickableAncestor(matchNode)
        val clicked = try {
            if (clickableTarget != null) {
                clickableTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } else {
                matchNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
        } finally {
            if (clickableTarget != null && clickableTarget !== matchNode) {
                safeRecycle(clickableTarget)
            }
            safeRecycle(matchNode)
        }

        if (clicked) return true

        val bounds = bestMatch.bounds
        return if (!bounds.isEmpty && bounds.centerX() >= 0 && bounds.centerY() >= 0) {
            tapCoordinates(bounds.exactCenterX(), bounds.exactCenterY())
        } else {
            false
        }
    }

    /**
     * Dispatches a single tap gesture at absolute screen coordinates (pixels).
     */
    suspend fun tapCoordinates(x: Float, y: Float): Boolean {
        val (screenW, screenH) = getScreenSize()
        val clampedX = x.coerceIn(0f, (screenW - 1).toFloat())
        val clampedY = y.coerceIn(0f, (screenH - 1).toFloat())

        val path = Path().apply {
            moveTo(clampedX, clampedY)
            lineTo((clampedX + 0.5f).coerceAtMost((screenW - 1).toFloat()), clampedY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, TAP_DURATION_MS)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    /**
     * Sets text on the currently focused editable field using ACTION_SET_TEXT.
     * Falls back to the sole visible editable node if focus was lost.
     */
    fun typeTextIntoFocusedField(text: String): Boolean {
        val root = getActiveRootNode() ?: return false
        val target = try {
            findEditableTarget(root)
        } finally {
            safeRecycle(root)
        } ?: return false

        return try {
            val args = Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    text
                )
            }
            target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } finally {
            safeRecycle(target)
        }
    }

    /**
     * Dispatches a swipe gesture to scroll content in the requested direction.
     * "down" reveals content below (finger swipes upward), "up" reveals content above,
     * "right" reveals content to the right, and "left" reveals content to the left.
     */
    suspend fun performScroll(direction: String): Boolean {
        val (w, h) = getScreenSize()
        val wf = w.toFloat()
        val hf = h.toFloat()

        val (startX, startY, endX, endY) = when (direction.trim().lowercase()) {
            "down" -> SwipeCoords(wf * 0.5f, hf * 0.78f, wf * 0.5f, hf * 0.22f)
            "up" -> SwipeCoords(wf * 0.5f, hf * 0.22f, wf * 0.5f, hf * 0.78f)
            "right" -> SwipeCoords(wf * 0.82f, hf * 0.5f, wf * 0.18f, hf * 0.5f)
            "left" -> SwipeCoords(wf * 0.18f, hf * 0.5f, wf * 0.82f, hf * 0.5f)
            else -> return false
        }

        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, SCROLL_DURATION_MS)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    /**
     * Triggers system navigation/global actions: BACK, HOME, RECENTS, NOTIFICATIONS,
     * QUICK_SETTINGS, LOCK_SCREEN, and POWER_DIALOG.
     */
    fun pressGlobal(action: String): Boolean {
        val globalAction = when (action.trim().uppercase()) {
            "BACK" -> GLOBAL_ACTION_BACK
            "HOME" -> GLOBAL_ACTION_HOME
            "RECENTS" -> GLOBAL_ACTION_RECENTS
            "NOTIFICATIONS" -> GLOBAL_ACTION_NOTIFICATIONS
            "QUICK_SETTINGS" -> GLOBAL_ACTION_QUICK_SETTINGS
            "LOCK_SCREEN", "GLOBAL_ACTION_LOCK_SCREEN", "LOCKDOWN", "LOCK_PHONE" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    GLOBAL_ACTION_LOCK_SCREEN
                } else {
                    return false
                }
            }
            "POWER_DIALOG" -> GLOBAL_ACTION_POWER_DIALOG
            else -> return false
        }
        return performGlobalAction(globalAction)
    }

    data class ScreenCaptureResult(
        val success: Boolean,
        val jpegBase64: String? = null,
        val width: Int = 0,
        val height: Int = 0,
        val error: String? = null
    )

    /**
     * Captures the current screen in-memory via AccessibilityService.takeScreenshot() (API 30+),
     * scales it down to max [maxWidth] px wide, compresses to JPEG Base64, and immediately
     * recycles all bitmaps and closes the HardwareBuffer without ever writing to disk.
     */
    suspend fun captureScreenJpegBase64(
        maxWidth: Int = 1080,
        jpegQuality: Int = 78
    ): ScreenCaptureResult {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return ScreenCaptureResult(false, error = "Screen Vision requires Android 11 (API 30) or higher.")
        }

        return withTimeoutOrNull(SCREENSHOT_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                try {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                val buffer = screenshot.hardwareBuffer
                                var hardwareBitmap: Bitmap? = null
                                var softwareBitmap: Bitmap? = null
                                var scaledBitmap: Bitmap? = null
                                try {
                                    hardwareBitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                                    if (hardwareBitmap == null) {
                                        if (cont.isActive) {
                                            cont.resume(ScreenCaptureResult(false, error = "Failed to wrap screenshot buffer."))
                                        }
                                        return
                                    }
                                    softwareBitmap = hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                    val src = softwareBitmap
                                    if (src == null) {
                                        if (cont.isActive) {
                                            cont.resume(ScreenCaptureResult(false, error = "Failed to copy screenshot bitmap."))
                                        }
                                        return
                                    }

                                    val outBitmap = if (src.width > maxWidth) {
                                        val ratio = maxWidth.toFloat() / src.width.toFloat()
                                        val targetH = (src.height * ratio).toInt().coerceAtLeast(1)
                                        scaledBitmap = Bitmap.createScaledBitmap(src, maxWidth, targetH, true)
                                        scaledBitmap
                                    } else {
                                        src
                                    }

                                    val stream = ByteArrayOutputStream()
                                    val compressed = outBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, stream)
                                    if (!compressed) {
                                        if (cont.isActive) {
                                            cont.resume(ScreenCaptureResult(false, error = "JPEG compression failed."))
                                        }
                                        return
                                    }
                                    val bytes = stream.toByteArray()
                                    val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                                    if (cont.isActive) {
                                        cont.resume(
                                            ScreenCaptureResult(
                                                success = true,
                                                jpegBase64 = base64,
                                                width = outBitmap.width,
                                                height = outBitmap.height
                                            )
                                        )
                                    }
                                } catch (e: Exception) {
                                    if (cont.isActive) {
                                        cont.resume(
                                            ScreenCaptureResult(
                                                false,
                                                error = "Screenshot processing failed: ${e.message ?: "unknown error"}"
                                            )
                                        )
                                    }
                                } finally {
                                    scaledBitmap?.let { if (!it.isRecycled) it.recycle() }
                                    softwareBitmap?.let { if (!it.isRecycled) it.recycle() }
                                    hardwareBitmap?.let { if (!it.isRecycled) it.recycle() }
                                    try {
                                        buffer.close()
                                    } catch (_: Exception) {
                                        // Already closed.
                                    }
                                }
                            }

                            override fun onFailure(errorCode: Int) {
                                if (cont.isActive) {
                                    cont.resume(
                                        ScreenCaptureResult(
                                            false,
                                            error = "takeScreenshot failed (code $errorCode). Ensure screen isn't FLAG_SECURE and Accessibility is active."
                                        )
                                    )
                                }
                            }
                        }
                    )
                } catch (e: Exception) {
                    if (cont.isActive) {
                        cont.resume(ScreenCaptureResult(false, error = e.message ?: "takeScreenshot unavailable."))
                    }
                }
            }
        } ?: ScreenCaptureResult(false, error = "Screenshot timed out.")
    }

    private fun getActiveRootNode(): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { return it }
        val activeWindows = windows ?: return null
        val preferred = activeWindows
            .sortedByDescending { window ->
                var priority = 0
                if (window.type == AccessibilityWindowInfo.TYPE_APPLICATION) priority += 4
                if (window.isActive) priority += 2
                if (window.isFocused) priority += 1
                priority
            }
        for (window in preferred) {
            val root = window.root
            if (root != null) return root
        }
        return null
    }

    private fun collectElements(
        node: AccessibilityNodeInfo,
        screenBounds: Rect,
        interactive: MutableList<ScreenElement>,
        informational: MutableList<ScreenElement>,
        depth: Int
    ) {
        if (depth > MAX_TRAVERSAL_DEPTH) return
        if (interactive.size >= MAX_ELEMENTS && informational.size >= MAX_ELEMENTS) return

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val onScreen = node.isVisibleToUser &&
            !rect.isEmpty &&
            rect.width() > 0 &&
            rect.height() > 0 &&
            Rect.intersects(screenBounds, rect)

        if (onScreen) {
            val text = node.text?.toString()?.trim().orEmpty().truncate(MAX_TEXT_LENGTH)
            val desc = node.contentDescription?.toString()?.trim().orEmpty().truncate(MAX_TEXT_LENGTH)
            val clickable = node.isClickable
            val editable = node.isEditable
            val hasLabel = text.isNotEmpty() || desc.isNotEmpty()
            val isFullScreenWrapper = rect.width() >= screenBounds.width() &&
                rect.height() >= screenBounds.height() &&
                !hasLabel &&
                !editable

            if ((hasLabel || clickable || editable) && !isFullScreenWrapper) {
                val shortClass = node.className?.toString()
                    ?.substringAfterLast('.')
                    ?.ifBlank { "View" }
                    ?: "View"
                val element = ScreenElement(
                    text = text,
                    contentDescription = desc,
                    className = shortClass,
                    clickable = clickable,
                    editable = editable,
                    boundsCenterX = rect.centerX().coerceIn(0, screenBounds.width() - 1),
                    boundsCenterY = rect.centerY().coerceIn(0, screenBounds.height() - 1)
                )
                if (clickable || editable) {
                    if (interactive.size < MAX_ELEMENTS) interactive.add(element)
                } else if (hasLabel && informational.size < MAX_ELEMENTS) {
                    informational.add(element)
                }
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            if (interactive.size >= MAX_ELEMENTS && informational.size >= MAX_ELEMENTS) break
            val child = node.getChild(i) ?: continue
            try {
                collectElements(child, screenBounds, interactive, informational, depth + 1)
            } finally {
                safeRecycle(child)
            }
        }
    }

    private fun findBestMatchingNode(
        root: AccessibilityNodeInfo,
        query: String
    ): NodeMatch? {
        val normalizedQuery = query.lowercase()
        val queryWords = normalizedQuery.split(Regex("\\s+")).filter { it.isNotBlank() }
        var best: NodeMatch? = null

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_TRAVERSAL_DEPTH) return
            val rect = Rect()
            node.getBoundsInScreen(rect)

            if (node.isVisibleToUser && !rect.isEmpty) {
                val score = computeMatchScore(
                    text = node.text?.toString()?.trim().orEmpty(),
                    desc = node.contentDescription?.toString()?.trim().orEmpty(),
                    query = normalizedQuery,
                    queryWords = queryWords,
                    isClickable = node.isClickable
                )
                if (score > 0 && (best == null || score > best!!.score)) {
                    val copy = AccessibilityNodeInfo.obtain(node)
                    best?.node?.let(::safeRecycle)
                    best = NodeMatch(copy, score, Rect(rect))
                }
            }

            val count = node.childCount
            for (i in 0 until count) {
                val child = node.getChild(i) ?: continue
                try {
                    visit(child, depth + 1)
                } finally {
                    safeRecycle(child)
                }
            }
        }

        visit(root, depth = 0)
        return best
    }

    private fun computeMatchScore(
        text: String,
        desc: String,
        query: String,
        queryWords: List<String>,
        isClickable: Boolean
    ): Int {
        val t = text.lowercase()
        val d = desc.lowercase()
        val base = when {
            t == query || d == query -> 100
            t.startsWith(query) || d.startsWith(query) -> 80
            t.contains(query) || d.contains(query) -> 60
            queryWords.isNotEmpty() && queryWords.all { t.contains(it) || d.contains(it) } -> 45
            queryWords.size > 1 && queryWords.any { it.length > 2 && (t.contains(it) || d.contains(it)) } -> 25
            else -> 0
        }
        return if (base > 0 && isClickable) base + 5 else base
    }

    private fun findClickableAncestor(start: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (start.isClickable) return start
        var current: AccessibilityNodeInfo? = start.parent
        var hops = 0
        while (current != null && hops < MAX_ANCESTOR_HOPS) {
            if (current.isClickable) return current
            val next = current.parent
            safeRecycle(current)
            current = next
            hops++
        }
        safeRecycle(current)
        return null
    }

    private fun findEditableTarget(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val inputFocused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (inputFocused != null) {
            if (inputFocused.isEditable) return inputFocused
            safeRecycle(inputFocused)
        }

        val editableNodes = mutableListOf<AccessibilityNodeInfo>()
        var focusedEditable: AccessibilityNodeInfo? = null

        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_TRAVERSAL_DEPTH || focusedEditable != null) return
            if (node.isVisibleToUser && node.isEditable) {
                if (node.isFocused || node.isAccessibilityFocused) {
                    focusedEditable = AccessibilityNodeInfo.obtain(node)
                    return
                }
                editableNodes.add(AccessibilityNodeInfo.obtain(node))
            }
            val count = node.childCount
            for (i in 0 until count) {
                val child = node.getChild(i) ?: continue
                try {
                    visit(child, depth + 1)
                } finally {
                    safeRecycle(child)
                }
                if (focusedEditable != null) return
            }
        }

        visit(root, depth = 0)

        focusedEditable?.let { chosen ->
            editableNodes.forEach(::safeRecycle)
            return chosen
        }

        return if (editableNodes.size == 1) {
            val sole = editableNodes.first()
            sole.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            sole
        } else {
            editableNodes.forEach(::safeRecycle)
            null
        }
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean {
        return withTimeoutOrNull(GESTURE_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val dispatched = dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    mainHandler
                )
                if (!dispatched && cont.isActive) {
                    cont.resume(false)
                }
            }
        } ?: false
    }

    private fun safeRecycle(node: AccessibilityNodeInfo?) {
        if (node == null) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                @Suppress("DEPRECATION")
                node.recycle()
            } catch (_: IllegalStateException) {
                // Node was already recycled by the framework.
            }
        }
    }

    private fun String.truncate(maxLen: Int): String =
        if (length <= maxLen) this else take(maxLen - 1) + "…"

    private data class NodeMatch(
        val node: AccessibilityNodeInfo,
        val score: Int,
        val bounds: Rect
    )

    private data class SwipeCoords(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float
    )

    companion object {
        private const val MAX_ELEMENTS = 45
        private const val MAX_TRAVERSAL_DEPTH = 20
        private const val MAX_TEXT_LENGTH = 80
        private const val MAX_ANCESTOR_HOPS = 6
        private const val TAP_DURATION_MS = 45L
        private const val SCROLL_DURATION_MS = 260L
        private const val GESTURE_TIMEOUT_MS = 2_000L
        private const val SCREENSHOT_TIMEOUT_MS = 5_000L

        private val _instance = MutableStateFlow<JarvisAccessibilityService?>(null)
        val instance: StateFlow<JarvisAccessibilityService?> = _instance.asStateFlow()

        val current: JarvisAccessibilityService?
            get() = _instance.value

        fun isEnabledInSettings(context: Context): Boolean {
            val expected = ComponentName(context, JarvisAccessibilityService::class.java)
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabledServices
                .split(':')
                .mapNotNull(ComponentName::unflattenFromString)
                .any { it == expected }
        }
    }
}
