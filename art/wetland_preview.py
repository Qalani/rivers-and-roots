#!/usr/bin/env python3
"""Render the generated content models/textures for an inspectable asset sheet.

Uses the same transparent pixel textures as the game. This is a software model
preview, not an in-game screenshot. Requires Pillow and NumPy.
"""
from pathlib import Path
import json,math
import numpy as np
from PIL import Image,ImageDraw,ImageFont
from render_heron import _triangle,_transform,cube_vertices
ROOT=Path(__file__).resolve().parents[1]
ASSETS=ROOT/'src/main/resources/assets/riversandroots'

def font(size,bold=False):
 return ImageFont.truetype('DejaVuSans-Bold.ttf' if bold else 'DejaVuSans.ttf',size)
def box(lo,hi):
 return {'from':lo,'to':hi,'faces':{f:{'texture':'#top' if f=='up' else '#bottom' if f=='down' else '#side'} for f in ('up','down','north','south','east','west')}}
def load_model(name):
 m=json.loads((ASSETS/f'models/block/{name}.json').read_text())
 parent=m.get('parent','')
 if 'elements' not in m:
  if parent.endswith('cube_all'):m['elements']=[box([0,0,0],[16,16,16])];m['textures']={k:m['textures']['all'] for k in ('top','bottom','side')}
  elif parent.endswith('/stairs'):m['elements']=[box([0,0,0],[16,8,16]),box([8,8,0],[16,16,16])]
  elif parent.endswith('/slab'):m['elements']=[box([0,0,0],[16,8,16])]
  elif parent.endswith('/carpet'):m['elements']=[box([0,0,0],[16,1,16])];m['textures']={k:m['textures']['wool'] for k in ('top','bottom','side')}
 return m

def render(name,w=320,h=250):
 bg=(239,243,234);im=Image.new('RGB',(w,h),bg);d=ImageDraw.Draw(im)
 d.ellipse((w*.21,h*.76,w*.79,h*.91),fill=(217,231,219))
 m=load_model(name)
 if m.get('parent','').endswith('/cross'):
  src=Image.open(ASSETS/f'textures/block/{name}.png').convert('RGBA').resize((144,144),Image.Resampling.NEAREST)
  im.paste(src,((w-144)//2,int(h*.83)-144),src);return im
 textures={}
 for key,value in m['textures'].items():
  if value.startswith('riversandroots:block/'):
   textures[key]=np.asarray(Image.open(ASSETS/('textures/'+value.split(':',1)[1]+'.png')).convert('RGBA'))
 frame=np.asarray(im).copy();depth=np.full((h,w),np.inf)
 camera=_transform((0,0,0),(.38,-.58,0),(1,1,1));scale=h/27.;cx=w*.50;cy=h*.78
 faces={'down':(0,1,5,4),'up':(3,7,6,2),'north':(1,0,3,2),'south':(4,5,6,7),'west':(0,4,7,3),'east':(5,1,2,6)}
 shades={'down':.6,'up':1.,'north':.88,'south':.77,'west':.71,'east':.92}
 for e in m['elements']:
  a=np.asarray(e['from']);b=np.asarray(e['to']);v=cube_vertices(a,b-a);v[:,0]-=8;v[:,1]*=-1;v[:,2]-=8
  v=(camera@v.T).T[:,:3];s=v.copy();s[:,0]=cx+v[:,0]*scale;s[:,1]=cy+v[:,1]*scale
  for f,info in e['faces'].items():
   texture=textures[info['texture'][1:]]
   if 'uv' in info:u1,v1,u2,v2=info['uv']
   elif f=='down':u1,v1,u2,v2=a[0],16-b[2],b[0],16-a[2]
   elif f=='up':u1,v1,u2,v2=a[0],a[2],b[0],b[2]
   elif f=='north':u1,v1,u2,v2=16-b[0],16-b[1],16-a[0],16-a[1]
   elif f=='south':u1,v1,u2,v2=a[0],16-b[1],b[0],16-a[1]
   elif f=='west':u1,v1,u2,v2=a[2],16-b[1],b[2],16-a[1]
   else:u1,v1,u2,v2=16-b[2],16-b[1],16-a[2],16-a[1]
   uv=np.array(((u2,v2),(u1,v2),(u1,v1),(u2,v1)),float);quad=s[list(faces[f])]
   for tri in ((0,1,2),(0,2,3)):_triangle(frame,depth,quad[list(tri)],uv[list(tri)],texture,shades[f])
 return Image.fromarray(frame)

def main():
 cards=[('RUSHES','rushes'),('MARSH IRIS','marsh_iris'),('THATCH','thatch'),('THATCH STAIRS','thatch_stairs'),
        ('WOVEN REED MAT','woven_reed_mat'),('WICKER BASKET','wicker_basket'),('HERON NEST','heron_nest_eggs_2_hatch_1'),
        ('STEWARD PLAQUE','river_steward_plaque'),('THATCH SLAB','thatch_slab')]
 sheet=Image.new('RGB',(960,930),(239,243,234));d=ImageDraw.Draw(sheet)
 d.text((27,22),'RIVERS AND ROOTS',font=font(28,True),fill=(28,64,60));d.text((27,60),'Living Wetlands · New plants, crafts and nesting',font=font(17),fill=(84,115,104))
 for i,(label,name) in enumerate(cards):
  x=(i%3)*320;y=100+(i//3)*265
  sheet.paste(render(name),(x,y));ImageDraw.Draw(sheet).text((x+22,y+8),label,font=font(17,True),fill=(30,63,61))
 ImageDraw.Draw(sheet).text((27,906),'Original content textures and block models · Software asset preview, not a game capture',font=font(13),fill=(92,116,109))
 out=ROOT/'art/wetland-content-preview.png';sheet.save(out);print(out)
if __name__=='__main__':main()
