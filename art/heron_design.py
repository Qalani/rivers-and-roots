#!/usr/bin/env python3
"""Grey heron (Ardea cinerea) model import and original texture for Rivers and Roots.

The heron's shape is edited in Blockbench: art/heron.bbmodel (Generic Model format)
is the source of truth for its bones and cuboids. This script reads that file,
converts it to Minecraft model space, gives every cuboid a whole-pixel box-UV
layout, and paints an original texture texel by texel from what each cuboid is
(bill, crest, coverts, primaries...). It writes art/heron-geometry.json and
art/heron-texture.png, which art/generate_heron.py turns into the runtime model,
animation clips and previews, and then writes back into art/heron.bbmodel.

The file's UVs are regenerated every time. Its texture is kept: every cuboid whose
whole-pixel size is unchanged keeps the texels painted on it in Blockbench, moved
to its new place in the layout. New or resized cuboids are painted procedurally.

Run from the project root with Python 3, Pillow and NumPy:

    python3 art/heron_design.py             # keep hand-painted texels
    python3 art/heron_design.py --repaint   # discard them and paint everything

Minecraft model space: +y is down, -z is the bird's front and +x is the bird's
left. Blockbench's is y up with x mirrored, so (x, y, z) maps to (-x, 24 - y, z).
"""
import base64
import io
import json
import math
import random
import sys
from pathlib import Path

from PIL import Image

ART = Path(__file__).resolve().parent
SOURCE = ART / 'heron.bbmodel'
ADULT_SCALE = .8
# Joints: empty, unrotated bones at the bird's joints that carry the animation. Every other
# bone is a shape: it hangs from a joint (or from another shape) and carries the cuboids.
JOINTS = ('stance', 'trunk', 'rump', 'shoulder_left', 'shoulder_right', 'neck_root', 'neck_kink', 'atlas',
          'hip_left', 'hip_right')
EYELIDS = ('eyelid_left', 'eyelid_right')
# Eyelids are added by the generator over the painted eye (cranium pixel column 1, row 1).
EYE_COLUMN, EYE_ROW = 1, 1
# A caught fish sits between the mandibles, this far from the face to the bill tip.
CATCH_ALONG_BILL = .45


def ceil_size(value):
    return max(1, math.ceil(value - 1e-6))


def to_java(point):
    return (-point[0], 24 - point[1], point[2])


def load_source():
    data = json.loads(SOURCE.read_text())
    groups = {g['uuid']: g for g in data['groups']}
    elements = {e['uuid']: e for e in data['elements']}
    root = next(groups[n['uuid']] for n in data['outliner'] if isinstance(n, dict) and groups[n['uuid']]['name'] == 'stance')
    origin = to_java(root['origin'])

    def model(point):  # Java coordinates relative to the model root, before its scale
        j = to_java(point)
        return tuple(round(a - b, 6) for a, b in zip(j, origin))

    joints, shapes = [], []

    def walk(nodes, parent=None, joint=None):
        for node in nodes:
            if not isinstance(node, dict):
                continue
            group = groups[node['uuid']]
            name, pivot = group['name'], model(group['origin'])
            if name in EYELIDS:
                continue  # written by the generator over the painted eye
            rotation = tuple(round(math.radians(v) * s, 7) for v, s in zip(group.get('rotation', (0, 0, 0)), (-1, -1, 1)))
            cubes = []
            for child in node['children']:
                if isinstance(child, dict):
                    continue
                e = elements[child]
                assert not any(e.get('rotation', (0, 0, 0))), f'{e["name"]}: rotate its bone, not the cuboid'
                lo = model((e['to'][0], e['to'][1], e['from'][2]))
                hi = model((e['from'][0], e['from'][1], e['to'][2]))
                cubes.append({'name': e['name'], 'uuid': e['uuid'],
                              'offset': [round(a - p, 6) for a, p in zip(lo, pivot)],
                              'size': [round(b - a, 6) for a, b in zip(lo, hi)]})
            if name in JOINTS:
                assert not cubes and not any(rotation), f'joint {name} must stay an empty, unrotated bone'
                joints.append({'name': name, 'parent': joint, 'pivot': list(pivot), 'uuid': group['uuid']})
                walk(node['children'], None, name)
            else:
                assert joint is not None and cubes, f'shape {name} must carry cuboids and hang from a joint'
                entry = {'name': name, 'uuid': group['uuid'], 'rotation': list(rotation), 'cubes': cubes}
                if parent is None:
                    entry.update(parent=None, joint=joint, pivot=list(pivot))
                else:
                    entry.update(parent=parent['name'], joint=None,
                                 pivot=[round(a - b, 6) for a, b in zip(pivot, parent['absolute'])])
                entry['absolute'] = pivot
                shapes.append(entry)
                walk(node['children'], entry, joint)

    walk(data['outliner'])
    for b in shapes:
        b.pop('absolute')
    return data, joints, shapes


