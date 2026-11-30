#!/usr/bin/env python3
"""Editable native Minecraft geometry for dyeable Riverkeeper boat pennants.

All texture pixels remain in their original vanilla/mod atlases. This generator
adds cuboids and UV references only; it does not alter or copy raster textures.
Run from any directory: python3 art/riverkeeper_pennant_assets.py
"""
from pathlib import Path
import copy
import json

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/riversandroots"
DATA = ROOT / "src/main/resources/data"
TEXTURES = {
    "wood": "riversandroots:block/fishery_weathered_timber",
    "copper": "riversandroots:block/fishery_patinated_copper",
    "rope": "riversandroots:block/fishery_rope",
    "cloth": "minecraft:block/white_wool",
    "stitch": "minecraft:block/sandstone_top",
    "eye": "riversandroots:block/fishery_wet_timber",
    "particle": "minecraft:block/white_wool",
}


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2) + "\n")


def box(name, start, end, material, tint=False, omit=()):
    dx, dy, dz = (end[i] - start[i] for i in range(3))
    spans = {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy),
             "west": (dz, dy), "up": (dx, dz), "down": (dx, dz)}
    faces = {}
    for face, (u, v) in spans.items():
        if face in omit:
            continue
        faces[face] = {"texture": "#" + material, "uv": [0, 0, min(16, u * 2), min(16, v * 2)]}
        if tint:
            faces[face]["tintindex"] = 0
    return {"name": name, "from": start, "to": end, "faces": faces}


def model(elements):
    return {"parent": "minecraft:block/block", "ambientocclusion": False,
            "textures": TEXTURES, "elements": elements}


def translated(elements, offset):
    result = copy.deepcopy(elements)
    for part in result:
        for key in ("from", "to"):
            part[key] = [round(part[key][axis] + offset[axis], 6) for axis in range(3)]
    return result


mast = [
    box("mast_foot", [-.35, 0, -.35], [.35, .55, .35], "wood"),
    box("timber_mast", [-.18, .55, -.18], [.18, 9.35, .18], "wood", omit=("up", "down")),
    box("copper_finial", [-.28, 9.35, -.28], [.28, 9.8, .28], "copper", omit=("down",)),
    box("lower_lashing", [-.24, 6.00, -.24], [.24, 6.35, .24], "rope"),
    box("upper_lashing", [-.24, 8.95, -.24], [.24, 9.30, .24], "rope"),
]
root = [box("dyed_cloth_root", [-.065, 0, 0], [.065, 3.2, 1.55], "cloth", True, ("south",))]
middle = [
    box("cloth_middle_upper_taper", [-.065, .25, 0], [.065, 2.95, .775], "cloth", True, ("north", "south")),
    box("cloth_middle_lower_taper", [-.065, .50, .775], [.065, 2.70, 1.55], "cloth", True, ("north", "south")),
]
tip = [
    box("cloth_tip_outer", [-.065, .75, 0], [.065, 2.45, .52], "cloth", True, ("north", "south")),
    box("cloth_tip_middle", [-.065, 1.00, .52], [.065, 2.20, 1.04], "cloth", True, ("north", "south")),
    box("cloth_tip_point", [-.065, 1.25, 1.04], [.065, 1.95, 1.55], "cloth", True, ("north",)),
]

# Raised embroidery has distinct X planes: no coplanar overlays, including the eye.
emblem = []
for name, y0, y1, z0, z1 in [
    ("fish_body", 1.20, 1.90, .55, 1.05),
    ("fish_nose", 1.40, 1.70, .30, .55),
    ("fish_fin", 1.90, 2.12, .70, .95),
    ("fish_tail_upper", 1.72, 2.00, 1.05, 1.32),
    ("fish_tail_lower", 1.10, 1.38, 1.05, 1.32),
    ("fish_tail_join", 1.38, 1.72, 1.05, 1.16),
]:
    emblem.append(box(name, [-.092, y0, z0], [.092, y1, z1], "stitch",
                      omit=("up", "down", "north", "south")))
emblem.append(box("fish_eye", [-.112, 1.57, .49], [.112, 1.74, .64], "eye",
                  omit=("up", "down", "north", "south")))

for name, parts in {"mast": mast, "root": root, "middle": middle, "tip": tip, "emblem": emblem}.items():
    write(ASSETS / f"models/block/riverkeeper_pennant_{name}.json", model(parts))

# Inventory model reuses the actual unposed parts. The tint provider colours cloth only.
all_parts = mast + translated(root + emblem, [0, 6.1, .24])
all_parts += translated(middle, [0, 6.1, .24 + 1.55])
all_parts += translated(tip, [0, 6.1, .24 + 3.10])
item = model(translated(all_parts, [8, 3.1, 5.55]))
item["display"] = {
    "gui": {"rotation": [12, 58, 0], "translation": [-.8, 0, 0], "scale": [1.25, 1.25, 1.25]},
    "ground": {"translation": [0, 2, 0], "scale": [.65, .65, .65]},
    "fixed": {"rotation": [0, 90, 0], "scale": [1, 1, 1]},
    "thirdperson_righthand": {"rotation": [0, 90, 0], "translation": [0, 2, 0], "scale": [.85, .85, .85]},
    "firstperson_righthand": {"rotation": [0, 110, 0], "translation": [0, 1, 0], "scale": [.8, .8, .8]},
}
write(ASSETS / "models/item/riverkeeper_boat_pennant.json", item)

write(DATA / "riversandroots/recipe/riverkeeper_boat_pennant.json", {
    "type": "minecraft:crafting_shaped", "category": "misc", "pattern": ["SW", "TC"],
    "key": {"S": {"item": "minecraft:stick"}, "W": {"tag": "minecraft:wool"},
            "T": {"item": "minecraft:string"}, "C": {"item": "minecraft:copper_ingot"}},
    "result": {"id": "riversandroots:riverkeeper_boat_pennant", "count": 2},
})
write(DATA / "riversandroots/advancement/recipes/decorations/riverkeeper_boat_pennant.json", {
    "parent": "minecraft:recipes/root",
    "criteria": {
        "has_wool": {"trigger": "minecraft:inventory_changed", "conditions": {
            "items": [{"items": "#minecraft:wool"}]}},
        "has_the_recipe": {"trigger": "minecraft:recipe_unlocked", "conditions": {
            "recipe": "riversandroots:riverkeeper_boat_pennant"}},
    },
    "requirements": [["has_wool", "has_the_recipe"]],
    "rewards": {"recipes": ["riversandroots:riverkeeper_boat_pennant"]},
})

print("Generated 5 pennant parts, 1 tinted item model, 1 recipe and its recipe-book unlock.")
