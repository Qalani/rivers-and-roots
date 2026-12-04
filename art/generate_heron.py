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

# Grey heron geometry imported from art/heron.bbmodel, with its original texture,
# by art/heron_design.py. Empty control bones carry the animations; mesh bones
# hang from them.
SOURCE = json.loads((ART / "heron-geometry.json").read_text())
SOURCE_TEXTURE = ART / SOURCE['texture']['path']
TEXTURE_SIZE = tuple(SOURCE['texture']['size'])
ADULT_SCALE = SOURCE['adult_scale']
EYELIDS = SOURCE['eyelids']
BEAK_CATCH = tuple(SOURCE['beak_catch'])
CONTROLS = {c['name']: c for c in SOURCE['controls']}
HIP_Y = CONTROLS['leftLeg']['pivot'][1]

# name, parent, Java pivot, rotation (radians), cubes (name, offset, size, UV, colour)
def make_bones():
    # Animation controls, with pivots relative to their parent control.
    absolute_controls = {c['name']: tuple(c['pivot']) for c in SOURCE['controls']}
    bones = [(c['name'], c['parent'],
              tuple(a-b for a,b in zip(c['pivot'], absolute_controls[c['parent']])) if c['parent'] else (0,0,0),
              (0,0,0), []) for c in SOURCE['controls']]
    assert [b[0] for b in bones[:1]]==['modelRoot']
    for bone in SOURCE['bones']:
        name='mesh_'+bone['name']
        if bone['parent']:
            parent='mesh_'+bone['parent'];pivot=bone['pivot']
        else:
            parent=bone['controller']
            pivot=tuple(x-y for x,y in zip(bone['pivot'],absolute_controls[parent]))
        cubes=[(c['name'],tuple(c['offset']),tuple(c['size']),tuple(c['uv']),(180,190,196)) for c in bone['cubes']]
        bones.append((name,parent,tuple(pivot),tuple(bone['rotation']),cubes))
    # Tiny lids sample one pale texel; the pose scales them over the eye to blink.
    for name,x in [('leftEyelid',EYELIDS['x']+.015),('rightEyelid',-EYELIDS['x']-.015-EYELIDS['size'][0])]:
        bones.append((name,'mesh_head',tuple(EYELIDS['pivot']),(0,0,0),[
            (name,(x,0,0),tuple(EYELIDS['size']),tuple(EYELIDS['uvs'][name]),(227,229,230))]))
    return bones

BONES = make_bones()

def contact_points():
    # All foot/talon corners expressed in the empty leg controller's frame,
    # following the bent thigh, ankle and toe joints.
    by_name={b['name']:b for b in SOURCE['bones']}
    result=set()
    for name in ('leftFoot','leftTalon'):
        cube=by_name[name]['cubes'][0]
        for dy in (0,1):
            for dz in (0,1):
                y=cube['offset'][1]+dy*cube['size'][1]
                z=cube['offset'][2]+dz*cube['size'][2]
                current=name
                while current:
                    b=by_name[current];a=b['rotation'][0]
                    y,z=y*math.cos(a)-z*math.sin(a),y*math.sin(a)+z*math.cos(a)
                    if current != 'leftThigh':y+=b['pivot'][1];z+=b['pivot'][2]
                    current=b['parent']
                result.add((y,z))
    return sorted(result)

FOOT_CONTACT_POINTS=contact_points()
FOOT_REST_Y=max(y for y,z in FOOT_CONTACT_POINTS)
# Place the model so a planted foot rests exactly on the ground (model y 24).
ADULT_OFFSET_Y=24-ADULT_SCALE*(HIP_Y+FOOT_REST_Y)
BONES[0]=('modelRoot',None,(0,ADULT_OFFSET_Y,0),(0,0,0),[])
FOOT_GROUND_Y=ADULT_OFFSET_Y+ADULT_SCALE*(HIP_Y+FOOT_REST_Y)
WING_REST_PITCH=next(b for b in BONES if b[0]=='mesh_leftWing')[3][0]
WING_REST_ROLL=next(b for b in BONES if b[0]=='mesh_leftWing')[3][2]
EYELID_OPEN_Z=EYELIDS['closed_length']/EYELIDS['size'][2]
EYELID_CLOSE_Y=EYELIDS['closed_height']/EYELIDS['size'][1]-1

FOOT_LOCAL_POINTS = [(kind,dy,cube['offset'][2]+dz*cube['size'][2])
    for kind,name in enumerate(('leftFoot','leftTalon'))
    for cube in [next(b for b in SOURCE['bones'] if b['name']==name)['cubes'][0]]
    for dy in (0,1) for dz in (0,1)]

