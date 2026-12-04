#!/usr/bin/env python3
"""Editable native meshes and resources for the Riverkeeper building collection.

Run from anywhere with Python 3 and Pillow. Geometry is authored as named
cuboids, exposed surfaces are clipped against their solid union, then bridge
and hide surfaces are cut into their actual owning block cells. No world model
extends outside its host block. Existing original project textures and vanilla
material references retain their provenance; the sign atlas rearranges only
the project's original weathered timber, rope and copper sprites.
"""
from __future__ import annotations

import copy
import hashlib
import json
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/riversandroots"
DATA = ROOT / "src/main/resources/data/riversandroots"
ART = ROOT / "art/riverkeeper_buildings"
EPS = 1e-7
TEXTURES = {
    "wood": "riversandroots:block/fishery_weathered_timber",
    "wet": "riversandroots:block/fishery_wet_timber",
    "rope": "riversandroots:block/fishery_rope",
    "copper": "riversandroots:block/fishery_aged_copper",
    "patina": "riversandroots:block/fishery_patinated_copper",
    "reed": "riversandroots:block/thatch",
    "woven": "riversandroots:block/woven_reed_mat",
    "wicker": "riversandroots:block/wicker",
    "rushes": "riversandroots:block/rushes",
    "brushwood": "riversandroots:block/brushwood",
    "soil": "minecraft:block/mud",
    "glow": "minecraft:block/ochre_froglight_side",
    "particle": "riversandroots:block/fishery_weathered_timber",
}
DISPLAY = {
    "gui": {"rotation": [30, 225, 0], "translation": [0, 0, 0], "scale": [.68, .68, .68]},
    "ground": {"translation": [0, 3, 0], "scale": [.28, .28, .28]},
    "fixed": {"rotation": [0, 180, 0], "scale": [.55, .55, .55]},
    "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [.35, .35, .35]},
    "thirdperson_lefthand": {"rotation": [75, 225, 0], "translation": [0, 2.5, 0], "scale": [.35, .35, .35]},
    "firstperson_righthand": {"rotation": [0, 45, 0], "scale": [.4, .4, .4]},
    "firstperson_lefthand": {"rotation": [0, 225, 0], "scale": [.4, .4, .4]},
}
# face: normal axis, upper plane, U axis, V axis, U reversed, V reversed
FACES = {
    "west": (0, False, 2, 1, False, True),
    "east": (0, True, 2, 1, True, True),
    "down": (1, False, 0, 2, False, True),
    "up": (1, True, 0, 2, False, False),
    "north": (2, False, 0, 1, True, True),
    "south": (2, True, 0, 1, False, True),
}
FACING = [("north", 0), ("east", 90), ("south", 180), ("west", 270)]
BRIDGE_OFFSETS = [(0, 0, 0), (0, 0, -1), (0, 0, 1), (0, 1, 0), (0, 1, -1), (0, 1, 1)]
HIDE_OFFSETS = [(0, 0, 0)]
HIDE_OFFSETS += [(x, 0, z) for z in range(-1, 2) for x in range(-1, 2) if (x, z) != (0, 0)]
HIDE_OFFSETS += [(x, y, z) for y in (1, 2) for z in range(-1, 2) for x in range(-1, 2)
                 if (x, z) not in ((0, 0), (0, -1))]
HIDE_OFFSETS += [(x, 3, z) for z in range(-1, 2) for x in range(-1, 2)]


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n")


def box(name, lo, hi, material):
    lo, hi = list(lo), list(hi)
    faces = {}
    for face, (_, _, u, v, _, _) in FACES.items():
        faces[face] = {"texture": "#" + material,
                       "uv": [0, 0, min(16, hi[u] - lo[u]), min(16, hi[v] - lo[v])]}
    return {"name": name, "from": lo, "to": hi, "faces": faces}