# --- materials and colours --------------------------------------------------
WHITE = (238, 238, 232)
OFF_WHITE = (222, 224, 220)
PALE_GREY = (196, 201, 203)
GREY = (157, 165, 171)
MID_GREY = (128, 137, 145)
SLATE = (92, 99, 107)
BLACK = (34, 35, 39)
BILL = (231, 178, 64)
BILL_DARK = (176, 128, 52)
LEG = (181, 152, 88)
LEG_DARK = (135, 112, 66)
EYE_YELLOW = (244, 214, 66)

MATERIALS = [  # first matching name fragment wins
    ('eyelid', 'eyelid'), ('bill', 'bill'), ('crest', 'crest'), ('cranium', 'cranium'), ('neck_', 'foreneck'),
    ('plume', 'breast_plumes'), ('keel', 'bib'), ('dorsum', 'dorsum'), ('belly', 'flank'), ('tail_', 'rectrices'),
    ('scapular', 'scapular'), ('covert', 'coverts'), ('primary', 'primaries'),
    ('shin', 'shank'), ('tarsus', 'shank'), ('toe', 'toe'), ('web', 'toe')]


def material(cube_name):
    return next(m for fragment, m in MATERIALS if fragment in cube_name)


def mix(a, b, t):
    return tuple(round(x + (y - x) * t) for x, y in zip(a, b))


def colour(material, local, size, face, bone, cube):
    """Colour for a texel at cuboid-local fraction ``local`` (0..1 per axis) on ``face``.

    ``size`` is the cuboid's whole-pixel texture size. Faces: 'top'/'bottom' are
    min-y/max-y (y is down), 'front'/'rear' min-z/max-z, 'left'/'right' the +x/-x
    sides. For wing parts, the side facing away from the body is 'outer'.
    """
    fx, fy, fz = local
    column, row = int(fz * size[2]), int(fy * size[1])
    if material in ('coverts', 'primaries', 'scapular'):
        outer = 'left' if bone.endswith('left') else 'right'
        face = 'outer' if face == outer else 'inner' if face in ('left', 'right') else face
    if material == 'cranium':
        if face in ('left', 'right'):
            # A yellow eye; the black stripe starts just behind it and sweeps up to the crest.
            if row == 0 and column >= 2 or row == EYE_ROW and column == EYE_COLUMN + 1:
                return BLACK
            if row == EYE_ROW and column == EYE_COLUMN:
                return EYE_YELLOW
            return WHITE
        if face == 'top':
            return BLACK if fz > .7 else WHITE
        return WHITE
    if material == 'crest':
        # Black at the sides and nape, with the pale crown running back from the forehead.
        if face == 'top' and .3 < fx < .7 and fz < .6:
            return WHITE
        return BLACK if face != 'front' else WHITE
    if material == 'eyelid':
        return OFF_WHITE
    if material == 'foreneck':
        if face == 'front':
            # A single dotted line of dark streaks down the foreneck.
            c, r = int(fx * size[0]), int(fy * size[1])
            return SLATE if c == size[0] // 2 and r % 2 == 0 else WHITE
        return PALE_GREY if face == 'rear' else mix(WHITE, PALE_GREY, .25)
    if material == 'breast_plumes':
        return mix(OFF_WHITE, PALE_GREY, .5) if (row + int(fx * size[0])) % 2 else OFF_WHITE
    if material == 'bib':
        if face in ('left', 'right') and fy < .6:
            return BLACK  # black patch at the bend of the wing
        return OFF_WHITE if face in ('front', 'bottom') else PALE_GREY
    if material == 'flank':
        if face in ('left', 'right'):
            return mix(GREY, PALE_GREY, 1 - fz)
        return PALE_GREY if face in ('front', 'bottom') else GREY
    if material == 'dorsum':
        return GREY if (row + int(fx * size[0])) % 3 else MID_GREY
    if material == 'rectrices':
        return MID_GREY if face in ('rear', 'bottom') else GREY
    if material == 'scapular':
        return BLACK if face == 'outer' and fz < .35 else GREY
    if material == 'coverts':
        if face == 'inner':
            return PALE_GREY
        if fz < .2 and fy < .5:
            return OFF_WHITE  # pale bend of the wing
        return GREY if (row + column) % 4 else MID_GREY
    if material == 'primaries':
        if face == 'inner':
            return SLATE
        return BLACK if fy > .55 or 'split' in cube else SLATE
    if material == 'bill':
        if 'lower' in cube:
            return mix(BILL, (240, 200, 96), .4)
        return BILL_DARK if face == 'top' else BILL
    if material == 'shank':
        return LEG if face in ('front', 'left', 'right') else LEG_DARK
    if material == 'toe':
        return LEG_DARK
    raise ValueError(material)


