#!/usr/bin/env python3
"""The white-tailed eagle's model: one definition, written out as everything that needs it.

Writes
  art/eagle/white_tailed_eagle.bbmodel         Blockbench (Modded Entity, box UV), for painting the skin
  art/eagle/white_tailed_eagle_uv_template.png every face's place on the skin, scaled up and labelled
  textures/entity/white_tailed_eagle.png       a flat base coat to paint over (brown body, pale head, white tail),
                                               only if there is no skin there yet: a painted skin is kept
  client/model/WhiteTailedEagleModelData.java  the same parts for the game

The geometry is drawn in the game's model space (y down, 24 at the feet, the head toward -z), with the wings spread
flat and the legs hanging: the model class poses everything else. The right side mirrors the left and shares its
skin, so each feather is painted once. Painting the skin needs no code change; changing a part's size or place means
editing PARTS below and running this again, since the skin layout follows from it.

    python3 art/eagle/white_tailed_eagle.py             keeps the painted skin
    python3 art/eagle/white_tailed_eagle.py --repaint   throws it away for a fresh base coat

A kept skin only lines up while the cube sizes stay the same: if you change a size, the layout moves, so repaint.

Proportions follow the RSPB's and BTO's descriptions: broad, rectangular wings held flat, long "fingered" primaries,
a short wedge-shaped white tail, a heavy yellow bill, a pale head and neck and feathered thighs.
"""
from __future__ import annotations

import argparse
import base64
import io
import json
import math
import random
import uuid
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ART = Path(__file__).resolve().parent
ROOT = ART.parents[1]
TEXTURE = ROOT / "src/main/resources/assets/riversandroots/textures/entity/white_tailed_eagle.png"
JAVA = ROOT / "src/client/java/dev/riversandroots/client/model/WhiteTailedEagleModelData.java"
WIDTH, HEIGHT = 128, 64

# Base coat colours: (r, g, b).
BROWN, DARK, COVERT = (107, 79, 54), (62, 46, 34), (125, 95, 66)
PALE, WHITE, YELLOW, THIGH = (217, 203, 176), (242, 240, 234), (232, 194, 58), (94, 68, 48)

# (bone, parent, pivot relative to parent, [(cube, origin relative to pivot, size, colour)], sided)
# A sided bone is drawn on the left (+x); its right twin is mirrored in x and shares its skin.
PARTS = [
    ("body", None, (0, -8.5, 0), [("torso", (-3, -3, -4), (6, 6, 8), BROWN)], False),
    ("neck", "body", (0, -1, -4), [("neck", (-2, -2, -2), (4, 4, 2), PALE)], False),
    ("head", "neck", (0, -0.5, -2), [("head", (-1.5, -2, -3), (3, 3, 3), PALE)], False),
    ("bill", "head", (0, -0.5, -3), [("bill", (-1, -1, -2), (2, 1, 2), YELLOW),
                                     ("hook", (-0.5, -1, -3), (1, 2, 1), YELLOW)], False),
    ("jaw", "bill", (0, 0, 0), [("jaw", (-1, 0, -2), (2, 1, 2), YELLOW)], False),
    ("tail", "body", (0, -1.5, 4), [("tail", (-2.5, -0.5, 0), (5, 1, 4), WHITE),
                                    ("tail_tip", (-1.5, -0.5, 4), (3, 1, 1), WHITE)], False),
    ("wing", "body", (3, -2, -2.5), [("arm", (0, -0.5, -0.5), (8, 1, 7), COVERT)], True),
    ("hand", "wing", (8, 0, 0), [("hand", (0, -0.5, -0.5), (7, 1, 6), BROWN)], True),
    # Four long, separated primaries: the eagle's "fingers".
    ("fingers", "hand", (7, 0, 0), [("finger_1", (0, -0.5, -0.5), (4, 1, 1), DARK),
                                    ("finger_2", (0, -0.5, 1), (5, 1, 1), DARK),
                                    ("finger_3", (0, -0.5, 2.5), (4, 1, 1), DARK),
                                    ("finger_4", (0, -0.5, 4), (3, 1, 1), DARK)], True),
    ("leg", "body", (1.5, 2.5, 0.5), [("thigh", (-1, -0.5, -1), (2, 3, 2), THIGH)], True),
    ("shank", "leg", (0, 2.5, 0), [("shank", (-0.5, 0, -0.5), (1, 3, 1), YELLOW)], True),
    ("foot", "shank", (0, 3, 0), [("foot", (-1, -0.5, -2), (2, 1, 3), YELLOW),
                                  ("hind_toe", (-0.5, -0.5, 1), (1, 1, 1), YELLOW)], True),
]
ROOT_PIVOT = (0, 24, 0)


