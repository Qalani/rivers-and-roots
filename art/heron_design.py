#!/usr/bin/env python3
"""Original grey heron (Ardea cinerea) model and texture for Rivers and Roots.

Everything here is drawn from scratch for this mod: cuboid shapes, sizes, UV
layout and every texture pixel. Only the joint layout is shared with the
animation rig (body, two-part neck, head, bill, wings, tail, thigh, ankle and
toes), because that layout is simply heron anatomy and the animations drive it.

Run from the project root with Python 3, Pillow and NumPy:

    python3 art/heron_design.py

It writes art/heron-geometry.json and art/heron-texture.png, which
art/generate_heron.py turns into the runtime model, Blockbench project and
previews. Coordinates follow Minecraft model space: +y is down, -z is the
bird's front and +x is the bird's left.
"""
import json
import math
import random
from pathlib import Path

import numpy as np
from PIL import Image

ART = Path(__file__).resolve().parent
TEXTURE_SIZE = (64, 64)
ADULT_SCALE = .8

# Rig joints (animation controls) in the model-root frame. The animations rotate
# these, so meshes are built around them.
CONTROLS = {'body': (0, 2, -2), 'tail': (0, 2, -2),
            'leftWing': (3, 2, -4), 'rightWing': (-3, 2, -4),
            'lowerNeck': (0, .8, -3.5), 'head': (0, -4, -4),
            'leftLeg': (1, 7, .6), 'rightLeg': (-1, 7, .6)}

BODY_PITCH = 1.0   # torso about 33 degrees below horizontal, tail low
TAIL_FLIGHT_LIFT = .45  # the flight stance's tail pitch in art/generate_heron.py
WING_PITCH = .95
WING_ROLL = .05

# Each bone: name, parent mesh bone (or None), controller (root bones only),
# pivot (absolute for root bones, else relative to parent), rotation (radians),
# cuboids as (name, offset, size, material).
BONES = [
    ('body', None, 'body', CONTROLS['body'], (BODY_PITCH, 0, 0), [
        ('torso', (-2.5, -1, -3), (5, 12, 5), 'body')]),
    ('breast', None, 'body', CONTROLS['body'], (.45, 0, 0), [
        ('chest', (-2, -2, -3.5), (4, 5, 4), 'breast')]),
    ('back', None, 'body', CONTROLS['body'], (BODY_PITCH, 0, 0), [
        ('mantle', (-2, .5, 2), (4, 7, 1), 'mantle')]),
    ('feathers', None, 'body', (0, 2.6, -5.4), (.16, 0, 0), [
        ('plumes', (-1, 0, -.5), (2, 5, 1), 'plumes')]),
    # The rig turns the tail about the shoulder, and flight lifts it TAIL_FLIGHT_LIFT
    # relative to the body. Resting it half that below the body line keeps it on
    # the body's underside when standing and along the back in flight.
    ('tailLeft', None, 'tail', CONTROLS['tail'], (BODY_PITCH - TAIL_FLIGHT_LIFT / 2, -.06, 0), [
        ('tailLeft', (0, 10, -1.5), (2, 4, 2), 'tail')]),
    ('tailRight', None, 'tail', CONTROLS['tail'], (BODY_PITCH - TAIL_FLIGHT_LIFT / 2, .06, 0), [
        ('tailRight', (-2, 10, -1.5), (2, 4, 2), 'tail')]),
    ('leftWing', None, 'leftWing', CONTROLS['leftWing'], (WING_PITCH, 0, WING_ROLL), [
        ('leftCoverts', (-.5, -.5, -2), (1, 10, 6), 'wing'),
        ('leftPrimaries', (-.5, 9.5, -1), (1, 5, 4), 'wing')]),
    ('rightWing', None, 'rightWing', CONTROLS['rightWing'], (WING_PITCH, 0, -WING_ROLL), [
        ('rightCoverts', (-.5, -.5, -2), (1, 10, 6), 'wing'),
        ('rightPrimaries', (-.5, 9.5, -1), (1, 5, 4), 'wing')]),
    ('neck', None, 'lowerNeck', CONTROLS['lowerNeck'], (-.05, 0, 0), [
        ('neckBase', (-1.5, -.5, -2.5), (3, 2, 3), 'neck'),
        ('neckMiddle', (-1, -3.5, -1.5), (2, 3, 2), 'neck'),
        ('neckTop', (-1, -5.5, -2), (2, 2, 2), 'neck')]),
    ('head', None, 'head', CONTROLS['head'], (.05, 0, 0), [
        ('skull', (-1, -3, -2.5), (2, 3, 5), 'head')]),
    ('headQuiff', None, 'head', CONTROLS['head'], (-.35, 0, 0), [
        ('longPlume', (-.5, -2.5, 2.5), (1, 1, 5), 'crest'),
        ('shortPlume', (-.5, -1.5, 2.5), (1, 1, 3), 'crest')]),
    # A long, narrow dagger bill; the lower mandible stops just short of the tip.
    ('upperBeak', None, 'head', CONTROLS['head'], (.10, 0, 0), [
        ('upperBill', (-.5, -2.5, -9.5), (1, 1, 7), 'upperBill')]),
    ('lowerBeak', None, 'head', CONTROLS['head'], (.10, 0, 0), [
        ('lowerBill', (-.5, -1.5, -8.5), (1, 1, 6), 'lowerBill')]),
]
for side, sign in (('left', 1), ('right', -1)):
    BONES += [
        (side + 'Thigh', None, side + 'Leg', CONTROLS[side + 'Leg'], (.10, 0, 0), [
            (side + 'Tibia', (-.5, 0, -.5), (1, 6, 1), 'leg'),
            (side + 'Trousers', (-1, -1, -1), (2, 3, 2), 'trousers')]),
        (side + 'Ankle', side + 'Thigh', None, (0, 6, 0), (-.22, 0, 0), [
            (side + 'Tarsus', (-.5, 0, -.5), (1, 11, 1), 'leg')]),
        # The first cuboid of each foot bone is its ground contact.
        (side + 'Foot', side + 'Ankle', None, (0, 11, 0), (.12, 0, 0), [
            (side + 'MiddleToe', (-.5, 0, -4), (1, 1, 4), 'toe'),
            (side + 'InnerToe', (-1.25 * sign - .375, 0, -3), (.75, 1, 3), 'toe'),
            (side + 'OuterToe', (1.25 * sign - .375, 0, -3), (.75, 1, 3), 'toe')]),
        (side + 'Talon', side + 'Ankle', None, (0, 11, .4), (0, 0, 0), [
            (side + 'HindToe', (-.5, 0, 0), (1, 1, 2), 'toe')]),
    ]

