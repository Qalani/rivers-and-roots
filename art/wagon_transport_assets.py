#!/usr/bin/env python3
"""Overland transport models, recipes and language entries: Cargo Wagon, Wagon Depot, Hitching Post.

The wagon is the Transport Skiff's overland sibling and shares its livery: dark oak timber, warped-plank teal,
cut copper and the mod's own rope, with the same named-cuboid authoring and exposed-union face clipping as
art/transport_network_assets.py. No raster images are generated, sampled, copied or redistributed: every face
references an existing Minecraft or Rivers and Roots texture.

Run from any directory with Python 3 (Pillow is used for the geometry preview):

    python3 art/wagon_transport_assets.py
"""
from pathlib import Path
import copy
import hashlib
import json
import math
import sys
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parent))
from riverkeeper_building_assets import box, shell  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/riversandroots'
DATA = ROOT / 'src/main/resources/data/riversandroots'
ART = ROOT / 'art/wagon_transport'
TEXTURES = {
    'wood': 'minecraft:block/dark_oak_planks',
    'dark': 'minecraft:block/stripped_dark_oak_log',
    'teal': 'minecraft:block/warped_planks',
    'copper': 'minecraft:block/cut_copper',
    'patina': 'minecraft:block/weathered_cut_copper',
    'iron': 'minecraft:block/iron_block',
    'binding': 'riversandroots:block/fishery_rope',
    'barrel': 'minecraft:block/barrel_side',
    'end': 'minecraft:block/barrel_top',
    'glow': 'minecraft:block/ochre_froglight_side',
    'particle': 'minecraft:block/dark_oak_planks',
}
DISPLAY = {
    'gui': {'rotation': [30, 225, 0], 'translation': [0, 0, 0], 'scale': [.62, .62, .62]},
    'ground': {'translation': [0, 3, 0], 'scale': [.25, .25, .25]},
    'fixed': {'rotation': [0, 180, 0], 'scale': [.48, .48, .48]},
    'thirdperson_righthand': {'rotation': [75, 45, 0], 'translation': [0, 2, 0], 'scale': [.34, .34, .34]},
    'thirdperson_lefthand': {'rotation': [75, 225, 0], 'translation': [0, 2, 0], 'scale': [.34, .34, .34]},
    'firstperson_righthand': {'rotation': [0, 45, 0], 'scale': [.38, .38, .38]},
    'firstperson_lefthand': {'rotation': [0, 225, 0], 'scale': [.38, .38, .38]},
}
WRITTEN_MODELS = []

# Shared with the Java renderer and entity (LandRoutes.RIDE, FisherySkiffEntityRenderer):
BODY_SCALE = .75            # same hull scale as the Transport Skiff
UNIT = BODY_SCALE / 16      # one model unit in world blocks
RIDE = .41                  # entity origin above the ground
WHEEL_RADIUS = .25          # world blocks, rim outer edge
WHEEL_MODEL_RADIUS = 5.4    # model units, rim outer edge
WHEEL_SCALE = round(WHEEL_RADIUS * 16 / WHEEL_MODEL_RADIUS, 4)
WHEEL_X, WHEEL_Z = .42, .234
WHEEL_Y = round(WHEEL_RADIUS - RIDE, 4)
DEPOT_DECK = 10             # pixels; LandRoutes.DEPOT_DECK = 10 / 16


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2, ensure_ascii=False) + '\n')


def model(pieces, display=None):
    return {'parent': 'minecraft:block/block', 'ambientocclusion': True,
            'textures': TEXTURES, 'display': display or DISPLAY, 'elements': pieces}


def emit(name, pieces, *, kind='block', display=None, clip=True):
    path = ASSETS / f'models/{kind}/{name}.json'
    write(path, model(shell(pieces) if clip else pieces, display))
    write(ART / f'{name}-editable.json', model(pieces, display))
    WRITTEN_MODELS.append(path)


def rotated(piece, angle, origin=(0, 0, 0), axis='x'):
    result = copy.deepcopy(piece)
    result['rotation'] = {'angle': angle, 'axis': axis, 'origin': list(origin)}
    return result


