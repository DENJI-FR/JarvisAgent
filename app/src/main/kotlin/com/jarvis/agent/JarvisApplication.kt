package com.jarvis.agent

import android.app.Application
import com.jarvis.agent.security.CrashLogger

/**
 * Custom Application entry point installing the local crash logger as early as possible
 * before any Activity, Service, or ContentProvider logic runs.
 */
class JarvisApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
    }
}
