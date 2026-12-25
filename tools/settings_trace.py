#!/usr/bin/env python3
"""settings_trace.py HXTRA_CHECKOUT FIRMWARE.hxf OUT.json OUT.trace - settings.py run as it is, with every instruction unicorn
runs written down, for core's FirmwareSettingsRealFilesTest to hold its own interpreter against, instruction by instruction.
OUT.trace: per instruction, before it runs, 17 little-endian words: pc, r0..r12, sp, lr, the APSR's N Z C V (bits 31..28).
An instruction an IT block skips is not written. Needs HXtra's Python (unicorn)."""
import os
import runpy
import struct
import sys

import unicorn
from unicorn import arm_const as R

hxtra, image, out, trace = sys.argv[1:5]
registers = [R.UC_ARM_REG_PC] + [getattr(R, f'UC_ARM_REG_R{i}') for i in range(13)] + [R.UC_ARM_REG_SP, R.UC_ARM_REG_LR, R.UC_ARM_REG_APSR]
log = open(trace, 'wb')


def code(uc, address, size, user):
    values = [uc.reg_read(r) for r in registers]
    values[-1] &= 0xf0000000
    log.write(struct.pack('<17I', *values))


Plain = unicorn.Uc


def watched(*args):
    uc = Plain(*args)
    uc.hook_add(unicorn.UC_HOOK_CODE, code)
    return uc


unicorn.Uc = watched
os.environ['HXPAD_NO_REEXEC'] = '1'
script = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'settings.py')
sys.argv = [script, hxtra, image, out]
runpy.run_path(script, run_name='__main__')
log.close()
