package com.jarvis.agent.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.jarvis.agent.agent.JarvisSession
import com.jarvis.agent.agent.JarvisUiState
import kotlinx.coroutines.flow.StateFlow

class JarvisViewModel(application: Application) : AndroidViewModel(application) {

    private val session = JarvisSession.getInstance(application)
    val uiState: StateFlow<JarvisUiState> = session.uiState

    fun onInputChange(newText: String) = session.onInputChange(newText)

    fun setListening(listening: Boolean) = session.setListening(listening)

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
}
