#!/usr/bin/env python3
"""1.16 riverfront fishery meshes and original, deterministic pixel textures.

The landing and four optional wings stand in water, one block below/in front
of the bank building. Every axis-aligned surface is clipped against the solid
union before export. Recipes, registration, translations and tags belong to
the gameplay source and are deliberately not rewritten by this art generator.
"""
from pathlib import Path
import json,copy,random,hashlib
from PIL import Image,ImageDraw
import sustainable_fishery_assets as base

FACES={'west':(0,0),'east':(0,1),'down':(1,0),'up':(1,1),'north':(2,0),'south':(2,1)}

def subtract(rect,cover):
    a,b,c,d=rect;x,y,z,w=cover
    l=max(a,x);r=min(c,z);lo=max(b,y);hi=min(d,w)
    if r-l<1e-7 or hi-lo<1e-7:return [rect]
    out=[]
    for part in [(a,b,l,d),(r,b,c,d),(l,b,r,lo),(l,hi,r,d)]:
        if part[2]-part[0]>1e-7 and part[3]-part[1]>1e-7:out.append(part)
    return out

def shell(pieces):
    out=[]
    for i,p in enumerate(pieces):
        if 'rotation' in p:
            out.append(p);continue
        for face,(axis,upper) in FACES.items():
            if face not in p['faces']:continue
            plane=p['to' if upper else 'from'][axis]
            uvaxes={0:(2,1),1:(0,2),2:(0,1)}[axis]
            u,v=uvaxes
            patches=[(p['from'][u],p['from'][v],p['to'][u],p['to'][v])]
            for j,q in enumerate(pieces):
                if i==j or 'rotation' in q:continue
                qlo,qhi=q['from'][axis],q['to'][axis]
                # Strict outside intersection, or exact duplicate surface owned by earlier part.
                covers=(qlo<=plane+1e-7 and qhi>plane+1e-7) if upper else (qlo<plane-1e-7 and qhi>=plane-1e-7)
                duplicate=j<i and abs((qhi if upper else qlo)-plane)<1e-7
                if not(covers or duplicate):continue
                cut=(q['from'][u],q['from'][v],q['to'][u],q['to'][v])
                patches=[r for patch in patches for r in subtract(patch,cut)]
                if not patches:break
            for n,(a,b,c,d) in enumerate(patches):
                item=copy.deepcopy(p)
                item['name']=p['name']+'_'+face+'_'+str(n)
                item['from'][u]=a;item['from'][v]=b;item['to'][u]=c;item['to'][v]=d
                # Use proportional sub-rectangles so cuts never stretch the original texture.
                f=copy.deepcopy(p['faces'][face]);old=f['uv'];du=max(1e-7,p['to'][u]-p['from'][u]);dv=max(1e-7,p['to'][v]-p['from'][v])
                f['uv']=[old[0]+(a-p['from'][u])/du*(old[2]-old[0]),old[1]+(b-p['from'][v])/dv*(old[3]-old[1]),old[0]+(c-p['from'][u])/du*(old[2]-old[0]),old[1]+(d-p['from'][v])/dv*(old[3]-old[1])]
                item['faces']={face:f};out.append(item)
    return out

B=base.box

