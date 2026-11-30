#!/usr/bin/env python3
"""Reproducible edited animal sound crops. Original creators/licenses in sources.json.
No source is a claimed authentic beaver/vole vocal recording: those voices use
credited, deliberately stylised rodent/guinea-pig/voice foley. Heron cries are real.
"""
from pathlib import Path
import argparse, hashlib, json, subprocess
import numpy as np

parser=argparse.ArgumentParser()
parser.add_argument('--sources',type=Path,default=Path(__file__).resolve().parent)
parser.add_argument('--output',type=Path,default=Path(__file__).resolve().parents[3] / 'src/main/resources/assets/riversandroots/sounds')
a=parser.parse_args(); source_root=a.sources; out=a.output
sources={v['id']:v for v in json.loads((source_root/'sources.json').read_text())}
# destination, source id, source start/end seconds, playback-rate multiplier,
# post-edit peak target in dBFS, highpass Hz, lowpass Hz, description
clips=[
 ('heron/call_1','heron_dobroide',3.84,4.34,1.0,-7.0,240,8500,'Separate quiet grey-heron croak'),
 ('heron/call_2','heron_dobroide',4.63,5.20,1.0,-7.0,240,8500,'Separate quiet grey-heron croak'),
 ('heron/call_3','heron_dobroide',5.43,6.00,1.0,-7.0,240,8500,'Separate quiet grey-heron croak'),
 ('heron/hurt_1','heron_dobroide',1.02,1.79,1.0,-6.0,180,9000,'Sharp grey-heron cry used for an alert/reaction'),
 ('heron/hurt_2','heron_dobroide',2.94,3.49,1.0,-6.0,180,9000,'Separate grey-heron cry used for an alert/reaction'),
 ('heron/hurt_3','heron_dobroide',6.40,7.04,1.0,-6.0,180,9000,'Separate grey-heron cry used for an alert/reaction'),
 ('heron/flap_1','wing_flaps',0.06,0.52,1.0,-10.0,90,9000,'First isolated wing-flap foley take'),
 ('heron/flap_2','wing_flaps',0.63,1.18,1.0,-10.0,90,9000,'Second isolated wing-flap foley take'),
 ('beaver/chatter_1','rodent_chatter',1.43,2.32,0.74,-10.0,180,5500,'Stylised pitched-down rodent voice foley, first phrase'),
 ('beaver/chatter_2','rodent_chatter',3.55,4.70,0.72,-10.0,180,5500,'Stylised pitched-down rodent voice foley, second phrase'),
 ('beaver/chatter_3','rodent_chatter',6.00,7.15,0.76,-10.0,180,5500,'Stylised pitched-down rodent voice foley, third phrase'),
 ('beaver/chatter_4','rodent_chatter',7.64,8.45,0.70,-10.0,180,5500,'Stylised pitched-down rodent voice foley, fourth phrase'),
 ('beaver/hurt_1','rodent_chatter',9.24,10.09,0.78,-7.0,180,6500,'Separate sharper rodent foley phrase for reaction'),
 ('beaver/hurt_2','rodent_chatter',10.53,11.73,0.79,-7.0,180,6500,'Separate sharper rodent foley phrase for reaction'),
 ('beaver/hurt_3','rodent_chatter',14.00,15.02,0.77,-7.0,180,6500,'Separate sharper rodent foley phrase for reaction'),
 ('beaver/gnaw_1','gnaw_wood',0.30,1.70,0.92,-10.0,160,7000,'Wood-gnawing foley first section'),
 ('beaver/gnaw_2','gnaw_wood',5.50,7.05,0.94,-10.0,160,7000,'Wood-gnawing foley second section'),
 ('beaver/gnaw_3','gnaw_wood',10.44,11.65,0.90,-10.0,160,7000,'Wood-gnawing foley third section'),
 ('beaver/eat_1','gnaw_rusk',1.40,2.83,0.90,-11.0,130,7500,'Real rodent crunching, first meal excerpt'),
 ('beaver/eat_2','gnaw_rusk',5.50,6.55,0.91,-11.0,130,7500,'Real rodent crunching, second meal excerpt'),
 ('beaver/eat_3','gnaw_rusk',10.95,12.10,0.93,-11.0,130,7500,'Real rodent crunching, third meal excerpt'),
 ('beaver/snore_1','snore',0.80,2.35,1.17,-12.0,90,5000,'First soft snore, lightly raised for whimsical animal foley'),
 ('beaver/snore_2','snore',5.77,7.32,1.14,-12.0,90,5000,'Second soft snore, lightly raised for whimsical animal foley'),
 ('beaver/snore_3','snore',10.90,12.23,1.19,-12.0,90,5000,'Third soft snore, lightly raised for whimsical animal foley'),
 ('water_vole/squeak_1','rodent_whistle',0.0,0.25,1.0,-12.0,500,11000,'Guinea-pig whistle adapted as a small vole squeak'),
 ('water_vole/squeak_2','rodent_chatter',12.39,13.05,1.12,-12.0,450,8500,'Short separate rodent voice foley phrase for a vole'),
 ('water_vole/squeak_3','rodent_chatter',15.23,15.60,1.08,-12.0,450,8500,'Short separate rodent voice foley phrase for a vole'),
 ('water_vole/nibble_1','gnaw_rusk',7.95,9.17,1.12,-13.0,240,8500,'Small rodent nibbling, first distinct section'),
 ('water_vole/nibble_2','gnaw_rusk',13.22,14.10,1.15,-13.0,240,8500,'Small rodent nibbling, second distinct section'),
 ('water_vole/nibble_3','gnaw_rusk',14.42,15.99,1.10,-13.0,240,8500,'Small rodent nibbling, third distinct section'),
]
if 'wing_flap_stubb2' in sources:
 clips.append(('heron/flap_3','wing_flap_stubb2',0.0,1.166,0.95,-10.0,90,9000,'Separate large-coat wing-flap foley'))
