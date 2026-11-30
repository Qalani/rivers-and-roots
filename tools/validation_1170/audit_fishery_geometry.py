#!/usr/bin/env python3
"""Audit emitted 1.17 meshes individually and in their physical riverfront assembly.

Checks all cardinal facings, opposite/same-facing coplanar patches, inter-part
solid intersections, water/deck height, full wheel rotation and mooring sweeps.
This verifies native geometry, not graphics-driver or in-game shader behavior.
"""
from pathlib import Path
import collections,hashlib,itertools,json,math
import numpy as np
from PIL import Image
import fishery_scene as scene

EPS=1e-7

def area(poly):
    return .5*sum(a[0]*b[1]-b[0]*a[1] for a,b in zip(poly,poly[1:]+poly[:1])) if poly else 0

def intersection_area(left,right):
    subject=[np.asarray(p,float) for p in left];clip=[np.asarray(p,float) for p in right]
    if area(subject)<0:subject.reverse()
    if area(clip)<0:clip.reverse()
    cross=lambda a,b:a[0]*b[1]-a[1]*b[0]
    for a,b in zip(clip,clip[1:]+clip[:1]):
        old=subject;subject=[]
        if not old:return 0
        for p,q in zip(old,old[1:]+old[:1]):
            dp=cross(b-a,p-a);dq=cross(b-a,q-a)
            if dp>=-EPS:subject.append(p)
            if (dp>=-EPS)!=(dq>=-EPS):subject.append(p+(q-p)*(dp/(dp-dq)))
    return abs(area(subject))

def plane_key(face):
    normal=face['normal'].copy()
    for n in normal:
        if abs(n)>EPS:
            if n<0:normal=-normal
            break
    return tuple(round(float(n),7) for n in normal)+(round(float(normal@face['vertices'][0]),7),)

def coplanar(components,across_only=False):
    groups=collections.defaultdict(list);conflicts=[];contacts=[]
    for c in components:
        for f in scene.faces(c):groups[plane_key(f)].append(f)
    for key,group in groups.items():
        axes=[i for i in range(3) if i!=int(np.argmax(np.abs(key[:3])))]
        for a,b in itertools.combinations(group,2):
            if across_only and a['component']==b['component']:continue
            va=a['vertices'][:,axes];vb=b['vertices'][:,axes]
            if np.any(np.minimum(va.max(0),vb.max(0))-np.maximum(va.min(0),vb.min(0))<=EPS):continue
            overlap=intersection_area(va,vb)
            if overlap<=EPS:continue
            entry={'components':[a['component'],b['component']],
                   'elements':[a['element'],b['element']],'plane':key,'area':round(overlap,7)}
            (conflicts if a['normal']@b['normal']>0 else contacts).append(entry)
    return conflicts,contacts

def intersects(a,b):
    axes=[*a['axes'].T,*b['axes'].T]
    axes.extend(np.cross(u,v) for u in a['axes'].T for v in b['axes'].T)
    delta=b['centre']-a['centre']
    for axis in axes:
        length=np.linalg.norm(axis)
        if length<EPS:continue
        axis=axis/length
        reach=np.abs(a['axes'].T@axis)@a['half']+np.abs(b['axes'].T@axis)@b['half']
        if abs(delta@axis)>=reach-EPS:return False
    return True

def solid_intersections(left,right):
    a=list(itertools.chain.from_iterable(scene.boxes(c) for c in left))
    b=list(itertools.chain.from_iterable(scene.boxes(c) for c in right))
    if not a or not b:return []
    alo=np.array([x['low'] for x in a]);ahi=np.array([x['high'] for x in a])
    blo=np.array([x['low'] for x in b]);bhi=np.array([x['high'] for x in b])
    broad=np.all(np.minimum(ahi[:,None],bhi)-np.maximum(alo[:,None],blo)>EPS,axis=2)
    found=[]
    for i,j in zip(*np.where(broad)):
        if a[i]['component']==b[j]['component']:continue
        if intersects(a[i],b[j]):
            found.append({'components':[a[i]['component'],b[j]['component']],
                          'parts':[a[i]['name'],b[j]['name']]})
    return found

