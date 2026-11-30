# Beaver structures: fitted multiblock lodge

Version 1.19.0 keeps the supplied lodge's original 19 wood pieces and 23 mud panels, including their transformed vertices and UVs. Its added mud lining now follows the underside of that broad shell instead of forming vertical walls around the center block. The lodge occupies genuine neighboring block cells, so its visible outer walls and collision agree. The existing `riversandroots:beaver_lodge` block, inventory item and recipe remain in use.

## Shape and placement

The original model's entrance points south. The runtime import turns the entire model 180 degrees to align that entrance with the lodge block's north-facing base state. Existing east, south and west states use the normal blockstate rotations.

A single uniform scale of **7/8 (87.5%)** fits the supplied geometry to the existing three-by-three lodge site. This keeps all relative branch positions, slopes and proportions. The lowest original log touches ground, and the entrance remains clear for the adult beaver's 0.8-block width and 0.65-block height. The importer adds the interior lining around the clear passage rather than moving individual logs.

For reproducibility, after applying each original element's rotation about its own pivot, the common placement is:

```
x_out = -0.875 * x_source + 15.9006146899
y_out =  0.875 * y_source +  7.0668200817
z_out = -0.875 * z_source + 16.1614098025
```

These are model units, with 16 units per Minecraft block. The original elements use Blockbench's ZYX Euler order: apply X, then Y, then Z about the stored pivot. The import preserves that order. The resulting original-model bounds are approximately x = -15.798 to 30.098, y = 0 to 26.611, and z = -14.568 to 30.568. Added lining is separately identified in the editable project and provenance.

The clear passage checked through the approach and chamber is x = 1 to 15, y = 1 to 13, z = -16 to 15, rotated with the saved facing. That gives 14 model units of width and 12 of height, compared with the adult beaver's 12.8 by 10.4 units. The entrance and resting position remain in the same place. Navigation explicitly accounts for the thin mud floor within the lower lodge cells, so animals physically cross the threshold and chamber before resting.

The generator samples vertical intersections with the original timber and mud surfaces, then interpolates small seams from the four nearest samples. A thin, triangulated mud layer follows those sampled undersides across the three-by-three footprint. The lining tapers toward the exterior edges and retains a vaulted entrance. Nonplanar grid cells are split into triangles; their inner and outer surfaces have opposite winding. There are no old vertical side panels enclosing the center cell.

The 1,118-face current mesh includes all original source faces, the fitted lining and a thin floor. The retained 488-face legacy mesh is used only while an old lodge cannot safely expand. Collision is built once from the same contour metadata, conservatively sampled and quantized to quarter-model-unit heights, then partitioned into local voxel shapes for the real block cells. No collision box extends beyond its host cell.

## Materials

The supplied `long-log.png` atlas is reused without changing its pixels. It is identical to the atlas already used by the dam artwork. Original branch UVs retain their bark strips and cut ends.

All filler and interior lining use **`minecraft:block/mud`**. The game supplies the official mud texture through its block atlas. A resource pack that replaces vanilla mud therefore also changes the lodge's mud. The custom mud image embedded in the original project is not used by the mod or embedded in the adapted editable projects. Minecraft texture PNGs are not copied into this release.

The editable Blockbench project keeps mud as an external texture reference. To preview it in Blockbench, link that texture to the installed game's `assets/minecraft/textures/block/mud.png`; the Minecraft client resolves the material automatically when playing. The supplied log atlas remains embedded for convenient editing.

## Minecraft 1.21.1 compatibility

The uploaded model uses free rotations on multiple axes. Minecraft 1.21.1's ordinary block-element format cannot represent those rotations directly. The importer generates explicit textured faces, and the client model loader bakes them using the existing Fabric API. The block and inventory item use the same supplied lodge mesh, with their appropriate facing and display transforms.

The old lodge model identifiers remain available as aliases for this one supplied design. The importer does not create an alternative branch arrangement. The texture references are resolved again when resources reload. Both current and legacy meshes are loaded through the same reload-aware Fabric model plugin. Only the core renders the complete mesh; companion blocks supply local collision and selection without drawing duplicate faces.