def contact_y(out,leg):
    side='left' if leg=='leftLeg' else 'right'
    highest=-1e9
    for kind,y,z in FOOT_LOCAL_POINTS:
        foot='mesh_'+side+('Foot' if kind==0 else 'Talon')
        for part in (foot,'mesh_'+side+'Ankle','mesh_'+side+'Thigh',leg):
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
    track('body', 'y', (0,0), (.25,-.17), (.5,0), (.75,-.17), (1,0)),
    track('body', 'x', (0,0), (.20,.22), (.48,0), (.73,-.22), (1,0)),
    track('body', 'roll', (0,0), (.20,-.018), (.48,0), (.73,.018), (1,0)),
    track('lowerNeck', 'pitch', (0,0), (.21,-.055), (.45,.035), (.70,-.045), (1,0)),
    track('lowerNeck', 'yaw', (0,0), (.18,.09), (.36,.09), (.58,-.10), (.78,-.10), (1,0)),
    track('head', 'yaw', (0,0), (.18,.22), (.36,.22), (.58,-.24), (.78,-.24), (1,0)),
    track('head', 'pitch', (0,0), (.18,-.06), (.36,.045), (.58,-.04), (.78,.065), (1,0)),
    track('head', 'roll', (0,0), (.23,.045), (.40,0), (.65,-.04), (.83,0), (1,0)),
    track('leftWing', 'roll', (0,0), (.25,-.022), (.5,0), (.75,-.022), (1,0)),
    track('rightWing', 'roll', (0,0), (.25,.022), (.5,0), (.75,.022), (1,0)),
    track('tail', 'pitch', (0,0), (.25,-.025), (.5,0), (.75,-.025), (1,0)),
    # A small occasional toe/foot adjustment, with no root translation or jump.
    track('leftLeg', 'pitch', (0,0), (.29,0), (.33,-.10), (.38,-.10), (.43,0), (1,0)),
    track('leftLeg', 'y', (0,0), (.29,0), (.33,-.75), (.38,-.75), (.43,0), (1,0)),
    track('rightLeg', 'pitch', (0,0), (.76,0), (.80,-.10), (.85,-.10), (.90,0), (1,0)),
    track('rightLeg', 'y', (0,0), (.76,0), (.80,-.75), (.85,-.75), (.90,0), (1,0)),
]
BLINK = [(0,0), (.20,0), (.215,1), (.235,0), (.67,0), (.685,1), (.705,0), (1,0)]
GAIT_PITCH = [(0,-.34),(.25,0),(.50,.34),(.68,.10),(.84,-.36),(1,-.34)]
GAIT_LIFT = [(0,0),(.50,0),(.65,.9),(.80,1.7),(.94,.25),(1,0)]
GAIT_THIGH = [(0,0),(.50,0),(.68,-.40),(.82,-.27),(.95,-.04),(1,0)]
GAIT_ANKLE = [(0,0),(.50,0),(.68,1.12),(.82,.78),(.95,.09),(1,0)]
GAIT_SWING = [(0,0),(.50,0),(.60,1),(.90,1),(1,0)]
GAIT_TOE = [(0,0),(.50,0),(.68,-.30),(.82,-.15),(1,0)]
# Two head hold/advance cycles per stride. Neck articulation keeps the bill level.
HEAD_STEP = [(0,.20),(.10,.14),(.32,-.13),(.36,-.13),(.47,.20),(.50,.20),
             (.60,.14),(.82,-.13),(.86,-.13),(.97,.20),(1,.20)]
