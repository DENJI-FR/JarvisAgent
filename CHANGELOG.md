# Changelog

All notable changes to **JarvisAgent** are documented here.
Versioning follows the standing project rule: bump `versionCode` by `+1` and update `versionName` cleanly in `app/build.gradle.kts` (`+0.01` for fixes/tweaks, `+0.10` for major features), keep UI version labels tied to `BuildConfig.VERSION_NAME`, log the summary here, and push to `main` so GitHub Actions publishes `JarvisAgent-v<versionName>.apk`.

## v2.21 (versionCode 205) — 2026-12-24
- **Strict Bring-Your-Own-Key (BYOK):** Removed all hardcoded `GEMINI_API_KEY` injection from `app/build.gradle.kts`, `local.properties`, and `.github/workflows/build-apk.yml` so the APK can be shared safely with anyone.
- **Tink + DataStore Encrypted Storage:** Added `ApiKeyManager` using Jetpack DataStore + Google Tink (`AES256_GCM`, `AndroidKeysetManager`, `android-keystore://jarvis_master_key`). Plaintext keys are encrypted to Base64 ciphertext bound with AAD before writing, decrypted in memory only per Gemini request, never logged, and excluded from cloud backup/device transfer (`backup_rules.xml`, `data_extraction_rules.xml`, `allowBackup="false"`).
- **Mandatory First-Launch API Key Gate & Key Settings:** Added `ApiKeySetupScreen` with a masked password input + eye toggle, one-tap **Get Free Key** (`aistudio.google.com/apikey`), live **Validate & Save**, optional offline-only skip (keeping AI chat locked), a top-bar **Key** button to view the masked key (`AIza••••...xxxx`), update, or wipe it, and a one-tap **Re-enter API Key** button on HTTP `400`/`401`/`403` errors.

## v2.20 (versionCode 204) — 2026-12-24
- **Exclusive Nothing Phone (3a) Glyph Interface Control:** Integrated the official Nothing Glyph Developer Kit AAR (`glyph-matrix-sdk-2.0.aar`, `com.nothing.ketchum.GlyphManager`, `DEVICE_24111`, 36 channels across A/B/C strips) in `GlyphController` with runtime `A059` / `Phone (3a)` detection, `NothingKey` manifest placeholder (`local.properties` / `NOTHING_GLYPH_KEY`, debug fallback `"test"`), `com.nothing.ketchum.permission.ENABLE`, and graceful unsupported handling on non-Nothing devices.
- **Custom Glyph Patterns & Tools:** Added `set_glyph_light`, `set_glyph_pattern`, and `show_battery_on_glyph` to `ToolExecutor`, `GeminiAgentClient`, and `FastCommandRouter` (English, Hinglish, and Hindi phrases like *"glyph torch"*, *"peeche ki light jalao"*, *"battery glyph pe dikhao"*), plus reactive listening/thinking/speaking/double-blink animations and a one-tap **Glyph Controls** card in the **HUD** tab (auto-shown on Phone 3a with a Preview toggle on other phones).
- **Strict Wake-Word-Only Mic Gating:** Enforced single-shot `SpeechRecognizer` lifecycle (cancelled and destroyed immediately after every command in both `WakeWordService` and push-to-talk `MainActivity`), RAM-only offline wake detection for *"Hey Jarvis"* / *"Jarvis"*, instant Glyph listening pulse on wake trigger, and a crisp live mic-state badge (**`Standby (Offline)`** / **`Listening (Command)`** / **`Mic Off`**).

## v2.10 (versionCode 203) — 2026-12-24
- **OG J.A.R.V.I.S. Persona & Dark HUD Aesthetic:** Tuned Gemini's system prompt and quick local replies to Tony Stark's calm, crisp, witty, slightly dry British-butler poise across English, Hindi, and Hinglish. Upgraded the app palette to deep obsidian (`#05080D`) with ice-blue/cyan (`#00E5FF`) accents, a subtle dot-matrix HUD backdrop behind chat, and live monospace status readouts (`STANDBY`, `LISTENING`, `PROCESSING`, `SPEAKING`).
- **Voice Choice Selector (`HUD` tab):** Added `VoiceSettingsStore` and `VoiceHudScreen` enumerating installed on-device `TextToSpeech` voices with presets (**OG British Butler** preferring `en-gb-x-gbd-local` / `en-gb-x-rjs-local` / `en-GB` male voices, **Indian English**, **Hindi**, and **Custom Picker**), **Pitch** (default `0.90f`), **Speech Rate** (default `1.05f`), persistence in `SharedPreferences`, and a **Preview Voice** button (*"All systems online, sir. Ready when you are."*). Wired into both `MainActivity` and `WakeWordService`.
- **Dotted Arc Reactor Live Wallpaper:** Built native `ArcReactorWallpaperService` (`BIND_WALLPAPER`) rendering concentric counter-rotating dot-matrix rings and a pulsing ice-blue core on pitch-black AMOLED (`#000000`) at ~30 fps, pausing cleanly when invisible. Supports **Classic Cyan** vs **Crisp White** themes, live reactivity via `ArcReactorState` when listening/processing/speaking, an animated in-app preview, and a one-tap **Set Arc Reactor Wallpaper** button.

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
