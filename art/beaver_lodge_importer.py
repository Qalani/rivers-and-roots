#!/usr/bin/env python3
"""Import the user's free-rotation lodge faithfully for the 1.21.1 client mesh.

No source pixels are changed. The original 42 cubes use one approved common fit
transform. A hollow, faceted mud shell replaces the former rectangular liner;
recessed backing never enters the usable room or its vaulted ceiling.
"""
from __future__ import annotations

import base64
from collections import Counter
import copy
import hashlib
import itertools
import json
import math
from pathlib import Path
import uuid

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/riversandroots'
ART = ROOT / 'art/beaver_structures'
REFERENCE = ART / 'reference'
MESH_PATH = ASSETS / 'models/block/beaver_lodge_mesh.json'
SOURCE_JSON_HASH = 'd167e439cc3d8446f17b1edbcb3ac4e3beb6c1285b801e42d95593561f828627'
SOURCE_BB_HASH = 'a6a223039e559aac534544d193c7455ae8d124c2dff0a50cad33d8400604b11f'
ATLAS_HASH = '7e414b3e48cc10b3cab45f1f8f1e3d734fc3a43aa6a0a856b078030bf17c5892'
SCALE = .875
YAW = 180
TRANSLATION = (15.900614689852942, 7.066820081720807, 16.161409802510857)
GLOBAL_ROTATION = ((-1., 0., 0.), (0., 1., 0.), (0., 0., -1.))
CORRIDOR = ((1., 1., -16.), (15., 13., 15.))
ROOF_X = (0., 1., 4., 8., 12., 15., 16.)
ROOF_HEIGHT = (12.5, 13.4, 15.0, 16.6, 14.8, 13.4, 12.5)
ROOF_Z = (0., 4., 10., 15., 16.)
ROOF_OFFSET = (0., .1, -.15, -.25, -.4)
LINING_THICKNESS = .8
TEXTURES = {'log': 'riversandroots:block/beaver_long_log', 'mud': 'minecraft:block/mud'}
DISPLAY = {
    'gui': {'rotation': [30, 225, 0], 'translation': [0, -1, 0], 'scale': [.25, .25, .25]},
    'ground': {'rotation': [0, 0, 0], 'translation': [0, 2, 0], 'scale': [.2, .2, .2]},
    'fixed': {'rotation': [0, 0, 0], 'translation': [0, 0, 0], 'scale': [.25, .25, .25]},
    'thirdperson_righthand': {'rotation': [75, 45, 0], 'translation': [0, 2.5, 0], 'scale': [.225, .225, .225]},
    'firstperson_righthand': {'rotation': [0, 45, 0], 'translation': [0, 0, 0], 'scale': [.225, .225, .225]},
    'firstperson_lefthand': {'rotation': [0, 225, 0], 'translation': [0, 0, 0], 'scale': [.225, .225, .225]},
}
NORMALS = {'north': (0., 0., -1.), 'east': (1., 0., 0.), 'south': (0., 0., 1.),
           'west': (-1., 0., 0.), 'up': (0., 1., 0.), 'down': (0., -1., 0.)}
# Vertices follow outward winding, starting at each texture's upper-left corner.
FACE_CORNERS = {
    'north': ((1, 1, 0), (1, 0, 0), (0, 0, 0), (0, 1, 0)),
    'east': ((1, 1, 1), (1, 0, 1), (1, 0, 0), (1, 1, 0)),
    'south': ((0, 1, 1), (0, 0, 1), (1, 0, 1), (1, 1, 1)),
    'west': ((0, 1, 0), (0, 0, 0), (0, 0, 1), (0, 1, 1)),
    'up': ((0, 1, 0), (0, 1, 1), (1, 1, 1), (1, 1, 0)),
    'down': ((0, 0, 1), (0, 0, 0), (1, 0, 0), (1, 0, 1)),
}


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2) + '\n')


def rounded(values):
    return [round(float(v), 9) for v in values]


