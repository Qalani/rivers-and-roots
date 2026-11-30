#!/usr/bin/env python3
"""Original Minecraft pixel assets for the river survey workstation/materials.

Uses code-native 16px art. No imported heron pixels or existing shared files are
modified. The merge fragment contains localization and shared tag additions.
"""
from pathlib import Path
from PIL import Image, ImageDraw
import json, random
from wetland_assets import write, save_texture, tex, model, item, state, cube, shaped, shapeless, loot

ROOT=Path(__file__).resolve().parents[1]

def textures():
    rng=random.Random(140)
    im=Image.new('RGBA',(16,16));d=ImageDraw.Draw(im)
    for y in range(16):
        for x in range(16):
            stripe=-21 if x in (0,7,8,15) else 0
            n=rng.choice((-9,-3,0,5,10))+stripe
            im.putpixel((x,y),tuple(max(0,min(255,v+n)) for v in (139,104,58))+(255,))
    for a in ((3,2,3,7),(12,5,12,12),(5,11,5,14)):
        d.line(a,fill=(102,72,39,255))
    save_texture('survey_table_wood',im)

    im=Image.new('RGBA',(16,16),(111,79,41,255));d=ImageDraw.Draw(im)
    d.rectangle((1,1,14,14),fill=(182,152,88,255))
    d.rectangle((2,2,13,13),fill=(224,219,177,255))
    # A folded survey sheet, river bends and surveyed green margins.
    d.line((2,3,5,3,7,5,6,8,9,10,13,10,13,13),fill=(122,161,108,255),width=4)
    d.line((2,3,5,3,7,5,6,8,9,10,13,10,13,13),fill=(46,129,146,255),width=2)
    d.line((3,3,5,3,7,5,6,8,9,10,12,10),fill=(94,181,187,255))
    d.line((3,11,5,11),fill=(119,113,76,255));d.line((3,12,6,12),fill=(119,113,76,255))
    d.rectangle((10,2,13,5),fill=(94,75,43,255));d.rectangle((11,2,12,5),fill=(202,170,69,255))
    d.line((10,3,13,3),fill=(231,206,105,255));d.point((11,3),fill=(187,61,49,255))
    d.line((8,2,8,9),fill=(191,191,152,255))
    save_texture('survey_table_top',im)

    # Compacted rounded cobbles: stone-grey, pale quartz and restrained algae.
    im=Image.new('RGBA',(16,16),(89,99,91,255));d=ImageDraw.Draw(im)
    for _ in range(34):
        x,y=rng.randrange(16),rng.randrange(16)
        width,height=rng.randrange(2,5),rng.randrange(2,5)
        base=rng.choice(((139,147,131),(158,157,137),(116,133,126),(172,172,149)))
        for dx in (-16,0,16):
            for dy in (-16,0,16):
                d.ellipse((x+dx,y+dy,x+dx+width,y+dy+height),fill=base+(255,))
                d.point((x+dx+1,y+dy),fill=tuple(min(255,v+20) for v in base)+(255,))
    for xy in ((3,2),(11,7),(6,13),(15,11)):d.point(xy,fill=(91,123,76,255))
    save_texture('riffle_gravel',im)

    im=Image.new('RGBA',(16,16),(100,72,41,255));d=ImageDraw.Draw(im)
    for x in range(16):
        base=(139,107,64) if x%4 in (1,2) else (76,58,36)
        for y in range(16):
            n=rng.randrange(-8,9);im.putpixel((x,y),tuple(max(0,v+n) for v in base)+(255,))
    d.line((2,0,3,5,2,10,2,15),fill=(177,139,78,255))
    d.line((10,0,9,7,10,15),fill=(177,139,78,255))
    save_texture('brushwood',im)
    im=Image.new('RGBA',(16,16),(173,149,80,255));d=ImageDraw.Draw(im)
    for y in range(16):
        d.line((0,y,15,y),fill=((211,186,105,255) if y%3==0 else (150,126,64,255) if y%3==1 else (182,154,81,255)))
    save_texture('reed_binding',im)

