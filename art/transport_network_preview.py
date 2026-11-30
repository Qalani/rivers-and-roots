#!/usr/bin/env python3
"""Orthographic geometry review of native models, not a Minecraft screenshot."""
from pathlib import Path
import copy
import json
import math
from PIL import Image, ImageDraw, ImageFont

ROOT=Path(__file__).resolve().parents[1]
ASSETS=ROOT/'src/main/resources/assets/riversandroots/models'
OUT=ROOT/'art/transport_network/model-geometry-preview.png'
COLORS={
    'minecraft:block/dark_oak_planks':(91,65,42),
    'minecraft:block/stripped_dark_oak_log':(62,45,32),
    'minecraft:block/warped_planks':(47,115,111),
    'minecraft:block/cut_copper':(176,103,62),
    'minecraft:block/weathered_cut_copper':(73,133,112),
    'minecraft:block/iron_block':(189,194,188),
    'minecraft:block/gold_block':(223,184,68),
    'minecraft:block/diamond_block':(88,201,192),
    'minecraft:block/amethyst_block':(151,122,181),
    'minecraft:block/barrel_side':(125,92,55),
    'minecraft:block/barrel_top':(145,110,65),
    'minecraft:block/white_wool':(231,226,207),
    'minecraft:block/black_terracotta':(50,38,38),
    'minecraft:block/redstone_block':(157,48,36),
    'riversandroots:block/fishery_weathered_timber':(132,120,77),
    'riversandroots:block/fishery_wet_timber':(71,83,60),
    'riversandroots:block/fishery_aged_copper':(153,114,62),
    'riversandroots:block/fishery_patinated_copper':(76,109,84),
    'riversandroots:block/fishery_rope':(166,153,97),
    'riversandroots:block/thatch':(183,158,69),
    'riversandroots:block/beaver_long_log':(135,100,64),
    'minecraft:block/ochre_froglight_side':(226,207,155),
}
FACE_FACTOR={'up':1.12,'north':.90,'west':.72}


def font(size,bold=False):
    p=Path('/usr/share/fonts/truetype/dejavu')/('DejaVuSans-Bold.ttf' if bold else 'DejaVuSans.ttf')
    return ImageFont.truetype(str(p),size)


def model(name,kind='block',scale=1,offset=(0,0,0)):
    data=json.loads((ASSETS/kind/(name+'.json')).read_text());result=[]
    for e in data['elements']:
        p=copy.deepcopy(e)
        for edge in ('from','to'):p[edge]=[v*scale+s for v,s in zip(e[edge],offset)]
        p['_textures']=data['textures'];result.append(p)
    return result


def ship(transport):
    scale=.75 if transport else .60
    result=model('transport_skiff' if transport else 'fishery_skiff',scale=scale,offset=(-8*scale,0,-8*scale))
    for side in (-1,1):
        result+=model('transport_paddlewheel' if transport else 'fishery_paddlewheel',
            scale=.48 if transport else .45,
            offset=(side*(.405 if transport else .28)*16,(.09 if transport else .08)*16,(.05 if transport else .035)*16))
    result+=model('fishery_crew_body',scale=.60,offset=(0,2.1,.3))
    result+=model('fishery_crew_head',scale=.60,offset=(0,4.5,.3))
    for side in (-1,1):
        result+=model('fishery_dockhand_arm',scale=.48,offset=(side*1.83,3.99,.3))
    return result


def project(p):
    x,y,z=p;return ((x-z)*.866,-(x+z)*.5-y)


