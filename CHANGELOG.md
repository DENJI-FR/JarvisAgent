# Changelog

All notable changes to **JarvisAgent** are documented here.
Versioning follows the standing project rule: bump `versionCode` by `+1` and update `versionName` cleanly in `app/build.gradle.kts` (`+0.01` for fixes/tweaks, `+0.10` for major features), keep UI version labels tied to `BuildConfig.VERSION_NAME`, log the summary here, and push to `main` so GitHub Actions publishes `JarvisAgent-v<versionName>.apk`.

## v2.02 (versionCode 202) — 2026-12-24
- **Top App Bar Layout Fix:** Kept `JARVIS` and a compact `v2.02` pill badge on a single non-wrapping top row (`maxLines = 1`, `softWrap = false`, `overflow = TextOverflow.Ellipsis`) with slimmer `40.dp` action buttons, and moved the `Auto (Hinglish)` language selector pill onto a clean second row alongside the model name so nothing wraps or clips on narrow screens.
- **Direct Settings Intents:** Expanded `open_settings_page` and `FastCommandRouter` with instant 1-step intents for Developer Options (`ACTION_APPLICATION_DEVELOPMENT_SETTINGS`), Wi-Fi, Bluetooth, Display, Sound (`ACTION_SOUND_SETTINGS`), Battery Saver (`ACTION_BATTERY_SAVER_SETTINGS` with power summary fallback), Apps, Accessibility, and Network / Private DNS (`ACTION_WIRELESS_SETTINGS`).
- **Longer Multi-Step Agent Loop:** Raised `GeminiAgentClient.MAX_STEPS` from `6` to `12` and added a system prompt rule preferring direct `open_settings_page` intents over scrolling through Settings via Accessibility.
- **Dynamic Version in Prompt:** Updated `GeminiAgentClient` system prompt to pull `BuildConfig.VERSION_NAME` dynamically.

## v2.01 (versionCode 201) — 2026-12-24
- Added skippable 3-step first-launch `OnboardingScreen` (Core Permissions, Accessibility with Android 13+ tip, Optional Shizuku) with header revisit button.
- Added native non-Shizuku Android API tools (`count_contacts`, `search_contacts`, `dial_number`, `get_battery_status`, `get_device_info`, `set_volume`, `control_media`, `set_timer`, `search_web`, `open_youtube_search`, `compose_whatsapp`, `send_email_draft`, `open_settings_page`) and automatic Settings panel fallbacks for Wi-Fi, Bluetooth, and Private DNS.
- Expanded `FastCommandRouter` with English, Hinglish, and Hindi handlers for battery, contact count, volume, media, and timers.
- Polished header with `v2.01` label and muted `Shizuku: Optional` status pill.

## v1.0.0 (versionCode 1) — 2026-12-24
- Initial JarvisAgent release with Jetpack Compose UI, AccessibilityService UI automation, optional Shizuku AIDL shell service, `FastCommandRouter`, offline `WakeWordService`, Hindi/Hinglish support, on-device Voice Lock tab, and GitHub Releases standalone APK publishing.
