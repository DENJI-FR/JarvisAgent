package com.jarvis.agent.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class FastRouteMatch(
    val toolName: String,
    val args: JsonObject,
    val formatReply: (ToolExecutionResult) -> String
)

data class FastRouteResult(
    val reply: String,
    val toolCall: ToolCallRecord,
    val success: Boolean
)

/**
 * Lightweight zero-latency local command matcher executed before calling the Gemini API.
 * Returns null whenever a request is compound, ambiguous, or requires screen reasoning.
 */
class FastCommandRouter(private val toolExecutor: ToolExecutor) {

    private val prettyJson = Json { prettyPrint = true }

    suspend fun tryExecute(
        rawInput: String,
        onToolCompleted: (ToolCallRecord) -> Unit = {}
    ): FastRouteResult? {
        val candidate = stripLeadingWakePhrase(rawInput)
            .trim()
            .trimEnd('.', '!', ',', ';')
            .trim()

        if (candidate.isEmpty() || candidate.length > MAX_LOCAL_LENGTH) return null
        val lower = candidate.lowercase()

        // Skip compound, question, or multi-step screen-control requests so Gemini handles them.
        if (lower.contains('?') || COMPOUND_OR_REASONING_REGEX.containsMatchIn(lower)) {
            return null
        }

        val match = matchDirectCommand(lower) ?: return null
        val result = toolExecutor.execute(match.toolName, match.args)

        // If an "open <app>" command didn't match an installed app, let Gemini try or explain.
        if (match.toolName == "open_app" && !result.success) {
            return null
        }

        val record = ToolCallRecord(
            name = match.toolName,
            argsJson = formatPretty(match.args),
            resultSummary = result.summary,
            rawResultJson = formatPretty(result.output),
            success = result.success
        )
        onToolCompleted(record)

        return FastRouteResult(
            reply = match.formatReply(result),
            toolCall = record,
            success = result.success
        )
    }

    private fun matchDirectCommand(lower: String): FastRouteMatch? {
        parseToggle(lower, FLASHLIGHT_TARGET)?.let { enabled ->
            return FastRouteMatch(
                toolName = "toggle_flashlight",
                args = buildJsonObject { put("enabled", enabled) },
                formatReply = { res ->
                    if (res.success) {
                        "Flashlight turned ${if (enabled) "on" else "off"}."
                    } else {
                        res.output.errorText() ?: "Couldn't toggle the flashlight."
                    }
                }
            )
        }

        parseToggle(lower, WIFI_TARGET)?.let { enabled ->
            return FastRouteMatch(
                toolName = "toggle_wifi",
                args = buildJsonObject { put("enabled", enabled) },
                formatReply = { res ->
                    when {
                        res.success -> "Wi-Fi turned ${if (enabled) "on" else "off"}."
                        res.isShizukuOffline() -> SHIZUKU_OFFLINE_REPLY
                        else -> res.output.errorText() ?: "Couldn't toggle Wi-Fi."
                    }
                }
            )
        }

        parseToggle(lower, BLUETOOTH_TARGET)?.let { enabled ->
            return FastRouteMatch(
                toolName = "toggle_bluetooth",
                args = buildJsonObject { put("enabled", enabled) },
                formatReply = { res ->
                    when {
                        res.success -> "Bluetooth turned ${if (enabled) "on" else "off"}."
                        res.isShizukuOffline() -> SHIZUKU_OFFLINE_REPLY
                        else -> res.output.errorText() ?: "Couldn't toggle Bluetooth."
                    }
                }
            )
        }

        matchPrivateDns(lower)?.let { return it }
        matchGlobalAction(lower)?.let { return it }
        matchOpenApp(lower)?.let { return it }

        return null
    }

    private fun parseToggle(lower: String, targetPattern: String): Boolean? {
        val leadingVerb = Regex("^(?:turn|switch)\\s+(on|off)\\s+(?:the\\s+)?(?:$targetPattern)$")
        leadingVerb.matchEntire(lower)?.let { return it.groupValues[1] == "on" }

        val trailingState = Regex("^(?:turn|switch)\\s+(?:the\\s+)?(?:$targetPattern)\\s+(on|off)$")
        trailingState.matchEntire(lower)?.let { return it.groupValues[1] == "on" }

        val enableVerb = Regex("^(enable|disable)\\s+(?:the\\s+)?(?:$targetPattern)$")
        enableVerb.matchEntire(lower)?.let { return it.groupValues[1] == "enable" }

        val bare = Regex("^(?:the\\s+)?(?:$targetPattern)\\s+(on|off)$")
        bare.matchEntire(lower)?.let { return it.groupValues[1] == "on" }

        return null
    }

