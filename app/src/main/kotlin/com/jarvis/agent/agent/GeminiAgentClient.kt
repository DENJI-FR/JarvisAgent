package com.jarvis.agent.agent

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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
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
    val error: String? = null
)

class GeminiAgentClient(
    private val apiKey: String,
    private val toolExecutor: ToolExecutor,
    private val model: String = DEFAULT_MODEL,
    private val maxSteps: Int = MAX_STEPS
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prettyJson = Json {
        prettyPrint = true
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val historyMutex = Mutex()
    private val conversationHistory = mutableListOf<JsonObject>()

    suspend fun clearHistory() {
        historyMutex.withLock {
            conversationHistory.clear()
        }
    }

    /**
     * Executes up to [maxSteps] Gemini generateContent turns for one user prompt.
     * Raw model content parts (including thoughtSignature and functionCall.id)
     * are preserved verbatim so multi-step tool calling works on Gemini 3+ models.
     */
    suspend fun runAgent(
        userPrompt: String,
        onStatusUpdate: (String) -> Unit = {},
        onToolCompleted: (ToolCallRecord) -> Unit = {}
    ): AgentRunResult {
        if (apiKey.isBlank() || apiKey == PLACEHOLDER_API_KEY) {
            return AgentRunResult(
                reply = "Add GEMINI_API_KEY=your_key to local.properties and rebuild before sending commands.",
                toolCalls = emptyList(),
                error = "Missing API key"
            )
        }

        val baseHistory = historyMutex.withLock { conversationHistory.toList() }
        val turnContents = mutableListOf<JsonObject>()
        val executedTools = mutableListOf<ToolCallRecord>()

        turnContents.add(
            buildJsonObject {
                put("role", "user")
                putJsonArray("parts") {
                    add(buildJsonObject { put("text", userPrompt) })
                }
            }
        )

        for (step in 1..maxSteps) {
            onStatusUpdate(if (step == 1) "Thinking…" else "Step $step/$maxSteps…")

            val responseJson = try {
                callGenerateContent(baseHistory + turnContents)
            } catch (e: Exception) {
                val message = e.message ?: "Network error contacting Gemini API."
                return AgentRunResult(
                    reply = "Request failed: $message",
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
                val finalText = parts.mapNotNull { part ->
                    val obj = part as? JsonObject ?: return@mapNotNull null
                    val isThought = obj["thought"]?.jsonPrimitive?.booleanOrNull == true
                    if (isThought) null else obj["text"]?.jsonPrimitive?.content
                }.joinToString("\n").trim()

                val reply = finalText.ifBlank {
                    if (executedTools.isNotEmpty()) "Done." else "No text returned."
                }

                turnContents.add(ensureModelRole(modelContent))
                commitHistory(turnContents)

                return AgentRunResult(
                    reply = reply,
                    toolCalls = executedTools
                )
            }

            // Keep raw model turn unmodified so thoughtSignature and call IDs stay intact.
            turnContents.add(ensureModelRole(modelContent))

            val responseParts = buildJsonArray {
                for (call in functionCalls) {
                    val callName = call["name"]?.jsonPrimitive?.content.orEmpty()
                    val callId = call["id"]?.jsonPrimitive?.content
                    val args = call["args"]?.jsonObject ?: buildJsonObject {}

                    onStatusUpdate("Running $callName…")
                    val result = toolExecutor.execute(callName, args)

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

    private suspend fun callGenerateContent(contents: List<JsonObject>): JsonObject =
        withContext(Dispatchers.IO) {
            val payload = buildJsonObject {
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", buildSystemPrompt()) })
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

            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code}: ${extractErrorMessage(rawBody)}")
                }
                if (rawBody.isBlank()) {
                    throw IOException("Empty response body from Gemini API.")
                }
                json.parseToJsonElement(rawBody).jsonObject
            }
        }

    private fun ensureModelRole(content: JsonObject): JsonObject {
        if (content.containsKey("role")) return content
        return buildJsonObject {
            put("role", "model")
            content.forEach { (key, value) -> put(key, value) }
        }
    }

    private suspend fun commitHistory(newTurn: List<JsonObject>) {
        historyMutex.withLock {
            conversationHistory.addAll(newTurn)
            while (conversationHistory.size > MAX_HISTORY_ENTRIES) {
                val nextPlainUserIndex = (1 until conversationHistory.size).firstOrNull { idx ->
                    isPlainUserText(conversationHistory[idx])
                } ?: break
                repeat(nextPlainUserIndex) {
                    conversationHistory.removeAt(0)
                }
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

    private fun buildSystemPrompt(): String {
        val now = SimpleDateFormat("EEEE, MMMM d, yyyy HH:mm", Locale.getDefault()).format(Date())
        return buildString {
            appendLine("You are JarvisAgent, a concise voice/text Android assistant.")
            appendLine("Local time: $now.")
            appendLine("Use tools to open apps, inspect UI elements, tap, type, scroll, navigate, set alarms, toggle the flashlight, and control Private DNS, Wi-Fi, Bluetooth, or safe ADB shell commands via Shizuku.")
            appendLine("Inspect screen elements before clicking or typing in an unseen app.")
            appendLine("For scroll_screen, 'down' reveals content below and 'up' reveals content above.")
            appendLine("For 'lock my phone' or 'turn off my screen', call global_action with LOCK_SCREEN. For 'turn off my phone', 'power off', 'restart', or 'power menu', call global_action with POWER_DIALOG so the user can confirm from the system menu (never silently shut down).")
            appendLine("If a Shizuku tool reports Shizuku is offline (likely after a reboot), tell the user to reconnect via PC USB debugging and run the Shizuku start command, or offer to open the relevant Settings page / use AccessibilityService.")
            appendLine("Report actual tool outcomes honestly; if Accessibility Service is disabled, ask the user to enable it.")
            append("Keep final replies brief and clear for text-to-speech playback.")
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
                                put("description", "App name such as Settings, Camera, or YouTube.")
                            }
                        },
                        required = listOf("app_name")
                    )
                )
                add(
                    buildJsonObject {
                        put("name", "get_screen_elements")
                        put(
                            "description",
                            "Read visible/interactive UI nodes on the active screen with text, contentDescription, className, clickable, editable, boundsCenterX, boundsCenterY."
                        )
                    }
                )
                add(
                    declareFunction(
                        name = "click_element",
                        description = "Click the visible UI node matching text or contentDescription (or its clickable ancestor).",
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
                        name = "set_private_dns",
                        description = "Configure Android Private DNS via Shizuku (settings put global private_dns_mode / private_dns_specifier).",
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
                                put("description", "DNS-over-TLS hostname (required when mode is 'hostname', e.g. 'dns.adguard-dns.com' or 'one.one.one.one').")
                            }
                        },
                        required = listOf("mode")
                    )
                )
                add(
                    declareFunction(
                        name = "toggle_wifi",
                        description = "Enable or disable Wi-Fi via Shizuku (svc wifi enable/disable).",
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
                        description = "Enable or disable Bluetooth via Shizuku (svc bluetooth enable/disable).",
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
                        name = "run_shell_command",
                        description = "Execute a non-destructive ADB shell command via Shizuku (UID 2000). Destructive commands like rm -rf, format, or pm uninstall are blocked.",
                        properties = buildJsonObject {
                            putJsonObject("command") {
                                put("type", "STRING")
                                put("description", "Shell command to execute (e.g. 'dumpsys battery' or 'settings get global private_dns_mode').")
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
            putJsonArray("required") {
                required.forEach { add(JsonPrimitive(it)) }
            }
        }
    }

    companion object {
        // Configurable Gemini model. Alternatives: "gemini-3.6-flash", "gemini-helium".
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        // Recommended for multi-step agent loops on Gemini 3.5 Flash-Lite.
        const val DEFAULT_THINKING_LEVEL = "MEDIUM"
        const val MAX_STEPS = 6
        const val PLACEHOLDER_API_KEY = "YOUR_GEMINI_API_KEY_HERE"

        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        private const val MAX_HISTORY_ENTRIES = 24
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
