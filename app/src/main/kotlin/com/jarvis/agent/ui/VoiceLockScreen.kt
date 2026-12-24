package com.jarvis.agent.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.agent.security.VoiceLockState
import com.jarvis.agent.security.VoiceVerifier
import com.jarvis.agent.ui.theme.JarvisColors

private val ENROLLMENT_PHRASES = listOf(
    "Hey Jarvis, turn on the flashlight",
    "Hey Jarvis, open YouTube",
    "Hey Jarvis, check my screen"
)

@Composable
fun VoiceLockScreen(
    state: VoiceLockState,
    onToggleEnabled: (Boolean) -> Unit,
    onRecordSample: () -> Unit,
    onTestVoice: () -> Unit,
    onThresholdChange: (Float) -> Unit,
    onResetVoiceprint: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(JarvisColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        VoiceLockMasterCard(
            state = state,
            onToggleEnabled = onToggleEnabled
        )

        EnrollmentCard(
            state = state,
            onRecordSample = onRecordSample,
            onResetVoiceprint = onResetVoiceprint
        )

        ThresholdAndTestCard(
            state = state,
            onThresholdChange = onThresholdChange,
            onTestVoice = onTestVoice
        )

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = JarvisColors.Surface,
            border = BorderStroke(1.dp, JarvisColors.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = JarvisColors.ActiveGreen,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Voiceprints stay strictly on your device as a compact 30-number acoustic vector. No raw audio is saved or uploaded.",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        if (state.statusNote.isNotBlank()) {
            Text(
                text = state.statusNote,
                style = MaterialTheme.typography.labelMedium,
                color = if (state.lastAccepted == false) JarvisColors.ErrorRed else JarvisColors.Accent,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun VoiceLockMasterCard(
    state: VoiceLockState,
    onToggleEnabled: (Boolean) -> Unit
) {
    val accent = if (state.enabled) JarvisColors.ActiveGreen else JarvisColors.TextSecondary
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (state.enabled) JarvisColors.ActiveGreenBg else JarvisColors.Surface,
        border = BorderStroke(1.dp, accent.copy(alpha = if (state.enabled) 0.45f else 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggleEnabled(!state.enabled) }
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Voice Lock (My Voice Only)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = JarvisColors.TextPrimary
                )
                Text(
                    text = when {
                        state.enabled -> "Active — rejects unrecognized voices"
                        state.isEnrolled -> "Ready — turn ON to lock voice commands"
                        else -> "Enroll ${VoiceVerifier.REQUIRED_SAMPLES} samples to enable"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = accent
                )
            }
            Switch(
                checked = state.enabled,
                onCheckedChange = onToggleEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = JarvisColors.Background,
                    checkedTrackColor = JarvisColors.ActiveGreen,
                    uncheckedThumbColor = JarvisColors.TextSecondary,
                    uncheckedTrackColor = JarvisColors.Background,
                    uncheckedBorderColor = JarvisColors.Border
                )
            )
        }
    }
}

@Composable
private fun EnrollmentCard(
    state: VoiceLockState,
    onRecordSample: () -> Unit,
    onResetVoiceprint: () -> Unit
) {
    val nextPhraseIdx = state.enrolledSamples.coerceIn(0, ENROLLMENT_PHRASES.lastIndex)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.RecordVoiceOver,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Voice Profile Enrollment",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = JarvisColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${state.enrolledSamples}/${VoiceVerifier.REQUIRED_SAMPLES}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.isEnrolled) JarvisColors.ActiveGreen else JarvisColors.Accent
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(VoiceVerifier.REQUIRED_SAMPLES) { idx ->
                    val done = idx < state.enrolledSamples
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (done) JarvisColors.ActiveGreen else JarvisColors.SurfaceElevated)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ENROLLMENT_PHRASES.forEachIndexed { idx, phrase ->
                    val recorded = idx < state.enrolledSamples
                    val isCurrent = !state.isEnrolled && idx == nextPhraseIdx
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isCurrent) JarvisColors.AccentMuted else JarvisColors.Background,
                        border = BorderStroke(
                            1.dp,
                            when {
                                recorded -> JarvisColors.ActiveGreen.copy(alpha = 0.4f)
                                isCurrent -> JarvisColors.Accent.copy(alpha = 0.5f)
                                else -> JarvisColors.Border
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (recorded) Icons.Rounded.CheckCircle else Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = when {
                                    recorded -> JarvisColors.ActiveGreen
                                    isCurrent -> JarvisColors.Accent
                                    else -> JarvisColors.TextSecondary
                                },
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${idx + 1}. \"$phrase\"",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (recorded || isCurrent) JarvisColors.TextPrimary else JarvisColors.TextSecondary
                            )
                        }
                    }
                }
            }

            if (state.isRecording) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Recording sample… speak clearly now",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.Accent
                    )
                    LinearProgressIndicator(
                        progress = { state.micLevel.coerceIn(0.05f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = JarvisColors.Accent,
                        trackColor = JarvisColors.Background
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRecordSample,
                    enabled = !state.isRecording,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisColors.Accent,
                        contentColor = JarvisColors.Background
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    if (state.isRecording) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = JarvisColors.Background
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (state.isEnrolled) "Re-record Sample" else "Record Sample ${state.enrolledSamples + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onResetVoiceprint,
                    enabled = !state.isRecording && state.enrolledSamples > 0,
                    border = BorderStroke(1.dp, JarvisColors.ErrorRed.copy(alpha = 0.45f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = "Reset Voiceprint",
                        tint = if (state.enrolledSamples > 0) JarvisColors.ErrorRed else JarvisColors.Border,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Reset",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.enrolledSamples > 0) JarvisColors.ErrorRed else JarvisColors.Border
                    )
                }
            }
        }
    }
}