    private fun matchPrivateDns(lower: String): FastRouteMatch? {
        if (DNS_OFF_REGEX.matches(lower)) {
            return privateDnsMatch(mode = "off", hostname = null, label = "off")
        }
        if (DNS_AUTO_REGEX.matches(lower)) {
            return privateDnsMatch(mode = "opportunistic", hostname = null, label = "automatic")
        }
        if (DNS_ADGUARD_REGEX.matches(lower)) {
            return privateDnsMatch(
                mode = "hostname",
                hostname = ADGUARD_DNS_HOST,
                label = "AdGuard ($ADGUARD_DNS_HOST)"
            )
        }
        DNS_HOST_REGEX.matchEntire(lower)?.let { match ->
            val host = match.groupValues[1].trim()
            return privateDnsMatch(mode = "hostname", hostname = host, label = host)
        }
        return null
    }

    private fun privateDnsMatch(mode: String, hostname: String?, label: String): FastRouteMatch {
        return FastRouteMatch(
            toolName = "set_private_dns",
            args = buildJsonObject {
                put("mode", mode)
                if (hostname != null) put("hostname", hostname)
            },
            formatReply = { res ->
                when {
                    res.success -> "Private DNS set to $label."
                    res.isShizukuOffline() -> SHIZUKU_OFFLINE_REPLY
                    else -> res.output.errorText() ?: "Couldn't update Private DNS."
                }
            }
        )
    }

    private fun matchGlobalAction(lower: String): FastRouteMatch? {
        val action = when {
            BACK_REGEX.matches(lower) -> "BACK" to "Going back."
            HOME_REGEX.matches(lower) -> "HOME" to "Going home."
            NOTIFICATIONS_REGEX.matches(lower) -> "NOTIFICATIONS" to "Opening notifications."
            RECENTS_REGEX.matches(lower) -> "RECENTS" to "Opening recent apps."
            QUICK_SETTINGS_REGEX.matches(lower) -> "QUICK_SETTINGS" to "Opening quick settings."
            LOCK_SCREEN_REGEX.matches(lower) -> "LOCK_SCREEN" to "Locking your screen."
            POWER_MENU_REGEX.matches(lower) -> "POWER_DIALOG" to "Opening the power menu."
            else -> return null
        }

        return FastRouteMatch(
            toolName = "global_action",
            args = buildJsonObject { put("action", action.first) },
            formatReply = { res ->
                if (res.success) {
                    action.second
                } else {
                    res.output.errorText() ?: "Couldn't run ${action.first}. Enable Accessibility Service first."
                }
            }
        )
    }

    private fun matchOpenApp(lower: String): FastRouteMatch? {
        val match = OPEN_APP_REGEX.matchEntire(lower) ?: return null
        val appName = match.groupValues[1].trim()
        if (appName.isEmpty() || appName in RESERVED_OPEN_TARGETS) return null

        return FastRouteMatch(
            toolName = "open_app",
            args = buildJsonObject { put("app_name", appName) },
            formatReply = { res ->
                val resolved = res.output["appName"]?.jsonPrimitive?.content ?: appName
                "Opening $resolved."
            }
        )
    }

    private fun stripLeadingWakePhrase(input: String): String {
        return WAKE_PREFIX_REGEX.replaceFirst(input.trim(), "")
    }

    private fun ToolExecutionResult.isShizukuOffline(): Boolean {
        return output["shizukuStatus"]?.jsonPrimitive?.content == "offline"
    }

    private fun JsonObject.errorText(): String? {
        return this["error"]?.jsonPrimitive?.content
    }

    private fun formatPretty(obj: JsonObject): String {
        return try {
            prettyJson.encodeToString(JsonObject.serializer(), obj)
        } catch (_: Exception) {
            obj.toString()
        }
    }

