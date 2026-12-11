#!/usr/bin/env python3
"""Exports the equipment (attachables) of the Bedrock addon that the mod has ported: geometry, texture, animation.

usage: build_armor_assets.py <scratchpad with rp1/ rp4/ rp8/ rpnew/> <resources/assets/jujutsuenhancement> [<behavior pack dir>]

With the behavior pack every wearable item (minecraft:wearable of items/**) is exported, and bedrock/armor.json gets one
row per piece: slot, protection, durability (0 = none), damage chance, enchantability, idle animation (only when the
attachable's scripts.animate plays it) and whether the attachable has a model. Without it only IDS is exported.

For every id the attachable (attachables/**/<id>.json of the resource pack) names the geometry, the texture and the
animations. This writes
  geo/<id>.geo.json                 the geometry in the 1.12.0 layout GeckoLib reads (old 1.8/1.10 files are converted);
  textures/armor/<id>.png           the worn texture, as is (the geometry keeps its declared texture size);
  animations/<id>.animation.json    the animations of the attachable (empty when it has none).

The bones named head / body / leftArm / rightArm / leftLeg / rightLeg follow the matching part of the wearer. GeckoLib
sets those from the wearer's model without parenting, so a tracked bone that sits below another tracked bone (the
addon parents arms and the head to the body) is re-parented to the first untracked ancestor; otherwise the body's turn
would be applied twice. Pivots are absolute in Bedrock, so the pose at rest does not change.
"""
import glob
import json, re
import os
import shutil
import sys

TRACKED = {'head', 'body', 'leftArm', 'rightArm', 'leftLeg', 'rightLeg', 'hat'}
IDS = ['pigs_crown', 'gojo_cloak', 'kusakabe_fit', 'katana']
SLOTS = {'slot.armor.head': 'HELMET', 'slot.armor.chest': 'CHESTPLATE', 'slot.armor.legs': 'LEGGINGS', 'slot.armor.feet': 'BOOTS'}
PACKS = ['rpnew', 'rp8', 'rp4', 'rp1']


def load(path):
    """JSON with the '//' comment lines that bridge writes at the top of its files."""
    text = open(path, encoding='utf-8-sig').read()
    text = '\n'.join(line for line in text.split('\n') if not line.lstrip().startswith('//'))
    text = re.sub(r',(\s*[}\]])', r'\1', text)   # trailing commas
    return json.loads(text)


def find_json(src, pattern_dirs, predicate):
    for pack in PACKS:
        for f in glob.glob(os.path.join(src, pack, '**', '*.json'), recursive=True):
            norm = f.replace('\\', '/')
            if not any(d in norm for d in pattern_dirs):
                continue
            try:
                d = load(f)
            except Exception:
                continue
            hit = predicate(d)
            if hit is not None:
                return f, hit
    return None, None


def attachable(src, ident):
    def pred(d):
        a = d.get('minecraft:attachable') if isinstance(d, dict) else None
        if a and a['description']['identifier'] == 'ds:' + ident:
            return a['description']
        return None
    return find_json(src, ['attachables/', 'attachable/'], pred)[1]


def geometry(src, ident):
    """(file, geometry dict in the 1.12.0 layout) of geometry.<x>; the updated pack is searched first."""
    for pack in PACKS:
        for f in glob.glob(os.path.join(src, pack, '**', '*.json'), recursive=True):
            norm = f.replace('\\', '/')
            if '/animations/' in norm or '/attachables/' in norm or '/render_controllers/' in norm or '/particles/' in norm:
                continue
            try:
                d = load(f)
            except Exception:
                continue
            if not isinstance(d, dict):
                continue
            if 'minecraft:geometry' in d:
                for g in d['minecraft:geometry']:
                    if g['description']['identifier'] == ident:
                        return f, g
            elif ident in d:
                old = d[ident]
                desc = {'identifier': ident,
                        'texture_width': old.get('texturewidth', old.get('texture_width', 64)),
                        'texture_height': old.get('textureheight', old.get('texture_height', 64))}
                for k in ('visible_bounds_width', 'visible_bounds_height', 'visible_bounds_offset'):
                    if k in old:
                        desc[k] = old[k]
                return f, {'description': desc, 'bones': old['bones']}
    return None, None


# the pivots of the player's own bones: an attachable's bone of the same name takes the player's pose, so its own
# pivot (the katana's rightArm sits at x=-3) must not move the point it turns around
SNAP = {'head': [0, 24, 0], 'body': [0, 24, 0], 'leftArm': [5, 22, 0], 'rightArm': [-5, 22, 0],
        'leftLeg': [1.9, 12, 0], 'rightLeg': [-1.9, 12, 0]}


