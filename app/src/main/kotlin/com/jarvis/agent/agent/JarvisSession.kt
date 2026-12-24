package com.jarvis.agent.agent

import android.content.Context
import com.jarvis.agent.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface ChatEntry {
    val id: String

    data class User(
        override val id: String = UUID.randomUUID().toString(),
        val text: String
    ) : ChatEntry

    data class Assistant(
        override val id: String = UUID.randomUUID().toString(),
        val text: String,
        val toolCalls: List<ToolCallRecord> = emptyList(),
        val isError: Boolean = false
    ) : ChatEntry
}

enum class HandsFreePhase(val label: String) {
    OFF("Tap to say \"Hey Jarvis\""),
    LISTENING_WAKE("Listening for \"Hey Jarvis\""),
    AWAITING_COMMAND("Listening for command…"),
    PROCESSING("Running…"),
    SPEAKING("Speaking reply…"),
    ERROR("Hands-free error")
}

data class JarvisUiState(
    val entries: List<ChatEntry> = emptyList(),
    val inputText: String = "",
    val isRunning: Boolean = false,
    val statusLine: String = "",
    val liveToolCalls: List<ToolCallRecord> = emptyList(),
    val isListening: Boolean = false,
    val ttsEnabled: Boolean = true,
    val handsFreeEnabled: Boolean = false,
    val handsFreePhase: HandsFreePhase = HandsFreePhase.OFF,
    val modelName: String = GeminiAgentClient.DEFAULT_MODEL,
    val apiKeyConfigured: Boolean = BuildConfig.GEMINI_API_KEY.isNotBlank() &&
        BuildConfig.GEMINI_API_KEY != GeminiAgentClient.PLACEHOLDER_API_KEY
)

/**
 * Process-wide session shared by MainActivity/JarvisViewModel and HandsFreeService
 * so hands-free voice commands and manual UI commands stay synchronized in one chat log.
 */
class JarvisSession private constructor(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val toolExecutor = ToolExecutor(context.applicationContext)
    private val fastRouter = FastCommandRouter(toolExecutor)
    private val agentClient = GeminiAgentClient(
        apiKey = BuildConfig.GEMINI_API_KEY,
        toolExecutor = toolExecutor
    )

    private val _uiState = MutableStateFlow(JarvisUiState())
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    fun prewarm() {
        scope.launch {
            agentClient.prewarmConnection()
        }
    }

    fun onInputChange(newText: String) {
        _uiState.update { it.copy(inputText = newText) }
    }

    fun setListening(listening: Boolean) {
        _uiState.update { it.copy(isListening = listening) }
    }

    fun setHandsFreeState(enabled: Boolean, phase: HandsFreePhase) {
        _uiState.update {
            it.copy(
                handsFreeEnabled = enabled,
                handsFreePhase = phase
            )
        }
    }

    fun toggleTts(): Boolean {
        var enabledNow = false
        _uiState.update { current ->
            enabledNow = !current.ttsEnabled
            current.copy(ttsEnabled = enabledNow)
        }
        return enabledNow
    }

    fun postSystemNote(note: String) {
        _uiState.update { current ->
            current.copy(
                entries = current.entries + ChatEntry.Assistant(
                    text = note,
                    isError = true
                )
            )
        }
    }

    fun clearConversation() {
        activeJob?.cancel()
        activeJob = null
        scope.launch {
            agentClient.clearHistory()
        }
        _uiState.update { current ->
            current.copy(
                entries = emptyList(),
                isRunning = false,
                statusLine = "",
                liveToolCalls = emptyList()
            )
        }
    }

    fun submitCommand(
        rawCommand: String = _uiState.value.inputText,
        forceSpeak: Boolean = false,
        onFinished: (String) -> Unit = {},
        onSpeakReply: (String) -> Unit = {}
    ) {
        val prompt = rawCommand.trim()
        if (prompt.isEmpty() || _uiState.value.isRunning) {
            onFinished("")
            return
        }

        // Immediate UI feedback the instant the user sends or finishes speaking.
        _uiState.update { current ->
            current.copy(
                entries = current.entries + ChatEntry.User(text = prompt),
                inputText = "",
                isRunning = true,
                statusLine = "Running…",
                liveToolCalls = emptyList()
            )
        }

        activeJob = scope.launch {
            val fastResult = fastRouter.tryExecute(
                rawInput = prompt,
                onToolCompleted = { record ->
                    _uiState.update { current ->
                        current.copy(liveToolCalls = current.liveToolCalls + record)
                    }
                }
            )

            if (fastResult != null) {
                _uiState.update { current ->
                    current.copy(
                        entries = current.entries + ChatEntry.Assistant(
                            text = fastResult.reply,
                            toolCalls = listOf(fastResult.toolCall),
                            isError = !fastResult.success
                        ),
                        isRunning = false,
                        statusLine = "",
                        liveToolCalls = emptyList()
                    )
                }

                // Record lightweight plain-text history so follow-ups like "turn it off" keep context.
                agentClient.recordExternalTurn(prompt, fastResult.toolCall, fastResult.reply)

                if ((forceSpeak || _uiState.value.ttsEnabled) && fastResult.reply.isNotBlank()) {
                    onSpeakReply(fastResult.reply)
                }
                onFinished(fastResult.reply)
                return@launch
            }

            val result = agentClient.runAgent(
                userPrompt = prompt,
                onStatusUpdate = { status ->
                    _uiState.update { it.copy(statusLine = status) }
                },
                onToolCompleted = { record ->
                    _uiState.update { current ->
                        current.copy(liveToolCalls = current.liveToolCalls + record)
                    }
                }
            )

            _uiState.update { current ->
                current.copy(
                    entries = current.entries + ChatEntry.Assistant(
                        text = result.reply,
                        toolCalls = result.toolCalls,
                        isError = result.error != null
                    ),
                    isRunning = false,
                    statusLine = "",
                    liveToolCalls = emptyList()
                )
            }

            if ((forceSpeak || _uiState.value.ttsEnabled) && result.reply.isNotBlank()) {
                onSpeakReply(result.reply)
            }
            onFinished(result.reply)
        }
    }

    companion object {
        @Volatile
        private var instance: JarvisSession? = null

        fun getInstance(context: Context): JarvisSession {
            return instance ?: synchronized(this) {
                instance ?: JarvisSession(context.applicationContext).also { instance = it }
            }
        }
    }
}
