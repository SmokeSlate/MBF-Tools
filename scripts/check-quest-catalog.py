"""Check cached Quest QMODs against the live BSQMods feed."""
import argparse
import base64
import hashlib
import io
import json
import re
import zipfile
from urllib.request import Request, urlopen
from pathlib import Path

MAIN = Path(__file__).resolve().parents[1] / "app/src/main"
VERSION = "1.40.8_7379"
PACKAGE = "com.beatgames.beatsaber"
EXCLUDED = {"replay", "chroma", "NoodleExtensions"}


def validate(condition, reason):
    if not condition:
        raise ValueError(reason)


def fetch(url):
    with urlopen(Request(url, headers={"User-Agent": "MBFTools/4.0"}), timeout=15) as response:
        return json.load(response)


def check_archive(path, entry):
    mod = entry["id"]
    url = entry["download"].split("?")[0]
    match = re.fullmatch(r"https://github\.com/([\w.-]+/[\w.-]+)/releases/download/([^/]+)/[^/]+\.qmod", url, re.I)
    validate(match and entry.get("hash"), f"{mod} source or missing digest")
    data = path.read_bytes()
    if hashlib.sha1(data).hexdigest() != entry["hash"].lower():
        repo, tag = match.groups()
        release = fetch(f"https://api.github.com/repos/{repo}/releases/tags/{tag}")
        expected = "sha256:" + hashlib.sha256(data).hexdigest()
        validate(any(a["browser_download_url"] == url and a.get("digest") == expected
                     for a in release["assets"]), f"{mod} checksum")
        print(f"{mod}: stale feed hash, verified GitHub SHA-256")
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        validate(archive.testzip() is None, f"{mod} ZIP integrity")
        meta = json.loads(archive.read("mod.json").decode("utf-8-sig"))
        validate(meta["id"] == mod and meta["version"] == entry["version"], f"{mod} identity")
        validate(meta.get("packageId", PACKAGE) == PACKAGE, f"{mod} package")
        validate(meta["packageVersion"] == VERSION, f"{mod} game version")
        validate(meta["modloader"] == "Scotland2", f"{mod} loader")
        for key in ("modFiles", "lateModFiles", "libraryFiles"):
            for filename in meta.get(key) or []:
                header = archive.read(filename)[:20]
                validate(header[:6] == b"\x7fELF\x02\x01" and header[18:] == b"\xb7\x00",
                         f"{mod} library {filename} is not ARM64")
        for dep in meta.get("dependencies") or []:
            if dep.get("required", True):
                validate(dep["id"] not in EXCLUDED, f"{mod} requires {dep['id']}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path, help="Directory of QMOD downloads")
    args = parser.parse_args()
    catalog = fetch(f"https://mods.bsquest.xyz/{VERSION}.json")
    source = (MAIN / "java/org/sm0ke/mbftools/RecommendedModPacks.kt").read_text(encoding="utf8")
    encoded = re.search(r'pack1408_7379QmodBase64 =\s*"([^"]+)"', source)[1]
    with zipfile.ZipFile(io.BytesIO(base64.b64decode(encoded, validate=True))) as pack:
        manifest = json.loads(pack.read("mod.json"))
    validate(manifest["packageVersion"] == VERSION and manifest["packageId"] == PACKAGE, "Pack target")
    for dep in manifest["dependencies"]:
        mod = dep["id"]
        validate(mod not in EXCLUDED, f"Unsafe recommendation {mod}")
        if mod in catalog and not all(m.get("isLibrary") for m in catalog[mod].values()):
            validate(any(m["download"] == dep["downloadIfMissing"] for m in catalog[mod].values()),
                     f"{mod} fallback missing from feed")
    count = 0
    for path in args.folder.glob("*.qmod"):
        with zipfile.ZipFile(path) as archive:
            meta = json.loads(archive.read("mod.json").decode("utf-8-sig"))
        mod = meta["id"]
        row = catalog.get(mod, {}).get(meta["version"])
        if not row or mod in EXCLUDED or row.get("isLibrary") or row["modloader"] != "Scotland2":
            print(f"Skipping {path.name}: excluded or unavailable for {VERSION}")
            continue
        check_archive(path, row)
        count += 1
    validate(count, "No matching archives found")
    print(f"Verified {count} catalog archives for {VERSION}. Runtime testing is separate.")


if __name__ == "__main__":
    main()