# Eyelids sit over the eye on each side of the skull, as children of mesh_head.
# The eye is the second pixel from the front in the skull's middle row.
EYE = {'pivot': (0, -2.03, -1.53), 'x': 1.0, 'open_size': (.04, .08, .08), 'closed_height': 1.06, 'closed_length': 1.06}
# Where a caught fish sits, in mesh_upperBeak space (model units).
BEAK_CATCH = (0, -1.5, -6.5)

# --- colours ---------------------------------------------------------------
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


def mix(a, b, t):
    return tuple(round(x + (y - x) * t) for x, y in zip(a, b))


def colour(material, local, size, face, bone):
    """Colour for a texel at cuboid-local fraction ``local`` (0..1 per axis) on ``face``.

    Faces: 'top' and 'bottom' are min-y and max-y (Minecraft's y is down),
    'front'/'back' are min-z/max-z, 'left'/'right' are the +x/-x sides. For a
    wing, the side facing away from the body is its outer side.
    """
    fx, fy, fz = local
    if material == 'wing':
        outer = 'left' if bone.startswith('left') else 'right'
        face = 'outer' if face == outer else 'inner' if face in ('left', 'right') else face
    if material == 'head':
        if face in ('left', 'right'):
            # Pixel art on the 5x3 side: a yellow eye, with the black stripe
            # starting just behind it and sweeping up to the nape plumes.
            column, row = int(fz * size[2]), int(fy * size[1])
            if row == 0 and column >= 2 or row == 1 and column == 2:
                return BLACK
            if row == 1 and column == 1:
                return EYE_YELLOW
            return WHITE
        if face == 'top':
            return BLACK if fz > .7 else WHITE  # the crest begins at the back of the crown
        return WHITE
    if material == 'crest':
        return BLACK
    if material == 'neck':
        if face == 'front':
            # The grey heron's dotted black streaks down the foreneck.
            column, row = int(fx * size[0]), int(fy * size[1])
            return SLATE if column == size[0] // 2 and row % 2 == 0 else WHITE
        if face == 'back':
            return PALE_GREY
        return mix(WHITE, PALE_GREY, .25)
    if material == 'plumes':
        return mix(OFF_WHITE, PALE_GREY, .5) if int(fx * size[0] * 2) % 2 else OFF_WHITE
    if material == 'breast':
        if face in ('left', 'right') and fy < .7:
            return BLACK  # black shoulder patch at the bend of the wing
        return OFF_WHITE if face == 'front' else PALE_GREY
    if material == 'body':
        if face == 'front':
            return PALE_GREY
        if face == 'back':
            return GREY
        if face in ('left', 'right'):
            return mix(GREY, PALE_GREY, 1 - fz)
        return GREY if face == 'top' else PALE_GREY
    if material == 'mantle':
        return GREY if (int(fy * size[1]) + int(fx * size[0])) % 3 else MID_GREY
    if material == 'tail':
        return MID_GREY if face == 'back' else GREY
    if material == 'wing':
        if size[1] < 7:
            # Primaries: dark slate flight feathers, black at the very tip.
            if face == 'inner':
                return SLATE
            return BLACK if fy > .6 else SLATE
        if face == 'inner':
            return PALE_GREY
        if fy > .72:
            return SLATE  # secondaries
        if fz < .18 and fy < .35:
            return OFF_WHITE  # pale bend of the wing
        return GREY if int(fy * size[1] + fz * size[2]) % 4 else MID_GREY
    if material == 'upperBill':
        return BILL_DARK if face == 'top' else BILL
    if material == 'lowerBill':
        return mix(BILL, (240, 200, 96), .4)
    if material == 'trousers':
        return PALE_GREY
    if material == 'leg':
        return LEG if face in ('front', 'left', 'right') else LEG_DARK
    if material == 'toe':
        return LEG_DARK
    raise ValueError(material)