def render(draw,pieces,bounds,scale=None):
    faces=[]
    for e in pieces:
        lo=e['from'];hi=e['to']
        corners={
            'up':[(lo[0],hi[1],lo[2]),(hi[0],hi[1],lo[2]),(hi[0],hi[1],hi[2]),(lo[0],hi[1],hi[2])],
            'north':[(lo[0],lo[1],lo[2]),(hi[0],lo[1],lo[2]),(hi[0],hi[1],lo[2]),(lo[0],hi[1],lo[2])],
            'west':[(lo[0],lo[1],hi[2]),(lo[0],lo[1],lo[2]),(lo[0],hi[1],lo[2]),(lo[0],hi[1],hi[2])],
        }
        for name,points in corners.items():
            if name not in e['faces']:continue
            reference=e['faces'][name]['texture'][1:]
            rgb=COLORS.get(e['_textures'][reference],(130,128,104))
            color=tuple(max(0,min(255,int(v*FACE_FACTOR[name]))) for v in rgb)
            depth=sum(-p[0]+p[1]-p[2] for p in points)/4
            faces.append((depth,[project(p) for p in points],color))
    all_points=[p for _,ps,_ in faces for p in ps]
    minx,maxx=min(p[0] for p in all_points),max(p[0] for p in all_points)
    miny,maxy=min(p[1] for p in all_points),max(p[1] for p in all_points)
    x,y,w,h=bounds
    factor=scale or min(w/(maxx-minx),h/(maxy-miny))*.90
    cx=x+w/2-(minx+maxx)*factor/2;cy=y+h/2-(miny+maxy)*factor/2
    for _,points,color in sorted(faces,key=lambda f:f[0]):
        ps=[(cx+px*factor,cy+py*factor) for px,py in points]
        draw.polygon(ps,fill=color)


def main():
    image=Image.new('RGB',(2100,1630),'#e9e9de');draw=ImageDraw.Draw(image)
    draw.text((70,46),'RIVERS AND ROOTS 1.26',font=font(40,True),fill='#254b43')
    draw.text((70,104),'Transport network • native model geometry and material palette',font=font(28),fill='#456456')
    cards=[('Fishing Skiff','Reed, weathered timber • original operator',ship(False)),
           ('Transport Skiff','Dark timber, teal, copper • same-size operator',ship(True)),
           ('Transport Hub','Flat route chart and copper compass',model('transport_hub')),
           ('Range Tower','Four battlement turrets • clear worker bay',model('delivery_range_extender')),
           ('Cargo Store','Separate timber storage with route badge',model('delivery_cargo_store')),
           ('Loading Crane','Rear-store mount • hook above the walkway',model('delivery_loading_crane'))]
    for i,(title,subtitle,pieces) in enumerate(cards):
        col=i%3;row=i//3;x=55+col*690;y=178+row*482
        draw.rounded_rectangle((x,y,x+660,y+450),radius=16,fill='#f6f5ec')
        draw.text((x+26,y+20),title,font=font(29,True),fill='#2e5044')
        draw.text((x+26,y+60),subtitle,font=font(18),fill='#637265')
        render(draw,pieces,(x+38,y+103,584,320),scale=16 if i<2 else None)
    draw.text((74,1170),'SPEED MODULES',font=font(22,True),fill='#2e5044')
    draw.text((1096,1170),'CAPACITY MODULES',font=font(22,True),fill='#2e5044')
    for family,start in [('speed',65),('capacity',1087)]:
        for tier,roman in enumerate(('I','II','III','IV'),1):
            x=start+(tier-1)*242
            draw.rounded_rectangle((x,1210,x+220,1490),radius=14,fill='#f6f5ec')
            render(draw,model(f'transport_{family}_upgrade_{tier}',kind='item'),(x+15,1225,190,205))
            draw.text((x+105,1455),roman,font=font(25,True),fill='#2e5044',anchor='mm')
    draw.text((70,1534),'Geometry inspection preview; not an in-game screenshot. Material colours are simplified for review.',font=font(22),fill='#52695c')
    draw.text((70,1573),'Fishing and transport skiffs are shown at the same world scale. Crew and handover dimensions stay unchanged.',font=font(20),fill='#52695c')
    OUT.parent.mkdir(parents=True,exist_ok=True);image.save(OUT)
    print(str(OUT))


if __name__=='__main__':main()
