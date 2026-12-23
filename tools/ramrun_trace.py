#!/usr/bin/env python3
"""What the HXtra project's own tools compute and send for a run from RAM, as JSON, for core's RamRunRealFilesTest to
compare with what the app computes and sends. No USB device is touched: the tools run against stand-ins defined here
(a stand-in `usb` module is put in place before they are loaded, so pyusb is never imported).

    ramrun_trace.py HXTRA plan IMAGE STOCK INSTALLED|-   hxf_ram.py's plan, and every transfer of its `run` with it
    ramrun_trace.py HXTRA update-mode                    every transfer of hxf_ram.py's `dfu`
    ramrun_trace.py HXTRA dfu LOADER                     every transfer of web/ramrun.js's DFU download (needs node)

HXTRA is a checkout of the HXtra project; run this with a Python that has its requirements (numpy).
Data is told by its length and SHA-256, never copied: firmware stays where it is.
"""
import hashlib
import json
import os
import struct
import subprocess
import sys
import types
import zlib


def digest(b):
    return [len(b), hashlib.sha256(bytes(b)).hexdigest()]


class Timeout(Exception):
    pass


class State:
    """Which of the unit's three USB devices is there."""
    present = set()


class FakeLoader:
    """HXtra's RAM loader (src/ramboot/ramboot.c's requests): SDRAM kept as what was written, the eMMC as the plan expects it."""

    def __init__(self, hxf_ram, checks, flags=3):
        self.m, self.checks, self.flags = hxf_ram, {(f, c): crc for f, c, crc, _ in checks}, flags
        self.mem, self.ptr, self.len, self.trace = {}, 0, 0, []
        self.idVendor, self.idProduct = hxf_ram.VID, hxf_ram.PID

    def set_configuration(self):
        pass

    def ctrl_transfer(self, kind, req, value, index, data=None, timeout=None):
        m, arg = self.m, value | (index << 16)
        if kind == 0xC0:
            self.trace.append(["in", kind, req, value, index, data])
            if req == m.REQ_INFO:
                return b"RAMB" + struct.pack("<12I", m.RB_VERSION, self.flags, 204, 102, 0, 0x1D5A000, 0, m.RB_HOOK_BASE,
                                             m.RB_STAGE_BASE, m.RB_DESC, m.RB_FREE_END, m.CHUNK) + bytes(12)
            if req == m.REQ_CRC:
                return struct.pack("<I", zlib.crc32(bytes(self.mem[self.ptr][:self.len])))
            if req == m.REQ_EMMC_CRC:
                return struct.pack("<2I", self.checks[(arg, self.len)], 0)
            raise AssertionError(f"unknown IN request {req:#x}")
        data = bytes(data or b"")
        self.trace.append(["out", kind, req, value, index] + digest(data))
        if req == m.REQ_ADDR:
            self.ptr = arg
        elif req == m.REQ_LEN:
            self.len = arg
        elif req == m.REQ_DATA:
            self.mem.setdefault(self.ptr, bytearray()).extend(data)
        elif req == m.REQ_GO:
            State.present.discard((m.VID, m.PID))
        else:
            raise AssertionError(f"unknown OUT request {req:#x}")


class Endpoint:
    def __init__(self, address):
        self.bEndpointAddress, self.bmAttributes, self.wMaxPacketSize = address, 2, 512


class Interface(list):
    bInterfaceClass = 0xFF


class FakeUnit:
    """A running HX Stomp's update service, as HXtra's tools/hx_dfu_reboot.py's DryLink plays the stock application."""
    idVendor, idProduct = 0x0E41, 0x4246

    def __init__(self):
        self.q, self.seq, self.rx, self.stage, self.trace = [], 0, b"", 0, []

    def get_active_configuration(self):
        return {(0, 0): Interface([Endpoint(0x01), Endpoint(0x81)])}

    def is_kernel_driver_active(self, _):
        return False

    def queue(self, flags, data=b"", syn=False):
        self.seq = (self.seq + 1) & 0xFF
        body = (struct.pack("<I", 0x200 << 16) if syn else b"") + struct.pack("<2I", (flags << 24) | (self.seq << 8), 0x200) + data
        msg = struct.pack("<2I", ((2 if syn else 1) << 28) | (2 << 26) | len(body), 0x03EF | (0x1001 << 16)) + body
        self.q.append(msg + bytes(-len(msg) % 4))

    def read(self, ep, n, timeout=None):
        if not self.q:
            raise Timeout()
        return self.q.pop(0)

    def write(self, ep, data, timeout=None):
        data = bytes(data)
        self.trace.append(data.hex())
        w0 = struct.unpack_from("<I", data, 0)[0]
        p = 12 if w0 >> 28 == 2 else 8
        flags = struct.unpack_from("<I", data, p)[0] >> 24
        if flags & 0x01:
            self.seq = 0
            return self.queue(0x01, syn=True)
        if not flags & 0x04:
            return
        self.rx += data[p + 8: 8 + (w0 & 0xFFFF)]
        while True:
            if self.stage == 0 and len(self.rx) >= 9:              # service select: no answer
                self.rx, self.stage = self.rx[9:], 1
            elif self.stage == 1 and len(self.rx) >= 10:           # version -> hello
                payload, self.rx, self.stage = self.rx[8:10], self.rx[10:], 2
                self.queue(0x04, struct.pack("<HHI", 0, 3, 2) + payload)
            elif self.stage == 2 and len(self.rx) >= 4:
                cmd, self.rx = self.rx[3], self.rx[4:]
                if cmd == 1:
                    self.queue(0x04, bytes([1, 4, 4, 4]))
                elif cmd == 3:
                    self.queue(0x04, bytes(36))
                elif cmd == 2:
                    self.queue(0x04, bytes(4))
                    State.present = {(0x1FC9, 0x000C)}
            else:
                break


