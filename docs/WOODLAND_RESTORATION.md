# Woodland restoration

The River Survey Table can survey and restore woodland as well as rivers. Woodland uses the same Restoration Marks, the same reward shop and the same rules against paying twice as rivers do. This guide explains what the woodland survey measures, what its tasks ask for and how it pays.

Woodland is a greybox in this version: it has no new creatures, models or textures, and its numbers may still change after playtesting.

## Choosing woodland at a table

The table's sidebar has an **Ecosystem** button at the top. Click it to switch between **River** and **Woodland**. Each table keeps a separate project for each ecosystem, with its own size, plan and survey, so switching never loses either one. Switching clears the task you were tracking from that table.

A table that has never surveyed anything picks a starting ecosystem when it is opened: **River** if exposed freshwater lies within 12 blocks, otherwise **Woodland** if tree canopy lies within 12 blocks, otherwise River. After that it keeps the setting you give it. One exception: a table left on River that has never surveyed any water picks again after the world is reloaded.

A table set to Woodland still serves a Sustainable Fishery from its river project: the fishery reads only the river survey.

## What the survey measures

The survey starts from tree canopy within 12 blocks of the table and follows the wood outwards. It measures **cells**: a cell is two block columns side by side, so a chunk holds 128 cells. A cell belongs to the wood when it has canopy, or is close enough to canopy for its kind of wood (4 blocks in most woods, 12 in wood pasture). The wood carries on across streams up to 3 cells wide. An open patch enclosed by the wood joins it as a glade if it is no bigger than 256 cells; a bigger opening is left out.

The survey covers every chunk whose centre lies within the chosen range of the table, so it measures whole chunks rather than a circle.

### The kind of wood

Each cell takes its kind of wood, or **form**, from its biome. The form sets the targets the wood is scored against.

| Form | Biomes | Canopy | Glades | Shrubs | Field layer | Ground layer | Tree kinds | Dead wood | Old trees | Soft edges |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Broadleaf woodland | forests, birch, dark and jungle forests | 65–85% | 5% | 15% | 40% | 20% | 3 | 8% | 5% | 60% |
| Conifer woodland | taiga, groves, windswept forest | 55–80% | 4% | 10% | 35% | 40% | 2 | 10% | 6% | 50% |
| Wet woodland | swamps, mangrove swamps | 45–75% | 6% | 15% | 50% | 35% | 2 | 15% | 4% | 60% |
| Wood pasture | savanna, cherry grove | 15–40% | 10% | 5% | 70% | 5% | 2 | 10% | 15% | 40% |

Datapacks can change the forms and their biomes in `data/<namespace>/habitat_forms/woodland/`. They cannot change the Mark values.

Plains, meadows and other open land are not woodland. Trees planted there can be surveyed, but they never pay by area.

### The quality score

The wood's quality, out of 100, is built from eight parts:

| Part | Weight | What counts |
| --- | ---: | --- |
| Canopy | 20% | Canopy cover inside the form's band, plus glades that have flowers, ferns or grass. Too much canopy loses points as well as too little. |
| Understorey | 10% | Shrubs: azalea, flowering azalea, sweet berry bushes and low leafy bushes. A shrub counts for its own cell and its four neighbours. Saplings count for no more than half the target. Two kinds of shrub score best. |
| Field layer | 8% | Ferns, flowers, pink petals and grass. Two kinds score best. |
| Ground layer | 7% | Moss, moss carpet, podzol or rooted dirt. |
| Tree mix | 15% | Canopy species, each counted once it makes up a meaningful share of the canopy. |
| Dead wood | 15% | Fallen logs on the ground, standing dead trunks without leaves, and mushrooms on or beside logs. Dead wood counts for its own cell and its four neighbours. Two kinds score best. |
| Structure | 10% | Old trees (a 2×2 trunk, or a trunk at least 11 logs tall) cover the canopy within 3 blocks of them; saplings add regeneration. |
| Edges | 15% | Where the wood meets open land, a soft edge has shrubs, saplings, ferns or flowers on the open ground just outside the trees. Short grass alone is not enough, and fences or walls make an edge hard. A wood with no open edge in the survey scores full marks here. |

Fences, walls, rails, paths and farmland inside the wood cost half a point of quality for every 1% of its cells they stand in.

A typical wood straight from world generation scores about 40, so most of the work is adding what generation leaves out: shrubs, a ground layer, more kinds of tree, dead wood, old trees and soft edges.

