package com.jarvis.agent.agent

import android.content.Context
import com.jarvis.agent.BuildConfig
import com.jarvis.agent.glyph.GlyphController
import com.jarvis.agent.security.ApiKeyManager
import com.jarvis.agent.service.ArcReactorState
import com.jarvis.agent.service.ReactorMode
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
        val isError: Boolean = false,
        val needsApiKeyAction: Boolean = false
    ) : ChatEntry
}

enum class WakeWordPhase(val label: String) {
    OFF("Mic Off"),
    IDLE_OFFLINE("Standby (Offline)"),
    CAPTURING_COMMAND("Listening (Command)"),
    PROCESSING("Processing command…"),
    SPEAKING("Speaking reply…"),
    REJECTED("Voice denied — Standby (Offline)")
}

data class JarvisUiState(
    val entries: List<ChatEntry> = emptyList(),
    val inputText: String = "",
    val isRunning: Boolean = false,
    val statusLine: String = "",
    val liveToolCalls: List<ToolCallRecord> = emptyList(),
    val isListening: Boolean = false,
    val isVerifyingVoice: Boolean = false,
    val ttsEnabled: Boolean = true,
    val wakeWordEnabled: Boolean = false,
    val wakeWordPhase: WakeWordPhase = WakeWordPhase.OFF,
    val wakeEngineLabel: String = "Standby (Offline) · Hey Jarvis / Jarvis",
    val selectedLanguage: AppLanguage = AppLanguage.AUTO_HINGLISH,
    val modelName: String = GeminiAgentClient.DEFAULT_MODEL,
    val apiKeyConfigured: Boolean = false
)

/**
 * Shared session across MainActivity/JarvisViewModel and WakeWordService.
 */
class JarvisSession private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val apiKeyManager = ApiKeyManager.getInstance(context.applicationContext)
    private val aliasStore = CommandAliasStore.getInstance(context.applicationContext)
    private val glyphController = GlyphController.getInstance(context.applicationContext)
    private val toolExecutor = ToolExecutor(context.applicationContext, glyphController = glyphController)
    private val fastRouter = FastCommandRouter(toolExecutor, aliasStore = aliasStore)
    private val agentClient = GeminiAgentClient(
        apiKeyProvider = apiKeyManager::getApiKey,
        toolExecutor = toolExecutor
    )

    private val _uiState = MutableStateFlow(
        JarvisUiState(
            selectedLanguage = AppLanguage.fromId(prefs.getString(KEY_LANGUAGE, null))
        )
    )
    val uiState: StateFlow<JarvisUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null

    init {
        toolExecutor.screenVisionAnalyzer = { jpegBase64, question ->
            agentClient.analyzeScreenshot(jpegBase64, question, _uiState.value.selectedLanguage)
        }
        scope.launch {
            apiKeyManager.state.collect { keyState ->
                _uiState.update { it.copy(apiKeyConfigured = keyState.hasKey) }
            }
        }
    }

    fun prewarm() {
        scope.launch {
            apiKeyManager.initialize()
            aliasStore.initialize()
            agentClient.prewarmConnection()
        }
    }

    fun isOnboardingCompleted(): Boolean = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)

    fun markOnboardingCompleted() {
        prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, true).apply()
    }

    fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.id).apply()
        _uiState.update { it.copy(selectedLanguage = language) }
    }

    fun onInputChange(newText: String) {
        _uiState.update { it.copy(inputText = newText) }
    }

    fun setListening(listening: Boolean) {
        _uiState.update { it.copy(isListening = listening) }
    }

    fun setVerifyingVoice(verifying: Boolean) {
        _uiState.update { it.copy(isVerifyingVoice = verifying) }
    }

    fun setWakeWordState(enabled: Boolean, phase: WakeWordPhase) {
        _uiState.update {
            it.copy(
                wakeWordEnabled = enabled,
                wakeWordPhase = phase
            )
        }
    }

    fun setWakeEngineLabel(label: String) {
        _uiState.update { it.copy(wakeEngineLabel = label) }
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

        val currentLanguage = _uiState.value.selectedLanguage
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
            ArcReactorState.setMode(ReactorMode.PROCESSING)
            glyphController.onThinkingStarted()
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

                agentClient.recordExternalTurn(prompt, fastResult.toolCall, fastResult.reply)

                if ((forceSpeak || _uiState.value.ttsEnabled) && fastResult.reply.isNotBlank()) {
                    onSpeakReply(fastResult.reply)
                } else {
                    ArcReactorState.setMode(ReactorMode.IDLE)
                    glyphController.onIdle()
                }
                onFinished(fastResult.reply)
                return@launch
            }

            if (!apiKeyManager.hasApiKey()) {
                val lockedMsg = "AI chat is locked in offline mode. Add your Gemini API key to unlock natural-language commands (local controls like flashlight, Wi-Fi panel, timers, and apps still work)."
                _uiState.update { current ->
                    current.copy(
                        entries = current.entries + ChatEntry.Assistant(
                            text = lockedMsg,
                            isError = true,
                            needsApiKeyAction = true
                        ),
                        isRunning = false,
                        statusLine = "",
                        liveToolCalls = emptyList()
                    )
                }
                ArcReactorState.setMode(ReactorMode.IDLE)
                glyphController.onIdle()
                onFinished(lockedMsg)
                return@launch
            }

            val result = agentClient.runAgent(
                userPrompt = prompt,
                language = currentLanguage,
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
                        isError = result.error != null,
                        needsApiKeyAction = result.authError
                    ),
                    isRunning = false,
                    statusLine = "",
                    liveToolCalls = emptyList()
                )
            }

            if ((forceSpeak || _uiState.value.ttsEnabled) && result.reply.isNotBlank()) {
                onSpeakReply(result.reply)
            } else {
                ArcReactorState.setMode(ReactorMode.IDLE)
                glyphController.onIdle()
            }
            onFinished(result.reply)
        }
    }

    companion object {
        private const val PREFS_NAME = "jarvis_session_prefs"
        private const val KEY_LANGUAGE = "selected_language"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"

        @Volatile
        private var instance: JarvisSession? = null

        fun getInstance(context: Context): JarvisSession {
            return instance ?: synchronized(this) {
                instance ?: JarvisSession(context.applicationContext).also { instance = it }
            }
        }
    }
}
