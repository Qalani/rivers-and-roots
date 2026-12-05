#!/usr/bin/env python3
"""Rebuild the matching Blockbench project, pixel texture, Java mesh, and previews.

Run with Python 3, Pillow, and NumPy. The model and texture come from art/heron_design.py, which writes
heron-geometry.json and heron-texture.png; run that first after editing the design. This generator uses
Blockbench's Modded Entity axis convention (X/Y flipped; Z unchanged).
"""
import base64
import io
import json
import math
import random
import shutil
import uuid
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
ART = ROOT / "art"
NS = uuid.UUID("85f1ea1d-0b7d-498f-914b-e3eeef1aff78")

def uid(name):
    return str(uuid.uuid5(NS, name))

# Grey heron geometry read from art/heron.bbmodel, with its texture, by
# art/heron_design.py. Empty joints carry the animations; shapes hang from them.
SOURCE = json.loads((ART / "heron-geometry.json").read_text())
SOURCE_TEXTURE = ART / SOURCE['texture']['path']
TEXTURE_SIZE = tuple(SOURCE['texture']['size'])
ADULT_SCALE = SOURCE['adult_scale']
EYELIDS = SOURCE['eyelids']
BEAK_CATCH = tuple(SOURCE['beak_catch'])
JOINTS = {j['name']: j for j in SOURCE['joints']}
HIP_Y = JOINTS['hip_left']['pivot'][1]

# name, parent, Java pivot, rotation (radians), cubes (name, offset, size, UV, colour)
def make_bones():
    # Joints, with pivots relative to their parent joint, then the shapes hanging from them.
    absolute_joints = {j['name']: tuple(j['pivot']) for j in SOURCE['joints']}
    bones = [(j['name'], j['parent'],
              tuple(a-b for a,b in zip(j['pivot'], absolute_joints[j['parent']])) if j['parent'] else (0,0,0),
              (0,0,0), []) for j in SOURCE['joints']]
    assert [b[0] for b in bones[:1]]==['stance']
    for shape in SOURCE['shapes']:
        if shape['parent']:
            parent=shape['parent'];pivot=shape['pivot']
        else:
            parent=shape['joint']
            pivot=tuple(x-y for x,y in zip(shape['pivot'],absolute_joints[parent]))
        cubes=[(c['name'],tuple(c['offset']),tuple(c['size']),tuple(c['uv']),(180,190,196)) for c in shape['cubes']]
        bones.append((shape['name'],parent,tuple(pivot),tuple(shape['rotation']),cubes))
    # Tiny lids sample one pale texel; the pose scales them over the eye to blink.
    for name,x in [('eyelid_left',EYELIDS['x']+.015),('eyelid_right',-EYELIDS['x']-.015-EYELIDS['size'][0])]:
        bones.append((name,'cranium',tuple(EYELIDS['pivot']),(0,0,0),[
            (name,(x,0,0),tuple(EYELIDS['size']),tuple(EYELIDS['uvs'][name]),(227,229,230))]))
    return bones

BONES = make_bones()

def contact_points():
    # The toe and hind-toe corners expressed in the hip joint's frame, following
    # the bent shin, tarsus and toe joints. The shin pivots on the hip itself.
    by_name={b['name']:b for b in SOURCE['shapes']}
    def pivot(b):  # relative to the parent shape, or to the joint for a shape hanging from one
        if b['parent']:return b['pivot']
        return [x-y for x,y in zip(b['pivot'],JOINTS[b['joint']]['pivot'])]
    assert all(abs(v)<1e-6 for v in pivot(by_name['shin_left'])), 'the shin turns about the hip joint'
    result=set()
    for name in ('toes_left','hind_toe_left'):
        cube=by_name[name]['cubes'][0]
        for dy in (0,1):
            for dz in (0,1):
                y=cube['offset'][1]+dy*cube['size'][1]
                z=cube['offset'][2]+dz*cube['size'][2]
                current=name
                while current:
                    b=by_name[current];a=b['rotation'][0]
                    y,z=y*math.cos(a)-z*math.sin(a),y*math.sin(a)+z*math.cos(a)
                    y+=pivot(b)[1];z+=pivot(b)[2]
                    current=b['parent']
                result.add((y,z))
    return sorted(result)

FOOT_CONTACT_POINTS=contact_points()
FOOT_REST_Y=max(y for y,z in FOOT_CONTACT_POINTS)
# Place the model so a planted foot rests exactly on the ground (model y 24).
ADULT_OFFSET_Y=24-ADULT_SCALE*(HIP_Y+FOOT_REST_Y)
BONES[0]=('stance',None,(0,ADULT_OFFSET_Y,0),(0,0,0),[])
FOOT_GROUND_Y=ADULT_OFFSET_Y+ADULT_SCALE*(HIP_Y+FOOT_REST_Y)
WING_REST_PITCH,WING_REST_YAW,WING_REST_ROLL=next(b for b in BONES if b[0]=='inner_wing_left')[3]
EYELID_OPEN_Z=EYELIDS['closed_length']/EYELIDS['size'][2]
EYELID_CLOSE_Y=EYELIDS['closed_height']/EYELIDS['size'][1]-1

FOOT_LOCAL_POINTS = [(kind,cube['offset'][1]+dy*cube['size'][1],cube['offset'][2]+dz*cube['size'][2])
    for kind,name in enumerate(('toes_left','hind_toe_left'))
    for cube in [next(b for b in SOURCE['shapes'] if b['name']==name)['cubes'][0]]
    for dy in (0,1) for dz in (0,1)]

def contact_y(out,leg):
    side='left' if leg=='hip_left' else 'right'
    highest=-1e9
    for kind,y,z in FOOT_LOCAL_POINTS:
        foot=('toes_' if kind==0 else 'hind_toe_')+side
        for part in (foot,'tarsus_'+side,'shin_'+side,leg):
            bone=BONES[INDEX[part]];angle=bone[3][0]+out[INDEX[part]][0]
            y,z=y*math.cos(angle)-z*math.sin(angle),y*math.sin(angle)+z*math.cos(angle)
            if part!=leg:
                y+=bone[2][1]+out[INDEX[part]][4]
                z+=bone[2][2]+out[INDEX[part]][5]
        highest=max(highest,y)
    return highest

# Pose deltas below are shared by the runtime Java calculator and every preview.
# Channels: pitch, yaw, roll (radians), x/y/z (model units), scale x/y/z (offsets from 1).
CHANNELS = ['pitch', 'yaw', 'roll', 'x', 'y', 'z', 'sx', 'sy', 'sz']
INDEX = {b[0]: i for i, b in enumerate(BONES)}
PHASES = {'IDLE': 0, 'SCANNING': 1, 'STRIKING': 2, 'RECOVERING': 3,
          'PREENING': 4, 'STRETCHING': 5, 'SHAKING': 6,
          'TAKEOFF': 7, 'FLYING': 8, 'LANDING': 9, 'RESTING': 10,
          'SLEEPING': 11, 'SHELTERING': 12, 'FEEDING': 13, 'BUILDING': 14,
          'WATCHING': 15, 'BILL_WIPING': 16}
DURATIONS = {'SCAN_TICKS': 56, 'STRIKE_TICKS': 14, 'RECOVERY_TICKS': 24,
             'PREEN_TICKS': 64, 'STRETCH_TICKS': 56, 'SHAKE_TICKS': 24,
             'TAKEOFF_TICKS': 20, 'FLIGHT_CYCLE_TICKS': 24, 'LANDING_TICKS': 20,
             'REST_CYCLE_TICKS': 160, 'FEED_TICKS': 40, 'BUILD_TICKS': 60,
             'WATCH_TICKS': 60, 'BILL_WIPE_TICKS': 44}

def keys(*values): return list(values)
def track(bone, channel, *points, sided=False):
    return (bone, channel, sided, list(points))

