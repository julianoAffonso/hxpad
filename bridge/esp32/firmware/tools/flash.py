#!/usr/bin/env python3
"""Writes HXpad Bridge to a board: the program, a new pairing code and, if you want, your Wi-Fi. No ESP-IDF needed.

    pip install -r requirements.txt
    python flash.py                      a new board: program, new code, and the page with the label to print
    python flash.py --update             a newer program only: the code and the Wi-Fi on the board stay
    python flash.py --dry-run            everything but the board: checks the files and the tools, writes nothing

The board is an ESP32-S3 with 8 MB of flash (N8R2). Plug its COM socket into this computer, never the socket marked USB
once its back is soldered: that one then gives out 5 V.

The pairing code is made here, on this computer, and shown once. Whoever has it can change everything on the unit.
"""
import argparse
import hashlib
import importlib.util
import os
import re
import subprocess
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import provision  # noqa: E402  (next to this file)

CHIP = "esp32s3"
# where each image goes, as partitions.csv and the build have it (package.py refuses to pack a build that says otherwise)
IMAGES = (("0x0", "bootloader.bin"), ("0x8000", "partition-table.bin"), ("0x10000", "hxpad_bridge.bin"))
FLASH = (("flash_mode", "dio"), ("flash_freq", "80m"), ("flash_size", "8MB"))
SUMS = "SHA256SUMS.txt"
LABEL = "hxpad-bridge-label.html"


def check_images(folder: str) -> list:
    """The three images with their addresses, each as SHA256SUMS.txt has it."""
    try:
        with open(os.path.join(folder, SUMS), encoding="utf-8") as f:
            sums = {name.lstrip("*"): digest for digest, name in (line.split() for line in f if line.strip())}
    except (OSError, ValueError):
        raise SystemExit(f"{SUMS} is missing or unreadable in {folder}: download the zip again and unpack all of it")
    found = []
    for address, name in IMAGES:
        path = os.path.join(folder, name)
        try:
            with open(path, "rb") as f:
                digest = hashlib.sha256(f.read()).hexdigest()
        except OSError:
            raise SystemExit(f"{name} is missing in {folder}: download the zip again and unpack all of it")
        if digest != sums.get(name):
            raise SystemExit(f"{name} is not the file {SUMS} speaks of: download the zip again")
        found.append((address, path))
    return found


def check_tools() -> None:
    missing = [m for m in ("esptool", "esp_idf_nvs_partition_gen") if importlib.util.find_spec(m) is None]
    if missing:
        raise SystemExit(f"missing Python packages ({', '.join(missing)}). Run:  {os.path.basename(sys.executable)} -m pip install -r requirements.txt")


def modern() -> bool:
    """esptool 5 renamed its commands and options with hyphens."""
    import esptool
    return int(esptool.__version__.split(".")[0]) >= 5


def esptool(port: str, baud: int, *args: str) -> list:
    return [sys.executable, "-m", "esptool", "--chip", CHIP, "--port", port, "--baud", str(baud), *args]


def word(name: str, new: bool) -> str:
    return name.replace("_", "-") if new else name


def write_command(port: str, baud: int, parts: list, new: bool) -> list:
    args = [word("write_flash", new)]
    for name, value in FLASH:
        args += ["--" + word(name, new), value]
    for address, path in parts:
        args += [address, path]
    return esptool(port, baud, *args)


def usb_ports() -> list:
    from serial.tools import list_ports     # pyserial comes with esptool
    return [p for p in list_ports.comports() if p.vid is not None]


def pick_port(ports: list) -> str:
    if len(ports) == 1:
        return ports[0].device
    if not ports:
        raise SystemExit("no board found. Plug its COM socket into this computer with a data cable (some cables only charge).\n"
                         "On Windows or a Mac it may also need the driver of the board's USB to serial chip.")
    listed = "\n".join(f"  {p.device}  {p.description}" for p in ports)
    raise SystemExit(f"more than one serial device is plugged in; say which is the board with --port:\n{listed}")


def network_name(mac_output: str):
    """HXpad-Bridge-XXXX, from the last two bytes of the chip's address, as the program makes it."""
    found = re.search(r"MAC:\s*((?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2})\b", mac_output)
    return "HXpad-Bridge-" + "".join(found[1].lower().split(":")[4:]) if found else None


def main(argv=None) -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--port", help="the board's serial port (found by itself when it is the only one)")
    p.add_argument("--baud", type=int, default=460800, help="writing speed; try 115200 if writing fails (default 460800)")
    p.add_argument("--update", action="store_true", help="write the program only: the code and the Wi-Fi on the board stay")
    p.add_argument("--code", help="write this code instead of a new one (a replacement board for the same tablet)")
    p.add_argument("--ssid", help="the Wi-Fi the board joins (leave out to choose it later on the board's own page)")
    p.add_argument("--password", default="", help="that network's password")
    p.add_argument("--images", default=os.path.dirname(os.path.abspath(__file__)), help="the folder with the images (default: this one)")
    p.add_argument("--label", default=LABEL, help=f"where the page to print goes (default {LABEL})")
    p.add_argument("--dry-run", action="store_true", help="check the files and the tools, write nothing")
    a = p.parse_args(argv)

    if a.update and (a.code or a.ssid):
        raise SystemExit("--update keeps the code and the Wi-Fi: leave out --code and --ssid")
    sym = provision.read_code(a.code) if a.code else provision.new_code()
    if not sym:
        raise SystemExit("that is not a pairing code (25 letters and digits)")
    problem = provision.wifi_problem(a.ssid, a.password)
    if problem:
        raise SystemExit(problem)
    parts = check_images(a.images)
    check_tools()
    new = modern()

    with tempfile.TemporaryDirectory() as tmp:
        os.chmod(tmp, 0o700)
        if not a.update:
            nvs = os.path.join(tmp, "nvs.bin")
            provision.write_nvs(nvs, sym, a.ssid, a.password)
            parts.append((provision.NVS_OFFSET, nvs))
        if a.dry_run:
            print("\ndry run: the images match their sums and the tools are here. It would run:\n")
            print("  " + " ".join(write_command(a.port or "PORT", a.baud, parts, new)))
            print("\nNothing was written.")
            return 0

        port = a.port or pick_port(usb_ports())
        name = None
        if not a.update:
            asked = subprocess.run(esptool(port, a.baud, word("read_mac", new)), capture_output=True, text=True)
            name = network_name(asked.stdout)
            if asked.returncode or not name:
                print(asked.stdout + asked.stderr, file=sys.stderr)
                raise SystemExit("the board did not answer as an ESP32-S3; nothing was written")
        if subprocess.run(write_command(port, a.baud, parts, new)).returncode:
            raise SystemExit("writing failed: the board is not ready. Run the same again (with --baud 115200 if it fails twice)")

    if a.update:
        print("\nDone. The board has the new program; its code and Wi-Fi are as they were.")
        return 0
    code = provision.dashed(sym)
    provision.write_label(a.label, name, code)
    print(f"""
Done.

  Pairing code    {code}
  Its own network {name}   (the password is the code without the dashes)
  Label           {os.path.abspath(a.label)}

Open the label in a browser and print it at 100% (80 x 50 mm). Keep it, and the code, to yourself: whoever scans
or reads them can change everything on your HX Stomp.""")
    return 0


if __name__ == "__main__":
    sys.exit(main())
