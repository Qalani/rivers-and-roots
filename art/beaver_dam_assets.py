#!/usr/bin/env python3
"""Full-size, freely rotated timber dams using the user's exact 4 x 4 x 32 log.

The source atlas and UV rectangles are retained. Waterlogged timbers are recessed
into the sill foundation instead of compressed into miniature sticks.
"""
from __future__ import annotations

import base64
import copy
import hashlib
import json
from pathlib import Path
import random
import uuid

try:
    from .beaver_lodge_importer import euler_matrix, cube_vertices, quads_for_cube, rounded
except ImportError:
    from beaver_lodge_importer import euler_matrix, cube_vertices, quads_for_cube, rounded

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/riversandroots'
ART = ROOT / 'art/beaver_structures'
REFERENCE = ART / 'reference'
ATLAS_SHA = '7e414b3e48cc10b3cab45f1f8f1e3d734fc3a43aa6a0a856b078030bf17c5892'
REFERENCE_SHA = '03a0e5a8f0849ff279441ce6d7cd5c6c68ef859bf7effc7b40050307973dcd45'
TEXTURES = {'log': 'riversandroots:block/beaver_long_log', 'mud': 'minecraft:block/mud'}
DISPLAY = {
    'gui': {'rotation': [30, 225, 0], 'translation': [0, 0, 0], 'scale': [.35, .35, .35]},
    'ground': {'rotation': [0, 0, 0], 'translation': [0, 2, 0], 'scale': [.2, .2, .2]},
    'fixed': {'rotation': [0, 0, 0], 'translation': [0, 0, 0], 'scale': [.3, .3, .3]},
    'thirdperson_righthand': {'rotation': [75, 45, 0], 'translation': [0, 2.5, 0], 'scale': [.25, .25, .25]},
    'firstperson_righthand': {'rotation': [0, 45, 0], 'translation': [0, 0, 0], 'scale': [.25, .25, .25]},
    'firstperson_lefthand': {'rotation': [0, 225, 0], 'translation': [0, 0, 0], 'scale': [.25, .25, .25]},
}


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2) + '\n')


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def cube(name, center, dimensions, angles, role, faces):
    return {'name': name, 'from': [center[i] - dimensions[i] / 2 for i in range(3)],
            'to': [center[i] + dimensions[i] / 2 for i in range(3)],
            'origin': list(center), 'matrix': euler_matrix(angles), 'angles': list(angles),
            'role': role, 'faces': copy.deepcopy(faces)}


def shift_y(piece, amount):
    for key in ('from', 'to', 'origin'):
        piece[key][1] += amount


def log(name, x, z, angles, source, *, bottom=None, top=None):
    faces = {face: {'uv': list(value['uv']), 'material': 'log', 'rotation': value.get('rotation', 0)}
             for face, value in source['faces'].items()}
    piece = cube(name, (x, 0, z), (4, 4, 32), angles, 'log', faces)
    points = cube_vertices(piece)
    if bottom is not None:
        shift_y(piece, bottom - min(point[1] for point in points))
    elif top is not None:
        shift_y(piece, top - max(point[1] for point in points))
    else:
        raise ValueError('A timber must be positioned by its bottom or top.')
    return piece


def mud(name, center, dimensions, angles):
    faces = {}
    for face in ('north', 'south', 'east', 'west', 'up', 'down'):
        width, height = ((dimensions[0], dimensions[1]) if face in ('north', 'south') else
                         (dimensions[2], dimensions[1]) if face in ('east', 'west') else
                         (dimensions[0], dimensions[2]))
        faces[face] = {'uv': [0, 0, min(width, 16), min(height, 16)], 'material': 'mud', 'rotation': 0}
    return cube(name, center, dimensions, angles, 'mud', faces)


