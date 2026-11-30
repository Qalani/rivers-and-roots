#!/usr/bin/env python3
"""Native delivery base models and recipes using existing material references.

No raster assets are generated or altered. New geometry uses named cuboids and
the project's solid-union face clipping; craft items assemble the same existing
parts seen in the world. Run this file from any directory with Python 3 and the
existing art tools' dependencies (Pillow is imported by the shared mesh helper).
The retired waybill keeps its compatibility model, but its recipe is no longer
generated. Run transport_network_assets.py for the 1.26 transport additions.
"""
from pathlib import Path
import copy
import json
import sys

from riverkeeper_building_assets import box, shell

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/riversandroots'
DATA = ROOT / 'src/main/resources/data/riversandroots'
ART = ROOT / 'art/river_deliveries'
TEXTURES = json.loads((ASSETS / 'models/block/fishery_skiff.json').read_text())['textures']
TEXTURES = {**TEXTURES, 'paper': 'minecraft:block/white_wool'}
LANDING_TEXTURES = {**TEXTURES, 'teal': 'minecraft:block/warped_planks',
                   'bright_copper': 'minecraft:block/cut_copper',
                   'rear': 'minecraft:block/stripped_dark_oak_log'}
DISPLAY = {
    'gui': {'rotation': [30, 225, 0], 'translation': [0, -1.5, 0], 'scale': [.62, .62, .62]},
    'ground': {'translation': [0, 3, 0], 'scale': [.25, .25, .25]},
    'fixed': {'rotation': [0, 180, 0], 'scale': [.48, .48, .48]},
    'thirdperson_righthand': {'rotation': [75, 45, 0], 'translation': [0, 2, 0], 'scale': [.34, .34, .34]},
    'thirdperson_lefthand': {'rotation': [75, 225, 0], 'translation': [0, 2, 0], 'scale': [.34, .34, .34]},
    'firstperson_righthand': {'rotation': [0, 45, 0], 'scale': [.38, .38, .38]},
    'firstperson_lefthand': {'rotation': [0, 225, 0], 'scale': [.38, .38, .38]},
}


def write(path, content):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(content, indent=2, ensure_ascii=False) + '\n')


def model(elements, display=None, textures=None):
    return {'parent': 'minecraft:block/block', 'ambientocclusion': True,
            'textures': textures or TEXTURES, 'display': display or DISPLAY, 'elements': elements}


def part(name, offset=(0, 0, 0), scale=1):
    """Translate already-clipped existing component faces without rewriting their UVs."""
    result = copy.deepcopy(json.loads((ASSETS / f'models/block/{name}.json').read_text())['elements'])
    for element in result:
        for key in ('from', 'to'):
            element[key] = [round(scale * value + shift, 6) for value, shift in zip(element[key], offset)]
        if 'rotation' in element:
            element['rotation']['origin'] = [round(scale * value + shift, 6)
                for value, shift in zip(element['rotation']['origin'], offset)]
    return result


def landing():
    pieces = []
    for z in (0, 4, 8, 12):
        pieces.append(box(f'raised_walkway_{z}', (0, 16, z), (16, 18, z + 3.85), 'rear' if z == 12 else 'wood'))
    for z in (1, 13):
        pieces.append(box(f'wet_crossbeam_{z}', (.5, 13.5, z), (15.5, 16, z + 2), 'dark'))
    for x in (.5, 13.8):
        for z in (.5, 13.8):
            stem = f'{x}_{z}'
            pieces.extend([
                box('wet_pile_' + stem, (x, 0, z), (x + 1.7, 16, z + 1.7), 'dark'),
                box('mooring_post_' + stem, (x, 16, z), (x + 1.7, 22.6, z + 1.7), 'wood'),
                box('rope_wrap_' + stem, (x - .15, 19.35, z - .15), (x + 1.85, 20.25, z + 1.85), 'binding'),
                box('copper_cap_' + stem, (x - .1, 22.6, z - .1), (x + 1.8, 23.2, z + 1.8),
                    'bright_copper' if z == .5 else 'rear'),
            ])
            if z == .5:
                pieces.append(box('teal_front_post_' + stem, (x-.06, 18.3, z-.06), (x+1.76, 19.35, z+1.76), 'teal'))
    # Native material inlays, not coplanar decals: the stepped arrow points north
    # (negative Z), exactly like launchFacing and the cardinal blockstate rotations.
    # The 0.08px raise leaves the existing worker/deck collision untouched.
    pieces.extend([
        box('teal_river_facing_edge', (2.2, 16.25, -.20), (13.8, 17.85, .20), 'teal'),
        box('copper_open_berth_lip', (2.2, 17.85, -.20), (13.8, 18.04, .20), 'bright_copper'),
        box('teal_direction_inlay', (4.6, 18, 1.9), (11.4, 18.035, 12.0), 'teal'),
        box('copper_arrow_shaft', (7.25, 18.035, 5.75), (8.75, 18.08, 11), 'bright_copper'),
        box('copper_arrow_tip', (7.4, 18.035, 2.5), (8.6, 18.08, 3.6), 'bright_copper'),
        box('copper_arrow_head_middle', (6.2, 18.035, 3.6), (9.8, 18.08, 4.7), 'bright_copper'),
        box('copper_arrow_head_base', (5.1, 18.035, 4.7), (10.9, 18.08, 5.8), 'bright_copper'),
        box('rear_cargo_edge', (2.2, 16.3, 15.65), (13.8, 17.75, 15.9), 'rear'),
    ])
    return pieces


