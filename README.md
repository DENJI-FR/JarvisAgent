# JarvisAgent

Native Android personal AI assistant written in Kotlin (Jetpack Compose, Material 3, `minSdk 26`, `targetSdk 35`) using **Gemini API function calling**, **AccessibilityService**, **Shizuku** (`UserService` via AIDL), and a **Hands-Free Voice Mode** foreground listener.

## Features
- **Gemini Function Calling (`GeminiAgentClient.kt`)**: OkHttp REST client (`gemini-3.5-flash-lite` default, configurable constant) with `kotlinx.serialization`, `thinkingConfig.thinkingLevel = "MEDIUM"`, verbatim `thoughtSignature` + `functionCall.id` preservation, and a 6-step agent loop.
- **Accessibility Automation (`JarvisAccessibilityService.kt`)**:
  - `get_screen_elements` (token-efficient visible/interactive node tree)
  - `click_element` (text/contentDescription matching with clickable-ancestor lookup and tap fallback)
  - `tap_coordinates`, `type_text`, `scroll_screen`, `global_action`
- **System Controls (`ToolExecutor.kt`)**:
  - `open_app`, `set_alarm`, `toggle_flashlight`
  - **Shizuku shell controls** (`set_private_dns`, `toggle_wifi`, `toggle_bluetooth`, `run_shell_command` with safety guards blocking destructive commands)
- **Hands-Free Voice Mode (`HandsFreeService.kt`)**:
  - Persistent microphone foreground service listening for `"Hey Jarvis"` / `"Jarvis"`
  - Echo-free spoken replies via `TextToSpeech` + `UtteranceProgressListener`
  - Shared conversation history across UI and background voice commands (`JarvisSession.kt`)
- **Minimal Dark Material 3 UI (`JarvisScreen.kt`)**:
  - Side-by-side **Accessibility** and **Shizuku** status pills
  - **Hands-Free Voice** toggle bar with live phase indicator
  - Collapsible tool call chips showing JSON arguments and outputs
  - Built-in Shizuku setup dialog with copyable Windows PC USB ADB command

## Setup & Build

1. **Add your Gemini API key**
   Copy `local.properties.example` to `local.properties` (never commit `local.properties`) and set:
   ```properties
   sdk.dir=/path/to/Android/Sdk
   GEMINI_API_KEY=your_gemini_api_key
   ```
   *(Android Studio populates `sdk.dir` automatically.)*

2. **Build the debug APK**
   ```powershell
   # Windows (PowerShell)
   .\gradlew.bat assembleDebug
   ```
   ```bash
   # Linux / macOS
   ./gradlew assembleDebug
   ```
   Output: `app/build/outputs/apk/debug/app-debug.apk`

## Install & Configure on Android

1. **Sideload via ADB** (with USB debugging enabled):
   ```powershell
   adb install -r app\build\outputs\apk\debug\app-debug.apk
   ```
2. **Enable Accessibility Service**:
   - Tap the **Accessibility** status pill in JarvisAgent and enable **JarvisAgent UI Control**.
   - **Android 13+ Restricted Settings** (if the toggle is greyed out after installing manually):
     1. Tap the toggle once to trigger the *Restricted setting* popup, then tap **OK**.
     2. Open **Settings → Apps → See all apps → JarvisAgent → ⋮ → Allow restricted settings**.
     3. Return to **Accessibility** and toggle **JarvisAgent UI Control** ON.
3. **Start & Authorize Shizuku** (repeat after each phone reboot when unrooted):
   ```powershell
   adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh
   ```
   Then tap **Tap to Authorize** on the Shizuku pill inside JarvisAgent.
4. **Hands-Free Mode**:
   - Toggle **Hands-Free Voice** ON and grant microphone + notification permissions.
   - Set **Settings → Apps → JarvisAgent → Battery → Unrestricted** so Android keeps the listener active in the background.
