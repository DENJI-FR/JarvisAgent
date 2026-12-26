package com.jarvis.agent

import android.app.Application
import com.jarvis.agent.monitor.SystemWatchdogService
import com.jarvis.agent.security.CrashLogger

/**
 * Custom Application entry point installing the local crash logger as early as possible
 * and registering the lightweight, event-driven battery/unlock receiver.
 */
class JarvisApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        runCatching { SystemWatchdogService.ensureInProcessMonitor(this) }
    }
}
