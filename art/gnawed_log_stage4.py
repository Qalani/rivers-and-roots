"""Compatibility entry point for the former fourth-stage-only generator.

All four stages now inherit exact vanilla log parents and have real recessed
rings. Use gnawed_log_models.py for the complete current asset set.
"""
from pathlib import Path
import json

ROOT = Path(__file__).resolve().parents[1]
ASSET = ROOT / "src/main/resources/assets/riversandroots"
WOODS = ("oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry")


def stage4_model(wood, ready):
    from gnawed_log_models import log_model
    return log_model(wood, 4, ready)


def add_stage4(variants):
    for wood in WOODS:
        for ready in (False, True):
            name = f"gnawed_{wood}_4_{int(ready)}"
            target = ASSET / "models/block" / (name + ".json")
            target.write_text(json.dumps(stage4_model(wood, ready), indent=2) + "\n")
            for axis, rotations in (("y", {}), ("x", {"x": 90, "y": 90}), ("z", {"x": 90})):
                variants[f"axis={axis},fragment={str(ready).lower()},gnaw=4,wood={wood}"] = {
                    "model": f"riversandroots:block/{name}", **rotations}


if __name__ == "__main__":
    blockstates = ASSET / "blockstates/gnawed_log.json"
    data = json.loads(blockstates.read_text())
    add_stage4(data["variants"])
    blockstates.write_text(json.dumps(data, indent=2) + "\n")
