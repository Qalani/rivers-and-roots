#!/usr/bin/env python3
"""Generate original wetland pixel textures, block models, recipes and loot.

Requires Python and Pillow. Outputs are code-native 16px Minecraft assets.
Does not modify imported heron assets, localization, or shared tag files.
"""
from pathlib import Path
from PIL import Image, ImageDraw
import json, random

ROOT=Path(__file__).resolve().parents[1]
RES=ROOT/'src/main/resources'
ASSETS=RES/'assets/riversandroots'
DATA=RES/'data/riversandroots'
NAMES={'rushes':'Rushes','marsh_iris':'Marsh Iris','thatch':'Thatch','thatch_stairs':'Thatch Stairs',
       'thatch_slab':'Thatch Slab','woven_reed_mat':'Woven Reed Mat','wicker_basket':'Wicker Basket',
       'river_steward_plaque':'River Steward Plaque','heron_nest':'Heron Nest'}

def write(path,value):
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(json.dumps(value,indent=2)+'\n')
def save_texture(name,image):
    p=ASSETS/f'textures/block/{name}.png';p.parent.mkdir(parents=True,exist_ok=True);image.save(p)
def tex(name):return 'riversandroots:block/'+name
def model(name,value):write(ASSETS/f'models/block/{name}.json',value)
def item(name,parent=None,generated=False):
    write(ASSETS/f'models/item/{name}.json',{'parent':'minecraft:item/generated','textures':{'layer0':tex(name)}} if generated else {'parent':parent or tex(name)})
def state(name,value):write(ASSETS/f'blockstates/{name}.json',value)
def cube(lo,hi,t='side',faces=None):
    return {'from':lo,'to':hi,'faces':faces or {f:{'texture':'#'+t} for f in ('north','south','east','west','up','down')}}
def shaped(name,pattern,key,count=1):
    value={'type':'minecraft:crafting_shaped','category':'building' if name.startswith('thatch') else 'misc',
           'pattern':pattern,'key':{k:{'item':v} for k,v in key.items()},'result':{'id':'riversandroots:'+name,'count':count}}
    write(DATA/f'recipe/{name}.json',value);unlock(name,next(iter(key.values())))
def shapeless(name,ingredients,count=1):
    write(DATA/f'recipe/{name}.json',{'type':'minecraft:crafting_shapeless','category':'misc',
          'ingredients':[{'item':i} for i in ingredients],'result':{'id':'riversandroots:'+name,'count':count}})
    unlock(name,ingredients[0])
def unlock(name,material):
    write(DATA/f'advancement/recipes/{name}.json',{'parent':'minecraft:recipes/root',
          'criteria':{'has_material':{'trigger':'minecraft:inventory_changed','conditions':{'items':[{'items':[material]}]}}},
          'requirements':[['has_material']],'rewards':{'recipes':['riversandroots:'+name]}})
def loot(name,double=False):
    entry={'type':'minecraft:item','name':'riversandroots:'+name}
    if double:entry['functions']=[{'function':'minecraft:set_count','count':2,'conditions':[{'condition':'minecraft:block_state_property','block':'riversandroots:'+name,'properties':{'type':'double'}}]}]
    write(DATA/f'loot_table/blocks/{name}.json',{'type':'minecraft:block','pools':[{'rolls':1,'entries':[entry],
          'conditions':[{'condition':'minecraft:survives_explosion'}]}]})

