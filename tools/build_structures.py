#!/usr/bin/env python3
"""Bedrock .mcstructure -> Java structure json for bfn `structure load`.

usage: build_structures.py <behavior pack dir> <nbtle module dir> <out dir> [name ...]

Each structure becomes <out>/<name>.json:
  size [sx,sy,sz]
  pal  [[candidate block state strings, first one that parses wins], ...]
  b    run-length list [paletteIndex, count, ...] in the structure's own order ((x*sy+y)*sz+z); -1 = structure_void (keep the world's block)
  w    run-length list [0/1, count, ...] of the second layer (water: waterlogs the block or fills an air cell); absent when no water
  be   [[x,y,z,snbt], ...] block entity data merged after placing (containers, signs, banners ...)
  en   [[entityId, x,y,z, snbt], ...] entities / item frames / dropped items (relative coordinates)
  cmd  [[x,y,z,command], ...] always-active command blocks: run once after placing, at that position
Bedrock names are flattened (1.21 era); blocks that 1.20.1 does not have are listed with fallbacks.
"""
import glob
import json
import os
import sys

sys.path.insert(0, sys.argv[2] if len(sys.argv) > 2 else ".")
from mcs import rd  # noqa: E402  (little-endian NBT reader)

DYE = ['white', 'orange', 'magenta', 'light_blue', 'yellow', 'lime', 'pink', 'gray', 'light_gray', 'cyan', 'purple', 'blue', 'brown', 'green', 'red', 'black']
FACE = {0: 'down', 1: 'up', 2: 'north', 3: 'south', 4: 'west', 5: 'east'}
SIDE = {2: 'north', 3: 'south', 4: 'west', 5: 'east'}
DIR4 = {0: 'south', 1: 'west', 2: 'north', 3: 'east'}          # "direction" of gates, beds, anvils, bells
DOOR = {0: 'east', 1: 'south', 2: 'west', 3: 'north'}          # doors
WEIRDO = {0: 'east', 1: 'west', 2: 'south', 3: 'north'}        # stairs, trapdoors
OPP = {'north': 'south', 'south': 'north', 'east': 'west', 'west': 'east', 'up': 'down', 'down': 'up'}
WOODS = {'oak', 'spruce', 'birch', 'jungle', 'acacia', 'dark_oak', 'mangrove', 'cherry', 'bamboo', 'crimson', 'warped'}


def i(v, d=0):
    try:
        return int(v)
    except (TypeError, ValueError):
        return d


def b(v):
    return 'true' if i(v) else 'false'


def facing(st, default='north'):
    """a horizontal/vertical direction from whichever state the block uses"""
    for k in ('minecraft:cardinal_direction', 'minecraft:facing_direction'):
        if k in st and isinstance(st[k], str):
            return st[k]
    if 'facing_direction' in st:
        return FACE.get(i(st['facing_direction']), default)
    return default


def prop_str(props):
    return '[' + ','.join('%s=%s' % kv for kv in props.items()) + ']' if props else ''


def mc(n, props=None):
    return 'minecraft:' + n + prop_str(props or {})


# materials 1.20.1 does not know -> the nearest one it has
FAMILY = [
    ('chiseled_tuff_bricks', 'chiseled_stone_bricks'), ('chiseled_tuff', 'chiseled_stone_bricks'),
    ('polished_tuff', 'polished_andesite'), ('tuff_brick', 'stone_brick'),
    ('tuff_stairs', 'andesite_stairs'), ('tuff_slab', 'andesite_slab'), ('tuff_wall', 'andesite_wall'),
    ('chiseled_resin_bricks', 'bricks'), ('resin_brick', 'brick'), ('resin_block', 'orange_terracotta'),
    ('chiseled_copper', 'cut_copper'), ('copper_grate', 'cut_copper'), ('copper_bulb', 'copper_block'),
    ('copper_golem_statue', 'copper_block'),
    ('pale_moss_carpet', 'moss_carpet'), ('pale_moss_block', 'moss_block'), ('pale_hanging_moss', 'hanging_roots'),
]
POLISHED_FIX = {'polished_andesite_wall': 'andesite_wall'}
SIMPLE = {  # bedrock name -> java name (no state change)
    'brick_block': 'bricks', 'nether_brick': 'nether_bricks', 'red_nether_brick': 'red_nether_bricks', 'hardened_clay': 'terracotta',
    'silver_glazed_terracotta': 'light_gray_glazed_terracotta', 'grass_path': 'dirt_path', 'reeds': 'sugar_cane', 'waterlily': 'lily_pad',
    'web': 'cobweb', 'short_grass': 'grass', 'mob_spawner': 'spawner', 'noteblock': 'note_block', 'stonecutter_block': 'stonecutter',
    'end_bricks': 'end_stone_bricks', 'dirt_with_roots': 'rooted_dirt', 'melon_block': 'melon', 'quartz_ore': 'nether_quartz_ore',
    'lit_pumpkin': 'jack_o_lantern', 'trapped_chest': 'trapped_chest', 'portal': 'nether_portal', 'invisible_bedrock': 'barrier',
    'double_stone_block_slab': 'smooth_stone', 'golden_rail': 'powered_rail', 'sea_lantern': 'sea_lantern', 'stained_glass': 'glass',
    'carved_pumpkin': 'carved_pumpkin', 'sticky_piston_arm_collision': 'piston_head', 'piston_arm_collision': 'piston_head',
    'azalea_leaves_flowered': 'flowering_azalea_leaves', 'moving_block': 'air', 'structure_void': 'air',
    'trial_spawner': 'spawner', 'vault': 'smooth_stone', 'crafter': 'crafting_table', 'heavy_core': 'blackstone', 'creaking_heart': 'dark_oak_log',
    'cactus_flower': 'air', 'bush': 'fern', 'firefly_bush': 'fern', 'leaf_litter': 'air', 'dried_ghast': 'air', 'wildflowers': 'pink_petals',
    'short_dry_grass': 'grass', 'tall_dry_grass': 'tall_grass', 'test_block': 'stone', 'open_eyeblossom': 'oxeye_daisy', 'closed_eyeblossom': 'oxeye_daisy',
    'resin_clump': 'air', 'structure_block': 'air', 'jigsaw': 'air', 'border_block': 'barrier', 'allow': 'air', 'deny': 'air', 'netherreactor': 'obsidian',
    'copper_door': 'iron_door', 'copper_trapdoor': 'iron_trapdoor', 'copper_bars': 'iron_bars', 'copper_chain': 'chain', 'copper_lantern': 'lantern',
    'copper_torch': 'torch', 'iron_chain': 'chain', 'camera': 'air', 'lit_smoker': 'smoker', 'lit_furnace': 'furnace', 'lit_blast_furnace': 'blast_furnace',
    'undyed_shulker_box': 'shulker_box', 'chain_command_block': 'chain_command_block', 'item_frame': 'air', 'frame': 'air', 'glow_frame': 'air',
}
AXIS_BLOCKS = ('_log', '_wood', '_stem', '_hyphae', 'bamboo_block', 'hay_block', 'bone_block', 'quartz_pillar', 'purpur_pillar', 'basalt', 'chain',
               '_froglight', 'muddy_mangrove_roots', 'deepslate', 'infested_deepslate')
