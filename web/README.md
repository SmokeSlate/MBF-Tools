# Bundled MBF page

The in-headset Android WebView cannot expose WebUSB. MBF Tools launches a local
ADB WebSocket bridge, so its MBF page must use the bridge-aware frontend. The
official MBF deployment has the AXML fix but currently does not recognize that
bridge; the deployed fork recognizes the bridge but carries an older agent.

The Pages workflow keeps the bridge-aware frontend pinned to
[DanTheMan827/ModsBeforeFriday a9722024aef1552986d00d6f89e454cb049211ee](https://github.com/DanTheMan827/ModsBeforeFriday/tree/a9722024aef1552986d00d6f89e454cb049211ee).
It applies [a WebView compatibility fix](mbf-frontend-webview.patch) so the
bridge can start on WebViews without `URL.parse`.
It builds the official agent from
[Lauriethefish/ModsBeforeFriday 8563ba7cdf6a237201030afbaaaa73615939220f](https://github.com/Lauriethefish/ModsBeforeFriday/tree/8563ba7cdf6a237201030afbaaaa73615939220f)
and applies [the Quest agent fixes](mbf-agent-fixes.patch) before compiling.

## Integrity and reproducibility

Rust 1.99.1 and NDK r27c/API 31 match the upstream October 21 build. Cargo uses
the committed lockfile and builds offline after fetching dependencies. Embedded
native libraries are SHA-256 pinned; the OVR library URL also pins its source
commit. NDK archive length and the official published checksum are checked.

The compiled paths include the Cargo registry. Use CARGO_HOME=/home/runner/.cargo and a checkout with LF line endings. The previous agent hash was reproduced before changing the downgrade and mod downloads.

Two clean Linux builds of the patched agent produced identical Android outputs.
- SHA-256: 2f435be928685fcac0ac4b4e3e2026c52c2acd704f355f39c0cf94b39206b127
- SHA-1: cc7e7d33e9ee5e6451d57ae588a0cbf1476c4001
- Length: 15,184,952 bytes

Deployment requires that exact SHA-256 and size, independently checks the
frontend manifest, and checks that the frontend build retained those bytes.
A source, toolchain, dependency, or output change must be reviewed and validated
before updating pins. Never replace a checksum merely to make a download pass.

Both MBF repositories provide the corresponding AGPL-3.0 source. The newer
official source includes cache-corruption recovery and certificate distrust
updates. The local agent keeps the bridge protocol and stages song imports
outside SongCore's library. It creates nested asset directories and moves the
existing map aside only after extraction succeeds. If publishing fails, the
agent tries to put the previous map back and reports its backup location if
restoration fails.

On a Quest 3 running Beat Saber 1.40.8_7379, the previous agent lost the
existing audio when a replacement ZIP lacked a directory entry for a nested
asset. The pinned candidate extracted all four files and preserved their
hashes when a second ZIP contained conflicting file and directory names.
The local frontend build retained the verified agent bytes. These checks cover
song replacement and packaging. They do not verify a full game reinstall.

## Quest 3 setup

Setup downloads Unity and up to four mods at a time while saving the
recovery snapshot. The APK can be signed while the agent applies the
game data patch. Each output must pass size and CRC checks before
uninstall. The original APK, game data and DLC stay available for rollback.

The installer uses the game and global catalogs to prefetch up to 96 MiB
of completed QMODs. It checks the actual manifests and downloads any
missing files on demand. The Android app verifies the result with a fresh
status request.

Repeat installs can reuse one 1.35 GB game data file and the Unity library.
The agent checks the original stock CRC and the staged files' SHA-256
before reuse. It skips saving game data if that would leave less than
5 GiB free. A missing or invalid cache falls back to the published files.

The 1.47.0_38915 to 1.40.8_7379 route via 1.45.3_30054 requires 891,537,913
bytes of patches on a first install. At 40 Mbps the patches alone take at
least 178 seconds. The Quest log records setup time through verification.

## Deployment validation

Pull requests changing the site, web inputs, or Pages workflow build the complete
Pages artifact without deploying. Only a main-branch push or manual main run can
enter the protected deployment job. The stable site root and beta download
overlay are retained; no beta Android app code is merged into main.
