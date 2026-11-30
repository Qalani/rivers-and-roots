#!/usr/bin/env python3
"""Fit mud to the supplied timber undersides and partition its physical lodge cells.

The user model's 42 transformed original pieces remain byte-for-byte identical
as quad data. A retained legacy mesh is used only until a loaded site can expand.
"""
from __future__ import annotations
import copy
import json
import math
from pathlib import Path
import beaver_lodge_importer as base

GRID_X=(-16.,-12.,-8.,-4.,0.,1.,4.,8.,12.,15.,16.,20.,24.,28.,32.)
GRID_Z=(-16.,-12.,-8.,-4.,0.,4.,8.,12.,15.,16.,20.,24.,28.,32.)
THICKNESS=.8

def vertical_hit(x,z,quads):
    hits=[]
    for face in quads:
        p=face['vertices']
        for a,b,c in ((p[0],p[1],p[2]),(p[0],p[2],p[3])):
            denominator=(b[2]-c[2])*(a[0]-c[0])+(c[0]-b[0])*(a[2]-c[2])
            if abs(denominator)<1e-9:continue
            u=((b[2]-c[2])*(x-c[0])+(c[0]-b[0])*(z-c[2]))/denominator
            v=((c[2]-a[2])*(x-c[0])+(a[0]-c[0])*(z-c[2]))/denominator
            w=1-u-v
            if min(u,v,w)>=-1e-7:
                y=u*a[1]+v*b[1]+w*c[1]
                if y>=.5:hits.append(y)
    return min(hits) if hits else None

def triangle(name,a,b,c):
    points=[base.rounded(p) for p in (a,b,c)]
    edge1=[b[i]-a[i] for i in range(3)];edge2=[c[i]-a[i] for i in range(3)]
    normal=base.cross(edge1,edge2);length=math.sqrt(base.dot(normal,normal))
    if length<1e-8:raise ValueError('Degenerate fitted lining triangle '+name)
    normal=base.rounded(v/length for v in normal)
    uv=[[0.,0.],[min(16.,math.dist(a,b)),0.],[min(16.,math.dist(a,c)),min(16.,length/max(math.dist(a,b),.001))]]
    quad={'vertices':points+[points[2]],'normal':normal,'uv':base.rounded_uv(uv+[uv[2]]),
          'material':'mud','shade':True,'role':'mud_lining','element_name':name,
          'panel_face':'surface','editable_vertex_keys':['a','b','c']}
    return {'name':name,'vertices':dict(zip(('a','b','c'),points)),'quads':[quad]}

def contour_panels(source_quads):
    sampled={(x,z):vertical_hit(x,z,source_quads) for x in GRID_X for z in GRID_Z}
    known=[(x,z,h) for (x,z),h in sampled.items() if h is not None]
    heights=[]
    for x in GRID_X:
        row=[]
        for z in GRID_Z:
            raw=sampled[x,z]
            if raw is None:
                near=sorted(known,key=lambda p:(p[0]-x)**2+(p[1]-z)**2)[:4]
                weights=[1/max(.1,(px-x)**2+(pz-z)**2) for px,pz,h in near]
                raw=sum(p[2]*w for p,w in zip(near,weights))/sum(weights)
            h=max(1.12,raw-.07)
            portal=1<=x<=15 and z<=15
            if x in (GRID_X[0],GRID_X[-1]) or z==GRID_Z[-1] or z==GRID_Z[0] and not portal:h=1.12
            if portal:h=max(13.15,h)
            row.append(round(h,9))
        heights.append(row)
    panels=[]
    for ix,(x0,x1) in enumerate(zip(GRID_X,GRID_X[1:])):
        for iz,(z0,z1) in enumerate(zip(GRID_Z,GRID_Z[1:])):
            bottom=[(x0,heights[ix][iz],z0),(x0,heights[ix][iz+1],z1),
                    (x1,heights[ix+1][iz+1],z1),(x1,heights[ix+1][iz],z0)]
            top=[(x,y+THICKNESS,z) for x,y,z in bottom]
            for side,points,reverse in [('outer',top,False),('inner',bottom,True)]:
                for n,(a,b,c) in enumerate(((0,1,2),(0,2,3))):
                    if reverse:b,c=c,b
                    panels.append(triangle(f'fitted_{side}_{ix}_{iz}_{n}',points[a],points[b],points[c]))
            # Only exposed perimeter edges are capped; internal joints share vertices.
            edges=[]
            if ix==0:edges.append((0,1))
            if ix==len(GRID_X)-2:edges.append((2,3))
            if iz==0:edges.append((3,0))
            if iz==len(GRID_Z)-2:edges.append((1,2))
            for n,(a,b) in enumerate(edges):
                panels.append(triangle(f'fitted_rim_{ix}_{iz}_{n}_0',bottom[a],top[a],top[b]))
                panels.append(triangle(f'fitted_rim_{ix}_{iz}_{n}_1',bottom[a],top[b],bottom[b]))
    return panels,{'kind':'source_fitted_multiblock_mud_shell','solid_core':False,'physical_horizontal_bounds':[-16,32],
                   'floor_height':1,'roof_x':GRID_X,'roof_z':GRID_Z,'roof_heights':heights,
                   'shell_thickness':THICKNESS,'fit_method':'lowest vertical intersection with the preserved source timber and mud; bounded interpolation across seams',
                   'source_surface_inset':.07,'collision_cell_size':16,'maximum_part_count':18}

