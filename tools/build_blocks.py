#!/usr/bin/env python3
"""The blocks of the Bedrock behavior pack: bedrock/blocks.json, textures/block/<id>.png, geometry models, loot tables and names.

usage: build_blocks.py <scratchpad with rp*/ ba/ n845/> <resources/assets/jujutsuenhancement> <resources/data/jujutsuenhancement>

One row per block (files of blocks/*.json, a "- Copy" file is a block of its own when its identifier is not taken):
  id, name key, destroy time (seconds_to_destroy / 1.5 = Java hardness), explosion resistance, light emission, light dampening,
  collision box (pixels, centred like Bedrock: origin x/z -8..), geometry (null = full cube), render method, texture,
  tags, loot table, directional (cardinal_direction trait), unbreakable.
The geometries are compiled by tools/build_models.py into bedrock/models/<geometry>.json (drawn by the block entity renderer).
Loot tables (loot_tables/blocks/*.json, Bedrock format) become Java block loot tables.
"""
import glob
import json
import os
import re
import shutil
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build_armor_assets as B
import build_models as M


def load(path):
    s = open(path, encoding='utf-8-sig').read()
    s = re.sub(r'/\*.*?\*/', '', s, flags=re.S)
    s = '\n'.join(l for l in s.split('\n') if not l.lstrip().startswith('//'))
    return json.loads(s)


def lang(path):
    out = {}
    for line in open(path, encoding='utf-8-sig'):
        line = line.rstrip('\n')
        if line.startswith('tile.ds:') and '.name=' in line:
            k, v = line.split('=', 1)
            out[k[len('tile.ds:'):-len('.name')]] = v.split('\t#')[0].rstrip()
    return out


def terrain(src):
    out = {}
    for pack in ('rpnew/2e5ccfa5-__', 'rp8/textures', 'rp4/textures', 'rp1/textures'):
        f = os.path.join(src, pack, 'terrain_texture.json')
        if os.path.exists(f):
            for k, v in load(f)['texture_data'].items():
                t = v['textures']
                t = t[0] if isinstance(t, list) else t
                out.setdefault(k, t if isinstance(t, str) else t.get('path'))
    return out


def geometry(src, gid):
    return B.geometry(src, gid)[1]


def compile_geometry(g):
    d = g['description']
    return M.model(g['bones'], d.get('texture_width', 64), d.get('texture_height', 64))


def loot(path, items):
    """Bedrock loot table -> Java block loot table; entries of items the mod does not have are dropped (and reported)"""
    d = load(path)
    pools = []
    for p in d['pools']:
        r = p.get('rolls', 1)
        rolls = r if isinstance(r, int) else {'type': 'minecraft:uniform', 'min': r['min'], 'max': r['max']}
        entries = []
        for e in p['entries']:
            name = e['name']
            if name.startswith('ds:'):
                if name[3:] not in items:
                    print('  loot: unknown item', name, os.path.basename(path))
                    continue
                name = 'jujutsuenhancement:' + name[3:]
            funcs = []
            cnt = e.get('count')
            for f in e.get('functions', []):
                if f['function'] == 'set_count':
                    cnt = f['count']
            if isinstance(cnt, dict) and cnt['min'] != cnt['max']:
                funcs.append({'function': 'minecraft:set_count', 'count': {'type': 'minecraft:uniform', 'min': cnt['min'], 'max': cnt['max']}})
            elif cnt is not None:
                v = cnt['max'] if isinstance(cnt, dict) else cnt
                if v != 1:
                    funcs.append({'function': 'minecraft:set_count', 'count': v})
            row = {'type': 'minecraft:item', 'name': name, 'weight': e.get('weight', 1)}
            if funcs:
                row['functions'] = funcs
            entries.append(row)
        if entries:
            pools.append({'rolls': rolls, 'entries': entries})
    return {'type': 'minecraft:block', 'pools': pools}


