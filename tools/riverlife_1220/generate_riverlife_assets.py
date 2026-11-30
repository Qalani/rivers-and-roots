#!/usr/bin/env python3
"""Reproducible original 1.22.0 voxel/UV artwork, resources and translations.
No third-party imagery. Exact cuboids and pixels are designed for Minecraft's native atlas/model pipeline.
"""
import json, random
from pathlib import Path
from PIL import Image, ImageDraw
ROOT=Path(__file__).resolve().parents[2]
RES=ROOT/'src/main/resources'; AS=RES/'assets/riversandroots'; DATA=RES/'data/riversandroots'
def write(path,data):
    path.parent.mkdir(parents=True,exist_ok=True);path.write_text(json.dumps(data,indent=2,ensure_ascii=False)+'\n')
def cube(name,a,b,texture='cloth',tint=False,faces=None):
    e={'name':name,'from':a,'to':b,'faces':{d:{'texture':'#'+texture,'uv':[0,0,8,8],**({'tintindex':0} if tint else {})} for d in (faces or ['north','south','east','west','up','down'])}}
    return e
TEX={'cloth':'riversandroots:block/crew_linen','copper':'riversandroots:block/fishery_aged_copper','reed':'riversandroots:block/thatch','leather':'riversandroots:block/crew_leather','feather':'riversandroots:block/crew_feather','thread':'riversandroots:block/crew_thread','particle':'riversandroots:block/crew_linen'}
def model(name,elements,textures=TEX):
    write(AS/'models/block'/f'{name}.json',{'parent':'minecraft:block/block','ambientocclusion':False,'textures':textures,'elements':elements})
def speckle(name,base,palette,seed,size=16):
    rng=random.Random(seed);im=Image.new('RGBA',(size,size),base)
    for y in range(size):
        for x in range(size):
            if rng.random()<.30:im.putpixel((x,y),rng.choice(palette))
    return im
