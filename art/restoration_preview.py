#!/usr/bin/env python3
"""Render original restoration blocks and the actual faster takeoff pose curve.

These are software asset/model previews, not screenshots of the live survey
camera. The camera UI is deliberately not mocked by this renderer.
"""
from pathlib import Path
from PIL import Image, ImageDraw
from wetland_preview import render, font
import generate_heron as g

ROOT=Path(__file__).resolve().parents[1]

def content_sheet():
    sheet=Image.new('RGB',(1200,490),(239,243,234));d=ImageDraw.Draw(sheet)
    d.text((28,22),'RIVERS AND ROOTS · RIVER RESTORATION',font=font(28,True),fill=(28,64,60))
    d.text((28,62),'Craft a survey table. Shape riffles. Add sheltered wetland edges.',font=font(17),fill=(84,115,104))
    for i,(label,name,caption) in enumerate([
        ('RIVER SURVEY TABLE','river_survey_table','Live camera survey workstation'),
        ('RIFFLE GRAVEL','riffle_gravel','Stable, plantable riverbed material'),
        ('BRUSHWOOD BUNDLE','brushwood_bundle','Passable, waterloggable edge cover')]):
        sheet.paste(render(name,400,300),(i*400,110));draw=ImageDraw.Draw(sheet)
        draw.text((i*400+22,112),label,font=font(19,True),fill=(30,63,61))
        draw.text((i*400+22,408),caption,font=font(15),fill=(84,115,104))
    ImageDraw.Draw(sheet).text((28,462),'Original block assets · Software model preview, not an in-game camera capture',font=font(13),fill=(92,116,109))
    sheet.save(ROOT/'art/restoration-content-preview.png')

def takeoff():
    # Same time progression as the model: one-second takeoff, then normal cruise.
    frames=[]
    segments=[('READY',0,12),('POWERED TAKEOFF',7,20),('CRUISING',8,28)]
    elapsed=104
    for label,phase,ticks in segments:
        for index in range(ticks):
            data=g.pose(phase,index,time_ticks=elapsed+index,seed=0)
            frames.append(g.preview(data,640,540,label,'RIVERS AND ROOTS 1.4 · Actual model / pose curves · 20 frames per second'))
        elapsed+=ticks
    frames[0].save(ROOT/'art/heron-takeoff-preview.gif',save_all=True,append_images=frames[1:],duration=50,loop=0,optimize=True)
    sheet=Image.new('RGB',(1200,840),(239,243,234));d=ImageDraw.Draw(sheet)
    d.text((30,20),'HERON TAKEOFF · THREE POWER STROKES',font=font(27,True),fill=(28,64,60))
    for i,(tick,label) in enumerate([(2,'PLANTED ANTICIPATION'),(3,'WINGS RAISED'),(5,'FIRST DOWNSTROKE'),
                                    (9,'RECOVERY STROKE'),(11,'SECOND DOWNSTROKE'),(17,'THIRD DOWNSTROKE')]):
        data=g.pose(7,tick,time_ticks=104+tick,seed=0)
        sheet.paste(g.preview(data,400,360,label),(i%3*400,70+i//3*370))
    ImageDraw.Draw(sheet).text((30,815),'Original model: ***REMOVED*** / ***REMOVED*** · New Rivers and Roots animation · Software preview',font=font(13),fill=(92,116,109))
    sheet.save(ROOT/'art/heron-takeoff-preview.png')

if __name__=='__main__':
    content_sheet();takeoff()
    print('Rendered restoration-content-preview.png and actual-pose takeoff PNG/GIF.')