def textures():
    rng=random.Random(1330)
    for name in ('rushes','marsh_iris'):
        im=Image.new('RGBA',(16,16));d=ImageDraw.Draw(im)
        stems=[(3,5),(6,2),(8,4),(11,1),(13,6)] if name=='rushes' else [(4,5),(8,2),(12,5)]
        for x,y in stems:
            d.line((8,15,x,y),fill=(53,109,50,255),width=1)
            d.line((8,15,x-2,y+4),fill=(86,139,57,255))
            if name=='rushes':d.rectangle((x,y,x,y+2),fill=(134,112,59,255))
            else:
                d.rectangle((x-2,y,x+2,y+1),fill=(113,89,178,255))
                d.rectangle((x-1,y-1,x+1,y+2),fill=(163,139,210,255))
                d.point((x,y),fill=(239,195,65,255))
        save_texture(name,im)
    for name in ('thatch','woven_reed_mat','wicker','nest'):
        base={'thatch':(185,156,83),'woven_reed_mat':(168,137,68),'wicker':(156,117,57),'nest':(132,102,57)}[name]
        im=Image.new('RGBA',(16,16));d=ImageDraw.Draw(im)
        for y in range(16):
            for x in range(16):
                n=rng.choice((-13,-6,0,4,9))
                stripe=(-18 if x%4==0 else 7 if x%4==1 else 0) if name=='thatch' else (10 if (x//2+y//2)%2==0 else -14)
                im.putpixel((x,y),tuple(max(0,min(255,v+n+stripe)) for v in base)+(255,))
        if name in ('wicker','woven_reed_mat','nest'):
            for y in (3,7,11,15):d.line((0,y,15,y),fill=tuple(max(0,v-35) for v in base)+(255,))
        save_texture(name,im)
    im=Image.new('RGBA',(16,16),(181,141,54,255));d=ImageDraw.Draw(im)
    d.rectangle((0,0,15,15),outline=(100,70,30,255),width=1)
    d.rectangle((2,2,13,13),outline=(240,205,106,255))
    d.line((5,12,5,8,7,6,8,3),fill=(42,91,64,255),width=2)
    d.line((6,9,10,8,10,5),fill=(42,91,64,255),width=2)
    d.line((3,12,12,12),fill=(50,111,135,255),width=2)
    save_texture('steward_plaque',im)
    for hatch in range(3):
        im=Image.new('RGBA',(16,16),(193,215,205,255));d=ImageDraw.Draw(im)
        for xy in ((2,3),(8,1),(13,7),(5,9),(9,13),(1,14)):d.point(xy,fill=(110,145,137,255))
        if hatch:d.line((1,8,5,6,7,9,11,5,15,7),fill=(64,84,78,255))
        if hatch==2:d.line((7,9,6,12,10,15),fill=(64,84,78,255))
        save_texture(f'heron_egg_{hatch}',im)


def main():
    textures()
    for name in ('rushes','marsh_iris'):
        model(name,{'parent':'minecraft:block/cross','textures':{'cross':tex(name)}})
        state(name,{'variants':{'':{'model':tex(name)}}});item(name,generated=True)
    model('thatch',{'parent':'minecraft:block/cube_all','textures':{'all':tex('thatch')}})
    state('thatch',{'variants':{'':{'model':tex('thatch')}}});item('thatch')
    for suffix,parent in [('', 'stairs'),('_inner','inner_stairs'),('_outer','outer_stairs')]:
        model('thatch_stairs'+suffix,{'parent':'minecraft:block/'+parent,'textures':{k:tex('thatch') for k in ('bottom','side','top')}})
    variants={}
    for facing,base in [('east',0),('south',90),('west',180),('north',270)]:
        for half in ('bottom','top'):
            for shape in ('straight','inner_left','inner_right','outer_left','outer_right'):
                suffix='' if shape=='straight' else '_inner' if shape.startswith('inner') else '_outer'
                angle=(base+(-90 if shape.endswith('left') and half=='bottom' else 90 if shape.endswith('right') and half=='top' else 0))%360
                variant={'model':tex('thatch_stairs'+suffix)}
                if half=='top':variant['x']=180
                if angle:variant['y']=angle
                if half=='top' or angle:variant['uvlock']=True
                variants[f'facing={facing},half={half},shape={shape}']=variant
    state('thatch_stairs',{'variants':variants});item('thatch_stairs')
    for suffix,parent in [('', 'slab'),('_top','slab_top')]:
        model('thatch_slab'+suffix,{'parent':'minecraft:block/'+parent,'textures':{k:tex('thatch') for k in ('bottom','side','top')}})
    state('thatch_slab',{'variants':{'type=bottom':{'model':tex('thatch_slab')},'type=top':{'model':tex('thatch_slab_top')},'type=double':{'model':tex('thatch')}}});item('thatch_slab')
    model('woven_reed_mat',{'parent':'minecraft:block/carpet','textures':{'wool':tex('woven_reed_mat')}})
    state('woven_reed_mat',{'variants':{'':{'model':tex('woven_reed_mat')}}});item('woven_reed_mat')
    basket=[cube([1,0,1],[15,2,15]),cube([1,2,1],[3,12,15]),cube([13,2,1],[15,12,15]),
            cube([3,2,1],[13,12,3]),cube([3,2,13],[13,12,15])]
    model('wicker_basket',{'parent':'minecraft:block/block','textures':{'particle':tex('wicker'),'side':tex('wicker')},'elements':basket})
    state('wicker_basket',{'variants':{'':{'model':tex('wicker_basket')}}});item('wicker_basket')
    plaque=[cube([2,0,5],[14,2,11],'wood'),cube([7,2,7],[9,7,9],'wood'),cube([3,5,7],[13,12,9],faces={f:({'texture':'#award','uv':[0,0,16,16]} if f in ('north','south') else {'texture':'#wood'}) for f in ('north','south','east','west','up','down')})]
    model('river_steward_plaque',{'parent':'minecraft:block/block','textures':{'particle':tex('steward_plaque'),'wood':tex('wicker'),'award':tex('steward_plaque')},'elements':plaque})
    state('river_steward_plaque',{'variants':{f'facing={f}':{'model':tex('river_steward_plaque'),'y':r} for f,r in [('north',0),('east',90),('south',180),('west',270)]}});item('river_steward_plaque')
    variants={}
    for eggs in range(3):
        for hatch in range(3):
            name=f'heron_nest_eggs_{eggs}_hatch_{hatch}'
            elements=[cube([1,0,1],[15,1,15]),cube([1,1,1],[15,3,3]),cube([1,1,13],[15,3,15]),
                      cube([1,1,3],[3,3,13]),cube([13,1,3],[15,3,13])]
            for x,z in ([(6,6)] if eggs==1 else [(4,5),(9,8)] if eggs==2 else []):
                elements.append(cube([x,1,z],[x+3,5,z+3],'egg'))
                elements.append(cube([x+.5,5,z+.5],[x+2.5,6,z+2.5],'egg'))
            model(name,{'parent':'minecraft:block/block','textures':{'particle':tex('nest'),'side':tex('nest'),'egg':tex(f'heron_egg_{hatch}')},'elements':elements})
            variants[f'eggs={eggs},hatch={hatch}']={'model':tex(name)}
    state('heron_nest',{'variants':variants});item('heron_nest',tex('heron_nest_eggs_0_hatch_0'))
    for name in NAMES:loot(name,name=='thatch_slab')
    reed='riversandroots:reed_bed'
    shapeless('rushes',['minecraft:sugar_cane','minecraft:seagrass'],2)
    shapeless('marsh_iris',['minecraft:blue_orchid','minecraft:seagrass'],2)
    shaped('thatch',['RR','RR'],{'R':reed},2)
    shaped('thatch_stairs',['T  ','TT ','TTT'],{'T':'riversandroots:thatch'},4)
    shaped('thatch_slab',['TTT'],{'T':'riversandroots:thatch'},6)
    shaped('woven_reed_mat',['RR'],{'R':reed},3)
    shaped('wicker_basket',['RRR','R R','RRR'],{'R':reed})
    shaped('heron_nest',['RRR','RSR','S S'],{'R':reed,'S':'minecraft:stick'})
    write(DATA/'worldgen/configured_feature/wetland_patch.json',{'type':'riversandroots:wetland_patch','config':{}})
    write(DATA/'worldgen/placed_feature/wetland_patch.json',{'feature':'riversandroots:wetland_patch','placement':[{'type':'minecraft:rarity_filter','chance':2},{'type':'minecraft:in_square'},{'type':'minecraft:biome'}]})
    # Root merges these shared files; no concurrent mutation of languages/tags.
    fragments={'language':{'block.riversandroots.'+k:v for k,v in NAMES.items()},
               'tags':{'riversandroots:watershed_vegetation':['riversandroots:rushes','riversandroots:marsh_iris'],
                       'minecraft:mineable/axe':['riversandroots:wicker_basket','riversandroots:river_steward_plaque','riversandroots:heron_nest'],
                       'minecraft:mineable/hoe':['riversandroots:thatch','riversandroots:thatch_stairs','riversandroots:thatch_slab','riversandroots:woven_reed_mat'],
                       'minecraft:stairs':['riversandroots:thatch_stairs'],'minecraft:slabs':['riversandroots:thatch_slab']}}
    fragments['language']['container.riversandroots.wicker_basket']='Wicker Basket'
    path=ROOT.parent/'tooling/wetland-content-merges.json';write(path,fragments)
    print('Generated wetland/nest textures, block models, eight recipes, loot and feature data; merge fragment:',path)

if __name__=='__main__':main()