IDLE = [
    track('trunk', 'y', (0,0), (.25,-.17), (.5,0), (.75,-.17), (1,0)),
    track('trunk', 'x', (0,0), (.20,.22), (.48,0), (.73,-.22), (1,0)),
    track('trunk', 'roll', (0,0), (.20,-.018), (.48,0), (.73,.018), (1,0)),
    track('neck_root', 'pitch', (0,0), (.21,-.055), (.45,.035), (.70,-.045), (1,0)),
    track('neck_root', 'yaw', (0,0), (.18,.09), (.36,.09), (.58,-.10), (.78,-.10), (1,0)),
    track('atlas', 'yaw', (0,0), (.18,.22), (.36,.22), (.58,-.24), (.78,-.24), (1,0)),
    track('atlas', 'pitch', (0,0), (.18,-.06), (.36,.045), (.58,-.04), (.78,.065), (1,0)),
    track('atlas', 'roll', (0,0), (.23,.045), (.40,0), (.65,-.04), (.83,0), (1,0)),
    track('shoulder_left', 'roll', (0,0), (.25,-.022), (.5,0), (.75,-.022), (1,0)),
    track('shoulder_right', 'roll', (0,0), (.25,.022), (.5,0), (.75,.022), (1,0)),
    track('rump', 'pitch', (0,0), (.25,-.025), (.5,0), (.75,-.025), (1,0)),
    # A small occasional toe/foot adjustment, with no root translation or jump.
    track('hip_left', 'pitch', (0,0), (.29,0), (.33,-.10), (.38,-.10), (.43,0), (1,0)),
    track('hip_left', 'y', (0,0), (.29,0), (.33,-.75), (.38,-.75), (.43,0), (1,0)),
    track('hip_right', 'pitch', (0,0), (.76,0), (.80,-.10), (.85,-.10), (.90,0), (1,0)),
    track('hip_right', 'y', (0,0), (.76,0), (.80,-.75), (.85,-.75), (.90,0), (1,0)),
]
BLINK = [(0,0), (.20,0), (.215,1), (.235,0), (.67,0), (.685,1), (.705,0), (1,0)]
GAIT_PITCH = [(0,-.34),(.25,0),(.50,.34),(.68,.10),(.84,-.36),(1,-.34)]
GAIT_LIFT = [(0,0),(.50,0),(.65,2.45),(.80,2.02),(.94,.24),(1,0)]
GAIT_SHIN = [(0,0),(.50,0),(.68,-.43),(.82,-.42),(.95,-.06),(1,0)]
GAIT_TARSUS = [(0,0),(.50,0),(.68,1.21),(.82,1.07),(.95,.14),(1,0)]
GAIT_SWING = [(0,0),(.50,0),(.60,1),(.90,1),(1,0)]
GAIT_TOE = [(0,0),(.50,0),(.68,-.34),(.82,-.41),(1,0)]
# Two head hold/advance cycles per stride. Neck articulation keeps the bill level.
HEAD_STEP = [(0,.20),(.10,.14),(.32,-.13),(.36,-.13),(.47,.20),(.50,.20),
             (.60,.14),(.82,-.13),(.86,-.13),(.97,.20),(1,.20)]
GAIT_BODY = [
    track('trunk','y',(0,0),(.25,-.16),(.5,0),(.75,-.16),(1,0)),
    track('trunk','x',(0,0),(.25,-.18),(.5,0),(.75,.18),(1,0)),
    track('trunk','roll',(0,0),(.25,.025),(.5,0),(.75,-.025),(1,0)),
    track('neck_root','pitch',*HEAD_STEP),
    track('neck_kink','pitch',*((t,-v*.65) for t,v in HEAD_STEP)),
    track('atlas','pitch',*((t,-v*.35) for t,v in HEAD_STEP)),
    track('neck_root','z',*((t,-v*1.4) for t,v in HEAD_STEP)),
    track('rump','pitch',(0,0),(.25,.035),(.5,0),(.75,.035),(1,0)),
]
SCAN = [
    track('neck_root','pitch',(0,0),(.28,.28),(1,.28)),
    track('neck_kink','pitch',(0,0),(.28,-.20),(1,-.20)),
    track('atlas','pitch',(0,0),(.28,.30),(1,.30)),
    track('atlas','yaw',(0,0),(.24,-.16),(.60,.16),(.88,0),(1,0)),
    track('trunk','pitch',(0,0),(.28,.025),(1,.025)),
]
STRIKE = [
    # The whole neck straightens into a forward thrust; the bill stabs about 60 degrees down.
    track('neck_root','pitch',(0,.28),(.38,2.0),(.60,2.0),(1,1.5)),
    track('neck_kink','pitch',(0,-.20),(.38,-1.15),(.60,-1.15),(1,-.85)),
    track('atlas','pitch',(0,.30),(.38,-.25),(.60,-.25),(1,-.10)),
    track('trunk','pitch',(0,.025),(.38,.13),(.60,.13),(1,.08)),
    track('trunk','y',(0,0),(.38,.75),(.60,.75),(1,.45)),
    track('neck_root','z',(0,0),(.38,-2.0),(.60,-2.0),(1,-1.2)),
]
RECOVER_STRIKE = [
    track('neck_root','pitch',(0,1.5),(.45,.62),(.78,.08),(1,0)),
    track('neck_kink','pitch',(0,-.85),(.45,-.38),(.78,-.05),(1,0)),
    track('atlas','pitch',(0,-.10),(.26,-.05),(.52,-.48),(.72,-.10),(.88,.08),(1,0)),
    track('bill_lower','pitch',(0,0),(.38,.10),(.68,.12),(.85,0),(1,0)),
    track('trunk','pitch',(0,.08),(.45,.035),(1,0)),
    track('trunk','y',(0,.45),(.45,.18),(1,0)),
    track('neck_root','z',(0,-1.2),(.45,-.45),(1,0)),
]
RECOVER_SCAN = [track(b,c,(0,points[-1][1]),(1,0),sided=side)
                for b,c,side,points in SCAN if points[-1][1] != 0]
PREEN = [
    track('trunk','x',(0,0),(.20,-.30),(.78,-.30),(1,0),sided=True),
    track('trunk','roll',(0,0),(.20,-.035),(.78,-.035),(1,0),sided=True),
    # Turn back over the selected shoulder. At a grooming stroke's peak the
    # beak tip meets that wing, rather than floating in front of the neck.
    track('neck_root','yaw',(0,0),(.28,-2.3307439),(.80,-2.3307439),(1,0),sided=True),
    track('neck_root','pitch',(0,0),(.28,.3325729),(.80,.3325729),(1,0)),
    track('neck_kink','pitch',(0,0),(.28,0),(.80,0),(1,0)),
    track('atlas','pitch',(0,0),(.28,.58),(.38,.6716038),(.47,.56),(.56,.6716038),(.65,.58),(.74,.6716038),(.82,.58),(1,0)),
    track('shoulder_left','roll',(0,0),(.25,-.32),(.80,-.32),(1,0)),
    track('shoulder_right','roll',(0,0),(.25,.12),(.80,.12),(1,0)),
    track('rump','yaw',(0,0),(.25,-.08),(.80,-.08),(1,0),sided=True),
]
STRETCH = [
    track('shoulder_left','roll',(0,0),(.28,-1.15),(.68,-1.15),(1,0)),
    track('shoulder_right','roll',(0,0),(.32,1.15),(.72,1.15),(1,0)),
    track('shoulder_left','yaw',(0,0),(.32,.19),(.70,.19),(1,0)),
    track('shoulder_right','yaw',(0,0),(.32,-.19),(.70,-.19),(1,0)),
    track('shoulder_left','pitch',(0,0),(.32,-.13),(.70,-.13),(1,0)),
    track('shoulder_right','pitch',(0,0),(.32,-.13),(.70,-.13),(1,0)),
    track('neck_root','pitch',(0,0),(.32,-.18),(.70,-.18),(1,0)),
    track('neck_kink','pitch',(0,0),(.32,.22),(.70,.22),(1,0)),
    track('atlas','pitch',(0,0),(.32,-.04),(.70,-.04),(1,0)),
    track('rump','pitch',(0,0),(.32,.20),(.70,.20),(1,0)),
    track('rump','y',(0,0),(.32,-.12),(.70,-.12),(1,0)),
    track('trunk','pitch',(0,0),(.32,-.03),(.70,-.03),(1,0)),
]
SHAKE = [
    track('trunk','roll',(0,0),(.18,.09),(.34,-.09),(.50,.075),(.66,-.06),(.80,.03),(1,0)),
    track('neck_root','roll',(0,0),(.18,-.10),(.34,.10),(.50,-.08),(.66,.06),(.80,-.03),(1,0)),
    track('atlas','yaw',(0,0),(.18,.20),(.34,-.20),(.50,.17),(.66,-.12),(.80,.06),(1,0)),
    track('shoulder_left','roll',(0,0),(.18,-.38),(.34,-.12),(.50,-.32),(.66,-.10),(.80,-.18),(1,0)),
    # Primaries flutter at the wrists as the plumage settles.
    track('outer_wing_left','roll',(0,0),(.18,.20),(.34,-.10),(.50,.18),(.66,-.08),(.80,.10),(1,0)),
    track('outer_wing_right','roll',(0,0),(.18,-.20),(.34,.10),(.50,-.18),(.66,.08),(.80,-.10),(1,0)),
    track('shoulder_right','roll',(0,0),(.18,.12),(.34,.38),(.50,.10),(.66,.32),(.80,.10),(1,0)),
    track('rump','yaw',(0,0),(.18,-.22),(.34,.22),(.50,-.18),(.66,.12),(.80,-.06),(1,0)),
    track('rump','pitch',(0,0),(.18,.12),(.34,-.10),(.50,.08),(.66,-.06),(.80,.03),(1,0)),
]

