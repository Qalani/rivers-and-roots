#!/usr/bin/env python3
"""Carrier's Hut models, carrying props, recipe and language entries.

A small thatched timber hut that sets its back against a fishery, Wagon Depot or their storage, plus the props
its Coglings carry with: a tied sack, a woven basket, a shoulder yoke and the rope a yoke basket hangs from. It
shares the transport livery (dark timber, warped-plank teal, cut copper, the mod's rope and thatch) and the
named-cuboid authoring with exposed-union face clipping of art/wagon_transport_assets.py. No raster images are
generated, sampled, copied or redistributed: every face references an existing Minecraft or Rivers and Roots
texture.

Run from any directory with Python 3 (Pillow is used for the geometry preview):

    python3 art/carrier_hut_assets.py
"""
from pathlib import Path
import hashlib
import json
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
from riverkeeper_building_assets import box, shell  # noqa: E402
import wagon_transport_assets as wagon  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/riversandroots'
DATA = ROOT / 'src/main/resources/data/riversandroots'
ART = ROOT / 'art/carrier_hut'
TEXTURES = {
    'wood': 'minecraft:block/spruce_planks',
    'dark': 'minecraft:block/stripped_dark_oak_log',
    'teal': 'minecraft:block/warped_planks',
    'copper': 'minecraft:block/cut_copper',
    'patina': 'minecraft:block/weathered_cut_copper',
    'thatch': 'riversandroots:block/thatch',
    'stone': 'minecraft:block/cobblestone',
    'binding': 'riversandroots:block/fishery_rope',
    'barrel': 'minecraft:block/barrel_side',
    'end': 'minecraft:block/barrel_top',
    'glow': 'minecraft:block/ochre_froglight_side',
    'sack': 'minecraft:block/brown_wool',
    'basket': 'minecraft:block/stripped_bamboo_block',
    'pole': 'minecraft:block/stripped_spruce_log',
    'particle': 'minecraft:block/spruce_planks',
}
WRITTEN_MODELS = []


def model(pieces, display=None):
    result = {'parent': 'minecraft:block/block', 'ambientocclusion': True, 'textures': TEXTURES,
              'elements': pieces}
    if display:
        result['display'] = display
    return result


def emit(name, pieces, display=None, clip=True):
    path = ASSETS / f'models/block/{name}.json'
    wagon.write(path, model(shell(pieces) if clip else pieces, display))
    wagon.write(ART / f'{name}-editable.json', model(pieces, display))
    WRITTEN_MODELS.append(path)


