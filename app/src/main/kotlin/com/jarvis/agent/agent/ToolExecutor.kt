package com.jarvis.agent.agent

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.provider.AlarmClock
import com.jarvis.agent.service.JarvisAccessibilityService
import com.jarvis.agent.service.ScreenElement
import com.jarvis.agent.service.ShizukuManager
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

data class ToolExecutionResult(
    val success: Boolean,
    val output: JsonObject,
    val summary: String
)

class ToolExecutor(
    private val context: Context,
    private val shizukuManager: ShizukuManager = ShizukuManager.getInstance(context)
) {

    private val json = Json { encodeDefaults = false }

    suspend fun execute(name: String, args: JsonObject): ToolExecutionResult {
        return when (name) {
            "open_app" -> {
                val appName = args.stringArg("app_name")
                    ?: return missingArg("app_name")
                openApp(appName)
            }

            "get_screen_elements" -> getScreenElements()

            "click_element" -> {
                val text = args.stringArg("text")
                    ?: return missingArg("text")
                clickElement(text)
            }

            "tap_coordinates" -> {
                val x = args.intArg("x") ?: return missingArg("x")
                val y = args.intArg("y") ?: return missingArg("y")
                tapCoordinates(x, y)
            }

            "type_text" -> {
                val text = args.stringArg("text")
                    ?: return missingArg("text")
                typeText(text)
            }

            "scroll_screen" -> {
                val direction = args.stringArg("direction")
                    ?: return missingArg("direction")
                scrollScreen(direction)
            }

            "global_action" -> {
                val action = args.stringArg("action")
                    ?: return missingArg("action")
                globalAction(action)
            }

            "set_alarm" -> {
                val hour = args.intArg("hour") ?: return missingArg("hour")
                val minute = args.intArg("minute") ?: return missingArg("minute")
                val label = args.stringArg("label").orEmpty().ifBlank { "Jarvis Alarm" }
                setAlarm(hour, minute, label)
            }

            "toggle_flashlight" -> {
                val enabled = args.booleanArg("enabled")
                    ?: return missingArg("enabled")
                toggleFlashlight(enabled)
            }

            "set_private_dns" -> {
                val mode = args.stringArg("mode")
                    ?: return missingArg("mode")
                val hostname = args.stringArg("hostname")
                setPrivateDns(mode, hostname)
            }

            "toggle_wifi" -> {
                val enabled = args.booleanArg("enabled")
                    ?: return missingArg("enabled")
                toggleWifi(enabled)
            }

            "toggle_bluetooth" -> {
                val enabled = args.booleanArg("enabled")
                    ?: return missingArg("enabled")
                toggleBluetooth(enabled)
            }

            "run_shell_command" -> {
                val command = args.stringArg("command")
                    ?: return missingArg("command")
                runShellCommand(command)
            }

            else -> errorResult("Unknown tool: $name")
        }
    }

    private suspend fun openApp(appName: String): ToolExecutionResult {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }

        val query = appName.trim()
        val normalizedQuery = query.lowercase()
        val compactQuery = normalizedQuery.replace(Regex("[^a-z0-9]"), "")

        val candidates = resolveInfos.map { info ->
            val label = info.loadLabel(pm).toString()
            val pkg = info.activityInfo.packageName
            val normLabel = label.lowercase()
            val compactLabel = normLabel.replace(Regex("[^a-z0-9]"), "")
            val normPkg = pkg.lowercase()
            val score = when {
                normLabel == normalizedQuery -> 100
                compactQuery.isNotEmpty() && compactLabel == compactQuery -> 95
                normLabel.startsWith(normalizedQuery) -> 80
                compactQuery.isNotEmpty() && compactLabel.startsWith(compactQuery) -> 75
                normLabel.contains(normalizedQuery) -> 60
                compactQuery.isNotEmpty() && compactLabel.contains(compactQuery) -> 55
                normPkg.contains(normalizedQuery) -> 35
                else -> 0
            }
            AppCandidate(label = label, packageName = pkg, score = score)
        }

        val best = candidates
            .filter { it.score > 0 }
            .maxByOrNull { it.score }

        if (best == null) {
            val sampleApps = candidates
                .map { it.label }
                .distinct()
                .sorted()
                .take(20)
            return ToolExecutionResult(
                success = false,
                output = buildJsonObject {
                    put("success", false)
                    put("error", "No installed app matched \"$query\".")
                    putJsonArray("availableSample") {
                        sampleApps.forEach { add(JsonPrimitive(it)) }
                    }
                },
                summary = "App not found: $query"
            )
        }

        val launchIntent = pm.getLaunchIntentForPackage(best.packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        } ?: return errorResult("Found ${best.label} (${best.packageName}), but it has no launch intent.")

        return try {
            val previousPkg = JarvisAccessibilityService.current?.lastPackageName.orEmpty()
            context.startActivity(launchIntent)
            waitForPackageChange(previousPkg, expectedPkg = best.packageName)
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("appName", best.label)
                    put("packageName", best.packageName)
                },
                summary = "Opened ${best.label}"
            )
        } catch (e: Exception) {
            errorResult("Failed to launch ${best.label}: ${e.message}")
        }
    }

    private fun getScreenElements(): ToolExecutionResult {
        val service = JarvisAccessibilityService.current
            ?: return accessibilityDisabledError()

        val elements: List<ScreenElement> = service.getScreenElements()
        val (width, height) = service.getScreenSize()
        val elementsJson = json.encodeToJsonElement(elements)
        val pkg = service.lastPackageName

        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("packageName", pkg)
                put("screenWidth", width)
                put("screenHeight", height)
                put("elementCount", elements.size)
                put("elements", elementsJson)
            },
            summary = "Captured ${elements.size} UI elements (${width}x${height})"
        )
    }

    private suspend fun clickElement(text: String): ToolExecutionResult {
        val service = JarvisAccessibilityService.current
            ?: return accessibilityDisabledError()

        val prevEvent = service.lastEventTimeMs
        val clicked = service.clickNodeByText(text)
        if (clicked) waitForUiSettle(service, prevEvent)
        return ToolExecutionResult(
            success = clicked,
            output = buildJsonObject {
                put("success", clicked)
                put("query", text)
                if (!clicked) {
                    put("error", "No matching clickable element found for \"$text\".")
                }
            },
            summary = if (clicked) "Clicked \"$text\"" else "Could not find \"$text\""
        )
    }

    private suspend fun tapCoordinates(x: Int, y: Int): ToolExecutionResult {
        val service = JarvisAccessibilityService.current
            ?: return accessibilityDisabledError()

        val prevEvent = service.lastEventTimeMs
        val tapped = service.tapCoordinates(x.toFloat(), y.toFloat())
        if (tapped) waitForUiSettle(service, prevEvent)
        return ToolExecutionResult(
            success = tapped,
            output = buildJsonObject {
                put("success", tapped)
                put("x", x)
                put("y", y)
                if (!tapped) put("error", "Tap gesture was cancelled or failed.")
            },
            summary = if (tapped) "Tapped ($x, $y)" else "Tap failed at ($x, $y)"
        )
    }

    private suspend fun typeText(text: String): ToolExecutionResult {
        val service = JarvisAccessibilityService.current
            ?: return accessibilityDisabledError()

        val typed = service.typeTextIntoFocusedField(text)
        if (typed) delay(UI_SETTLE_SHORT_MS)
        return ToolExecutionResult(
            success = typed,
            output = buildJsonObject {
                put("success", typed)
                put("text", text)
                if (!typed) {
                    put(
                        "error",
                        "No focused editable text field found. Click an input field first."
                    )
                }
            },
            summary = if (typed) "Typed \"${text.take(32)}\"" else "No focused field for typing"
        )
    }

    private suspend fun scrollScreen(direction: String): ToolExecutionResult {
        val service = JarvisAccessibilityService.current
            ?: return accessibilityDisabledError()

        val normalized = direction.trim().lowercase()
        if (normalized !in VALID_DIRECTIONS) {
            return errorResult("Invalid scroll direction \"$direction\". Use up, down, left, or right.")
        }
        val prevEvent = service.lastEventTimeMs
        val scrolled = service.performScroll(normalized)
        if (scrolled) waitForUiSettle(service, prevEvent)
        return ToolExecutionResult(
            success = scrolled,
            output = buildJsonObject {
                put("success", scrolled)
                put("direction", normalized)
                if (!scrolled) put("error", "Scroll gesture failed or was cancelled.")
            },
            summary = if (scrolled) "Scrolled $normalized" else "Scroll $normalized failed"
        )
    }

    private suspend fun globalAction(action: String): ToolExecutionResult {
        val normalized = action.trim().uppercase()
        if (normalized !in VALID_GLOBAL_ACTIONS) {
            return errorResult(
                "Invalid global action \"$action\". Use BACK, HOME, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, LOCK_SCREEN, or POWER_DIALOG."
            )
        }

        val service = JarvisAccessibilityService.current
        if (service != null) {
            val prevEvent = service.lastEventTimeMs
            val executed = service.pressGlobal(normalized)
            if (executed) waitForUiSettle(service, prevEvent)
            return ToolExecutionResult(
                success = executed,
                output = buildJsonObject {
                    put("success", executed)
                    put("action", normalized)
                    put("method", "accessibility")
                    if (!executed) put("error", "System rejected global action $normalized.")
                },
                summary = if (executed) "Action: $normalized" else "Global action $normalized failed"
            )
        }

        val shizukuFallbackCmd = when (normalized) {
            "LOCK_SCREEN" -> "input keyevent 223"
            "POWER_DIALOG" -> "input keyevent --longpress 26"
            else -> null
        } ?: return accessibilityDisabledError()

        val shellOut = shizukuManager.executeShell(shizukuFallbackCmd)
        if (shellOut.startsWith("ERROR")) {
            return ToolExecutionResult(
                success = false,
                output = buildJsonObject {
                    put("success", false)
                    put("action", normalized)
                    put(
                        "error",
                        "Accessibility Service is disabled and Shizuku is unavailable ($shellOut). Enable JarvisAgent UI Control in Accessibility Settings or start Shizuku via PC USB debugging."
                    )
                    put("adbStartCommand", ShizukuManager.SHIZUKU_START_COMMAND)
                },
                summary = "Enable Accessibility or Shizuku for $normalized"
            )
        }

        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("action", normalized)
                put("method", "shizuku")
                put("output", shellOut)
            },
            summary = "Action: $normalized (Shizuku)"
        )
    }

    private fun setAlarm(hour: Int, minute: Int, label: String): ToolExecutionResult {
        if (hour !in 0..23 || minute !in 0..59) {
            return errorResult("Invalid alarm time ($hour:$minute). Hour must be 0..23 and minute 0..59.")
        }

        val formattedTime = "%02d:%02d".format(hour, minute)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        if (intent.resolveActivity(context.packageManager) == null) {
            return errorResult("No clock app available on this device to handle SET_ALARM.")
        }

        return try {
            context.startActivity(intent)
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("time", formattedTime)
                    put("label", label)
                },
                summary = "Alarm set for $formattedTime ($label)"
            )
        } catch (e: Exception) {
            errorResult("Failed to set alarm: ${e.message}")
        }
    }

    private fun toggleFlashlight(enabled: Boolean): ToolExecutionResult {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return try {
            val backFlashCamera = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val isBack = chars.get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
                hasFlash && isBack
            }
            val anyFlashCamera = backFlashCamera ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (anyFlashCamera == null) {
                return errorResult("No camera flash hardware available on this device.")
            }

            cameraManager.setTorchMode(anyFlashCamera, enabled)
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("enabled", enabled)
                },
                summary = "Flashlight ${if (enabled) "ON" else "OFF"}"
            )
        } catch (e: Exception) {
            errorResult("Failed to toggle flashlight: ${e.message}")
        }
    }

    private suspend fun setPrivateDns(mode: String, hostname: String?): ToolExecutionResult {
        val normalizedMode = mode.trim().lowercase()
        if (normalizedMode !in VALID_DNS_MODES) {
            return errorResult("Invalid private DNS mode \"$mode\". Use off, opportunistic, or hostname.")
        }

        val cleanHost = hostname?.trim().orEmpty()
        if (normalizedMode == "hostname") {
            if (cleanHost.isEmpty()) {
                return errorResult("Parameter 'hostname' is required when mode is 'hostname'.")
            }
            if (!HOSTNAME_REGEX.matches(cleanHost)) {
                return errorResult("Invalid DNS hostname \"$cleanHost\". Only letters, digits, dots, and hyphens are allowed.")
            }
        }

        val fallback = "Offer to open Settings > Network & internet > Private DNS using AccessibilityService, or ask the user to restart Shizuku via PC USB debugging."

        if (normalizedMode == "hostname") {
            val hostOut = shizukuManager.executeShell("settings put global private_dns_specifier $cleanHost")
            if (hostOut.startsWith("ERROR")) {
                return shizukuErrorResult(hostOut, fallback)
            }
        }

        val modeOut = shizukuManager.executeShell("settings put global private_dns_mode $normalizedMode")
        if (modeOut.startsWith("ERROR")) {
            return shizukuErrorResult(modeOut, fallback)
        }

        val label = if (normalizedMode == "hostname") "hostname ($cleanHost)" else normalizedMode
        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("mode", normalizedMode)
                if (normalizedMode == "hostname") put("hostname", cleanHost)
                put("output", modeOut)
            },
            summary = "Private DNS -> $label"
        )
    }

    private suspend fun toggleWifi(enabled: Boolean): ToolExecutionResult {
        val verb = if (enabled) "enable" else "disable"
        val out = shizukuManager.executeShell("svc wifi $verb")
        if (out.startsWith("ERROR")) {
            return shizukuErrorResult(
                rawError = out,
                fallbackHint = "Tell the user Shizuku is unavailable, or offer to toggle Wi-Fi via Quick Settings / Settings using AccessibilityService."
            )
        }
        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("enabled", enabled)
                put("output", out)
            },
            summary = "Wi-Fi ${if (enabled) "ON" else "OFF"}"
        )
    }

    private suspend fun toggleBluetooth(enabled: Boolean): ToolExecutionResult {
        val verb = if (enabled) "enable" else "disable"
        val out = shizukuManager.executeShell("svc bluetooth $verb")
        if (out.startsWith("ERROR")) {
            return shizukuErrorResult(
                rawError = out,
                fallbackHint = "Tell the user Shizuku is unavailable, or offer to toggle Bluetooth via Quick Settings / Settings using AccessibilityService."
            )
        }
        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("enabled", enabled)
                put("output", out)
            },
            summary = "Bluetooth ${if (enabled) "ON" else "OFF"}"
        )
    }

    private suspend fun runShellCommand(command: String): ToolExecutionResult {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) {
            return errorResult("Shell command cannot be empty.")
        }

        val blockedReason = findDestructivePattern(trimmed)
        if (blockedReason != null) {
            return ToolExecutionResult(
                success = false,
                output = buildJsonObject {
                    put("success", false)
                    put("blocked", true)
                    put("error", "Command blocked by safety guard ($blockedReason).")
                },
                summary = "Blocked: $blockedReason"
            )
        }

        val out = shizukuManager.executeShell(trimmed)
        if (out.startsWith("ERROR")) {
            return shizukuErrorResult(
                rawError = out,
                fallbackHint = "If Shizuku is offline, explain that it stops after a reboot and needs to be started via Windows PC USB debugging."
            )
        }

        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("command", trimmed)
                put("output", out)
            },
            summary = "Shell: ${trimmed.take(36)}"
        )
    }

    private fun findDestructivePattern(command: String): String? {
        for ((pattern, reason) in BLOCKED_SHELL_PATTERNS) {
            if (pattern.containsMatchIn(command)) return reason
        }
        return null
    }

    private fun shizukuErrorResult(rawError: String, fallbackHint: String): ToolExecutionResult {
        val status = when {
            rawError.contains("[SHIZUKU_OFFLINE]") -> "offline"
            rawError.contains("[SHIZUKU_UNAUTHORIZED]") -> "unauthorized"
            rawError.contains("[TIMEOUT]") -> "timeout"
            else -> "error"
        }
        val summary = when (status) {
            "offline" -> "Shizuku offline (restart via PC ADB)"
            "unauthorized" -> "Shizuku permission needed"
            "timeout" -> "Shizuku command timed out"
            else -> rawError.take(80)
        }
        return ToolExecutionResult(
            success = false,
            output = buildJsonObject {
                put("success", false)
                put("shizukuStatus", status)
                put("error", rawError)
                if (status == "offline") {
                    put("adbStartCommand", ShizukuManager.SHIZUKU_START_COMMAND)
                }
                put("fallbackHint", fallbackHint)
            },
            summary = summary
        )
    }

    private suspend fun waitForPackageChange(previousPkg: String, expectedPkg: String) {
        val service = JarvisAccessibilityService.current ?: return
        val deadline = System.currentTimeMillis() + MAX_LAUNCH_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            val currentPkg = service.lastPackageName
            if (currentPkg == expectedPkg || (currentPkg.isNotBlank() && currentPkg != previousPkg)) {
                return
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    private suspend fun waitForUiSettle(service: JarvisAccessibilityService, previousEventMs: Long) {
        val deadline = System.currentTimeMillis() + MAX_UI_SETTLE_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            if (service.lastEventTimeMs > previousEventMs) {
                return
            }
            delay(POLL_INTERVAL_MS)
        }
    }

    private fun accessibilityDisabledError(): ToolExecutionResult =
        errorResult(
            "JarvisAgent Accessibility Service is not enabled. Ask the user to tap Settings and enable JarvisAgent UI Control."
        )

    private fun missingArg(argName: String): ToolExecutionResult =
        errorResult("Missing required parameter: $argName")

    private fun errorResult(message: String): ToolExecutionResult =
        ToolExecutionResult(
            success = false,
            output = buildJsonObject {
                put("success", false)
                put("error", message)
            },
            summary = message.take(80)
        )

    private fun JsonObject.stringArg(key: String): String? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return primitive.content.takeIf { it.isNotBlank() || primitive.isString }
    }

    private fun JsonObject.intArg(key: String): Int? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return primitive.intOrNull
            ?: primitive.content.toDoubleOrNull()?.toInt()
    }

    private fun JsonObject.booleanArg(key: String): Boolean? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return primitive.booleanOrNull
            ?: primitive.jsonPrimitive.content.lowercase().toBooleanStrictOrNull()
    }

    private data class AppCandidate(
        val label: String,
        val packageName: String,
        val score: Int
    )

    companion object {
        private val VALID_DIRECTIONS = setOf("up", "down", "left", "right")
        private val VALID_DNS_MODES = setOf("off", "opportunistic", "hostname")
        private val VALID_GLOBAL_ACTIONS = setOf(
            "BACK",
            "HOME",
            "RECENTS",
            "NOTIFICATIONS",
            "QUICK_SETTINGS",
            "LOCK_SCREEN",
            "POWER_DIALOG"
        )
        private val HOSTNAME_REGEX = Regex("^[a-zA-Z0-9.-]+$")
        private val BLOCKED_SHELL_PATTERNS = listOf(
            Regex("\\brm\\s+(-[a-zA-Z]*r[a-zA-Z]*|-r\\s+-f|-f\\s+-r)", RegexOption.IGNORE_CASE) to "recursive rm",
            Regex("\\bpm\\s+uninstall\\b", RegexOption.IGNORE_CASE) to "pm uninstall",
            Regex("\\bcmd\\s+package\\s+uninstall\\b", RegexOption.IGNORE_CASE) to "package uninstall",
            Regex("\\bpm\\s+clear\\b", RegexOption.IGNORE_CASE) to "pm clear",
            Regex("\\bformat\\b", RegexOption.IGNORE_CASE) to "format",
            Regex("\\bmkfs(\\.[a-z0-9]+)?\\b", RegexOption.IGNORE_CASE) to "mkfs",
            Regex("\\bdd\\s+if=", RegexOption.IGNORE_CASE) to "dd raw write",
            Regex("\\bwipe\\b", RegexOption.IGNORE_CASE) to "wipe",
            Regex("\\bfactory_reset\\b|\\bmaster_clear\\b", RegexOption.IGNORE_CASE) to "factory reset",
            Regex("\\bfastboot\\b", RegexOption.IGNORE_CASE) to "fastboot",
            Regex(":\\(\\)\\s*\\{") to "fork bomb"
        )
        private const val POLL_INTERVAL_MS = 40L
        private const val MAX_LAUNCH_WAIT_MS = 600L
        private const val MAX_UI_SETTLE_WAIT_MS = 220L
        private const val UI_SETTLE_SHORT_MS = 50L
    }
}
