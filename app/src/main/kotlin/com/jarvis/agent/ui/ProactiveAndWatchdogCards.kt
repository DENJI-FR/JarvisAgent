package com.jarvis.agent.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.agent.data.ProactivePreferences
import com.jarvis.agent.data.ProactiveState
import com.jarvis.agent.monitor.BatteryDiagnostics
import com.jarvis.agent.ui.theme.JarvisColors
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MorningBriefingCard(
    proactiveState: ProactiveState,
    isGenerating: Boolean,
    lastBriefingPreview: String,
    onToggleEnabled: (Boolean) -> Unit,
    onWindowChange: (startHour: Int, endHour: Int) -> Unit,
    onTestBriefing: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(
            1.dp,
            if (proactiveState.morningBriefingEnabled) JarvisColors.Accent.copy(alpha = 0.42f) else JarvisColors.Border
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.WbSunny,
                    contentDescription = null,
                    tint = if (proactiveState.morningBriefingEnabled) JarvisColors.Accent else JarvisColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Morning Briefing",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = "First unlock (${formatHour(proactiveState.morningStartHour)}–${formatHour(proactiveState.morningEndHour)})" +
                            if (proactiveState.lastBriefingDate.isNotBlank()) " · Last: ${proactiveState.lastBriefingDate}" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = proactiveState.morningBriefingEnabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = JarvisColors.Background,
                        checkedTrackColor = JarvisColors.Accent,
                        uncheckedThumbColor = JarvisColors.TextSecondary,
                        uncheckedTrackColor = JarvisColors.Background,
                        uncheckedBorderColor = JarvisColors.Border
                    )
                )
            }

            Text(
                text = "Morning window (respects DND / silent mode):",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.TextSecondary
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val windows = listOf(
                    (5 to 10) to "5–10 AM",
                    (6 to 11) to "6–11 AM",
                    (7 to 12) to "7–12 PM",
                    (8 to 13) to "8–1 PM"
                )
                windows.forEach { (range, label) ->
                    val selected = proactiveState.morningStartHour == range.first &&
                        proactiveState.morningEndHour == range.second
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) JarvisColors.AccentMuted else JarvisColors.Background,
                        border = BorderStroke(1.dp, if (selected) JarvisColors.Accent else JarvisColors.Border),
                        modifier = Modifier.clickable { onWindowChange(range.first, range.second) }
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) JarvisColors.Accent else JarvisColors.TextSecondary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (lastBriefingPreview.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = JarvisColors.Background,
                    border = BorderStroke(1.dp, JarvisColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = lastBriefingPreview,
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            OutlinedButton(
                onClick = onTestBriefing,
                enabled = !isGenerating,
                border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(
                        color = JarvisColors.Accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = JarvisColors.Accent,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isGenerating) "Drafting Briefing…" else "Preview Morning Briefing",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.Accent,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun DiagnosticsWatchdogCard(
    proactiveState: ProactiveState,
    diagnostics: BatteryDiagnostics,
    onToggleEnabled: (Boolean) -> Unit,
    onThresholdChange: (Float) -> Unit,
    onCoolDownNow: () -> Unit
) {
    val tempLabel = if (diagnostics.temperatureC > 0f) {
        "${"%.1f".format(Locale.US, diagnostics.temperatureC)}°C"
    } else {
        "—"
    }
    val statusColor = when {
        diagnostics.isOverheating -> JarvisColors.ErrorRed
        diagnostics.temperatureC >= proactiveState.tempThresholdCelsius - 2.5f -> JarvisColors.WarningAmber
        else -> JarvisColors.ActiveGreen
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(
            1.dp,
            if (diagnostics.isOverheating) JarvisColors.ErrorRed.copy(alpha = 0.55f) else JarvisColors.Border
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Thermostat,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Diagnostics Watchdog",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = "${diagnostics.statusLabel} · ${diagnostics.percentage}%${if (diagnostics.isCharging) " charging" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = tempLabel,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Switch(
                    checked = proactiveState.watchdogEnabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = JarvisColors.Background,
                        checkedTrackColor = JarvisColors.Accent,
                        uncheckedThumbColor = JarvisColors.TextSecondary,
                        uncheckedTrackColor = JarvisColors.Background,
                        uncheckedBorderColor = JarvisColors.Border
                    )
                )
            }

            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Alert threshold (30-min cooldown)",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${proactiveState.tempThresholdCelsius.roundToInt()}°C",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = JarvisColors.Accent
                    )
                }
                Slider(
                    value = proactiveState.tempThresholdCelsius,
                    onValueChange = onThresholdChange,
                    valueRange = ProactivePreferences.MIN_TEMP_THRESHOLD_C..ProactivePreferences.MAX_TEMP_THRESHOLD_C,
                    steps = 11,
                    colors = SliderDefaults.colors(
                        thumbColor = JarvisColors.Accent,
                        activeTrackColor = JarvisColors.Accent,
                        inactiveTrackColor = JarvisColors.SurfaceElevated
                    )
                )
            }

            if (diagnostics.lastCoolDownMessage.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = JarvisColors.Background,
                    border = BorderStroke(1.dp, JarvisColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = diagnostics.lastCoolDownMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Button(
                onClick = onCoolDownNow,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (diagnostics.isOverheating) JarvisColors.WarningAmber else JarvisColors.AccentMuted,
                    contentColor = if (diagnostics.isOverheating) JarvisColors.Background else JarvisColors.Accent
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.AcUnit,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Cool Down Now",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VipGatekeeperCard(
    proactiveState: ProactiveState,
    notifListenerEnabled: Boolean,
    onRepeatCallerToggle: (Boolean) -> Unit,
    onAddVip: (String) -> Unit,
    onRemoveVip: (String) -> Unit,
    onOpenNotificationAccess: () -> Unit
) {
    var vipInput by remember { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(
            1.dp,
            if (proactiveState.vipContacts.isNotEmpty() || proactiveState.repeatCallerBreakthrough) {
                JarvisColors.Accent.copy(alpha = 0.35f)
            } else {
                JarvisColors.Border
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "VIP DND Gatekeeper",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = "Breaks through Gaming Mode, Study Mode & DND with priority Glyph + TTS",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                }
            }

            if (!notifListenerEnabled) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = JarvisColors.WarningAmber.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, JarvisColors.WarningAmber.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenNotificationAccess() }
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = JarvisColors.WarningAmber,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Tap to grant Notification Access for VIP override.",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.WarningAmber
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Repeat-Caller Breakthrough",
                        style = MaterialTheme.typography.labelMedium,
                        color = JarvisColors.TextPrimary,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Allow same caller calling 2× within 3 minutes",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                }
                Switch(
                    checked = proactiveState.repeatCallerBreakthrough,
                    onCheckedChange = onRepeatCallerToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = JarvisColors.Background,
                        checkedTrackColor = JarvisColors.Accent,
                        uncheckedThumbColor = JarvisColors.TextSecondary,
                        uncheckedTrackColor = JarvisColors.Background,
                        uncheckedBorderColor = JarvisColors.Border
                    )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = vipInput,
                    onValueChange = { vipInput = it },
                    placeholder = {
                        Text(
                            text = "VIP name, phone, or keyword…",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.TextSecondary
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JarvisColors.Accent,
                        unfocusedBorderColor = JarvisColors.Border,
                        focusedTextColor = JarvisColors.TextPrimary,
                        unfocusedTextColor = JarvisColors.TextPrimary,
                        cursorColor = JarvisColors.Accent
                    ),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        val trimmed = vipInput.trim()
                        if (trimmed.isNotEmpty()) {
                            onAddVip(trimmed)
                            vipInput = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisColors.Accent,
                        contentColor = JarvisColors.Background
                    ),
                    modifier = Modifier.height(50.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Add VIP",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (proactiveState.vipContacts.isEmpty()) {
                Text(
                    text = "Empty by default — add VIP contacts or urgent keywords (stored strictly on-device).",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextSecondary
                )
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    proactiveState.vipContacts.forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = JarvisColors.AccentMuted,
                            border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = entry,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JarvisColors.Accent,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { onRemoveVip(entry) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove $entry",
                                        tint = JarvisColors.Accent,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatHour(hour24: Int): String {
    val h = hour24 % 24
    return when {
        h == 0 -> "12 AM"
        h < 12 -> "$h AM"
        h == 12 -> "12 PM"
        else -> "${h - 12} PM"
    }
}
