package com.jarvis.agent.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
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
    val success: Boolean,
    val silent: Boolean = false,
    val openDiagnosticScan: Boolean = false
)

/**
 * Zero-latency local command matcher for common English, Hinglish, and Hindi phrases.
 * Covers Stark Mark-Series Protocols, Diagnostic Scan trigger, custom DataStore aliases,
 * everyday non-Shizuku Android APIs, Glyph controls, and Settings panel fallbacks.
 */
class FastCommandRouter(
    private val toolExecutor: ToolExecutor,
    private val aliasStore: CommandAliasStore? = null
) {

    private val prettyJson = Json { prettyPrint = true }

    suspend fun tryExecute(
        rawInput: String,
        onToolCompleted: (ToolCallRecord) -> Unit = {}
    ): FastRouteResult? {
        return tryExecuteInternal(rawInput, onToolCompleted, aliasDepth = 0)
    }

    /**
     * Checks all SpeechRecognizer candidates (up to 5) so Indian English / Hinglish
     * phonetic near-misses still resolve instantaneously at 0ms.
     */
    suspend fun tryExecuteCandidates(
        candidates: List<String>,
        onToolCompleted: (ToolCallRecord) -> Unit = {}
    ): FastRouteResult? {
        for (candidate in candidates.take(5)) {
            val hit = tryExecuteInternal(candidate, onToolCompleted, aliasDepth = 0)
            if (hit != null) return hit
        }
        return null
    }

    private suspend fun tryExecuteInternal(
        rawInput: String,
        onToolCompleted: (ToolCallRecord) -> Unit,
        aliasDepth: Int
    ): FastRouteResult? {
        val rawCleaned = normalizePhoneticAliases(rawInput)
            .trim()
            .trimEnd('.', '!', ',', ';', '?', '।')
            .trim()
        if (rawCleaned.isEmpty() || rawCleaned.length > MAX_LOCAL_LENGTH) return null

        // Check standalone greetings BEFORE stripping wake phrase so "hey jarvis" / "jarvis" / "hi" respond instantly offline.
        if (aliasDepth == 0) {
            matchLocalGreeting(rawCleaned)?.let { return it }
        }

        val candidate = normalizePhoneticAliases(stripLeadingWakePhrase(rawInput))
            .trim()
            .trimEnd('.', '!', ',', ';', '?', '।')
            .trim()

        if (candidate.isEmpty() || candidate.length > MAX_LOCAL_LENGTH) return null
        val lower = candidate.lowercase()
        val replyLang = detectReplyStyle(candidate)

        // Handle "Scan this" / "Diagnostic scan" voice trigger instantaneously.
        if (SCAN_THIS_REGEX.matches(lower)) {
            val record = ToolCallRecord(
                name = "diagnostic_scan",
                argsJson = "{}",
                resultSummary = "Launching Diagnostic Scan HUD",
                rawResultJson = "{\"success\": true}",
                success = true
            )
            onToolCompleted(record)
            return FastRouteResult(
                reply = "Opening Diagnostic Scan HUD, sir.",
                toolCall = record,
                success = true,
                openDiagnosticScan = true
            )
        }

        // Handle teaching/forgetting/listing custom phrase aliases directly in 0ms.
        if (aliasDepth == 0 && aliasStore != null) {
            handleAliasCommand(candidate, lower, replyLang, onToolCompleted)?.let { return it }
            val mappedTarget = aliasStore.resolve(lower)
            if (mappedTarget != null) {
                val targetToRun = if (mappedTarget.equals("GLOBAL_ACTION_LOCK_SCREEN", ignoreCase = true)) {
                    "lockdown"
                } else {
                    mappedTarget
                }
                return tryExecuteInternal(targetToRun, onToolCompleted, aliasDepth + 1)
            }
        }

        if (COMPOUND_REGEX.containsMatchIn(lower)) {
            return null
        }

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
            success = result.success,
            silent = result.silent
        )
    }

    private suspend fun handleAliasCommand(
        original: String,
        lower: String,
        style: ReplyStyle,
        onToolCompleted: (ToolCallRecord) -> Unit
    ): FastRouteResult? {
        val store = aliasStore ?: return null

        if (LIST_ALIASES_REGEX.matches(lower)) {
            store.initialize()
            val customs = store.customAliases.value
            val summary = if (customs.isEmpty()) {
                "Built-in: lockdown, lock screen, turn off screen, screen band karo, lock phone → LOCK_SCREEN. Add your own in HUD or say: \"when I say bedtime do lockdown\"."
            } else {
                val list = customs.joinToString("\n") { "• \"${it.phrase}\" → \"${it.targetCommand}\"" }
                "Custom aliases:\n$list\n\nBuilt-in lock phrases also map to LOCK_SCREEN."
            }
            val record = ToolCallRecord(
                name = "list_aliases",
                argsJson = "{}",
                resultSummary = "${customs.size} custom alias(es)",
                rawResultJson = "{\"customCount\": ${customs.size}}",
                success = true
            )
            onToolCompleted(record)
            return FastRouteResult(reply = summary, toolCall = record, success = true)
        }

        val addMatch = ALIAS_TEACH_EN_REGEX.matchEntire(original)
            ?: ALIAS_TEACH_EQ_REGEX.matchEntire(original)
            ?: ALIAS_TEACH_HI_REGEX.matchEntire(original)
        if (addMatch != null) {
            val phrase = addMatch.groupValues[1].trim().trim('"', '\'')
            val target = addMatch.groupValues[2].trim().trim('"', '\'')
            val saved = store.addAlias(phrase, target)
            val reply = if (saved) {
                when (style) {
                    ReplyStyle.HINDI -> "सेट कर दिया, सर। अब \"$phrase\" बोलने पर \"$target\" चलेगा।"
                    ReplyStyle.HINGLISH -> "Alias save kar diya, sir. Ab \"$phrase\" bolne pe \"$target\" chalega."
                    ReplyStyle.ENGLISH -> "Noted, sir. \"$phrase\" will now trigger \"$target\"."
                }
            } else {
                "Couldn't save that alias — please provide distinct phrase and action."
            }
            val record = ToolCallRecord(
                name = "save_alias",
                argsJson = "{\"phrase\": \"$phrase\", \"target\": \"$target\"}",
                resultSummary = if (saved) "Saved \"$phrase\" → \"$target\"" else "Invalid alias",
                rawResultJson = "{\"success\": $saved}",
                success = saved
            )
            onToolCompleted(record)
            return FastRouteResult(reply = reply, toolCall = record, success = saved)
        }

        val removeMatch = ALIAS_DELETE_REGEX.matchEntire(original)
        if (removeMatch != null) {
            val phrase = removeMatch.groupValues[1].trim().trim('"', '\'')
            val removed = store.removeAlias(phrase)
            val reply = if (removed) {
                "Alias \"$phrase\" removed, sir."
            } else {
                "No custom alias found for \"$phrase\"."
            }
            val record = ToolCallRecord(
                name = "remove_alias",
                argsJson = "{\"phrase\": \"$phrase\"}",
                resultSummary = if (removed) "Removed \"$phrase\"" else "Alias not found",
                rawResultJson = "{\"success\": $removed}",
                success = removed
            )
            onToolCompleted(record)
            return FastRouteResult(reply = reply, toolCall = record, success = removed)
        }

        return null
    }

    private fun matchLocalGreeting(rawCleaned: String): FastRouteResult? {
        val lower = rawCleaned.lowercase()
        if (!LOCAL_GREETING_REGEX.matches(lower)) return null
        val style = detectReplyStyle(rawCleaned)
        val reply = when (style) {
            ReplyStyle.HINDI -> listOf(
                "जी सर, बताइए क्या सेवा करूँ? सभी लोकल सिस्टम्स ऑनलाइन हैं।",
                "मैं सुन रहा हूँ, सर—हुक्म दीजिए।"
            ).random()
            ReplyStyle.HINGLISH -> listOf(
                "Online hoon, sir. Boliye aaj kya scene hai?",
                "Yes sir, listening. Local controls aur protocols ready hain.",
                "At your service, sir. Kya command hai?"
            ).random()
            ReplyStyle.ENGLISH -> listOf(
                "At your service, sir. What are we breaking today?",
                "Always online, sir—well, locally at least. What's the play?",
                "Right here, sir. Give me the word.",
                "Good to hear your voice, sir. Systems are humming and awaiting orders."
            ).random()
        }
        val record = ToolCallRecord(
            name = "local_greeting",
            argsJson = "{}",
            resultSummary = "Instant local response",
            rawResultJson = "{\"success\": true, \"offline\": true}",
            success = true
        )
        return FastRouteResult(
            reply = reply,
            toolCall = record,
            success = true
        )
    }

    private fun detectReplyStyle(text: String): ReplyStyle {
        if (AppLanguage.containsDevanagari(text)) return ReplyStyle.HINDI
        if (HINGLISH_MARKER_REGEX.containsMatchIn(text.lowercase())) return ReplyStyle.HINGLISH
        return ReplyStyle.ENGLISH
    }

    private fun matchDirectCommand(lower: String, style: ReplyStyle): FastRouteMatch? {
        matchStarkProtocol(lower, style)?.let { return it }
        matchBattery(lower, style)?.let { return it }
        matchContactCount(lower, style)?.let { return it }
        matchVolume(lower, style)?.let { return it }
        matchMediaControl(lower, style)?.let { return it }
        matchTimer(lower, style)?.let { return it }

        parseToggle(lower, FLASHLIGHT_TARGET)?.let { enabled ->
            return FastRouteMatch(
                toolName = "toggle_flashlight",
                args = buildJsonObject { put("enabled", enabled) },
                formatReply = { res ->
                    if (res.success) {
                        when (style) {
                            ReplyStyle.HINDI -> if (enabled) "फ्लैशलाइट चालू है, सर।" else "फ्लैशलाइट बंद कर दी गई है, सर।"
                            ReplyStyle.HINGLISH -> if (enabled) "Torch on kar diya hai, sir." else "Torch off hai, sir."
                            ReplyStyle.ENGLISH -> if (enabled) "Torch engaged, sir." else "Flashlight powered down, sir."
                        }
                    } else {
                        res.output.errorText() ?: "Couldn't toggle the flashlight, sir."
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
                        res.openedSettingsPanel() -> settingsPanelReply("Wi-Fi", "वाई-फाई", style)
                        res.success -> when (style) {
                            ReplyStyle.HINDI -> if (enabled) "वाई-फाई चालू है, सर।" else "वाई-फाई बंद है, सर।"
                            ReplyStyle.HINGLISH -> if (enabled) "Wi-Fi on hai, sir." else "Wi-Fi band kar diya, sir."
                            ReplyStyle.ENGLISH -> if (enabled) "Wi-Fi is online, sir." else "Wi-Fi disabled, sir."
                        }
                        else -> res.output.errorText() ?: "Couldn't update Wi-Fi, sir."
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
                        res.openedSettingsPanel() -> settingsPanelReply("Bluetooth", "ब्लूटूथ", style)
                        res.success -> when (style) {
                            ReplyStyle.HINDI -> if (enabled) "ब्लूटूथ चालू है, सर।" else "ब्लूटूथ बंद है, सर।"
                            ReplyStyle.HINGLISH -> if (enabled) "Bluetooth on hai, sir." else "Bluetooth band kar diya, sir."
                            ReplyStyle.ENGLISH -> if (enabled) "Bluetooth engaged, sir." else "Bluetooth disabled, sir."
                        }
                        else -> res.output.errorText() ?: "Couldn't update Bluetooth, sir."
                    }
                }
            )
        }

        matchGlyph(lower, style)?.let { return it }
        matchPrivateDns(lower, style)?.let { return it }
        matchOpenSettings(lower, style)?.let { return it }
        matchGlobalAction(lower, style)?.let { return it }

        if (!COMPLEX_OPEN_GUARD_REGEX.containsMatchIn(lower)) {
            matchOpenApp(lower, style)?.let { return it }
        }

        return null
    }

    private fun matchStarkProtocol(lower: String, style: ReplyStyle): FastRouteMatch? {
        val spec = when {
            EXIT_GAMING_REGEX.matches(lower) -> "exit_gaming_mode" to Triple(
                listOf(
                    "Gaming Mode disengaged, sir. Normal audio and alerts are back online.",
                    "Battle stations powered down, sir. Hope the match went well."
                ).random(),
                "Gaming Mode band kar diya, sir. Normal audio aur notifications wapas on hain.",
                "गेमिंग मोड बंद कर दिया गया है, सर। नॉर्मल ऑडियो वापस चालू है।"
            )
            GAMING_MODE_REGEX.matches(lower) -> "gaming_mode" to Triple(
                listOf(
                    "Gaming Mode engaged, sir. Alerts silenced, game audio boosted to 85 percent—now try not to blame lag.",
                    "Battle stations active, sir. DND locked in and Glyph humming. Go carry the lobby."
                ).random(),
                "Gaming Mode chalu, sir! Distractions mute, sound boosted—ab bas clutch karna mat bhoolna.",
                "गेमिंग मोड चालू, सर! अलर्ट्स म्यूट और गेम साउंड बूस्ट हो गया है।"
            )
            EXIT_STUDY_REGEX.matches(lower) -> "exit_study_mode" to Triple(
                listOf(
                    "Study Mode lifted, sir. Your distractions are free to roam again.",
                    "Focus Lock offline, sir. DND restored—I do hope some studying happened."
                ).random(),
                "Padhai Mode band kar diya, sir. Break le sakte hain!",
                "स्टडी मोड बंद कर दिया गया है, सर। अब सभी ऐप्स खुले हैं।"
            )
            STUDY_MODE_REGEX.matches(lower) -> "study_mode" to Triple(
                listOf(
                    "Study Mode locked in, sir. DND is up and distracting apps are strictly off-limits.",
                    "Focus Lock engaged, sir. YouTube, Instagram, and games are banished until you call me off."
                ).random(),
                "Padhai Mode chalu kar diya, sir! DND on hai aur distraction apps block list pe—focus karo!",
                "स्टडी मोड चालू, सर! DND ऑन है और डिस्ट्रैक्शन ऐप्स ब्लॉक हैं।"
            )
            HOUSE_PARTY_REGEX.matches(lower) -> "house_party" to Triple(
                "House Party Protocol engaged, sir. Brightness boosted, volume maxed, and music incoming.",
                "House Party Protocol shuru, sir! Brightness aur volume full—mahaul garam hone wala hai.",
                "हाउस पार्टी प्रोटोकॉल चालू, सर! ब्राइटनेस और वॉल्यूम फुल, म्यूज़िक तैयार है।"
            )
            CLEAN_SLATE_REGEX.matches(lower) -> "clean_slate" to Triple(
                "Clean Slate Protocol complete, sir. All quiet on the Stark front.",
                "Clean Slate done, sir—sab band karke screen surakshit lock kar di hai.",
                "क्लीन स्लेट पूरा, सर—सब बंद करके स्क्रीन सुरक्षित लॉक कर दी है।"
            )
            BARN_DOOR_REGEX.matches(lower) -> "barn_door" to Triple(
                "Barn Door Protocol sealed silently, sir. Mic cut, audio muted.",
                "Barn Door chalu (silent), sir. Mic band aur sound mute—poori privacy.",
                "बार्न डोर प्रोटोकॉल चालू (साइलेंट), सर। माइक बंद और ऑडियो म्यूट।"
            )
            VERONICA_REGEX.matches(lower) -> "veronica" to Triple(
                "Veronica deployed, sir. SOS beacon active and emergency draft prepared.",
                "Veronica active hai, sir. SOS blink aur emergency draft khol diya hai.",
                "वेरोनिका प्रोटोकॉल चालू, सर। SOS सिग्नल और इमरजेंसी ड्राफ्ट तैयार है।"
            )
            else -> return null
        }

        val (protocolId, labels) = spec
        val (en, hinglish, hi) = labels
        return FastRouteMatch(
            toolName = "execute_stark_protocol",
            args = buildJsonObject { put("protocol", protocolId) },
            formatReply = { res ->
                if (res.success) {
                    when (style) {
                        ReplyStyle.ENGLISH -> en
                        ReplyStyle.HINGLISH -> hinglish
                        ReplyStyle.HINDI -> hi
                    }
                } else {
                    res.output.errorText() ?: "Protocol $protocolId encountered a hiccup, sir."
                }
            }
        )
    }

    private fun matchBattery(lower: String, style: ReplyStyle): FastRouteMatch? {
        if (!BATTERY_REGEX.matches(lower)) return null
        return FastRouteMatch(
            toolName = "get_battery_status",
            args = buildJsonObject {},
            formatReply = { res ->
                if (!res.success) {
                    res.output.errorText() ?: "Couldn't read battery telemetry right now, sir."
                } else {
                    val pct = res.output["percentage"]?.jsonPrimitive?.intOrNull ?: 0
                    val charging = res.output["isCharging"]?.jsonPrimitive?.booleanOrNull == true
                    val temp = res.output["temperatureCelsius"]?.jsonPrimitive?.content
                    when (style) {
                        ReplyStyle.HINDI -> {
                            val state = if (charging) "चार्जिंग पर है" else "बैटरी मोड पर है"
                            val tempPart = temp?.let { ", तापमान ${it}°C" }.orEmpty()
                            listOf(
                                "बैटरी अभी $pct% पर आराम से चल रही है, सर ($state$tempPart)।",
                                "पावर कोर $pct% है, सर ($state$tempPart)—फिलहाल चिंता की कोई बात नहीं।"
                            ).random()
                        }
                        ReplyStyle.HINGLISH -> {
                            val state = if (charging) "charging pe hai" else "unplugged hai"
                            val tempPart = temp?.let { ", temp ${it}°C" }.orEmpty()
                            if (pct >= 60) {
                                "Sitting comfortably at $pct% battery, sir ($state$tempPart)—kaafi juice bacha hai aaj ke plans ke liye."
                            } else if (pct >= 25) {
                                "Battery $pct% hai, sir ($state$tempPart). Abhi solid chalega, par charger nazar mein rakhna."
                            } else {
                                "Heads up, sir—battery sirf $pct% bachi hai ($state$tempPart). Arc reactor thoda bhookha lag raha hai!"
                            }
                        }
                        ReplyStyle.ENGLISH -> {
                            val state = if (charging) "charging" else "on battery"
                            val tempPart = temp?.let { ", ${it}°C" }.orEmpty()
                            when {
                                pct >= 70 -> listOf(
                                    "Sitting comfortably at $pct percent, sir ($state$tempPart). Plenty of juice left for whatever chaos you have planned.",
                                    "Power reserves at a healthy $pct percent, sir ($state$tempPart). Ready for overtime."
                                ).random()
                                pct >= 25 -> listOf(
                                    "Currently at $pct percent, sir ($state$tempPart). Enough to keep us dangerous for a while.",
                                    "Battery stands at $pct percent, sir ($state$tempPart). Smooth sailing—for now."
                                ).random()
                                else -> "Down to $pct percent, sir ($state$tempPart). Might I gently suggest finding a wall outlet before we go dark?"
                            }
                        }
                    }
                }
            }
        )
    }

    private fun matchContactCount(lower: String, style: ReplyStyle): FastRouteMatch? {
        if (!CONTACT_COUNT_REGEX.matches(lower)) return null
        return FastRouteMatch(
            toolName = "count_contacts",
            args = buildJsonObject {},
            formatReply = { res ->
                if (!res.success) {
                    res.output.errorText() ?: "Grant Contacts permission in Setup to count contacts."
                } else {
                    val count = res.output["contactCount"]?.jsonPrimitive?.intOrNull ?: 0
                    when (style) {
                        ReplyStyle.HINDI -> "आपके फोन में $count कॉन्टैक्ट्स सेव हैं।"
                        ReplyStyle.HINGLISH -> "Aapke phone mein $count contacts saved hain."
                        ReplyStyle.ENGLISH -> "You have $count contacts saved on your phone."
                    }
                }
            }
        )
    }

    private fun matchVolume(lower: String, style: ReplyStyle): FastRouteMatch? {
        VOLUME_SET_REGEX.matchEntire(lower)?.let { match ->
            val stream = normalizeStream(match.groupValues[1])
            val pct = match.groupValues[2].toIntOrNull()?.coerceIn(0, 100) ?: return null
            return volumeMatch(stream, pct, style)
        }

        if (VOLUME_MUTE_REGEX.matches(lower)) {
            return volumeMatch("media", 0, style)
        }
        if (VOLUME_MAX_REGEX.matches(lower)) {
            return volumeMatch("media", 100, style)
        }
        if (VOLUME_UP_REGEX.matches(lower)) {
            val target = (toolExecutor.getVolumePercent("media") + VOLUME_STEP_PERCENT).coerceAtMost(100)
            return volumeMatch("media", target, style)
        }
        if (VOLUME_DOWN_REGEX.matches(lower)) {
            val target = (toolExecutor.getVolumePercent("media") - VOLUME_STEP_PERCENT).coerceAtLeast(0)
            return volumeMatch("media", target, style)
        }
        return null
    }

    private fun volumeMatch(stream: String, pct: Int, style: ReplyStyle): FastRouteMatch {
        return FastRouteMatch(
            toolName = "set_volume",
            args = buildJsonObject {
                put("stream", stream)
                put("level_percent", pct)
            },
            formatReply = { res ->
                if (!res.success) {
                    res.output.errorText() ?: "Couldn't change volume."
                } else {
                    val actual = res.output["levelPercent"]?.jsonPrimitive?.intOrNull ?: pct
                    when (style) {
                        ReplyStyle.HINDI -> if (actual == 0) "वॉल्यूम म्यूट कर दिया।" else "वॉल्यूम $actual% कर दिया।"
                        ReplyStyle.HINGLISH -> if (actual == 0) "Volume mute kar diya." else "Volume $actual% kar diya."
                        ReplyStyle.ENGLISH -> if (actual == 0) "Volume muted." else "${stream.replaceFirstChar { it.uppercase() }} volume set to $actual%."
                    }
                }
            }
        )
    }

    private fun matchMediaControl(lower: String, style: ReplyStyle): FastRouteMatch? {
        val action = when {
            MEDIA_PAUSE_REGEX.matches(lower) -> "pause" to Triple("Paused media.", "Gaana pause kar diya.", "मीडिया पॉज़ कर दिया।")
            MEDIA_RESUME_REGEX.matches(lower) -> "play" to Triple("Resuming media.", "Gaana chala diya.", "मीडिया चालू कर दिया।")
            MEDIA_NEXT_REGEX.matches(lower) -> "next" to Triple("Skipping to next track.", "Agla gaana laga diya.", "अगला गाना चला रहे हैं।")
            MEDIA_PREV_REGEX.matches(lower) -> "previous" to Triple("Going to previous track.", "Pichla gaana laga diya.", "पिछला गाना चला रहे हैं।")
            else -> return null
        }
        val (en, hinglish, hi) = action.second
        return FastRouteMatch(
            toolName = "control_media",
            args = buildJsonObject { put("action", action.first) },
            formatReply = { res ->
                if (res.success) {
                    when (style) {
                        ReplyStyle.ENGLISH -> en
                        ReplyStyle.HINGLISH -> hinglish
                        ReplyStyle.HINDI -> hi
                    }
                } else {
                    res.output.errorText() ?: "Couldn't control media playback."
                }
            }
        )
    }

    private fun matchTimer(lower: String, style: ReplyStyle): FastRouteMatch? {
        val match = TIMER_EN_REGEX.matchEntire(lower)
            ?: TIMER_HI_REGEX.matchEntire(lower)
            ?: return null
        val amount = match.groupValues[1].toIntOrNull() ?: return null
        val unit = match.groupValues[2].lowercase()
        val seconds = when {
            unit.startsWith("h") || unit.contains("घं") -> amount * 3600
            unit.startsWith("m") || unit.contains("मिन") -> amount * 60
            else -> amount
        }
        if (seconds !in 1..86_400) return null

        val unitLabel = when {
            unit.startsWith("h") || unit.contains("घं") -> if (amount == 1) "hour" else "hours"
            unit.startsWith("m") || unit.contains("मिन") -> if (amount == 1) "minute" else "minutes"
            else -> if (amount == 1) "second" else "seconds"
        }
        val label = "$amount $unitLabel timer"

        return FastRouteMatch(
            toolName = "set_timer",
            args = buildJsonObject {
                put("seconds", seconds)
                put("label", label)
            },
            formatReply = { res ->
                if (!res.success) {
                    res.output.errorText() ?: "Couldn't set the timer."
                } else {
                    val formatted = res.output["formatted"]?.jsonPrimitive?.content ?: label
                    when (style) {
                        ReplyStyle.HINDI -> "$formatted का टाइमर सेट हो गया।"
                        ReplyStyle.HINGLISH -> "$formatted ka timer laga diya."
                        ReplyStyle.ENGLISH -> "Timer set for $formatted."
                    }
                }
            }
        )
    }

    private fun parseToggle(lower: String, targetPattern: String): Boolean? {
        Regex("^(?:turn|switch)\\s+(on|off)\\s+(?:the\\s+)?(?:$targetPattern)$")
            .matchEntire(lower)?.let { return it.groupValues[1] == "on" }
        Regex("^(?:turn|switch)\\s+(?:the\\s+)?(?:$targetPattern)\\s+(on|off)$")
            .matchEntire(lower)?.let { return it.groupValues[1] == "on" }
        Regex("^(enable|disable)\\s+(?:the\\s+)?(?:$targetPattern)$")
            .matchEntire(lower)?.let { return it.groupValues[1] == "enable" }
        Regex("^(?:the\\s+)?(?:$targetPattern)\\s+(on|off)$")
            .matchEntire(lower)?.let { return it.groupValues[1] == "on" }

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
                    res.openedSettingsPanel() -> settingsPanelReply("Network & Private DNS", "नेटवर्क और प्राइवेट डीएनएस", style)
                    res.success -> when (style) {
                        ReplyStyle.HINDI -> "प्राइवेट डीएनएस $label पर सेट हो गया।"
                        ReplyStyle.HINGLISH -> "Private DNS $label set kar diya."
                        ReplyStyle.ENGLISH -> "Private DNS set to $label."
                    }
                    else -> res.output.errorText() ?: "Couldn't update Private DNS."
                }
            }
        )
    }

    private fun matchGlyph(lower: String, style: ReplyStyle): FastRouteMatch? {
        if (GLYPH_BATTERY_REGEX.matches(lower)) {
            return FastRouteMatch(
                toolName = "show_battery_on_glyph",
                args = buildJsonObject {},
                formatReply = { res ->
                    if (res.success) {
                        val pct = res.output["brightness"]?.jsonPrimitive?.intOrNull ?: 0
                        when (style) {
                            ReplyStyle.HINDI -> "बैटरी ($pct%) ग्लिफ़ बार पर दिख रही है, सर।"
                            ReplyStyle.HINGLISH -> "Battery ($pct%) Glyph bar pe dikha di hai, sir."
                            ReplyStyle.ENGLISH -> "Battery level ($pct%) displayed on the Glyph bar, sir."
                        }
                    } else {
                        res.output.errorText() ?: "Glyph unsupported on this device."
                    }
                }
            )
        }

        val patternMatch = when {
            GLYPH_OFF_REGEX.matches(lower) -> "off" to Triple("Glyph lights off, sir.", "Glyph band kar diya, sir.", "ग्लिफ़ लाइट बंद कर दी है, सर।")
            GLYPH_TORCH_REGEX.matches(lower) -> "torch" to Triple("Glyph torch engaged, sir.", "Glyph torch chalu hai, sir.", "ग्लिफ़ टॉर्च चालू है, सर।")
            GLYPH_DIM_REGEX.matches(lower) -> "dim" to Triple("Glyph dimmed for night mode, sir.", "Glyph dim kar diya, sir.", "ग्लिफ़ लाइट धीमी कर दी है, सर।")
            GLYPH_PULSE_REGEX.matches(lower) -> "arc_pulse" to Triple("Arc pulse active, sir.", "Glyph arc pulse chalu hai, sir.", "ग्लिफ़ आर्क पल्स चालू है, सर।")
            GLYPH_WAVE_REGEX.matches(lower) -> "wave" to Triple("Glyph wave running, sir.", "Glyph wave chalu hai, sir.", "ग्लिफ़ वेव चालू है, सर।")
            GLYPH_BREATHE_REGEX.matches(lower) -> "breathe" to Triple("Glyph breathing loop engaged, sir.", "Glyph breathe mode chalu hai, sir.", "ग्लिफ़ ब्रीदिंग लूप चालू है, सर।")
            GLYPH_SOS_REGEX.matches(lower) -> "sos" to Triple("Glyph SOS signal engaged, sir.", "Glyph SOS chalu kar diya, sir.", "ग्लिफ़ एसओएस सिग्नल चालू है, सर।")
            GLYPH_BLINK_REGEX.matches(lower) -> "double_blink" to Triple("Double-blink sent, sir.", "Glyph blink kar diya, sir.", "ग्लिफ़ ब्लिंक कर दिया, सर।")
            GLYPH_ON_REGEX.matches(lower) -> "torch" to Triple("Glyph lights online, sir.", "Peeche ki light chalu hai, sir.", "पीछे की ग्लिफ़ लाइट चालू है, सर।")
            else -> return null
        }

        val (pattern, labels) = patternMatch
        val (en, hinglish, hi) = labels
        return FastRouteMatch(
            toolName = "set_glyph_pattern",
            args = buildJsonObject { put("pattern", pattern) },
            formatReply = { res ->
                if (res.success) {
                    when (style) {
                        ReplyStyle.ENGLISH -> en
                        ReplyStyle.HINGLISH -> hinglish
                        ReplyStyle.HINDI -> hi
                    }
                } else {
                    res.output.errorText() ?: "Glyph unsupported on this device."
                }
            }
        )
    }

    private fun matchOpenSettings(lower: String, style: ReplyStyle): FastRouteMatch? {
        val target = when {
            DEVELOPER_SETTINGS_REGEX.matches(lower) -> "developer" to Triple("Developer Options", "Developer Options", "डेवलपर ऑप्शन")
            WIFI_SETTINGS_REGEX.matches(lower) -> "wifi" to Triple("Wi-Fi Settings", "Wi-Fi settings", "वाई-फाई सेटिंग्स")
            BLUETOOTH_SETTINGS_REGEX.matches(lower) -> "bluetooth" to Triple("Bluetooth Settings", "Bluetooth settings", "ब्लूटूथ सेटिंग्स")
            DISPLAY_SETTINGS_REGEX.matches(lower) -> "display" to Triple("Display Settings", "Display settings", "डिस्प्ले सेटिंग्स")
            SOUND_SETTINGS_REGEX.matches(lower) -> "sound" to Triple("Sound Settings", "Sound settings", "साउंड सेटिंग्स")
            BATTERY_SETTINGS_REGEX.matches(lower) -> "battery" to Triple("Battery Saver Settings", "Battery saver settings", "बैटरी सेवर सेटिंग्स")
            APPS_SETTINGS_REGEX.matches(lower) -> "apps" to Triple("Apps Settings", "Apps settings", "ऐप्स सेटिंग्स")
            ACCESSIBILITY_SETTINGS_REGEX.matches(lower) -> "accessibility" to Triple("Accessibility Settings", "Accessibility settings", "एक्सेसिबिलिटी सेटिंग्स")
            NETWORK_DNS_SETTINGS_REGEX.matches(lower) -> "network" to Triple("Network & Private DNS Settings", "Network & Private DNS settings", "नेटवर्क और प्राइवेट डीएनएस सेटिंग्स")
            else -> return null
        }

        val (page, labels) = target
        val (en, hinglish, hi) = labels
        return FastRouteMatch(
            toolName = "open_settings_page",
            args = buildJsonObject { put("page", page) },
            formatReply = { res ->
                if (res.success) {
                    when (style) {
                        ReplyStyle.ENGLISH -> "Opening $en."
                        ReplyStyle.HINGLISH -> "$hinglish khol raha hoon."
                        ReplyStyle.HINDI -> "$hi खोल रहे हैं।"
                    }
                } else {
                    res.output.errorText() ?: "Couldn't open $en."
                }
            }
        )
    }

    private fun matchGlobalAction(lower: String, style: ReplyStyle): FastRouteMatch? {
        val action = when {
            BACK_REGEX.matches(lower) -> "BACK" to Triple(
                listOf("Stepping back, sir.", "Rewinding one screen for you, sir.").random(),
                "Wapas ja raha hoon, sir—ek kadam peeche.",
                "एक कदम पीछे जा रहे हैं, सर।"
            )
            HOME_REGEX.matches(lower) -> "HOME" to Triple(
                listOf("Returning to home base, sir.", "Back to the launchpad, sir.").random(),
                "Home screen pe wapas, sir—base camp safe hai.",
                "होम स्क्रीन पर वापस आ गए हैं, सर।"
            )
            NOTIFICATIONS_REGEX.matches(lower) -> "NOTIFICATIONS" to Triple(
                listOf("Pulling down your briefing tray, sir.", "Let's see who's demanding your attention, sir.").random(),
                "Notifications khol raha hoon, sir—dekhte hain kaun yaad kar raha hai.",
                "नोटिफिकेशन ट्रे खोल रहे हैं, सर।"
            )
            RECENTS_REGEX.matches(lower) -> "RECENTS" to Triple(
                listOf("Bringing up your active apps, sir.", "Displaying recent workspaces, sir.").random(),
                "Recent apps saamne hain, sir.",
                "रीसेंट ऐप्स खोल दिए हैं, सर।"
            )
            QUICK_SETTINGS_REGEX.matches(lower) -> "QUICK_SETTINGS" to Triple(
                listOf("Quick settings at your fingertips, sir.", "Opening the control deck, sir.").random(),
                "Quick settings khol diya, sir—command deck ready hai.",
                "क्विक सेटिंग्स कंट्रोल खोल दिए हैं, सर।"
            )
            LOCK_SCREEN_REGEX.matches(lower) -> "LOCK_SCREEN" to Triple(
                listOf(
                    "Sealing the screen, sir. Your digital fortress is secure.",
                    "Lockdown engaged, sir. No prying eyes on my watch.",
                    "Screen locked tight, sir. Rest easy."
                ).random(),
                listOf(
                    "Screen lock kar raha hoon, sir—aapki digital privacy ab Stark-level surakshit hai.",
                    "Lockdown active, sir. Phone ab poori tarah vault mein hai."
                ).random(),
                "स्क्रीन लॉक कर रहे हैं, सर—आपकी प्राइवेसी अब पूरी तरह सुरक्षित है।"
            )
            POWER_MENU_REGEX.matches(lower) -> "POWER_DIALOG" to Triple(
                listOf("Power menu summoned, sir. Handle with care.", "Bringing up shutdown options, sir.").random(),
                "Power menu khol diya hai, sir—dhyan se chunna.",
                "पावर मेनू खोल दिया है, सर।"
            )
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
                    res.output.errorText() ?: "Couldn't run ${action.first}. Enable Accessibility Service in Setup, sir."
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
                    ReplyStyle.HINDI -> "$resolved खोल रहे हैं, सर। बताइए आगे क्या हुक्म है।"
                    ReplyStyle.HINGLISH -> listOf(
                        "$resolved khol raha hoon, sir—aapka session ready hai.",
                        "Cueing up $resolved, sir. Kaam karna hai ya thoda timepass?"
                    ).random()
                    ReplyStyle.ENGLISH -> listOf(
                        "Cueing up $resolved, sir. Shall I prepare the workshop playlist, or are we pretending to be productive today?",
                        "Launching $resolved right away, sir. Try not to get too distracted.",
                        "$resolved is up and running, sir. All yours."
                    ).random()
                }
            }
        )
    }

    private fun settingsPanelReply(labelEn: String, labelHi: String, style: ReplyStyle): String = when (style) {
        ReplyStyle.HINDI -> "$labelHi सेटिंग्स खोल दी हैं, सर—सीधे यहीं से बदल लीजिए (साइलेंट टॉगल के लिए Shizuku वैकल्पिक है)।"
        ReplyStyle.HINGLISH -> "$labelEn settings khol diya hai, sir—seedha yahan se toggle kar lo (silent control ke liye Shizuku optional hai)."
        ReplyStyle.ENGLISH -> "I've brought up $labelEn settings, sir—one tap and you're sorted (optional Shizuku handles silent toggles)."
    }

    private fun normalizeStream(raw: String): String = when (raw.lowercase()) {
        "ring", "ringer", "ringtone" -> "ring"
        "alarm" -> "alarm"
        "notification", "notifications" -> "notification"
        else -> "media"
    }

    private fun stripLeadingWakePhrase(input: String): String {
        return WAKE_PREFIX_REGEX.replaceFirst(input.trim(), "")
    }

    private fun normalizePhoneticAliases(input: String): String {
        return input
            .replace(Regex("\\b(?:why\\s+phi|wi\\s+fi|wai\\s+fai)\\b", RegexOption.IGNORE_CASE), "wifi")
            .replace(Regex("\\b(?:glif|gliff|glee\\s*f)\\b", RegexOption.IGNORE_CASE), "glyph")
            .replace(Regex("\\block\\s+down\\b", RegexOption.IGNORE_CASE), "lockdown")
    }

    private fun ToolExecutionResult.openedSettingsPanel(): Boolean {
        return output["method"]?.jsonPrimitive?.content == "settings_panel"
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
        private const val MAX_LOCAL_LENGTH = 90
        private const val VOLUME_STEP_PERCENT = 15
        private const val ADGUARD_DNS_HOST = "dns.adguard-dns.com"

        private const val FLASHLIGHT_TARGET = "flashlight|torch|flash\\s*light|light|टॉर्च|फ्लैशलाइट"
        private const val WIFI_TARGET = "wi[- ]?fi|वाई[- ]?फाई|वाईफाई"
        private const val BLUETOOTH_TARGET = "bluetooth|blue\\s+tooth|ब्लूटूथ"

        private val WAKE_PREFIX_REGEX = Regex(
            pattern = "^(?:(?:hey|ok|okay|hi|yo|सुनो|हे)[,\\s]+)?(?:jarvis|jarvish|jarves|jarvies|जार्विस)\\b[\\s,.:!?।-]*",
            option = RegexOption.IGNORE_CASE
        )

        private val LOCAL_GREETING_REGEX = Regex(
            pattern = "^(?:hey|hi|hello|yo|ok|okay|namaste|suno|sunno|wake\\s+up|good\\s+(?:morning|afternoon|evening)|हे|हेलो|हाय|नमस्ते|सुनो)(?:\\s+(?:jarvis|jarvish|jarves|jarvies|जार्विस|there|buddy|sir))?$|^(?:jarvis|jarvish|jarves|jarvies|जार्विस)(?:\\s+(?:wake\\s+up|are\\s+you\\s+there|you\\s+there))?$",
            option = RegexOption.IGNORE_CASE
        )

        private val HINGLISH_MARKER_REGEX = Regex(
            "\\b(karo|kar\\s+do|chalu|band|jalao|jalo|bujhao|kholo|jao|ghar|wapas|piche|peeche|dikhao|lagao|kitni|kitna|kitne|hai|hain|badhao|kam|awaz|gaana|roko|agla|pichla|mere|aapke)\\b"
        )

        private val COMPOUND_REGEX = Regex(
            "\\b(and|then|after|also|while|because|before|aur|phir|fir)\\b"
        )

        private val COMPLEX_OPEN_GUARD_REGEX = Regex(
            "\\b(search|send|type|write|message|email|call|scroll|click|tap|read|what|how|why|when|where|alarm|timer|play)\\b"
        )

        private val BATTERY_REGEX = Regex(
            "^(?:(?:check|show|get|what(?:'s|\\s+is)(?:\\s+my)?|how\\s+much(?:\\s+is)?(?:\\s+my)?)\\s+)?battery(?:\\s+(?:percentage|level|status|left|charge))?(?:\\s+(?:kitni|kitna)\\s+hai)?$|^(?:(?:charge|charging)\\s+kitna\\s+hai)$|^(?:बैटरी(?:\\s+कितनी\\s+है|\\s+लेवल|\\s+स्टेटस)?)$"
        )

        private val CONTACT_COUNT_REGEX = Regex(
            "^(?:(?:count|total)(?:\\s+my)?\\s+contacts|contacts\\s+count|how\\s+many\\s+contacts(?:\\s+(?:do\\s+i\\s+have|are\\s+(?:there|on\\s+my\\s+phone|saved)))?|(?:mere\\s+phone\\s+(?:mein|me|par)\\s+)?kitne\\s+contacts?(?:\\s+hai|\\s+hain|\\s+saved\\s+hain)?|कितने\\s+कॉन्टैक्ट(?:्स)?(?:\\s+हैं)?|कॉन्टैक्ट(?:्स)?\\s+गिनो)$"
        )

        private val VOLUME_SET_REGEX = Regex(
            "^(?:set\\s+)?(?:(media|music|ring|ringer|ringtone|alarm|notification)\\s+)?volume\\s+(?:to\\s+)?(\\d{1,3})\\s*(?:%|percent)?(?:\\s+karo|\\s+kar\\s+do)?$"
        )
        private val VOLUME_UP_REGEX = Regex(
            "^(?:volume\\s+up|increase\\s+(?:the\\s+)?volume|raise\\s+(?:the\\s+)?volume|turn\\s+up\\s+(?:the\\s+)?volume|louder|(?:volume|awaz)\\s+badhao(?:\\s+karo)?|(?:आवाज|वॉल्यूम)\\s+बढ़ाओ)$"
        )
        private val VOLUME_DOWN_REGEX = Regex(
            "^(?:volume\\s+down|decrease\\s+(?:the\\s+)?volume|lower\\s+(?:the\\s+)?volume|turn\\s+down\\s+(?:the\\s+)?volume|quieter|(?:volume|awaz)\\s+kam(?:\\s+karo)?|(?:आवाज|वॉल्यूम)\\s+कम\\s+करो)$"
        )
        private val VOLUME_MUTE_REGEX = Regex(
            "^(?:mute(?:\\s+(?:the\\s+)?(?:volume|media|phone|audio))?|silence(?:\\s+(?:the\\s+)?media)?|(?:volume|awaz)\\s+band(?:\\s+karo)?|mute\\s+karo|म्यूट\\s+करो|आवाज\\s+बंद\\s+करो)$"
        )
        private val VOLUME_MAX_REGEX = Regex(
            "^(?:max(?:imum)?\\s+volume|full\\s+volume|volume\\s+(?:max|full)(?:\\s+karo)?)$"
        )

        private val MEDIA_PAUSE_REGEX = Regex(
            "^(?:pause(?:\\s+(?:the\\s+)?(?:music|song|video|media))?|stop\\s+(?:the\\s+)?(?:music|song)|(?:gaana|song|music)\\s+(?:pause|roko|band)(?:\\s+karo)?|गाना\\s+(?:पॉज़|रोको)(?:\\s+करो)?)$"
        )
        private val MEDIA_RESUME_REGEX = Regex(
            "^(?:resume(?:\\s+(?:the\\s+)?(?:music|song|video|media))?|play\\s+(?:the\\s+)?(?:music|song)|(?:gaana|music)\\s+(?:chalu|resume)(?:\\s+karo)?|गाना\\s+चलाओ)$"
        )
        private val MEDIA_NEXT_REGEX = Regex(
            "^(?:next(?:\\s+(?:song|track|music|video))?|skip(?:\\s+(?:this\\s+)?(?:song|track))?|agla\\s+gaana(?:\\s+lagao)?|अगला\\s+गाना)$"
        )
        private val MEDIA_PREV_REGEX = Regex(
            "^(?:prev(?:ious)?(?:\\s+(?:song|track|music|video))?|pichla\\s+gaana(?:\\s+lagao)?|पिछला\\s+गाना)$"
        )

        private val TIMER_EN_REGEX = Regex(
            "^(?:set\\s+(?:a\\s+)?)?timer(?:\\s+for)?\\s+(\\d{1,4})\\s*(seconds?|secs?|s|minutes?|mins?|m|hours?|hrs?|h)$"
        )
        private val TIMER_HI_REGEX = Regex(
            "^(?:set\\s+(?:a\\s+)?)?(\\d{1,4})\\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?|सेकंड|मिनट|घंटे|घंटा)\\s*(?:ka\\s+|का\\s+)?timer(?:\\s+lagao|\\s+set\\s+karo|\\s+लगाओ)?$"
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

        private val GLYPH_BATTERY_REGEX = Regex(
            "^(?:show\\s+battery\\s+on\\s+glyph|battery\\s+on\\s+glyph|glyph\\s+battery(?:\\s+level)?|battery\\s+glyph\\s+(?:pe|par)\\s+dikhao|glyph\\s+(?:pe|par)\\s+battery\\s+dikhao|बैटरी\\s+ग्लिफ़\\s+पर\\s+दिखाओ)$"
        )
        private val GLYPH_OFF_REGEX = Regex(
            "^(?:(?:turn|switch)\\s+off\\s+(?:the\\s+)?(?:glyph(?:\\s+lights?)?|back\\s+lights?)|glyph\\s+(?:off|band(?:\\s+karo)?)|back\\s+light\\s+(?:off|band(?:\\s+karo)?)|peeche\\s+ki\\s+light\\s+band(?:\\s+karo)?|पीछे\\s+की\\s+लाइट\\s+बंद(?:\\s+करो)?)$"
        )
        private val GLYPH_TORCH_REGEX = Regex(
            "^(?:glyph\\s+torch|turn\\s+on\\s+glyph\\s+torch|glyph\\s+full\\s+on|ग्लिफ़\\s+टॉर्च)$"
        )
        private val GLYPH_DIM_REGEX = Regex(
            "^(?:glyph\\s+(?:dim|night\\s*light|low)|dim\\s+glyph)$"
        )
        private val GLYPH_PULSE_REGEX = Regex(
            "^(?:glyph\\s+(?:arc\\s+)?pulse|arc\\s+pulse\\s+glyph)$"
        )
        private val GLYPH_WAVE_REGEX = Regex(
            "^(?:glyph\\s+(?:wave|chase))$|^wave\\s+glyph$"
        )
        private val GLYPH_BREATHE_REGEX = Regex(
            "^(?:glyph\\s+(?:breathe|breathing))$|^breathe\\s+glyph$"
        )
        private val GLYPH_SOS_REGEX = Regex(
            "^(?:glyph\\s+sos|sos\\s+(?:on\\s+)?glyph)$"
        )
        private val GLYPH_BLINK_REGEX = Regex(
            "^(?:glyph\\s+(?:double\\s+)?blink|blink\\s+glyph|flash\\s+glyph)$"
        )
        private val GLYPH_ON_REGEX = Regex(
            "^(?:(?:turn|switch)\\s+on\\s+(?:the\\s+)?(?:glyph(?:\\s+lights?)?|back\\s+lights?)|glyph\\s+(?:on|chalu(?:\\s+karo)?)|back\\s+light\\s+(?:on|chalu(?:\\s+karo)?)|peeche\\s+ki\\s+light\\s+(?:jalao|chalu\\s+karo|on)|पीछे\\s+की\\s+लाइट\\s+(?:जलाओ|चालू\\s+करो))$"
        )

        private val DEVELOPER_SETTINGS_REGEX = Regex(
            "^(?:(?:open|go\\s+to|show)\\s+(?:the\\s+)?)?(?:developer\\s+options?|developer\\s+settings?|dev\\s+options?)(?:\\s+kholo|\\s+dikhao|\\s+खोलो)?$"
        )
        private val WIFI_SETTINGS_REGEX = Regex(
            "^(?:(?:open|go\\s+to|show)\\s+(?:the\\s+)?)?wi[- ]?fi\\s+(?:settings?|panel)(?:\\s+kholo|\\s+खोलो)?$"
        )
        private val BLUETOOTH_SETTINGS_REGEX = Regex(
            "^(?:(?:open|go\\s+to|show)\\s+(?:the\\s+)?)?bluetooth\\s+settings?(?:\\s+kholo|\\s+खोलो)?$"
        )
        private val DISPLAY_SETTINGS_REGEX = Regex(
            "^(?:(?:open|go\\s+to|show)\\s+(?:the\\s+)?)?(?:display|screen|brightness)\\s+settings?(?:\\s+kholo|\\s+खोलो)?$"
        )
        private val SOUND_SETTINGS_REGEX = Regex(
            "^(?:(?:open|go\\s+to|show)\\s+(?:the\\s+)?)?(?:sound|audio|ringtone)\\s+settings?(?:\\s+kholo|\\s+खोलो)?$"
        )
        private val BATTERY_SETTINGS_REGEX = Regex(
            "^(?:(?:open|go\\s+to|show)\\s+(?:the\\s+)?)?battery(?:\\s+saver)?\\s+settings?(?:\\s+kholo|\\s+खोलो)?$|^(?:open|show)\\s+battery\\s+saver$"
        )
        private val APPS_SETTINGS_REGEX = Regex(
            "^(?:(?:open|go\\s+to|show)\\s+(?:the\\s+)?)?(?:apps?|applications?)\\s+settings?(?:\\s+kholo|\\s+खोलो)?$"
        )
        private val ACCESSIBILITY_SETTINGS_REGEX = Regex(
            "^(?:(?:open|go\\s+to|show)\\s+(?:the\\s+)?)?accessibility(?:\\s+settings?)?(?:\\s+kholo|\\s+खोलो)?$"
        )
        private val NETWORK_DNS_SETTINGS_REGEX = Regex(
            "^(?:(?:open|go\\s+to|show)\\s+(?:the\\s+)?)?(?:network|wireless|private\\s+dns|dns)\\s+settings?(?:\\s+kholo|\\s+खोलो)?$"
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
            "^(?:lockdown|lock\\s*down|initiate\\s+lockdown|activate\\s+lockdown|lock(?:\\s+my|\\s+the)?\\s+(?:phone|screen|device)|turn\\s+off(?:\\s+my|\\s+the)?\\s+screen|screen\\s+(?:off|lock\\s+karo|band\\s+karo)|phone\\s+lock\\s+karo|फोन\\s+लॉक\\s+करो|स्क्रीन\\s+बंद\\s+करो|लॉकडाउन)$"
        )
        private val LIST_ALIASES_REGEX = Regex(
            "^(?:list|show)(?:\\s+my)?\\s+aliases$|^my\\s+aliases$"
        )
        private val ALIAS_TEACH_EN_REGEX = Regex(
            "^(?:when\\s+i\\s+say|whenever\\s+i\\s+say|remember\\s+alias)\\s+(.+?)\\s+(?:do|run|mean|as|trigger)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
        private val ALIAS_TEACH_EQ_REGEX = Regex(
            "^alias\\s+(.+?)\\s*(?:=|->|→|as|to)\\s*(.+)$",
            RegexOption.IGNORE_CASE
        )
        private val ALIAS_TEACH_HI_REGEX = Regex(
            "^jab\\s+main\\s+(.+?)\\s+bolu(?:n)?\\s+(?:to|toh)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
        private val ALIAS_DELETE_REGEX = Regex(
            "^(?:forget|remove|delete)\\s+alias\\s+(.+)$",
            RegexOption.IGNORE_CASE
        )
        private val POWER_MENU_REGEX = Regex(
            "^(?:open(?:\\s+the)?\\s+power\\s+menu|power\\s+menu(?:\\s+kholo)?|turn\\s+(?:off\\s+my\\s+phone|my\\s+phone\\s+off)|power\\s+off|shut\\s+down(?:\\s+my\\s+phone)?|phone\\s+(?:band\\s+karo|switch\\s+off\\s+karo)|फोन\\s+बंद\\s+करो)$"
        )

        private val OPEN_APP_EN_REGEX = Regex("^(?:open|launch|start)\\s+(?:the\\s+)?(.+?)(?:\\s+app)?$")
        private val OPEN_APP_HI_REGEX = Regex("^(.+?)\\s+(?:kholo|open\\s+karo|chalu\\s+karo|खोलो|चालू\\s+करो)$")

        private val SCAN_THIS_REGEX = Regex(
            "^(?:scan\\s+this|diagnostic\\s+scan|open\\s+scanner|scan\\s+target|ise\\s+scan\\s+karo|isey\\s+scan\\s+karo|स्कैन\\s+करो)$"
        )
        private val HOUSE_PARTY_REGEX = Regex(
            "^(?:(?:initiate|activate|run|start|execute)\\s+)?(?:the\\s+)?(?:house\\s+party(?:\\s+protocol)?|party\\s+(?:protocol|mode)|party\\s+chalu(?:\\s+karo)?|हाउस\\s+पार्टी(?:\\s+प्रोटोकॉल)?)$"
        )
        private val CLEAN_SLATE_REGEX = Regex(
            "^(?:(?:initiate|activate|run|start|execute)\\s+)?(?:the\\s+)?(?:clean\\s+slate(?:\\s+protocol)?|sab\\s+band(?:\\s+karo|\\s+kar\\s+do)?|क्लीन\\s+स्लेट(?:\\s+प्रोटोकॉल)?)$"
        )
        private val BARN_DOOR_REGEX = Regex(
            "^(?:(?:initiate|activate|run|start|execute)\\s+)?(?:the\\s+)?(?:barn\\s+door(?:\\s+protocol)?|privacy\\s+(?:lockdown|protocol|mode)|बार्न\\s+डोर(?:\\s+प्रोटोकॉल)?)$"
        )
        private val VERONICA_REGEX = Regex(
            "^(?:(?:initiate|activate|run|start|execute|deploy)\\s+)?(?:the\\s+)?(?:veronica(?:\\s+protocol)?|emergency\\s+(?:recovery|protocol)|वेरोनिका(?:\\s+प्रोटोकॉल)?)$"
        )

        private val GAMING_MODE_REGEX = Regex(
            "^(?:(?:start|enable|activate|turn\\s+on|run)\\s+)?(?:the\\s+)?(?:gaming\\s+mode|game\\s+mode(?:\\s+on)?|gaming\\s+start|gaming\\s+(?:chalu|on)(?:\\s+karo)?|गेमिंग\\s+मोड(?:\\s+चालू)?)$"
        )
        private val EXIT_GAMING_REGEX = Regex(
            "^(?:(?:exit|stop|disable|turn\\s+off|end)\\s+)(?:the\\s+)?(?:gaming\\s+mode|game\\s+mode)$|^(?:gaming\\s+mode|game\\s+mode)\\s+(?:off|band(?:\\s+karo)?)$|^(?:stop\\s+gaming|gaming\\s+(?:off|band(?:\\s+karo)?)|गेमिंग\\s+मोड\\s+बंद)$"
        )
        private val STUDY_MODE_REGEX = Regex(
            "^(?:(?:start|enable|activate|turn\\s+on|run)\\s+)?(?:the\\s+)?(?:study\\s+mode(?:\\s+on)?|padhai\\s+mode(?:\\s+on|\\s+chalu(?:\\s+karo)?)?|focus\\s+mode(?:\\s+on)?|focus\\s+lock|स्टडी\\s+मोड|पढ़ाई\\s+मोड)$"
        )
        private val EXIT_STUDY_REGEX = Regex(
            "^(?:(?:exit|stop|disable|turn\\s+off|end)\\s+)(?:the\\s+)?(?:study\\s+mode|padhai\\s+mode|focus\\s+mode|focus\\s+lock)$|^(?:study\\s+mode\\s+(?:off|band(?:\\s+karo)?)|padhai\\s+(?:band(?:\\s+karo)?|mode\\s+(?:off|band))|focus\\s+mode\\s+off|स्टडी\\s+मोड\\s+बंद)$"
        )

        private val RESERVED_OPEN_TARGETS = setOf(
            "notifications", "notification", "quick settings", "power menu",
            "recent apps", "recents", "app switcher", "private dns", "dns",
            "wifi", "wi-fi", "bluetooth", "flashlight", "torch", "light",
            "adguard", "adguard dns", "battery", "contacts", "timer", "volume",
            "music", "song", "media", "developer options", "developer option",
            "developer settings", "dev options", "wifi settings", "wi-fi settings",
            "bluetooth settings", "display settings", "sound settings",
            "battery settings", "battery saver", "apps settings", "app settings",
            "accessibility", "accessibility settings", "network settings",
            "private dns settings", "glyph", "glyph light", "glyph lights",
            "back light", "glyph torch", "lockdown", "lock screen", "lock phone",
            "turn off screen", "screen band karo", "aliases", "house party",
            "clean slate", "barn door", "veronica", "gaming mode", "game mode",
            "study mode", "padhai mode", "focus mode", "focus lock", "scanner",
            "नोटिफिकेशन", "बैटरी", "लॉकडाउन", "गेमिंग मोड", "स्टडी मोड"
        )
    }
}
