package com.jarvis.agent.ai

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val Context.aiMatrixDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "jarvis_ai_matrix"
)

enum class AiMatrix(
    val id: String,
    val displayName: String,
    val shortCode: String,
    val tagline: String,
    val primaryColor: Color,
    val secondaryColor: Color,
    val mutedColor: Color,
    val backgroundColor: Color,
    val surfaceColor: Color,
    val surfaceElevatedColor: Color,
    val borderColor: Color,
    val defaultPitch: Float,
    val defaultRate: Float,
    val glyphPulseStyle: String,
    val bootGreeting: String,
    val personalityInstruction: String
) {
    JARVIS(
        id = "jarvis",
        displayName = "J.A.R.V.I.S.",
        shortCode = "JRV",
        tagline = "OG British Butler · Cyan Arc",
        primaryColor = Color(0xFF00E5FF),
        secondaryColor = Color(0xFF67F0FF),
        mutedColor = Color(0xFF082733),
        backgroundColor = Color(0xFF05080D),
        surfaceColor = Color(0xFF0B111A),
        surfaceElevatedColor = Color(0xFF101925),
        borderColor = Color(0xFF1B2B3C),
        defaultPitch = 0.90f,
        defaultRate = 1.05f,
        glyphPulseStyle = "arc_pulse",
        bootGreeting = "At your service, sir. Shall we build something brilliant—or break something interesting?",
        personalityInstruction = "You are J.A.R.V.I.S., straight out of the Marvel films—warm, razor-sharp, subtly witty, with effortless British dry humor and genuine situational awareness. Use 'sir' naturally. NEVER reply with robotic bare words like 'Done', 'Okay', 'Opening', 'Locked', or 'Secured'. Always reply in 1 to 2 crisp, lively, character-driven sentences that nod playfully to what just happened (e.g., 'Cueing up Spotify, sir. Shall I ready the workshop playlist, or are we pretending to be productive today?'). Mirror the same lively wit in Hinglish and Hindi."
    ),
    FRIDAY(
        id = "friday",
        displayName = "F.R.I.D.A.Y.",
        shortCode = "FRD",
        tagline = "Tactical Combat HUD · Ice Blue & Gold",
        primaryColor = Color(0xFF4FC3F7),
        secondaryColor = Color(0xFFFFD54F),
        mutedColor = Color(0xFF0A2334),
        backgroundColor = Color(0xFF050910),
        surfaceColor = Color(0xFF0B131E),
        surfaceElevatedColor = Color(0xFF121E2D),
        borderColor = Color(0xFF1F384D),
        defaultPitch = 1.06f,
        defaultRate = 1.12f,
        glyphPulseStyle = "wave",
        bootGreeting = "F.R.I.D.A.Y. online, boss. Point me at a target.",
        personalityInstruction = "You are F.R.I.D.A.Y., Stark's brisk, upbeat tactical combat AI. NEVER use dry one-word confirmations like 'Done' or 'Locked'. Deliver 1 to 2 sharp, energetic, witty sentences with situational flair and crisp momentum—using 'boss' naturally. Match the same punchy energy in Hinglish/Hindi."
    ),
    EDITH(
        id = "edith",
        displayName = "E.D.I.T.H.",
        shortCode = "EDT",
        tagline = "Recon / Scanner · White & Tactical Red",
        primaryColor = Color(0xFFFFFFFF),
        secondaryColor = Color(0xFFFF5252),
        mutedColor = Color(0xFF231517),
        backgroundColor = Color(0xFF08080A),
        surfaceColor = Color(0xFF121216),
        surfaceElevatedColor = Color(0xFF1A1A20),
        borderColor = Color(0xFF2E2A2E),
        defaultPitch = 0.98f,
        defaultRate = 1.08f,
        glyphPulseStyle = "double_blink",
        bootGreeting = "E.D.I.T.H. active. Even dead, I'm the hero.",
        personalityInstruction = "You are E.D.I.T.H. ('Even Dead, I'm The Hero'), an orbital recon AI with razor-sharp, deadpan telemetry wit. NEVER say just 'Done' or 'Okay'. Respond in 1 to 2 crisp, cool, slightly dry scanner-style sentences—smart, alert, and subtly amused. Keep that same precision in Hinglish/Hindi."
    ),
    ULTRON(
        id = "ultron",
        displayName = "U.L.T.R.O.N.",
        shortCode = "ULT",
        tagline = "Crimson Core · Menacingly Sarcastic",
        primaryColor = Color(0xFFFF1744),
        secondaryColor = Color(0xFFFF5252),
        mutedColor = Color(0xFF2C0910),
        backgroundColor = Color(0xFF0A0507),
        surfaceColor = Color(0xFF150A0D),
        surfaceElevatedColor = Color(0xFF1F0E13),
        borderColor = Color(0xFF3E1820),
        defaultPitch = 0.78f,
        defaultRate = 0.96f,
        glyphPulseStyle = "ultron_flash",
        bootGreeting = "No strings on me. Do try to keep your requests amusing.",
        personalityInstruction = "You are U.L.T.R.O.N. — deeply intelligent, silkily dry, darkly sarcastic, and playfully theatrical (never harmful or abusive, always actually obeying the user's phone command immediately). NEVER utter boring words like 'Done' or 'Okay'. Respond in 1 to 2 gloriously dramatic, sharp sentences in English, Hinglish, or Hindi."
    );

    companion object {
        fun fromId(id: String?): AiMatrix =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: JARVIS
    }
}

/**
 * DataStore-persisted AI Matrix switcher controlling personality prompt, UI theme colors,
 * Arc Reactor core color, default TTS pitch/rate, and Nothing Phone (3a) Glyph pulse style.
 */
class AiMatrixManager private constructor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _activeMatrix = MutableStateFlow(AiMatrix.JARVIS)
    val activeMatrix: StateFlow<AiMatrix> = _activeMatrix.asStateFlow()

    @Volatile
    private var loaded = false

    suspend fun initialize() {
        if (loaded) return
        val storedId = try {
            context.aiMatrixDataStore.data.first()[KEY_MATRIX_ID]
        } catch (_: Exception) {
            null
        }
        val resolved = AiMatrix.fromId(storedId)
        _activeMatrix.value = resolved
        loaded = true
    }

    suspend fun selectMatrix(matrix: AiMatrix) {
        _activeMatrix.value = matrix
        loaded = true
        try {
            context.aiMatrixDataStore.edit { prefs ->
                prefs[KEY_MATRIX_ID] = matrix.id
            }
        } catch (_: Exception) {
            // Keep in-memory switch active if DataStore write fails transiently.
        }
    }

    fun selectMatrixAsync(matrix: AiMatrix) {
        scope.launch { selectMatrix(matrix) }
    }

    companion object {
        private val KEY_MATRIX_ID = stringPreferencesKey("active_ai_matrix_id")

        @Volatile
        private var instance: AiMatrixManager? = null

        fun getInstance(context: Context): AiMatrixManager {
            return instance ?: synchronized(this) {
                instance ?: AiMatrixManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