GAIT_BODY = [
    track('body','y',(0,0),(.25,-.16),(.5,0),(.75,-.16),(1,0)),
    track('body','x',(0,0),(.25,-.18),(.5,0),(.75,.18),(1,0)),
    track('body','roll',(0,0),(.25,.025),(.5,0),(.75,-.025),(1,0)),
    track('lowerNeck','pitch',*HEAD_STEP),
    track('upperNeck','pitch',*((t,-v*.65) for t,v in HEAD_STEP)),
    track('head','pitch',*((t,-v*.35) for t,v in HEAD_STEP)),
    track('lowerNeck','z',*((t,-v*1.4) for t,v in HEAD_STEP)),
    track('tail','pitch',(0,0),(.25,.035),(.5,0),(.75,.035),(1,0)),
]
SCAN = [
    track('lowerNeck','pitch',(0,0),(.28,.28),(1,.28)),
    track('upperNeck','pitch',(0,0),(.28,-.20),(1,-.20)),
    track('head','pitch',(0,0),(.28,.30),(1,.30)),
    track('head','yaw',(0,0),(.24,-.16),(.60,.16),(.88,0),(1,0)),
    track('body','pitch',(0,0),(.28,.025),(1,.025)),
]
STRIKE = [
    # The whole neck straightens into a forward thrust; the bill stabs about 60 degrees down.
    track('lowerNeck','pitch',(0,.28),(.38,2.0),(.60,2.0),(1,1.5)),
    track('upperNeck','pitch',(0,-.20),(.38,-1.15),(.60,-1.15),(1,-.85)),
    track('head','pitch',(0,.30),(.38,-.25),(.60,-.25),(1,-.10)),
    track('body','pitch',(0,.025),(.38,.13),(.60,.13),(1,.08)),
    track('body','y',(0,0),(.38,.75),(.60,.75),(1,.45)),
    track('lowerNeck','z',(0,0),(.38,-2.0),(.60,-2.0),(1,-1.2)),
]
RECOVER_STRIKE = [
    track('lowerNeck','pitch',(0,1.5),(.45,.62),(.78,.08),(1,0)),
    track('upperNeck','pitch',(0,-.85),(.45,-.38),(.78,-.05),(1,0)),
    track('head','pitch',(0,-.10),(.26,-.05),(.52,-.48),(.72,-.10),(.88,.08),(1,0)),
    track('mesh_lowerBeak','pitch',(0,0),(.38,.10),(.68,.12),(.85,0),(1,0)),
    track('body','pitch',(0,.08),(.45,.035),(1,0)),
    track('body','y',(0,.45),(.45,.18),(1,0)),
    track('lowerNeck','z',(0,-1.2),(.45,-.45),(1,0)),
]
RECOVER_SCAN = [track(b,c,(0,points[-1][1]),(1,0),sided=side)
                for b,c,side,points in SCAN if points[-1][1] != 0]
PREEN = [
    track('body','x',(0,0),(.20,-.30),(.78,-.30),(1,0),sided=True),
    track('body','roll',(0,0),(.20,-.035),(.78,-.035),(1,0),sided=True),
    # Turn back over the selected shoulder. At a grooming stroke's peak the
    # beak tip meets that wing, rather than floating in front of the neck.
    track('lowerNeck','yaw',(0,0),(.28,-2.3307439),(.80,-2.3307439),(1,0),sided=True),
    track('lowerNeck','pitch',(0,0),(.28,.3325729),(.80,.3325729),(1,0)),
    track('upperNeck','pitch',(0,0),(.28,0),(.80,0),(1,0)),
    track('head','pitch',(0,0),(.28,.58),(.38,.6716038),(.47,.56),(.56,.6716038),(.65,.58),(.74,.6716038),(.82,.58),(1,0)),
    track('leftWing','roll',(0,0),(.25,-.32),(.80,-.32),(1,0)),
    track('rightWing','roll',(0,0),(.25,.12),(.80,.12),(1,0)),
    track('tail','yaw',(0,0),(.25,-.08),(.80,-.08),(1,0),sided=True),
]
STRETCH = [
    track('leftWing','roll',(0,0),(.28,-1.15),(.68,-1.15),(1,0)),
    track('rightWing','roll',(0,0),(.32,1.15),(.72,1.15),(1,0)),
    track('leftWing','yaw',(0,0),(.32,.19),(.70,.19),(1,0)),
    track('rightWing','yaw',(0,0),(.32,-.19),(.70,-.19),(1,0)),
    track('leftWing','pitch',(0,0),(.32,-.13),(.70,-.13),(1,0)),
    track('rightWing','pitch',(0,0),(.32,-.13),(.70,-.13),(1,0)),
    track('lowerNeck','pitch',(0,0),(.32,-.18),(.70,-.18),(1,0)),
    track('upperNeck','pitch',(0,0),(.32,.22),(.70,.22),(1,0)),
    track('head','pitch',(0,0),(.32,-.04),(.70,-.04),(1,0)),
    track('tail','pitch',(0,0),(.32,.20),(.70,.20),(1,0)),
    track('tail','y',(0,0),(.32,-.12),(.70,-.12),(1,0)),
    track('body','pitch',(0,0),(.32,-.03),(.70,-.03),(1,0)),
]
SHAKE = [
    track('body','roll',(0,0),(.18,.09),(.34,-.09),(.50,.075),(.66,-.06),(.80,.03),(1,0)),
    track('lowerNeck','roll',(0,0),(.18,-.10),(.34,.10),(.50,-.08),(.66,.06),(.80,-.03),(1,0)),
    track('head','yaw',(0,0),(.18,.20),(.34,-.20),(.50,.17),(.66,-.12),(.80,.06),(1,0)),
    track('leftWing','roll',(0,0),(.18,-.38),(.34,-.12),(.50,-.32),(.66,-.10),(.80,-.18),(1,0)),
    # Primaries flutter at the wrists as the plumage settles.
    track('mesh_leftWingHand','roll',(0,0),(.18,.20),(.34,-.10),(.50,.18),(.66,-.08),(.80,.10),(1,0)),
    track('mesh_rightWingHand','roll',(0,0),(.18,-.20),(.34,.10),(.50,-.18),(.66,.08),(.80,-.10),(1,0)),
    track('rightWing','roll',(0,0),(.18,.12),(.34,.38),(.50,.10),(.66,.32),(.80,.10),(1,0)),
    track('tail','yaw',(0,0),(.18,-.22),(.34,.22),(.50,-.18),(.66,.12),(.80,-.06),(1,0)),
    track('tail','pitch',(0,0),(.18,.12),(.34,-.10),(.50,.08),(.66,-.06),(.80,.03),(1,0)),
]

