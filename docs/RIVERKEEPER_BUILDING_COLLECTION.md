# Riverkeeper building collection — Rivers and Roots 1.21.0

For Minecraft Java 1.21.1, Fabric and Java 21.

## Get started

Craft the collection from timber, sticks, reeds, thatch and a little copper, or open the River Survey Table's **Rewards** tab and scroll below equipment and forage. All nine items are also in the **Rivers and Roots** Creative tab and Creative Search. The railing is crafted only; it has no reward bundle. The collection works in existing terrain and with existing fishery boats.

A completed local task pays **5 Restoration Marks**. That buys eight boardwalks, two planted habitat baskets and a pennant. Two local tasks are enough for a whole viewing hide with Marks left over. One of each reward bundle in this table costs **22 Marks**.

| Reward | Quantity | Marks |
| --- | ---: | ---: |
| Riverkeeper Boardwalk | 8 | 2 |
| Boardwalk Steps | 4 | 2 |
| Riverkeeper Footbridge | 1 | 4 |
| Riverkeeper Viewing Hide | 1 | 8 |
| Riverkeeper Marker Sign | 2 | 1 |
| Planted Habitat Basket | 2 | 2 |
| Riverkeeper Lantern | 2 | 2 |
| Boat Pennant | 1 | 1 |

## Placing a riverside trail

**Boardwalks** are one-block modules. Place them in the surface layer of source water: their timber tops sit above the water, with visible legs below. **Steps** climb through four small treads from the edge facing you to the raised boardwalk level.

Boardwalks **build out like scaffolding**, so you can lay a walkway across water from the dry end:

- **Use a boardwalk on the top of one already placed** to lay the next plank at the far end of the walkway, in the direction you are facing. It walks along every boardwalk in that line, however long, so stand at the bank and keep clicking.
- **Use it on a side** to build out that way instead: the end of a walkway to carry on straight, or the side of one to start a branch.
- **Sneak** to place a boardwalk normally on the face you click, for example to stack one.

Nothing is placed, and nothing is used, if the line ends at a solid block or flowing water. A new plank keeps the grain of the one it was laid from when it carries on straight, and turns with the walkway round a corner. Planks laid in source water hold the water.

A **footbridge** is one item that places a three-block span, one block wide and two blocks high including its rails. It starts at the block you click and runs three blocks away from you, in the direction you face, so you can lay one from the end of a path or the far end of the last bridge. Its rail opening is wide enough to walk through. Leave this entire footprint clear.

### Legs and arches

Boardwalks, steps and footbridge decks stand on the riverbed. Each one's legs run down through the water to the bed, **up to three blocks deep**, and follow the deck when it is moved or broken. The legs are part of the deck: they cost nothing, drop nothing and can't be picked up, but they are solid: you can't swim through them and mobs path round them.

Where the water is **deeper than three blocks**, the legs can't reach, so the walkway is carried by a **timber lattice arch** instead. The arch springs from the last legs on each side and rises to meet the deck in the middle, its shape worked out from the width of the deep water: a short gap gets a shallow arch, a wide one a tall arch with diagonal webbing. A deck that runs out from a bank over deep water with no legs on the far side yet gets a braced bracket from the bank side, and turns into a full arch once you reach the other side.

A deck may stand at most **16 blocks** from the nearest legs on the bed. Further out than that, nothing is placed and the item is kept; the action bar says why. Build out from the bank, or across from legs on both sides. Existing walkways get their legs and arches when their chunk next loads. Supports never replace solid blocks: an arch or leg stops at anything already in the way.

### Railing

A **Riverkeeper Railing** is the footbridge's rail on its own: posts with a rope run and a handrail, three quarters of a block tall. Place it on a boardwalk, path or floor and it stands along the edge of the block nearest where you aim, or the edge in front of you if you aim near the middle. Click the outer end of a railing to carry the same line on into the next block. **Use another railing on a railed block to rail one more side**, so a corner or the end of a path can be railed on two, three or all four sides. Like a fence, it can't be jumped over. Breaking it drops one railing for each side it held, and it holds source water.

A **viewing hide** is one item that places a 3-by-3 platform, two blocks of usable interior headroom and a thatched roof, occupying a 3-by-3-by-4 envelope. The clicked cell is the centre of the floor. The open doorway faces you. The doorway and central room are real empty cells. Use the steps or a boardwalk to meet its raised floor, then crouch inside to watch herons through the viewing slits. Crouching here suppresses their ordinary close-player startle; harming a bird or its nest still produces its normal response.

Both structures check the whole required footprint before placement. Obstructions, colliding entities, protected positions or unloaded terrain cause placement to fail without consuming the item or removing terrain. Their parts save as ordinary block states. Breaking any part in Survival recovers **one** bridge or hide; waterlogged source water is preserved. Creative removal returns no item. Clearing a structure preserves unrelated neighbouring blocks and the hide's interior contents.