def footprint(size):
    w, h, d = (math.ceil(v) for v in size)
    return 2 * (w + d), h + d


def pack():
    """Shelf-pack every cube's box-UV footprint, biggest first; mirrored twins share their left side's place."""
    cubes = [(bone, cube) for bone, _, _, parts, _ in PARTS for cube in parts]
    order = sorted(cubes, key=lambda c: (-footprint(c[1][2])[1], -footprint(c[1][2])[0]))
    uv, x, y, row = {}, 0, 0, 0
    for bone, (name, _, size, _) in order:
        w, h = footprint(size)
        if x + w > WIDTH:
            x, y, row = 0, y + row, 0
        if y + h > HEIGHT:
            raise SystemExit("The skin is full: make it larger or the parts smaller")
        uv[name] = (x, y)
        x, row = x + w, max(row, h)
    return uv


def faces(u, v, size):
    """Box-UV face rectangles, as Blockbench and the game both lay them out."""
    w, h, d = size
    return {
        "east": [u, v + d, u + d, v + d + h], "north": [u + d, v + d, u + d + w, v + d + h],
        "west": [u + d + w, v + d, u + 2 * d + w, v + d + h], "south": [u + 2 * d + w, v + d, u + 2 * d + 2 * w, v + d + h],
        "up": [u + d + w, v + d, u + d, v], "down": [u + d + 2 * w, v, u + d + w, v + d],
    }


SHADE = {"up": 1.1, "down": .8, "north": .95, "south": .9, "east": 1.0, "west": 1.0}


def base_coat(uv):
    rng = random.Random(1858)  # Fixed, so the coat is the same every run.
    image = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
    pixels = image.load()
    for _, _, _, parts, _ in PARTS:
        for name, _, size, colour in parts:
            for face, (x0, y0, x1, y1) in faces(*uv[name], size).items():
                for x in range(int(min(x0, x1)), int(max(x0, x1))):
                    for y in range(int(min(y0, y1)), int(max(y0, y1))):
                        shade = SHADE[face] * (1 + rng.uniform(-.05, .05))
                        pixels[x, y] = tuple(min(255, round(c * shade)) for c in colour) + (255,)
    # Dark tips to the bill's hook and the talons.
    hook = faces(*uv["hook"], (1, 2, 1))
    for face in ("north", "east", "west", "south"):
        x0, y0, x1, y1 = hook[face]
        pixels[x0, y1 - 1] = (70, 58, 40, 255)
    foot = faces(*uv["foot"], (2, 1, 3))
    x0, y0, x1, _ = foot["north"]
    for x in range(x0, x1):
        pixels[x, y0] = (40, 34, 30, 255)
    return image


def eyes(image, uv):
    """A clear eye on each side of the head, looking forward: iris toward the bill, pupil in it."""
    pixels = image.load()
    u, v = uv["head"]
    rects = faces(u, v, (3, 3, 3))
    east, west = rects["east"], rects["west"]
    # The east face runs from back (u) to front (u + d); the west from front to back.
    pixels[east[2] - 1, east[1] + 1] = (34, 26, 20, 255)
    pixels[east[2] - 2, east[1] + 1] = (214, 178, 70, 255)
    pixels[west[0], west[1] + 1] = (34, 26, 20, 255)
    pixels[west[0] + 1, west[1] + 1] = (214, 178, 70, 255)