def crop_face(piece, face, rectangle):
    """Crop a face without stretching or flipping its original texel mapping."""
    _, _, u, v, flip_u, flip_v = FACES[face]
    result = copy.deepcopy(piece)
    a, b, c, d = rectangle
    info = copy.deepcopy(piece["faces"][face])
    uv = info["uv"]
    ur = [(a - piece["from"][u]) / (piece["to"][u] - piece["from"][u]),
          (c - piece["from"][u]) / (piece["to"][u] - piece["from"][u])]
    vr = [(b - piece["from"][v]) / (piece["to"][v] - piece["from"][v]),
          (d - piece["from"][v]) / (piece["to"][v] - piece["from"][v])]
    if flip_u:
        ur = [1 - ur[1], 1 - ur[0]]
    if flip_v:
        vr = [1 - vr[1], 1 - vr[0]]
    info["uv"] = [uv[0] + ur[0] * (uv[2] - uv[0]), uv[1] + vr[0] * (uv[3] - uv[1]),
                  uv[0] + ur[1] * (uv[2] - uv[0]), uv[1] + vr[1] * (uv[3] - uv[1])]
    result["from"][u], result["to"][u] = a, c
    result["from"][v], result["to"][v] = b, d
    result["faces"] = {face: info}
    return result


def subtract(rectangle, cover):
    a, b, c, d = rectangle
    x, y, z, w = cover
    left, right, low, high = max(a, x), min(c, z), max(b, y), min(d, w)
    if right - left <= EPS or high - low <= EPS:
        return [rectangle]
    return [r for r in [(a, b, left, d), (right, b, c, d), (left, b, right, low), (left, high, right, d)]
            if r[2] - r[0] > EPS and r[3] - r[1] > EPS]


def shell(pieces):
    """Expose the union only; first-authored face owns an exact shared plane."""
    result = []
    for i, piece in enumerate(pieces):
        if "rotation" in piece:
            result.append(copy.deepcopy(piece))
            continue
        for face, (axis, upper, u, v, _, _) in FACES.items():
            if face not in piece["faces"]:
                continue
            plane = piece["to" if upper else "from"][axis]
            patches = [(piece["from"][u], piece["from"][v], piece["to"][u], piece["to"][v])]
            for j, cover in enumerate(pieces):
                if i == j or "rotation" in cover:
                    continue
                qlo, qhi = cover["from"][axis], cover["to"][axis]
                occludes = qlo <= plane + EPS and qhi > plane + EPS if upper else qlo < plane - EPS and qhi >= plane - EPS
                duplicate = j < i and abs(cover["to" if upper else "from"][axis] - plane) < EPS
                if not (occludes or duplicate):
                    continue
                rectangle = (cover["from"][u], cover["from"][v], cover["to"][u], cover["to"][v])
                patches = [r for patch in patches for r in subtract(patch, rectangle)]
                if not patches:
                    break
            for n, patch in enumerate(patches):
                exposed = crop_face(piece, face, patch)
                exposed["name"] = piece["name"] + "_" + face + "_" + str(n)
                result.append(exposed)
    return result


def model(elements, particle="wood"):
    textures = {**TEXTURES, "particle": TEXTURES[particle]}
    return {"parent": "minecraft:block/block", "ambientocclusion": True,
            "textures": textures, "display": DISPLAY, "elements": elements}


def export(name, elements, particle="wood"):
    write(ASSETS / f"models/block/{name}.json", model(elements, particle))


def editable(name, elements):
    write(ART / f"{name}.json", {"credit": "Rivers and Roots — original editable native geometry",
                                "texture_size": [16, 16], **model(elements)})


def to_cell(elements, offset):
    origin = [n * 16 for n in offset]
    out = []
    for element in elements:
        assert "rotation" not in element, "Structural surfaces must be axis aligned before cell clipping"
        for face in element["faces"]:
            axis, upper, u, v, _, _ = FACES[face]
            normal_overlap = min(element["to"][axis], origin[axis] + 16) - max(element["from"][axis], origin[axis])
            if normal_overlap <= EPS:
                continue
            plane = element["to" if upper else "from"][axis]
            if plane < origin[axis] - EPS or plane > origin[axis] + 16 + EPS:
                continue
            rectangle = [max(element["from"][u], origin[u]), max(element["from"][v], origin[v]),
                         min(element["to"][u], origin[u] + 16), min(element["to"][v], origin[v] + 16)]
            if rectangle[2] - rectangle[0] <= EPS or rectangle[3] - rectangle[1] <= EPS:
                continue
            part = crop_face(element, face, rectangle)
            for k in range(3):
                part["from"][k] = max(part["from"][k], origin[k]) - origin[k]
                part["to"][k] = min(part["to"][k], origin[k] + 16) - origin[k]
            out.append(part)
    return out


