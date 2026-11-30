#!/usr/bin/env python3
"""Native 1.26 transport assets, recipes and language entries.

All shapes are editable named cuboids clipped to their exposed solid union.
Transport livery references different existing Minecraft materials; no raster
images are generated, sampled, copied or redistributed by this authoring tool.
"""
from pathlib import Path
import copy
import hashlib
import json
import zipfile

from riverkeeper_building_assets import box, shell

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/riversandroots'
DATA = ROOT / 'src/main/resources/data/riversandroots'
ART = ROOT / 'art/transport_network'
TEXTURES = {
    'wood': 'minecraft:block/dark_oak_planks',
    'dark': 'minecraft:block/stripped_dark_oak_log',
    'teal': 'minecraft:block/warped_planks',
    'copper': 'minecraft:block/cut_copper',
    'patina': 'minecraft:block/weathered_cut_copper',
    'iron': 'minecraft:block/iron_block',
    'gold': 'minecraft:block/gold_block',
    'diamond': 'minecraft:block/diamond_block',
    'amethyst': 'minecraft:block/amethyst_block',
    'binding': 'riversandroots:block/fishery_rope',
    'barrel': 'minecraft:block/barrel_side',
    'end': 'minecraft:block/barrel_top',
    'paper': 'minecraft:block/white_wool',
    'ink': 'minecraft:block/black_terracotta',
    'red': 'minecraft:block/redstone_block',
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


def write(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2, ensure_ascii=False) + '\n')


def model(pieces, display=None, textures=None):
    return {'parent': 'minecraft:block/block', 'ambientocclusion': True,
            'textures': textures or TEXTURES, 'display': display or DISPLAY, 'elements': pieces}


def emit(name, pieces, *, kind='block', display=None, textures=None):
    path = ASSETS / f'models/{kind}/{name}.json'
    write(path, model(shell(pieces), display, textures))
    write(ART / f'{name}-editable.json', model(pieces, display, textures))
    WRITTEN_MODELS.append(path)


def barrel(name, x, y, z, width=3.6, height=5):
    result = [box(name + '_body', (x,y,z), (x+width,y+height,z+width), 'barrel'),
              box(name + '_lid', (x+.1,y+height,z+.1), (x+width-.1,y+height+.3,z+width-.1), 'end')]
    for band in (.7, height-1):
        result += [box(name+'_band_'+str(band), (x-.1,y+band,z-.1),
                       (x+width+.1,y+band+.55,z+width+.1), 'copper')]
    return result


def transport_hull():
    result = [box('deep_flat_keel', (2,-.6,.5), (14,.8,15.5), 'dark'),
              box('broad_cargo_deck', (1,.8,0), (15,2.8,16), 'wood'),
              box('forward_nose', (3,.5,-1), (13,2.5,0), 'dark'),
              box('rear_transom', (2,.5,16), (14,3,17), 'dark')]
    for x in (0,14.8):
        result += [box('timber_side_'+str(x), (x,0,0), (x+1.2,3.2,16), 'wood'),
                   box('teal_livery_'+str(x), (x-.08,1.15,.3), (x+1.28,2.6,15.7), 'teal'),
                   box('copper_rail_'+str(x), (x-.1,3.2,.1), (x+1.3,3.65,15.9), 'copper')]
    # The unchanged operator feet meet this deck at .13125 world blocks.
    # Fore cargo tray and the whole centre remain clear of permanent boxes.
    result += [box('front_cargo_tie', (3,2.8,1.2), (13,3.05,1.55), 'binding'),
               box('front_cargo_tie_second', (3,2.8,6.1), (13,3.05,6.45), 'binding'),
               box('port_storage_chest', (1.8,2.8,10.6), (5.5,7.3,12.9), 'wood'),
               box('port_storage_lid', (1.6,7.3,10.4), (5.7,8,13.1), 'teal'),
               box('storage_copper_lock', (3.1,5.1,10.25), (4.1,6.3,10.6), 'copper')]
    result += barrel('stern_barrel', 1.8,2.8,13.3,3.5,4.2)
    result += [box('stern_rope_cleat_base', (7.5,3,16.1), (8.5,3.6,17), 'dark'),
               box('stern_rope_cleat', (6.9,3.6,16.45), (9.1,4.05,17.25), 'copper')]
    # A small fixed jib sits to starboard, leaving the centre-line crew/handover unchanged.
    result += [box('crane_foot', (11.2,2.8,11.2), (14.3,4.0,14.2), 'iron'),
               box('crane_mast', (12.0,4.0,11.7), (13.5,12.2,13.3), 'dark'),
               box('crane_collar', (11.7,9.8,11.4), (13.8,11.1,13.6), 'copper'),
               box('crane_jib', (11.9,11.3,1.8), (13.6,12.6,13.5), 'teal'),
               box('crane_counterweight', (11.5,10.9,13.5), (14.0,12.8,16), 'iron'),
               box('winch_drum', (10.6,4.5,11.3), (12.1,6.5,13.7), 'binding'),
               box('jib_cable', (12.55,6.6,2.35), (12.85,11.3,2.65), 'binding'),
               box('cargo_hook_back', (12.25,5.65,2.15), (12.75,6.75,2.85), 'iron'),
               box('cargo_hook_tip', (12.25,5.45,2.15), (13.4,5.95,2.85), 'iron')]
    return result


