# AGENTS.md — AI Context for MBF Tools and Setup

This file is intended for AI coding assistants (Claude, Copilot, Cursor, GPT, Gemini, etc.).
It describes the project layout, conventions, and key facts needed to work effectively.

---

## What this project is

**MBF Tools and Setup** is a Meta Quest on-device Android app for:
- Guiding users through enabling Developer Mode and Wireless Debugging
- On-device ADB pairing and connection management
- Launching the [MBF (ModsBeforeFriday)](https://mbf.bsquest.xyz) mod loader via WebView
- Uploading and sharing debug diagnostics with a 5-character shareable code

---

## Repository layout

```
/
├── app/                        Android app (Kotlin)
│   └── src/main/java/org/sm0ke/mbftools/
│       ├── MainActivity.kt         Main debug/ADB control screen
│       ├── HomeActivity.kt         Home screen
│       ├── GuideActivity.kt        Step-by-step setup wizard
│       ├── BrowserActivity.kt      WebView for MBF web app
│       ├── LauncherActivity.kt     Splash/router
│       ├── WirelessDebugRequiredActivity.kt
│       ├── AdbManager.kt           ADB communication (pairing, connect, shell)
│       ├── SetupState.kt           Detects dev mode / wireless debugging state
│       ├── AppPrefs.kt             SharedPreferences wrapper
│       ├── DiagnosticsCollector.kt Collects full diagnostic payload (820 lines)
│       ├── DiagnosticsShareClient.kt HTTP POST to the backend, parses receipt
│       ├── DebugShareHelper.kt     UI helper — shows dialog, copies code
│       ├── AppLog.kt               In-app log ring buffer (info/warn/error)
│       ├── BridgeManager.kt        Native ADB bridge binary management
│       └── FaqRepository.kt        Live FAQ data fetch
│
├── build-and-push.ps1          Build debug APK + adb install
├── build-release.ps1           Build signed release APK
├── setup-release-signing.ps1   One-time protected signing-key rotation/setup
└── README.md
```

---

## Support services

[MBF-Services](https://github.com/SmokeSlate/MBF-Services) contains the logs Worker, player chat, chat API and staff dashboard. Keep the Android clients and app links here. Check the service contracts before changing diagnostic uploads, chat integration or support plans.

## Android app conventions

- **Language:** Kotlin, targeting API 34, min API 21
- **Package:** `org.sm0ke.mbftools`
- **No Compose** — all UI is XML layouts + View binding
- **Coroutines:** `lifecycleScope.launch { withContext(Dispatchers.IO) { ... } }` pattern throughout
- **ADB:** All shell commands go through `AdbManager`, which wraps the native bridge binary
- **Logging:** Use `AppLog.info/warn/error(tag, message)` — not Android `Log.*` directly
- **Preferences:** Use `AppPrefs` — do not read `SharedPreferences` directly
- **Backend URL:** Hardcoded in `DebugShareHelper.DEFAULT_BACKEND_URL`. Change there to point to a different deployment.

### Diagnostics collection flow

1. `DebugShareHelper.share()` called from any Activity
2. Shows progress dialog
3. Launches `DiagnosticsCollector.collect()` on IO thread
4. Posts result JSON to `DiagnosticsShareClient.upload(url, json)`
5. Shows result dialog with the shareable code (`!s xxxxx`)

---

## Deploy

### Android app

```powershell
# Debug build + install to connected device
.\build-and-push.ps1

# Signed release APK
.\build-release.ps1
```

Release signing uses the DPAPI-protected config in
`%LOCALAPPDATA%\MBFTools\Signing\signing-config.clixml`. The build is signed with
the old-to-new proof-of-rotation lineage from API 28 onward; never put either
keystore or plaintext credentials back in the repository. Run
`setup-release-signing.ps1` only for the one-time initial migration, not for
normal releases.
