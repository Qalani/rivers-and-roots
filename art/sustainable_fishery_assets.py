#!/usr/bin/env python3
"""Native Minecraft/Blockbench geometry for timber-and-copper fisheries and clockwork skiffs.

Uses vanilla material references and the unmodified user-supplied log atlas.
No Minecraft texture pixels are copied into the mod.
"""
from pathlib import Path
import copy
import json

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/riversandroots'
DATA = ROOT / 'src/main/resources/data'
ART = ROOT / 'art/sustainable_fishery'
TEXTURES = {
    'wood': 'minecraft:block/spruce_planks', 'log': 'riversandroots:block/beaver_long_log',
    'copper': 'minecraft:block/copper_block', 'patina': 'minecraft:block/oxidized_copper',
    'reed': 'riversandroots:block/thatch', 'binding': 'riversandroots:block/reed_binding',
    'barrel': 'minecraft:block/barrel_side', 'end': 'minecraft:block/barrel_top',
    'glow': 'minecraft:block/ochre_froglight_side', 'dark': 'minecraft:block/dark_oak_planks',
    'particle': 'minecraft:block/spruce_planks',
}
DISPLAY = {
    'gui': {'rotation': [30, 225, 0], 'translation': [0, -.6, 0], 'scale': [.55, .55, .55]},
    'ground': {'translation': [0, 3, 0], 'scale': [.24, .24, .24]},
    'fixed': {'rotation': [0, 180, 0], 'scale': [.5, .5, .5]},
    'thirdperson_righthand': {'rotation': [75, 45, 0], 'translation': [0, 2.5, 0], 'scale': [.34, .34, .34]},
    'firstperson_righthand': {'rotation': [0, 45, 0], 'scale': [.35, .35, .35]},
}


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + '\n')


def box(name, start, end, material, rotation=None, face_materials=None):
    dx,dy,dz=(end[i]-start[i] for i in range(3))
    spans={'north':(dx,dy),'south':(dx,dy),'east':(dz,dy),'west':(dz,dy),'up':(dx,dz),'down':(dx,dz)}
    # Explicit local UVs are required for parts above Y16 or centered at negative coordinates.
    # Minecraft's absolute-coordinate defaults could otherwise bleed into neighbouring atlas sprites.
    faces = {face: {'texture': '#' + (face_materials or {}).get(face, material),
                    'uv':[0,0,min(16,spans[face][0]),min(16,spans[face][1])]}
             for face in spans}
    piece = {'name': name, 'from': start, 'to': end, 'faces': faces}
    if rotation: piece['rotation'] = rotation
    return piece


def log(name, start, end):
    source = json.loads((ROOT / 'art/beaver_structures/reference/long-log.json').read_text())['elements'][0]
    piece = {'name': name, 'from': start, 'to': end, 'faces': copy.deepcopy(source['faces'])}
    for face in piece['faces'].values(): face['texture'] = '#log'
    return piece