def range_tower():
    result = []
    for x in (.5,13.5):
        for z in (.5,13.5):
            result += [box(f'corner_stanchion_{x}_{z}', (x,0,z), (x+2,14,z+2), 'dark'),
                       box(f'corner_collar_{x}_{z}', (x-.2,10,z-.2), (x+2.2,11,z+2.2), 'copper')]
    result += [box('clearance_roof', (0,14,0), (16,16.2,16), 'wood'),
               box('flat_teal_roof', (.4,16.2,.4), (15.6,18.2,15.6), 'teal'),
               box('front_copper_fascia', (1.9,14.2,-.1), (14.1,15.9,.4), 'copper'),
               box('back_copper_fascia', (1.9,14.2,15.6), (14.1,15.9,16.1), 'copper')]
    for x in (.4,11.6):
        for z in (.4,11.6):
            result.append(box(f'turret_drum_{x}_{z}', (x,17.0,z), (x+4,23.4,z+4), 'patina'))
            result.append(box(f'turret_rim_{x}_{z}', (x-.2,22.7,z-.2), (x+4.2,24,z+4.2), 'copper'))
            for dx in (0,2.6):
                for dz in (0,2.6):
                    result.append(box(f'merlon_{x}_{z}_{dx}_{dz}', (x+dx,24,z+dz), (x+dx+1.4,26.4,z+dz+1.4), 'teal'))
    # A compact optical beacon, rather than the fishery's pointy scanner canopy.
    result += [box('beacon_plinth', (6,18.2,6), (10,19.2,10), 'dark'),
               box('beacon_lens', (7,19.2,7), (9,22.7,9), 'amethyst'),
               box('beacon_copper_cap', (6.7,22.7,6.7), (9.3,23.3,9.3), 'copper')]
    return result


def cargo_store():
    result = [box('raised_store_base', (.5,0,.5), (15.5,2,15.5), 'dark'),
              box('large_store_box', (1,2,1), (15,13.8,15), 'wood'),
              box('store_teal_lid', (.6,13.8,.6), (15.4,15.5,15.4), 'teal')]
    for x in (2.5,11.5):
        result.append(box(f'store_rope_belt_{x}', (x,1.6,.7), (x+2,15.7,15.3), 'binding'))
    for x in (.6,14.0):
        for z in (.6,14.0):
            result.append(box(f'copper_corner_{x}_{z}', (x,1.7,z), (x+1.4,14,z+1.4), 'copper'))
    result += [box('wide_latch', (6.1,9.6,.4), (9.9,13.1,1), 'copper'),
               box('ivory_route_badge', (6.6,5.2,.5), (9.4,8.4,1), 'paper'),
               box('badge_arrow_shaft', (7.6,5.7,.35), (8.4,7.8,.5), 'teal'),
               box('badge_arrow_head', (7,7.0,.35), (9,7.8,.5), 'teal')]
    return result


