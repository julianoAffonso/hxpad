#!/usr/bin/env python3
"""Packs a finished build of the board's program into what somebody without ESP-IDF downloads.

    package.py BUILD_DIR SDKCONFIG OUT_DIR

Refuses, and packs nothing, unless the build writes exactly the three images at flash.py's addresses, none of them over
the part of the flash where a board keeps its pairing code and Wi-Fi (NVS), it is not the diagnostic build, and no image
carries a pairing code or a private key. The only code allowed in the program is the public one of its own self-test.
"""
import hashlib
import os
import re
import shutil
import struct
import sys
import zipfile

import flash
import provision

HERE = os.path.dirname(os.path.abspath(__file__))
FIRMWARE = os.path.dirname(HERE)
REPO = os.path.abspath(os.path.join(FIRMWARE, "..", "..", ".."))
ZIP = "hxpad-bridge-board.zip"
# public, both in the source: the code's alphabet and the fixed code of pairing_selftest() in main/pairing.c
PUBLIC = (provision.ALPHABET.encode(), b"0123456789ABCDEFGHJKMNPQR")
SYMBOL = b"[0-9A-HJKMNP-TV-Z]"


def secrets_in(data: bytes) -> list:
    """What in an image looks like a secret; the kind only, never the value."""
    found = []
    for run in re.findall(rb"(?<![0-9A-Za-z])" + SYMBOL + rb"{25,}(?![0-9A-Za-z])", data):
        if run not in PUBLIC:
            found.append("something shaped like a pairing code")
    if re.search(rb"(?<![0-9A-Z])(?:" + SYMBOL + rb"{5}-){4}" + SYMBOL + rb"{5}(?![0-9A-Z])", data):
        found.append("something shaped like a pairing code with dashes")
    if re.search(rb"PRIVATE KEY-----\s+[A-Za-z0-9+/=]{40}", data):
        found.append("a private key")
    return found


def partitions(table: bytes) -> dict:
    """name → (offset, size) of a compiled partition table."""
    out = {}
    for at in range(0, len(table) - 31, 32):
        magic, _, _, offset, size, name = struct.unpack_from("<HBBII16s", table, at)
        if magic != 0x50AA:
            break
        out[name.rstrip(b"\0").decode()] = (offset, size)
    return out


def build_images(build: str) -> dict:
    """file name → path of what the build says it writes, checked against flash.py."""
    with open(os.path.join(build, "flash_args"), encoding="utf-8") as f:
        words = f.read().split()
    options = {words[i].lstrip("-").replace("-", "_"): words[i + 1] for i in range(len(words)) if words[i].startswith("--")}
    writes = {int(words[i], 16): words[i + 1] for i in range(len(words)) if words[i].startswith("0x")}
    wanted = {int(address, 16): name for address, name in flash.IMAGES}
    if {a: os.path.basename(p) for a, p in writes.items()} != wanted or options != dict(flash.FLASH):
        raise SystemExit(f"the build writes {writes} with {options}: flash.py does not say the same")
    return {os.path.basename(p): os.path.join(build, p) for p in writes.values()}


def problems(images: dict, sdkconfig: str) -> list:
    found = []
    data = {}
    for name, path in images.items():
        with open(path, "rb") as f:
            data[name] = f.read()
    table = partitions(data["partition-table.bin"])
    nvs = table.get("nvs")
    if nvs != (int(provision.NVS_OFFSET, 16), int(provision.NVS_SIZE, 16)):
        found.append(f"NVS is at {nvs}, not where the code is written")
    for address, name in flash.IMAGES:
        start, end = int(address, 16), int(address, 16) + len(data[name])
        if nvs and start < nvs[0] + nvs[1] and end > nvs[0]:
            found.append(f"{name} would write over NVS")
        found += [f"{name}: {what}" for what in secrets_in(data[name])]
    if re.search(r"^CONFIG_HXB_DIAG=y", sdkconfig, re.MULTILINE):
        found.append("this is the diagnostic build")
    return found


def sha256(path: str) -> str:
    with open(path, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def sums(folder: str, names: list) -> None:
    with open(os.path.join(folder, flash.SUMS), "w", encoding="utf-8", newline="\n") as f:
        f.writelines(f"{sha256(os.path.join(folder, n))}  {n}\n" for n in names)


def pack(build: str, sdkconfig_path: str, out: str) -> None:
    images = build_images(build)
    with open(sdkconfig_path, encoding="utf-8") as f:
        wrong = problems(images, f.read())
    if wrong:
        raise SystemExit("not packed:\n  " + "\n  ".join(wrong))
    os.makedirs(out, exist_ok=True)
    names = [name for _, name in flash.IMAGES]
    for name in names:
        shutil.copyfile(images[name], os.path.join(out, name))
    sums(out, names)
    # the zip: the images and their sums, and all that writes them. Only what is named here goes in
    inside = {n: os.path.join(out, n) for n in names + [flash.SUMS]}
    for name in ("flash.py", "provision.py", "label.html", "requirements.txt"):
        inside[name] = os.path.join(HERE, name)
    inside["qr.js"] = os.path.join(FIRMWARE, "main", "qr.js")
    inside["README.txt"] = os.path.join(HERE, "README.txt")
    inside["THIRD-PARTY.txt"] = os.path.join(HERE, "THIRD-PARTY.txt")
    inside["LICENSE.txt"] = os.path.join(REPO, "LICENSE")
    with zipfile.ZipFile(os.path.join(out, ZIP), "w", zipfile.ZIP_DEFLATED) as z:
        for name, path in inside.items():
            z.write(path, "hxpad-bridge-board/" + name)
    sums(out, names + [ZIP])
    print(f"packed in {out}: no pairing code, no private key, nothing over NVS")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    pack(*sys.argv[1:])
