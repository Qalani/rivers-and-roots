#!/usr/bin/env python3
"""Wagon ruts and Cogling footprints: textures, models and blockstates for the path wear overlay.

Each mark is a translucent 16x16 texture drawn on a plane a hair above the ground, so the grass, sand or gravel
underneath shows through and is only shaded where it is worn. Every texture is drawn here from simple shapes
(two wheel ruts, small oval prints, a worn soil band), supersampled for soft edges; nothing is copied.

Marks run north-south in the straight textures and north-west to south-east in the diagonal ones; the
blockstates rotate them for the other two trends, and pick between two turns of each for variety. Patterns along
a path repeat once per block straight on and once per diagonal step, so neighbouring marks join up.

    python3 art/path_wear_assets.py
"""
from pathlib import Path
import json
import math

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/riversandroots'
SIZE, SUPER = 16, 4

SOIL = (116, 88, 58)
RUT = (56, 41, 27)
LIP = (140, 113, 80)
PEBBLE = (132, 126, 116)
PRINT = (78, 58, 36)


def noise(x, y, salt):
    """A repeatable per-pixel value in [0, 1)."""
    h = (x * 73856093) ^ (y * 19349663) ^ (salt * 83492791)
    h = (h ^ (h >> 13)) * 1274126177 & 0xFFFFFFFF
    return (h & 0xFFFF) / 65536


def over(dst, color, alpha):
    """Composites one colour at this alpha over a premultiplied-free RGBA pixel."""
    r, g, b, a = dst
    out = alpha + a * (1 - alpha)
    if out <= 0:
        return (0, 0, 0, 0)
    mix = lambda c, d: (c * alpha + d * a * (1 - alpha)) / out
    return (mix(color[0], r), mix(color[1], g), mix(color[2], b), out)


def frame(diagonal):
    """
    Maps a pixel position to (along, across) in pixels, with the period along the path and across it.

    Straight marks repeat every block along the path. Diagonal marks repeat every 16 pixels in x - y and x + y, so
    a staircase of marked blocks (which is what a slanting road crosses) joins into continuous diagonal lines.
    """
    if diagonal:
        period = 16 / math.sqrt(2)
        return (lambda x, y: ((x + y) / math.sqrt(2), (x - y) / math.sqrt(2))), period, period
    return (lambda x, y: (y, x - 8)), 16.0, None


def ruts(stage, u, v, period, diagonal):
    """Layers for wheel ruts at this point: a worn band, raised lips, the ruts and their dark cores."""
    layers = []
    # Straight on, one pair of ruts half a block apart; on a slant, evenly spaced tracks across the band.
    gauge = period / 4 if diagonal else 4.0
    band = (0, 3.5, 5.5, 7.5)[stage - 1]
    if band and abs(v) < band:
        a = (0, .12, .2, .3)[stage - 1] * (1 - (abs(v) / band) ** 3)
        if not diagonal and abs(v) < 1.8:
            a *= .5  # Grass hangs on between the wheels.
        if diagonal:
            a *= .7  # A slanting road crosses a staircase of blocks: keep its band soft.
        layers.append((SOIL, a))
    width = (.7, .9, 1.15, 1.45)[stage - 1]
    # The faintest ruts come and go; later ones run unbroken.
    trace = .5 + .5 * math.sin(2 * math.pi * 2 * u / period + 1.3) if stage == 1 else 1
    for side in (-1, 1):
        d = abs(v - side * gauge)
        if stage >= 3 and width < d < width + .9:
            layers.append((LIP, (.2, .3)[stage - 3]))
        if d < width and trace > .3:
            depth = 1 - d / width
            layers.append((RUT, (.34, .46, .56, .66)[stage - 1] * (.6 + .4 * depth) * (.85 if diagonal else 1)))
            if stage >= 3 and d < width * .5:
                layers.append((RUT, (.2, .3)[stage - 3]))
    return layers


