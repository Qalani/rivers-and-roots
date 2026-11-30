#!/usr/bin/env python3
"""Orthographic software QA of the emitted native fishery model assembly.

Uses the real local mod textures and vanilla textures from the requested client JAR.
This is a native-model projection, not a screenshot or an in-game rendering claim.
"""
from pathlib import Path
import argparse,io,json,zipfile
import numpy as np
from PIL import Image,ImageDraw,ImageFont
ROOT=Path(__file__).resolve().parents[2]
ASSETS=ROOT/'src/main/resources/assets'
AXES={'west':(0,0),'east':(0,1),'down':(1,0),'up':(1,1),'north':(2,0),'south':(2,1)}
UV_AXES={'west':(2,1,1,-1),'east':(2,1,-1,-1),'north':(0,1,-1,-1),'south':(0,1,1,-1),'up':(0,2,1,1),'down':(0,2,1,-1)}

class Renderer:
    def __init__(self,jar):
        self.archive=zipfile.ZipFile(jar);self.textures={};self.faces=[]
        self.direction=np.array([.71,.59,-1.]);self.direction/=np.linalg.norm(self.direction)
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
    def add(self,name,offset=(0,0,0),scale=1.,center=(0,0,0)):
        model=json.loads((ASSETS/'riversandroots/models/block'/f'{name}.json').read_text())
        for element in model['elements']:
            if 'rotation' in element:raise ValueError('Rotated element unsupported by this exact assembly renderer')
            a=np.array(element['from'],float);b=np.array(element['to'],float)
            for face,material in element['faces'].items():
                axis,upper=AXES[face];normal=np.zeros(3);normal[axis]=1 if upper else -1
                if normal@self.direction<=0:continue
                u,v,us,vs=UV_AXES[face]
                vertices=[];uv=[];uvbox=material['uv']
                for cu,cv in [(0,0),(1,0),(1,1),(0,1)]:
                    vertex=a.copy();vertex[axis]=b[axis] if upper else a[axis]
                    vertex[u]=a[u]+cu*(b[u]-a[u]);vertex[v]=a[v]+cv*(b[v]-a[v])
                    vertices.append((vertex-np.array(center))*scale+np.array(offset))
                    tu=cu if us>0 else 1-cu;tv=cv if vs>0 else 1-cv
                    for _ in range(material.get('rotation',0)//90):tu,tv=tv,1-tu
                    uv.append([uvbox[0]+tu*(uvbox[2]-uvbox[0]),uvbox[1]+tv*(uvbox[3]-uvbox[1])])
                name=material['texture']
                while name.startswith('#'):name=model['textures'][name[1:]]
                shade=.56+.44*max(0,float(normal@self.sun))
                self.faces.append((np.array(vertices),np.array(uv),self.texture(name),shade))
    def render(self,width=1800,height=1120):
        vertices=np.concatenate([f[0] for f in self.faces]);screen=np.stack([vertices@self.right,-vertices@self.up],axis=1)
        low=screen.min(axis=0);high=screen.max(axis=0)
        self.zoom=min((width-220)/(high[0]-low[0]),(height-300)/(high[1]-low[1]))
        self.shift=np.array([width*.5,155+(height-300)*.5])-self.zoom*(low+high)/2
        self.rgb=np.empty((height,width,3),np.uint8);self.rgb[:]=[235,240,231]
        self.depth=np.full((height,width),-np.inf)
        for verts,uv,texture,shade in self.faces:
            points=np.stack([verts@self.right,-verts@self.up],axis=1)*self.zoom+self.shift
            z=verts@self.direction
            self.triangle(points[[0,1,2]],z[[0,1,2]],uv[[0,1,2]],texture,shade)
            self.triangle(points[[0,2,3]],z[[0,2,3]],uv[[0,2,3]],texture,shade)
        return Image.fromarray(self.rgb)
    def triangle(self,p,z,uv,texture,shade):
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
        target=self.rgb[y0:y1+1,x0:x1+1];target[mask]=np.clip(texels[:,:,:3][mask]*shade,0,255).astype(np.uint8);view[mask]=zz[mask]

def font(size,bold=False):
    return ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans'+('-Bold' if bold else '')+'.ttf',size)

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--client-jar',type=Path,required=True);parser.add_argument('--output',type=Path,default=Path(__file__).with_name('fishery_assembly_native_preview.png'));args=parser.parse_args()
    r=Renderer(args.client_jar);r.add('sustainable_fishery')
    for x in [-32,-16,16,32]:
        r.add('fishery_dock',(x,0,0));r.add('fishery_skiff',(x+8,4.48,6.08),.60,(8,0,8))
    r.add('fishery_scanner',(0,16,0));r.add('fishery_catch_store',(0,0,16))
    r.add('fishery_paddlewheel',(16.8,9.76,8),.75)
    r.add('fishery_skiff',(8,4.48,2.24),.23,(8,0,8))
    image=r.render();draw=ImageDraw.Draw(image)
    draw.text((72,34),'RIVERS AND ROOTS  ·  MODULAR FISHERY',fill='#233c32',font=font(34,True))
    draw.text((74,87),'Native model projection  |  Four dock wings + scanner canopy + rear catch store',fill='#54675b',font=font(23))
    draw.line([(74,130),(1726,130)],fill='#bdcabd',width=2)
    draw.text((74,1010),'Full assembly: 5 blocks wide  ·  2 blocks deep  ·  scanner above the core',fill='#233c32',font=font(25,True))
    draw.text((74,1050),'Actual emitted meshes and texture assets. Software geometry QA; not an in-game screenshot.',fill='#5c6f63',font=font(20))
    args.output.parent.mkdir(parents=True,exist_ok=True);image.save(args.output);print(args.output)
if __name__=='__main__':main()
