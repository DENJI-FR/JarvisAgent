package com.jarvis.agent.service

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.DeadObjectException
import android.os.IBinder
import android.os.RemoteException
import com.jarvis.agent.BuildConfig
import com.jarvis.agent.IShellService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

class ShizukuManager private constructor(context: Context) {

    private val appContext = context.applicationContext

    private val _isShizukuRunning = MutableStateFlow(false)
    val isShizukuRunning: StateFlow<Boolean> = _isShizukuRunning.asStateFlow()

    private val _hasPermission = MutableStateFlow(false)
    val hasPermission: StateFlow<Boolean> = _hasPermission.asStateFlow()

    private val _isServiceBound = MutableStateFlow(false)
    val isServiceBound: StateFlow<Boolean> = _isServiceBound.asStateFlow()

    private val stateLock = Any()

    @Volatile
    private var initialized = false

    @Volatile
    private var shellService: IShellService? = null

    @Volatile
    private var pendingBind: CompletableDeferred<IShellService?>? = null

    @Volatile
    private var pendingBindStartedAtMs: Long = 0L

    private val userServiceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(appContext.packageName, ShellUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("shell_service")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
            .tag("jarvis_shell_service")
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
        if (_hasPermission.value && !isBinderValid(shellService)) {
            bindShellService()
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        markOffline()
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE_SHIZUKU) {
                val granted = grantResult == PackageManager.PERMISSION_GRANTED
                _hasPermission.value = granted
                if (granted && isShizukuBinderAlive()) {
                    bindShellService()
                }
            }
        }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val active = if (service != null && service.pingBinder()) {
                IShellService.Stub.asInterface(service)
            } else {
                null
            }
            val waiter: CompletableDeferred<IShellService?>?
            synchronized(stateLock) {
                shellService = active
                _isServiceBound.value = active != null
                waiter = pendingBind
                pendingBind = null
                pendingBindStartedAtMs = 0L
            }
            waiter?.complete(active)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            val waiter: CompletableDeferred<IShellService?>?
            synchronized(stateLock) {
                shellService = null
                _isServiceBound.value = false
                waiter = pendingBind
                pendingBind = null
                pendingBindStartedAtMs = 0L
            }
            waiter?.complete(null)
        }
    }

    fun initialize() {
        synchronized(stateLock) {
            if (initialized) return
            initialized = true
        }
        try {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        } catch (_: Throwable) {
            // Shizuku provider may not be initialized in edge OEM environments yet.
        }
        refreshStatus()
        if (_isShizukuRunning.value && _hasPermission.value) {
            bindShellService()
        }
    }

    fun refreshStatus() {
        val running = isShizukuBinderAlive()
        _isShizukuRunning.value = running

        if (!running) {
            _hasPermission.value = false
            clearBoundService()
            return
        }

        val granted = checkPermissionSafely()
        _hasPermission.value = granted
        val currentlyBound = isBinderValid(shellService)
        _isServiceBound.value = currentlyBound
        if (granted && !currentlyBound) {
            bindShellService()
        }
    }

    fun requestPermission() {
        if (!isShizukuBinderAlive()) {
            markOffline()
            return
        }
        if (isPreV11Safely()) {
            _hasPermission.value = false
            return
        }
        if (checkPermissionSafely()) {
            _hasPermission.value = true
            bindShellService()
            return
        }
        try {
            Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
        } catch (_: Throwable) {
            refreshStatus()
        }
    }

    fun bindShellService() {
        initiateBind()
    }

    fun unbindShellService() {
        try {
            Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
        } catch (_: Throwable) {
            // Safe to ignore if Shizuku died or service was not bound.
        } finally {
            clearBoundService()
        }
    }

    /**
     * Executes a shell command through the bound Shizuku UserService (UID 2000 / ADB shell).
     * If Shizuku is running and authorized but the UserService is not bound yet, waits up to
     * [BIND_TIMEOUT_MS] for [bindShellService] to complete before returning an error.
     */
    suspend fun executeShell(command: String): String {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) {
            return "ERROR: Shell command cannot be empty."
        }

        if (!isShizukuBinderAlive()) {
            markOffline()
            return "ERROR [SHIZUKU_OFFLINE]: Shizuku is not running (it stops after a phone reboot). " +
                "Reconnect via Windows PC USB debugging and run: $SHIZUKU_START_COMMAND"
        }
        _isShizukuRunning.value = true

        if (!checkPermissionSafely()) {
            _hasPermission.value = false
            clearBoundService()
            return "ERROR [SHIZUKU_UNAUTHORIZED]: Shizuku is running, but JarvisAgent needs permission. " +
                "Tap the Shizuku status pill ('Tap to Authorize') in JarvisAgent."
        }
        _hasPermission.value = true

        val service = ensureBoundService(BIND_TIMEOUT_MS)
            ?: return "ERROR [SHIZUKU_BIND_FAILED]: Shizuku is running and authorized, but binding to " +
                "ShellUserService timed out after ${BIND_TIMEOUT_MS / 1000}s. Try again or tap the Shizuku pill to retry."

        return withContext(Dispatchers.IO) {
            val result = withTimeoutOrNull(COMMAND_TIMEOUT_MS) {
                try {
                    service.runCommand(trimmed)
                } catch (_: DeadObjectException) {
                    clearBoundService()
                    "ERROR [SHIZUKU_DISCONNECTED]: Shizuku UserService disconnected during execution."
                } catch (e: RemoteException) {
                    "ERROR [SHIZUKU_IPC]: ${e.message ?: "Remote IPC call failed."}"
                } catch (t: Throwable) {
                    "ERROR: ${t.javaClass.simpleName}: ${t.message ?: "Unexpected shell error."}"
                }
            }
            result ?: "ERROR [TIMEOUT]: Shell command timed out after ${COMMAND_TIMEOUT_MS / 1000}s."
        }
    }

    private fun initiateBind(): CompletableDeferred<IShellService?>? {
        if (!isShizukuBinderAlive() || !checkPermissionSafely()) return null

        val waiter: CompletableDeferred<IShellService?>
        val shouldBind: Boolean
        val now = System.currentTimeMillis()
        val staleWaiter: CompletableDeferred<IShellService?>?
        synchronized(stateLock) {
            val existing = shellService
            if (isBinderValid(existing)) {
                _isServiceBound.value = true
                return null
            }
            shellService = null
            _isServiceBound.value = false

            val inFlight = pendingBind
            val inFlightFresh = inFlight != null &&
                inFlight.isActive &&
                (now - pendingBindStartedAtMs) < BIND_TIMEOUT_MS
            if (inFlightFresh) {
                waiter = inFlight!!
                staleWaiter = null
                shouldBind = false
            } else {
                staleWaiter = inFlight
                waiter = CompletableDeferred()
                pendingBind = waiter
                pendingBindStartedAtMs = now
                shouldBind = true
            }
        }
        staleWaiter?.complete(null)

        if (shouldBind) {
            try {
                Shizuku.bindUserService(userServiceArgs, serviceConnection)
            } catch (_: Throwable) {
                synchronized(stateLock) {
                    if (pendingBind === waiter) {
                        pendingBind = null
                        pendingBindStartedAtMs = 0L
                    }
                    shellService = null
                    _isServiceBound.value = false
                }
                waiter.complete(null)
                return null
            }
        }
        return waiter
    }

    private suspend fun ensureBoundService(timeoutMs: Long = BIND_TIMEOUT_MS): IShellService? {
        val current = shellService
        if (isBinderValid(current)) {
            _isServiceBound.value = true
            return current
        }

        val waiter = initiateBind() ?: run {
            val bound = shellService
            return if (isBinderValid(bound)) {
                _isServiceBound.value = true
                bound
            } else {
                null
            }
        }

        val result = withTimeoutOrNull(timeoutMs) {
            waiter.await()
        }
        if (result != null && isBinderValid(result)) {
            _isServiceBound.value = true
            return result
        }

        val recovered: IShellService?
        val timedOut = result == null
        synchronized(stateLock) {
            val live = shellService
            if (isBinderValid(live)) {
                _isServiceBound.value = true
                recovered = live
            } else {
                if (pendingBind === waiter) {
                    pendingBind = null
                    pendingBindStartedAtMs = 0L
                }
                shellService = null
                _isServiceBound.value = false
                recovered = null
            }
        }
        if (recovered != null) return recovered
        if (timedOut) {
            waiter.complete(null)
        }
        return null
    }

    private fun isShizukuBinderAlive(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
    }

    private fun isPreV11Safely(): Boolean {
        return try {
            Shizuku.isPreV11()
        } catch (_: Throwable) {
            false
        }
    }

    private fun checkPermissionSafely(): Boolean {
        return try {
            !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    private fun isBinderValid(service: IShellService?): Boolean {
        if (service == null) return false
        return try {
            service.asBinder().pingBinder()
        } catch (_: Throwable) {
            false
        }
    }

    private fun markOffline() {
        _isShizukuRunning.value = false
        _hasPermission.value = false
        clearBoundService()
    }

    private fun clearBoundService() {
        val waiter: CompletableDeferred<IShellService?>?
        synchronized(stateLock) {
            shellService = null
            _isServiceBound.value = false
            waiter = pendingBind
            pendingBind = null
            pendingBindStartedAtMs = 0L
        }
        waiter?.complete(null)
    }

    fun releaseListeners() {
        synchronized(stateLock) {
            if (!initialized) return
            initialized = false
        }
        try {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
        } catch (_: Throwable) {
            // Safe to ignore during process teardown.
        }
    }

    /**
     * Disables Nothing Essential Space & Recorder for the current user via Shizuku so the
     * single-press Essential Key can be used cleanly by JarvisAgent (reversible anytime).
     */
    suspend fun freeEssentialKey(): Pair<Boolean, String> {
        val spaceOut = executeShell("pm disable-user --user 0 $NOTHING_ESSENTIAL_SPACE_PKG")
        if (spaceOut.startsWith("ERROR")) {
            return false to spaceOut
        }
        val recOut = executeShell("pm disable-user --user 0 $NOTHING_ESSENTIAL_RECORDER_PKG")
        val combined = buildString {
            append("Essential Space disabled")
            if (!recOut.startsWith("ERROR")) {
                append(" · Essential Recorder disabled")
            } else if (!recOut.contains("Unknown package", ignoreCase = true)) {
                append(" (Recorder note: ${recOut.take(80)})")
            }
        }
        return true to combined
    }

    /**
     * Re-enables Nothing Essential Space & Recorder packages disabled by [freeEssentialKey].
     */
    suspend fun restoreEssentialSpace(): Pair<Boolean, String> {
        val spaceOut = executeShell("pm enable $NOTHING_ESSENTIAL_SPACE_PKG")
        if (spaceOut.startsWith("ERROR")) {
            return false to spaceOut
        }
        val recOut = executeShell("pm enable $NOTHING_ESSENTIAL_RECORDER_PKG")
        val combined = buildString {
            append("Essential Space restored")
            if (!recOut.startsWith("ERROR")) {
                append(" · Essential Recorder restored")
            }
        }
        return true to combined
    }

    companion object {
        const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"
        const val SHIZUKU_START_COMMAND =
            "adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh"
        const val SHIZUKU_POWERSHELL_COMMAND =
            ".\\adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh"
        const val NOTHING_ESSENTIAL_SPACE_PKG = "com.nothing.ntessentialspace"
        const val NOTHING_ESSENTIAL_RECORDER_PKG = "com.nothing.ntessentialrecorder"

        private const val REQUEST_CODE_SHIZUKU = 4041
        private const val BIND_TIMEOUT_MS = 3_000L
        private const val COMMAND_TIMEOUT_MS = 18_000L

        @Volatile
        private var instance: ShizukuManager? = null

        fun getInstance(context: Context): ShizukuManager {
            return instance ?: synchronized(this) {
                instance ?: ShizukuManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