def main():
    textures()
    table=[cube([0,12,0],[16,15,16],faces={f:{'texture':'#map' if f=='up' else '#wood'} for f in ('north','south','east','west','up','down')})]
    for x in (1,12):
        for z in (1,12):table.append(cube([x,0,z],[x+3,12,z+3],'wood'))
    table.extend([cube([2,3,2],[14,4,14],'wood'),cube([2,4,8],[5,6,13],'binding'),
                  cube([0,10,0],[16,12,2],'wood'),cube([0,10,14],[16,12,16],'wood')])
    model('river_survey_table',{'parent':'minecraft:block/block','textures':{'particle':tex('survey_table_wood'),
          'wood':tex('survey_table_wood'),'map':tex('survey_table_top'),'binding':tex('reed_binding')},'elements':table})
    state('river_survey_table',{'variants':{f'facing={f}':{'model':tex('river_survey_table'),'y':r} for f,r in [('north',0),('east',90),('south',180),('west',270)]}})
    item('river_survey_table')
    model('riffle_gravel',{'parent':'minecraft:block/cube_all','textures':{'all':tex('riffle_gravel')}})
    state('riffle_gravel',{'variants':{'':{'model':tex('riffle_gravel')}}});item('riffle_gravel')
    branches=[cube([x,y,z],[x+2,y+2,z+length],'wood') for x,y,z,length in
              [(1,0,2,12),(4,0,0,15),(7,0,1,14),(10,0,0,15),(13,0,2,12),
               (2,2,1,14),(5,2,0,16),(8,2,1,14),(11,2,0,15),(4,4,1,14),(8,4,0,15)]]
    branches.extend([cube([1,0,4],[15,6.4,5],'binding'),cube([1,0,11],[15,6.4,12],'binding')])
    model('brushwood_bundle',{'parent':'minecraft:block/block','textures':{'particle':tex('brushwood'),
          'wood':tex('brushwood'),'binding':tex('reed_binding')},'elements':branches})
    state('brushwood_bundle',{'variants':{f'facing={f}':{'model':tex('brushwood_bundle'),'y':r} for f,r in [('north',0),('east',90),('south',180),('west',270)]}})
    item('brushwood_bundle')
    for name in ('river_survey_table','riffle_gravel','brushwood_bundle'):loot(name)
    shaped('river_survey_table',['RCR','PBP','S S'],{'R':'riversandroots:reed_bed','C':'minecraft:compass',
            'P':'minecraft:oak_planks','B':'minecraft:book','S':'minecraft:stick'})
    shapeless('riffle_gravel',['minecraft:gravel','minecraft:gravel','minecraft:gravel','minecraft:cobblestone'],4)
    shaped('brushwood_bundle',['SSS','RRR','SSS'],{'S':'minecraft:stick','R':'riversandroots:reed_bed'},3)
    write(ROOT.parent/'tooling/restoration-content-merges.json',{
        'language':{'block.riversandroots.river_survey_table':'River Survey Table',
                    'block.riversandroots.riffle_gravel':'Riffle Gravel','block.riversandroots.brushwood_bundle':'Brushwood Bundle',
                    'block.riversandroots.river_survey_table.tip':'Place by water. Use to view the river from above and plan its restoration.',
                    'block.riversandroots.riffle_gravel.tip':'Build shallow riffles and planted margins with a stable riverbed.',
                    'block.riversandroots.brushwood_bundle.tip':'Place beside pools for sheltered edges. Water and wildlife can pass through.'},
        'tags':{'minecraft:mineable/axe':['riversandroots:river_survey_table','riversandroots:brushwood_bundle'],
                'minecraft:mineable/shovel':['riversandroots:riffle_gravel'],
                'riversandroots:reed_substrates':['riversandroots:riffle_gravel']}})
    print('Generated original River Survey Table, Riffle Gravel and Brushwood Bundle assets and recipes.')

if __name__=='__main__':main()