def miniature(elements, scale):
    parts = copy.deepcopy(elements)
    for part in parts:
        for key in ("from", "to"):
            part[key] = [8 + (part[key][0] - 8) * scale, part[key][1] * scale,
                         8 + (part[key][2] - 8) * scale]
    return parts


def supports(prefix="", x=0, z=0):
    parts = []
    for dx in (1, 13):
        for dz in (1, 13):
            parts.append(box(f"{prefix}pile_{dx}_{dz}", [x + dx, 0, z + dz], [x + dx + 2, 12, z + dz + 2], "wet"))
    for dz in (1, 13):
        parts.append(box(f"{prefix}crossbeam_{dz}", [x + 1, 9.5, z + dz], [x + 15, 12, z + dz + 2], "wet"))
    return parts


def boards(prefix="", x=0, z=0, top=16):
    return [box(f"{prefix}deck_{n}", [x, top - 4, z + n * 4], [x + 16, top, z + n * 4 + 3.87], "wood")
            for n in range(4)]


def boardwalk():
    parts = supports()
    parts += boards()
    # Inlaid tie heads are cut into the deck surface, never drawn coplanar over it.
    pins = [box(f"copper_peg_{x}_{z}", [x, 15.7, z], [x + .65, 16, z + .65], "copper")
            for x in (1.2, 14.1) for z in (1.5, 5.5, 9.5, 13.5)]
    return pins + parts


def corner():
    parts = supports()
    # Four nested L planks turn the grain/joinery at a real corner.
    for n in range(4):
        edge = n * 4
        parts.append(box(f"turn_cross_plank_{n}", [edge, 12, edge], [16, 16, edge + 3.87], "wood"))
        if edge + 4 < 16:
            parts.append(box(f"turn_return_plank_{n}", [edge, 12, edge + 4], [edge + 3.87, 16, 16], "wood"))
    accents = [box("outer_copper_corner_x", [12.1, 15.72, 14.9], [15.55, 16, 15.55], "patina"),
               box("outer_copper_corner_z", [14.9, 15.72, 12.1], [15.55, 16, 14.9], "patina")]
    for n in range(4):
        accents.append(box(f"turn_pin_{n}", [n * 4 + 1.5, 15.7, n * 4 + 1.5],
                           [n * 4 + 2.15, 16, n * 4 + 2.15], "copper"))
    return accents + parts


def steps():
    parts = []
    for n in range(4):
        z, y = n * 4, (n + 1) * 4
        parts += [box(f"step_tread_{n}", [0, y - 2, z], [16, y, z + 4], "wood"),
                  box(f"left_stringer_{n}", [1, 0, z], [3, y - 2, z + 4], "wet"),
                  box(f"right_stringer_{n}", [13, 0, z], [15, y - 2, z + 4], "wet")]
        for x in (1.4, 14):
            parts.insert(0, box(f"tread_pin_{n}_{x}", [x, y - .25, z + 1.4], [x + .6, y, z + 2], "copper"))
    return parts


def footbridge():
    parts, accents = [], []
    for z in (-16, 0, 16):
        parts += supports(f"bridge_{z}_", z=z) + boards(f"bridge_{z}_", z=z)
        for x in (0, 15):
            # Each upper rail stays inside its real one-pixel collision strip.
            for dz in (1.5, 13):
                parts.append(box(f"rail_post_{x}_{z}_{dz}", [x, 16, z + dz], [x + 1, 28, z + dz + 1.5], "wood"))
                accents.append(box(f"post_cap_{x}_{z}_{dz}", [x, 27, z + dz], [x + 1, 28, z + dz + 1.5], "patina"))
                accents.append(box(f"post_binding_{x}_{z}_{dz}", [x, 20, z + dz], [x + 1, 21, z + dz + 1.5], "rope"))
            parts.append(box(f"handrail_{x}_{z}", [x, 25.6, z], [x + 1, 27, z + 16], "wood"))
            for dz, height in [(0, 20.7), (4, 20.2), (8, 20.2), (12, 20.7)]:
                parts.append(box(f"rope_rail_{x}_{z}_{dz}", [x + .15, height, z + dz],
                                 [x + .85, height + .55, z + dz + 4], "rope"))
    return accents + parts