# Deltas on the rest pose: joints and shapes turn, the cuboids themselves never change.
FLIGHT_STANCE = [
    track('trunk','pitch',(0,.70),(1,.70)),
    track('neck_root','pitch',(0,-1.0),(1,-1.0)),
    track('neck_kink','pitch',(0,.45),(1,.45)),
    track('atlas','pitch',(0,-.15),(1,-.15)),
    track('rump','pitch',(0,.45),(1,.45)),
    # Legs straight out behind, leaving the body under the rump: the hock opens until shank and shin line up.
    track('hip_left','pitch',(0,1.30),(1,1.30)),
    track('hip_right','pitch',(0,1.30),(1,1.30)),
    track('hip_left','y',(0,-1.0),(1,-1.0)),
    track('hip_right','y',(0,-1.0),(1,-1.0)),
    track('tarsus_left','pitch',(0,.50),(1,.50)),
    track('tarsus_right','pitch',(0,.50),(1,.50)),
]
FLAP = [(0,-1.45),(.20,-2.20),(.48,-.85),(.72,-1.42),(1,-1.45)]
# A phase-locked power stroke: brisk downstroke, recovery and another stroke.
# Six ticks per beat keeps takeoff energetic even if the shared cruise clock
# happens to be in its long glide interval when this bird leaves the bank.
TAKEOFF_FLAP = [(0,-2.35),(.17,-2.60),(.50,-.24),(.66,-.42),(1,-2.35)]
TAKEOFF_CROUCH = [(0,0),(.10,.9),(.23,0),(1,0)]
# Touchdown comes about halfway through landing (HeronEntity brakes the descent to match); the legs give
# under the bird's weight as it arrives.
LANDING_CROUCH = [(0,0),(.46,0),(.56,.8),(.84,0),(1,0)]
# Reaching for the ground (deltas on the standing pose): the neck stretches forward and up, the body tilts
# up past standing, the tail spreads down as a brake and the legs swing forward under it. Take-off uses the
# same neck: it leads the bird off the ground before folding back into flight's S.
REACH = {'NECK_ROOT':.90,'NECK_KINK':-.60,'ATLAS':-.30,'TRUNK':-.15,'RUMP':.20,'LEG':-.45,'DANGLE':.30}
FLIGHT_TRUNK_PITCH = next(ks[0][1] for b,c,_,ks in FLIGHT_STANCE if (b,c)==('trunk','pitch'))
# Airborne toes close and point back along the shanks (front toes, hind toe).
TOE_TRAIL = (-1.30, 1.40)
# The foot a resting heron tucks up curls its toes in under it (front toes, hind toe).
REST_TOE_CURL = (1.0, -.5)
FEED = [
    track('trunk','pitch',(0,0),(.28,.08),(.72,.08),(1,0)),
    track('neck_root','pitch',(0,0),(.28,.65),(.45,.55),(.62,.68),(.80,.35),(1,0)),
    track('neck_kink','pitch',(0,0),(.28,.10),(.72,.10),(1,0)),
    track('atlas','pitch',(0,0),(.28,.56),(.45,.68),(.62,.52),(.80,.20),(1,0)),
    track('bill_lower','pitch',(0,0),(.24,.12),(.64,.12),(.82,0),(1,0)),
]
BUILD = [
    track('trunk','pitch',(0,0),(.18,.06),(.82,.06),(1,0)),
    track('neck_root','pitch',(0,0),(.22,.62),(.36,.28),(.52,.66),(.66,.28),(.80,.62),(1,0)),
    track('atlas','pitch',(0,0),(.22,.40),(.36,.12),(.52,.42),(.66,.12),(.80,.40),(1,0)),
    track('bill_lower','pitch',(0,0),(.20,.10),(.30,0),(.48,.10),(.58,0),(.76,.10),(1,0)),
]
WATCH = [
    track('neck_root','pitch',(0,0),(.22,-.14),(.72,-.14),(1,0)),
    track('neck_root','y',(0,0),(.22,-.35),(.72,-.35),(1,0)),
    track('neck_kink','pitch',(0,0),(.22,-.04),(.72,-.04),(1,0)),
    track('atlas','pitch',(0,0),(.22,.18),(.72,.18),(1,0)),
    track('neck_root','yaw',(0,0),(.25,.16),(.42,.16),(.63,-.13),(.78,-.13),(1,0),sided=True),
    track('atlas','yaw',(0,0),(.25,.55),(.42,.55),(.63,-.48),(.78,-.48),(1,0),sided=True),
    track('atlas','roll',(0,0),(.28,.16),(.42,.16),(.65,-.12),(.78,-.12),(1,0),sided=True),
    track('rump','pitch',(0,0),(.35,.06),(.65,-.03),(1,0)),
]
BILL_WIPE = [
    track('trunk','pitch',(0,0),(.20,.035),(.80,.035),(1,0)),
    track('neck_root','pitch',(0,0),(.24,.48),(.78,.48),(1,0)),
    track('neck_root','yaw',(0,0),(.24,.64),(.36,.36),(.48,.68),(.60,.36),(.74,.62),(1,0),sided=True),
    track('atlas','pitch',(0,0),(.24,.38),(.78,.38),(1,0)),
    track('atlas','roll',(0,0),(.24,.22),(.78,.22),(1,0),sided=True),
    track('atlas','yaw',(0,0),(.24,.16),(.36,-.1),(.48,.16),(.60,-.1),(.74,.12),(1,0),sided=True),
]

CLIPS = {'IDLE_POSE': IDLE, 'GAIT_BODY': GAIT_BODY, 'SCAN': SCAN, 'STRIKE': STRIKE,
         'RECOVER_STRIKE': RECOVER_STRIKE, 'RECOVER_SCAN': RECOVER_SCAN,
         'PREEN': PREEN, 'STRETCH': STRETCH, 'SHAKE': SHAKE,
         'FLIGHT_STANCE': FLIGHT_STANCE, 'FEED': FEED, 'BUILD': BUILD,
         'WATCH': WATCH, 'BILL_WIPE': BILL_WIPE}


def add(a,b): return tuple(x+y for x,y in zip(a,b))
def f(x):
    s=f'{float(x):.7f}'.rstrip('0').rstrip('.')
    return s+('.0F' if '.' not in s else 'F')
def uv_size(value):
    """Whole-pixel box-UV size of a cuboid edge (the painted texture's layout)."""
    return max(1,math.ceil(value-1e-6))
def const(name):
    return name.upper()
def clamp(x,a=0,b=1): return max(a,min(b,x))
def smooth(x):
    x=clamp(x);return x*x*(3-2*x)
def sample(progress, points):
    progress=clamp(progress)
    for (ta,va),(tb,vb) in zip(points,points[1:]):
        if progress<=tb:
            q=smooth((progress-ta)/(tb-ta));return va+(vb-va)*q
    return points[-1][1]
def apply(out,tracks,progress,weight=1,side=1):
    for bone,channel,sided,points in tracks:
        out[INDEX[bone]][CHANNELS.index(channel)]+=sample(progress,points)*weight*(side if sided else 1)
def action_weight(phase,p):
    if phase==1:return smooth(p/.28)
    if phase==2:return 1
    if phase==3:return 1-smooth(p)
    if phase in (4,5,6,13,14,15,16):return smooth(p/.20)*(1-smooth((p-.80)/.20))
    if phase==7:return smooth(p/.25)
    if phase==8:return 1
    if phase==9:return 1-smooth((p-.50)/.45)
    if phase in (10,11,12):return smooth(p/.125)
    return 0

PHASE_DURATIONS={1:56,2:14,3:24,4:64,5:56,6:24,7:20,8:24,9:20,10:160,11:160,12:160,13:40,14:60,15:60,16:44}