def loading_crane():
    result = [box('crane_mount_plate', (1,0,1), (15,2,15), 'copper'),
              box('crane_pivot_base', (5,2,8), (11,4.5,14), 'iron'),
              box('heavy_mast', (6.5,4.5,9.5), (9.5,25,12.5), 'dark'),
              box('mast_belt', (6.0,17.5,9), (10,19,13), 'copper'),
              box('high_forward_jib', (6.5,24,-10), (9.5,27,14), 'teal'),
              box('boom_copper_tip', (6.2,23.7,-10.4), (9.8,27.4,-8.5), 'copper'),
              box('boom_counterweight', (5,23.2,13), (11,28.5,16), 'iron'),
              box('winch_spindle', (3.5,5.8,9.1), (6.5,9.4,13), 'binding'),
              box('winch_handle', (3.0,6.4,10.5), (3.5,10.5,11.4), 'iron'),
              box('raised_hoist_rope', (7.7,15,-9.4), (8.3,24,-8.8), 'binding'),
              box('raised_hook_shank', (7.2,13.8,-9.8), (8.2,15,-8.4), 'iron'),
              box('raised_hook_base', (7.2,13.8,-9.8), (10,14.6,-8.4), 'iron')]
    return result


def hub():
    result = [box('desk_rim', (0,12,0), (16,14.4,16), 'dark'),
              box('map_surface', (.5,14.4,.5), (15.5,15,15.5), 'teal'),
              box('ivory_chart', (1.4,15,1.4), (14.6,15.16,14.6), 'paper')]
    for x in (1,12.8):
        for z in (1,12.8):
            result += [box(f'desk_leg_{x}_{z}', (x,0,z), (x+2.2,12,z+2.2), 'dark'),
                       box(f'leg_collar_{x}_{z}', (x-.1,3,z-.1), (x+2.3,4,z+2.3), 'copper')]
    result += [box('route_drawer', (4.2,5.6,0), (11.8,10.9,3.6), 'wood'),
               box('drawer_handle', (7,7.5,-.4), (9,8.6,0), 'copper'),
               box('rear_crossbrace', (2,5,12.9), (14,7,15), 'wood')]
    for n, (x,z,w,d) in enumerate([(3,2.3,1.6,5),(3,6,5.6,1.6),(7,6,1.6,5.7),(7,10,5,1.6),(11.2,10,1.6,3)]):
        result.append(box(f'chart_river_{n}', (x,15.16,z), (x+w,15.25,z+d), 'patina'))
    for n,(x,z) in enumerate([(2.3,3.2),(9.2,11)]):
        result += [box(f'landing_pin_{n}', (x,15.25,z), (x+1.2,16.8,z+1.2), 'copper'),
                   box(f'landing_flag_{n}', (x+.2,16.4,z-.2), (x+2.0,17.2,z+.2), 'teal')]
    result += [box('compass_mount', (10,15.16,2), (13.6,15.7,5.6), 'copper'),
               box('compass_face', (10.4,15.7,2.4), (13.2,15.85,5.2), 'paper'),
               box('compass_north', (11.5,15.85,2.8), (12.1,16.05,3.8), 'red'),
               box('compass_south', (11.5,15.85,3.8), (12.1,16.05,4.8), 'ink')]
    return result


def upgrade(family, tier):
    metal = {1:'copper',2:'iron',3:'gold',4:'diamond'}[tier]
    if family == 'speed':
        result = [box('drive_module_case', (3,2,5), (13,11,11), 'dark'),
                  box('teal_frontplate', (3.4,2.4,4.6), (12.6,10.6,5), 'teal'),
                  box('propeller_hub', (6.8,5.8,3.5), (9.2,8.2,4.6), metal),
                  box('top_blade', (7,8.2,3.7), (9,11.7,4.4), metal),
                  box('left_blade', (3.3,5.9,3.7), (6.8,7.9,4.4), metal),
                  box('right_blade', (9.2,5.9,3.7), (12.7,7.9,4.4), metal),
                  box('lower_blade', (7,2.4,3.7), (9,5.8,4.4), metal)]
    else:
        result = [box('cargo_module_case', (2.5,2.2,4), (13.5,11.2,12), 'wood'),
                  box('cargo_module_lid', (2.2,11.2,3.7), (13.8,12.2,12.3), 'teal'),
                  box('left_strap', (4,2,3.8), (5.6,12.4,12.2), metal),
                  box('right_strap', (10.4,2,3.8), (12,12.4,12.2), metal),
                  box('cargo_lock', (7.1,7.7,3.4), (8.9,10,4), metal)]
    for index in range(tier):
        x = 8 - tier * 1.25 + index * 2.5
        result.append(box('tier_marker_'+str(index+1), (x,13,6.5), (x+1.5,15,9.5), metal))
    return result


