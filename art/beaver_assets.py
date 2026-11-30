#!/usr/bin/env python3
"""Reproducible original beaver mesh and legacy pixel assets.

The Java mesh, Blockbench project and software preview share the geometry below.
Dam and lodge artwork delegates to beaver_structure_assets.py, which reuses the
user-supplied log atlas documented in THIRD_PARTY_NOTICES.txt.
"""
from pathlib import Path
import base64, io, json, math, random, uuid
from PIL import Image, ImageDraw, ImageFont

ROOT=Path(__file__).resolve().parents[1]
ASSET=ROOT/'src/main/resources/assets/riversandroots'
DATA=ROOT/'src/main/resources/data/riversandroots'
BONES=[('body',None,(0,-7,0)),('head','body',(0,-1,-7)),('tail','body',(0,3,7)),
       ('leftFront','body',(4,3,-5)),('rightFront','body',(-4,3,-5)),
       ('leftBack','body',(4.5,3,5)),('rightBack','body',(-4.5,3,5)),('branch','head',(0,2,-5))]
# part, name, cube minimum, dimensions, texture origin, representative preview color
CUBES=[
 ('body','back',(-6,-5,-7),(12,9,15),(0,0),'#76503a'),
 ('body','haunch',(-5.5,-4,5),(11,8,4),(0,28),'#6b4534'),
 ('body','chest',(-5,-3,-8),(10,7,4),(0,42),'#946748'),
 ('head','head',(-4,-4,-5),(8,7,7),(64,0),'#8c6041'),
 ('head','leftCheek',(1,-.5,-6.5),(3.5,3,3),(64,16),'#bc9065'),
 ('head','rightCheek',(-4.5,-.5,-6.5),(3.5,3,3),(64,16),'#bc9065'),
 ('head','nose',(-1.7,-1,-7.1),(3.4,1.8,1.1),(106,0),'#35281e'),
 ('head','leftEar',(2,-6,-.5),(2.5,3,2),(96,8),'#5a3b2d'),
 ('head','rightEar',(-4.5,-6,-.5),(2.5,3,2),(96,8),'#5a3b2d'),
 ('head','leftEye',(3.91,-2.5,-3.8),(.3,1.4,1.6),(106,0),'#211d19'),
 ('head','rightEye',(-4.21,-2.5,-3.8),(.3,1.4,1.6),(106,0),'#211d19'),
 ('head','leftGlint',(4.22,-2.4,-3.5),(.04,.45,.4),(112,16),'#ede0be'),
 ('head','rightGlint',(-4.26,-2.4,-3.5),(.04,.45,.4),(112,16),'#ede0be'),
 ('head','leftTooth',(.12,1.1,-6.6),(1.35,2.4,.9),(112,24),'#e6a15d'),
 ('head','rightTooth',(-1.47,1.1,-6.6),(1.35,2.4,.9),(112,24),'#e6a15d'),
 ('tail','paddle',(-4.5,-.4,0),(9,1.7,12),(0,64),'#4f443b'),
 ('tail','tip',(-3.5,-.4,12),(7,1.7,2),(0,80),'#4f443b'),
 ('leftFront','leftForeleg',(-1.5,0,-1.5),(3,4,3),(64,32),'#5d4232'),
 ('rightFront','rightForeleg',(-1.5,0,-1.5),(3,4,3),(64,32),'#5d4232'),
 ('leftFront','leftForepaw',(-1.7,3,-2.7),(3.4,1,4),(80,32),'#44382e'),
 ('rightFront','rightForepaw',(-1.7,3,-2.7),(3.4,1,4),(80,32),'#44382e'),
 ('leftBack','leftHindleg',(-2,0,-2),(4,3.5,4),(64,44),'#684632'),
 ('rightBack','rightHindleg',(-2,0,-2),(4,3.5,4),(64,44),'#684632'),
 ('leftBack','leftWebbedFoot',(-2.5,3,-3),(5,1,5),(80,44),'#44382e'),
 ('rightBack','rightWebbedFoot',(-2.5,3,-3),(5,1,5),(80,44),'#44382e'),
 ('branch','carriedBranch',(-8,-.5,-.5),(16,1.4,1.4),(64,64),'#b08a54'),
 ('branch','twig',(-4,-3,-.2),(1,3,1),(100,64),'#b08a54')]

def write(path,obj):
    path.parent.mkdir(parents=True,exist_ok=True);path.write_text(json.dumps(obj,indent=2)+'\n')
def noise_patch(im,box,color,seed,scale=14):
    rng=random.Random(seed);rgb=tuple(bytes.fromhex(color.lstrip('#')))
    for y in range(box[1],box[3]):
        for x in range(box[0],box[2]):
            n=rng.randrange(-scale,scale+1);im.putpixel((x,y),tuple(max(0,min(255,v+n)) for v in rgb)+(255,))
