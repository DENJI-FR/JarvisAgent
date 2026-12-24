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
 * Zero-latency local command matcher for common English, Hinglish, and Hindi phrases.
 * Returns null when a command is multi-step, ambiguous, or needs Gemini reasoning.
 */
class FastCommandRouter(private val toolExecutor: ToolExecutor) {

    private val prettyJson = Json { prettyPrint = true }

    suspend fun tryExecute(
        rawInput: String,
        onToolCompleted: (ToolCallRecord) -> Unit = {}
    ): FastRouteResult? {
        val candidate = stripLeadingWakePhrase(rawInput)
            .trim()
            .trimEnd('.', '!', ',', ';', '।')
            .trim()

        if (candidate.isEmpty() || candidate.length > MAX_LOCAL_LENGTH) return null
        val lower = candidate.lowercase()

        if (lower.contains('?') || COMPOUND_OR_REASONING_REGEX.containsMatchIn(lower)) {
            return null
        }

        val replyLang = detectReplyStyle(candidate)
        val match = matchDirectCommand(lower, replyLang) ?: return null
        val result = toolExecutor.execute(match.toolName, match.args)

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

    private fun detectReplyStyle(text: String): ReplyStyle {
        if (AppLanguage.containsDevanagari(text)) return ReplyStyle.HINDI
        if (HINGLISH_MARKER_REGEX.containsMatchIn(text.lowercase())) return ReplyStyle.HINGLISH
        return ReplyStyle.ENGLISH
    }

    private fun matchDirectCommand(lower: String, style: ReplyStyle): FastRouteMatch? {
        parseToggle(lower, FLASHLIGHT_TARGET)?.let { enabled ->
            return FastRouteMatch(
                toolName = "toggle_flashlight",
                args = buildJsonObject { put("enabled", enabled) },
                formatReply = { res ->
                    if (res.success) {
                        when (style) {
                            ReplyStyle.HINDI -> if (enabled) "फ्लैशलाइट चालू हो गई।" else "फ्लैशलाइट बंद हो गई।"
                            ReplyStyle.HINGLISH -> if (enabled) "Flashlight chalu kar diya." else "Flashlight band kar diya."
                            ReplyStyle.ENGLISH -> "Flashlight turned ${if (enabled) "on" else "off"}."
                        }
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
                        res.success -> when (style) {
                            ReplyStyle.HINDI -> if (enabled) "वाई-फाई चालू हो गया।" else "वाई-फाई बंद हो गया।"
                            ReplyStyle.HINGLISH -> if (enabled) "Wi-Fi chalu kar diya." else "Wi-Fi band kar diya."
                            ReplyStyle.ENGLISH -> "Wi-Fi turned ${if (enabled) "on" else "off"}."
                        }
                        res.isShizukuOffline() -> shizukuOfflineReply(style)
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
                        res.success -> when (style) {
                            ReplyStyle.HINDI -> if (enabled) "ब्लूटूथ चालू हो गया।" else "ब्लूटूथ बंद हो गया।"
                            ReplyStyle.HINGLISH -> if (enabled) "Bluetooth chalu kar diya." else "Bluetooth band kar diya."
                            ReplyStyle.ENGLISH -> "Bluetooth turned ${if (enabled) "on" else "off"}."
                        }
                        res.isShizukuOffline() -> shizukuOfflineReply(style)
                        else -> res.output.errorText() ?: "Couldn't toggle Bluetooth."
                    }
                }
            )
        }

        matchPrivateDns(lower, style)?.let { return it }
        matchGlobalAction(lower, style)?.let { return it }
        matchOpenApp(lower, style)?.let { return it }

        return null
    }

    private fun parseToggle(lower: String, targetPattern: String): Boolean? {
        // English forms
        Regex("^(?:turn|switch)\\s+(on|off)\\s+(?:the\\s+)?(?:$targetPattern)$")
            .matchEntire(lower)?.let { return it.groupValues[1] == "on" }
        Regex("^(?:turn|switch)\\s+(?:the\\s+)?(?:$targetPattern)\\s+(on|off)$")
            .matchEntire(lower)?.let { return it.groupValues[1] == "on" }
        Regex("^(enable|disable)\\s+(?:the\\s+)?(?:$targetPattern)$")
            .matchEntire(lower)?.let { return it.groupValues[1] == "enable" }
        Regex("^(?:the\\s+)?(?:$targetPattern)\\s+(on|off)$")
            .matchEntire(lower)?.let { return it.groupValues[1] == "on" }

        // Hinglish & Hindi forms
        Regex("^(?:$targetPattern)\\s+(chalu|on|jalao|jalo|start|चालू|जलाओ)(?:\\s+karo|\\s+kar\\s+do|\\s+करो|\\s+कर\\s+दो)?$")
            .matchEntire(lower)?.let { return true }
        Regex("^(?:$targetPattern)\\s+(band|off|bujhao|stop|बंद|बुझाओ)(?:\\s+karo|\\s+kar\\s+do|\\s+करो|\\s+कर\\s+दो)?$")
            .matchEntire(lower)?.let { return false }

        return null
    }

    private fun matchPrivateDns(lower: String, style: ReplyStyle): FastRouteMatch? {
        if (DNS_OFF_REGEX.matches(lower)) {
            return privateDnsMatch(mode = "off", hostname = null, label = "off", style = style)
        }
        if (DNS_AUTO_REGEX.matches(lower)) {
            return privateDnsMatch(mode = "opportunistic", hostname = null, label = "automatic", style = style)
        }
        if (DNS_ADGUARD_REGEX.matches(lower)) {
            return privateDnsMatch(
                mode = "hostname",
                hostname = ADGUARD_DNS_HOST,
                label = "AdGuard ($ADGUARD_DNS_HOST)",
                style = style
            )
        }
        DNS_HOST_REGEX.matchEntire(lower)?.let { match ->
            val host = match.groupValues[1].trim()
            return privateDnsMatch(mode = "hostname", hostname = host, label = host, style = style)
        }
        return null
    }

    private fun privateDnsMatch(
        mode: String,
        hostname: String?,
        label: String,
        style: ReplyStyle
    ): FastRouteMatch {
        return FastRouteMatch(
            toolName = "set_private_dns",
            args = buildJsonObject {
                put("mode", mode)
                if (hostname != null) put("hostname", hostname)
            },
            formatReply = { res ->
                when {
                    res.success -> when (style) {
                        ReplyStyle.HINDI -> "प्राइवेट डीएनएस $label पर सेट हो गया।"
                        ReplyStyle.HINGLISH -> "Private DNS $label set kar diya."
                        ReplyStyle.ENGLISH -> "Private DNS set to $label."
                    }
                    res.isShizukuOffline() -> shizukuOfflineReply(style)
                    else -> res.output.errorText() ?: "Couldn't update Private DNS."
                }
            }
        )
    }

    private fun matchGlobalAction(lower: String, style: ReplyStyle): FastRouteMatch? {
        val action = when {
            BACK_REGEX.matches(lower) -> "BACK" to Triple("Going back.", "Wapas ja raha hoon.", "वापस जा रहे हैं।")
            HOME_REGEX.matches(lower) -> "HOME" to Triple("Going home.", "Home screen pe ja raha hoon.", "होम स्क्रीन पर जा रहे हैं।")
            NOTIFICATIONS_REGEX.matches(lower) -> "NOTIFICATIONS" to Triple("Opening notifications.", "Notifications khol raha hoon.", "नोटिफिकेशन खोल रहे हैं।")
            RECENTS_REGEX.matches(lower) -> "RECENTS" to Triple("Opening recent apps.", "Recent apps khol raha hoon.", "रीसेंट ऐप्स खोल रहे हैं।")
            QUICK_SETTINGS_REGEX.matches(lower) -> "QUICK_SETTINGS" to Triple("Opening quick settings.", "Quick settings khol raha hoon.", "क्विक सेटिंग्स खोल रहे हैं।")
            LOCK_SCREEN_REGEX.matches(lower) -> "LOCK_SCREEN" to Triple("Locking your screen.", "Screen lock kar raha hoon.", "स्क्रीन लॉक कर रहे हैं।")
            POWER_MENU_REGEX.matches(lower) -> "POWER_DIALOG" to Triple("Opening the power menu.", "Power menu khol raha hoon.", "पावर मेनू खोल रहे हैं।")
            else -> return null
        }

        val (en, hinglish, hi) = action.second
        return FastRouteMatch(
            toolName = "global_action",
            args = buildJsonObject { put("action", action.first) },
            formatReply = { res ->
                if (res.success) {
                    when (style) {
                        ReplyStyle.ENGLISH -> en
                        ReplyStyle.HINGLISH -> hinglish
                        ReplyStyle.HINDI -> hi
                    }
                } else {
                    res.output.errorText() ?: "Couldn't run ${action.first}. Enable Accessibility Service first."
                }
            }
        )
    }

    private fun matchOpenApp(lower: String, style: ReplyStyle): FastRouteMatch? {
        val englishMatch = OPEN_APP_EN_REGEX.matchEntire(lower)
        val hinglishMatch = OPEN_APP_HI_REGEX.matchEntire(lower)
        val appName = (englishMatch?.groupValues?.get(1) ?: hinglishMatch?.groupValues?.get(1))
            ?.trim()
            .orEmpty()
        if (appName.isEmpty() || appName in RESERVED_OPEN_TARGETS) return null

        val effectiveStyle = if (hinglishMatch != null && style == ReplyStyle.ENGLISH) {
            ReplyStyle.HINGLISH
        } else {
            style
        }

        return FastRouteMatch(
            toolName = "open_app",
            args = buildJsonObject { put("app_name", appName) },
            formatReply = { res ->
                val resolved = res.output["appName"]?.jsonPrimitive?.content ?: appName
                when (effectiveStyle) {
                    ReplyStyle.HINDI -> "$resolved खोल रहे हैं।"
                    ReplyStyle.HINGLISH -> "$resolved khol raha hoon."
                    ReplyStyle.ENGLISH -> "Opening $resolved."
                }
            }
        )
    }

    private fun shizukuOfflineReply(style: ReplyStyle): String = when (style) {
        ReplyStyle.HINDI -> "Shizuku चालू नहीं है (रीबूट के बाद बंद हो जाता है)। PC से USB ADB कमांड चलाएं।"
        ReplyStyle.HINGLISH -> "Shizuku chal nahi raha hai (reboot ke baad band ho jata hai). Shizuku pill tap karke ADB command copy karo."
        ReplyStyle.ENGLISH -> "Shizuku isn't running (it stops after a phone reboot). Tap the Shizuku pill to copy the PC USB ADB command, then authorize JarvisAgent."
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

    private enum class ReplyStyle { ENGLISH, HINGLISH, HINDI }

    companion object {
        private const val MAX_LOCAL_LENGTH = 80
        private const val ADGUARD_DNS_HOST = "dns.adguard-dns.com"

        private const val FLASHLIGHT_TARGET = "flashlight|torch|flash\\s*light|light|टॉर्च|फ्लैशलाइट"
        private const val WIFI_TARGET = "wi[- ]?fi|वाई[- ]?फाई|वाईफाई"
        private const val BLUETOOTH_TARGET = "bluetooth|blue\\s+tooth|ब्लूटूथ"

        private val WAKE_PREFIX_REGEX = Regex(
            pattern = "^(?:(?:hey|ok|okay|hi|yo|सुनो|हे)[,\\s]+)?(?:jarvis|जार्विस)\\b[\\s,.:!?।-]*",
            option = RegexOption.IGNORE_CASE
        )

        private val HINGLISH_MARKER_REGEX = Regex(
            "\\b(karo|kar\\s+do|chalu|band|jalao|jalo|bujhao|kholo|jao|ghar|wapas|piche|peeche|dikhao|lagao)\\b"
        )

        private val COMPOUND_OR_REASONING_REGEX = Regex(
            "\\b(and|then|after|also|while|because|before|aur|phir|fir|search|play|send|type|write|message|email|call|scroll|click|tap|read|what|how|why|when|where|set\\s+alarm|alarm|timer)\\b"
        )

        private val DNS_OFF_REGEX = Regex(
            "^(?:(?:turn|switch)\\s+off\\s+(?:the\\s+)?private\\s+dns|(?:turn|switch)\\s+(?:the\\s+)?private\\s+dns\\s+off|disable\\s+(?:the\\s+)?private\\s+dns|private\\s+dns\\s+(?:off|band(?:\\s+karo|\\s+kar\\s+do)?)|dns\\s+band(?:\\s+karo)?|प्राइवेट\\s*डीएनएस\\s*बंद(?:\\s*करो)?)$"
        )
        private val DNS_AUTO_REGEX = Regex(
            "^(?:(?:set|turn|switch)\\s+(?:the\\s+)?)?private\\s+dns(?:\\s+to)?\\s+(?:auto|automatic|opportunistic)$"
        )
        private val DNS_ADGUARD_REGEX = Regex(
            "^(?:(?:turn|switch)\\s+on|enable|set)?\\s*(?:private\\s+dns(?:\\s+to)?\\s+adguard(?:\\s+dns)?(?:\\s+lagao)?|adguard(?:\\s+private)?\\s+dns(?:\\s+on|\\s+chalu\\s+karo|\\s+lagao)?|adguard(?:\\s+on|\\s+chalu\\s+karo)?)$"
        )
        private val DNS_HOST_REGEX = Regex(
            "^(?:set|change|enable)\\s+(?:the\\s+)?private\\s+dns(?:\\s+to)?\\s+([a-z0-9.-]+\\.[a-z]{2,})$"
        )

        private val BACK_REGEX = Regex(
            "^(?:go\\s+back|navigate\\s+back|press\\s+back|back|wapas\\s+jao|piche\\s+jao|peeche\\s+jao|back\\s+jao|वापस\\s+जाओ|पीछे\\s+जाओ)$"
        )
        private val HOME_REGEX = Regex(
            "^(?:go\\s+home|go\\s+to\\s+(?:the\\s+)?home(?:\\s+screen)?|home\\s+screen|take\\s+me\\s+home|home|ghar\\s+jao|home\\s+jao|home\\s+screen\\s+(?:pe|par)\\s+jao|घर\\s+जाओ|होम\\s+स्क्रीन\\s+पर\\s+जाओ)$"
        )
        private val NOTIFICATIONS_REGEX = Regex(
            "^(?:(?:open|show|check|pull\\s+down)\\s+(?:the\\s+)?notifications?|notifications?(?:\\s+kholo|\\s+dikhao)?|नोटिफिकेशन\\s*(?:खोलो|दिखाओ)?)$"
        )
        private val RECENTS_REGEX = Regex(
            "^(?:(?:open|show)\\s+)?(?:recent\\s+apps|recents|app\\s+switcher)(?:\\s+kholo|\\s+dikhao)?$"
        )
        private val QUICK_SETTINGS_REGEX = Regex(
            "^(?:(?:open|show|pull\\s+down)\\s+(?:the\\s+)?quick\\s+settings|quick\\s+settings(?:\\s+kholo)?)$"
        )
        private val LOCK_SCREEN_REGEX = Regex(
            "^(?:lock(?:\\s+my|\\s+the)?\\s+(?:phone|screen|device)|turn\\s+off(?:\\s+my|\\s+the)?\\s+screen|screen\\s+(?:off|lock\\s+karo|band\\s+karo)|phone\\s+lock\\s+karo|फोन\\s+लॉक\\s+करो|स्क्रीन\\s+बंद\\s+करो)$"
        )
        private val POWER_MENU_REGEX = Regex(
            "^(?:open(?:\\s+the)?\\s+power\\s+menu|power\\s+menu(?:\\s+kholo)?|turn\\s+(?:off\\s+my\\s+phone|my\\s+phone\\s+off)|power\\s+off|shut\\s+down(?:\\s+my\\s+phone)?|phone\\s+(?:band\\s+karo|switch\\s+off\\s+karo)|फोन\\s+बंद\\s+करो)$"
        )

        private val OPEN_APP_EN_REGEX = Regex("^(?:open|launch|start)\\s+(?:the\\s+)?(.+?)(?:\\s+app)?$")
        private val OPEN_APP_HI_REGEX = Regex("^(.+?)\\s+(?:kholo|open\\s+karo|chalu\\s+karo|खोलो|चालू\\s+करो)$")

        private val RESERVED_OPEN_TARGETS = setOf(
            "notifications",
            "notification",
            "quick settings",
            "power menu",
            "recent apps",
            "recents",
            "app switcher",
            "private dns",
            "dns",
            "wifi",
            "wi-fi",
            "bluetooth",
            "flashlight",
            "torch",
            "light",
            "adguard",
            "adguard dns",
            "नोटिफिकेशन"
        )
    }
}
