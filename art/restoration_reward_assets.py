#!/usr/bin/env python3
"""Original 16px pixel icons for the functional restoration reward tools.

These code-native assets extend the existing mod art pipeline. No imported
heron files or shared language/tag files are changed by this generator.
"""
from pathlib import Path
import json
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/riversandroots'
OUTLINE = '#263f39'
WOOD = '#9c743b'
WOOD_LIGHT = '#d0ae63'
GOLD = '#d9b956'
TEAL = '#65b9b0'
PALE = '#b5d9cd'


def save(name, image, handheld=True):
    folder = ASSETS / 'textures/item'
    folder.mkdir(parents=True, exist_ok=True)
    image.save(folder / f'{name}.png')
    folder = ASSETS / 'models/item'
    folder.mkdir(parents=True, exist_ok=True)
    (folder / f'{name}.json').write_text(json.dumps({
        'parent': 'minecraft:item/handheld' if handheld else 'minecraft:item/generated',
        'textures': {'layer0': f'riversandroots:item/{name}'},
    }, indent=2) + '\n')


def shaft(draw, a, b):
    draw.line((*a, *b), fill=OUTLINE, width=4)
    draw.line((*a, *b), fill=WOOD, width=2)
    draw.line((a[0], a[1]-1, b[0], b[1]-1), fill=WOOD_LIGHT)


