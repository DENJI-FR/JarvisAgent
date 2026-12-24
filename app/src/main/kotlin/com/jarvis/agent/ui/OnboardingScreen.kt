package com.jarvis.agent.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.agent.BuildConfig
import com.jarvis.agent.service.ShizukuManager
import com.jarvis.agent.ui.theme.JarvisColors

data class OnboardingStatus(
    val hasMicPermission: Boolean,
    val hasContactsPermission: Boolean,
    val hasNotificationsPermission: Boolean,
    val accessibilityConnected: Boolean,
    val accessibilityEnabledInSettings: Boolean,
    val shizukuRunning: Boolean,
    val shizukuAuthorized: Boolean,
    val shizukuBound: Boolean,
    val shizukuInstalled: Boolean
)

@Composable
fun OnboardingScreen(
    status: OnboardingStatus,
    onRequestMic: () -> Unit,
    onRequestContacts: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestAllCore: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onFinish: () -> Unit
) {
    var step by remember { mutableIntStateOf(0) }
    val totalSteps = 3

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JarvisColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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
                    text = "JARVIS SETUP",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    color = JarvisColors.TextPrimary
                )
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · Step ${step + 1} of $totalSteps",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextSecondary
                )
            }
            TextButton(onClick = onFinish) {
                Text(
                    text = "Skip",
                    color = JarvisColors.TextSecondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            repeat(totalSteps) { index ->
                val active = index <= step
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (active) JarvisColors.Accent else JarvisColors.Border)
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            AnimatedContent(targetState = step, label = "onboarding-step") { currentStep ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (currentStep) {
                        0 -> CorePermissionsStep(
                            status = status,
                            onRequestMic = onRequestMic,
                            onRequestContacts = onRequestContacts,
                            onRequestNotifications = onRequestNotifications,
                            onRequestAllCore = onRequestAllCore
                        )

                        1 -> AccessibilityStep(
                            connected = status.accessibilityConnected,
                            enabledInSettings = status.accessibilityEnabledInSettings,
                            onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                            onOpenAppInfoSettings = onOpenAppInfoSettings
                        )

                        else -> OptionalShizukuStep(
                            status = status,
                            onRequestShizukuPermission = onRequestShizukuPermission,
                            onOpenShizukuApp = onOpenShizukuApp
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (step > 0) {
                OutlinedButton(
                    onClick = { step -= 1 },
                    border = BorderStroke(1.dp, JarvisColors.Border),
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = JarvisColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Back", color = JarvisColors.TextPrimary)
                }
            }

            if (step < totalSteps - 1) {
                Button(
                    onClick = { step += 1 },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisColors.Accent,
                        contentColor = JarvisColors.Background
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text(
                        text = "Continue",
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                val connected = status.shizukuRunning && status.shizukuAuthorized && status.shizukuBound
                Button(
                    onClick = onFinish,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (connected) JarvisColors.ActiveGreen else JarvisColors.Accent,
                        contentColor = JarvisColors.Background
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text(
                        text = if (connected) "Start Using Jarvis" else "Skip & Start Using Jarvis",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun CorePermissionsStep(
    status: OnboardingStatus,
    onRequestMic: () -> Unit,
    onRequestContacts: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestAllCore: () -> Unit
) {
    val allGranted = status.hasMicPermission &&
        status.hasContactsPermission &&
        status.hasNotificationsPermission

    StepHeaderBadge(text = "STEP 1 · CORE", isMuted = false)
    Text(
        text = "Core Permissions",
        style = MaterialTheme.typography.headlineSmall,
        color = JarvisColors.TextPrimary,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        text = "Required for voice commands, smart contact actions, and wake-word alerts. No Shizuku or root needed.",
        style = MaterialTheme.typography.bodyMedium,
        color = JarvisColors.TextSecondary
    )

    PermissionCard(
        icon = Icons.Rounded.Mic,
        title = "Microphone",
        subtitle = "Voice commands, offline wake word, and Voice Lock.",
        granted = status.hasMicPermission,
        onGrant = onRequestMic
    )
    PermissionCard(
        icon = Icons.Rounded.Contacts,
        title = "Contacts",
        subtitle = "Count/search contacts, dial by name, and pre-fill WhatsApp chats.",
        granted = status.hasContactsPermission,
        onGrant = onRequestContacts
    )
    PermissionCard(
        icon = Icons.Rounded.Notifications,
        title = "Notifications",
        subtitle = "Shows a quiet status toggle when optional offline wake word is armed.",
        granted = status.hasNotificationsPermission,
        onGrant = onRequestNotifications
    )

    if (!allGranted) {
        OutlinedButton(
            onClick = onRequestAllCore,
            border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.6f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = JarvisColors.Accent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Grant All Core Permissions",
                color = JarvisColors.Accent,
                fontWeight = FontWeight.SemiBold
            )
        }
    } else {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = JarvisColors.ActiveGreenBg,
            border = BorderStroke(1.dp, JarvisColors.ActiveGreen.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = JarvisColors.ActiveGreen,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "All core permissions are ready.",
                    color = JarvisColors.ActiveGreen,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun AccessibilityStep(
    connected: Boolean,
    enabledInSettings: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppInfoSettings: () -> Unit
) {
    StepHeaderBadge(text = "STEP 2 · RECOMMENDED", isMuted = false)
    Text(
        text = "Screen Control",
        style = MaterialTheme.typography.headlineSmall,
        color = JarvisColors.TextPrimary,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        text = "Enable JarvisAgent UI Control so Jarvis can read what's on screen, tap buttons, scroll apps, lock your screen, or open the power menu.",
        style = MaterialTheme.typography.bodyMedium,
        color = JarvisColors.TextSecondary
    )

    val statusText = when {
        connected -> "Active and ready"
        enabledInSettings -> "Enabled — awaiting system bind"
        else -> "Not enabled yet"
    }
    val statusColor = if (connected) JarvisColors.ActiveGreen else JarvisColors.TextSecondary
    val statusBg = if (connected) JarvisColors.ActiveGreenBg else JarvisColors.Surface

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = statusBg,
        border = BorderStroke(1.dp, if (connected) JarvisColors.ActiveGreen.copy(alpha = 0.4f) else JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (connected) Icons.Rounded.CheckCircle else Icons.Rounded.AccessibilityNew,
                contentDescription = null,
                tint = if (connected) JarvisColors.ActiveGreen else JarvisColors.Accent,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "JarvisAgent UI Control",
                    style = MaterialTheme.typography.titleSmall,
                    color = JarvisColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = statusColor
                )
            }
        }
    }

    Button(
        onClick = onOpenAccessibilitySettings,
        colors = ButtonDefaults.buttonColors(
            containerColor = JarvisColors.SurfaceElevated,
            contentColor = JarvisColors.TextPrimary
        ),
        border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
            contentDescription = null,
            tint = JarvisColors.Accent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text("Open Accessibility Settings", color = JarvisColors.Accent, fontWeight = FontWeight.SemiBold)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Android 13+ Tip: Restricted Settings",
                    style = MaterialTheme.typography.labelMedium,
                    color = JarvisColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = "If the toggle is greyed out after sideloading: open App Info → tap ⋮ (top right) → \"Allow restricted settings\", then return to Accessibility and turn on JarvisAgent UI Control.",
                style = MaterialTheme.typography.bodySmall,
                color = JarvisColors.TextSecondary,
                lineHeight = 18.sp
            )
            TextButton(onClick = onOpenAppInfoSettings) {
                Text(
                    text = "Open JarvisAgent App Info",
                    color = JarvisColors.Accent,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
private fun OptionalShizukuStep(
    status: OnboardingStatus,
    onRequestShizukuPermission: () -> Unit,
    onOpenShizukuApp: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val connected = status.shizukuRunning && status.shizukuAuthorized && status.shizukuBound

    StepHeaderBadge(text = "STEP 3 · OPTIONAL POWER-USER MODE", isMuted = true)
    Text(
        text = "Shizuku (Optional)",
        style = MaterialTheme.typography.headlineSmall,
        color = JarvisColors.TextPrimary,
        fontWeight = FontWeight.SemiBold
    )
    Text(
        text = "Jarvis already works great without Shizuku! Everyday voice commands, apps, contacts, calling, battery, device info, volume, media, timers, alarms, flashlight, web/YouTube search, WhatsApp, and email all use standard Android APIs.",
        style = MaterialTheme.typography.bodyMedium,
        color = JarvisColors.TextSecondary
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(1.dp, JarvisColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    tint = if (connected) JarvisColors.ActiveGreen else JarvisColors.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when {
                        connected -> "Shizuku Connected"
                        status.shizukuRunning && !status.shizukuAuthorized -> "Shizuku Running · Tap to Authorize"
                        status.shizukuRunning -> "Shizuku Binding…"
                        else -> "Shizuku: Optional (not running)"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (connected) JarvisColors.ActiveGreen else JarvisColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = "Only power users who want silent Wi-Fi / Bluetooth / Private DNS toggles or ADB shell commands need Shizuku. Without it, Jarvis automatically opens the exact Android Settings panel instead.",
                style = MaterialTheme.typography.bodySmall,
                color = JarvisColors.TextSecondary,
                lineHeight = 18.sp
            )

            when {
                status.shizukuRunning && !status.shizukuAuthorized -> {
                    Button(
                        onClick = onRequestShizukuPermission,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisColors.Accent,
                            contentColor = JarvisColors.Background
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Authorize Shizuku", fontWeight = FontWeight.SemiBold)
                    }
                }

                !status.shizukuRunning -> {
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
                                color = JarvisColors.TextSecondary,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(ShizukuManager.SHIZUKU_START_COMMAND))
                                copied = true
                            },
                            border = BorderStroke(1.dp, JarvisColors.Border),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (copied) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                                contentDescription = null,
                                tint = JarvisColors.TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (copied) "Copied!" else "Copy ADB", color = JarvisColors.TextPrimary)
                        }
                        if (status.shizukuInstalled) {
                            OutlinedButton(
                                onClick = onOpenShizukuApp,
                                border = BorderStroke(1.dp, JarvisColors.Border),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Open Shizuku", color = JarvisColors.TextPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepHeaderBadge(text: String, isMuted: Boolean) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (isMuted) JarvisColors.SurfaceElevated else JarvisColors.AccentMuted,
        border = BorderStroke(
            1.dp,
            if (isMuted) JarvisColors.Border else JarvisColors.Accent.copy(alpha = 0.4f)
        )
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (isMuted) JarvisColors.TextSecondary else JarvisColors.Accent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun PermissionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onGrant: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.Surface,
        border = BorderStroke(
            1.dp,
            if (granted) JarvisColors.ActiveGreen.copy(alpha = 0.35f) else JarvisColors.Border
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(if (granted) JarvisColors.ActiveGreenBg else JarvisColors.SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (granted) JarvisColors.ActiveGreen else JarvisColors.Accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = JarvisColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = JarvisColors.TextSecondary,
                    lineHeight = 16.sp
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            if (granted) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = JarvisColors.ActiveGreenBg
                ) {
                    Text(
                        text = "Granted",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.ActiveGreen,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            } else {
                Button(
                    onClick = onGrant,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisColors.Accent,
                        contentColor = JarvisColors.Background
                    ),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Text(
                        text = "Allow",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
