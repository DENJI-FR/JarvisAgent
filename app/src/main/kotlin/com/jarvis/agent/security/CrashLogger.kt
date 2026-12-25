package com.jarvis.agent.security

import android.content.Context
import android.os.Build
import android.util.Log
import com.jarvis.agent.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight global UncaughtExceptionHandler storing the most recent crash stack trace
 * in app-local cacheDir so crashes can be inspected directly on the device without ADB/PC.
 */
object CrashLogger {

    private const val TAG = "JarvisCrashLogger"
    private const val CRASH_FILE_NAME = "last_crash_report.txt"
    private const val MAX_REPORT_CHARS = 12_000
    private val REDACT_KEY_REGEX = Regex("AIza[0-9A-Za-z_\\-]{20,}")

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        synchronized(this) {
            if (installed) return
            installed = true
            val appContext = context.applicationContext
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    writeCrashReport(appContext, thread, throwable)
                } catch (_: Throwable) {
                    // Never throw inside the crash handler itself.
                } finally {
                    previousHandler?.uncaughtException(thread, throwable)
                }
            }
        }
    }

    fun readLastCrash(context: Context): String? {
        return try {
            val file = File(context.applicationContext.cacheDir, CRASH_FILE_NAME)
            if (!file.isFile || file.length() == 0L) null
            else file.readText(Charsets.UTF_8).take(MAX_REPORT_CHARS).trim().takeIf { it.isNotEmpty() }
        } catch (_: Throwable) {
            null
        }
    }

    fun clearLastCrash(context: Context) {
        runCatching {
            val file = File(context.applicationContext.cacheDir, CRASH_FILE_NAME)
            if (file.exists()) file.delete()
        }
    }

    private fun writeCrashReport(context: Context, thread: Thread, throwable: Throwable) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).format(Date())
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val trace = REDACT_KEY_REGEX.replace(sw.toString(), "[REDACTED_KEY]")

        val report = buildString {
            appendLine("JarvisAgent Crash Report")
            appendLine("Time: $timestamp")
            appendLine("Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
            appendLine("Thread: ${thread.name}")
            appendLine("---")
            append(trace)
        }.take(MAX_REPORT_CHARS)

        Log.e(TAG, report)
        val file = File(context.cacheDir, CRASH_FILE_NAME)
        file.writeText(report, Charsets.UTF_8)
    }
}
