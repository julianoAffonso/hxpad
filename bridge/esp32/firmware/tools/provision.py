#!/usr/bin/env python3
"""Gives a board its pairing code (and, if you want, its Wi-Fi) before it is ever on a network.

    provision.py [--ssid NAME --password PASS] [--out nvs.bin] [--flash PORT] [--nvs-gen PATH]

The code is made here, on this computer, with the system's random number generator, and written into an image of the board's
NVS partition; this script is where you see it, once, with the same dashes the app shows. With --flash the image is written to
the board (esptool, offset 0x9000, as in partitions.csv); without it the image is left in --out for you to flash.
Run it from an ESP-IDF shell (. export.sh), which has esptool and the NVS image tool, or after `pip install esptool
esp-idf-nvs-partition-gen`. Somebody without ESP-IDF uses flash.py, which writes the program too.

The code is the secret of the whole bridge: whoever has it can change everything on the unit. Do not paste it anywhere public.
"""
import argparse
import os
import re
import secrets
import subprocess
import sys
import tempfile

ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"      # Crockford's base 32, as PairingCode in core/.../Bridge.kt
NVS_OFFSET = "0x9000"
NVS_SIZE = "0x6000"


def new_code() -> str:
    return "".join(secrets.choice(ALPHABET) for _ in range(25))


def read_code(text: str):
    """The 25 symbols of a code as somebody typed it, or None when it is not one."""
    sym = text.upper().replace("-", "").replace("O", "0").replace("I", "1").replace("L", "1")
    return sym if len(sym) == 25 and all(c in ALPHABET for c in sym) else None


def dashed(sym: str) -> str:
    return "-".join(sym[i:i + 5] for i in range(0, 25, 5))


def wifi_problem(ssid, password):
    """Why this Wi-Fi cannot be written here, or None."""
    if not ssid:
        return None
    if len(ssid.encode()) > 32 or len(password.encode()) > 64:
        return "the network's name is at most 32 characters and its password 64"
    # a comma or a quote in a name would break the CSV: refuse rather than guess
    if any(c in v for v in (ssid, password) for c in ',"\n\r'):
        return "a comma, a quote or a line break in the Wi-Fi name or password: set the Wi-Fi from the board's own page instead"
    return None


def write_nvs(out: str, sym: str, ssid=None, password="") -> None:
    """The image of the board's NVS partition: the code, and the Wi-Fi when there is one. Only its owner can read it."""
    rows = ["key,type,encoding,value", "hxpad,namespace,,", f"code,data,string,{sym}"]
    if ssid:
        rows += [f"ssid,data,string,{ssid}", f"pass,data,string,{password}"]
    with tempfile.TemporaryDirectory() as tmp:
        os.chmod(tmp, 0o700)
        csv = os.path.join(tmp, "nvs.csv")
        with open(csv, "w", encoding="utf-8") as f:
            f.write("\n".join(rows) + "\n")
        subprocess.run([sys.executable, "-m", "esp_idf_nvs_partition_gen", "generate", csv, out, NVS_SIZE], check=True)
    os.chmod(out, 0o600)


def beside(name: str) -> str:
    """A file the label is made of: next to this script (the download) or in ../main (the repository)."""
    here = os.path.dirname(os.path.abspath(__file__))
    near = os.path.join(here, name)
    return near if os.path.exists(near) else os.path.join(here, "..", "main", name)


def write_label(path: str, name: str, code: str) -> None:
    """A page to print with the two QR codes; [code] with its dashes."""
    with open(beside("label.html"), encoding="utf-8") as t, open(beside("qr.js"), encoding="utf-8") as q:
        made = t.read().replace("/*QR*/", q.read()).replace("/*SSID*/", name).replace("/*CODE*/", code)
    with open(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w", encoding="utf-8") as f:
        f.write(made)


def main() -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--ssid", help="the Wi-Fi network the board joins (leave out: the board makes its own network)")
    p.add_argument("--password", default="", help="that network's password")
    p.add_argument("--out", default="nvs.bin", help="where the image is written (default nvs.bin)")
    p.add_argument("--flash", metavar="PORT", help="write the image to the board on this serial port")
    p.add_argument("--label", metavar="FILE", help="also write a page to print with the two QR codes (its Wi-Fi, and HXpad's pairing); needs --name")
    p.add_argument("--name", help="the board's own network, HXpad-Bridge-XXXX, as it shows in a list of networks")
    p.add_argument("--no-image", action="store_true", help="only the label, for a board that already has its --code")
    p.add_argument("--code", help="use this code instead of making one (to give a replacement board the old code)")
    a = p.parse_args()

    sym = read_code(a.code) if a.code else new_code()
    if not sym:
        print("that is not a pairing code (25 letters and digits)", file=sys.stderr)
        return 2
    problem = wifi_problem(a.ssid, a.password)
    if problem:
        print(problem, file=sys.stderr)
        return 2

    code = dashed(sym)
    if a.label:
        if not a.name or not re.fullmatch(r"HXpad-Bridge-[0-9a-f]{4}", a.name):
            print("--label needs --name HXpad-Bridge-XXXX", file=sys.stderr)
            return 2
        write_label(a.label, a.name, code)
        print(f"  The label is in {a.label}: whoever scans it can change everything on the unit.")
    if a.no_image:
        return 0

    write_nvs(a.out, sym, a.ssid, a.password)

    if a.flash:
        subprocess.run([sys.executable, "-m", "esptool", "--port", a.flash, "write_flash", NVS_OFFSET, a.out], check=True)
    print()
    print(f"  Pairing code  {code}")
    print()
    print("  In the app: Connect over the network, pick the bridge (or type its address), type the code.")
    print("  The board's own network, when it has to make one, is called HXpad-Bridge-XXXX and its password is this code.")
    print(f"  The image ({a.out}) holds the code too: keep it as private as the code, or delete it once flashed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