def station(tier):
    pieces = [box('timber_platform', [0, 0, 0], [16, 3, 16], 'wood'),
              box('fish_barrel', [3, 3, 3], [13, 13.5, 13], 'barrel', face_materials={'up': 'end', 'down': 'end'}),
              box('barrel_hatch_handle', [7, 13.5, 6], [9, 14.2, 10], 'copper')]
    for x in (0, 14):
        for z in (0, 14):
            pieces.append(box(f'post_{x}_{z}', [x, 3, z], [x+2, 20, z+2], 'wood'))
            pieces.append(box(f'copper_binding_{x}_{z}', [x-.1, 6, z-.1], [x+2.1, 7.2, z+2.1], 'copper'))
    pieces += [box('canopy_beam', [0, 18, 0], [16, 20, 2], 'binding'),
               box('back_canopy_beam', [0, 18, 14], [16, 20, 16], 'binding')]
    for x in range(0, 16, 4):
        pieces.append(box(f'reed_roof_sheaf_{x}', [x, 20, 0], [x+3.8, 22, 16], 'reed'))
    pieces += [box('front_trim', [0, 19.2, -.1], [16, 20.2, .9], 'patina'),
               box('flywheel_axle', [13, 9, 7.25], [16.8, 10.5, 8.75], 'copper'),
               box('launch_cradle', [2.5, 3, -.7], [13.5, 4.3, 1.2], 'wood')]
    for n in range(tier):
        x=2.2+n*3.4
        pieces.append(box(f'tier_indicator_frame_{n+1}', [x, 15.5, .7], [x+1.8, 18.4, 2.4], 'copper'))
        pieces.append(box(f'tier_indicator_glass_{n+1}', [x+.35, 16.1, .55], [x+1.45, 17.8, .85], 'glow'))
    if tier >= 2:
        pieces += [box('copper_motor_cover', [.4, 10, 8], [3.1, 15, 12], 'patina'),
                   box('motor_copper_cap', [.3, 15, 7.9], [3.2, 15.8, 12.1], 'copper')]
    if tier >= 3:
        pieces += [box('port_pipe', [-.4, 7, 2.8], [.8, 18, 4], 'copper'),
                   box('pipe_elbow', [-.4, 17, 2.8], [4, 18.2, 4], 'patina')]
    if tier >= 4:
        pieces += [box('high_pressure_pump', [12.3, 4, 11], [15.3, 15.8, 13.8], 'patina'),
                   box('pump_collar', [12, 10.2, 10.8], [15.6, 11.6, 14], 'copper'),
                   box('rear_return_gutter', [2, 15, 13.8], [14, 16.6, 16.2], 'copper')]
    return pieces


def skiff():
    pieces = [log('port_log_float', [2, 0, 2], [4, 2, 14]),
              log('starboard_log_float', [12, 0, 2], [14, 2, 14]),
              box('wooden_skiff_deck', [3, 1.5, 3], [13, 3.5, 13], 'wood'),
              box('bow_tip', [5, 2, 1], [11, 3.5, 3], 'binding'),
              box('engine_body', [5.5, 3.5, 6.5], [10.5, 7.5, 11.5], 'patina'),
              box('copper_engine_head', [5, 7.5, 6], [11, 10.5, 11], 'copper'),
              box('little_glowing_eye', [7, 8.4, 5.7], [9, 9.7, 6.1], 'glow'),
              box('reed_hat', [4, 10.5, 5], [12, 11.8, 12], 'reed'),
              box('hat_crown', [6, 11.8, 7], [10, 12.6, 10], 'binding'),
              box('catch_tray', [5, 3.5, 2.5], [11, 4.2, 6], 'binding'),
              box('rod_mount', [7, 4, 4], [9, 6, 6], 'copper')]
    return pieces


def wheel():
    # Center at origin: the renderer spins around local X without translating the hub.
    pieces=[box('copper_hub', [-1, -1, -1], [1, 1, 1], 'copper')]
    for angle in (0, 45, -45, 90):
        if angle==90:
            pieces.append(box('horizontal_spoke', [-.6, -.7, -5], [.6, .7, 5], 'wood'))
        else:
            pieces.append(box('paddle_spoke_'+str(angle), [-.6, -5, -.7], [.6, 5, .7], 'wood',
                              {'origin':[0,0,0],'axis':'x','angle':angle} if angle else None))
    for y,z in ((4,0),(-4,0),(0,4),(0,-4)):
        pieces.append(box(f'copper_paddle_{y}_{z}', [-1.5,y-1,z-1], [1.5,y+1,z+1], 'patina'))
    return pieces


def export(name, elements, extra=None):
    model={'parent':'minecraft:block/block','ambientocclusion':True,'textures':TEXTURES,
           'display':DISPLAY,'elements':elements,**(extra or {})}
    write(ASSETS/f'models/block/{name}.json',model)
    # The exact native model imports directly into Blockbench and preserves named parts.
    write(ART/f'{name}.json',{'credit':'Rivers and Roots — editable native Minecraft model','texture_size':[16,16],**model})


