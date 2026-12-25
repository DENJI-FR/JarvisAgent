package com.jarvis.agent.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.jarvis.agent.data.EssentialKeyTriggerMode
import com.jarvis.agent.data.ModeAndKeyPreferences
import com.jarvis.agent.data.ModesAndKeyState
import com.jarvis.agent.protocols.StarkProtocol
import com.jarvis.agent.ui.theme.JarvisColors

/**
 * HUD card for Gaming Mode, Study Mode / Focus Lock, and editable blocked-apps list.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartModesCard(
    modesState: ModesAndKeyState,
    onTriggerProtocol: (StarkProtocol) -> Unit,
    onAddBlockedPackage: (String) -> Unit,
    onRemoveBlockedPackage: (String) -> Unit,
    onResetBlockedPackages: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showBlockList by remember { mutableStateOf(false) }
    var customPkgInput by remember { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Smart Modes · Gaming & Study Focus",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = JarvisColors.TextPrimary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ModeToggleChip(
                    title = "Gaming Mode",
                    active = modesState.gamingModeActive,
                    subtitle = if (modesState.gamingModeActive) "DND · 85% Audio" else "Tap to start",
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.SportsEsports,
                            contentDescription = null,
                            tint = if (modesState.gamingModeActive) JarvisColors.ActiveGreen else JarvisColors.Accent,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = {
                        onTriggerProtocol(
                            if (modesState.gamingModeActive) StarkProtocol.EXIT_GAMING_MODE
                            else StarkProtocol.GAMING_MODE
                        )
                    },
                    modifier = Modifier.weight(1f)
                )

                ModeToggleChip(
                    title = "Study Mode",
                    active = modesState.studyModeActive,
                    subtitle = if (modesState.studyModeActive) "Lock ON (${modesState.studyBlockedPackages.size})" else "Focus Lock",
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.MenuBook,
                            contentDescription = null,
                            tint = if (modesState.studyModeActive) JarvisColors.WarningAmber else JarvisColors.Accent,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = {
                        onTriggerProtocol(
                            if (modesState.studyModeActive) StarkProtocol.EXIT_STUDY_MODE
                            else StarkProtocol.STUDY_MODE
                        )
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showBlockList = !showBlockList }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Blocked Apps in Study Mode (${modesState.studyBlockedPackages.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.TextSecondary,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (showBlockList) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = JarvisColors.TextSecondary
                )
            }

            AnimatedVisibility(visible = showBlockList) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customPkgInput,
                            onValueChange = { customPkgInput = it },
                            placeholder = {
                                Text(
                                    text = "com.example.app",
                                    fontSize = 12.sp,
                                    color = JarvisColors.TextSecondary.copy(alpha = 0.6f)
                                )
                            },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = JarvisColors.Accent,
                                unfocusedBorderColor = JarvisColors.Border,
                                focusedTextColor = JarvisColors.TextPrimary,
                                unfocusedTextColor = JarvisColors.TextPrimary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val pkg = customPkgInput.trim()
                                if (pkg.contains('.')) {
                                    onAddBlockedPackage(pkg)
                                    customPkgInput = ""
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Add blocked app",
                                tint = JarvisColors.Accent
                            )
                        }
                    }

                    Text(
                        text = "Quick presets:",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ModeAndKeyPreferences.COMMON_DISTRACTION_PRESETS.forEach { (label, pkg) ->
                            val isBlocked = modesState.studyBlockedPackages.contains(pkg.lowercase())
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (isBlocked) JarvisColors.ErrorRedBg else JarvisColors.Background,
                                border = BorderStroke(
                                    1.dp,
                                    if (isBlocked) JarvisColors.ErrorRed.copy(alpha = 0.5f) else JarvisColors.Border
                                ),
                                modifier = Modifier.clickable {
                                    if (isBlocked) onRemoveBlockedPackage(pkg) else onAddBlockedPackage(pkg)
                                }
                            ) {
                                Text(
                                    text = if (isBlocked) "✕ $label" else "+ $label",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isBlocked) JarvisColors.ErrorRed else JarvisColors.TextSecondary,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        modesState.studyBlockedPackages.forEach { pkg ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = JarvisColors.Background,
                                border = BorderStroke(1.dp, JarvisColors.Border),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = pkg,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = JarvisColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { onRemoveBlockedPackage(pkg) },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove $pkg",
                                            tint = JarvisColors.TextSecondary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    TextButton(onClick = onResetBlockedPackages) {
                        Text(
                            text = "Reset Default Distraction List",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.Accent
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeToggleChip(
    title: String,
    active: Boolean,
    subtitle: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (active) JarvisColors.AccentMuted else JarvisColors.Background,
        border = BorderStroke(
            if (active) 1.5.dp else 1.dp,
            if (active) JarvisColors.Accent else JarvisColors.Border
        ),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                icon()
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = JarvisColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) JarvisColors.Accent else JarvisColors.TextSecondary,
                maxLines = 1
            )
        }
    }
}

/**
 * Nothing Phone (3a) Essential Key hardware trigger + Shizuku Essential Space helper card.
 */
