# Beavers and their pools

Beavers are freshwater wildlife that gather wood, shape banks, build dams and establish separate sleeping lodges. They work during both daylight and darkness, with occasional daytime rests. An injured beaver tries to return to its lodge and recover inside the chamber.

## Attracting a colony

Earn a **Beaver Forage Bundle** through river restoration and place it on a dry, supported bank within **12 blocks** of accessible freshwater. The nearby connected river must score **60/100 or better** by default. This is the main attraction requirement; a separate minimum tree count is not required. The forage cache investigates conditions after about one minute while its area is loaded.

The cache first recruits nearby unassigned beavers. When necessary and suitable, it allows new arrivals, subject to the local population limit. One bundle can establish up to two workers. It becomes spent after a successful arrival; collecting and replacing the spent cache does not create an unlimited spawner.

**Right-click the forage cache** to read its current status. After settlement it reports the colony's phase and any reason work has paused. The readout shows its local river score, target and suggested improvements. A site may also need a clear arrival space, a buildable bank, or enabled mob spawning. Arrival and construction require loaded terrain; walking far away can pause progress.

## Finding a suitable settlement location

Open the River Survey Table and select **Beavers** (or **Sites** on a compact screen). It samples banks across the selected connected reach, with up to 64 / 80 / 88 / 96 candidates for Small / Medium / Large / Huge selections by default. It shows the best eight results and may finish after four suitable alternatives. Select a result to focus its exact forage placement point and preview the pond, dam, lodge and earthworks. A green result includes an approved local river score and workable engineering plan; amber asks for river restoration, red explains a physical conflict, and grey requests more current exploration. See `BEAVER_SITE_SURVEY.md`.

## Survey progress and terrain loading

A colony already surveying resumes while a player stays nearby. Right-click its forage cache for the current stage and progress. Missing local terrain is requested asynchronously, with limited temporary survey tickets; faster game ticks are not required. The tickets are released when planning finishes or the player leaves. If autonomous work is disabled through mobGriefing, the cache reports that pause. Construction still requires active workers and loaded work sites.

Progress distinguishes the current colony option, pool layout and planning stage. A finite settlement attempt can try up to eight dam positions and several pool profiles at each position; each profile reuses the sampled terrain for that anchor. Smaller terrain-following pools and lower water rises are tried first. A failed option advances to another choice rather than silently restarting the whole colony forever.

## Retrying a failed settlement

**Ordinary right-click checks the current status**. If planning stops, its full failure reason appears in chat and repeated checks do not restart it. Address that reason, then **sneak-right-click the forage cache with both hands empty** to retry an abandoned colony that failed before any construction or pool filling. The colony retains its identity, owner and workers, but may choose another workable bank nearby. The river must first meet the same Good condition requirement. If the condition assessment is pending, the single click queues one retry that runs when it finishes. It creates no extra beavers or items.

A replacement cache can reconnect to an eligible nearby failed colony with living workers if the original cache was removed. Recovery respects ownership, a retry cooldown, protection rules and neighbouring active project footprints. Previously built, filled or deliberately dismantled colonies cannot use this recovery path.

Lodge selection follows the planned pool's actual shore and bank height, with support, headroom and approach checks. A fresh plan can include a supported mud platform, a longer graded approach and excavation of soft ground where necessary. Use the deliberate retry gesture to apply those options to an eligible previously failed colony. A real obstruction or unsuitable basin can still prevent settlement; read the cache's current reason.

## Watching the work

The colony surveys a nearby basin before altering it. Its visible work includes gathering branches from suitable trees, carrying material, excavating approved soft ground, packing mud, building the dam and assembling a separate lodge. Different workers can contribute to the same saved project. Excavation that shares a position with a later foundation or structure remains an earlier separate job rather than disappearing from the work queue.

The River Survey Table retains its live bird’s-eye camera. While surveying, a **blue outline** shows the planned pond edge and **amber markers** identify dam and lodge positions. These engineering markers belong to the active survey view; the existing tracked restoration-task highlights continue to use their normal fieldwork controls.

After planning, beavers prepare a clear Stockpile staging spot beside the works, then fell every safe natural tree intersecting the actual construction footprint. On steep banks they can first make approved soft-ground access cuts without undermining live trees. Bank, dam and lodge placement waits for tree clearance. Each of the first four completed five-second gnaws gives the small 0.8-block mouth load (12 timber units); only the fifth successful tree fall gives the full two-block trailing log (24 units). Every load returns to the shared Stockpile for a one-second deposit. Successful timber structures and reinforced-mud placements each consume one shared unit. Pending loads and stockpile contents survive saves. Right-click the pile to inspect its Empty / Low / Stocked / Overflowing state. See `BEAVER_TIMBER_GUIDE.md`.