def template(uv):
    """The skin at 8 times size: every face outlined and named, each part numbered with a key below."""
    scale = 8
    image = Image.new("RGB", (WIDTH * scale, HEIGHT * scale), (30, 30, 34))
    draw = ImageDraw.Draw(image)
    try:
        small, label = ImageFont.truetype("DejaVuSans.ttf", 10), ImageFont.truetype("DejaVuSans-Bold.ttf", 12)
    except OSError:
        small = label = ImageFont.load_default()
    key, bottom = [], 0
    for _, _, _, parts, _ in PARTS:
        for name, _, size, colour in parts:
            for face, (x0, y0, x1, y1) in faces(*uv[name], size).items():
                box = [min(x0, x1) * scale, min(y0, y1) * scale, max(x0, x1) * scale - 1, max(y0, y1) * scale - 1]
                fill = tuple(round(c * SHADE[face]) for c in colour)
                draw.rectangle(box, fill=fill, outline=(15, 15, 15))
                if box[2] - box[0] >= 44 and box[3] - box[1] >= 14:
                    draw.text((box[0] + 3, box[1] + 2), face, fill=(25, 25, 25), font=small)
                bottom = max(bottom, box[3])
            key.append(name)
            x, y = uv[name]
            w, h = footprint(size)
            # Name the part over its top-left corner, in the empty corner box UV leaves there.
            tag = name if draw.textlength(name, font=label) < size[2] * scale - 2 else str(len(key))
            draw.text((x * scale + 2, y * scale + 1), tag, fill=(255, 255, 255), font=label,
                      stroke_width=2, stroke_fill=(0, 0, 0))
    y = bottom + 16
    draw.text((8, y), "Box UV, 1 texel per model pixel. Left and right wings and legs share one skin (mirrored).",
              fill=(230, 230, 230), font=label)
    y += 22
    for index, name in enumerate(key, start=1):
        column, row = divmod(index - 1, 6)
        draw.text((8 + column * 170, y + row * 18), f"{index}  {name}", fill=(220, 220, 220), font=label)
    return image


def bones():
    """Absolute pivots for each bone, with mirrored right-hand twins after their left sides."""
    result, absolute = [], {}
    for bone, parent, pivot, parts, sided in PARTS:
        for side in ("left", "right") if sided else ("",):
            name = f"{side}_{bone}" if side else bone
            par = None if parent is None else (f"{side}_{parent}" if side and any(
                p[0] == parent and p[4] for p in PARTS) else parent)
            px, py, pz = pivot
            if side == "right":
                px = -px
            base = ROOT_PIVOT if par is None else absolute[par]
            absolute[name] = (base[0] + px, base[1] + py, base[2] + pz)
            cubes = []
            for cname, (ox, oy, oz), size, colour in parts:
                if side == "right":
                    ox = -(ox + size[0])
                cubes.append((cname, (ox, oy, oz), size, side == "right"))
            result.append((name, par, (px, py, pz), cubes))
    return result, absolute


def bb_point(x, y, z):
    """Game model space to Blockbench's: x and y flip, and y counts up from the feet."""
    return [-x, ROOT_PIVOT[1] - y, z]


def blockbench(uv, image):
    tree, absolute = bones()
    elements, groups = [], {}
    for name, parent, _, cubes in tree:
        pivot = absolute[name]
        group = {"name": name, "origin": bb_point(*pivot), "rotation": [0, 0, 0], "uuid": str(
            uuid.uuid5(uuid.NAMESPACE_URL, "eagle/" + name)), "export": True, "isOpen": True, "children": []}
        groups[name] = group
        for cname, (ox, oy, oz), size, mirrored in cubes:
            x0, y0, z0 = pivot[0] + ox, pivot[1] + oy, pivot[2] + oz
            a, b = bb_point(x0, y0, z0), bb_point(x0 + size[0], y0 + size[1], z0 + size[2])
            element = {
                "name": cname, "box_uv": True, "rescale": False, "locked": False, "mirror_uv": mirrored,
                "from": [min(a[0], b[0]), min(a[1], b[1]), a[2]], "to": [max(a[0], b[0]), max(a[1], b[1]), b[2]],
                "autouv": 0, "color": 0, "origin": bb_point(*pivot), "uv_offset": list(uv[cname]),
                "faces": {face: {"uv": rect, "texture": 0} for face, rect in faces(*uv[cname], size).items()},
                "type": "cube", "uuid": str(uuid.uuid5(uuid.NAMESPACE_URL, f"eagle/{name}/{cname}")),
            }
            elements.append(element)
            group["children"].append(element["uuid"])
        if parent is None:
            continue
        groups[parent]["children"].append(group)
    buffer = io.BytesIO()
    image.save(buffer, "PNG")
    return {
        "meta": {"format_version": "4.10", "model_format": "modded_entity", "box_uv": True},
        "name": "white_tailed_eagle", "model_identifier": "white_tailed_eagle",
        "modded_entity_version": "Fabric 1.17+", "visible_box": [2, 2, 0],
        "variable_placeholders": "", "variable_placeholder_buttons": [], "timeline_setups": [],
        "unhandled_root_fields": {}, "resolution": {"width": WIDTH, "height": HEIGHT},
        "elements": elements, "outliner": [groups["body"]],
        "textures": [{
            "path": "", "name": "white_tailed_eagle.png", "folder": "entity", "namespace": "riversandroots",
            "id": "0", "width": WIDTH, "height": HEIGHT, "uv_width": WIDTH, "uv_height": HEIGHT,
            "particle": False, "render_mode": "default", "visible": True, "mode": "bitmap", "saved": True,
            "uuid": str(uuid.uuid5(uuid.NAMESPACE_URL, "eagle/texture")),
            "relative_path": "../../src/main/resources/assets/riversandroots/textures/entity/white_tailed_eagle.png",
            "source": "data:image/png;base64," + base64.b64encode(buffer.getvalue()).decode(),
        }],
    }