def footprint(size):
    w, h, d = (ceil_size(v) for v in size)
    return 2 * (d + w), d + h


def pack(cubes, width):
    """Shelf-pack every cuboid's box-UV footprint, tallest first."""
    order = sorted(cubes, key=lambda c: (-footprint(c['size'])[1], -footprint(c['size'])[0], c['name']))
    x = y = shelf = 0
    for cube in order:
        w, h = footprint(cube['size'])
        if x + w > width:
            x, y, shelf = 0, y + shelf, 0
        cube['uv'] = [x, y]
        x += w
        shelf = max(shelf, h)
    return y + shelf


def paint(bones, size):
    rng = random.Random(1907)
    image = Image.new('RGBA', size, (0, 0, 0, 0))
    px = image.load()
    for bone in bones:
        for cube in bone['cubes']:
            u, v = cube['uv']
            w, h, d = (ceil_size(s) for s in cube['size'])
            mat = material(cube['name'])
            regions = {
                'top': (u + d, v, w, d), 'bottom': (u + d + w, v, w, d),
                'right': (u, v + d, d, h), 'front': (u + d, v + d, w, h),
                'left': (u + d + w, v + d, d, h), 'rear': (u + 2 * d + w, v + d, w, h)}
            for face, (fu, fv, fw, fh) in regions.items():
                for i in range(fw):
                    for j in range(fh):
                        a, b = (i + .5) / fw, (j + .5) / fh
                        # Convert the texel back to cuboid-local fractions (vanilla box UV).
                        local = {'top': (a, 0, 1 - b), 'bottom': (a, 1, 1 - b), 'right': (0, b, 1 - a),
                                 'front': (a, b, 0), 'left': (1, b, a), 'rear': (1 - a, b, 1)}[face]
                        rgb = colour(mat, local, (w, h, d), face, bone['name'], cube['name'])
                        grain = rng.randint(-5, 5)
                        px[fu + i, fv + j] = tuple(max(0, min(255, c + grain)) for c in rgb) + (255,)
    return image