def dot(a, b):
    return sum(x * y for x, y in zip(a, b))


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2],
            a[0] * b[1] - a[1] * b[0])


def mul(matrix, vector):
    return [dot(row, vector) for row in matrix]


def matrix_product(a, b):
    return [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]


def euler_matrix(angles):
    """Blockbench's ZYX Euler order: Rz * Ry * Rx, applied around the saved pivot."""
    x, y, z = map(math.radians, angles)
    cx, sx, cy, sy, cz, sz = math.cos(x), math.sin(x), math.cos(y), math.sin(y), math.cos(z), math.sin(z)
    return matrix_product(((cz, -sz, 0), (sz, cz, 0), (0, 0, 1)),
                          matrix_product(((cy, 0, sy), (0, 1, 0), (-sy, 0, cy)),
                                         ((1, 0, 0), (0, cx, -sx), (0, sx, cx))))


def matrix_euler(matrix):
    y = math.asin(max(-1., min(1., -matrix[2][0])))
    if abs(matrix[2][0]) < .9999999:
        x, z = math.atan2(matrix[2][1], matrix[2][2]), math.atan2(matrix[1][0], matrix[0][0])
    else:
        x, z = 0., math.atan2(-matrix[0][1], matrix[1][1])
    return [math.degrees(value) for value in (x, y, z)]


def fitted(point):
    rotated = mul(GLOBAL_ROTATION, point)
    return [SCALE * rotated[i] + TRANSLATION[i] for i in range(3)]


def source_cube(element, source_index):
    rotation = element.get('rotation', {})
    angles = [rotation.get(axis, 0) for axis in 'xyz']
    pivot = rotation.get('origin', [0, 0, 0])
    new_pivot = fitted(pivot)
    # Local offsets stay in the cube's original axes. The common yaw is composed
    # into its orientation, so even off-centre original pivots stay exact.
    cube = {
        'name': ('source_log_' if source_index < 19 else 'source_mud_') + str(source_index),
        'from': [new_pivot[i] + SCALE * (element['from'][i] - pivot[i]) for i in range(3)],
        'to': [new_pivot[i] + SCALE * (element['to'][i] - pivot[i]) for i in range(3)],
        'origin': new_pivot,
        'matrix': matrix_product(GLOBAL_ROTATION, euler_matrix(angles)),
        'faces': {face: {'uv': list(value['uv']), 'material': 'log' if value['texture'] == '#1' else 'mud',
                         'rotation': value.get('rotation', 0)} for face, value in element['faces'].items()},
        'role': 'source', 'source_element': source_index,
    }
    return cube


def obb(cube):
    pivot, matrix = cube['origin'], cube['matrix']
    midpoint = [(cube['from'][i] + cube['to'][i]) / 2 for i in range(3)]
    rotated = mul(matrix, [midpoint[i] - pivot[i] for i in range(3)])
    center = [pivot[i] + rotated[i] for i in range(3)]
    half = [(cube['to'][i] - cube['from'][i]) / 2 for i in range(3)]
    axes = [[matrix[i][j] for i in range(3)] for j in range(3)]
    return center, half, axes


def box_intersection(cube, low, high):
    center, half, axes = obb(cube)
    fixed = ((1., 0., 0.), (0., 1., 0.), (0., 0., 1.))
    room_center = [(low[i] + high[i]) / 2 for i in range(3)]
    room_half = [(high[i] - low[i]) / 2 for i in range(3)]
    delta = [center[i] - room_center[i] for i in range(3)]
    for axis in list(axes) + list(fixed) + [cross(a, b) for a in axes for b in fixed]:
        if dot(axis, axis) < 1e-12:
            continue
        extent = sum(half[i] * abs(dot(axes[i], axis)) for i in range(3))
        extent += sum(room_half[i] * abs(axis[i]) for i in range(3))
        if abs(dot(delta, axis)) >= extent - 1e-7:
            return False
    return True


