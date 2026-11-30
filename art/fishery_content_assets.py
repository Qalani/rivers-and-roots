#!/usr/bin/env python3
"""Current 1.16 recipes and registry-facing assets; legacy cores remain save-compatible."""
from pathlib import Path
import json

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / 'src/main/resources/data'
ASSETS = ROOT / 'src/main/resources/assets/riversandroots'

def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + '\n')

def recipe(name, pattern, key):
    write(DATA/f'riversandroots/recipe/{name}.json', {
        'type':'minecraft:crafting_shaped', 'category':'misc', 'pattern':pattern, 'key':key,
        'result':{'id':'riversandroots:'+name,'count':1}})
    write(DATA/f'riversandroots/advancement/recipes/{name}.json', {
        'parent':'minecraft:recipes/root',
        'criteria':{'has_fishery':{'trigger':'minecraft:inventory_changed','conditions':{'items':[{'items':[
            'riversandroots:sustainable_fishery', 'riversandroots:sustainable_fishery_2',
            'riversandroots:sustainable_fishery_3', 'riversandroots:sustainable_fishery_4', 'riversandroots:fishery_dock']}]} }},
        'requirements':[['has_fishery']], 'rewards':{'recipes':['riversandroots:'+name]}})

def main():
    I=lambda name:{'item':name}
    T=lambda name:{'tag':name}
    recipe('fishery_landing', ['CSC','LDL','PPP'], {'C':I('minecraft:copper_ingot'),'S':I('minecraft:string'),
        'L':T('minecraft:logs'),'D':I('riversandroots:fishery_dock'),'P':T('minecraft:planks')})
    recipe('fishery_dock', ['SCS','LTL','PPP'], {'S':I('minecraft:string'),'C':I('minecraft:copper_ingot'),
        'L':T('minecraft:logs'),'T':I('riversandroots:beaver_tooth'),'P':T('minecraft:planks')})
    recipe('fishery_scanner', ['RRR','CAC','LSL'], {'R':I('riversandroots:thatch'),'C':I('minecraft:copper_ingot'),
        'A':I('minecraft:amethyst_shard'),'L':T('minecraft:logs'),'S':I('minecraft:spyglass')})
    recipe('fishery_catch_store', ['RCR','LBL','PPP'], {'R':I('riversandroots:reed_bed'),'C':I('minecraft:copper_ingot'),
        'L':T('minecraft:logs'),'B':I('minecraft:barrel'),'P':T('minecraft:planks')})
    for tier in range(2,5):
        name='sustainable_fishery_'+str(tier)
        (DATA/f'riversandroots/recipe/{name}.json').unlink(missing_ok=True)
        (DATA/f'riversandroots/advancement/recipes/{name}.json').unlink(missing_ok=True)
        write(DATA/f'riversandroots/loot_table/blocks/{name}.json', {'type':'minecraft:block','pools':[{'rolls':1,
            'entries':[{'type':'minecraft:item','name':'riversandroots:sustainable_fishery'}],
            'conditions':[{'condition':'minecraft:survives_explosion'}]}]})
    for language in ['en_us','en_gb']:
        path=ASSETS/f'lang/{language}.json'
        values=json.loads(path.read_text())
        for suffix in ['', '_2', '_3', '_4']: values['block.riversandroots.sustainable_fishery'+suffix]='Sustainable Fishery'
        values.update({'block.riversandroots.fishery_landing':'Fishery Landing',
            'block.riversandroots.fishery_dock':'Fishery Dock',
            'block.riversandroots.fishery_scanner':'Fishery Scanner Canopy',
            'block.riversandroots.fishery_catch_store':'Fishery Catch Store'})
        write(path,values)
    path=DATA/'minecraft/tags/block/mineable/axe.json'
    values=json.loads(path.read_text())
    for name in ['fishery_landing','fishery_dock','fishery_scanner','fishery_catch_store']:
        if 'riversandroots:'+name not in values['values']: values['values'].append('riversandroots:'+name)
    write(path,values)

if __name__=='__main__': main()