def railing_side():
    """One edge of the standalone Railing, along the north edge: the footbridge's own rail, standing on the deck."""
    parts, accents = [], []
    for dx in (1.5, 13):
        parts.append(box(f"rail_post_{dx}", [dx, 0, 0], [dx + 1.5, 12, 1], "wood"))
        accents.append(box(f"post_cap_{dx}", [dx, 11, 0], [dx + 1.5, 12, 1], "patina"))
        accents.append(box(f"post_binding_{dx}", [dx, 4, 0], [dx + 1.5, 5, 1], "rope"))
    parts.append(box("handrail", [0, 9.6, 0], [16, 11, 1], "wood"))
    for dx, height in [(0, 4.7), (4, 4.2), (8, 4.2), (12, 4.7)]:
        parts.append(box(f"rope_rail_{dx}", [dx, height, .15], [dx + 4, height + .55, .85], "rope"))
    return accents + parts


def viewing_hide():
    parts, accents = [], []
    for z in (-16, 0, 16):
        for x in (-16, 0, 16):
            parts += supports(f"hide_{x}_{z}_", x, z) + boards(f"hide_{x}_{z}_", x, z)
    # All wall segments are exactly two pixels thick at the outside edge.
    for x, _, z in HIDE_OFFSETS[9:16]:
        lo_x, lo_z = x * 16, z * 16
        walls = []
        if x:
            wall_x = lo_x if x < 0 else lo_x + 14
            walls.append(([wall_x, 16, lo_z], [wall_x + 2, 48, lo_z + 16]))
        if z:
            wall_z = lo_z if z < 0 else lo_z + 14
            walls.append(([lo_x, 16, wall_z], [lo_x + 16, 48, wall_z + 2]))
        for n, (lo, hi) in enumerate(walls):
            for ya, yb, material, label in [(16, 18, "wood", "base"), (18, 30, "woven", "reed_panel"),
                                            (30, 34, "wood", "viewing_sill"), (46, 48, "wood", "lintel")]:
                a, b = list(lo), list(hi)
                a[1], b[1] = ya, yb
                parts.append(box(f"wall_{x}_{z}_{n}_{label}", a, b, material))
        if x and z:
            px, pz = lo_x if x < 0 else lo_x + 13, lo_z if z < 0 else lo_z + 13
            parts.insert(0, box(f"corner_post_{x}_{z}", [px, 16, pz], [px + 3, 48, pz + 3], "wood"))
            for y in (19, 44):
                accents.append(box(f"corner_lashing_{x}_{z}_{y}", [px, y, pz], [px + 3, y + .8, pz + 3], "rope"))
        if z == -1:
            px = -2 if x < 0 else 16
            parts.insert(0, box(f"door_jamb_{x}", [px, 16, -16], [px + 2, 48, -14], "wood"))
    # The roof follows the exact collider profile: 24 two-pixel thatch courses.
    for x in range(-16, 32, 2):
        across = x + 17
        top = 48 + 3 + 9 * (1 - abs(across - 24) / 24)
        for z in (-16, 0, 16):
            parts.append(box(f"roof_sheaf_{x}_{z}", [x, 48, z], [x + 2, top, z + 16], "reed"))
    for z in (-16, 0, 16):
        for x in (-16, 30):
            accents.append(box(f"roof_edge_binding_{x}_{z}", [x, 48, z], [x + 2, 49, z + 16], "rope"))
    for z in (-16, 30):
        accents.append(box(f"roof_end_fascia_{z}", [-16, 48, z], [32, 49, z + 2], "wood"))
    # A small fish-shaped copper badge is inlaid in the front gable.
    accents += [box("riverkeeper_fish_body", [4.4, 50.2, -16], [10.6, 52.2, -15.6], "patina"),
                box("riverkeeper_fish_nose", [3.4, 50.7, -16], [4.4, 51.7, -15.6], "patina"),
                box("riverkeeper_fish_tail_upper", [10.6, 51.2, -16], [12.2, 52.8, -15.6], "copper"),
                box("riverkeeper_fish_tail_lower", [10.6, 49.6, -16], [12.2, 51.2, -15.6], "copper")]
    return accents + parts


