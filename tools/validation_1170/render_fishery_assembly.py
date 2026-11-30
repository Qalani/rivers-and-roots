#!/usr/bin/env python3
"""Orthographic software QA of the emitted 1.17 riverfront fishery assembly.

Uses the real local mod textures and vanilla textures from the requested client JAR.
This is a native-model projection, not a screenshot or an in-game rendering claim.
"""
from pathlib import Path
import argparse,io,json,zipfile
import numpy as np
from PIL import Image,ImageDraw,ImageFont
import fishery_scene as scene
ROOT=Path(__file__).resolve().parents[2]
ASSETS=ROOT/'src/main/resources/assets'
AXES={'west':(0,0),'east':(0,1),'down':(1,0),'up':(1,1),'north':(2,0),'south':(2,1)}
UV_AXES={'west':(2,1,1,-1),'east':(2,1,-1,-1),'north':(0,1,-1,-1),'south':(0,1,1,-1),'up':(0,2,1,1),'down':(0,2,1,-1)}

class Renderer:
    def __init__(self,jar,direction=(.71,.59,-1.)):
        self.archive=zipfile.ZipFile(jar);self.textures={};self.faces=[]
        self.direction=np.array(direction,float);self.direction/=np.linalg.norm(self.direction)
        self.right=np.cross(np.array([0.,1.,0.]),self.direction);self.right/=np.linalg.norm(self.right)
        self.up=np.cross(self.direction,self.right)
        self.sun=np.array([.3,1.,-.5]);self.sun/=np.linalg.norm(self.sun)
    def texture(self,name):
        if name in self.textures:return self.textures[name]
        namespace,path=name.split(':');relative='assets/'+namespace+'/textures/'+path+'.png'
        if namespace=='minecraft':data=self.archive.read(relative)
        else:data=(ASSETS/namespace/('textures/'+path+'.png')).read_bytes()
        im=Image.open(io.BytesIO(data)).convert('RGBA')
        # Animated vanilla textures use their first frame for static QA.
        if im.height>im.width:im=im.crop((0,0,im.width,im.width))
        result=np.asarray(im,dtype=np.uint8);self.textures[name]=result;return result
    def add(self,component):
        for face in scene.faces(component):
            normal=face['normal']
            if normal@self.direction<=0:continue
            shade=.56+.44*max(0,float(normal@self.sun))
            self.faces.append((face['vertices'],face['uv'],self.texture(face['texture']),shade,1.))
    def quad(self,vertices,normal,texture,tint=(1,1,1),alpha=1.):
        normal=np.array(normal,float)
        if normal@self.direction<=0:return
        tex=self.texture(texture).copy()
        tex[:,:,:3]=np.clip(tex[:,:,:3]*np.asarray(tint),0,255).astype(np.uint8)
        shade=.56+.44*max(0,float(normal@self.sun))
        self.faces.append((np.array(vertices,float),np.array([[0,0],[16,0],[16,16],[0,16]],float),tex,shade,alpha))
    def environment(self,profile=False):
        # The scene uses actual vanilla texture references, with an illustrative
        # river tint. Terrain is only a scale/water-height aid, not shipped art.
        left,right=(0,16)if profile else(-36,52)
        for x in np.arange(left,right,8):
            end=min(right,x+8)
            for z in (0,8,16,24):
                self.quad([(x,0,z),(end,0,z),(end,0,z+8),(x,0,z+8)],(0,1,0),
                          'minecraft:block/grass_block_top',(.59,.75,.40))
            for y in (-16,-8):
                self.quad([(x,y,0),(end,y,0),(end,y+8,0),(x,y+8,0)],(0,0,-1),'minecraft:block/dirt')
            for z in (-40,-32,-24,-16,-8):
                self.quad([(x,scene.WATER_Y,z),(end,scene.WATER_Y,z),(end,scene.WATER_Y,z+8),(x,scene.WATER_Y,z+8)],
                          (0,1,0),'minecraft:block/water_still',(.36,.77,.83),.62)
        for z in (0,8,16,24):
            for y in (-16,-8):
                self.quad([(right,y,z),(right,y,z+8),(right,y+8,z+8),(right,y+8,z)],(1,0,0),'minecraft:block/dirt')
    def project(self,position):
        vertex=np.asarray(position,float)
        return tuple(np.array([vertex@self.right,-vertex@self.up])*self.zoom+self.shift)
    def render(self,width=1900,height=1240):
        vertices=np.concatenate([f[0] for f in self.faces]);screen=np.stack([vertices@self.right,-vertices@self.up],axis=1)
        low=screen.min(axis=0);high=screen.max(axis=0)
        self.zoom=min((width-180)/(high[0]-low[0]),(height-340)/(high[1]-low[1]))
        self.shift=np.array([width*.5,165+(height-340)*.5])-self.zoom*(low+high)/2
        self.rgb=np.empty((height,width,3),np.uint8);self.rgb[:]=[235,240,231]
        self.depth=np.full((height,width),-np.inf)
        # Solid native meshes first, followed by the translucent water surface.
        for verts,uv,texture,shade,alpha in sorted(self.faces,key=lambda f:f[4]<1.):
            points=np.stack([verts@self.right,-verts@self.up],axis=1)*self.zoom+self.shift
            z=verts@self.direction
            self.triangle(points[[0,1,2]],z[[0,1,2]],uv[[0,1,2]],texture,shade,alpha)
            self.triangle(points[[0,2,3]],z[[0,2,3]],uv[[0,2,3]],texture,shade,alpha)
        return Image.fromarray(self.rgb)
    def triangle(self,p,z,uv,texture,shade,alpha):
        height,width=self.depth.shape
        x0=max(0,int(np.floor(p[:,0].min())));x1=min(width-1,int(np.ceil(p[:,0].max())))
        y0=max(0,int(np.floor(p[:,1].min())));y1=min(height-1,int(np.ceil(p[:,1].max())))
        if x1<x0 or y1<y0:return
        x,y=np.meshgrid(np.arange(x0,x1+1)+.5,np.arange(y0,y1+1)+.5)
        den=(p[1,1]-p[2,1])*(p[0,0]-p[2,0])+(p[2,0]-p[1,0])*(p[0,1]-p[2,1])
        if abs(den)<1e-10:return
        w0=((p[1,1]-p[2,1])*(x-p[2,0])+(p[2,0]-p[1,0])*(y-p[2,1]))/den
        w1=((p[2,1]-p[0,1])*(x-p[2,0])+(p[0,0]-p[2,0])*(y-p[2,1]))/den
        w2=1-w0-w1;zz=w0*z[0]+w1*z[1]+w2*z[2]
        view=self.depth[y0:y1+1,x0:x1+1]
        mask=(w0>=-1e-7)&(w1>=-1e-7)&(w2>=-1e-7)&(zz>view+1e-8)
        if not mask.any():return
        uu=w0*uv[0,0]+w1*uv[1,0]+w2*uv[2,0];vv=w0*uv[0,1]+w1*uv[1,1]+w2*uv[2,1]
        tx=np.clip((uu*texture.shape[1]/16).astype(int),0,texture.shape[1]-1)
        ty=np.clip((vv*texture.shape[0]/16).astype(int),0,texture.shape[0]-1)
        texels=texture[ty,tx];mask &= texels[:,:,3]>=128
        target=self.rgb[y0:y1+1,x0:x1+1]
        target[mask]=np.clip(texels[:,:,:3][mask]*shade*alpha+target[mask]*(1-alpha),0,255).astype(np.uint8)
        view[mask]=zz[mask]

