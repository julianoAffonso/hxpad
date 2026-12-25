#!/usr/bin/env python3
"""catalog.py HXTRA_CHECKOUT FIRMWARE.hxf OUT.json [MORE.hxf...] - the model catalog the app shows names and knobs from, read from the
firmware image the unit runs (so the knobs a build adds are there too): for each model a block may hold, its preset ID, names,
category and its knobs in the order a preset keeps their values, with type, range, default and, for a value that is a choice,
the name of each of its values.

No one build holds every feature of HXtra (they do not all fit beside the capture player), so the catalog of a customised
firmware is made of several images: the first one's models, then from each MORE image the models the ones before lack, the
capture player where it takes another model's number, and a model's knobs where that image has more of them (merge()).
core's FirmwareCatalog.kt reads one image the same way on the device: the two change together.

The app ships the output (the owner decided on 2026-12-21 to embed it)."""
import json
import struct
import sys


def as_int(f):
    return struct.unpack('<i', struct.pack('<f', f))[0]


def knob_name(p):
    """What a knob is called: its displayName; without one its key, as the unit shows it. A model added to the firmware keeps a
    name of several words in displayNameShort alone, its key being the same name with the spaces out ("Octave -1" under the
    key "Octave-1"): then the short name is the name. A stock short name is the key cut to the seven characters of the unit's
    screen ("Psition" for "Position"), and is not."""
    key, short = p['name'], p.get('displayNameShort') or ''
    if p.get('displayName'):
        return p['displayName']
    return short if short != key and short.replace(' ', '') == key else key


def value_labels(p, kind, lo, hi):
    """The names of a choice's values, by the value a preset keeps: the parameter's meta has one text a value ('0': 'Fuzz 1',
    '1': 'Fuzz 2'; for an on/off 'false' and 'true'). Only the values the knob can take: some records name more."""
    meta = p.get('meta') or {}
    if kind == 'bool':
        named = {0: meta.get('false'), 1: meta.get('true')}
        return {str(v): t for v, t in named.items() if t} if all(named.values()) else {}
    if kind != 'int':
        return {}
    out = {}
    for key, text in meta.items():
        if isinstance(key, str) and key.lstrip('-').isdigit() and isinstance(text, str) and text and lo <= int(key) <= hi:
            out[str(int(key))] = text
    return out


def knob(p):
    kind = {1: 'bool', 2: 'int'}.get(p['type'], 'float')
    conv = as_int if kind == 'int' else (lambda v: bool(v)) if kind == 'bool' else float
    lo, hi = (0, 1) if kind == 'bool' else (conv(p['min']), conv(p['max']))
    # id: the knob's own name in the firmware, the one a preset file of HX Edit (.hlx) calls it by
    k = dict(id=p['name'], name=knob_name(p), type=kind, min=lo, max=hi, default=conv(p['default']),
             display=(p.get('meta') or {}).get('displayType', ''))
    labels = value_labels(p, kind, lo, hi)
    if labels:
        k['labels'] = labels
    return k


def placed(stock, custom):
    """Where a build's knobs sit in a model's list: after Line 6's own, or before its last one where that is a parameter the
    unit hides (Bronze Master's Smart). None when the longer list is not the shorter with knobs put in at one of the two."""
    if len(custom) < len(stock):
        return None
    if custom[:len(stock)] == stock:
        return len(stock)
    if stock and custom[:len(stock) - 1] == stock[:-1] and custom[-1] == stock[-1]:
        return len(stock) - 1
    return None


def merge(models, more):
    """`models` with what the image `more` has beyond it; an image that disagrees in any other way is an error."""
    for pid, m in more.items():
        have = models.get(pid)
        if have is None:
            models[pid] = m
        elif have['symbol'] != m['symbol']:
            if 'NAM' not in have['symbol'] + m['symbol']:
                sys.exit(f"model {pid}: {have['symbol']} in one image, {m['symbol']} in another")
            if 'NAM' in m['symbol']:
                models[pid] = m
        else:
            a, b = [k['id'] for k in have['knobs']], [k['id'] for k in m['knobs']]
            if a != b:
                if placed(a, b) is not None:
                    models[pid] = dict(m, cost=have['cost'])
                elif placed(b, a) is None:
                    sys.exit(f"model {pid} {m['symbol']}: knobs {a} in one image, {b} in another")
    return models


def read(hxtra, image):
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

    base = struct.unpack('<I', read(A.TAB1_BASE_PTRS[0], 4))[0]
    _, count = pa._decode_thumb_movw(read(A.TAB1_CNT_INSN, 4))
    models = {}
    for k in range(count):
        name_idx, pid, _, cost = struct.unpack('<IHHI', read(base + 12 * k, 12))
        m = by_name.get(name_idx)
        if m is None:
            continue
        meta = m.get('meta') or {}
        models[pid] = dict(symbol=m['name'], name=m.get('displayName') or m['name'], category=meta.get('category', ''),
                           sub=meta.get('subcategory', ''), cost=cost, knobs=[knob(p) for p in sorted(m['params'], key=lambda p: p['slot'])])
    return models


def main(hxtra, image, out, *more):
    models = read(hxtra, image)
    for other in more:
        merge(models, read(hxtra, other))
    json.dump(models, open(out, 'w'), separators=(',', ':'), sort_keys=True)
    knobs = [k for m in models.values() for k in m['knobs']]
    print(len(models), 'models;', len(knobs), 'knobs;', sum('labels' in k for k in knobs), 'with value names ->', out)
    for pid in (141, 123, 555):
        if pid in models:
            print(pid, models[pid]['name'], models[pid]['category'], [(k['name'], k['type']) for k in models[pid]['knobs']])


if __name__ == '__main__':
    main(*sys.argv[1:])
