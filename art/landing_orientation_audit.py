#!/usr/bin/env python3
"""Audit and visualize exact native landing geometry; no game textures are edited.

The PNG is a technical projection of model faces with simplified material
colours. It is not an in-game screenshot and is not used as a Minecraft asset.
"""
from pathlib import Path
import hashlib
import json
import math
import zipfile

import matplotlib
matplotlib.use('Agg')
import matplotlib.pyplot as plt
from matplotlib.patches import Polygon
from riverkeeper_building_assets import FACES, shell
from river_delivery_assets import landing, model, LANDING_TEXTURES
from transport_network_preview import COLORS

ROOT=Path(__file__).resolve().parents[1]
BASELINE=ROOT.parents[1]/'output/Rivers-and-Roots-1.27.0-Fabric-1.21.1/source/rivers-and-roots'
ASSETS=ROOT/'src/main/resources/assets/riversandroots'
ART=ROOT/'art/landing_orientation'
MODEL=ASSETS/'models/block/delivery_landing.json'

def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
def write(path,value):path.parent.mkdir(parents=True,exist_ok=True);path.write_text(json.dumps(value,indent=2)+'\n')

def audit():
    current=json.loads(MODEL.read_text());expected=model(shell(landing()),textures=LANDING_TEXTURES)
    assert current==expected,'Native model differs from its reproducible source'
    state_path=ASSETS/'blockstates/delivery_landing.json';states=json.loads(state_path.read_text())['variants']
    expected_states={f'facing={d}':{'model':'riversandroots:block/delivery_landing','y':n*90}
                     for n,d in enumerate(('north','east','south','west'))}
    assert states==expected_states
    assert json.loads((ASSETS/'models/item/delivery_landing.json').read_text())['parent']=='riversandroots:block/delivery_landing'
    vanilla=None
    for path in (ROOT.parents[1]/'tooling/gradle-home').rglob('*client*.jar'):
        try:
            archive=zipfile.ZipFile(path)
            if 'assets/minecraft/textures/block/cut_copper.png' in archive.namelist():vanilla=archive;break
            archive.close()
        except zipfile.BadZipFile:pass
    assert vanilla is not None,'Pinned client assets are required for reference validation'
    names=set(vanilla.namelist());planes={}
    for e in current['elements']:
        assert all(-16<=e['from'][i]<e['to'][i]<=32 for i in range(3)),e['name']
        for face,data in e['faces'].items():
            assert all(0<=v<=16 for v in data['uv']),(e['name'],'UV')
            material=current['textures'][data['texture'][1:]];namespace,path=material.split(':',1)
            assert ((ASSETS/'textures'/f'{path}.png').is_file() if namespace=='riversandroots'
                    else f'assets/{namespace}/textures/{path}.png' in names),material
            axis,upper,u,v,_,_=FACES[face];plane=e['to' if upper else 'from'][axis]
            rect=(e['from'][u],e['from'][v],e['to'][u],e['to'][v]);key=(face,round(plane,7))
            for old in planes.get(key,[]):
                overlap=(min(rect[2],old[2])-max(rect[0],old[0]),min(rect[3],old[3])-max(rect[1],old[1]))
                assert overlap[0]<=1e-7 or overlap[1]<=1e-7,(e['name'],'overlapping exposed faces')
            planes.setdefault(key,[]).append(rect)
    vanilla.close()
    elements={e['name']:e for e in landing()}
    tip,shaft=elements['copper_arrow_tip'],elements['copper_arrow_shaft']
    assert tip['to'][2]<shaft['from'][2] and tip['from'][0]>=shaft['from'][0] and tip['to'][0]<=shaft['to'][0]
    assert max(e['to'][1] for e in landing() if 'arrow_' in e['name'])<=18.08
    original=(BASELINE/'src/main/java/dev/riversandroots/fishery/RiverDeliveryLandingBlock.java').read_text()
    changed=(ROOT/'src/main/java/dev/riversandroots/fishery/RiverDeliveryLandingBlock.java').read_text()
    def shape(text):return text.split('private static final VoxelShape SHAPE=',1)[1].split(';',1)[0]
    assert shape(original)==shape(changed),'The new visual direction must not change worker collision'
    textures=list((ASSETS/'textures').rglob('*.png'))
    for path in textures:assert path.read_bytes()==(BASELINE/path.relative_to(ROOT)).read_bytes(),'Existing raster changed: '+str(path)
    record={'release':'1.28.0','model':str(MODEL.relative_to(ROOT)),'sha256':sha(MODEL),
            'elements':len(current['elements']),'explicit_uvs_valid':True,'materials_resolve':True,
            'overlapping_coplanar_faces':0,'native_generator_matches':True,'model_front':'north / negative Z',
            'blockstate_rotations':expected_states,'deck_collision_unchanged':True,'direction_marker_raise_pixels':.08,
            'unchanged_raster_assets':len(textures),'new_raster_assets':0,
            'preview_limit':'Technical geometry/material projection, not an in-game screenshot; simplified material colours.'}
    ART.mkdir(parents=True,exist_ok=True);write(ART/'resource-audit.json',record)
    legacy=ROOT/'art/river_deliveries/resource-audit.json';older=json.loads(legacy.read_text())
    older[str(MODEL.relative_to(ROOT))]={'elements':len(current['elements']),
            'bounds':[[min(e['from'][i] for e in current['elements']) for i in range(3)],
                      [max(e['to'][i] for e in current['elements']) for i in range(3)]],
            'explicit_uvs_valid':True,'materials_resolve':True,'sha256':sha(MODEL),'release':'1.28.0'}
    write(legacy,older)
    write(ART/'provenance.json',{'release':'1.28.0','authoring':'Original native cuboids and UV/material references',
        'generator':'art/river_delivery_assets.py --landing-only','audit_and_preview':'art/landing_orientation_audit.py',
        'license':'MIT','new_raster_assets':[],'vanilla_texture_pixels_embedded':False,
        'design':'Teal north-facing open berth, copper arrow and front caps, dark rear plank and post caps.',
        'preserved':'Worker centre-to-front lane, collision shape, saved FACING semantics, item model and cardinal rotations.'})
    return record