@Composable
private fun ThresholdAndTestCard(
    state: VoiceLockState,
    onThresholdChange: (Float) -> Unit,
    onTestVoice: () -> Unit
) {
    val thresholdPct = (state.threshold * 100f).toInt()
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Fingerprint,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Similarity Threshold",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = JarvisColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${state.thresholdLabel} ($thresholdPct%)",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.Accent
                )
            }

            Slider(
                value = state.threshold,
                onValueChange = onThresholdChange,
                valueRange = VoiceVerifier.THRESHOLD_MIN..VoiceVerifier.THRESHOLD_MAX,
                colors = SliderDefaults.colors(
                    thumbColor = JarvisColors.Accent,
                    activeTrackColor = JarvisColors.Accent,
                    inactiveTrackColor = JarvisColors.SurfaceElevated
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThresholdPresetChip(
                    label = "Low",
                    active = state.thresholdLabel == "Low",
                    onClick = { onThresholdChange(VoiceVerifier.THRESHOLD_LOW) },
                    modifier = Modifier.weight(1f)
                )
                ThresholdPresetChip(
                    label = "Balanced",
                    active = state.thresholdLabel == "Balanced",
                    onClick = { onThresholdChange(VoiceVerifier.THRESHOLD_BALANCED) },
                    modifier = Modifier.weight(1f)
                )
                ThresholdPresetChip(
                    label = "Strict",
                    active = state.thresholdLabel == "Strict",
                    onClick = { onThresholdChange(VoiceVerifier.THRESHOLD_STRICT) },
                    modifier = Modifier.weight(1f)
                )
            }

            val score = state.lastScore
            if (score != null) {
                val pct = (score * 100f).toInt()
                val ok = state.lastAccepted == true
                val color = if (ok) JarvisColors.ActiveGreen else JarvisColors.ErrorRed
                val bg = if (ok) JarvisColors.ActiveGreenBg else JarvisColors.ErrorRedBg

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = bg,
                    border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = color,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (ok) "Voice Matched" else "Voice Not Recognized",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = color
                            )
                            Text(
                                text = "Threshold: $thresholdPct%",
                                style = MaterialTheme.typography.labelSmall,
                                color = JarvisColors.TextSecondary
                            )
                        }
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.titleMedium,
                            color = color,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onTestVoice,
                enabled = !state.isRecording && state.enrolledSamples > 0,
                border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Fingerprint,
                    contentDescription = null,
                    tint = if (state.enrolledSamples > 0) JarvisColors.Accent else JarvisColors.Border,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (state.isRecording) "Recording…" else "Test My Voice",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.enrolledSamples > 0) JarvisColors.Accent else JarvisColors.Border,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun ThresholdPresetChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (active) JarvisColors.AccentMuted else JarvisColors.Background,
        border = BorderStroke(1.dp, if (active) JarvisColors.Accent else JarvisColors.Border),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) JarvisColors.Accent else JarvisColors.TextSecondary,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
            )
        }
    }
}