## Finishing the scene

**Marker signs** stand on a surface or attach to a wall, using Minecraft's normal sign editor. Front/back text, dyes, glow ink and waxing use the ordinary sign interactions. They share the collection's weathered timber and copper details.

**Planted habitat baskets** sit on a supporting surface, on a bank or in shallow source water. Each already contains a rush planting and contributes the existing **reed habitat** group to the shared survey and watershed assessment. They can complement other plants along a bare margin. Keep open channels between plantings. Removing their support drops the basket and retains its water.

**Riverkeeper lanterns** give light level 12. Place them on a suitable supporting surface or beneath a block to hang them. They can be waterlogged and fit beside the fishery's own mooring posts, entrances and boardwalks.

## Personalising a boat

1. Craft a **Boat Pennant**. Its undyed cloth is muted river green.
2. Optionally craft it together with a dye, or combine dyes for a custom mix using Minecraft's normal dyeing recipe.
3. Use the pennant on a fishery skiff. Survival consumes one pennant; the boat displays a small fluttering flag at its stern.
4. Use another pennant to replace it and receive the previous pennant back. Reusing an identical attachment does not consume another item.
5. Use **shears** to remove and recover the exact pennant, including its colour and name. Normal empty-hand interaction still opens the boat's cargo, and sneak-use with planks still repairs the hull.

The attachment is saved separately from all nine cargo slots. It survives saving/reloading and drops once with the boat's real cargo if the hull is destroyed. The flag uses interpolated client animation with an individual phase, so it moves gently when moored and flutters more while sailing.

## Crafting recipes

Each grid below shows the crafting-table rows from top to bottom. **—** is an empty slot. Planks and wool accept any item in their vanilla material tags; recipes can be mirrored by the normal crafting system. Obtaining the relevant ingredients unlocks the recipe-book entry.

### Riverkeeper Boardwalk — makes 6

| Left | Middle | Right |
| --- | --- | --- |
| Stick | Stick | Stick |
| Any planks | Any planks | Any planks |

### Boardwalk Steps — makes 4

| Left | Middle | Right |
| --- | --- | --- |
| Riverkeeper Boardwalk | — | — |
| Riverkeeper Boardwalk | Riverkeeper Boardwalk | — |
| Riverkeeper Boardwalk | Riverkeeper Boardwalk | Riverkeeper Boardwalk |

### Riverkeeper Footbridge — makes 1

| Left | Middle | Right |
| --- | --- | --- |
| Stick | — | Stick |
| Riverkeeper Boardwalk | Riverkeeper Boardwalk | Riverkeeper Boardwalk |
| Any planks | Any planks | Any planks |

### Riverkeeper Railing — makes 4

| Left | Middle | Right |
| --- | --- | --- |
| Stick | Stick | Stick |
| Stick | String | Stick |

### Riverkeeper Viewing Hide — makes 1

| Left | Middle | Right |
| --- | --- | --- |
| Thatch | Thatch | Thatch |
| Any planks | — | Any planks |
| Riverkeeper Boardwalk | Riverkeeper Boardwalk | Riverkeeper Boardwalk |

### Riverkeeper Marker Sign — makes 3

| Left | Middle | Right |
| --- | --- | --- |
| Any planks | Any planks | Any planks |
| Reed Bed | Copper Ingot | Reed Bed |
| — | Stick | — |

### Planted Habitat Basket — makes 1

| Left | Middle | Right |
| --- | --- | --- |
| Reed Bed | Rushes | Reed Bed |
| Reed Bed | Mud | Reed Bed |
| — | Reed Bed | — |

### Riverkeeper Lantern — makes 2

| Left | Middle | Right |
| --- | --- | --- |
| — | String | — |
| Reed Bed | Torch | Reed Bed |
| — | Copper Ingot | — |

### Boat Pennant — makes 2

| Left | Middle | Right |
| --- | --- | --- |
| Stick | Any wool | — |
| String | Copper Ingot | — |

Combine a pennant and dyes shapelessly to colour it; the wool used to craft a new pennant does not determine its colour.

## Performance and resource packs

The decorative blocks use reusable collision shapes and normal block updates. Legs and arches are worked out from a queue of changed decks, at most eight a tick per world, and only from loaded terrain: a walkway reaching into unloaded chunks is left until they load. The bridge and hide have no ticking block entities; recovery work happens on relevant block changes or chunk loads. Their checks use loaded terrain. Editable signs use the vanilla sign block entity. Pennant cloth motion is rendered on the client and does not add server AI decisions.

The editable model/recipe generators are in `art/riverkeeper_building_assets.py` and `art/riverkeeper_pennant_assets.py`. Original model assemblies, texture provenance and the complete source are included in the release bundle. The final build, gameplay and visual checks are listed in `VALIDATION.md`.