def barrel(name, x, y, z, width, height):
    result = [box(name + '_body', (x, y, z), (x + width, y + height, z + width), 'barrel'),
              box(name + '_lid', (x + .1, y + height, z + .1), (x + width - .1, y + height + .3, z + width - .1), 'end')]
    for band in (.7, height - 1):
        result.append(box(f'{name}_band_{band}', (x - .1, y + band, z - .1),
                          (x + width + .1, y + band + .55, z + width + .1), 'copper'))
    return result


def wagon_body():
    """A clockwork dray. Local front is -Z; the crew stands at the centre, cargo rides in the fore tray."""
    result = [
        # Running gear under the bed: two sills, axle beds, axles and the clockwork drive between them.
        box('port_sill', (2, -1.4, -.6), (4, .8, 16.6), 'dark'),
        box('starboard_sill', (12, -1.4, -.6), (14, .8, 16.6), 'dark'),
        box('broad_cargo_bed', (1, .8, 0), (15, 2.8, 16), 'wood'),
        box('front_bumper_beam', (1, -.8, -1.2), (15, .8, 0), 'dark'),
    ]
    axle_y = WHEEL_Y / UNIT
    for z, label in ((8 - WHEEL_Z / UNIT, 'front'), (8 + WHEEL_Z / UNIT, 'rear')):
        result += [box(f'{label}_axle', (-.9, axle_y - .6, z - .6), (16.9, axle_y + .6, z + .6), 'iron'),
                   box(f'{label}_axle_bed_port', (2.2, axle_y + .6, z - .9), (3.8, -1.4, z + .9), 'dark'),
                   box(f'{label}_axle_bed_starboard', (12.2, axle_y + .6, z - .9), (13.8, -1.4, z + .9), 'dark')]
    result += [
        box('clockwork_drive_case', (5, -2.6, 9.6), (11, -.2, 14.6), 'copper'),
        box('clockwork_gear_port', (4.5, -2.2, 10.4), (5, -.6, 13.8), 'patina'),
        box('clockwork_gear_starboard', (11, -2.2, 10.4), (11.5, -.6, 13.8), 'patina'),
        box('drive_chain_cover', (7.3, -2.2, 14.6), (8.7, -1.2, 16.2), 'iron'),
    ]
    # Side boards carry the transport livery: timber, a teal band and a copper rail.
    for x in (0, 14.8):
        result += [box(f'side_board_{x}', (x, 0, 0), (x + 1.2, 5.2, 16), 'wood'),
                   box(f'teal_livery_{x}', (x - .08, 1.4, .3), (x + 1.28, 3.0, 15.7), 'teal'),
                   box(f'copper_rail_{x}', (x - .1, 5.2, .1), (x + 1.3, 5.65, 15.9), 'copper')]
    result += [
        box('low_front_board', (1.2, .8, -.2), (14.8, 3.6, 1), 'dark'),
        box('front_board_teal_crest', (5.5, 1.6, -.35), (10.5, 3.0, -.2), 'teal'),
        box('front_board_copper_plate', (7.2, 1.9, -.45), (8.8, 2.7, -.35), 'copper'),
        box('tailgate', (1.2, .8, 15), (14.8, 4.6, 16.2), 'dark'),
        box('tailgate_hinge_port', (3, .6, 16.1), (4.4, 1.6, 16.5), 'copper'),
        box('tailgate_hinge_starboard', (11.6, .6, 16.1), (13, 1.6, 16.5), 'copper'),
        # Stern cleat for the hitching rope (FisherySkiffEntityRenderer.transportCleat).
        box('stern_cleat_base', (7.4, 3.0, 16.2), (8.6, 3.5, 16.8), 'dark'),
        box('stern_cleat', (6.9, 3.5, 16.45), (9.1, 3.95, 17.15), 'copper'),
        # The wind-up key that drives the clockwork, beside the cleat.
        box('winding_key_stem', (10.7, 2.4, 16.2), (11.5, 3.4, 17.4), 'iron'),
        box('winding_key_bow', (10.1, 2.0, 17.4), (12.1, 3.8, 17.8), 'copper'),
    ]
    # Fore cargo tray: rope ties across the bed, the centre left clear for the crew and parcels.
    result += [box('front_cargo_tie', (1.2, 2.8, 1.3), (14.8, 3.05, 1.65), 'binding'),
               box('front_cargo_tie_second', (1.2, 2.8, 6.1), (14.8, 3.05, 6.45), 'binding')]
    # Port stores and a stern barrel, where the Transport Skiff keeps them; the pennant mounts on the barrel.
    result += [box('port_storage_chest', (1.6, 2.8, 8.0), (5.4, 7.0, 11.4), 'wood'),
               box('port_storage_lid', (1.4, 7.0, 7.8), (5.6, 7.7, 11.6), 'teal'),
               box('storage_copper_lock', (3.0, 4.9, 7.65), (4.0, 6.0, 8.0), 'copper')]
    result += barrel('stern_barrel', 1.8, 2.8, 11.6, 3.4, 4.2)
    # Starboard lamp post: a lit lantern for the road, standing where the skiff carries its jib.
    result += [box('lamp_post_foot', (11.6, 2.8, 12.2), (14.2, 3.8, 14.8), 'iron'),
               box('lamp_post', (12.4, 3.8, 13.0), (13.4, 12.0, 14.0), 'dark'),
               box('lamp_arm', (12.4, 11.2, 10.4), (13.4, 12.0, 14.0), 'dark'),
               box('lantern_cap', (11.7, 10.4, 10.0), (14.1, 11.2, 12.4), 'copper'),
               box('lantern_glass', (12.0, 7.8, 10.3), (13.8, 10.4, 12.1), 'glow'),
               box('lantern_base', (11.7, 7.3, 10.0), (14.1, 7.8, 12.4), 'copper')]
    return result