NO_AXIS = ('_log_', 'stripped_crimson_stem_x')  # placeholder, nothing special


def axis_of(st):
    return {'x': 'x', 'y': 'y', 'z': 'z'}.get(st.get('pillar_axis', 'y'), 'y')


def wood_of(n):
    for w in sorted(WOODS, key=len, reverse=True):
        if n.startswith(w + '_'):
            return w
    return None


def fix_name(n):
    n = n.replace('pale_oak', 'birch')
    n = n.replace('darkoak', 'dark_oak')
    if n in SIMPLE:
        return SIMPLE[n]
    for src, dst in FAMILY:
        if n.startswith(src) or ('_' + src) in n:
            n = n.replace(src, dst, 1)
            break
    n = POLISHED_FIX.get(n, n)
    for age in ('exposed', 'weathered', 'oxidized'):
        n = n.replace(age + '_copper_block', age + '_copper') if n.endswith(age + '_copper_block') and 'cut' not in n else n
    if n.endswith('lightning_rod'):
        n = 'lightning_rod'
    elif '_copper_door' in n:
        n = 'iron_door'
    elif '_copper_trapdoor' in n:
        n = 'iron_trapdoor'
    elif '_copper_bars' in n:
        n = 'iron_bars'
    elif '_copper_chain' in n:
        n = 'chain'
    # bedrock's stone family
    for a, b2 in (('normal_stone', 'stone'), ('prismarine_bricks_stairs', 'prismarine_brick_stairs'), ('end_brick', 'end_stone_brick'),
                  ('stonebrick', 'stone_bricks'), ('quartz_bricks', 'quartz_bricks')):
        if n.startswith(a):
            n = n.replace(a, b2, 1)
    return n


class Ctx:
    def __init__(self, sx, sy, sz, cells, pal):
        self.sx, self.sy, self.sz, self.cells, self.pal = sx, sy, sz, cells, pal

    def raw(self, x, y, z):
        if 0 <= x < self.sx and 0 <= y < self.sy and 0 <= z < self.sz:
            p = self.pal[self.cells[(x * self.sy + y) * self.sz + z]]
            return p['name'], p.get('states', {})
        return 'minecraft:air', {}