def main():
    images = []
    im = Image.new('RGBA', (16, 16)); d = ImageDraw.Draw(im)
    shaft(d, (2, 14), (10, 6))
    d.polygon([(8, 7), (8, 3), (10, 2), (13, 3), (14, 6), (12, 9)], fill=OUTLINE)
    d.polygon([(9, 5), (10, 3), (12, 4), (13, 6), (11, 8)], fill=TEAL)
    d.line((10, 5, 10, 1), fill='#8aad5c', width=2)
    d.line((10, 4, 7, 1), fill='#6f914b')
    d.line((11, 4, 14, 1), fill='#a5c876')
    d.line((7, 8, 9, 10), fill=GOLD, width=2)
    save('reed_planter', im); images.append(('Reed Planter', '3 x 3 planting', im))

    im = Image.new('RGBA', (16, 16)); d = ImageDraw.Draw(im)
    shaft(d, (2, 14), (10, 6))
    d.polygon([(8, 4), (11, 1), (14, 1), (15, 4), (14, 7), (11, 9), (8, 6)], fill=OUTLINE)
    d.polygon([(9, 4), (11, 2), (13, 2), (14, 4), (13, 6), (11, 8), (9, 6)], fill=TEAL)
    d.line((10, 4, 12, 2, 13, 2), fill=PALE)
    d.line((10, 6, 13, 3), fill='#398b88')
    d.line((7, 7, 9, 9), fill=GOLD, width=2)
    save('riverbed_spade', im); images.append(('Riverbed Spade', 'Underwater work', im))

    im = Image.new('RGBA', (16, 16)); d = ImageDraw.Draw(im)
    for x in (1, 9):
        d.polygon([(x, 1), (x+4, 1), (x+4, 10), (x+6, 11), (x+6, 14), (x, 14)], fill=OUTLINE)
        d.rectangle((x+1, 2, x+3, 11), fill='#60826a')
        d.rectangle((x+1, 11, x+5, 13), fill='#466656')
        d.line((x+1, 3, x+3, 3), fill=GOLD)
        d.line((x+1, 5, x+1, 10), fill='#8fa578')
        d.line((x+1, 12, x+5, 12), fill='#72b3a8')
        d.line((x+1, 14, x+5, 14), fill='#182c29')
    save('waders', im, False); images.append(('Marsh Waders', 'Depth Strider III', im))

    im = Image.new('RGBA', (16, 16)); d = ImageDraw.Draw(im)
    shaft(d, (2, 14), (10, 6))
    d.line((7, 7, 5, 3, 8, 0, 12, 0, 15, 3, 13, 7, 10, 8), fill=OUTLINE, width=2)
    d.line((7, 6, 6, 3, 9, 1, 12, 1, 14, 3, 12, 6), fill=GOLD)
    d.polygon([(10, 1), (12, 4), (11, 6), (9, 6), (8, 4)], fill='#3c8785')
    d.line((10, 2, 11, 4, 10, 5), fill=PALE)
    d.line((4, 11, 6, 13), fill=GOLD, width=2)
    d.point((14, 8), fill=TEAL); d.point((5, 1), fill='#a8c174')
    save('watershed_staff', im); images.append(('Watershed Staff', '5 x 5 planting + tending', im))

    preview = Image.new('RGB', (960, 300), '#e8e9d9'); draw = ImageDraw.Draw(preview)
    font = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf', 16)
    title = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf', 23)
    draw.text((28, 17), 'Rivers and Roots — Restoration Tools', fill='#253f35', font=title)
    draw.text((28, 49), 'Original 16px inventory icons · Small / Medium / Large / Huge rewards', fill='#587361', font=font)
    for i, (name, purpose, icon) in enumerate(images):
        x = i*232 + 16
        draw.rounded_rectangle((x, 83, x+218, 278), radius=9, fill='#f7f5e8')
        preview.paste(icon.resize((112, 112), Image.Resampling.NEAREST), (x+53, 95), icon.resize((112, 112), Image.Resampling.NEAREST))
        draw.text((x+109, 221), name, fill='#253f35', font=font, anchor='mm')
        draw.text((x+109, 249), purpose, fill='#587361', font=font, anchor='mm')
    preview.save(ROOT/'art/restoration-rewards-preview.png')

    merge = {
        'language': {
            'item.riversandroots.reed_planter': 'Reed Planter',
            'item.riversandroots.riverbed_spade': 'Riverbed Spade',
            'item.riversandroots.waders': 'Marsh Waders',
            'item.riversandroots.watershed_staff': 'Watershed Staff',
            'item.riversandroots.reed_planter.tip': 'Use on a bank: plant off-hand wetland plants in 3×3.',
            'item.riversandroots.reed_planter.repair_tip': 'Repair with bamboo.',
            'item.riversandroots.riverbed_spade.tip': 'Diamond-speed shovel; faster work while submerged.',
            'item.riversandroots.riverbed_spade.repair_tip': 'Hold in the main hand. Repair with diamonds.',
            'item.riversandroots.waders.tip': 'Restoration boots awarded with Depth Strider III.',
            'item.riversandroots.waders.repair_tip': 'Repair with leather.',
            'item.riversandroots.watershed_staff.tip': 'Plant off-hand wetland plants, flowers or saplings in 5×5.',
            'item.riversandroots.watershed_staff.tend_tip': 'Off-hand bone meal tends nearby Rushes and Marsh Iris.',
            'item.riversandroots.watershed_staff.repair_tip': 'Repair with amethyst shards.',
            'item.riversandroots.reed_planter.supplies': 'Put Reed Beds, Rushes, Marsh Iris, sugar cane or seagrass in your off hand.',
            'item.riversandroots.watershed_staff.supplies': 'Off hand: wetland plants, flowers, saplings or bone meal.',
            'item.riversandroots.planter.no_space': 'No suitable reachable plants or planting spaces here.',
            'item.riversandroots.planter.planted': 'Planted %s plants.',
            'item.riversandroots.planter.tended': 'Tended %s wetland plants.',
        },
        'item_tags': {
            'minecraft:shovels': ['riversandroots:riverbed_spade'],
            'minecraft:foot_armor': ['riversandroots:waders'],
            'minecraft:enchantable/foot_armor': ['riversandroots:waders'],
            'minecraft:dyeable': ['riversandroots:waders'],
            'minecraft:enchantable/durability': ['riversandroots:reed_planter', 'riversandroots:watershed_staff'],
        },
        'gametest_entrypoint': 'dev.riversandroots.test.RestorationRewardGameTests',
        'reward_contract': {
            'factory': 'RestorationContent.rewardStack(int tierOrdinal, ServerWorld world)',
            'ordinals': {'0': 'reed_planter', '1': 'riverbed_spade', '2': 'waders', '3': 'watershed_staff'},
            'notes': 'Use the factory for waders to supply native Depth Strider III. No crafting recipes: these are earned restoration rewards.',
        },
    }
    target = ROOT.parent/'tooling/restoration-reward-merges.json'
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(json.dumps(merge, indent=2, ensure_ascii=False)+'\n')
    print('Generated four original reward icons, models, preview and shared merge manifest.')


if __name__ == '__main__':
    main()