def wagon_wheel():
    """Spoked wheel about the X axis, centred on the origin; the renderer turns it with distance rolled."""
    r = WHEEL_MODEL_RADIUS
    rim = [box('rim_top', (-.7, r - 1.2, -2.3), (.7, r, 2.3), 'dark'),
           box('rim_bottom', (-.7, -r, -2.3), (.7, -r + 1.2, 2.3), 'dark'),
           box('rim_front', (-.7, -2.3, -r), (.7, 2.3, -r + 1.2), 'dark'),
           box('rim_back', (-.7, -2.3, r - 1.2), (.7, 2.3, r), 'dark')]
    result = [box('hub', (-1.2, -1.2, -1.2), (1.2, 1.2, 1.2), 'copper'),
              box('axle_cap', (-1.6, -.6, -.6), (1.6, .6, .6), 'iron'),
              box('spoke_up', (-.4, 1.2, -.45), (.4, r - 1.2, .45), 'teal'),
              box('spoke_down', (-.4, -r + 1.2, -.45), (.4, -1.2, .45), 'teal'),
              box('spoke_front', (-.4, -.45, -r + 1.2), (.4, .45, -1.2), 'teal'),
              box('spoke_back', (-.4, -.45, 1.2), (.4, .45, r - 1.2), 'teal')]
    result += rim
    # Diagonal spokes and the rim's corner segments are the same pieces turned 45 degrees about the axle.
    for angle in (45, -45):
        result.append(rotated(box(f'spoke_diagonal_{angle}', (-.38, -r + 1.2, -.42), (.38, r - 1.2, .42), 'teal'),
                              angle))
        for piece in (rim[0], rim[1]):
            corner = copy.deepcopy(piece)
            corner['name'] = f"{piece['name']}_{angle}"
            result.append(rotated(corner, angle))
    return result


def deck_base(result, front_teal=True):
    """The low depot deck shared by the Wagon Depot and its Hitching Posts: top at ten pixels."""
    top = DEPOT_DECK
    result += [box('solid_footing', (.5, 0, .5), (15.5, top - 1.5, 15.5), 'wood'),
               box('teal_skirting_band', (.35, 3, .35), (15.65, 4.6, 15.65), 'teal')]
    for x in (0, 14):
        for z in (0, 14):
            result.append(box(f'corner_leg_{x}_{z}', (x, 0, z), (x + 2, top - 1.5, z + 2), 'dark'))
    for z in (0, 4, 8, 12):
        result.append(box(f'deck_plank_{z}', (0, top - 1.5, z), (16, top, z + 3.85),
                          'dark' if z == 12 else 'wood'))
    if front_teal:
        result += [box('teal_bay_facing_edge', (2.2, top - 1.75, -.2), (13.8, top - .15, .2), 'teal'),
                   box('copper_bay_lip', (2.2, top - .15, -.2), (13.8, top + .04, .2), 'copper')]
    return result