def audit_model(name):
    raw=(scene.MODEL_ROOT/(name+'.json')).read_bytes();data=json.loads(raw);invalid=[]
    for i,e in enumerate(data['elements']):
        if 'rotation'in e:invalid.append({'element':i,'problem':'unexpected unchecked native rotation'})
        if any(e['from'][a]>=e['to'][a] for a in range(3)):invalid.append({'element':i,'problem':'nonpositive cuboid'})
        if any(n< -16-EPS or n>32+EPS for n in e['from']+e['to']):invalid.append({'element':i,'problem':'Minecraft model coordinate outside [-16,32]'})
        for face,f in e['faces'].items():
            if any(n< -EPS or n>16+EPS for n in f['uv']):invalid.append({'element':i,'face':face,'problem':'UV outside atlas sprite'})
    component=scene.Component(name,name)
    conflicts,contacts=coplanar([component])
    for f in scene.faces(component):
        namespace,path=f['texture'].split(':',1)
        if namespace!='minecraft' and not(scene.ASSETS/namespace/('textures/'+path+'.png')).is_file():
            invalid.append({'element':f['element'],'problem':'missing texture '+f['texture']})
    return {'model':name,'sha256':hashlib.sha256(raw).hexdigest(),'elements':len(data['elements']),
            'invalid':invalid,'coplanar_conflicts':conflicts,'internal_opposed_faces':contacts}