def f(value):
    return f"{value:g}F"


def java(uv):
    tree, _ = bones()
    lines = []
    for name, parent, (px, py, pz), cubes in tree:
        builder = "ModelPartBuilder.create()"
        for cname, (ox, oy, oz), size, mirrored in cubes:
            u, v = uv[cname]
            builder += f"\n                        .uv({u}, {v})"
            if mirrored:
                builder += ".mirrored()"
            builder += f".cuboid({f(ox)}, {f(oy)}, {f(oz)}, {f(size[0])}, {f(size[1])}, {f(size[2])})"
            if mirrored:
                builder += ".mirrored(false)"
        owner = "root" if parent is None else parent.replace("_", "")
        variable = name.replace("_", "")
        lines.append(
            f"        ModelPartData {variable} = {owner}.addChild(\n"
            f"                \"{name}\",\n                {builder},\n"
            f"                ModelTransform.pivot({f(px)}, {f(py)}, {f(pz)}));")
    root = (f"        ModelPartData root = data.getRoot().addChild(\n"
            f"                \"eagle\", ModelPartBuilder.create(), ModelTransform.pivot({f(ROOT_PIVOT[0])}, "
            f"{f(ROOT_PIVOT[1])}, {f(ROOT_PIVOT[2])}));")
    used = "\n".join(lines)
    return f"""package dev.riversandroots.client.model;

import net.minecraft.client.model.ModelData;
import net.minecraft.client.model.ModelPartBuilder;
import net.minecraft.client.model.ModelPartData;
import net.minecraft.client.model.ModelTransform;
import net.minecraft.client.model.TexturedModelData;

/**
 * The white-tailed eagle's parts at rest: wings spread flat, legs hanging. Generated by
 * art/eagle/white_tailed_eagle.py together with the Blockbench model and skin layout; edit that, not this.
 */
@SuppressWarnings("unused")
public final class WhiteTailedEagleModelData {{
    public static final int TEXTURE_WIDTH = {WIDTH}, TEXTURE_HEIGHT = {HEIGHT};

    private WhiteTailedEagleModelData() {{}}

    public static TexturedModelData create() {{
        ModelData data = new ModelData();
{root}
{used}
        return TexturedModelData.of(data, TEXTURE_WIDTH, TEXTURE_HEIGHT);
    }}
}}
"""


def main():
    parser = argparse.ArgumentParser(description="Regenerate the white-tailed eagle's model files.")
    parser.add_argument("--repaint", action="store_true", help="replace the skin with a fresh base coat")
    repaint = parser.parse_args().repaint
    uv = pack()
    if TEXTURE.exists() and not repaint:
        image = Image.open(TEXTURE).convert("RGBA")
        if image.size != (WIDTH, HEIGHT):
            raise SystemExit(f"{TEXTURE.name} is {image.size[0]} x {image.size[1]}, not {WIDTH} x {HEIGHT}: "
                             "fix its size or run with --repaint")
    else:
        image = base_coat(uv)
        eyes(image, uv)
        TEXTURE.parent.mkdir(parents=True, exist_ok=True)
        image.save(TEXTURE)
    template(uv).save(ART / "white_tailed_eagle_uv_template.png")
    (ART / "white_tailed_eagle.bbmodel").write_text(json.dumps(blockbench(uv, image), indent=1) + "\n")
    JAVA.write_text(java(uv))
    print(f"White-tailed eagle: {sum(len(p[3]) for p in PARTS)} cubes on a {WIDTH} x {HEIGHT} skin.")


if __name__ == "__main__":
    main()