def dry_dam(variant, source):
    rng = random.Random(84190 + variant * 113)
    pieces = [
        mud('mud_lower_shoulder', (8.0, 2.0, 8.0), (14.4, 4.4, 13.4), (2.3, 3.7 + variant, -1.1)),
        mud('mud_packed_core', (8.2, 7.2, 7.8), (12.8, 7.4, 11.8), (-1.8, -3.1 - variant, 2.2)),
        mud('mud_recessed_crest', (8.1, 12.0, 8.0), (9.7, 3.6, 10.1), (-4.1, 7.9 + variant, 3.2)),
    ]
    for side, z in (('front', 1.35), ('back', 14.65)):
        for layer, y in enumerate((3.0, 7.3, 11.3)):
            pieces.append(mud(f'mud_{side}_seam_{layer}',
                              (8 + rng.uniform(-.5, .5), y, z),
                              (12.5 + rng.uniform(-.8, .8), 2.5, 3.6),
                              (rng.uniform(4, 8), rng.uniform(-7, 7), rng.uniform(-3, 3))))
    # Whole two-block timbers cross the cell seams and read as one interwoven dam.
    for side, z in (('front', 1.2), ('back', 14.8)):
        for layer, bottom in enumerate((.08, 4.3, 8.35)):
            angles = (rng.uniform(3.5, 6.0), rng.uniform(78, 102), rng.uniform(4.0, 8.5))
            pieces.append(log(f'log_{side}_course_{layer}', 8 + rng.uniform(-1.1, 1.1),
                              z + rng.uniform(-.6, .6), angles, source,
                              bottom=bottom + rng.uniform(-.12, .12)))
    pieces.extend([
        log('log_binding_left', 1.9, 8.0, (3.8 + variant * .37, 14.3 + variant * 2.1, 1.7), source, bottom=3.1),
        log('log_binding_right', 14.0, 8.5, (-4.7, -12.8 - variant * 1.8, 2.3 + variant * .29), source, bottom=6.0),
        log('log_crossed_crest_a', 7.5, 5.3, (7.1, 67.4 + variant * 3.1, 2.8), source, top=17.2 + variant * .12),
        log('log_crossed_crest_b', 8.7, 10.8, (-3.4 - variant * .17, -21.9 - variant * 2.3, 1.9), source, top=17.75 + variant * .08),
    ])
    return pieces


def wet_dam(variant, source):
    # Recessed full logs retain their 4-unit thickness. Their total vertical span
    # stays within -3..2, keeping an 11-unit passage even between stacked wet rows.
    pieces = [mud('mud_submerged_foundation', (8, .35, 8), (15.8, .8, 15.6), (.7, 2.3 + variant * .9, .9))]
    positions = ((8.2, 3.1, (1.1, 87.6, .45), 1.70),
                 (4.5, 8.1, (-.7, 14.8, .3), 1.82),
                 (10.2, 11.6, (.5, -47.1, -.4), 1.94))
    for index, (x, z, angles, top) in enumerate(positions):
        adjusted = (angles[0] + variant * .021, angles[1] + variant * 1.73, angles[2] - variant * .017)
        pieces.append(log(f'log_recessed_sill_{index}', x + (variant - 1.5) * .19,
                          z + (variant % 2) * .21, adjusted, source, top=top))
    pieces.extend([
        mud('mud_between_lower_logs_a', (4.0, .65, 6.6), (5.8, .7, 4.6), (1.3, 11.2 + variant, -.7)),
        mud('mud_between_lower_logs_b', (11.1, .70, 10.1), (5.2, .8, 5.1), (-1.1, -8.1 - variant, .8)),
    ])
    return pieces


def public_cuboid(piece):
    return {'name': piece['name'], 'from': rounded(piece['from']), 'to': rounded(piece['to']),
            'origin': rounded(piece['origin']), 'rotation': rounded(piece['angles']),
            'role': piece['role'], 'faces': copy.deepcopy(piece['faces'])}


def editable(name, pieces, atlas):
    def uid(value):
        return str(uuid.uuid5(uuid.NAMESPACE_URL, 'riversandroots:full-size-dam/' + name + '/' + value))
    elements = []
    children = {'Full-size source logs': [], 'Recessed mud packing': []}
    for piece in pieces:
        element = public_cuboid(piece)
        element.update({'uuid': uid(piece['name']), 'type': 'cube', 'box_uv': False, 'autouv': 0, 'rescale': False})
        element.pop('role')
        for face in element['faces'].values():
            face['texture'] = 0 if face.pop('material') == 'log' else 1
        elements.append(element)
        children['Full-size source logs' if piece['role'] == 'log' else 'Recessed mud packing'].append(element['uuid'])
    return {
        'meta': {'format_version': '5.0', 'model_format': 'java_block', 'box_uv': False},
        'name': name, 'parent': 'minecraft:block/block', 'java_block_version': '26.3',
        'ambientocclusion': True, 'resolution': {'width': 16, 'height': 16}, 'elements': elements,
        'groups': [{'name': label, 'uuid': uid('group:' + label), 'origin': [8, 8, 8],
                    'rotation': [0, 0, 0], 'export': True, 'visibility': True, 'children': [], 'color': index}
                   for index, label in enumerate(children)],
        'outliner': [{'uuid': uid('group:' + label), 'isOpen': True, 'children': ids} for label, ids in children.items()],
        'textures': [
            {'uuid': uid('texture-log'), 'id': '0', 'name': 'long-log.png', 'namespace': 'riversandroots',
             'folder': 'block', 'width': 64, 'height': 64, 'uv_width': 16, 'uv_height': 16,
             'source': 'data:image/png;base64,' + base64.b64encode(atlas).decode()},
            {'uuid': uid('texture-mud'), 'id': '1', 'name': 'mud.png', 'namespace': 'minecraft',
             'folder': 'block', 'width': 16, 'height': 16, 'uv_width': 16, 'uv_height': 16,
             'path': 'minecraft/textures/block/mud.png', 'internal': False},
        ], 'display': DISPLAY,
    }