# The original cuboids stay intact. These are deltas on the empty animation rig.
FLIGHT_STANCE = [
    track('body','pitch',(0,.70),(1,.70)),
    track('lowerNeck','pitch',(0,-1.0),(1,-1.0)),
    track('upperNeck','pitch',(0,.45),(1,.45)),
    track('head','pitch',(0,-.15),(1,-.15)),
    track('tail','pitch',(0,.45),(1,.45)),
    track('leftLeg','pitch',(0,1.45),(1,1.45)),
    track('rightLeg','pitch',(0,1.45),(1,1.45)),
    track('leftLeg','y',(0,-2.85),(1,-2.85)),
    track('leftLeg','z',(0,2.6),(1,2.6)),
    track('rightLeg','y',(0,-2.85),(1,-2.85)),
    track('rightLeg','z',(0,2.6),(1,2.6)),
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
REACH = {'LOWER_NECK':.90,'UPPER_NECK':-.60,'HEAD':-.30,'BODY':-.15,'TAIL':.20,'LEG':-.45,'DANGLE':.30}
FLIGHT_BODY_PITCH = next(ks[0][1] for b,c,_,ks in FLIGHT_STANCE if (b,c)==('body','pitch'))
# Airborne toes close and point back along the shanks (front toes, hind toe).
TOE_TRAIL = (-1.30, 1.40)
# The foot a resting heron tucks up curls its toes in under it (front toes, hind toe).
REST_TOE_CURL = (1.0, -.5)
FEED = [
    track('body','pitch',(0,0),(.28,.08),(.72,.08),(1,0)),
    track('lowerNeck','pitch',(0,0),(.28,.65),(.45,.55),(.62,.68),(.80,.35),(1,0)),
    track('upperNeck','pitch',(0,0),(.28,.10),(.72,.10),(1,0)),
    track('head','pitch',(0,0),(.28,.56),(.45,.68),(.62,.52),(.80,.20),(1,0)),
    track('mesh_lowerBeak','pitch',(0,0),(.24,.12),(.64,.12),(.82,0),(1,0)),
]
BUILD = [
    track('body','pitch',(0,0),(.18,.06),(.82,.06),(1,0)),
    track('lowerNeck','pitch',(0,0),(.22,.62),(.36,.28),(.52,.66),(.66,.28),(.80,.62),(1,0)),
    track('head','pitch',(0,0),(.22,.40),(.36,.12),(.52,.42),(.66,.12),(.80,.40),(1,0)),
    track('mesh_lowerBeak','pitch',(0,0),(.20,.10),(.30,0),(.48,.10),(.58,0),(.76,.10),(1,0)),
]
WATCH = [
    track('lowerNeck','pitch',(0,0),(.22,-.14),(.72,-.14),(1,0)),
    track('lowerNeck','y',(0,0),(.22,-.35),(.72,-.35),(1,0)),
    track('upperNeck','pitch',(0,0),(.22,-.04),(.72,-.04),(1,0)),
    track('head','pitch',(0,0),(.22,.18),(.72,.18),(1,0)),
    track('lowerNeck','yaw',(0,0),(.25,.16),(.42,.16),(.63,-.13),(.78,-.13),(1,0),sided=True),
    track('head','yaw',(0,0),(.25,.55),(.42,.55),(.63,-.48),(.78,-.48),(1,0),sided=True),
    track('head','roll',(0,0),(.28,.16),(.42,.16),(.65,-.12),(.78,-.12),(1,0),sided=True),
    track('tail','pitch',(0,0),(.35,.06),(.65,-.03),(1,0)),
]
BILL_WIPE = [
    track('body','pitch',(0,0),(.20,.035),(.80,.035),(1,0)),
    track('lowerNeck','pitch',(0,0),(.24,.48),(.78,.48),(1,0)),
    track('lowerNeck','yaw',(0,0),(.24,.64),(.36,.36),(.48,.68),(.60,.36),(.74,.62),(1,0),sided=True),
    track('head','pitch',(0,0),(.24,.38),(.78,.38),(1,0)),
    track('head','roll',(0,0),(.24,.22),(.78,.22),(1,0),sided=True),
    track('head','yaw',(0,0),(.24,.16),(.36,-.1),(.48,.16),(.60,-.1),(.74,.12),(1,0),sided=True),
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
    import re
    return re.sub(r'(?<!^)(?=[A-Z])','_',name).upper()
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
    out[INDEX['mesh_leftWingHand']][2]+=droop;out[INDEX['mesh_rightWingHand']][2]-=droop
    out[INDEX['mesh_leftWingHand']][0]+=sweep;out[INDEX['mesh_rightWingHand']][0]+=sweep

# Sleep: neck folded back into the shoulder feathers and the head laid along the flank with the bill pointing
# back, tucked under that side's wing; the wing rolls out a little and stands slightly off the body to cover it.
# Tuned against the cuboids (art/README.md, "Sleeping tuck"): no head volume inside the wing, at most ~15% of the
# skull nestled into the flank on the side the wing hides, and the bill almost wholly under the wing.
# Yaw, roll and the wing terms mirror per bird.
SLEEP={'LOWER_NECK_PITCH':-2.01,'LOWER_NECK_YAW':.61,'UPPER_NECK_PITCH':-.78,'UPPER_NECK_YAW':-.78,
       'HEAD_PITCH':-.37,'HEAD_YAW':1.17,'HEAD_ROLL':1.05,'WING_ROLL':-.35,'WING_OUT':.83}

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
        flight={'body':body,'tail':body,'neck':retract,'legs':trail}
        reach={'body':0,'tail':0,'neck':stretch*(1-retract),'legs':0}
        dangle=lift*(1-trail);toes=lift;leg_air=lift
    elif phase==9:
        flare=smooth(p/.42);legs=smooth((p-.05)/.35)
        flight={'body':(1-flare)*air,'tail':(1-flare)*air,'neck':(1-flare)*air,'legs':(1-legs)*air}
        reach={'body':flare*air,'tail':flare*air,'neck':flare*air,'legs':legs*air}
        dangle=0;toes=(1-legs)*air;leg_air=(1-smooth((p-.42)/.08))*air
    else:
        flight={'body':air,'tail':air,'neck':air,'legs':air};reach={'body':0,'tail':0,'neck':0,'legs':0}
        dangle=0;toes=air;leg_air=air
    group={'body':'body','tail':'tail','lowerNeck':'neck','upperNeck':'neck','head':'neck','leftLeg':'legs','rightLeg':'legs'}
    for b,c,_,ks in FLIGHT_STANCE:
        out[INDEX[b]][CHANNELS.index(c)]+=sample(0,ks)*flight[group[b]]
    for b,key in [('body','BODY'),('tail','TAIL'),('lowerNeck','LOWER_NECK'),('upperNeck','UPPER_NECK'),('head','HEAD')]:
        out[INDEX[b]][0]+=REACH[key]*reach[group[b]]
    # Flight's neck holds the bill level on the tilted body; while the body tilts ahead of it, so does the head.
    out[INDEX['head']][0]-=FLIGHT_BODY_PITCH*(flight['body']-flight['neck'])
    for side in ('left','right'):
        leg=out[INDEX[side+'Leg']]
        swing=REACH['LEG']*reach['legs']+REACH['DANGLE']*dangle
        leg[0]+=swing
        # Toes close along the shank in the air; planted again they lie flat under a leg still reaching forward.
        out[INDEX['mesh_'+side+'Foot']][0]+=TOE_TRAIL[0]*toes-swing*(1-leg_air)
        out[INDEX['mesh_'+side+'Talon']][0]+=TOE_TRAIL[1]*toes-swing*(1-leg_air)
    return leg_air

def pose(phase=0, phase_ticks=0, time_ticks=0, seed=0, limb_angle=0,
         limb_distance=0, head_yaw=0, head_pitch=0, struck=True, base=True):
    out=[[0.0]*6+[1.0]*3 for _ in BONES]
    out[INDEX['modelRoot']][6:9]=[ADULT_SCALE]*3
    for b in ('leftEyelid','rightEyelid'):out[INDEX[b]][8]=EYELID_OPEN_Z
    duration=PHASE_DURATIONS.get(phase,1)
    p=clamp(phase_ticks/duration)
    action=action_weight(phase,p)
    moving=clamp(limb_distance*5)
    idle=(time_ticks+(seed%997))%160/160
    side=1 if seed%2==0 else -1
    if base:
        apply(out,IDLE,idle,1-action)
        attention=1-.70*action if phase in (10,12) else 1-action
        out[INDEX['head']][1]+=clamp(head_yaw,-.65,.65)*attention
        out[INDEX['head']][0]+=clamp(head_pitch,-.18,.22)*attention
    blink=sample(idle,BLINK) if base else 0
    if phase==11:blink=max(blink,action)
    for b in ('leftEyelid','rightEyelid'):out[INDEX[b]][7]+=EYELID_CLOSE_Y*blink
    phase_clip={1:'SCAN',2:'STRIKE',3:'RECOVER_STRIKE' if struck else 'RECOVER_SCAN',
                4:'PREEN',5:'STRETCH',6:'SHAKE',13:'FEED',14:'BUILD',15:'WATCH',16:'BILL_WIPE'}.get(phase)
    if phase_clip:apply(out,CLIPS[phase_clip],p,side=side)
    if phase==4 and side<0:
        # Mirror the wing being groomed, not the bird's anatomy.
        l=out[INDEX['leftWing']][2];r=out[INDEX['rightWing']][2]
        out[INDEX['leftWing']][2]=-r;out[INDEX['rightWing']][2]=-l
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
        for b in ('mesh_tailLeft','mesh_tailRight'):out[INDEX[b]][0]+=TAIL_FLIGHT_FOLD*fold
        for control,mesh,spread,rest_roll in [('leftWing','mesh_leftWing',roll*air,WING_REST_ROLL),('rightWing','mesh_rightWing',-roll*air,-WING_REST_ROLL)]:
            body=out[INDEX['body']][0];c=math.cos(body);ss=math.sin(body);cr=math.cos(spread);sr=math.sin(spread)
            out[INDEX[control]][0]=math.atan2(-ss*cr,c)
            out[INDEX[control]][1]=math.asin(max(-1,min(1,ss*sr)))
            out[INDEX[control]][2]=math.atan2(c*sr,cr)
            out[INDEX[mesh]][0]-=WING_REST_PITCH*air
            out[INDEX[mesh]][2]-=rest_roll*air
        if phase in (7,9):
            crouch=sample(p,TAKEOFF_CROUCH if phase==7 else LANDING_CROUCH)
            out[INDEX['body']][4]+=crouch
            out[INDEX['leftLeg']][0]-=.14*crouch
            out[INDEX['rightLeg']][0]-=.14*crouch
    if phase in (10,11):
        leg='leftLeg' if side>0 else 'rightLeg'
        out[INDEX[leg]][0]-=.60*action
        out[INDEX[leg]][4]-=2.2*action
        out[INDEX['mesh_leftAnkle' if side>0 else 'mesh_rightAnkle']][0]+=2.3*action
        # The tucked foot curls its toes in under it as it settles into the belly feathers.
        curl=action*action
        out[INDEX['mesh_leftFoot' if side>0 else 'mesh_rightFoot']][0]+=REST_TOE_CURL[0]*curl
        out[INDEX['mesh_leftTalon' if side>0 else 'mesh_rightTalon']][0]+=REST_TOE_CURL[1]*curl
        out[INDEX['body']][3]-=.4*side*action
        out[INDEX['body']][2]-=.025*side*action
        out[INDEX['body']][4]-=.06*math.sin(time_ticks*math.pi/40)*action
        if phase==11:
            # Staged so nothing passes through the wing or body on the way in: the neck folds back first, the
            # head turns aside a little later, and the wing lifts early, briefly higher, then settles.
            fold=min(1.0,action*1.1);turn=clamp((action-.2)/.8)
            lift=min(1.0,action*2)+4*action*(1-action)
            out[INDEX['lowerNeck']][0]+=SLEEP['LOWER_NECK_PITCH']*fold
            out[INDEX['lowerNeck']][1]+=SLEEP['LOWER_NECK_YAW']*side*turn
            out[INDEX['upperNeck']][0]+=SLEEP['UPPER_NECK_PITCH']*fold
            out[INDEX['upperNeck']][1]+=SLEEP['UPPER_NECK_YAW']*side*turn
            out[INDEX['head']][0]+=SLEEP['HEAD_PITCH']*fold
            out[INDEX['head']][1]+=SLEEP['HEAD_YAW']*side*turn
            out[INDEX['head']][2]+=SLEEP['HEAD_ROLL']*side*turn
            wing='leftWing' if side>0 else 'rightWing'
            out[INDEX[wing]][2]+=SLEEP['WING_ROLL']*side*lift
            out[INDEX[wing]][3]+=SLEEP['WING_OUT']*side*lift
    if phase==12:
        clock=idle*math.pi*2;breathing=math.sin(clock*2)
        out[INDEX['body']][4]+=(.6+.08*breathing)*action
        out[INDEX['lowerNeck']][0]+=(.45+.025*breathing)*action
        out[INDEX['head']][0]+=(.25-.025*breathing)*action
        out[INDEX['head']][1]+=.13*math.sin(clock)*action
        out[INDEX['head']][2]+=.025*math.cos(clock)*action
        feathers=(.14+.012*breathing)*action
        out[INDEX['leftWing']][2]-=feathers
        out[INDEX['rightWing']][2]+=feathers
    gait=(limb_angle*.22)%1
    moving*=1-.85*action
    if phase>=7:moving*=1-action
    if moving>0:
        # Remove idle toe adjustments as actual walking takes over.
        if base:
            for b,c,_,ks in IDLE:
                if b in ('leftLeg','rightLeg','body') or b in ('lowerNeck','head') and c=='pitch':
                    out[INDEX[b]][CHANNELS.index(c)]-=sample(idle,ks)*(1-action)*moving
        for b,cycle in [('leftLeg',gait),('rightLeg',(gait+.5)%1)]:
            out[INDEX[b]][0]+=sample(cycle,GAIT_PITCH)*moving
            out[INDEX[b]][4]-=sample(cycle,GAIT_LIFT)*moving
            side_name='left' if b=='leftLeg' else 'right'
            thigh=sample(cycle,GAIT_THIGH)*moving;ankle=sample(cycle,GAIT_ANKLE)*moving
            out[INDEX['mesh_'+side_name+'Thigh']][0]+=thigh
            out[INDEX['mesh_'+side_name+'Ankle']][0]+=ankle
            toe=-(out[INDEX[b]][0]+thigh+ankle)*(1-sample(cycle,GAIT_SWING))*moving+sample(cycle,GAIT_TOE)*moving
            out[INDEX['mesh_'+side_name+'Foot']][0]+=toe
            out[INDEX['mesh_'+side_name+'Talon']][0]+=toe
        apply(out,GAIT_BODY,gait,moving)
    # The neck control inherits torso movement through its parent rig.
    # Keep the low corner of a planted foot on the ground as a leg rotates.
    for b in ('leftLeg','rightLeg'):
        cycle=gait if b=='leftLeg' else (gait+.5)%1
        stance=1-sample(cycle,GAIT_SWING)*moving
        rest=action if phase in (10,11) and b==('leftLeg' if side>0 else 'rightLeg') else 0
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
        ('FLIGHT_BODY_PITCH',FLIGHT_BODY_PITCH),('TOE_TRAIL_FRONT',TOE_TRAIL[0]),('TOE_TRAIL_HIND',TOE_TRAIL[1]),
        ('REST_TOE_CURL_FRONT',REST_TOE_CURL[0]),('REST_TOE_CURL_HIND',REST_TOE_CURL[1])]))
    arrays.append('\n'.join(f'    private static final float SLEEP_{k} = {f(v)};' for k,v in SLEEP.items()))
    leg={b[0]:b for b in BONES}
    assert leg['mesh_leftFoot'][2][2]==0 and leg['mesh_leftAnkle'][2][2]==0, 'the contact solver assumes in-line joints'
    arrays.append('\n'.join(f'    private static final float {name} = {f(value)};' for name,value in [
        ('THIGH_REST',leg['mesh_leftThigh'][3][0]),('ANKLE_REST',leg['mesh_leftAnkle'][3][0]),
        ('TOE_REST',leg['mesh_leftFoot'][3][0]),('HIND_TOE_REST',leg['mesh_leftTalon'][3][0]),
        ('ANKLE_PIVOT_Y',leg['mesh_leftAnkle'][2][1]),('FOOT_PIVOT_Y',leg['mesh_leftFoot'][2][1]),
        ('HIND_TOE_PIVOT_Z',leg['mesh_leftTalon'][2][2])]))
    assert leg['mesh_leftTalon'][2][1]==leg['mesh_leftFoot'][2][1], 'toes share the foot joint height'
    arrays.append('    private static final float[][] FOOT_LOCAL_POINTS = {\n'+',\n'.join('        {'+', '.join(f(x) for x in p)+'}' for p in FOOT_LOCAL_POINTS)+'\n    };')
    for name,tracks in CLIPS.items():
        rows=[]
        for bone,channel,sided,points in tracks:
            values=[INDEX[bone],CHANNELS.index(channel),1 if sided else 0]+[v for pair in points for v in pair]
            rows.append('        {'+', '.join(f(v) for v in values)+'}')
        arrays.append('    private static final float[][] '+name+' = {\n'+',\n'.join(rows)+'\n    };')
    for name,points in [('BLINK',BLINK),('GAIT_PITCH',GAIT_PITCH),('GAIT_LIFT',GAIT_LIFT),('GAIT_THIGH',GAIT_THIGH),('GAIT_ANKLE',GAIT_ANKLE),('GAIT_SWING',GAIT_SWING),('GAIT_TOE',GAIT_TOE),('FLAP',FLAP),('TAKEOFF_FLAP',TAKEOFF_FLAP),('TAKEOFF_CROUCH',TAKEOFF_CROUCH),('LANDING_CROUCH',LANDING_CROUCH)]:
        arrays.append('    private static final float[] '+name+' = {'+', '.join(f(v) for p in points for v in p)+'};')
    template=(ART/'heron_animation.java.in').read_text()
    java=template.replace('/* CONSTANTS */',constants).replace('/* KEYFRAMES */','\n'.join(arrays))
    for name,value in [('EYELID_OPEN_Z',EYELID_OPEN_Z),('EYELID_CLOSE_Y',EYELID_CLOSE_Y),
                       ('WING_REST_ROLL',WING_REST_ROLL),('WING_REST_PITCH',WING_REST_PITCH)]:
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
    eyelid_groups={u for u,g in groups.items() if g['name'] in ('leftEyelid','rightEyelid')}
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
    for bone in SOURCE['bones']:
        for cube in bone['cubes']:
            e=elements[cube['uuid']]
            e.update(box_uv=False,uv_offset=list(cube['uv']))
            e['faces']={side:{'uv':rect,'texture':0} for side,rect in face_uvs(cube['uv'],cube['size']).items()}
    # Eyelids, positioned in the file's own (Blockbench) coordinates.
    root=next(g for g in groups.values() if g['name']=='modelRoot')
    root_java=(-root['origin'][0],24-root['origin'][1],root['origin'][2])
    absolute={}
    for name,parent,pivot,*_ in BONES:
        absolute[name]=add(absolute[parent],pivot) if parent else (0,0,0)
    def to_bb(p):
        q=add(p,root_java);return [-q[0],24-q[1],q[2]]
    head=next(g for g in groups.values() if g['name']=='mesh_head')
    def find(nodes,uuid):
        for node in nodes:
            if isinstance(node,dict):
                if node['uuid']==uuid:return node
                found=find(node['children'],uuid)
                if found:return found
    head_node=find(bb['outliner'],head['uuid'])
    for name,parent,pivot,rotation,cubes in BONES:
        if parent!='mesh_head':continue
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
        head_node['children'].append({'uuid':group['uuid'],'isOpen':True,'children':children})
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