elif 'bird_wings_ienba' in sources:
 # Choose a temporal section only after waveform inspection; deliberately not guessed.
 pass

results=[]
for name, sid, start, end, rate, target, hipass, lopass, desc in clips:
 src=source_root/Path(sources[sid]['file']).name
 duration=(end-start)/rate
 filters=[f'atrim=start={start:.5f}:end={end:.5f}','asetpts=PTS-STARTPTS','aformat=channel_layouts=mono',f'highpass=f={hipass}',f'lowpass=f={lopass}']
 # Quiet wind/room hiss; target crops already exclude long ambient lead-ins.
 if sid in {'heron_dobroide','gnaw_wood','gnaw_rusk','rodent_chatter'}:
  filters.append('afftdn=nr=9:nf=-50:tn=0')
 if rate!=1.0: filters += ['aresample=44100',f'asetrate={int(44100*rate)}','aresample=44100']
 filters += [f'afade=t=in:d={min(0.012,duration/12):.6f}',f'afade=t=out:st={duration-min(.045,duration/6):.6f}:d={min(.045,duration/6):.6f}']
 af=','.join(filters)
 decode=['ffmpeg','-v','error','-i',str(src),'-af',af,'-ac','1','-ar','44100','-f','f32le','-']
 x=np.frombuffer(subprocess.check_output(decode),dtype='<f4').copy()
 assert len(x)>3000 and np.isfinite(x).all(),(name,len(x))
 peak=float(np.max(np.abs(x))); assert peak>1e-6,(name,peak)
 gain=10**(target/20)/peak;x*=gain
 dst=out/(name+'.ogg');dst.parent.mkdir(parents=True,exist_ok=True)
 encode=['ffmpeg','-v','error','-y','-f','f32le','-ar','44100','-ac','1','-i','-','-c:a','libvorbis','-q:a','4','-map_metadata','-1',str(dst)]
 subprocess.run(encode,input=x.astype('<f4').tobytes(),check=True)
 checked=np.frombuffer(subprocess.check_output(['ffmpeg','-v','error','-i',str(dst),'-f','f32le','-ac','1','-ar','44100','-']),dtype='<f4')
 decoded_peak=float(np.max(np.abs(checked))); rms=float(np.sqrt(np.mean(checked**2)))
 assert decoded_peak<=10**(-3/20),(name,decoded_peak)
 assert rms>0.0001,(name,'silence')
 data=dst.read_bytes()
 results.append(dict(output=name+'.ogg',source_id=sid,source_file=src.name,source_sha256=sources[sid]['sha256'],source_start_seconds=start,source_end_seconds=end,playback_rate=rate,ffmpeg_filter=af,linear_gain=gain,normalization_peak_dbfs=target,encoder='libvorbis',quality=4,channels=1,sample_rate=44100,duration_seconds=round(len(checked)/44100,6),decoded_peak_dbfs=round(20*np.log10(decoded_peak),3),decoded_rms_dbfs=round(20*np.log10(rms),3),bytes=len(data),sha256=hashlib.sha256(data).hexdigest(),description=desc,license=sources[sid]['license']))
 print(name,round(len(checked)/44100,2),round(20*np.log10(decoded_peak),1))
(source_root/'processed.json').write_text(json.dumps({'sample_rate':44100,'channels':1,'codec':'vorbis','clips':results},indent=2)+'\n')
print(f'{len(results)} clips, {sum(v["bytes"] for v in results)} bytes; decoded peaks <= -3 dBFS, all finite/non-silent')