def habitat_basket():
    # Open wicker sides surround soil and brushwood; planting is visibly rooted.
    parts = [box("basket_base", [2, 0, 2], [14, 1.7, 14], "wicker"),
             box("basket_west", [2, 1.7, 2], [3.4, 8.5, 14], "wicker"),
             box("basket_east", [12.6, 1.7, 2], [14, 8.5, 14], "wicker"),
             box("basket_north", [3.4, 1.7, 2], [12.6, 8.5, 3.4], "wicker"),
             box("basket_south", [3.4, 1.7, 12.6], [12.6, 8.5, 14], "wicker"),
             box("root_soil", [3.4, 1.7, 3.4], [12.6, 7.8, 12.6], "soil"),
             box("brushwood_refuge", [4, 7.8, 4], [12, 8.3, 12], "brushwood")]
    trim = [box("woven_rim_west", [2, 8.5, 2], [3.4, 10, 14], "rope"),
            box("woven_rim_east", [12.6, 8.5, 2], [14, 10, 14], "rope"),
            box("woven_rim_north", [3.4, 8.5, 2], [12.6, 10, 3.4], "rope"),
            box("woven_rim_south", [3.4, 8.5, 12.6], [12.6, 10, 14], "rope")]
    for x in (2, 13):
        trim += [box(f"handle_end_{x}_a", [x, 10, 6], [x + 1, 11.6, 6.7], "rope"),
                 box(f"handle_end_{x}_b", [x, 10, 9.3], [x + 1, 11.6, 10], "rope"),
                 box(f"handle_grip_{x}", [x, 11, 6.7], [x + 1, 11.6, 9.3], "rope")]
    exposed = shell(trim + parts)
    for n, (cx, cz, width, height) in enumerate([(7, 7, 10, 9), (9, 9, 8, 7)]):
        for angle in (-45, 45):
            leaf = box(f"planted_rushes_{n}_{angle}", [cx - width / 2, 7, cz], [cx + width / 2, 7 + height, cz + .01], "rushes")
            leaf["faces"] = {face: {"texture": "#rushes", "uv": [0, 0, 16, 16]} for face in ("north", "south")}
            leaf["rotation"] = {"origin": [cx, 7, cz], "axis": "y", "angle": angle, "rescale": False}
            leaf["shade"] = False
            exposed.append(leaf)
    return exposed


def lantern(hanging=False):
    dy = 1 if hanging else 0
    parts = [box("warm_reed_light", [5.85, 1 + dy, 5.85], [10.15, 5.85 + dy, 10.15], "glow"),
             box("copper_lamp_base", [5, dy, 5], [11, 1.1 + dy, 11], "copper"),
             box("patina_roof", [5, 5.9 + dy, 5], [11, 7 + dy, 11], "patina")]
    for x in (5, 10.2):
        for z in (5, 10.2):
            parts.append(box(f"reed_cage_{x}_{z}", [x, 1.1 + dy, z], [x + .8, 5.9 + dy, z + .8], "wood"))
    for x in (6, 9.45):
        parts.append(box(f"handle_side_{x}", [x, 7 + dy, 7.6], [x + .55, 9 + dy, 8.4], "copper"))
    parts.append(box("handle_top", [6.55, 8.45 + dy, 7.6], [9.45, 9 + dy, 8.4], "copper"))
    if hanging:
        for i, y in enumerate((9.7, 11.7, 13.7)):
            if i % 2:
                a, b = [7.5, y, 7], [8.5, min(16, y + 2.3), 9]
            else:
                a, b = [7, y, 7.5], [9, min(16, y + 2.3), 8.5]
            parts.append(box(f"hanging_rope_link_{i}", a, b, "rope"))
    return shell(parts)


def marker_item():
    return shell([box("marker_board", [2, 8, 7], [14, 14, 9], "wood"),
                  box("marker_post", [7.3, 0, 7.5], [8.7, 8, 8.5], "wet"),
                  box("reed_bottom_border", [2, 8, 6.98], [14, 8.5, 7], "rope"),
                  box("copper_left_stud", [2.7, 12.9, 6.95], [3.35, 13.55, 7], "patina"),
                  box("copper_right_stud", [12.65, 12.9, 6.95], [13.3, 13.55, 7], "patina")])


