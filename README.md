<p align="center">
  <img src="assets/logo.png" width="180" alt="MBF Tools logo" />
</p>

# MBF Tools and Setup

> **Download:** [mbf.tools](https://mbf.tools)

Single-app Quest setup, support, and MBF integration for [mbf-launcher](https://github.com/DanTheMan827/mbf-launcher).

---

## What it does

- **Guided on-headset setup** — step-by-step wizard for Android dev mode, Wireless Debugging, and ADB pairing. Real-time status checks at each step.
- **Wireless ADB pairing** — enter the 6-digit code from Wireless Debugging; the app detects pairing and debug ports automatically.
- **Mod Beat Saber** targets 1.40.8_7379, checks the available downgrade path and saves copies of five shared files before replacement. Back up your data first. Android app-private data is outside the backup. After verification, setup opens Manage Game.
- **Advanced > Change Modded Version** offers recommended packs for 1.35.0, 1.37.0, 1.40.4, 1.40.6, 1.40.7, 1.40.8, 1.45.3 and 1.47.0 when MBF has a path to that build. Outside 1.40.8, you can review the pack or choose core mods only. To add the pack later, open Advanced and select Recommended mods for your installed version.
- **Manage Game** lists installed mods, the live [Quest 1.40.8 mod list](https://mods.bsquest.xyz/1.40.8_7379.json), BeatSaver maps and playlists, and Quest sabers, notes and walls from [BeatMods](https://beatmods.com/assets?type=saber_whacker%2Cwall_box%2Cnote_cyoob). Downloading a playlist also downloads its missing songs. Importing a local playlist copies only the playlist file.
- **Advanced > Installation > Patch virtual camera permissions** adds virtual camera access to modded Beat Saber 1.40.8 on Horizon OS v81 or newer. Install BeatCam separately. Back up your data first. Reinstalling the game can erase app-private data and downloaded music packs.
- **Support and Debug** checks logs locally. You can review the report, share a code in Discord or chat, and approve individual steps from staff.
- **Advanced** includes the local ADB shell, manual MBF and additional settings.

See [setup, game management and support](docs/quest-one-click.md).

---

## Install (Quest headset)

1. Open the Quest browser and go to **https://mbf.tools**.
2. Tap **Download release APK**.
3. Install via the Files app → package installer.
4. Find **MBF Tools and Setup** under Unknown Sources.

---

## Build the download site

Run `python scripts/build-site.py build/site` with Python 3.9 or newer. Open `build/site/index.html` to check the download, release archive and beta pages. The build refreshes all three pages using public GitHub releases. The checked-in HTML also works directly without a build or JavaScript.

Pages rebuilds both channels from main when a release changes. The separate MBF web app under `/mbf/` still needs its own frontend build for the Android WebView.

## Build locally

The default pack downloads [Literal Fix 0.1.1](https://github.com/SmokeSlate/BSlitFix/releases/tag/v0.1.1) and Replay 0.5.2 at setup time. To supply the same fix locally, pass `"-PliteralFixDir=../BSlitFix"` to Gradle or set `ORG_GRADLE_PROJECT_literalFixDir` to a directory containing `LiteralFix-0.1.1.qmod`.

Stage the [verified MBF agent](web/README.md) for offline inclusion in the APK with
`./scripts/stage-quest-agent.ps1 -AgentPath PATH_TO_BUILT_AGENT`. Without that asset, native setup
requires the exact pinned binary from the MBF site. An older deployed agent fails verification.

**Debug (install to connected device):**
```powershell
.\build-and-push.ps1
```

**Signed release APK:**
```powershell
.\setup-release-signing.ps1 # one-time migration/setup only
.\build-release.ps1
```

The one-time setup moves signing credentials out of the repository, creates an
Android proof-of-rotation lineage, and stores the new credentials encrypted to
the current Windows user under `%LOCALAPPDATA%\MBFTools\Signing`. Normal release
builds only require `.\build-release.ps1` after that setup is complete.

---

## Architecture

| Layer | Technology |
|---|---|
| Android app | Kotlin, XML layouts, View Binding |
| Logs, player chat and staff dashboard | [MBF-Services](https://github.com/SmokeSlate/MBF-Services) |
| ADB bridge | Upstream MBF native binary |
| WebView target | Live MBF web app (external) |

The guided flow starts in `GuideActivity`. `QuestActivity` handles game management, support and advanced settings. `QuestAgent` runs setup over ADB. `BrowserActivity` hosts manual MBF and `SupportChatActivity` hosts player chat. The [staff workspace](https://staff.mbf.tools) runs separately.

---

## Links

- **Wiki:** [wiki.sm0ke.org](https://wiki.sm0ke.org)
- **MBF Tools page:** [wiki.sm0ke.org/#/mbftools](https://wiki.sm0ke.org/#/mbftools)
- **Discord:** [d.sm0ke.org](https://d.sm0ke.org)
- **mbf-launcher:** [github.com/DanTheMan827/mbf-launcher](https://github.com/DanTheMan827/mbf-launcher)

---

GNU Affero General Public License v3.0

## Optional usage analytics

Usage counts are on by default. To stop sharing, open **Advanced > Usage analytics** and select **Turn off**. The app remembers your choice across restarts and updates.

The app sends a fixed launch or screen label to staff.mbf.tools. The network edge can see the connection IP. The server sends Umami a new request without the original IP, device details, cookies or account IDs. Messages, logs, searches and mod lists stay out of analytics. Pass `-PumamiWebsiteId=` to Gradle to disable collection and hide the setting.