def corner_posts(result, rear_height=16, rear_rail=False):
    """Front hitching posts carry the copper ring the wagon's rope ties to, 14.6 px up (mooringAnchor)."""
    top = DEPOT_DECK
    for x in (1, 13):
        result += [box(f'front_post_{x}', (x, top, 1), (x + 2, 16, 3), 'wood'),
                   box(f'front_post_cap_{x}', (x - .1, 15.4, .9), (x + 2.1, 16, 3.1), 'copper'),
                   box(f'hitching_ring_{x}', (x - .2, 13.9, .8), (x + 2.2, 15.3, 3.2), 'copper'),
                   box(f'front_post_teal_band_{x}', (x - .06, 11.4, .94), (x + 2.06, 12.4, 3.06), 'teal'),
                   box(f'rear_post_{x}', (x, top, 13), (x + 2, rear_height, 15), 'dark'),
                   box(f'rear_post_cap_{x}', (x - .1, rear_height - .5, 12.9), (x + 2.1, rear_height, 15.1), 'copper')]
    if rear_rail:
        result += [box('rear_hitching_rail', (3, 12.5, 13.5), (13, 14, 14.5), 'dark'),
                   box('rail_hanging_ring', (7.2, 11.2, 13.4), (8.8, 12.5, 14.6), 'copper')]
    return result


def wagon_depot():
    result = deck_base([])
    # Copper arrow inlay on a teal panel, pointing to the bay in front (negative Z), like the landing's.
    y = DEPOT_DECK
    result += [box('teal_direction_inlay', (4.6, y, 1.9), (11.4, y + .035, 12.0), 'teal'),
               box('copper_arrow_shaft', (7.25, y + .035, 5.75), (8.75, y + .08, 11), 'copper'),
               box('copper_arrow_tip', (7.4, y + .035, 2.5), (8.6, y + .08, 3.6), 'copper'),
               box('copper_arrow_head_middle', (6.2, y + .035, 3.6), (9.8, y + .08, 4.7), 'copper'),
               box('copper_arrow_head_base', (5.1, y + .035, 4.7), (10.9, y + .08, 5.8), 'copper')]
    corner_posts(result)
    # A wagon wheel hung on the rear rail between the posts marks the depot from a distance.
    result += [box('rear_board', (3, 10, 15), (13, 13.2, 15.6), 'dark'),
               box('spare_wheel_rim', (5.4, 11.0, 15.6), (10.6, 16.0, 16.0), 'dark'),
               box('spare_wheel_spokes', (7.6, 11.6, 15.55), (8.4, 15.4, 15.9), 'teal'),
               box('spare_wheel_spokes_cross', (5.9, 13.1, 15.55), (10.1, 13.9, 15.9), 'teal'),
               box('spare_wheel_hub', (7.3, 12.8, 15.5), (8.7, 14.2, 16.1), 'copper')]
    return result


def hitching_post():
    result = deck_base([])
    corner_posts(result, rear_height=15, rear_rail=True)
    return result


