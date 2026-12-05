#!/usr/bin/env python3
"""The animation controllers of the player client entity (scripts.animate of player_entity.json) that drive the extra models
(Mahito's blades, Heian Sukuna, Hiten ...): bedrock/player_controllers.json
  {"<animate key>": {"initial": state, "states": {state: {"anims": [[short, weightExpr|null]], "to": [[state, condition]]}}}}

usage: build_player_controllers.py <resource pack dir> <resources/assets/jujutsuenhancement/bedrock>
"""
import glob
import json
import os
import re
import sys


def load(path):
    s = open(path, encoding='utf-8-sig').read()
    s = re.sub(r'/\*.*?\*/', '', s, flags=re.S)
    s = '\n'.join(l for l in s.split('\n') if not l.lstrip().startswith('//'))
    s = re.sub(r',(\s*[}\]])', r'\1', s)
    return json.loads(s)


def main(rp, out):
    player = load(os.path.join(rp, 'entity', 'player_entity.json'))['minecraft:client_entity']['description']
    anims = player['animations']
    ctl = {}
    for f in glob.glob(os.path.join(rp, 'animation_controllers', '*')):
        try:
            for name, c in load(f)['animation_controllers'].items():
                ctl[name] = c
        except Exception as e:
            print('skip', f, e)
    skip = {'root', 'idle', 'walk', 'jump', 'falling', 'sprint'}
    res = {}
    for a in player['scripts']['animate']:
        key = a if isinstance(a, str) else list(a.keys())[0]
        if key in skip or key not in anims or anims[key] not in ctl:
            continue
        c = ctl[anims[key]]
        states = {}
        for sn, st in c['states'].items():
            al = []
            for x in st.get('animations', []):
                if isinstance(x, str):
                    al.append([x, None])
                else:
                    k, v = list(x.items())[0]
                    al.append([k, v if isinstance(v, str) else None])
            to = []
            for t in st.get('transitions', []):
                k, v = list(t.items())[0]
                to.append([k, v])
            states[sn] = {'anims': al, 'to': to}
        res[key] = {'initial': c.get('initial_state', 'default'), 'states': states}
    json.dump(res, open(os.path.join(out, 'player_controllers.json'), 'w'), ensure_ascii=False, separators=(',', ':'))
    print(len(res), 'controllers:', ', '.join(res))


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
