#!/usr/bin/env python3
"""Regenerate full-size log dams and the preserved user-supplied lodge.

The two independent model generators share only pure geometry helpers. Both keep
Minecraft mud external, and neither repaints or rescales the source log atlas.
"""
from __future__ import annotations

import hashlib
import json
from pathlib import Path

try:
    from .beaver_dam_assets import generate as generate_dams
    from .beaver_lodge_importer import generate as generate_user_lodge
except ImportError:
    from beaver_dam_assets import generate as generate_dams
    from beaver_lodge_importer import generate as generate_user_lodge

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / 'src/main/resources/assets/riversandroots'
ART = ROOT / 'art/beaver_structures'
REFERENCE = ART / 'reference'

README = """RIVERS AND ROOTS — BEAVER STRUCTURE ASSETS

FULL-SIZE LOG DAMS — 1.8.4
The supplied long-log.png and long-log.json remain byte-exact under reference/.
Every dam timber is a complete 4 x 4 x 32 model-unit copy of that source log:
0.25 x 0.25 x 2 Minecraft blocks. Only position and rotation vary. No timber is
cropped, shortened, narrowed or flattened, and all six source UV rectangles
remain exact. The runtime and editable projects use the unchanged 64px atlas.

Four dry layouts combine staggered two-block log courses, crossing binders and
uneven crossed crests, with recessed official Minecraft mud filling the gaps.
The full timbers overlap neighboring dam cells to form a continuous pile.
Small XYZ tilts break up flat courses and coplanar repetition at cell joins.
The four waterlogged layouts also use full-size logs: the timbers are recessed
into the sill foundation rather than compressed. Their tops remain below the
existing 2/16-block swimming sill; their lowest points stay above -3/16. This
leaves at least 11/16 block of visible passage between vertically stacked wet
rows, fitting the 10.4/16-high beaver. Dry crests are modest cosmetic overhangs.
The old block identifiers, weighted variants and cardinal rotations remain.

Each of the eight wrappers has its own authoritative *_mesh.json beside it in
models/block/. These contain baked quads, source face metadata and exact
unrotated cuboid dimensions/pivots/XYZ angles for independent verification.
Each matching .bbmodel has separate Full-size source logs and Recessed mud
packing groups, preserving the same geometry, materials, pivots and UVs.
Inventory and hand transforms fit the full two-block timbers into the item view.
See dam-art-provenance.json for dimensions, counts, bounds and source hashes.

USER-SUPPLIED LODGE — PRESERVED FROM 1.8.3
reference/beaver-lodge.json is the original attachment, preserved byte-for-byte.
reference/beaver-lodge-source.bbmodel preserves all 42 original cubes, pivots,
XYZ angles and UVs. Its embedded mud.webp has been removed and replaced with an
external minecraft:block/mud texture reference. The original attachment remains
unchanged outside this bundle; both original hashes are in the provenance files.
The supplied embedded log PNG is identical to the unchanged runtime log atlas.

All 19 original wood pieces and 23 mud panels receive exactly one common fit:
p_out = 0.875 * diag(-1,1,-1) * p_source +
(15.900614689852942, 7.066820081720807, 16.161409802510857).
This uniformly scales by 7/8, turns the south opening to north, aligns the lodge
with its existing pad and preserves ground contact. No wood is snapped, moved
individually, cut or redesigned. The original wood UV layouts are preserved.
Blockbench uses ZYX Euler order: Rz * Ry * Rx around each saved pivot.

Added mud-only lining covers the interior side walls, arch, back wall, ceiling
and floor. Recessed mud backs the original panels to fill their inward gaps.
All mud uses the installed game texture; no mud image pixels are bundled.
The clear north approach is x=1..15, y=1..13, z=-16..15 model units, leaving
space around the 12.8-wide by 10.4-high beaver. All cardinal facings rotate
the same authored geometry. Both legacy variant names resolve to this model.
The lodge importer, runtime geometry, editable projects and materials retain
the exact 1.8.3 content; the new dam generator does not redesign the lodge.

EDITING AND REGENERATION
All grouped structure projects use Blockbench 5 / Java block version 26.3 to
retain their freely rotated cubes. If the external mud texture is unresolved,
load block/mud.png from your installed Minecraft assets. The source log atlas
is embedded without pixel changes. Vanilla mud is always an external resource.
Minecraft 1.21.1 needs the included custom client meshes for arbitrary XYZ
rotations; ordinary 1.21.1 block JSON cannot represent these angles faithfully.
Run python3 art/beaver_structure_assets.py to regenerate all structure assets,
python3 art/beaver_dam_assets.py to regenerate only the full-size dams, or
python3 art/beaver_lodge_importer.py to regenerate only the supplied lodge.
The main beaver asset generator invokes the same structure generators.
These assets do not change Java collision, navigation or engineering rules.
"""