def sign_atlas():
    """Pack only existing project art into vanilla's 64×32 sign UV layout."""
    wood = Image.open(ASSETS / "textures/block/fishery_weathered_timber.png").convert("RGBA")
    rope = Image.open(ASSETS / "textures/block/fishery_rope.png").convert("RGBA")
    copper = Image.open(ASSETS / "textures/block/fishery_patinated_copper.png").convert("RGBA")
    image = Image.new("RGBA", (64, 32))
    for x in range(64):
        for y in range(32):
            image.putpixel((x, y), wood.getpixel((x % 16, y % 16)))
    for left in (2, 28):
        for x in range(left, left + 24):
            image.putpixel((x, 13), rope.getpixel((x % 16, 3)))
        for x in (left + 1, left + 22):
            image.putpixel((x, 3), copper.getpixel((3, 3)))
    path = ASSETS / "textures/entity/signs/riverkeeper.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path)
    return {"file": str(path.relative_to(ROOT)), "sha256": hashlib.sha256(path.read_bytes()).hexdigest(),
            "method": "UV atlas assembled from three existing original project sprites; no vanilla pixels"}


def loot(name, item=None, root_only=False):
    conditions = [{"condition": "minecraft:survives_explosion"}]
    if root_only:
        conditions.append({"condition": "minecraft:block_state_property", "block": "riversandroots:" + name,
                           "properties": {"part": "0"}})
    write(DATA / f"loot_table/blocks/{name}.json", {"type": "minecraft:block", "pools": [{
        "rolls": 1, "entries": [{"type": "minecraft:item", "name": "riversandroots:" + (item or name)}],
        "conditions": conditions}]})


def registered(name, elements, particle="wood", facing=True, drop=None):
    export(name, elements, particle)
    write(ASSETS / f"blockstates/{name}.json", {"variants": {
        "facing=" + f: {"model": "riversandroots:block/" + name, "y": r} for f, r in FACING}
        if facing else {"": {"model": "riversandroots:block/" + name}}})
    write(ASSETS / f"models/item/{name}.json", {"parent": "riversandroots:block/" + name})
    loot(name, drop)


def structure(name, raw, offsets, item_scale):
    elements = shell(raw)
    editable(name + "_assembly", raw)
    variants = {}
    for part, offset in enumerate(offsets):
        model_name = name + "_part_" + str(part)
        export(model_name, to_cell(elements, offset))
        for f, r in FACING:
            variants[f"facing={f},part={part}"] = {"model": "riversandroots:block/" + model_name, "y": r}
    write(ASSETS / f"blockstates/{name}.json", {"variants": variants})
    write(ASSETS / f"models/item/{name}.json", model(miniature(elements, item_scale)))
    loot(name, root_only=True)


def railing_loot():
    """One railing back for each side the block holds."""
    write(DATA / "loot_table/blocks/riverkeeper_railing.json", {"type": "minecraft:block", "pools": [{
        "rolls": 1, "entries": [{"type": "minecraft:item", "name": "riversandroots:riverkeeper_railing"}],
        "conditions": [{"condition": "minecraft:survives_explosion"},
                       {"condition": "minecraft:block_state_property", "block": "riversandroots:riverkeeper_railing",
                        "properties": {side: "true"}}]} for side in ("north", "east", "south", "west")]})


def recipe(name, pattern, key, count=1, result=None, material="minecraft:stick"):
    write(DATA / f"recipe/{name}.json", {"type": "minecraft:crafting_shaped", "category": "building",
                                        "pattern": pattern, "key": key,
                                        "result": {"id": "riversandroots:" + (result or name), "count": count}})
    advancement(name, material)


def advancement(name, material):
    write(DATA / f"advancement/recipes/{name}.json", {
        "parent": "minecraft:recipes/root", "criteria": {"has_material": {
            "trigger": "minecraft:inventory_changed", "conditions": {"items": [{"items": [material]}]}}},
        "requirements": [["has_material"]], "rewards": {"recipes": ["riversandroots:" + name]}})


