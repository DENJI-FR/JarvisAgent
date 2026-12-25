package com.jarvis.agent.agent

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.jarvis.agent.BuildConfig
import com.jarvis.agent.glyph.GlyphActionResult
import com.jarvis.agent.glyph.GlyphController
import com.jarvis.agent.protocols.StarkProtocol
import com.jarvis.agent.protocols.StarkProtocols
import com.jarvis.agent.service.JarvisAccessibilityService
import com.jarvis.agent.service.JarvisNotificationListener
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
import kotlinx.serialization.json.putJsonObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class ToolExecutionResult(
    val success: Boolean,
    val output: JsonObject,
    val summary: String,
    val silent: Boolean = false,
    val copyableText: String? = null
)

class ToolExecutor(
    private val context: Context,
    private val shizukuManager: ShizukuManager = ShizukuManager.getInstance(context),
    private val glyphController: GlyphController = GlyphController.getInstance(context),
    val starkProtocols: StarkProtocols = StarkProtocols(context, shizukuManager, glyphController),
    private val userMemoryStore: com.jarvis.agent.memory.UserMemoryStore = com.jarvis.agent.memory.UserMemoryStore.getInstance(context),
    var screenVisionAnalyzer: (suspend (jpegBase64: String, question: String) -> Result<String>)? = null
) {

    private val json = Json { encodeDefaults = false }

    suspend fun execute(name: String, args: JsonObject): ToolExecutionResult {
        return when (name) {
            "open_app" -> {
                val appName = args.stringArg("app_name") ?: return missingArg("app_name")
                openApp(appName)
            }

            "get_screen_elements" -> getScreenElements()

            "click_element" -> {
                val text = args.stringArg("text") ?: return missingArg("text")
                clickElement(text)
            }

            "tap_coordinates" -> {
                val x = args.intArg("x") ?: return missingArg("x")
                val y = args.intArg("y") ?: return missingArg("y")
                tapCoordinates(x, y)
            }

            "type_text" -> {
                val text = args.stringArg("text") ?: return missingArg("text")
                typeText(text)
            }

            "save_user_memory" -> {
                val key = args.stringArg("key") ?: return missingArg("key")
                val value = args.stringArg("value") ?: return missingArg("value")
                val saved = userMemoryStore.save(key, value)
                ToolExecutionResult(
                    success = saved,
                    output = buildJsonObject {
                        put("success", saved)
                        put("key", key)
                        put("value", value)
                    },
                    summary = if (saved) "Remembered $key = $value" else "Could not save memory"
                )
            }

            "delete_user_memory" -> {
                val key = args.stringArg("key") ?: return missingArg("key")
                val deleted = userMemoryStore.delete(key)
                ToolExecutionResult(
                    success = deleted,
                    output = buildJsonObject {
                        put("success", deleted)
                        put("key", key)
                        if (!deleted) put("error", "No saved memory found for key '$key'.")
                    },
                    summary = if (deleted) "Forgot '$key'" else "Memory '$key' not found"
                )
            }

            "scroll_screen" -> {
                val direction = args.stringArg("direction") ?: return missingArg("direction")
                scrollScreen(direction)
            }

            "global_action" -> {
                val action = args.stringArg("action") ?: return missingArg("action")
                globalAction(action)
            }

            "count_contacts" -> countContacts()

            "search_contacts" -> {
                val query = args.stringArg("name") ?: return missingArg("name")
                searchContacts(query)
            }

            "dial_number" -> {
                val target = args.stringArg("name_or_number") ?: return missingArg("name_or_number")
                dialNumber(target)
            }

            "get_battery_status" -> getBatteryStatus()

            "get_device_info" -> getDeviceInfo()

            "set_volume" -> {
                val stream = args.stringArg("stream") ?: "media"
                val levelPercent = args.intArg("level_percent") ?: return missingArg("level_percent")
                setVolume(stream, levelPercent)
            }

            "control_media" -> {
                val action = args.stringArg("action") ?: return missingArg("action")
                controlMedia(action)
            }

            "set_timer" -> {
                val seconds = args.intArg("seconds") ?: return missingArg("seconds")
                val label = args.stringArg("label").orEmpty().ifBlank { "Jarvis Timer" }
                setTimer(seconds, label)
            }

            "set_alarm" -> {
                val hour = args.intArg("hour") ?: return missingArg("hour")
                val minute = args.intArg("minute") ?: return missingArg("minute")
                val label = args.stringArg("label").orEmpty().ifBlank { "Jarvis Alarm" }
                setAlarm(hour, minute, label)
            }

            "toggle_flashlight" -> {
                val enabled = args.booleanArg("enabled") ?: return missingArg("enabled")
                toggleFlashlight(enabled)
            }

            "search_web" -> {
                val query = args.stringArg("query") ?: return missingArg("query")
                searchWeb(query)
            }

            "open_youtube_search" -> {
                val query = args.stringArg("query") ?: return missingArg("query")
                openYouTubeSearch(query)
            }

            "compose_whatsapp" -> {
                val target = args.stringArg("phone_or_name") ?: return missingArg("phone_or_name")
                val message = args.stringArg("message").orEmpty()
                composeWhatsApp(target, message)
            }

            "send_email_draft" -> {
                val to = args.stringArg("to").orEmpty()
                val subject = args.stringArg("subject").orEmpty()
                val body = args.stringArg("body").orEmpty()
                sendEmailDraft(to, subject, body)
            }

            "open_settings_page" -> {
                val page = args.stringArg("page") ?: return missingArg("page")
                openSettingsPage(page)
            }

            "set_glyph_light" -> {
                val state = args.stringArg("state") ?: return missingArg("state")
                val brightness = args.intArg("brightness")
                glyphResult(glyphController.setLightState(state, brightness))
            }

            "set_glyph_pattern" -> {
                val pattern = args.stringArg("pattern") ?: return missingArg("pattern")
                glyphResult(glyphController.setPattern(pattern))
            }

            "show_battery_on_glyph" -> glyphResult(glyphController.showBatteryOnGlyph())

            "capture_and_analyze_screen" -> {
                val question = args.stringArg("question").orEmpty()
                    .ifBlank { "Describe what is currently visible on my screen concisely." }
                captureAndAnalyzeScreen(question)
            }

            "read_notifications" -> {
                val filter = args.stringArg("app_or_sender")
                readNotifications(filter)
            }

            "reply_notification" -> {
                val sender = args.stringArg("sender") ?: return missingArg("sender")
                val replyText = args.stringArg("reply_text") ?: return missingArg("reply_text")
                replyNotification(sender, replyText)
            }

            "execute_stark_protocol" -> {
                val rawProtocol = args.stringArg("protocol") ?: return missingArg("protocol")
                val protocol = StarkProtocol.fromId(rawProtocol)
                    ?: return errorResult("Unknown protocol \"$rawProtocol\". Use house_party, clean_slate, barn_door, or veronica.")
                val res = starkProtocols.execute(protocol)
                ToolExecutionResult(
                    success = res.success,
                    output = res.jsonOutput,
                    summary = res.protocol.title,
                    silent = res.silent
                )
            }

            "set_private_dns" -> {
                val mode = args.stringArg("mode") ?: return missingArg("mode")
                val hostname = args.stringArg("hostname")
                setPrivateDns(mode, hostname)
            }

            "toggle_wifi" -> {
                val enabled = args.booleanArg("enabled") ?: return missingArg("enabled")
                toggleWifi(enabled)
            }

            "toggle_bluetooth" -> {
                val enabled = args.booleanArg("enabled") ?: return missingArg("enabled")
                toggleBluetooth(enabled)
            }

            "run_shell_command" -> {
                val command = args.stringArg("command") ?: return missingArg("command")
                runShellCommand(command)
            }

            else -> errorResult("Unknown tool: $name")
        }
    }

    /** Returns the current stream volume percentage (0..100) for relative local adjustments. */
    fun getVolumePercent(stream: String): Int {
        val streamType = resolveAudioStream(stream) ?: AudioManager.STREAM_MUSIC
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audioManager.getStreamMaxVolume(streamType).coerceAtLeast(1)
        val current = audioManager.getStreamVolume(streamType)
        return ((current * 100f) / max).roundToInt().coerceIn(0, 100)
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

        val best = candidates.filter { it.score > 0 }.maxByOrNull { it.score }
        if (best == null) {
            val sampleApps = candidates.map { it.label }.distinct().sorted().take(20)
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
        val service = JarvisAccessibilityService.current ?: return accessibilityDisabledError()
        val elements: List<ScreenElement> = service.getScreenElements()
        val (width, height) = service.getScreenSize()
        val elementsJson = json.encodeToJsonElement(elements)

        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("packageName", service.lastPackageName)
                put("screenWidth", width)
                put("screenHeight", height)
                put("elementCount", elements.size)
                put("elements", elementsJson)
            },
            summary = "Captured ${elements.size} UI elements (${width}x${height})"
        )
    }

    private suspend fun clickElement(text: String): ToolExecutionResult {
        val service = JarvisAccessibilityService.current ?: return accessibilityDisabledError()
        val prevEvent = service.lastEventTimeMs
        val clicked = service.clickNodeByText(text)
        if (clicked) waitForUiSettle(service, prevEvent)
        return ToolExecutionResult(
            success = clicked,
            output = buildJsonObject {
                put("success", clicked)
                put("query", text)
                if (!clicked) put("error", "No matching clickable element found for \"$text\".")
            },
            summary = if (clicked) "Clicked \"$text\"" else "Could not find \"$text\""
        )
    }

    private suspend fun tapCoordinates(x: Int, y: Int): ToolExecutionResult {
        val service = JarvisAccessibilityService.current ?: return accessibilityDisabledError()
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
        val service = JarvisAccessibilityService.current ?: return accessibilityDisabledError()
        // Never hijack JarvisAgent's own input box — draft cleanly with a one-tap Copy button.
        if (service.lastPackageName.equals(context.packageName, ignoreCase = true)) {
            return ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("drafted_in_chat", true)
                    put("text", text)
                    put("note", "User is currently inside JarvisAgent; do not type into Jarvis chat box. Present the drafted text clearly so they can tap Copy.")
                },
                summary = "Drafted text in chat (ready to copy)",
                copyableText = text
            )
        }

        val typed = service.typeTextIntoFocusedField(text)
        if (typed) delay(UI_SETTLE_SHORT_MS)
        return ToolExecutionResult(
            success = typed,
            output = buildJsonObject {
                put("success", typed)
                put("text", text)
                if (!typed) {
                    put("copied_fallback_failed", true)
                    put("error", "No editable text field found or paste failed. Present the text so the user can tap Copy.")
                }
            },
            summary = if (typed) "Typed \"${text.take(32)}\"" else "Couldn't type — ready to copy",
            copyableText = if (!typed) text else null
        )
    }

    private suspend fun scrollScreen(direction: String): ToolExecutionResult {
        val service = JarvisAccessibilityService.current ?: return accessibilityDisabledError()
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
        val rawUpper = action.trim().uppercase()
        val normalized = when (rawUpper) {
            "GLOBAL_ACTION_LOCK_SCREEN", "LOCKDOWN", "LOCK_PHONE", "SCREEN_OFF" -> "LOCK_SCREEN"
            else -> rawUpper
        }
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
                        "Enable JarvisAgent UI Control in Accessibility Settings to run $normalized (Shizuku optional fallback is not active)."
                    )
                },
                summary = "Enable Accessibility for $normalized"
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

    // ---- Contacts & Calling (standard Android APIs, no Shizuku needed) ----

    private fun countContacts(): ToolExecutionResult {
        if (!hasContactsPermission()) return contactsPermissionError()

        return try {
            val uniqueContactIds = mutableSetOf<Long>()
            val uniqueNumbers = mutableSetOf<String>()
            var phoneEntries = 0
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val numCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    phoneEntries++
                    if (idCol >= 0) uniqueContactIds.add(cursor.getLong(idCol))
                    if (numCol >= 0) {
                        val norm = normalizeDigits(cursor.getString(numCol).orEmpty())
                        if (norm.isNotEmpty()) uniqueNumbers.add(norm)
                    }
                }
            } ?: return errorResult("Unable to access the contacts provider.")

            val totalContacts = uniqueContactIds.size
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("contactCount", totalContacts)
                    put("uniquePhoneNumbers", uniqueNumbers.size)
                    put("phoneEntries", phoneEntries)
                    put("source", "ContactsContract")
                },
                summary = "$totalContacts contacts with phone numbers"
            )
        } catch (e: SecurityException) {
            contactsPermissionError()
        } catch (e: Exception) {
            errorResult("Failed to count contacts: ${e.message}")
        }
    }

    private fun searchContacts(query: String): ToolExecutionResult {
        if (!hasContactsPermission()) return contactsPermissionError()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return errorResult("Contact search query cannot be empty.")

        return try {
            val matches = queryContactsInternal(trimmed, limit = MAX_CONTACT_RESULTS)
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("query", trimmed)
                    put("count", matches.size)
                    putJsonArray("matches") {
                        matches.forEach { contact ->
                            add(buildJsonObject {
                                put("name", contact.name)
                                put("number", contact.number)
                                put("type", contact.typeLabel)
                            })
                        }
                    }
                },
                summary = "Found ${matches.size} contact(s) for \"$trimmed\""
            )
        } catch (e: SecurityException) {
            contactsPermissionError()
        } catch (e: Exception) {
            errorResult("Failed to search contacts: ${e.message}")
        }
    }

    private fun dialNumber(nameOrNumber: String): ToolExecutionResult {
        val raw = nameOrNumber.trim()
        if (raw.isEmpty()) return errorResult("Provide a contact name or phone number to dial.")

        var displayLabel = raw
        val numberToDial: String

        if (looksLikePhoneNumber(raw)) {
            numberToDial = raw.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        } else {
            if (!hasContactsPermission()) {
                return errorResult(
                    "Contacts permission isn't granted yet, so I can't look up \"$raw\". Tap Setup in the top bar to grant READ_CONTACTS or share the phone number."
                )
            }
            val matches = try {
                queryContactsInternal(raw, limit = 10)
            } catch (e: SecurityException) {
                return contactsPermissionError()
            }
            val resolved = pickBestContact(raw, matches)
            if (resolved == null) {
                return if (matches.isEmpty()) {
                    errorResult("No contact found matching \"$raw\".")
                } else {
                    ToolExecutionResult(
                        success = false,
                        output = buildJsonObject {
                            put("success", false)
                            put("error", "Multiple contacts matched \"$raw\". Ask the user which one to dial.")
                            putJsonArray("matches") {
                                matches.take(5).forEach { c ->
                                    add(buildJsonObject {
                                        put("name", c.name)
                                        put("number", c.number)
                                        put("type", c.typeLabel)
                                    })
                                }
                            }
                        },
                        summary = "Multiple matches for \"$raw\""
                    )
                }
            }
            displayLabel = resolved.name
            numberToDial = resolved.number.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        }

        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(numberToDial)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("name", displayLabel)
                    put("number", numberToDial)
                },
                summary = "Dialer opened for $displayLabel"
            )
        } catch (e: Exception) {
            errorResult("Couldn't open dialer: ${e.message}")
        }
    }

    // ---- Device Status (standard Android APIs) ----

    private fun getBatteryStatus(): ToolExecutionResult {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val levelRaw = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scaleRaw = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (levelRaw >= 0 && scaleRaw > 0) {
            ((levelRaw * 100f) / scaleRaw).roundToInt().coerceIn(0, 100)
        } else {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        }

        val statusCode = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val statusLabel = when (statusCode) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
            BatteryManager.BATTERY_STATUS_FULL -> "full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not_charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
            else -> "unknown"
        }

        val pluggedCode = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val pluggedLabel = when (pluggedCode) {
            BatteryManager.BATTERY_PLUGGED_AC -> "ac"
            BatteryManager.BATTERY_PLUGGED_USB -> "usb"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
            0 -> "unplugged"
            else -> "other"
        }

        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        val tempC = if (tempTenths > 0) tempTenths / 10.0 else null

        val healthCode = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) ?: -1
        val healthLabel = when (healthCode) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over_voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "cold"
            else -> "unknown"
        }

        val isCharging = statusCode == BatteryManager.BATTERY_STATUS_CHARGING ||
            statusCode == BatteryManager.BATTERY_STATUS_FULL

        val summary = buildString {
            append("$pct%")
            if (isCharging) append(" ($statusLabel via $pluggedLabel)") else append(" (discharging)")
            if (tempC != null) append(", ${"%.1f".format(Locale.US, tempC)}°C")
        }

        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("percentage", pct)
                put("isCharging", isCharging)
                put("status", statusLabel)
                put("plugged", pluggedLabel)
                if (tempC != null) put("temperatureCelsius", tempC)
                put("health", healthLabel)
            },
            summary = summary
        )
    }

    private fun getDeviceInfo(): ToolExecutionResult {
        val statFs = StatFs(Environment.getDataDirectory().path)
        val availStorageGb = statFs.availableBytes / BYTES_PER_GB
        val totalStorageGb = statFs.totalBytes / BYTES_PER_GB

        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        val availRamGb = memInfo.availMem / BYTES_PER_GB
        val totalRamGb = memInfo.totalMem / BYTES_PER_GB

        val model = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
        val freeStorageStr = "%.1f".format(Locale.US, availStorageGb)
        val totalStorageStr = "%.1f".format(Locale.US, totalStorageGb)

        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("device", model)
                put("manufacturer", Build.MANUFACTURER)
                put("model", Build.MODEL)
                put("androidVersion", Build.VERSION.RELEASE)
                put("sdkInt", Build.VERSION.SDK_INT)
                put("securityPatch", Build.VERSION.SECURITY_PATCH)
                put("availableStorageGb", freeStorageStr)
                put("totalStorageGb", totalStorageStr)
                put("availableRamGb", "%.1f".format(Locale.US, availRamGb))
                put("totalRamGb", "%.1f".format(Locale.US, totalRamGb))
                put("jarvisVersion", BuildConfig.VERSION_NAME)
            },
            summary = "$model · Android ${Build.VERSION.RELEASE} · ${freeStorageStr} GB free"
        )
    }

    // ---- Media, Volume & Timers (standard Android APIs) ----

    private fun setVolume(stream: String, levelPercent: Int): ToolExecutionResult {
        val streamType = resolveAudioStream(stream)
            ?: return errorResult("Unknown volume stream \"$stream\". Use media, ring, alarm, or notification.")
        val clampedPct = levelPercent.coerceIn(0, 100)
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audioManager.getStreamMaxVolume(streamType).coerceAtLeast(1)
        val targetIndex = ((max * clampedPct) / 100f).roundToInt().coerceIn(0, max)
        val streamLabel = streamDisplayName(streamType)

        return try {
            audioManager.setStreamVolume(streamType, targetIndex, AudioManager.FLAG_SHOW_UI)
            val actualPct = ((targetIndex * 100f) / max).roundToInt()
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("stream", streamLabel)
                    put("levelPercent", actualPct)
                    put("step", targetIndex)
                    put("maxSteps", max)
                },
                summary = "${streamLabel.replaceFirstChar { it.uppercase() }} volume -> $actualPct%"
            )
        } catch (e: SecurityException) {
            errorResult("System blocked changing $streamLabel volume (check Do Not Disturb settings).")
        } catch (e: Exception) {
            errorResult("Failed to set $streamLabel volume: ${e.message}")
        }
    }

    private fun controlMedia(action: String): ToolExecutionResult {
        val normalized = action.trim().lowercase()
        val keyCode = when (normalized) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "play_pause", "toggle", "resume" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev", "back" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return errorResult(
                "Invalid media action \"$action\". Use play, pause, play_pause, next, previous, or stop."
            )
        }

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val now = SystemClock.uptimeMillis()
        return try {
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("action", normalized)
                },
                summary = "Media: $normalized"
            )
        } catch (e: Exception) {
            errorResult("Couldn't dispatch media key \"$normalized\": ${e.message}")
        }
    }

    private fun setTimer(seconds: Int, label: String): ToolExecutionResult {
        if (seconds !in 1..86_400) {
            return errorResult("Timer length must be between 1 and 86400 seconds (24 hours).")
        }
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            return errorResult("No clock app available on this device to handle SET_TIMER.")
        }
        val formatted = formatDuration(seconds)
        return try {
            context.startActivity(intent)
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("seconds", seconds)
                    put("formatted", formatted)
                    put("label", label)
                },
                summary = "Timer set for $formatted ($label)"
            )
        } catch (e: Exception) {
            errorResult("Failed to set timer: ${e.message}")
        }
    }

    private fun setAlarm(hour: Int, minute: Int, label: String): ToolExecutionResult {
        if (hour !in 0..23 || minute !in 0..59) {
            return errorResult("Invalid alarm time ($hour:$minute). Hour must be 0..23 and minute 0..59.")
        }
        val formattedTime = "%02d:%02d".format(Locale.US, hour, minute)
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
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }
            val anyFlashCamera = backFlashCamera ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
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

    // ---- Quick Intents & Productivity ----

    private fun searchWeb(query: String): ToolExecutionResult {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return errorResult("Search query cannot be empty.")
        val url = "https://www.google.com/search?q=${Uri.encode(trimmed)}"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("query", trimmed)
                    put("url", url)
                },
                summary = "Searched web: ${trimmed.take(32)}"
            )
        } catch (e: Exception) {
            errorResult("No browser available to open web search: ${e.message}")
        }
    }

    private fun openYouTubeSearch(query: String): ToolExecutionResult {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return errorResult("YouTube search query cannot be empty.")
        val url = "https://www.youtube.com/results?search_query=${Uri.encode(trimmed)}"
        val pm = context.packageManager

        val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage(YOUTUBE_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val finalIntent = if (appIntent.resolveActivity(pm) != null) {
            appIntent
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return try {
            context.startActivity(finalIntent)
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("query", trimmed)
                    put("openedInApp", finalIntent.`package` == YOUTUBE_PACKAGE)
                },
                summary = "YouTube search: ${trimmed.take(32)}"
            )
        } catch (e: Exception) {
            errorResult("Couldn't open YouTube search: ${e.message}")
        }
    }

    private fun composeWhatsApp(phoneOrName: String, message: String): ToolExecutionResult {
        val raw = phoneOrName.trim()
        if (raw.isEmpty()) return errorResult("Provide a contact name or phone number for WhatsApp.")

        var displayLabel = raw
        val rawNumber: String
        if (looksLikePhoneNumber(raw)) {
            rawNumber = raw
        } else {
            if (!hasContactsPermission()) {
                return errorResult(
                    "Contacts permission isn't granted yet, so I can't look up \"$raw\". Tap Setup in the top bar or provide the phone number."
                )
            }
            val matches = try {
                queryContactsInternal(raw, limit = 10)
            } catch (e: SecurityException) {
                return contactsPermissionError()
            }
            val resolved = pickBestContact(raw, matches)
            if (resolved == null) {
                return if (matches.isEmpty()) {
                    errorResult("No contact found matching \"$raw\" for WhatsApp.")
                } else {
                    ToolExecutionResult(
                        success = false,
                        output = buildJsonObject {
                            put("success", false)
                            put("error", "Multiple contacts matched \"$raw\". Ask the user which one to message.")
                            putJsonArray("matches") {
                                matches.take(5).forEach { c ->
                                    add(buildJsonObject {
                                        put("name", c.name)
                                        put("number", c.number)
                                    })
                                }
                            }
                        },
                        summary = "Multiple WhatsApp matches for \"$raw\""
                    )
                }
            }
            displayLabel = resolved.name
            rawNumber = resolved.number
        }

        val waDigits = formatWhatsAppNumber(rawNumber)
        if (waDigits.isEmpty()) return errorResult("Invalid phone number \"$rawNumber\" for WhatsApp.")

        val url = if (message.isBlank()) {
            "https://wa.me/$waDigits"
        } else {
            "https://wa.me/$waDigits?text=${Uri.encode(message)}"
        }

        val pm = context.packageManager
        val intent = listOf(WHATSAPP_PACKAGE, WHATSAPP_BUSINESS_PACKAGE)
            .map { pkg ->
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    setPackage(pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            .firstOrNull { it.resolveActivity(pm) != null }
            ?: Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

        return try {
            context.startActivity(intent)
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("recipient", displayLabel)
                    put("number", waDigits)
                    put("message", message)
                },
                summary = "WhatsApp draft for $displayLabel"
            )
        } catch (e: Exception) {
            errorResult("Couldn't open WhatsApp: ${e.message}")
        }
    }

    private fun sendEmailDraft(to: String, subject: String, body: String): ToolExecutionResult {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
            if (to.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(to.trim()))
            if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
            if (body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            ToolExecutionResult(
                success = true,
                output = buildJsonObject {
                    put("success", true)
                    put("to", to.trim())
                    put("subject", subject)
                },
                summary = if (to.isNotBlank()) "Email draft to ${to.trim()}" else "Email draft opened"
            )
        } catch (e: Exception) {
            errorResult("No email app available to compose a draft: ${e.message}")
        }
    }

    private fun openSettingsPage(page: String): ToolExecutionResult {
        val normalized = page.trim().lowercase()
        val (primaryAction, label, fallbackAction) = resolveSettingsAction(normalized)
        val candidates = listOfNotNull(primaryAction, fallbackAction, Settings.ACTION_SETTINGS).distinct()

        var lastError: Exception? = null
        for (action in candidates) {
            try {
                val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                context.startActivity(intent)
                val usedLabel = if (action == primaryAction) label else "Settings"
                return ToolExecutionResult(
                    success = true,
                    output = buildJsonObject {
                        put("success", true)
                        put("page", normalized)
                        put("label", usedLabel)
                        put("action", action)
                    },
                    summary = "Opened $usedLabel"
                )
            } catch (e: Exception) {
                lastError = e
            }
        }
        return errorResult("Couldn't open Android Settings: ${lastError?.message}")
    }

    // ---- Optional Shizuku Power-User Tools (auto-fallback to Settings panels) ----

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

        if (normalizedMode == "hostname") {
            val hostOut = shizukuManager.executeShell("settings put global private_dns_specifier $cleanHost")
            if (hostOut.startsWith("ERROR")) {
                return settingsFallbackIfShizukuUnavailable(
                    rawError = hostOut,
                    page = "private_dns",
                    taskDescription = "Private DNS ($cleanHost)"
                )
            }
        }

        val modeOut = shizukuManager.executeShell("settings put global private_dns_mode $normalizedMode")
        if (modeOut.startsWith("ERROR")) {
            return settingsFallbackIfShizukuUnavailable(
                rawError = modeOut,
                page = "private_dns",
                taskDescription = "Private DNS ($normalizedMode)"
            )
        }

        val label = if (normalizedMode == "hostname") "hostname ($cleanHost)" else normalizedMode
        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("method", "shizuku")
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
            return settingsFallbackIfShizukuUnavailable(
                rawError = out,
                page = "wifi",
                taskDescription = "Wi-Fi ${if (enabled) "ON" else "OFF"}"
            )
        }
        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("method", "shizuku")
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
            return settingsFallbackIfShizukuUnavailable(
                rawError = out,
                page = "bluetooth",
                taskDescription = "Bluetooth ${if (enabled) "ON" else "OFF"}"
            )
        }
        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("method", "shizuku")
                put("enabled", enabled)
                put("output", out)
            },
            summary = "Bluetooth ${if (enabled) "ON" else "OFF"}"
        )
    }

    private suspend fun runShellCommand(command: String): ToolExecutionResult {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return errorResult("Shell command cannot be empty.")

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
                fallbackHint = "Shizuku is optional. Use a native Android API tool if available, or tell the user this specific shell command needs Shizuku enabled."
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

    private fun settingsFallbackIfShizukuUnavailable(
        rawError: String,
        page: String,
        taskDescription: String
    ): ToolExecutionResult {
        val unavailable = rawError.contains("[SHIZUKU_OFFLINE]") ||
            rawError.contains("[SHIZUKU_UNAUTHORIZED]") ||
            rawError.contains("[SHIZUKU_BIND_FAILED]") ||
            rawError.contains("[SHIZUKU_DISCONNECTED]")
        if (!unavailable) {
            return shizukuErrorResult(
                rawError = rawError,
                fallbackHint = "Offer to open the Android Settings panel directly."
            )
        }

        val opened = openSettingsPage(page)
        val panelLabel = opened.output["label"]?.jsonPrimitive?.content ?: "Settings"
        return ToolExecutionResult(
            success = opened.success,
            output = buildJsonObject {
                put("success", opened.success)
                put("method", "settings_panel")
                put("openedSettings", opened.success)
                put("panel", panelLabel)
                put("requestedAction", taskDescription)
                put(
                    "message",
                    "Opened $panelLabel so you can toggle $taskDescription directly (Shizuku is optional for silent toggles)."
                )
            },
            summary = "Opened $panelLabel ($taskDescription)"
        )
    }

    private fun glyphResult(result: GlyphActionResult): ToolExecutionResult = ToolExecutionResult(
        success = result.success,
        output = buildJsonObject {
            put("success", result.success)
            put("supported", result.supported)
            put("pattern", result.pattern)
            if (result.brightness != null) put("brightness", result.brightness)
            if (result.success) put("message", result.message) else put("error", result.message)
        },
        summary = result.message.take(80)
    )

    // ---- Internal Helpers ----

    private fun hasContactsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun contactsPermissionError(): ToolExecutionResult {
        return ToolExecutionResult(
            success = false,
            output = buildJsonObject {
                put("success", false)
                put("permissionRequired", "READ_CONTACTS")
                put(
                    "error",
                    "Contacts permission is not granted yet. Tap Setup in the top bar to allow Contacts access."
                )
            },
            summary = "Grant Contacts permission in Setup"
        )
    }

    private fun queryContactsInternal(query: String, limit: Int): List<ContactMatch> {
        val results = mutableListOf<ContactMatch>()
        val seenKeys = mutableSetOf<String>()
        val pattern = "%$query%"
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} LIKE ? OR " +
            "${ContactsContract.CommonDataKinds.Phone.NUMBER} LIKE ?"

        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            selection,
            arrayOf(pattern, pattern),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} ASC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val nameCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
            val numCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val typeCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)

            while (cursor.moveToNext() && results.size < limit) {
                val id = if (idCol >= 0) cursor.getLong(idCol) else 0L
                val name = if (nameCol >= 0) cursor.getString(nameCol).orEmpty().trim() else ""
                val number = if (numCol >= 0) cursor.getString(numCol).orEmpty().trim() else ""
                if (number.isEmpty()) continue
                val key = "$id:${normalizeDigits(number)}"
                if (!seenKeys.add(key)) continue
                val typeCode = if (typeCol >= 0) cursor.getInt(typeCol) else ContactsContract.CommonDataKinds.Phone.TYPE_OTHER
                val typeLabel = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                    context.resources,
                    typeCode,
                    ""
                ).toString().ifBlank { "Phone" }
                results.add(ContactMatch(id = id, name = name.ifBlank { number }, number = number, typeLabel = typeLabel))
            }
        }
        return results
    }

    private fun pickBestContact(query: String, matches: List<ContactMatch>): ContactMatch? {
        if (matches.isEmpty()) return null
        if (matches.size == 1) return matches.first()
        val distinctIds = matches.map { it.id }.distinct()
        if (distinctIds.size == 1) return matches.first()
        val exact = matches.filter { it.name.equals(query, ignoreCase = true) }
        if (exact.map { it.id }.distinct().size == 1) return exact.first()
        return null
    }

    private fun looksLikePhoneNumber(input: String): Boolean {
        val cleaned = input.replace(Regex("[+\\-()\\s]"), "")
        return cleaned.length >= 3 && cleaned.all { it.isDigit() || it == '*' || it == '#' }
    }

    private fun normalizeDigits(input: String): String = input.filter { it.isDigit() }

    private fun formatWhatsAppNumber(raw: String): String {
        var digits = normalizeDigits(raw)
        if (digits.startsWith("00")) {
            digits = digits.drop(2)
        }
        if (digits.length == 10 && Locale.getDefault().country.equals("IN", ignoreCase = true)) {
            digits = "91$digits"
        }
        return digits
    }

    private fun resolveAudioStream(stream: String): Int? = when (stream.trim().lowercase()) {
        "media", "music", "video" -> AudioManager.STREAM_MUSIC
        "ring", "ringer", "ringtone", "call" -> AudioManager.STREAM_RING
        "alarm", "alarms" -> AudioManager.STREAM_ALARM
        "notification", "notifications", "notif" -> AudioManager.STREAM_NOTIFICATION
        else -> null
    }

    private fun streamDisplayName(streamType: Int): String = when (streamType) {
        AudioManager.STREAM_MUSIC -> "media"
        AudioManager.STREAM_RING -> "ring"
        AudioManager.STREAM_ALARM -> "alarm"
        AudioManager.STREAM_NOTIFICATION -> "notification"
        else -> "media"
    }

    private fun resolveSettingsAction(page: String): Triple<String, String, String?> = when (page) {
        "developer", "developer options", "developer_options", "dev options", "dev_options", "dev" ->
            Triple(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, "Developer Options", null)
        "wifi", "wi-fi" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Triple(Settings.Panel.ACTION_WIFI, "Wi-Fi Panel", Settings.ACTION_WIFI_SETTINGS)
        } else {
            Triple(Settings.ACTION_WIFI_SETTINGS, "Wi-Fi Settings", null)
        }
        "internet", "data", "mobile_data" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Triple(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, "Internet Panel", Settings.ACTION_WIRELESS_SETTINGS)
        } else {
            Triple(Settings.ACTION_WIFI_SETTINGS, "Wi-Fi Settings", null)
        }
        "bluetooth", "bt" ->
            Triple(Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth Settings", null)
        "private_dns", "private dns", "dns", "wireless", "network" ->
            Triple(Settings.ACTION_WIRELESS_SETTINGS, "Network & DNS Settings", null)
        "accessibility", "a11y" ->
            Triple(Settings.ACTION_ACCESSIBILITY_SETTINGS, "Accessibility Settings", null)
        "sound", "audio", "ringtone" ->
            Triple(Settings.ACTION_SOUND_SETTINGS, "Sound Settings", null)
        "volume" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Triple(Settings.Panel.ACTION_VOLUME, "Volume Panel", Settings.ACTION_SOUND_SETTINGS)
        } else {
            Triple(Settings.ACTION_SOUND_SETTINGS, "Sound Settings", null)
        }
        "display", "brightness", "screen" ->
            Triple(Settings.ACTION_DISPLAY_SETTINGS, "Display Settings", null)
        "battery", "battery saver", "battery_saver", "power" ->
            Triple(Settings.ACTION_BATTERY_SAVER_SETTINGS, "Battery Saver Settings", Intent.ACTION_POWER_USAGE_SUMMARY)
        "apps", "applications" ->
            Triple(Settings.ACTION_APPLICATION_SETTINGS, "Apps Settings", null)
        else ->
            Triple(Settings.ACTION_SETTINGS, "Settings", null)
    }

    private fun formatDuration(totalSeconds: Int): String {
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return buildList {
            if (hours > 0) add("${hours}h")
            if (minutes > 0) add("${minutes}m")
            if (seconds > 0 || isEmpty()) add("${seconds}s")
        }.joinToString(" ")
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
            rawError.contains("[SHIZUKU_BIND_FAILED]") -> "bind_failed"
            rawError.contains("[TIMEOUT]") -> "timeout"
            else -> "error"
        }
        val summary = when (status) {
            "offline" -> "Shizuku optional add-on offline"
            "unauthorized" -> "Shizuku permission needed"
            "bind_failed" -> "Shizuku service still binding"
            "timeout" -> "Shizuku command timed out"
            else -> rawError.take(80)
        }
        return ToolExecutionResult(
            success = false,
            output = buildJsonObject {
                put("success", false)
                put("shizukuStatus", status)
                put("error", rawError)
                if (status == "offline") put("adbStartCommand", ShizukuManager.SHIZUKU_START_COMMAND)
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
            if (currentPkg == expectedPkg || (currentPkg.isNotBlank() && currentPkg != previousPkg)) return
            delay(POLL_INTERVAL_MS)
        }
    }

    private suspend fun waitForUiSettle(service: JarvisAccessibilityService, previousEventMs: Long) {
        val deadline = System.currentTimeMillis() + MAX_UI_SETTLE_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            if (service.lastEventTimeMs > previousEventMs) return
            delay(POLL_INTERVAL_MS)
        }
    }

    private suspend fun captureAndAnalyzeScreen(question: String): ToolExecutionResult {
        val service = JarvisAccessibilityService.current
            ?: return accessibilityDisabledError()
        val analyzer = screenVisionAnalyzer
            ?: return errorResult("Screen Vision analyzer is not configured yet.")

        val capture = service.captureScreenJpegBase64(maxWidth = 1080, jpegQuality = 78)
        if (!capture.success || capture.jpegBase64.isNullOrBlank()) {
            return errorResult(capture.error ?: "Unable to capture screen.")
        }

        val analysis = analyzer(capture.jpegBase64, question)
        return analysis.fold(
            onSuccess = { text ->
                ToolExecutionResult(
                    success = true,
                    output = buildJsonObject {
                        put("success", true)
                        put("question", question)
                        put("resolution", "${capture.width}x${capture.height}")
                        put("analysis", text)
                    },
                    summary = "Analyzed screen (${capture.width}x${capture.height})"
                )
            },
            onFailure = { err ->
                errorResult(err.message ?: "Gemini Vision analysis failed.")
            }
        )
    }

    private fun readNotifications(appOrSender: String?): ToolExecutionResult {
        if (!JarvisNotificationListener.isEnabledInSettings(context)) {
            return errorResult(
                "Notification Access is not enabled yet. Enable 'JarvisAgent Notifications' in the HUD or Setup tab to read and reply to messages."
            )
        }

        val items = JarvisNotificationListener.getRecent(appOrSender)
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        return ToolExecutionResult(
            success = true,
            output = buildJsonObject {
                put("success", true)
                put("count", items.size)
                if (!appOrSender.isNullOrBlank()) put("filter", appOrSender)
                putJsonArray("notifications") {
                    items.forEach { n ->
                        add(
                            buildJsonObject {
                                put("app", n.appLabel)
                                put("sender", n.sender)
                                put("title", n.title)
                                put("text", n.text)
                                put("time", timeFmt.format(Date(n.timestampMs)))
                                put("canReply", n.canReply && n.isActive)
                            }
                        )
                    }
                }
            },
            summary = if (items.isEmpty()) {
                "No matching notifications"
            } else {
                "Read ${items.size} notification(s)"
            }
        )
    }

    private fun replyNotification(sender: String, replyText: String): ToolExecutionResult {
        if (!JarvisNotificationListener.isEnabledInSettings(context)) {
            return errorResult(
                "Notification Access is not enabled yet. Enable 'JarvisAgent Notifications' in the HUD or Setup tab to reply hands-free."
            )
        }

        val result = JarvisNotificationListener.sendReply(context, sender, replyText)
        return ToolExecutionResult(
            success = result.success,
            output = buildJsonObject {
                put("success", result.success)
                put("message", result.message)
                if (result.targetSender.isNotBlank()) put("sender", result.targetSender)
            },
            summary = if (result.success) {
                "Replied to ${result.targetSender}"
            } else {
                result.message.take(80)
            }
        )
    }

    private fun accessibilityDisabledError(): ToolExecutionResult =
        errorResult(
            "JarvisAgent Accessibility Service is not enabled yet. Tap Setup in the top bar or open Accessibility Settings to enable JarvisAgent UI Control."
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
        return primitive.intOrNull ?: primitive.content.toDoubleOrNull()?.toInt()
    }

    private fun JsonObject.booleanArg(key: String): Boolean? {
        val primitive = this[key] as? JsonPrimitive ?: return null
        return primitive.booleanOrNull ?: primitive.jsonPrimitive.content.lowercase().toBooleanStrictOrNull()
    }

    private data class AppCandidate(val label: String, val packageName: String, val score: Int)

    private data class ContactMatch(
        val id: Long,
        val name: String,
        val number: String,
        val typeLabel: String
    )

    companion object {
        private const val BYTES_PER_GB = 1024.0 * 1024.0 * 1024.0
        private const val MAX_CONTACT_RESULTS = 15
        private const val YOUTUBE_PACKAGE = "com.google.android.youtube"
        private const val WHATSAPP_PACKAGE = "com.whatsapp"
        private const val WHATSAPP_BUSINESS_PACKAGE = "com.whatsapp.w4b"

        private val VALID_DIRECTIONS = setOf("up", "down", "left", "right")
        private val VALID_DNS_MODES = setOf("off", "opportunistic", "hostname")
        private val VALID_GLOBAL_ACTIONS = setOf(
            "BACK", "HOME", "RECENTS", "NOTIFICATIONS", "QUICK_SETTINGS", "LOCK_SCREEN", "POWER_DIALOG"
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