def convert(name, st, be, ctx, x, y, z):
    """-> (candidates, block entity snbt or None, [entities], command or None)"""
    be = be or {}
    ents = []
    cmd = None
    if name.startswith('ds:'):
        return [name.replace('ds:', 'jujutsuenhancement:', 1), 'minecraft:stone'], None, ents, None
    n = fix_name(name.replace('minecraft:', ''))
    fb = 'minecraft:stone'
    bens = None

    def done(c, bensv=None):
        return ([c] if isinstance(c, str) else list(c)) + [fb], bensv, ents, cmd

    # ---- liquids
    if n in ('water', 'flowing_water'):
        return ['minecraft:water[level=%d]' % min(15, i(st.get('liquid_depth'))), fb], None, ents, None
    if n in ('lava', 'flowing_lava'):
        return ['minecraft:lava[level=%d]' % min(15, i(st.get('liquid_depth'))), fb], None, ents, None
    if n == 'air':
        return ['minecraft:air'], None, ents, None
    # ---- command blocks: kept as the real block (so "replace repeating_command_block" works), their command runs once
    if n in ('command_block', 'repeating_command_block', 'chain_command_block'):
        f = facing(st, 'north')
        c = mc(n, {'conditional': b(st.get('conditional_bit')), 'facing': f})
        if i(be.get('auto')) and be.get('Command'):
            cmd = be['Command']
        return [c, fb], None, ents, cmd
    # ---- doors
    if n.endswith('_door') and 'upper_block_bit' in st:
        upper = i(st.get('upper_block_bit'))
        lo = ctx.raw(x, y - 1, z) if upper else (name, st)
        up = (name, st) if upper else ctx.raw(x, y + 1, z)
        lst, ust = lo[1], up[1]
        p = {'facing': DOOR.get(i(lst.get('direction')), 'east'), 'half': 'upper' if upper else 'lower',
             'hinge': 'right' if i(ust.get('door_hinge_bit')) else 'left', 'open': b(lst.get('open_bit')), 'powered': 'false'}
        return done(mc(n, p))
    # ---- trapdoors
    if n.endswith('_trapdoor') or n == 'trapdoor':
        nn = 'oak_trapdoor' if n == 'trapdoor' else n
        p = {'facing': WEIRDO.get(i(st.get('direction')), 'north'), 'half': 'top' if i(st.get('upside_down_bit')) else 'bottom',
             'open': b(st.get('open_bit')), 'powered': 'false', 'waterlogged': 'false'}
        return done(mc(nn, p))
    # ---- stairs
    if n.endswith('_stairs'):
        p = {'facing': WEIRDO.get(i(st.get('weirdo_direction')), 'east'), 'half': 'top' if i(st.get('upside_down_bit')) else 'bottom',
             'shape': 'straight', 'waterlogged': 'false'}
        return done(mc(n, p))
    # ---- slabs
    if n.endswith('_double_slab') or n == 'double_wooden_slab' or n.endswith('_double_cut_copper_slab'):
        nn = n.replace('_double_slab', '_slab').replace('_double_cut_copper_slab', '_cut_copper_slab')
        return done(mc(nn, {'type': 'double', 'waterlogged': 'false'}))
    if n.endswith('_slab') or n == 'wooden_slab':
        top = st.get('minecraft:vertical_half', 'bottom') == 'top'
        return done(mc(n, {'type': 'top' if top else 'bottom', 'waterlogged': 'false'}))
    # ---- walls
    if n.endswith('_wall'):
        conn = {'none': 'none', 'short': 'low', 'tall': 'tall'}
        p = {'up': b(st.get('wall_post_bit')), 'east': conn.get(st.get('wall_connection_type_east'), 'none'), 'west': conn.get(st.get('wall_connection_type_west'), 'none'),
             'north': conn.get(st.get('wall_connection_type_north'), 'none'), 'south': conn.get(st.get('wall_connection_type_south'), 'none'), 'waterlogged': 'false'}
        return done(mc(n, p))
    # ---- fences, panes, bars: connections come from the neighbour update after placing
    if n.endswith('_fence') or n in ('fence', 'nether_brick_fence', 'iron_bars') or n.endswith('glass_pane') or n == 'glass_pane':
        nn = 'oak_fence' if n == 'fence' else n
        return done(mc(nn))
    if n.endswith('_fence_gate') or n == 'fence_gate':
        nn = 'oak_fence_gate' if n == 'fence_gate' else n
        return done(mc(nn, {'facing': DIR4.get(i(st.get('direction')), 'south'), 'open': b(st.get('open_bit')), 'in_wall': b(st.get('in_wall_bit')), 'powered': 'false'}))
    # ---- buttons / plates / levers
    if n.endswith('_button') or n == 'wooden_button':
        nn = 'oak_button' if n == 'wooden_button' else n
        f = FACE.get(i(st.get('facing_direction')), 'up')
        face, fdir = ('floor', 'north') if f == 'up' else ('ceiling', 'north') if f == 'down' else ('wall', f)
        return done(mc(nn, {'face': face, 'facing': fdir, 'powered': b(st.get('button_pressed_bit'))}))
    if n.endswith('_pressure_plate') or n == 'wooden_pressure_plate':
        nn = 'oak_pressure_plate' if n == 'wooden_pressure_plate' else n
        if 'weighted' in n:
            return done(mc(nn, {'power': str(min(15, i(st.get('redstone_signal'))))}))
        return done(mc(nn, {'powered': b(st.get('redstone_signal'))}))
    if n == 'lever':
        d = st.get('lever_direction', 'up_north_south')
        face = 'ceiling' if d.startswith('down') else 'floor' if d.startswith('up') else 'wall'
        f = {'north': 'north', 'south': 'south', 'east': 'east', 'west': 'west'}.get(d, 'north')
        if d.startswith('up') or d.startswith('down'):
            f = 'north' if d.endswith('north_south') else 'east'
        return done(mc(n, {'face': face, 'facing': f, 'powered': b(st.get('open_bit'))}))
    # ---- torches / lanterns / ladders / end rods
    if n in ('torch', 'soul_torch', 'redstone_torch', 'unlit_redstone_torch', 'copper_torch'):
        nn = 'redstone_torch' if n in ('redstone_torch', 'unlit_redstone_torch') else n
        d = st.get('torch_facing_direction', 'top')
        extra = {'lit': 'false' if n == 'unlit_redstone_torch' else 'true'} if nn == 'redstone_torch' else {}
        if d in ('top', 'unknown'):
            return done(mc(nn, extra))
        return done(mc(nn.replace('torch', 'wall_torch'), dict({'facing': d}, **extra)))
    if n in ('lantern', 'soul_lantern'):
        return done(mc(n, {'hanging': b(st.get('hanging')), 'waterlogged': 'false'}))
    if n == 'ladder':
        return done(mc(n, {'facing': SIDE.get(i(st.get('facing_direction')), 'north'), 'waterlogged': 'false'}))
    if n == 'end_rod':
        return done(mc(n, {'facing': FACE.get(i(st.get('facing_direction')), 'up')}))
    if n == 'lightning_rod':
        return done(mc(n, {'facing': FACE.get(i(st.get('facing_direction')), 'up'), 'powered': b(st.get('powered_bit'))}))
    if n.startswith('light_block'):
        return done(mc('light', {'level': str(i(st.get('block_light_level')) if 'block_light_level' in st else i(n.replace('light_block_', '') or 15, 15))}))
    # ---- containers and workstations that face a side
    if n in ('chest', 'trapped_chest', 'ender_chest'):
        f = facing(st, 'north')
        p = {'facing': f if f in SIDE.values() else 'north', 'type': 'single', 'waterlogged': 'false'} if n != 'ender_chest' else {'facing': facing(st, 'north'), 'waterlogged': 'false'}
        return done(mc(n, p), container(be))
    if n in ('barrel',):
        return done(mc(n, {'facing': facing(st, 'up'), 'open': 'false'}), container(be))
    if n in ('furnace', 'blast_furnace', 'smoker'):
        f = facing(st, 'north')
        return done(mc(n, {'facing': f if f in SIDE.values() else 'north', 'lit': 'true' if name.startswith('minecraft:lit_') else 'false'}), container(be))
    if n in ('dispenser', 'dropper'):
        return done(mc(n, {'facing': facing(st, 'north'), 'triggered': 'false'}), container(be))
    if n in ('hopper',):
        f = facing(st, 'down')
        return done(mc(n, {'facing': f if f != 'up' else 'down', 'enabled': 'true'}), container(be))
    if n in ('loom', 'stonecutter', 'grindstone', 'cartography_table', 'smithing_table', 'fletching_table', 'composter', 'campfire', 'soul_campfire', 'lectern', 'beehive', 'bee_nest'):
        f = st.get('minecraft:cardinal_direction') or DIR4.get(i(st.get('direction')), 'north')
        d = {'loom': {'facing': f}, 'stonecutter': {'facing': f}, 'grindstone': {'face': 'floor', 'facing': f},
             'lectern': {'facing': f, 'has_book': 'false', 'powered': b(st.get('powered_bit'))},
             'campfire': {'facing': f, 'lit': 'true', 'signal_fire': 'false', 'waterlogged': 'false'},
             'soul_campfire': {'facing': f, 'lit': 'true', 'signal_fire': 'false', 'waterlogged': 'false'},
             'composter': {'level': str(min(8, i(st.get('composter_fill_level'))))},
             'beehive': {'facing': f, 'honey_level': str(min(5, i(st.get('honey_level'))))}, 'bee_nest': {'facing': f, 'honey_level': str(min(5, i(st.get('honey_level'))))}}.get(n, {})
        return done(mc(n, d))
    if n in ('anvil', 'chipped_anvil', 'damaged_anvil'):
        return done(mc(n, {'facing': DIR4.get(i(st.get('direction')), 'south')}))
    if n == 'bell':
        att = {'standing': 'floor', 'hanging': 'ceiling', 'side': 'single_wall', 'multiple': 'double_wall'}.get(st.get('attachment', 'standing'), 'floor')
        return done(mc(n, {'attachment': att, 'facing': DIR4.get(i(st.get('direction')), 'north'), 'powered': 'false'}))
    if n.endswith('shulker_box'):
        return done(mc(n, {'facing': facing(st, 'up')}), container(be))
    if n == 'jukebox':
        return done(mc(n, {'has_record': 'false'}))
    if n in ('observer',):
        return done(mc(n, {'facing': facing(st, 'north'), 'powered': b(st.get('powered_bit'))}))
    if n in ('piston', 'sticky_piston'):
        return done(mc(n, {'facing': facing(st, 'up'), 'extended': 'false'}))
    if n == 'piston_head':
        return done(mc(n, {'facing': facing(st, 'up'), 'short': 'false', 'type': 'sticky' if 'sticky' in name else 'normal'}))
    if n == 'amethyst_cluster' or n.endswith('_amethyst_bud'):
        return done(mc(n, {'facing': facing(st, 'up'), 'waterlogged': 'false'}))
    # ---- beds
    if n == 'bed':
        col = DYE[i(be.get('color')) % 16]
        return done(mc(col + '_bed', {'facing': DIR4.get(i(st.get('direction')), 'south'), 'part': 'head' if i(st.get('head_piece_bit')) else 'foot', 'occupied': 'false'}))
    # ---- signs
    if n.endswith('_standing_sign') or n == 'standing_sign' or n.endswith('_sign') and not n.endswith('_wall_sign') and 'hanging' not in n:
        wood = n.replace('_standing_sign', '').replace('standing_sign', 'oak').replace('_sign', '') or 'oak'
        if wood not in WOODS:
            wood = 'oak'
        return done(mc(wood + '_sign', {'rotation': str(i(st.get('ground_sign_direction')) % 16), 'waterlogged': 'false'}), sign(be))
    if n.endswith('_wall_sign') or n == 'wall_sign':
        wood = n.replace('_wall_sign', '').replace('wall_sign', 'oak') or 'oak'
        if wood not in WOODS:
            wood = 'oak'
        return done(mc(wood + '_wall_sign', {'facing': SIDE.get(i(st.get('facing_direction')), 'north'), 'waterlogged': 'false'}), sign(be))
    if n.endswith('_hanging_sign'):
        wood = n.replace('_hanging_sign', '')
        if wood not in WOODS:
            wood = 'oak'
        if st.get('attachment') == 'side' or (not i(st.get('hanging')) and i(st.get('facing_direction')) in SIDE and False):
            return done(mc(wood + '_wall_hanging_sign', {'facing': SIDE.get(i(st.get('facing_direction')), 'north'), 'waterlogged': 'false'}), sign(be))
        return done(mc(wood + '_hanging_sign', {'rotation': str(i(st.get('ground_sign_direction')) % 16), 'attached': b(st.get('attached_bit')), 'waterlogged': 'false'}), sign(be))
    # ---- banners
    if n in ('standing_banner', 'wall_banner'):
        col = DYE[15 - (i(be.get('Base')) % 16)]
        snbt = banner(be)
        if n == 'standing_banner':
            return done(mc(col + '_banner', {'rotation': str(i(st.get('ground_sign_direction')) % 16)}), snbt)
        return done(mc(col + '_wall_banner', {'facing': SIDE.get(i(st.get('facing_direction')), 'north')}), snbt)
    # ---- heads
    if n in ('skull', 'skeleton_skull', 'wither_skeleton_skull', 'zombie_head', 'creeper_head', 'player_head', 'dragon_head', 'piglin_head'):
        kinds = {0: 'skeleton_skull', 1: 'wither_skeleton_skull', 2: 'zombie_head', 3: 'player_head', 4: 'creeper_head', 5: 'dragon_head', 6: 'piglin_head'}
        kind = n if n != 'skull' else kinds.get(i(be.get('SkullType')), 'skeleton_skull')
        f = FACE.get(i(st.get('facing_direction')), 'up')
        if f in SIDE.values():
            return done(mc(kind.replace('skull', 'wall_skull').replace('_head', '_wall_head'), {'facing': f}))
        return done(mc(kind, {'rotation': str(int(round(float(be.get('Rotation', 0)) / 22.5)) % 16)}))
    # ---- pots
    if n == 'flower_pot':
        plant = (be.get('PlantBlock') or {}).get('name', '').replace('minecraft:', '') if isinstance(be.get('PlantBlock'), dict) else ''
        plant = {'deadbush': 'dead_bush', 'red_flower': 'poppy', 'yellow_flower': 'dandelion', 'tallgrass': 'fern', 'sapling': 'oak_sapling'}.get(plant, plant)
        if plant:
            return ['minecraft:potted_' + plant, 'minecraft:flower_pot', fb], None, ents, None
        return done(mc('flower_pot'))
    if n == 'cauldron':
        lvl = i(st.get('fill_level'))
        if lvl <= 0:
            return done(mc('cauldron'))
        if st.get('cauldron_liquid') == 'lava':
            return done(mc('lava_cauldron'))
        return done(mc('water_cauldron', {'level': '3' if lvl >= 5 else '2' if lvl >= 3 else '1'}))
    if n == 'chiseled_bookshelf':
        mask = i(st.get('books_stored'))
        p = {'facing': DIR4.get(i(st.get('direction')), 'south')}
        for s in range(6):
            p['slot_%d_occupied' % s] = 'true' if mask & (1 << s) else 'false'
        items = []
        for s in range(6):
            if mask & (1 << s):
                items.append({'Slot': s, 'id': 'minecraft:book', 'Count': 1})
        return done(mc(n, p), snbt_of({'Items': [dict(it, Slot=('%db' % it['Slot']), Count='1b') for it in items]}, raw=True))
    if n.endswith('_shelf'):
        w = wood_of(n) or 'oak'
        return done(mc(w + '_planks'))
    if n == 'note_block':
        return done(mc(n, {'note': str(min(24, i(be.get('note')))), 'powered': 'false'}))
    # ---- redstone
    if n == 'redstone_wire':
        return done(mc(n, {'power': str(min(15, i(st.get('redstone_signal'))))}))
    if n in ('unpowered_repeater', 'powered_repeater', 'repeater'):
        return done(mc('repeater', {'facing': OPP[DIR4.get(i(st.get('direction')), 'north')] if False else DIR4.get(i(st.get('direction')), 'north'),
                                    'delay': str(i(st.get('repeater_delay')) + 1), 'locked': 'false', 'powered': 'false'}))
    if n in ('unpowered_comparator', 'powered_comparator', 'comparator'):
        return done(mc('comparator', {'facing': DIR4.get(i(st.get('direction')), 'north'), 'mode': 'subtract' if i(st.get('output_subtract_bit')) else 'compare', 'powered': 'false'}))
    if n in ('daylight_detector', 'daylight_detector_inverted'):
        return done(mc('daylight_detector', {'inverted': 'true' if 'inverted' in n else 'false', 'power': str(i(st.get('redstone_signal')))}))
    if n == 'lit_redstone_lamp':
        return done(mc('redstone_lamp', {'lit': 'true'}))
    if n == 'tnt':
        return done(mc(n, {'unstable': 'false'}))
    if n in ('rail', 'golden_rail', 'powered_rail', 'detector_rail', 'activator_rail'):
        shapes = ['north_south', 'east_west', 'ascending_east', 'ascending_west', 'ascending_north', 'ascending_south', 'south_east', 'south_west', 'north_west', 'north_east']
        sh = shapes[min(9, i(st.get('rail_direction')))]
        if n == 'rail':
            return done(mc(n, {'shape': sh, 'waterlogged': 'false'}))
        return done(mc(n if n != 'golden_rail' else 'powered_rail', {'shape': sh if i(st.get('rail_direction')) < 6 else 'north_south', 'powered': b(st.get('rail_data_bit')), 'waterlogged': 'false'}))
    if n == 'trip_wire':
        return done(mc('tripwire', {'powered': b(st.get('powered_bit')), 'attached': b(st.get('attached_bit'))}))
    if n == 'tripwire_hook':
        return done(mc(n, {'facing': DIR4.get(i(st.get('direction')), 'north'), 'attached': b(st.get('attached_bit')), 'powered': b(st.get('powered_bit'))}))
    # ---- plants
    if n in ('tall_grass', 'large_fern', 'sunflower', 'lilac', 'rose_bush', 'peony', 'double_plant', 'tall_seagrass', 'pitcher_plant'):
        nn = 'tall_grass' if n == 'double_plant' else n
        return done(mc(nn, {'half': 'upper' if i(st.get('upper_block_bit')) else 'lower'}))
    if n in ('small_dripleaf_block', 'small_dripleaf'):
        return done(mc('small_dripleaf', {'half': 'upper' if i(st.get('upper_block_bit')) else 'lower', 'facing': st.get('minecraft:cardinal_direction', 'north'), 'waterlogged': 'false'}))
    if n == 'big_dripleaf':
        f = st.get('minecraft:cardinal_direction', 'north')
        if i(st.get('big_dripleaf_head')):
            return done(mc(n, {'facing': f, 'tilt': st.get('big_dripleaf_tilt', 'none'), 'waterlogged': 'false'}))
        return done(mc('big_dripleaf_stem', {'facing': f, 'waterlogged': 'false'}))
    if n == 'sea_pickle':
        return done(mc(n, {'pickles': str(i(st.get('cluster_count')) + 1), 'waterlogged': 'false'}))
    if n.endswith('candle') and 'cake' not in n:
        return done(mc(n, {'candles': str(i(st.get('candles')) + 1), 'lit': b(st.get('lit')), 'waterlogged': 'false'}))
    if n == 'cake':
        return done(mc(n, {'bites': str(min(6, i(st.get('bite_counter'))))}))
    if n == 'vine':
        bits = i(st.get('vine_direction_bits'))
        return done(mc(n, {'south': b(bits & 1), 'west': b(bits & 2), 'north': b(bits & 4), 'east': b(bits & 8), 'up': 'false'}))
    if n == 'glow_lichen':
        bits = i(st.get('multi_face_direction_bits'))
        return done(mc(n, {'down': b(bits & 1), 'up': b(bits & 2), 'north': b(bits & 4), 'south': b(bits & 8), 'west': b(bits & 16), 'east': b(bits & 32), 'waterlogged': 'false'}))
    if n == 'sculk_vein':
        bits = i(st.get('multi_face_direction_bits'))
        return done(mc(n, {'down': b(bits & 1), 'up': b(bits & 2), 'north': b(bits & 4), 'south': b(bits & 8), 'west': b(bits & 16), 'east': b(bits & 32), 'waterlogged': 'false'}))
    if n == 'pink_petals':
        return done(mc(n, {'flower_amount': str(min(4, i(st.get('growth')) + 1)), 'facing': st.get('minecraft:cardinal_direction', 'north')}))
    if n.endswith('_leaves') or n == 'leaves':
        nn = n if n != 'leaves' else 'oak_leaves'
        return done(mc(nn, {'persistent': 'true', 'waterlogged': 'false'}))
    if n == 'cave_vines':
        return done(mc(n, {'age': str(min(25, i(st.get('growing_plant_age')))), 'berries': 'false'}))
    if n in ('twisting_vines', 'weeping_vines'):
        return done(mc(n, {'age': str(min(25, i(st.get('twisting_vines_age', st.get('weeping_vines_age')))))}))
    if n in ('cactus', 'sugar_cane', 'kelp'):
        return done(mc(n, {'age': str(min(15 if n != 'kelp' else 25, i(st.get('age'))))}))
    if n == 'bamboo':
        return done(mc(n, {'age': '0', 'leaves': {'no_leaves': 'none', 'small_leaves': 'small', 'large_leaves': 'large'}.get(st.get('bamboo_leaf_size'), 'none'), 'stage': '0'}))
    if n == 'sweet_berry_bush':
        return done(mc(n, {'age': str(min(3, i(st.get('growth'))))}))
    if n == 'nether_wart':
        return done(mc(n, {'age': str(min(3, i(st.get('age'))))}))
    if n == 'snow':
        return done(mc(n, {'layers': str(min(8, i(st.get('height')) + 1))}))
    if n == 'snow_layer':
        return done(mc('snow', {'layers': str(min(8, i(st.get('height')) + 1))}))
    if n == 'pointed_dripstone':
        th = {'tip': 'tip', 'frustum': 'frustum', 'middle': 'middle', 'base': 'base', 'merge': 'tip_merge'}.get(st.get('dripstone_thickness', 'tip'), 'tip')
        return done(mc(n, {'thickness': th, 'vertical_direction': 'down' if i(st.get('hanging')) else 'up', 'waterlogged': 'false'}))
    if n == 'scaffolding':
        return done(mc(n, {'bottom': 'false', 'distance': '0', 'waterlogged': 'false'}))
    if n in ('seagrass', 'sea_grass'):
        return done(mc('seagrass'))
    if n.endswith('coral_fan') and n.startswith('dead') or n.endswith('coral_fan'):
        return done(mc(n, {'waterlogged': 'false'}))
    if n.endswith('coral_wall_fan'):
        return done(mc(n, {'facing': SIDE.get(i(st.get('coral_hang_type_bit')) and 2 or 2, 'north'), 'waterlogged': 'false'}))
    if n in ('hay_block', 'bone_block') or n.endswith(AXIS_BLOCKS):
        if 'pillar_axis' in st:
            nn = n
            return done(mc(nn, {'axis': axis_of(st)}))
    if n.endswith('_froglight') or n.endswith('_pillar'):
        return done(mc(n, {'axis': axis_of(st)}))
    if n == 'cobweb' or n == 'decorated_pot':
        return done(mc(n), container(be) if n == 'decorated_pot' else None)
    if n == 'mushroom_stem' or n.endswith('_mushroom_block') or n in ('brown_mushroom_block', 'red_mushroom_block'):
        return done(mc(n))
    if n == 'grass_block':
        return done(mc(n, {'snowy': 'false'}))
    # ---- default: same name, no states (colours, ores, plain blocks); unknown ones fall back to stone
    return done(mc(n))


