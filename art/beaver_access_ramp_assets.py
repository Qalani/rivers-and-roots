#!/usr/bin/env python3
"""Quarter-step bank ramps, with the user's unchanged full-length cross timbers."""
import json

from beaver_dam_assets import ASSETS, ART, ATLAS_SHA, REFERENCE, REFERENCE_SHA, mud, sha, write
from beaver_engineering_assets import FACING_ROTATIONS, block_loot, export, timber


def generate():
    reference, atlas = REFERENCE / 'long-log.json', REFERENCE / 'long-log.png'
    if sha(reference) != REFERENCE_SHA or sha(atlas) != ATLAS_SHA:
        raise ValueError('The original two-block log and texture must remain exact.')
    source = json.loads(reference.read_text())['elements'][0]
    pieces = []
    for layer in range(4):
        edge = 16 - layer * 4
        body = mud(f'mud_step_layer_{layer}', (8, layer * 4 + 2, edge / 2),
                   (16, 4, edge), (0, 0, 0))
        # Internal faces are not rendered. Separate exposed tread strips avoid
        # coincident faces where one layer touches the next.
        if layer:
            body['faces'].pop('down')
        if layer < 3:
            body['faces'].pop('up')
            tread = mud(f'exposed_tread_{layer}', (8, layer * 4 + 2, edge - 2),
                        (16, 4, 4), (0, 0, 0))
            tread['faces'] = {'up': tread['faces']['up']}
            pieces.append(tread)
        pieces.append(body)
    for index, (y, z, yaw) in enumerate(((3.1, 11, 87.7), (7.1, 7, 94.2), (11.2, 3, 84.6))):
        pieces.append(timber(f'whole_cross_timber_{index}', (8, y, z),
                             (.43 + index * .19, yaw, -.31 - index * .13), source))
    report = export('beaver_access_ramp', pieces, atlas.read_bytes(), particle='mud', facts={
        'release': '1.13.0', 'uphill_direction': 'north', 'step_height_pixels': 4,
        'collision': 'four quarter-height steps, matching the mud treads',
        'log_atlas_sha256': ATLAS_SHA, 'original_log_uvs': True,
    })
    write(ASSETS / 'blockstates/beaver_access_ramp.json', {'variants': {
        f'facing={facing}': {'model': 'riversandroots:block/beaver_access_ramp', 'y': angle}
        for facing, angle in FACING_ROTATIONS.items()}})
    write(ASSETS / 'models/item/beaver_access_ramp.json', {'parent': 'riversandroots:block/beaver_access_ramp'})
    block_loot('beaver_access_ramp', 'riversandroots:beaver_access_ramp')
    resources = ASSETS.parents[1]
    write(resources / 'data/riversandroots/recipe/beaver_access_ramp.json', {
        'type': 'minecraft:crafting_shaped', 'category': 'building', 'pattern': [' M', 'LM'],
        'key': {'M': {'item': 'minecraft:mud'}, 'L': {'tag': 'minecraft:logs'}},
        'result': {'id': 'riversandroots:beaver_access_ramp', 'count': 2}})
    tag = resources / 'data/minecraft/tags/block/mineable/shovel.json'
    data = json.loads(tag.read_text())
    if 'riversandroots:beaver_access_ramp' not in data['values']:
        data['values'].append('riversandroots:beaver_access_ramp')
    write(tag, data)
    for language in ('en_us', 'en_gb'):
        path = ASSETS / f'lang/{language}.json'
        data = json.loads(path.read_text())
        data['block.riversandroots.beaver_access_ramp'] = 'Beaver Access Ramp'
        write(path, data)
    write(ART / 'access_ramp_provenance.json', report)
    print(json.dumps(report))


if __name__ == '__main__':
    generate()
