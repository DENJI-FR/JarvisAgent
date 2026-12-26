package com.jarvis.agent.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.jarvis.agent.MainActivity
import com.jarvis.agent.R
import com.jarvis.agent.agent.ChatEntry
import com.jarvis.agent.agent.JarvisSession
import com.jarvis.agent.agent.VoiceSettingsStore
import com.jarvis.agent.glyph.GlyphController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

/**
 * Samsung Now Bar-style floating pill overlay powered by SYSTEM_ALERT_WINDOW.
 * Syncs live with ArcReactorState.mode and JarvisSession.uiState via StateFlow,
 * supports drag-to-reposition (top/bottom edge snapping), expands smoothly on tap
 * to expose a quick mic trigger, live transcript, and one-tap close.
 */
class JarvisNowBarService : Service(), TextToSpeech.OnInitListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var session: JarvisSession
    private lateinit var voiceSettingsStore: VoiceSettingsStore
    private lateinit var glyphController: GlyphController

    private var overlayRoot: LinearLayout? = null
    private var expandedRow: LinearLayout? = null
    private var reactorDot: MiniReactorDotView? = null
    private var statusText: TextView? = null
    private var transcriptText: TextView? = null
    private var micButton: ImageButton? = null
    private var bannerActionButton: TextView? = null
    private var pillBackground: GradientDrawable? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var isExpanded = false
    private var isListeningLocal = false
    private var autoCollapseAfterReply = false
    private var launchedByEssentialKey = false
    private var bannerTitleOverride: String? = null
    private var bannerTextOverride: String? = null
    private var bannerActionCallback: (() -> Unit)? = null
    private var pendingSpeakWhenReady: String? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false

    private val stopNowBarTtsCallback: () -> Unit = {
        runCatching { textToSpeech?.stop() }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        session = JarvisSession.getInstance(this)
        voiceSettingsStore = VoiceSettingsStore.getInstance(this)
        glyphController = GlyphController.getInstance(this).apply { runCatching { initialize() } }
        ArcReactorState.loadTheme(this)
        ensureChannel()
        textToSpeech = runCatching { TextToSpeech(this, this) }.getOrNull()
        EssentialVoiceController.registerTtsStopper(stopNowBarTtsCallback)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopOverlay()
                return START_NOT_STICKY
            }

            ACTION_SHOW_BRIEFING -> {
                if (!Settings.canDrawOverlays(this)) return START_NOT_STICKY
                val text = intent.getStringExtra(EXTRA_BANNER_TEXT).orEmpty()
                val shouldSpeak = intent.getBooleanExtra(EXTRA_SPEAK, false)
                promoteForeground()
                ensureOverlayAttached()
                applyBanner(
                    title = "Morning Briefing",
                    message = text,
                    borderColorHex = "#6600E5FF",
                    actionLabel = null,
                    onAction = null
                )
                setExpanded(true)
                if (shouldSpeak && text.isNotBlank()) {
                    if (ttsReady) {
                        speakReply(text)
                    } else {
                        pendingSpeakWhenReady = text
                    }
                }
                return START_STICKY
            }

            ACTION_SHOW_THERMAL_ALERT -> {
                if (!Settings.canDrawOverlays(this)) return START_NOT_STICKY
                val text = intent.getStringExtra(EXTRA_BANNER_TEXT).orEmpty()
                promoteForeground()
                ensureOverlayAttached()
                applyBanner(
                    title = "Thermal Watchdog",
                    message = text,
                    borderColorHex = "#AAFFB300",
                    actionLabel = "Cool Down",
                    onAction = {
                        serviceScope.launch {
                            val result = com.jarvis.agent.monitor.SystemWatchdogService.performCoolDown(this@JarvisNowBarService)
                            applyBanner(
                                title = "Cooling Down",
                                message = result,
                                borderColorHex = "#6600E5FF",
                                actionLabel = null,
                                onAction = null
                            )
                        }
                    }
                )
                setExpanded(true)
                return START_STICKY
            }

            ACTION_SHOW_VIP_ALERT -> {
                if (!Settings.canDrawOverlays(this)) return START_NOT_STICKY
                val text = intent.getStringExtra(EXTRA_BANNER_TEXT).orEmpty()
                val cue = intent.getStringExtra(EXTRA_SPOKEN_CUE).orEmpty()
                promoteForeground()
                ensureOverlayAttached()
                applyBanner(
                    title = "URGENT OVERRIDE",
                    message = text,
                    borderColorHex = "#CCFF1744",
                    actionLabel = "Dismiss",
                    onAction = {
                        clearBanner()
                        setExpanded(false)
                    }
                )
                setExpanded(true)
                if (cue.isNotBlank()) {
                    if (ttsReady) {
                        speakReply(cue)
                    } else {
                        pendingSpeakWhenReady = cue
                    }
                }
                return START_STICKY
            }

            ACTION_ESSENTIAL_KEY_LISTEN -> {
                if (!Settings.canDrawOverlays(this)) {
                    EssentialVoiceController.isListening.value = false
                    JarvisAccessibilityService.setEssentialListening(false)
                    stopOverlay()
                    return START_NOT_STICKY
                }
                clearBanner()
                launchedByEssentialKey = !_isRunning.value
                autoCollapseAfterReply = true
                promoteForeground()
                ensureOverlayAttached()
                setExpanded(true)
                EssentialVoiceController.isListening.value = true
                JarvisAccessibilityService.setEssentialListening(true)
                mainHandler.postDelayed({ startQuickListen() }, 90L)
                return START_NOT_STICKY
            }

            ACTION_ESSENTIAL_KEY_STOP -> {
                autoCollapseAfterReply = false
                EssentialVoiceController.forceStopListening()
                stopQuickListen(resetEssentialState = true)
                setExpanded(false)
                if (launchedByEssentialKey) {
                    launchedByEssentialKey = false
                    stopOverlay()
                }
                return START_NOT_STICKY
            }

            ACTION_LISTEN -> {
                if (!Settings.canDrawOverlays(this)) {
                    stopOverlay()
                    return START_NOT_STICKY
                }
                clearBanner()
                autoCollapseAfterReply = false
                promoteForeground()
                ensureOverlayAttached()
                setExpanded(true)
                startQuickListen()
                return START_STICKY
            }

            else -> {
                if (!Settings.canDrawOverlays(this)) {
                    stopOverlay()
                    return START_NOT_STICKY
                }
                autoCollapseAfterReply = false
                promoteForeground()
                ensureOverlayAttached()
                if (intent?.getBooleanExtra(EXTRA_AUTO_LISTEN, false) == true) {
                    clearBanner()
                    setExpanded(true)
                    mainHandler.postDelayed({ startQuickListen() }, 180L)
                }
                return START_STICKY
            }
        }
    }

    private fun applyBanner(
        title: String,
        message: String,
        borderColorHex: String,
        actionLabel: String?,
        onAction: (() -> Unit)?
    ) {
        bannerTitleOverride = title
        bannerTextOverride = message
        bannerActionCallback = onAction
        statusText?.text = title
        transcriptText?.text = message
        pillBackground?.setStroke(dp(1), Color.parseColor(borderColorHex))
        bannerActionButton?.apply {
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                text = actionLabel
                visibility = View.VISIBLE
            } else {
                visibility = View.GONE
            }
        }
    }

    private fun clearBanner() {
        bannerTitleOverride = null
        bannerTextOverride = null
        bannerActionCallback = null
        bannerActionButton?.visibility = View.GONE
        pillBackground?.setStroke(dp(1), Color.parseColor("#4D00E5FF"))
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            ttsReady = true
            textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    EssentialVoiceController.notifyVoiceState(
                        listening = EssentialVoiceController.isListening.value,
                        speaking = true
                    )
                    ArcReactorState.setMode(ReactorMode.SPEAKING)
                    glyphController.syncWithVoiceState(
                        isListening = EssentialVoiceController.isListening.value,
                        isSpeaking = true
                    )
                    val bargeInOn = runCatching {
                        com.jarvis.agent.data.ModeAndKeyPreferences
                            .getInstance(this@JarvisNowBarService).state.value.voiceBargeInEnabled
                    }.getOrDefault(false)
                    EssentialVoiceController.startBargeInMonitor(this@JarvisNowBarService, bargeInOn) {
                        glyphController.syncWithVoiceState(isListening = false, isSpeaking = false)
                        setExpanded(true)
                        startQuickListen()
                    }
                }

                override fun onDone(utteranceId: String?) {
                    EssentialVoiceController.stopBargeInMonitor()
                    EssentialVoiceController.notifyVoiceState(
                        listening = EssentialVoiceController.isListening.value,
                        speaking = false
                    )
                    ArcReactorState.setMode(ReactorMode.IDLE)
                    glyphController.syncWithVoiceState(
                        isListening = EssentialVoiceController.isListening.value,
                        isSpeaking = false
                    )
                    handleEssentialAutoCollapseIfNeeded()
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    EssentialVoiceController.stopBargeInMonitor()
                    EssentialVoiceController.notifyVoiceState(
                        listening = EssentialVoiceController.isListening.value,
                        speaking = false
                    )
                    ArcReactorState.setMode(ReactorMode.IDLE)
                    glyphController.syncWithVoiceState(
                        isListening = EssentialVoiceController.isListening.value,
                        isSpeaking = false
                    )
                    if (!interrupted) {
                        handleEssentialAutoCollapseIfNeeded()
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    EssentialVoiceController.stopBargeInMonitor()
                    EssentialVoiceController.notifyVoiceState(
                        listening = EssentialVoiceController.isListening.value,
                        speaking = false
                    )
                    ArcReactorState.setMode(ReactorMode.IDLE)
                    glyphController.syncWithVoiceState(
                        isListening = EssentialVoiceController.isListening.value,
                        isSpeaking = false
                    )
                    handleEssentialAutoCollapseIfNeeded()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    EssentialVoiceController.stopBargeInMonitor()
                    EssentialVoiceController.notifyVoiceState(
                        listening = EssentialVoiceController.isListening.value,
                        speaking = false
                    )
                    ArcReactorState.setMode(ReactorMode.IDLE)
                    glyphController.syncWithVoiceState(
                        isListening = EssentialVoiceController.isListening.value,
                        isSpeaking = false
                    )
                    handleEssentialAutoCollapseIfNeeded()
                }
            })
            val pending = pendingSpeakWhenReady
            pendingSpeakWhenReady = null
            if (!pending.isNullOrBlank()) {
                speakReply(pending)
            }
        }
    }

    private fun handleEssentialAutoCollapseIfNeeded() {
        JarvisAccessibilityService.setEssentialListening(false)
        if (!autoCollapseAfterReply) return
        autoCollapseAfterReply = false
        val shouldDismiss = launchedByEssentialKey
        launchedByEssentialKey = false
        mainHandler.postDelayed({
            setExpanded(false)
            if (shouldDismiss) {
                stopOverlay()
            }
        }, 650L)
    }

    private fun promoteForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        _isRunning.value = true
    }

    private fun ensureChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.nowbar_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.nowbar_channel_description)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            101,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, JarvisNowBarService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_jarvis_tile)
            .setContentTitle("Jarvis Now Bar Active")
            .setContentText("Tap pill to talk or expand over any app.")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Close", stopIntent)
            .build()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureOverlayAttached() {
        if (overlayRoot != null) return

        val pillBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(26).toFloat()
            setColor(Color.parseColor("#E6080E16"))
            setStroke(dp(1), Color.parseColor("#4D00E5FF"))
        }
        pillBackground = pillBg

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg
            elevation = dp(10).toFloat()
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        // Compact header row (always visible)
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dot = MiniReactorDotView(this)
        val dotLp = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
            marginEnd = dp(8)
        }
        headerRow.addView(dot, dotLp)

        val statusTv = TextView(this).apply {
            text = "Standby"
            setTextColor(Color.parseColor("#EAF6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val statusLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            weight = 1f
            marginEnd = dp(6)
        }
        headerRow.addView(statusTv, statusLp)

        val quickMicBtn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_btn_speak_now)
            setColorFilter(Color.parseColor("#00E5FF"))
            background = circleDrawable("#2200E5FF")
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(6), dp(6), dp(6), dp(6))
            contentDescription = "Ask Jarvis"
            setOnClickListener {
                if (EssentialVoiceController.isSpeaking.value) {
                    EssentialVoiceController.stopAllSpeaking()
                    glyphController.onIdle()
                    setExpanded(true)
                    startQuickListen()
                } else if (EssentialVoiceController.isListening.value || isListeningLocal) {
                    EssentialVoiceController.forceStopListening()
                    stopQuickListen()
                } else {
                    setExpanded(true)
                    startQuickListen()
                }
            }
        }
        headerRow.addView(quickMicBtn, LinearLayout.LayoutParams(dp(28), dp(28)))

        root.addView(
            headerRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        // Expanded panel (revealed on tap)
        val expanded = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, dp(2))
        }

        val transcriptTv = TextView(this).apply {
            text = "Tap the mic to speak to Jarvis, sir."
            setTextColor(Color.parseColor("#B6CFE2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        expanded.addView(
            transcriptTv,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(8), 0, 0)
        }

        val bannerBtn = makePillActionButton("Cool Down", "#33FFB300", "#FFD54F") {
            bannerActionCallback?.invoke()
        }.apply {
            visibility = View.GONE
        }
        bannerActionButton = bannerBtn
        actionRow.addView(
            bannerBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
        )

        val openBtn = makePillActionButton("Open App", "#192634", "#EAF6FF") {
            val openIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(openIntent)
            setExpanded(false)
        }
        actionRow.addView(
            openBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
        )

        val closeBtn = makePillActionButton("Close", "#33171A", "#FF8A8A") {
            stopOverlay()
        }
        actionRow.addView(closeBtn)

        expanded.addView(
            actionRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        root.addView(
            expanded,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val params = WindowManager.LayoutParams(
            dp(208),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(44)
        }

        attachDragAndTap(headerRow, params, root)

        try {
            windowManager.addView(root, params)
            overlayRoot = root
            expandedRow = expanded
            reactorDot = dot
            statusText = statusTv
            transcriptText = transcriptTv
            micButton = quickMicBtn
            layoutParams = params
            observeSharedState()
        } catch (_: Exception) {
            stopOverlay()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragAndTap(handle: View, params: WindowManager.LayoutParams, root: View) {
        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var dragging = false

        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    dragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchStartX
                    val dy = event.rawY - touchStartY
                    if (!dragging && (abs(dx) > dp(6) || abs(dy) > dp(6))) {
                        dragging = true
                    }
                    if (dragging) {
                        params.x = (initialX + dx.toInt())
                        params.y = (initialY + dy.toInt()).coerceAtLeast(dp(12))
                        runCatching { windowManager.updateViewLayout(root, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        if (EssentialVoiceController.isSpeaking.value) {
                            EssentialVoiceController.stopAllSpeaking()
                            glyphController.onIdle()
                            setExpanded(true)
                            startQuickListen()
                        } else {
                            setExpanded(!isExpanded)
                        }
                    } else {
                        snapToNearestEdge(params, root)
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun snapToNearestEdge(params: WindowManager.LayoutParams, root: View) {
        val screenH = resources.displayMetrics.heightPixels
        val topAnchorY = dp(44)
        val bottomAnchorY = (screenH - dp(128)).coerceAtLeast(topAnchorY)
        val targetY = if (params.y < screenH / 2) topAnchorY else bottomAnchorY
        val targetX = 0

        val startX = params.x
        val startY = params.y
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                params.x = (startX + (targetX - startX) * f).toInt()
                params.y = (startY + (targetY - startY) * f).toInt()
                runCatching { windowManager.updateViewLayout(root, params) }
            }
            start()
        }
    }

    private fun setExpanded(expand: Boolean) {
        isExpanded = expand
        val root = overlayRoot ?: return
        val params = layoutParams ?: return
        expandedRow?.visibility = if (expand) View.VISIBLE else View.GONE
        val targetWidth = if (expand) dp(296) else dp(208)
        val startWidth = params.width

        ValueAnimator.ofInt(startWidth, targetWidth).apply {
            duration = 170L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.width = anim.animatedValue as Int
                runCatching { windowManager.updateViewLayout(root, params) }
            }
            start()
        }
    }

    private fun observeSharedState() {
        serviceScope.launch {
            combine(
                ArcReactorState.mode,
                ArcReactorState.theme,
                session.uiState,
                EssentialVoiceController.isListening,
                EssentialVoiceController.isSpeaking
            ) { mode, theme, uiState, sharedListening, sharedSpeaking ->
                listOf(mode, theme, uiState, sharedListening, sharedSpeaking)
            }.collect { values ->
                val mode = values[0] as ReactorMode
                val theme = values[1] as ReactorTheme
                val uiState = values[2] as com.jarvis.agent.agent.JarvisUiState
                val sharedListening = values[3] as Boolean
                val sharedSpeaking = values[4] as Boolean
                val listeningNow = sharedListening || isListeningLocal || uiState.isListening
                reactorDot?.updateVisual(mode, theme)
                val headline = when {
                    listeningNow -> "Listening…"
                    mode == ReactorMode.PROCESSING || uiState.isRunning ->
                        uiState.statusLine.ifBlank { "Thinking…" }
                    sharedSpeaking || mode == ReactorMode.SPEAKING -> "Speaking…"
                    mode == ReactorMode.LISTENING -> "Listening…"
                    !bannerTitleOverride.isNullOrBlank() -> bannerTitleOverride!!
                    else -> "Standby"
                }
                statusText?.text = headline

                val latestReply = uiState.entries
                    .lastOrNull { it is ChatEntry.Assistant }
                    ?.let { (it as ChatEntry.Assistant).text }

                val detail = when {
                    uiState.inputText.isNotBlank() && listeningNow ->
                        "“${uiState.inputText}”"
                    uiState.isRunning && uiState.liveToolCalls.isNotEmpty() ->
                        "Running: ${uiState.liveToolCalls.last().name}"
                    !bannerTextOverride.isNullOrBlank() -> bannerTextOverride!!
                    !latestReply.isNullOrBlank() -> latestReply
                    else -> "Tap the mic to speak to Jarvis, sir."
                }
                transcriptText?.text = detail
                micButton?.setColorFilter(
                    if (listeningNow) {
                        Color.parseColor("#FF6B6B")
                    } else if (theme == ReactorTheme.CYAN) {
                        Color.parseColor("#00E5FF")
                    } else {
                        Color.WHITE
                    }
                )
            }
        }
    }

    private fun startQuickListen() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            EssentialVoiceController.isListening.value = false
            JarvisAccessibilityService.setEssentialListening(false)
            transcriptText?.text = "Speech recognizer unavailable on this device."
            return
        }
        stopSpeaking()
        WakeWordService.pauseForExternalMic(this)
        releaseRecognizer()
        session.onInputChange("")

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListeningLocal = true
                    EssentialVoiceController.isListening.value = true
                    session.setListening(true)
                    JarvisAccessibilityService.setEssentialListening(true)
                    ArcReactorState.setMode(ReactorMode.LISTENING)
                    glyphController.onListeningStarted()
                    statusText?.text = "Listening…"
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    isListeningLocal = false
                    EssentialVoiceController.notifyVoiceState(
                        listening = false,
                        speaking = EssentialVoiceController.isSpeaking.value
                    )
                    session.setListening(false)
                    JarvisAccessibilityService.setEssentialListening(false)
                    glyphController.syncWithVoiceState(
                        isListening = false,
                        isSpeaking = EssentialVoiceController.isSpeaking.value
                    )
                }

                override fun onError(error: Int) {
                    releaseRecognizer()
                    isListeningLocal = false
                    EssentialVoiceController.notifyVoiceState(
                        listening = false,
                        speaking = EssentialVoiceController.isSpeaking.value
                    )
                    session.setListening(false)
                    JarvisAccessibilityService.setEssentialListening(false)
                    ArcReactorState.setMode(ReactorMode.IDLE)
                    glyphController.syncWithVoiceState(
                        isListening = false,
                        isSpeaking = EssentialVoiceController.isSpeaking.value
                    )
                    resumeWakeWordIfAllowed()
                    handleEssentialAutoCollapseIfNeeded()
                }

                override fun onResults(results: Bundle?) {
                    releaseRecognizer()
                    isListeningLocal = false
                    EssentialVoiceController.notifyVoiceState(
                        listening = false,
                        speaking = EssentialVoiceController.isSpeaking.value
                    )
                    session.setListening(false)
                    JarvisAccessibilityService.setEssentialListening(false)
                    glyphController.syncWithVoiceState(
                        isListening = false,
                        isSpeaking = EssentialVoiceController.isSpeaking.value
                    )
                    val candidates = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        .orEmpty()
                    if (candidates.isNotEmpty()) {
                        transcriptText?.text = "“${candidates.first()}”"
                        session.submitCommandCandidates(
                            candidates = candidates,
                            forceSpeak = true,
                            onFinished = { reply ->
                                resumeWakeWordIfAllowed()
                                if (reply.isBlank() || !ttsReady) {
                                    handleEssentialAutoCollapseIfNeeded()
                                }
                            },
                            onSpeakReply = { reply ->
                                speakReply(reply)
                            }
                        )
                    } else {
                        ArcReactorState.setMode(ReactorMode.IDLE)
                        resumeWakeWordIfAllowed()
                        handleEssentialAutoCollapseIfNeeded()
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!partial.isNullOrBlank()) {
                        session.onInputChange(partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            EssentialVoiceController.registerActiveRecognizer(this)
        }

        val lang = session.uiState.value.selectedLanguage
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.sttLocaleTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang.sttLocaleTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                    arrayListOf("en-IN", "hi-IN")
                )
            }
        }
        isListeningLocal = true
        EssentialVoiceController.notifyVoiceState(listening = true, speaking = false)
        session.setListening(true)
        JarvisAccessibilityService.setEssentialListening(true)
        ArcReactorState.setMode(ReactorMode.LISTENING)
        speechRecognizer?.startListening(intent)
    }

    private fun stopQuickListen(resetEssentialState: Boolean = true) {
        releaseRecognizer()
        isListeningLocal = false
        EssentialVoiceController.notifyVoiceState(
            listening = false,
            speaking = EssentialVoiceController.isSpeaking.value
        )
        session.setListening(false)
        if (resetEssentialState) {
            JarvisAccessibilityService.setEssentialListening(false)
        }
        ArcReactorState.setMode(ReactorMode.IDLE)
        glyphController.syncWithVoiceState(
            isListening = false,
            isSpeaking = EssentialVoiceController.isSpeaking.value
        )
        resumeWakeWordIfAllowed()
    }

    private fun resumeWakeWordIfAllowed() {
        val essentialOnly = runCatching {
            com.jarvis.agent.data.ModeAndKeyPreferences.getInstance(this).state.value.essentialKeyOnlyMode
        }.getOrDefault(false)
        if (!essentialOnly) {
            WakeWordService.resumeAfterExternalMic(this)
        }
    }

    private fun speakReply(message: String) {
        if (WakeWordService.isServiceRunning) {
            WakeWordService.speakText(this, message)
            return
        }
        val tts = textToSpeech
        if (!ttsReady || tts == null) {
            ArcReactorState.setMode(ReactorMode.IDLE)
            glyphController.syncWithVoiceState(isListening = false, isSpeaking = false)
            return
        }
        val clean = message.replace(Regex("[*_`#]+"), "").trim()
        if (clean.isEmpty()) return
        voiceSettingsStore.applyToTts(tts, clean, session.uiState.value.selectedLanguage)
        ArcReactorState.setMode(ReactorMode.SPEAKING)
        glyphController.syncWithVoiceState(isListening = false, isSpeaking = true)
        val queued = tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "nowbar-reply")
        if (queued == TextToSpeech.ERROR) {
            ArcReactorState.setMode(ReactorMode.IDLE)
            glyphController.syncWithVoiceState(isListening = false, isSpeaking = false)
        }
    }

    private fun stopSpeaking() {
        EssentialVoiceController.stopBargeInMonitor()
        EssentialVoiceController.notifyVoiceState(
            listening = EssentialVoiceController.isListening.value,
            speaking = false
        )
        textToSpeech?.stop()
        glyphController.syncWithVoiceState(
            isListening = EssentialVoiceController.isListening.value,
            isSpeaking = false
        )
    }

    private fun releaseRecognizer() {
        val sr = speechRecognizer ?: return
        speechRecognizer = null
        EssentialVoiceController.clearActiveRecognizer(sr)
        try {
            sr.stopListening()
        } catch (_: Throwable) {
            // Safe teardown.
        }
        try {
            sr.cancel()
            sr.destroy()
        } catch (_: Throwable) {
            // Safe teardown.
        }
    }

    private fun stopOverlay() {
        releaseRecognizer()
        stopSpeaking()
        EssentialVoiceController.notifyVoiceState(listening = false, speaking = false)
        JarvisAccessibilityService.setEssentialListening(false)
        glyphController.stopAll(forceClearManual = false)
        overlayRoot?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        overlayRoot = null
        expandedRow = null
        reactorDot = null
        statusText = null
        transcriptText = null
        micButton = null
        layoutParams = null
        _isRunning.value = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        EssentialVoiceController.stopBargeInMonitor()
        EssentialVoiceController.unregisterTtsStopper(stopNowBarTtsCallback)
        EssentialVoiceController.notifyVoiceState(listening = false, speaking = false)
        releaseRecognizer()
        JarvisAccessibilityService.setEssentialListening(false)
        glyphController.stopAll(forceClearManual = false)
        textToSpeech?.stop()
        textToSpeech?.shutdown()
        textToSpeech = null
        overlayRoot?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        overlayRoot = null
        _isRunning.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun makePillActionButton(label: String, bgHex: String, textHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.parseColor(textHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(Color.parseColor(bgHex))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun circleDrawable(hexColor: String): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.parseColor(hexColor))
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private class MiniReactorDotView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.4f
        }
        private var mode: ReactorMode = ReactorMode.IDLE
        private var theme: ReactorTheme = ReactorTheme.CYAN
        private var phase = 0f

        private val ticker = object : Runnable {
            override fun run() {
                if (!isAttachedToWindow) return
                phase += when (mode) {
                    ReactorMode.IDLE -> 0.06f
                    ReactorMode.LISTENING -> 0.16f
                    ReactorMode.PROCESSING -> 0.22f
                    ReactorMode.SPEAKING -> 0.19f
                }
                invalidate()
                postDelayed(this, 33L)
            }
        }

        fun updateVisual(newMode: ReactorMode, newTheme: ReactorTheme) {
            mode = newMode
            theme = newTheme
            invalidate()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            post(ticker)
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(ticker)
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val maxR = minOf(cx, cy)
            val pulse = 0.5f + 0.5f * sin(phase.toDouble()).toFloat()
            val accent = if (theme == ReactorTheme.CYAN) Color.parseColor("#00E5FF") else Color.WHITE
            val core = Color.WHITE

            paint.shader = RadialGradient(
                cx, cy, maxR,
                intArrayOf(
                    Color.argb((190 + 65 * pulse).toInt().coerceIn(0, 255), Color.red(accent), Color.green(accent), Color.blue(accent)),
                    Color.argb(0, Color.red(accent), Color.green(accent), Color.blue(accent))
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, maxR, paint)

            ringPaint.color = Color.argb((150 + 95 * pulse).toInt().coerceIn(0, 255), Color.red(accent), Color.green(accent), Color.blue(accent))
            canvas.drawCircle(cx, cy, maxR * (0.52f + pulse * 0.12f), ringPaint)

            paint.shader = null
            paint.color = core
            canvas.drawCircle(cx, cy, maxR * (0.26f + pulse * 0.08f), paint)
        }
    }

    companion object {
        private const val CHANNEL_ID = "jarvis_now_bar"
        private const val NOTIFICATION_ID = 2051
        private const val ACTION_START = "com.jarvis.agent.action.NOW_BAR_START"
        private const val ACTION_STOP = "com.jarvis.agent.action.NOW_BAR_STOP"
        private const val ACTION_LISTEN = "com.jarvis.agent.action.NOW_BAR_LISTEN"
        private const val ACTION_ESSENTIAL_KEY_LISTEN = "com.jarvis.agent.action.NOW_BAR_ESSENTIAL_KEY_LISTEN"
        private const val ACTION_ESSENTIAL_KEY_STOP = "com.jarvis.agent.action.NOW_BAR_ESSENTIAL_KEY_STOP"
        private const val ACTION_SHOW_BRIEFING = "com.jarvis.agent.action.NOW_BAR_SHOW_BRIEFING"
        private const val ACTION_SHOW_THERMAL_ALERT = "com.jarvis.agent.action.NOW_BAR_SHOW_THERMAL_ALERT"
        private const val ACTION_SHOW_VIP_ALERT = "com.jarvis.agent.action.NOW_BAR_SHOW_VIP_ALERT"
        private const val EXTRA_AUTO_LISTEN = "extra_auto_listen"
        private const val EXTRA_BANNER_TEXT = "extra_banner_text"
        private const val EXTRA_SPOKEN_CUE = "extra_spoken_cue"
        private const val EXTRA_SPEAK = "extra_speak"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun showBriefingBanner(context: Context, text: String, speak: Boolean) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, JarvisNowBarService::class.java).apply {
                action = ACTION_SHOW_BRIEFING
                putExtra(EXTRA_BANNER_TEXT, text)
                putExtra(EXTRA_SPEAK, speak)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun showThermalAlertBanner(context: Context, message: String) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, JarvisNowBarService::class.java).apply {
                action = ACTION_SHOW_THERMAL_ALERT
                putExtra(EXTRA_BANNER_TEXT, message)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun showVipAlertBanner(context: Context, message: String, spokenCue: String) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, JarvisNowBarService::class.java).apply {
                action = ACTION_SHOW_VIP_ALERT
                putExtra(EXTRA_BANNER_TEXT, message)
                putExtra(EXTRA_SPOKEN_CUE, spokenCue)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun start(context: Context, autoListen: Boolean = false) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, JarvisNowBarService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_AUTO_LISTEN, autoListen)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, JarvisNowBarService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }

        fun triggerListen(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, JarvisNowBarService::class.java).apply { action = ACTION_LISTEN }
            ContextCompat.startForegroundService(context, intent)
        }

        fun triggerEssentialKeyListen(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, JarvisNowBarService::class.java).apply {
                action = ACTION_ESSENTIAL_KEY_LISTEN
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stopEssentialKeyListen(context: Context) {
            if (!_isRunning.value) return
            val intent = Intent(context, JarvisNowBarService::class.java).apply {
                action = ACTION_ESSENTIAL_KEY_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