def parcel():
    pieces = [box('parcel_floor', (-7, 0, -6), (7, 1.5, 6), 'wood')]
    for z in (-6, 4.8):
        for y in (1.5, 5):
            pieces.append(box(f'long_slat_{z}_{y}', (-7, y, z), (7, y + 2, z + 1.2), 'wood'))
    for x in (-7, 5.8):
        for y in (1.5, 5):
            pieces.append(box(f'end_slat_{x}_{y}', (x, y, -6), (x + 1.2, y + 2, 6), 'wood'))
        for z in (-6, 4.8):
            pieces.append(box(f'corner_binding_{x}_{z}', (x, 0, z), (x + 1.2, 8, z + 1.2), 'binding'))
    return pieces


def waybill():
    pieces = [box('folded_paper', (3, 1.5, 7.7), (13, 14.5, 8.3), 'paper'),
              box('paper_fold', (11.5, 12.7, 7.6), (13, 14.5, 8.4), 'binding'),
              box('copper_seal', (4, 2.6, 7.35), (6.5, 5.1, 8.65), 'copper'),
              box('seal_stamp', (4.55, 3.15, 7.25), (5.95, 4.55, 8.75), 'patina')]
    # A stepped river line reads on both faces when the reusable waybill is held.
    for index, (x, y, width, height) in enumerate([(5, 11, 4.8, .45), (9.35, 8.5, .45, 2.5),
                                                 (7.1, 8.1, 2.7, .45), (7.1, 5.6, .45, 2.5),
                                                 (7.1, 5.2, 3.8, .45)]):
        for face, z in [('front', 7.56), ('back', 8.3)]:
            pieces.append(box(f'river_line_{face}_{index}', (x, y, z), (x + width, y + height, z + .14), 'patina'))
    return pieces


def shaped(name, pattern, key, count=1):
    write(DATA / f'recipe/{name}.json', {'type': 'minecraft:crafting_shaped', 'category': 'misc',
          'pattern': pattern, 'key': key, 'result': {'id': 'riversandroots:' + name, 'count': count}})


def advancement(name, ingredient):
    write(DATA / f'advancement/recipes/{name}.json', {
        'parent': 'minecraft:recipes/root',
        'criteria': {'has_ingredient': {'trigger': 'minecraft:inventory_changed',
            'conditions': {'items': [{'items': [ingredient]}]}}},
        'requirements': [['has_ingredient']], 'rewards': {'recipes': ['riversandroots:' + name]}})


