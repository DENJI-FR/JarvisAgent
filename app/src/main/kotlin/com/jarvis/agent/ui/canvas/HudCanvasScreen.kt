package com.jarvis.agent.ui.canvas

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.jarvis.agent.data.CustomizationState
import com.jarvis.agent.data.JarvisThemePreset
import com.jarvis.agent.data.OneUiGradientPreset
import com.jarvis.agent.monitor.BatteryDiagnostics
import com.jarvis.agent.protocols.StarkProtocol
import com.jarvis.agent.service.ReactorMode
import com.jarvis.agent.ui.theme.JarvisColors
import com.jarvis.agent.ui.theme.JarvisThemedCardBox
import com.jarvis.agent.ui.theme.LocalJarvisThemeSpec
import com.jarvis.agent.ui.theme.ThemeQuickSheetDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private val TINT_PRESETS: List<Pair<String, String>> = listOf(
    "Theme" to "",
    "Cyan" to "#00E5FF",
    "Crimson" to "#FF1744",
    "Gold" to "#FFD54F",
    "Green" to "#00E676",
    "Violet" to "#B388FF",
    "White" to "#FFFFFF"
)

private fun parseOptionalColor(hex: String, fallback: Color): Color {
    if (hex.isBlank()) return fallback
    return runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrElse { fallback }
}