def container(be):
    items = be.get('Items') or []
    if not items:
        return None
    out = []
    for it in items:
        if not isinstance(it, dict) or not it.get('Name'):
            continue
        n = it['Name']
        n = n.replace('ds:', 'jujutsuenhancement:', 1) if n.startswith('ds:') else n
        n = {'minecraft:web': 'minecraft:cobweb', 'minecraft:reeds': 'minecraft:sugar_cane', 'minecraft:waterlily': 'minecraft:lily_pad'}.get(n, n)
        e = {'Slot': '%db' % i(it.get('Slot')), 'id': n, 'Count': '%db' % max(1, i(it.get('Count'), 1))}
        tag = {}
        if n == 'minecraft:written_book' and isinstance(it.get('tag'), dict):
            t = it['tag']
            pages = [json.dumps({'text': p.get('text', '')}, ensure_ascii=False) for p in (t.get('pages') or []) if isinstance(p, dict)]
            tag = {'title': t.get('title', ''), 'author': t.get('author', ''), 'pages': pages, 'resolved': '1b'}
        elif i(it.get('Damage')) and n.split(':')[-1] in ('iron_sword', 'diamond_sword', 'golden_sword', 'stone_sword', 'wooden_sword', 'bow', 'iron_pickaxe', 'diamond_pickaxe'):
            tag = {'Damage': i(it.get('Damage'))}
        if tag:
            e['tag'] = tag
        out.append(e)
    return snbt_of({'Items': out}, raw=True) if out else None