def wing_roll(phase,phase_ticks,time_ticks,seed,p):
    """Wing elevation about the shoulder in flight; more negative is higher. ``p`` is the phase progress."""
    cycle=(time_ticks+(seed%997))%160/160
    glide=smooth((cycle-.45)/.10)*(1-smooth((cycle-.86)/.14))
    flap=sample((time_ticks+(seed%997))%24/24,FLAP)
    level=-math.pi/2
    roll=level+(flap-level)*(1-glide)
    if phase==7:
        power=sample(max(0,phase_ticks-2)%6/6,TAKEOFF_FLAP)
        handoff=smooth((p-.80)/.20)
        roll=power+(roll-power)*handoff
    if phase==9:
        # Quick braking strokes from wings raised, ending raised at touchdown, where they stay as they fold.
        brake=level-.72*math.cos(min(phase_ticks,10)*math.pi*2/5)
        roll+=(brake-roll)*smooth(p/.10)
    return roll

# Wrist flex in flight: rates are wing rising speeds in radians per tick.
# Blockbench X +22.5 degrees on each tail fan plate (keyframes use -180/pi on pitch).
TAIL_FLIGHT_FOLD = -math.radians(22.5)
HAND = {'FOLD_RATE':.15,'FLICK_RATE':.25,'STILL_RATE':.06,'GLIDE_BOW':.16,
        'FOLD_DROOP':.45,'FLICK_LIFT':.22,'FOLD_SWEEP':.55}

def flex_wing_hands(out,rising,air):
    """Fold back and droop on the upstroke, flick the tips up after a downstroke, bow in a glide."""
    fold=smooth(rising/HAND['FOLD_RATE']);flick=smooth(-rising/HAND['FLICK_RATE'])
    bow=HAND['GLIDE_BOW']*(1-smooth(abs(rising)/HAND['STILL_RATE']))
    droop=(HAND['FOLD_DROOP']*fold-HAND['FLICK_LIFT']*flick+bow)*air
    sweep=HAND['FOLD_SWEEP']*fold*air
    out[INDEX['outer_wing_left']][2]+=droop;out[INDEX['outer_wing_right']][2]-=droop
    out[INDEX['outer_wing_left']][0]+=sweep;out[INDEX['outer_wing_right']][0]+=sweep

# Sleep: neck folded back into the shoulder feathers and the head laid along the flank with the bill pointing
# back, tucked under that side's wing; the wing rolls out a little and stands slightly off the body to cover it.
# Tuned against the cuboids (art/README.md, "Sleeping tuck"): no head volume inside the wing, at most ~15% of the
# head nestled into the flank on the side the wing hides, and the bill almost wholly under the wing.
# Yaw, roll and the wing terms mirror per bird.
SLEEP={'NECK_ROOT_PITCH':-1.28,'NECK_ROOT_YAW':1.06,'NECK_KINK_PITCH':-1.51,'NECK_KINK_YAW':-.15,
       'ATLAS_PITCH':-.75,'ATLAS_YAW':1.05,'ATLAS_ROLL':.21,'WING_ROLL':-.35,'WING_OUT':1.5}

def airborne_stance(out,phase,p,air):
    """Body, neck, tail and legs off the ground; returns how far the feet have left it (0 planted, 1 airborne).

    Each part blends flight's stance (FLIGHT_STANCE) with the reach for the ground (REACH) by its own weights.
    Take-off: the body tilts forward in two stages as it climbs, the neck stretches out and then folds back, and
    the legs hang below until they swing back to trail. Landing: everything reaches for the ground by touchdown.
    """
    if phase==7:
        lift=smooth((p-.20)/.15);trail=smooth((p-.40)/.50)
        body=.45*smooth((p-.12)/.30)+.55*smooth((p-.50)/.45)
        stretch=smooth((p-.08)/.20);retract=smooth((p-.55)/.40)
        flight={'trunk':body,'rump':body,'neck_chain':retract,'legs':trail}
        reach={'trunk':0,'rump':0,'neck_chain':stretch*(1-retract),'legs':0}
        dangle=lift*(1-trail);toes=lift;leg_air=lift
    elif phase==9:
        flare=smooth(p/.42);legs=smooth((p-.05)/.35)
        flight={'trunk':(1-flare)*air,'rump':(1-flare)*air,'neck_chain':(1-flare)*air,'legs':(1-legs)*air}
        reach={'trunk':flare*air,'rump':flare*air,'neck_chain':flare*air,'legs':legs*air}
        dangle=0;toes=(1-legs)*air;leg_air=(1-smooth((p-.42)/.08))*air
    else:
        flight={'trunk':air,'rump':air,'neck_chain':air,'legs':air};reach={'trunk':0,'rump':0,'neck_chain':0,'legs':0}
        dangle=0;toes=air;leg_air=air
    group={'trunk':'trunk','rump':'rump','neck_root':'neck_chain','neck_kink':'neck_chain','atlas':'neck_chain','hip_left':'legs','hip_right':'legs',
           'tarsus_left':'legs','tarsus_right':'legs'}
    for b,c,_,ks in FLIGHT_STANCE:
        out[INDEX[b]][CHANNELS.index(c)]+=sample(0,ks)*flight[group[b]]
    for b,key in [('trunk','TRUNK'),('rump','RUMP'),('neck_root','NECK_ROOT'),('neck_kink','NECK_KINK'),('atlas','ATLAS')]:
        out[INDEX[b]][0]+=REACH[key]*reach[group[b]]
    # Flight's neck holds the bill level on the tilted body; while the body tilts ahead of it, so does the head.
    out[INDEX['atlas']][0]-=FLIGHT_TRUNK_PITCH*(flight['trunk']-flight['neck_chain'])
    for side in ('left','right'):
        leg=out[INDEX['hip_'+side]]
        swing=REACH['LEG']*reach['legs']+REACH['DANGLE']*dangle
        leg[0]+=swing
        # Toes close along the shank in the air; planted again they lie flat under a leg still reaching forward.
        out[INDEX['toes_'+side]][0]+=TOE_TRAIL[0]*toes-swing*(1-leg_air)
        out[INDEX['hind_toe_'+side]][0]+=TOE_TRAIL[1]*toes-swing*(1-leg_air)
    return leg_air

