package com.jarvis.agent.security

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class VoiceLockState(
    val enabled: Boolean = false,
    val threshold: Float = VoiceVerifier.THRESHOLD_BALANCED,
    val enrolledSamples: Int = 0,
    val isRecording: Boolean = false,
    val micLevel: Float = 0f,
    val lastScore: Float? = null,
    val lastAccepted: Boolean? = null,
    val statusNote: String = ""
) {
    val isEnrolled: Boolean get() = enrolledSamples >= VoiceVerifier.REQUIRED_SAMPLES
    val thresholdLabel: String
        get() = when {
            threshold <= 0.80f -> "Low"
            threshold >= 0.90f -> "Strict"
            else -> "Balanced"
        }
}

data class VerificationOutcome(
    val accepted: Boolean,
    val score: Float,
    val message: String
)

/**
 * Pure on-device speaker verification engine using MFCC timbre statistics (mean/std),
 * spectral centroid, zero-crossing rate, and autocorrelation pitch (F0).
 *
 * Raw PCM audio stays strictly in memory and is discarded immediately after feature extraction;
 * only the averaged 30-float voiceprint vectors are stored locally in SharedPreferences.
 */
class VoiceVerifier private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val enrolledVectors = mutableListOf<FloatArray>()
    private var averagedPrint: FloatArray? = null

    private val melFilterBank: Array<FloatArray> by lazy { buildMelFilterBank() }
    private val hammingWindow: FloatArray by lazy {
        FloatArray(FFT_SIZE) { i ->
            (0.54 - 0.46 * cos(2.0 * PI * i / (FFT_SIZE - 1))).toFloat()
        }
    }

    private val _state = MutableStateFlow(VoiceLockState())
    val state: StateFlow<VoiceLockState> = _state.asStateFlow()

    init {
        loadFromPrefs()
    }

    fun isVoiceLockActive(): Boolean {
        val current = _state.value
        return current.enabled && averagedPrint != null
    }

    fun setEnabled(enabled: Boolean) {
        if (enabled && averagedPrint == null) {
            _state.update {
                it.copy(
                    enabled = false,
                    statusNote = "Record $REQUIRED_SAMPLES voice samples first to enable Voice Lock."
                )
            }
            return
        }
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        _state.update {
            it.copy(
                enabled = enabled,
                statusNote = if (enabled) "Voice Lock enabled — only your voice will trigger actions." else "Voice Lock disabled."
            )
        }
    }

    fun setThreshold(threshold: Float) {
        val clamped = threshold.coerceIn(THRESHOLD_MIN, THRESHOLD_MAX)
        prefs.edit().putFloat(KEY_THRESHOLD, clamped).apply()
        _state.update { it.copy(threshold = clamped) }
    }

    fun resetVoiceprint() {
        synchronized(enrolledVectors) {
            enrolledVectors.clear()
            averagedPrint = null
        }
        prefs.edit()
            .remove(KEY_SAMPLES_JSON)
            .putBoolean(KEY_ENABLED, false)
            .apply()
        _state.update {
            it.copy(
                enabled = false,
                enrolledSamples = 0,
                lastScore = null,
                lastAccepted = null,
                statusNote = "Voiceprint deleted."
            )
        }
    }

    /**
     * Records one short enrollment clip in memory, extracts its acoustic vector,
     * discards the raw PCM immediately, and updates the local voiceprint.
     */
    suspend fun enrollSample(durationMs: Long = ENROLL_DURATION_MS): Boolean {
        val pcm = capturePcmClip(durationMs = durationMs, stopAfterSpeechMs = null) ?: return false
        val vector = withContext(Dispatchers.Default) { extractEmbedding(pcm) }
        pcm.fill(0)

        if (vector == null) {
            _state.update {
                it.copy(statusNote = "Couldn't hear clear speech. Speak closer to the mic and try again.")
            }
            return false
        }

        val count: Int
        synchronized(enrolledVectors) {
            if (enrolledVectors.size >= REQUIRED_SAMPLES) {
                enrolledVectors.removeAt(0)
            }
            enrolledVectors.add(vector)
            averagedPrint = averageAndNormalize(enrolledVectors)
            count = enrolledVectors.size
            saveVectorsLocked()
        }

        val autoReady = count >= REQUIRED_SAMPLES
        _state.update {
            it.copy(
                enrolledSamples = count,
                lastScore = null,
                lastAccepted = null,
                statusNote = if (autoReady) {
                    "Voice profile ready ($count/$REQUIRED_SAMPLES). You can enable Voice Lock or test your voice."
                } else {
                    "Sample $count/$REQUIRED_SAMPLES saved."
                }
            )
        }
        return true
    }

    /**
     * Records a live test phrase and updates lastScore / lastAccepted on the Voice Lock tab.
     */
    suspend fun runLiveVoiceTest(): VerificationOutcome? {
        if (averagedPrint == null) {
            _state.update { it.copy(statusNote = "Record voice samples first before testing.") }
            return null
        }
        val pcm = capturePcmClip(durationMs = TEST_DURATION_MS, stopAfterSpeechMs = null) ?: return null
        val outcome = withContext(Dispatchers.Default) { verifyPcm(pcm) }
        pcm.fill(0)

        _state.update {
            it.copy(
                lastScore = outcome.score,
                lastAccepted = outcome.accepted,
                statusNote = outcome.message
            )
        }
        return outcome
    }

    /**
     * Captures a quick speech clip before push-to-talk SpeechRecognizer runs when Voice Lock is ON.
     */
    suspend fun verifyLiveBeforeCommand(): VerificationOutcome {
        if (!isVoiceLockActive()) {
            return VerificationOutcome(accepted = true, score = 1f, message = "Voice Lock disabled.")
        }
        val pcm = capturePcmClip(
            durationMs = QUICK_VERIFY_MAX_MS,
            stopAfterSpeechMs = QUICK_VERIFY_SPEECH_MS
        ) ?: return VerificationOutcome(
            accepted = false,
            score = 0f,
            message = "Microphone unavailable for voice verification."
        )
        val outcome = withContext(Dispatchers.Default) { verifyPcm(pcm) }
        pcm.fill(0)

        _state.update {
            it.copy(lastScore = outcome.score, lastAccepted = outcome.accepted)
        }
        return outcome
    }

    /**
     * Scores an in-memory PCM buffer (e.g., from WakeWordService's rolling RAM ring buffer)
     * against the stored voiceprint without touching disk or network.
     */
    fun verifyPcm(pcm: ShortArray): VerificationOutcome {
        val model = synchronized(enrolledVectors) { averagedPrint }
            ?: return VerificationOutcome(accepted = true, score = 1f, message = "No voiceprint enrolled.")

        val candidate = extractEmbedding(pcm)
            ?: return VerificationOutcome(
                accepted = false,
                score = 0f,
                message = "Voice not recognized — access denied (unclear audio)."
            )

        val rawCosine = cosineSimilarity(model, candidate).coerceIn(0f, 1f)
        val threshold = _state.value.threshold
        val accepted = rawCosine >= threshold
        val pct = (rawCosine * 100f).toInt()
        val msg = if (accepted) {
            "Voice verified ($pct% match)"
        } else {
            "Voice not recognized — access denied ($pct% match)"
        }

        _state.update {
            it.copy(lastScore = rawCosine, lastAccepted = accepted)
        }
        return VerificationOutcome(accepted = accepted, score = rawCosine, message = msg)
    }

    @SuppressLint("MissingPermission")
    private suspend fun capturePcmClip(
        durationMs: Long,
        stopAfterSpeechMs: Long?
    ): ShortArray? = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return@withContext null

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 4, FFT_SIZE * 4)
            )
        } catch (_: Exception) {
            return@withContext null
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return@withContext null
        }

        val agc = try {
            if (android.media.audiofx.AutomaticGainControl.isAvailable()) {
                android.media.audiofx.AutomaticGainControl.create(recorder.audioSessionId)?.apply {
                    enabled = true
                }
            } else null
        } catch (_: Throwable) {
            null
        }

        val maxSamples = ((SAMPLE_RATE * durationMs) / 1000L).toInt()
        val output = ShortArray(maxSamples)
        val chunk = ShortArray(FFT_SIZE)
        var written = 0
        var voicedSamples = 0
        val targetVoicedSamples = stopAfterSpeechMs?.let { ((SAMPLE_RATE * it) / 1000L).toInt() }

        _state.update { it.copy(isRecording = true, micLevel = 0f, statusNote = "Listening…") }
        try {
            recorder.startRecording()
            val deadline = System.currentTimeMillis() + durationMs + 400L
            while (written < maxSamples && System.currentTimeMillis() < deadline) {
                val read = recorder.read(chunk, 0, minOf(chunk.size, maxSamples - written))
                if (read <= 0) continue

                System.arraycopy(chunk, 0, output, written, read)
                written += read

                val rms = computeRms(chunk, read)
                val level = ((rms / 3200.0).toFloat()).coerceIn(0f, 1f)
                _state.update { it.copy(micLevel = level) }

                if (rms > 240.0) {
                    voicedSamples += read
                    if (targetVoicedSamples != null && voicedSamples >= targetVoicedSamples && written >= SAMPLE_RATE / 2) {
                        break
                    }
                }
            }
        } catch (_: Exception) {
            return@withContext null
        } finally {
            try {
                agc?.release()
            } catch (_: Throwable) {
                // Safe teardown.
            }
            try {
                recorder.stop()
            } catch (_: Exception) {
                // Ignore if recording never started.
            }
            recorder.release()
            _state.update { it.copy(isRecording = false, micLevel = 0f) }
        }

        if (written < FFT_SIZE * 6) null else output.copyOf(written)
    }

    /**
     * Extracts a 30-dimensional L2-normalized speaker vector:
     * 12 MFCC means + 12 MFCC stds + spectral centroid (mean/std) + ZCR (mean/std) + pitch F0 (mean/std).
     */
    private fun extractEmbedding(pcm: ShortArray): FloatArray? {
        if (pcm.size < FFT_SIZE * 4) return null

        // Estimate frame RMS distribution to perform lightweight energy-based VAD.
        val totalFrames = ((pcm.size - FFT_SIZE) / HOP_SIZE) + 1
        if (totalFrames < 6) return null

        val frameRms = DoubleArray(totalFrames)
        for (f in 0 until totalFrames) {
            val start = f * HOP_SIZE
            var sumSq = 0.0
            for (i in 0 until FFT_SIZE) {
                val s = pcm[start + i].toDouble()
                sumSq += s * s
            }
            frameRms[f] = sqrt(sumSq / FFT_SIZE)
        }

        val sortedRms = frameRms.sortedArray()
        val noiseFloor = sortedRms[(sortedRms.size * 0.2).toInt().coerceIn(0, sortedRms.lastIndex)]
        val speechThreshold = maxOf(noiseFloor * 2.4, 220.0)

        val mfccFrames = mutableListOf<DoubleArray>()
        val centroids = mutableListOf<Double>()
        val zcrs = mutableListOf<Double>()
        val pitches = mutableListOf<Double>()

        val real = DoubleArray(FFT_SIZE)
        val imag = DoubleArray(FFT_SIZE)
        val powerSpec = DoubleArray(FFT_SIZE / 2 + 1)

        for (f in 0 until totalFrames) {
            if (frameRms[f] < speechThreshold) continue
            val start = f * HOP_SIZE

            // Pre-emphasis + Hamming window + ZCR
            var zeroCrossings = 0
            var prevRaw = pcm[start].toDouble()
            for (i in 0 until FFT_SIZE) {
                val raw = pcm[start + i].toDouble()
                if (i > 0 && ((raw >= 0 && prevRaw < 0) || (raw < 0 && prevRaw >= 0))) {
                    zeroCrossings++
                }
                val preEmph = if (i == 0) raw else raw - PRE_EMPHASIS * prevRaw
                real[i] = (preEmph / 32768.0) * hammingWindow[i]
                imag[i] = 0.0
                prevRaw = raw
            }

            fftInPlace(real, imag)

            var specSum = 1e-12
            var weightedFreq = 0.0
            val binHz = SAMPLE_RATE.toDouble() / FFT_SIZE
            for (k in 0..FFT_SIZE / 2) {
                val magSq = real[k] * real[k] + imag[k] * imag[k]
                powerSpec[k] = magSq
                specSum += magSq
                weightedFreq += magSq * (k * binHz)
            }

            val melEnergies = DoubleArray(NUM_MEL_FILTERS) { m ->
                val filter = melFilterBank[m]
                var energy = 1e-10
                for (k in 0..FFT_SIZE / 2) {
                    energy += powerSpec[k] * filter[k]
                }
                ln(energy)
            }

            // Keep MFCC c1..c12 (dropping c0 overall loudness for volume invariance).
            val mfcc = DoubleArray(NUM_MFCC) { c ->
                val coeffIdx = c + 1
                var sum = 0.0
                for (m in 0 until NUM_MEL_FILTERS) {
                    sum += melEnergies[m] * cos(PI * coeffIdx * (m + 0.5) / NUM_MEL_FILTERS)
                }
                sum
            }

            mfccFrames.add(mfcc)
            centroids.add((weightedFreq / specSum) / (SAMPLE_RATE / 2.0))
            zcrs.add(zeroCrossings.toDouble() / FFT_SIZE)
            estimatePitchHz(pcm, start)?.let { hz ->
                pitches.add((hz - 75.0) / 305.0)
            }
        }

        if (mfccFrames.size < MIN_VOICED_FRAMES) return null

        val features = FloatArray(EMBEDDING_DIM)
        val n = mfccFrames.size.toDouble()

        // 0..11: MFCC means, 12..23: MFCC std deviations
        for (c in 0 until NUM_MFCC) {
            var sum = 0.0
            for (vec in mfccFrames) sum += vec[c]
            val mean = sum / n

            var varSum = 0.0
            for (vec in mfccFrames) {
                val d = vec[c] - mean
                varSum += d * d
            }
            val std = sqrt(varSum / n)

            features[c] = (mean * MFCC_MEAN_WEIGHT).toFloat()
            features[NUM_MFCC + c] = (std * MFCC_STD_WEIGHT).toFloat()
        }

        val (cMean, cStd) = meanAndStd(centroids)
        features[24] = (cMean * PROSODY_WEIGHT).toFloat()
        features[25] = (cStd * PROSODY_WEIGHT).toFloat()

        val (zMean, zStd) = meanAndStd(zcrs)
        features[26] = (zMean * PROSODY_WEIGHT).toFloat()
        features[27] = (zStd * PROSODY_WEIGHT).toFloat()

        val (pMean, pStd) = if (pitches.isNotEmpty()) meanAndStd(pitches) else (0.5 to 0.1)
        features[28] = (pMean * PITCH_WEIGHT).toFloat()
        features[29] = (pStd * PITCH_WEIGHT).toFloat()

        return l2Normalize(features)
    }

    private fun estimatePitchHz(pcm: ShortArray, start: Int): Double? {
        val minLag = SAMPLE_RATE / 380 // ~42 samples
        val maxLag = SAMPLE_RATE / 75  // ~213 samples
        if (start + FFT_SIZE > pcm.size) return null

        var bestLag = -1
        var bestCorr = 0.0
        var zeroLag = 1e-9
        for (i in 0 until FFT_SIZE - maxLag) {
            val s = pcm[start + i].toDouble()
            zeroLag += s * s
        }

        for (lag in minLag..maxLag) {
            var corr = 0.0
            for (i in 0 until FFT_SIZE - maxLag) {
                corr += pcm[start + i].toDouble() * pcm[start + i + lag].toDouble()
            }
            val normalized = corr / zeroLag
            if (normalized > bestCorr) {
                bestCorr = normalized
                bestLag = lag
            }
        }
        return if (bestLag > 0 && bestCorr > 0.35) {
            SAMPLE_RATE.toDouble() / bestLag
        } else {
            null
        }
    }

    private fun meanAndStd(values: List<Double>): Pair<Double, Double> {
        if (values.isEmpty()) return 0.0 to 0.0
        val mean = values.average()
        var varSum = 0.0
        for (v in values) {
            val d = v - mean
            varSum += d * d
        }
        return mean to sqrt(varSum / values.size)
    }

    private fun buildMelFilterBank(): Array<FloatArray> {
        val numBins = FFT_SIZE / 2 + 1
        val lowMel = hzToMel(80.0)
        val highMel = hzToMel(7600.0)
        val melPoints = DoubleArray(NUM_MEL_FILTERS + 2) { i ->
            lowMel + (highMel - lowMel) * i / (NUM_MEL_FILTERS + 1)
        }
        val binIndices = IntArray(NUM_MEL_FILTERS + 2) { i ->
            val hz = melToHz(melPoints[i])
            ((FFT_SIZE + 1) * hz / SAMPLE_RATE).toInt().coerceIn(0, numBins - 1)
        }

        return Array(NUM_MEL_FILTERS) { m ->
            val filter = FloatArray(numBins)
            val left = binIndices[m]
            val center = maxOf(binIndices[m + 1], left + 1)
            val right = maxOf(binIndices[m + 2], center + 1)

            for (k in left until minOf(center, numBins)) {
                filter[k] = ((k - left).toDouble() / (center - left)).toFloat()
            }
            for (k in center until minOf(right, numBins)) {
                filter[k] = ((right - k).toDouble() / (right - center)).toFloat()
            }
            filter
        }
    }

    private fun hzToMel(hz: Double): Double = 2595.0 * log10(1.0 + hz / 700.0)
    private fun melToHz(mel: Double): Double = 700.0 * (10.0.pow(mel / 2595.0) - 1.0)

    private fun fftInPlace(real: DoubleArray, imag: DoubleArray) {
        val n = real.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]
                real[i] = real[j]
                real[j] = tr
                val ti = imag[i]
                imag[i] = imag[j]
                imag[j] = ti
            }
        }

        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wlenRe = cos(ang)
            val wlenIm = sin(ang)
            var i = 0
            while (i < n) {
                var wRe = 1.0
                var wIm = 0.0
                for (k in 0 until len / 2) {
                    val uRe = real[i + k]
                    val uIm = imag[i + k]
                    val vRe = real[i + k + len / 2] * wRe - imag[i + k + len / 2] * wIm
                    val vIm = real[i + k + len / 2] * wIm + imag[i + k + len / 2] * wRe
                    real[i + k] = uRe + vRe
                    imag[i + k] = uIm + vIm
                    real[i + k + len / 2] = uRe - vRe
                    imag[i + k + len / 2] = uIm - vIm
                    val nextRe = wRe * wlenRe - wIm * wlenIm
                    wIm = wRe * wlenIm + wIm * wlenRe
                    wRe = nextRe
                }
                i += len
            }
            len = len shl 1
        }
    }

    private fun computeRms(buf: ShortArray, count: Int): Double {
        if (count <= 0) return 0.0
        var sumSq = 0.0
        for (i in 0 until count) {
            val s = buf[i].toDouble()
            sumSq += s * s
        }
        return sqrt(sumSq / count)
    }

    private fun averageAndNormalize(vectors: List<FloatArray>): FloatArray {
        val avg = FloatArray(EMBEDDING_DIM)
        for (vec in vectors) {
            for (i in 0 until EMBEDDING_DIM) {
                avg[i] += vec[i]
            }
        }
        val denom = vectors.size.coerceAtLeast(1).toFloat()
        for (i in 0 until EMBEDDING_DIM) avg[i] /= denom
        return l2Normalize(avg)
    }

    private fun l2Normalize(vec: FloatArray): FloatArray {
        var normSq = 0.0
        for (v in vec) normSq += v * v
        val norm = sqrt(normSq).toFloat().coerceAtLeast(1e-6f)
        return FloatArray(vec.size) { i -> vec[i] / norm }
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        val denom = sqrt(na * nb)
        return if (denom < 1e-8) 0f else (dot / denom).toFloat()
    }

    private fun loadFromPrefs() {
        val enabled = prefs.getBoolean(KEY_ENABLED, false)
        val threshold = prefs.getFloat(KEY_THRESHOLD, THRESHOLD_BALANCED)
            .coerceIn(THRESHOLD_MIN, THRESHOLD_MAX)
        val raw = prefs.getString(KEY_SAMPLES_JSON, null)
        val loaded = if (!raw.isNullOrBlank()) {
            try {
                json.decodeFromString<List<List<Float>>>(raw)
                    .filter { it.size == EMBEDDING_DIM }
                    .map { it.toFloatArray() }
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }

        synchronized(enrolledVectors) {
            enrolledVectors.clear()
            enrolledVectors.addAll(loaded.takeLast(REQUIRED_SAMPLES))
            averagedPrint = if (enrolledVectors.isNotEmpty()) averageAndNormalize(enrolledVectors) else null
        }

        val activeEnabled = enabled && averagedPrint != null
        _state.value = VoiceLockState(
            enabled = activeEnabled,
            threshold = threshold,
            enrolledSamples = enrolledVectors.size,
            statusNote = when {
                activeEnabled -> "Voice Lock active (${enrolledVectors.size}/$REQUIRED_SAMPLES samples)."
                enrolledVectors.size >= REQUIRED_SAMPLES -> "Voice profile ready — toggle Voice Lock ON to protect commands."
                else -> "Record $REQUIRED_SAMPLES short phrases to create your personal voice profile."
            }
        )
    }

    private fun saveVectorsLocked() {
        val serialized = json.encodeToString(enrolledVectors.map { it.toList() })
        prefs.edit().putString(KEY_SAMPLES_JSON, serialized).apply()
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val REQUIRED_SAMPLES = 3

        const val THRESHOLD_LOW = 0.78f
        const val THRESHOLD_BALANCED = 0.86f
        const val THRESHOLD_STRICT = 0.92f
        const val THRESHOLD_MIN = 0.70f
        const val THRESHOLD_MAX = 0.96f

        private const val FFT_SIZE = 512
        private const val HOP_SIZE = 256
        private const val NUM_MEL_FILTERS = 26
        private const val NUM_MFCC = 12
        private const val EMBEDDING_DIM = 30
        private const val MIN_VOICED_FRAMES = 8

        private const val PRE_EMPHASIS = 0.97
        private const val MFCC_MEAN_WEIGHT = 1.0
        private const val MFCC_STD_WEIGHT = 0.55
        private const val PROSODY_WEIGHT = 2.4
        private const val PITCH_WEIGHT = 1.6

        private const val ENROLL_DURATION_MS = 2_400L
        private const val TEST_DURATION_MS = 2_200L
        private const val QUICK_VERIFY_MAX_MS = 2_000L
        private const val QUICK_VERIFY_SPEECH_MS = 1_100L

        private const val PREFS_NAME = "jarvis_voice_lock"
        private const val KEY_ENABLED = "voice_lock_enabled"
        private const val KEY_THRESHOLD = "voice_lock_threshold"
        private const val KEY_SAMPLES_JSON = "voice_lock_samples"

        @Volatile
        private var instance: VoiceVerifier? = null

        fun getInstance(context: Context): VoiceVerifier {
            return instance ?: synchronized(this) {
                instance ?: VoiceVerifier(context.applicationContext).also { instance = it }
            }
        }
    }
}