def font(size,bold=False):
    return ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans'+('-Bold' if bold else '')+'.ttf',size)

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--client-jar',type=Path,required=True)
    parser.add_argument('--output',type=Path,default=Path(__file__).with_name('fishery_riverfront_native_preview.png'));args=parser.parse_args()
    r=Renderer(args.client_jar)
    for component in scene.assembly(wheel=35)+scene.dockhand_components(step=.5):r.add(component)
    r.environment();image=r.render();draw=ImageDraw.Draw(image)
    draw.text((72,34),'RIVERS AND ROOTS  ·  RIVERFRONT FISHERY',fill='#233c32',font=font(34,True))
    draw.text((74,87),'1.17.0  |  Real fishing skiffs, accessible cargo and a working dockside collector',fill='#54675b',font=font(23))
    draw.line([(74,130),(1826,130)],fill='#bdcabd',width=2)
    draw.text((74,1100),'Nine-slot skiffs  ·  Damageable hulls  ·  A little dockhand who carries the catch home',fill='#233c32',font=font(25,True))
    draw.text((74,1144),'The familiar timber, patinated copper and reed hats; the same relaxed pace on the river.',fill='#54675b',font=font(23))
    draw.text((74,1188),'Actual emitted meshes and textures. Native software projection with illustrative terrain; not an in-game screenshot.',fill='#5c6f63',font=font(19))
    args.output.parent.mkdir(parents=True,exist_ok=True);image.save(args.output);print(args.output)
    r=Renderer(args.client_jar,(1,.22,-.035))
    for component in scene.static_components()[:4]+[scene.station_wheel(35)]+scene.boat_components(0,0):r.add(component)
    r.environment(profile=True);profile=r.render(1900,1120);draw=ImageDraw.Draw(profile)
    draw.text((72,34),'WATERLINE & BANK CONNECTION',fill='#233c32',font=font(34,True))
    draw.text((74,87),'1.17.0  |  Native side view of the central landing and bank building',fill='#54675b',font=font(23))
    draw.line([(74,130),(1826,130)],fill='#bdcabd',width=2)
    draw.text((74,978),'Landing deck: 3.78 pixels above water  ·  Rear step meets the bank floor exactly',fill='#233c32',font=font(25,True))
    draw.text((74,1022),'Piles descend into the water; mooring posts and deck remain visible above it.',fill='#54675b',font=font(23))
    draw.text((74,1066),'Native software projection with illustrative terrain; not an in-game screenshot.',fill='#5c6f63',font=font(19))
    target=args.output.with_name('fishery_waterline_native_profile.png');profile.save(target);print(target)
    palette=Image.new('RGB',(1600,390),'#ebf0e7');draw=ImageDraw.Draw(palette)
    draw.text((48,28),'FISHERY MATERIALS  ·  ORIGINAL 16 × 16 PIXEL TEXTURES',fill='#233c32',font=font(28,True))
    names=[('fishery_weathered_timber','Weathered timber'),('fishery_wet_timber','Wet timber piles'),
           ('fishery_rope','Woven rope'),('fishery_aged_copper','Aged copper'),('fishery_patinated_copper','Patinated copper')]
    for i,(name,label)in enumerate(names):
        x=52+i*312;tile=Image.open(ASSETS/'riversandroots/textures/block'/f'{name}.png').convert('RGB').resize((192,192),Image.Resampling.NEAREST)
        palette.paste(tile,(x,100));draw.text((x,310),label,fill='#233c32',font=font(21,True))
    draw.text((50,356),'Deterministic code-native art. Existing thatch, log atlas and vanilla barrel/froglight references remain in the models.',fill='#5c6f63',font=font(18))
    target=args.output.with_name('fishery_texture_palette.png');palette.save(target);print(target)
if __name__=='__main__':main()
