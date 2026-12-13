# Quest setup and support

The guide handles developer mode, wireless debugging and pairing. At the last step **Mod Beat Saber** talks directly to the MBF agent. **Advanced · Open MBF** opens the WebView.

## Installation

The automatic route only accepts the standard Beat Saber package and targets `1.40.8_7379`. It checks for game assets and a direct or multi-step path from the installed version. A stock copy already on the target skips the downgrade. A Scotland2 copy on the target can repair missing core mods and reapply recommendations. Other modded builds require manual review.

If downgrade files are missing, the app links to the Meta store. In the headset library, open Beat Saber settings and check Release channels. Choose an available build with a supported downgrade path, let the download finish, then tap **Check again and resume**. The app does not sign into Meta or change release channels.

Before replacing the game, setup stops Beat Saber and copies each existing PlayerData.dat, PlayerData.dat.bak, AvatarData.dat, ControllerProfiles.dat and ControllerProfiles.dat.bak into a new folder under `/sdcard/MBFTools/Backups`. Copies must compare equal before patching. Keep an independent backup. Private Android data, custom mods and music pack downloads are outside this copy. The agent uses PlayerDataKeeper for save recovery. The five-file copy is a separate recovery option. During manual recovery, have Beat Saber create its files and check the game owns them after writing back the original bytes. Shell-owned copies can match every checksum and still produce an access error.

Setup checks the agent SHA-256, verifies each ADB transfer and requires a final status with the correct build, OBB, Scotland2, ready core mods and each recommendation enabled. Only then does it open Manage Game. This confirms installation. Launch testing is separate.

For 1.40.8_7379, builds that include the external [Literal Fix 0.1.0](https://github.com/SmokeSlate/BSlitFix) QMOD offer it as a separate experimental recommendation alongside the pack wrapper. Native setup and repair enable it even if the wrapper is already installed. The WebView queues both QMODs together. You can disable Literal Fix independently in Manage Game. Chroma and Noodle Extensions remain optional and require separate installation.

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

The Android client reads staff plans from staff.mbf.tools and older plan links from the configured logs Worker. See [staff deployment](../staff/README.md).
