#!/usr/bin/env python3
"""Bedrock worldgen/structure_sets + structures + template_pools -> bedrock/worldgen.json (read by bfn/WorldGen).
usage: build_worldgen.py <BP dir>
Every set of the add-on places one single-piece jigsaw structure (a building of bedrock_structures/) with random_spread."""
import glob, json, os, re, sys
bp = sys.argv[1]
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src/main/resources/assets/jujutsuenhancement')


def load(f):
    t = open(f, encoding='utf-8-sig').read()
    t = re.sub(r'(?m)^\s*//.*$', '', t)
    t = re.sub(r',(\s*[}\]])', r'\1', t)
    return json.loads(t)


pools = {}
for f in glob.glob(os.path.join(bp, 'worldgen', 'template_pools', '*.json')):
    d = load(f)['minecraft:template_pool']
    pools[d.get('description', {}).get('identifier', os.path.basename(f)[:-5]).split(':')[-1]] = d
    pools.setdefault(os.path.basename(f)[:-5], d)


def no_ocean(x):
    """does the biome filter exclude oceans (a test has_biome_tag != ocean)"""
    if isinstance(x, dict):
        if x.get('value') == 'ocean' and x.get('operator') == '!=':
            return True
        return any(no_ocean(v) for v in x.values())
    if isinstance(x, list):
        return any(no_ocean(v) for v in x)
    return False


out = []
for f in sorted(glob.glob(os.path.join(bp, 'worldgen', 'structure_sets', '*.json'))):
    ss = load(f)['minecraft:structure_set']
    pl = ss['placement']
    if pl.get('type') != 'minecraft:random_spread':
        continue
    for s in ss['structures']:
        name = s['structure'].split(':')[-1]
        sf = os.path.join(bp, 'worldgen', 'structures', name + '.json')
        if not os.path.exists(sf):
            continue
        st = load(sf)['minecraft:jigsaw']
        pool = pools[st['start_pool'].split(':')[-1]]
        loc = pool['elements'][0]['element']['location'].split(':')[-1]
        sh = st.get('start_height', {}).get('value', {})
        y = sh.get('absolute', 0) if isinstance(sh, dict) else 0
        out.append({
            'id': name, 'structure': loc, 'spacing': pl['spacing'], 'separation': pl['separation'], 'salt': pl['salt'],
            'surface': st.get('heightmap_projection') == 'world_surface',   # false: y is absolute
            'y': y, 'ocean': not no_ocean(st.get('biome_filters')),
        })
json.dump(out, open(os.path.join(root, 'bedrock/worldgen.json'), 'w'), separators=(',', ':'))
print(len(out), 'structure sets')