def textures():
    """Draw original 16-pixel sprites; no vanilla image pixels are embedded."""
    destination=base.ASSETS/'textures/block'
    destination.mkdir(parents=True,exist_ok=True)
    rng=random.Random(1160)
    palette={
        'fishery_weathered_timber':((123,104,72),(154,132,92),(92,83,60)),
        'fishery_wet_timber':((63,73,53),(83,89,63),(42,57,45)),
    }
    paths=[]
    for name,(mid,light,dark) in palette.items():
        image=Image.new('RGB',(16,16),mid);draw=ImageDraw.Draw(image)
        for y in range(16):
            for x in range(16):
                variation=rng.choice([-7,-3,0,2,5])
                image.putpixel((x,y),tuple(max(0,min(255,c+variation)) for c in mid))
        for y in (0,5,10,15):
            draw.line((0,y,15,y),fill=dark)
            if y<15:draw.line((1,y+1,14,y+1),fill=light)
        for x,y,length in [(1,3,7),(9,4,5),(2,8,4),(8,7,7),(0,13,6),(9,12,5)]:
            draw.line((x,y,x+length,y),fill=dark)
        for x,y in [(3,2),(12,7),(6,12)]:
            draw.point((x,y),fill=light);draw.point((x+1,y),fill=dark)
        path=destination/(name+'.png');image.save(path);paths.append(path)
    rope=Image.new('RGB',(16,16),(134,125,79));draw=ImageDraw.Draw(rope)
    for y in range(16):
        for x in range(16):
            phase=(x+2*y)%6
            rope.putpixel((x,y),[(102,101,65),(126,120,74),(166,151,100),
                                  (188,169,115),(147,136,87),(116,111,68)][phase])
    path=destination/'fishery_rope.png';rope.save(path);paths.append(path)
    copper=Image.new('RGB',(16,16),(147,96,62));draw=ImageDraw.Draw(copper)
    for y in range(16):
        for x in range(16):
            noise=rng.randrange(-10,11)
            copper.putpixel((x,y),(147+noise,96+noise,62+noise))
    draw.rectangle((0,0,15,15),outline=(88,73,53));draw.line((1,1,14,1),fill=(190,139,88))
    for x,y in [(1,1),(11,2),(2,12),(12,11),(9,7)]:
        draw.rectangle((x,y,x+2,y+2),fill=(70,113,91));draw.point((x+1,y),fill=(99,141,109))
    path=destination/'fishery_aged_copper.png';copper.save(path);paths.append(path)
    patina=Image.new('RGB',(16,16),(73,113,91));draw=ImageDraw.Draw(patina)
    for y in range(16):
        for x in range(16):
            noise=rng.randrange(-9,10)
            patina.putpixel((x,y),(73+noise,113+noise,91+noise))
    draw.rectangle((0,0,15,15),outline=(45,77,64));draw.line((1,1,14,1),fill=(113,147,111))
    for x,y in [(2,2),(12,2),(2,12),(12,12)]:
        draw.rectangle((x,y,x+1,y+1),fill=(161,111,69))
    path=destination/'fishery_patinated_copper.png';patina.save(path);paths.append(path)
    base.TEXTURES.update({
        'wood':'riversandroots:block/fishery_weathered_timber',
        'dark':'riversandroots:block/fishery_wet_timber',
        'binding':'riversandroots:block/fishery_rope',
        'copper':'riversandroots:block/fishery_aged_copper',
        'patina':'riversandroots:block/fishery_patinated_copper',
        'particle':'riversandroots:block/fishery_weathered_timber',
    })
    return [{'file':p.name,'sha256':hashlib.sha256(p.read_bytes()).hexdigest()} for p in paths]

def platform(prefix=''):
    parts=[]
    for z in range(0,16,4):parts.append(B(prefix+'deck_'+str(z),[0,1,z],[16,3,z+3.8],'wood'))
    parts += [B(prefix+'left_support',[1,0,0],[3,1,16],'dark'),B(prefix+'right_support',[13,0,0],[15,1,16],'dark')]
    return parts