def hut():
    """Door on the north face (-Z); the back (+Z) touches the storage the hut serves."""
    result = [
        box('cobble_footing', (.5, 0, .5), (15.5, 1.5, 15.5), 'stone'),
        box('plank_walls', (1.5, 1.5, 1.5), (14.5, 10.5, 14.5), 'wood'),
        box('teal_wall_band', (1.35, 5.2, 1.35), (14.65, 6.1, 14.65), 'teal'),
    ]
    for x in (1, 13.5):
        for z in (1, 13.5):
            result.append(box(f'corner_post_{x}_{z}', (x, 1.5, z), (x + 1.5, 10.8, z + 1.5), 'dark'))
    # Door with its frame, a copper handle, and a lantern on a bracket beside it.
    result += [
        box('door_leaf', (5.6, 1.5, 1.15), (10.4, 8.8, 1.5), 'dark'),
        box('door_teal_panel', (6.3, 4.6, 1.0), (9.7, 7.9, 1.15), 'teal'),
        box('door_lintel', (5.0, 8.8, 1.0), (11.0, 9.7, 1.5), 'dark'),
        box('door_jamb_left', (5.0, 1.5, 1.0), (5.6, 8.8, 1.5), 'dark'),
        box('door_jamb_right', (10.4, 1.5, 1.0), (11.0, 8.8, 1.5), 'dark'),
        box('door_handle', (9.0, 4.6, .75), (9.6, 5.3, 1.0), 'copper'),
        box('lantern_bracket', (12.3, 8.6, .7), (12.9, 9.6, 1.5), 'dark'),
        box('lantern_cap', (11.9, 8.2, .3), (13.3, 8.6, 1.7), 'copper'),
        box('lantern_glow', (12.05, 6.8, .45), (13.15, 8.2, 1.55), 'glow'),
        box('lantern_base', (11.9, 6.5, .3), (13.3, 6.8, 1.7), 'copper'),
        # A copper sign over the door: a crate between two arrows, the hut's one job.
        box('sign_board', (5.4, 9.7, 1.1), (10.6, 10.5, 1.5), 'wood'),
        box('sign_crate', (7.4, 9.85, .95), (8.6, 10.35, 1.1), 'copper'),
        box('sign_arrow_left', (5.9, 9.95, .95), (7.0, 10.25, 1.1), 'patina'),
        box('sign_arrow_right', (9.0, 9.95, .95), (10.1, 10.25, 1.1), 'patina'),
    ]
    # Stepped thatch with a dark ridge; the gables face east and west.
    result += [
        box('thatch_eaves', (0, 10.5, 0), (16, 12, 16), 'thatch'),
        box('thatch_middle', (.4, 12, 2.2), (15.6, 13.5, 13.8), 'thatch'),
        box('thatch_top', (.8, 13.5, 4.6), (15.2, 14.8, 11.4), 'thatch'),
        box('roof_ridge', (.6, 14.8, 6.7), (15.4, 15.5, 9.3), 'dark'),
        box('ridge_cap_west', (.3, 14.6, 6.5), (1.1, 15.6, 9.5), 'copper'),
        box('ridge_cap_east', (14.9, 14.6, 6.5), (15.7, 15.6, 9.5), 'copper'),
    ]
    # The hatch at the back that opens into the storage behind it.
    result += [
        box('back_hatch_frame', (5.2, 2.6, 14.5), (10.8, 7.4, 15.9), 'patina'),
        box('back_hatch_door', (6.0, 3.4, 15.9), (10.0, 6.6, 16), 'dark'),
    ]
    # A small barrel tucked against the front wall, beside the door.
    result += wagon.barrel('door_barrel', 1.9, 1.5, .1, 2.6, 3.4)
    return result


def sack():
    """A tied sack, centred on the origin: about five pixels across, seven tall."""
    return [
        box('sack_body', (-2.6, 0, -2.2), (2.6, 4.6, 2.2), 'sack'),
        box('sack_shoulder', (-2.2, 4.6, -1.8), (2.2, 5.4, 1.8), 'sack'),
        box('sack_neck', (-1.0, 5.4, -.9), (1.0, 6.2, .9), 'sack'),
        box('sack_tie', (-1.2, 5.6, -1.1), (1.2, 6.0, 1.1), 'binding'),
        box('sack_tuft', (-.8, 6.2, -.7), (.8, 6.8, .7), 'sack'),
    ]


def basket():
    """An open woven basket, centred on the origin; the carried item pokes out of the top."""
    return [
        box('basket_floor', (-2.6, 0, -2.2), (2.6, .6, 2.2), 'basket'),
        box('basket_front', (-2.8, 0, -2.4), (2.8, 4.6, -1.9), 'basket'),
        box('basket_back', (-2.8, 0, 1.9), (2.8, 4.6, 2.4), 'basket'),
        box('basket_left', (-2.8, 0, -1.9), (-2.3, 4.6, 1.9), 'basket'),
        box('basket_right', (2.3, 0, -1.9), (2.8, 4.6, 1.9), 'basket'),
        box('rim_front', (-3.0, 4.4, -2.6), (3.0, 5.0, -1.9), 'binding'),
        box('rim_back', (-3.0, 4.4, 1.9), (3.0, 5.0, 2.6), 'binding'),
        box('rim_left', (-3.0, 4.4, -1.9), (-2.3, 5.0, 1.9), 'binding'),
        box('rim_right', (2.3, 4.4, -1.9), (3.0, 5.0, 1.9), 'binding'),
    ]


def yoke():
    """A shoulder pole, centred on the origin; the baskets hang from its copper-capped ends."""
    return [
        box('yoke_pole', (-8.2, 0, -.5), (8.2, .9, .5), 'pole'),
        box('yoke_cap_west', (-8.6, -.1, -.6), (-8.0, 1.0, .6), 'copper'),
        box('yoke_cap_east', (8.0, -.1, -.6), (8.6, 1.0, .6), 'copper'),
        box('yoke_shoulder_pad', (-2.4, -.3, -.7), (2.4, .1, .7), 'binding'),
    ]


