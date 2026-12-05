# Ecosystem restoration: design

Status: **Phase 0 design, for review.** No code has changed yet. Phase 1 starts only after the owner approves this document.

This document generalises the river restoration loop so that any ecosystem can use it, then adds woodland as the second ecosystem. It covers:

1. [Goals and constraints](#1-goals-and-constraints)
2. [The shared restoration core](#2-the-shared-restoration-core)
3. [How each river class maps onto the core](#3-how-each-river-class-maps-onto-the-core)
4. [The woodland ecosystem](#4-the-woodland-ecosystem)
5. [Credit and units per Mark](#5-credit-and-units-per-mark)
6. [Anti-exploit rules](#6-anti-exploit-rules)
7. [Save format and migration](#7-save-format-and-migration)
8. [Network payloads](#8-network-payloads)
9. [Performance budgets](#9-performance-budgets)
10. [Phase plan and tests](#10-phase-plan-and-tests)
11. [Out of scope: where it plugs in later](#11-out-of-scope-where-it-plugs-in-later)
12. [Open questions and recommendations](#12-open-questions-and-recommendations)
13. [Risks](#13-risks)
14. [Sources](#14-sources)

---

## 1. Goals and constraints

**Outcome.** One restoration core that knows nothing about water. Rivers become its first implementation and woodland its second. A later ecosystem (bog, hay meadow, hedgerow, saltmarsh) is added by implementing a handful of interfaces and supplying data; the ledger, the credit arithmetic, the table session, task tracking and the reward shop do not change.

**Rivers must not change.** Every number a player or another system sees from rivers stays identical:

- habitat scores, forms, plans and task assessments;
- the wallet, fractional remainder, earned Marks, baselines, paid units and receipts in existing saves;
- the consumers of river quality: beaver settlement (`beaverMinimumRiverQuality`), the fishery's 80/100 licence (`FisheryPolicy.MIN_QUALITY`), water colour and particles (`RiverHealthAppearance`), and `WatershedManager`'s Thriving/Normal/Sparse states;
- river deliveries and the Beavers and Fish tabs, which read the table's river survey.

Phase 1 proves this with golden tests written against the current code before any refactoring.

**Facts about Minecraft 1.21.1 that shape woodland.** Checked against the 1.21.1 jar in this build:

- There is **no leaf litter, bush, firefly bush or fallen-tree generation** in 1.21.1. Those arrived in Java Edition 1.21.5, "Spring to Life" ([Mojang patch notes](https://feedback.minecraft.net/hc/en-us/articles/35298208390797-Minecraft-Java-Edition-1-21-5-Spring-to-Life)). Vanilla 1.21.1 forests therefore have almost no dead wood, no shrub layer and little ground flora. That makes them poor woodland in ecological terms, and it means that most vanilla woods will start with similar, low scores (see [Risks](#13-risks)).
- `#minecraft:saplings` contains the six tree saplings plus `cherry_sapling`, `azalea`, `flowering_azalea` and `mangrove_propagule`. The woodland classifier must therefore check azalea and flowering azalea *before* the saplings tag, because they are shrubs, not saplings.
- Fabric Data Attachment API 1.4.5, which this build uses, logs `Unknown attachment type … skipping` and drops any chunk attachment it does not recognise. This matters for downgrades ([section 7](#7-save-format-and-migration)).

---

## 2. The shared restoration core

New package: `dev.riversandroots.restoration.core`. Every type below is ecosystem-agnostic.

### 2.1 Interfaces

| Type | Responsibility |
| --- | --- |
| `Ecosystem` | One registered ecosystem with a stable string ID (`river`, `woodland`). Supplies everything below, plus a display title and a check for whether a table anchor suits it. |
| `Ecosystems` | The registry. Iteration order is fixed (river first). Lookup by ID; an unknown ID returns empty, never throws. |
| `HabitatSection` | Immutable evidence from one bounded survey: `seed()`, `columns()` (the measured unit of account), context cells, `surveyedAt()`, and the coverage and freshness flags `limited()`, `unloadedEdges()`, `capacityLimited()`, `missingColumns()`, `missingTargetPositions()`. Also `maxPathDistance()`, `maxObservationAge(now)`, `isFreshAt(…)`, `retainedColumns()` and `ecosystem()`. |
| `HabitatColumn` | One measured column: `pos()`, `observedAt()`, `form()`, and the generated-baseline metadata the scanner preserves (`generatedBaselineQuality()`, `generatedColumns()`). |
| `HabitatForm` | An ecosystem's character and its targets: `id()`, `title()`. |
| `HabitatScorer` | `quality(section)` and `patchQuality(section, chunk)`, both 0–100, plus `dominantForm(section)`. |
| `HabitatScanner` | `step(int budget)` returning the work used, `isDone()`, `result()`, `phaseName()`. Never loads chunks or adds tickets. |
| `TaskKind` | A qualified task kind: ecosystem plus name (`river:riffle`, `woodland:deadwood`). Knows its Marks (5 for a local task, 10 for the whole-habitat goal), whether it is the whole-habitat goal, and its legacy save name (river only). |
| `TaskPlanner` | `createPlan(section, range)`, `assess(plan, section)`, `plan(seed, range, goals)` and `goal(…)` (to rebuild a saved plan), and `evidence(section)`, whose `parts(goal)` are the physical evidence columns and their source columns that a receipt records. `newContribution(kind, parts, paid)` and `requiredEvidence(goal, tier)` decide whether unpaid evidence is enough for a receipt. |
| `HabitatPlan`, `PlannedGoal`, `HabitatAssessment`, `AssessedTask` | Read-only views of a plan, its goals (`key`, `TaskKind`, `anchor`, `radius`, `required`) and their assessment (`quality`, `summary`, tasks with `current`, `required`, `complete`, `targets`, `colour`). |
| `CreditPolicy` | A record: `unitsPerMark()`, `maxColumnsPerPatch()` and `zeroPatchWhenColumnMissing()` (see [5.3](#53-missing-columns)), with `maxRemainder()` and `currentQuality(quality, present, registered)`. Which measured columns may enter a new uplift patch is decided by `Ecosystem.register`. Task Marks (5 and 10) are fixed in `TaskKind`, not per ecosystem. |
| `TierSpec` | The ecosystem's numbers for each of the shared Small, Medium, Large and Huge sizes: range, goal budget, scan capacity, minimum span, minimum measured columns, whole-habitat quality target, and the eligibility message. |
| Baselines | `Ecosystem.captureGeneratedBaseline(world, chunk)` runs in the SPAWN generation stage, and `Ecosystem.register(world, section, chunk, columns)` reads the generated baseline when a patch is first registered. Each ecosystem owns its own chunk attachment. |
| `FieldOverlay` | Merges fresh local fieldwork observations over a saved survey to produce the live display section: `reset(base, acceptedScanDuration)`, `clearObservations()`, `display()`, `scanner(world, centre, radius)` (the small fieldwork scanner for one tracked task) and `merge(world, fresh, centre, radius, now)`, which reports whether every chunk was loaded and whether any habitat changed. `LiveFieldwork` keeps the timing, budgets and verification. |
| `SurveyStyle` | Outline colour, survey heading, unit label ("water blocks", "woodland cells"), quality noun, reward description, whether the river-only Beavers and Fish tabs apply, and the player-facing messages the table and manager show (idle, scanning, nothing found, busy, the exploration task, claiming before the survey is complete, and revisiting old evidence). |

### 2.2 Changes from the proposed shape, and why

The brief proposed a shape and invited adaptation. These are the changes:

1. **`HabitatSection` is an interface, not a shared record.** `RiverSection` implements it directly, and its record components, constructors and methods stay exactly as they are. More than twenty call sites build or read `RiverSection` (the scanner, beavers, fisheries, deliveries, watershed, fieldwork and tests). Wrapping or replacing the record would rewrite river logic that the brief says to leave alone.
2. **Plans, goals and assessments are interfaces as well.** `SurveyChallenges.Goal`, `Plan`, `Task` and `Assessment` implement them, and the river `Kind` enum stays. Each `Kind` maps to a `TaskKind` (`RIFFLE` ↔ `river:riffle`). The river planner, the table's saved plan format and the fishery's `table.assessment().quality()` all keep working unchanged.
3. **No Java generics across the manager.** Each section knows its `Ecosystem`. An ecosystem's methods accept the base types, check that the section is their own and cast. The manager, the table and the payloads hold sections and plans for several ecosystems side by side, and generic wildcards would spread through all of them for little safety.
4. **The ledger is nested per ecosystem, not one flat map with qualified keys.** See [7.1](#71-field-journal-fieldjournalstate). This makes per-ecosystem record limits natural, and leaves every existing river key and NBT field where it is. Patch keys stay `<dimension>:<chunk>` inside each ledger, so a lookup in another ecosystem's ledger uses the same key.
5. **Woodland's unit of account is a two-column cell, not every column.** See [4.2](#42-scanner).
6. **Woodland surveys whole chunks.** Its footprint is every chunk whose centre lies within the selected range, so every surveyed chunk can register an uplift patch. See [4.2](#42-scanner).
7. **The rule for missing columns is per ecosystem.** Rivers keep zeroing a whole patch; woodland scores missing cells as zero. See [5.3](#53-missing-columns).
8. **The class names stay.** `RiverkeeperRewardService`, `RestorationTaskRewards`, `RestorationManager`, `LiveFieldwork` and `RiverSurveyTableBlockEntity` become ecosystem-aware but keep their names, so diffs, docs and git history stay readable.

### 2.3 What becomes generic

| Class | After Phase 1 |
| --- | --- |
| `RestorationCredit` | Pure arithmetic taking a `CreditPolicy`. The existing static methods remain and use the river policy, so every current caller and test is unchanged. |
| `RiverkeeperRewardService` | `observe`, `preview`, `award`, `completeProject` and `completionClaimed` take an `Ecosystem` and work on that ecosystem's ledger. The shop, wallet, legacy-item exchange and forage milestones stay shared. |
| `RestorationTaskRewards` | Works on `PlannedGoal`, `TaskKind` and `TaskPlanner.evidence`. River receipt keys keep their current format. |
| `FieldJournalState` | One wallet per player plus one ledger per ecosystem ([7.1](#71-field-journal-fieldjournalstate)). |
| `RiverSurveyTableBlockEntity` | One project slot per ecosystem; the river slot is the current fields ([7.2](#72-survey-table)). |
| `RestorationManager` | Scan jobs keyed by table and ecosystem, in the same per-world queue and budget. Sessions and tracking carry the ecosystem. |
| `LiveFieldwork` | Watches keyed by table, ecosystem and goal; the per-ecosystem `FieldOverlay` does the merging. |
| `RestorationTier` | Stays as the four shared sizes. Per-ecosystem numbers move to `TierSpec`; the river spec reproduces today's numbers and messages exactly. |

**One wallet per player.** `RestorationMarks` and `RestorationMarksEarned` are shared. Marks earned from any ecosystem count towards the Beaver Forage Bundle milestones (10, then every 80), because `RestorationCredit.forageAwards` reads the shared earned counter.

### 2.4 Phase 1 as built

Phase 1 kept to this design, with these differences in detail:

- **One river class.** `RiverEcosystem` is the river's `Ecosystem`, `HabitatScorer` and `TaskPlanner` in one thin class. It delegates to `RiverEcology`, `SurveyChallenges` and `TaskRewardEvidence`, so no separate `RiverScorer` or `RiverTaskPlanner` exists. `RiverFieldOverlay` holds the fieldwork maps that used to sit in `LiveFieldwork.State`.
- **The fieldwork scanner belongs to the overlay**, not the planner: the overlay already knows the entrances to scan from.
- **`SurveyProject`** holds one ecosystem's state on a table ([7.2](#72-survey-table)). Table-level calls in `RestorationManager` (`claimReward`, `taskViews`, `rewardPreview`) act on the table's selected project, and each has a `SurveyProject` overload. `requestSurvey(world, table, force)` still means the river, for the fishery. `awardTaskMarks(player, table)` pays every project on the table, since each pays only its own verified tasks.
- **Saved table projects** sit under `Projects/<id>` rather than a compound named after one ecosystem, so a third ecosystem needs no new key.
- **Rule 4 for tasks** ([6](#rule-4-a-column-is-paid-by-at-most-one-ecosystems-ledger)) is checked when evidence is counted: a column that any other ecosystem's task ledger has paid counts as already paid. For uplift, columns another ecosystem's ledger has registered in that chunk are removed before `Ecosystem.register` sees them. Both checks find nothing in a river-only journal.
- **Tests added in Phase 1:** golden river scores at every size; the field journal, survey table and generated-baseline save fixtures; task kind names, receipt keys and credit arithmetic (`RestorationCoreTest`); ledger separation, limits, the `Ecosystems` save layout and unknown ledgers (`EcosystemLedgerTest`); and unknown table projects (`RestorationSaveFixtureGameTests`). Loading a known non-river ledger, and rule 4 between two real ecosystems, can only be tested once woodland is registered, so those tests come with Phase 2.

---

## 3. How each river class maps onto the core

| Core concept | River implementation (Phase 1) | Woodland implementation (Phase 2) |
| --- | --- | --- |
| `Ecosystem` | `RiverEcosystem` (new, thin) | `WoodlandEcosystem` |
| `HabitatSection` | `RiverSection` implements it; no logic change | `WoodlandSection` |
| `HabitatColumn` | `RiverSection.WaterCell` | `WoodlandSection.Cell` |
| Context cells | `RiverSection.BankCell` | `WoodlandSection.Context` (edge land and water) |
| `HabitatForm` | `RiverForm` (the enum implements it) | `WoodlandForm` (a record loaded from data) |
| `HabitatScorer` | `RiverEcosystem`, delegating to `RiverEcology.quality`, `patchQuality` and `dominantForm` | `WoodlandEcology` |
| `HabitatScanner` | `ConnectedRiverScanner` implements it; `forFieldwork` is the river overlay's fieldwork scanner | `WoodlandScanner` |
| `TaskPlanner` | `RiverEcosystem`, delegating to `SurveyChallenges` and `TaskRewardEvidence` | `WoodlandChallenges` and `WoodlandRewardEvidence` |
| `TaskKind` | Each `SurveyChallenges.Kind` becomes `river:<name>`; its save name stays the enum name | `woodland:<name>` |
| `CreditPolicy` | 50 units per Mark, 256 columns per patch, zero the patch on a missing column, every measured water column eligible | 150 units per Mark (provisional), 128 cells per patch, missing cells score zero, generated-woodland eligibility |
| Baselines | `RiverEcology.captureGeneratedBaseline` and `generatedBaseline`; attachment `generated_river_baseline`, version 1 | `WoodlandBaseline`; attachment `generated_woodland_baseline`, version 1 |
| `TierSpec` | Today's `RestorationTier` numbers | The woodland size table in [4.5](#45-sizes) |
| `FieldOverlay` | `RiverFieldOverlay`: the water and bank maps moved verbatim out of `LiveFieldwork.State` | Woodland cell overlay |
| `SurveyStyle` | `0x68D5D0` (the river palette colour), "RIVER SURVEY", "water blocks", and today's river messages, word for word | New `WOODLAND` palette entry, "WOODLAND SURVEY", "woodland cells", "A living wood" |

The river consumers outside restoration (`BeaverRiverCondition`, `FisheryPolicy` and `SustainableFisheryBlockEntity`, `RiverHealthAppearance`, `WatershedManager`, the river generator) keep calling `RiverEcology` statics directly. They need no code change at all, and the golden tests cover the sections they build.

---

## 4. The woodland ecosystem

### 4.1 What counts as the wood

The wood is every woodland cell **reachable from the table's anchor through canopy, or within a few blocks of canopy**, inside the survey footprint. Clearings that the wood encloses count as part of it.

- A cell has **canopy** when the vanilla heightmaps differ (`MOTION_BLOCKING` above `MOTION_BLOCKING_NO_LEAVES`) and the top leaf block is at least four blocks above the ground. Leaves lower than that are a shrub, not canopy.
- A cell without canopy is still woodland if it lies within the form's **connection gap** of a canopy cell: 4 blocks for broadleaf, conifer and wet woodland, and 12 blocks for open wood pasture, whose trees stand far apart. Without the wider gap, a survey of a savanna would stop at the first tree.
- **Enclosed clearings.** A gap too wide to cross is checked once the main search finishes. If it closes within 256 cells (512 m², about a 23-block glade) without reaching unknown terrain, the footprint boundary or open land, its cells join the wood as clearing cells.
- **Water is context, never woodland.** A column whose surface is water is recorded as water context. The search may cross up to three consecutive water cells, so a stream does not split a wood, but water cells are never measured or credited by woodland.

### 4.2 Scanner

Woodland is large and three-dimensional, so the scanner does not flood-fill blocks. It reads a fixed grid of columns.

**Cells.** Within each chunk, columns are paired along x: (2k, z) with (2k+1, z). Each pair is one **cell** of 2 m². The member with an even `x + z` is the cell's **sample column**. This gives a staggered checkerboard (as `WatershedManager` uses), so any straight line one block wide, such as a path or a fence, is always crossed by samples. Pairs never straddle a chunk boundary, so every chunk has exactly 128 cells, fixed in world coordinates. The ledger's evidence is therefore stable from survey to survey.

**Per cell, as one bounded unit of work** (at most about 50 block reads; typically 25–35):

1. Four heightmap lookups: `MOTION_BLOCKING` and `MOTION_BLOCKING_NO_LEAVES` for both columns.
2. A low-band walk from one block below the ground to four above it, in **both** columns: understorey, field layer, ground layer, fallen dead wood, fungi on wood, barriers and saplings. Every column in the wood is read at this height, so a player's bush, log or flower always counts, whichever column it is placed on.
3. A downward walk in the sample column from the top of the canopy to the ground, capped at 32 blocks: canopy depth, leaf species, trunk species and height.
4. When a trunk is found, a few extra reads: three for a 2×2 trunk, and four for leaves around the top of a standing trunk (a snag test).

The cell lattice is searched outwards from the anchor. Its neighbours are the four diagonal sample positions. Only loaded chunks are read, through `getWorldChunk`, which returns nothing for an unloaded chunk; unknown cells are recorded as missing exactly as the river scanner records them. Retained observations from earlier fieldwork are reused with their observation times, and the freshness window is the same five game minutes.

**Footprint.** A survey covers every chunk whose centre lies within the selected range of the anchor. Within those chunks it measures every woodland cell connected to the anchor. Surveying whole chunks rather than a disc matters for the ledger: an uplift patch registers only when its chunk is fully measured ([6](#6-anti-exploit-rules)), and with a 64-block disc about 40% of the cells would fall in chunks that could never register.

**Edges.** Non-woodland land cells within three cells of the wood are recorded as edge context, with their scrub and barrier evidence. A boundary set by the footprint, the survey range or unknown terrain is **not** an edge; only open land that was actually observed is.

**Phases.** `CACHE` (retained observations), `SEED`, `WOOD` (lattice search), `EDGE`, `CLEARINGS`, `ASSEMBLE` (influence and edge scoring per cell), `DONE`. Every phase spends from the same `step(budget)` allowance, as the river scanner's do.

### 4.3 Evidence per cell

| Evidence | How it is read |
| --- | --- |
| Canopy | Heightmap difference, with leaves at least four blocks above the ground. Also canopy depth (number of leaf blocks) and the top leaf's species. |
| Understorey (shrub layer) | Azalea, flowering azalea and sweet berry bushes, or leaves one to three blocks above the ground with no trunk beside them (a bush). Saplings are recorded separately ([Q5](#q5-how-should-saplings-count-and-how-is-sapling-spam-stopped)). Tag: `riversandroots:woodland_understorey`. |
| Field layer | Ferns, large ferns, flowers (`#minecraft:flowers`, which includes pink petals), short grass and tall grass. Tag: `riversandroots:woodland_field_layer`. |
| Ground layer | Moss blocks, moss carpets, podzol and rooted dirt. 1.21.1 has no leaf litter block, so podzol stands in for litter and humus. Tag: `riversandroots:woodland_ground_layer`. |
| Tree species | Each distinct log or leaf type, with the suffixes `_leaves`, `_log`, `_wood`, `stripped_` and `flowering_` removed, so oak leaves and oak logs are one species. Other mods' trees count automatically. |
| Dead wood: fallen | A log or wood block lying with its axis along x or z, on the ground. Stripped variants count. |
| Dead wood: snag | A vertical trunk at least three logs tall, standing on the ground, with no leaves within two blocks of its top, in its own column or the four beside it. |
| Dead wood: fungi | A brown or red mushroom growing on, or directly beside, a log or wood block. |
| Dead wood: other | Anything in `riversandroots:woodland_dead_wood` within two blocks of the ground, such as this mod's gnawed logs, or blocks added by other mods or datapacks. |
| Veteran structure | A 2×2 trunk, or a continuous vertical trunk at least 11 logs tall. Minecraft trees do not record their age, so size stands in for it. |
| Regeneration | Saplings present. |
| Barrier | A block in `riversandroots:woodland_barriers` within the cell's low band. This tag holds `#riversandroots:watershed_barriers` (fences, walls, planks, brick, concrete and so on), `minecraft:dirt_path`, `#minecraft:rails` and `minecraft:farmland`. |

**Influence.** A shrub or a piece of dead wood benefits more than the block it stands on. Understorey and dead wood count for their own cell and its four lattice neighbours, about 10 m². Ground and field layers are carpets and count only where they are. This matches the river's rule that a bank plant within three blocks supports the water beside it.

### 4.4 Forms

Woodland forms live in data at `data/riversandroots/habitat_forms/woodland/<id>.json`, so datapacks and later ecosystems can tune them. Each file has a title, the biomes it covers (IDs or `#tags`), a priority for overlapping matches, a connection gap, and the targets below. Invalid files are logged and the built-in default for that form is kept. Forms are server-side only; the client receives titles in the survey payload.

| Form | Canopy cover band | Glades | Understorey | Field layer | Ground layer | Tree species | Dead wood | Veteran trees | Soft edges | Connection gap |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Broadleaf woodland | 65–85% | 5% | 15% | 40% | 20% | 3 | 8% | 5% | 60% | 4 |
| Conifer woodland | 55–80% | 4% | 10% | 35% | 40% | 2 | 10% | 6% | 50% | 4 |
| Wet woodland | 45–75% | 6% | 15% | 50% | 35% | 2 | 15% | 4% | 60% | 4 |
| Open wood pasture | 15–40% | 10% | 5% | 70% | 5% | 2 | 10% | 15% | 40% | 12 |

Read each percentage as a share of the form's cells, except veteran trees (a share of canopy cells) and soft edges (a share of edge cells). They are scoring targets in the style of `RiverForm`, not instructions to fill that share of the ground.

These numbers are game-design targets. They follow the direction of UK woodland guidance, which keeps open space, glades and graded edges within a wood ([GOV.UK edge design guidance](https://www.gov.uk/guidance/edge-design-for-woodland-integration-resilience-and-biodiversity); [Forestry Commission on rides, edges and glades](https://forestrycommission.blog.gov.uk/2025/07/28/natures-hidden-havens-rides-edges-and-glades)) and retains dead wood and veteran trees ([Forestry Commission Operations Note 15: deadwood](https://www.gov.uk/government/publications/deadwood-operations-note-15)). Wood pasture is valued chiefly for its veteran trees and the wood-decay life they support, so that form weights veteran trees highly ([JNCC UK BAP priority habitat descriptions](https://data.jncc.gov.uk/data/2728792c-c8c6-4b8c-9ccd-a908cb0f1432/UKBAP-PriorityHabitatDescriptions-Rev-2011.pdf)). The percentages are not measured from real woods, and a canopy target well under 100% is a deliberate game choice.

**Biome mapping** (1.21.1 biome IDs):

| Biome | Form |
| --- | --- |
| `forest`, `flower_forest`, `birch_forest`, `old_growth_birch_forest`, `dark_forest` | Broadleaf |
| `taiga`, `snowy_taiga`, `old_growth_pine_taiga`, `old_growth_spruce_taiga`, `windswept_forest`, `grove` | Conifer |
| `cherry_grove`, `savanna`, `savanna_plateau`, `windswept_savanna` | Open wood pasture |
| `swamp`, `mangrove_swamp` | Wet woodland |
| `jungle`, `sparse_jungle`, `bamboo_jungle` | Broadleaf (not in the brief's list; this is a fallback) |
| Any other `#minecraft:is_forest`, `#minecraft:is_taiga` or `#minecraft:is_savanna` | Broadleaf, conifer or wood pasture respectively |
| Anything else, such as plains, meadow or river | The wood's dominant neighbouring form, else broadleaf. These cells can be surveyed and scored when connected, but they are **not eligible for uplift** ([Q3](#q3-should-creating-woodland-on-open-grassland-ever-pay)). |

A cell's form comes from the generator's biome sampler at that column, cached per 4×4 biome cell as the river does with `RiverEcology.formKey`. It never reads loaded terrain for this.

### 4.5 Sizes

The table keeps one Size selector: Small, Medium, Large and Huge. Each ecosystem has its own numbers. A wood is an area rather than a strip, so woodland ranges are much shorter than river ranges.

| Size | Range (chunk centres within) | Typical full footprint | Goal budget | Cell capacity | Minimum span | Minimum cells | Whole-wood target |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Small | 24 blocks | ~7 chunks, ~900 cells | 5 | 1,536 | 12 blocks | 300 | 70/100 |
| Medium | 36 blocks | ~16 chunks, ~2,050 cells | 8 | 3,072 | 20 blocks | 900 | 73/100 |
| Large | 48 blocks | ~28 chunks, ~3,600 cells | 12 | 4,096 | 28 blocks | 1,800 | 76/100 |
| Huge | 64 blocks | ~50 chunks, ~6,400 cells | 16 | 7,168 | 40 blocks | 3,200 | 79/100 |

- **Span** is the farthest measured cell from the anchor, in blocks.
- **Capacity** is set at or above the largest possible footprint. Depending on where the anchor sits in its chunk, the four ranges reach at most 9, 21, 32 and 52 chunks (typically 7, 16, 28 and 50); the capacities allow 12, 24, 32 and 56 chunks of 128 cells. Capacity is therefore a guard against bugs rather than a limit players meet. If it is ever reached, the survey reports it and blocks claims, as on rivers.
- Goal budgets and the whole-habitat targets match the river's, so the task Marks on offer are the same: up to 85 for a Huge plan.
- A Huge woodland footprint touches about 50 chunk patches, which is the same order as a Huge river reach.

### 4.6 Scoring model

Quality has the same shape as `RiverEcology.quality`: cells are grouped by form, each group is scored against its form's targets, and the result is the cell-weighted mean, clamped to 0–1 and rounded to 0–100.

For one form with `N` cells, of which `Nc` have canopy:

```text
score = .20·C + .10·U + .08·F + .07·G + .15·M + .15·D + .10·S + .15·E − .50·B
```

| Term | Weight | Definition |
| --- | ---: | --- |
| C: canopy and glades | .20 | `.75·band(cover) + .25·min(1, glades / (N·gladeTarget))`. `cover = Nc/N`. `band` is 1 inside the form's band, `cover/min` below it, and `1 − .6·(cover − max)/(1 − max)` above it, so a closed canopy is penalised but never zeroed (100% cover still gives .4). Glades are clearing cells with a field layer. |
| U: understorey | .10 | `min(1, (shrubCells + saplingCredit) / (N·uTarget)) · (.75 + .25·min(1, shrubTypes/2))`, where `saplingCredit = min(.5·saplingOnlyCells, .5·uTarget·N)`. |
| F: field layer | .08 | `min(1, fieldCells / (N·fTarget)) · (.75 + .25·min(1, fieldTypes/2))` |
| G: ground layer | .07 | `min(1, groundCells / (N·gTarget))` |
| M: tree mix | .15 | Each species counts in proportion to its canopy cells, up to a meaningful share of `max(3%, 1/(6·speciesTarget))` of `Nc`; the sum is divided by the species target and capped at 1. A single-species broadleaf stand scores at most .33 here. |
| D: dead wood | .15 | `.7·min(1, deadCells / (N·dTarget)) + .3·min(1, deadKinds/2)`, where the kinds are fallen, snag and fungi. |
| S: structure | .10 | `.7·min(1, veteranCells / (Nc·vTarget)) + .3·min(1, saplingCells / (.02·N))`. Veteran cells are canopy cells within three blocks of a veteran trunk. |
| E: edges | .15 | `min(1, Σsoft / (edgeCells·eTarget))`. An edge cell scores 1 when at least two of the observed land cells within two lattice steps outwards have scrub (understorey or field layer), .5 for one and 0 for none. A fenced or walled edge is hard. If the survey observes no real edge, E = 1, so surveying deep inside a large wood is not penalised. |
| B: barriers | −.50 | `barrierCells / N`. A path three blocks wide straight across a Huge wood costs one to two points; a wood that is a fifth built-up loses about ten. |

The weights sum to 1.00. **Patch quality** clips the cells and context to one chunk and recomputes influence and edges inside the clip, exactly as `RiverEcology.clippedSection` re-assembles river evidence. The generated baseline uses the same clip, so both sides of a comparison use the same evidence.

**Expected scores for vanilla 1.21.1 woods**, from the model (to be measured in Phase 2):

| Wood | Expected score | Why |
| --- | ---: | --- |
| Forest (oak and birch) | ~40–50 | Good canopy and two species, but no dead wood, understorey or ground layer |
| Dark forest | ~35 | Closed canopy and a sparse field layer; clearing tasks are likely |
| Taiga | ~45–50 | Ferns and berries, but one species and no dead wood |
| Old-growth taiga | ~55 | 2×2 spruces and podzol add structure and ground layer |
| Savanna or cherry grove | ~45–50 | Wood pasture suits the open canopy; veteran trees and dead wood are missing |

### 4.7 Tasks

Six local kinds and one whole-wood goal. Local tasks pay 5 Marks and the whole-wood goal pays 10, as on rivers. The planner is a copy of the river planner's structure: spatially spread analysis patches, at most one, two or three goals of a kind by size, the same goal budget, a walking order, and a final whole-habitat goal.

| Kind | Title | Selected where | Completed when (within the goal radius) | Receipt evidence |
| --- | --- | --- | --- | --- |
| `woodland:deadwood` | Leave dead wood | Dead-wood cover is below the form's target | 3–6 cells, by size, have dead-wood evidence, of at least two kinds once four or more are required | The columns holding the logs, snags or fungi |
| `woodland:clearing` | Open a clearing | Canopy cover is above the form's band | 6, 8, 10 or 12 connected clearing cells, at least half with a field layer. The markers never sit on a veteran trunk. | The clearing cells |
| `woodland:understorey` | Thicken the understorey | Understorey cover is below target | The local share of cells reaches the form's target; saplings supply at most half | The shrub and sapling source columns |
| `woodland:species` | Mix the tree species | Fewer species than the form's target | The displayed number of species (normally two or three) have **grown** trees here; saplings do not count | The canopy and trunk columns of each species. Only newly credited species count. |
| `woodland:soft_edge` | Soften a hard edge | The edge is mostly hard | 4–8 edge cells, by size, have a graded scrub band outside the canopy | The scrub columns outside the wood (edge context) |
| `woodland:stream_shade` | Shade the stream with bankside trees | Water context touches the wood and its bank cells lack canopy | 4–8 woodland cells within two blocks of the water have canopy | The bank's land columns, never the water |
| `woodland:living_wood` | A living wood | Always, as the last goal | Whole-wood quality reaches 70, 73, 76 or 79 by size | Every measured cell; it needs at least the size's minimum cells in previously unpaid columns, as the river's living reach does |

**Deferred: "Link two woods with a hedgerow".** This needs two separately surveyed woods and a measured connection between them, which one bounded survey cannot see. [11](#11-out-of-scope-where-it-plugs-in-later) describes where it fits.

`woodland:stream_shade` is the clearest test of rule 4 ([6](#6-anti-exploit-rules)). Woodland pays for the trees on the bank's **land** columns. The river can still pay separately for "Restore patches of leafy shade" when leaves hang over its **water** columns, because that is different evidence on different columns.

### 4.8 Phase 2 as built

Phase 2 kept to this design, with these differences in detail:

- **Canopy** is read from the sample column's first block below the `MOTION_BLOCKING` top: the cell has canopy when that block is leaves at least four blocks above the ground. This is the same test as a heightmap difference, without the second lookup.
- **The downward walk** is capped at 48 blocks rather than 32, so the tallest jungle and dark oak canopies reach the ground. It passes through logs, roots, mushroom blocks, bee nests, vines and cocoa. Water or ice ends it, and mangrove roots standing in water count as water.
- **The snag test** looks for leaves or continuing logs in the 3×3 columns around the trunk, from its top to two blocks above, rather than in the four columns beside it.
- **The lattice neighbours** are the cells two blocks east and west and one block north and south, which is the lattice's own spacing, rather than the diagonal sample positions.
- **The field-layer tag** lists `#minecraft:small_flowers`, `#minecraft:tall_flowers` and `minecraft:pink_petals` instead of `#minecraft:flowers`, because in 1.21.1 that tag also holds cherry leaves and flowering azalea, which belong to the canopy and the understorey.
- **Short grass alone** does not make an edge cell scrub; any other field-layer plant, a shrub or a sapling does.
- **The biome** of a cell is the chunk's stored biome at the ground (`getBiomeForNoiseGen`), so the survey reads the same biome that generation used, with no noise sampling.
- **The generated mask** holds the cells the chunk's own sample finds in its wood. Enclosed clearings cannot be seen from one chunk, so they are left out. A chunk in a woodland biome with no woodland cells still gets a baseline, with an empty mask, so it can never register later as legacy terrain.
- **Task evidence** counts each cell's own blocks. Influence (a shrub or a log counting for its four neighbours) applies only to the quality score, so one bush cannot complete five cells of a task.
- **Losing cells** in a registered patch counts them as quality 0 rather than zeroing the patch (`CreditPolicy.zeroPatchWhenColumnMissing` is false for woodland), so felling some trees lowers the uplift in proportion.
- **Switching a table's ecosystem** clears any task tracked from that table, since the tracked goal belongs to the other project.
- **The outline** in the view payload reuses its `water` component for woodland: it holds both columns of each surveyed cell.
- **The scanner reads terrain through `WoodlandScanner.Terrain`**: the loaded world in play, or generated chunks that are not in a world in the GameTests. Play is unchanged.

**Tests added in Phase 2:** scoring of each form and component, the sapling cap, a single species, canopy bands, the edge rule, barriers and clipping (`WoodlandScoringTest`); the credit arithmetic and calibration (`WoodlandCreditCalibrationTest`); the shipped form files and rejected files (`WoodlandFormsTest`); a woodland ledger saved and reloaded beside a full river ledger (`EcosystemLedgerTest`). GameTests (`WoodlandGameTests`) survey generated forest on normal noise for seeds 0 and 6142 and measure a river reach on each, test rule 1 on that generated forest, rules 2 to 4, two players, and saving the ledger and the table's woodland project. `SustainableFisheryGameTests` checks that a river table set to woodland keeps its fishery licence.

---

## 5. Credit and units per Mark

### 5.1 Shared arithmetic

The core uses the river's formula unchanged, with the numbers taken from the ecosystem's `CreditPolicy`:

```text
patch entitlement = max(0, Q − B) × min(N, maxColumnsPerPatch)
patch unpaid      = max(0, entitlement − H)
project payable   = min(Σ unpaid, max(0, Σ (Q − B)·N − Σ H))
Marks             = floor((payable + remainder) / unitsPerMark)
```

`B` is the baseline, `Q` the current patch quality, `N` the measured columns in the fixed mask, and `H` the units already credited. The project cap still means that degrading one part of a project cannot be hidden by claiming only its improving patches.

Each ecosystem keeps its own fractional **remainder**: 0–49 for rivers (the existing `RestorationCreditRemainder`), and 0–149 for woodland. A single shared remainder would be meaningless across different units per Mark.

### 5.2 Woodland units per Mark: 150 (provisional)

The brief asks that a complete Huge woodland plan pay roughly what a complete Huge river plan pays for similar effort. Task Marks are already equal (up to 85 each), so the uplift bonus is what needs calibrating.

**Reference river: a complete Huge plan.**

- Measured water columns `Nr` = 4,000. This is an assumption. A Huge survey follows connected water up to 300 blocks of path from the table, in both directions where the table sits mid-reach, so about 400 m of a channel 10 blocks wide is a plausible middle case; wide or braided reaches measure far more. The validation records hold no measured survey sizes, so Phase 2 measures this ([below](#how-the-number-will-be-confirmed)).
- Uplift `Ur` = 20 points: a Mixed reach around 59 reaching the Huge target of 79.
- Units = 4,000 × 20 = **80,000**, which at 50 per Mark is **1,600 Marks**.

**Reference woodland: a complete Huge plan.**

- Measured cells `Nw` = 6,000: about 47 chunks of continuous forest, after water and bare rock.
- Uplift `Uw` = 40 points: a vanilla wood around 40 ([4.6](#46-scoring-model)) reaching the target of 79–80.
- Units = 6,000 × 40 = **240,000**.

**Equal pay:** `unitsPerMark = 240,000 / 1,600 =` **150**.

**Why the effort is similar.** These are modelled counts of player actions, to be checked in the playtest:

| Huge river, 59 → 79 | Actions | Huge woodland, 40 → 80 | Actions |
| --- | ---: | --- | ---: |
| Bank planting so that 65% of ~4,000 water columns have plants within three blocks, along about 400 m of both banks | ~600–900 | Understorey on 15% of cells (shrubs cover about 5 cells each; saplings at most half) | ~180–270 |
| Local tasks: riffles, refuges, aquatic plants, brushwood, side pools | ~100–150 | Field layer from 30% to 40% (bone meal on grass) | ~50 |
| | | Ground layer on 20% of cells (moss spread with bone meal) | ~50 |
| | | A third species at a meaningful share (~24 trees) | ~70 |
| | | Dead wood on 8% of cells (~60 fallen logs and a few snags) | ~200 |
| | | Veteran cover on 5% (~12 trees on 2×2 saplings) | ~60 |
| | | Soften 60% of the edge (when the edge lies inside the footprint) | ~180 |
| **Total** | **~700–1,050** | **Total** | **~800–900** |

<a id="how-the-number-will-be-confirmed"></a>**How the number will be confirmed.** `Nr`, `Ur`, `Nw` and `Uw` are estimates, and W scales linearly with each. Phase 2 includes a calibration GameTest on normal-noise terrain (seeds 0 and 6142, the seeds `NaturalRiverGenerationGameTests` already uses). It runs a Huge river survey and a Huge woodland survey and records their measured columns and starting quality in this document. If a measured input differs from its assumption by more than 25%, W is recomputed with the same formula before release. The accepted range is 120–200.

**Test.** `WoodlandCreditCalibrationTest` pins the arithmetic:

- 4,000 river columns × 20 points at 50 per Mark gives 1,600 Marks.
- 6,000 woodland cells × 40 points at W gives a number within ±10% of that.
- W equals the documented constant.
- A synthetic vanilla-like stand scores 35–45, and the same stand with the plan's work done scores at least 79. This ties the uplift assumption to the scoring model.

#### Phase 2 measurement

`WoodlandGameTests` generated vanilla normal-noise terrain, with every registered feature and this mod's world generation, for seeds 0 and 6142, apart from the test world.

- **Woodland.** A real Huge woodland survey (`WoodlandScanner`, range 64) from the centre of the first plain forest chunk whose surroundings to 60 blocks are broadleaf. It runs in every build.
- **River.** The first river found by the same search `NaturalRiverGenerationGameTests` uses, then connected surface water within 300 blocks of path and 300 blocks of the start, by the river scanner's connection rule (four neighbours, at most 2 blocks of height between them, no ocean). This is a re-implementation over generated chunks, not `ConnectedRiverScanner` itself, which reads only a loaded world. Starting quality is the generated quality of each chunk, weighted by its water columns. It takes several minutes, so it runs only with `RR_CALIBRATION=1`.

| Seed | Woodland cells measured | Cells in patches that register | Starting quality | Uplift to 79 | Woodland units |
| --- | ---: | ---: | ---: | ---: | ---: |
| 0 | 5,256 | 4,779 (44 chunks) | 39 (generated 37) | 40 | 191,160 |
| 6142 | 4,905 | 4,482 (41 chunks) | 36 (generated 33) | 43 | 192,726 |

| Seed | River water columns | Chunks | Starting quality | Uplift to 79 | River units | Marks at 50 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 0 | 17,867 | 140 | 51 | 28 | 500,276 | 10,005 |
| 6142 | 23,123 | 147 | 82 | 0 | 0 | 0 |

**Against the assumptions.**

- Woodland is close to them: 5,080 cells measured on average (−15% against `Nw` = 6,000; 4,630 in patches that register, −23%), and an uplift of 41.5 (+4% against `Uw` = 40). About 9% of measured cells lie in chunks whose generated mask the survey does not fully reach, so those chunks never register.
- Rivers are not. Both reaches measured 4.5–5.8 times `Nr` = 4,000 columns: these rivers average about 30 blocks of water across, with their side channels, over the full 300 blocks of path each way. Their starting quality was 51 and 82, against the assumed 59. The 82 river already exceeds the Huge target, so a complete plan there pays no uplift at all.

**What this means for W.** Recomputed with the same formula, seed 0 gives W = 191,160 ÷ 10,005 ≈ **19**, and seed 6142 gives no answer, because its river plan pays nothing. Both are far outside the accepted 120–200. The formula's premise fails: equal total pay for a complete Huge plan is not a stable target, because a complete Huge river plan pays anything from 0 to about 10,000 Marks depending on the reach. The design's stated aim was equal pay for *similar effort*, and river effort grows with the water columns too. Measured per player action, using the effort table above:

- **River, seed 0.** The table's rate (600–900 planting actions for 4,000 columns at an uplift of 20) gives about 2,700–4,000 planting actions for 17,867 columns, or 3,750–5,650 if planting grows with the larger uplift of 28, plus 100–150 local actions. 10,005 Marks for that is about **1.7–3.6 Marks per action**. Seed 6142's river pays no uplift, so it gives no rate.
- **Woodland at W = 150.** The woodland table scaled to 4,630 registering cells and an uplift of 41.5 gives about 640–720 actions for 1,281 Marks: about **1.8–2.0 Marks per action**.

Matching those rates points to W between about 75 and 175, with its middle near 110: a little below the accepted range's lower end of 120, and nowhere near 19.

**Decision.** W stays at **150** for the greybox, inside the approved range and inside the per-action band. Whether to lower it towards 120 now is the owner's decision. Either way, timing real plans in the playtest ([`WOODLAND_PLAYTEST.md`](WOODLAND_PLAYTEST.md), section 6) should settle it before release. Two samples per ecosystem are few: by design, rivers vary widely in size and starting condition.

**Other consequences.**

- At most 128 × 100 = 12,800 units, or 85 Marks, per woodland chunk. A river chunk can reach 25,600 units, or 512 Marks.
- `RewardPatch.creditedUnits` keeps its 25,600 clamp, which covers both.
- A Small woodland, about 900 cells × 40 points ÷ 150, pays about 240 Marks.

### 5.3 Missing columns

When a column in a registered patch's fixed mask is no longer measured habitat:

- **Rivers (unchanged):** the whole patch scores 0 until the original coverage returns (`RiverkeeperRewardService` line 169).
- **Woodland:** each missing cell counts as quality 0, so `current = quality(present cells) × present / mask`. Felling a poor part of a wood therefore lowers the patch rather than raising its average. This achieves the same thing as the river rule without wiping out a whole chunk when one edge cell is felled to make scrub.

---

## 6. Anti-exploit rules

Each rule mirrors a river rule and gets its own GameTest in Phase 2.

### Registering a woodland patch

A woodland patch is one chunk, for one player. It registers the first time an accepted, fresh, complete survey covers it. The rules:

1. **Eligible cells.**
   - In a chunk generated after this change, the eligible cells are the **generated woodland mask** stored in its baseline attachment (128 bits).
   - In a chunk without that attachment, whether it is legacy terrain or a non-forest biome, the eligible cells are those whose biome maps to a woodland form.
2. **Coverage.** In a generated chunk, every cell in the generated mask must be measured as woodland now. This mirrors the river rule that the observed water count must cover the generated count. Legacy chunks have no coverage requirement, as on rivers.
3. **Mask.** The mask is the live measured cells that are also eligible, minus any column already in this player's uplift mask for another ecosystem in the same chunk (rule 4). In a generated chunk this is exactly the generated mask. The mask is then fixed for good.
4. **Baseline.** The higher of the generated quality and the live patch quality.

### Rule 1: clear-felling before the first survey cannot create uplift

- If felling removes cells from the generated mask, coverage fails and the patch does not register, so there is nothing to pay.
- Once the wood is replanted to full coverage, the baseline is at least the generated quality, so restoring the original wood pays no uplift; only improvement beyond it does.
- Light felling that leaves cells within the connection gap of canopy still registers, but at the generated baseline.

*Limit, shared with rivers:* chunks generated before this change use the first accepted survey as their baseline, so felling them before that survey lowers the baseline. The player guide repeats the river advice to survey before working. [Risk R4](#13-risks) proposes a possible hardening.

**Test:** generate a forest chunk on normal noise, fell part of it, survey, replant and survey again. No uplift is paid, whether or not the patch registers.

### Rule 2: cutting down and replanting paid work does not pay again

- Uplift is a high-water mark: `H` never decreases.
- Task receipts record the qualified kind and the evidence and source columns. A receipt key plus column masks per kind (`woodland:deadwood` and so on) means that removing and replacing the same logs, shrubs or trees cannot satisfy the task again.
- Moving the table, changing size, or shifting a goal's anchor or height does not reset any of this, as on rivers.

**Test:** complete and get paid for "Leave dead wood", remove the logs, replace them, and verify. No second payment. Then repeat the fell-replant-claim cycle on a patch for uplift.

### Rule 3: planting outside the original woodland does not enlarge the area multiplier

- A registered mask never grows. New trees outside it can raise the quality of cells in the mask, through influence and edges, but never the count `N`.
- New woodland on non-forest biome land, such as plains or meadow, is never eligible, so it never pays by area. This matches the river rule that enlarging a pond does not pay ([Q3](#q3-should-creating-woodland-on-open-grassland-ever-pay)).

**Test:** register a patch, plant trees on open eligible-biome land in the same chunk and on a neighbouring plains chunk, and survey again. `N` is unchanged and no new patch is created on plains.

### Rule 4: a column is paid by at most one ecosystem's ledger

- **Uplift.** Woodland cells are land and river columns are water, so the two masks are disjoint when first registered. Terrain can change: water can be filled in, or woodland dug out and flooded. So registering a patch excludes any column (both columns of a woodland cell) already in the same player's mask for another ecosystem in that chunk. For rivers this check only matters once a woodland mask exists, so existing saves behave exactly as before.
- **Tasks.** A column credited to any river task kind does not count as new evidence for a woodland task, and the reverse. Within one ecosystem the existing rules are unchanged; different river kinds may still share columns as they do today.
- **What is allowed.** Leaves hanging over river water still improve the river's canopy score and can pay for the river's leafy-shade task, because that evidence is on the river's water columns. The trees' own land columns pay woodland. This is different evidence on different columns.

**Test:** a wooded bank beside a surveyed river. Register both ecosystems and assert that no column appears in both masks. A log paid as woodland dead wood cannot pay the river's woody shelter, and a river-paid log cannot pay woodland. The river's leafy shade (water columns) and woodland's stream shade (land columns) both pay.

### Independent players

Ledgers are per player, as on rivers. Two players who both survey before working each earn their own credit for the same later improvement. **Test:** two players, one wood, independent receipts and uplift.

---

## 7. Save format and migration

### 7.1 Field journal (`FieldJournalState`)

`Schema` stays **1**. All changes are additive.

**River data keeps its current NBT keys and meaning:**

- `RestorationMarks`, `RestorationMarksEarned` and `RestorationCreditRemainder`;
- `RewardedTasks`, `TaskRewardPatches` (with bare kind names such as `RIFFLE`) and `RewardPatches` (with the `WaterMask` field);
- `Completed`, `RestorationRewards`, `History`, `Project` and `Discoveries`.

In memory, `Notes` gains `ledger(Ecosystem)`. The river ledger is a view over the existing public fields, so current code and tests still compile and behave the same. `RewardPatch.waterMask` keeps its name, and `columnMask()` and `columnCount()` give the core an ecosystem-neutral view of it. The river NBT field name stays `WaterMask`; other ledgers save the same mask as `ColumnMask`.

**New, per player:** an `Ecosystems` compound, written only when it is non-empty.

```text
Ecosystems: {
  woodland: {
    RewardPatches:      [ { Patch: "<dimension>:<chunk>", Baseline, ColumnMask: long[4], CreditedUnits, Completed } ],
    TaskRewardPatches:  [ { Patch, Kinds: [ { Kind: "woodland:deadwood", Columns: long[4] } ] } ],
    RewardedTasks:      [ "<dimension>:woodland:deadwood:<x>:<z>", … ],
    CreditRemainder:    0–149,
    Completed:          [ "<dimension>:<chunk>", … ]
  }
}
```

**Kind names.** `TaskRewardPatch.KINDS` is replaced by a lookup in the `TaskKind` registry. It accepts the eleven bare river names and any registered qualified name. A qualified river name such as `river:riffle` is stored as `RIFFLE`, so river NBT never changes. Unknown kinds are dropped on read, as now.

**Unknown ecosystems.** Compounds under `Ecosystems` with an ID this build does not know are kept verbatim (at most eight) and written back. A `river` entry there is ignored: river records live only in the original fields. A future build with a third ecosystem can then be downgraded to this one without losing that data.

**Record limits ([Q2](#q2-shared-or-per-ecosystem-ledger-limits)): per ecosystem.** Each ecosystem has its own limits:

- 4,096 uplift patches;
- 4,096 task patches;
- 16,384 receipts;
- 256 completed sites.

The river checks keep reading the river collections, so river limits behave exactly as today. A full woodland ledger stops accepting woodland records; it never evicts anything and never blocks rivers, and the reverse also holds.

### 7.2 Survey table

`SurveySchema` stays **2**. The river project keeps its keys: `SelectedRange`, `SurveySeed`, `RewardFootprint` and `Plan` (with bare `Kind` names). These are additive:

- `Ecosystem`: the selected ecosystem ID. Written only when it is not `river`; when absent, the table reads as `river`.
- `Projects`: one compound per other ecosystem, by ID, with `Tier`, `RewardFootprint`, `Seed` and `Plan` (`Seed`, and `Goals` with `Key`, qualified `Kind`, `Anchor`, `Radius` and `Required`; the plan's range is the project's `Tier`). A project is written only when it has a seed, a plan or a footprint, or is selected, so a river-only table saves exactly as before.
- Unknown ecosystem projects under `Projects` are kept verbatim (at most eight), as in the journal. A saved selection of an unknown ecosystem reads as `river` and is not kept: it is a view setting, not progress.

In code, each ecosystem's state on a table is a `SurveyProject`: size, seed, plan, latest accepted survey, assessment, reward footprint and scan state. The table holds one per registered ecosystem and keeps one revision counter for all of them. The river accessors (`plan()`, `section()`, `assessment()`, `selectedRange()`, `tier()`, `seed()` and `rewardFootprint()`) keep returning the river project, whichever ecosystem the table is showing. The fishery, deliveries and beaver site survey therefore keep their river evidence. The fishery keeps requesting river surveys through the existing `requestSurvey(world, table, force)`, which still means the river.

**Default ecosystem.** A table with a river seed or plan stays river. A table with neither is checked when it is next opened:

1. exposed freshwater within 12 blocks: river, as now;
2. otherwise canopy within 12 blocks: woodland;
3. otherwise river, which gives the existing message that no water was found.

The player can switch at any time with the selector. Switching keeps both projects' plans and clears tracking for that table, as changing size does.

### 7.3 Chunk attachments

- `riversandroots:generated_river_baseline` is unchanged: `BASELINE_VERSION` 1, the same codec and the same capture.
- `riversandroots:generated_woodland_baseline` is new, with `WOODLAND_BASELINE_VERSION` 1. Its fields are `version`, `quality` (0–100), `cells` (0–128), `eligible` (two longs, the generated woodland mask) and `form`.
  - It is captured in the same SPAWN-stage hook (`RiverGenerationMixin.generateEntities`), with the same guards: Overworld only, a real `ProtoChunk`, no wrapper, no below-zero retrogen, and not already attached.
  - It is captured for chunks whose surface biome samples map to a woodland form.
  - It reads only the chunk's own blocks and heightmaps. Canopy proximity near a chunk border uses only in-chunk evidence, so the generated mask is slightly conservative there.
  - The river capture still runs first and is unchanged.
- Chunks generated before this change, and forest chunks whose capture was skipped, use the first accepted survey as their baseline, as rivers do.

### 7.4 Downgrades

**Downgrading keeps all river data and the wallet; woodland data is lost.**

- The journal and table schemas are unchanged, so an older build loads river data, the wallet (including Marks earned from woodland) and river tables normally.
- The older build ignores `Ecosystems`, `Ecosystem` and `Projects`, and drops them the next time it saves.
- Fabric drops the unknown `generated_woodland_baseline` attachment from any chunk the older build saves.
- After upgrading again:
  - woodland patches, receipts and remainders are gone, so woodland tasks and uplift could pay a second time;
  - chunks that lost their woodland baseline fall back to first-survey baselines.

The changelog and the update notes will say: **do not downgrade a world with woodland progress.** No new schema is needed. Raising `Schema` would make an older build load an empty journal and then overwrite the river ledger, which is far worse.

### 7.5 Config

No new settings are required. Woodland shares `restorationColumnsPerTick` and `restorationRescanTicks`. `restorationRange` (50–300) still sets a new table's default size through `RestorationTier.fromRange`, and woodland uses the same size: a default of 50 opens both ecosystems at Small.

---

## 8. Network payloads

The layouts change, so all three restoration payloads get new IDs, in the same way the transport payloads do (`transport_hub_v6`, `transport_action_v4`). Clients and the server must run the same build. An older client is caught by the existing `ServerPlayNetworking.canSend(player, RestorationPayload.ID)` check in `RestorationManager.open`, which tells the player to update.

| Payload | New ID | Changes |
| --- | --- | --- |
| `RestorationPayload` | `restoration_view_v2` | Adds `ecosystem` (ID); the ecosystems the table offers (ID and title); the selected ecosystem's sizes (name and range), replacing the client's hard-coded `SIZES`; `surveyTitle`; `unitLabel`; `outlineColour`; and `riverTabs`, which shows the Beavers and Fish tabs only for rivers. `water` becomes `outline`: the measured positions, capped as now at 98,304. |
| `RestorationActionPayload` | `restoration_action_v2` | Adds `ecosystem` and a new action `SET_ECOSYSTEM = 9`. `SET_RANGE`, `TRACK` and `UNTRACK` apply to the named ecosystem's project. |
| `RestorationTrackingPayload` | `restoration_tracking_v2` | Adds `ecosystem` and `outlineColour` for the HUD panel. |

`TaskView` is unchanged. `BeaverSurveyPayload` and `FisherySurveyPayload` are sent only while the river is selected. The payload changes land in Phase 2 with the selector; Phase 1 keeps the current payloads so that the refactor can be checked against unchanged behaviour.

---

## 9. Performance budgets

| Area | Budget |
| --- | --- |
| Table surveys | One per-world queue for both ecosystems: at most 32 jobs per world, sharing `restorationColumnsPerTick` (default 128, range 16–256). A job is keyed by table and ecosystem. One woodland unit is one cell, at most about 50 block reads. A Huge woodland survey is about 6,400 cells plus about 2× that for edges, clearings and assembly: roughly 20,000 units, or 150 ticks (7.5 s) alone at the default. A Huge river survey can be up to 98,304 cells. |
| Fieldwork checks | Share `LiveFieldwork`'s 512 units per world tick, with the same maximum goal radius of 16. A woodland check covers at most about 550 cells plus edge context (about 750 units), so it takes two ticks of budget. |
| Chunk loading | None. Reads go through `getWorldChunk` and treat an unloaded chunk as unknown. The only ticket remains the existing table-chunk fieldwork ticket. |
| Memory | A Huge woodland section holds at most 7,168 cells plus about 2,000 context cells, under 1 MB. The scanner's transient state is under 2 MB. Both are bounded by capacity, which is far below the river's 98,304-cell ceiling. |
| Resumable work | Every phase is a sliced state machine driven by `step(budget)`, and no phase does unbounded work in one call. Clearing checks stop at 256 cells per gap. |
| World generation | The woodland baseline runs only for woodland-biome chunks: 128 cells at about 30 block reads each, plus scoring. Target: at most 0.3 ms per forest chunk. Phase 2 measures it with a normal-noise GameTest that generates a fixed set of chunks with and without the capture. Forest chunks far outnumber river chunks, so this budget matters more than the river's. |
| Network | A woodland outline is at most 7,168 positions (about 60 KB), sent on a revision change as the river outline is. |

---

## 10. Phase plan and tests

### Phase 1: generalise with no change in behaviour

**Commit A: pin current behaviour before changing any code.**

- **`RiverScoreGoldenTest` (JUnit).** A fixed set of synthetic `RiverSection`s, built with the builders in `RiverEcologyTest`:
  - every `RiverForm`;
  - a range of planting and depth mixes;
  - barrier and bank variants;
  - a multi-chunk reach for `patchQuality`;
  - sections shaped like `WatershedManager`'s (no banks) and `BeaverRiverCondition`'s.

  For each section, at every `RestorationTier`, it records `quality()`, `patchQuality()` for two chunks, `dominantForm()`, the `SurveyChallenges` plan (each goal's key, kind, anchor, radius and required count), and the assessment (quality, summary, and each task's current, required, complete, targets and colour). The values go in `src/test/resources/golden/river_scores.json`, generated by the current code.
- **Journal fixture.** A test-only writer runs once against the current code and writes `src/test/resources/fixtures/field_journal_v1.nbt` containing:
  - the wallet, remainder and earned Marks;
  - `RewardPatches`, `TaskRewardPatches` (all eleven kinds) and `RewardedTasks`;
  - `Completed`, `History` and `Project`;
  - discoveries and legacy tier rewards.

  The test loads the fixture, saves it again and asserts that the compound is unchanged.
- **Baseline attachment fixture.** A JUnit codec round trip of `GeneratedBaseline` through `NbtOps`, compared with a committed fixture, plus a GameTest that serialises a real chunk carrying the attachment and reads it back.
- **Survey table fixture.** A GameTest places a table, loads committed table NBT (schema 2, with a plan of every kind), writes it back and compares. A second fixture covers schema 1 migration.

**Commits B onwards: refactor.**

1. Add the core interfaces and the river adapters, and register `Ecosystems` with rivers only.
2. Generalise `RestorationCredit`, `RiverkeeperRewardService` and `RestorationTaskRewards` over `Ecosystem` and `CreditPolicy`.
3. Give `FieldJournalState` per-ecosystem ledgers, with the river as a view over the existing fields.
4. Give the table per-ecosystem project slots and key manager jobs and fieldwork watches by ecosystem.

**Gate:** `./gradlew build` passes (Spotless, JUnit and every GameTest), and the golden and fixture tests pass unedited. Then stop and report.

### Phase 2: woodland, greybox

Phase 2 builds the woodland ecosystem: scanner, scorer, forms data and tags, planner, credit policy, baseline capture, table selector, payloads v2, client changes (selector, sizes from the payload, outline colour, heading and unit label, hidden river tabs), docs and the calibration measurement. There are no new mobs, models, animations or textures. Woodland completion records a completed site and grants a new `restoration/living_wood` advancement with a vanilla icon. A Woodland Steward Plaque would need art, so it is deferred.

**JUnit tests:**

- scoring for each form and each component, and that sapling spam stays capped;
- tree mix with a single species;
- closed canopy versus a canopy within the band;
- the edge rule when no edge is observed;
- clipping;
- credit arithmetic and the calibration test;
- ledger round trips, including qualified and legacy kinds, unknown ecosystems kept verbatim, and per-ecosystem limits.

**GameTests:**

- a survey of a generated forest on normal noise;
- each of the four anti-exploit rules;
- two players progressing independently;
- save and reload of the ledger and the table's woodland slot;
- a river table whose selector is set to woodland still keeping its fishery licence.

**Gate:** `./gradlew build` passes. Then write the manual greybox playtest checklist for the owner, and report.

### Documentation in Phase 2

- New: `docs/WOODLAND_RESTORATION.md`, a player guide in the style of `RIVER_SURVEY_GUIDE.txt`.
- Updated: `RESTORATION_REWARDS.md`, `README.md` and the Unreleased section of `CHANGELOG.md`, which will include the new payload IDs and the downgrade warning.
- This document will get the calibration results.

---

## 11. Out of scope: where it plugs in later

| Item | Where it plugs in |
| --- | --- |
| **Coppicing** (Coppice Stool, billhook) | A new evidence bit on the woodland cell (coppice stool present, recently cut), a `woodland:coppice` task kind, and a coppice target in the forms data. The billhook is an item whose use marks a stool cut; the ledger needs no change. |
| **Woodyard** | A building bound to a table's **woodland** project, as the Sustainable Fishery binds to the river project: a licence threshold on `table.assessment(WOODLAND).quality()` and a policy class like `FisheryPolicy`. Yield could come from coppice cells. |
| **Jays, deer, woodpeckers, dormice** | A woodland watershed-style cache (a sampled per-chunk woodland state, like `WatershedManager`), and a `WoodlandWildlifePolicy` beside `RiverWildlifePolicy` that reads evidence: dead wood for woodpeckers, understorey for dormice, oak share for jays. Deer browsing would feed back into the understorey score, which is a design decision for later. |
| **Catchment effects on rivers** | A separate, explicit modifier that `WatershedManager` or a new catchment service reads, for example woodland upstream lowering silt. It must never silently change `RiverEcology.quality`, or rivers stop matching their baselines. Ledger rule 4 already keeps the payments apart. |
| **Degraded woods in world generation** (plantations, clear-felled scars, overgrazed woods) | A `WoodlandConditionFeature`, like `RiverHabitatFeature`, with coherent condition regions. The SPAWN-stage baseline captures whatever it generates without any change. Until then, vanilla woods all start poor and similar, and plans will look alike from survey to survey. Expect that in playtesting; this is the recommended next step. |
| **Link two woods with a hedgerow** | Needs a hedgerow ecosystem or a two-site project: two woodland surveys plus a measured linear connection. This fits naturally as the third ecosystem (hedgerow), using the same core. |
| **New models and animations** | A Woodland Steward Plaque, an optional Woodland Survey Table variant, and task icons. |

---

## 12. Open questions and recommendations

### Q1. One survey table with an ecosystem selector, or a separate Woodland Survey Table?

**Recommendation: one table with an Ecosystem selector beside Size.** It keeps the existing block and item IDs, recipe, camera, tracking, HUD and Rewards tab, and it needs no new model, which is out of scope. Each table holds a project per ecosystem, so one table by a wooded river can run both.

The cost is that the item is still called "River Survey Table". Renaming its display name to "Survey Table" (the IDs stay) is a small follow-up the owner may prefer. A separate table would need a new block, model and recipe, and would duplicate the table code that this refactor is trying to share.

### Q2. Shared or per-ecosystem ledger limits?

**Recommendation: per ecosystem.** Each ecosystem gets its own 4,096 uplift patches, 4,096 task patches, 16,384 receipts and 256 completed sites, and river limits are unchanged. A shared limit would never evict anything, but it could let woodland fill the ledger and then refuse new river records, which breaks "woodland must never take away from river history".

The cost is that the worst-case save size per player grows linearly with the number of ecosystems, up to about 2–3 MB per player at every limit. Real worlds are far below that.

### Q3. Should creating woodland on open grassland ever pay?

**Recommendation: never by area, matching the pond rule.**

- Uplift eligibility comes from the generated woodland mask, or from biome for legacy chunks, so a new wood on plains has no eligible cells.
- Planting scrub at a wood's edge can still complete "Soften a hard edge", which is a fixed task.
- Later, a once-per-site 5-Mark task ("Plant a new copse"), or the hedgerow ecosystem, can reward new planting without an area multiplier.

### Q4. What should woodland's units per Mark be?

**Recommendation: 150 (provisional).** It is derived in [5.2](#52-woodland-units-per-mark-150-provisional) so that a complete Huge woodland plan pays the same as a complete Huge river plan for a similar number of player actions. Phase 2 measures the inputs on generated terrain and adjusts within 120–200 if they differ by more than 25%. *Phase 2 result:* the river inputs differed by far more than 25%, and the same formula would give about 19, outside the range; per player action, 150 is still fair. See [the measurement](#phase-2-measurement). W stays at 150 pending the owner's decision. Once released, the value should be locked ([Q6](#q6-should-datapacks-be-allowed-to-override-reward-numbers-or-should-those-be-locked)).

### Q5. How should saplings count, and how is sapling spam stopped?

**Recommendation:**

- **Saplings count only as understorey and regeneration.** In the understorey score, a cell with only a sapling counts half, and saplings can supply at most half the understorey target, so planting saplings everywhere tops out at half the understorey term, about five points of quality.
- **Regeneration is a small share of structure.** Saplings fill the regeneration part of structure, which is 3 of the 100 points, and it saturates once 2% of cells have one.
- **They count for nothing else.** Saplings never count as canopy, species, veteran trees or tree mix. The species task needs grown trees with leaves.
- **Azalea and flowering azalea are shrubs.** They are classified before `#minecraft:saplings` so they count fully.
- **Saturation.** Every layer term saturates at its target, so spamming any cheap block (flowers, moss, logs) stops paying once the target share is met.

### Q6. Should datapacks be allowed to override reward numbers, or should those be locked?

**Recommendation: datapacks can tune habitat (forms, targets, biome mapping and the evidence block tags); reward numbers stay locked in code.** The locked numbers are task Marks (5 and 10), units per Mark, per-patch column limits, ledger limits and shop prices.

Reward numbers decide the economy and the anti-replay arithmetic. A datapack that raised Marks or lowered units per Mark would change the value of unpaid evidence already recorded in every player's ledger. Server owners who want a different economy can still change targets, which changes how hard Marks are to earn.

The documentation will warn that changing woodland targets on a world already in play shifts current scores against recorded baselines. Make such changes before players start woodland projects.

### Further questions for the owner

1. Is "Shade the stream" wanted in the first six tasks? It shows rule 4 at work, but it is the only woodland task that depends on water being nearby. The alternative is to ship five tasks.
2. Rename the table's display name to "Survey Table"?
3. Grant a placeholder advancement for "A living wood" now, and defer the plaque?
4. Are you comfortable that vanilla woods will all start poor, around 35–55, until degraded generation exists?

---

## 13. Risks

| # | Risk | Mitigation |
| --- | --- | --- |
| R1 | The calibration inputs are estimates, and W scales linearly with each. | Measured in Phase 2 ([5.2](#phase-2-measurement)): woodland matches the assumptions, but Huge river reaches measured 4.5–5.8 times the assumed columns, with starting quality from 51 to 82. Equal total pay is not a stable target; parity per action suggests about 75–175, with its middle near 110. W stays at 150 for the playtest, pending the owner's decision. |
| R2 | Vanilla 1.21.1 woods are homogeneous and poor, so plans repeat. | Expected and recorded; degraded woodland generation is the next step ([11](#11-out-of-scope-where-it-plugs-in-later)). |
| R3 | Datapack target changes shift scores against recorded baselines. | Documented; reward numbers are locked ([Q6](#q6-should-datapacks-be-allowed-to-override-reward-numbers-or-should-those-be-locked)). |
| R4 | Legacy chunks (and forest chunks whose capture was skipped) take their baseline from the first survey, so felling before that survey creates uplift. | The same as rivers, and documented. A possible hardening is a bounded background sampler that records a "first seen" woodland score when a legacy forest chunk is first loaded after the update. Not proposed for greybox. |
| R5 | A downgrade loses woodland data. | Stated plainly in the changelog and update notes; river data and the wallet are safe ([7.4](#74-downgrades)). |
| R6 | Rule 4 changes river task outcomes, but only where woodland receipts already exist. | Existing saves are unaffected and covered by the golden and fixture tests; the river guide gets a sentence about it. |
| R7 | A table showing woodland might starve its fishery of river surveys. | The river slot and its survey requests are independent of the selected view; a GameTest covers this. |
| R8 | World-generation cost rises because forest chunks are common. | A per-chunk budget, measured in Phase 2; capture can be made lazier if the measurement shows a need. |
| R9 | Phase 1 is a wide refactor. | The golden and fixture tests are committed before it starts, with small commits behind a green build. |

---

## 14. Sources

- Mojang, [Minecraft Java Edition 1.21.5 – Spring to Life](https://feedback.minecraft.net/hc/en-us/articles/35298208390797-Minecraft-Java-Edition-1-21-5-Spring-to-Life): leaf litter, bushes and fallen trees were added in 1.21.5, after this mod's 1.21.1 target.
- GOV.UK (Forestry Commission), [Edge design for woodland integration, resilience and biodiversity](https://www.gov.uk/guidance/edge-design-for-woodland-integration-resilience-and-biodiversity): graded, diverse woodland edges.
- Forestry Commission blog, [Nature's hidden havens: rides, edges and glades](https://forestrycommission.blog.gov.uk/2025/07/28/natures-hidden-havens-rides-edges-and-glades): open space and glades within woods.
- Forestry Commission, [Operations Note 15: deadwood](https://www.gov.uk/government/publications/deadwood-operations-note-15): retaining dead wood.
- JNCC, [UK BAP Priority Habitat Descriptions (rev. 2011)](https://data.jncc.gov.uk/data/2728792c-c8c6-4b8c-9ccd-a908cb0f1432/UKBAP-PriorityHabitatDescriptions-Rev-2011.pdf): wood-pasture and parkland, and wet woodland. JNCC notes that these descriptions are now kept for reference rather than current policy ([JNCC](https://jncc.gov.uk/our-work/uk-bap-priority-habitats/)).

The form targets in [4.4](#44-forms) are game-design values informed by the direction of this guidance. They are not figures taken from it.
