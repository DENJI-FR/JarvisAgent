package com.jarvis.agent.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.agent.agent.AppLanguage
import com.jarvis.agent.agent.JarvisSession
import com.jarvis.agent.agent.JarvisUiState
import com.jarvis.agent.security.VerificationOutcome
import com.jarvis.agent.security.VoiceLockState
import com.jarvis.agent.security.VoiceVerifier
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class JarvisViewModel(application: Application) : AndroidViewModel(application) {

    private val session = JarvisSession.getInstance(application)
    private val voiceVerifier = VoiceVerifier.getInstance(application)

    val uiState: StateFlow<JarvisUiState> = session.uiState
    val voiceLockState: StateFlow<VoiceLockState> = voiceVerifier.state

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