The lodge has 18 possible part offsets within a three-by-three-by-two footprint, with four saved facings and an assembly flag. Its blockstate JSON describes all 144 combinations. The core retains part 0. Companion parts can resolve their owning core directly from their offset and facing; they do not require block entities or a per-tick renderer.

### Existing saves, placement and removal

An existing saved core starts with the legacy mesh and room. A scheduled server check expands it only when its complete footprint is already loaded, within the world border, allowed by the applicable engineering permissions, and clear of conflicting blocks or bodies. It preserves facing, colony identity, pool ownership and construction progress. A player block in the footprint postpones the change; it is not replaced. Chunk-load checks schedule only sections whose palettes contain lodge blocks and never load a neighboring chunk synchronously.

New placement uses the same footprint preflight. Missing terrain availability or a blocked cell prevents a partial new structure. Assembly rolls back newly added companions if a placement fails. A companion is adopted only when its part index and facing imply the exact same core location. Two lodges with adjacent, disjoint footprints remain independent. Pistons cannot separate the structure.

Breaking the core or a companion removes that lodge and produces one lodge item in ordinary survival breaking. Companion blocks have no separate drops. Replacing one part preserves the replacing block and cleans only the matching old structure. If a companion breaks while its core chunk is unavailable, a saved deferred teardown records the facing and drop intention; the core is removed once it naturally becomes available, instead of rebuilding the broken wall or forcing a chunk load. Creative breaking retains its no-drop behavior. Detached parts clean themselves when their owner can be checked safely.

## Dam and construction behaviour

Version 1.8.4 rebuilds the four dry dam layouts and four waterlogged layouts from full-size supplied logs. See `BEAVER_DAM_ART.md` for that artwork and its checks. The waterlogged row keeps its low swimming passage; construction and collision behaviour remain unchanged.

The earlier correction for three obsolete backing blocks also remains in place. New plans omit those obsolete construction pieces. Existing colonies can retire them only when their saved records identify them and the loaded terrain and applicable protection checks permit the work. That correction continues to preserve actual retaining dams, player-marked construction and changed or ambiguous pieces. The newly freed cells may then receive their legitimate fitted lodge wall parts.

Construction timber is now carried separately by each beaver. The animal walks to the colony stockpile, visibly handles a bundle for one second, and takes up to eight needed units. Successful wood placements spend only that animal's carried stock. Unused units return through a physical handoff; interruption and save/reload preserve the bundle. Death drops its remaining timber in a recoverable item. This is separate from hauling freshly gnawed timber to the stockpile.

## Sources, editing and validation

`art/beaver_structures/reference/beaver-lodge.json` preserves the supplied JSON exactly. The adapted editable lodge project, reference files, provenance and preview are in `art/beaver_structures`; the complete bundle also puts them under `model/structures`. The original uploaded project is retained as the user's attachment. Its adapted copy replaces the custom embedded mud image with the vanilla material reference.

Run `python3 art/beaver_structure_assets.py` from the source project to reproduce all structure assets, or `python3 art/beaver_lodge_importer.py` to regenerate only the lodge. The importer delegates the current fitted shell and multiblock states to `art/beaver_lodge_multiblock.py` while retaining its original import stage for the legacy fallback. The importer and its provenance identify the source geometry, common transform, fitted contour and added lining separately. Generation asserts exact equality of the original source faces with the retained legacy mesh.

Regeneration reads the preserved source reference and adds the fit transform and lining. It does not automatically consume edits to the already fitted `beaver_lodge.bbmodel`. To import a revised original design, update the source JSON and matching source project together and deliberately update the importer's source fingerprints and geometry checks. The fitted project already contains the placement transform and additional mud, so importing it as a new original without adapting those steps would apply them twice. Its ordinary Java block export is not a replacement for the 1.21.1 custom mesh.

`USER_LODGE_PREVIEW.png` is the historical pre-multiblock model render, not an in-game screenshot or a 1.19.0 preview. The 1.19.0 validation artifacts use the current production model and fitted contour. The current native client probe checks the model loaders and transformed geometry. GameTests cover actual local collision, all four entrances, injured residents entering and healing, protected and unloaded migration, adjacent structure ownership, player replacements, and single-item teardown across a saved unloaded boundary. `VALIDATION.md` records the checks actually executed and their limits.