def main():
    names=['sustainable_fishery'+('' if tier==1 else '_'+str(tier)) for tier in range(1,5)]
    for tier,name in enumerate(names,1):
        export(name,station(tier))
        write(ASSETS/f'blockstates/{name}.json',{'variants':{
            'facing='+facing:{'model':'riversandroots:block/'+name,'y':rotation}
            for facing,rotation in (('north',0),('east',90),('south',180),('west',270))}})
        write(ASSETS/f'models/item/{name}.json',{'parent':'riversandroots:block/'+name})
        write(DATA/f'riversandroots/loot_table/blocks/{name}.json',{'type':'minecraft:block','pools':[{
            'rolls':1,'entries':[{'type':'minecraft:item','name':'riversandroots:'+name}],
            'conditions':[{'condition':'minecraft:survives_explosion'}]}]})
        if tier==1:
            pattern=['CTC','SBS','LRL']
            key={'C':{'item':'minecraft:copper_ingot'},'T':{'item':'riversandroots:beaver_tooth'},
                 'S':{'item':'minecraft:string'},'B':{'item':'minecraft:barrel'},
                 'L':{'tag':'minecraft:logs'},'R':{'item':'riversandroots:reed_bed'}}
        else:
            metal=('minecraft:copper_block','minecraft:gold_ingot','minecraft:diamond')[tier-2]
            pattern=['MTM','RFR','MLM']
            key={'M':{'item':metal},'T':{'item':'riversandroots:beaver_tooth'},
                 'R':{'item':'minecraft:redstone'},'F':{'item':'riversandroots:'+names[tier-2]},
                 'L':{'tag':'minecraft:logs'}}
        write(DATA/f'riversandroots/recipe/{name}.json',{'type':'minecraft:crafting_shaped','category':'misc',
            'pattern':pattern,'key':key,'result':{'id':'riversandroots:'+name,'count':1}})
        write(DATA/f'riversandroots/advancement/recipes/{name}.json',{'parent':'minecraft:recipes/root',
            'criteria':{'has_tooth':{'trigger':'minecraft:inventory_changed','conditions':{'items':[{'items':['riversandroots:beaver_tooth']}]}}},
            'requirements':[['has_tooth']],'rewards':{'recipes':['riversandroots:'+name]}})
    export('fishery_skiff',skiff())
    export('fishery_paddlewheel',wheel())
    export('fishery_rod',[box('bamboo_rod',[-.5,0,-.5],[.5,12,.5],'binding'),
                          box('rod_ferrule',[-.7,.5,-.7],[.7,2,.7],'copper')])
    export('fishery_bobber',[box('cork_float',[-.8,-.5,-.8],[.8,.5,.8],'binding'),
                             box('copper_float_tip',[-.5,.5,-.5],[.5,1.1,.5],'copper')])
    path=DATA/'minecraft/tags/block/mineable/axe.json';data=json.loads(path.read_text())
    for name in names:
        value='riversandroots:'+name
        if value not in data['values']:data['values'].append(value)
    write(path,data)
    for language in ('en_us','en_gb'):
        path=ASSETS/f'lang/{language}.json';data=json.loads(path.read_text())
        for tier,name in enumerate(names,1):data['block.riversandroots.'+name]='Sustainable Fishery '+('I','II','III','IV')[tier-1]
        write(path,data)
    write(ART/'provenance.json',{'release':'1.14.0','native_model_count':8,
        'vanilla_texture_pixels_embedded':False,'source_log_atlas_changed':False,
        'palette':'Spruce timber, reeds, copper, patinated copper, warm lanterns',
        'station_tier_indicators':[1,2,3,4],
        'animation_parts':['log skiff','two paddlewheels','hinged fishing rod','cork bobber','returning vanilla fish']})
    print('Generated four fishery tiers, four animated helper parts, recipes, loot and editable models.')


if __name__=='__main__':main()
