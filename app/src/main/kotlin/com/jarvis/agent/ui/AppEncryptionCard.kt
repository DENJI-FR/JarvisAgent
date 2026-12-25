package com.jarvis.agent.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.NoEncryption
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.agent.security.AppEncryptionState
import com.jarvis.agent.ui.theme.JarvisColors

/**
 * Settings card inside the HUD tab for toggling Tink AES-256-GCM encryption on chats,
 * commands, and custom aliases, controlling FLAG_SECURE screenshot/Recents protection,
 * and wiping encrypted local history.
 */
@Composable
fun AppEncryptionCard(
    encryptionState: AppEncryptionState,
    aliasCount: Int,
    onEncryptionToggle: (Boolean) -> Unit,
    onBlockScreenshotsToggle: (Boolean) -> Unit,
    onWipeHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmWipe by remember { mutableStateOf(false) }
    val enabled = encryptionState.encryptionEnabled
    val accentTint = if (enabled) JarvisColors.ActiveGreen else JarvisColors.WarningAmber

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            containerColor = JarvisColors.Surface,
            titleContentColor = JarvisColors.TextPrimary,
            textContentColor = JarvisColors.TextSecondary,
            title = {
                Text(
                    text = "Wipe Encrypted History?",
                    style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 0.2.sp)
                )
            },
            text = {
                Text(
                    text = "This permanently deletes all stored chats, commands, and tool logs from this device.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmWipe = false
                        onWipeHistory()
                    }
                ) {
                    Text("Wipe", color = JarvisColors.ErrorRed, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipe = false }) {
                    Text("Cancel", color = JarvisColors.TextSecondary)
                }
            }
        )
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, if (enabled) accentTint.copy(alpha = 0.35f) else JarvisColors.Border),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (enabled) Icons.Rounded.EnhancedEncryption else Icons.Rounded.NoEncryption,
                    contentDescription = null,
                    tint = accentTint,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "App Encryption & Privacy",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = if (enabled) {
                            if (encryptionState.cipherHealthy) {
                                "AES-256-GCM · Android Keystore active"
                            } else {
                                "Keystore warning — plaintext write blocked"
                            }
                        } else {
                            "Encryption OFF — local chats stored unencrypted"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = accentTint
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onEncryptionToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = JarvisColors.Background,
                        checkedTrackColor = JarvisColors.ActiveGreen,
                        uncheckedThumbColor = JarvisColors.TextSecondary,
                        uncheckedTrackColor = JarvisColors.Background,
                        uncheckedBorderColor = JarvisColors.Border
                    )
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Block Screenshots & Recents",
                        style = MaterialTheme.typography.labelMedium,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = "Applies FLAG_SECURE while encryption is ON",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                }
                Switch(
                    checked = encryptionState.blockScreenshots,
                    enabled = enabled,
                    onCheckedChange = onBlockScreenshotsToggle,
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
                text = "Protected at rest: ${encryptionState.encryptedRecordCount} chat/command entries · $aliasCount custom aliases. API keys are always Tink-encrypted separately.",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.TextSecondary
            )

            OutlinedButton(
                onClick = { confirmWipe = true },
                border = BorderStroke(1.dp, JarvisColors.ErrorRed.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteForever,
                    contentDescription = null,
                    tint = JarvisColors.ErrorRed,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Wipe Encrypted History",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.ErrorRed
                )
            }
        }
    }
}
