package com.jarvis.agent.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.jarvis.agent.MainActivity
import com.jarvis.agent.R
import com.jarvis.agent.agent.JarvisSession
import com.jarvis.agent.data.ModeAndKeyPreferences
import com.jarvis.agent.data.ProactivePreferences
import com.jarvis.agent.glyph.GlyphController
import com.jarvis.agent.proactive.MorningBriefingManager
import com.jarvis.agent.service.JarvisNowBarService
import com.jarvis.agent.service.ShizukuManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

data class BatteryDiagnostics(
    val percentage: Int = 0,
    val isCharging: Boolean = false,
    val temperatureC: Float = 0f,
    val voltageMv: Int = 0,
    val statusLabel: String = "Nominal",
    val isOverheating: Boolean = false,
    val lastCoolDownMessage: String = ""
)

/**
 * Lightweight, zero-polling BroadcastReceiver-driven System Diagnostics & Thermal Watchdog.
 * Also hosts the ACTION_USER_PRESENT listener for the once-per-day Morning Briefing.
 */
class SystemWatchdogService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var receiversRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val ctx = context ?: return
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> handleBatteryChanged(ctx, intent, scope)
                Intent.ACTION_USER_PRESENT -> MorningBriefingManager.getInstance(ctx).onUserPresent()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        try {
            ContextCompat.registerReceiver(
                this,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiversRegistered = true
        } catch (_: Throwable) {
            receiversRegistered = false
        }
        val sticky = runCatching { registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        if (sticky != null) {
            handleBatteryChanged(this, sticky, scope)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForegroundCleanly()
                return START_NOT_STICKY
            }
            ACTION_COOL_DOWN -> {
                scope.launch { performCoolDown(this@SystemWatchdogService) }
                return START_NOT_STICKY
            }
            else -> {
                promoteForeground()
                _isRunning.value = true
                return START_STICKY
            }
        }
    }

    private fun promoteForeground() {
        val notification = buildNotification()
        try {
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
        } catch (_: Throwable) {
            // Gracefully stay non-foreground if restricted by OS.
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "System Diagnostics Watchdog",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Lightweight battery temperature & morning unlock monitor"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            301,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val coolIntent = PendingIntent.getService(
            this,
            302,
            Intent(this, SystemWatchdogService::class.java).apply { action = ACTION_COOL_DOWN },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val diag = _diagnostics.value
        val tempStr = if (diag.temperatureC > 0f) "${"%.1f".format(Locale.US, diag.temperatureC)}°C" else "—"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_jarvis_tile)
            .setContentTitle("Jarvis Watchdog · $tempStr")
            .setContentText(diag.statusLabel)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openIntent)
            .addAction(0, "Cool Down", coolIntent)
            .build()
    }

    private fun stopForegroundCleanly() {
        _isRunning.value = false
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        if (receiversRegistered) {
            runCatching { unregisterReceiver(receiver) }
            receiversRegistered = false
        }
        _isRunning.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "jarvis_watchdog"
        private const val ALERT_CHANNEL_ID = "jarvis_thermal_alerts"
        private const val NOTIFICATION_ID = 2060
        private const val ALERT_NOTIFICATION_ID = 2061
        private const val ACTION_START = "com.jarvis.agent.action.WATCHDOG_START"
        private const val ACTION_STOP = "com.jarvis.agent.action.WATCHDOG_STOP"
        private const val ACTION_COOL_DOWN = "com.jarvis.agent.action.WATCHDOG_COOL_DOWN"

        private val _diagnostics = MutableStateFlow(BatteryDiagnostics())
        val diagnostics: StateFlow<BatteryDiagnostics> = _diagnostics.asStateFlow()

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val processScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        @Volatile
        private var appReceiverRegistered = false

        /**
         * Registers a zero-polling in-process receiver inside JarvisApplication so diagnostics
         * and first-unlock morning briefing work even without starting an extra persistent notification.
         */
        fun ensureInProcessMonitor(context: Context) {
            if (appReceiverRegistered) return
            val appCtx = context.applicationContext
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            val r = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val safeCtx = ctx ?: appCtx
                    when (intent?.action) {
                        Intent.ACTION_BATTERY_CHANGED -> handleBatteryChanged(safeCtx, intent, processScope)
                        Intent.ACTION_USER_PRESENT -> MorningBriefingManager.getInstance(safeCtx).onUserPresent()
                    }
                }
            }
            runCatching {
                ContextCompat.registerReceiver(appCtx, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                appReceiverRegistered = true
            }
            runCatching {
                val sticky = appCtx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                if (sticky != null) handleBatteryChanged(appCtx, sticky, processScope)
            }
        }

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, SystemWatchdogService::class.java).apply { action = ACTION_START }
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            if (!_isRunning.value) return
            runCatching {
                val intent = Intent(context, SystemWatchdogService::class.java).apply { action = ACTION_STOP }
                context.startService(intent)
            }
        }

        fun refreshSnapshot(context: Context) {
            runCatching {
                val sticky = context.applicationContext.registerReceiver(
                    null,
                    IntentFilter(Intent.ACTION_BATTERY_CHANGED)
                )
                if (sticky != null) handleBatteryChanged(context.applicationContext, sticky, processScope)
            }
        }

        fun handleBatteryChanged(context: Context, intent: Intent, scope: CoroutineScope) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0)
            val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
            val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).roundToInt().coerceIn(0, 100) else 0
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            val tempC = tempTenths / 10f

            val proactivePrefs = ProactivePreferences.getInstance(context)
            val pState = proactivePrefs.state.value
            val threshold = pState.tempThresholdCelsius
            val hot = tempC >= threshold
            val statusLabel = when {
                tempC >= threshold + 3f -> "Critical thermal load"
                hot -> "Elevated temperature"
                tempC >= threshold - 2.5f -> "Warm"
                charging -> "Nominal · Charging"
                else -> "Nominal"
            }

            _diagnostics.value = _diagnostics.value.copy(
                percentage = pct,
                isCharging = charging,
                temperatureC = tempC,
                voltageMv = voltage,
                statusLabel = statusLabel,
                isOverheating = hot
            )

            if (!pState.watchdogEnabled || !hot) return
            val gamingActive = runCatching {
                ModeAndKeyPreferences.getInstance(context).state.value.gamingModeActive
            }.getOrDefault(false)
            if (!charging && !gamingActive) return

            val now = System.currentTimeMillis()
            if (now - pState.lastThermalAlertMs < ProactivePreferences.THERMAL_COOLDOWN_MS) return

            scope.launch {
                proactivePrefs.markThermalAlertSent(now)
                val rounded = tempC.roundToInt()
                val alertMsg = "Device temperature is climbing (~${rounded}°C). Want me to dim the screen and close background apps?"

                runCatching { GlyphController.getInstance(context).triggerThermalWarningPulse() }
                runCatching { JarvisSession.getInstance(context).postSystemNote(alertMsg, isError = false) }
                if (Settings.canDrawOverlays(context)) {
                    JarvisNowBarService.showThermalAlertBanner(context, alertMsg)
                } else {
                    postThermalNotification(context, alertMsg)
                }
            }
        }

        private fun postThermalNotification(context: Context, message: String) {
            runCatching {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    nm.createNotificationChannel(
                        NotificationChannel(
                            ALERT_CHANNEL_ID,
                            "Thermal Watchdog Alerts",
                            NotificationManager.IMPORTANCE_DEFAULT
                        )
                    )
                }
                val coolIntent = PendingIntent.getService(
                    context,
                    303,
                    Intent(context, SystemWatchdogService::class.java).apply { action = ACTION_COOL_DOWN },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notif = NotificationCompat.Builder(context, ALERT_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_jarvis_tile)
                    .setContentTitle("Thermal Watchdog")
                    .setContentText(message)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                    .setAutoCancel(true)
                    .addAction(0, "Cool Down", coolIntent)
                    .build()
                nm.notify(ALERT_NOTIFICATION_ID, notif)
            }
        }

        /**
         * One-tap Cool Down: lowers screen brightness, force-stops idle heavy third-party apps
         * when Shizuku is connected & bound, or gracefully opens Battery settings otherwise.
         */
        suspend fun performCoolDown(context: Context): String {
            val appCtx = context.applicationContext
            val shizuku = ShizukuManager.getInstance(appCtx)
            val steps = mutableListOf<String>()

            // 1. Lower screen brightness via Shizuku or WRITE_SETTINGS.
            val shizukuReady = shizuku.isShizukuRunning.value &&
                shizuku.hasPermission.value &&
                shizuku.isServiceBound.value

            if (shizukuReady) {
                val (_, dimMsg) = shizuku.dimScreenViaShizuku(brightness = 28)
                steps.add(dimMsg)
                val (_, stopMsg) = shizuku.coolDownBackgroundApps()
                steps.add(stopMsg)
            } else {
                val dimmedLocal = runCatching {
                    if (Settings.System.canWrite(appCtx)) {
                        Settings.System.putInt(
                            appCtx.contentResolver,
                            Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                        )
                        Settings.System.putInt(appCtx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 32)
                        true
                    } else false
                }.getOrDefault(false)
                if (dimmedLocal) {
                    steps.add("Screen brightness dimmed locally.")
                }
                val openedSettings = runCatching {
                    val intent = Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    appCtx.startActivity(intent)
                    true
                }.getOrDefault(false)
                steps.add(
                    if (openedSettings) "Shizuku is offline — opened Battery settings so you can restrict heavy apps."
                    else "Shizuku is offline — open Battery settings manually to close heavy background apps."
                )
            }

            val summary = "Cool Down engaged, sir. ${steps.joinToString(" ")}"
            _diagnostics.value = _diagnostics.value.copy(lastCoolDownMessage = summary)
            runCatching { JarvisSession.getInstance(appCtx).postSystemNote(summary, isError = false) }
            return summary
        }
    }
}
