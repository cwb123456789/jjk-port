#!/usr/bin/env python3
"""Spawn eggs of the Bedrock creatures (is_spawnable entities of the behaviour pack): bedrock/eggs.json, item models, lang keys.
usage: build_bfn_eggs.py <BP dir> <resource pack dir>"""
import glob, json, os, re, sys
bp, rp = sys.argv[1], sys.argv[2]
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src/main/resources/assets/jujutsuenhancement')
SKIP = {'ds:flyhead'}   # the Java flyhead keeps its own egg


def strip(t):
    return re.sub(r',(\s*[}\]])', r'\1', re.sub(r'(?m)^\s*//.*$', '', t))


def load(f):
    t = open(f, encoding='utf-8-sig').read()
    try:
        return json.loads(t)
    except Exception:
        return json.loads(strip(t))


def lang(path):
    r = {}
    for l in open(path, encoding='utf-8-sig'):
        l = l.rstrip('\n')
        if '=' in l and not l.startswith('#'):
            k, v = l.split('=', 1)
            r[k.strip()] = v.split('\t#')[0].rstrip()
    return r


colors = {}
for f in glob.glob(os.path.join(rp, 'entity', '**', '*.json'), recursive=True):
    try:
        ce = load(f).get('minecraft:client_entity')
    except Exception:
        continue
    if not ce:
        continue
    de = ce['description']
    if 'spawn_egg' in de:
        colors[de['identifier']] = de['spawn_egg']


def hexc(s, dflt):
    try:
        return int(s.lstrip('#')[-6:], 16)
    except Exception:
        return dflt


eggs = []
for f in sorted(glob.glob(os.path.join(bp, 'entities', '**', '*.json'), recursive=True)):
    try:
        d = load(f)['minecraft:entity']['description']
    except Exception:
        continue
    i = d['identifier']
    if not d.get('is_spawnable') or not i.startswith('ds:') or i in SKIP:
        continue
    c = colors.get(i, {})
    eggs.append({'id': i, 'slug': i[3:], 'base': hexc(c.get('base_color', ''), 0xFFFFFF), 'overlay': hexc(c.get('overlay_color', ''), 0x888888)})
names = lang(os.path.join(rp, 'texts', 'zh_CN.lang'))
eggs = [e for e in eggs if 'item.spawn_egg.entity.%s.name' % e['id'] in names]   # an egg without a name is no egg of the addon
# the exporter cannot always read these client entities: beru_curse has the colours of its client entity; the five others use their own item icon
FIX = {'ds:beru_curse': {'base': 0x0e151c, 'overlay': 0x9d1b30}}
TEXTURE_EGGS = {'curse_warder_v1', 'curse_warder_v2', 'curse_warder_v3', 'curse_warder_v4', 'mysterious_artifact'}   # textures/item/<slug>_spawn_egg.png (the RP's items/<slug>.png, 16x16)
for e in eggs:
    e.update(FIX.get(e['id'], {}))
    if e['slug'] in TEXTURE_EGGS: e['texture'] = True
seen = set()
eggs = [e for e in eggs if not (e['id'] in seen or seen.add(e['id']))]
json.dump(eggs, open(os.path.join(root, 'bedrock/eggs.json'), 'w'), separators=(',', ':'))
os.makedirs(os.path.join(root, 'models/item'), exist_ok=True)
for e in eggs:
    model = {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'jujutsuenhancement:item/%s_spawn_egg' % e['slug']}} if e.get('texture') else {'parent': 'minecraft:item/template_spawn_egg'}
    json.dump(model, open(os.path.join(root, 'models/item/%s_spawn_egg.json' % e['slug']), 'w'))
for lf, src in (('zh_cn.json', 'zh_CN.lang'), ('en_us.json', 'en_US.lang')):
    L = lang(os.path.join(rp, 'texts', src))
    p = os.path.join(root, 'lang', lf)
    cur = json.load(open(p, encoding='utf-8'))
    n = 0
    for e in eggs:
        k = 'item.jujutsuenhancement.%s_spawn_egg' % e['slug']
        v = L.get('item.spawn_egg.entity.%s.name' % e['id'])
        if v:
            cur[k] = v
            n += 1
    json.dump(cur, open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
    print(lf, n, 'names')
print(len(eggs), 'eggs')
