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

The compiled paths include the Cargo registry. Use CARGO_HOME=/home/runner/.cargo and a checkout with LF line endings. The previous agent hash was reproduced before rebuilding the recovery changes.

Two clean Linux builds of the patched agent produced identical Android outputs.
- SHA-256: ceb1fdad5ea6dc8cf4f7c54dc0079d610e1c55470c7cfb2a8932cba48ca7a798
- SHA-1: fce067faccf2f4cd013ab32350ff89212c5a70c1
- Length: 14,813,272 bytes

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

## Deployment validation

Pull requests changing the site, web inputs, or Pages workflow build the complete
Pages artifact without deploying. Only a main-branch push or manual main run can
enter the protected deployment job. The stable site root and beta download
overlay are retained; no beta Android app code is merged into main.