def sign(be):
    def side(t):
        txt = (t or {}).get('Text', '') if isinstance(t, dict) else ''
        lines = (txt.split('\n') + ['', '', '', ''])[:4]
        return {'messages': [json.dumps({'text': l}, ensure_ascii=False) for l in lines], 'color': 'black', 'has_glowing_text': '0b'}
    return snbt_of({'front_text': side(be.get('FrontText')), 'back_text': side(be.get('BackText')), 'is_waxed': '%db' % i(be.get('IsWaxed'))}, raw=True)


def banner(be):
    pats = []
    for p in be.get('Patterns') or []:
        if isinstance(p, dict) and p.get('Pattern'):
            pats.append({'Pattern': p['Pattern'], 'Color': 15 - (i(p.get('Color')) % 16)})
    return snbt_of({'Patterns': pats}, raw=True) if pats else None


def snbt_of(v, raw=False):
    """compact SNBT of python dict/list/str/int; strings that end in b (e.g. 3b) and are digits are written as typed numbers"""
    def enc(x):
        if isinstance(x, dict):
            return '{' + ','.join('%s:%s' % (k, enc(v2)) for k, v2 in x.items()) + '}'
        if isinstance(x, list):
            return '[' + ','.join(enc(v2) for v2 in x) + ']'
        if isinstance(x, bool):
            return '1b' if x else '0b'
        if isinstance(x, int):
            return str(x)
        s = str(x)
        if raw and len(s) > 1 and s[:-1].lstrip('-').isdigit() and s[-1] == 'b':
            return s
        return json.dumps(s, ensure_ascii=False)
    return enc(v)


