package com.jarvis.agent.agent

import android.content.Context
import com.jarvis.agent.ai.AiMatrix
import com.jarvis.agent.ai.AiMatrixManager
import com.jarvis.agent.data.ThemePreferences
import com.jarvis.agent.glyph.GlyphController
import com.jarvis.agent.protocols.StarkProtocol
import com.jarvis.agent.security.ApiKeyManager
import com.jarvis.agent.security.AppEncryptionState
import com.jarvis.agent.security.EncryptedChatStore
import com.jarvis.agent.service.ArcReactorState
import com.jarvis.agent.service.ReactorMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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
        val needsApiKeyAction: Boolean = false,
        val copyableText: String? = null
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
 * Shared session across MainActivity/JarvisViewModel, WakeWordService, and JarvisNowBarService.
 */
class JarvisSession private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val apiKeyManager = ApiKeyManager.getInstance(appContext)
    private val encryptedChatStore = EncryptedChatStore.getInstance(appContext)
    private val aliasStore = CommandAliasStore.getInstance(appContext)
    private val userMemoryStore = com.jarvis.agent.memory.UserMemoryStore.getInstance(appContext)
    private val matrixManager = AiMatrixManager.getInstance(appContext)
    private val themePreferences = ThemePreferences.getInstance(appContext)
    private val voiceSettingsStore = VoiceSettingsStore.getInstance(appContext)
    private val glyphController = GlyphController.getInstance(appContext)
    private val toolExecutor = ToolExecutor(
        appContext,
        glyphController = glyphController,
        userMemoryStore = userMemoryStore
    )
    private val fastRouter = FastCommandRouter(toolExecutor, aliasStore = aliasStore)
    private val agentClient = GeminiAgentClient(
        apiKeyProvider = apiKeyManager::getApiKey,
        toolExecutor = toolExecutor,
        matrixProvider = { matrixManager.activeMatrix.value },
        memoryProvider = userMemoryStore::formatForSystemPrompt
    )

    val activeMatrix: StateFlow<AiMatrix> = matrixManager.activeMatrix
    val encryptionState: StateFlow<AppEncryptionState> = encryptedChatStore.state
    val userMemories: StateFlow<Map<String, String>> = userMemoryStore.memories

    private val _openScanEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val openScanEvents: SharedFlow<Unit> = _openScanEvents.asSharedFlow()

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
        scope.launch {
            matrixManager.activeMatrix.collect { matrix ->
                glyphController.preferredPulseStyle = matrix.glyphPulseStyle
            }
        }
        scope.launch {
            themePreferences.state.collect { custom ->
                glyphController.reactiveGlyphEnabled = custom.reactiveGlyphEnabled
                glyphController.preferredVibe = custom.glyphVibe.id
            }
        }
        com.jarvis.agent.service.EssentialVoiceController.registerVoiceStateListener { listening, speaking ->
            glyphController.syncWithVoiceState(isListening = listening, isSpeaking = speaking)
        }
    }

    fun prewarm() {
        scope.launch {
            runCatching { apiKeyManager.initialize() }
            val restored = runCatching { encryptedChatStore.loadEntriesAndSettings() }
                .getOrElse { emptyList() }
            aliasStore.encryptionEnabled = encryptedChatStore.state.value.encryptionEnabled
            if (restored.isNotEmpty() && _uiState.value.entries.isEmpty()) {
                _uiState.update { it.copy(entries = restored) }
            }
            runCatching { aliasStore.initialize() }
            runCatching { userMemoryStore.initialize() }
            runCatching { com.jarvis.agent.data.ProactivePreferences.getInstance(appContext).initialize() }
            runCatching { com.jarvis.agent.ui.canvas.CanvasWidgetStore.getInstance(appContext).initialize() }
            runCatching { matrixManager.initialize() }
            runCatching { themePreferences.initialize() }
            runCatching { com.jarvis.agent.data.ModeAndKeyPreferences.getInstance(appContext).initialize() }
            runCatching { agentClient.prewarmConnection() }
        }
    }

    suspend fun generateMorningBriefing(
        contextSummary: String,
        language: AppLanguage = _uiState.value.selectedLanguage
    ): Result<String> {
        return agentClient.generateBriefing(contextSummary, language)
    }

    fun deleteUserMemory(key: String) = userMemoryStore.deleteAsync(key)
    fun clearAllUserMemories() = userMemoryStore.clearAllAsync()

    fun setEncryptionEnabled(enabled: Boolean) {
        scope.launch {
            val currentEntries = _uiState.value.entries
            encryptedChatStore.setEncryptionEnabled(enabled, currentEntries)
            aliasStore.reEncryptIfNeeded(enabled)
        }
    }

    fun setBlockScreenshots(enabled: Boolean) {
        scope.launch {
            encryptedChatStore.setBlockScreenshots(enabled)
        }
    }

    fun wipeEncryptedHistory() {
        activeJob?.cancel()
        activeJob = null
        scope.launch {
            runCatching { agentClient.clearHistory() }
            encryptedChatStore.wipeAllChats()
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

    private fun persistEntriesAsync() {
        val snapshot = _uiState.value.entries
        scope.launch {
            encryptedChatStore.saveEntries(snapshot)
        }
    }

    fun selectMatrix(matrix: AiMatrix) {
        matrixManager.selectMatrixAsync(matrix)
        voiceSettingsStore.setPitch(matrix.defaultPitch)
        voiceSettingsStore.setSpeechRate(matrix.defaultRate)
        glyphController.preferredPulseStyle = matrix.glyphPulseStyle
        glyphController.setPattern(matrix.glyphPulseStyle)
        postSystemNote("${matrix.displayName} matrix online. ${matrix.bootGreeting}", isError = false)
    }

    suspend fun analyzeDiagnosticFrame(jpegBase64: String): Result<String> {
        val matrix = matrixManager.activeMatrix.value
        val prompt = """
            You are ${matrix.displayName}'s optical Diagnostic Scanner HUD.
            Identify the main object, device, text, or scene in this camera frame.
            Reply with ONLY 3 to 5 ultra-concise key: value readout lines (no markdown bullets or asterisks), like:
            TARGET: <short name>
            TYPE: <category/model>
            STATUS: <condition/observation>
            SPEC: <notable detail or readable text>
            NOTE: <brief witty 1-sentence tactical readout>
        """.trimIndent()
        return agentClient.analyzeScreenshot(jpegBase64, prompt, _uiState.value.selectedLanguage)
    }

    fun triggerProtocol(protocol: StarkProtocol, onSpeakReply: (String) -> Unit = {}) {
        submitCommand(
            rawCommand = protocol.title,
            onSpeakReply = onSpeakReply
        )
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

    fun postSystemNote(note: String, isError: Boolean = true) {
        _uiState.update { current ->
            current.copy(
                entries = current.entries + ChatEntry.Assistant(
                    text = note,
                    isError = isError
                )
            )
        }
        persistEntriesAsync()
    }

    fun clearConversation() {
        activeJob?.cancel()
        activeJob = null
        scope.launch {
            runCatching { agentClient.clearHistory() }
            encryptedChatStore.wipeAllChats()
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
    ) = submitCommandCandidates(
        candidates = listOf(rawCommand),
        forceSpeak = forceSpeak,
        onFinished = onFinished,
        onSpeakReply = onSpeakReply
    )

    fun submitCommandCandidates(
        candidates: List<String>,
        forceSpeak: Boolean = false,
        onFinished: (String) -> Unit = {},
        onSpeakReply: (String) -> Unit = {}
    ) {
        val cleanedCandidates = candidates.map { it.trim() }.filter { it.isNotEmpty() }
        val prompt = cleanedCandidates.firstOrNull().orEmpty()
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
        persistEntriesAsync()

        activeJob = scope.launch {
            ArcReactorState.setMode(ReactorMode.PROCESSING)
            glyphController.onThinkingStarted()
            val fastResult = fastRouter.tryExecuteCandidates(
                candidates = cleanedCandidates,
                onToolCompleted = { record ->
                    _uiState.update { current ->
                        current.copy(liveToolCalls = current.liveToolCalls + record)
                    }
                }
            )

            if (fastResult != null) {
                if (fastResult.openDiagnosticScan) {
                    _openScanEvents.tryEmit(Unit)
                }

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
                persistEntriesAsync()

                agentClient.recordExternalTurn(prompt, fastResult.toolCall, fastResult.reply)

                if (!fastResult.silent && (forceSpeak || _uiState.value.ttsEnabled) && fastResult.reply.isNotBlank()) {
                    onSpeakReply(fastResult.reply)
                } else {
                    ArcReactorState.setMode(ReactorMode.IDLE)
                    if (!fastResult.silent) glyphController.syncWithVoiceState(isListening = false, isSpeaking = false)
                }
                onFinished(fastResult.reply)
                return@launch
            }

            if (!GeminiAgentClient.isOnline(appContext)) {
                val offlineMsg = GeminiAgentClient.offlineReply(currentLanguage, prompt)
                _uiState.update { current ->
                    current.copy(
                        entries = current.entries + ChatEntry.Assistant(
                            text = offlineMsg,
                            isError = false
                        ),
                        isRunning = false,
                        statusLine = "",
                        liveToolCalls = emptyList()
                    )
                }
                persistEntriesAsync()
                if (forceSpeak || _uiState.value.ttsEnabled) {
                    onSpeakReply(offlineMsg)
                } else {
                    ArcReactorState.setMode(ReactorMode.IDLE)
                    glyphController.syncWithVoiceState(isListening = false, isSpeaking = false)
                }
                onFinished(offlineMsg)
                return@launch
            }

            if (!apiKeyManager.hasApiKey()) {
                val lockedMsg = "AI chat is locked in offline mode. Add your Gemini API key to unlock natural-language commands (local controls & Stark Protocols still work)."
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
                persistEntriesAsync()
                ArcReactorState.setMode(ReactorMode.IDLE)
                glyphController.syncWithVoiceState(isListening = false, isSpeaking = false)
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
                            needsApiKeyAction = result.authError,
                            copyableText = result.copyableText
                        ),
                        isRunning = false,
                        statusLine = "",
                        liveToolCalls = emptyList()
                    )
                }
            persistEntriesAsync()

            if (!result.silent && (forceSpeak || _uiState.value.ttsEnabled) && result.reply.isNotBlank()) {
                onSpeakReply(result.reply)
            } else {
                ArcReactorState.setMode(ReactorMode.IDLE)
                if (!result.silent) glyphController.syncWithVoiceState(isListening = false, isSpeaking = false)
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