BLOCK_DISPLAY = {
    'gui': {'rotation': [30, 225, 0], 'translation': [0, 0, 0], 'scale': [0.625, 0.625, 0.625]},
    'ground': {'rotation': [0, 0, 0], 'translation': [0, 3, 0], 'scale': [0.25, 0.25, 0.25]},
    'fixed': {'rotation': [0, 0, 0], 'translation': [0, 0, 0], 'scale': [0.5, 0.5, 0.5]},
    'thirdperson_righthand': {'rotation': [75, 45, 0], 'translation': [0, 2.5, 0], 'scale': [0.375, 0.375, 0.375]},
    'firstperson_righthand': {'rotation': [0, 45, 0], 'translation': [0, 0, 0], 'scale': [0.4, 0.4, 0.4]},
    'firstperson_lefthand': {'rotation': [0, 225, 0], 'translation': [0, 0, 0], 'scale': [0.4, 0.4, 0.4]},
}


def write_models(assets, rows):
    """blockstates / block models / item models: a cube block is a plain cube; a block with a geometry has an invisible state
    model (particles only) and is drawn by the block entity renderer, its item by the builtin renderer"""
    for sub in ('blockstates', 'models/block', 'models/item'):
        os.makedirs(os.path.join(assets, sub), exist_ok=True)
    for r in rows:
        i = r['id']
        tex = 'jujutsuenhancement:block/' + i
        if r['geo']:
            block = {'textures': {'particle': tex}}
            item = {'parent': 'minecraft:builtin/entity', 'display': BLOCK_DISPLAY}
        else:
            block = {'parent': 'minecraft:block/cube_all', 'textures': {'all': tex}}
            item = {'parent': 'jujutsuenhancement:block/' + i}
        state = {'variants': ({'facing=' + d: {'model': 'jujutsuenhancement:block/' + i} for d in ('north', 'south', 'east', 'west')}
                              if r['dir'] else {'': {'model': 'jujutsuenhancement:block/' + i}})}
        json.dump(block, open(os.path.join(assets, 'models', 'block', i + '.json'), 'w'), indent=1)
        json.dump(item, open(os.path.join(assets, 'models', 'item', i + '.json'), 'w'), indent=1)
        json.dump(state, open(os.path.join(assets, 'blockstates', i + '.json'), 'w'), indent=1)