def shaped(name, pattern, key):
    write(DATA / f'recipe/{name}.json', {'type':'minecraft:crafting_shaped','category':'misc',
          'pattern':pattern,'key':key,'result':{'id':'riversandroots:'+name,'count':1}})


def unlock(name, ingredient):
    write(DATA / f'advancement/recipes/{name}.json', {'parent':'minecraft:recipes/root',
        'criteria':{'has_ingredient':{'trigger':'minecraft:inventory_changed','conditions':{'items':[{'items':[ingredient]}]}}},
        'requirements':[['has_ingredient']],'rewards':{'recipes':['riversandroots:'+name]}})


def block_resources(name):
    write(ASSETS / f'blockstates/{name}.json', {'variants':{
        'facing='+f:{'model':'riversandroots:block/'+name,'y':rotation}
        for f,rotation in [('north',0),('east',90),('south',180),('west',270)]}})
    write(ASSETS / f'models/item/{name}.json', {'parent':'riversandroots:block/'+name})
    write(DATA / f'loot_table/blocks/{name}.json', {'type':'minecraft:block','pools':[{
        'rolls':1,'entries':[{'type':'minecraft:item','name':'riversandroots:'+name}],
        'conditions':[{'condition':'minecraft:survives_explosion'}]}]})


def recipes():
    item=lambda name:{'item':'minecraft:'+name}
    tag=lambda name:{'tag':'minecraft:'+name}
    shaped('transport_skiff',['PIP','PCP','PLP'],{'P':tag('planks'),'I':item('iron_ingot'),'C':item('chest'),'L':item('chain')})
    shaped('transport_hub',['PMP','BCB','LLL'],{'P':item('paper'),'M':item('map'),'B':item('barrel'),'C':item('compass'),'L':tag('wooden_slabs')})
    shaped('delivery_range_extender',['CCC','SAS','PPP'],{'C':item('copper_ingot'),'S':item('stick'),'A':item('spyglass'),'P':tag('planks')})
    shaped('delivery_cargo_store',['SPS','PCP','IPI'],{'S':item('string'),'P':tag('planks'),'C':item('chest'),'I':item('copper_ingot')})
    shaped('delivery_loading_crane',['ICI','LCL','PBP'],{'I':item('iron_ingot'),'C':item('chain'),'L':tag('logs'),'P':item('copper_ingot'),'B':item('barrel')})
    shaped('transport_speed_upgrade_1',[' C ','ROR',' C '],{'C':item('copper_ingot'),'R':item('redstone'),'O':item('wooden_shovel')})
    shaped('transport_capacity_upgrade_1',[' C ','SBS',' C '],{'C':item('copper_ingot'),'S':item('string'),'B':item('barrel')})
    for family in ('speed','capacity'):
        for tier,metal in ((2,'iron_ingot'),(3,'gold_ingot')):
            shaped(f'transport_{family}_upgrade_{tier}',[' M ','MUM',' M '],{'M':item(metal),
                'U':{'item':f'riversandroots:transport_{family}_upgrade_{tier-1}'}})
        shaped(f'transport_{family}_upgrade_4',[' A ','DUD',' A '],{'A':item('amethyst_shard'),'D':item('diamond'),
            'U':{'item':f'riversandroots:transport_{family}_upgrade_3'}})
    for name,ingredient in [('transport_skiff','minecraft:chest'),('transport_hub','minecraft:compass'),
                            ('delivery_range_extender','minecraft:spyglass'),('delivery_cargo_store','minecraft:chest'),
                            ('delivery_loading_crane','minecraft:chain')]:
        unlock(name,ingredient)
    for family in ('speed','capacity'):
        for tier in range(1,5):
            unlock(f'transport_{family}_upgrade_{tier}', 'minecraft:copper_ingot' if tier==1 else f'riversandroots:transport_{family}_upgrade_{tier-1}')
    for path in (DATA/'recipe/river_waybill.json',DATA/'advancement/recipes/river_waybill.json'):
        path.unlink(missing_ok=True)


