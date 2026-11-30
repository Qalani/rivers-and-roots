#!/usr/bin/env python3
"""Cut four real circumferential notches into the eight vanilla log models.

Every model inherits its exact Minecraft log parent. Intact bark and end grain
therefore use the installed vanilla/resource-pack sprites. Exposed wood uses
the matching stripped log sprites. No Minecraft bitmap is copied or modified.
UVs crop the original 16-pixel face instead of stretching it over each section.
Only exposed step rings are emitted, with no hidden overlapping end faces.
"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSET = ROOT / "src/main/resources/assets/riversandroots"
WOODS = ("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry")

# Each interval is (bottom, top, inset) in vanilla model pixels. The outside
# remains a normal 16x16 log at both ends; the central waist deepens each gnaw.
PROFILES = (
    ((0, 5, 0), (5, 6, .5), (6, 7, 1), (7, 9, 1.5), (9, 10, 1), (10, 11, .5), (11, 16, 0)),
    ((0, 4, 0), (4, 5, .75), (5, 6, 1.5), (6, 7, 2.25), (7, 9, 3),
     (9, 10, 2.25), (10, 11, 1.5), (11, 12, .75), (12, 16, 0)),
    ((0, 3, 0), (3, 4, 1), (4, 5, 2), (5, 6, 3), (6, 7, 4), (7, 9, 4.5),
     (9, 10, 4), (10, 11, 3), (11, 12, 2), (12, 13, 1), (13, 16, 0)),
    ((0, 2, 0), (2, 3, 1), (3, 4, 2), (4, 5, 3), (5, 6, 4), (6, 7, 5), (7, 9, 6),
     (9, 10, 5), (10, 11, 4), (11, 12, 3), (12, 13, 2), (13, 14, 1), (14, 16, 0)),
)


def face_uv(face, a, b):
    """The same coordinate-derived mapping used by vanilla ModelElement."""
    x0, y0, z0 = a
    x1, y1, z1 = b
    return {
        "down": [x0, 16-z1, x1, 16-z0],
        "up": [x0, z0, x1, z1],
        "north": [16-x1, 16-y1, 16-x0, 16-y0],
        "south": [x0, 16-y1, x1, 16-y0],
        "west": [z0, 16-y1, z1, 16-y0],
        "east": [16-z1, 16-y1, 16-z0, 16-y0],
    }[face]


def element(name, a, b, faces):
    result = {"name": name, "from": a, "to": b, "faces": {}}
    for direction, texture in faces.items():
        face = {"texture": texture, "uv": face_uv(direction, a, b)}
        axis = {"west": 0, "east": 0, "down": 1, "up": 1, "north": 2, "south": 2}[direction]
        value = a[axis] if direction in ("west", "down", "north") else b[axis]
        if value == (0 if direction in ("west", "down", "north") else 16):
            face["cullface"] = direction
        result["faces"][direction] = face
    return result


def ring(name, height, outer, inner, face):
    """Four disjoint exposed rectangles; never emit a covered interior cap."""
    if inner <= outer:
        return []
    edge = 16-outer
    core = 16-inner
    rectangles = (
        ([outer, height, outer], [edge, height, inner]),
        ([outer, height, core], [edge, height, edge]),
        ([outer, height, inner], [inner, height, core]),
        ([core, height, inner], [edge, height, core]),
    )
    return [element(name+"_"+str(i), a, b, {face: "#cut_end"}) for i, (a, b) in enumerate(rectangles)]


def chip_bounds(stage):
    inset = max(profile[2] for profile in PROFILES[stage-1])
    # A small loose splinter marks an uncollected fragment. It remains inside
    # the original log footprint and never reconnects the surrounding cut.
    return [7.25, 7.25, inset-.5], [8.75, 8.75, inset]


def log_model(wood, stage, ready):
    profile = PROFILES[stage-1]
    elements = []
    for i, (bottom, top, inset) in enumerate(profile):
        side = "#side" if inset == 0 else "#core"
        faces = {face: side for face in ("north", "south", "west", "east")}
        if bottom == 0:
            faces["down"] = "#end"
        if top == 16:
            faces["up"] = "#end"
        elements.append(element("intact_bark" if inset == 0 else "cut_waist_"+str(i),
                                [inset, bottom, inset], [16-inset, top, 16-inset], faces))
        if i+1 < len(profile):
            next_inset = profile[i+1][2]
            elements += ring("exposed_ring_"+str(i), top, min(inset, next_inset),
                             max(inset, next_inset), "up" if inset < next_inset else "down")
    if ready:
        a, b = chip_bounds(stage)
        elements.append(element("uncollected_splinter", a, b,
                                {face: "#core" if face in ("north", "west", "east") else "#cut_end"
                                 for face in ("north", "west", "east", "up", "down")}))
    return {
        "parent": f"minecraft:block/{wood}_log",
        "textures": {"core": f"minecraft:block/stripped_{wood}_log",
                     "cut_end": f"minecraft:block/stripped_{wood}_log_top"},
        "elements": elements,
    }


def model_outputs():
    variants = {}
    outputs = {}
    for wood in WOODS:
        for stage in range(1, 5):
            outputs[ASSET / "models/item/gnawed" / f"{wood}_{stage}.json"] = {
                "parent": f"riversandroots:block/gnawed_{wood}_{stage}_0"}
            for ready in (False, True):
                name = f"gnawed_{wood}_{stage}_{int(ready)}"
                outputs[ASSET / "models/block" / (name+".json")] = log_model(wood, stage, ready)
                for axis, rotations in (("y", {}), ("x", {"x": 90, "y": 90}), ("z", {"x": 90})):
                    variants[f"axis={axis},fragment={str(ready).lower()},gnaw={stage},wood={wood}"] = {
                        "model": f"riversandroots:block/{name}", **rotations}
    outputs[ASSET / "blockstates/gnawed_log.json"] = {"variants": variants}
    return outputs


def generate(check=False):
    outputs = model_outputs()
    for path, content in outputs.items():
        data = json.dumps(content, indent=2)+"\n"
        if check:
            if not path.is_file() or path.read_text() != data:
                raise RuntimeError("Generated gnaw geometry differs: "+str(path.relative_to(ROOT)))
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(data)
    return {"models": 64, "item_models": 32, "wood_stage_variants": 32, "block_states": 192,
            "vanilla_log_parents": [f"minecraft:block/{wood}_log" for wood in WOODS],
            "profiles_model_pixels": PROFILES,
            "cut_depth_pixels": [max(p[2] for p in profile) for profile in PROFILES],
            "bitmap_edits": False, "intact_end_faces": "Exact vanilla log end sprite and full 16x16 UV",
            "side_uv": "Vanilla coordinate-derived cropped UV; no per-section stretching",
            "model_sha256": {str(p.relative_to(ROOT)): hashlib.sha256(p.read_bytes()).hexdigest() for p in outputs}}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    result = generate(args.check)
    provenance = ROOT / "art/gnawed_logs/gnawed-log-provenance.json"
    if not args.check:
        provenance.parent.mkdir(parents=True, exist_ok=True)
        provenance.write_text(json.dumps(result, indent=2)+"\n")
    print(json.dumps({"passed": True, "check_only": args.check, "models": result["models"],
                      "wood_stage_variants": result["wood_stage_variants"], "block_states": result["block_states"]}))