def corridor_intersection(cube):
    return box_intersection(cube, *CORRIDOR)


def interpolate(value, positions, heights):
    for i in range(len(positions) - 1):
        if value <= positions[i + 1]:
            f = (value - positions[i]) / (positions[i + 1] - positions[i])
            return heights[i] + f * (heights[i + 1] - heights[i])
    return heights[-1]


def roof_height(x, z):
    return interpolate(x, ROOF_X, ROOF_HEIGHT) + interpolate(z, ROOF_Z, ROOF_OFFSET)


def lining_cavity_intersection(cube):
    if corridor_intersection(cube):
        return True
    # Conservative boxes above the unchanged passage protect the full vault.
    # Panel backing may fill exterior seams but must not recreate an internal plug.
    for x0, x1 in zip(ROOF_X[1:-2], ROOF_X[2:-1]):
        for z0, z1 in zip(ROOF_Z[:-2], ROOF_Z[1:-1]):
            top = max(roof_height(x, z) for x in (x0, x1) for z in (z0, z1)) + .08
            if box_intersection(cube, (x0, 13., z0), (x1, top, z1)):
                return True
    return False


def cube_vertices(cube):
    pivot, matrix = cube['origin'], cube['matrix']
    result = []
    for choices in itertools.product((0, 1), repeat=3):
        local = [cube['to' if choices[i] else 'from'][i] - pivot[i] for i in range(3)]
        transformed = mul(matrix, local)
        result.append([pivot[i] + transformed[i] for i in range(3)])
    return result


def mud_cube(name, low, high, angles=(0, 0, 0), role='mud_lining'):
    dimensions = [high[i] - low[i] for i in range(3)]
    faces = {}
    for face in NORMALS:
        if face in ('north', 'south'):
            width, height = dimensions[0], dimensions[1]
        elif face in ('east', 'west'):
            width, height = dimensions[2], dimensions[1]
        else:
            width, height = dimensions[0], dimensions[2]
        faces[face] = {'uv': [0, 0, min(width, 16), min(height, 16)], 'material': 'mud', 'rotation': 0}
    return {'name': name, 'from': list(low), 'to': list(high),
            'origin': [(low[i] + high[i]) / 2 for i in range(3)],
            'matrix': euler_matrix(angles), 'faces': faces, 'role': role}


def interior_lining():
    # The only rectangular interior element is its very thin nest floor.
    return [mud_cube('lining_floor', (0, 0, 0), (16, 1, 16))]


def mud_panel(name, position, exposed_faces=None):
    """A thin panel with real inward/outward faces and only exposed joint caps.

    Neighbouring panels share boundaries. Omitting their hidden caps prevents
    duplicated coplanar surfaces without pulling the shell apart at the seams.
    """
    vertices = {str(x) + str(y) + str(z): rounded(position(x, y, z))
                for x, y, z in itertools.product((0, 1), repeat=3)}
    quads = []
    for face, corners in FACE_CORNERS.items():
        if exposed_faces is not None and face not in exposed_faces:
            continue
        keys = [''.join(map(str, p)) for p in corners]
        points = [vertices[key] for key in keys]
        edge_a = [points[1][i] - points[0][i] for i in range(3)]
        edge_b = [points[2][i] - points[0][i] for i in range(3)]
        normal = cross(edge_a, edge_b)
        length = math.sqrt(dot(normal, normal))
        if length < 1e-8:
            continue
        normal = [v / length for v in normal]
        if abs(dot(normal, [points[3][i] - points[0][i] for i in range(3)])) > .00001:
            raise ValueError('A lining face is not planar: ' + name + '/' + face)
        width = min(16., math.dist(points[0], points[3]))
        height = min(16., math.dist(points[0], points[1]))
        quads.append({'vertices': points, 'uv': rounded_uv([(0, 0), (0, height), (width, height), (width, 0)]),
                      'normal': rounded(normal), 'material': 'mud', 'shade': True,
                      'role': 'mud_lining', 'element_name': name, 'panel_face': face,
                      'editable_vertex_keys': keys})
    return {'name': name, 'vertices': vertices, 'quads': quads}