# Monochrome woven cloth receives one saved per-worker accent colour through tint index zero.
im=speckle('linen',(232,227,211,255),[(211,206,192,255),(244,240,223,255),(225,220,204,255)],1220)
d=ImageDraw.Draw(im)
for y in range(2,16,4):d.line((0,y,15,y),fill=(203,198,182,255))
for x in range(1,16,4):d.line((x,0,x,15),fill=(239,234,217,255))
(AS/'textures/block').mkdir(parents=True,exist_ok=True);im.save(AS/'textures/block/crew_linen.png')
speckle('leather',(98,66,45,255),[(116,83,55,255),(84,58,42,255)],722).save(AS/'textures/block/crew_leather.png')
speckle('feather',(217,211,161,255),[(150,167,120,255),(235,224,176,255)],721).save(AS/'textures/block/crew_feather.png')
speckle('thread',(216,178,106,255),[(242,211,143,255),(166,132,74,255)],711).save(AS/'textures/block/crew_thread.png')
# All attachments stand clear of the old model's exterior, preventing coplanar shimmer.
# Hats use the existing crew head origin; the dockhand has the same shape shifted back half a pixel.
band=[cube('hat_band_front',[-2.05,4.35,-1.59],[2.05,4.94,-1.51],tint=True),cube('hat_band_back',[-2.05,4.35,1.51],[2.05,4.94,1.59],tint=True),cube('hat_band_left',[-2.09,4.35,-1.59],[-2.01,4.94,1.59],tint=True),cube('hat_band_right',[2.01,4.35,-1.59],[2.09,4.94,1.59],tint=True)]
model('crew_shy_hat',band+[cube('quiet_hat_knot',[1.65,4.35,-1.84],[2.35,5.08,-1.60],tint=True),cube('soft_hat_ribbon',[2.08,3.7,-1.79],[2.52,4.63,-1.61],tint=True)])
model('crew_show_off_hat',band+[cube('feather_stem',[1.62,4.5,-.9],[1.84,7.05,-.66],'copper'),cube('reed_feather',[1.76,5.2,-1.0],[2.46,7.65,-.60],'feather'),cube('feather_tip',[1.95,7.65,-.94],[2.32,8.2,-.66],'feather'),cube('feather_quill',[1.9,5.4,-1.08],[2.10,7.75,-1.01],'thread')])
model('crew_grumbler_hat',band+[cube('hat_patch',[-1.55,3.40,-3.61],[.15,4.18,-3.52],'leather'),cube('stitch_one',[-1.32,3.29,-3.64],[-1.16,4.27,-3.62],'thread'),cube('stitch_two',[-.70,3.29,-3.64],[-.54,4.27,-3.62],'thread')])
model('crew_storyteller_hat',band+[cube('story_hat_token',[-2.76,3.42,-3.66],[-1.8,4.36,-3.52],'copper'),cube('reed_sprig',[-2.48,4.35,-3.60],[-2.26,5.3,-3.46],'reed')])
# Cloth against torso front; hands retain the existing reach solution and sit in front of these parts.
model('crew_shy_outfit',[cube('folded_neckerchief',[-2.16,3.10,-2.11],[2.16,3.72,-2.025],tint=True),cube('kerchief_fold',[-1.25,2.63,-2.17],[1.25,3.15,-2.09],tint=True),cube('kerchief_point',[-.57,2.16,-2.23],[.57,2.66,-2.15],tint=True)])
model('crew_show_off_outfit',[cube('bow_left',[-1.6,2.95,-2.26],[-.35,3.66,-2.05],tint=True),cube('bow_right',[.35,2.95,-2.26],[1.6,3.66,-2.05],tint=True),cube('bow_knot',[-.38,3.07,-2.36],[.38,3.55,-2.16],'copper')])
model('crew_grumbler_outfit',[cube('work_apron',[-1.23,.10,-2.17],[1.23,3.68,-2.06],'leather'),cube('mended_pocket',[-1.0,1.44,-2.25],[.96,2.85,-2.18],tint=True),cube('pocket_stitch_left',[-1.06,1.33,-2.29],[-.94,2.94,-2.27],'thread'),cube('pocket_stitch_right',[.92,1.33,-2.29],[1.04,2.94,-2.27],'thread'),cube('pocket_stitch_bottom',[-1.06,1.31,-2.29],[1.04,1.43,-2.27],'thread')])
model('crew_storyteller_outfit',[cube('scarf_collar',[-2.32,3.05,-2.22],[2.32,3.83,-2.04],tint=True),cube('scarf_tail',[-.84,.25,-2.32],[.27,3.07,-2.14],tint=True),cube('scarf_tassel_a',[-.84,-.15,-2.33],[-.53,.28,-2.15],'thread'),cube('scarf_tassel_b',[-.18,-.15,-2.33],[.14,.28,-2.15],'thread')])
for variant in range(4):
    es=[cube('little_pin',[-.38,-.36,-.13],[.38,.36,0],'copper')]
    if variant==0:es.append(cube('pin_dot',[-.12,-.11,-.20],[.12,.12,-.14],'thread'))
    elif variant==1:es.extend([cube('river_line_a',[-.28,-.10,-.20],[.05,.04,-.14],'thread'),cube('river_line_b',[-.03,.04,-.20],[.29,.18,-.14],'thread')])
    elif variant==2:es.extend([cube('leaf',[.02,-.20,-.20],[.23,.26,-.14],tint=True),cube('leaf_stem',[-.12,-.27,-.20],[.02,.30,-.14],'thread')])
    else:es.extend([cube('pair_a',[-.26,-.15,-.20],[-.08,.14,-.14],'thread'),cube('pair_b',[.08,-.15,-.20],[.26,.14,-.14],'thread')])
    model('crew_badge_'+str(variant),es)
# Original dirt-root shelter: separate walls/roof leave an honest hollow entrance and interior.
soil=speckle('burrow',(111,84,60,255),[(133,99,70,255),(89,69,51,255),(151,115,76,255),(101,78,57,255)],1222)
d=ImageDraw.Draw(soil)
for x,y in [(3,2),(10,6),(5,10),(13,12)]:
    d.line((x,y,x-1,y+3),fill=(70,57,42,255),width=1);d.line((x-1,y+3,x+1,min(y+4,15)),fill=(151,120,75,255),width=1)
