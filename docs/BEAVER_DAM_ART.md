# Beaver dams with full-size timbers

## Current layout — 1.13.0

New colonies use solid dam blocks with one continuous submerged 2x1, 2x2 or 3x2 opening as span and water depth permit. A separate opening block has sixteen outer-rim masks. The masks frame only the perimeter, leaving internal seams clear through all dam layers. Side abutment variants turn the original full-length timbers along the flow so their ends do not obstruct the hole. Recorded older colonies keep their original passage until a safe bounded upgrade can prepare the new opening first.

Opening bindings now meet at trimmed corners, and adjoining full-size timbers cross at shallow angles rather than sharing overlapping planes. This removes the coplanar faces responsible for flickering without shrinking the supplied 4 × 4 × 32 logs or changing their face UVs. The assembled-geometry regression covers all three aperture sizes, four layout variants, four facings and the standalone frame's three adjacency axes; it checks the actual Minecraft-baked vertices as well as the generated source meshes.

New plans curve the dam outside its central tunnel, vary the upstream and downstream outlines, spread the lower supports into timber toes and add uneven crest courses above the water-retaining level. Retaining banks receive varied margins and stepped upper shoulders. These are real placed-block profiles; the already completed footprint of an existing colony is retained. The supplied lodge exterior and original timber texture remain unchanged; the 1.13.0 interior is described below.

The same original 4x4x32 timber appears in four Stockpile tiers and four reinforced-mud variants. Stockpiles grow from a low permanent cradle to a high irregular stack. Three horizontal, skewed timbers pierce each mud variant, exposing opposite ends. All mud uses `minecraft:block/mud`; the original timber atlas and supplied exterior lodge elements remain unchanged.

Run `python3 art/beaver_engineering_assets.py` **after** the older generators below. It installs the current SOLID/BORDER-aware dam blockstates as well as the stockpile, reinforced mud and opening models. The editable projects, original geometry provenance and current PNG sheets are under `art/beaver_structures`. The current sheets render actual Minecraft-baked vertices with illustrative lighting; they are not in-game screenshots.

## Access ramps and open lodge interior

The new Beaver Access Ramp has four quarter-block treads with matching selection and collision. Three original two-block cross timbers pass through its official vanilla mud, with their ends visible beyond its sides. Two ramps plus a support brace can make a two-block wall climbable. Their mesh contains only exposed mud faces; adjacent step layers do not introduce coincident internal surfaces.

`art/beaver_access_ramp_assets.py` reproduces the ramp model, editable Blockbench project, blockstates, item, recipe, loot and material provenance. It uses the same original source timber and unchanged atlas. New plans can place occasional pairs outside the pool; an unfinished colony may request a bounded paid access repair after a genuinely stalled route. The ramps are separate supported additions and do not cut the water-retaining wall.

The lodge retains every original supplied exterior element. Inside it, separate tapered mud panels, sloping upper wall facets and a vaulted roof replace the rectangular box. Recessed gap filling is clipped away from the room. The entrance and chamber are actually open; inside faces use `minecraft:block/mud`. Collision is checked through the real world in all four orientations, including entry and resting by injured workers.

## Retained earlier dam artwork

Version 1.8.4 introduced the retained dam artwork from the supplied `long-log.json` and unchanged `long-log.png` atlas. Its single log measures **4 × 4 × 32 model units**, or **0.25 × 0.25 × 2 Minecraft blocks**. Each timber keeps those dimensions. Positions and rotations vary; the logs retain their full size and original face UV mapping. The following describes these earlier assets; thin submerged sills now apply only to legacy states awaiting a safe upgrade.

## Appearance

The four dry layouts use overlapping timbers, crossed braces, uneven layers and a broken crest. Minecraft mud sits behind and between the logs. Adjacent block models form a continuous tangle rather than separate small timber boxes. The long timbers extend beyond their central block cell, with modest cosmetic overhang at the crest.

The four submerged layouts use the same full-size log. Their timbers sit partly below the foundation's block origin, with every rendered top at or below two model units. This keeps the swimming passage above the existing sill open without changing log dimensions. Ordinary terrain and mud cover the recessed portions where the foundation meets the riverbed.

The existing weighted blockstates select four stable dry layouts and four stable waterlogged layouts with quarter-turn rotations. The inventory model uses the first dry layout with an appropriate display scale. Inventory display scaling does not change the log's world dimensions.

## Materials and rendering

The original atlas supplies the bark and cut ends without pixel changes. Every log uses the complete source UV rectangles. Official **`minecraft:block/mud`** supplies gap filling and particles; resource packs that replace vanilla mud also affect these structures. No vanilla texture PNG is embedded or bundled.

Small rotations on multiple axes give the timbers a natural arrangement and reduce overlapping flat faces where models meet. The client loads explicit textured quads and uses the existing normal-aware Fabric mesh baker shared with the lodge. Each resource reload prepares fresh geometry and atlas bindings. Vanilla-compatible wrapper models supply parent metadata and item display transforms.

The supplied lodge reference files and all 42 original exterior elements retain their exact geometry and UVs. Version 1.13.0 intentionally replaces the added interior mud box with a vaulted shell. The existing dam IDs, water states and colony work remain compatible.

## Editing and reproduction

The eight editable dam projects and their provenance are in `art/beaver_structures`, also provided under `model/structures` in the complete bundle. The supplied source log JSON and atlas remain in `reference/`. Mud stays an external vanilla texture reference in Blockbench; link it to the installed game's `assets/minecraft/textures/block/mud.png` if you need a texture preview in the editor. Minecraft resolves it automatically in game.

From the source project, run `python3 art/beaver_dam_assets.py` to regenerate the dam assets. The general `art/beaver_structure_assets.py` workflow also delegates to this generator and retains the supplied lodge importer. The generated editable projects represent the final geometry; regeneration uses the generator's source layout definitions.

## Preview and checks

`DAM_PREVIEW.png` renders the actual shipped meshes. It includes a joined structure view to show how the full-length timbers overlap, rather than relying only on a single isolated block. The preview is a model render with illustrative lighting.

Independent checks compare every timber's dimensions and UVs with the supplied source, verify official mud references, inspect editable/runtime parity, test inventory framing, inspect adjacent and stacked sections, and preserve the submerged passage. Separate headless Minecraft/Fabric client checks validate the loaded models, facings, weighted blockstates, item model and resource reloads. `VALIDATION.md` records the exact executed scope.