def craft_wagon():
    """The item shows the world wagon: its body and four wheels at the same scale and places."""
    pieces = copy.deepcopy(wagon_body())
    wheel = wagon_wheel()
    for side in (-1, 1):
        for zsign in (-1, 1):
            centre = (8 + side * WHEEL_X / UNIT, WHEEL_Y / UNIT, 8 + zsign * WHEEL_Z / UNIT)
            factor = WHEEL_SCALE / BODY_SCALE
            for source in wheel:
                element = copy.deepcopy(source)
                element['name'] = f"{source['name']}_{side}_{zsign}"
                for edge in ('from', 'to'):
                    element[edge] = [round(v * factor + c, 5) for v, c in zip(element[edge], centre)]
                if 'rotation' in element:
                    element['rotation']['origin'] = [round(c, 5) for c in centre]
                pieces.append(element)
    # Lift the whole wagon so its wheels sit on the item's ground plane.
    lift = (RIDE - 0) / UNIT
    for element in pieces:
        for edge in ('from', 'to'):
            element[edge][1] = round(element[edge][1] + lift, 5)
        if 'rotation' in element:
            element['rotation']['origin'][1] = round(element['rotation']['origin'][1] + lift, 5)
    return pieces


def shaped(name, pattern, key):
    write(DATA / f'recipe/{name}.json', {'type': 'minecraft:crafting_shaped', 'category': 'misc',
          'pattern': pattern, 'key': key, 'result': {'id': 'riversandroots:' + name, 'count': 1}})


def unlock(name, ingredient):
    write(DATA / f'advancement/recipes/{name}.json', {'parent': 'minecraft:recipes/root',
        'criteria': {'has_ingredient': {'trigger': 'minecraft:inventory_changed',
                                        'conditions': {'items': [{'items': [ingredient]}]}}},
        'requirements': [['has_ingredient']], 'rewards': {'recipes': ['riversandroots:' + name]}})


def block_resources(name):
    write(ASSETS / f'blockstates/{name}.json', {'variants': {
        'facing=' + f: {'model': 'riversandroots:block/' + name, 'y': rotation}
        for f, rotation in [('north', 0), ('east', 90), ('south', 180), ('west', 270)]}})
    write(ASSETS / f'models/item/{name}.json', {'parent': 'riversandroots:block/' + name})
    write(DATA / f'loot_table/blocks/{name}.json', {'type': 'minecraft:block', 'pools': [{
        'rolls': 1, 'entries': [{'type': 'minecraft:item', 'name': 'riversandroots:' + name}],
        'conditions': [{'condition': 'minecraft:survives_explosion'}]}]})


def recipes():
    item = lambda name: {'item': 'minecraft:' + name}
    tag = lambda name: {'tag': 'minecraft:' + name}
    # Wheels replace the skiff's hull planks; the chest and iron frame match the Transport Skiff.
    shaped('cargo_wagon', ['PIP', 'WCW', 'PLP'], {'P': tag('planks'), 'I': item('iron_ingot'), 'C': item('chest'),
                                                  'W': item('copper_ingot'), 'L': item('chain')})
    # The landing recipe on solid ground: a barrel and slabs, with logs for the hitching posts.
    shaped('wagon_depot', ['LBL', 'PPP', 'SSS'], {'L': tag('logs'), 'B': item('barrel'), 'P': tag('planks'),
                                                  'S': tag('wooden_slabs')})
    shaped('hitching_post', ['L L', 'SCS', 'PPP'], {'L': tag('logs'), 'S': item('string'),
                                                    'C': item('copper_ingot'), 'P': tag('wooden_slabs')})
    for name, ingredient in [('cargo_wagon', 'minecraft:chest'), ('wagon_depot', 'minecraft:barrel'),
                             ('hitching_post', 'minecraft:copper_ingot')]:
        unlock(name, ingredient)