def main():
    landing_model = model(shell(landing()), textures=LANDING_TEXTURES)
    write(ASSETS / 'models/block/delivery_landing.json', landing_model)
    write(ART / 'delivery_landing.json', model(landing(), textures=LANDING_TEXTURES))
    write(ASSETS / 'blockstates/delivery_landing.json', {'variants': {
        'facing=' + facing: {'model': 'riversandroots:block/delivery_landing', 'y': rotation}
        for facing, rotation in [('north', 0), ('east', 90), ('south', 180), ('west', 270)]}})
    write(ASSETS / 'models/item/delivery_landing.json', {'parent': 'riversandroots:block/delivery_landing'})
    if '--landing-only' in sys.argv:
        print('Generated the directional delivery landing using existing native texture references.')
        return
    write(ASSETS / 'models/block/river_cargo_crate.json', model(shell(parcel())))
    write(ART / 'river_cargo_crate.json', model(parcel()))

    hull = part('fishery_skiff')
    for side in (-1, 1):
        hull += part('fishery_paddlewheel', (8 + side * 7.466667, 2.133333, 8.933333), .75)
    hull_display = copy.deepcopy(DISPLAY)
    hull_display['gui'] = {'rotation': [28, 225, 0], 'translation': [0, 3, 0], 'scale': [.85, .85, .85]}
    write(ASSETS / 'models/item/fishery_skiff.json', model(hull, hull_display))
    worker = part('fishery_dockhand_body', (8, 1, 8)) + part('fishery_dockhand_head', (8, 9, 8))
    for side in (-1, 1):
        worker += part('fishery_dockhand_leg', (8 + side * 1.35, 5, 8))
        worker += part('fishery_dockhand_arm', (8 + side * 3.15, 8.3, 8))
    worker_display = copy.deepcopy(DISPLAY)
    worker_display['gui'] = {'rotation': [10, 205, 0], 'translation': [0, 0, 0], 'scale': [1.08, 1.08, 1.08]}
    worker_display['ground'] = {'translation': [0, 3, 0], 'scale': [.4, .4, .4]}
    write(ASSETS / 'models/item/river_crew.json', model(worker, worker_display))
    paper_display = copy.deepcopy(DISPLAY)
    paper_display['gui'] = {'rotation': [0, 0, -12], 'translation': [0, 0, 0], 'scale': [1.0, 1.0, 1.0]}
    write(ASSETS / 'models/item/river_waybill.json', model(shell(waybill()), paper_display))
    write(ART / 'river_waybill.json', model(waybill(), paper_display))

    shaped('fishery_skiff', ['S S', 'PBP', 'POP'], {
        'S': {'item': 'minecraft:string'}, 'P': {'tag': 'minecraft:planks'},
        'B': {'item': 'minecraft:barrel'}, 'O': {'item': 'minecraft:wooden_shovel'}})
    shaped('river_crew', [' W ', 'SCS', ' R '], {
        'W': {'tag': 'minecraft:wool'}, 'S': {'item': 'minecraft:stick'},
        'C': {'item': 'minecraft:copper_ingot'}, 'R': {'item': 'minecraft:redstone'}})
    shaped('delivery_landing', ['S S', 'PBP', 'LLL'], {
        'S': {'item': 'minecraft:string'}, 'P': {'tag': 'minecraft:planks'},
        'B': {'item': 'minecraft:barrel'}, 'L': {'tag': 'minecraft:wooden_slabs'}})
    # Its registry ID/model remains loadable for old saves; route planning moved to the hub.
    for retired in (DATA / 'recipe/river_waybill.json', DATA / 'advancement/recipes/river_waybill.json'):
        retired.unlink(missing_ok=True)
    for name, ingredient in [('fishery_skiff', 'minecraft:barrel'), ('river_crew', 'minecraft:copper_ingot'),
                             ('delivery_landing', 'minecraft:barrel')]:
        advancement(name, ingredient)
    write(DATA / 'loot_table/blocks/delivery_landing.json', {'type': 'minecraft:block', 'pools': [{
        'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': 'riversandroots:delivery_landing'}],
        'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})
    axe_path = ROOT / 'src/main/resources/data/minecraft/tags/block/mineable/axe.json'
    axe = json.loads(axe_path.read_text())
    if 'riversandroots:delivery_landing' not in axe['values']:
        axe['values'].append('riversandroots:delivery_landing')
        write(axe_path, axe)
    write(ART / 'provenance.json', {
        'release': '1.25.0', 'authoring': 'Original native cuboid geometry and existing articulated part assemblies',
        'generator': 'art/river_delivery_assets.py', 'original_assets_license': 'MIT',
        'new_raster_assets': [], 'vanilla_texture_pixels_embedded': False,
        'materials': TEXTURES, 'deck_top_pixels': 18, 'mooring_post_top_pixels': 23.2,
        'landing_revision': '1.28.0', 'landing_materials': LANDING_TEXTURES,
        'landing_orientation_audit': 'art/landing_orientation/resource-audit.json',
        'surfaces': 'New opaque geometry clipped against its solid union to remove internal and coplanar faces',
        'cargo': 'One open timber parcel around the actual stack; same parcel follows tray and both actors hands',
        'craft_item_models': ['fishery_skiff', 'river_crew', 'river_waybill', 'delivery_landing'],
        'worker_appearance': 'Craft item assembled from the same body, head, arms and legs as its real entity',
    })
    print('Generated delivery landing, parcel, craft-item models, recipes, advancements and loot.')


if __name__ == '__main__':
    main()
