package com.jarvis.agent.service

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Handler
import android.os.Looper
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Single source of truth for voice listening, TTS speaking, barge-in interruption,
 * and active SpeechRecognizer lifecycle across JarvisAccessibilityService,
 * JarvisNowBarService, WakeWordService, and MainActivity.
 */
object EssentialVoiceController {

    private val mainHandler = Handler(Looper.getMainLooper())

    /** Shared active microphone/SpeechRecognizer state so services never disagree. */
    val isListening = MutableStateFlow(false)

    /** Shared active TTS speaking state so Essential Key / Now Bar / Barge-In can interrupt cleanly. */
    val isSpeaking = MutableStateFlow(false)

    @Volatile
    private var activeRecognizer: SpeechRecognizer? = null

    @Volatile
    private var lastToggleTimestampMs: Long = 0L

    private val stopSpeakingCallbacks = CopyOnWriteArraySet<() -> Unit>()
    private val voiceStateListeners = CopyOnWriteArraySet<(isListening: Boolean, isSpeaking: Boolean) -> Unit>()
    private val bargeInRunning = AtomicBoolean(false)
    private var bargeInThread: Thread? = null

    fun registerActiveRecognizer(recognizer: SpeechRecognizer?) {
        activeRecognizer = recognizer
    }

    fun clearActiveRecognizer(recognizer: SpeechRecognizer?) {
        if (activeRecognizer === recognizer) {
            activeRecognizer = null
        }
    }

    fun registerTtsStopper(callback: () -> Unit) {
        stopSpeakingCallbacks.add(callback)
    }

    fun unregisterTtsStopper(callback: () -> Unit) {
        stopSpeakingCallbacks.remove(callback)
    }

    fun registerVoiceStateListener(listener: (isListening: Boolean, isSpeaking: Boolean) -> Unit) {
        voiceStateListeners.add(listener)
    }

    fun unregisterVoiceStateListener(listener: (isListening: Boolean, isSpeaking: Boolean) -> Unit) {
        voiceStateListeners.remove(listener)
    }

    fun notifyVoiceState(listening: Boolean = isListening.value, speaking: Boolean = isSpeaking.value) {
        isListening.value = listening
        isSpeaking.value = speaking
        for (listener in voiceStateListeners) {
            runCatching { listener(listening, speaking) }
        }
    }

    /**
     * Debounces rapid duplicate ACTION_UP events (default 250ms) so the 2nd press
     * never accidentally double-fires and immediately restarts the microphone.
     */
    fun tryAcquireToggleDebounce(debounceMs: Long = DEFAULT_DEBOUNCE_MS): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastToggleTimestampMs < debounceMs) {
            return false
        }
        lastToggleTimestampMs = now
        return true
    }

    /**
     * Immediately stops, cancels, and destroys any active SpeechRecognizer on the Main thread,
     * stops any active barge-in AudioRecord, and resets [isListening] to false.
     */
    fun forceStopListening(onComplete: (() -> Unit)? = null) {
        stopBargeInMonitor()
        val runTeardown: () -> Unit = {
            val sr = activeRecognizer
            activeRecognizer = null
            if (sr != null) {
                runCatching { sr.stopListening() }
                runCatching { sr.cancel() }
                runCatching { sr.destroy() }
            }
            notifyVoiceState(listening = false, speaking = isSpeaking.value)
            JarvisAccessibilityService.setEssentialListening(false)
            onComplete?.invoke()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runTeardown()
        } else {
            mainHandler.post(runTeardown)
        }
    }

    /**
     * Immediately halts all registered TTS engines (MainActivity, Now Bar, WakeWord, Accessibility)
     * and clears [isSpeaking].
     */
    fun stopAllSpeaking() {
        stopBargeInMonitor()
        notifyVoiceState(listening = isListening.value, speaking = false)
        val runStop: () -> Unit = {
            for (cb in stopSpeakingCallbacks) {
                runCatching { cb() }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runStop()
        } else {
            mainHandler.post(runStop)
        }
    }

    /**
     * Lightweight energy-gated barge-in monitor while TTS is speaking.
     * Only activates if wired/Bluetooth headset is connected OR hardware AcousticEchoCanceler
     * is available, preventing Jarvis from interrupting himself on speaker echo.
     */
    @SuppressLint("MissingPermission")
    fun startBargeInMonitor(
        context: Context,
        enabled: Boolean,
        onInterruptDetected: () -> Unit
    ) {
        stopBargeInMonitor()
        if (!enabled || !bargeInRunning.compareAndSet(false, true)) return

        val appContext = context.applicationContext
        val hasHeadset = isExternalAudioOutputConnected(appContext)
        val hasAec = runCatching { AcousticEchoCanceler.isAvailable() }.getOrDefault(false)
        if (!hasHeadset && !hasAec) {
            bargeInRunning.set(false)
            return
        }

        val worker = Thread {
            val sampleRate = 16_000
            val minBuf = runCatching {
                AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
            }.getOrDefault(-1)
            if (minBuf <= 0) {
                bargeInRunning.set(false)
                return@Thread
            }

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf * 2, 2048)
                )
            }.getOrNull()

            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { recorder?.release() }
                bargeInRunning.set(false)
                return@Thread
            }

            val aec = if (!hasHeadset && hasAec) {
                runCatching {
                    AcousticEchoCanceler.create(recorder.audioSessionId)?.apply { this.enabled = true }
                }.getOrNull()
            } else null

            val buffer = ShortArray(1024)
            var loudStreak = 0
            // Stricter threshold on loudspeaker even with AEC to avoid self-triggering.
            val rmsThreshold = if (hasHeadset) 1850.0 else 3600.0
            var triggered = false

            try {
                recorder.startRecording()
                // Tiny grace window so the TTS chime/first syllable doesn't trigger immediately.
                Thread.sleep(380L)
                while (bargeInRunning.get() && isSpeaking.value) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read <= 0) continue
                    var sumSq = 0.0
                    for (i in 0 until read) {
                        val s = buffer[i].toDouble()
                        sumSq += s * s
                    }
                    val rms = sqrt(sumSq / read)
                    if (rms >= rmsThreshold) {
                        loudStreak++
                        if (loudStreak >= 3) {
                            triggered = true
                            break
                        }
                    } else {
                        loudStreak = (loudStreak - 1).coerceAtLeast(0)
                    }
                }
            } catch (_: Throwable) {
                // Safe teardown on interrupt or missing RECORD_AUDIO permission.
            } finally {
                runCatching { aec?.release() }
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                bargeInRunning.set(false)
            }

            if (triggered && isSpeaking.value) {
                mainHandler.post {
                    stopAllSpeaking()
                    onInterruptDetected()
                }
            }
        }.apply {
            isDaemon = true
            name = "JarvisBargeInMonitor"
            start()
        }
        bargeInThread = worker
    }

    fun stopBargeInMonitor() {
        bargeInRunning.set(false)
        val t = bargeInThread
        bargeInThread = null
        if (t != null && t !== Thread.currentThread()) {
            runCatching { t.interrupt() }
        }
    }

    private fun isExternalAudioOutputConnected(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val devices = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull() ?: return false
        return devices.any { dev ->
            dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
    }

    private const val DEFAULT_DEBOUNCE_MS = 250L
}