def language():
    path=ASSETS/'lang/en_us.json'; values=json.loads(path.read_text())
    values.update({
        'item.riversandroots.fishery_skiff':'Fishing Skiff',
        'item.riversandroots.transport_skiff':'Transport Skiff',
        'entity.riversandroots.transport_skiff':'Transport Skiff',
        'block.riversandroots.transport_hub':'Transport Hub',
        'block.riversandroots.transport_hub.planning_hint':'Plan delivery routes from a true overhead view of the surveyed river.',
        'block.riversandroots.delivery_range_extender':'Delivery Range Tower',
        'block.riversandroots.delivery_cargo_store':'Delivery Cargo Store',
        'block.riversandroots.delivery_loading_crane':'Delivery Loading Crane',
        'block.riversandroots.delivery_range_extender.place_hint':'Place directly above a Delivery Landing. Extends its routes from 160 to 320 water steps.',
        'block.riversandroots.delivery_cargo_store.place_hint':'Place directly behind a Delivery Landing for 27 extra cargo slots.',
        'block.riversandroots.delivery_loading_crane.place_hint':'Place above the rear Cargo Store to speed up loading and storage handling.',
        'block.riversandroots.delivery_landing.route_hint':'Plan its routes and assign transport skiffs at a Transport Hub.',
        'item.riversandroots.fishery_skiff.place_hint':'Use on open water to launch an empty fishing skiff.',
        'item.riversandroots.fishery_skiff.crew_hint':'Seat a River Crew, then supply this fishing hull to a fishery berth.',
        'item.riversandroots.fishery_skiff.recover_hint':'Sneak-use an empty, unassigned skiff with a wooden shovel to pack it up.',
        'item.riversandroots.transport_skiff.place_hint':'Use on open water to launch a larger cargo skiff.',
        'item.riversandroots.transport_skiff.crew_hint':'Seat a River Crew, then assign it to a Delivery Landing at the Transport Hub.',
        'item.riversandroots.transport_skiff.upgrade_hint':'Open its cargo inventory to fit Speed and Capacity modules I–IV.',
        'item.riversandroots.river_waybill':'Old River Waybill',
        'item.riversandroots.river_waybill.route_hint':'Use a Transport Hub to plan routes.',
        'item.riversandroots.river_waybill.skiff_hint':'Existing routes remain available in the new hub.',
        'item.riversandroots.river_waybill.reset_hint':'Sneak-use the hub with this old waybill to reclaim paper and string.',
        'container.riversandroots.transport_skiff':'Transport Skiff',
        'transport.riversandroots.speed':'Speed',
        'transport.riversandroots.capacity':'Capacity',
        'transport.riversandroots.none':'None',
        'transport.riversandroots.tier':'Tier %s',
        'transport.riversandroots.cargo':'Cargo · %s/%s slots',
        'transport.riversandroots.speed_effect':'Cruise speed ×%s',
        'transport.riversandroots.capacity_effect':'%s cargo slots · %s items per parcel',
        'transport.riversandroots.locked':'Install a higher capacity module to use this slot.',
        'transport.riversandroots.speed_hint':'Speed modules I–IV increase transport cruising speed.',
        'transport.riversandroots.capacity_hint':'Capacity modules I–IV unlock cargo rows. Empty those rows before removing or lowering a module.',
        'transport.riversandroots.upgrade_hint':'Use an upgrade module here.',
        'delivery.riversandroots.status.0':'Plan a destination at a Transport Hub',
        'delivery.riversandroots.status.2':'Assign a crewed transport skiff',
        'delivery.riversandroots.fleet_summary':'%s/%s boats · %s',
        'delivery.riversandroots.fleet_hint':'%s assigned skiffs / %s berths. Route limit: %s connected water steps.',
    })
    for family,label in (('speed','Speed'),('capacity','Capacity')):
        for tier,roman in enumerate(('I','II','III','IV'),1):
            values[f'item.riversandroots.transport_{family}_upgrade_{tier}']=f'Transport {label} Module {roman}'
    write(path,values)


