package com.jarvis.agent.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.agent.agent.ChatEntry
import com.jarvis.agent.agent.HandsFreePhase
import com.jarvis.agent.agent.JarvisUiState
import com.jarvis.agent.agent.ToolCallRecord
import com.jarvis.agent.service.ShizukuManager
import com.jarvis.agent.ui.theme.JarvisColors

private val SAMPLE_PROMPTS = listOf(
    "Turn on the flashlight",
    "Set private DNS to dns.adguard-dns.com",
    "Turn off Wi-Fi",
    "What's on my screen?"
)

@Composable
fun JarvisDashboard(
    state: JarvisUiState,
    serviceConnected: Boolean,
    serviceEnabledInSettings: Boolean,
    shizukuRunning: Boolean,
    shizukuAuthorized: Boolean,
    shizukuBound: Boolean,
    shizukuInstalled: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onBindShizukuService: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onHandsFreeToggle: (Boolean) -> Unit,
    onInputChange: (String) -> Unit,
    onSendClick: () -> Unit,
    onQuickPrompt: (String) -> Unit,
    onMicToggle: () -> Unit,
    onTtsToggle: () -> Unit,
    onClearChat: () -> Unit
) {
    val listState = rememberLazyListState()
    val totalRows = state.entries.size + if (state.isRunning) 1 else 0
    var showShizukuDialog by remember { mutableStateOf(false) }

    LaunchedEffect(totalRows, state.liveToolCalls.size) {
        if (totalRows > 0) {
            listState.animateScrollToItem(totalRows - 1)
        }
    }

    if (showShizukuDialog) {
        ShizukuSetupDialog(
            shizukuInstalled = shizukuInstalled,
            onOpenShizukuApp = {
                showShizukuDialog = false
                onOpenShizukuApp()
            },
            onDismiss = { showShizukuDialog = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JarvisColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        DashboardHeader(
            modelName = state.modelName,
            ttsEnabled = state.ttsEnabled,
            hasMessages = state.entries.isNotEmpty(),
            onTtsToggle = onTtsToggle,
            onClearChat = onClearChat
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CompactStatusPill(
                title = "Accessibility",
                subtitle = when {
                    serviceConnected -> "Active"
                    serviceEnabledInSettings -> "Awaiting bind"
                    else -> "Disabled"
                },
                isPositive = serviceConnected,
                isWarning = !serviceConnected,
                onClick = onOpenAccessibilitySettings,
                modifier = Modifier.weight(1f)
            )

            CompactStatusPill(
                title = "Shizuku",
                subtitle = when {
                    !shizukuRunning -> "Not Running"
                    !shizukuAuthorized -> "Tap to Authorize"
                    shizukuBound -> "Connected"
                    else -> "Connected (binding…)"
                },
                isPositive = shizukuRunning && shizukuAuthorized,
                isWarning = !shizukuRunning || !shizukuAuthorized,
                onClick = {
                    when {
                        !shizukuRunning -> showShizukuDialog = true
                        !shizukuAuthorized -> onRequestShizukuPermission()
                        !shizukuBound -> onBindShizukuService()
                    }
                },
                modifier = Modifier.weight(1f)
            )
        }

        HandsFreeToggleBar(
            enabled = state.handsFreeEnabled,
            phase = state.handsFreePhase,
            onToggle = onHandsFreeToggle,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        if (!state.apiKeyConfigured) {
            ApiKeyWarningBanner(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (state.entries.isEmpty() && !state.isRunning) {
                EmptyWelcomePane(
                    onPromptPicked = onQuickPrompt,
                    modifier = Modifier.align(Alignment.Center)
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(items = state.entries, key = { it.id }) { entry ->
                        when (entry) {
                            is ChatEntry.User -> UserBubble(text = entry.text)
                            is ChatEntry.Assistant -> AssistantBubble(entry = entry)
                        }
                    }

                    if (state.isRunning) {
                        item(key = "active-run-indicator") {
                            LiveProgressBubble(
                                status = state.statusLine.ifBlank { "Working…" },
                                toolCalls = state.liveToolCalls
                            )
                        }
                    }
                }
            }
        }

        CommandInputBar(
            value = state.inputText,
            isRunning = state.isRunning,
            isListening = state.isListening || state.handsFreePhase == HandsFreePhase.AWAITING_COMMAND,
            onValueChange = onInputChange,
            onSendClick = onSendClick,
            onMicToggle = onMicToggle
        )
    }
}

@Composable
private fun HandsFreeToggleBar(
    enabled: Boolean,
    phase: HandsFreePhase,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeAccent = when (phase) {
        HandsFreePhase.AWAITING_COMMAND -> JarvisColors.Accent
        HandsFreePhase.PROCESSING, HandsFreePhase.SPEAKING -> JarvisColors.Accent
        HandsFreePhase.LISTENING_WAKE -> JarvisColors.ActiveGreen
        HandsFreePhase.ERROR -> JarvisColors.ErrorRed
        HandsFreePhase.OFF -> JarvisColors.TextSecondary
    }
    val containerColor = if (enabled) JarvisColors.SurfaceElevated else JarvisColors.Surface
    val borderColor = if (enabled) activeAccent.copy(alpha = 0.45f) else JarvisColors.Border

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onToggle(!enabled) },
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (enabled) Icons.Rounded.GraphicEq else Icons.Rounded.MicOff,
                contentDescription = null,
                tint = activeAccent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Hands-Free Voice",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = phase.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = activeAccent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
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
private fun DashboardHeader(
    modelName: String,
    ttsEnabled: Boolean,
    hasMessages: Boolean,
    onTtsToggle: () -> Unit,
    onClearChat: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(JarvisColors.Accent)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "JARVIS",
                style = MaterialTheme.typography.titleMedium,
                color = JarvisColors.TextPrimary
            )
            Text(
                text = modelName,
                style = MaterialTheme.typography.labelSmall,
                color = JarvisColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onTtsToggle) {
            Icon(
                imageVector = if (ttsEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                contentDescription = if (ttsEnabled) "Mute spoken replies" else "Speak replies aloud",
                tint = if (ttsEnabled) JarvisColors.Accent else JarvisColors.TextSecondary
            )
        }
        IconButton(onClick = onClearChat, enabled = hasMessages) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = "Clear conversation",
                tint = if (hasMessages) JarvisColors.TextSecondary else JarvisColors.Border
            )
        }
    }
}

@Composable
private fun CompactStatusPill(
    title: String,
    subtitle: String,
    isPositive: Boolean,
    isWarning: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isPositive) JarvisColors.ActiveGreenBg else JarvisColors.WarningAmberBg
    val tintColor = if (isPositive) JarvisColors.ActiveGreen else JarvisColors.WarningAmber

    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(1.dp, tintColor.copy(alpha = if (isWarning) 0.45f else 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(tintColor)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = tintColor,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ShizukuSetupDialog(
    shizukuInstalled: Boolean,
    onOpenShizukuApp: () -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JarvisColors.Surface,
        titleContentColor = JarvisColors.TextPrimary,
        textContentColor = JarvisColors.TextSecondary,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Terminal,
                contentDescription = null,
                tint = JarvisColors.Accent
            )
        },
        title = {
            Text(
                text = "Shizuku Not Running",
                style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 0.2.sp)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Without root, Shizuku stops after every phone reboot. Plug your phone into your Windows PC with USB debugging enabled and run:",
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 13.sp,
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
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = JarvisColors.Accent,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            clipboard.setText(AnnotatedString(ShizukuManager.SHIZUKU_START_COMMAND))
                            copied = true
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisColors.Accent,
                            contentColor = JarvisColors.Background
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (copied) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (copied) "Copied!" else "Copy Command",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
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
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Close",
                    color = JarvisColors.Accent
                )
            }
        }
    )
}