@Composable
fun EssentialKeyCard(
    modesState: ModesAndKeyState,
    accessibilityConnected: Boolean,
    shizukuReady: Boolean,
    essentialShizukuNote: String,
    onEnabledToggle: (Boolean) -> Unit,
    onOnlyModeToggle: (Boolean) -> Unit,
    onTriggerModeChange: (EssentialKeyTriggerMode) -> Unit,
    onDetectClick: () -> Unit,
    onCancelDetectClick: () -> Unit,
    onClearDetectedKey: () -> Unit,
    onFreeEssentialKeyClick: () -> Unit,
    onRestoreEssentialSpaceClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(
            1.dp,
            if (modesState.essentialKeyEnabled) JarvisColors.Accent.copy(alpha = 0.45f) else JarvisColors.Border
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.TouchApp,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Essential Key Trigger (Phone 3a)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = if (modesState.hasDetectedKey) {
                            "Detected: keyCode=${modesState.essentialKeyCode}, scanCode=${modesState.essentialKeyScanCode}"
                        } else {
                            "Tap 'Detect Essential Key' to map physical button"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                }
                Switch(
                    checked = modesState.essentialKeyEnabled,
                    onCheckedChange = onEnabledToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = JarvisColors.Background,
                        checkedTrackColor = JarvisColors.Accent,
                        uncheckedThumbColor = JarvisColors.TextSecondary,
                        uncheckedTrackColor = JarvisColors.Background,
                        uncheckedBorderColor = JarvisColors.Border
                    )
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Essential Key Only (Zero Idle Mic)",
                        style = MaterialTheme.typography.labelMedium,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = "Auto-pauses continuous Wake Word loop to save battery",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                }
                Switch(
                    checked = modesState.essentialKeyOnlyMode,
                    onCheckedChange = onOnlyModeToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = JarvisColors.Background,
                        checkedTrackColor = JarvisColors.ActiveGreen,
                        uncheckedThumbColor = JarvisColors.TextSecondary,
                        uncheckedTrackColor = JarvisColors.Background,
                        uncheckedBorderColor = JarvisColors.Border
                    )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EssentialKeyTriggerMode.entries.forEach { mode ->
                    val selected = modesState.essentialKeyTriggerMode == mode
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) JarvisColors.AccentMuted else JarvisColors.Background,
                        border = BorderStroke(1.dp, if (selected) JarvisColors.Accent else JarvisColors.Border),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onTriggerModeChange(mode) }
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) JarvisColors.Accent else JarvisColors.TextSecondary,
                            maxLines = 1,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (modesState.detectingEssentialKey) onCancelDetectClick() else onDetectClick()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (modesState.detectingEssentialKey) JarvisColors.WarningAmber else JarvisColors.Accent,
                        contentColor = JarvisColors.Background
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RadioButtonChecked,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (modesState.detectingEssentialKey) "Press Key Now… (Cancel)" else "Detect Essential Key",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                if (modesState.hasDetectedKey) {
                    OutlinedButton(
                        onClick = onClearDetectedKey,
                        border = BorderStroke(1.dp, JarvisColors.Border)
                    ) {
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.TextSecondary
                        )
                    }
                }
            }

            if (modesState.essentialKeyNote.isNotBlank()) {
                Text(
                    text = modesState.essentialKeyNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.Accent
                )
            }

            val diagText = when {
                !accessibilityConnected -> "AccessibilityService not connected (toggle OFF/ON in Settings after updating)"
                modesState.lastKeyEventDebug.isNotBlank() -> modesState.lastKeyEventDebug
                modesState.detectingEssentialKey -> "Listening for raw hardware keyEvent (incl. keyCode=0)…"
                else -> "AccessibilityService connected · waiting for keyEvent"
            }
            Text(
                text = diagText,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = if (!accessibilityConnected) JarvisColors.WarningAmber else JarvisColors.TextSecondary
            )

            Text(
                text = "Shizuku Helper (Optional · Frees Single Press)",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.TextSecondary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onFreeEssentialKeyClick,
                    border = BorderStroke(1.dp, if (shizukuReady) JarvisColors.Accent.copy(alpha = 0.6f) else JarvisColors.Border),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = if (shizukuReady) JarvisColors.Accent else JarvisColors.TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Free Key (Shizuku)",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextPrimary,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onRestoreEssentialSpaceClick,
                    border = BorderStroke(1.dp, JarvisColors.Border),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = null,
                        tint = JarvisColors.TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Restore Space",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextPrimary,
                        maxLines = 1
                    )
                }
            }

            if (essentialShizukuNote.isNotBlank()) {
                Text(
                    text = essentialShizukuNote,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = JarvisColors.Accent
                )
            }
        }
    }
}