LAND_STATUS = {
    1: 'The wagon needs a River Crew',
    2: 'Assign a crewed Cargo Wagon',
    3: 'Finding an overland route',
    4: 'No overland route found',
    5: 'Needs open ground in front',
    7: 'Loading the wagon',
    14: 'Road blocked — waiting',
    16: 'Waiting for the depot worker',
    17: 'Waiting for the assigned wagon',
    18: 'Sending depot needs a worker',
    19: 'Receiving depot needs a worker',
    20: 'Receiving bay is occupied',
    22: 'Depot worker cannot reach the wagon',
    26: 'Waiting for the depot to load',
}
LAND_HINTS = {
    0: 'Use a Transport Hub to link this depot to a receiving Wagon Depot.',
    1: 'Right-click the Cargo Wagon with a River Crew member to fill its empty seat.',
    2: 'Set a Cargo Wagon down in front of this depot and seat a River Crew. A depot with a linked route takes the wagon on by itself.',
    3: 'The hub is searching the open ground between the depots. Found roads appear on the hub map as soon as they are found.',
    4: 'No open ground joins these depots within range. Wagons climb or drop one block at a time, need headroom and cannot ford water, lava or treetops. Open the Transport Hub to see the road lines; the search retries on its own.',
    5: 'The copper arrow and teal edge must face firm ground with headroom where a wagon can stand. Use Face open ground on an idle unattached depot.',
    6: 'Put items in this sending depot. A staffed receiving depot needs storage space and a free bay.',
    7: 'The depot worker physically carries parcels from this depot into the wagon. Keep the deck and its front edge clear.',
    8: 'Cargo is aboard the wagon and rolling to the receiving depot.',
    9: 'The receiving worker takes cargo from the wagon into the destination inventory.',
    10: 'The wagon is returning to its sending depot. Any remaining cargo stays aboard until handed over.',
    11: 'The receiving depot is not available in loaded terrain, or was replaced. Return to it and check the linked destination.',
    12: 'Make room in the receiving depot or its attached Cargo Store.',
    14: 'Something is in the way on loaded ground: a wall, a drop of more than one block, water, low headroom or another wagon. The road is rechecked once it is clear.',
    15: 'Put items in this sending depot, or its attached Cargo Store. The hub itself does not hold cargo.',
    16: 'The depot worker is handling another parcel. Keep its deck and front edge clear.',
    17: 'The assigned wagon is unavailable in loaded terrain. Explore its road or return to the wagon.',
    18: 'Right-click this sending depot with a River Crew member. The wagon driver does not staff the depot.',
    19: 'Right-click the receiving depot with a River Crew member so it can accept parcels.',
    20: 'Leave a free bay at the receiving depot. Add a Hitching Post, release its parked wagon, or move a loose wagon out of the bay.',
    21: 'The sending depot contains cargo, but none matches its Send samples. Change or remove the samples in this depot\'s menu.',
    22: 'Clear blocks from the deck and front edge, including headroom. The worker needs a physical path to the wagon.',
    23: 'The receiving worker is loading the saved B → A cargo choice into the wagon, then it rolls home.',
    24: 'These supplies came from the other end of this road and are kept here. Add fresh cargo, or remove and reinsert items to deliberately send them back.',
    25: 'A route change or release is waiting for every wagon to come home and unload. Wagons finish the trip they are on first; a wagon still loading puts its cargo back.',
    26: 'The wagon has reached this stretch on its voyage clock, but the terrain there is not active. It carries on as soon as it is, for example when a player is nearby. Delivery chunk loading may be turned off, or the world\'s delivery chunk limit reached.',
}