Workers prefer reachable natural trees, including trees grown from player-planted saplings. When usable timber is unavailable, an established worker can spend six seconds gathering eight units of loose driftwood at a nearby river margin, then carry that small load home before using it. Mud shaping uses suitable natural ground. Dry flowers, cane and other light habitat plants can be cleared where the approved work requires it; water displaced plants are restored on recession where they can still survive. Beavers approach each construction position and work nearby; they do not instantly rebuild the entire river from a distance.

## Dams, pools and natural banks

A colony first tries a compact pool with a **one-block rise**. One- and **two-block-rise** alternatives are considered before a no-rise fallback around useful existing water. Two blocks is the maximum increase above the original river surface, not a promise for every site. The whole engineering footprint is limited to approximately **48 blocks from its river anchor**. Actual size depends on the available terrain, the shape of the basin and construction limits.

Where existing contours contain the pool, the colony retains them. Where low ground needs a retaining shoulder, it plans irregular **reinforced-mud embankments with broad, stepped slopes** that meet the surrounding ground. Their logs visibly pierce the vanilla mud. Mud is never planned more than two original water-column steps from dry shore or into original water deeper than two blocks; those positions use solid dam timbers. Solid dams retain a 2x1, 2x2 or 3x2 submerged opening according to span and available water depth. Only outer cells have rim timbers, leaving a continuous centre through the dam. A retaining shoulder crossing the original channel also preserves a designated wet passage. Those passages preserve the connected river survey through the pool and into the older upstream channel.

New dams bend toward their banks and spread into broader lower timber toes. Their upstream and downstream faces differ, and their tops have uneven additional courses. Retaining walls vary in plan and height with stepped shoulders, while the actual water-retaining height remains continuous. Existing completed structures keep their placed footprint; newly accepted plans use these profiles.

Water fills the validated basin gradually after the retaining work is complete, from the bottom upward. The dam and retaining banks are checked in small server-tick steps before each new layer. Unloaded retaining terrain pauses filling. A changed or protected lower cell also pauses the exact pending position; it does not get skipped to leave an air gap beneath a higher layer. Clear the obstruction and keep the terrain loaded to let the colony resume. Saving partway through retains the fill progress and exact ownership. A loose dam block is a structural material; active impoundment belongs to a colony’s complete planned dam and basin.

## Creative building blocks

The **Rivers and Roots** Creative tab and Creative Search include the Beaver Lodge, solid Dam, Dam Opening, Reinforced Mud, Stockpile, Forage Cache and every other current custom block. Gnawed logs have eight wood choices at four stages; they place with the selected appearance and no collectible fragment. **Beaver Pool Water Bucket** places stationary water and retains normal waterlogging behavior. Water placed by a player is not owned by a colony and is preserved during its recession. Placing a lodge or dam by hand does not start a colony or trigger automatic filling.

The colony will decline unsuitable projects, including a basin that cannot be contained within its limits, a foundation with no reachable real bed, excessive earthwork or a conflicting build. An opening below a bank can now be repaired with supported mud rather than automatically rejecting the entire reach. It checks the full water-facing retaining bank, so opening a tunnel below an intact crest also stops filling and starts recession. During planning, missing local chunks are requested with bounded temporary tickets while a player is nearby. The manager never waits synchronously for chunk generation and releases its survey tickets after use.

## Building near beavers

The warning is triggered by **your successful placement of a block or bucket fluid near an active beaver habitat**. It is not a warning about a beaver placing one of its own blocks.

> Beaver habitat: blocks placed here may be damaged or destroyed by beaver activity.

Survey tables are exempt from this warning and the player-construction ledger. Old table placements are also ignored by nearby-building checks, so the workstation does not disqualify adjacent restoration soil or natural trees. The table itself remains protected: beavers cannot remove, replace or flood it.

The habitat warning extends to a 64-block horizontal radius around the colony anchor, which can include land beyond the planned pond. The first warning for that habitat appears in chat as well as the action bar. Further action-bar reminders are limited to one every ten seconds for that player and habitat.

Beavers avoid recognisable construction and recorded structural logs. Player-placed natural soil and planted vegetation are treated as restoration material when they are not part of a recognised building. They attempt alternative routes before considering a path obstruction. The narrow exception allows a colony to clear **at most two eligible log or fence blocks** that prevent essential lodge or work access. It does not authorise demolishing planks, doors, stonework, containers, redstone or nearby constructed buildings.

