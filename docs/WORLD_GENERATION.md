# Rivers and Roots: river generation

## What changes in newly generated terrain

Rivers and Roots keeps the broad river valleys selected by vanilla Minecraft and reshapes their local channels. This is actual block generation: the generator excavates and fills beds, widens suitable low banks, creates one-block shelves and deeper pockets, deposits exposed gravel bars, and opens connected wetland lobes and backwaters. It then plants those surfaces according to their river character and starting condition.

The system targets Minecraft Java 1.21.1 with Fabric and the vanilla Overworld noise generator. It does not replace the entire Overworld with a new drainage simulation. In particular, it does not promise new mountain headwaters, an entirely new tributary network, physical rainfall runoff, or a new fluid engine.

The generation hooks run while new chunks are being made. Loading an existing completed chunk does not reshape it, and neither the survey table nor the background watershed scanner performs terrain generation. Newly explored areas of an existing save can therefore contain the new rivers while previously generated rivers retain their terrain. Borders between those two generations can be visible.

## River character

Character selects habitat expectations and the appearance of new banks and beds. Local biome climate takes precedence; temperate reaches use coherent seeded regions.

| Character | Terrain and habitat emphasis | Expected nearby vegetation coverage | Plant groups expected |
| --- | --- | ---: | ---: |
| Meadow river | Earth and gravel beds, gently widened banks, flowering margins and occasional shade |65%|3|
| Woodland river | Sheltered banks, woody habitat and pockets of deeper water |60%|3|
| Gravel river | Gravel shelves and bars, an open main passage and sparse planted margins |27%|2|
| Wetland river | Broader shallow lobes, mud beds, mixed wetland plants and connected backwaters |75%|3|
| Cold river | Gravel beds, restrained planting and deeper refuges; ice-covered water remains surveyable |25%|2|
| Dry-country river | Sandy beds and concentrated patches of bank and aquatic planting |22%|2|

These percentages are scoring targets, not instructions to fill that percentage of the channel with plants. Vegetation near a water column can support it from its bank. An open gravel river can be healthy without being converted into a dense marsh. Shade tasks are reserved for river forms that suit them; a dry-country river does not need compulsory woodland planting.

## Starting condition

The generator selects coherent condition regions rather than rolling an unrelated condition in each chunk. Region selection targets the following distribution over a large area:

| Condition profile | Target share |
| --- | ---: |
| Excellent |25%|
| Mixed |45%|
| Poor |25%|
| Severely depleted |5%|

Condition regions span 192 blocks, with planting density blending across a 24-block boundary transition. A winding river can pass through several conditions. The proportions describe the seeded profile distribution; they are not a guarantee that exactly those proportions of the world's river blocks will fall into fixed score bands.

The profiles change physical generation. Better reaches receive more mixed planting and varied refuge depths. Impaired reaches have long shoaled sections, bare margins and missing habitat. Impairment is natural: the generator does not add factories, pollution, ruined towns, artificial drains or abandoned industrial walls.

**A profile does not grant a health bonus or impose a permanent penalty.** The displayed score is calculated from blocks that actually exist. A poor river can be restored, and a healthy one can be damaged. Terrain, neighboring vanilla features and river form all affect the measured starting score.

## Shared habitat scoring

The survey table and background watershed service now use the same physical habitat interpretation. Their sampling footprints differ: the table follows the selected connected reach, while the background service uses its bounded local sample. Results can therefore differ near a transition, but they evaluate the same kinds of evidence.

The physical score considers open passage, vegetation suited to the river form, plant-group diversity, the proportion of shallow and deeper water, woody shelter where appropriate, and built barriers. Each plant group needs a meaningful presence across the measured water to receive its full diversity contribution; a single flower cannot supply all floral diversity for a large reach. Depth diversity is also proportional to the measured water area. A handful of deep blocks cannot supply all refuge diversity for a large river project.

The background service retains the existing Thriving, Normal and Sparse state bands and their hysteresis. It also retains safeguards against a heavily blocked channel being called Thriving. Dynamic survey challenges use the river's form and actual deficiencies, so a healthy natural gravel reach does not receive a compulsory meadow-planting checklist.

## Original evidence and restoration rewards

Each newly generated river chunk records an immutable baseline from its actual final water and habitat blocks. The record includes its scoring version, measured quality, original water-column count and river form. The snapshot is attached to the chunk and saved by Minecraft's chunk persistence system.

The snapshot occurs in the new-generation SPAWN stage, after the relevant neighboring feature generation has completed. The ordinary chunk loading path does not create a new original baseline. Existing saved terrain therefore cannot accidentally become its own historical generation evidence.

Stable 16×16 patches give overlapping surveys a common reference. Patch comparisons clip habitat evidence to the same patch boundary on both sides of the comparison. Scanner observations retain original baseline metadata during fieldwork, including when previously visited chunks unload. Runtime beaver ponds and player restoration never overwrite that original record.

Legacy terrain without an original record is handled by the restoration ledger's first accepted observation policy. Reward accounting, protection against repeatedly claiming overlapping work, and the requirements for complete original-water coverage are described by the restoration system.

## Generation boundaries and performance

Terrain decisions use the world seed, coordinates and original vanilla noise terrain. They do not use a neighboring chunk's already modified riverbed as their input. The same coordinates therefore receive the same terrain plan regardless of which neighboring chunk starts its feature work first.

Each terrain feature writes only its own 16×16 chunk. Its original-terrain lookup is bounded by a six-block planning margin, at most 28×28 columns. Column results are cached for that feature invocation, and expensive height/form sampling is lazy: a non-river halo check does not evaluate a full height-noise column, and bank height is needed only when a suitable river is nearby. The generator does not load a 300-block survey area or flood-fill an unlimited river network during chunk generation.

New bank carving is limited to nearby low ground, and deep original channels beyond the declared shaping limit are retained. Deposits connect down to the original bed rather than creating floating gravel slabs. Gravel bars preserve an open main passage in the tested channel layouts. New plants and small tree crowns remain inside the chunk that owns their placement.

The feature conservatively skips chunks referenced by generated structures. This also protects some chunks with underground structure references. It rejects ordinary loaded worlds, wrappers around completed chunks, and below-zero retrogen contexts. The original-baseline capture has the same explicit guards against treating upgraded or loaded terrain as fresh generation.

The headless normal-generator integration probes passed on two seeds. They exercised real vanilla normal-noise biomes and surfaces, registered feature scheduling, actual terrain changes, writes confined to the owning chunk, new water bed containment, and structure preservation. The measured Excellent reaches scored 94 and 85; the Severely depleted reaches scored 35 and 43 after tuning. These are observed examples from the bounded probe, not universal scores or a complete distribution measurement. They validate physical differences in generated terrain; they do not substitute for a graphical client playtest.

Compatibility is scoped to the tested vanilla Overworld generation path. Other world-generation mods and custom generators may use different biome keys, terrain heights or generation ordering and need their own integration checks. The existing survey and restoration systems can still measure ordinary freshwater in compatible loaded terrain; that does not imply that every external generator has been tested with terrain reshaping.
