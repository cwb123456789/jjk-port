#!/usr/bin/env python3
"""Compiles the geometries of the client entities (cubes, bones) and copies their textures.

usage: build_models.py <resource pack root dir> <assets dir (.../assets/jujutsuenhancement)> [client_entities.json]
writes <assets>/bedrock/models/<geometry id>.json and <assets>/textures/bedrock/<path below textures/>.png
"""
import glob
import json
import os
import re
import shutil
import sys

sys.path.insert(0, os.path.dirname(__file__))
src = open(os.path.join(os.path.dirname(__file__), 'build_client_entities.py')).read()
ns = {}
exec(src[src.index('def strip_comments'):src.index('def vec')], {'re': re, 'json': json, 'os': os}, ns)
load = ns['load']


def num(v):
    return round(float(v), 5)


def cube(c, bone_mirror, bone_inflate):
    o = {'o': [num(x) for x in c['origin']], 's': [num(x) for x in c['size']]}
    uv = c.get('uv')
    if isinstance(uv, list):
        o['uv'] = [num(x) for x in uv[:2]]
    elif isinstance(uv, dict):
        f = {}
        for face, d in uv.items():
            if isinstance(d, dict) and 'uv' in d:
                f[face] = [num(x) for x in d['uv']] + [num(x) for x in d.get('uv_size', [0, 0])]
        o['f'] = f
    else:
        o['uv'] = [0, 0]
    inf = c.get('inflate', bone_inflate)
    if inf:
        o['i'] = num(inf)
    mir = c.get('mirror', bone_mirror)
    if mir:
        o['m'] = 1
    if c.get('pivot'):
        o['pv'] = [num(x) for x in c['pivot']]
    if c.get('rotation') and any(c['rotation']):
        o['r'] = [num(x) for x in c['rotation']]
    return o


def model(bs, tw, th):
    bones = []
    for b in bs:
        name = b.get('name')
        if not name:
            continue
        bo = {'n': name}
        if b.get('parent'):
            bo['p'] = b['parent']
        if b.get('pivot'):
            bo['pv'] = [num(x) for x in b['pivot']]
        if b.get('rotation') and any(b['rotation']):
            bo['r'] = [num(x) for x in b['rotation']]
        if b.get('neverRender'):
            bo['hide'] = 1
        cubes = [cube(c, b.get('mirror', False), b.get('inflate', 0)) for c in b.get('cubes', []) if 'origin' in c and 'size' in c]
        if cubes:
            bo['c'] = cubes
        bones.append(bo)
    return {'tw': tw, 'th': th, 'b': bones}


def main():
    rp, assets = sys.argv[1], sys.argv[2]
    cl = json.load(open(sys.argv[3] if len(sys.argv) > 3 else os.path.join(assets, 'bedrock', 'client_entities.json')))
    want = {g for c in cl.values() for g in c['geos']}
    out = os.path.join(assets, 'bedrock', 'models')
    os.makedirs(out, exist_ok=True)
    done = {}
    for f in glob.glob(os.path.join(rp, '**', '*.json'), recursive=True):
        try:
            if os.path.getsize(f) > 12_000_000:
                continue
            raw = open(f, encoding='utf-8-sig').read()
            if 'minecraft:geometry' not in raw and '"geometry.' not in raw:
                continue
            if not any(('"' + g + '"') in raw or ('"' + g + ':') in raw for g in want):
                continue
            d = load(f)
        except Exception:
            continue
        if not isinstance(d, dict):
            continue
        if isinstance(d.get('minecraft:geometry'), list):
            for g in d['minecraft:geometry']:
                desc = g.get('description', {})
                gid = desc.get('identifier')
                if gid in want and g.get('bones'):
                    done[gid] = model(g['bones'], desc.get('texture_width', 64), desc.get('texture_height', 64))
        for k, v in d.items():
            if k.startswith('geometry.') and isinstance(v, dict) and k.split(':')[0] in want:
                done[k.split(':')[0]] = model(v.get('bones', []), v.get('texturewidth', 64), v.get('textureheight', 64))
    for gid, m in done.items():
        json.dump(m, open(os.path.join(out, gid + '.json'), 'w'), separators=(',', ':'))
    print(len(done), 'models; missing:', sorted(want - set(done)))
    # textures
    files = {}
    for f in glob.glob(os.path.join(rp, '*', '**', '*'), recursive=True):
        if f.lower().endswith(('.png', '.tga')):
            parts = os.path.relpath(f, rp).split(os.sep)[1:]
            base = os.path.splitext('/'.join(parts))[0]
            files.setdefault('textures/' + base, f)
            if base.startswith('textures/'):
                files.setdefault(base, f)
    tex = {t for c in cl.values() for t in c.get('tex', {}).values()}
    miss = []
    n = 0
    for t in sorted(tex):
        f = files.get(t)
        if not f:
            miss.append(t)
            continue
        dst = os.path.join(assets, 'textures', 'bedrock', t[len('textures/'):] + '.png')
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        if f.lower().endswith('.png'):
            shutil.copyfile(f, dst)
        else:
            from PIL import Image
            Image.open(f).save(dst)
        n += 1
    print(n, 'textures; missing:', miss)


if __name__ == '__main__':
    main()