def generate():
    legacy_manifest=base.generate_legacy()
    legacy=json.loads(base.MESH_PATH.read_text())
    base.write(base.ASSETS/'models/block/beaver_lodge_legacy_mesh.json',legacy)
    source=json.loads((base.REFERENCE/'beaver-lodge.json').read_text())
    source_project=json.loads((base.REFERENCE/'beaver-lodge-source.bbmodel').read_text())
    source_cubes=[base.source_cube(element,i) for i,element in enumerate(source['elements'])]
    source_quads=[quad for cube in source_cubes for quad in base.quads_for_cube(cube)]
    panels,contour=contour_panels(source_quads)
    floors=[]
    for x in range(-1,2):
        for z in range(-1,2):
            cube=base.mud_cube(f'fitted_floor_{x}_{z}',(x*16,0,z*16),((x+1)*16,1,(z+1)*16))
            if x>-1:cube['faces'].pop('west')
            if x<1:cube['faces'].pop('east')
            if z>-1:cube['faces'].pop('north')
            if z<1:cube['faces'].pop('south')
            floors.append(cube)
    mesh=copy.deepcopy(legacy)
    mesh['quads']=source_quads+[q for cube in floors for q in base.quads_for_cube(cube)]
    mesh['quads'] += [{k:v for k,v in q.items() if k!='editable_vertex_keys'} for panel in panels for q in panel['quads']]
    mesh['interior_geometry']=contour
    mesh['lining_elements']=[cube['name'] for cube in floors]+[panel['name'] for panel in panels]
    points=[point for quad in mesh['quads'] for point in quad['vertices']]
    mesh['bounds']={'from':[min(p[i] for p in points) for i in range(3)],'to':[max(p[i] for p in points) for i in range(3)]}
    base.write(base.MESH_PATH,mesh)
    wrapper=json.loads((base.ASSETS/'models/block/beaver_lodge.json').read_text())
    base.write(base.ASSETS/'models/block/beaver_lodge_legacy.json',wrapper)
    base.write(base.ASSETS/'models/block/beaver_lodge_part.json',{'parent':'minecraft:block/block','textures':{'particle':'minecraft:block/mud'},'elements':[]})
    variants={}
    for facing,angle in [('north',0),('east',90),('south',180),('west',270)]:
        for assembled in (False,True):
            for part in range(18):
                model='beaver_lodge_part' if part else 'beaver_lodge' if assembled else 'beaver_lodge_legacy'
                variants[f'assembled={str(assembled).lower()},facing={facing},part={part}']={'model':'riversandroots:block/'+model,'y':angle}
    base.write(base.ASSETS/'blockstates/beaver_lodge.json',{'variants':variants})
    project=base.editable_project(source_cubes+floors,panels,source_project)
    for name in ('beaver_lodge','beaver_lodge_alt1'):
        editable=copy.deepcopy(project);editable['name']=name;base.write(base.ART/f'{name}.bbmodel',editable)
    manifest={**legacy_manifest,'added_lining_elements':len(floors)+len(panels),'added_mud_filling_elements':0,
              'total_elements':len(source_cubes)+len(floors)+len(panels),'total_quads':len(mesh['quads']),
              'bounds':mesh['bounds'],'interior_geometry':contour,'legacy_fallback_mesh':'assets/riversandroots/models/block/beaver_lodge_legacy_mesh.json',
              'source_quads_identical_to_legacy':source_quads==[q for q in legacy['quads'] if q['role']=='source'],
              'central_vertical_liner_removed':True,'lodge_block_id_preserved':True,'blockstate_variants':len(variants)}
    assert manifest['source_quads_identical_to_legacy']
    base.write(base.ART/'lodge-import-provenance.json',manifest)
    return manifest

if __name__=='__main__':
    result=generate()
    print(json.dumps({k:result[k] for k in ['original_elements','total_quads','central_vertical_liner_removed','source_quads_identical_to_legacy','blockstate_variants']},indent=2))
