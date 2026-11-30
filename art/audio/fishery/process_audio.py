#!/usr/bin/env python3
"""Rebuild the CC0 fishery sound excerpts. Needs ffmpeg/ffprobe and the documented source files.
Run from this source directory; optional --output supplies a different assets sound directory.
Source files are unchanged. Different takes/crops provide variation; there are no pitch-only duplicates.
"""
from pathlib import Path
import array, argparse, hashlib, json, math, subprocess
P=Path(__file__).resolve().parent
DEFAULT=Path(__file__).resolve().parents[3] / 'src/main/resources/assets/riversandroots/sounds'
a=argparse.ArgumentParser();a.add_argument('--output',type=Path,default=DEFAULT);args=a.parse_args();OUT=args.output
sources=json.loads((P/'sources.json').read_text())
for name in ['wood_source.json','splash_source.json']:
 if (P/name).exists():sources.append(json.loads((P/name).read_text()))
sources={s['key']:s for s in sources if 'error' not in s}
clips=[]
def add(path,key,start,length,pitch=1.0,source_member=None,peak=-7.0):
 clips.append(dict(path=path+'.ogg',source=key,start_seconds=start,length_seconds=length,pitch_rate=pitch,source_member=source_member,target_peak_dbfs=peak))
# Three distinct short recorded takes for each social family. No words are added.
add('crew/greeting_1','crew_thought',.58,.72,1.12)
add('crew/greeting_2','crew_agree',.51,.77,1.12)
add('crew/greeting_3','crew_little_grunts',.06,.40,1.14)
add('crew/handover_1','crew_agree',2.77,.73,1.12)
add('crew/handover_2','crew_agree',4.58,.70,1.12)
add('crew/handover_3','crew_little_grunts',.96,.51,1.14)
add('crew/chat_1','crew_little_grunts',2.72,.83,1.14)
add('crew/chat_2','crew_grumble',.35,1.10,1.14)
add('crew/chat_3','crew_grumble',3.24,1.10,1.14)
add('crew/grumble_1','crew_grumble',1.46,1.14,1.10)
add('crew/grumble_2','crew_grumble',6.03,1.14,1.10)
add('crew/grumble_3','crew_grumble',8.43,1.14,1.10)
add('crew/cheer_1','tiny_laugh',.16,.61,1.0)
add('crew/cheer_2','tiny_laugh',.79,.81,1.0)
add('crew/cheer_3','crew_chuckle',.13,.70,1.12)
add('crew/surprised_1','crew_gasp1',.09,.52,1.12)
add('crew/surprised_2','crew_gasp4',.06,.63,1.12)
add('crew/surprised_3','crew_little_grunts',5.68,.55,1.14)
# Separate strokes from a real gently rowed wooden boat, never a motor loop.
for i,start in enumerate([9.20,22.78,32.48,38.98],1):add(f'skiff/paddle_{i}','skiff_rowing',start,1.10,peak=-10.0)
add('skiff/creak_1','skiff_creak',.0,1.64,peak=-10.0)
add('skiff/creak_2','skiff_rowing',3.82,1.16,peak=-10.0)
add('skiff/creak_3','skiff_rowing',18.62,1.16,peak=-10.0)
for i,name in enumerate(['impactwood11.mp3.flac','impactwood12.mp3.flac','impactwood14.mp3.flac'],1):
 add(f'skiff/bump_{i}','wood_pack',.0,.91,source_member='wood_pack/'+name,peak=-8.0)
add('skiff/moor_1','skiff_creak',.0,.61,peak=-11.0)
add('skiff/moor_2','skiff_creak',.64,.96,peak=-11.0)
add('skiff/moor_3','skiff_rowing',45.52,1.12,peak=-11.0)
# Filled after unpacking the downloaded ezwa archive; pick three distinct original clips.
if (P/'water_splash_pack').exists():
 files=sorted(f for f in (P/'water_splash_pack').iterdir() if f.suffix.lower() in ('.wav','.ogg','.flac','.mp3'))
 for i,f in enumerate(files[:3],1):
  duration=float(json.loads(subprocess.check_output(['ffprobe','-v','quiet','-show_format','-of','json',str(f)]))['format']['duration'])
  add(f'skiff/splash_{i}','water_splash_pack',0,min(1.5,duration),source_member='water_splash_pack/'+f.name,peak=-9.0)

