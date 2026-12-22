"""Inventory one ARM64 literal relocation sequence. Requires capstone 5 and pyelftools.
Run against the same cached QMOD directory as check-quest-catalog.py.
Matches identify review candidates. A miss does not prove safety.
"""
import argparse
import csv
import hashlib
import io
import json
import re
import sys
import zipfile
from pathlib import Path

from capstone import Cs, CS_ARCH_ARM64, CS_MODE_LITTLE_ENDIAN
from elftools.elf.elffile import ELFFile


def candidates(blob):
    section = ELFFile(io.BytesIO(blob)).get_section_by_name(".text")
    if section is None:
        return
    data = section.data()
    decoder = Cs(CS_ARCH_ARM64, CS_MODE_LITTLE_ENDIAN)
    # Prefilter for SBFX Wd, Wn, #3, #21 in little endian.
    for match in re.finditer(rb"(?=.[\x5c-\x5f]\x03\x13)", data, re.S):
        pos = match.start()
        if pos % 4:
            continue
        address = section["sh_addr"] + pos
        ops = list(decoder.disasm(data[pos:pos + 40], address))
        if not ops or ops[0].mnemonic != "sbfx" or not ops[0].op_str.endswith(", #3, #0x15"):
            continue
        reg = ops[0].op_str.split(",")[0]
        wide = "x" + reg[1:]
        masked = False
        for op in ops[1:]:
            if op.mnemonic == "and" and op.op_str == f"{reg}, {reg}, #0xfffffffc":
                masked = True
            elif masked and op.mnemonic == "add" and re.fullmatch(f"x1, {wide}, x[0-9]+", op.op_str):
                yield hex(address)
                break
            elif op.op_str.split(",")[0] in (wide, reg):
                break


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path)
    folder = parser.parse_args().folder
    catalog = Path(__file__).resolve().parents[1] / "app/src/main/assets/mod-catalog.json"
    pins = {entry["id"]: entry["sha256"] for entry in json.loads(catalog.read_text(encoding="utf8"))}
    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow(["archive", "id", "version", "catalog_hash_match", "library", "candidate_va", "sha256"])
    for path in sorted(folder.glob("*.qmod")):
        data = path.read_bytes()
        sha = hashlib.sha256(data).hexdigest()
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            meta = json.loads(archive.read("mod.json").decode("utf-8-sig"))
            for name in archive.namelist():
                if name.endswith(".so"):
                    hits = list(candidates(archive.read(name)))
                    writer.writerow([path.name, meta["id"], meta["version"], pins.get(meta["id"]) == sha,
                                     name, " ".join(hits), sha])


if __name__ == "__main__":
    main()
