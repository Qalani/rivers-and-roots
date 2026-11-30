# Wildlife and fisheries in 1.19.0

## Herons

Accepted damage immediately releases the sleeping/resting pose and lets the escape behaviour take control. If terrain initially prevents a flight, a frightened bird retries after eight ticks instead of letting its entire fear window expire during a long cooldown. Ordinary safe route checks and the shared pathfinding budget still apply.

The water-bouncing bug came from repeatedly requesting vanilla jumps during deep-water rescue. At a bank boundary, those requests could become full ground launches while the bird still displayed folded wings. Rescue now supplies gentle buoyancy while the bird reaches supported shallows or starts a real animated flight. Deep unsupported water cannot become a resting destination, including at night.

Curious upright watching/head-cocking and bill-wiping join preening, stretching and shaking. Later daily sequences vary between individuals. A separate cosmetic random stream avoids changing nesting, fishing or fishery-raid outcomes just to vary a gesture.

## Fish abundance in the survey table

Open the survey table and choose **Fish**. The table reads discovered patches from currently loaded sustainable fisheries bound to it. A **Scanner Canopy** must be connected to a fishery to supply patches. The normal sustainable-fishery survey and quality requirements still apply.

Each card lists the patch's abundance score, radius, coordinates, catch multiplier and source fishery. Its gold footprint covers the surveyed water at that patch. Select a card, or use the focus control, to centre the overhead camera on it. The display follows current patch data every two seconds while the table view is open. **Refresh** requests those existing results; it does not perform a second terrain survey.

These are the same terrain-derived patches assigned to boats, not a separate random fish map. Scores describe estimated habitat abundance rather than an exact number of fish mobs. The scanner's existing 1.25×–1.50× catch bonuses and attraction toward several separated patches remain in effect. A removed canopy, changed table binding or unavailable station cannot keep supplying a stale patch list.

## Boats, crews and unloading

Ordinary cruising is **1.0–1.3 blocks per second**. Tight turns, launch/landing easing, fishing pauses and collision reactions reduce instantaneous speed. This is the cruising range, not a promise that a complete trip averages that speed. Each hull keeps its own saved route clock and resumes its curved trip after an interruption.

When hulls meet, they recoil onto checked water rather than passing straight through. Their crews receive different reaction variants: a backward tumble with hands on hips, sideways topple followed by straightening the hat, forward stumble followed by brushing the apron, or another tumble followed by a shrug. Both operators get up before their annoyed gesture ends. Boats then pass and resume their work. Ordinary bumps preserve health and cargo; moored boats rock without being pulled off their berth.

Each boat receives its earned share when it physically returns and moors. The dockhand can then walk out, lift that boat's fish and take them home while other hulls are still away. Saved per-trip receipts and carried fractions preserve the total catch allowance and prevent payment twice after reload. Full storage and obstructed dock routes still retain the catch in its real inventory.

A moored boat has a segmented, sagging rope from its stern cleat to the actual post of its assigned landing or dock. The rope disappears when the boat leaves or loses its valid berth. Cod and salmon have separate visible tray positions; the actual nine-slot cargo inventory remains authoritative. Existing right-click cargo access, health and plank repairs are unchanged.

## Beaver construction supplies

The shared stockpile is storage; each beaver now has a separate **eight-unit construction bundle**. A worker physically approaches a reachable pile, visibly handles the timber, and withdraws only what its queued construction needs. Dam, lodge and approved timber work consume that carried supply. The pile no longer loses wood when a distant worker merely places a block.

Construction supply persists with the individual beaver. Raw gnawed/felled timber remains a separate hauled load and still requires physical deposit. A trapped raw-log hauler may use one unit from its own held log for an approved access ramp, preserving the escape mechanic without spending a remote stockpile. Tree protection, ownership, work-distance and terrain checks remain in force.

## Fitted lodge interior

The original stick exterior is retained. The new mud lining follows the underside of that actual mound instead of forming vertical walls around the centre block. The chamber and entrance remain usable.

The lodge is now one structure represented by multiple local blocks across its **3×3 footprint and upper roof layer**. Collision partitions derive from the same contour as the rendered lining, so the surrounding walls belong to their actual cells. Place one existing lodge item in a clear footprint; no extra recipe is needed. Dismantling the structure drops one lodge, and companion parts clean up with it.

Saved lodges migrate only when their required area is loaded, clear, permitted and unoccupied. An obstructed legacy lodge keeps its previous model and safe collision until it can expand. Migration does not erase player construction or synchronously load a neighbouring chunk. Autonomous changes continue to respect the mob-griefing rule.

## Validation and scope

The release uses Java 21 and Minecraft 1.21.1 Fabric. The 1.18 AI caches, per-world pathfinding budget, failed-route memory and normal movement/animation update rates remain included. See [VALIDATION.md](../VALIDATION.md) and the supplied validation report for the exact checks and their limitations. Existing crafting layouts are documented in [the fishery guide](SUSTAINABLE_FISHERY_GUIDE.md).
