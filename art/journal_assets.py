#!/usr/bin/env python3
"""Original pixel icons, recipes and advancement data for the field equipment."""
from pathlib import Path
import json
from PIL import Image,ImageDraw
ROOT=Path(__file__).resolve().parents[1]
RES=ROOT/'src/main/resources'
def write(path,value):
 p=RES/path;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(json.dumps(value,indent=2)+'\n')
def icon(name,draw):
 im=Image.new('RGBA',(16,16));d=ImageDraw.Draw(im);draw(d)
 p=RES/f'assets/riversandroots/textures/item/{name}.png';p.parent.mkdir(parents=True,exist_ok=True);im.save(p)
 write(f'assets/riversandroots/models/item/{name}.json',{'parent':'minecraft:item/generated','textures':{'layer0':f'riversandroots:item/{name}'}})
def journal(d):
 d.rectangle((2,1,13,14),fill='#183f3f');d.rectangle((3,2,12,13),fill='#35665c');d.rectangle((2,1,3,14),fill='#936b42')
 d.rectangle((4,12,12,14),fill='#ddd8bd');d.line((5,13,11,13),fill='#b9ad88');d.rectangle((4,2,12,11),fill='#35665c')
 d.line((7,10,9,4),fill='#e4d9ae',width=1);d.line((9,4,11,3),fill='#e4d9ae');d.line((8,7,11,5),fill='#b6d2a1');d.line((7,9,5,7),fill='#99b78d')
 d.rectangle((11,10,12,11),fill='#d6b361')
def staff(d):
 d.line((3,14,11,3),fill='#654429',width=3);d.line((3,14,11,3),fill='#bd9052',width=1)
 d.ellipse((7,0,14,7),fill='#c1a46b');d.ellipse((8,1,13,6),fill='#244b58');d.ellipse((9,2,12,5),fill='#8bc6ce');d.point((10,2),fill='#e3f4e4')
 d.line((4,11,6,12),fill='#f0d191');d.line((6,8,8,9),fill='#f0d191')
icon('field_journal',journal);icon('survey_staff',staff)
recipes={
 'field_journal':{'type':'minecraft:crafting_shapeless','category':'misc','ingredients':[{'item':'minecraft:book'},{'item':'minecraft:feather'},{'item':'riversandroots:reed_bed'}],'result':{'id':'riversandroots:field_journal','count':1}},
 'survey_staff':{'type':'minecraft:crafting_shaped','category':'equipment','pattern':['  A',' B ','B  '],'key':{'A':{'item':'minecraft:amethyst_shard'},'B':{'item':'minecraft:stick'}},'result':{'id':'riversandroots:survey_staff','count':1}}
}
for name,recipe in recipes.items():
 write(f'data/riversandroots/recipe/{name}.json',recipe)
 source='minecraft:book' if name=='field_journal' else 'minecraft:amethyst_shard'
 write(f'data/riversandroots/advancement/recipes/{name}.json',{'parent':'minecraft:recipes/root','criteria':{'has_item':{'trigger':'minecraft:inventory_changed','conditions':{'items':[{'items':source}]}},'has_the_recipe':{'trigger':'minecraft:recipe_unlocked','conditions':{'recipe':f'riversandroots:{name}'}}},'requirements':[['has_item','has_the_recipe']],'rewards':{'recipes':[f'riversandroots:{name}']}})
advancements=[('field_notes','Field Notes','Open a field journal or survey a freshwater site.','riversandroots:field_journal',None,0),('green_banks','Green Banks','Complete the survey table’s mixed bank planting challenge.','riversandroots:marsh_iris','field_notes',20),('open_channel','Room for the River','Keep open water and reduce constructed barriers.','riversandroots:rushes','green_banks',20),('living_river','A Living River','Complete the connected river survey challenges and collect a plaque.','riversandroots:river_steward_plaque','open_channel',100)]
for name,title,description,item,parent,xp in advancements:
 display={'icon':{'id':item},'title':{'text':title},'description':{'text':description},'frame':'challenge' if name=='living_river' else 'task','show_toast':True,'announce_to_chat':False,'hidden':False}
 if parent is None:display['background']='minecraft:textures/gui/advancements/backgrounds/stone.png'
 value={'display':display,'criteria':{'complete':{'trigger':'minecraft:impossible'}},'requirements':[['complete']]}
 if parent:value['parent']=f'riversandroots:restoration/{parent}'
 if xp:value['rewards']={'experience':xp}
 write(f'data/riversandroots/advancement/restoration/{name}.json',value)
localization={'item.riversandroots.field_journal':'Field Journal','item.riversandroots.survey_staff':'River Survey Staff','item.riversandroots.field_journal.tip':'Use to read discoveries, surveys and restoration progress.','item.riversandroots.survey_staff.tip':'Use on a riverbank or water to survey this stretch.','item.riversandroots.survey_staff.sneak_tip':'Sneak-use: open a nearby River Survey Table'}
for lang in ('en_us','en_gb'):
 p=RES/f'assets/riversandroots/lang/{lang}.json';data=json.loads(p.read_text());data.update(localization);p.write_text(json.dumps(data,indent=2)+'\n')
print('Generated field equipment icons, recipes, and restoration advancements')
