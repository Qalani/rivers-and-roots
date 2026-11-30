RIVERS AND ROOTS — BEAVER STRUCTURE ASSETS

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