ENTITY_MAP = {'minecraft:villager_v2': 'minecraft:villager', 'minecraft:boat': 'minecraft:oak_boat', 'minecraft:chest_boat': 'minecraft:oak_chest_boat'}


def npc_data(e):
    """a dialogue NPC (minecraft:npc): its name, the text of the dialogue and the buttons with the commands they run -> a json object for the entity row"""
    if 'Actions' not in e and 'InterativeText' not in e:
        return None
    acts = []
    try:
        raw = e.get('Actions')
        for a in (json.loads(raw) if isinstance(raw, str) and raw.strip() else []):
            cmds = [d.get('cmd_line', '').strip() for d in a.get('data', []) if d.get('cmd_line', '').strip()]
            acts.append({'n': a.get('button_name', ''), 'c': cmds})
    except Exception:
        pass
    name = e.get('RawtextName') or e.get('CustomName') or ''
    return {'name': name, 'text': e.get('InterativeText') or '', 'act': acts}


def entities(st, ox=0, oy=0, oz=0):
    out = []
    for e in st.get('entities') or []:
        ident = e.get('identifier', '')
        pos = e.get('Pos') or [0, 0, 0]
        if len(pos) < 3:
            continue
        row = [ident, round(float(pos[0]) - ox, 3), round(float(pos[1]) - oy, 3), round(float(pos[2]) - oz, 3)]
        if ident == 'minecraft:item':
            it = e.get('Item') or {}
            n = it.get('Name')
            if not n:
                continue
            n = n.replace('ds:', 'jujutsuenhancement:', 1) if n.startswith('ds:') else n
            row.append(snbt_of({'Item': {'id': n, 'Count': '%db' % max(1, i(it.get('Count'), 1))}}, raw=True))
        elif ident in ('minecraft:item_frame', 'minecraft:glow_item_frame'):
            continue
        else:
            row[0] = ENTITY_MAP.get(ident, ident)
            row.append('')
            npc = npc_data(e)
            if npc:
                row.append(npc)
        out.append(row)
    return out


