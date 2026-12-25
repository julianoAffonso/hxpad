#!/usr/bin/env python3
"""thumb_oracle.py CASES RESULTS - what unicorn (Cortex-M, Thumb) does with the instructions core's ThumbOracleTest made up.

CASES, per case, little-endian: steps (0: run to the end of the code), length of the code in halfwords, 10 halfwords of code,
r0..r12, sp, lr, the APSR's N Z C V (bits 31..28).
RESULTS, per case: 1 when the run went through (else 0, and zeros), pc, r0..r12, sp, lr, N Z C V, CRC-32 of the data window.
The layout of memory is ThumbOracleTest's. Needs unicorn (HXtra's Python has it)."""
import struct
import sys
import zlib

import unicorn
from unicorn import arm_const as R

CODE, CODE_AT, DATA = 0x28000000, 0x28004000, 0x20000000
CASE = struct.Struct('<2I10H16I')
REGS = [getattr(R, f'UC_ARM_REG_R{i}') for i in range(13)] + [R.UC_ARM_REG_SP, R.UC_ARM_REG_LR]


def pattern(n):
    return bytes((i * 7 + (i >> 8) * 13 + 3) & 0xff for i in range(n))


code, data = pattern(0x10000), pattern(0x1000)


def machine():
    uc = unicorn.Uc(unicorn.UC_ARCH_ARM, unicorn.UC_MODE_THUMB | unicorn.UC_MODE_MCLASS)
    uc.mem_map(CODE, len(code))
    uc.mem_write(CODE, code)
    uc.mem_map(DATA, len(data))
    return uc


uc = machine()
with open(sys.argv[1], 'rb') as cases, open(sys.argv[2], 'wb') as results:
    while record := cases.read(CASE.size):
        v = CASE.unpack(record)
        steps, length, halves, regs, flags = v[0], v[1], v[2:12], v[12:27], v[27]
        uc.mem_write(DATA, data)
        uc.mem_write(CODE_AT, struct.pack('<10H', *halves))
        uc.ctl_remove_cache(CODE_AT, CODE_AT + 24)
        for reg, value in zip(REGS, regs):
            uc.reg_write(reg, value)
        uc.reg_write(R.UC_ARM_REG_APSR, flags)
        try:
            uc.emu_start(CODE_AT | 1, CODE_AT + 2 * length if steps == 0 else 0, count=steps)
            after = [uc.reg_read(r) for r in [R.UC_ARM_REG_PC] + REGS]
            results.write(struct.pack('<19I', 1, *after, uc.reg_read(R.UC_ARM_REG_APSR) & 0xf0000000,
                                      zlib.crc32(bytes(uc.mem_read(DATA, len(data))))))
            uc.mem_write(CODE_AT, code[CODE_AT - CODE:CODE_AT - CODE + 24])
        except unicorn.UcError:
            results.write(bytes(19 * 4))
            uc = machine()      # a failed run may leave an IT block open
