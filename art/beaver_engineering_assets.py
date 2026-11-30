#!/usr/bin/env python3
"""Reproduce stockpiles, reinforced mud and non-coplanar perimeter dam openings.

Every timber is the supplied 4 x 4 x 32 cuboid, with its exact face UVs. Mud is
referenced by vanilla identifier; no Minecraft texture pixels are redistributed.
These meshes use the same production arbitrary-rotation baker as the lodge/dam.
"""
from __future__ import annotations

import copy
import json
from pathlib import Path
import random

from beaver_dam_assets import (ART, ASSETS, ATLAS_SHA, DISPLAY, REFERENCE, REFERENCE_SHA,
                               TEXTURES, cube, cube_vertices, editable, mud, public_cuboid,
                               quads_for_cube, rounded, sha, write)

LEFT, RIGHT, BOTTOM, TOP = 1, 2, 4, 8
FACING_ROTATIONS = {'north': 0, 'east': 90, 'south': 180, 'west': 270}


def timber(name, center, angles, source, *, bounded_pile=False):
    faces = {face: {'uv': list(data['uv']), 'material': 'log', 'rotation': data.get('rotation', 0)}
             for face, data in source['faces'].items()}
    piece = cube(name, center, (4, 4, 32), angles, 'log', faces)
    if bounded_pile:
        points = cube_vertices(piece)
        for axis in (0, 2):
            lo = min(p[axis] for p in points)
            hi = max(p[axis] for p in points)
            if hi - lo > 32.00001:
                raise ValueError(f'{name}: choose a different angle, never shrink the supplied timber')
            delta = max(-8 - lo, min(0, 24 - hi))
            for key in ('from', 'to', 'origin'):
                piece[key][axis] += delta
    return piece


def pile(level, source):
    pieces = [timber('permanent_cradle_left', (0, 2, 8), (0, 0, 0), source),
              timber('permanent_cradle_right', (16, 2, 8), (0, 0, 0), source)]
    rng = random.Random(111000 + level)
    layers = (0, 1, 3, 6)[level]
    for layer in range(layers):
        for row in range(4):
            # Whole logs overlap the two low runners. Higher levels become less orderly.
            yaw = (90 if layer % 2 == 0 else 0)
            if level >= 2:
                yaw += rng.choice((-1, 1)) * rng.uniform(19, 29 if level == 2 else 42)
            pitch = rng.uniform(-3.5, 3.5) if level == 3 else rng.uniform(-.8, .8) if level == 2 else 0
            roll = rng.uniform(-1.2, 1.2) if level == 3 else 0
            cross = -1 + row * 6
            center = (8 + rng.uniform(-.8, .8), 0, cross) if layer % 2 == 0 else (cross, 0, 8 + rng.uniform(-.8, .8))
            piece = timber(f'collected_log_layer_{layer + 1}_{row + 1}', center,
                           (pitch, yaw, roll), source, bounded_pile=True)
            # Unequal contacts stop crossing top faces from lying in precisely
            # the same plane (visible flicker in both game and software renders).
            bottom = 4 + layer * 4 + (row * .075 if level >= 2 else 0)
            points = cube_vertices(piece)
            rise = bottom - min(p[1] for p in points)
            for key in ('from', 'to', 'origin'):
                piece[key][1] += rise
            pieces.append(piece)
    return pieces


def reinforced_mud(variant, source, capped=False):
    height = 16 if capped else 14
    pieces = [mud('official_mud_bank', (8, height / 2, 8), (16, height, 16), (0, 0, 0))]
    for index, (height, yaw) in enumerate(((3, 24), (7, 112), (11, -37))):
        pieces.append(timber(f'through_timber_{index + 1}', (8, height, 8),
                             (.71 + index * .37, yaw + variant * 6.5, -.43 - index * .29), source))
    return pieces


def dam_border(variant, source):
    # Two-block logs lie parallel to flow at the opening's sides. Ordinary dam
    # logs extend across neighbouring cells and would otherwise cross the hole.
    rng = random.Random(111040 + variant)
    pieces = [mud('packed_abutment', (8, 8, 8), (15.6, 15.6, 16), (0, 0, 0))]
    for layer in range(4):
        for column in range(4):
            piece = timber(f'parallel_flow_log_{layer}_{column}',
                           (2 + column * 4, 2 + layer * 4, 8 + rng.uniform(-2, 2)),
                           (rng.uniform(.7, 1.8) * (-1 if column % 2 else 1),
                            rng.uniform(.8, 1.7) * (-1 if layer % 2 else 1),
                            rng.uniform(.4, 1.3)), source)
            # Keep these whole angled logs inside the abutment's cross-channel
            # width, so a side timber cannot protrude across the open passage.
            points = cube_vertices(piece)
            lo, hi = min(p[0] for p in points), max(p[0] for p in points)
            shift = max(-lo, min(0, 16 - hi))
            for key in ('from', 'to', 'origin'): piece[key][0] += shift
            pieces.append(piece)
    return pieces


