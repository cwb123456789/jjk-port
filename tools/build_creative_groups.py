#!/usr/bin/env python3
"""bedrock/creative_groups.json: the creative-menu category and group of every item of the Bedrock behavior pack.

usage: build_creative_groups.py <behavior pack dir> <resources/assets/jujutsuenhancement>

Each item's menu_category (items/**/*.json) names a category (equipment / items / nature / construction) and a group
(ds:itemGroup.name.<x>, or the vanilla armour groups helmet / chestplate / leggings). The result maps the item's id
without the "ds:" prefix to [category, group]; the armour groups become the group "outfit" with the part as third
element (0 helmet, 1 chestplate, 2 leggings) so one 服装 row holds all of them. Items with no group get "other".
"""
import glob
import json
import re
import sys

PART = {'itemGroup.name.helmet': 0, 'itemGroup.name.chestplate': 1, 'itemGroup.name.leggings': 2}


def load(path):
    s = open(path, encoding='utf-8-sig').read()
    s = re.sub(r'/\*.*?\*/', '', s, flags=re.S)
    s = '\n'.join(l for l in s.split('\n') if not l.lstrip().startswith('//'))
    s = re.sub(r',(\s*[}\]])', r'\1', s)   # trailing commas (megaphone.json)
    return json.loads(s)


def main(bp, dst):
    out = {}
    for f in sorted(glob.glob(bp + '/items/**/*.json', recursive=True)):
        try:
            it = load(f)['minecraft:item']
        except Exception:
            continue
        ident = it['description']['identifier']
        m = it['description'].get('menu_category') or it['components'].get('minecraft:menu_category')
        if not m:
            continue
        cat, group = m.get('category'), m.get('group')
        slug = ident.split(':', 1)[1]
        if group in PART:
            out[slug] = [cat, 'outfit', PART[group]]
        elif group:
            out[slug] = [cat, group.replace('ds:itemGroup.name.', ''), 0]
        else:
            out[slug] = [cat, 'other', 0]
    with open(dst + '/bedrock/creative_groups.json', 'w', encoding='utf-8') as fh:
        json.dump(out, fh, ensure_ascii=False, separators=(',', ':'), sort_keys=True)
    print(len(out), 'items')


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
