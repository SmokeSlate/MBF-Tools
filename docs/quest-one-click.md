# Quest setup and support

The guide handles developer mode, wireless debugging and pairing. At the last step **Mod Beat Saber** talks directly to the MBF agent. **Advanced · Open MBF** opens the WebView.

## Installation

The automatic route only accepts the standard Beat Saber package and targets `1.40.8_7379`. It checks for game assets and a direct or multi-step path from the installed version. A stock copy already on the target skips the downgrade. A Scotland2 copy on the target can repair missing core mods and reapply recommendations. To switch from another modded build, use **Advanced → Change Modded Version**.

If downgrade files are missing, the app links to the Meta store. In the headset library, open Beat Saber settings and check Release channels. Choose an available build with a supported downgrade path, let the download finish, then tap **Check again and resume**. The app does not sign into Meta or change release channels.

Before replacing the game, setup stops Beat Saber and backs up five shared files when present. These are `PlayerData.dat`, `PlayerData.dat.bak`, `AvatarData.dat`, `ControllerProfiles.dat` and `ControllerProfiles.dat.bak`. It verifies each copy under `/sdcard/MBFTools/Backups` and stores PlayerDataKeeper copies in a separate subfolder. If the two sources differ, choose which saves to use. Both backups remain available. Setup stages the selected files in PlayerDataKeeper so the game can restore them with the right ownership. Keep an independent backup of your data. This process excludes Android app-private data, custom mods and music packs.

Setup checks the agent SHA-256 and verifies each ADB transfer. It blocks launching the game during replacement or repair. Once the correct build, OBB, Scotland2 and core mods are verified, you can launch even if an optional download fails. Setup opens Manage Game automatically after it verifies all recommendations. Launch testing is separate.

### Unmod or switch versions

Close Beat Saber and go to **Advanced → Installation**. Both actions ask for confirmation before uninstalling a modded game. MBF Tools checks that the game is closed and verifies the shared save backup first. **Last save backup** shows its location.

- **Unmod Game** removes the modded game. Reinstall the official game from the Meta Store. The official game does not automatically import MBF Tools backups.
- **Change Modded Version** lists builds with core mods. Choose one, reinstall the official game from the Meta Store, start it once and close it. Return to **Advanced** and choose **Continue**. MBF Tools checks for a compatible path from the installed build before patching. If you already have the official game, you can choose a reachable version directly.

Only 1.40.8 gets the recommended pack. Other versions install core mods only. Use **Open MBF** to manage their mods.

### Recommended mods for 1.40.8

The 1.0.7 pack includes BetterHaptics, QBeatSaberPlus Multiplayer, ChatPlex SDK, Fake ID, PlayerDataKeeper, PlaylistCore, SongCore, SongDownloader, Unicode, BeatLeader, BetterSongSearch, Custom Models, GraphicsTweaks, HitScoreVisualizer, Intro Skip, Mapping Extensions, NoPromo, PlaylistDownloader, PlaylistManager and RecentlyPlayed. The installed count also includes required libraries.

Setup downloads [Literal Fix 0.1.1](https://github.com/SmokeSlate/BSlitFix/releases/tag/v0.1.1) with Chroma 2.10.3, Noodle Extensions 1.6.3 and Replay 0.5.2. This release also addresses startup crashes in Custom Models 1.2.1 and PlaylistCore 1.5.5. Keep Literal Fix enabled. If you have 0.1.0, run **Mod Beat Saber** in Advanced to update the pack. Add Mods checks for an active 0.1.1 before installing Replay.

In testing, a Quest crashed in Custom Types when returning to Menu after Accelerate. Repeating the song succeeded with multiplayer both off and on. If a Custom Types crash recurs, choose **Try core mods only** in Support and Debug, repeat the song and re-enable optional mods in small groups.

## Building

Build the pinned ARM64 agent following [the source and patch notes](../web/README.md). Stage it with `scripts/stage-quest-agent.ps1 -AgentPath <binary>` before building the APK. The local binary is ignored by Git. Without the asset, the app checks the same pin against the hosted agent. The currently deployed older agent cannot pass this check.

## Manage Game

The app fetches the [BSQMods feed for 1.40.8_7379](https://mods.bsquest.xyz/1.40.8_7379.json) in the background at launch. **Add Mods** shows the latest eligible Scotland2 version per mod. It excludes core mods, libraries, known crash candidates and releases without a checksum. Covers load over HTTPS as needed. If the feed is unavailable, the app shows the last good list from its cache. Use **Refresh** to retry. Import Files works without the feed.

The app downloads a QMOD when you install it. It checks the feed's SHA-1. If that differs, it requires GitHub's SHA-256 for the exact release asset. It also checks the archive manifest against the selected mod ID, version, game build and loader. The MBF agent resolves dependencies. Automatic setup uses a separate recommendation manifest so changes to the browser never change the default selection.

Run `python scripts/check-quest-catalog.py <archive-folder>` to compare local QMODs against the feed and check their ARM64 libraries.

BeatSaver map cards offer Details and Install. Use the sort menu below the library tabs for Latest, Relevance, Curated or Random. Maps also support Rating and Duration. The arrow reverses the order or shows another selection in Random mode. Name sorts only the current page. Downloading a playlist also installs its missing songs. Pause after a track or retry to continue. Import Files copies local playlist files without fetching songs. [BeatMods](https://beatmods.com/assets?type=saber_whacker%2Cwall_box%2Cnote_cyoob) search lists Quest sabers, notes and walls. Import compatible Quest models using the file picker. Removing a library item moves it into a unique folder under `/sdcard/MBFTools/Removed`.

## Support

**Support and Debug** checks the headset, game, connection and crash logs locally. Open **Support chat** to use the existing player site inside the app. Tap **Send Log** once to upload diagnostics and add the log link to the current message. The player sends the draft separately. The standalone chat website keeps its original log code button.

The report includes package folders for the installed game version, custom song folders, up to 25 recent level hashes from RecentlyPlayed, and playlist filenames. Missing sources are marked unavailable. The report excludes song audio and playlist contents. Use **Review local log** in Support and Debug to inspect a report before sharing. Anyone with the log link can read it for up to 30 days. Discord copies a summary, command and viewer link. In chat, check the draft and tap Send to post it.

Staff sign into [the staff workspace](https://staff.mbf.tools) with their chat admin key. Select a conversation, choose **Request diagnostic** or **Request screenshot**, then send the reply. A request is a link for the player to review. Staff can combine actions and catalog mod changes in a flow of up to eight steps. Each link expires after 30 minutes. Notes stay in the staff workspace.

The player decides which steps to run. Choose **Screenshot** or **Video** in the app or in a support plan. Look at what you want to capture, hold the Meta button and tap the right trigger for a screenshot. For a video, hold Meta and long-press the trigger, then repeat to stop. With wireless debugging connected, the app attaches the next new capture to the draft. Review or remove it before tapping Send. Use **Attach** to choose a saved file manually. The staff workspace has no remote shell. The standalone on-device ADB shell is under Advanced.

The Android client reads staff plans from staff.mbf.tools and older plan links from the configured logs Worker. See [staff deployment](https://github.com/SmokeSlate/MBF-Services/tree/main/staff).