def prints(stage, u, v, period, diagonal):
    """Layers for footprints: small ovals stepping left and right along the line, on a trodden strip."""
    layers = []
    band = (0, 3.0, 3.8, 4.8)[stage - 1]
    if band and abs(v) < band:
        a = (0, .07, .13, .24)[stage - 1] * (1 - (abs(v) / band) ** 2)
        if stage == 4 and abs(v) < 2:
            a += .08
        layers.append((SOIL, a))
    steps = 2 if diagonal else 4  # An even number, so feet alternate across the repeat.
    stride = period / steps
    # One way along the path at first; from stage 3 the walk back too, in between.
    sets = [(0.0, 2.2)] if stage <= 2 else [(0.0, 2.2), (stride / 2, 1.5)]
    alpha = (.52, .58, .6, .62)[stage - 1]
    for offset, side in sets:
        for k in range(-1, steps + 2):
            centre = offset + k * stride
            across = side if k % 2 == 0 else -side
            du, dv = (u - centre) / 1.4, (v - across) / .9
            if du * du + dv * dv < 1:
                layers.append((PRINT, alpha * (1 - .3 * (du * du + dv * dv))))
    return layers


def texture(kind, stage, diagonal):
    to_path, period, across = frame(diagonal)
    image = Image.new('RGBA', (SIZE, SIZE))
    for y in range(SIZE):
        for x in range(SIZE):
            acc = [0.0, 0.0, 0.0, 0.0]
            for sy in range(SUPER):
                for sx in range(SUPER):
                    u, v = to_path(x + (sx + .5) / SUPER, y + (sy + .5) / SUPER)
                    if across:
                        v = (v + across / 2) % across - across / 2
                    px = (0, 0, 0, 0)
                    for color, alpha in (ruts if kind == 'ruts' else prints)(stage, u % period, v, period, diagonal):
                        px = over(px, color, min(1, alpha))
                    for i in range(3):
                        acc[i] += px[i] * px[3]
                    acc[3] += px[3]
            n = SUPER * SUPER
            a = acc[3] / n
            if a <= 0:
                continue
            jitter = .88 + .24 * noise(x, y, stage * 7 + (kind == 'ruts') + 2 * diagonal)
            rgb = [acc[i] / acc[3] for i in range(3)]
            if kind == 'ruts' and stage >= 3 and a > .05 and noise(x, y, 99 + stage) > .93:
                rgb, a = list(PEBBLE), max(a, .45)  # A few stones turned up by the wheels.
            image.putpixel((x, y), (*[round(c) for c in rgb], min(255, round(a * jitter * 255))))
    return image


def main():
    textures = ASSETS / 'textures/block'
    models = ASSETS / 'models/block'
    states = ASSETS / 'blockstates'
    (models).mkdir(parents=True, exist_ok=True)
    template = {
        'ambientocclusion': False,
        'textures': {'particle': 'minecraft:block/coarse_dirt'},
        'elements': [{
            'from': [0, .25, 0],
            'to': [16, .25, 16],
            'shade': False,
            'faces': {'up': {'uv': [0, 0, 16, 16], 'texture': '#wear'}},
        }],
    }
    write(models / 'path_wear_template.json', template)
    for block, kind in (('wagon_ruts', 'ruts'), ('footprints', 'prints')):
        variants = {}
        for stage in range(1, 5):
            for diagonal in (False, True):
                name = f'{block}_{"diagonal" if diagonal else "straight"}_{stage}'
                texture(kind, stage, diagonal).save(textures / f'{name}.png', optimize=True)
                write(models / f'{name}.json', {
                    'parent': 'riversandroots:block/path_wear_template',
                    'textures': {'wear': f'riversandroots:block/{name}'},
                })
            for trend, diagonal, turn in (
                    ('north_south', False, 0), ('east_west', False, 90),
                    ('northwest', True, 0), ('northeast', True, 90)):
                model = f'riversandroots:block/{block}_{"diagonal" if diagonal else "straight"}_{stage}'
                variants[f'trend={trend},wear={stage}'] = [
                    {'model': model, **({'y': turn} if turn else {})},
                    {'model': model, 'y': turn + 180},
                ]
        write(states / f'{block}.json', {'variants': variants})


def write(path, data):
    path.write_text(json.dumps(data, indent=2) + '\n')


if __name__ == '__main__':
    main()
