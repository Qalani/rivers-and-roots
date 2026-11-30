# Beaver timber journeys

Rivers and Roots 1.14.0 expands clearance to the full enclosed colony area while retaining visible delivery and one shared Stockpile. It uses the same supplied log geometry and atlas as the beaver dam and lodge. No new texture pack or animation library is needed.

## What you will see

1. A worker approaches an eligible natural trunk and gnaws for **100 ticks**, about five seconds at the normal 20 TPS.
2. A successful gnaw leaves a new mark and gives the beaver a visible load. It grips the timber in its mouth.
3. The worker carries or drags that load back to its colony's current, physically placed Stockpile.
4. At the destination it pauses for **20 ticks**, about one second, to deposit the timber.
5. Only then does the new material become available for real structural work.

The state and load are synchronized to nearby clients. A different player sees the same load type and activity. Injury can interrupt a trip without deleting the load; the animal prioritizes escape and recovery, then resumes. Save/reload retains its load, pending quantity and destination. A loaded animal cannot keep gnawing the same tree to credit extra material remotely.

## Two loads

| Load | Frequency after a successful tree gnaw | Appearance | Construction material after delivery |
| --- | --- | --- | ---: |
| Small timber | Gnaws one through four | Supplied log at 40% scale, about 0.8 blocks long, held across the mouth | 12 |
| Full timber | Only the successful fifth-gnaw tree fall | Original 0.25 × 0.25 × 2-block log, trailing behind one shoulder at an angle | 24 |

Full timber uses a slower movement speed and a heavier hauling pose. Its original length is retained rather than being accidentally reduced with the beaver's model scale. Small loads move more briskly; the head stays in a gripping pose during the journey. The depositing pose lowers the load at the destination.

Workers deliver beside the Stockpile, outside its full collision envelope. They reconsider changed routes and reject a saved destination if the colony moved or lost that pile. A deposit clears the carried model; construction does not leave a phantom branch in the mouth.

Underwater workers interrupt a job before their air runs low, find an exposed water surface and pause there until their air is almost full. They try another surface if their first route makes no progress. Their carried branch or full log remains attached to the same saved delivery while they breathe.

Timber quantities are internal construction units, not inventory stacks. Each actual dam, lodge or reinforced-mud placement consumes one unit from the shared pile only after it succeeds. A failed or protected placement spends nothing. Old workers deliver their existing private reserve to the pile in saved batches; it is never duplicated or spent remotely.

## Clearing the footprint first

After the river plan is complete, a worker prepares one empty Stockpile in a clear staging spot beside the works. This setup block is outside the earthworks. Workers then fell every safe rooted tree inside the complete enclosure formed by the planned dam, lodge and retaining walls, including dry interior islands, plus trees whose attached canopy obstructs actual work. No dam, bank, lodge or access-ramp construction proceeds until this clearing finishes. Other woodland remains intact. Each tree still goes through its normal five gnaws and physical return trips.

On a steep bank, a worker can first perform approved cuts in soft ground to reach that staging spot. These access cuts cannot remove the support beneath a live tree, and they do not allow any bank, dam or lodge blocks to be placed before tree clearance.

A bounded scan distinguishes attached canopy from detached leaf litter. Protected or unsupported trees pause the affected work with a reason. New obstacles are checked again at execution. Soil cuts remain ordered before later placement at the same position.

## The four Stockpile tiers

Craft a Stockpile using **three logs and four sticks**, or use its entry in Functional Blocks. Colonies can also prepare their own empty staging pile. It uses the original two-block timbers at full scale.

| Tier | Shared timber | Appearance |
| --- | ---: | --- |
| Empty | 0 | A low two-beam cradle; these base beams are part of the block, not usable stock |
| Low | 1–31 | A small loose stack |
| Stocked | 32–95 | Several crossed layers |
| Overflowing | 96+ | Tall, uneven and haphazardly stacked |

Right-click for the exact count and colony status. Keep the three-by-three staging area and approaches clear: the visible pile is roughly two blocks across and grows to almost two blocks tall. Its capacity accommodates clearing a wooded footprint before construction; Overflowing is a visual tier, not a stop-work threshold.

Breaking a filled pile produces one movable stockpile item containing its timber. Normal replacement restores the amount and model tier; the old block cannot still supply the same timber. The collected pile can be bound by a nearby colony again. If a supplied pile is already at its maximum capacity, surplus is left beside the worker as a recoverable filled-stockpile item; the worker can continue without losing the delivered timber.

When usable trees are unavailable, a worker can gather loose driftwood for six seconds at a river margin. That produces a small visible load worth eight construction units, with the same trip home and deposit requirement. Driftwood does not drop free collectible items.

## Physical cuts and vanilla wood textures