Blocks with **blast resistance of at least 6** are immune to beaver changes, including cobblestone, obsidian and nether-brick fences. This applies regardless of their placement history and also covers path clearance and tree felling. Block entities and redstone-emitting blocks are protected separately. Pure water remains available for normal pond engineering.

New player placements other than survey tables are recorded from actual successful placement actions. Older builds are recognised conservatively from their materials and surroundings. Minecraft’s existing block states do not provide a complete history of older player-placed natural logs, so recognition of those older constructions is necessarily conservative rather than a perfect ownership record.

## Lodges and resting

The lodge is a separate, hollow sleeping chamber with an entrance facing its pool. Keep the entrance accessible. A damaged beaver tries to enter its lodge and rest; if no usable lodge exists, it seeks nearby water or shelter. Daytime naps also occur, so the animals remain visible and active across the day/night cycle.

A complete Riverkeeper set supports quiet wildlife observation when its quiet-approach conditions are met. It does not give the wearer direct control over beaver construction.

## Gnawed logs and teeth

Beavers work on the lowest one or two blocks of suitable natural trunks. Each selected block has four saved gnaw stages. The fourth stage has a deeply cut waist; the fifth completed gnaw makes the connected tree topple over during a 1.6-second animation and release its normal wood and leaf loot. A cut in the second trunk block leaves the root stump. Natural trees and trees grown from player-planted saplings qualify; directly placed building logs do not.

Felling is bounded to one tree, with up to 64 log blocks, 128 nearby canopy blocks and 24 blocks above the cut. Connected independently rooted trees, protected timber or unavailable terrain prevent a fall before any trunk is removed. The worker can seek another tree or driftwood. Landing visuals never destroy surrounding terrain. The existing local river-condition requirement for attracting beavers remains unchanged.

**Right-click a fresh gnawed section** to collect one **Beaver Tooth Fragment**. That section must receive another valid beaver gnaw before it can yield another fragment. The first four gnaws can each leave one collectible fragment; repeated clicking does not replenish the drop. The fifth gnaw fells the tree rather than leaving another standing fragment source. Beavers can continue gnawing without waiting for collection, but multiple uncollected gnaws still leave only one available fragment. Mining a gnawed log produces the appropriate ordinary stripped wood, so replacing the mined block does not reset the collectible.

Combine **four fragments** in a crafting grid to make one **Beaver Tooth**. The complete tooth is used in the recipes for all four Sustainable Fishery tiers. See SUSTAINABLE_FISHERY_GUIDE.md.

## Removing a dam

Dismantling the colony’s dam abandons that impoundment and gradually withdraws its added water, beginning with the upper layer. The colony does not immediately rebuild that deliberately opened project.

Original river water and later player-supplied source water remain. Cleanup also preserves later player blocks. Mud banks, the surviving lodge and remaining structural fragments stay in the world as terrain or building materials. Recession pauses when relevant chunks are unloaded or environmental edits are disabled.

## Server settings and limits

- **`mobGriefing = false`** pauses autonomous gnawing, construction, excavation, filling and recession. Normal wildlife movement and player actions continue.
- **`doMobSpawning = false`** prevents forage-triggered arrivals.
- Changes respect the world border, build height, loaded terrain, the construction protections above and the mod’s extension hook for protection integrations.
- Colony plans, progress, water ownership and player placement records persist across saves. If the placement-record capacity is exhausted, autonomous edits stop rather than silently discarding protection records.

The Survey Table assesses the habitat that actually results. A dam or a beaver’s presence does not award a fixed quality bonus: useful depth, connected pools, shelter and appropriate planting must improve the measured reach.

### Attraction settings

`config/riversandroots.json` accepts `beaverMinimumRiverQuality` (default 60, range 1–100), `beaverQualityRange` (48, range 16–64 water steps), `beaverConditionColumnsPerTick` (128, range 32–256), `beaverLocalPopulationCap` (12, range 2–24), and `beaverSiteCandidates` (96, range 24–128). Missing settings in an older configuration use the new defaults.

Quality is measured locally around the colony entrance, not from a Huge table's reach-wide average. Player edits invalidate nearby cached observations; cached approval expires after 400 server ticks for other habitat changes, and a fresh assessment then runs within the shared work budget. Condition and site work are incremental. Missing current terrain is reported separately from poor habitat; it never receives an assumed Good score. Existing settled colonies are not evicted if their score later falls.
