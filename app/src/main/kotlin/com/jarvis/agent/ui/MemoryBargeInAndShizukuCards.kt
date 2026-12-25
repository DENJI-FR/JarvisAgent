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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.agent.service.ShizukuManager
import com.jarvis.agent.ui.theme.JarvisColors

@Composable
fun JarvisMemoryCard(
    memories: Map<String, String>,
    onDeleteMemory: (String) -> Unit,
    onClearAll: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Psychology,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Jarvis Memory",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = if (memories.isEmpty()) {
                            "Empty — tell Jarvis anything to remember"
                        } else {
                            "${memories.size} saved on-device fact(s)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                }
                if (memories.isNotEmpty()) {
                    TextButton(onClick = onClearAll) {
                        Text(
                            text = "Clear All",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.ErrorRed,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (memories.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = JarvisColors.Background,
                    border = BorderStroke(1.dp, JarvisColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Stored strictly on this device (DataStore) and injected only into your Gemini system prompt. Try saying \"Remember my bike is at Gate 2\" or \"Call me Boss\".",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    memories.entries.sortedBy { it.key.lowercase() }.forEach { (key, value) ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = JarvisColors.Background,
                            border = BorderStroke(1.dp, JarvisColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = key.replace('_', ' ').uppercase(),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp
                                        ),
                                        color = JarvisColors.Accent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = value,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = JarvisColors.TextPrimary
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteMemory(key) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Forget $key",
                                        tint = JarvisColors.TextSecondary,
                                        modifier = Modifier.size(16.dp)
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

@Composable
fun VoiceBargeInCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, if (enabled) JarvisColors.Accent.copy(alpha = 0.4f) else JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = if (enabled) JarvisColors.Accent else JarvisColors.TextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Voice Barge-In (Interrupt)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = JarvisColors.TextPrimary
                )
                Text(
                    text = "Interrupt Jarvis mid-sentence via Essential Key, Now Bar tap, or speaking loudly (uses AEC / headset guard).",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextSecondary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = JarvisColors.Background,
                    checkedTrackColor = JarvisColors.Accent,
                    uncheckedThumbColor = JarvisColors.TextSecondary,
                    uncheckedTrackColor = JarvisColors.Background,
                    uncheckedBorderColor = JarvisColors.Border
                )
            )
        }
    }
}

@Composable
fun ShizukuSetupHelperCard(
    shizukuInstalled: Boolean,
    onOpenShizukuApp: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Shizuku Setup Helper (Optional)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = "Shizuku is offline — run one of these from PC USB debugging:",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                }
            }
            ShizukuCommandsBlock(
                shizukuInstalled = shizukuInstalled,
                onOpenShizukuApp = onOpenShizukuApp
            )
        }
    }
}

@Composable
fun ShizukuCommandsBlock(
    shizukuInstalled: Boolean,
    onOpenShizukuApp: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var copiedCmd by remember { mutableStateOf(false) }
    var copiedPs by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Standard fallback (Command Prompt):",
            style = MaterialTheme.typography.labelSmall,
            color = JarvisColors.TextSecondary
        )
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = JarvisColors.Background,
            border = BorderStroke(1.dp, JarvisColors.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            SelectionContainer {
                Text(
                    text = ShizukuManager.SHIZUKU_START_COMMAND,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    lineHeight = 15.sp,
                    color = JarvisColors.Accent,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        Button(
            onClick = {
                clipboard.setText(AnnotatedString(ShizukuManager.SHIZUKU_START_COMMAND))
                copiedCmd = true
                copiedPs = false
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = JarvisColors.Accent,
                contentColor = JarvisColors.Background
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = if (copiedCmd) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                contentDescription = null,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (copiedCmd) "Copied CMD Command!" else "Copy ADB Command",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }

        Text(
            text = "Windows PowerShell tip (run inside platform-tools):",
            style = MaterialTheme.typography.labelSmall,
            color = JarvisColors.TextSecondary
        )
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = JarvisColors.Background,
            border = BorderStroke(1.dp, JarvisColors.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            SelectionContainer {
                Text(
                    text = ShizukuManager.SHIZUKU_POWERSHELL_COMMAND,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    lineHeight = 15.sp,
                    color = JarvisColors.Accent,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        OutlinedButton(
            onClick = {
                clipboard.setText(AnnotatedString(ShizukuManager.SHIZUKU_POWERSHELL_COMMAND))
                copiedPs = true
                copiedCmd = false
            },
            border = BorderStroke(1.dp, JarvisColors.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = if (copiedPs) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                contentDescription = null,
                tint = JarvisColors.Accent,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (copiedPs) "Copied PowerShell Command!" else "Copy PowerShell Command",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.TextPrimary,
                maxLines = 1
            )
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = JarvisColors.Background,
            border = BorderStroke(1.dp, JarvisColors.Border),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Newer Android / Shizuku note:",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = JarvisColors.WarningAmber
                )
                Text(
                    text = "If start.sh prints \"No such file or directory\", open your Shizuku app and copy the exact libshizuku.so command shown on your device (each install uses a unique app path).",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextSecondary
                )
                Text(
                    text = "Success check: look for \"shizuku_starter exit with 0\", then Shizuku shows \"Shizuku is running\".",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.ActiveGreen
                )
            }
        }

        if (shizukuInstalled) {
            OutlinedButton(
                onClick = onOpenShizukuApp,
                border = BorderStroke(1.dp, JarvisColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = JarvisColors.TextPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Open Shizuku App",
                    color = JarvisColors.TextPrimary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        } else {
            Text(
                text = "Shizuku app (${ShizukuManager.SHIZUKU_PACKAGE_NAME}) is not installed yet.",
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.WarningAmber
            )
        }
    }
}
