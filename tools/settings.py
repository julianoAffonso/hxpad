#!/usr/bin/env python3
"""settings.py HXTRA_CHECKOUT FIRMWARE.hxf OUT.json - the Global Settings catalog the app shows names and values from, read from
the firmware image the unit runs (so the pages and settings a build adds are there too): one entry per setting the unit's own
Global Settings menu shows, in menu order, with its ID, page, name, type, range, default and the text of each value of a list.

Nothing is read from tables copied by hand: the image's own menu functions are run offline (unicorn, Cortex-M4 Thumb) on Entry 0
as the image maps it, and their answers are what is written:
  the slot lookup   (view, slot) -> setting ID, by the view's category and page     which settings a page shows, in order
  the limits        the main store's limits code, HXtra's limits getter for a virtual ID
  the long label    (ID, dst, length) -> 'Lower line\\nUpper line'
  the value text    (ID, {type, value}, dst, length) -> what the unit prints for that value
A setting of the I/O store (0x96..0xa4) takes its limits at boot from an app parameter of Entry 3, so those are read from there.

Each function runs twice, over RAM filled with two different bytes: an answer that differs, or a run that fails, depends on what
the unit holds at run time and is left out (a wrong label is worse than a number). The addresses come from hxtra's
tools/patch_menu.py (STOMP_MENU: HX Stomp 3.80.0).

JSON: [{id, page, name, type, min, max, default, options, readonly}], where
  type      'bool', 'int', 'float', or 'enum': an int on the wire whose values the unit shows as texts
  options   [{value, label}] for a bool or enum, the label as the unit shows it; a value with no text (a removed choice) is left out
  readonly  true for an HXtra virtual setting (ID >= 0xcc), which the unit does not take over USB
A setting is read with editor command 0x18 {0x76 id} and written with 0x19 {0x76 id, 0x77 value}, the value in the setting's type.

unicorn is taken from the Python running this, else the script runs itself again under HXTRA_CHECKOUT/.venv/bin/python.
core's FirmwareSettings.kt reads one image the same way on the device, with its own Thumb interpreter in place of unicorn: the
two change together (core's FirmwareSettingsRealFilesTest compares them step by step; tools/settings_trace.py writes the steps).

The app ships the output (the owner decided on 2026-12-21 to embed it; NOTICE says what it holds)."""
import json
import os
import struct
import sys

if len(sys.argv) != 4:
    sys.exit(__doc__)
hxtra, image, out = sys.argv[1:4]
try:
    import unicorn
    from unicorn import arm_const as R
except ImportError:
    venv = os.path.join(hxtra, '.venv', 'bin', 'python')
    if os.path.exists(venv) and os.path.realpath(sys.executable) != os.path.realpath(venv) and not os.environ.get('HXPAD_NO_REEXEC'):
        os.execve(venv, [venv, os.path.abspath(__file__), *sys.argv[1:]], {**os.environ, 'HXPAD_NO_REEXEC': '1'})
    sys.exit('settings.py: needs unicorn (pip install unicorn, or make HXTRA_CHECKOUT/.venv with hxtra\'s requirements-dev.txt)')

sys.path[:0] = [hxtra + '/tools', hxtra + '/tools/sharc']
import patch_amp as pa  # noqa: E402
import patch_menu as pm  # noqa: E402
import setting_ids  # noqa: E402

L = pm.STOMP_MENU
LOOKUP = L.sites['lookup'][0] - 2           # (view, slot) -> ID: ldrb r3,[r0,#0xa] (category), then the dispatch patch_menu hooks
LIMITS_INIT = L.limits_high - 0x1c          # (record with the ID at +4): the function holding both limits tbh tables
LIMITS_GET = L.virtual_hooks['limits'][0]   # (ID, record): HXtra's engine answers a virtual ID from its own table
LABEL = L.virtual_hooks['label'][0]         # (ID, dst, length)
TEXT = L.text_fn                            # (ID, {type, -, -, -, value}, dst, length)
IO_FIRST, IO_COUNT, IO_KEYS = 0x96, 15, 0x28e3ec68      # the I/O store's IDs; each one's app parameter (i32 Entry 3 string index, -1 none)
MAIN_LAST = 0x88                            # the main store holds IDs 0..0x88
VIRTUAL_FIRST = setting_ids.VIRTUAL_IDS.start
LABEL_LEN, TEXT_LEN = 0x21, pm.VALUE_LEN    # what the menu asks the label for; the value text's string stride
MAX_OPTIONS = 256                           # an int with more values than this stays a number
TYPES = {1: 'bool', 2: 'int', 3: 'float'}
RAM = (0x28000000, 0x01000000)              # the HX Stomp's SDRAM: Entry 0's data and code, and what the unit keeps at run time
STACK, RETURN, BUF = 0x2f010000, 0x2f100000, 0x2f200000