ITEM_ARM = {'rightItem': 'rightArm', 'rightitem': 'rightArm', 'leftItem': 'leftArm', 'leftitem': 'leftArm'}


def attach_items(geo):
    """The item bones (rightItem / leftItem) are children of the player's arms in Bedrock: a weapon geometry that lists one
    without a parent (the daggers, the mountain buster) still follows the arm, so it gets the arm bone as its parent."""
    names = {b['name'] for b in geo['bones']}
    for b in list(geo['bones']):
        arm = ITEM_ARM.get(b['name'])
        if arm is None:
            continue
        top = b
        while top.get('parent') and top['parent'] in names:
            top = next(x for x in geo['bones'] if x['name'] == top['parent'])
            if top['name'] == arm:
                break
        if top['name'] == arm:
            continue
        if arm not in names:
            geo['bones'].append({'name': arm, 'pivot': list(SNAP[arm])})
            names.add(arm)
        top['parent'] = arm


def untrack(geo):
    attach_items(geo)
    bones = {b['name']: b for b in geo['bones']}
    for b in geo['bones']:
        if b['name'] in SNAP and not b.get('cubes'):
            b['pivot'] = list(SNAP[b['name']])
    for b in geo['bones']:
        if b['name'] not in TRACKED:
            continue
        parent = b.get('parent')
        while parent in TRACKED:
            parent = bones[parent].get('parent')
        if parent is None:
            b.pop('parent', None)
        else:
            b['parent'] = parent


def texture(src, path):
    for pack_dir in ('rpnew/2e5ccfa5-__', 'rp8/textures', 'rp4/textures', 'rp1/textures'):
        rel = path.replace('textures/', '', 1)
        cand = os.path.join(src, pack_dir, rel + '.png')
        if os.path.exists(cand):
            return cand
    return None


def animations(src, names):
    """{key: animation} for the animation keys of the attachable."""
    out = {}
    for pack in PACKS:
        for f in glob.glob(os.path.join(src, pack, '**', '*.json'), recursive=True):
            if '/animations/' not in f.replace('\\', '/'):
                continue
            try:
                d = load(f)
            except Exception:
                continue
            for k, v in (d.get('animations') or {}).items():
                if k in names and k not in out:
                    out[k] = v
    return out


def wearables(bp):
    """[(id without ds:, wearable component, durability, enchantable)] of the behavior pack, in file order"""
    rows = []
    for f in sorted(glob.glob(os.path.join(bp, 'items', '**', '*.json'), recursive=True)):
        try:
            it = load(f)['minecraft:item']
        except Exception:
            continue
        c = it['components']
        if 'minecraft:wearable' in c:
            rows.append((it['description']['identifier'].split(':', 1)[1], c['minecraft:wearable'],
                         c.get('minecraft:durability'), c.get('minecraft:enchantable')))
    return rows


def weapons(bp):
    """ids (without ds:) of the weapons (items/weps) of the behavior pack"""
    return [os.path.basename(f)[:-5] for f in sorted(glob.glob(os.path.join(bp, 'items', 'weps', '*.json')))]


# geometries of attachables that other classes already draw (fists, the book) or that draw nothing
NO_HELD_GEO = {'geometry.fist', 'geometry.air', 'geometry.nothing', 'geometry.book'}


def held_extras(src, bp, known):
    """[(id, geometry)] of the plain items (items_generic) whose attachable has a 3D model: the phone, the hairbrush, the keycard...
    The addon draws them in the hand like the cursed tools, so they are exported the same way and registered as held models."""
    items = set()
    for f in glob.glob(os.path.join(bp, 'items', '**', '*.json'), recursive=True):
        try:
            items.add(load(f)['minecraft:item']['description']['identifier'].split(':', 1)[1])
        except Exception:
            continue
    out = []
    seen = set()
    for pack in PACKS:
        for f in sorted(glob.glob(os.path.join(src, pack, '**', '*.json'), recursive=True)):
            norm = f.replace('\\', '/')
            if 'attachables/' not in norm and 'attachable/' not in norm:
                continue
            try:
                a = load(f).get('minecraft:attachable')
            except Exception:
                continue
            if not a or not a['description']['identifier'].startswith('ds:'):
                continue
            ident = a['description']['identifier'][3:]
            gid = (a['description'].get('geometry') or {}).get('default')
            if ident in seen or ident in known or ident not in items or not gid or gid in NO_HELD_GEO:
                continue
            geo = geometry(src, gid)[1]
            if geo is None or not any(b.get('cubes') for b in geo['bones']):
                continue
            seen.add(ident)
            out.append(ident)
    return out


