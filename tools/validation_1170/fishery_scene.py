#!/usr/bin/env python3
"""Shared transforms for native-asset QA of the 1.17 riverfront assembly.

Coordinates are Minecraft model pixels. The core is at (0,0,0), facing north.
These transforms mirror the registered block models and the client renderer;
neither the preview nor the geometry audit imports the art generator.
"""
from dataclasses import dataclass,field
from pathlib import Path
import json,math
import numpy as np

ROOT=Path(__file__).resolve().parents[2]
ASSETS=ROOT/'src/main/resources/assets'
MODEL_ROOT=ASSETS/'riversandroots/models/block'
NAMES=['sustainable_fishery','sustainable_fishery_2','sustainable_fishery_3',
       'sustainable_fishery_4','fishery_landing','fishery_dock','fishery_scanner',
       'fishery_catch_store','fishery_paddlewheel','fishery_skiff','fishery_rod','fishery_bobber',
       'fishery_dockhand_body','fishery_dockhand_arm','fishery_dockhand_leg']
AXES={'west':(0,0),'east':(0,1),'down':(1,0),'up':(1,1),'north':(2,0),'south':(2,1)}
UV_AXES={'west':(2,1,1,-1),'east':(2,1,-1,-1),'north':(0,1,-1,-1),
         'south':(0,1,1,-1),'up':(0,2,1,1),'down':(0,2,1,-1)}
WATER_Y=-16+16*8/9
BOAT_Y=-16+.91*16

def rotation(axis,angle):
    t=math.radians(angle);c,s=math.cos(t),math.sin(t)
    if axis=='x':return np.array([[1,0,0],[0,c,-s],[0,s,c]],float)
    if axis=='y':return np.array([[c,0,s],[0,1,0],[-s,0,c]],float)
    return np.array([[c,-s,0],[s,c,0],[0,0,1]],float)

@dataclass
class Component:
    label:str
    model:str
    offset:tuple=(0,0,0)
    scale:float=1.
    center:tuple=(0,0,0)
    matrix:np.ndarray=field(default_factory=lambda:np.eye(3))

    def point(self,p):
        return self.matrix@((np.asarray(p,float)-np.asarray(self.center))*self.scale)+self.offset

def model(name):
    return json.loads((MODEL_ROOT/(name+'.json')).read_text())

def static_components():
    result=[Component('core','sustainable_fishery'),
            Component('landing','fishery_landing',(0,-16,-16)),
            Component('scanner','fishery_scanner',(0,16,0)),
            Component('store','fishery_catch_store',(0,0,16))]
    for x in (-32,-16,16,32):
        result.append(Component('dock_'+str(x),'fishery_dock',(x,-16,-16)))
    return result

def station_wheel(angle=0):
    return Component('station_wheel','fishery_paddlewheel',(16.8,9.76,8),.75,matrix=rotation('x',angle))

def boat_components(index,x,yaw=0,paddle=0,rod=18,bob=0):
    centre=np.array([x+8,BOAT_Y+bob,-24]);turn=rotation('y',yaw)
    def part(label,name,local,scale,origin=(0,0,0),spin=None):
        return Component('boat_'+str(index)+'_'+label,name,tuple(centre+turn@np.array(local)),
                         scale,origin,turn@(np.eye(3) if spin is None else spin))
    return [part('hull','fishery_skiff',(0,0,0),.60,(8,0,8)),
            part('port_paddle','fishery_paddlewheel',(-4.48,1.28,.56),.45,spin=rotation('x',paddle)),
            part('starboard_paddle','fishery_paddlewheel',(4.48,1.28,.56),.45,spin=rotation('x',paddle)),
            part('rod','fishery_rod',(0,2.72,-2.08),.65,spin=rotation('x',-rod))]

def dockhand_components(x=24,z=-8,y=2.016,yaw=0,step=0,carrying=False):
    centre=np.array([x,y,z]);turn=rotation('y',yaw);scale=.60
    def part(label,name,local,angle=0):
        return Component('dockhand_'+label,name,tuple(centre+turn@(np.array(local)*scale)),
                         scale,matrix=turn@rotation('x',angle))
    result=[part('body','fishery_dockhand_body',(0,0,0))]
    for side in (-1,1):
        result.append(part('arm_'+str(side),'fishery_dockhand_arm',(side*3.35,7.4,0),68 if carrying else side*step*25))
        result.append(part('leg_'+str(side),'fishery_dockhand_leg',(side*1.35,4,0),-side*step*23))
    return result

def facing_components(components,yaw):
    turn=rotation('y',yaw);pivot=np.array([8,0,8])
    return [Component(c.label,c.model,tuple(turn@(np.asarray(c.offset)-pivot)+pivot),
                      c.scale,c.center,turn@c.matrix) for c in components]

def assembly(facing=0,wheel=0,boat_yaw=0):
    result=static_components()+[station_wheel(wheel)]
    for i,x in enumerate((0,-16,-32,16,32)):
        result.extend(boat_components(i,x,boat_yaw))
    return facing_components(result,facing)

def faces(component):
    source=model(component.model)
    for i,e in enumerate(source['elements']):
        if 'rotation' in e:raise ValueError('Native element rotations must be audited explicitly')
        a=np.array(e['from'],float);b=np.array(e['to'],float)
        for face,material in e['faces'].items():
            axis,upper=AXES[face];normal=np.zeros(3);normal[axis]=1 if upper else -1
            u,v,us,vs=UV_AXES[face];vertices=[];uv=[];uvbox=material['uv']
            for cu,cv in ((0,0),(1,0),(1,1),(0,1)):
                vertex=a.copy();vertex[axis]=b[axis] if upper else a[axis]
                vertex[u]=a[u]+cu*(b[u]-a[u]);vertex[v]=a[v]+cv*(b[v]-a[v])
                vertices.append(component.point(vertex))
                tu=cu if us>0 else 1-cu;tv=cv if vs>0 else 1-cv
                for _ in range(material.get('rotation',0)//90):tu,tv=tv,1-tu
                uv.append((uvbox[0]+tu*(uvbox[2]-uvbox[0]),uvbox[1]+tv*(uvbox[3]-uvbox[1])))
            texture=material['texture'];seen=set()
            while texture.startswith('#'):
                if texture in seen:raise ValueError('Circular texture reference')
                seen.add(texture);texture=source['textures'][texture[1:]]
            yield {'component':component.label,'element':i,'name':e.get('name',str(i)),
                   'face':face,'vertices':np.array(vertices),'normal':component.matrix@normal,
                   'uv':np.array(uv),'texture':texture}

def boxes(component):
    seen=set()
    for e in model(component.model)['elements']:
        key=tuple(e['from'])+tuple(e['to'])
        if key in seen:continue
        seen.add(key)
        lo=np.array(e['from'],float);hi=np.array(e['to'],float)
        centre=component.point((lo+hi)/2);half=(hi-lo)*component.scale/2
        reach=np.abs(component.matrix)@half
        yield {'component':component.label,'name':e.get('name',''),'centre':centre,
               'half':half,'axes':component.matrix,'low':centre-reach,'high':centre+reach}