def opening(rim, source):
    pieces = []
    # A two-block timber can legitimately overlap the next frame cell. Giving
    # its whole cuboid a genuine crossed angle avoids coincident side planes
    # across rows, columns AND the dam's thickness; a tiny depth bias did not.
    # Mud strips are trimmed at joints, and have different shallow packing
    # angles. Thus even adjacent standalone rim15 items cannot emit duplicate
    # top/bottom or left/right binding faces at their shared boundary.
    lower = 1.4 if rim & BOTTOM else 0
    upper = 14.6 if rim & TOP else 16
    for bit, label, position in ((LEFT, 'left', 0), (RIGHT, 'right', 16)):
        if rim & bit:
            angles = (.31, .47, .73) if bit == LEFT else (-.61, .23, -.41)
            pieces.append(mud(f'{label}_mud_binding', (position, (lower + upper) / 2, 8),
                              (2.8, upper - lower, 16), angles))
            for z in (2, 14):
                side = -1 if bit == LEFT else 1
                front = -1 if z == 2 else 1
                piece = timber(f'{label}_upright_{z}', (position, 8, z + front * .35),
                               (90 + front * 1.37, side * .83, side * front * 1.91), source)
                points = cube_vertices(piece)
                shift = (1.55 - max(p[0] for p in points)) if bit == LEFT else (14.45 - min(p[0] for p in points))
                for key in ('from', 'to', 'origin'): piece[key][0] += shift
                pieces.append(piece)
    for bit, label, position in ((BOTTOM, 'bottom', 0), (TOP, 'top', 16)):
        if rim & bit:
            angles = (-.43, -.29, .53) if bit == BOTTOM else (.71, .19, -.37)
            pieces.append(mud(f'{label}_mud_binding', (8, position, 8), (16, 2.8, 16), angles))
            for z in (2, 14):
                side = -1 if bit == BOTTOM else 1
                front = -1 if z == 2 else 1
                piece = timber(f'{label}_crossbar_{z}', (8, position, z + front * .6),
                               (side * 1.13, 90 + front * 1.67, side * front * 1.79), source)
                points = cube_vertices(piece)
                shift = (1.5 - max(p[1] for p in points)) if bit == BOTTOM else (14.5 - min(p[1] for p in points))
                for key in ('from', 'to', 'origin'): piece[key][1] += shift
                pieces.append(piece)
    return pieces


def export(name, pieces, atlas, *, particle='log', facts=None):
    quads = []
    for index, piece in enumerate(pieces):
        piece['source_element'] = index
        quads.extend(quads_for_cube(piece))
    points = [p for quad in quads for p in quad['vertices']]
    bounds = {'from': rounded(min(p[i] for p in points) for i in range(3)),
              'to': rounded(max(p[i] for p in points) for i in range(3))}
    mesh = {'format_version': 1, 'textures': TEXTURES, 'particle': particle,
            'source_reference': 'art/beaver_structures/reference/long-log.json',
            'model_name': name, 'source_log_dimensions': [4, 4, 32], 'log_scale': 1,
            'bounds': bounds, 'cuboids': [public_cuboid(p) for p in pieces], 'quads': quads,
            **(facts or {})}
    wrapper = {'parent': 'minecraft:block/block', 'ambientocclusion': True,
               'textures': {**TEXTURES, 'particle': TEXTURES[particle]},
               'display': DISPLAY, 'elements': []}
    write(ASSETS / f'models/block/{name}_mesh.json', mesh)
    write(ASSETS / f'models/block/{name}.json', wrapper)
    write(ART / f'{name}.bbmodel', editable(name, pieces, atlas))
    return {'logs': sum(p['role'] == 'log' for p in pieces), 'quads': len(quads),
            'bounds': bounds, 'runtime_mesh': f'models/block/{name}_mesh.json',
            'blockbench': name + '.bbmodel', **(facts or {})}