def audit():
    # Resolve native texture references against the pinned real Minecraft client jar.
    jars=list((ROOT.parents[1]/'tooling/gradle-home').rglob('*client*.jar'))
    vanilla=None
    for path in jars:
        try:
            archive=zipfile.ZipFile(path)
            if 'assets/minecraft/textures/block/dark_oak_planks.png' in archive.namelist():
                vanilla=archive;break
            archive.close()
        except zipfile.BadZipFile: pass
    if vanilla is None:
        raise RuntimeError('Pinned Minecraft client assets must be cached before auditing textures')
    names=set(vanilla.namelist());records={}
    for path in WRITTEN_MODELS:
        model_data=json.loads(path.read_text());elements=model_data['elements'];textures=model_data['textures']
        for e in elements:
            assert all(-16<=e['from'][i]<e['to'][i]<=32 for i in range(3)), (path,e['name'])
            for face in e['faces'].values():
                assert all(0<=v<=16 for v in face['uv']), (path,e['name'],'UV')
                reference=face['texture'];assert reference.startswith('#') and reference[1:] in textures
                material=textures[reference[1:]];namespace,name=material.split(':',1)
                assert ((ASSETS/'textures'/f'{name}.png').is_file() if namespace=='riversandroots'
                        else f'assets/{namespace}/textures/{name}.png' in names),(path,material)
        records[str(path.relative_to(ROOT))]={'elements':len(elements),
            'bounds':[[min(e['from'][i] for e in elements) for i in range(3)],
                      [max(e['to'][i] for e in elements) for i in range(3)]],
            'explicit_uvs_valid':True,'materials_resolve':True,
            'sha256':hashlib.sha256(path.read_bytes()).hexdigest()}
    vanilla.close();write(ART/'resource-audit.json',records)
    return records


def main():
    emit('transport_skiff',transport_hull())
    wheel=json.loads((ASSETS/'models/block/fishery_paddlewheel.json').read_text())
    wheel['textures']={**wheel['textures'],'wood':TEXTURES['teal'],'dark':TEXTURES['dark'],
                       'copper':TEXTURES['copper'],'patina':TEXTURES['patina'],'particle':TEXTURES['teal']}
    wheel_path=ASSETS/'models/block/transport_paddlewheel.json';write(wheel_path,wheel);WRITTEN_MODELS.append(wheel_path)
    # Item preview uses the exact world hull and wheel pieces; no crew is included in an empty hull.
    craft=copy.deepcopy(transport_hull())
    for side in (-1,1):
        for source in wheel['elements']:
            element=copy.deepcopy(source)
            for edge in ('from','to'):
                element[edge]=[round(v*.64+shift,6) for v,shift in zip(element[edge],(8+side*8.64,1.92,9.067))]
            craft.append(element)
    item_display=copy.deepcopy(DISPLAY);item_display['gui']={'rotation':[26,225,0],'translation':[0,1,0],'scale':[.74,.74,.74]}
    emit('transport_skiff',craft,kind='item',display=item_display)
    for name,pieces in [('transport_hub',hub()),('delivery_range_extender',range_tower()),
                        ('delivery_cargo_store',cargo_store()),('delivery_loading_crane',loading_crane())]:
        display=copy.deepcopy(DISPLAY)
        if name in ('delivery_range_extender','delivery_loading_crane'):
            display['gui']={'rotation':[25,225,0],'translation':[0,-2,0],'scale':[.48,.48,.48]}
        emit(name,pieces,display=display);block_resources(name)
    module_display=copy.deepcopy(DISPLAY);module_display['gui']={'rotation':[15,205,0],'translation':[0,0,0],'scale':[.93,.93,.93]}
    for family in ('speed','capacity'):
        for tier in range(1,5):emit(f'transport_{family}_upgrade_{tier}',upgrade(family,tier),kind='item',display=module_display)
    recipes();language()
    write(DATA/'loot_table/entities/transport_skiff.json',{'type':'minecraft:entity','pools':[]})
    axe_path=ROOT/'src/main/resources/data/minecraft/tags/block/mineable/axe.json'
    axe=json.loads(axe_path.read_text())
    for name in ('transport_hub','delivery_range_extender','delivery_cargo_store','delivery_loading_crane'):
        value='riversandroots:'+name
        if value not in axe['values']:axe['values'].append(value)
    write(axe_path,axe)
    records=audit()
    write(ART/'provenance.json',{'release':'1.26.0','generator':'art/transport_network_assets.py',
        'authoring':'Original named cuboid geometry with exposed-union face clipping',
        'license':'MIT','new_raster_assets':[],'vanilla_texture_pixels_embedded':False,
        'materials':TEXTURES,'models':list(records),'crew_scale_unchanged':.60,
        'transport_body_scale':.75,'transport_wheel_centres':[-.405,.405],
        'transport_wheel_scale':.48,'transport_rendered_max_width':.894,
        'range_roof_clear_centre_underside_pixels':14,'range_roof_turret_top_pixels':26.4})
    print(json.dumps({'models':len(records),'new_recipes':13,'waybill_recipe_retired':True}))


if __name__=='__main__':main()