def main(src, assets, data):
    bp = os.path.join(src, 'ba', '81e3bc74', 'JujutsuAwa')
    names = lang(os.path.join(src, 'n845', '45e8167d-1.84.5___1', 'texts', 'zh_CN.lang'))
    names_en = lang(os.path.join(src, 'n845', '45e8167d-1.84.5___1', 'texts', 'en_US.lang'))
    tex_map = terrain(src)
    blocks_json = load(os.path.join(src, 'n845', '45e8167d-1.84.5___1', 'blocks.json'))
    items = set()
    for f in glob.glob(os.path.join(bp, 'items', '**', '*.json'), recursive=True):
        try:
            items.add(load(f)['minecraft:item']['description']['identifier'].split(':', 1)[1])
        except Exception:
            pass
    items |= {'unobtanium_block', 'foreign_bricks', 'divine_gold_block', 'deathpainting'}
    rows, seen = [], set()
    files = sorted(glob.glob(os.path.join(bp, 'blocks', '*.json')), key=lambda f: (' - Copy' in f, f))
    for f in files:
        b = load(f)['minecraft:block']
        d, c = b['description'], b['components']
        ident = d['identifier'].split(':', 1)[1]
        if ident in seen:
            continue
        seen.add(ident)
        cat = (d.get('menu_category') or {}).get('category', 'construction')
        mining = c.get('minecraft:destructible_by_mining', {'seconds_to_destroy': 0})
        unbreakable = mining is False
        secs = 0 if unbreakable else mining.get('seconds_to_destroy', 0) if isinstance(mining, dict) else 0
        expl = c.get('minecraft:destructible_by_explosion', {'explosion_resistance': 0})
        resist = 3600000 if expl is False else expl.get('explosion_resistance', 0) if isinstance(expl, dict) else 0
        box = c.get('minecraft:collision_box') or {'origin': [-8, 0, -8], 'size': [16, 16, 16]}
        geo = c.get('minecraft:geometry')
        mat = (c.get('minecraft:material_instances') or {}).get('*', {})
        tex_short = mat.get('texture') or (blocks_json.get('ds:' + ident) or {}).get('textures') or ident
        tex_path = tex_map.get(tex_short)
        tex_file = B.texture(src, tex_path) if tex_path else None
        if tex_file is None:
            print('missing texture', ident, tex_short, tex_path)
        else:
            os.makedirs(os.path.join(assets, 'textures', 'block'), exist_ok=True)
            shutil.copyfile(tex_file, os.path.join(assets, 'textures', 'block', ident + '.png'))
        if geo:
            g = geometry(src, geo)
            if g is None:
                print('missing geometry', ident, geo)
                geo = None
            else:
                os.makedirs(os.path.join(assets, 'bedrock', 'models'), exist_ok=True)
                json.dump(compile_geometry(g), open(os.path.join(assets, 'bedrock', 'models', geo + '.json'), 'w'), separators=(',', ':'))
        lt = c.get('minecraft:loot')
        row = {'id': ident, 'cat': cat, 'time': secs, 'resist': resist, 'light': c.get('minecraft:light_emission', 0),
               'dampen': c.get('minecraft:light_dampening'), 'box': box['origin'] + box['size'], 'geo': geo,
               'render': mat.get('render_method', 'opaque'), 'unbreakable': unbreakable,
               'tags': [k[4:] for k in c if k.startswith('tag:')],
               'dir': bool(geo) or 'minecraft:placement_direction' in (d.get('traits') or {}),
               'flammable': 'minecraft:flammable' in c, 'sound': (blocks_json.get('ds:' + ident) or {}).get('sound', 'stone')}
        out = os.path.join(data, 'loot_tables', 'blocks', ident + '.json')
        os.makedirs(os.path.dirname(out), exist_ok=True)
        if lt and os.path.exists(os.path.join(bp, lt)):
            json.dump(loot(os.path.join(bp, lt), items), open(out, 'w', encoding='utf-8'), indent=1)
        elif lt or unbreakable:
            # the loot table is named but not in the pack (void), or the block cannot be mined: nothing drops
            json.dump({'type': 'minecraft:block', 'pools': []}, open(out, 'w', encoding='utf-8'))
        else:
            # no loot component: the block drops itself
            json.dump({'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [
                {'type': 'minecraft:item', 'name': 'jujutsuenhancement:' + ident}]}]}, open(out, 'w', encoding='utf-8'), indent=1)
        rows.append(row)
    with open(os.path.join(assets, 'bedrock', 'blocks.json'), 'w', encoding='utf-8') as fh:
        json.dump(rows, fh, ensure_ascii=False, separators=(',', ':'))
    write_models(assets, rows)
    # names, the creative menu
    groups_path = os.path.join(assets, 'bedrock', 'creative_groups.json')
    groups = json.load(open(groups_path, encoding='utf-8'))
    for r in rows:
        groups[r['id']] = [r['cat'], 'plushies' if 'plushie' in r['id'] or r['id'] == 'clark_seal' else 'other', 0]
    json.dump(groups, open(groups_path, 'w', encoding='utf-8'), ensure_ascii=False, separators=(',', ':'), sort_keys=True)
    for fn, table in (('zh_cn', names), ('en_us', names_en)):
        p = os.path.join(assets, 'lang', fn + '.json')
        d = json.load(open(p, encoding='utf-8'))
        for r in rows:
            n = table.get(r['id'])
            if n:
                d['block.jujutsuenhancement.' + r['id']] = n
            else:
                print('no name', fn, r['id'])
        with open(p, 'w', encoding='utf-8') as fh:
            json.dump(d, fh, ensure_ascii=False, indent=2)
            fh.write('\n')
    print(len(rows), 'blocks')


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2], sys.argv[3])
