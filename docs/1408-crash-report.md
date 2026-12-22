# Quest startup crashes on Beat Saber 1.40.8_7379

December 12, 2026 | Quest 3 | Scotland2 | Local MBF Tools working tree

## What players can do now

If Beat Saber exits before the menu, record the first crash before changing mods. Back up saves and record the enabled list. In Manage Game, disable Chroma 2.10.3, Noodle Extensions 1.6.3 and Replay 0.5.2 if installed. Disable optional dependents too. Use Advanced MBF to manage a dependent pack wrapper hidden by Manage Game. For a baseline, disable all optional mods and leave the 11 core entries and five dependencies enabled, including PlaylistCore. Avoid Repair setup and restore recommendations during isolation. It turns recommendations back on.

Cold launch several times and check an ordinary map first. If core alone fails, keep the first stack and report the exact versions. If it works, add optional mods one at a time. Keep maps requiring disabled extensions out of this test. Removing those extensions can get the game started but leaves those maps unsupported.

If the game opens but effects are missing, check the installed list first. The local 1.0.2 pack and native catalog deliberately omit both extensions and Replay. Mapping Extensions is a different mod. These crash records cannot explain a particular map's lighting or movement once gameplay starts. Capture the map ID, difficulty, requirements and song-load log for that case.

## What failed

I replayed five saved Android SIGSEGV register sets. Each had a four-byte copy in libc, a mod at frame 1 and a fault address equal to the source register x1. Decoding the original ARM64 instruction gave the same error in all five cases. The source was exactly 4,294,967,296 bytes too high.

| Mod | Frame 1 offset | Instruction address | Signed displacement | Correct source | Actual fault |
| --- | --- | --- | --- | --- | --- |
| Noodle Extensions 1.6.3 | 0x2a5610 | 0x72cc161338 | -0x6cc90 | 0x72cc0f46a8 | 0x73cc0f46a8 |
| PlaylistCore 1.5.5 | 0x3481c8 | 0x72e79ffaf0 | -0x97874 | 0x72e796827c | 0x73e796827c |
| PlaylistCore 1.5.5 | 0x3481c8 | 0x72e7639af0 | -0x1fc74 | 0x72e7619e7c | 0x73e7619e7c |
| Chroma 2.10.3 | 0x333f44 | 0x72cac88b28 | -0xe8c80 | 0x72cab9fea8 | 0x73cab9fea8 |
| Replay 0.5.2 | 0x39a22c | 0x72cc24d280 | -0x6f5e0 | 0x72cc1ddca0 | 0x73cc1ddca0 |

