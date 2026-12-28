#!/usr/bin/env python3
"""Gives the Mac's program an identity of its own. Run by Gradle after it makes HXpad.app; or by hand:

    mac_identity.py HXpad.app            writes it and signs the program again, as it was signed
    mac_identity.py --check HXpad.app    only says whether it is there, and whether the program may ask for the microphone

macOS knows a program on the network by the UUID in its executable (LC_UUID; Apple's TN3179). The executable jpackage puts in
every program is the same file, so HXpad and HXpad Bridge had the same one: macOS took HXpad for the Bridge, which was allowed on
the local network already, never asked about HXpad, and dropped what it sent. The UUID made here is always the same for
the same program and processor, so what the person allowed is kept from one version to the next.
"""
import pathlib
import plistlib
import struct
import subprocess
import sys
import tempfile
import uuid

LC_UUID = 0x1B
MAGIC_64 = 0xFEEDFACF
# signed with the hardened runtime, a program without this right records nothing but zeros, and macOS asks nobody (HXpad's measuring)
LISTEN = "com.apple.security.device.audio-input"


def place(data):
    """Where the 16 bytes of the UUID are in a 64-bit Mach-O of one processor, and which processor."""
    magic, cpu, _, _, commands = struct.unpack_from("<IiiII", data)
    if magic != MAGIC_64:
        raise SystemExit("not a 64-bit Mach-O of one processor")
    at = 32
    for _ in range(commands):
        kind, size = struct.unpack_from("<II", data, at)
        if kind == LC_UUID:
            return at + 8, cpu
        at += size
    raise SystemExit("the executable has no UUID to change")


def own(identifier, cpu):
    return uuid.uuid5(uuid.NAMESPACE_DNS, f"{identifier}/{cpu}")


def may_listen(told):
    """Whether the rights `codesign` told, as a plist, have the microphone's."""
    return bool(told) and plistlib.loads(told).get(LISTEN) is True


def rights_of(app):
    """The rights a program was signed with, as a plist; None for one with no signature, which macOS holds to none."""
    asked = subprocess.run(["codesign", "-d", "--entitlements", "-", "--xml", str(app)], capture_output=True)
    if asked.returncode != 0:
        if b"not signed at all" not in asked.stderr:
            raise SystemExit(asked.stderr.decode(errors="replace"))
        return None
    return asked.stdout


def check_rights(app):
    told = rights_of(app)
    if told is not None and not may_listen(told):
        raise SystemExit(f"{app.name} is signed without {LISTEN}: it could not record the HX Stomp's sound")


def main(args):
    check = args[:1] == ["--check"]
    app = pathlib.Path(args[-1])
    info = plistlib.loads((app / "Contents/Info.plist").read_bytes())
    program = app / "Contents/MacOS" / info["CFBundleExecutable"]
    data = bytearray(program.read_bytes())
    at, cpu = place(data)
    new = own(info["CFBundleIdentifier"], cpu)
    if check:
        if bytes(data[at:at + 16]) != new.bytes:
            raise SystemExit(f"{app.name} has not the UUID of its own")
        check_rights(app)
        print(f"{app.name}: {str(new).upper()}")
        return
    with tempfile.NamedTemporaryFile(suffix=".plist") as rights:
        # for an Intel Mac, where macOS does not ask for one, the program is made with no signature: it stays with none
        told = rights_of(app)
        signed = told is not None
        rights.write(told or b"")
        rights.flush()
        data[at:at + 16] = new.bytes
        mode = program.stat().st_mode
        program.chmod(mode | 0o200)
        program.write_bytes(data)
        program.chmod(mode)
        if not signed:
            print(f"{app.name}: {str(new).upper()} (not signed, as it came)")
            return
        extra = ["--entitlements", rights.name] if told else []
        subprocess.run(["codesign", "--force", "--sign", "-", "--options", "runtime", *extra, str(app)], check=True)
    subprocess.run(["codesign", "--verify", "--strict", str(app)], check=True)
    check_rights(app)
    print(f"{app.name}: {str(new).upper()}")


if __name__ == "__main__":
    main(sys.argv[1:])
