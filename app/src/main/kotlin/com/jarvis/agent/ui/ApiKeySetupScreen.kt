package com.jarvis.agent.ui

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.agent.BuildConfig
import com.jarvis.agent.security.ApiKeyState
import com.jarvis.agent.ui.theme.JarvisColors

/**
 * BYOK (Bring-Your-Own-Key) setup and management screen.
 *
 * Shown as a mandatory first-launch gate before AI chat when no encrypted key is saved,
 * and reopened from the top-bar Key button to inspect the masked key, update, or wipe it.
 */
@Composable
fun ApiKeySetupScreen(
    apiKeyState: ApiKeyState,
    isValidating: Boolean,
    feedbackMessage: String?,
    feedbackIsError: Boolean,
    canDismiss: Boolean,
    onBack: () -> Unit,
    onGetFreeKey: () -> Unit,
    onValidateAndSave: (String) -> Unit,
    onWipeKey: () -> Unit,
    onSkipToOffline: () -> Unit
) {
    var keyInput by remember { mutableStateOf("") }
    var revealKey by remember { mutableStateOf(false) }
    var showWipeConfirm by remember { mutableStateOf(false) }

    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            containerColor = JarvisColors.Surface,
            titleContentColor = JarvisColors.TextPrimary,
            textContentColor = JarvisColors.TextSecondary,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteForever,
                    contentDescription = null,
                    tint = JarvisColors.ErrorRed
                )
            },
            title = { Text("Wipe Saved API Key?") },
            text = {
                Text(
                    text = "This permanently deletes your encrypted Gemini API key from this device. Offline local controls (flashlight, Wi-Fi panel, timers) will still work, and AI chat will lock until you enter a key again.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showWipeConfirm = false
                        keyInput = ""
                        onWipeKey()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisColors.ErrorRed,
                        contentColor = JarvisColors.Background
                    )
                ) {
                    Text("Wipe Key", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeConfirm = false }) {
                    Text("Cancel", color = JarvisColors.TextSecondary)
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JarvisColors.Background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canDismiss) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = JarvisColors.TextPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
            } else {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(JarvisColors.Accent)
                )
                Spacer(modifier = Modifier.width(10.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (apiKeyState.hasKey) "API KEY SETTINGS" else "ACTIVATE JARVIS",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                    color = JarvisColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "v${BuildConfig.VERSION_NAME} · BYOK ENCRYPTED",
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.Accent,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = JarvisColors.Surface,
                border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(JarvisColors.AccentMuted),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = JarvisColors.Accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Bring Your Own Gemini Key",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = JarvisColors.TextPrimary
                            )
                            Text(
                                text = "No shared keys baked into this APK",
                                style = MaterialTheme.typography.labelSmall,
                                color = JarvisColors.TextSecondary
                            )
                        }
                    }

                    Text(
                        text = "Enter your personal Gemini API key to activate Jarvis. Your key is encrypted and stored only on your device.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 14.sp,
                        color = JarvisColors.TextSecondary
                    )
                }
            }

            if (apiKeyState.hasKey && !apiKeyState.maskedKey.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = JarvisColors.ActiveGreenBg,
                    border = BorderStroke(1.dp, JarvisColors.ActiveGreen.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = JarvisColors.ActiveGreen,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Encrypted Key Stored",
                                style = MaterialTheme.typography.labelMedium,
                                color = JarvisColors.ActiveGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = apiKeyState.maskedKey,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                color = JarvisColors.TextPrimary
                            )
                        }
                        TextButton(
                            onClick = { showWipeConfirm = true },
                            enabled = !isValidating
                        ) {
                            Text(
                                text = "Wipe",
                                color = JarvisColors.ErrorRed,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                modifier = Modifier.fillMaxWidth(),
                enabled = !isValidating,
                singleLine = true,
                label = {
                    Text(
                        text = if (apiKeyState.hasKey) "Replace Gemini API Key" else "Gemini API Key"
                    )
                },
                placeholder = {
                    Text(
                        text = "AIzaSy…",
                        color = JarvisColors.TextSecondary.copy(alpha = 0.65f)
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = JarvisColors.Accent,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    IconButton(onClick = { revealKey = !revealKey }) {
                        Icon(
                            imageVector = if (revealKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (revealKey) "Hide API key" else "Show API key",
                            tint = JarvisColors.TextSecondary
                        )
                    }
                },
                visualTransformation = if (revealKey) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                    autoCorrectEnabled = false
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (keyInput.isNotBlank() && !isValidating) {
                            onValidateAndSave(keyInput)
                        }
                    }
                ),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = JarvisColors.Accent,
                    unfocusedBorderColor = JarvisColors.Border,
                    focusedContainerColor = JarvisColors.Surface,
                    unfocusedContainerColor = JarvisColors.Surface,
                    focusedTextColor = JarvisColors.TextPrimary,
                    unfocusedTextColor = JarvisColors.TextPrimary,
                    focusedLabelColor = JarvisColors.Accent,
                    unfocusedLabelColor = JarvisColors.TextSecondary,
                    cursorColor = JarvisColors.Accent
                )
            )

            if (!feedbackMessage.isNullOrBlank()) {
                val color = if (feedbackIsError) JarvisColors.ErrorRed else JarvisColors.ActiveGreen
                val bg = if (feedbackIsError) JarvisColors.ErrorRedBg else JarvisColors.ActiveGreenBg
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = bg,
                    border = BorderStroke(1.dp, color.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (feedbackIsError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = color,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = feedbackMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = color,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            Button(
                onClick = { onValidateAndSave(keyInput) },
                enabled = keyInput.isNotBlank() && !isValidating,
                colors = ButtonDefaults.buttonColors(
                    containerColor = JarvisColors.Accent,
                    contentColor = JarvisColors.Background,
                    disabledContainerColor = JarvisColors.SurfaceElevated,
                    disabledContentColor = JarvisColors.TextSecondary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                if (isValidating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = JarvisColors.Background
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Validating with Gemini…", fontWeight = FontWeight.SemiBold)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (apiKeyState.hasKey) "Validate & Update Key" else "Validate & Save",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            OutlinedButton(
                onClick = onGetFreeKey,
                border = BorderStroke(1.dp, JarvisColors.Accent.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = JarvisColors.Accent,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Get Free Key (Google AI Studio)",
                    color = JarvisColors.Accent,
                    fontWeight = FontWeight.SemiBold
                )
            }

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
                        text = "Encrypted with Google Tink (AES-256-GCM) backed by Android Keystore and stored in Jetpack DataStore. Excluded from cloud backups and never logged.",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = JarvisColors.TextSecondary,
                        lineHeight = 15.sp
                    )
                }
            }
        }

        if (!apiKeyState.hasKey) {
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(
                onClick = onSkipToOffline,
                enabled = !isValidating,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Skip to Offline Local Controls (AI Chat stays locked)",
                    color = JarvisColors.TextSecondary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}