def pose(phase=0, phase_ticks=0, time_ticks=0, seed=0, limb_angle=0,
         limb_distance=0, head_yaw=0, head_pitch=0, struck=True, base=True):
    out=[[0.0]*6+[1.0]*3 for _ in BONES]
    out[INDEX['stance']][6:9]=[ADULT_SCALE]*3
    for b in ('eyelid_left','eyelid_right'):out[INDEX[b]][8]=EYELID_OPEN_Z
    duration=PHASE_DURATIONS.get(phase,1)
    p=clamp(phase_ticks/duration)
    action=action_weight(phase,p)
    moving=clamp(limb_distance*5)
    idle=(time_ticks+(seed%997))%160/160
    side=1 if seed%2==0 else -1
    if base:
        apply(out,IDLE,idle,1-action)
        attention=1-.70*action if phase in (10,12) else 1-action
        out[INDEX['atlas']][1]+=clamp(head_yaw,-.65,.65)*attention
        out[INDEX['atlas']][0]+=clamp(head_pitch,-.18,.22)*attention
    blink=sample(idle,BLINK) if base else 0
    if phase==11:blink=max(blink,action)
    for b in ('eyelid_left','eyelid_right'):out[INDEX[b]][7]+=EYELID_CLOSE_Y*blink
    phase_clip={1:'SCAN',2:'STRIKE',3:'RECOVER_STRIKE' if struck else 'RECOVER_SCAN',
                4:'PREEN',5:'STRETCH',6:'SHAKE',13:'FEED',14:'BUILD',15:'WATCH',16:'BILL_WIPE'}.get(phase)
    if phase_clip:apply(out,CLIPS[phase_clip],p,side=side)
    if phase==4 and side<0:
        # Mirror the wing being groomed, not the bird's anatomy.
        l=out[INDEX['shoulder_left']][2];r=out[INDEX['shoulder_right']][2]
        out[INDEX['shoulder_left']][2]=-r;out[INDEX['shoulder_right']][2]=-l
    air=action if phase in (7,8,9) else 0
    leg_air=air
    if air>0:
        leg_air=airborne_stance(out,phase,p,air)
        roll=wing_roll(phase,phase_ticks,time_ticks,seed,p)
        # Only the clocks move; blend weights stay at this moment so phase handoffs match exactly.
        flex_wing_hands(out,wing_roll(phase,phase_ticks-.5,time_ticks-.5,seed,p)
                        -wing_roll(phase,phase_ticks+.5,time_ticks+.5,seed,p),air)
        # The tail fan folds in line with the tail over takeoff and spreads again as a brake for landing.
        fold=air*(p if phase==7 else 1-smooth(p/.40) if phase==9 else 1)
        for b in ('tail_fan_left','tail_fan_right'):out[INDEX[b]][0]+=TAIL_FLIGHT_FOLD*fold
        for joint,shape,spread,mirror in [('shoulder_left','inner_wing_left',roll*air,1),('shoulder_right','inner_wing_right',-roll*air,-1)]:
            trunk=out[INDEX['trunk']][0];c=math.cos(trunk);ss=math.sin(trunk);cr=math.cos(spread);sr=math.sin(spread)
            out[INDEX[joint]][0]=math.atan2(-ss*cr,c)
            out[INDEX[joint]][1]=math.asin(max(-1,min(1,ss*sr)))
            out[INDEX[joint]][2]=math.atan2(c*sr,cr)
            # Cancelling every rest angle leaves the wing as modelled, hanging straight down the shoulder;
            # the joint then spreads it.
            out[INDEX[shape]][0]-=WING_REST_PITCH*air
            out[INDEX[shape]][1]-=WING_REST_YAW*mirror*air
            out[INDEX[shape]][2]-=WING_REST_ROLL*mirror*air
        if phase in (7,9):
            crouch=sample(p,TAKEOFF_CROUCH if phase==7 else LANDING_CROUCH)
            out[INDEX['trunk']][4]+=crouch
            out[INDEX['hip_left']][0]-=.14*crouch
            out[INDEX['hip_right']][0]-=.14*crouch
    if phase in (10,11):
        leg='hip_left' if side>0 else 'hip_right'
        out[INDEX[leg]][0]-=.60*action
        out[INDEX[leg]][4]-=2.2*action
        out[INDEX['tarsus_left' if side>0 else 'tarsus_right']][0]+=2.3*action
        # The tucked foot curls its toes in under it as it settles into the belly feathers.
        curl=action*action
        out[INDEX['toes_left' if side>0 else 'toes_right']][0]+=REST_TOE_CURL[0]*curl
        out[INDEX['hind_toe_left' if side>0 else 'hind_toe_right']][0]+=REST_TOE_CURL[1]*curl
        out[INDEX['trunk']][3]-=.4*side*action
        out[INDEX['trunk']][2]-=.025*side*action
        out[INDEX['trunk']][4]-=.06*math.sin(time_ticks*math.pi/40)*action
        if phase==11:
            # Staged so nothing passes through the wing or body on the way in: the neck folds back first, the
            # head turns aside a little later, and the wing lifts early, briefly higher, then settles.
            fold=min(1.0,action*1.1);turn=clamp((action-.2)/.8)
            lift=min(1.0,action*2)+4*action*(1-action)
            out[INDEX['neck_root']][0]+=SLEEP['NECK_ROOT_PITCH']*fold
            out[INDEX['neck_root']][1]+=SLEEP['NECK_ROOT_YAW']*side*turn
            out[INDEX['neck_kink']][0]+=SLEEP['NECK_KINK_PITCH']*fold
            out[INDEX['neck_kink']][1]+=SLEEP['NECK_KINK_YAW']*side*turn
            out[INDEX['atlas']][0]+=SLEEP['ATLAS_PITCH']*fold
            out[INDEX['atlas']][1]+=SLEEP['ATLAS_YAW']*side*turn
            out[INDEX['atlas']][2]+=SLEEP['ATLAS_ROLL']*side*turn
            wing='shoulder_left' if side>0 else 'shoulder_right'
            out[INDEX[wing]][2]+=SLEEP['WING_ROLL']*side*lift
            out[INDEX[wing]][3]+=SLEEP['WING_OUT']*side*lift
    if phase==12:
        clock=idle*math.pi*2;breathing=math.sin(clock*2)
        out[INDEX['trunk']][4]+=(.6+.08*breathing)*action
        out[INDEX['neck_root']][0]+=(.45+.025*breathing)*action
        out[INDEX['atlas']][0]+=(.25-.025*breathing)*action
        out[INDEX['atlas']][1]+=.13*math.sin(clock)*action
        out[INDEX['atlas']][2]+=.025*math.cos(clock)*action
        feathers=(.14+.012*breathing)*action
        out[INDEX['shoulder_left']][2]-=feathers
        out[INDEX['shoulder_right']][2]+=feathers
    gait=(limb_angle*.22)%1
    moving*=1-.85*action
    if phase>=7:moving*=1-action
    if moving>0:
        # Remove idle toe adjustments as actual walking takes over.
        if base:
            for b,c,_,ks in IDLE:
                if b in ('hip_left','hip_right','trunk') or b in ('neck_root','atlas') and c=='pitch':
                    out[INDEX[b]][CHANNELS.index(c)]-=sample(idle,ks)*(1-action)*moving
        for b,cycle in [('hip_left',gait),('hip_right',(gait+.5)%1)]:
            out[INDEX[b]][0]+=sample(cycle,GAIT_PITCH)*moving
            out[INDEX[b]][4]-=sample(cycle,GAIT_LIFT)*moving
            side_name='left' if b=='hip_left' else 'right'
            shin=sample(cycle,GAIT_SHIN)*moving;tarsus=sample(cycle,GAIT_TARSUS)*moving
            out[INDEX['shin_'+side_name]][0]+=shin
            out[INDEX['tarsus_'+side_name]][0]+=tarsus
            toe=-(out[INDEX[b]][0]+shin+tarsus)*(1-sample(cycle,GAIT_SWING))*moving+sample(cycle,GAIT_TOE)*moving
            out[INDEX['toes_'+side_name]][0]+=toe
            out[INDEX['hind_toe_'+side_name]][0]+=toe
        apply(out,GAIT_BODY,gait,moving)
    # The neck control inherits torso movement through its parent rig.
    # Keep the low corner of a planted foot on the ground as a leg rotates.
    for b in ('hip_left','hip_right'):
        cycle=gait if b=='hip_left' else (gait+.5)%1
        stance=1-sample(cycle,GAIT_SWING)*moving
        rest=action if phase in (10,11) and b==('hip_left' if side>0 else 'hip_right') else 0
        out[INDEX[b]][4]+=(FOOT_REST_Y-contact_y(out,b))*(1-leg_air)*(1-rest)*stance
    return out


def texture():
    return Image.open(SOURCE_TEXTURE).convert('RGBA')