def write(path: Path, value: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2) + '\n')


def generate() -> dict:
    dam_manifest = generate_dams()
    # This unchanged importer reproduces the exact 1.8.3 user lodge. Keeping it
    # independent prevents a dam rebuild from restoring the old procedural lodge.
    lodge_manifest = generate_user_lodge()
    model_manifest = {
        name: {'elements': record['cuboids'], **record}
        for name, record in dam_manifest['models'].items()
    }
    for name in ('beaver_lodge', 'beaver_lodge_alt1'):
        model_manifest[name] = {'elements': lodge_manifest['total_elements'],
                                'quads': lodge_manifest['total_quads'], 'blockbench': name + '.bbmodel',
                                'custom_mesh': 'models/block/beaver_lodge_mesh.json'}
    manifest = {
        'design': 'Full-size crossed-log dams and the preserved user-supplied lodge, with official Minecraft mud filling and interior lining',
        'reference_files': {p.name: {'sha256': hashlib.sha256(p.read_bytes()).hexdigest(), 'size_bytes': p.stat().st_size}
                            for p in (REFERENCE / 'long-log.png', REFERENCE / 'long-log.json', REFERENCE / 'beaver-lodge.json')},
        'reference_credit': json.loads((REFERENCE / 'long-log.json').read_text()).get('credit'),
        'reference_provenance': 'The user supplied the log atlas, log model and lodge JSON/Blockbench project. No separate artist or asset license was specified.',
        'runtime_atlas_sha256': hashlib.sha256((ASSETS / 'textures/block/beaver_long_log.png').read_bytes()).hexdigest(),
        'pixel_changes': False,
        'mud': 'All mud references minecraft:block/mud from the installed game; neither Minecraft texture pixels nor the attached embedded mud.webp are distributed.',
        'dam_art': dam_manifest,
        'lodge_import': lodge_manifest,
        'models': model_manifest,
        'compatibility': {'minecraft': '1.21.1', 'wet_sill_height': 2,
                          'wet_stacked_clear_passage': {'from_y': 2, 'to_y': 13},
                          'dam_custom_client_mesh_required': True,
                          'lodge_custom_client_mesh_required': True,
                          'dam_full_log_dimensions_model_units': [4, 4, 32],
                          'dam_log_scale': 1,
                          'lodge_open_chamber': {'from': [1, 1, 0], 'to': [15, 13, 15]},
                          'lodge_open_approach': {'from': [1, 1, -16], 'to': [15, 13, 15]},
                          'beaver_dimensions_model_units': {'width': 12.8, 'height': 10.4},
                          'dam_outer_geometry_is_cosmetic': True,
                          'lodge_outer_geometry_is_cosmetic': True,
                          'java_gameplay_changes_required': False},
    }
    write(ART / 'provenance.json', manifest)
    (ART / 'README.txt').write_text(README)
    return manifest


if __name__ == '__main__':
    result = generate()
    print(json.dumps({'models': result['models'], 'source_texture_unchanged': not result['pixel_changes']}, indent=2))