def rope():
    """The rope a yoke basket swings on: from the pole end down to the basket's rim."""
    return [box('hanging_rope', (-.2, 0, -.2), (.2, 4.6, .2), 'binding')]


def block_resources(name):
    wagon.write(ASSETS / f'blockstates/{name}.json', {'variants': {
        'facing=' + f: {'model': 'riversandroots:block/' + name, 'y': rotation}
        for f, rotation in [('north', 0), ('east', 90), ('south', 180), ('west', 270)]}})
    wagon.write(ASSETS / f'models/item/{name}.json', {'parent': 'riversandroots:block/' + name})
    wagon.write(DATA / f'loot_table/blocks/{name}.json', {'type': 'minecraft:block', 'pools': [{
        'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': 'riversandroots:' + name}],
        'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})


def recipes():
    item = lambda name: {'item': 'minecraft:' + name}
    tag = lambda name: {'tag': 'minecraft:' + name}
    # Wheat thatch over a plank hut with a door, and a barrel for the goods it handles.
    wagon.write(DATA / 'recipe/carrier_hut.json', {
        'type': 'minecraft:crafting_shaped', 'category': 'misc',
        'pattern': ['WWW', 'PDP', 'PBP'],
        'key': {'W': item('wheat'), 'P': tag('planks'), 'D': tag('wooden_doors'), 'B': item('barrel')},
        'result': {'id': 'riversandroots:carrier_hut', 'count': 1}})
    wagon.write(DATA / 'advancement/recipes/carrier_hut.json', {
        'parent': 'minecraft:recipes/root',
        'criteria': {'has_cogling': {'trigger': 'minecraft:inventory_changed',
                                     'conditions': {'items': [{'items': ['riversandroots:river_crew']}]}}},
        'requirements': [['has_cogling']], 'rewards': {'recipes': ['riversandroots:carrier_hut']}})


def language():
    path = ASSETS / 'lang/en_us.json'
    values = json.loads(path.read_text())
    values.update({
        'block.riversandroots.carrier_hut': 'Carrier’s Hut',
        'block.riversandroots.carrier_hut.hint_1': 'Set its back against a chest, fishery, Catch Store, Delivery Landing, Wagon Depot or Cargo Store.',
        'block.riversandroots.carrier_hut.hint_2': 'Right-click with Coglings to hire up to three carriers.',
        'block.riversandroots.carrier_hut.hint_3': 'Link it to another hut within 32 blocks, in its menu or at a Transport Hub.',
        'block.riversandroots.carrier_hut.hint_4': 'Coglings carry the Send goods over, then bring the Bring back goods home.',
        'item.riversandroots.river_crew.landing_hint': 'Use on a fishery, Delivery Landing, Wagon Depot or Carrier’s Hut to hire it as a dockhand or carrier.',
    })
    wagon.write(path, values)


def audit():
    vanilla = wagon.vanilla_assets()
    names = set(vanilla.namelist())
    records = {}
    for path in WRITTEN_MODELS:
        data = json.loads(path.read_text())
        elements, textures = data['elements'], data['textures']
        for e in elements:
            assert all(-16 <= e['from'][i] < e['to'][i] <= 32 for i in range(3)), (path, e['name'])
            for face in e['faces'].values():
                assert all(0 <= v <= 16 for v in face['uv']), (path, e['name'], 'UV')
                reference = face['texture']
                assert reference.startswith('#') and reference[1:] in textures
                namespace, name = textures[reference[1:]].split(':', 1)
                assert ((ASSETS / 'textures' / f'{name}.png').is_file() if namespace == 'riversandroots'
                        else f'assets/{namespace}/textures/{name}.png' in names), (path, name)
        records[str(path.relative_to(ROOT))] = {
            'elements': len(elements),
            'bounds': [[min(e['from'][i] for e in elements) for i in range(3)],
                       [max(e['to'][i] for e in elements) for i in range(3)]],
            'materials_resolve': True,
            'sha256': hashlib.sha256(path.read_bytes()).hexdigest()}
    vanilla.close()
    wagon.write(ART / 'resource-audit.json', records)
    return records


def preview():
    """An orthographic geometry review in simplified material colours, not an in-game screenshot."""
    import transport_network_preview as tp
    from PIL import Image, ImageDraw
    for texture, colour in {'minecraft:block/ochre_froglight_side': (226, 207, 155),
                            'riversandroots:block/thatch': (196, 166, 92),
                            'minecraft:block/cobblestone': (122, 122, 122),
                            'minecraft:block/spruce_planks': (114, 84, 48),
                            'minecraft:block/brown_wool': (114, 71, 40),
                            'minecraft:block/stripped_bamboo_block': (196, 178, 92),
                            'minecraft:block/stripped_spruce_log': (116, 90, 52)}.items():
        tp.COLORS.setdefault(texture, colour)
    models = ASSETS / 'models/block'

    def load(name, scale=1, offset=(0, 0, 0)):
        data = json.loads((models / (name + '.json')).read_text())
        result = []
        for e in data['elements']:
            p = json.loads(json.dumps(e))
            for edge in ('from', 'to'):
                p[edge] = [v * scale + s for v, s in zip(e[edge], offset)]
            p['_textures'] = data['textures']
            result.append(p)
        return result

    def props():
        pieces = load('carrier_sack', 2, (-24, 0, 8)) + load('carrier_basket', 2, (0, 0, 8))
        pieces += load('carrier_yoke', 2, (26, 14, 8))
        for x in (26 - 15.2, 26 + 15.2):
            pieces += load('carrier_rope', 2, (x, 4.8, 8)) + load('carrier_basket', 1.6, (x, -3, 8))
        return pieces

    image = Image.new('RGB', (1440, 760), '#e9e9de')
    draw = ImageDraw.Draw(image)
    draw.text((70, 40), 'RIVERS AND ROOTS · CARRIER’S HUT', font=tp.font(36, True), fill='#254b43')
    draw.text((70, 92), 'Hut and carrying props • native model geometry and material palette',
              font=tp.font(24), fill='#456456')
    cards = [('Carrier’s Hut', 'Door to the footpath • back against the storage', load('carrier_hut')),
             ('Carrying props', 'Sack, basket and yoke, shown at twice size', props())]
    for i, (title, subtitle, pieces) in enumerate(cards):
        x, y = 55 + i * 690, 150
        draw.rounded_rectangle((x, y, x + 660, y + 520), radius=16, fill='#f6f5ec')
        draw.text((x + 26, y + 20), title, font=tp.font(29, True), fill='#2e5044')
        draw.text((x + 26, y + 60), subtitle, font=tp.font(18), fill='#637265')
        tp.render(draw, pieces, (x + 38, y + 103, 584, 390))
    draw.text((70, 700), 'Geometry inspection preview; not an in-game screenshot.', font=tp.font(20), fill='#52695c')
    out = ART / 'model-geometry-preview.png'
    out.parent.mkdir(parents=True, exist_ok=True)
    image.save(out)
    return out


def main():
    emit('carrier_hut', hut(), display=wagon.DISPLAY)
    for name, pieces in [('carrier_sack', sack()), ('carrier_basket', basket()), ('carrier_yoke', yoke()),
                         ('carrier_rope', rope())]:
        emit(name, pieces)
    block_resources('carrier_hut')
    recipes()
    language()
    axe_path = ROOT / 'src/main/resources/data/minecraft/tags/block/mineable/axe.json'
    axe = json.loads(axe_path.read_text())
    if 'riversandroots:carrier_hut' not in axe['values']:
        axe['values'].append('riversandroots:carrier_hut')
    wagon.write(axe_path, axe)
    records = audit()
    out = preview()
    wagon.write(ART / 'provenance.json', {
        'generator': 'art/carrier_hut_assets.py',
        'authoring': 'Original named cuboid geometry with exposed-union face clipping',
        'license': 'MIT', 'new_raster_assets': [], 'vanilla_texture_pixels_embedded': False,
        'materials': TEXTURES, 'models': list(records),
        'props_origin': 'centred on the model origin; drawn in Cogling body space, one model pixel per body pixel',
        'preview': str(out.relative_to(ROOT))})
    print(json.dumps({'models': len(records)}))


if __name__ == '__main__':
    main()