def language():
    path = ASSETS / 'lang/en_us.json'
    values = json.loads(path.read_text())
    values.update({
        'item.riversandroots.cargo_wagon': 'Cargo Wagon',
        'entity.riversandroots.cargo_wagon': 'Cargo Wagon',
        'crew.riversandroots.wagon_name': '%s’s Cargo Wagon',
        'item.riversandroots.cargo_wagon.place_hint': 'Use on firm ground, or on a Wagon Depot, to set down an empty clockwork wagon.',
        'item.riversandroots.cargo_wagon.crew_hint': 'Seat a River Crew to drive it; a depot with a route takes it on by itself.',
        'item.riversandroots.cargo_wagon.recover_hint': 'Sneak-use an empty, unassigned wagon with a wooden shovel to pack it up.',
        'block.riversandroots.wagon_depot': 'Wagon Depot',
        'block.riversandroots.wagon_depot.hint_1': 'Copper arrow and teal edge face the wagon bay: open, firm ground.',
        'block.riversandroots.wagon_depot.hint_2': 'Add a River Crew worker to both sending and receiving depots.',
        'block.riversandroots.wagon_depot.hint_3': 'Right-click to choose cargo: Send and Bring back sample slots, and Return on or off.',
        'block.riversandroots.wagon_depot.hint_4': 'Link it to another depot at a Transport Hub. A crewed wagon in its bay joins the route by itself.',
        'block.riversandroots.hitching_post': 'Hitching Post',
        'block.riversandroots.hitching_post.hint_1': 'Place beside a Wagon Depot, facing the same way, for another wagon bay (two per side).',
        'delivery.riversandroots.face_ground': 'Face open ground',
        'delivery.riversandroots.face_ground_hint': 'Turn an idle depot toward open ground a wagon can stand on, without losing its cargo or worker. First release its wagons and remove its Hitching Posts and upgrades. Active deliveries cannot be rotated.',
        'block.riversandroots.delivery_range_extender.place_hint': 'Place directly above a Delivery Landing or Wagon Depot. Extends its routes from 320 to 640 steps.',
        'block.riversandroots.delivery_cargo_store.place_hint': 'Place directly behind a Delivery Landing or Wagon Depot for 27 extra cargo slots.',
        'block.riversandroots.transport_hub.planning_hint': 'Planning desk for routes between Delivery Landings or Wagon Depots. Cargo and dock workers belong at the stops.',
        'item.riversandroots.river_crew.skiff_hint': 'Use on an empty skiff or wagon to seat this little worker.',
        'item.riversandroots.river_crew.landing_hint': 'Use on a fishery, Delivery Landing or Wagon Depot to hire its dockhand.',
    })
    for status, text in LAND_STATUS.items():
        values[f'delivery.riversandroots.land_status.{status}'] = text
    for status, text in LAND_HINTS.items():
        values[f'delivery.riversandroots.land_status_hint.{status}'] = text
    write(path, values)


def vanilla_assets():
    candidates = list(Path.home().glob('.gradle/caches/fabric-loom/1.21.1/minecraft-client.jar'))
    candidates += list((ROOT / '.gradle').rglob('minecraft-client*.jar'))
    for path in candidates:
        try:
            archive = zipfile.ZipFile(path)
        except (zipfile.BadZipFile, OSError):
            continue
        if 'assets/minecraft/textures/block/dark_oak_planks.png' in archive.namelist():
            return archive
        archive.close()
    raise RuntimeError('Run a Gradle build once so the Minecraft 1.21.1 client jar is cached, then retry.')


def audit():
    vanilla = vanilla_assets()
    names = set(vanilla.namelist())
    records = {}
    for path in WRITTEN_MODELS:
        data = json.loads(path.read_text())
        elements, textures = data['elements'], data['textures']
        for e in elements:
            assert all(-16 <= e['from'][i] < e['to'][i] <= 32 for i in range(3)), (path, e['name'])
            if 'rotation' in e:
                assert e['rotation']['angle'] in (-45, -22.5, 0, 22.5, 45), (path, e['name'])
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
    write(ART / 'resource-audit.json', records)
    return records