def java_animation():
    constants='\n'.join(f'    public static final int {k} = {v};' for k,v in (PHASES|DURATIONS).items())
    constants+='\n'+'\n'.join(f'    public static final int {const(b[0])} = {i};' for i,b in enumerate(BONES))
    constants+='\n    public static final int PART_COUNT = '+str(len(BONES))+';'
    arrays=['    private static final float FOOT_REST_Y = '+f(FOOT_REST_Y)+';\n    private static final float[][] FOOT_CONTACT_POINTS = {\n'+',\n'.join('        {'+', '.join(f(x) for x in p)+'}' for p in FOOT_CONTACT_POINTS)+'\n    };']
    arrays.append('\n'.join(f'    private static final float HAND_{k} = {f(v)};' for k,v in HAND.items()))
    arrays.append('    private static final float TAIL_FLIGHT_FOLD = '+f(TAIL_FLIGHT_FOLD)+';')
    arrays.append('\n'.join(f'    private static final float REACH_{k} = {f(v)};' for k,v in REACH.items()))
    arrays.append('\n'.join(f'    private static final float {k} = {f(v)};' for k,v in [
        ('FLIGHT_TRUNK_PITCH',FLIGHT_TRUNK_PITCH),('TOE_TRAIL_FRONT',TOE_TRAIL[0]),('TOE_TRAIL_HIND',TOE_TRAIL[1]),
        ('REST_TOE_CURL_FRONT',REST_TOE_CURL[0]),('REST_TOE_CURL_HIND',REST_TOE_CURL[1])]))
    arrays.append('\n'.join(f'    private static final float SLEEP_{k} = {f(v)};' for k,v in SLEEP.items()))
    leg={b[0]:b for b in BONES}
    assert leg['toes_left'][2][2]==0 and leg['tarsus_left'][2][2]==0, 'the contact solver assumes in-line joints'
    assert all(abs(v)<1e-6 for v in leg['shin_left'][2]), 'the shin turns about the hip joint'
    arrays.append('\n'.join(f'    private static final float {name} = {f(value)};' for name,value in [
        ('SHIN_REST_PITCH',leg['shin_left'][3][0]),('TARSUS_REST_PITCH',leg['tarsus_left'][3][0]),
        ('TOES_REST_PITCH',leg['toes_left'][3][0]),('HIND_TOE_REST_PITCH',leg['hind_toe_left'][3][0]),
        ('HOCK_Y',leg['tarsus_left'][2][1]),('TOE_JOINT_Y',leg['toes_left'][2][1]),
        ('HIND_TOE_JOINT_Z',leg['hind_toe_left'][2][2])]))
    arrays.append('\n'.join(f'    private static final float {name} = {f(value)};' for name,value in [
        ('WING_REST_PITCH',WING_REST_PITCH),('WING_REST_YAW',WING_REST_YAW),('WING_REST_ROLL',WING_REST_ROLL)]))
    assert leg['hind_toe_left'][2][1]==leg['toes_left'][2][1], 'both toe joints sit at the same height'
    arrays.append('    private static final float[][] FOOT_LOCAL_POINTS = {\n'+',\n'.join('        {'+', '.join(f(x) for x in p)+'}' for p in FOOT_LOCAL_POINTS)+'\n    };')
    for name,tracks in CLIPS.items():
        rows=[]
        for bone,channel,sided,points in tracks:
            values=[INDEX[bone],CHANNELS.index(channel),1 if sided else 0]+[v for pair in points for v in pair]
            rows.append('        {'+', '.join(f(v) for v in values)+'}')
        arrays.append('    private static final float[][] '+name+' = {\n'+',\n'.join(rows)+'\n    };')
    for name,points in [('BLINK',BLINK),('GAIT_PITCH',GAIT_PITCH),('GAIT_LIFT',GAIT_LIFT),('GAIT_SHIN',GAIT_SHIN),('GAIT_TARSUS',GAIT_TARSUS),('GAIT_SWING',GAIT_SWING),('GAIT_TOE',GAIT_TOE),('FLAP',FLAP),('TAKEOFF_FLAP',TAKEOFF_FLAP),('TAKEOFF_CROUCH',TAKEOFF_CROUCH),('LANDING_CROUCH',LANDING_CROUCH)]:
        arrays.append('    private static final float[] '+name+' = {'+', '.join(f(v) for p in points for v in p)+'};')
    template=(ART/'heron_animation.java.in').read_text()
    java=template.replace('/* CONSTANTS */',constants).replace('/* KEYFRAMES */','\n'.join(arrays))
    for name,value in [('EYELID_OPEN_Z',EYELID_OPEN_Z),('EYELID_CLOSE_Y',EYELID_CLOSE_Y)]:
        java=java.replace(f'/* {name} */',f(value))
    path=ROOT/'src/main/java/dev/riversandroots/animation/HeronAnimation.java'
    path.parent.mkdir(parents=True,exist_ok=True);path.write_text(java)


def java_model():
    lines=[]
    for name,parent,pivot,rot,cubes in BONES:
        builder='ModelPartBuilder.create()'
        for _,offset,size,uv,_ in cubes:
            # Box UV follows whole-pixel sizes; a negative dilation trims the
            # geometry back to its true size, so painted texels map exactly.
            pixels=tuple(uv_size(s) for s in size)
            trim=tuple((s-p)/2 for s,p in zip(size,pixels))
            if any(abs(d)>1e-9 for d in trim):
                corner=tuple(o+d for o,d in zip(offset,trim))
                builder+=(f'\n                .uv({uv[0]}, {uv[1]}).cuboid({", ".join(f(x) for x in corner+pixels)}, '
                          f'new Dilation({", ".join(f(d) for d in trim)}))')
            else:
                builder+=f'\n                .uv({uv[0]}, {uv[1]}).cuboid({", ".join(f(x) for x in offset+size)})'
        lines.append(f'        ModelPartData {name} = {parent or "root"}.addChild("{name}", {builder},\n'
                     f'                ModelTransform.of({", ".join(f(x) for x in pivot+rot)}));')
    paths={}
    for name,parent,*_ in BONES:paths[name]=(paths[parent] if parent else 'root')+f'.getChild("{name}")'
    template=(ART/'heron_model.java.in').read_text()
    java=template.replace('/* GEOMETRY */','\n'.join(lines)).replace('/* PARTS */',',\n                '.join(paths[b[0]] for b in BONES))
    java=java.replace('/* TEXTURE_SIZE */',f'{TEXTURE_SIZE[0]}, {TEXTURE_SIZE[1]}')
    java=java.replace('/* BEAK_CATCH */',', '.join(f(v)+' / 16.0' for v in BEAK_CATCH))
    chain=['bill_upper']
    while BONES[INDEX[chain[0]]][1]:chain.insert(0,BONES[INDEX[chain[0]]][1])
    java=java.replace('/* BEAK_CHAIN */',', '.join('HeronAnimation.'+const(b) for b in chain))
    java=java.replace('/* JUVENILE */','\n'.join(
        f'            parts[HeronAnimation.{const(part)}].{"xyz"[channel-6]}Scale *= 1.0F {"+-"[amount<0]} {f(abs(amount))} * juvenile;'
        for part,channel,amount in JUVENILE))
    path=ROOT/'src/client/java/dev/riversandroots/client/model/HeronEntityModel.java'
    path.write_text(java)