@Composable
private fun ApiKeyWarningBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = JarvisColors.ErrorRedBg,
        border = BorderStroke(1.dp, JarvisColors.ErrorRed.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = JarvisColors.ErrorRed,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Set GEMINI_API_KEY in local.properties and rebuild.",
                style = MaterialTheme.typography.labelMedium,
                color = JarvisColors.ErrorRed
            )
        }
    }
}

@Composable
private fun EmptyWelcomePane(
    onPromptPicked: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Ready for commands",
            style = MaterialTheme.typography.titleMedium.copy(letterSpacing = 0.3.sp),
            color = JarvisColors.TextPrimary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Say \"Hey Jarvis\" with Hands-Free enabled, tap the mic, or type below to control apps, read the screen, or adjust settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = JarvisColors.TextSecondary,
            fontSize = 14.sp
        )
        Spacer(modifier = Modifier.height(20.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SAMPLE_PROMPTS.forEach { suggestion ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = JarvisColors.SurfaceElevated,
                    border = BorderStroke(1.dp, JarvisColors.Border),
                    modifier = Modifier.clickable { onPromptPicked(suggestion) }
                ) {
                    Text(
                        text = suggestion,
                        style = MaterialTheme.typography.labelMedium,
                        color = JarvisColors.TextPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 290.dp),
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp),
            color = JarvisColors.AccentMuted,
            border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.25f))
        ) {
            SelectionContainer {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = JarvisColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantBubble(entry: ChatEntry.Assistant) {
    val borderColor = if (entry.isError) {
        JarvisColors.ErrorRed.copy(alpha = 0.35f)
    } else {
        JarvisColors.Border
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start
    ) {
        if (entry.toolCalls.isNotEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                entry.toolCalls.forEach { call ->
                    CollapsibleToolChip(record = call)
                }
            }
        }

        Surface(
            modifier = Modifier.widthIn(max = 320.dp),
            shape = RoundedCornerShape(topStart = 4.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
            color = if (entry.isError) JarvisColors.ErrorRedBg else JarvisColors.Surface,
            border = BorderStroke(1.dp, borderColor)
        ) {
            SelectionContainer {
                Text(
                    text = entry.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (entry.isError) JarvisColors.ErrorRed else JarvisColors.TextPrimary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveProgressBubble(
    status: String,
    toolCalls: List<ToolCallRecord>
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start
    ) {
        if (toolCalls.isNotEmpty()) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                toolCalls.forEach { call ->
                    CollapsibleToolChip(record = call, showInlineSummary = true)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = JarvisColors.Surface,
            border = BorderStroke(1.dp, JarvisColors.Border)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = JarvisColors.Accent
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = status,
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun CollapsibleToolChip(
    record: ToolCallRecord,
    showInlineSummary: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }
    val statusColor = if (record.success) JarvisColors.ActiveGreen else JarvisColors.ErrorRed

    Column {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = JarvisColors.SurfaceElevated,
            border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f)),
            modifier = Modifier.clickable { expanded = !expanded }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (record.success) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = if (showInlineSummary && record.resultSummary.isNotBlank()) {
                        "${record.name} · ${record.resultSummary}"
                    } else {
                        record.name
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = if (showInlineSummary) 240.dp else 180.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse tool details" else "Expand tool details",
                    tint = JarvisColors.TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Surface(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .widthIn(max = 310.dp),
                shape = RoundedCornerShape(10.dp),
                color = JarvisColors.Surface,
                border = BorderStroke(1.dp, JarvisColors.Border)
            ) {
                SelectionContainer {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = record.resultSummary,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusColor
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "ARGS",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.TextSecondary
                        )
                        Text(
                            text = record.argsJson,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            color = JarvisColors.TextPrimary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "OUTPUT",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.TextSecondary
                        )
                        Text(
                            text = record.rawResultJson.take(900),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            color = JarvisColors.TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CommandInputBar(
    value: String,
    isRunning: Boolean,
    isListening: Boolean,
    onValueChange: (String) -> Unit,
    onSendClick: () -> Unit,
    onMicToggle: () -> Unit
) {
    Surface(
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = if (isListening) "Listening…" else "Ask Jarvis or tap mic",
                        color = JarvisColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                maxLines = 4,
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = JarvisColors.Accent,
                    unfocusedBorderColor = JarvisColors.Border,
                    focusedContainerColor = JarvisColors.Background,
                    unfocusedContainerColor = JarvisColors.Background,
                    focusedTextColor = JarvisColors.TextPrimary,
                    unfocusedTextColor = JarvisColors.TextPrimary,
                    cursorColor = JarvisColors.Accent
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSendClick() })
            )

            Spacer(modifier = Modifier.width(8.dp))

            val micBg = if (isListening) JarvisColors.ErrorRed else JarvisColors.SurfaceElevated
            val micIconColor = if (isListening) JarvisColors.Background else JarvisColors.Accent
            Surface(
                shape = CircleShape,
                color = micBg,
                border = if (isListening) null else BorderStroke(1.dp, JarvisColors.Border),
                modifier = Modifier
                    .size(48.dp)
                    .clickable(enabled = !isRunning, onClick = onMicToggle)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isListening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isListening) "Stop listening" else "Voice command",
                        tint = micIconColor
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            val canSend = value.isNotBlank() && !isRunning
            Surface(
                shape = CircleShape,
                color = if (canSend) JarvisColors.Accent else JarvisColors.SurfaceElevated,
                modifier = Modifier
                    .size(48.dp)
                    .clickable(enabled = canSend, onClick = onSendClick)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send command",
                        tint = if (canSend) JarvisColors.Background else JarvisColors.TextSecondary
                    )
                }
            }
        }
    }
}