def rounded_uv(pairs):
    return [rounded(pair) for pair in pairs]


def interior_panels():
    panels = []
    left = (.45, .95, .6, .9, .75)
    right = (15.55, 15.1, 15.65, 15.05, 15.25)
    for n, (z0, z1) in enumerate(zip(ROOF_Z, ROOF_Z[1:])):
        for side, edge in (('left', left), ('right', right)):
            def point(x, y, z, side=side, edge=edge, n=n, z0=z0, z1=z1):
                pz = (z0, z1)[z]
                px = (0., edge[n + z])[x] if side == 'left' else (edge[n + z], 16.)[x]
                return px, 1. if y == 0 else roof_height(px, pz), pz
            # Walls meet the underside of the vault, not its top. Their lower
            # caps meet the floor; intermediate end caps meet the next facet.
            exposed = {'east', 'west'} | ({'north'} if n == 0 else set())
            panels.append(mud_panel('lining_' + side + '_facet_' + str(n), point, exposed))
    rear = (15.65, 15.45, 15.15, 15.55, 15.2, 15.5, 15.7)
    for n, (x0, x1) in enumerate(zip(ROOF_X, ROOF_X[1:])):
        def back(x, y, z, n=n, x0=x0, x1=x1):
            px = (x0, x1)[x]
            pz = (rear[n + x], 16.)[z]
            return px, 1. if y == 0 else roof_height(px, pz), pz
        # Side walls close both ends; the floor and roof close the other caps.
        panels.append(mud_panel('lining_rear_facet_' + str(n), back, {'north', 'south'}))
        for m, (z0, z1) in enumerate(zip(ROOF_Z, ROOF_Z[1:])):
            def roof(x, y, z, x0=x0, x1=x1, z0=z0, z1=z1):
                px, pz = (x0, x1)[x], (z0, z1)[z]
                return px, roof_height(px, pz) + y * LINING_THICKNESS, pz
            exposed = {'up', 'down'}
            if n == 0: exposed.add('west')
            if n == len(ROOF_X) - 2: exposed.add('east')
            if m == 0: exposed.add('north')
            if m == len(ROOF_Z) - 2: exposed.add('south')
            panels.append(mud_panel('lining_vault_' + str(n) + '_' + str(m), roof, exposed))
    return panels


def inward_panel_backing(source_cubes):
    """Thicken only the inner side of the existing mud panels; preserve their skin."""
    result = []
    room = (8., 8., 7.)
    for original in source_cubes[19:]:
        center, _, axes = obb(original)
        sign = 1 if dot(axes[0], [room[i] - center[i] for i in range(3)]) > 0 else -1

        def candidate(depth):
            fill = copy.deepcopy(original)
            fill['name'] = 'mud_backing_' + str(original['source_element'])
            fill['role'] = 'mud_gap_fill'
            fill['backing_for_source_element'] = fill.pop('source_element')
            if sign > 0:
                fill['from'][0] = original['to'][0] - .015
                fill['to'][0] = original['to'][0] + depth
            else:
                fill['to'][0] = original['from'][0] + .015
                fill['from'][0] = original['from'][0] - depth
            return fill

        def acceptable(depth):
            fill = candidate(depth)
            return not lining_cavity_intersection(fill) and all(-.001 <= p[1] <= 27.5 for p in cube_vertices(fill))

        # Inward filling is clipped by depth, never by altering any original log.
        low, high = 0., 5.0
        for _ in range(24):
            middle = (low + high) / 2
            if acceptable(middle):
                low = middle
            else:
                high = middle
        depth = max(0., low - .025)
        if depth > .2:
            result.append(candidate(depth))
    return result