def frame_entities(r, ctx):
    """Bedrock's item frames are blocks with a block entity; Java's are entities"""
    return []


def rle(vals):
    out = []
    for v in vals:
        if out and out[-1][0] == v:
            out[-1][1] += 1
        else:
            out.append([v, 1])
    flat = []
    for v, c in out:
        flat += [v, c]
    return flat


def convert_structure(path):
    r = rd(open(path, 'rb').read())
    sx, sy, sz = r['size']
    st = r['structure']
    wo = [i(v) for v in (r.get('structure_world_origin') or [0, 0, 0])] + [0, 0, 0]
    ents = entities(st, wo[0], wo[1], wo[2])
    if 'default' not in st['palette']:
        return {'size': [sx, sy, sz], 'pal': [], 'b': [], 'en': ents} if ents else None
    pal = st['palette']['default']['block_palette']
    layers = st['block_indices']
    l0 = layers[0]
    l1 = layers[1] if len(layers) > 1 else None
    bpd = st['palette']['default'].get('block_position_data', {})
    ctx = Ctx(sx, sy, sz, l0, pal)
    keys, plist = {}, []
    cache = {}
    cells, be_out, cmd_out, frame_out = [], [], [], []
    for idx, pi in enumerate(l0):
        if pi < 0:
            cells.append(-1)
            continue
        p = pal[pi]
        data = bpd.get(str(idx), {}).get('block_entity_data') if bpd else None
        z = idx % sz
        y = (idx // sz) % sy
        x = idx // (sz * sy)
        nm = p['name']
        if nm == 'minecraft:structure_void':
            cells.append(-1)
            continue
        if nm in ('minecraft:frame', 'minecraft:glow_frame') and data is not None:
            f = FACE.get(i(p.get('states', {}).get('facing_direction')), 'north')
            it = (data.get('Item') or {}) if isinstance(data.get('Item'), dict) else {}
            fe = [('minecraft:glow_item_frame' if nm.endswith('glow_frame') else 'minecraft:item_frame'), x, y, z, f, it.get('Name', ''), i(data.get('ItemRotation'))]
            frame_out.append(fe)
        key = None
        if data is None and pi in cache:
            cands, bs, cm = cache[pi]
        else:
            cands, bs, es, cm = convert(nm, p.get('states', {}), data, ctx, x, y, z)
            if data is None:
                cache[pi] = (cands, bs, cm)
        k = tuple(cands)
        if k not in keys:
            keys[k] = len(plist)
            plist.append(cands)
        cells.append(keys[k])
        if bs:
            be_out.append([x, y, z, bs])
        if cm:
            cmd_out.append([x, y, z, cm])
    out = {'size': [sx, sy, sz], 'pal': plist, 'b': rle(cells)}
    if l1 is not None and any(v >= 0 and pal[v]['name'] in ('minecraft:water', 'minecraft:flowing_water') for v in set(l1)):
        out['w'] = rle([1 if v >= 0 and pal[v]['name'] in ('minecraft:water', 'minecraft:flowing_water') else 0 for v in l1])
    if be_out:
        out['be'] = be_out
    if ents:
        out['en'] = ents
    if cmd_out:
        out['cmd'] = cmd_out
    if frame_out:
        out['fr'] = frame_out
    return out


def main():
    bp, _, outdir = sys.argv[1], sys.argv[2], sys.argv[3]
    only = set(sys.argv[4:])
    os.makedirs(outdir, exist_ok=True)
    total = 0
    for f in sorted(glob.glob(bp + '/structures/**/*.mcstructure', recursive=True)):
        name = os.path.splitext(os.path.basename(f))[0]
        if only and name not in only:
            continue
        try:
            o = convert_structure(f)
        except Exception as ex:  # keep going: report it
            print('FAIL', name, repr(ex))
            continue
        if o is None:
            continue
        with open(os.path.join(outdir, name + '.json'), 'w') as fh:
            json.dump(o, fh, separators=(',', ':'), ensure_ascii=False)
        total += 1
        print(name, o['size'], 'pal', len(o['pal']), 'be', len(o.get('be', [])), 'en', len(o.get('en', [])), 'cmd', len(o.get('cmd', [])), 'fr', len(o.get('fr', [])))
    print('converted', total)


if __name__ == '__main__':
    main()
