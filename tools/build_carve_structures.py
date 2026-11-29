#!/usr/bin/env python3
"""bedrock/structures/<name>.air: the "carve" structures of the behaviour pack (palette only air / structure_block, e.g. the sphere holes loaded by
`structure load sphere2`): int32 BE sx, sy, sz, then a bitset (bit i set = the structure puts AIR there; unset = structure_void, untouched), index = (x*sy+y)*sz+z.
usage: build_carve_structures.py <JujutsuAwa behaviour pack dir> <resources/assets/jujutsuenhancement>"""
import glob
import os
import struct
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import nbtle


def main(bp, dst):
    out = os.path.join(dst, 'bedrock', 'structures')
    os.makedirs(out, exist_ok=True)
    n = 0
    for p in sorted(glob.glob(os.path.join(bp, 'structures', '*.mcstructure'))):
        d = nbtle.parse(open(p, 'rb').read())
        pl = d['structure']['palette']
        if 'default' not in pl:
            continue
        pal = [x['name'] for x in pl['default']['block_palette']]
        if not pal or not set(pal) <= {'minecraft:air', 'minecraft:structure_block', 'minecraft:structure_void'}:
            continue
        sx, sy, sz = d['size']
        if sx * sy * sz <= 1:
            continue
        idx = d['structure']['block_indices'][0]
        air = {i for i, nm in enumerate(pal) if nm == 'minecraft:air'}
        bits = bytearray((len(idx) + 7) // 8)
        for i, v in enumerate(idx):
            if v in air:
                bits[i >> 3] |= 1 << (i & 7)
        name = os.path.basename(p)[:-len('.mcstructure')]
        with open(os.path.join(out, name + '.air'), 'wb') as f:
            f.write(struct.pack('>iii', sx, sy, sz) + bytes(bits))
        n += 1
        print(name, sx, sy, sz)
    print(n, 'carve structures')


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