def footprint(size):
    w, h, d = (math.ceil(v) for v in size)
    return 2 * (d + w), d + h


def pack():
    """Shelf-pack every cuboid's box-UV footprint, tallest first."""
    cubes = [(bone, c) for bone in BONES for c in bone[5]]
    order = sorted(cubes, key=lambda bc: (-footprint(bc[1][2])[1], -footprint(bc[1][2])[0]))
    uv = {}
    x = y = shelf = 0
    for bone, cube in order:
        w, h = footprint(cube[2])
        if x + w > TEXTURE_SIZE[0]:
            x, y, shelf = 0, y + shelf, 0
        uv[cube[0]] = (x, y)
        x += w
        shelf = max(shelf, h)
    if y + shelf > TEXTURE_SIZE[1] - 2:
        raise SystemExit('UV layout does not fit the texture')
    return uv


def paint(uv):
    rng = random.Random(1907)
    image = Image.new('RGBA', TEXTURE_SIZE, (0, 0, 0, 0))
    px = image.load()
    for bone in BONES:
        for name, _offset, size, material in bone[5]:
            u, v = uv[name]
            w, h, d = (math.ceil(s) for s in size)
            regions = {
                'top': (u + d, v, w, d), 'bottom': (u + d + w, v, w, d),
                'right': (u, v + d, d, h), 'front': (u + d, v + d, w, h),
                'left': (u + d + w, v + d, d, h), 'back': (u + 2 * d + w, v + d, w, h)}
            for face, (fu, fv, fw, fh) in regions.items():
                for i in range(fw):
                    for j in range(fh):
                        a, b = (i + .5) / fw, (j + .5) / fh
                        # Convert the texel back to cuboid-local fractions (see box_faces).
                        if face == 'top':
                            local = (a, 0, 1 - b)
                        elif face == 'bottom':
                            local = (a, 1, 1 - b)
                        elif face == 'right':   # min-x side
                            local = (0, b, 1 - a)
                        elif face == 'front':
                            local = (a, b, 0)
                        elif face == 'left':    # max-x side
                            local = (1, b, a)
                        else:
                            local = (1 - a, b, 1)
                        rgb = colour(material, local, size, face, bone[0])
                        grain = rng.randint(-5, 5)
                        px[fu + i, fv + j] = tuple(max(0, min(255, c + grain)) for c in rgb) + (255,)
    # One pale texel for the eyelids to sample.
    lid = (TEXTURE_SIZE[0] - 1, TEXTURE_SIZE[1] - 1)
    px[lid] = OFF_WHITE + (255,)
    return image, lid


def main():
    uv = pack()
    image, lid = paint(uv)
    image.save(ART / 'heron-texture.png')
    bones = []
    for name, parent, controller, pivot, rotation, cubes in BONES:
        bones.append({'name': name, 'parent': parent, 'controller': controller,
                      'pivot': list(pivot), 'rotation': list(rotation),
                      'cubes': [{'name': c[0], 'offset': list(c[1]), 'size': list(c[2]), 'uv': list(uv[c[0]])}
                                for c in cubes]})
    data = {
        'schema': 'riversandroots-heron-geometry-1',
        'description': 'Original grey heron model for Rivers and Roots, generated by art/heron_design.py.',
        'license': 'MIT, as part of Rivers and Roots',
        'coordinates': 'Minecraft model space: +y down, -z front, +x the bird\'s left. Root bone pivots are '
                       'in the model-root frame; child pivots are relative to their parent.',
        'texture': {'size': list(TEXTURE_SIZE), 'path': 'heron-texture.png'},
        'adult_scale': ADULT_SCALE,
        'controls': {k: list(v) for k, v in CONTROLS.items()},
        'eyelids': {'pivot': list(EYE['pivot']), 'x': EYE['x'], 'size': list(EYE['open_size']),
                    'closed_height': EYE['closed_height'], 'closed_length': EYE['closed_length'],
                    'uv': list(lid)},
        'beak_catch': list(BEAK_CATCH),
        'bones': bones,
    }
    (ART / 'heron-geometry.json').write_text(json.dumps(data, indent=2) + '\n')
    print('Wrote heron-geometry.json and heron-texture.png:',
          sum(len(b[5]) for b in BONES), 'cuboids in', len(BONES), 'mesh bones')


if __name__ == '__main__':
    main()