def recipes():
    item = lambda name: {"item": name}
    planks, stick = {"tag": "minecraft:planks"}, item("minecraft:stick")
    board, reed = item("riversandroots:riverkeeper_boardwalk"), item("riversandroots:reed_bed")
    recipe("riverkeeper_boardwalk", ["SSS", "PPP"], {"S": stick, "P": planks}, 6)
    # The Boardwalk Corner is retired: it has no recipe, and old corners turn into straight boardwalks in game.
    recipe("riverkeeper_boardwalk_steps", ["B  ", "BB ", "BBB"], {"B": board}, 4,
           material="riversandroots:riverkeeper_boardwalk")
    recipe("riverkeeper_footbridge", ["S S", "BBB", "PPP"], {"S": stick, "B": board, "P": planks},
           material="riversandroots:riverkeeper_boardwalk")
    recipe("riverkeeper_railing", ["SSS", "STS"], {"S": stick, "T": item("minecraft:string")}, 4,
           material="riversandroots:riverkeeper_boardwalk")
    recipe("riverkeeper_viewing_hide", ["TTT", "P P", "BBB"],
           {"T": item("riversandroots:thatch"), "P": planks, "B": board}, material="riversandroots:thatch")
    recipe("riverkeeper_marker_sign", ["PPP", "RCR", " S "],
           {"P": planks, "R": reed, "C": item("minecraft:copper_ingot"), "S": stick}, 3)
    recipe("riverkeeper_habitat_basket", ["RGR", "RMR", " R "],
           {"R": reed, "G": item("riversandroots:rushes"), "M": item("minecraft:mud")},
           material="riversandroots:reed_bed")
    recipe("riverkeeper_lantern", [" S ", "RTR", " C "],
           {"S": item("minecraft:string"), "R": reed, "T": item("minecraft:torch"), "C": item("minecraft:copper_ingot")},
           2, material="riversandroots:reed_bed")


def language():
    entries = {
        "block.riversandroots.riverkeeper_boardwalk": "Riverkeeper Boardwalk",
        "block.riversandroots.riverkeeper_boardwalk_corner": "Riverkeeper Boardwalk",
        "block.riversandroots.riverkeeper_boardwalk_steps": "Riverkeeper Boardwalk Steps",
        "block.riversandroots.riverkeeper_footbridge": "Riverkeeper Footbridge",
        "block.riversandroots.riverkeeper_viewing_hide": "Riverkeeper Viewing Hide",
        "block.riversandroots.riverkeeper_railing": "Riverkeeper Railing",
        "block.riversandroots.riverkeeper_deck_support": "Riverkeeper Deck Support",
        "block.riversandroots.riverkeeper_marker_sign": "Riverkeeper Marker Sign",
        "block.riversandroots.riverkeeper_wall_marker_sign": "Riverkeeper Marker Sign",
        "block.riversandroots.riverkeeper_habitat_basket": "Riverkeeper Habitat Basket",
        "block.riversandroots.riverkeeper_lantern": "Riverkeeper Lantern",
        "block.riversandroots.riverkeeper_boardwalk.tip": "Waterloggable timber deck for riverside paths.",
        "block.riversandroots.riverkeeper_boardwalk_corner.tip": "Becomes a straight boardwalk as soon as you carry it.",
        "block.riversandroots.riverkeeper_boardwalk.extend": "Use on a boardwalk to lay the next plank at the far end; sneak to place normally.",
        "block.riversandroots.riverkeeper_boardwalk_steps.tip": "Four shallow treads; the low end faces you when placed.",
        "block.riversandroots.riverkeeper_footbridge.tip": "Places a 3-block bridge with rails, from the block you aim at away from you. Needs 1 × 3 × 2 clear space.",
        "block.riversandroots.riverkeeper_railing.tip": "Runs along the edge you aim at. Use again on the same block to rail another side.",
        "block.riversandroots.riverkeeper_viewing_hide.tip": "One item places a thatched hide. Needs 3 × 3 × 4 clear space; doorway faces you.",
        "block.riversandroots.riverkeeper_marker_sign.tip": "Write on either side; use dye, glow ink or honeycomb like a wooden sign.",
        "block.riversandroots.riverkeeper_habitat_basket.tip": "A planted wicker refuge for the water's edge. Can hold water.",
        "block.riversandroots.riverkeeper_lantern.tip": "A warm light in a timber-and-copper cage. Place or hang from a block.",
        "message.riversandroots.deck_too_far":
            "Too far out over deep water: a deck needs legs on the bed within %s decks.",
        "item.riversandroots.riverkeeper_boat_pennant": "Riverkeeper Boat Pennant",
        "item.riversandroots.riverkeeper_boat_pennant.tooltip": "Use on a fishery boat to attach; remove with shears.",
        "item.riversandroots.riverkeeper_boat_pennant.dye_hint": "Dye in a crafting grid to choose your crew's colours.",
    }
    path = ASSETS / "lang/en_us.json"
    existing = json.loads(path.read_text())
    existing.update(entries)
    write(path, existing)
    write(ART / "language.json", entries)