def stand_in_usb(devices):
    """A `usb` package that only knows the stand-ins: nothing here can reach a real device."""
    usb, core, util = types.ModuleType("usb"), types.ModuleType("usb.core"), types.ModuleType("usb.util")

    def find(find_all=False, idVendor=None, idProduct=None):
        got = [d for d in devices if (d.idVendor, d.idProduct) in State.present and idVendor in (None, d.idVendor)
               and idProduct in (None, d.idProduct)]
        if not find_all and not got and (idVendor, idProduct) in State.present:
            return object()                 # a device that is only looked for
        return got if find_all else (got[0] if got else None)

    core.find, core.USBError, core.USBTimeoutError = find, Timeout, Timeout
    util.ENDPOINT_TYPE_BULK, util.ENDPOINT_IN, util.ENDPOINT_OUT = 2, 0x80, 0
    util.endpoint_type = lambda a: a & 3
    util.endpoint_direction = lambda a: a & 0x80
    util.claim_interface = util.release_interface = lambda dev, n: None
    util.dispose_resources = lambda dev: None
    usb.core, usb.util = core, util
    sys.modules.update({"usb": usb, "usb.core": core, "usb.util": util})


DFU_JS = r"""
const RAMRUN = require(process.argv[1]), image = require("fs").readFileSync(process.argv[2]), trace = [];
const sha = (b) => [b.length, require("crypto").createHash("sha256").update(Buffer.from(b)).digest("hex")];
const kind = (s, dir) => dir | (s.requestType === "class" ? 0x20 : s.requestType === "vendor" ? 0x40 : 0) | (s.recipient === "interface" ? 1 : 0);
let list = [], state = 2, blocks = 0;
const dfu = { vendorId: 0x1FC9, productId: 0x000C, configuration: {}, open: async () => {}, claimInterface: async () => {}, close: async () => {},
  controlTransferIn: async (s, n) => {
    trace.push(["in", kind(s, 0x80), s.request, s.value, s.index, n]);
    if (s.request === 6) return { status: "ok", data: new DataView(new Uint8Array(
      [9, 2, 27, 0, 1, 1, 0, 0x80, 50, 9, 4, 0, 0, 0, 0xFE, 1, 2, 0, 9, 0x21, 0x0B, 0xFF, 0, 0x00, 0x08, 0x10, 0x01]).buffer) };
    const st = state; if (state === 4) state = 5;
    return { status: "ok", data: new DataView(new Uint8Array([0, 5, 0, 0, st, 0]).buffer) };
  },
  controlTransferOut: async (s, data) => {
    data = data || new Uint8Array(0);
    trace.push(["out", kind(s, 0), s.request, s.value, s.index, ...sha(data)]);
    if (data.length) state = 4; else list = [loader];
    return { status: "ok" };
  } };
const loader = { vendorId: 0x1209, productId: 0x0001, open: async () => { throw new Error("stop"); } };
list = [dfu];
RAMRUN.run({ usb: { getDevices: async () => list }, plan: { regions: [], checks: [] }, loader: new Uint8Array(image),
  sleep: async () => {}, ask: () => new Promise(() => {}) }).catch(() => {}).then(() => { console.log(JSON.stringify(trace)); process.exit(0); });
"""


def main():
    hxtra, what = os.path.abspath(sys.argv[1]), sys.argv[2]
    if what == "dfu":
        r = subprocess.run(["node", "-e", DFU_JS, os.path.join(hxtra, "web", "ramrun.js"), sys.argv[3]],
                           capture_output=True, text=True, timeout=60)
        if r.returncode:
            sys.exit(r.stderr)
        print(r.stdout)
        return
    unit = FakeUnit()
    loader_box = []
    stand_in_usb(type("Devices", (), {"__iter__": lambda self: iter([unit] + loader_box)})())
    sys.path.insert(0, os.path.join(hxtra, "tools"))
    sys.stdout, out = sys.stderr, sys.stdout            # the tools' own lines go to stderr
    import hxf_ram
    assert "usb.core" in sys.modules and not hasattr(sys.modules["usb.core"], "Device"), "the real pyusb was loaded"
    if what == "update-mode":
        State.present = {(0x0E41, 0x4246)}
        hxf_ram.cmd_dfu(None)
        json.dump(unit.trace, out)
        return
    image, stock, installed = sys.argv[3], sys.argv[4], None if sys.argv[5] == "-" else sys.argv[5]
    try:
        regions, checks, summary = hxf_ram.plan(image, stock, installed=installed)
    except SystemExit as e:
        json.dump({"ok": False, "error": str(e)}, out)
        return
    loader = FakeLoader(hxf_ram, checks)
    loader_box.append(loader)
    State.present = {(hxf_ram.VID, hxf_ram.PID)}
    args = types.SimpleNamespace(firmware=image, stock=stock, installed=installed, writes="ram", pool=None, no_emmc_check=False)
    hxf_ram.cmd_run(args)
    json.dump({"ok": True,
               "regions": [[a, label] + digest(b) for a, b, label in regions],
               "checks": [list(c) for c in checks],
               "summary": summary,
               "loader": loader.trace}, out)


if __name__ == "__main__":
    main()