def blockbench(tex):
    """Write the texture, per-face UVs, eyelids and animation clips back into art/heron.bbmodel.

    The file's bones and cuboids are the editable source (read by heron_design.py)
    and are left untouched; everything written here is regenerated each run.
    """
    path=ART/'heron.bbmodel'
    bb=json.loads(path.read_text())
    groups={g['uuid']:g for g in bb['groups']}
    elements={e['uuid']:e for e in bb['elements']}
    # Drop previously generated eyelids; they are rebuilt below.
    eyelid_groups={u for u,g in groups.items() if g['name'] in ('eyelid_left','eyelid_right')}
    def prune(nodes):
        kept=[]
        for node in nodes:
            if isinstance(node,dict):
                if node['uuid'] in eyelid_groups:
                    for child in node['children']:
                        if isinstance(child,str):elements.pop(child,None)
                    continue
                node['children']=prune(node['children'])
            kept.append(node)
        return kept
    bb['outliner']=prune(bb['outliner'])
    for u in eyelid_groups:groups.pop(u)
    def face_uvs(uv,size):
        """Explicit rectangles matching vanilla box UV at whole-pixel sizes."""
        u,v=uv;w,h,d=(uv_size(s) for s in size)
        return {'east':[u,v+d,u+d,v+d+h],'west':[u+d+w,v+d,u+2*d+w,v+d+h],'up':[u+d+w,v+d,u+d,v],
                'down':[u+d+2*w,v,u+d+w,v+d],'south':[u+2*d+w,v+d,u+2*d+2*w,v+d+h],'north':[u+d,v+d,u+d+w,v+d+h]}
    for shape in SOURCE['shapes']:
        for cube in shape['cubes']:
            e=elements[cube['uuid']]
            e.update(box_uv=False,uv_offset=list(cube['uv']))
            e['faces']={side:{'uv':rect,'texture':0} for side,rect in face_uvs(cube['uv'],cube['size']).items()}
    # Eyelids, positioned in the file's own (Blockbench) coordinates.
    root=next(g for g in groups.values() if g['name']=='stance')
    root_java=(-root['origin'][0],24-root['origin'][1],root['origin'][2])
    absolute={}
    for name,parent,pivot,*_ in BONES:
        absolute[name]=add(absolute[parent],pivot) if parent else (0,0,0)
    def to_bb(p):
        q=add(p,root_java);return [-q[0],24-q[1],q[2]]
    cranium=next(g for g in groups.values() if g['name']=='cranium')
    def find(nodes,uuid):
        for node in nodes:
            if isinstance(node,dict):
                if node['uuid']==uuid:return node
                found=find(node['children'],uuid)
                if found:return found
    cranium_node=find(bb['outliner'],cranium['uuid'])
    for name,parent,pivot,rotation,cubes in BONES:
        if name not in ('eyelid_left','eyelid_right'):continue
        p=absolute[name];group={'name':name,'origin':to_bb(p),'rotation':[0,0,0],'uuid':uid(name),'export':True,
                                'isOpen':True,'visibility':True,'color':0}
        groups[group['uuid']]=group;children=[]
        for cname,offset,size,uv,_ in cubes:
            lo=add(p,offset);hi=add(lo,size);a=to_bb(lo);b=to_bb(hi)
            e={'name':cname,'type':'cube','box_uv':False,'from':[b[0],b[1],a[2]],'to':[a[0],a[1],b[2]],
               'origin':group['origin'],'rotation':[0,0,0],'uv_offset':list(uv),'inflate':0,'color':0,'export':True,
               'visibility':True,'uuid':uid(cname+'-cube'),
               'faces':{side:{'uv':rect,'texture':0} for side,rect in face_uvs(uv,size).items()}}
            elements[e['uuid']]=e;children.append(e['uuid'])
        cranium_node['children'].append({'uuid':group['uuid'],'isOpen':True,'children':children})
    bb['groups']=list(groups.values());bb['elements']=list(elements.values())
    bb['resolution']={'width':TEXTURE_SIZE[0],'height':TEXTURE_SIZE[1]}
    bb['textures']=[{'path':'','name':'heron.png','folder':'entity','namespace':'riversandroots','id':'0','uuid':uid('texture'),
                     'width':TEXTURE_SIZE[0],'height':TEXTURE_SIZE[1],'uv_width':TEXTURE_SIZE[0],'uv_height':TEXTURE_SIZE[1],
                     'mode':'bitmap','render_mode':'default','visible':True,'saved':True,
                     'source':'data:image/png;base64,'+base64.b64encode(SOURCE_TEXTURE.read_bytes()).decode()}]
    bb['animations']=[]
    group_uuid={g['name']:u for u,g in groups.items()}
    clips=[('calm_idle',160,True,lambda t:pose(time_ticks=t)),
           ('slow_wade',44,True,lambda t:pose(time_ticks=0,limb_angle=t/44/.22,limb_distance=.2,base=False)),
           ('preen',64,False,lambda t:pose(4,t,base=False)),
           ('wing_stretch',56,False,lambda t:pose(5,t,base=False)),
           ('feather_shake',24,False,lambda t:pose(6,t,base=False)),
           ('scan',56,False,lambda t:pose(1,t,base=False)),
           ('strike',14,False,lambda t:pose(2,t,base=False)),
           ('recover_from_strike',24,False,lambda t:pose(3,t,base=False)),
           ('recover_from_scan',24,False,lambda t:pose(3,t,struck=False,base=False)),
           ('fishing_sequence',94,False,lambda t:pose(1,t,base=False) if t<=56 else pose(2,t-56,base=False) if t<=70 else pose(3,t-70,base=False)),
           ('takeoff',20,False,lambda t:pose(7,t,time_ticks=t,base=False)),
           ('flight_and_glide',480,True,lambda t:pose(8,40,time_ticks=t,base=False)),
           ('landing',20,False,lambda t:pose(9,t,time_ticks=t,base=False)),
           ('one_leg_rest',160,True,lambda t:pose(10,160,time_ticks=t,base=False)),
           ('sleep',160,True,lambda t:pose(11,160,time_ticks=t,base=False)),
           ('storm_shelter',160,True,lambda t:pose(12,160,time_ticks=t,base=False)),
           ('feed_chick',40,False,lambda t:pose(13,t,base=False)),
           ('build_nest',60,False,lambda t:pose(14,t,base=False)),
           ('curious_watch',60,False,lambda t:pose(15,t,base=False)),
           ('bill_wipe',44,False,lambda t:pose(16,t,base=False))]
    for name,ticks,loop,calculate in clips:
        poses=[calculate(t) for t in range(ticks+1)];animators={}
        for index,(bone,*_) in enumerate(BONES):
            kfs=[]
            for channel,indices,scale in [('rotation',(0,1,2),(-180/math.pi,-180/math.pi,180/math.pi)),
                                          ('position',(3,4,5),(-1,-1,1)),('scale',(6,7,8),(1,1,1))]:
                values=[tuple(p[index][j]*s for j,s in zip(indices,scale)) for p in poses]
                neutral=(1,1,1) if channel=='scale' else (0,0,0)
                if all(all(abs(x-y)<1e-7 for x,y in zip(v,neutral)) for v in values):continue
                for t,v in enumerate(values):
                    # Six decimal places is far finer than Blockbench shows and keeps the file readable.
                    v=tuple(round(x,6)+0.0 for x in v)
                    kfs.append({'channel':channel,'data_points':[dict(zip(('x','y','z'),v))],
                                'uuid':uid(f'{name}-{bone}-{channel}-{t}'),'time':t/20,'color':-1,'interpolation':'linear'})
            if kfs:animators[group_uuid[bone]]={'name':bone,'type':'bone','keyframes':kfs}
        bb['animations'].append({'uuid':uid(name+'-animation'),'name':name,'loop':'loop' if loop else 'once',
                                 'override':False,'length':ticks/20,'snapping':20,'animators':animators})
    path.write_text(json.dumps(bb,indent=2)+'\n');shutil.copyfile(SOURCE_TEXTURE,ART/'heron.png')
    return bb


def matmul(a,b):return [[sum(a[i][k]*b[k][j] for k in range(4)) for j in range(4)] for i in range(4)]
def transform(pivot,rotation,scale=(1,1,1)):
    x,y,z=rotation;c,s=math.cos,math.sin
    rx=[[1,0,0,0],[0,c(x),-s(x),0],[0,s(x),c(x),0],[0,0,0,1]]
    ry=[[c(y),0,s(y),0],[0,1,0,0],[-s(y),0,c(y),0],[0,0,0,1]]
    rz=[[c(z),-s(z),0,0],[s(z),c(z),0,0],[0,0,1,0],[0,0,0,1]]
    m=matmul(rz,matmul(ry,rx))
    for i in range(3):
        for j in range(3):m[i][j]*=scale[j]
        m[i][3]=pivot[i]
    return m

def font(size,bold=False):
    try:return ImageFont.truetype('DejaVuSans-Bold.ttf' if bold else 'DejaVuSans.ttf',size)
    except OSError:return ImageFont.load_default()


def preview(pose_data,width=640,height=540,label=None,subtitle=None):
    from render_heron import render_preview
    return render_preview(BONES,pose_data,texture(),width,height,label,subtitle)


# A chick's proportions, faded out as it grows (chick progress 0 to 1): broader trunk, shorter neck,
# larger head. (part, scale channel 6/7/8 for x/y/z, change at hatching). HeronEntityModel applies the same.
JUVENILE = [('trunk',6,.10),('trunk',8,.05),('neck_root',7,-.10),('atlas',6,.14),('atlas',7,.10),('atlas',8,.10)]

def juvenile(data,progress):
    for part,channel,amount in JUVENILE:
        data[INDEX[part]][channel]*=1+amount*(1-progress)


def growth_preview():
    """Preview the renderer's juvenile proportions and entity scale once each."""
    sheet=Image.new('RGB',(1200,600),(239,243,234));d=ImageDraw.Draw(sheet)
    d.text((34,22),'RIVERS AND ROOTS · GROWING UP',font=font(28,True),fill=(28,64,60))
    d.text((34,62),'The same model, with gradual growth and juvenile proportions',font=font(16),fill=(84,115,104))
    for i,(label,progress) in enumerate([('NEWLY HATCHED',0.0),('YOUNG HERON',.5),('ADULT',1.0)]):
        data=pose(time_ticks=0)
        juvenile(data,progress)
        entity_scale=.55+.45*progress
        # LivingEntityRenderer scales before its -1.501-block model translation.
        # Apply that same scale about y=24.016 in this model-coordinate preview.
        data[INDEX['stance']][4]+=(24.016-ADULT_OFFSET_Y)*(1-entity_scale)
        data[INDEX['stance']][6:9]=[ADULT_SCALE*entity_scale]*3
        sheet.paste(preview(data,400,440,label),(i*400,105))
    d.text((34,570),'Original Rivers and Roots grey heron · Textured model preview, not a game capture',font=font(13),fill=(92,116,109))
    sheet.save(ART/'heron-growth-preview.png')