def texture():
    im=Image.new('RGBA',(128,128),(105,72,49,255))
    for box,color,seed in [((0,0,62,60),'#79523a',1),((64,0,100,16),'#8c6041',2),((64,16,96,29),'#bc9065',3),
             ((0,64,60,91),'#51443b',4),((64,32,104,60),'#5e4334',5),((96,8,108,16),'#5a3b2d',6),
             ((64,64,110,77),'#b08a54',7)]:noise_patch(im,box,color,seed)
    d=ImageDraw.Draw(im);d.rectangle((106,0,127,7),fill='#211d19');d.rectangle((112,16,127,21),fill='#ede0be')
    d.rectangle((112,24,127,31),fill='#e6a15d')
    for y in range(65,89,4):
        for x in range(2+(y//4%2)*2,56,4):d.line((x,y,x+2,y+2,x+4,y),fill='#372e28')
    for x in range(64,105,4):d.line((x,65,x+1,74),fill='#d1ad70')
    p=ASSET/'textures/entity/beaver.png';p.parent.mkdir(parents=True,exist_ok=True);im.save(p);return im

def java_model():
    """Regenerate the body mesh without discarding maintained hauling animations.

    The supplied timber is rendered by BeaverTimberFeatureRenderer with its own
    texture. The legacy twig is retained only in the historical Blockbench art.
    """
    lines=['        ModelData data=new ModelData();ModelPartData root=data.getRoot();',
      '        ModelPartData modelRoot=root.addChild("modelRoot",ModelPartBuilder.create(),ModelTransform.pivot(0,24,0));']
    def f(v):return f'{float(v):.4f}F'
    for name,parent,p in BONES:
        if name=='branch':continue
        builder='ModelPartBuilder.create()'
        for part,n,xyz,dim,uv,col in CUBES:
            if part==name:builder+=f'\n                .uv({uv[0]},{uv[1]}).cuboid('+','.join(map(f,(*xyz,*dim)))+')'
        lines.append(f'        ModelPartData {name}={parent or "modelRoot"}.addChild("{name}",{builder},ModelTransform.pivot('+','.join(map(f,p))+'));')
    lines.append('        return TexturedModelData.of(data,128,128);')
    template=(ROOT/'art/beaver_model.java.template').read_text()
    marker='        /* GENERATED_BEAVER_GEOMETRY */'
    if template.count(marker)!=1:raise ValueError('Beaver model template requires exactly one geometry marker')
    p=ROOT/'src/client/java/dev/riversandroots/client/model/BeaverEntityModel.java'
    p.parent.mkdir(parents=True,exist_ok=True)
    p.write_text(template.replace(marker,'\n'.join(lines)))

def globals_for_bones():
    result={}
    for n,parent,p in BONES:
        base=result.get(parent,(0,24,0));result[n]=tuple(base[i]+p[i] for i in range(3))
    return result
def blockbench(tex):
    g=globals_for_bones();elements=[];bybone={n:[] for n,p,o in BONES};groups={}
    def uid(s):return str(uuid.uuid5(uuid.NAMESPACE_DNS,'riversandroots.beaver.'+s))
    for part,name,xyz,dim,uv,col in CUBES:
        origin=g[part];lo=[(origin[i]+xyz[i])*.8 for i in range(3)];hi=[lo[i]+dim[i]*.8 for i in range(3)]
        # Minecraft model Y points down. Keep the feet on Blockbench Y=0.
        a=[lo[0],19.2-hi[1],lo[2]];b=[hi[0],19.2-lo[1],hi[2]]
        u,v=uv;dx,dy,dz=dim
        rects={'east':[u,v+dz,u+dz,v+dz+dy],'north':[u+dz,v+dz,u+dz+dx,v+dz+dy],
               'west':[u+dz+dx,v+dz,u+2*dz+dx,v+dz+dy],'south':[u+2*dz+dx,v+dz,u+2*dz+2*dx,v+dz+dy],
               'up':[u+dz,v,u+dz+dx,v+dz],'down':[u+dz+dx,v,u+dz+2*dx,v+dz]}
        elements.append({'name':name,'type':'cube','uuid':uid(name),'from':a,'to':b,'origin':[origin[0]*.8,19.2-origin[1]*.8,origin[2]*.8],
                         'box_uv':False,'faces':{f:{'uv':r,'texture':0} for f,r in rects.items()},'visibility':part!='branch'})
        bybone[part].append(uid(name))
    for name,parent,pos in reversed(BONES):
        p=g[name];group={'name':name,'uuid':uid('bone_'+name),'origin':[p[0]*.8,19.2-p[1]*.8,p[2]*.8],'children':bybone[name]}
        groups[name]=group
        if parent:bybone[parent].append(group)
    buf=io.BytesIO();tex.save(buf,format='PNG')
    write(ROOT/'art/beaver.bbmodel',{'meta':{'format_version':'4.10','model_format':'free','box_uv':False},'name':'Rivers and Roots Beaver',
           'resolution':{'width':128,'height':128},'elements':elements,'outliner':[groups['body']],
           'textures':[{'uuid':uid('texture'),'name':'beaver.png','id':'0','width':128,'height':128,'source':'data:image/png;base64,'+base64.b64encode(buf.getvalue()).decode()}]})
    write(ROOT/'art/beaver_geometry.json',{'bones':BONES,'cubes':CUBES,'model_scale':.8,'author':'Original Rivers and Roots artwork'})

def block_assets():
    from gnawed_log_models import WOODS, generate
    generate()
    p=ASSET/'textures/block';p.mkdir(parents=True,exist_ok=True)
    entries=[]
    for wood in WOODS:
        entries.append({'type':'minecraft:item','name':f'minecraft:stripped_{wood}_log','conditions':[{'condition':'minecraft:block_state_property','block':'riversandroots:gnawed_log','properties':{'wood':wood}}]})
    write(DATA/'loot_table/blocks/gnawed_log.json',{'type':'minecraft:block','pools':[{'rolls':1,'entries':[{'type':'minecraft:alternatives','children':entries}],'conditions':[{'condition':'minecraft:survives_explosion'}]}]})
    # Woven local material, used on irregular cuboids instead of a single flat wall.
    im=Image.new('RGBA',(16,16));noise_patch(im,(0,0,16,16),'#665544',71)
    d=ImageDraw.Draw(im)
    for y in (2,7,12):
        d.line((0,y,15,y+2),fill='#392c23',width=3);d.line((0,y,15,y+2),fill='#9d7b4c')
    for x in (3,10):d.line((x,0,x+3,15),fill='#b18a57',width=2)
    im.save(p/'beaver_woodwork.png')
    def cuboid(a,b):return {'from':a,'to':b,'faces':{f:{'texture':'#wood','uv':[0,0,16,16]} for f in ['north','south','east','west','up','down']}}
    # The forage cache keeps its original woven material. Dam/lodge art is now
    # generated from the supplied log atlas by the dedicated structure pipeline.
    dam={'textures':{'wood':'riversandroots:block/beaver_woodwork','particle':'riversandroots:block/beaver_woodwork'}}
    from beaver_structure_assets import generate
    generate()
    write(ASSET/'models/block/beaver_pool_water.json',{'textures':{'particle':'minecraft:block/water_still'},'elements':[]})
    write(ASSET/'blockstates/beaver_pool_water.json',{'variants':{'':{'model':'riversandroots:block/beaver_pool_water'}}})
    for block in ('beaver_dam','beaver_lodge'):
        write(DATA/f'loot_table/blocks/{block}.json',{'type':'minecraft:block','pools':[{'rolls':1,'entries':[{'type':'minecraft:item','name':'minecraft:stick','functions':[{'function':'minecraft:set_count','count':3}]}]}]})
    for spent in (False,True):
        elements=[cuboid([2,0,2],[14,3,14]),cuboid([3,3,3],[13,5 if spent else 7,13])]
        write(ASSET/f'models/block/beaver_forage_cache_{str(spent).lower()}.json',{'textures':dam['textures'],'elements':elements})
    write(ASSET/'blockstates/beaver_forage_cache.json',{'variants':{f'spent={str(s).lower()}':{'model':f'riversandroots:block/beaver_forage_cache_{str(s).lower()}'} for s in (False,True)}})
    write(DATA/'loot_table/blocks/beaver_forage_cache.json',{'type':'minecraft:block','pools':[{'rolls':1,'entries':[{'type':'minecraft:alternatives','children':[
      {'type':'minecraft:item','name':'riversandroots:beaver_forage_bundle','conditions':[{'condition':'minecraft:block_state_property','block':'riversandroots:beaver_forage_cache','properties':{'spent':'false'}}]},
      {'type':'minecraft:item','name':'minecraft:stick'}]}],'conditions':[{'condition':'minecraft:survives_explosion'}]}]})
    write(DATA/'recipe/beaver_tooth.json',{'type':'minecraft:crafting_shapeless','category':'misc','ingredients':[{'item':'riversandroots:beaver_tooth_fragment'}]*4,'result':{'id':'riversandroots:beaver_tooth','count':1}})
    write(DATA/'advancement/recipes/beaver_tooth.json',{'parent':'minecraft:recipes/root',
        'criteria':{'has_fragment':{'trigger':'minecraft:inventory_changed','conditions':{'items':[{'items':['riversandroots:beaver_tooth_fragment']}]}}},
        'requirements':[['has_fragment']],'rewards':{'recipes':['riversandroots:beaver_tooth']}})
    write(DATA/'loot_table/entities/beaver.json',{'type':'minecraft:entity','pools':[]})
    write(ASSET/'models/item/beaver_spawn_egg.json',{'parent':'minecraft:item/template_spawn_egg'})

def item_assets():
    for name in ('beaver_tooth_fragment','beaver_tooth','beaver_forage_bundle'):
        im=Image.new('RGBA',(16,16));d=ImageDraw.Draw(im)
        if name=='beaver_tooth_fragment':
            d.polygon([(5,3),(10,2),(13,6),(8,13),(3,10)],fill='#513c2d');d.polygon([(6,4),(10,3),(11,6),(7,11),(4,9)],fill='#e8bb79');d.line((6,5,8,5,9,4),fill='#fff0b2')
        elif name=='beaver_tooth':
            d.polygon([(5,1),(11,1),(13,4),(11,11),(6,15),(3,12),(5,8)],fill='#513c2d');d.polygon([(6,2),(10,2),(11,4),(10,10),(6,13),(5,12),(7,7)],fill='#e7a156');d.line((7,3,9,3,9,8,7,11),fill='#ffdb91',width=2)
        else:
            for x,y in [(2,4),(5,2),(8,4),(3,8),(7,7)]:d.line((x,y,x+5,y+6),fill='#43392b',width=3);d.line((x,y,x+5,y+6),fill='#b59057')
            d.line((3,11,12,5),fill='#527249',width=3);d.line((3,10,12,4),fill='#98ae69');d.rectangle((7,8,9,10),fill='#d2b267')
        p=ASSET/'textures/item'/f'{name}.png';p.parent.mkdir(parents=True,exist_ok=True);im.save(p)
        write(ASSET/'models/item'/f'{name}.json',{'parent':'minecraft:item/generated','textures':{'layer0':f'riversandroots:item/{name}'}})
    lang={'entity.riversandroots.beaver':'Beaver','item.riversandroots.beaver_spawn_egg':'Beaver Spawn Egg',
      'block.riversandroots.beaver_dam':'Beaver Dam','block.riversandroots.beaver_lodge':'Beaver Lodge','block.riversandroots.gnawed_log':'Gnawed Log',
      'block.riversandroots.beaver_pool_water':'Beaver Pool Water','block.riversandroots.beaver_forage_cache':'Beaver Forage Cache',
      'item.riversandroots.beaver_forage_bundle':'Beaver Forage Bundle','item.riversandroots.beaver_tooth_fragment':'Beaver Tooth Fragment','item.riversandroots.beaver_tooth':'Beaver Tooth',
      'message.riversandroots.tooth_found':'Found a Beaver Tooth Fragment. Four fragments make one tooth.',
      'message.riversandroots.gnaw_empty':'This gnaw mark has been collected. Fresh beaver activity can leave another fragment.'}
    write(ROOT.parent/'tooling/beaver-language.json',lang)

def preview():
    g=globals_for_bones();polys=[]
    def project(p):
        x,y,z=p;y=19.2-y;cy=math.cos(.65);sy=math.sin(.65);xx=x*cy-z*sy;zz=x*sy+z*cy
        return (352+xx*12,300-y*12-zz*5,zz+y*.35)
    for part,name,xyz,dim,uv,color in CUBES:
        if part=='branch':continue
        p=g[part];verts=[tuple((p[i]+xyz[i]+(dim[i] if bits>>i&1 else 0))*.8 for i in range(3)) for bits in range(8)]
        for idx,shade in [([0,1,3,2],.65),([4,5,7,6],.83),([0,4,6,2],.75),([1,5,7,3],1),([0,1,5,4],1.12),([2,3,7,6],.65)]:
            points=[project(verts[i]) for i in idx];rgb=tuple(min(255,int(v*shade)) for v in bytes.fromhex(color[1:]));polys.append((sum(v[2] for v in points)/4,[(v[0],v[1]) for v in points],rgb))
    im=Image.new('RGB',(704,430),'#e9eadb');d=ImageDraw.Draw(im)
    d.ellipse((150,253,570,365),fill='#c3d4ba');d.ellipse((185,264,548,350),fill='#aecbc3')
    for _,pts,col in sorted(polys,key=lambda v:v[0],reverse=True):d.polygon(pts,fill=col)
    font=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf',16);title=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf',24)
    d.text((28,22),'Rivers and Roots — Beaver',fill='#29483b',font=title)
    d.text((28,59),'Original model · paddle tail · articulated paws · gnawing teeth',fill='#597365',font=font)
    d.text((28,391),'Software model preview · editable Blockbench project included',fill='#597365',font=font)
    im.save(ROOT/'art/beaver-preview.png')

if __name__=='__main__':
    tex=texture();java_model();blockbench(tex);block_assets();item_assets();preview()
    print('Generated original beaver model, Blockbench project, gameplay textures and preview.')
