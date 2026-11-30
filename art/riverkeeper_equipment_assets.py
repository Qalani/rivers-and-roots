#!/usr/bin/env python3
"""Original pixel inventory art for the Riverkeeper set, matching existing mod icons."""
from pathlib import Path
import json
from PIL import Image, ImageDraw, ImageFont
ROOT=Path(__file__).resolve().parents[1]
ASSETS=ROOT/'src/main/resources/assets/riversandroots'
EDGE='#203c35'; DARK='#34594d'; GREEN='#557c65'; LIGHT='#85aa7b'; PALE='#bad0a0'; GOLD='#d9b956'; BROWN='#967046'
def save(name,im):
 im.save(ASSETS/'textures/item'/f'{name}.png')
 (ASSETS/'models/item'/f'{name}.json').write_text(json.dumps({'parent':'minecraft:item/generated','textures':{'layer0':f'riversandroots:item/{name}'}},indent=2)+'\n')
def main():
 icons=[]
 im=Image.new('RGBA',(16,16));d=ImageDraw.Draw(im)
 d.polygon([(4,1),(11,1),(14,4),(14,12),(12,14),(3,14),(1,12),(1,5)],fill=EDGE)
 d.polygon([(4,2),(11,2),(13,5),(13,12),(11,13),(3,13),(2,11),(2,5)],fill=GREEN)
 d.polygon([(5,4),(10,4),(12,6),(12,11),(11,12),(4,12),(3,10),(3,6)],fill=DARK)
 d.polygon([(5,6),(10,6),(11,8),(11,12),(4,12),(4,8)],fill=EDGE)
 d.line((4,3,10,3,12,5),fill=LIGHT);d.line((3,6,3,10),fill=LIGHT)
 d.line((4,13,11,13),fill=GOLD);d.point((11,3),fill=PALE)
 save('riverkeeper_hood',im);icons.append(('Riverkeeper Hood','Longer underwater breathing',im))
 im=Image.new('RGBA',(16,16));d=ImageDraw.Draw(im)
 d.polygon([(3,2),(5,1),(10,1),(12,2),(15,5),(14,9),(12,9),(12,15),(3,15),(3,9),(1,9),(0,5)],fill=EDGE)
 d.polygon([(3,3),(5,2),(10,2),(12,3),(14,5),(13,8),(11,7),(11,14),(4,14),(4,7),(2,8),(1,5)],fill=GREEN)
 d.polygon([(5,2),(7,5),(8,5),(10,2),(9,2),(7,3),(6,2)],fill=DARK)
 d.line((7,5,7,13),fill=BROWN,width=2);d.line((4,11,11,11),fill=BROWN)
 d.rectangle((9,6,10,7),fill=GOLD);d.line((3,4,2,6),fill=LIGHT)
 d.line((4,13,6,13),fill=LIGHT);d.line((9,13,11,13),fill=LIGHT)
 d.point((7,10),fill=GOLD);d.point((8,10),fill=GOLD)
 save('riverkeeper_coat',im);icons.append(('Riverkeeper Coat','Crouch to brace in currents',im))
 im=Image.new('RGBA',(16,16));d=ImageDraw.Draw(im)
 d.polygon([(3,1),(12,1),(12,14),(8,14),(8,7),(7,7),(7,14),(3,14)],fill=EDGE)
 d.rectangle((4,2,11,5),fill=GREEN);d.rectangle((4,5,6,13),fill=GREEN);d.rectangle((9,5,11,13),fill=GREEN)
 d.line((4,3,11,3),fill=BROWN,width=2);d.point((7,3),fill=GOLD);d.point((8,3),fill=GOLD)
 d.line((4,6,4,11),fill=LIGHT);d.line((9,6,9,11),fill=LIGHT)
 d.rectangle((4,10,6,12),fill=DARK);d.rectangle((9,10,11,12),fill=DARK)
 d.point((5,10),fill=GOLD);d.point((10,10),fill=GOLD)
 save('riverkeeper_trousers',im);icons.append(('Riverkeeper Trousers','Protection from reed slowness',im))
 for name,title,detail in [('waders','Marsh Waders','Depth Strider III'),('riverbed_spade','Riverbed Spade','Faster riverbed excavation')]:
  icons.append((title,detail,Image.open(ASSETS/'textures/item'/f'{name}.png').convert('RGBA')))
 preview=Image.new('RGB',(1200,340),'#e8e9d9');d=ImageDraw.Draw(preview)
 font=ImageFont.truetype('DejaVuSans.ttf',14);heading=ImageFont.truetype('DejaVuSans-Bold.ttf',24)
 d.text((24,18),'RIVERS AND ROOTS · RIVERKEEPER EQUIPMENT',font=heading,fill=EDGE)
 d.text((24,54),'Restore river quality to earn Marks. Four worn pieces unlock Quiet Approach while crouching.',font=font,fill=DARK)
 for i,(title,detail,icon) in enumerate(icons):
  x=16+i*238;d.rounded_rectangle((x,86,x+223,308),radius=10,fill='#f8f5e8')
  large=icon.resize((112,112),Image.Resampling.NEAREST);preview.paste(large,(x+55,101),large)
  d.text((x+111,239),title,font=font,fill=EDGE,anchor='mm')
  d.text((x+111,268),detail,font=font,fill=DARK,anchor='mm')
 d.text((24,322),'Original 16px inventory artwork · Worn clothing uses Minecraft leather armour and the set’s green dye.',font=font,fill=DARK)
 preview.save(ROOT/'art/riverkeeper-equipment-preview.png');preview.save(ROOT/'art/restoration-rewards-preview.png')
 gear=['riverkeeper_hood','riverkeeper_coat','riverkeeper_trousers']
 merge={'language':{
  'item.riversandroots.riverkeeper_hood':'Riverkeeper Hood',
  'item.riversandroots.riverkeeper_coat':'Riverkeeper Coat',
  'item.riversandroots.riverkeeper_trousers':'Riverkeeper Trousers',
  'item.riversandroots.riverkeeper_hood.tip':'Breathe longer underwater while this hood is worn.',
  'item.riversandroots.riverkeeper_coat.tip':'Crouch to brace against water currents.',
  'item.riversandroots.riverkeeper_trousers.tip':'Reed Beds do not slow you while these are worn.',
  'item.riversandroots.riverkeeper_set.tip':'Full Riverkeeper set + crouching: Quiet Approach to herons and beavers.',
  'item.riversandroots.riverkeeper_set.repair':'Repair with leather.',
  'item.riversandroots.reed_planter':'Retired Reed Planter',
  'item.riversandroots.watershed_staff':'Retired Watershed Staff',
  'item.riversandroots.waders.tip':'Riverkeeper boots with Depth Strider III when redeemed.',
 },'item_tags':{
  'minecraft:dyeable':['riversandroots:'+i for i in gear],
  'minecraft:head_armor':['riversandroots:riverkeeper_hood'],
  'minecraft:chest_armor':['riversandroots:riverkeeper_coat'],
  'minecraft:leg_armor':['riversandroots:riverkeeper_trousers'],
  'minecraft:enchantable/head_armor':['riversandroots:riverkeeper_hood'],
  'minecraft:enchantable/chest_armor':['riversandroots:riverkeeper_coat'],
  'minecraft:enchantable/leg_armor':['riversandroots:riverkeeper_trousers'],
  'minecraft:enchantable/durability':['riversandroots:'+i for i in gear],
 },'remove_from_item_tags':{'minecraft:enchantable/durability':['riversandroots:reed_planter','riversandroots:watershed_staff']},
 'common_mixins':['RiverkeeperCurrentMixin']}
 (ROOT.parent/'tooling/riverkeeper-merges.json').write_text(json.dumps(merge,indent=2,ensure_ascii=False)+'\n')
 print('Generated three original item icons, a set preview, and root merge instructions.')
if __name__=='__main__':main()
