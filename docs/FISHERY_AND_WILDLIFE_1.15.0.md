# Dockside life — Rivers and Roots 1.15.0

## Build your fishery outward

The main Sustainable Fishery remains a one-block station. Physical modules add usable space and visible structure. Face its launch cradle to identify the front. Use **sneak-place** when attaching a block to an inventory block so you place the module rather than open the inventory.

| Module | Correct position | Maximum | Effect |
| --- | --- | --- | --- |
| Fishery Dock | Directly left/right of the core, at its block height; a second dock can extend each side | 4 total, 2 per side | Adds a launch berth and increases the fleet above the core's legacy minimum |
| Fishery Scanner Canopy | Directly above the core | 1 | Adds the timber-and-thatch roof, a survey/status readout and covered-catch protection against heron raids |
| Fishery Catch Store | Immediately behind the core, at its block height | 1 | Automatically receives landed catches, adding 27 slots with hopper access |

An outer dock needs its inner dock. A detached or misplaced module grants no fishing benefit. Modules align themselves when placed against a valid station; right-click one to check its connection and river status. Docks and modules support waterlogging. Full assembly occupies five blocks of width and two blocks of depth, with the canopy above the centre.

The new core-plus-docks arrangement launches up to five skiffs. Old tier II–IV stations keep their existing fleet minimum; docks increase the fleet only beyond that minimum. The catch multiplier remains capped at four to preserve the established sustainable quota. The extra fifth skiff adds a visible independently fishing helper, rather than multiplying the river's harvest beyond that cap. Removing a dock cancels affected unfinished work. Existing stored fish and completed fractional earnings are retained.

### Crafting

All three modules appear in the Rivers and Roots Creative tab and have survival recipes. The vanilla recipe book unlocks them after obtaining a Sustainable Fishery.

| Module | Top row | Middle row | Bottom row |
| --- | --- | --- | --- |
| Dock | String · Copper ingot · String | Any log · Beaver tooth · Any log | Any plank · Any plank · Any plank |
| Scanner canopy | Thatch · Thatch · Thatch | Copper ingot · Amethyst shard · Copper ingot | Any log · Spyglass · Any log |
| Catch store | Reed bed · Copper ingot · Reed bed | Any log · Barrel · Any log | Any plank · Any plank · Any plank |

### Independent skiffs

Each launch gives every skiff its own route, speed, departure delay, optional pause and fishing duration. Decisions change again on the next trip. Paddle wheels now turn in the direction that propels the bow forwards. Boats pause, cast, retrieve and return on their own schedules.

Excursion limits use the measured connected river and its selected survey range. Actual destinations vary from about five water blocks to the reachable limit, up to 200 in a sufficiently large surveyed basin. Routes follow loaded, unobstructed water, including usable beaver pools. Unloaded or obstructed water is not a valid shortcut. Long journeys take longer than the original 30-second local trip, and a catch is committed only after the complete fleet returns. River quality still needs to reach 80/100 and overlapping fisheries share the existing quota.

The rebuilt core, docks, canopy, storage, skiff and wheel meshes remove hidden and overlapping coplanar faces. Model sources retain the same native spruce, wicker, reed/thatch, copper and oxidised copper materials.

## Herons

### Recovery and reactions

An interrupted fishing task can no longer hold the movement goal indefinitely. Orphaned transient display states time out and return to normal behaviour. Loading an older bird resets unsafe in-flight/transient state under gravity; birds are not deleted or replaced by recovery.

Accepted damage triggers escape flight when space permits, with a dry-ground escape fallback where a normal river landing is unavailable. Nest parents remember the player who attacks or breaks their nest and defend it with warning swoops and pecks. Unrelated birds are not recruited into that aggression, and parents stop pursuing when the player leaves the local nest area. Creative and spectator players are not combat targets.

Nest trampling uses vanilla turtle-egg style hooks: footsteps have a 1-in-100 break chance and landing/jumping has a 1-in-3 chance, breaking one egg at a time. Sneaking protects ordinary footsteps. Herons do not crush their own eggs. Player trampling works regardless of the mob-griefing rule; non-player trampling respects it. Breaking the final egg leaves an empty nest.

### Population and migration

The population policy allows four resident herons per chunk. Natural and supplementary spawning, spawn eggs and nest hatches check capacity; clutches are held back when suitable surrounding habitat is unavailable. Existing overcrowded groups keep their adults, with the newest/youngest birds selected to disperse first.

Migrants choose an unoccupied area along connected loaded freshwater, reserve their destination and physically follow the river. The search can try either river direction; full neighboring chunks cannot be used as a route into distant empty habitat. An unavailable route is retried without force-loading terrain or deleting birds. Search radius is bounded at 64 blocks per attempt. If optional flight is disabled or blocked, a normal shore path is tried; otherwise the pending movement state is released so it cannot freeze the bird.

Wing frames compensate for both the body's pose and the baked wing mesh, keeping the cruising wing surface level with the ground. Cruising flaps use a faster cycle, and the approach to landing has rapid braking strokes before the wings fold.

## Beaver meals and naps

A beaver with no construction timber or food in its mouth can forage nearby dropped items on the ground or floating in water. Supported foods include logs, planks, saplings, sticks, apples and other tagged wooden items. The `riversandroots:beaver_food` item tag can be extended by a datapack, so modded woods can participate through their normal vanilla tags. Containers with stored contents are excluded.

The animal takes **one item**, preserving the remainder of the stack. It carries that mouthful to a safe dry place near its lodge, or a nearby shoreline if no usable lodge is available. It then sits upright, holds the real item between its front paws, nibbles with an eating animation and emits particles based on that food. Blocked routes are retried within a bounded time; an uneaten item is dropped intact if no safe meal spot is reachable.

When at least four portions are available, each new sitting has a **25% chance** to select a four-item meal. The beaver goes back for subsequent items rather than consuming the whole stack invisibly. Three or four consumed portions can lead to a **3–5 minute nap** at normal 20 ticks per second, with the larger meal lasting longer. Sleep has a prone pose, closed eyes, slow breathing, occasional quiet snores and small floating Zzzs. Damage, flooding or other immediate danger wakes it. Food and sleep progress persist across saves; unloaded time does not count toward the nap.

Engineering timber is handled by the existing construction system. Meal handling does not duplicate timber, drain stockpile inventories or replace paid construction materials.
