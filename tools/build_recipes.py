#!/usr/bin/env python3
"""Bedrock behaviour-pack recipes (recipes/*.json, shaped crafting_table) -> Forge data pack recipes.

usage: build_recipes.py <JujutsuAwa behaviour pack dir> <src/main/resources>
`ds:<slug>` -> `jujutsuenhancement:<slug>`; pattern characters without a key entry (Bedrock treats them as empty) -> space;
`minecraft:planks` (any planks) -> tag. Items/blocks that are not registered in the mod are reported and the recipe skipped.
"""
import glob
import json
import os
import re
import sys

MOD = 'jujutsuenhancement'
TAGS = {'minecraft:planks': 'minecraft:planks'}


def ident(i):
    return MOD + ':' + i[3:] if i.startswith('ds:') else i


def main(bp, res):
    lang = json.load(open(os.path.join(res, 'assets', MOD, 'lang', 'en_us.json'), encoding='utf-8'))
    have = set()
    for k in lang:
        m = re.match(r'(?:item|block)\.' + MOD + r'\.(.+)$', k)
        if m:
            have.add(m.group(1))
    out = os.path.join(res, 'data', MOD, 'recipes')
    os.makedirs(out, exist_ok=True)
    n = 0
    for f in sorted(glob.glob(os.path.join(bp, 'recipes', '*.json'))):
        d = json.load(open(f, encoding='utf-8-sig'))
        r = d.get('minecraft:recipe_shaped')
        if not r:
            print('skip (not shaped):', os.path.basename(f))
            continue
        rid = r['description']['identifier'].split(':')[-1]
        key = {}
        bad = []
        for ch, v in r['key'].items():
            it = v['item']
            if it.startswith('ds:') and it[3:] not in have:
                bad.append(it)
            key[ch] = {'tag': TAGS[it]} if it in TAGS else {'item': ident(it)}
        res_item = r['result']['item']
        if res_item.startswith('ds:') and res_item[3:] not in have:
            bad.append(res_item)
        if bad:
            print('MISSING ITEMS', rid, bad)
            continue
        pat = [''.join(c if c in key else ' ' for c in row) for row in r['pattern']]
        j = {'type': 'minecraft:crafting_shaped', 'category': 'misc', 'key': key, 'pattern': pat,
             'result': {'item': ident(res_item), 'count': r['result'].get('count', 1)}}
        with open(os.path.join(out, rid + '.json'), 'w', encoding='utf-8') as fo:
            json.dump(j, fo, ensure_ascii=False, indent=2)
        n += 1
    print('recipes written:', n)


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