def run(cmd,**kw):return subprocess.run(cmd,check=True,capture_output=True,**kw)
def decode(path,filters=None,start=None,length=None):
 cmd=['ffmpeg','-v','error']
 if start is not None:cmd+=['-ss',str(start)]
 if length is not None:cmd+=['-t',str(length)]
 cmd+=['-i',str(path)]
 cmd+=['-ac','1','-ar','44100']
 if filters:cmd+=['-af',filters]
 cmd+=['-f','f32le','-'];data=run(cmd).stdout;x=array.array('f');x.frombytes(data);return x

def stats(x):
 peak=max(abs(f) for f in x);rms=math.sqrt(sum(f*f for f in x)/len(x));return peak,rms
for c in clips:
 source=sources[c['source']];f=P/c['source_member'] if c['source_member'] else P/Path(source['file']).name
 duration=c['length_seconds']/c['pitch_rate'];hp=110 if c['path'].startswith('crew/') else 65
 filters=f"aresample=44100,highpass=f={hp},lowpass=f=6500,asetrate={round(44100*c['pitch_rate'])},aresample=44100,afade=t=in:d=0.012,afade=t=out:st={max(0,duration-.045):.6f}:d=0.045"
 x=decode(f,filters,c['start_seconds'],c['length_seconds']);peak,rms=stats(x)
 assert peak>.001,(c['path'],'empty or silent crop')
 gain=(10**(c['target_peak_dbfs']/20))/peak
 output=OUT/c['path'];output.parent.mkdir(parents=True,exist_ok=True)
 cmd=['ffmpeg','-v','error','-y','-ss',str(c['start_seconds']),'-t',str(c['length_seconds']),'-i',str(f),'-ac','1','-ar','44100','-af',filters+f',volume={gain:.10f}','-c:a','libvorbis','-q:a','4','-map_metadata','-1',str(output)]
 run(cmd);y=decode(output);out_peak,out_rms=stats(y);actual_duration=len(y)/44100
 assert out_peak < 10**(-3/20),(c['path'],'unsafe decoded peak',out_peak)
 if c['path'].startswith('crew/'):assert actual_duration<=1.2,(c['path'],actual_duration)
 c.update(file=str(output),duration_seconds=round(actual_duration,6),decoded_peak_dbfs=round(20*math.log10(out_peak),3),decoded_rms_dbfs=round(20*math.log10(out_rms),3),channels=1,sample_rate=44100,codec='vorbis',vorbis_quality=4,filters=filters+f',volume={gain:.10f}',sha256=hashlib.sha256(output.read_bytes()).hexdigest(),source_sha256=source['sha256'],source_member_sha256=hashlib.sha256(f.read_bytes()).hexdigest(),bytes=output.stat().st_size)
 print(c['path'],c['duration_seconds'],c['decoded_peak_dbfs'],flush=True)
assert len({c['sha256'] for c in clips})==len(clips),'Duplicate outputs'
used=sorted(set(c['source'] for c in clips))
manifest={'description':'Short spatial mono fishery audio, edited from verified CC0 human and foley recordings. Numeric processing QA only; in-game human listening remains necessary.','sources':[sources[k] for k in used],'clips':clips,'event_reuse':{'crew.hurt':['crew/surprised_1','crew/surprised_2','crew/surprised_3']},'validation':{'unique_hashes':True,'all_mono':True,'all_44100_hz':True,'all_vorbis':True,'decoded_peak_below_minus_3_dbfs':True,'crew_max_duration_seconds':max(c['duration_seconds'] for c in clips if c['path'].startswith('crew/')),'total_clips':len(clips),'total_bytes':sum(c['bytes'] for c in clips)}}
(P/'processed.json').write_text(json.dumps(manifest,indent=2)+'\n')