def quads_for_cube(cube):
    result = []
    for face, corners in FACE_CORNERS.items():
        mapping = cube['faces'].get(face)
        if not mapping:
            continue
        points = []
        for choices in corners:
            local = [cube['to' if choices[i] else 'from'][i] - cube['origin'][i] for i in range(3)]
            transformed = mul(cube['matrix'], local)
            points.append(rounded(cube['origin'][i] + transformed[i] for i in range(3)))
        u0, v0, u1, v1 = mapping['uv']
        uv = [[u0, v0], [u0, v1], [u1, v1], [u1, v0]]
        turns = (mapping.get('rotation', 0) // 90) % 4
        if turns:
            uv = uv[-turns:] + uv[:-turns]
        normal = rounded(mul(cube['matrix'], NORMALS[face]))
        geometric = cross([points[1][i] - points[0][i] for i in range(3)],
                          [points[2][i] - points[0][i] for i in range(3)])
        if dot(normal, geometric) <= 0:
            raise ValueError('Inconsistent face winding: ' + cube['name'] + '/' + face)
        quad = {'vertices': points, 'uv': [rounded(pair) for pair in uv], 'material': mapping['material'],
                'normal': normal, 'shade': True, 'role': cube['role'], 'element_name': cube['name']}
        if 'source_element' in cube:
            quad.update({'source_element': cube['source_element'], 'source_face': face})
        if 'backing_for_source_element' in cube:
            quad['backing_for_source_element'] = cube['backing_for_source_element']
        result.append(quad)
    return result


def canonical(element, blockbench=False):
    rot = element.get('rotation', [0, 0, 0] if blockbench else {})
    angles = rot if blockbench else [rot.get(axis, 0) for axis in 'xyz']
    origin = element.get('origin', [0, 0, 0]) if blockbench else rot.get('origin', [0, 0, 0])
    faces = {face: {'uv': value['uv'], 'material': ('log' if value['texture'] == 0 else 'mud') if blockbench
                   else ('log' if value['texture'] == '#1' else 'mud'), 'rotation': value.get('rotation', 0)}
             for face, value in element['faces'].items()}
    return json.dumps({'from': element['from'], 'to': element['to'], 'origin': origin,
                       'angles': angles, 'faces': faces}, sort_keys=True)


def editable_project(cubes, panels, source_project):
    project = copy.deepcopy(source_project)
    project['name'] = 'beaver_lodge'
    project['parent'] = 'minecraft:block/block'
    project['display'] = DISPLAY
    project['elements'] = []
    # Free-form meshes preserve the faceted shell exactly in the editable project.
    # The original supplied Java model remains untouched in reference/.
    project['meta']['model_format'] = 'free'
    groups = {name: [] for name in ('User model — preserved', 'Interior mud lining', 'Recessed mud filling')}
    for cube in cubes:
        uid = str(uuid.uuid5(uuid.NAMESPACE_URL, 'riversandroots:user-lodge/' + cube['name']))
        element = {'name': cube['name'], 'type': 'cube', 'uuid': uid, 'box_uv': False, 'autouv': 0,
                   'from': rounded(cube['from']), 'to': rounded(cube['to']), 'origin': rounded(cube['origin']),
                   'rotation': rounded(matrix_euler(cube['matrix'])), 'rescale': False, 'faces': {}}
        for face, value in cube['faces'].items():
            element['faces'][face] = {'uv': value['uv'], 'texture': 0 if value['material'] == 'log' else 1,
                                      'rotation': value.get('rotation', 0)}
        project['elements'].append(element)
        group = 'User model — preserved' if cube['role'] == 'source' else 'Interior mud lining' if cube['role'] == 'mud_lining' else 'Recessed mud filling'
        groups[group].append(uid)
    for panel in panels:
        uid = str(uuid.uuid5(uuid.NAMESPACE_URL, 'riversandroots:user-lodge/' + panel['name']))
        element = {'name': panel['name'], 'type': 'mesh', 'uuid': uid, 'origin': [0, 0, 0],
                   'rotation': [0, 0, 0], 'vertices': panel['vertices'], 'faces': {}}
        for quad in panel['quads']:
            element['faces'][quad['panel_face']] = {
                'vertices': quad['editable_vertex_keys'],
                'uv': dict(zip(quad['editable_vertex_keys'], quad['uv'])), 'texture': 1}
        project['elements'].append(element)
        groups['Interior mud lining'].append(uid)
    project['groups'], project['outliner'] = [], []
    for name, children in groups.items():
        uid = str(uuid.uuid5(uuid.NAMESPACE_URL, 'riversandroots:user-lodge/group/' + name))
        project['groups'].append({'name': name, 'uuid': uid, 'origin': [8, 8, 8], 'rotation': [0, 0, 0],
                                  'export': True, 'visibility': True, 'children': [], 'color': 0})
        project['outliner'].append({'uuid': uid, 'isOpen': True, 'children': children})
    return project


def generate_legacy():
    original = REFERENCE / 'beaver-lodge.json'
    source_project_path = REFERENCE / 'beaver-lodge-source.bbmodel'
    source = json.loads(original.read_text())
    source_project = json.loads(source_project_path.read_text())
    if hashlib.sha256(original.read_bytes()).hexdigest() != SOURCE_JSON_HASH:
        raise ValueError('The preserved user lodge JSON has changed; update the import deliberately.')
    if Counter(canonical(e) for e in source['elements']) != Counter(canonical(e, True) for e in source_project['elements']):
        raise ValueError('The sanitized source project must preserve every supplied cube, pivot, rotation and UV.')
    atlas = base64.b64decode(source_project['textures'][0]['source'].split(',', 1)[1])
    if hashlib.sha256(atlas).hexdigest() != ATLAS_HASH:
        raise ValueError('The supplied log atlas no longer matches the unchanged runtime texture.')
    if any('source' in t for t in source_project['textures'][1:]):
        raise ValueError('Vanilla mud must remain an external reference; do not embed mud image pixels.')
    if len(source['elements']) != 42:
        raise ValueError('Expected all 42 supplied lodge cubes.')
    cubes = [source_cube(element, i) for i, element in enumerate(source['elements'])]
    cubes += interior_lining() + inward_panel_backing(cubes)
    panels = interior_panels()
    obstructing = [cube['name'] for cube in cubes if corridor_intersection(cube)]
    if obstructing:
        raise ValueError('The visual lodge blocks the reserved beaver approach: ' + ', '.join(obstructing))
    quads = [quad for cube in cubes for quad in quads_for_cube(cube)]
    quads += [{k: v for k, v in quad.items() if k != 'editable_vertex_keys'}
              for panel in panels for quad in panel['quads']]
    points = [p for quad in quads for p in quad['vertices']]
    bounds = {'from': rounded(min(p[i] for p in points) for i in range(3)),
              'to': rounded(max(p[i] for p in points) for i in range(3))}
    fit = {'scale': SCALE, 'yaw_degrees': YAW, 'rotation_matrix': GLOBAL_ROTATION,
           'translation': TRANSLATION, 'formula': 'p_out = 0.875 * diag(-1,1,-1) * p_source + translation',
           'source_euler_order': 'ZYX', 'source_rotation_formula': 'pivot + Rz * Ry * Rx * (vertex - pivot)'}
    mesh = {'format_version': 1, 'textures': TEXTURES, 'particle': 'mud', 'display': DISPLAY,
            'fit_transform': fit, 'source_elements': 42, 'wood_elements': 19,
            'bounds': bounds, 'clear_approach': {'from': CORRIDOR[0], 'to': CORRIDOR[1]},
            'lining_elements': [cube['name'] for cube in cubes if cube['role'] == 'mud_lining'] + [panel['name'] for panel in panels],
            'interior_geometry': {'kind': 'faceted_hollow_mud_shell', 'solid_core': False,
                                 'physical_horizontal_bounds': [0, 16], 'floor_height': 1,
                                 'roof_x': ROOF_X, 'roof_height': ROOF_HEIGHT,
                                 'roof_z': ROOF_Z, 'roof_offset': ROOF_OFFSET,
                                 'shell_thickness': LINING_THICKNESS}, 'quads': quads}
    write(MESH_PATH, mesh)
    wrapper = {'parent': 'minecraft:block/block', 'ambientocclusion': True,
               'textures': {**TEXTURES, 'particle': 'minecraft:block/mud'}, 'display': DISPLAY, 'elements': []}
    project = editable_project(cubes, panels, source_project)
    for name in ('beaver_lodge', 'beaver_lodge_alt1'):
        write(ASSETS / f'models/block/{name}.json', wrapper)
        editable = copy.deepcopy(project)
        editable['name'] = name
        write(ART / f'{name}.bbmodel', editable)
    write(ASSETS / 'models/item/beaver_lodge.json', {'parent': 'riversandroots:block/beaver_lodge'})
    write(ASSETS / 'blockstates/beaver_lodge.json', {'variants': {
        f'facing={facing}': [{'model': 'riversandroots:block/beaver_lodge' + ('' if variant == 0 else '_alt1'), 'y': angle, 'weight': 1}
                           for variant in range(2)]
        for facing, angle in (('north', 0), ('east', 90), ('south', 180), ('west', 270))}})
    manifest = {
        'source_attachments': {'beaver-lodge.json': {'sha256': SOURCE_JSON_HASH, 'preserved_byte_exact': True},
                               'beaver-lodge.bbmodel': {'sha256': SOURCE_BB_HASH, 'original_attachment_modified': False,
                                                       'packaged_copy': 'reference/beaver-lodge-source.bbmodel', 'mud_image_removed_from_packaged_copy': True}},
        'source_json_bb_geometry_parity': True, 'original_elements': 42, 'original_wood_elements': 19,
        'original_mud_elements': 23, 'added_lining_elements': sum(c['role'] == 'mud_lining' for c in cubes) + len(panels),
        'added_mud_filling_elements': sum(c['role'] == 'mud_gap_fill' for c in cubes),
        'total_elements': len(cubes) + len(panels), 'total_quads': len(quads), 'fit_transform': fit, 'bounds': bounds,
        'interior_geometry': mesh['interior_geometry'],
        'original_wood_geometry_uvs_preserved_under_common_transform': True,
        'runtime_mesh': 'assets/riversandroots/models/block/beaver_lodge_mesh.json',
        'vanilla_wrappers': ['block/beaver_lodge', 'block/beaver_lodge_alt1', 'item/beaver_lodge'],
        'both_wrapper_variants_use_same_user_mesh': True, 'interior_material': 'minecraft:block/mud',
        'source_mud_image_redistributed': False, 'minecraft_texture_pixels_redistributed': False,
        'rotation_evidence': [
            {'url': 'https://github.com/JannisX11/blockbench/blob/master/js/io/format.ts', 'detail': "ModelFormat euler_order defaults to ZYX."},
            {'url': 'https://github.com/JannisX11/blockbench/blob/master/js/outliner/types/cube.js', 'detail': 'Cube meshes use Format.euler_order.'},
            {'url': 'https://github.com/JannisX11/blockbench/blob/master/js/formats/java/java_block.ts', 'detail': 'The Java block codec preserves XYZ rotation components and has no Euler-order override.'}],
    }
    write(ART / 'lodge-import-provenance.json', manifest)
    return manifest


def generate():
    # Keep the original importer as the exact fallback, then fit the expanded
    # shell and its per-cell model states from the same untouched source pieces.
    from beaver_lodge_multiblock import generate as expanded
    return expanded()


if __name__ == '__main__':
    result = generate()
    print(json.dumps({key: result[key] for key in ('original_elements', 'added_lining_elements',
                                                  'added_mud_filling_elements', 'total_quads', 'bounds')}, indent=2))
