package com.jarvis.agent.agent

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.jarvis.agent.BuildConfig
import com.jarvis.agent.ai.AiMatrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ToolCallRecord(
    val name: String,
    val argsJson: String,
    val resultSummary: String,
    val rawResultJson: String,
    val success: Boolean
)

data class AgentRunResult(
    val reply: String,
    val toolCalls: List<ToolCallRecord>,
    val error: String? = null,
    val authError: Boolean = false,
    val silent: Boolean = false,
    val copyableText: String? = null
)

class GeminiAgentClient(
    private val apiKeyProvider: suspend () -> String?,
    private val toolExecutor: ToolExecutor,
    private val matrixProvider: () -> AiMatrix = { AiMatrix.JARVIS },
    private val memoryProvider: () -> String = { "" },
    private val model: String = DEFAULT_MODEL,
    private val maxSteps: Int = MAX_STEPS
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private val prettyJson = Json {
        prettyPrint = true
    }

    private val historyMutex = Mutex()
    private val conversationHistory = mutableListOf<JsonObject>()

    suspend fun clearHistory() {
        historyMutex.withLock {
            conversationHistory.clear()
        }
    }

    /**
     * Performs a lightweight HEAD request to warm up DNS, TLS, and the shared HTTP/2 socket
     * so the first real command skips cold-connection latency.
     */
    suspend fun prewarmConnection() = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(PREWARM_URL)
                .head()
                .build()
            sharedHttpClient.newCall(request).execute().use { /* keep connection warm in pool */ }
        } catch (_: Exception) {
            // Best-effort warmup only; ignore offline/timeout failures.
        }
    }

    /**
     * Records a locally executed FastCommandRouter action using proper structured
     * functionCall / functionResponse parts (never bracketed text prefixes like [tool: ...])
     * so Gemini never mimics fake bracketed tool-call text instead of invoking real tools.
     */
    suspend fun recordExternalTurn(
        userPrompt: String,
        toolRecord: ToolCallRecord,
        reply: String
    ) {
        val parsedArgs = try {
            json.parseToJsonElement(toolRecord.argsJson).jsonObject
        } catch (_: Exception) {
            buildJsonObject {}
        }
        val parsedResponse = try {
            json.parseToJsonElement(toolRecord.rawResultJson).jsonObject
        } catch (_: Exception) {
            buildJsonObject {
                put("success", toolRecord.success)
                put("summary", toolRecord.resultSummary)
            }
        }

        val entries = listOf(
            buildJsonObject {
                put("role", "user")
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", userPrompt) })
                }
            },
            buildJsonObject {
                put("role", "model")
                putJsonArray("parts") {
                    add(
                        buildJsonObject {
                            putJsonObject("functionCall") {
                                put("name", toolRecord.name)
                                put("args", parsedArgs)
                            }
                        }
                    )
                }
            },
            buildJsonObject {
                put("role", "user")
                putJsonArray("parts") {
                    add(
                        buildJsonObject {
                            putJsonObject("functionResponse") {
                                put("name", toolRecord.name)
                                put("response", parsedResponse)
                            }
                        }
                    )
                }
            },
            buildJsonObject {
                put("role", "model")
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", reply) })
                }
            }
        )
        historyMutex.withLock {
            conversationHistory.addAll(entries.map(::compactHistoricalContent))
            trimHistoryLocked()
        }
    }

    /**
     * Executes up to [maxSteps] Gemini generateContent turns for one user prompt.
     * Decrypts the user's API key dynamically per request and never logs or persists it.
     */
    suspend fun runAgent(
        userPrompt: String,
        language: AppLanguage = AppLanguage.AUTO_HINGLISH,
        onStatusUpdate: (String) -> Unit = {},
        onToolCompleted: (ToolCallRecord) -> Unit = {}
    ): AgentRunResult {
        val activeKey = apiKeyProvider()?.trim().orEmpty()
        if (activeKey.isEmpty()) {
            return AgentRunResult(
                reply = "No Gemini API key configured, sir. Tap 'Enter API Key' below to unlock AI chat.",
                toolCalls = emptyList(),
                error = "Missing API key",
                authError = true
            )
        }

        val baseHistory = historyMutex.withLock { conversationHistory.toList() }
        val turnContents = mutableListOf<JsonObject>()
        val executedTools = mutableListOf<ToolCallRecord>()
        var anySilentTool = false
        var latestCopyableText: String? = null

        turnContents.add(
            buildJsonObject {
                put("role", "user")
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", userPrompt) })
                }
            }
        )

        for (step in 1..maxSteps) {
            onStatusUpdate(if (step == 1) "Running…" else "Step $step/$maxSteps…")

            val responseJson = try {
                callGenerateContent(activeKey, baseHistory + turnContents, language)
            } catch (e: GeminiAuthException) {
                return AgentRunResult(
                    reply = "Your Gemini API key was rejected (HTTP ${e.httpCode}). It may be invalid, restricted, or revoked — tap below to re-enter your key.",
                    toolCalls = executedTools,
                    error = "HTTP ${e.httpCode}: API key rejected",
                    authError = true
                )
            } catch (e: Exception) {
                if (isNetworkOfflineException(e)) {
                    return AgentRunResult(
                        reply = offlineReply(language, userPrompt),
                        toolCalls = executedTools,
                        error = null
                    )
                }
                val message = e.message ?: "Network error contacting Gemini API."
                return AgentRunResult(
                    reply = "I hit a snag reaching the uplink just now, sir. Give it another moment and try again.",
                    toolCalls = executedTools,
                    error = message
                )
            }

            val firstCandidate = responseJson["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            val modelContent = firstCandidate?.get("content")?.jsonObject
            val parts = modelContent?.get("parts")?.jsonArray

            if (modelContent == null || parts == null || parts.isEmpty()) {
                val finishReason = firstCandidate?.get("finishReason")?.jsonPrimitive?.content
                val blockReason = responseJson["promptFeedback"]?.jsonObject
                    ?.get("blockReason")?.jsonPrimitive?.content
                val reason = finishReason ?: blockReason ?: "Empty response"
                return AgentRunResult(
                    reply = "No usable response returned ($reason).",
                    toolCalls = executedTools,
                    error = reason
                )
            }

            val functionCalls = parts.mapNotNull { part ->
                (part as? JsonObject)?.get("functionCall")?.jsonObject
            }

            if (functionCalls.isEmpty()) {
                val rawFinalText = parts.mapNotNull { part ->
                    val obj = part as? JsonObject ?: return@mapNotNull null
                    val isThought = obj["thought"]?.jsonPrimitive?.booleanOrNull == true
                    if (isThought) null else obj["text"]?.jsonPrimitive?.content
                }.joinToString("\n").trim()

                val finalText = LEAKED_TOOL_PREFIX_REGEX.replace(rawFinalText, "").trim()

                val reply = finalText.ifBlank {
                    if (executedTools.isNotEmpty()) "Done." else "No text returned."
                }

                turnContents.add(ensureModelRole(modelContent))
                commitHistory(turnContents)

                return AgentRunResult(
                    reply = reply,
                    toolCalls = executedTools,
                    silent = anySilentTool,
                    copyableText = latestCopyableText
                )
            }

            // Preserve raw model content during this turn for thoughtSignature & call ID matching.
            turnContents.add(ensureModelRole(modelContent))

            val responseParts = buildJsonArray {
                for (call in functionCalls) {
                    val callName = call["name"]?.jsonPrimitive?.content.orEmpty()
                    val callId = call["id"]?.jsonPrimitive?.content
                    val args = call["args"]?.jsonObject ?: buildJsonObject {}

                    onStatusUpdate("Running $callName…")
                    val result = toolExecutor.execute(callName, args)
                    if (result.silent) anySilentTool = true
                    if (!result.copyableText.isNullOrBlank()) {
                        latestCopyableText = result.copyableText
                    }

                    val record = ToolCallRecord(
                        name = callName,
                        argsJson = formatPretty(args),
                        resultSummary = result.summary,
                        rawResultJson = formatPretty(result.output),
                        success = result.success
                    )
                    executedTools.add(record)
                    onToolCompleted(record)

                    add(
                        buildJsonObject {
                            putJsonObject("functionResponse") {
                                if (!callId.isNullOrBlank()) {
                                    put("id", callId)
                                }
                                put("name", callName)
                                put("response", result.output)
                            }
                        }
                    )
                }
            }

            turnContents.add(
                buildJsonObject {
                    put("role", "user")
                    put("parts", responseParts)
                }
            )
        }

        val completed = executedTools.joinToString("; ") { it.resultSummary }
        val limitText = if (completed.isNotBlank()) {
            "Stopped after $maxSteps steps. Completed: $completed."
        } else {
            "Stopped after $maxSteps steps without completing the task."
        }
        return AgentRunResult(
            reply = limitText,
            toolCalls = executedTools,
            error = "Max steps ($maxSteps) reached"
        )
    }

    /**
     * Single-shot ephemeral Gemini Vision analysis for in-memory screen captures.
     * The JPEG Base64 payload is sent once and never persisted or added to chat history.
     */
    suspend fun analyzeScreenshot(
        jpegBase64: String,
        question: String,
        language: AppLanguage = AppLanguage.AUTO_HINGLISH
    ): Result<String> = withContext(Dispatchers.IO) {
        val activeKey = apiKeyProvider()?.trim().orEmpty()
        if (activeKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No Gemini API key configured."))
        }
        val langNote = when (language) {
            AppLanguage.HINDI_IN -> "Respond concisely in Hindi (Devanagari)."
            AppLanguage.ENGLISH_IN -> "Respond concisely in crisp British butler English."
            AppLanguage.AUTO_HINGLISH -> "Respond concisely in the same language as the user's question (English, Hindi, or Hinglish)."
        }

        try {
            val payload = buildJsonObject {
                putJsonArray("contents") {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            putJsonArray("parts") {
                                add(
                                    buildJsonObject {
                                        put("text", "Answer this question about the attached phone screenshot clearly and briefly. $langNote\nQuestion: $question")
                                    }
                                )
                                add(
                                    buildJsonObject {
                                        putJsonObject("inlineData") {
                                            put("mimeType", "image/jpeg")
                                            put("data", jpegBase64)
                                        }
                                    }
                                )
                            }
                        }
                    )
                }
                if (supportsThinkingLevel(model)) {
                    putJsonObject("generationConfig") {
                        putJsonObject("thinkingConfig") {
                            put("thinkingLevel", DEFAULT_THINKING_LEVEL)
                        }
                    }
                }
            }

            val requestBody = json.encodeToString(JsonObject.serializer(), payload)
                .toRequestBody(JSON_MEDIA_TYPE)

            val request = Request.Builder()
                .url("$BASE_URL/$model:generateContent")
                .addHeader("x-goog-api-key", activeKey)
                .addHeader("Content-Type", "application/json")
                .post(requestBody)
                .build()

            sharedHttpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IOException("Vision HTTP ${response.code}: ${extractErrorMessage(rawBody)}")
                    )
                }
                val root = json.parseToJsonElement(rawBody).jsonObject
                val text = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("content")?.jsonObject
                    ?.get("parts")?.jsonArray
                    ?.mapNotNull { part ->
                        val obj = part as? JsonObject ?: return@mapNotNull null
                        if (obj["thought"]?.jsonPrimitive?.booleanOrNull == true) null
                        else obj["text"]?.jsonPrimitive?.content
                    }?.joinToString("\n")?.trim().orEmpty()

                if (text.isBlank()) {
                    Result.failure(IOException("Vision returned an empty description."))
                } else {
                    Result.success(LEAKED_TOOL_PREFIX_REGEX.replace(text, "").trim())
                }
            }
        } catch (e: Exception) {
            if (isNetworkOfflineException(e)) {
                Result.failure(IOException(offlineReply(language, question)))
            } else {
                Result.failure(e)
            }
        }
    }

    /**
     * Generates a crisp, witty 2-3 sentence proactive morning briefing from local context.
     * Does not pollute chat history or invoke device tools.
     */
    suspend fun generateBriefing(
        contextSummary: String,
        language: AppLanguage = AppLanguage.AUTO_HINGLISH
    ): Result<String> = withContext(Dispatchers.IO) {
        val activeKey = apiKeyProvider()?.trim().orEmpty()
        if (activeKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No Gemini API key configured."))
        }
        val matrix = matrixProvider()
        val langRule = when (language) {
            AppLanguage.HINDI_IN -> "Speak in polished Hindi (Devanagari)."
            AppLanguage.ENGLISH_IN -> "Speak in crisp British-butler English."
            AppLanguage.AUTO_HINGLISH -> "Speak in crisp, natural English with subtle Stark butler poise."
        }
        val prompt = """
            ${matrix.personalityInstruction}
            Compose a crisp, lively, witty 2 to 3 sentence morning briefing meant to be spoken aloud on the user's first unlock of the day.
            $langRule
            Include only facts present in this live telemetry (never invent weather, meetings, or names):
            $contextSummary
        """.trimIndent()

        try {
            val payload = buildJsonObject {
                putJsonArray("contents") {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", prompt) })
                            }
                        }
                    )
                }
                if (supportsThinkingLevel(model)) {
                    putJsonObject("generationConfig") {
                        putJsonObject("thinkingConfig") {
                            put("thinkingLevel", DEFAULT_THINKING_LEVEL)
                        }
                    }
                }
            }
            val requestBody = json.encodeToString(JsonObject.serializer(), payload)
                .toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url("$BASE_URL/$model:generateContent")
                .addHeader("x-goog-api-key", activeKey)
                .addHeader("Content-Type", "application/json")
                .post(requestBody)
                .build()

            sharedHttpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IOException("Briefing HTTP ${response.code}: ${extractErrorMessage(rawBody)}")
                    )
                }
                val root = json.parseToJsonElement(rawBody).jsonObject
                val text = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                    ?.get("content")?.jsonObject
                    ?.get("parts")?.jsonArray
                    ?.mapNotNull { part ->
                        val obj = part as? JsonObject ?: return@mapNotNull null
                        if (obj["thought"]?.jsonPrimitive?.booleanOrNull == true) null
                        else obj["text"]?.jsonPrimitive?.content
                    }?.joinToString(" ")?.trim().orEmpty()

                if (text.isBlank()) {
                    Result.failure(IOException("Briefing returned empty text."))
                } else {
                    Result.success(LEAKED_TOOL_PREFIX_REGEX.replace(text, "").trim())
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun callGenerateContent(
        apiKey: String,
        contents: List<JsonObject>,
        language: AppLanguage
    ): JsonObject =
        withContext(Dispatchers.IO) {
            val payload = buildJsonObject {
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", buildSystemPrompt(language)) })
                    }
                }
                put("contents", JsonArray(contents))
                put("tools", toolDeclarations)
                putJsonObject("toolConfig") {
                    putJsonObject("functionCallingConfig") {
                        put("mode", "AUTO")
                    }
                }
                if (supportsThinkingLevel(model)) {
                    putJsonObject("generationConfig") {
                        putJsonObject("thinkingConfig") {
                            put("thinkingLevel", DEFAULT_THINKING_LEVEL)
                        }
                    }
                }
            }

            val requestBody = json.encodeToString(JsonObject.serializer(), payload)
                .toRequestBody(JSON_MEDIA_TYPE)

            val request = Request.Builder()
                .url("$BASE_URL/$model:generateContent")
                .addHeader("x-goog-api-key", apiKey)
                .addHeader("Content-Type", "application/json")
                .post(requestBody)
                .build()

            sharedHttpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errMsg = extractErrorMessage(rawBody)
                    val looksLikeKeyError = response.code == 401 || response.code == 403 ||
                        (response.code == 400 && (
                            errMsg.contains("api key", ignoreCase = true) ||
                                errMsg.contains("api_key", ignoreCase = true) ||
                                errMsg.contains("invalid key", ignoreCase = true)
                            ))
                    if (looksLikeKeyError) {
                        throw GeminiAuthException(response.code, errMsg)
                    }
                    throw IOException("HTTP ${response.code}: $errMsg")
                }
                if (rawBody.isBlank()) {
                    throw IOException("Empty response body from Gemini API.")
                }
                json.parseToJsonElement(rawBody).jsonObject
            }
        }

    private class GeminiAuthException(val httpCode: Int, message: String) : IOException(message)

    private fun ensureModelRole(content: JsonObject): JsonObject {
        if (content.containsKey("role")) return content
        return buildJsonObject {
            put("role", "model")
            content.forEach { (key, value) -> put(key, value) }
        }
    }

    private suspend fun commitHistory(newTurn: List<JsonObject>) {
        // Shrink verbose tool-response payloads once a turn finishes so later prompts stay lean.
        val compactedTurn = newTurn.map(::compactHistoricalContent)
        historyMutex.withLock {
            conversationHistory.addAll(compactedTurn)
            trimHistoryLocked()
        }
    }

    private fun compactHistoricalContent(content: JsonObject): JsonObject {
        val role = content["role"]?.jsonPrimitive?.content ?: return content
        val parts = content["parts"]?.jsonArray ?: return content
        if (role != "user") return content

        var changed = false
        val newParts = buildJsonArray {
            for (part in parts) {
                val obj = part as? JsonObject
                val fnResp = obj?.get("functionResponse")?.jsonObject
                if (fnResp == null) {
                    add(part)
                    continue
                }
                val respObj = fnResp["response"]?.jsonObject
                val serializedLen = respObj?.toString()?.length ?: 0
                if (respObj != null && serializedLen > MAX_HISTORICAL_TOOL_JSON_CHARS) {
                    changed = true
                    val prunedResponse = buildJsonObject {
                        respObj["success"]?.let { put("success", it) }
                        respObj["elementCount"]?.let { put("elementCount", it) }
                        respObj["packageName"]?.let { put("packageName", it) }
                        respObj["output"]?.let { rawOut ->
                            val text = rawOut.toString()
                            if (text.length > 180) {
                                put("output", text.take(160) + "…[pruned]")
                            } else {
                                put("output", rawOut)
                            }
                        }
                        put("pruned", true)
                    }
                    add(
                        buildJsonObject {
                            putJsonObject("functionResponse") {
                                fnResp["id"]?.let { put("id", it) }
                                fnResp["name"]?.let { put("name", it) }
                                put("response", prunedResponse)
                            }
                        }
                    )
                } else {
                    add(part)
                }
            }
        }
        return if (changed) {
            buildJsonObject {
                put("role", role)
                put("parts", newParts)
            }
        } else {
            content
        }
    }

    /**
     * Retains at most the last [MAX_HISTORY_TURNS] plain-text user turns while never
     * splitting a functionCall/functionResponse pair.
     */
    private fun trimHistoryLocked() {
        val turnStarts = conversationHistory.indices.filter { idx ->
            isPlainUserText(conversationHistory[idx])
        }
        if (turnStarts.size > MAX_HISTORY_TURNS) {
            val dropCount = turnStarts[turnStarts.size - MAX_HISTORY_TURNS]
            repeat(dropCount) {
                conversationHistory.removeAt(0)
            }
        }
    }

    private fun isPlainUserText(content: JsonObject): Boolean {
        if (content["role"]?.jsonPrimitive?.content != "user") return false
        val parts = content["parts"]?.jsonArray ?: return false
        return parts.isNotEmpty() && parts.all { part ->
            (part as? JsonObject)?.containsKey("text") == true
        }
    }

    private fun extractErrorMessage(rawBody: String): String {
        return try {
            val root = json.parseToJsonElement(rawBody).jsonObject
            root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content
                ?: rawBody.take(240)
        } catch (_: Exception) {
            rawBody.ifBlank { "Request failed" }.take(240)
        }
    }

    private fun formatPretty(obj: JsonObject): String {
        return try {
            prettyJson.encodeToString(JsonObject.serializer(), obj)
        } catch (_: Exception) {
            obj.toString()
        }
    }

    private fun buildSystemPrompt(language: AppLanguage): String {
        val now = SimpleDateFormat("EEE, MMM d, yyyy HH:mm", Locale.getDefault()).format(Date())
        val languageDirective = when (language) {
            AppLanguage.HINDI_IN ->
                "Reply concisely in polished Hindi (Devanagari script) with calm, courteous butler poise (using 'सर' naturally where fitting)."
            AppLanguage.ENGLISH_IN ->
                "Understand English, Hindi, and Hinglish commands, and reply concisely in crisp British-accented butler English."
            AppLanguage.AUTO_HINGLISH ->
                "You fluently understand English, Hindi (Devanagari), and Hinglish (Romanized Hindi+English). Always reply concisely in the same language and script the user used, carrying the same calm, polite butler poise (using 'sir' / 'सर' sparingly and naturally)."
        }
        val matrix = matrixProvider()
        return buildString {
            appendLine("${matrix.personalityInstruction} (App: JarvisAgent v${BuildConfig.VERSION_NAME}, Active Matrix: ${matrix.displayName}). Local time: $now.")
            appendLine(languageDirective)
            appendLine("Speech-to-text tolerance: The user often speaks Indian English or Hinglish from across a room. Gracefully infer their real intent from slight STT mistakes (e.g. 'jarvish'/'jarves' = Jarvis, 'why phi' = Wi-Fi, 'glif' = Glyph, 'lock down' = lockdown) without ever nitpicking typos.")
            appendLine("Banter rule: NEVER reply with dry one-word or robotic confirmations like 'Done', 'Okay', 'Opening', 'Locked', or 'Secured'. Respond in 1 to 2 crisp, lively, character-driven sentences that stay punchy when read aloud via TTS—and keep the exact same lively poise in Hinglish/Hindi.")
            appendLine("NEVER output bracketed tool names like [global_action: ...] in your text response. Always invoke the actual declared function tool.")
            appendLine("Never claim Shizuku is offline or refuse a task because of earlier chat history. Always call the appropriate live Android API tool first, and only use Shizuku when a tool specifically requires elevated shell access.")
            appendLine("Always prefer direct open_settings_page intents over scrolling through the Settings app with Accessibility.")
            appendLine("Use execute_stark_protocol for House Party Protocol, Clean Slate Protocol, Barn Door Protocol, Veronica, Gaming Mode (gaming_mode / exit_gaming_mode), and Study Mode / Focus Lock (study_mode / exit_study_mode).")
            appendLine("Prefer native Android API tools (execute_stark_protocol, count_contacts, search_contacts, dial_number, get_battery_status, get_device_info, set_volume, control_media, set_timer, set_alarm, toggle_flashlight, search_web, open_youtube_search, compose_whatsapp, send_email_draft, open_settings_page, open_app, read_notifications, reply_notification, capture_and_analyze_screen, set_glyph_light, set_glyph_pattern, show_battery_on_glyph) over run_shell_command.")
            appendLine("When the user asks 'what is on my screen?', 'read this image', or about visual content currently displayed, call capture_and_analyze_screen.")
            appendLine("Use read_notifications to check recent messages/notifications and reply_notification to reply hands-free via RemoteInput.")
            appendLine("Use set_glyph_light, set_glyph_pattern, and show_battery_on_glyph for Nothing Phone (3a) back Glyph LED controls (gracefully reports unsupported on other phones).")
            appendLine("toggle_wifi, toggle_bluetooth, and set_private_dns automatically open the exact Android Settings panel when optional Shizuku isn't active; mention the opened panel clearly instead of saying Shizuku failed.")
            appendLine("Inspect screen elements before clicking or typing in an unseen app. 'down' scrolls to lower content.")
            appendLine("Use global_action LOCK_SCREEN for 'lockdown/lock phone/screen off' and POWER_DIALOG for 'turn off/restart phone/power menu'.")
            appendLine("Be honest if a standard permission (like Contacts) or Accessibility is not enabled yet and point the user to the Setup button.")
            appendLine("Memory rule: Whenever the user shares personal info, name, nickname, preferences, parked location, favorite game, city, or asks you to remember something, call save_user_memory(key, value). Call delete_user_memory(key) when asked to forget something.")
            val knownFacts = memoryProvider().trim()
            if (knownFacts.isNotEmpty()) {
                appendLine(knownFacts)
            }
            append("Keep final replies natural, witty, vivid, and razor-sharp for speech.")
        }
    }

    private fun supportsThinkingLevel(modelId: String): Boolean {
        return modelId.startsWith("gemini-3") || modelId.startsWith("gemini-helium")
    }

    private val toolDeclarations: JsonArray = buildJsonArray {
        add(buildJsonObject {
            putJsonArray("functionDeclarations") {
                add(
                    declareFunction(
                        name = "open_app",
                        description = "Resolve an installed launchable app by name and launch it.",
                        properties = buildJsonObject {
                            putJsonObject("app_name") {
                                put("type", "STRING")
                                put("description", "App name such as Settings, Camera, Spotify, or YouTube.")
                            }
                        },
                        required = listOf("app_name")
                    )
                )
                add(
                    buildJsonObject {
                        put("name", "count_contacts")
                        put(
                            "description",
                            "Count saved contacts with phone numbers directly via ContactsContract (READ_CONTACTS, no Shizuku needed)."
                        )
                    }
                )
                add(
                    declareFunction(
                        name = "search_contacts",
                        description = "Search saved contacts by name or partial number directly via ContactsContract (no Shizuku needed).",
                        properties = buildJsonObject {
                            putJsonObject("name") {
                                put("type", "STRING")
                                put("description", "Contact name or partial number to search.")
                            }
                        },
                        required = listOf("name")
                    )
                )
                add(
                    declareFunction(
                        name = "dial_number",
                        description = "Open the phone dialer pre-filled with a contact's number or raw phone number using Intent.ACTION_DIAL (no Shizuku needed).",
                        properties = buildJsonObject {
                            putJsonObject("name_or_number") {
                                put("type", "STRING")
                                put("description", "Contact name to look up or direct phone number.")
                            }
                        },
                        required = listOf("name_or_number")
                    )
                )
                add(
                    buildJsonObject {
                        put("name", "get_battery_status")
                        put(
                            "description",
                            "Read live battery percentage, charging status, plug source, temperature, and health using BatteryManager (no Shizuku needed)."
                        )
                    }
                )
                add(
                    buildJsonObject {
                        put("name", "get_device_info")
                        put(
                            "description",
                            "Read device manufacturer, model, Android version, security patch, RAM, and free storage (no Shizuku needed)."
                        )
                    }
                )
                add(
                    declareFunction(
                        name = "set_volume",
                        description = "Set Android volume percentage (0-100) via AudioManager (no Shizuku needed).",
                        properties = buildJsonObject {
                            putJsonObject("stream") {
                                put("type", "STRING")
                                put("description", "Audio stream to adjust.")
                                putJsonArray("enum") {
                                    add(JsonPrimitive("media"))
                                    add(JsonPrimitive("ring"))
                                    add(JsonPrimitive("alarm"))
                                    add(JsonPrimitive("notification"))
                                }
                            }
                            putJsonObject("level_percent") {
                                put("type", "INTEGER")
                                put("description", "Volume level from 0 (mute) to 100 (max).")
                            }
                        },
                        required = listOf("stream", "level_percent")
                    )
                )
                add(
                    declareFunction(
                        name = "control_media",
                        description = "Control active media playback via AudioManager media key events (no Shizuku needed).",
                        properties = buildJsonObject {
                            putJsonObject("action") {
                                put("type", "STRING")
                                put("description", "Playback control action.")
                                putJsonArray("enum") {
                                    add(JsonPrimitive("play"))
                                    add(JsonPrimitive("pause"))
                                    add(JsonPrimitive("play_pause"))
                                    add(JsonPrimitive("next"))
                                    add(JsonPrimitive("previous"))
                                    add(JsonPrimitive("stop"))
                                }
                            }
                        },
                        required = listOf("action")
                    )
                )
                add(
                    declareFunction(
                        name = "set_timer",
                        description = "Start a countdown timer using AlarmClock.ACTION_SET_TIMER (no Shizuku needed).",
                        properties = buildJsonObject {
                            putJsonObject("seconds") {
                                put("type", "INTEGER")
                                put("description", "Duration in seconds (1-86400).")
                            }
                            putJsonObject("label") {
                                put("type", "STRING")
                                put("description", "Short label for the timer.")
                            }
                        },
                        required = listOf("seconds", "label")
                    )
                )
                add(
                    declareFunction(
                        name = "set_alarm",
                        description = "Create an alarm using AlarmClock.ACTION_SET_ALARM.",
                        properties = buildJsonObject {
                            putJsonObject("hour") {
                                put("type", "INTEGER")
                                put("description", "Hour (0-23).")
                            }
                            putJsonObject("minute") {
                                put("type", "INTEGER")
                                put("description", "Minute (0-59).")
                            }
                            putJsonObject("label") {
                                put("type", "STRING")
                                put("description", "Alarm label text.")
                            }
                        },
                        required = listOf("hour", "minute", "label")
                    )
                )
                add(
                    declareFunction(
                        name = "toggle_flashlight",
                        description = "Turn the camera torch flashlight on or off.",
                        properties = buildJsonObject {
                            putJsonObject("enabled") {
                                put("type", "BOOLEAN")
                                put("description", "True for ON, false for OFF.")
                            }
                        },
                        required = listOf("enabled")
                    )
                )
                add(
                    declareFunction(
                        name = "search_web",
                        description = "Open a Google search in the default browser.",
                        properties = buildJsonObject {
                            putJsonObject("query") {
                                put("type", "STRING")
                                put("description", "Web search query.")
                            }
                        },
                        required = listOf("query")
                    )
                )
                add(
                    declareFunction(
                        name = "open_youtube_search",
                        description = "Open YouTube search results for a query (in the YouTube app if installed, else browser).",
                        properties = buildJsonObject {
                            putJsonObject("query") {
                                put("type", "STRING")
                                put("description", "Video or music search query.")
                            }
                        },
                        required = listOf("query")
                    )
                )
                add(
                    declareFunction(
                        name = "compose_whatsapp",
                        description = "Open a WhatsApp chat pre-filled with a message via wa.me intent (resolves contact names if READ_CONTACTS is granted).",
                        properties = buildJsonObject {
                            putJsonObject("phone_or_name") {
                                put("type", "STRING")
                                put("description", "Contact name or phone number.")
                            }
                            putJsonObject("message") {
                                put("type", "STRING")
                                put("description", "Pre-filled message text.")
                            }
                        },
                        required = listOf("phone_or_name", "message")
                    )
                )
                add(
                    declareFunction(
                        name = "send_email_draft",
                        description = "Open the default email app with a pre-filled draft via Intent.ACTION_SENDTO.",
                        properties = buildJsonObject {
                            putJsonObject("to") {
                                put("type", "STRING")
                                put("description", "Recipient email address (or empty string if unspecified).")
                            }
                            putJsonObject("subject") {
                                put("type", "STRING")
                                put("description", "Email subject.")
                            }
                            putJsonObject("body") {
                                put("type", "STRING")
                                put("description", "Email body text.")
                            }
                        },
                        required = listOf("to", "subject", "body")
                    )
                )
                add(
                    declareFunction(
                        name = "open_settings_page",
                        description = "Open a specific Android Settings page or quick panel directly in 1 step (always prefer this over scrolling inside Settings). No Shizuku needed.",
                        properties = buildJsonObject {
                            putJsonObject("page") {
                                put("type", "STRING")
                                put("description", "Settings panel/page to open directly.")
                                putJsonArray("enum") {
                                    add(JsonPrimitive("developer"))
                                    add(JsonPrimitive("wifi"))
                                    add(JsonPrimitive("internet"))
                                    add(JsonPrimitive("bluetooth"))
                                    add(JsonPrimitive("network"))
                                    add(JsonPrimitive("private_dns"))
                                    add(JsonPrimitive("accessibility"))
                                    add(JsonPrimitive("sound"))
                                    add(JsonPrimitive("volume"))
                                    add(JsonPrimitive("display"))
                                    add(JsonPrimitive("battery"))
                                    add(JsonPrimitive("apps"))
                                    add(JsonPrimitive("settings"))
                                }
                            }
                        },
                        required = listOf("page")
                    )
                )
                add(
                    buildJsonObject {
                        put("name", "get_screen_elements")
                        put(
                            "description",
                            "Read compact visible/interactive UI nodes on the active screen via Accessibility."
                        )
                    }
                )
                add(
                    declareFunction(
                        name = "click_element",
                        description = "Click the visible UI node matching text or contentDescription (or its clickable parent).",
                        properties = buildJsonObject {
                            putJsonObject("text") {
                                put("type", "STRING")
                                put("description", "Visible text or contentDescription to match.")
                            }
                        },
                        required = listOf("text")
                    )
                )
                add(
                    declareFunction(
                        name = "tap_coordinates",
                        description = "Tap absolute pixel coordinates (x, y) on screen.",
                        properties = buildJsonObject {
                            putJsonObject("x") {
                                put("type", "INTEGER")
                                put("description", "Horizontal pixel coordinate.")
                            }
                            putJsonObject("y") {
                                put("type", "INTEGER")
                                put("description", "Vertical pixel coordinate.")
                            }
                        },
                        required = listOf("x", "y")
                    )
                )
                add(
                    declareFunction(
                        name = "type_text",
                        description = "Enter text into the focused editable field using ACTION_SET_TEXT.",
                        properties = buildJsonObject {
                            putJsonObject("text") {
                                put("type", "STRING")
                                put("description", "Text to insert.")
                            }
                        },
                        required = listOf("text")
                    )
                )
                add(
                    declareFunction(
                        name = "scroll_screen",
                        description = "Swipe to scroll content ('down' reveals lower items, 'up' reveals upper items).",
                        properties = buildJsonObject {
                            putJsonObject("direction") {
                                put("type", "STRING")
                                put("description", "Scroll direction.")
                                putJsonArray("enum") {
                                    add(JsonPrimitive("up"))
                                    add(JsonPrimitive("down"))
                                    add(JsonPrimitive("left"))
                                    add(JsonPrimitive("right"))
                                }
                            }
                        },
                        required = listOf("direction")
                    )
                )
                add(
                    declareFunction(
                        name = "global_action",
                        description = "Execute a system navigation or power action. Use LOCK_SCREEN to lock/turn off the display and POWER_DIALOG to open the Power Off/Restart menu.",
                        properties = buildJsonObject {
                            putJsonObject("action") {
                                put("type", "STRING")
                                put("description", "Global action name.")
                                putJsonArray("enum") {
                                    add(JsonPrimitive("BACK"))
                                    add(JsonPrimitive("HOME"))
                                    add(JsonPrimitive("RECENTS"))
                                    add(JsonPrimitive("NOTIFICATIONS"))
                                    add(JsonPrimitive("QUICK_SETTINGS"))
                                    add(JsonPrimitive("LOCK_SCREEN"))
                                    add(JsonPrimitive("POWER_DIALOG"))
                                }
                            }
                        },
                        required = listOf("action")
                    )
                )
                add(
                    declareFunction(
                        name = "set_private_dns",
                        description = "Configure Android Private DNS silently via optional Shizuku, or automatically open Network & DNS Settings when Shizuku isn't active.",
                        properties = buildJsonObject {
                            putJsonObject("mode") {
                                put("type", "STRING")
                                put("description", "Private DNS mode.")
                                putJsonArray("enum") {
                                    add(JsonPrimitive("off"))
                                    add(JsonPrimitive("opportunistic"))
                                    add(JsonPrimitive("hostname"))
                                }
                            }
                            putJsonObject("hostname") {
                                put("type", "STRING")
                                put("description", "DNS-over-TLS hostname (required when mode is 'hostname', e.g. 'dns.adguard-dns.com').")
                            }
                        },
                        required = listOf("mode")
                    )
                )
                add(
                    declareFunction(
                        name = "toggle_wifi",
                        description = "Toggle Wi-Fi silently via optional Shizuku, or automatically open Android's Wi-Fi panel when Shizuku isn't active.",
                        properties = buildJsonObject {
                            putJsonObject("enabled") {
                                put("type", "BOOLEAN")
                                put("description", "True to enable Wi-Fi, false to disable it.")
                            }
                        },
                        required = listOf("enabled")
                    )
                )
                add(
                    declareFunction(
                        name = "toggle_bluetooth",
                        description = "Toggle Bluetooth silently via optional Shizuku, or automatically open Bluetooth Settings when Shizuku isn't active.",
                        properties = buildJsonObject {
                            putJsonObject("enabled") {
                                put("type", "BOOLEAN")
                                put("description", "True to enable Bluetooth, false to disable it.")
                            }
                        },
                        required = listOf("enabled")
                    )
                )
                add(
                    declareFunction(
                        name = "set_glyph_light",
                        description = "Control Nothing Phone (3a) back Glyph LEDs (exclusive to Nothing Phone 3a / 3a Pro; gracefully reports unsupported on other phones).",
                        properties = buildJsonObject {
                            putJsonObject("state") {
                                put("type", "STRING")
                                put("description", "Desired Glyph state.")
                                putJsonArray("enum") {
                                    add(JsonPrimitive("on"))
                                    add(JsonPrimitive("off"))
                                    add(JsonPrimitive("pulse"))
                                    add(JsonPrimitive("progress"))
                                    add(JsonPrimitive("sos"))
                                    add(JsonPrimitive("blink"))
                                }
                            }
                            putJsonObject("brightness") {
                                put("type", "INTEGER")
                                put("description", "Optional brightness percentage (1-100) for solid on/torch.")
                            }
                        },
                        required = listOf("state")
                    )
                )
                add(
                    declareFunction(
                        name = "set_glyph_pattern",
                        description = "Trigger a tuned Nothing Phone (3a) Glyph LED pattern (exclusive to Nothing Phone 3a / 3a Pro).",
                        properties = buildJsonObject {
                            putJsonObject("pattern") {
                                put("type", "STRING")
                                put("description", "Glyph pattern name.")
                                putJsonArray("enum") {
                                    add(JsonPrimitive("arc_pulse"))
                                    add(JsonPrimitive("wave"))
                                    add(JsonPrimitive("breathe"))
                                    add(JsonPrimitive("double_blink"))
                                    add(JsonPrimitive("torch"))
                                    add(JsonPrimitive("dim"))
                                    add(JsonPrimitive("sos"))
                                    add(JsonPrimitive("off"))
                                }
                            }
                        },
                        required = listOf("pattern")
                    )
                )
                add(
                    buildJsonObject {
                        put("name", "show_battery_on_glyph")
                        put(
                            "description",
                            "Read live battery percentage via BatteryManager and display it on the Nothing Phone (3a) C-strip Glyph progress bar."
                        )
                    }
                )
                add(
                    declareFunction(
                        name = "capture_and_analyze_screen",
                        description = "Take an in-memory screenshot (Android 11+ AccessibilityService) and analyze what is visually shown on the user's screen with Gemini Vision. Bitmap is discarded immediately after analysis.",
                        properties = buildJsonObject {
                            putJsonObject("question") {
                                put("type", "STRING")
                                put("description", "What the user wants to know about the current screen.")
                            }
                        },
                        required = listOf("question")
                    )
                )
                add(
                    declareFunction(
                        name = "read_notifications",
                        description = "Read the latest 15 notifications from the in-memory ring buffer (optional filter by app name or sender). Requires Notification Access.",
                        properties = buildJsonObject {
                            putJsonObject("app_or_sender") {
                                put("type", "STRING")
                                put("description", "Optional filter such as 'WhatsApp', 'Telegram', 'Mom', or leave empty for all recent notifications.")
                            }
                        },
                        required = emptyList()
                    )
                )
                add(
                    declareFunction(
                        name = "reply_notification",
                        description = "Send a hands-free reply to a recent active notification using Android RemoteInput. Requires Notification Access.",
                        properties = buildJsonObject {
                            putJsonObject("sender") {
                                put("type", "STRING")
                                put("description", "Sender name, title, or app label to reply to.")
                            }
                            putJsonObject("reply_text") {
                                put("type", "STRING")
                                put("description", "Exact reply message text to send.")
                            }
                        },
                        required = listOf("sender", "reply_text")
                    )
                )
                add(
                    declareFunction(
                        name = "execute_stark_protocol",
                        description = "Run a Stark Protocol or smart mode: house_party (max brightness/volume, music app, Glyph light show), clean_slate (Wi-Fi/BT off, min brightness, Glyph off, lock screen), barn_door (stop mic, mute audio, DND, silent reply), veronica (battery check, Glyph SOS, dim, emergency SMS draft), gaming_mode (DND on, mute calls/alerts, boost game audio 85%, Glyph pulse), exit_gaming_mode (restore DND/volumes), study_mode (DND on & Focus Lock blocking distracting apps), or exit_study_mode (stop Focus Lock and restore DND).",
                        properties = buildJsonObject {
                            putJsonObject("protocol") {
                                put("type", "STRING")
                                put("description", "Protocol or smart mode ID.")
                                putJsonArray("enum") {
                                    add(JsonPrimitive("house_party"))
                                    add(JsonPrimitive("clean_slate"))
                                    add(JsonPrimitive("barn_door"))
                                    add(JsonPrimitive("veronica"))
                                    add(JsonPrimitive("gaming_mode"))
                                    add(JsonPrimitive("exit_gaming_mode"))
                                    add(JsonPrimitive("study_mode"))
                                    add(JsonPrimitive("exit_study_mode"))
                                }
                            }
                        },
                        required = listOf("protocol")
                    )
                )
                add(
                    declareFunction(
                        name = "save_user_memory",
                        description = "Save a personal fact or preference about the user to local on-device DataStore memory (e.g. name, nickname, parked bike location, favorite game, city, or anything they ask you to remember).",
                        properties = buildJsonObject {
                            putJsonObject("key") {
                                put("type", "STRING")
                                put("description", "Short label/key such as 'name', 'nickname', 'bike_location', 'favorite_game', or 'city'.")
                            }
                            putJsonObject("value") {
                                put("type", "STRING")
                                put("description", "Value to remember.")
                            }
                        },
                        required = listOf("key", "value")
                    )
                )
                add(
                    declareFunction(
                        name = "delete_user_memory",
                        description = "Delete a previously saved personal fact or preference when the user asks you to forget it.",
                        properties = buildJsonObject {
                            putJsonObject("key") {
                                put("type", "STRING")
                                put("description", "Key of the memory to forget.")
                            }
                        },
                        required = listOf("key")
                    )
                )
                add(
                    declareFunction(
                        name = "run_shell_command",
                        description = "Optional power-user tool: execute a non-destructive ADB shell command via Shizuku (UID 2000). Only use when no native Android API tool can handle the request.",
                        properties = buildJsonObject {
                            putJsonObject("command") {
                                put("type", "STRING")
                                put("description", "Shell command to execute.")
                            }
                        },
                        required = listOf("command")
                    )
                )
            }
        })
    }

    private fun declareFunction(
        name: String,
        description: String,
        properties: JsonObject,
        required: List<String>
    ): JsonObject = buildJsonObject {
        put("name", name)
        put("description", description)
        putJsonObject("parameters") {
            put("type", "OBJECT")
            put("properties", properties)
            if (required.isNotEmpty()) {
                putJsonArray("required") {
                    required.forEach { add(JsonPrimitive(it)) }
                }
            }
        }
    }

    companion object {
        // Fastest high-throughput model for function calling.
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        // Minimal thinking skips extra reasoning latency on direct phone actions.
        const val DEFAULT_THINKING_LEVEL = "MINIMAL"
        const val MAX_STEPS = 12

        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        private const val PREWARM_URL = "https://generativelanguage.googleapis.com/"
        private const val MAX_HISTORY_TURNS = 6
        private const val MAX_HISTORICAL_TOOL_JSON_CHARS = 320
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val LEAKED_TOOL_PREFIX_REGEX = Regex("^\\s*\\[\\s*[a-zA-Z0-9_]+\\s*:[^\\]]*\\]\\s*")

        // Shared persistent OkHttpClient with HTTP/2 connection pooling and tight timeouts.
        private val sharedHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
                .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
                .pingInterval(20, TimeUnit.SECONDS)
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }

        fun isOnline(context: Context): Boolean {
            return runCatching {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                    ?: return false
                val network = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(network) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
            }.getOrDefault(false)
        }

        fun isNetworkOfflineException(error: Throwable): Boolean {
            var current: Throwable? = error
            var depth = 0
            while (current != null && depth < 5) {
                if (current is UnknownHostException ||
                    current is ConnectException ||
                    current is SocketTimeoutException
                ) {
                    return true
                }
                val msg = current.message.orEmpty()
                if (msg.contains("Unable to resolve host", ignoreCase = true) ||
                    msg.contains("Failed to connect", ignoreCase = true) ||
                    msg.contains("No address associated with hostname", ignoreCase = true) ||
                    msg.contains("Network is unreachable", ignoreCase = true)
                ) {
                    return true
                }
                current = current.cause
                depth++
            }
            return false
        }

        fun offlineReply(language: AppLanguage, prompt: String = ""): String {
            val useHindi = language == AppLanguage.HINDI_IN || AppLanguage.containsDevanagari(prompt)
            val useHinglish = !useHindi && language == AppLanguage.AUTO_HINGLISH &&
                Regex("\\b(karo|chalu|band|hai|hain|kya|kitni|kitna|batao|kholo|mere|aap)\\b", RegexOption.IGNORE_CASE)
                    .containsMatchIn(prompt)
            return when {
                useHindi -> listOf(
                    "सैटेलाइट अपलिंक अभी ऑफ़लाइन है, सर। लोकल प्रोटोकॉल, बैटरी चेक, ग्लिफ़ कंट्रोल और सिस्टम टॉगल अभी भी चालू हैं।",
                    "इंटरनेट कनेक्शन नहीं मिल रहा, सर। ऑफ़लाइन कमांड्स और डिवाइस कंट्रोल्स पूरी तरह काम कर रहे हैं।"
                ).random()
                useHinglish -> listOf(
                    "Satellite uplink abhi offline hai, sir. Local protocols, battery checks, Glyph controls, aur system toggles bina internet ke chal rahe hain.",
                    "Network disconnected hai, sir—cloud AI abhi unavailable hai, par local commands aur system controls bilkul ready hain."
                ).random()
                else -> listOf(
                    "I'm disconnected from the satellite uplink right now, sir. Local protocols, battery checks, Glyph controls, and system toggles are still online.",
                    "No signal to the cloud servers at the moment, sir. Airplane mode or weak uplink—either way, local controls, protocols, and diagnostics remain at your command."
                ).random()
            }
        }
    }
}