def core():
    parts=platform()
    parts += [B('catch_barrel',[3.5,3,3.5],[12.5,12.9,12.5],'barrel',face_materials={'up':'end','down':'end'}),
              B('hatch_handle',[7,12.9,6.5],[9,13.7,9.5],'copper')]
    for x in (1,13):
        for z in (1,13):
            parts += [B('upright_'+str((x,z)),[x,3,z],[x+2,16,z+2],'wood'),
                      B('binding_'+str((x,z)),[x-.12,6,z-.12],[x+2.12,7,z+2.12],'binding')]
    parts += [B('front_crossbeam',[3,14,1],[13,16,3],'wood'),B('rear_crossbeam',[3,14,13],[13,16,15],'wood'),
              # The moving wheel's nearest hub face is at X16.05. Leave a
              # sub-pixel bearing gap so two separate models cannot z-fight.
              B('flywheel_axle',[12.5,9,7.25],[16,10.5,8.75],'copper'),
              B('woven_entry_threshold',[3.1,3,.2],[12.9,3.28,1.2],'binding'),
              B('status_frame',[6.25,14.1,.45],[9.75,15.7,1],'copper'),
              B('status_lens',[6.75,14.4,.2],[9.25,15.4,.45],'glow')]
    return parts

def dock(landing=False):
    """Deck top18/16, above water14.22/16; native front points toward -Z."""
    parts=[]
    for z in (0,4,8,12):
        parts.append(B('raised_deck_'+str(z),[0,15.4,z],[16,18,z+3.8],'wood'))
    for z in (1,13):
        parts.append(B('underdeck_crossbeam_'+str(z),[.5,13.1,z],[15.5,15.4,z+2],'dark'))
        for x in (1,13):
            parts.append(B('submerged_pile_'+str((x,z)),[x,0,z],[x+2,15.4,z+2],'dark'))
    for x in (1,13):
        parts += [B('mooring_post_'+str(x),[x,15.4,1],[x+2,23,3],'wood'),
                  B('rope_ring_'+str(x),[x-.15,19.7,.85],[x+2.15,20.5,3.15],'binding'),
                  B('copper_post_cap_'+str(x),[x-.2,22.5,.8],[x+2.2,23.2,3.2],'copper')]
    # The shallow stepped rope sags between the two mooring posts, keeping
    # every native element axis-aligned and clear of neighbouring modules.
    parts += [B('port_rope',[3,20.05,1.7],[6,20.65,2.3],'binding'),
              B('rope_sag',[5.6,19.65,1.7],[10.4,20.25,2.3],'binding'),
              B('starboard_rope',[10,20.05,1.7],[13,20.65,2.3],'binding'),
              B('woven_front_fender',[3.2,14.1,.12],[12.8,15.4,1.15],'binding')]
    if landing:
        # Landing base is one block below the core: top19 meets core top3.
        parts += [B('bank_transition_step',[3.2,18,11.8],[12.8,19,16],'wood'),
                  B('step_rope_trim',[3.2,18.05,11.7],[12.8,18.7,12.05],'binding'),
                  B('landing_copper_plate',[6,18,6],[10,18.32,8.7],'patina')]
    else:
        parts.append(B('dock_copper_cleat',[6.5,18,12.4],[9.5,18.7,14.2],'copper'))
    return parts

def scanner():
    parts=[]
    for x in (1,13):
        for z in (1,13):parts.append(B('canopy_post_'+str((x,z)),[x,0,z],[x+2,7,z+2],'wood'))
    # Stepped thatch is a continuous roof; clipping removes all shared seams.
    for x in range(0,16,2):
        height=8+min(x,14-x)*.38
        parts.append(B('thatch_sheaf_'+str(x),[x,7,0],[x+2,height+2,16],'reed'))
    parts += [B('ridge_binding',[7,11,0],[9,12.5,16],'binding'),
              B('sensor_housing',[5.5,3.6,5.5],[10.5,6.8,10.5],'patina'),
              B('sensor_lens',[6.6,4.3,5.05],[9.4,6.1,5.5],'glow'),
              B('sensor_copper_rim',[6.1,3.9,5.3],[9.9,6.5,5.7],'copper'),
              B('hanging_sensor_stem',[7.4,6.8,7.4],[8.6,8,8.6],'copper')]
    return parts

