package com.jarvis.agent.ui.canvas

import kotlinx.serialization.Serializable

@Serializable
enum class CanvasWidgetType(
    val displayName: String,
    val description: String,
    val defaultWidthFraction: Float,
    val defaultHeightDp: Float
) {
    ARC_REACTOR_ORB(
        displayName = "Arc Reactor & Mic",
        description = "Live voice orb reacting to listen/think/speak + quick mic button",
        defaultWidthFraction = 0.48f,
        defaultHeightDp = 152f
    ),
    BATTERY_THERMAL(
        displayName = "Battery & Thermal",
        description = "Live battery %, °C gauge, charging state & tap Cool Down",
        defaultWidthFraction = 0.48f,
        defaultHeightDp = 152f
    ),
    MEMORY_SNIPPET(
        displayName = "Memory Snippet",
        description = "Active saved memory count and quick notes preview",
        defaultWidthFraction = 0.96f,
        defaultHeightDp = 108f
    ),
    PROTOCOL_TRIGGERS(
        displayName = "Protocol Triggers",
        description = "One-tap Gaming, Study, Clean Slate & Glyph Torch pills",
        defaultWidthFraction = 0.96f,
        defaultHeightDp = 112f
    ),
    STATUS_BADGE(
        displayName = "System Status",
        description = "Live Accessibility Service & Shizuku readiness badge",
        defaultWidthFraction = 0.96f,
        defaultHeightDp = 82f
    ),
    QUICK_SHORTCUT(
        displayName = "Quick Shortcut",
        description = "Run any preset command or open an installed app in one tap",
        defaultWidthFraction = 0.48f,
        defaultHeightDp = 86f
    ),
    CUSTOM_IMAGE(
        displayName = "Custom Photo / Art",
        description = "Framed gallery picture with crop, opacity, radius & glow tint",
        defaultWidthFraction = 0.96f,
        defaultHeightDp = 180f
    )
}

@Serializable
enum class AppTabId(val label: String) {
    CANVAS("Canvas"),
    CHAT("Chat"),
    VOICE_LOCK("Lock"),
    VOICE_HUD("HUD")
}

@Serializable
data class CanvasWidgetItem(
    val id: String,
    val type: CanvasWidgetType,
    val xFraction: Float,
    val yDp: Float,
    val widthFraction: Float,
    val heightDp: Float,
    val zIndex: Int = 0,
    val title: String = "",
    val shortcutCommand: String = "",
    val imagePath: String? = null,
    val imageCropMode: String = "crop",
    val cornerRadiusDp: Float = 16f,
    val opacity: Float = 0.92f,
    val accentTintHex: String = "",
    val borderGlowEnabled: Boolean = true,
    val frostedBorder: Boolean = true
)

@Serializable
data class HudLayoutSettings(
    val isLayoutLocked: Boolean = true,
    val showHeaderStatusRow: Boolean = true,
    val showModelTelemetryLine: Boolean = true,
    val showQuickMicFab: Boolean = false,
    val quickMicFabOnLeft: Boolean = false,
    val bottomTabOrder: List<AppTabId> = listOf(
        AppTabId.CHAT,
        AppTabId.CANVAS,
        AppTabId.VOICE_LOCK,
        AppTabId.VOICE_HUD
    ),
    val cardTranslucency: Float = 0.86f,
    val globalCornerRadiusDp: Float = 16f,
    val snapToGrid: Boolean = true,
    val gridSizeDp: Float = 12f,
    val canvasAccentOverrideHex: String = ""
) {
    fun normalizedTabOrder(): List<AppTabId> {
        val unique = bottomTabOrder.distinct().toMutableList()
        AppTabId.entries.forEach { tab ->
            if (tab !in unique) unique.add(tab)
        }
        return unique
    }
}

@Serializable
data class HudCanvasState(
    val loaded: Boolean = false,
    val widgets: List<CanvasWidgetItem> = defaultCanvasWidgets(),
    val settings: HudLayoutSettings = HudLayoutSettings()
)

/**
 * Clean, zero-personal-data default HUD Canvas layout balancing voice orb,
 * thermal diagnostics, protocols, system status, memory snippet, and quick shortcuts.
 */
fun defaultCanvasWidgets(): List<CanvasWidgetItem> = listOf(
    CanvasWidgetItem(
        id = "default_orb",
        type = CanvasWidgetType.ARC_REACTOR_ORB,
        xFraction = 0.02f,
        yDp = 12f,
        widthFraction = 0.46f,
        heightDp = 154f,
        zIndex = 1,
        title = "Voice Core"
    ),
    CanvasWidgetItem(
        id = "default_thermal",
        type = CanvasWidgetType.BATTERY_THERMAL,
        xFraction = 0.52f,
        yDp = 12f,
        widthFraction = 0.46f,
        heightDp = 154f,
        zIndex = 2,
        title = "Diagnostics"
    ),
    CanvasWidgetItem(
        id = "default_protocols",
        type = CanvasWidgetType.PROTOCOL_TRIGGERS,
        xFraction = 0.02f,
        yDp = 180f,
        widthFraction = 0.96f,
        heightDp = 112f,
        zIndex = 3,
        title = "Quick Protocols"
    ),
    CanvasWidgetItem(
        id = "default_status",
        type = CanvasWidgetType.STATUS_BADGE,
        xFraction = 0.02f,
        yDp = 306f,
        widthFraction = 0.96f,
        heightDp = 82f,
        zIndex = 4,
        title = "Core Links"
    ),
    CanvasWidgetItem(
        id = "default_memory",
        type = CanvasWidgetType.MEMORY_SNIPPET,
        xFraction = 0.02f,
        yDp = 402f,
        widthFraction = 0.96f,
        heightDp = 108f,
        zIndex = 5,
        title = "Active Memory"
    ),
    CanvasWidgetItem(
        id = "default_shortcut_lock",
        type = CanvasWidgetType.QUICK_SHORTCUT,
        xFraction = 0.02f,
        yDp = 524f,
        widthFraction = 0.46f,
        heightDp = 84f,
        zIndex = 6,
        title = "Lockdown",
        shortcutCommand = "lockdown"
    ),
    CanvasWidgetItem(
        id = "default_shortcut_torch",
        type = CanvasWidgetType.QUICK_SHORTCUT,
        xFraction = 0.52f,
        yDp = 524f,
        widthFraction = 0.46f,
        heightDp = 84f,
        zIndex = 7,
        title = "Flashlight",
        shortcutCommand = "flashlight on"
    )
)