def generate():
    reference = REFERENCE / 'long-log.json'
    atlas = REFERENCE / 'long-log.png'
    if sha(reference) != REFERENCE_SHA or sha(atlas) != ATLAS_SHA:
        raise ValueError('Keep the supplied full-size log and atlas byte-exact.')
    source = json.loads(reference.read_text())['elements'][0]
    dimensions = [source['to'][i] - source['from'][i] for i in range(3)]
    if dimensions != [4, 4, 32]:
        raise ValueError('Expected the supplied 4 x 4 x 32 source log.')
    if sha(ASSETS / 'textures/block/beaver_long_log.png') != ATLAS_SHA:
        raise ValueError('The installed runtime atlas must remain the supplied PNG.')
    manifest = {'release': '1.8.4', 'source_log_sha256': REFERENCE_SHA, 'source_atlas_sha256': ATLAS_SHA,
                'source_dimensions': dimensions, 'source_dimensions_blocks': [.25, .25, 2],
                'log_scale': 1, 'log_uvs_copied_exactly': True, 'mud_material': 'minecraft:block/mud',
                'wet_sill_max_y': 2, 'wet_stacked_passage_from_y': 2, 'wet_stacked_passage_to_y': 13,
                'mud_texture_pixels_embedded': False, 'source_atlas_pixels_changed': False, 'models': {}}
    states = {'waterlogged=false': [], 'waterlogged=true': []}
    for variant in range(4):
        for wet in (False, True):
            suffix = '' if variant == 0 else '_alt' + str(variant)
            name = 'beaver_dam' + ('_waterlogged' if wet else '') + suffix
            pieces = wet_dam(variant, source) if wet else dry_dam(variant, source)
            quads = []
            for index, piece in enumerate(pieces):
                piece['source_element'] = index
                quads.extend(quads_for_cube(piece))
            points = [point for quad in quads for point in quad['vertices']]
            bounds = {'from': rounded(min(point[i] for point in points) for i in range(3)),
                      'to': rounded(max(point[i] for point in points) for i in range(3))}
            if wet and not (-3.0 <= bounds['from'][1] and bounds['to'][1] <= 2.0):
                raise ValueError('Full-size wet logs must retain the stacked swimming passage: ' + name)
            mesh = {'format_version': 1, 'textures': TEXTURES, 'particle': 'mud', 'display': DISPLAY,
                    'source_reference': 'art/beaver_structures/reference/long-log.json', 'model_name': name,
                    'waterlogged': wet, 'source_log_dimensions': dimensions, 'log_scale': 1,
                    'bounds': bounds, 'cuboids': [public_cuboid(piece) for piece in pieces], 'quads': quads}
            wrapper = {'parent': 'minecraft:block/block', 'ambientocclusion': True,
                       'textures': {**TEXTURES, 'particle': 'minecraft:block/mud'},
                       'display': DISPLAY, 'elements': []}
            write(ASSETS / f'models/block/{name}_mesh.json', mesh)
            write(ASSETS / f'models/block/{name}.json', wrapper)
            write(ART / f'{name}.bbmodel', editable(name, pieces, atlas.read_bytes()))
            states['waterlogged=' + str(wet).lower()].append(
                {'model': 'riversandroots:block/' + name, 'y': variant * 90, 'weight': 1})
            manifest['models'][name] = {'cuboids': len(pieces), 'logs': sum(p['role'] == 'log' for p in pieces),
                                        'mud_pieces': sum(p['role'] == 'mud' for p in pieces), 'quads': len(quads),
                                        'bounds': bounds, 'runtime_mesh': f'models/block/{name}_mesh.json',
                                        'blockbench': name + '.bbmodel'}
    write(ASSETS / 'blockstates/beaver_dam.json', {'variants': states})
    write(ASSETS / 'models/item/beaver_dam.json', {'parent': 'riversandroots:block/beaver_dam'})
    write(ART / 'dam-art-provenance.json', manifest)
    return manifest


if __name__ == '__main__':
    print(json.dumps(generate(), indent=2))