Oak, spruce, birch, jungle, acacia, dark oak, mangrove and cherry use their exact original vanilla log parents, bark and end textures. Intact bark bands keep the original pixel coordinates. The exposed cut uses the matching stripped wood. Every stage has a real recessed ring around all four sides, deepening by 1.5, 3, 4.5 and 6 model pixels. Original full-width end caps remain. Selection and collision match the rendered cut on all three log axes; the 32 Creative variants use the same models, including the corrected fourth-stage icons.

## Four gnaws, then a falling tree

The gnaw count belongs to each eligible trunk block and is saved in the world. The animation's individual jaw movements are not separate gnaws: a completed five-second gathering action advances the count once.

| Completed gnaw on that block | Result |
| --- | --- |
| 1 | Partly stripped bark and a first collectible tooth fragment |
| 2 | A deeper saved gnaw stage and a fresh fragment if the previous one was collected |
| 3 | A further saved gnaw stage |
| 4 | A pronounced waist-shaped notch; the tree is still standing |
| 5 | The connected tree topples over, then releases its ordinary wood and leaf loot |

The fall lasts **32 ticks**, about 1.6 seconds at normal tick rate. Its pieces rotate together around the cut. They do not destroy landing terrain or damage entities. Ordinary loot appears after the fall; its pending drops and animation progress are saved if the game unloads or saves during the animation.

Beavers work on the first or second block of suitable rooted trees. Cutting the second block leaves the first block as a stump. Independently rooted neighbouring trees are excluded; the process does not chain through a forest. Trees grown from player-planted saplings remain eligible, while recorded building logs and individually placed decorative leaves remain protected.

For predictable performance, a fall has finite limits: 64 logs, up to 128 nearby canopy blocks, a maximum log-branch radius of six blocks and a height of 24 blocks above the cut. Canopy selection is also bounded. All source terrain must be loaded and permitted. A protected connected trunk, an unusually large tree or an exhausted per-world falling-piece allowance leaves the fourth-stage tree standing, without a partial harvest. Workers defer an unsuccessful target and can use another tree or driftwood. These limits are intended to prevent a large or ambiguous tree from freezing the game or consuming another build.

### Collecting teeth

Right-click a fresh mark for one Beaver Tooth Fragment. Each of the first four gnaws can arm one fragment, but uncollected fragments do not stack. Collect between visits if you want all four. The fifth gnaw removes the cut block as part of the fall instead of leaving another standing collection point.

Four fragments craft one Beaver Tooth. The tooth crafts and upgrades Sustainable Fisheries in 1.14.0. Mining a marked log continues to yield ordinary stripped wood, so replacing it cannot reset the collectible.

## Survey tables and protected blocks

Survey tables no longer count as player construction for beaver site planning or nearby-tree recognition. Placing one does not issue the habitat damage warning. This also applies to a table whose placement was recorded by an older mod version; you do not need to break and replace it.

The actual table remains protected. Beavers cannot chew, clear, excavate, overwrite or flood it. It still occupies physical space, so a workstation placed directly in the only passage can require another approach.

Blocks with **blast resistance of at least 6** are immune to beaver changes, including **cobblestone, obsidian and nether-brick fences**. Block entities and redstone sources are protected separately. The narrow exception for essential wooden path obstructions cannot bypass these rules. Pure water is exempt from the resistance cutoff so the existing pond system can operate.

Good local river condition remains the main attraction requirement: **60/100 by default**. This release does not reset established colonies or their construction queues. Refresh the survey table's site results after updating. An eligible previously failed, unbuilt colony can still be retried by sneak-right-clicking its forage cache with both hands empty.


## Reinforced banks and dam openings

Engineering mud uses the official vanilla mud material with actual horizontal logs projecting through opposite faces at varied angles. Mud is allowed in original water only when that column is at most two blocks deep and within two orthogonal column steps of original dry shore. Previously placed mud cannot redefine the original shoreline and extend reclamation farther. Deeper or more distant support uses solid dam blocks.

Main dams use solid construction with a contiguous submerged passage: spans up to five blocks use 2x1; spans six through nine use 2x2; wider spans use 3x2 where depth permits. Shallow sites reduce the opening height to fit underwater. The outer rim is framed while internal seams remain clear through the dam's thickness. Side abutments run full-length timbers along the channel so they do not project across its entrance.

Existing recorded dams are inspected and upgraded in bounded steps. The full passage is established before former porous sections become solid. Player changes, protected cells, colony identity and pond ownership remain intact. See VALIDATION.md for executed checks and the limits of the rendered previews.

## Recovering blocked work routes

Workers retain a valid detour and watch advancement through its nodes. Repeated jumps, water bobbing and sideways oscillation do not continually reset the stall timer. Failed endpoints are remembered for a bounded interval, so the same blocked edge is not selected every few moments. Hauling retains its target and its uncredited load through interruptions and reload.

During construction, a genuinely stalled route may trigger a bounded search for a supported dry ramp beside a two-block-high managed wall. Repairs are queued as ordinary physical work, require shared Stockpile wood and cannot replace protected blocks, a water-retaining face or the pool. A loaded worker can help build them using already delivered timber and then finish its own delivery.