def project(point,top):
    x,y,z=point
    return (x,-z) if top else (x,y)

def draw(ax,data,top):
    faces=[]
    for e in data['elements']:
        lo,hi=e['from'],e['to']
        corners={'up':[(lo[0],hi[1],lo[2]),(hi[0],hi[1],lo[2]),(hi[0],hi[1],hi[2]),(lo[0],hi[1],hi[2])],
            'north':[(lo[0],lo[1],lo[2]),(hi[0],lo[1],lo[2]),(hi[0],hi[1],lo[2]),(lo[0],hi[1],lo[2])],
            'west':[(lo[0],lo[1],hi[2]),(lo[0],lo[1],lo[2]),(lo[0],hi[1],lo[2]),(lo[0],hi[1],hi[2])]}
        for face,points in corners.items():
            if face not in e['faces'] or (top and face!='up') or (not top and face!='north'):continue
            rgb=COLORS[data['textures'][e['faces'][face]['texture'][1:]]]
            factor={'up':1.1,'north':.9,'west':.7}[face]
            colour=tuple(min(1,c/255*factor) for c in rgb)
            depth=sum(p[1] if top else -p[2] for p in points)/4
            faces.append((depth,[project(p,top) for p in points],colour))
    for _,points,colour in sorted(faces,key=lambda f:f[0]):ax.add_patch(Polygon(points,closed=True,facecolor=colour,edgecolor='none'))
    ax.autoscale_view();ax.set_aspect('equal');ax.axis('off');ax.margins(.15)

def preview():
    current=json.loads(MODEL.read_text());previous=json.loads((BASELINE/MODEL.relative_to(ROOT)).read_text())
    fig,axes=plt.subplots(1,3,figsize=(15,6),facecolor='#f4f2e6')
    for ax in axes:ax.set_facecolor('#f4f2e6')
    draw(axes[0],previous,True);axes[0].set_title('1.27 — nearly symmetric',fontsize=15,color='#254b43',pad=22)
    draw(axes[1],current,True);axes[1].set_title('1.28 — arrow points to the river',fontsize=15,color='#254b43',pad=22)
    axes[1].annotate('RIVER / SKIFF BERTH',xy=(8,.3),xytext=(8,3),ha='center',fontsize=10,color='#176f72',arrowprops={'arrowstyle':'->','color':'#176f72'})
    axes[1].text(8,-18,'DARK REAR / CARGO STORE',ha='center',fontsize=10,color='#5b4536')
    draw(axes[2],current,False);axes[2].set_title('River-facing side',fontsize=15,color='#254b43',pad=22)
    axes[2].plot([-.7,16.7],[16,16],linestyle='--',linewidth=1.1,color='#176f72')
    axes[2].text(8,-2,'TEAL LIP AND COPPER POST CAPS',ha='center',fontsize=10,color='#176f72')
    fig.suptitle('Delivery Landing • native orientation review',fontsize=21,fontweight='bold',color='#254b43',y=.97)
    fig.text(.5,.04,'Exact model geometry with simplified material colours; not an in-game screenshot. Existing texture files and worker collision remain unchanged.',ha='center',fontsize=10,color='#52695c')
    fig.subplots_adjust(left=.025,right=.975,bottom=.15,top=.78,wspace=.18)
    fig.savefig(ART/'orientation-preview.png',dpi=140,facecolor=fig.get_facecolor());plt.close(fig)

if __name__=='__main__':
    result=audit();preview();print(json.dumps(result,indent=2))