def main():
    models=[audit_model(n) for n in scene.NAMES]
    basemodel=scene.model('sustainable_fishery')
    same_legacy=all(scene.model('sustainable_fishery_'+str(tier))==basemodel for tier in (2,3,4))
    static=scene.static_components();assemblies=[]
    permitted={frozenset(('core','scanner')),frozenset(('core','store')),frozenset(('core','landing'))}
    for a,b in itertools.combinations(static,2):
        if a.model in ('fishery_landing','fishery_dock') and b.model in ('fishery_landing','fishery_dock'):
            permitted.add(frozenset((a.label,b.label)))
    for name,yaw in [('north',0),('east',-90),('south',180),('west',90)]:
        components=scene.facing_components(static,yaw);conflicts,contacts=coplanar(components,True)
        unexpected=[c for c in contacts if frozenset(c['components'])not in permitted]
        solids=[]
        for a,b in itertools.combinations(components,2):solids.extend(solid_intersections([a],[b]))
        assemblies.append({'facing':name,'exposed_coplanar_conflicts':conflicts,
                           'unexpected_opposed_faces':unexpected,'sealed_attachment_contacts':len(contacts),
                           'positive_volume_intersections':solids})
    wheel_failures=[];wheel_face_failures=[];paddle_failures=[]
    for angle in range(0,360,5):
        wheel=scene.station_wheel(angle)
        collisions=solid_intersections([wheel],static)
        if collisions:wheel_failures.append({'angle':angle,'intersections':collisions})
        conflicts,contacts=coplanar(static+[wheel],True)
        exposed=[c for c in conflicts if 'station_wheel'in c['components']]
        if exposed:wheel_face_failures.append({'angle':angle,'conflicts':exposed})
        boat=scene.boat_components(0,0,paddle=angle)
        collisions=solid_intersections([boat[0]],boat[1:3])
        if collisions:paddle_failures.append({'angle':angle,'intersections':collisions})
    # An enclosing horizontal disk proves every possible yaw/bob combination
    # clears both the dock front and adjacent boats, not only sampled angles.
    radius=0.
    for angle in range(0,360,5):
        for c in scene.boat_components(0,0,paddle=angle):
            for b in scene.boxes(c):
                for x,z in itertools.product((b['low'][0],b['high'][0]),(b['low'][2],b['high'][2])):
                    radius=max(radius,math.hypot(x-8,z+24))
    # The circular paddle sweep is bounded analytically between angle samples.
    paddle_model=scene.model('fishery_paddlewheel')
    paddle_radius=max(math.hypot(y,z) for e in paddle_model['elements']
                      for y,z in itertools.product((e['from'][1],e['to'][1]),(e['from'][2],e['to'][2])))
    radius=max(radius,math.hypot(4.48+1.4*.45,.56+paddle_radius*.45))
    all_components=scene.assembly(wheel=35)
    full_conflicts,full_contacts=coplanar(all_components,True)
    unexpected_full_contacts=[c for c in full_contacts if frozenset(c['components'])not in permitted]
    deck_heights={}
    for name in ('fishery_landing','fishery_dock'):
        values={round(e['to'][1],7) for e in scene.model(name)['elements'] if e.get('name','').startswith('raised_deck_')}
        deck_heights[name]=sorted(values)
    deck_above_water=all(v==[18]for v in deck_heights.values())
    transition=[e for e in scene.model('fishery_landing')['elements'] if e.get('name','').startswith('bank_transition_step_')]
    step_top=max(e['to'][1]for e in transition)-16
    core_deck=max(e['to'][1]for e in basemodel['elements']if e.get('name','').startswith('deck_'))
    textures=[]
    for path in sorted((scene.ASSETS/'riversandroots/textures/block').glob('fishery_*.png')):
        with Image.open(path)as im:dimensions=list(im.size);opaque=im.convert('RGBA').getextrema()[3]==(255,255)
        textures.append({'file':path.name,'size':dimensions,'opaque':opaque,'sha256':hashlib.sha256(path.read_bytes()).hexdigest()})
    passed=(same_legacy and all(not(r['invalid']or r['coplanar_conflicts']or r['internal_opposed_faces'])for r in models)
            and all(not(r['exposed_coplanar_conflicts']or r['unexpected_opposed_faces']or r['positive_volume_intersections'])for r in assemblies)
            and not(wheel_failures or wheel_face_failures or paddle_failures or full_conflicts or unexpected_full_contacts)
            and radius<8 and deck_above_water and abs(step_top-core_deck)<EPS
            and len(textures)==5 and all(t['size']==[16,16]and t['opaque']for t in textures))
    output={'release':'1.17.0','pass':passed,'models':models,'identical_legacy_core_geometry':same_legacy,
            'assemblies':assemblies,'full_rendered_assembly':{'parts':len(all_components),
            'coplanar_conflicts':full_conflicts,'unexpected_opposed_faces':unexpected_full_contacts},
            'wheel_rotation':{'angles':72,'degrees_per_sample':5,'station_solid_intersections':wheel_failures,
                              'station_coplanar_conflicts':wheel_face_failures,'boat_hull_intersections':paddle_failures},
            'mooring_full_yaw_sweep':{'enclosing_radius_pixels':round(radius,6),
                                     'minimum_dock_front_gap_pixels':round(8-radius,6),
                                     'minimum_neighbour_boat_gap_pixels':round(16-2*radius,6),
                                     'rod_angle_degrees':18,'all_yaw_angles_covered':True},
            'water_alignment':{'dock_water_surface_pixels':16*8/9,'deck_top_pixels':deck_heights,
                               'deck_freeboard_pixels':18-16*8/9,'landing_step_core_relative_top':step_top,
                               'core_deck_top':core_deck,'deck_above_water':deck_above_water},
            'textures':textures,
            'limitation':'Native geometry and exact renderer transforms only. Transparent water, graphics drivers and in-game shader appearance still require live client inspection. The fishing rod intentionally seats inside its hull mount.'}
    dest=Path(__file__).with_name('fishery_geometry_audit.json');dest.write_text(json.dumps(output,indent=2)+'\n')
    print(json.dumps({'pass':passed,'models':len(models),'elements':sum(r['elements']for r in models),
                      'facings':len(assemblies),'output':str(dest)}))
    raise SystemExit(0 if passed else 1)

if __name__=='__main__':main()