def growth_preview():
    """Preview the renderer's juvenile proportions and entity scale once each."""
    sheet=Image.new('RGB',(1200,600),(239,243,234));d=ImageDraw.Draw(sheet)
    d.text((34,22),'RIVERS AND ROOTS · GROWING UP',font=font(28,True),fill=(28,64,60))
    d.text((34,62),'The same imported model, with gradual growth and juvenile proportions',font=font(16),fill=(84,115,104))
    for i,(label,progress) in enumerate([('NEWLY HATCHED',0.0),('YOUNG HERON',.5),('ADULT',1.0)]):
        data=pose(time_ticks=0)
        juvenile=1-progress
        data[INDEX['body']][6]*=1+.10*juvenile
        data[INDEX['body']][8]*=1+.05*juvenile
        data[INDEX['lowerNeck']][7]*=1-.10*juvenile
        data[INDEX['head']][6]*=1+.14*juvenile
        data[INDEX['head']][7]*=1+.10*juvenile
        data[INDEX['head']][8]*=1+.10*juvenile
        entity_scale=.55+.45*progress
        # LivingEntityRenderer scales before its -1.501-block model translation.
        # Apply that same scale about y=24.016 in this model-coordinate preview.
        data[INDEX['modelRoot']][4]+=(24.016-ADULT_OFFSET_Y)*(1-entity_scale)
        data[INDEX['modelRoot']][6:9]=[ADULT_SCALE*entity_scale]*3
        sheet.paste(preview(data,400,440,label),(i*400,105))
    d.text((34,570),'Original Rivers and Roots grey heron · Textured model preview, not a game capture',font=font(13),fill=(92,116,109))
    sheet.save(ART/'heron-growth-preview.png')


def walking_preview():
    """Side view exposes foot planting, thigh/hock flexion and the neck hold cycle."""
    def walking_pose(progress):
        data=pose(limb_angle=progress/.22,limb_distance=.2,base=False)
        data[INDEX['modelRoot']][1]=-.75
        return data
    sheet=Image.new('RGB',(1440,800),(239,243,234))
    for i in range(8):
        sheet.paste(preview(walking_pose(i/8),360,400,f'STRIDE {i+1}/8'),((i%4)*360,(i//4)*400))
    sheet.save(ART/'heron-walk-contact-sheet.png')
    frames=[preview(walking_pose(i/48),640,540,'HERON · SLOW WADING',
                    'RIVERS AND ROOTS 1.6 · Model animation preview') for i in range(48)]
    frames[0].save(ART/'heron-walk-side-preview.gif',save_all=True,append_images=frames[1:],
                   duration=46,loop=0,optimize=True)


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
    print('Animation curves: finite; all fishing boundaries continuous; gestures return to neutral.')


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