    companion object {
        private const val MAX_LOCAL_LENGTH = 80
        private const val ADGUARD_DNS_HOST = "dns.adguard-dns.com"
        private const val SHIZUKU_OFFLINE_REPLY =
            "Shizuku isn't running (it stops after a phone reboot). Tap the Shizuku pill to copy the PC USB ADB command, then authorize JarvisAgent."

        private const val FLASHLIGHT_TARGET = "flashlight|torch|flash\\s*light"
        private const val WIFI_TARGET = "wi[- ]?fi"
        private const val BLUETOOTH_TARGET = "bluetooth|blue\\s+tooth"

        private val WAKE_PREFIX_REGEX = Regex(
            pattern = "^(?:(?:hey|ok|okay|hi|yo)[,\\s]+)?jarvis\\b[\\s,.:!?-]*",
            option = RegexOption.IGNORE_CASE
        )

        private val COMPOUND_OR_REASONING_REGEX = Regex(
            "\\b(and|then|after|also|while|because|before|search|play|send|type|write|message|email|call|scroll|click|tap|read|what|how|why|when|where|set\\s+alarm|alarm|timer)\\b"
        )

        private val DNS_OFF_REGEX = Regex(
            "^(?:(?:turn|switch)\\s+off\\s+(?:the\\s+)?private\\s+dns|(?:turn|switch)\\s+(?:the\\s+)?private\\s+dns\\s+off|(?:disable)\\s+(?:the\\s+)?private\\s+dns|private\\s+dns\\s+off)$"
        )
        private val DNS_AUTO_REGEX = Regex(
            "^(?:(?:set|turn|switch)\\s+(?:the\\s+)?)?private\\s+dns(?:\\s+to)?\\s+(?:auto|automatic|opportunistic)$"
        )
        private val DNS_ADGUARD_REGEX = Regex(
            "^(?:(?:turn|switch)\\s+on|enable|set)?\\s*(?:private\\s+dns(?:\\s+to)?\\s+adguard(?:\\s+dns)?|adguard(?:\\s+private)?\\s+dns(?:\\s+on)?|adguard(?:\\s+on)?)$"
        )
        private val DNS_HOST_REGEX = Regex(
            "^(?:set|change|enable)\\s+(?:the\\s+)?private\\s+dns(?:\\s+to)?\\s+([a-z0-9.-]+\\.[a-z]{2,})$"
        )

        private val BACK_REGEX = Regex("^(?:go\\s+back|navigate\\s+back|press\\s+back|back)$")
        private val HOME_REGEX = Regex("^(?:go\\s+home|go\\s+to\\s+(?:the\\s+)?home(?:\\s+screen)?|home\\s+screen|take\\s+me\\s+home|home)$")
        private val NOTIFICATIONS_REGEX = Regex("^(?:(?:open|show|check|pull\\s+down)\\s+(?:the\\s+)?notifications?|notifications?)$")
        private val RECENTS_REGEX = Regex("^(?:(?:open|show)\\s+)?(?:recent\\s+apps|recents|app\\s+switcher)$")
        private val QUICK_SETTINGS_REGEX = Regex("^(?:(?:open|show|pull\\s+down)\\s+(?:the\\s+)?quick\\s+settings|quick\\s+settings)$")
        private val LOCK_SCREEN_REGEX = Regex("^(?:lock(?:\\s+my|\\s+the)?\\s+(?:phone|screen|device)|turn\\s+off(?:\\s+my|\\s+the)?\\s+screen|screen\\s+off)$")
        private val POWER_MENU_REGEX = Regex("^(?:open(?:\\s+the)?\\s+power\\s+menu|power\\s+menu|turn\\s+(?:off\\s+my\\s+phone|my\\s+phone\\s+off)|power\\s+off|shut\\s+down(?:\\s+my\\s+phone)?)$")

        private val OPEN_APP_REGEX = Regex("^(?:open|launch|start)\\s+(?:the\\s+)?(.+?)(?:\\s+app)?$")
        private val RESERVED_OPEN_TARGETS = setOf(
            "notifications",
            "notification",
            "quick settings",
            "power menu",
            "recent apps",
            "recents",
            "app switcher",
            "private dns",
            "wifi",
            "wi-fi",
            "bluetooth",
            "flashlight",
            "torch",
            "adguard",
            "adguard dns"
        )
    }
}
