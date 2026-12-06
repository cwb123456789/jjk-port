#!/usr/bin/env python3
"""Bedrock spawn_rules/*.json -> bedrock/spawn_rules.json (read by bfn/NaturalSpawns).

usage: build_spawns.py <JujutsuAwa behaviour pack dir> <resources/assets/jujutsuenhancement>
One entry per mob id with its list of alternative conditions (Bedrock tests the array in order). Files that are not valid JSON
(azureflames_curse, centipede_curse miss a comma) fail to load in Bedrock too and are skipped.
"""
import glob
import json
import os
import re
import sys


def main(bp, dst):
    mobs = {}
    for f in sorted(glob.glob(os.path.join(bp, 'spawn_rules', '*.json'))):
        try:
            d = json.load(open(f, encoding='utf-8-sig'))
        except Exception as e:
            print('skipped (invalid json):', os.path.basename(f))
            continue
        s = d['minecraft:spawn_rules']
        mid = s['description']['identifier']
        pop = s['description'].get('population_control', 'monster')
        for c in s['conditions']:
            g = {k.replace('minecraft:', ''): v for k, v in c.items()}
            br = g.get('brightness_filter', {})
            herd = g.get('herd', {})
            biome = 'monster'
            bf = g.get('biome_filter')
            if bf:
                biome = json.dumps(bf)
                m = re.search(r'"value": "([a-z_]+)"', biome)
                biome = m.group(1) if m else 'monster'
            mobs.setdefault(mid, {'id': mid, 'pop': pop, 'conds': []})['conds'].append({
                'surface': 'spawns_on_surface' in g,
                'underground': 'spawns_underground' in g,
                'underwater': 'spawns_underwater' in g,
                'min': br.get('min', 0), 'max': br.get('max', 15),
                'weight': g.get('weight', {}).get('default', 1),
                'herdMin': herd.get('min_size', 1), 'herdMax': herd.get('max_size', herd.get('min_size', 1)),
                'biome': biome})
    out = os.path.join(dst, 'bedrock', 'spawn_rules.json')
    json.dump(list(mobs.values()), open(out, 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    print('mobs:', len(mobs), '->', out)


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