def store():
    parts=platform('store_')
    parts += [B('wicker_catch_basket',[1,3,1],[15,12.5,15],'binding'),B('basket_lid',[.7,12.5,.7],[15.3,13.5,15.3],'reed')]
    for x in (1,13):parts.append(B('wooden_band_'+str(x),[x,3,.75],[x+2,13.7,15.25],'wood'))
    parts += [B('brass_latch',[7,10.5,.45],[9,13.5,.85],'copper'),B('store_handle',[6.5,13.5,6.5],[9.5,14.5,9.5],'copper')]
    return parts

def wheel():
    parts=[B('hub',[-1,-1.5,-1.5],[1,1.5,1.5],'copper')]
    for y,z,name in [(1,0,'top'),(-1,0,'bottom'),(0,1,'rear'),(0,-1,'front')]:
        if y:
            lo,hi=sorted([y*1.5,y*4.0]);parts.append(B(name+'_spoke',[-.55,lo,-.65],[.55,hi,.65],'wood'))
        else:
            lo,hi=sorted([z*1.5,z*4.0]);parts.append(B(name+'_spoke',[-.55,-.65,lo],[.55,.65,hi],'wood'))
        parts.append(B(name+'_paddle',[-1.4,y*4-1,z*4-1],[1.4,y*4+1,z*4+1],'patina'))
    return parts

def registered(name,parts):
    base.export(name,shell(parts))
    base.write(base.ASSETS/f'blockstates/{name}.json',{'variants':{'facing='+f:{'model':'riversandroots:block/'+name,'y':r} for f,r in [('north',0),('east',90),('south',180),('west',270)]}})
    base.write(base.ASSETS/f'models/item/{name}.json',{'parent':'riversandroots:block/'+name})
    base.write(base.DATA/f'riversandroots/loot_table/blocks/{name}.json',{'type':'minecraft:block','pools':[{'rolls':1,'entries':[{'type':'minecraft:item','name':'riversandroots:'+name}],'conditions':[{'condition':'minecraft:survives_explosion'}]}]})

def main():
    texture_files=textures()
    # Saved worlds retain their IDs; all four now depict the same bank core.
    for tier in range(1,5):registered('sustainable_fishery'+('' if tier==1 else '_'+str(tier)),core())
    registered('fishery_landing',dock(landing=True));registered('fishery_dock',dock())
    registered('fishery_scanner',scanner());registered('fishery_catch_store',store())
    base.export('fishery_paddlewheel',shell(wheel()))
    base.export('fishery_skiff',shell(base.skiff()))
    base.export('fishery_rod',shell([B('bamboo_rod',[-.5,0,-.5],[.5,12,.5],'binding'),
                                    B('rod_ferrule',[-.7,.5,-.7],[.7,2,.7],'copper')]))
    base.export('fishery_bobber',shell([B('cork_float',[-.8,-.5,-.8],[.8,.5,.8],'binding'),
                                       B('copper_float_tip',[-.5,.5,-.5],[.5,1.1,.5],'copper')]))
    base.write(base.ART/'provenance.json',{
        'release':'1.16.0','native_models':12,
        'palette':'Weathered river timber, darker wet piles, woven rope, thatch, aged and patinated copper',
        'textures':texture_files,'texture_method':'Original deterministic 16x16 pixel art drawn by this generator',
        'axis_aligned_surfaces':'Solid-union clipping removes internal and coplanar overlapping faces',
        'layout_model_pixels':{'core':[0,0,0],'landing':[0,-16,-16],
                               'docks':[[-32,-16,-16],[-16,-16,-16],[16,-16,-16],[32,-16,-16]],
                               'scanner':[0,16,0],'catch_store':[0,0,16]},
        'water_height_in_dock':16*8/9,'deck_top_in_dock':18,'landing_step_top':19,
        'legacy_core_models_identical':True,'vanilla_texture_pixels_embedded':False,
        'source_log_atlas_changed':False})
    import fishery_content_assets
    fishery_content_assets.main()
    print('Generated 1.16.0 riverfront fishery meshes, five original textures, block assets and editable models.')

if __name__=='__main__':main()