def block_loot(name, item, count=1):
    entry = {'type': 'minecraft:item', 'name': item}
    if count != 1:
        entry['functions'] = [{'function': 'minecraft:set_count', 'count': count}]
    write(ASSETS.parents[1] / f'data/riversandroots/loot_table/blocks/{name}.json',
          {'type': 'minecraft:block', 'pools': [{'rolls': 1, 'entries': [entry],
                                               'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})


def generate():
    reference, atlas = REFERENCE / 'long-log.json', REFERENCE / 'long-log.png'
    if sha(reference) != REFERENCE_SHA or sha(atlas) != ATLAS_SHA:
        raise ValueError('The supplied full-size source model and log atlas must remain byte-exact.')
    if sha(ASSETS / 'textures/block/beaver_long_log.png') != ATLAS_SHA:
        raise ValueError('The runtime log atlas must remain byte-exact.')
    source = json.loads(reference.read_text())['elements'][0]
    if [source['to'][i] - source['from'][i] for i in range(3)] != [4, 4, 32]:
        raise ValueError('Expected the exact two-block-long source log.')
    atlas_bytes = atlas.read_bytes()
    models = {}
    stock_states, mud_states, hole_states = {}, {}, {}
    tier_names = ('empty', 'low', 'stocked', 'overflowing')
    for level, tier in enumerate(tier_names):
        name = 'beaver_stockpile_' + tier
        models[name] = export(name, pile(level, source), atlas_bytes,
                              facts={'level': level, 'tier': tier,
                                     'permanent_cradle_logs': 2, 'collision_height': (4, 8, 16, 28)[level]})
        for facing, rotation in FACING_ROTATIONS.items():
            stock_states[f'facing={facing},level={level}'] = {'model': 'riversandroots:block/' + name, 'y': rotation}
    for variant in range(4):
        name = 'beaver_reinforced_mud' + ('' if variant == 0 else f'_alt{variant}')
        models[name] = export(name, reinforced_mud(variant, source), atlas_bytes, particle='mud',
                              facts={'variant': variant, 'collision_body': [0, 0, 0, 16, 14, 16]})
        capped_name = name + '_capped'
        models[capped_name] = export(capped_name, reinforced_mud(variant, source, capped=True), atlas_bytes,
                                    particle='mud', facts={'variant': variant, 'capped': True,
                                                          'collision_body': [0, 0, 0, 16, 16, 16]})
        border_name = 'beaver_dam_border' + ('' if variant == 0 else f'_alt{variant}')
        models[border_name] = export(border_name, dam_border(variant, source), atlas_bytes, particle='mud',
                                     facts={'variant': variant, 'flow': 'north', 'width_bounds': [0, 16]})
    for facing, rotation in FACING_ROTATIONS.items():
        for capped in (False, True):
            mud_states[f'capped={str(capped).lower()},facing={facing}'] = [
                {'model': 'riversandroots:block/beaver_reinforced_mud' + ('' if v == 0 else f'_alt{v}')
                          + ('_capped' if capped else ''),
                 'y': rotation, 'weight': 1} for v in range(4)]
    for rim in range(16):
        name = f'beaver_dam_opening_rim{rim}'
        if rim:
            models[name] = export(name, opening(rim, source), atlas_bytes, particle='mud',
                                  facts={'rim': rim, 'rim_bits': {'left': LEFT, 'right': RIGHT, 'bottom': BOTTOM, 'top': TOP},
                                         'facing': 'north', 'clearance_intrusion': 2})
        else:
            write(ASSETS / f'models/block/{name}.json', {
                'parent': 'minecraft:block/block', 'ambientocclusion': False,
                'textures': {**TEXTURES, 'particle': 'minecraft:block/mud'}, 'elements': []})
        for facing, rotation in FACING_ROTATIONS.items():
            # WATERLOGGED changes fluid state only; all 128 states use the same open geometry.
            hole_states[f'facing={facing},rim={rim}'] = {'model': 'riversandroots:block/' + name, 'y': rotation}
    write(ASSETS / 'blockstates/beaver_stockpile.json', {'variants': stock_states})
    write(ASSETS / 'blockstates/beaver_reinforced_mud.json', {'variants': mud_states})
    write(ASSETS / 'blockstates/beaver_dam_opening.json', {'variants': hole_states})
    for item, model in (('beaver_stockpile', 'beaver_stockpile_stocked'),
                        ('beaver_reinforced_mud', 'beaver_reinforced_mud'),
                        ('beaver_dam_opening', 'beaver_dam_opening_rim15')):
        write(ASSETS / f'models/item/{item}.json', {'parent': 'riversandroots:block/' + model})
    # Do not silently close the old wet rows on upgrade. Only the bounded migration
    # sets SOLID=true after it has reserved and installed an explicit opening.
    dry = [{'model': 'riversandroots:block/beaver_dam' + ('' if v == 0 else f'_alt{v}'),
            'y': v * 90, 'weight': 1} for v in range(4)]
    legacy = [{'model': 'riversandroots:block/beaver_dam_waterlogged' + ('' if v == 0 else f'_alt{v}'),
               'y': v * 90, 'weight': 1} for v in range(4)]
    dam_states = {'solid=false,waterlogged=true': legacy,
                  'border=false,solid=false,waterlogged=false': dry,
                  'border=false,solid=true,waterlogged=false': dry,
                  'border=false,solid=true,waterlogged=true': dry}
    for facing, rotation in FACING_ROTATIONS.items():
        border_models = [{'model': 'riversandroots:block/beaver_dam_border' + ('' if v == 0 else f'_alt{v}'),
                          'y': rotation, 'weight': 1} for v in range(4)]
        for suffix in ('solid=false,waterlogged=false', 'solid=true,waterlogged=false', 'solid=true,waterlogged=true'):
            dam_states[f'border=true,facing={facing},{suffix}'] = border_models
    write(ASSETS / 'blockstates/beaver_dam.json', {'variants': dam_states})
    block_loot('beaver_reinforced_mud', 'minecraft:mud')
    block_loot('beaver_dam_opening', 'minecraft:stick', 3)
    block_loot('beaver_stockpile', 'riversandroots:beaver_stockpile')
    write(ASSETS.parents[1] / 'data/riversandroots/recipe/beaver_stockpile.json', {
        'type': 'minecraft:crafting_shaped', 'category': 'misc', 'pattern': ['S S', 'LLL', 'S S'],
        'key': {'S': {'item': 'minecraft:stick'}, 'L': {'tag': 'minecraft:logs'}},
        'result': {'id': 'riversandroots:beaver_stockpile', 'count': 1}})
    write(ASSETS.parents[1] / 'data/riversandroots/advancement/recipes/beaver_stockpile.json', {
        'parent': 'minecraft:recipes/root',
        'criteria': {'has_material': {'trigger': 'minecraft:inventory_changed',
                                      'conditions': {'items': [{'items': ['minecraft:stick']}]}}},
        'requirements': [['has_material']], 'rewards': {'recipes': ['riversandroots:beaver_stockpile']}})
    for tool, names in {'axe': ['beaver_stockpile', 'beaver_dam_opening'],
                        'shovel': ['beaver_reinforced_mud']}.items():
        path = ASSETS.parents[1] / f'data/minecraft/tags/block/mineable/{tool}.json'
        tag = json.loads(path.read_text())
        for name in names:
            value = 'riversandroots:' + name
            if value not in tag['values']: tag['values'].append(value)
        write(path, tag)
    for language in ('en_us', 'en_gb'):
        path = ASSETS / f'lang/{language}.json'
        strings = json.loads(path.read_text())
        strings.update({'block.riversandroots.beaver_stockpile': 'Beaver Stockpile',
                        'block.riversandroots.beaver_reinforced_mud': 'Timber-Reinforced Mud',
                        'block.riversandroots.beaver_dam_opening': 'Beaver Dam Opening'})
        write(path, strings)
    manifest = {'release': '1.14.0', 'source_log_sha256': REFERENCE_SHA, 'source_atlas_sha256': ATLAS_SHA,
                'source_dimensions': [4, 4, 32], 'source_dimensions_blocks': [.25, .25, 2],
                'log_scale': 1, 'log_uvs_copied_exactly': True,
                'mud_material': 'minecraft:block/mud', 'mud_texture_pixels_embedded': False,
                'source_atlas_pixels_changed': False, 'stockpile_footprint': [-8, 24],
                'opening_clearance_blocks': {'2x1': [1.75, .75], '2x2': [1.75, 1.75], '3x2': [2.75, 1.75]},
                'models': models}
    write(ART / 'engineering-art-provenance.json', manifest)
    return manifest


if __name__ == '__main__':
    result = generate()
    print(json.dumps({'release': result['release'], 'models': len(result['models']),
                      'logs_per_stockpile': {name: value['logs'] for name, value in result['models'].items()
                                            if name.startswith('beaver_stockpile')}}, indent=2))