@Composable
fun HudCanvasScreen(
    canvasState: HudCanvasState,
    customization: CustomizationState,
    reactorMode: ReactorMode,
    isListening: Boolean,
    batteryDiagnostics: BatteryDiagnostics,
    userMemories: Map<String, String>,
    accessibilityConnected: Boolean,
    shizukuReady: Boolean,
    onToggleLock: () -> Unit,
    onUpdateSettings: ((HudLayoutSettings) -> HudLayoutSettings) -> Unit,
    onMoveTabOrder: (AppTabId, Int) -> Unit,
    onAddWidget: (CanvasWidgetType, String?, String, String) -> Unit,
    onUpdateWidget: (String, Boolean, (CanvasWidgetItem) -> CanvasWidgetItem) -> Unit,
    onCommitCanvas: () -> Unit,
    onBringToFront: (String) -> Unit,
    onRemoveWidget: (String) -> Unit,
    onImportImage: suspend (android.net.Uri) -> String?,
    onResetDefaultLayout: () -> Unit,
    onSelectThemePreset: (JarvisThemePreset) -> Unit,
    onSelectGradientPreset: (OneUiGradientPreset) -> Unit,
    onGlassBlurChange: (Float) -> Unit,
    onCardOpacityChange: (Float) -> Unit,
    onCornerRadiusChange: (Float) -> Unit,
    onGradientGlowToggle: (Boolean) -> Unit,
    onCustomAccentChange: (Long?) -> Unit,
    onResetThemeDefaults: () -> Unit,
    onMicToggle: () -> Unit,
    onCoolDownNow: () -> Unit,
    onTriggerProtocol: (StarkProtocol) -> Unit,
    onQuickPrompt: (String) -> Unit,
    onGlyphTorchClick: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestShizukuPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val themeSpec = LocalJarvisThemeSpec.current
    val isLocked = canvasState.settings.isLayoutLocked
    val settings = canvasState.settings
    val canvasAccent = parseOptionalColor(settings.canvasAccentOverrideHex, themeSpec.accent)

    var showAddSheet by remember { mutableStateOf(false) }
    var showLayoutOptions by remember { mutableStateOf(false) }
    var showThemePicker by remember { mutableStateOf(false) }
    var editingWidgetId by remember { mutableStateOf<String?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val savedPath = onImportImage(uri)
                if (savedPath != null) {
                    onAddWidget(CanvasWidgetType.CUSTOM_IMAGE, savedPath, "Custom Photo", "")
                }
            }
        }
    }

    val editingWidget = editingWidgetId?.let { id -> canvasState.widgets.firstOrNull { it.id == id } }
    if (editingWidget != null) {
        WidgetStyleDialog(
            widget = editingWidget,
            onDismiss = { editingWidgetId = null },
            onBringToFront = { onBringToFront(editingWidget.id) },
            onDelete = {
                onRemoveWidget(editingWidget.id)
                editingWidgetId = null
            },
            onSave = { updated ->
                onUpdateWidget(editingWidget.id, true) { updated }
                editingWidgetId = null
            }
        )
    }

    if (showThemePicker) {
        ThemeQuickSheetDialog(
            customization = customization,
            onDismiss = { showThemePicker = false },
            onSelectPreset = onSelectThemePreset,
            onSelectGradient = onSelectGradientPreset,
            onBlurChange = onGlassBlurChange,
            onOpacityChange = onCardOpacityChange,
            onCornerRadiusChange = onCornerRadiusChange,
            onGradientGlowToggle = onGradientGlowToggle,
            onCustomAccentChange = onCustomAccentChange,
            onResetDefaults = onResetThemeDefaults
        )
    }

    if (showAddSheet) {
        AddWidgetDialog(
            onDismiss = { showAddSheet = false },
            onSelectType = { type ->
                showAddSheet = false
                if (type == CanvasWidgetType.CUSTOM_IMAGE) {
                    imagePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                } else {
                    onAddWidget(type, null, type.displayName, "")
                }
            }
        )
    }

    if (showLayoutOptions) {
        LayoutOptionsDialog(
            settings = settings,
            onDismiss = { showLayoutOptions = false },
            onUpdateSettings = onUpdateSettings,
            onMoveTabOrder = onMoveTabOrder,
            onResetDefault = {
                showLayoutOptions = false
                onResetDefaultLayout()
            }
        )
    }

    val maxBottomDp = (canvasState.widgets.maxOfOrNull { it.yDp + it.heightDp } ?: 600f) + 120f
    val canvasHeightDp = maxBottomDp.coerceAtLeast(680f).dp

    Box(modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            val containerWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val containerWidthDp = maxWidth.value.coerceAtLeast(1f)

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(canvasHeightDp)
            ) {
                // Alignment dot-matrix grid visible only while Edit Mode (unlocked) is active.
                if (!isLocked) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val stepPx = settings.gridSizeDp.dp.toPx().coerceAtLeast(24f)
                        val dotColor = canvasAccent.copy(alpha = 0.22f)
                        var y = stepPx
                        while (y < size.height) {
                            var x = stepPx
                            while (x < size.width) {
                                drawCircle(color = dotColor, radius = 1.4.dp.toPx(), center = Offset(x, y))
                                x += stepPx
                            }
                            y += stepPx
                        }
                    }
                }

                canvasState.widgets
                    .sortedBy { it.zIndex }
                    .forEach { widget ->
                        val widthDp = (widget.widthFraction * containerWidthDp).coerceAtLeast(96f)
                        val xPx = (widget.xFraction * containerWidthPx).roundToInt()
                        val yPx = with(density) { widget.yDp.dp.toPx() }.roundToInt()
                        val tintColor = parseOptionalColor(widget.accentTintHex, canvasAccent)

                        val dragModifier = if (!isLocked) {
                            Modifier.pointerInput(widget.id, containerWidthPx, settings.snapToGrid, settings.gridSizeDp) {
                                detectDragGestures(
                                    onDragStart = {
                                        onBringToFront(widget.id)
                                    },
                                    onDragEnd = {
                                        onCommitCanvas()
                                    },
                                    onDragCancel = {
                                        onCommitCanvas()
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        onUpdateWidget(widget.id, false) { current ->
                                            val rawX = current.xFraction + (dragAmount.x / containerWidthPx)
                                            val rawYDp = current.yDp + with(density) { dragAmount.y.toDp().value }
                                            val snappedX = if (settings.snapToGrid) {
                                                val stepFrac = (settings.gridSizeDp / containerWidthDp).coerceAtLeast(0.01f)
                                                (rawX / stepFrac).roundToInt() * stepFrac
                                            } else rawX
                                            val snappedY = if (settings.snapToGrid) {
                                                val step = settings.gridSizeDp.coerceAtLeast(4f)
                                                (rawYDp / step).roundToInt() * step
                                            } else rawYDp
                                            current.copy(xFraction = snappedX, yDp = snappedY)
                                        }
                                    }
                                )
                            }
                        } else {
                            Modifier
                        }

                        Box(
                            modifier = Modifier
                                .offset { IntOffset(xPx, yPx) }
                                .width(widthDp.dp)
                                .height(widget.heightDp.dp)
                                .zIndex(widget.zIndex.toFloat())
                                .then(dragModifier)
                        ) {
                            val effectiveRadius = if (widget.type == CanvasWidgetType.CUSTOM_IMAGE) {
                                widget.cornerRadiusDp.dp
                            } else {
                                ((widget.cornerRadiusDp + themeSpec.cornerRadiusDp) * 0.5f).dp
                            }
                            val effectiveOpacity = if (widget.type == CanvasWidgetType.CUSTOM_IMAGE) {
                                widget.opacity
                            } else {
                                (widget.opacity * themeSpec.cardOpacity).coerceIn(0.20f, 1.0f)
                            }
                            JarvisThemedCardBox(
                                spec = themeSpec,
                                cornerRadiusDp = effectiveRadius,
                                opacityOverride = if (widget.type == CanvasWidgetType.CUSTOM_IMAGE) 0f else effectiveOpacity,
                                tintColor = tintColor,
                                highlighted = !isLocked,
                                glowEnabled = widget.borderGlowEnabled && themeSpec.vibrantGradientGlow,
                                fillOverride = if (widget.type == CanvasWidgetType.CUSTOM_IMAGE) Color.Transparent else null,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(if (widget.type == CanvasWidgetType.CUSTOM_IMAGE) widget.opacity else 1f)
                            ) {
                                WidgetContentRenderer(
                                    widget = widget,
                                    tintColor = tintColor,
                                    isLocked = isLocked,
                                    reactorMode = reactorMode,
                                    isListening = isListening,
                                    batteryDiagnostics = batteryDiagnostics,
                                    userMemories = userMemories,
                                    accessibilityConnected = accessibilityConnected,
                                    shizukuReady = shizukuReady,
                                    onMicToggle = onMicToggle,
                                    onCoolDownNow = onCoolDownNow,
                                    onTriggerProtocol = onTriggerProtocol,
                                    onQuickPrompt = onQuickPrompt,
                                    onGlyphTorchClick = onGlyphTorchClick,
                                    onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                                    onRequestShizukuPermission = onRequestShizukuPermission
                                )
                                if (widget.type == CanvasWidgetType.CUSTOM_IMAGE && widget.frostedBorder) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        Color.White.copy(alpha = if (themeSpec.isNothingGlass) 0.14f else 0.06f),
                                                        Color.Transparent,
                                                        tintColor.copy(alpha = if (themeSpec.vibrantGradientGlow) 0.16f else 0.06f)
                                                    )
                                                )
                                            )
                                    )
                                }
                            }

                            // Edit-mode overlay controls (hidden & completely detached when locked).
                            if (!isLocked) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = JarvisColors.Background.copy(alpha = 0.9f),
                                    border = BorderStroke(1.dp, tintColor.copy(alpha = 0.6f)),
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DragIndicator,
                                            contentDescription = "Drag",
                                            tint = tintColor,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Box(
                                            modifier = Modifier
                                                .size(20.dp)
                                                .clickable { editingWidgetId = widget.id },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Tune,
                                                contentDescription = "Style",
                                                tint = JarvisColors.TextPrimary,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    }
                                }

                                Surface(
                                    shape = CircleShape,
                                    color = JarvisColors.ErrorRedBg.copy(alpha = 0.92f),
                                    border = BorderStroke(1.dp, JarvisColors.ErrorRed.copy(alpha = 0.65f)),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(24.dp)
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            onRemoveWidget(widget.id)
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove widget",
                                            tint = JarvisColors.ErrorRed,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }

                                // Bottom-right resize corner handle.
                                Surface(
                                    shape = CircleShape,
                                    color = tintColor,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                        .size(24.dp)
                                        .pointerInput(widget.id, containerWidthPx) {
                                            detectDragGestures(
                                                onDragEnd = { onCommitCanvas() },
                                                onDragCancel = { onCommitCanvas() },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    onUpdateWidget(widget.id, false) { current ->
                                                        val newW = current.widthFraction + (dragAmount.x / containerWidthPx)
                                                        val newH = current.heightDp + with(density) { dragAmount.y.toDp().value }
                                                        current.copy(
                                                            widthFraction = newW.coerceIn(0.28f, (1f - current.xFraction).coerceAtLeast(0.28f)),
                                                            heightDp = newH.coerceIn(68f, 460f)
                                                        )
                                                    }
                                                }
                                            )
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.OpenInFull,
                                            contentDescription = "Resize",
                                            tint = JarvisColors.Background,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
            }
        }

        // Edit Mode floating control bar (visible only when unlocked).
        if (!isLocked) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = themeSpec.surfaceElevated.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, if (themeSpec.isNothingGlass) Color.White.copy(alpha = 0.25f) else canvasAccent.copy(alpha = 0.55f)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp, start = 10.dp, end = 10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Button(
                        onClick = { showAddSheet = true },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = canvasAccent,
                            contentColor = JarvisColors.Background
                        ),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Add", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showThemePicker = true },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, themeSpec.hairlineBorder),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(Icons.Rounded.Palette, contentDescription = null, tint = canvasAccent, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Theme", style = MaterialTheme.typography.labelSmall, color = themeSpec.textPrimary, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showLayoutOptions = true },
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, themeSpec.hairlineBorder),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = themeSpec.textPrimary, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Layout", style = MaterialTheme.typography.labelSmall, color = themeSpec.textPrimary, maxLines = 1)
                    }
                    IconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onToggleLock()
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Lock Layout",
                            tint = canvasAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetContentRenderer(
    widget: CanvasWidgetItem,
    tintColor: Color,
    isLocked: Boolean,
    reactorMode: ReactorMode,
    isListening: Boolean,
    batteryDiagnostics: BatteryDiagnostics,
    userMemories: Map<String, String>,
    accessibilityConnected: Boolean,
    shizukuReady: Boolean,
    onMicToggle: () -> Unit,
    onCoolDownNow: () -> Unit,
    onTriggerProtocol: (StarkProtocol) -> Unit,
    onQuickPrompt: (String) -> Unit,
    onGlyphTorchClick: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onRequestShizukuPermission: () -> Unit
) {
    when (widget.type) {
        CanvasWidgetType.ARC_REACTOR_ORB -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(enabled = isLocked) { onMicToggle() }
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier.size(68.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val r = size.minDimension / 2f
                        drawCircle(color = tintColor.copy(alpha = if (isListening) 0.35f else 0.16f), radius = r)
                        drawCircle(
                            color = tintColor.copy(alpha = 0.85f),
                            radius = r * 0.82f,
                            style = Stroke(width = 2.dp.toPx())
                        )
                        drawCircle(
                            color = tintColor.copy(alpha = 0.45f),
                            radius = r * 0.6f,
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "Quick Mic",
                        tint = if (isListening) JarvisColors.ErrorRed else tintColor,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = if (isListening) "LISTENING…" else reactorMode.label.uppercase(),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = tintColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = widget.title.ifBlank { "Tap for Mic" },
                    style = MaterialTheme.typography.labelSmall,
                    color = JarvisColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        CanvasWidgetType.BATTERY_THERMAL -> {
            val statusColor = when {
                batteryDiagnostics.isOverheating -> JarvisColors.ErrorRed
                batteryDiagnostics.temperatureC >= 38.5f -> JarvisColors.WarningAmber
                else -> JarvisColors.ActiveGreen
            }
            val tempStr = if (batteryDiagnostics.temperatureC > 0f) {
                "${"%.1f".format(Locale.US, batteryDiagnostics.temperatureC)}°C"
            } else "—"
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(enabled = isLocked) { onCoolDownNow() }
                    .padding(12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Thermostat, contentDescription = null, tint = statusColor, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = widget.title.ifBlank { "Thermal" },
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column {
                    Text(
                        text = "${batteryDiagnostics.percentage}%",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = JarvisColors.TextPrimary
                    )
                    Text(
                        text = "$tempStr · ${if (batteryDiagnostics.isCharging) "Charging" else "Battery"}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AcUnit, contentDescription = null, tint = tintColor, modifier = Modifier.size(12.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Tap: Cool Down",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = tintColor
                    )
                }
            }
        }

        CanvasWidgetType.MEMORY_SNIPPET -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Psychology, contentDescription = null, tint = tintColor, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${widget.title.ifBlank { "Memory" }} (${userMemories.size})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (userMemories.isEmpty()) {
                    Text(
                        text = "Empty — say \"Remember my...\" to store on-device notes.",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    userMemories.entries.take(2).forEach { (k, v) ->
                        Text(
                            text = "${k.replace('_', ' ')}: $v",
                            style = MaterialTheme.typography.labelSmall,
                            color = JarvisColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        CanvasWidgetType.PROTOCOL_TRIGGERS -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, tint = tintColor, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = widget.title.ifBlank { "Quick Protocols" },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val items = listOf(
                        "Gaming" to { onTriggerProtocol(StarkProtocol.GAMING_MODE) },
                        "Study" to { onTriggerProtocol(StarkProtocol.STUDY_MODE) },
                        "Clean" to { onTriggerProtocol(StarkProtocol.CLEAN_SLATE) },
                        "Glyph" to onGlyphTorchClick
                    )
                    items.forEach { (label, action) ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = JarvisColors.Background.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, tintColor.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = isLocked, onClick = action)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 9.dp, horizontal = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = tintColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        CanvasWidgetType.STATUS_BADGE -> {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MiniLinkChip(
                    label = "Accessibility",
                    value = if (accessibilityConnected) "Active" else "Off",
                    ok = accessibilityConnected,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = isLocked) { onOpenAccessibilitySettings() }
                )
                MiniLinkChip(
                    label = "Shizuku",
                    value = if (shizukuReady) "Bound" else "Optional",
                    ok = shizukuReady,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = isLocked) { onRequestShizukuPermission() }
                )
            }
        }

        CanvasWidgetType.QUICK_SHORTCUT -> {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(enabled = isLocked && widget.shortcutCommand.isNotBlank()) {
                        onQuickPrompt(widget.shortcutCommand)
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = tintColor.copy(alpha = 0.16f),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = tintColor, modifier = Modifier.size(18.dp))
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = widget.title.ifBlank { "Shortcut" },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = widget.shortcutCommand.ifBlank { "Configure in edit mode" },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = JarvisColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        CanvasWidgetType.CUSTOM_IMAGE -> {
            var bitmap by remember(widget.imagePath) { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(widget.imagePath) {
                bitmap = withContext(Dispatchers.IO) {
                    val path = widget.imagePath ?: return@withContext null
                    val file = File(path)
                    if (!file.isFile) return@withContext null
                    runCatching {
                        BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                    }.getOrNull()
                }
            }
            val bmp = bitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = widget.title.ifBlank { "Custom widget image" },
                    contentScale = if (widget.imageCropMode == "fit") ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(JarvisColors.Background.copy(alpha = 0.4f))
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(JarvisColors.Surface)
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, tint = tintColor, modifier = Modifier.size(28.dp))
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Image missing",
                        style = MaterialTheme.typography.labelSmall,
                        color = JarvisColors.TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniLinkChip(
    label: String,
    value: String,
    ok: Boolean,
    modifier: Modifier = Modifier
) {
    val color = if (ok) JarvisColors.ActiveGreen else JarvisColors.TextSecondary
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = JarvisColors.Background.copy(alpha = 0.8f),
        border = BorderStroke(1.dp, if (ok) JarvisColors.ActiveGreen.copy(alpha = 0.45f) else JarvisColors.Border),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(text = label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp), color = JarvisColors.TextSecondary, maxLines = 1)
            Text(text = value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
        }
    }
}

@Composable
private fun AddWidgetDialog(
    onDismiss: () -> Unit,
    onSelectType: (CanvasWidgetType) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JarvisColors.Surface,
        titleContentColor = JarvisColors.TextPrimary,
        textContentColor = JarvisColors.TextSecondary,
        title = { Text("Add Widget to Canvas") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CanvasWidgetType.entries.forEach { type ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = JarvisColors.Background,
                        border = BorderStroke(1.dp, JarvisColors.Border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectType(type) }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = type.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = JarvisColors.Accent
                            )
                            Text(
                                text = type.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = JarvisColors.TextSecondary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = JarvisColors.Accent) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WidgetStyleDialog(
    widget: CanvasWidgetItem,
    onDismiss: () -> Unit,
    onBringToFront: () -> Unit,
    onDelete: () -> Unit,
    onSave: (CanvasWidgetItem) -> Unit
) {
    var title by remember(widget.id) { mutableStateOf(widget.title) }
    var command by remember(widget.id) { mutableStateOf(widget.shortcutCommand) }
    var radius by remember(widget.id) { mutableStateOf(widget.cornerRadiusDp) }
    var opacity by remember(widget.id) { mutableStateOf(widget.opacity) }
    var glow by remember(widget.id) { mutableStateOf(widget.borderGlowEnabled) }
    var frostedBorder by remember(widget.id) { mutableStateOf(widget.frostedBorder) }
    var tintHex by remember(widget.id) { mutableStateOf(widget.accentTintHex) }
    var cropMode by remember(widget.id) { mutableStateOf(widget.imageCropMode) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JarvisColors.Surface,
        titleContentColor = JarvisColors.TextPrimary,
        textContentColor = JarvisColors.TextSecondary,
        title = { Text("Customize ${widget.type.displayName}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Label / Title") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JarvisColors.Accent,
                        unfocusedBorderColor = JarvisColors.Border,
                        focusedTextColor = JarvisColors.TextPrimary,
                        unfocusedTextColor = JarvisColors.TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                if (widget.type == CanvasWidgetType.QUICK_SHORTCUT) {
                    OutlinedTextField(
                        value = command,
                        onValueChange = { command = it },
                        label = { Text("Command / App (e.g. open spotify)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = JarvisColors.Accent,
                            unfocusedBorderColor = JarvisColors.Border,
                            focusedTextColor = JarvisColors.TextPrimary,
                            unfocusedTextColor = JarvisColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (widget.type == CanvasWidgetType.CUSTOM_IMAGE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("crop" to "Crop Fill", "fit" to "Fit Whole").forEach { (id, label) ->
                            val selected = cropMode == id
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (selected) JarvisColors.AccentMuted else JarvisColors.Background,
                                border = BorderStroke(1.dp, if (selected) JarvisColors.Accent else JarvisColors.Border),
                                modifier = Modifier.clickable { cropMode = id }
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) JarvisColors.Accent else JarvisColors.TextSecondary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Frosted Glass Tint / Border", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                        Switch(checked = frostedBorder, onCheckedChange = { frostedBorder = it })
                    }
                }
                Column {
                    Text("Corner Radius: ${radius.roundToInt()}dp", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = radius,
                        onValueChange = { radius = it },
                        valueRange = 0f..36f,
                        colors = SliderDefaults.colors(thumbColor = JarvisColors.Accent, activeTrackColor = JarvisColors.Accent)
                    )
                }
                Column {
                    Text("Opacity: ${(opacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = opacity,
                        onValueChange = { opacity = it },
                        valueRange = 0.2f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = JarvisColors.Accent, activeTrackColor = JarvisColors.Accent)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Border Glow", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                    Switch(checked = glow, onCheckedChange = { glow = it })
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TINT_PRESETS.forEach { (label, hex) ->
                        val selected = tintHex.equals(hex, ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) JarvisColors.AccentMuted else JarvisColors.Background,
                            border = BorderStroke(1.dp, if (selected) JarvisColors.Accent else JarvisColors.Border),
                            modifier = Modifier.clickable { tintHex = hex }
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) JarvisColors.Accent else JarvisColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onBringToFront, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.VerticalAlignTop, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Front", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = onDelete,
                        border = BorderStroke(1.dp, JarvisColors.ErrorRed.copy(alpha = 0.6f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Delete", color = JarvisColors.ErrorRed, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = JarvisColors.TextSecondary) }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    widget.copy(
                        title = title.trim(),
                        shortcutCommand = command.trim(),
                        cornerRadiusDp = radius,
                        opacity = opacity,
                        borderGlowEnabled = glow,
                        frostedBorder = frostedBorder,
                        accentTintHex = tintHex,
                        imageCropMode = cropMode
                    )
                )
            }) {
                Text("Save", color = JarvisColors.Accent, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LayoutOptionsDialog(
    settings: HudLayoutSettings,
    onDismiss: () -> Unit,
    onUpdateSettings: ((HudLayoutSettings) -> HudLayoutSettings) -> Unit,
    onMoveTabOrder: (AppTabId, Int) -> Unit,
    onResetDefault: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JarvisColors.Surface,
        titleContentColor = JarvisColors.TextPrimary,
        textContentColor = JarvisColors.TextSecondary,
        title = { Text("HUD Canvas & Controls") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ToggleRow("Snap Widgets to Grid", settings.snapToGrid) {
                    onUpdateSettings { s -> s.copy(snapToGrid = it) }
                }
                ToggleRow("Show Header Status Row", settings.showHeaderStatusRow) {
                    onUpdateSettings { s -> s.copy(showHeaderStatusRow = it) }
                }
                ToggleRow("Show Model Telemetry Line", settings.showModelTelemetryLine) {
                    onUpdateSettings { s -> s.copy(showModelTelemetryLine = it) }
                }
                ToggleRow("Floating Quick Mic Button", settings.showQuickMicFab) {
                    onUpdateSettings { s -> s.copy(showQuickMicFab = it) }
                }
                if (settings.showQuickMicFab) {
                    ToggleRow("Place Quick Mic on Left", settings.quickMicFabOnLeft) {
                        onUpdateSettings { s -> s.copy(quickMicFabOnLeft = it) }
                    }
                }
                Column {
                    Text(
                        "Default Card Translucency: ${(settings.cardTranslucency * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Slider(
                        value = settings.cardTranslucency,
                        onValueChange = { v -> onUpdateSettings { s -> s.copy(cardTranslucency = v) } },
                        valueRange = 0.25f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = JarvisColors.Accent, activeTrackColor = JarvisColors.Accent)
                    )
                }
                Column {
                    Text(
                        "Global Corner Roundness: ${settings.globalCornerRadiusDp.roundToInt()}dp",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Slider(
                        value = settings.globalCornerRadiusDp,
                        onValueChange = { v -> onUpdateSettings { s -> s.copy(globalCornerRadiusDp = v) } },
                        valueRange = 4f..32f,
                        colors = SliderDefaults.colors(thumbColor = JarvisColors.Accent, activeTrackColor = JarvisColors.Accent)
                    )
                }
                Text("Canvas Accent Override", style = MaterialTheme.typography.labelSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TINT_PRESETS.forEach { (label, hex) ->
                        val selected = settings.canvasAccentOverrideHex.equals(hex, ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) JarvisColors.AccentMuted else JarvisColors.Background,
                            border = BorderStroke(1.dp, if (selected) JarvisColors.Accent else JarvisColors.Border),
                            modifier = Modifier.clickable {
                                onUpdateSettings { s -> s.copy(canvasAccentOverrideHex = hex) }
                            }
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) JarvisColors.Accent else JarvisColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                Text("Bottom Bar Tab Order", style = MaterialTheme.typography.labelSmall)
                val order = settings.normalizedTabOrder()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    order.forEachIndexed { idx, tab ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = JarvisColors.Background,
                            border = BorderStroke(1.dp, JarvisColors.Border)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${idx + 1}. ${tab.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JarvisColors.TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { onMoveTabOrder(tab, -1) },
                                    enabled = idx > 0,
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move Up", modifier = Modifier.size(14.dp))
                                }
                                IconButton(
                                    onClick = { onMoveTabOrder(tab, 1) },
                                    enabled = idx < order.lastIndex,
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move Down", modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                    }
                }
                OutlinedButton(
                    onClick = onResetDefault,
                    border = BorderStroke(1.dp, JarvisColors.ErrorRed.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = JarvisColors.ErrorRed, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reset Default Layout", color = JarvisColors.ErrorRed, style = MaterialTheme.typography.labelMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done", color = JarvisColors.Accent) }
        }
    )
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = JarvisColors.TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = JarvisColors.Background,
                checkedTrackColor = JarvisColors.Accent
            )
        )
    }
}

@Composable
fun HudCanvasSettingsCard(
    widgetCount: Int,
    isLocked: Boolean,
    onToggleLock: () -> Unit,
    onResetDefaultLayout: () -> Unit
) {
    val spec = LocalJarvisThemeSpec.current
    JarvisThemedCardBox(
        spec = spec,
        highlighted = !isLocked,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.GridView, contentDescription = null, tint = spec.accent, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (spec.isNothingGlass) "HUD CANVAS PLAYGROUND" else "HUD Canvas Playground",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = spec.textPrimary
                    )
                    Text(
                        text = "$widgetCount widget(s) · Layout ${if (isLocked) "Locked" else "Unlocked (Edit Mode)"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isLocked) spec.textSecondary else spec.accent
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onToggleLock,
                    shape = spec.pillShape(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isLocked) spec.accentMuted else spec.accent,
                        contentColor = if (isLocked) spec.accent else spec.background
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (isLocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isLocked) "Unlock Layout" else "Lock Layout",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                OutlinedButton(
                    onClick = onResetDefaultLayout,
                    shape = spec.pillShape(),
                    border = BorderStroke(1.dp, spec.hairlineBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = spec.textSecondary, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset Layout", color = spec.textPrimary, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
