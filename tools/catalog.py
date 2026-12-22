#!/usr/bin/env python3
"""catalog.py HXTRA_CHECKOUT FIRMWARE.hxf OUT.json - the model catalog the app shows names and knobs from, read from the
firmware image the unit runs (so the knobs a build adds are there too): for each model a block may hold, its preset ID, names,
category and its knobs in the order a preset keeps their values, with type, range and default.

The app ships the output (the owner decided on 2026-12-21 to embed it)."""
import json
import struct
import sys

hxtra, image, out = sys.argv[1:4]
sys.path[:0] = [hxtra + '/tools', hxtra + '/tools/sharc']
import patch_amp as pa  # noqa: E402

l6, _ = pa.load_l6ia_from_any(image)
e3 = pa.parse_entry3_full(pa.get_entry_swapped(l6, 3))
by_name = {m['words'][2]: m for m in e3['models']}
e0 = pa.get_entry_swapped(l6, 0)
segs = pa._parse_e0_segments(e0)
A = pa.e0_device(segs)


def read(va, n):
    o = pa._e0_vaddr_to_foff(segs, va, n)
    return e0[o:o + n]


def as_int(f):
    return struct.unpack('<i', struct.pack('<f', f))[0]


base = struct.unpack('<I', read(A.TAB1_BASE_PTRS[0], 4))[0]
_, count = pa._decode_thumb_movw(read(A.TAB1_CNT_INSN, 4))
models = {}
for k in range(count):
    name_idx, pid, _, cost = struct.unpack('<IHHI', read(base + 12 * k, 12))
    m = by_name.get(name_idx)
    if m is None:
        continue
    knobs = []
    for p in sorted(m['params'], key=lambda p: p['slot']):
        kind = {1: 'bool', 2: 'int'}.get(p['type'], 'float')
        conv = as_int if kind == 'int' else (lambda v: bool(v)) if kind == 'bool' else float
        # id: the knob's own name in the firmware, the one a preset file of HX Edit (.hlx) calls it by
        knobs.append(dict(id=p['name'], name=p.get('displayName') or p['name'], type=kind, min=conv(p['min']) if kind != 'bool' else 0,
                          max=conv(p['max']) if kind != 'bool' else 1, default=conv(p['default']),
                          display=(p.get('meta') or {}).get('displayType', '')))
    meta = m.get('meta') or {}
    models[pid] = dict(symbol=m['name'], name=m.get('displayName') or m['name'], category=meta.get('category', ''),
                       sub=meta.get('subcategory', ''), cost=cost, knobs=knobs)
json.dump(models, open(out, 'w'), separators=(',', ':'), sort_keys=True)
print(len(models), 'models;', sum(len(m['knobs']) for m in models.values()), 'knobs ->', out)
for pid in (141, 123, 555):
    if pid in models:
        print(pid, models[pid]['name'], models[pid]['category'], [(k['name'], k['type']) for k in models[pid]['knobs']])