def preview():
    """An orthographic geometry review in simplified material colours, not an in-game screenshot."""
    import transport_network_preview as tp
    from PIL import Image, ImageDraw
    tp.COLORS.setdefault('minecraft:block/ochre_froglight_side', (226, 207, 155))
    models = ASSETS / 'models'

    def load(name, kind='block', scale=1, offset=(0, 0, 0)):
        data = json.loads((models / kind / (name + '.json')).read_text())
        result = []
        for e in data['elements']:
            if 'rotation' in e:
                continue
            p = copy.deepcopy(e)
            for edge in ('from', 'to'):
                p[edge] = [v * scale + s for v, s in zip(e[edge], offset)]
            p['_textures'] = data['textures']
            result.append(p)
        return result

    def wagon_scene():
        pieces = load('cargo_wagon', scale=BODY_SCALE, offset=(-8 * BODY_SCALE, RIDE * 16, -8 * BODY_SCALE))
        for side in (-1, 1):
            for zsign in (-1, 1):
                pieces += load('cargo_wagon_wheel', scale=WHEEL_SCALE,
                               offset=(side * WHEEL_X * 16, (RIDE + WHEEL_Y) * 16, zsign * WHEEL_Z * 16))
        pieces += load('fishery_crew_body', scale=.60, offset=(0, RIDE * 16 + 2.1, .3))
        pieces += load('fishery_crew_head', scale=.60, offset=(0, RIDE * 16 + 4.5, .3))
        return pieces

    def depot_scene():
        pieces = []
        for x, name in ((-16, 'hitching_post'), (0, 'wagon_depot'), (16, 'hitching_post')):
            pieces += load(name, offset=(x, 0, 0))
        return pieces

    image = Image.new('RGB', (2100, 760), '#e9e9de')
    draw = ImageDraw.Draw(image)
    draw.text((70, 40), 'RIVERS AND ROOTS · OVERLAND TRANSPORT', font=tp.font(36, True), fill='#254b43')
    draw.text((70, 92), 'Cargo Wagon, Wagon Depot and Hitching Posts • native model geometry and material palette',
              font=tp.font(24), fill='#456456')
    cards = [('Cargo Wagon', 'Clockwork dray • same crew, livery and module sockets', wagon_scene(), 16),
             ('Wagon Depot', 'Ten-pixel loading deck • copper arrow to the bay', load('wagon_depot'), None),
             ('Depot with Hitching Posts', 'One extra bay per post, two per side', depot_scene(), None)]
    for i, (title, subtitle, pieces, scale) in enumerate(cards):
        x, y = 55 + i * 690, 150
        draw.rounded_rectangle((x, y, x + 660, y + 520), radius=16, fill='#f6f5ec')
        draw.text((x + 26, y + 20), title, font=tp.font(29, True), fill='#2e5044')
        draw.text((x + 26, y + 60), subtitle, font=tp.font(18), fill='#637265')
        tp.render(draw, pieces, (x + 38, y + 103, 584, 390), scale=scale)
    draw.text((70, 700), 'Geometry inspection preview; not an in-game screenshot. Wheels are shown without their '
              'diagonal spokes, which are rotated pieces.', font=tp.font(20), fill='#52695c')
    out = ART / 'model-geometry-preview.png'
    out.parent.mkdir(parents=True, exist_ok=True)
    image.save(out)
    return out


def main():
    emit('cargo_wagon', wagon_body())
    emit('cargo_wagon_wheel', wagon_wheel())
    item_display = copy.deepcopy(DISPLAY)
    item_display['gui'] = {'rotation': [26, 225, 0], 'translation': [0, -1, 0], 'scale': [.66, .66, .66]}
    emit('cargo_wagon', craft_wagon(), kind='item', display=item_display)
    for name, pieces in [('wagon_depot', wagon_depot()), ('hitching_post', hitching_post())]:
        emit(name, pieces)
        block_resources(name)
    recipes()
    language()
    write(DATA / 'loot_table/entities/cargo_wagon.json', {'type': 'minecraft:entity', 'pools': []})
    axe_path = ROOT / 'src/main/resources/data/minecraft/tags/block/mineable/axe.json'
    axe = json.loads(axe_path.read_text())
    for name in ('wagon_depot', 'hitching_post'):
        if 'riversandroots:' + name not in axe['values']:
            axe['values'].append('riversandroots:' + name)
    write(axe_path, axe)
    records = audit()
    out = preview()
    write(ART / 'provenance.json', {
        'generator': 'art/wagon_transport_assets.py',
        'authoring': 'Original named cuboid geometry with exposed-union face clipping',
        'license': 'MIT', 'new_raster_assets': [], 'vanilla_texture_pixels_embedded': False,
        'materials': TEXTURES, 'models': list(records),
        'body_scale': BODY_SCALE, 'ride_height': RIDE, 'wheel_radius': WHEEL_RADIUS,
        'wheel_scale': WHEEL_SCALE, 'wheel_centres': [[-WHEEL_X, WHEEL_Y, -WHEEL_Z], [WHEEL_X, WHEEL_Y, WHEEL_Z]],
        'depot_deck_pixels': DEPOT_DECK, 'hitching_ring_pixels': 14.6, 'crew_scale_unchanged': .60,
        'preview': str(out.relative_to(ROOT))})
    print(json.dumps({'models': len(records), 'wheel_scale': WHEEL_SCALE, 'wheel_y': WHEEL_Y}))


if __name__ == '__main__':
    main()