soil.save(AS/'textures/block/water_vole_burrow_soil.png')
grass=speckle('burrowgrass',(94,119,65,255),[(124,144,79,255),(73,100,58,255),(149,154,92,255)],1223)
d=ImageDraw.Draw(grass)
for x in range(1,16,3):d.line((x,2,x+1,8),fill=(154,162,100,255));d.line((x,10,x-1,14),fill=(66,91,52,255))
grass.save(AS/'textures/block/water_vole_burrow_grass.png')
roottex=speckle('roots',(114,92,61,255),[(151,127,83,255),(88,71,50,255),(130,112,73,255)],1224);roottex.save(AS/'textures/block/water_vole_burrow_roots.png')
bt={'soil':'riversandroots:block/water_vole_burrow_soil','grass':'riversandroots:block/water_vole_burrow_grass','roots':'riversandroots:block/water_vole_burrow_roots','particle':'riversandroots:block/water_vole_burrow_soil'}
es=[cube('left_bank',[1,0,1],[4,8,15],'soil'),cube('right_bank',[12,0,1],[15,8,15],'soil'),cube('back_bank',[4,0,13],[12,8,15],'soil'),cube('shelter_roof',[1,8,1],[15,11.1,15],'soil'),cube('living_roof',[1,11.1,1],[15,12,15],'grass')]
# Tiny embedded roots stop at walls, leaving the entrance clear and avoiding faces occupying the same plane.
es += [cube('left_entry_root',[3.72,.1,.86],[4.12,7.9,1.02],'roots'),cube('right_entry_root',[11.88,.1,.86],[12.28,7.9,1.02],'roots'),cube('arch_lintel',[4.12,7.73,.86],[11.88,8.15,1.02],'roots')]
model('water_vole_burrow',es,bt)
write(AS/'blockstates/water_vole_burrow.json',{'variants':{f'facing={d}':{'model':'riversandroots:block/water_vole_burrow',**({'y':rot} if rot else {})} for d,rot in [('north',0),('east',90),('south',180),('west',270)]}})
write(AS/'models/item/water_vole_burrow.json',{'parent':'riversandroots:block/water_vole_burrow','display':{'gui':{'rotation':[25,225,0],'scale':[.85,.85,.85]}}})
write(AS/'models/item/water_vole_spawn_egg.json',{'parent':'minecraft:item/template_spawn_egg'})
write(DATA/'loot_table/blocks/water_vole_burrow.json',{'type':'minecraft:block','pools':[{'rolls':1,'entries':[{'type':'minecraft:item','name':'riversandroots:water_vole_burrow'}],'conditions':[{'condition':'minecraft:survives_explosion'}]}]})
write(DATA/'loot_table/entities/water_vole.json',{'type':'minecraft:entity','pools':[]})
write(DATA/'recipe/water_vole_burrow.json',{'type':'minecraft:crafting_shaped','category':'misc','pattern':['RR','SS','DD'],'key':{'R':{'item':'riversandroots:reed_bed'},'S':{'item':'minecraft:stick'},'D':{'item':'minecraft:dirt'}},'result':{'id':'riversandroots:water_vole_burrow','count':1}})
write(DATA/'advancement/recipes/misc/water_vole_burrow.json',{'parent':'minecraft:recipes/root','criteria':{'has_reeds':{'trigger':'minecraft:inventory_changed','conditions':{'items':[{'items':['riversandroots:reed_bed']}]}},'has_recipe':{'trigger':'minecraft:recipe_unlocked','conditions':{'recipe':'riversandroots:water_vole_burrow'}}},'requirements':[['has_reeds','has_recipe']],'rewards':{'recipes':['riversandroots:water_vole_burrow']}})
cover=['minecraft:short_grass','minecraft:tall_grass','minecraft:fern','minecraft:large_fern','minecraft:sugar_cane','#minecraft:leaves','riversandroots:reed_bed','riversandroots:rushes','riversandroots:marsh_iris','riversandroots:riverkeeper_habitat_basket']
forage=['minecraft:short_grass','minecraft:tall_grass','minecraft:fern','minecraft:large_fern','minecraft:sugar_cane','riversandroots:reed_bed','riversandroots:rushes']
for tag,vals in [('water_vole_cover',cover),('water_vole_forage',forage)]:write(DATA/'tags/block'/f'{tag}.json',{'replace':False,'values':vals})
write(DATA/'tags/item/water_vole_food.json',{'replace':False,'values':['minecraft:wheat','minecraft:wheat_seeds','minecraft:short_grass','minecraft:tall_grass','minecraft:fern','minecraft:sugar_cane','riversandroots:reed_bed','riversandroots:rushes']})
p=RES/'data/minecraft/tags/block/mineable/shovel.json';t=json.loads(p.read_text()) if p.exists() else {'replace':False,'values':[]}
if 'riversandroots:water_vole_burrow' not in t['values']:t['values'].append('riversandroots:water_vole_burrow')
write(p,t)
# Small mammal UV maps. Fur, cream muzzle, pink-brown ears/paws and dark eyes all have reserved UV islands.
# Rectangle dimensions cover integer vanilla cuboid UV unfolds, so nothing samples a neighbouring island.
for variant,(base,light,dark) in enumerate([((111,77,48),(144,104,64),(81,57,39)),((76,63,48),(107,91,66),(54,48,38)),((153,119,76),(184,149,99),(115,87,57))]):
    rng=random.Random(90210+variant);im=Image.new('RGBA',(64,64),(*base,255));d=ImageDraw.Draw(im)
    for y in range(64):
        for x in range(64):
            r=rng.random();c=light if r<.12 else dark if r<.25 else base
            im.putpixel((x,y),(*c,255))
    # Body, head and tail share natural flecks. Belly is a lighter warm wash on the ventral face.
    d.rectangle((8,0,15,7),fill=(*light,255))
    for box,c in [((32,12,45,18),(172,143,99)),((48,12,55,17),(136,103,82)),((0,18,15,27),(126,93,69)),((48,20,55,25),(34,29,24)),((56,20,63,25),(230,222,188)),((48,28,63,31),(186,159,113)),((32,34,47,39),(73,70,51))]:d.rectangle(box,fill=(*c,255))
    # Inner ears and fingertips vary by a few pixels without translucent faces.
    d.rectangle((50,13,52,15),fill=(180,137,106,255));d.rectangle((56,22,57,23),fill=(248,240,209,255))
    (AS/'textures/entity').mkdir(parents=True,exist_ok=True);im.save(AS/'textures/entity'/f'water_vole_{variant}.png')
lang=AS/'lang/en_us.json';l=json.loads(lang.read_text());l.update({
'entity.riversandroots.water_vole':'Water Vole','item.riversandroots.water_vole_spawn_egg':'Water Vole Spawn Egg','block.riversandroots.water_vole_burrow':'Water Vole Burrow',
'crew.riversandroots.personality.shy':'Shy greeter','crew.riversandroots.personality.show_off':'Show-off','crew.riversandroots.personality.grumbler':'Grumbler','crew.riversandroots.personality.storyteller':'Storyteller',
'crew.riversandroots.skiff_name':"%s’s Fishing Skiff",'crew.riversandroots.dockhand_name':'%s · Dockhand','crew.riversandroots.identity':'%s · %s',
'block.riversandroots.water_vole_burrow.tooltip':'A quiet bank shelter. Face the entrance towards a covered riverbank.',
'entity.riversandroots.water_vole.habitat':'Connected grasses, reeds and planted habitat baskets beside shallow water.'})
write(lang,l)
print('Generated 12 crew accessory models, three original vole coats, hollow burrow, recipe, loot and habitat tags.')
