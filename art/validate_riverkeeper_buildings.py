#!/usr/bin/env python3
"""Check the exported collection for UV bleed, coplanar overlap and lost multiblock surfaces."""
import json
from pathlib import Path

import riverkeeper_building_assets as assets


def face_rect(element, face):
    axis, upper, u, v, _, _ = assets.FACES[face]
    return element["to" if upper else "from"][axis], (element["from"][u], element["from"][v], element["to"][u], element["to"][v])


def face_area(elements):
    total = 0.0
    for element in elements:
        for face in element["faces"]:
            _, (a, b, c, d) = face_rect(element, face)
            total += (c - a) * (d - b)
    return total


def main():
    errors, counts = [], {"world_models": 0, "opaque_faces": 0, "alpha_faces": 0}
    for path in sorted((assets.ASSETS / "models/block").glob("riverkeeper_*.json")):
        if "pennant_" in path.name:
            continue
        model = json.loads(path.read_text())
        counts["world_models"] += 1
        surfaces = {}
        for element in model.get("elements", []):
            name = path.name + ":" + element.get("name", "unnamed")
            if any(value < -1e-7 or value > 16 + 1e-7 for key in ("from", "to") for value in element[key]):
                errors.append(name + " leaves its real host cell")
            if any(element["from"][axis] >= element["to"][axis] for axis in range(3)):
                errors.append(name + " has a degenerate or inverted cuboid")
            for face, info in element.get("faces", {}).items():
                if any(value < -1e-7 or value > 16 + 1e-7 for value in info["uv"]):
                    errors.append(name + " samples outside its declared texture")
                material = model["textures"].get(info["texture"][1:])
                if not material:
                    errors.append(name + " has an undeclared texture")
                elif material.startswith("riversandroots:") and not (assets.ASSETS / ("textures/" + material.split(":", 1)[1] + ".png")).is_file():
                    errors.append(name + " texture is missing")
                if "rotation" in element:
                    counts["alpha_faces"] += 1
                    continue
                counts["opaque_faces"] += 1
                plane, rectangle = face_rect(element, face)
                key = (face, round(plane, 6))
                for other_name, other in surfaces.get(key, []):
                    overlap_u = min(rectangle[2], other[2]) - max(rectangle[0], other[0])
                    overlap_v = min(rectangle[3], other[3]) - max(rectangle[1], other[1])
                    if overlap_u > 1e-7 and overlap_v > 1e-7:
                        errors.append(name + " overlaps coplanar " + other_name)
                surfaces.setdefault(key, []).append((name, rectangle))
    coverage = {}
    for name, original, offsets in [
        ("riverkeeper_footbridge", assets.footbridge(), assets.BRIDGE_OFFSETS),
        ("riverkeeper_viewing_hide", assets.viewing_hide(), assets.HIDE_OFFSETS),
    ]:
        full = face_area(assets.shell(original))
        exported = sum(face_area(json.loads((assets.ASSETS / f"models/block/{name}_part_{part}.json").read_text())["elements"])
                       for part in range(len(offsets)))
        coverage[name] = {"full_surface_area_pixels_squared": round(full, 6), "owned_surface_area_pixels_squared": round(exported, 6),
                          "parts": len(offsets), "relative_error": abs(full - exported) / full}
        if abs(full - exported) > 1e-5:
            errors.append(name + " loses or duplicates geometry when split into real block owners")
    result = {"passed": not errors, **counts, "structural_surface_coverage": coverage, "errors": errors,
              "scope": "Exported JSON geometry and source-to-cell surface coverage; native bake and gameplay checks run separately."}
    path = assets.ART / "asset-validation.json"
    path.write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps(result, indent=2))
    return 0 if result["passed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