def walking_preview():
    """Side view exposes foot planting, shin/hock flexion and the neck hold cycle."""
    def walking_pose(progress):
        data=pose(limb_angle=progress/.22,limb_distance=.2,base=False)
        data[INDEX['stance']][1]=-.75
        return data
    sheet=Image.new('RGB',(1440,800),(239,243,234))
    for i in range(8):
        sheet.paste(preview(walking_pose(i/8),360,400,f'STRIDE {i+1}/8'),((i%4)*360,(i//4)*400))
    sheet.save(ART/'heron-walk-contact-sheet.png')
    frames=[preview(walking_pose(i/48),640,540,'HERON · SLOW WADING',
                    'RIVERS AND ROOTS 1.6 · Model animation preview') for i in range(48)]
    frames[0].save(ART/'heron-walk-side-preview.gif',save_all=True,append_images=frames[1:],
                   duration=46,loop=0,optimize=True)


def tuck_overlap(phase_ticks,seed):
    """Deepest overlap of a head cuboid with the wing that hides it while sleeping; negative when apart."""
    import numpy as np
    from render_heron import world_transforms
    side='left' if seed%2==0 else 'right'
    world=world_transforms(BONES,pose(11,phase_ticks,seed=seed,base=False))
    def boxes(names):
        for b in BONES:
            if b[0] in names:
                m=world[b[0]];axes=m[:3,:3].T;lengths=np.linalg.norm(axes,axis=1)
                for _,offset,size,_,_ in b[4]:
                    yield ((m@np.append(np.add(offset,np.divide(size,2)),1))[:3],axes/lengths[:,None],
                           np.multiply(size,lengths)/2)
    deepest=-math.inf
    wing=list(boxes(('inner_wing_'+side,'outer_wing_'+side)))
    for ca,aa,ha in boxes(('cranium','bill_upper','bill_lower')):
        for cb,ab,hb in wing:
            # Separating axis test: two boxes are apart if their shadows are apart along any one axis.
            axes=np.vstack([aa,ab,np.cross(aa[:,None,:],ab[None,:,:]).reshape(9,3)])
            n=np.linalg.norm(axes,axis=1);axes=axes[n>1e-9]/n[n>1e-9,None]
            gaps=np.abs(axes@aa.T)@ha+np.abs(axes@ab.T)@hb-np.abs(axes@(cb-ca))
            deepest=max(deepest,gaps.min())
    return deepest

def validate():
    eps=1e-7
    # Phase boundaries use precisely equal poses; fish density is not sampled by animation.
    for a,ta,b,tb,struck in [(1,56,2,0,True),(2,14,3,0,True),(1,56,3,0,False)]:
        pa=pose(a,ta,base=False);pb=pose(b,tb,struck=struck,base=False)
        assert max(abs(x-y) for ra,rb in zip(pa,pb) for x,y in zip(ra,rb))<eps,(a,b)
    for phase,ticks in [(4,64),(5,56),(6,24),(3,24),(9,20),(13,40),(14,60),(15,60),(16,44)]:
        assert pose(phase,ticks,base=False)==pose(base=False),phase
    for clip,tracks in CLIPS.items():
        for _,_,_,points in tracks:
            assert points[0][0]==0 and points[-1][0]==1
            assert all(a[0]<b[0] for a,b in zip(points,points[1:])),clip
    for seed in [0,1,97,2147483647]:
        for phase,ticks in [(0,160),(1,56),(2,14),(3,24),(4,64),(5,56),(6,24),(7,20),(8,160),(9,20),(10,160),(11,160),(12,160),(13,40),(14,60),(15,60),(16,44)]:
            for t in range(ticks+1):
                p=pose(phase,t,time_ticks=t,seed=seed)
                assert all(math.isfinite(v) for r in p for v in r)
    for phase,ticks in [(7,20),(8,0),(9,0)]:
        assert all(math.isfinite(v) for row in pose(phase,ticks,time_ticks=72) for v in row)
    # Sleeping tuck (art/README.md): the head never passes into the wing that hides it, settling in or asleep.
    for seed in (0,1):
        assert max(tuck_overlap(t/4,seed) for t in [*range(25*4),160*4])<0,'the sleeping head enters its wing'
    print('Animation curves: finite; all fishing boundaries continuous; gestures return to neutral; '
          'the sleeping head stays clear of its wing.')


def pose_samples():
    """Python poses that HeronAnimationParityTest requires the Java runtime to reproduce."""
    rng=random.Random(4211);samples=[]
    for phase in range(17):
        duration=PHASE_DURATIONS.get(phase,40)
        for _ in range(6):
            args=dict(phase=phase,phase_ticks=round(rng.uniform(0,duration*1.1),2),time_ticks=round(rng.uniform(0,24000),2),
                      seed=rng.choice([0,1,7,-3,2147483647,-2147483648,rng.randint(-10**9,10**9)]),
                      limb_angle=round(rng.uniform(0,40),3),limb_distance=rng.choice([0,0,.05,.2]),
                      head_yaw=round(rng.uniform(-.8,.8),3),head_pitch=round(rng.uniform(-.3,.3),3),struck=rng.random()<.5)
            samples.append({'input':args,'pose':[[round(v,6) for v in row] for row in pose(**args)]})
    path=ROOT/'src/test/resources/dev/riversandroots/animation/heron-pose-samples.json'
    path.parent.mkdir(parents=True,exist_ok=True)
    path.write_text(json.dumps({'parts':[b[0] for b in BONES],'samples':samples},separators=(',',':'))+'\n')

def main(previews_only=False):
    ART.mkdir(exist_ok=True);validate()
    tex=texture()
    if previews_only:bb=json.loads((ART/'heron.bbmodel').read_text())
    else:
        java_animation();pose_samples();java_model();bb=blockbench(tex)
        shutil.copyfile(SOURCE_TEXTURE,ROOT/'src/main/resources/assets/riversandroots/textures/entity/heron.png')
    sheet=Image.new('RGB',(1200,1420),(239,243,234));d=ImageDraw.Draw(sheet)
    d.text((34,22),'RIVERS AND ROOTS · LIVING WETLANDS',font=font(28,True),fill=(28,64,60))
    d.text((34,62),'Heron life · Rivers and Roots grey heron model and animations',font=font(16),fill=(84,115,104))
    snapshots=[('CURIOUS IDLE',pose(time_ticks=40)),('FLIGHT',pose(8,40,time_ticks=110)),
               ('LANDING',pose(9,10,time_ticks=10)),('ONE LEG REST',pose(10,40)),
               ('SLEEPING',pose(11,60)),('NEST BUILDING',pose(14,30)),
               ('FEEDING',pose(13,16)),('PREENING',pose(4,33,seed=1)),
               ('SLOW WADING',pose(limb_angle=.8/.22,limb_distance=.2))]
    for i,(label,data) in enumerate(snapshots):
        x=(i%3)*400;y=108+(i//3)*430
        sheet.paste(preview(data,400,415,label),(x,y))
    d.text((34,1395),'Original Rivers and Roots grey heron · Animated model preview, not a game capture',font=font(13),fill=(92,116,109))
    sheet.save(ART/'heron-model-preview.png')
    growth_preview()
    walking_preview()
    fps=15;frames=[]
    segments=[('CURIOUS IDLE',0,32),('TAKEOFF',7,20),('FLIGHT AND GLIDE',8,100),('LANDING',9,20),
              ('ONE LEG REST',10,40),('IDLE',0,12),('SLEEPING',11,48),('IDLE',0,12),
              ('STORM SHELTER',12,32),('IDLE',0,12),('NEST BUILDING',14,60),
              ('FEEDING A CHICK',13,40),('SLOW WADING',99,44),('WATCHING FISH',1,56),
              ('BEAK STRIKE',2,14),('HEAD TOSS',3,24),('PREENING',4,64),('IDLE',0,20)]
    elapsed=0;last_phase=0;last_pose=None
    for label,phase,ticks in segments:
        wake_from=last_pose if last_phase in (10,11,12) and last_phase!=phase else None
        for frame in range(max(1,round(ticks/20*fps))):
            t=frame/fps*20
            data=pose(phase if phase!=99 else 0,t,time_ticks=elapsed+t,seed=1,
                      limb_angle=t/44/.22 if phase==99 else 0,limb_distance=.2 if phase==99 else 0)
            if wake_from is not None and t<8:
                blend=smooth(t/8)
                data=[[a+(b-a)*blend for a,b in zip(ra,rb)] for ra,rb in zip(wake_from,data)]
            frames.append(preview(data,label=label,subtitle='RIVERS AND ROOTS 1.6 · Heron model animation preview'))
            last_pose=data
        elapsed+=ticks;last_phase=phase
    frames[0].save(ART/'heron-animation-showcase.gif',save_all=True,append_images=frames[1:],duration=round(1000/fps),loop=0,optimize=True)
    walk=[preview(pose(limb_angle=i/32/.22,limb_distance=.2,base=False),360,360) for i in range(32)]
    walk[0].save(ART/'heron-wading-preview.gif',save_all=True,append_images=walk[1:],duration=69,loop=0,optimize=True)
    print(f'Generated {len(bb["elements"])} cuboids; {len(BONES)} bones; {len(bb["animations"])} editable clips; {len(frames)} showcase frames.')

if __name__=='__main__':
    import argparse
    parser=argparse.ArgumentParser();parser.add_argument('--previews-only',action='store_true')
    main(parser.parse_args().previews_only)