def keep_hand_paint(image, cubes):
    """Copy each cuboid's texels from the texture in the Blockbench file to its new place.

    A cuboid matches by element UUID (eyelids by name) and is copied only if its face UVs
    in the file still form the box-UV footprint of its current size; otherwise it keeps
    the procedural paint. Returns the names of cuboids that were painted procedurally.
    """
    data = json.loads(SOURCE.read_text())
    textures = [t for t in data.get('textures', []) if t.get('source', '').startswith('data:image/png;base64,')]
    if not textures:
        return [c['name'] for c in cubes]
    old = Image.open(io.BytesIO(base64.b64decode(textures[0]['source'].split(',', 1)[1]))).convert('RGBA')
    scale_u = old.width / textures[0].get('uv_width', data.get('resolution', {}).get('width', old.width))
    scale_v = old.height / textures[0].get('uv_height', data.get('resolution', {}).get('height', old.height))
    by_uuid = {e['uuid']: e for e in data['elements']}
    by_name = {e['name']: e for e in data['elements'] if e['name'] in EYELIDS}
    painted = []
    for cube in cubes:
        element = by_uuid.get(cube.get('uuid')) or by_name.get(cube['name'])
        rects = [face['uv'] for face in (element or {}).get('faces', {}).values() if face.get('uv')]
        if not rects:
            painted.append(cube['name'])
            continue
        u0 = min(min(r[0], r[2]) for r in rects) * scale_u
        v0 = min(min(r[1], r[3]) for r in rects) * scale_v
        u1 = max(max(r[0], r[2]) for r in rects) * scale_u
        v1 = max(max(r[1], r[3]) for r in rects) * scale_v
        w, h = footprint(cube['size'])
        if (round(u1 - u0, 3), round(v1 - v0, 3)) != (w, h) or u1 > old.width or v1 > old.height:
            painted.append(cube['name'])
            continue
        region = old.crop((round(u0), round(v0), round(u0) + w, round(v0) + h))
        image.paste(region, tuple(cube['uv']))
    return painted


def main():
    repaint = '--repaint' in sys.argv[1:]
    _, joints, bones = load_source()
    cranium = next(c for b in bones if b['name'] == 'cranium' for c in b['cubes'])
    ox, oy, oz = cranium['offset']
    eyelid_cubes = [{'name': name, 'size': [.04, .08, .08]} for name in EYELIDS]
    cubes = [c for b in bones for c in b['cubes']] + eyelid_cubes
    for width in (64, 128, 256):
        height = pack(cubes, width)
        if height <= width:
            break
    texture_size = (width, max(64, 2 ** math.ceil(math.log2(height))))
    image = paint(bones + [{'name': 'eyelids', 'cubes': eyelid_cubes}], texture_size)
    if not repaint:
        painted = keep_hand_paint(image, cubes)
        print(f'Kept the painted texels of {len(cubes) - len(painted)} cuboids; painted {len(painted)} procedurally'
              + (f': {", ".join(sorted(painted))}' if painted else ''))
    image.save(ART / 'heron-texture.png')
    # The catch point, in bill_upper space: on the gape line under the upper mandible, part way from the
    # face to the bill tip.
    bill = next(b for b in bones if b['name'] == 'bill_upper')
    assert bill['parent'] == 'cranium' and not any(bill['rotation']), 'the catch point assumes the bill lies along the cranium'
    face = cranium['offset'][2] - bill['pivot'][2]
    tip = min(c['offset'][2] for c in bill['cubes'])
    catch_z = face + CATCH_ALONG_BILL * (tip - face)
    under = next(c for c in bill['cubes'] if c['offset'][2] <= catch_z <= c['offset'][2] + c['size'][2])
    beak_catch = [0, round(under['offset'][1] + under['size'][1], 6), round(catch_z, 6)]
    data = {
        'schema': 'riversandroots-heron-geometry-3',
        'description': 'Grey heron read from art/heron.bbmodel by art/heron_design.py, with its texture.',
        'license': 'MIT, as part of Rivers and Roots',
        'coordinates': "Minecraft model space: +y down, -z front, +x the bird's left. Joint pivots are relative "
                       'to their parent joint (the stance for the first), shape pivots to their joint or parent shape.',
        'texture': {'size': list(texture_size), 'path': 'heron-texture.png'},
        'adult_scale': ADULT_SCALE,
        'joints': joints,
        'eyelids': {'pivot': [0, oy + EYE_ROW, oz + EYE_COLUMN], 'x': ox + cranium['size'][0],
                    'size': [.04, .08, .08], 'closed_height': 1.0, 'closed_length': 1.0,
                    'uvs': {c['name']: c['uv'] for c in eyelid_cubes}},
        'beak_catch': beak_catch,
        'shapes': bones,
    }
    (ART / 'heron-geometry.json').write_text(json.dumps(data, indent=2) + '\n')
    print(f'Imported {sum(len(b["cubes"]) for b in bones)} cuboids in {len(bones)} shapes on '
          f'{len(joints)} joints; texture {texture_size[0]}x{texture_size[1]}')


if __name__ == '__main__':
    main()