## Project sizes

| Size | Range | Goals at most | Survey limit | Needs at least | Final quality |
| --- | ---: | ---: | ---: | --- | ---: |
| Small | 24 blocks | 5 | 1,536 cells | 300 cells reaching 12 blocks from the table | 70 |
| Medium | 36 blocks | 8 | 3,072 cells | 900 cells reaching 20 blocks | 73 |
| Large | 48 blocks | 12 | 4,096 cells | 1,800 cells reaching 28 blocks | 76 |
| Huge | 64 blocks | 16 | 7,168 cells | 3,200 cells reaching 40 blocks | 79 |

As on rivers, a larger size does not make a small wood count as a large one: both minimums must be met before the table makes a plan.

## The tasks

The planner chooses tasks from what the wood actually lacks, spread across the surveyed area. Each local task pays **5 Marks** once; **A living wood** pays **10**.

| Task | What to do |
| --- | --- |
| Leave dead wood | Leave fallen logs, standing dead trunks or mushrooms on wood in the marked places. Larger tasks need at least two kinds. |
| Open a clearing | Fell the marked trees to open a glade where the canopy is too closed, then let at least half of it grow flowers, ferns or grass. The planner never marks the big old trees. |
| Thicken the understorey | Grow shrubs in the marked cells. Saplings help, but only up to half. |
| Mix the tree species | Grow the asked number of different trees to full height here. Saplings do not count until they grow. |
| Soften a hard edge | Plant a band of shrubs, saplings, ferns or flowers on the open ground just outside the trees, and take away fences or walls there. |
| Shade the stream with bankside trees | Grow trees with canopy on the land beside the water. Woodland pays for the trees on the bank; the water stays the river's, which can still pay for its own leafy shade. |
| A living wood | Raise the whole wood's quality to the size's final target. |

Track a task as for rivers: its markers and progress stay on screen while you work, and a finished task pays automatically once it has been checked.

## How woodland pays

**Tasks** pay 5 or 10 Marks each, exactly as river tasks do.

**The uplift bonus** pays for measured improvement in quality, collected at the table:

**1 Mark = 150 cell quality points.**

So restoring 100 cells from 40 to 80 earns 100 × 40 ÷ 150 = 26 Marks, and a chunk can pay at most 85 Marks. Woodland pays 150 points per Mark where rivers pay 50 because a wood has many more cells than a river has water columns. Woodland is designed to pay about as well as river restoration for the same amount of work. This number is provisional until playtesting.

The rest of the arithmetic follows the river rules in [Restoration rewards](RESTORATION_REWARDS.md): each chunk is a patch with its own baseline, cell mask and paid amount for each player, and fractional credit is kept for later.

One difference: felling trees in a registered patch lowers its quality instead of zeroing the patch, so the uplift falls in proportion to the cells lost.

### The starting baseline

- **Newly generated forest** records its quality and its woodland cells when the chunk is generated. A patch registers only once every one of those cells is measured as woodland, and its baseline is the higher of the generated quality and the quality you first measure. Clear-felling a wood before you survey it therefore cannot create uplift: the patch does not register until the trees are back, and putting back the original wood pays nothing.
- **Older terrain** from saves made before this version takes your first accepted survey as its baseline, as rivers do. Survey before you start work.

### What can never pay twice

- **Cutting down and replanting.** Uplift is paid once per point of improvement. Task receipts record which cells paid, so removing and replacing the same logs, shrubs or trees cannot complete a task again, even if the table moves or the task's position shifts.
- **Planting new woodland.** A patch's cells are fixed when it registers. New trees outside them can lift the quality of the original cells, but never the number of cells paid for, and new woodland on plains or meadow never pays by area.
- **One column, one ecosystem.** A block column paid by the river ledger is never paid by the woodland ledger, and the other way round, for both uplift and tasks.

Each player has their own ledger, so several players can restore the same wood and each is paid for their own progress.

## Completing a plan

Finishing every task of a plan records the completed site and grants the **Living Wood** advancement. A Woodland Steward Plaque is planned for a later version.

## Multiplayer and versions

The table's network messages are now `restoration_view_v2`, `restoration_action_v2` and `restoration_tracking_v2`. Clients and the server must run the same version.

Opening a world saved with this version in an older one keeps river progress, but loses woodland projects and woodland ledgers. Back up your world first.
