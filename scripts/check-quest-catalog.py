"""Check cached Quest QMODs before updating the Android catalog or recommended pack."""
import argparse
import base64
import hashlib
import io
import json
import re
import zipfile
from pathlib import Path

MAIN = Path(__file__).resolve().parents[1] / "app/src/main"
VERSION = "1.40.8_7379"
PACKAGE = "com.beatgames.beatsaber"
EXCLUDED = {"replay", "chroma", "NoodleExtensions"}


def validate(condition, reason):
    if not condition:
        raise ValueError(reason)


def check_archive(folder, entry):
    mod = entry["id"]
    validate(re.fullmatch(r"[A-Za-z0-9_-][A-Za-z0-9_.-]{0,63}", mod), "Invalid mod ID")
    validate(entry["url"].startswith("https://github.com/"), f"{mod} source")
    data = (folder / f"{mod}.qmod").read_bytes()
    validate(hashlib.sha256(data).hexdigest() == entry["sha256"], f"{mod} checksum")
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

    return {
        "author": meta.get("author") or "",
        "description": (meta.get("description") or "").strip(),
        "size": len(data),
        "dependencies": [dep["id"] for dep in meta.get("dependencies") or [] if dep.get("required", True)],
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path, help="Directory of <mod ID>.qmod downloads")
    parser.add_argument("--refresh-details", action="store_true", help="Copy display metadata from verified archives")
    args = parser.parse_args()
    catalog = json.loads((MAIN / "assets/mod-catalog.json").read_text(encoding="utf8"))
    entries = {entry["id"]: entry for entry in catalog}
    validate(len(catalog) == len(entries) and entries, "Empty catalog or duplicate ID")
    validate(not EXCLUDED.intersection(entries), "Catalog includes a known crash candidate")
    source = (MAIN / "java/org/sm0ke/mbftools/RecommendedModPacks.kt").read_text(encoding="utf8")
    encoded = re.search(r'pack1408_7379QmodBase64 =\s*"([^"]+)"', source)[1]
    with zipfile.ZipFile(io.BytesIO(base64.b64decode(encoded, validate=True))) as pack:
        manifest = json.loads(pack.read("mod.json"))
    validate(manifest["packageVersion"] == VERSION and manifest["packageId"] == PACKAGE, "Pack target")
    for dep in manifest["dependencies"]:
        mod = dep["id"]
        validate(mod not in EXCLUDED, f"Unsafe recommendation {mod}")
        if mod in entries:
            validate(dep["downloadIfMissing"] == entries[mod]["url"], f"{mod} fallback differs")
    for entry in catalog:
        details = check_archive(args.folder, entry)
        if args.refresh_details:
            entry.update(details)
        else:
            validate(details.items() <= entry.items(), f"{entry['id']} stale metadata, run --refresh-details")
    if args.refresh_details:
        (MAIN / "assets/mod-catalog.json").write_text(
            json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf8")
    print(f"Verified {len(entries)} catalog archives for {VERSION}. Runtime testing is separate.")


if __name__ == "__main__":
    main()