In [beatsaber-hook 6.4.2, And64InlineHook.cpp](https://github.com/QuestPackageManager/beatsaber-hook/blob/v6.4.2/shared/inline-hook/And64InlineHook.cpp#L279-L300), __fix_loadlit moves a PC-relative load while installing a hook. Line 280 masks a signed offset with unsigned 32-bit ~3u. A backward offset becomes a large positive number before addition to the instruction address. The distant-copy path passes the bad pointer to memcpy. The cached releases all show a 32-bit AND followed by a 64-bit ADD without sign extension. The two private rebuilds insert SXTW.

The Noodle failure occurred installing NoteController_Init after Chroma hooked it. Chroma itself later failed in LightSwitchEventEffectHook. PlaylistCore failed while hooking RefreshAvailabilityAsync after SongCore and PlaylistManager. Hook order alone does not predict failure. The direction and distance of the relocated reference matter. Identical hook orders also succeeded. This explains why a retry can work and why swapping Noodle for 1.6.2 still left a PlaylistCore crash. There is no evidence here that Noodle 1.6.2 fixed the issue.

### Prior physical tests

| Earlier Quest run | Result | Interpretation |
| --- | --- | --- |
| Original 36 entries | Noodle crash on first launch | Removing Noodle and its wrapper allowed the next boot |
| 35 entries without Noodle | 3/4 survived | PlaylistCore still crashed |
| 16 core and dependency entries | 3/3 survived | Best public baseline tested, limited sample |
| 36 entries with privately rebuilt Noodle and PlaylistCore | 6/8 survived | Chroma failed on run 4, Replay on run 6 |
| Same private builds without Chroma, Replay and wrapper | 5/5 survived | Startup only, cannot certify public pack 1.0.2 |
| Later one-click setup | Tracking blocked launch | Inconclusive for gameplay and crashes |

The private runs checked foreground state after 13 seconds and fresh initialization logs. The [QuestControl gallery](../../questControl/artifacts/mbf-redesign-quest/README.md) documents the core run reaching Select Region. The [captured WebView state](../../questControl/artifacts/mbf-modded-state-2026-12-12T03-12-41-584Z-ZEQpym/modded-state.json) lists three recommended mods without a build identifier. It cannot verify the contents of the native pack. I decoded the embedded QMOD separately and found version 1.0.2 with 23 direct dependencies.

## How far the defect may reach

The [library inventory](1408-hook-inventory.csv) covers 68 native library entries in 60 cached archives. The scan found the same instruction pattern in 47 libraries, including one in each of 30 of the 35 catalog QMODs. All 35 passed the repository's archive and checksum checks. The other 17 hits include core libraries and excluded mods. A false catalog hash match field also covers packages outside the catalog.

These are review candidates. Only the four mods above have matching crash records. A package may never execute this path. Different compiler output can escape this scan. For example, BeatLeader 0.9.666 has sign extension in libbl.so but the candidate sequence in libModifiersCoreQuest.so. Review each library separately. Do not blacklist every match.

## Fixes in priority order

1. **Give players a reversible core-only launch in MBF Tools.** In QuestActivity.kt lines 218 to 255 and QuestAgent.kt lines 112 to 134, save the enabled IDs and versions, preview dependents including the wrapper, disable optional entries, then read back the entire state. Keep core protected. Offer a selective restore. Today the wrapper is hidden and protected, while setup always enables it. Catalog exclusions also leave previously installed copies available to enable. Warn on those versions during setup, enable and repair. Never silently remove them.
2. **Fix the native code and rebuild consumers.** Decode the literal displacement as signed imm19 times four in 64-bit arithmetic. For example, extract bits 23 through 5 into int64_t, subtract 0x80000 when bit 18 is set, then multiply by four. Add that signed value to the instruction address. Test negative, zero, positive and boundary values, both in range and beyond 1 MiB. Review ADR and ADRP at lines 336 and 370 separately. Both reuse ~3u. Decode signed imm21 and multiply by 4096 for ADRP in 64 bits. Those two paths have no associated crash here.
3. **Prioritize PlaylistCore, Noodle, Chroma and Replay rebuilds.** Each contains compiled hook code. Replacing a shared library leaves those copies intact. Work with maintainers on versioned releases, verify every bundled library, then update catalog hashes, wrapper URLs and versions, and the core source used by repair. Test upgrades from packs 1.0.0 and 1.0.1. Do not distribute same-version private test builds as public fixes.
4. **Separate setup verification from launch verification.** QuestAgent.kt lines 200 to 217 checks IDs, loader and core state. It cannot verify hooks. In QuestActivity.kt lines 443 to 458 and QuestRules.kt lines 22 to 63, correlate the crash with the latest launch time and game PID. Keep the first native failure for that launch, match the library build and frame offset, and label other stack mentions as clues. The current parser clears frames on a later game crash and drops timestamps. It can show an old failure after a successful retry. A tracking warning is a separate result. Preserve the current privacy boundary around raw registers.
5. **Close the manual build-selection gap.** BeatSaberVersionResolver appends Android versionCode to versionName. On the connected Quest these were 3714 and 1.47.0_38915. RecommendedModPacks.forVersion falls back to the part before the first underscore, so even 1.40.8_9999 resolves to the 7379 pack. BrowserActivity uses this lookup. Preserve the full game build in versionName and store Android versionCode separately. Test the exact target, another suffix, an appended Android code and a bare version. Avoid changing the strict native setup target.
6. **Verify the whole dependency tree.** scripts/check-quest-catalog.py checks direct required dependencies against three exclusions. It does not traverse external dependencies or inspect native code. QuestAgent.addMod hashes individual downloads, while setup imports a wrapper and checks enabled IDs. Resolve and verify transitive IDs, versions and hashes before recommending a pack. Test a nested dependency that pulls in an excluded version.

## Other defects worth keeping in regression tests

The [QA history](../QUEST-QA-REPORT.md) documents a failed reinstall that could remove the game and a nested song ZIP that could destroy a working map during replacement. Local candidate fixes passed rollback and staging tests. Verify the shipped agent includes both fixes. Keep tests for rejected APK replacement, failed rollback with retained recovery files, nested audio without explicit directory entries and file versus directory conflicts. The 1.45.3 missing symbols and stack-protection abort have different signatures. Do not apply this diagnosis to them.

## Reproduction and release checks

The linked QA archive is under %LOCALAPPDATA%/MBFTools/Quest-QA. I used live-20261211-1408/fresh-crash-buffer.log and live-20261211-1408-retry01/{crash-buffer.log,full-06-launch.log}. The existing 1408-crash-review/replay.py prints FAIL for each historical bad address by design. I also inspected the disassembly and checked the two private rebuilds as negative controls. The connected Quest was on stock 1.47.0_38915. I left it unchanged.

Run from MBF-Tools with Python, Capstone 5 and pyelftools installed.

~~~powershell
$qa = Join-Path $env:LOCALAPPDATA 'MBFTools/Quest-QA'
python scripts/check-quest-catalog.py "$qa/one-click-20261212"
python scripts/audit-hook-copies.py "$qa/one-click-20261212"
python scripts/audit-hook-copies.py "$qa/live-20261211-1408/relocation"
node --test app/src/test/js/guided-mbf-automation.test.cjs
npm.cmd --prefix ../questControl test
~~~

Both JavaScript suites passed six tests each. They do not exercise the native game. For release testing, start with a backed-up Quest on the exact build, good tracking and a clean log window per launch. Compare core only, each rebuilt extension with its required dependencies, both together, then Replay and the full pack. Run at least 20 cold starts per configuration as a proposed first screening. Record versions, hashes, PID, first crash and menu arrival. Play a normal map, a Chroma lighting map, a Noodle movement map and a map requiring both. Check restart, quit and playlist browsing. Report actual counts and treat blocked launches separately. No new gameplay test or release deployment was performed in this review.
