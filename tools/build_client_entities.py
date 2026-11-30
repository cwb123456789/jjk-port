#!/usr/bin/env python3
"""Compiles the resource pack's client entities and the skeletons (bones + locators) of their geometries.

usage: build_client_entities.py <rp root dir> <out dir>
writes <out>/client_entities.json  {id: {geo, particles{short:id}, sounds{short:event}, animate[names], anims{short:full}, tex}}
       <out>/rigs.json             {geometry id: {bone: {p parent, pv pivot, r rest rotation, l {locator: [x,y,z]}}}}
"""
import glob
import json
import os
import re
import sys


def strip_comments(t):
    out = []
    i = 0
    n = len(t)
    in_s = False
    while i < n:
        c = t[i]
        if in_s:
            out.append(c)
            if c == '\\':
                out.append(t[i + 1])
                i += 1
            elif c == '"':
                in_s = False
        elif c == '"':
            in_s = True
            out.append(c)
        elif c == '/' and i + 1 < n and t[i + 1] == '/':
            while i < n and t[i] != '\n':
                i += 1
            continue
        elif c == '/' and i + 1 < n and t[i + 1] == '*':
            i = t.index('*/', i + 2) + 1
        else:
            out.append(c)
        i += 1
    s = ''.join(out)
    return re.sub(r',(\s*[}\]])', r'\1', s)


def load(f):
    t = open(f, encoding='utf-8-sig').read()
    try:
        return json.loads(t)
    except Exception:
        return json.loads(strip_comments(t))


def vec(v):
    if isinstance(v, list) and len(v) >= 3 and all(isinstance(x, (int, float)) for x in v[:3]):
        return [float(x) for x in v[:3]]
    return None


def bones_of(bs):
    out = {}
    for b in bs:
        name = b.get('name')
        if not name:
            continue
        o = {}
        if b.get('parent'):
            o['p'] = b['parent']
        pv = vec(b.get('pivot'))
        if pv and any(pv):
            o['pv'] = pv
        r = vec(b.get('rotation'))
        if r and any(r):
            o['r'] = r
        loc = {}
        for ln, lv in (b.get('locators') or {}).items():
            if isinstance(lv, dict):
                lv = lv.get('offset')
            v = vec(lv)
            if v is not None:
                loc[ln] = v
        if loc:
            o['l'] = loc
        out[name] = o
    return out


def main():
    rp, out = sys.argv[1], sys.argv[2]
    rigs = {}
    for f in glob.glob(os.path.join(rp, '**', '*.json'), recursive=True):
        try:
            if os.path.getsize(f) > 8_000_000:
                continue
            raw = open(f, encoding='utf-8-sig').read()
            if 'minecraft:geometry' not in raw and '"geometry.' not in raw:
                continue
            d = load(f)
        except Exception:
            continue
        if not isinstance(d, dict):
            continue
        if isinstance(d.get('minecraft:geometry'), list):
            for g in d['minecraft:geometry']:
                gid = g.get('description', {}).get('identifier')
                if gid:
                    rigs[gid] = bones_of(g.get('bones', []))
        for k, v in d.items():
            if k.startswith('geometry.') and isinstance(v, dict):
                gid = k.split(':')[0]
                rigs[gid] = bones_of(v.get('bones', []))
    cl = {}
    for f in glob.glob(os.path.join(rp, '**', '*.json'), recursive=True):
        try:
            t = open(f, encoding='utf-8-sig').read()
        except Exception:
            continue
        if 'minecraft:client_entity' not in t:
            continue
        try:
            d = json.loads(t)
        except Exception:
            try:
                d = json.loads(strip_comments(t))
            except Exception:
                continue
        e = d['minecraft:client_entity']['description']
        geo = (e.get('geometry') or {}).get('default')
        animate = []
        for a in (e.get('scripts') or {}).get('animate', []):
            if isinstance(a, str):
                animate.append(a)
        anims = e.get('animations') or {}
        cl[e['identifier']] = {
            'geo': geo,
            'geos': sorted({v for v in (e.get('geometry') or {}).values() if isinstance(v, str)}),
            'particles': e.get('particle_effects') or {},
            'sounds': e.get('sound_effects') or {},
            'animate': animate,
            'anims': {k: v for k, v in anims.items() if isinstance(v, str)},
            'tex': {k: v for k, v in (e.get('textures') or {}).items() if isinstance(v, str)},
            'mat': {k: v for k, v in (e.get('materials') or {}).items() if isinstance(v, str)},
            'geomap': {k: v for k, v in (e.get('geometry') or {}).items() if isinstance(v, str)},
            'rc': [r if isinstance(r, str) else list(r.keys())[0] for r in e.get('render_controllers', [])],
        }
    rcs = {}
    wanted = {r for c in cl.values() for r in c['rc']}
    for f in glob.glob(os.path.join(rp, '**', '*.json'), recursive=True):
        if os.sep + 'render_controllers' + os.sep not in f:
            continue
        try:
            d = load(f)
        except Exception:
            continue
        for k, v in (d.get('render_controllers') or {}).items():
            if k in wanted and isinstance(v, dict):
                rcs[k] = {x: v[x] for x in ('geometry', 'materials', 'textures', 'arrays', 'ignore_lighting', 'part_visibility') if x in v}
    json.dump(rcs, open(os.path.join(out, 'render_controllers.json'), 'w'), separators=(',', ':'))
    used = {g for c in cl.values() for g in c['geos']}
    for c in cl.values():
        pass
    rigs = {k: v for k, v in rigs.items() if k in used or any(b.get('l') for b in v.values())}
    json.dump(cl, open(os.path.join(out, 'client_entities.json'), 'w'), separators=(',', ':'), ensure_ascii=False)
    json.dump(rigs, open(os.path.join(out, 'rigs.json'), 'w'), separators=(',', ':'))
    print(len(cl), 'client entities,', len(rigs), 'rigs')


main()
