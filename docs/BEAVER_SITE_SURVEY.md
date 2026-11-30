# Finding beaver settlement sites

The River Survey Table checks potential colonies using the same local river-condition assessment, anchor search and complete pond/lodge planner as actual settlement.

## Using the view

1. Open a river table and choose the reach size to inspect.
2. Select **Beavers**, labelled **Sites** on compact screens.
3. Let the incremental assessment work through its banks. Results appear as they finish.
4. Select a result to move the live camera to the proposed forage position. Read its local quality score, target and reason; inspect the pond, dam, lodge and earthwork highlights.
5. Restore an amber site, or place a Beaver Forage Bundle at a suitable site's dry bank marker. The reviewed water entrance is retained for that player's placed cache while its recommendation remains current.

The preview does not spawn animals, spend forage, register colonies or alter terrain.

## Reading the results

| Result | Meaning | Next step |
| --- | --- | --- |
| **Suitable / Suitable after earthworks — green** | The nearby connected river meets the quality target, and the planner found a supported, contained colony layout. | Inspect the planned changes, then place forage at the indicated position. |
| **Needs restoration — amber** | The local river score is below the main attraction requirement, 60/100 by default. | Follow the score's planting, depth, connectivity or cover advice and refresh. |
| **Not suitable — red** | A physical or administrative constraint still prevents the available layouts, such as a conflicting build or no accessible entrance. | Read the specific reason or inspect another bank. |
| **Explore — grey** | The local river or required construction terrain is not currently observed well enough. | Keep the nearby area loaded or use a closer table, then refresh. |

A separate minimum tree count is no longer required. Trees contribute cover where appropriate and supply construction branches; workers also have a river-driftwood fallback.

## Local river quality

The condition assessment follows connected water for up to **48 water steps** from the colony entrance, independently of the table's overall reach size. It uses the restoration system's physical score for plant diversity and coverage, open water, varied depth, natural cover and barriers. The default target is **60/100**.

A disconnected pond does not borrow the river's score. A distant healthy portion of a Huge selection does not automatically approve a poor local entrance. Water under tree canopy is allowed. The entrance search prefers water belonging to the table's connected reach, with column membership rather than a fragile exact-height comparison.

The manager has a shared per-world work budget and a bounded cache. Player edits invalidate nearby approval; other changes expire after 400 server ticks. Unknown or stale terrain does not receive an assumed Good score.

## Physical planning

The Survey Table no longer counts as player construction for beaver planning, including tables placed before 1.10.0. It does not turn adjacent restored banks or natural trees into protected buildings. Its actual cell remains protected and cannot be excavated, replaced or flooded; leave physical access around the workstation. Refresh existing site results after updating. Strong blocks such as cobblestone and obsidian remain protected.

A cache needs a dry supported placement cell and freshwater within 12 horizontal blocks, searching eight blocks down and six up. Arrival checks use real adult collision space, or an available unassigned worker. Once quality qualifies, the planner tries up to eight distinct dam positions with finite alternative pool profiles.

The first plans follow existing water and use a one-block rise; lower or larger alternatives can fit different terrain. Beavers can add supported mud, repair under-bank openings, cut suitable soil and form longer approaches and lodge platforms. Those changes appear as actual ordered jobs and are checked again before construction.

Existing failed, untouched colonies can be reused with their surviving workers. Separate living colonies need at least 12 blocks of anchor separation and non-overlapping actual construction/pool footprints. This replaces the earlier blanket 96-block exclusion. Recognised buildings, protected positions, incompatible terrain, gamerules and local population limits remain relevant.

## Scope and refreshing

Default candidate limits are **64 Small, 80 Medium, 88 Large and 96 Huge**, further limited by the configured maximum. Sampling uses representatives spread across the observed banks, prioritises current terrain, and shows the best eight results. It can finish early after finding four suitable choices. This is a broad sample, not a guarantee that every bank block was tested.

Use **Refresh sites** after editing habitat, changing water, adding a colony or updating from an older version. Routine unchanged observations preserve progress. Closing the table stops its preview work. A larger restoration range does not load distant terrain for free.

## Recovering stopped colonies

Right-click the original forage cache to inspect its reason. With both hands empty, sneak-right-click to request one retry of an eligible failed colony that has never built or filled. If local condition is being measured, the request waits for that assessment and then executes once without another click. It keeps the colony identity and workers while allowing a different nearby layout. Built or deliberately dismantled habitats are preserved.