def main():
    ART.mkdir(parents=True, exist_ok=True)
    for name, geometry in [("riverkeeper_boardwalk", boardwalk()), ("riverkeeper_boardwalk_corner", corner()),
                           ("riverkeeper_boardwalk_steps", steps())]:
        editable(name, geometry)
        # A retired corner drops the straight boardwalk it turns into.
        registered(name, shell(geometry), drop="riverkeeper_boardwalk" if name.endswith("_corner") else None)
    structure("riverkeeper_footbridge", footbridge(), BRIDGE_OFFSETS, .31)
    structure("riverkeeper_viewing_hide", viewing_hide(), HIDE_OFFSETS, .26)
    registered("riverkeeper_habitat_basket", habitat_basket(), "wicker", False)
    railing = shell(railing_side())
    editable("riverkeeper_railing", railing_side())
    export("riverkeeper_railing_side", railing)
    write(ASSETS / "blockstates/riverkeeper_railing.json", {"multipart": [
        {"when": {f: "true"}, "apply": {"model": "riversandroots:block/riverkeeper_railing_side", "y": r}}
        for f, r in FACING]})
    # In the hand, one length of railing seen side on, centred.
    write(ASSETS / "models/item/riverkeeper_railing.json",
          model([{**e, "from": [e["from"][0], e["from"][1], e["from"][2] + 7.5],
                  "to": [e["to"][0], e["to"][1], e["to"][2] + 7.5]} for e in railing]))
    railing_loot()
    export("riverkeeper_lantern", lantern())
    export("riverkeeper_lantern_hanging", lantern(True))
    write(ASSETS / "blockstates/riverkeeper_lantern.json", {"variants": {
        "hanging=false": {"model": "riversandroots:block/riverkeeper_lantern"},
        "hanging=true": {"model": "riversandroots:block/riverkeeper_lantern_hanging"}}})
    write(ASSETS / "models/item/riverkeeper_lantern.json", {"parent": "riversandroots:block/riverkeeper_lantern"})
    loot("riverkeeper_lantern")
    for name in ("riverkeeper_marker_sign", "riverkeeper_wall_marker_sign"):
        # Vanilla SignBlockEntityRenderer owns the board, post and editable text.
        write(ASSETS / f"models/block/{name}.json", {"textures": {"particle": TEXTURES["wood"]}})
        write(ASSETS / f"blockstates/{name}.json", {"variants": {"": {"model": "riversandroots:block/" + name}}})
        loot(name, "riverkeeper_marker_sign")
    write(ASSETS / "models/item/riverkeeper_marker_sign.json", model(marker_item()))
    atlas = sign_atlas()
    recipes()
    language()
    write(ART / "provenance.json", {
        "release": "1.21.0", "authoring": "Original named native cuboids, explicit UVs and existing material references",
        "generator": "art/riverkeeper_building_assets.py", "license": "MIT for original project assets",
        "palette": "Weathered and wet timber, rope, woven reeds and wicker, thatch, aged and patinated copper, warm light",
        "new_raster_assets": [atlas], "vanilla_texture_pixels_embedded": False,
        "vanilla_references": [v for v in TEXTURES.values() if v.startswith("minecraft:")],
        "surfaces": "All opaque axis-aligned internal/shared faces removed before per-cell clipping",
        "world_model_bounds": [0, 16], "deck_top_pixels": 16,
        "bridge_offsets": BRIDGE_OFFSETS, "hide_offsets": HIDE_OFFSETS,
        "hide_door_and_interior": "Actual air at center and north doorway on both wall levels; no placeholder blocks",
        "sign": "Vanilla editable standing/wall sign body and text with original weathered-timber UV atlas",
        "inventory_models": "Whole bridge and hide assemblies scaled to native inventory bounds",
        "pennant": "Separate original generator art/riverkeeper_pennant_assets.py",
    })
    print("Generated Riverkeeper building models, clipped multiblocks, recipes, loot, translations and editable sources.")


if __name__ == "__main__":
    main()
