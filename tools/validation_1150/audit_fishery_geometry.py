#!/usr/bin/env python3
"""Audit emitted native JSON; checks exact face planes, sizes, UV bounds, and model references."""
from pathlib import Path
import json,itertools,collections,hashlib
ROOT=Path(__file__).resolve().parents[2]
MODEL_ROOT=ROOT/'src/main/resources/assets/riversandroots/models/block'
NAMES=['sustainable_fishery','sustainable_fishery_2','sustainable_fishery_3','sustainable_fishery_4','fishery_dock','fishery_scanner','fishery_catch_store','fishery_paddlewheel','fishery_skiff']
AXES={'west':(0,0),'east':(0,1),'down':(1,0),'up':(1,1),'north':(2,0),'south':(2,1)}

def audit(name):
    path=MODEL_ROOT/(name+'.json');raw=path.read_bytes();model=json.loads(raw)
    groups=collections.defaultdict(list);invalid=[];overlaps=[];rotations=[]
    for i,e in enumerate(model['elements']):
        if 'rotation' in e:rotations.append(i);continue
        if any(e['from'][a]>=e['to'][a] for a in range(3)):invalid.append({'element':i,'problem':'nonpositive box'})
        for face,data in e['faces'].items():
            axis,upper=AXES[face];plane=e['to' if upper else 'from'][axis];u,v=[a for a in range(3) if a!=axis]
            groups[(axis,round(plane,7))].append((i,face,[e['from'][u],e['from'][v],e['to'][u],e['to'][v]]))
            if any(not(-1e-6<=n<=16+1e-6) for n in data['uv']):invalid.append({'element':i,'face':face,'problem':'UV outside atlas sprite'})
            if data['texture'].startswith('#') and data['texture'][1:] not in model['textures']:invalid.append({'element':i,'face':face,'problem':'unresolved texture'})
    for key,faces in groups.items():
        for (i,f,a),(j,g,b) in itertools.combinations(faces,2):
            if min(a[2],b[2])-max(a[0],b[0])>1e-7 and min(a[3],b[3])-max(a[1],b[1])>1e-7:
                overlaps.append({'elements':[i,j],'faces':[f,g],'plane':key})
    return {'model':name,'sha256':hashlib.sha256(raw).hexdigest(),'elements':len(model['elements']),
            'invalid':invalid,'coplanar_overlaps':overlaps,'rotated_unchecked':rotations}

if __name__=='__main__':
    results=[audit(name) for name in NAMES]
    out={'release':'1.15.0','test':'Exact emitted axis-aligned native-model geometry',
         'pass':all(not(r['invalid'] or r['coplanar_overlaps'] or r['rotated_unchecked']) for r in results),'models':results,
         'limitation':'Checks native geometry; shader and in-game visual appearance require client inspection.'}
    dest=Path(__file__).with_name('fishery_geometry_audit.json');dest.write_text(json.dumps(out,indent=2)+'\n')
    print(json.dumps({'pass':out['pass'],'models':len(results),'elements':sum(r['elements'] for r in results),'output':str(dest)}))
    raise SystemExit(0 if out['pass'] else 1)