l6, _ = pa.load_l6ia_from_any(image)
e0 = pa.get_entry_swapped(l6, 0)
segs = pa._parse_e0_segments(e0)


def read(va, n):
    o = pa._e0_vaddr_to_foff(segs, va, n)
    return bytes(e0[o:o + n])


def u32(va):
    return struct.unpack('<I', read(va, 4))[0]


def cstr(b):
    return b.split(b'\0')[0].decode('latin-1')


if read(LOOKUP, 4) != bytes.fromhex('837a') + read(L.sites['lookup'][0], 2) or read(LIMITS_INIT, 4) != bytes.fromhex('43689b2b'):
    sys.exit('settings.py: this image does not have the HX Stomp 3.80.0 Global Settings menu where patch_menu.STOMP_MENU says')


class Machine:
    """Entry 0 mapped as the unit maps it, the rest of RAM filled with one byte; a call leaves no trace for the next one."""

    def __init__(self, fill):
        self.uc = uc = unicorn.Uc(unicorn.UC_ARCH_ARM, unicorn.UC_MODE_THUMB | unicorn.UC_MODE_MCLASS)
        uc.mem_map(*RAM)
        uc.mem_write(RAM[0], bytes([fill]) * RAM[1])
        for _, poff, slen, dst, _ in segs:
            for page in range(dst & ~0xfff, dst + slen, 0x1000):
                if not RAM[0] <= page < RAM[0] + RAM[1]:
                    try:
                        uc.mem_map(page, 0x1000)
                    except unicorn.UcError:     # a page two segments share
                        pass
            uc.mem_write(dst, bytes(e0[poff:poff + slen]))
        for base in (STACK - 0x10000, RETURN, BUF):
            uc.mem_map(base, 0x10000)
        uc.mem_write(RETURN, struct.pack('<H', 0x4770) * 4)
        self.saved = {}
        uc.hook_add(unicorn.UC_HOOK_MEM_WRITE, self.keep)

    def keep(self, uc, access, address, size, value, user):
        for page in {address & ~0xfff, (address + size - 1) & ~0xfff}:
            if RAM[0] <= page < RAM[0] + RAM[1] and page not in self.saved:
                self.saved[page] = bytes(uc.mem_read(page, 0x1000))

    def call(self, fn, *args, buffers=()):
        """r0 of fn(args) as a signed int and the bytes of each of buffers ((address, length)), or None when the run fails."""
        uc = self.uc
        for reg, value in zip((R.UC_ARM_REG_R0, R.UC_ARM_REG_R1, R.UC_ARM_REG_R2, R.UC_ARM_REG_R3), args):
            uc.reg_write(reg, value & 0xffffffff)
        uc.reg_write(R.UC_ARM_REG_SP, STACK - 0x100)
        uc.reg_write(R.UC_ARM_REG_LR, RETURN | 1)
        try:
            uc.emu_start(fn | 1, RETURN, count=500_000)
            ok = uc.reg_read(R.UC_ARM_REG_PC) == RETURN
        except unicorn.UcError:
            ok = False
        result = None
        if ok:
            r0 = uc.reg_read(R.UC_ARM_REG_R0)
            result = (r0 - (1 << 32) if r0 >> 31 else r0, *(bytes(uc.mem_read(a, n)) for a, n in buffers))
        for page, was in self.saved.items():
            uc.mem_write(page, was)
        self.saved.clear()
        return result


machines = [Machine(0x00), Machine(0xa5)]


def run(fn, *args, data=(), buffers=()):
    """The call's result when it is the same over both RAM fills, so nothing the unit holds at run time is in it; else None."""
    results = []
    for m in machines:
        for address, content in data:
            m.uc.mem_write(address, content)
        results.append(m.call(fn, *args, buffers=buffers))
    return results[0] if results[0] is not None and results[0] == results[1] else None


REC, DST, VIEW = BUF, BUF + 0x100, BUF + 0x200


def slot_id(category, page, slot):
    r = run(LOOKUP, VIEW, slot, data=[(VIEW, bytes(10) + bytes([category, page]) + bytes(52))])
    if r is None:
        sys.exit(f'settings.py: the slot lookup failed for category {category} page {page} slot {slot}')
    return r[0]


def label(pid):
    r = run(LABEL, pid, DST, LABEL_LEN, data=[(DST, bytes(64))], buffers=[(DST, LABEL_LEN)])
    return cstr(r[1]) if r and r[0] == 0 else None


