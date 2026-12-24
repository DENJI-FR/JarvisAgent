package com.jarvis.agent.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.agent.agent.AppLanguage
import com.jarvis.agent.agent.JarvisSession
import com.jarvis.agent.agent.JarvisUiState
import com.jarvis.agent.security.ApiKeyManager
import com.jarvis.agent.security.ApiKeyState
import com.jarvis.agent.security.VerificationOutcome
import com.jarvis.agent.security.VoiceLockState
import com.jarvis.agent.security.VoiceVerifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class JarvisViewModel(application: Application) : AndroidViewModel(application) {

    private val session = JarvisSession.getInstance(application)
    private val voiceVerifier = VoiceVerifier.getInstance(application)
    private val apiKeyManager = ApiKeyManager.getInstance(application)

    val uiState: StateFlow<JarvisUiState> = session.uiState
    val voiceLockState: StateFlow<VoiceLockState> = voiceVerifier.state
    val apiKeyState: StateFlow<ApiKeyState> = apiKeyManager.state

    private val _apiKeyValidating = MutableStateFlow(false)
    val apiKeyValidating: StateFlow<Boolean> = _apiKeyValidating.asStateFlow()

    private val _apiKeyFeedback = MutableStateFlow<Pair<String, Boolean>?>(null)
    val apiKeyFeedback: StateFlow<Pair<String, Boolean>?> = _apiKeyFeedback.asStateFlow()

    fun clearApiKeyFeedback() {
        _apiKeyFeedback.value = null
    }

    fun validateAndSaveApiKey(rawKey: String, onSaved: () -> Unit = {}) {
        if (_apiKeyValidating.value) return
        viewModelScope.launch {
            _apiKeyValidating.value = true
            _apiKeyFeedback.value = null
            val trimmed = rawKey.trim()
            val result = apiKeyManager.validateApiKey(trimmed)
            if (result.isValid) {
                try {
                    apiKeyManager.saveApiKey(trimmed)
                    _apiKeyFeedback.value = (result.message to false)
                    onSaved()
                } catch (_: Exception) {
                    _apiKeyFeedback.value = ("Failed to encrypt and save key on this device." to true)
                }
            } else {
                _apiKeyFeedback.value = (result.message to true)
            }
            _apiKeyValidating.value = false
        }
    }

    fun wipeApiKey() {
        viewModelScope.launch {
            apiKeyManager.clearApiKey()
            _apiKeyFeedback.value = ("Encrypted API key wiped from this device." to false)
        }
    }

    fun isOnboardingCompleted(): Boolean = session.isOnboardingCompleted()

    fun markOnboardingCompleted() = session.markOnboardingCompleted()

    fun setLanguage(language: AppLanguage) = session.setLanguage(language)

    fun onInputChange(newText: String) = session.onInputChange(newText)

    fun setListening(listening: Boolean) = session.setListening(listening)

    fun setVerifyingVoice(verifying: Boolean) = session.setVerifyingVoice(verifying)

    fun toggleTts(): Boolean = session.toggleTts()

    fun postSystemNote(note: String) = session.postSystemNote(note)

    fun clearConversation() = session.clearConversation()

    fun submitCommand(
        rawCommand: String = uiState.value.inputText,
        onSpeakReply: (String) -> Unit = {}
    ) = session.submitCommand(
        rawCommand = rawCommand,
        onSpeakReply = onSpeakReply
    )

    fun isVoiceLockActive(): Boolean = voiceVerifier.isVoiceLockActive()

    fun setVoiceLockEnabled(enabled: Boolean) = voiceVerifier.setEnabled(enabled)

    fun setVoiceLockThreshold(threshold: Float) = voiceVerifier.setThreshold(threshold)

    fun resetVoiceprint() = voiceVerifier.resetVoiceprint()

    fun enrollVoiceSample(onPauseMic: () -> Unit, onResumeMic: () -> Unit) {
        viewModelScope.launch {
            onPauseMic()
            try {
                voiceVerifier.enrollSample()
            } finally {
                onResumeMic()
            }
        }
    }

    fun testVoice(onPauseMic: () -> Unit, onResumeMic: () -> Unit) {
        viewModelScope.launch {
            onPauseMic()
            try {
                voiceVerifier.runLiveVoiceTest()
            } finally {
                onResumeMic()
            }
        }
    }

    fun verifyLiveSpeaker(
        onPauseMic: () -> Unit,
        onResumeMic: () -> Unit,
        onResult: (VerificationOutcome) -> Unit
    ) {
        viewModelScope.launch {
            setVerifyingVoice(true)
            onPauseMic()
            val outcome = try {
                voiceVerifier.verifyLiveBeforeCommand()
            } finally {
                setVerifyingVoice(false)
            }
            if (!outcome.accepted) {
                onResumeMic()
            }
            onResult(outcome)
        }
    }
}