def main(src, dst, bp=None):
    for d in ('geo', 'animations', os.path.join('textures', 'armor')):
        os.makedirs(os.path.join(dst, d), exist_ok=True)
    table = []
    ids = list(IDS)
    wtable = []
    if bp:
        for ident in weapons(bp):
            desc = attachable(src, ident)
            geo = geometry(src, desc['geometry']['default'])[1] if desc else None
            has_model = bool(geo) and any(b.get('cubes') for b in geo['bones'])
            animate = [k for e in ((desc or {}).get('scripts') or {}).get('animate', []) for k in (e if isinstance(e, dict) else {e: 1})]
            idle = ((desc or {}).get('animations') or {}).get('idle') if 'idle' in animate else None
            wtable.append({'id': ident, 'model': has_model, 'idle': idle})
            if has_model and ident not in ids:
                ids.append(ident)
        for ident, w, dur, ench in wearables(bp):
            desc = attachable(src, ident)
            has_model = bool(desc) and geometry(src, desc['geometry']['default'])[1] is not None
            animate = [k for e in ((desc or {}).get('scripts') or {}).get('animate', []) for k in (e if isinstance(e, dict) else {e: 1})]
            idle = ((desc or {}).get('animations') or {}).get('idle') if 'idle' in animate else None
            dc = (dur or {}).get('damage_chance') or {'min': 100, 'max': 100}
            table.append({'id': ident, 'slot': SLOTS[w['slot']], 'protection': w.get('protection', 0),
                          'durability': (dur or {}).get('max_durability', 0), 'damageMin': dc['min'], 'damageMax': dc['max'],
                          'enchantability': (ench or {}).get('value', 0), 'idle': idle, 'model': has_model})
            if has_model and ident not in ids:
                ids.append(ident)
    htable = []
    if bp:
        known = set(ids) | {r['id'] for r in wtable} | {r['id'] for r in table}
        for ident in held_extras(src, bp, known):
            desc = attachable(src, ident)
            animate = [k for e in (desc.get('scripts') or {}).get('animate', []) for k in (e if isinstance(e, dict) else {e: 1})]
            idle = (desc.get('animations') or {}).get('idle') if 'idle' in animate else None
            htable.append({'id': ident, 'model': True, 'idle': idle})
            ids.append(ident)
    for ident in ids:
        desc = attachable(src, ident)
        if desc is None:
            print('missing attachable', ident)
            continue
        gid = desc['geometry']['default']
        gfile, geo = geometry(src, gid)
        if geo is None:
            print('missing geometry', ident, gid)
            continue
        untrack(geo)
        with open(os.path.join(dst, 'geo', ident + '.geo.json'), 'w', encoding='utf-8') as fh:
            json.dump({'format_version': '1.12.0', 'minecraft:geometry': [geo]}, fh, indent=1)
        tex = texture(src, desc['textures']['default'])
        if tex is None:
            print('missing texture', ident, desc['textures']['default'])
        else:
            shutil.copyfile(tex, os.path.join(dst, 'textures', 'armor', ident + '.png'))
        anims = animations(src, set((desc.get('animations') or {}).values()))
        for row in table + wtable + htable:
            if row['id'] == ident and row['idle'] not in anims:
                row['idle'] = None   # the attachable names an animation that no file of the addon defines: nothing plays
        with open(os.path.join(dst, 'animations', ident + '.animation.json'), 'w', encoding='utf-8') as fh:
            json.dump({'format_version': '1.8.0', 'animations': anims}, fh, indent=1)
        print(ident, 'geo', os.path.relpath(gfile, src), 'bones', [b['name'] for b in geo['bones']][:6], '... anims', list(anims))
    if bp:
        with open(os.path.join(dst, 'bedrock', 'armor.json'), 'w', encoding='utf-8') as fh:
            json.dump(table, fh, ensure_ascii=False, separators=(',', ':'))
        with open(os.path.join(dst, 'bedrock', 'weapons.json'), 'w', encoding='utf-8') as fh:
            json.dump(wtable, fh, ensure_ascii=False, separators=(',', ':'))
        with open(os.path.join(dst, 'bedrock', 'held_items.json'), 'w', encoding='utf-8') as fh:
            json.dump(htable, fh, ensure_ascii=False, separators=(',', ':'))


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else None)