def record_limits(rec):
    """(type, default, min, max) words of a 40-byte settings record: {type, value} +8, {type, min} +0x10, {type, max} +0x18."""
    return rec[8], *(struct.unpack_from('<I', rec, o)[0] for o in (0xc, 0x14, 0x1c))


def app_params():
    e3 = pa.parse_entry3_full(pa.get_entry_swapped(l6, 3))
    return e3['strings'], {p['name']: p for p in e3['models'][0]['params']}


def limits(pid):
    """(type, default, min, max), the last three as the unit's 32-bit words, or None."""
    if pid <= MAIN_LAST:
        r = run(LIMITS_INIT, REC, data=[(REC, struct.pack('<II', 0, pid) + bytes(32))], buffers=[(REC, 40)])
    elif pid >= VIRTUAL_FIRST:
        r = run(LIMITS_GET, pid, REC, data=[(REC, bytes(40))], buffers=[(REC, 40)])
    elif IO_FIRST <= pid < IO_FIRST + IO_COUNT:
        key = struct.unpack('<i', read(IO_KEYS + 4 * (pid - IO_FIRST), 4))[0]
        strings, params = app_params()
        p = params.get(strings[key]) if 0 <= key < len(strings) else None
        if p is None:
            return None
        return p['type'], *(struct.unpack('<I', struct.pack('<f', p[k]))[0] for k in ('default', 'min', 'max'))
    else:
        return None
    return record_limits(r[1]) if r and r[0] == 0 else None


def text(pid, kind, word):
    r = run(TEXT, pid, REC, DST, TEXT_LEN, data=[(REC, struct.pack('<II', kind, word)), (DST, bytes(64))], buffers=[(DST, TEXT_LEN)])
    return cstr(r[1]) if r and r[0] == 0 else None


def signed(word):
    return word - (1 << 32) if word >> 31 else word


def as_float(word):
    return round(struct.unpack('<f', struct.pack('<I', word))[0], 4)


def name_of(lab):
    """'Level\\nInput' is shown as 'Input' over 'Level': the name reads top line first."""
    lines = [s.strip() for s in reversed(lab.split('\n')) if s.strip()]
    return ''.join(s if s.endswith('/') else s + ' ' for s in lines).strip()


last = read(L.nav_cmp, 2)
if last[1] != 0x2b:
    sys.exit('settings.py: the category navigation is not `cmp r3,#last` where patch_menu.STOMP_MENU says')
pages, names = (u32(L.arrays[k][1][0]) for k in ('pages', 'names'))
settings, unknown, seen = [], [], set()
for category in range(last[0] + 1):
    title = cstr(read(u32(names + 4 * category), pm.TITLE_LEN))
    for page in range(u32(pages + 4 * category)):
        for slot in range(3):
            pid = slot_id(category, page, slot)
            if pid == pm.EMPTY_SLOT or pid in seen:
                continue
            seen.add(pid)
            lab = label(pid)
            entry = dict(id=pid, page=title, name=name_of(lab) if lab else f'Setting {pid}')
            lim = limits(pid)
            if lim is None or lim[0] not in TYPES:
                unknown.append((pid, entry['name'], 'no limits'))
                entry['type'] = 'int'
            else:
                kind, default, lo, hi = lim
                entry['type'] = TYPES[kind]
                if kind == 3:
                    entry.update(min=as_float(lo), max=as_float(hi), default=as_float(default))
                else:
                    lo, hi, default = signed(lo), signed(hi), signed(default)
                    entry.update(min=lo, max=hi, default=bool(default) if kind == 1 else default)
                    texts = [text(pid, kind, v & 0xffffffff) for v in range(lo, hi + 1)] if 0 < hi - lo < MAX_OPTIONS else [None]
                    if any(t is None for t in texts):
                        unknown.append((pid, entry['name'], 'no value text'))
                    elif texts != [str(v) for v in range(lo, hi + 1)]:      # else a plain number
                        if kind == 2:
                            entry['type'] = 'enum'
                        entry['options'] = [dict(value=bool(v) if kind == 1 else v, label=t)
                                            for v, t in zip(range(lo, hi + 1), texts) if t]
            if pid >= VIRTUAL_FIRST:
                entry['readonly'] = True
            settings.append(entry)

json.dump(settings, open(out, 'w'), separators=(',', ':'), ensure_ascii=False)
with_options = sum('options' in s for s in settings)
print(len(settings), 'settings;', with_options, 'with options,', len(settings) - with_options, 'without;',
      sum(s.get('readonly', False) for s in settings), 'read-only ->', out)
for s in settings:
    if 'options' not in s:
        print('  no options:', s['id'], s['page'], '/', s['name'], s['type'], s.get('min'), s.get('max'))
for pid, name, why in unknown:
    print('  left out:', pid, name, '-', why)
