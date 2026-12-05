# Rivers and Roots

A Fabric content mod for **Minecraft Java Edition 1.21.1**. Restore a riverbank, watch herons fish and raise chicks, establish beaver wetlands and meet its smaller residents. **Version 1.29.0** starts route discovery as soon as a Transport Hub opens, reuses the results between nearby hubs, loads the skiff's available hold and adds independently chosen return cargo. Working deliveries retain real cargo inventories and visible handovers. Wildlife, persistent crew personalities, animation sounds, fishing-time catches and the Riverkeeper building collection remain included.

## 1.29.0 update

The **Transport Hub is a planning desk; Delivery Landings are the route endpoints**. Opening a hub begins a direct search from the nearby landings through suitable loaded water. Connections can appear progressively without waiting for the wider ecological survey. Nearby hubs share bounded route results, including checked pairs that have no connection, so reopening a planner can reuse the work. Relevant terrain changes and changed endpoints invalidate affected results; a route already found is kept when parts of the river unload. **Deliveries keep running while you are away**: a working route keeps both landings loaded and ticking, and boats cross the unloaded river between them as stowed data on their planned voyage clock, reappearing at the destination (configurable with `deliveryChunkLoading`). Searches stay within their work and memory limits and never load distant chunks for you. Hulls brush through seagrass, kelp, rushes, iris and lily pads; reed beds stay solid to boats.

Possible connections are **thin glowing pale blue lines** and the selected route turns **gold**, using the Survey Table's overlay colours. Their wider click target makes the fine lines easy to select. Click a line, choose a named direction when paths overlap, then **Link route**. The shared camera controls remain: **T** toggles tilt, right-drag adjusts orbit/tilt, **H/Home** resets, WASD/arrows pan, Shift boosts panning, Q/E rotates and the wheel or +/- zooms.

Workers now **keep loading across the skiff's unlocked cargo slots**, using repeated visible parcel handovers. The base 16-item parcel is one worker load, not the whole voyage; Capacity modules increase both the number of slots and the parcel size. Available matching stock and receiving space still limit each load. Each visit takes a finite allowance from the stock available when loading begins, so a continuously feeding hopper cannot postpone departure forever.

**A** is the fleet's home and **B** its destination. Right-click A to choose cargo: click its **Send** and **Bring back** sample slots with an item to add up to six samples per direction (samples are copied, never taken), and switch **Return: On**. For example, the same boat can take fish to B and bring stone back to A. A plain sample matches every stack of that item; a named or enchanted sample matches exactly; no samples means any cargo. The hub's **Cargo** tab edits the same samples, so a change in either place shows in both. Changes take effect on the next round trip. **Link route** and **Clear** work at any time: boats that are away finish their trip, then the change applies.

One crew works at each landing and a third operates the skiff. After unloading at B, that same A-owned boat collects eligible return goods; it can travel out empty to collect supplies, or stay home when neither direction has stock. Goods just delivered from the other end are held for use instead of immediately being sent back by an Any cargo filter. Manually withdrawing and reinserting them, including through a hopper, makes them eligible for a deliberate return. Existing routes start with return loading **off**. See [the transport guide](docs/RIVER_DELIVERIES.md) for setup, recovery and exact recipes.

## Transport fleets and upgrades

Open a **Transport Hub** to plan against the real loaded river from above, using the survey table's camera controls. Select a candidate route line, or pick a source and destination from searchable drop-down lists, and link the route. Landings pair only with landings and depots only with depots; if a link is refused, the hub says why. A crewed, empty Transport Skiff launched at the home landing's berth joins the route by itself. Unlinked landings can preview their connected routes before workers, boats or cargo arrive. Routes shows a setup checklist, the route's status and its saved cargo; Cargo edits the source's Send and Bring back samples; Fleet lists the boats with Assign, pause, return and safe route clearing. Landings name themselves (Heron Wharf, Willow Quay) so the hub never shows two identical labels. The **River Waybill is retired**; existing copies can be salvaged at the hub.

Craft **Fishing Skiffs** for fisheries and **Transport Skiffs** for deliveries, then place a hull in water and use a **Cogling**, a little clockwork crew member, on its empty seat. Hire landing and fishery Coglings separately. The transport hull is larger, with a dark timber/teal/copper livery, storage and a small crane; its operator stays the same size. Its two inventory sockets accept **Speed I–IV** and **Capacity I–IV** modules. Cargo boats cruise at about three blocks a second with no mid-river stops. Cargo space grows from 18 to 54 slots, each worker parcel from 16 to 64 items, and the separate speed modules offer 1.2×–1.8× cruising speed. Repeated parcels can fill all unlocked slots before departure, subject to stock and receiving space.

Each **Delivery Landing** supplies 27 cargo slots and a central berth. Add up to two shared Fishery Docks on each side for five berths. Routes reach 320 water steps; a turret-style **Range Tower** above the home landing extends that to 640, including the fleet's return journey. The receiving landing does not need its own tower for this return leg. A rear **Cargo Store** adds 27 slots, and a **Loading Crane** above that store lets the crew swing up to four whole stacks a second between storage and a moored hold, so a full hold loads in seconds. Source loading, travel and receipt use actual inventories and physical handovers. See [the transport guide](docs/RIVER_DELIVERIES.md) for the full workflow, exact recipes, placement and migration.

## Overland wagon deliveries

**Cargo Wagons carry the same delivery system over land.** Place two **Wagon Depots** on open ground, hire a Cogling at each, set a Cargo Wagon down in a depot's bay and seat its driver, then link the road at the Transport Hub, where roads are drawn in amber beside the blue rivers. Wagons roll over any drivable ground, climbing or dropping one block at a time; they do not ford water. Depots take the Range Tower, Cargo Store and Loading Crane, and **Hitching Posts** beside a depot add bays for a fleet of five. The wagon has the Transport Skiff's hold and module sockets. See [the wagon guide](docs/WAGON_DELIVERIES.md) for the ground rules, recipes and layout.

## Porter Huts

**Coglings carry goods on foot between nearby stores.** Set a **Porter Hut** with its back against a chest, a fishery or its Catch Store, or a Delivery Landing or Wagon Depot or its Cargo Store, right-click it with up to three Coglings, and link it to another hut within 32 blocks, in the hut's menu or at the Transport Hub. Coglings walk a footpath of up to 64 steps between the doors, carrying up to 16 items out and, with **Bring back** samples, other goods home. They climb one block at a time and never swim. Both the hut menu and the hub's Routes and Cargo tabs edit the same hut, so changes show in both places. What a Cogling carries decides how it carries it: a fish by the tail, logs under an arm, a tool over the shoulder, a basket on the back, a yoke for big loads of produce, a tottering tower of crates, something fragile cradled, and anything rare held high. Personalities show through: grumblers drag heavy sacks and show-offs hold their best finds overhead. Coglings never walk through players, mobs or each other: they keep right to pass, walk round anyone standing about, and wait for a player to step aside. A Cogling arriving at a crowded doorstep asks for room, and the Coglings there make it in their own ways: stepping aside, a hug, a high five, a handshake, a squabble, or carrying the load in for it. Busy footpaths wear in: Coglings leave footprints that build up into a trodden strip, and wagons wear ruts into their roads, both fading again once a route falls out of use. See [the Porter Hut guide](docs/PORTER_HUT.md).

## Animation audio

All named wildlife states and crew/skiff animation families now have timed sound cues, including pitched vanilla villager reactions for the small workers. The release retains 64 custom audio clips and 26 vanilla event aliases, for 53 sound events with subtitles. Detailed coverage is in docs/WILDLIFE_ANIMATION_AUDIO.md and docs/FISHERY_ANIMATION_AUDIO.md. See CHANGELOG.md for crowded-dock and saved-fleet recovery fixes and VALIDATION.md for executed checks.


## Updating to 1.29.0

Close Minecraft and replace the previous Rivers and Roots JAR with `rivers-and-roots-1.29.0.jar`. Keep one copy of the mod and update multiplayer clients and the server together. Minecraft 1.21.1, Java 21, Fabric Loader 0.16.14 or newer, and Fabric API for 1.21.1 remain the target. The updated transport protocol requires matching clients and server; older peers receive update guidance. Existing 1.28 fleets, routes, cargo, names, module sockets and physical upgrades retain their saved state, including parcels already in transit. Return loading defaults to **off** until enabled in the hub. Recipes, module tiers, physical upgrade positions, models, textures and audio resources retain their 1.28 definitions. Existing landings keep their saved facing; the safe Face water control remains available when needed. The earlier 1.25 delivery-boat migration still applies. Established fishing fleets, wildlife, colonies and restoration records retain their saved state.

Read [the transport guide](docs/RIVER_DELIVERIES.md), [update instructions](docs/UPDATING_TO_1.29.0.txt), [crew and vole guide](docs/CREW_AND_WATER_VOLES.md), [collection guide](docs/RIVERKEEPER_BUILDING_COLLECTION.md) and [reward rules](docs/RESTORATION_REWARDS.md). Existing [AI performance settings](docs/AI_PERFORMANCE_1.18.0.md) and [fishery crafting recipes](docs/SUSTAINABLE_FISHERY_GUIDE.md#crafting-recipes) remain applicable. Final release checks are recorded in [VALIDATION.md](VALIDATION.md).

## Sounds of a living river

Herons have real recorded calls, wing flaps and fishing splashes. Beavers chatter, gnaw, munch and snore; voles have quieter squeaks and nibbling. Fishery voices follow individual personalities and existing social gestures, with alternating conversation turns and an actual-contact handover cue. Skiffs paddle gently, creak, bump and settle at their moorings. White-tailed eagles yelp, and you hear the rush of a stoop. Recorded cues retain distinct takes, and vanilla aliases use the game's existing variations with adjusted pitch. All 59 events have subtitles.

Use Friendly Creatures volume or the three independent configuration multipliers described in [the audio guide](docs/RIVER_AUDIO.md). The bundled clips occupy about 717 KiB of encoded audio; the vanilla effects are referenced from the installed game. Full online sources and reuse licences are in [AUDIO_CREDITS.txt](AUDIO_CREDITS.txt); the editable sources include the recordings and processing scripts.

## Coglings and water voles

The little clockwork crew are **Coglings** (called River Crew in earlier versions; the item ID is still `river_crew`). Every skiff operator, wagon driver and dockhand keeps a nickname, one of four personalities, an earthy accent colour and a small outfit detail. Shy greeters prefer understated greetings; show-offs favour celebrations and presenting their catch; grumblers lean towards mock arguments and shrugs; storytellers enjoy chatting. These are varied preferences with finite exchanges. Sneak-right-click with an empty hand to inspect the individual, or use the usual cargo controls. Player-assigned names take precedence over generated display names.

A dockhand with nothing to carry fills the time. After standing still for two seconds it may shade its eyes and scan the horizon, peer around with its hands behind its back, tap a foot with its arms folded, fold its arms, yawn, stretch, scratch under its hat, whistle a little tune, nod off at night and jerk awake, hold a palm out for rain, lean back with its hands behind its head, kick a pebble, twiddle its thumbs, sit down for a rest, wind its own key, sneeze out a puff of steam, swat at a fly, dance a little jig, or gaze up at the stars on a clear night, and it blinks now and then. Each personality favours its own habits (grumblers tap and fold their arms, shy greeters twiddle, show-offs fidget most), the time of day and weather decide what fits, and each gesture has a quiet sound. Work, a greeting or getting hurt interrupts a gesture at once.

Water voles scurry between cover, peek, carry grass, sit to nibble and make short surface swims. Their three brown coats and small paws, ears, whiskers and tails are animated continuously. They collect one suitable dropped food item or take a cosmetic grass clipping from a plant; hand feeding also works. They startle at nearby rushing players and flee when hurt. Crouching or watching from a viewing hide lets you observe quietly.

Connect at least four distinct vegetation blocks along a connected bank beside freshwater using grasses, reeds, rushes, leafy cover or planted habitat baskets. Dry traversable bank cells with nearby cover count, so baskets beside an open route can help. Natural arrivals in loaded terrain stop at a local count of six voles within 32 blocks. Craft a **Water Vole Burrow** from two reed beds, two sticks and two dirt, arranged as three two-item rows. Place it on a supported bank with its entrance dry and clear. Field Journal discoveries explain the new wildlife and crews.

## Riverkeeper building collection

The collection shares weathered timber, woven reeds, rope and patinated copper with the working fishery. Boardwalks are one-block modules that build out across water like scaffolding: use one on the top of a walkway to lay the next plank at its far end. Steps climb through four small treads. A single footbridge item places a three-block span with rails, starting at the block you click and running away from you. A viewing-hide item places its complete 3-by-3 structure with a door opening, viewing slits and a thatched roof. The visible parts have matching local block collision and preserve source water when waterlogged.

Walkways **stand on the riverbed**. Boardwalk, step and footbridge legs reach down through up to three blocks of water; over deeper water a **timber lattice arch** springs from the legs on either side and rises to carry the deck, sized to the gap. Legs and arches cost nothing and drop nothing, but they are solid. A deck can stand at most 16 blocks from legs on the bed; further out, placement is refused. A **Riverkeeper Railing** is the footbridge's rail on its own, three quarters of a block tall, standing along one edge of a path block; use another on the same block to rail a second side for a corner.

Marker signs use the normal editable Minecraft sign system. Habitat baskets are already planted with rushes and count as reed habitat. Lanterns can stand or hang and give warm level-12 light. Crouch inside a complete viewing hide to watch nearby herons without triggering their ordinary player-startle response; damaging a bird or its nest still provokes its normal reaction.

Use a **Boat Pennant** on a skiff to attach it. Craft the pennant with dyes for a colour or mix, and remove it with shears. Its saved attachment is separate from the boat's cargo slots and transport module sockets. The little flag flutters smoothly while sailing or moored, with individual timing.

Open the survey table's **Rewards** tab and scroll to the building collection. A completed 5-Mark local task buys eight boardwalks, two planted baskets and one pennant. A footbridge costs 4 Marks and a complete viewing hide costs 8. Every item also has an inexpensive crafting recipe; see [quantities, controls and exact recipes](docs/RIVERKEEPER_BUILDING_COLLECTION.md).

## Living rivers and sustainable fisheries

Quality now continuously scales the mod's supplemental fish target and replenishment chance. Poor rivers show murkier olive-brown water, silt and algal flecks; healthy rivers show blue-green water, ripples, underwater motes and occasional daylight bank insects. The biome still contributes to the water colour, and assessed chunk boundaries blend smoothly. Oceans and roofed or cave pools keep their original tint.

A **Sustainable Fishery** works beside a surveyed connected reach at **80/100 or higher**. There is one building. A required **Fishery Landing** sits in water one block in front and one block below it; up to two docks extend each side. The landing and each dock supply one berth, for up to five skiffs. Their raised decks, wet piles and mooring posts remain visible above the water.

Skiffs cruise at **1.0–1.3 blocks/second**, following curves, safe detours and individual pauses, with slower tight turns and docking. Their destination range scales with the measured basin up to 200 connected water steps. Each boat departs from its own waterfront berth and keeps its own journey clock. Successful fishing adds earned fish directly to that boat’s cargo while it is out on the river. The dockhand collects those same stacks after it moors, while other boats may still be away.

Meeting hulls bump apart on safe water. Their operators tumble, get up and respond with different annoyed gestures before continuing; an ordinary bump does not damage the boat or destroy cargo. A moored skiff has a sagging rope from its stern cleat to its own dock's physical post. Cod and salmon occupy separate visible positions in the cargo tray.

Crews greet nearby boats and the dockhand with waves, hat-tips, nods, celebrations, conversations, mock arguments, shrugs and catch-showing gestures. Each actor has its own role and variation. Dockside exchanges finish before a visible fish handover; the real stack changes ownership at hand contact and is conserved through interruptions and reloads.

Each Fishing Skiff has a hitbox, **20 health** and **nine cargo slots**. Right-click to open it; sneak-right-click with a plank to repair four health. The little **dockhand** has 12 health and walks between the fishery and its berths, carrying up to 16 fish per collection. Right-click a loaded worker to take its carried catch. Supply replacement hulls and crew yourself after destruction. Real cargo remains in its current inventory or drops with its destroyed carrier.

The **Scanner Canopy** discovers up to six separated habitat patches from depth, vegetation, woody cover and river structure. It distributes boats among those spots and grants a 1.25×–1.50× patch catch bonus; nearby idle cod and salmon may gently swim toward several local patches. Open the bound survey table's **Fish** tab to see those same patches, with abundance scores, catch bonuses and gold water highlights. These are habitat estimates rather than a count of fish entities. The roof also protects stored catches from heron raids. A rear **Catch Store** adds 27 slots and automatic catch transfer with hopper access.

Catch credit depends on river quality, measured reach size, physical berths and sharing stations, with the scanner bonus applied to assigned destinations. Fractional catches carry forward. Unloaded time produces no fish, and blocked water, missing connections, stale surveys or full storage pause work. Old tier IDs preserve existing worlds but no longer grant extra output, separate models, recipes or Creative entries.

Read **`docs/SUSTAINABLE_FISHERY_GUIDE.md`** for the exact layout, recipes, migration instructions and catch accounting.

**Beavers need a local connected river condition of at least 60/100 by default.** The forage cache and survey table use the same restoration score, measured within 48 connected water steps of the proposed entrance. A healthy river can qualify without trees. Mixed bank and aquatic plants, varied depths, open connected water and appropriate bank cover improve that score.

Once the river qualifies, beavers can try alternative dam positions, compact pools with smaller rises, deeper supported foundations, repaired under-bank openings and more substantial lodge platforms and approaches. Failed unbuilt colonies can reuse their workers. Refresh the table's **Beavers / Sites** view, or sneak-right-click an eligible stopped colony's forage cache with both hands empty. A pending condition check queues that one retry without requiring a second click.

Existing herons, journal discoveries and earned equipment remain saved. The craftable **River Survey Staff** remains functional. The old **Watershed Staff** and Reed Planter remain retired compatibility items that exchange for Restoration Marks at a Survey Table. New river generation continues to affect newly generated chunks only.

## Install

1. Create a **separate Minecraft Java 1.21.1 installation** and install [Fabric Loader](https://fabricmc.net/use/installer/) for that version. Fabric Loader **0.16.14 or later** is the base requirement. If using C2ME `0.4.0-alpha.0.30+1.21.1`, use **0.18.3 or later**; the supplied profile uses 0.20.1. See [release validation](VALIDATION.md) for the loaders checked.
2. Copy `rivers-and-roots-1.29.0.jar` and **Fabric API for 1.21.1** into that installation's `mods` folder. The complete release bundle includes `fabric-api-0.116.3+1.21.1.jar`; see the release validation notes for executed dependency checks. Do not add a second Fabric API copy.
3. Launch the Fabric profile with **Java 21**. The normal launcher can supply the matching Java runtime. No GeckoLib or other animation library is required.
4. Start a new world, or use a backed-up world already on **1.21.1**. **Do not open a world saved by a newer Minecraft version in 1.21.1.**
5. For multiplayer, install the same mod and Fabric API on **both the server and every client**. This content mod registers entities, blocks, items and server-to-client journal data.

In the standard Windows installation the mods folder is `%appdata%\.minecraft\mods`. A custom launcher/profile may use its own folder. See [Fabric's installation guide](https://docs.fabricmc.net/players/installing-mods).

All models and textures are included in the mod; no other mod is needed apart from Fabric API.

The compiled mod targets exactly Minecraft **1.21.1**, not 1.21 generally and not 26.x. It is a normal Fabric Java `.jar`, not a Horizon `.hmod`.

## Creative inventory

Open the **Rivers and Roots** Creative tab to find every current mod item and a usable representative for all **current registered custom blocks**. This includes the Beaver Lodge, solid Beaver Dam, Dam Opening, Reinforced Mud, Beaver Access Ramp, Stockpile, Forage Cache, River Survey Table, wetland plants and reed crafts. They are also discoverable through Creative Search; existing vanilla-tab entries remain available.

Gnawed logs have **32 selectable variants**: eight wood types at each of four gnaw stages. Placing a variant preserves its wood and cut stage without creating a collectible tooth fragment. The technical pool-water block is represented by a **Beaver Pool Water Bucket**. It places stationary pool water in an ordinary water cell and retains normal bucket waterlogging behavior. Player-placed water is not assigned to a colony and is preserved when that colony's pool recedes. A manually placed dam or lodge is a building block; it does not create a colony or automatically flood a basin.

The two retired mass-planting reward items remain hidden compatibility items. The catalogue includes all current content automatically, so adding a future registered block item does not depend on remembering another Creative-tab entry.

## First five minutes

Find a river or swamp in newly generated terrain. Look for tall green reeds with brown seed heads. Harvest them or craft **two reed beds from two sugar cane and one seagrass**, using a shapeless recipe.

Plant reeds in one-block-deep source water over a suitable substrate, or on a moist bank touching water. Leave a clear channel and an open fishing pool. Cast **3–6 blocks from a reed bed** so the float receives the local bonus while its surrounding 5×5 water area remains clear for vanilla treasure eligibility.

Use `/riversandroots` to inspect your current chunk. A newly visited area is assessed over a few seconds; a queue of neighbouring chunks can take longer. Planting or removing reeds requests a fresh assessment. Other environmental changes are picked up during periodic reassessment, normally around a minute at 20 TPS.

Herons prefer shallows and vegetated waterways. They scan the water regularly, and a recently observed live fish allows a scan to lead into a beak strike. A strike is a useful fish-activity cue; it is not a guarantee about the next fishing loot roll.

For the new live camera, table recipes and restoration challenges, read `docs/RIVER_SURVEY_GUIDE.txt`. The earlier wildlife and building systems are described in `docs/LIVING_WETLANDS_GUIDE.txt`. Craft a **Field Journal** from a book, feather and reed bed, and a **Survey Staff** from an amethyst shard and two sticks. Use the staff for a quick habitat reading. Place a River Survey Table beside water for a live overhead view and localized challenges.

## The heron

- An original grey heron model and texture: white head and neck with a black eye stripe and nape plumes, grey wings with dark flight feathers, a yellow dagger bill and long articulated legs.
- Passive behaviour; 10 health; slow walking with articulated thigh and hock flexion, raised swing feet and a hold-and-advance head/neck cycle. The bill stays level through the walking bob.
- Normal pathfinding filters intermediate nodes as well as destinations. The bird stays in one-block shallows or on banks next to water and avoids cutting inland corners.
- A displaced bird tries to return to suitable habitat. Deep-water rescue floating is separate from normal wading.
- Idle, scanning, striking, recovery, preening, wing-stretching, feather-shaking, curious head-cocking and bill-wiping give the bird a visible activity repertoire. Gestures also work inland without nearby fish, and later routine orders vary between individuals.
- Action times are synchronized to clients, and individual idle timing keeps groups from moving in unison.
- A regular routine alternates shoreline walks, scanning, and grooming. Several reachable destinations are considered, and a scan waits for an active walk to finish.
- The heron can look towards nearby players.
- The scan lasts about 2.8 seconds, strike 0.7 seconds, and recovery 1.2 seconds at 20 TPS.
- Beak strikes require recently observed live fish nearby and produce a quiet splash. The display does not remove fish or create item drops.
- Naturally spawns in rivers, swamps, and mangrove swamps. Thriving areas are preferred; Sparse habitat suppresses normal natural spawning.
- Thriving freshwater habitat can gain occasional additional herons where fish are present. Local population caps apply.
- A Heron Spawn Egg is available in Creative's Spawn Eggs tab. Commands: `/give @s riversandroots:heron_spawn_egg` or `/summon riversandroots:heron`.
- **White-tailed eagles** keep crowded rivers in check: see below.

### Flight, daily routines and families

Herons take off, flap and glide on short checked routes, then settle onto a safe shallow or bank. Takeoff has a brief planted crouch followed by three rapid power strokes over its one-second launch phase, stronger upward movement, delayed leg tuck and a smooth transition to cruising. A Survival player's close approach can startle them. Sneaking reduces the startle distance to 1.75 blocks; the full Riverkeeper set's Quiet Approach allows closer observation while crouching. Ordinary wandering still follows the shoreline. Flights use real collision-aware movement, remain within loaded terrain, and fall back safely when a route is obstructed.

The daily routine favors fishing near dawn and dusk, occasional one-legged rests around midday, and sleep at night. During rain or thunder a bird looks for a reachable sheltered bank. If no suitable shelter is reachable, it briefly huddles before ordinary river movement and later shelter attempts can resume. A successfully sheltered bird stays under cover with subtle breathing and head movement. Existing scanning, striking, preening, stretching and shaking remain part of the repertoire.

Taking damage immediately wakes a sleeping bird and starts its escape response. An initially blocked flight retries promptly. Unsupported deep water is not a sleeping spot: the bird uses gentle buoyancy while finding a bank or making a real animated flight to safety. This removes the repeated folded-wing jumps at water/bank boundaries.

A fish is briefly visible in the beak after a successful ordinary fishing display. Parents with chicks can carry it home and lower their head to feed them. Ordinary river fishing is a cosmetic catch backed by nearby live fish activity: the real fish remains alive and no fish item is dropped. A fishery raid instead removes a real stored fish after the visible strike.

Craft and place a **Heron Nest** on a dry supported bank close to water. Feed two nearby adult herons **raw cod or raw salmon**. They build up the nest and lay two eggs if the site is usable and the local population allows it. Thriving habitat with live fish can also encourage natural nesting; automatic nest placement respects `mobGriefing`. Player-placed nests work with that rule disabled.

Eggs have visible incubation stages and require an attending parent. The default hatch time is **5 minutes of attended, loaded time**. Chicks remain near home and grow gradually over **10 minutes of loaded time**; parent feeding and feeding raw fish by hand accelerate growth. Adults wait three Minecraft days (an hour of loaded time) between clutches, and a newly grown chick waits two days before its first.

Heron numbers level off by themselves. A chunk holds at most **four** herons, chicks included, and any stretch of river (24 blocks around) holds at most `maxNearbyNestingHerons`, four by default. Nesting, hatching and natural spawning stop at that cap, and a clutch is sized to the room left. When a stretch is over the cap, the birds that arrived last move on along the river to a stretch with room, or fly away if there is none; out of a player's sight they simply go. Named, leashed and spawn-egg herons, chicks, and parents with eggs or chicks never move on. A spawn egg still works on a full stretch while a stretch with room lies along the water, because a bird can move on to it. Breaking a nest drops the empty nest, without copying its eggs.

### White-tailed eagles

Where herons crowd a river, a **white-tailed eagle** may come and stay. It circles high over its stretch of river on flat, broad wings, sits on the tallest tree nearby, and calls with a run of yelps. Eagles arrive by day at rivers with herons, more readily where a stretch is at its heron cap, and never within 96 blocks of another eagle.

An eagle hunts **only the surplus herons**: the birds above `maxNearbyNestingHerons` on a stretch, which would otherwise move on by themselves. It watches from above, stoops with wings swept back and talons forward, and kills its bird outright in a burst of feathers, leaving a feather or two. It then lands on the nearest dry bank to feed, and rests for two to three loaded minutes before it hunts again. It never takes a heron the river has room for, nor a named, leashed or spawn-egg heron, a chick, or a parent with eggs or chicks. Hurt it and it flies off, then comes back to its river. Eagles don't despawn and never take fall damage. Turn new arrivals off with `whiteTailedEaglesEnabled`; the White-tailed Eagle Spawn Egg works either way.

These birds remain wild, with no tame-owner or sitting commands.

## Beavers and their habitats

After each of the first four successful five-second gnaws, a beaver carries a **0.8-block small log** to its shared **Stockpile**. The fifth gnaw actually fells the tree and produces the **full-size, two-block log**, dragged behind it at an angle. Each trip ends with a one-second deposit; only delivered timber can fund construction. The carried model clears after deposit and building does not leave a phantom branch in the mouth. Pending loads survive damage and save/reload.

Construction uses a separate **eight-unit bundle carried by each beaver**. A worker visits the stockpile and visibly collects only the timber needed for queued work. Building spends its carried bundle rather than remotely deducting from the pile. Both the bundle and the shared stockpile retain their individual saved counts; raw hauled logs remain a separate load.

A colony first chooses an empty timber staging stockpile outside its works, then clears every safe tree inside the area enclosed by the planned dam, lodge and retaining walls, including dry interior islands and trees above low works. The bounded saved outline also includes required construction-canopy intersections. Each tree follows the normal gnawing, felling and hauling cycle before structural building starts. Trees outside the enclosure remain intact, and protected or unloaded required trees pause work. Stockpiles use the supplied two-block timber geometry and show **Empty, Low, Stocked and Overflowing** tiers. Right-click to inspect the shared supply; craft one from three logs and four sticks. Collected filled piles retain their contents when placed again. Engineering mud uses official vanilla mud with real skewed logs protruding through opposite faces. Mud is restricted to original water columns at most two blocks deep and within two orthogonal blocks of an original dry bank; deeper or farther support uses solid dam blocks.

All eight supported woods now retain their exact vanilla bark and end-grain textures around progressively deeper, physical cuts. The four stages recess by 1.5, 3, 4.5 and 6 model pixels on each side. Selection and collision follow the cut geometry on vertical and horizontal logs, and Creative icons show the correct stage.

Each eligible trunk block has **four saved gnaw stages**. Its fifth completed gnaw makes the connected tree topple over in a short animation and drop its ordinary wood. A second-block cut leaves a root stump. The fall preserves neighbouring trees, recorded structures and player-placed decorative leaves; exceptionally large or protected trees remain standing. Read `docs/BEAVER_TIMBER_GUIDE.md` for the complete cycle.

Beavers are amphibious wildlife found around rivers and swamps. They swim, groom, gnaw, carry branches and visibly work on their habitat. They remain active by day, take occasional daytime rests and retreat to an available lodge when hurt. Their original model and texture have a broad paddle tail, visible teeth and articulated paws; `art/beaver.bbmodel` is editable in Blockbench.

Earn a **Beaver Forage Bundle** through restoration and place it on a dry supported bank within twelve blocks of freshwater. The local connected river must have condition **60/100 or better** by default; trees are helpful but no longer a separate requirement. After about a minute of loaded time it can attract a small colony. Right-click the bundle for its status. The consumed bundle cannot keep spawning colonies, and local population limits apply.

Colonies plan dams and lodges, then carry out nearby work using physical movement. Their pools can raise water by up to **two blocks** within a **48-block radius**. New dams bend toward their banks, spread into lower timber toes and have uneven additional crest courses. Retaining walls follow varied shore margins and broad, stepped shoulders. The required water-retaining height stays continuous, and the framed submerged passage remains clear through the full dam thickness.

Two-block-high managed walls can receive occasional paired **Beaver Access Ramps**, with quarter-block treads, official mud and the supplied full-size cross timbers. Automatic ramps need dry supported ground and clear headroom, remain outside the pool, and leave retaining faces intact. A genuinely blocked worker can request a small repair during construction. It uses its carried construction supply; a trapped log hauler may use one unit of its own pending log for an approved escape ramp. No remote stockpile deduction is needed. The ramp is also available in Creative and craftable from two mud blocks and one log, yielding two ramps.

The lodge keeps the supplied exterior and all original logs. Its mud lining follows the underside of that full stick mound, with an open entrance and a vaulted chamber. A **3×3 footprint with an upper roof layer** supplies local collision blocks for the full structure; the old vertical walls at the centre block are removed. Place one lodge item in a clear footprint; its parts assemble together. Breaking the structure yields one lodge, not a drop per part. Existing obstructed lodges retain their legacy room until they can safely expand. Injured workers align with the entrance before going inside.

One- and two-block-rise profiles are considered before the fallback around useful existing water. The colony finishes the retaining work before adding real source water from the bottom upward. Containment checks are spread over bounded server ticks and repeated before each new layer. Missing retaining chunks pause filling; a changed or protected lower cell pauses the exact pending position instead of leaving a gap and proceeding above it. Filling resumes once the obstruction is cleared and the terrain is available. Removing a retaining face or dismantling the dam withdraws the colony's added water while preserving original river water and later player changes. The pool never rises above its approved surface or more than two blocks above the original river anchor.

A bank no longer needs a finished lodge platform and approach before settlement. Where natural terrain allows a bounded adaptation, beavers can pack a supported mud pad, cut small obstacles in soft soil and grade a short stepped route. Those jobs are saved in the real construction queue and performed by workers. The plan still needs a contained pool, stable support and space clear of protected construction; it cannot make every river bank suitable.

**After a player successfully places a block within 64 horizontal blocks of a beaver habitat**, the game warns: “Beaver habitat: blocks placed here may be damaged or destroyed by beaver activity.” The action-bar cooldown is ten seconds per player and habitat at normal tick rate, with a chat copy on that player's first warning for the habitat during the loaded world/server session. A remaining lodge or colony can keep the warning active after the dam is removed. Beaver construction does not trigger this player warning. Survey tables are exempt from the placement ledger and warning, including old table placements; the actual table remains protected. Blocks with blast resistance of 6 or higher, including cobblestone and obsidian, are also protected from all beaver changes.

Beavers prefer natural materials and detours. Placed structural logs, containers, machinery and recognisable constructed areas are protected from normal gathering and construction. Restored soil and player-grown trees can be used away from recognised buildings; workers can collect river driftwood if no usable tree is reachable. After repeated failed routes they can clear at most two eligible log/fence obstructions essential to lodge or work access, subject to additional protection checks. Autonomous work respects `mobGriefing`, spawn protection, the world border and the mod's protection callback.

Gnawing leaves a visibly partly stripped lower trunk. Right-click a fresh mark for one **Beaver Tooth Fragment**. Four fragments craft one **Beaver Tooth**; the tooth is used in the Sustainable Fishery recipe. The fifth successful gnaw fells an eligible tree. Breaking a marked log returns its ordinary stripped wood and cannot reset the fragment reward.

The live survey shows nearby colonies' planned pool edges in blue and dam/lodge sites in amber. The **Beavers** tab (labelled **Sites** on a compact screen) assesses up to 64 / 80 / 88 / 96 alternative banks for Small / Medium / Large / Huge selected reaches, prioritising loaded terrain and keeping the best eight results visible. It can finish early after finding four suitable alternatives. Select a result to focus its exact dry forage-bundle placement and preview the structures and earthworks. Green sites can be **Suitable after earthworks**; the card reports the planned mud shaping, vegetation clearing and excavation. Amber shows river condition below the attraction target; red reports a rejection; grey needs exploration. These are sampled alternatives, and nearby recommendations can change after a colony settles. See `docs/BEAVER_SITE_SURVEY.md` and `docs/BEAVER_GUIDE.md`.

## Natural river generation

New Overworld river chunks retain vanilla's large river network while gaining varied channel widths, gravel bars, shallow riffles, deeper water and connected wetland edges. Woodland, meadow, wetland, rocky, dry and frozen settings use habitat targets suited to their surroundings. Coherent stretches begin in different physical conditions, from rich natural habitat to sparse, shallow or poorly vegetated channels. No ruins or artificial walls are generated to manufacture degradation.

The nominal condition distribution is 25% excellent, 45% mixed, 25% poor and 5% severe. This guides actual generation; the live quality score is calculated from the resulting water, plants, banks and cover. A generated label never awards a permanent score bonus. Existing chunks are not reshaped. See `docs/WORLD_GENERATION.md` for the implemented terrain rules and compatibility scope.

## Reed beds

Reed beds are two-block plants. Only the lower half can be waterlogged. Suitable substrates are defined by the `riversandroots:reed_substrates` block tag and include soil, sand, gravel, clay, and mud.

Living entities can move through them and receive **Slowness I** briefly; the effect is refreshed while crossing. Wearing Riverkeeper Trousers prevents this Reed Bed slowdown. Ordinary boats and chest boats encounter solid collision. A boat cannot simply force its way through a continuous reed barrier.

Breaking either half removes the plant and drops one reed-bed item in Survival. Breaking waterlogged reeds preserves the original water. Removing their only water with a bucket makes the unsupported plant wither. Removing the substrate also destroys the plant. Reeds on a bank recheck diagonal water contact during random ticks.

Reeds appear in Creative's Natural Blocks tab and can be composted. Natural patches generate in new river, swamp, and mangrove-swamp terrain. Existing terrain is not retroactively changed: craft or plant reeds in explored areas.

## Wetland plants and reed crafts

**Rushes** and **Marsh Iris** grow in suitable shallow source water or on moist banks. They count as habitat vegetation, can be composted, and produce an extra plant when bone-mealed. Harvesting preserves contained water. They generate in new river, swamp and mangrove-swamp terrain; recipes let you plant them in existing areas.

Reed beds can be woven into **Thatch**, **Thatch Stairs**, **Thatch Slabs**, **Woven Reed Mats**, **Wicker Baskets** and **Heron Nests**. A wicker basket is working **nine-slot storage** with a comparator signal. It drops its contents when broken. The **River Steward Plaque** is earned by completing a restoration project.

| Craft | Ingredients | Result |
| --- | --- | --- |
| Rushes | Sugar cane + seagrass, shapeless | 2 rushes |
| Marsh iris | Blue orchid + seagrass, shapeless | 2 marsh iris |
| Thatch | 4 reed beds in a square | 2 thatch |
| Thatch stairs | 6 thatch in a stair pattern | 4 stairs |
| Thatch slabs | 3 thatch in a row | 6 slabs |
| Woven reed mat | 2 reed beds in a row | 3 mats |
| Wicker basket | 8 reed beds around an empty center | 1 basket |
| Heron nest | `RRR / RSR / S S`, R = reed bed, S = stick | 1 nest |
| Field journal | Book + feather + reed bed, shapeless | 1 journal |
| Survey staff | Amethyst shard above two diagonal sticks | 1 staff |

## Live river survey and tracked fieldwork

Craft a **River Survey Table** and place it on a bank within **12 blocks of exposed freshwater**. Its original wooden/reed model has a blue-green survey sheet and compass detail. It follows connected water, including suitable branches, water-level changes and low bridges, while excluding disconnected ponds and oceans.

**Right-click the table to lift your actual Minecraft camera above the reach.** The view starts straight down over the live terrain, water, mobs and builds. Your character stays at the table. The selected river has a cyan outline; each challenge highlights its real work sites. The temporary view restores the original camera, perspective and HUD when closed.

The **Fish** tab reads the actual discovered patches from loaded sustainable fisheries bound to this table. A linked Scanner Canopy supplies the map. Select a patch card or use the focus control to inspect its gold water footprint, score, coordinates and catch multiplier. Patch information refreshes every two seconds while the table view is open; **Refresh** asks for the latest existing patch data without starting another terrain survey.

Select an improvement and click **Track**. After **Close & work** or Escape, its world highlights remain visible in the normal camera. A compact **top-right fieldwork panel** uses the same dark green, parchment and gold styling as the table and shows the task, current/required totals, a short instruction, nearest target coordinates/distance and update status. The server rechecks loaded task sites as you work and sends changes to both this panel and the table. Correct placements and other habitat changes update the count and completion state without requiring you to reopen the survey. Verified local tasks award 5 Marks automatically; the whole-reach Living River goal awards 10 after a fresh connected-river assessment. Quality-uplift credit remains separate. Paid contributions cannot be earned again by removing/replacing blocks or moving/overlapping tables. Press **J** to stop tracking; the key can be changed in Minecraft Controls. One task is tracked at a time.

### Woodland restoration (greybox)

The same table can also survey and restore **woodland**. The **Ecosystem** button at the top of the sidebar switches the table between River and Woodland; each keeps its own size, plan and survey. A new table starts on River when freshwater lies within 12 blocks, otherwise on Woodland when tree canopy does. The woodland survey follows connected canopy outwards in whole chunks and scores canopy and glades, understorey, field and ground layers, tree mix, dead wood, old trees and soft edges against the wood's own form (broadleaf, conifer, wet woodland or wood pasture). Its tasks ask for dead wood, clearings, shrubs, more kinds of tree, softer edges and bankside trees. Tasks pay the same 5 and 10 Marks as river tasks; quality uplift pays 1 Mark per 150 cell-points. One wallet serves both, a column is never paid by both ecosystems, and new woodland on open grassland never pays by area. Woodland has no new creatures, models or textures yet. See [the woodland guide](docs/WOODLAND_RESTORATION.md).

### Camera controls

| Control | Action |
| --- | --- |
| WASD / arrow keys; left/middle drag | Pan; A/D move screen-left/right and dragging grabs the terrain |
| Q / E; right drag | Rotate; right-drag vertically also tilts |
| Wheel over the world; + / − | Zoom |
| T | Toggle straight-down and optional tilted views |
| H / Home | Reframe the reachable overview |
| Select a challenge; F | Focus its marked sites and cycle targets |
| Wheel over the panel | Scroll tasks and complete instructions |
| Track / Untrack; J | Keep one task visible during fieldwork, or clear it |
| R / Refresh | Request a new assessment |
| Escape / Close & work | Return to normal play; keep the tracked task |

A/D and mouse movement are corrected against Minecraft's actual camera orientation at multiple rotations and tilt angles. The camera changes neither player position nor game mode. The world keeps running, and damage, displacement, loss of the table or disconnect safely ends the camera view.

### Four restoration sizes

The **Size** selector offers these maximum connected-water distances from the saved river anchor:

| Tier | Water-path range | Maximum generated tasks | Final quality target |
| --- | ---: | ---: | ---: |
| Small | 50 blocks | 5 | 70/100 |
| Medium | 100 blocks | 8 | 73/100 |
| Large | 175 blocks | 12 | 76/100 |
| Huge | 300 blocks | 16 | 79/100 |

Water-path distance follows bends and branches, inside the same horizontal radius. Changing size keeps the river anchor, cancels the former work plan and chooses new tasks after a survey. Existing physical improvements count toward the new plan. Old tracked markers clear when the plan changes.

Whole-reach quality-uplift and plaque claims require a measured reach. Minimum surveyed path lengths are **20 / 70 / 130 / 230** water steps, and minimum connected-water counts are **40 / 160 / 350 / 700**, respectively. Selecting Huge over a tiny pond does not qualify it for a Huge project. Larger restored areas can earn more Marks because more real water habitat improves; selecting a larger radius alone earns nothing.

A large project can extend beyond currently loaded terrain. Select and track **Survey this reach**, close the view and walk along its frontier markers. The table retains server-observed water and bank evidence while new terrain is explored. A temporary expiring ticket keeps only the table's own chunk available during nearby tracked fieldwork; the scanner does not load the entire region. Clear tracking, disconnect or leave the chosen range plus a 64-block margin to release that ticket. Current observations replace retained ones whenever their terrain is loaded.

The camera still uses Minecraft's normal terrain delivery, mesh distance and fog. Home and zoom use a useful height for the current render distance, and the view explains when the complete reach cannot fit. Pan/focus to inspect sites or increase the normal client/server distances for a wider view. Selecting 300 blocks does not itself force distant terrain to appear.

### Challenges chosen for this river

Plans are generated from physical deficiencies in spatially distributed patches, with more patches and larger local requirements for bigger projects. Healthy natural features are retained, so the table can choose fewer tasks than its tier's maximum.

| Observed condition | Possible challenge |
| --- | --- |
| Obstructed water or heavy built barriers | Give the river room |
| Bare margins or too few planting groups | Reconnect planted margins; mix bank planting |
| Missing aquatic plants | Bring back aquatic planting |
| No flowers along suitable banks | Create a flowering bank |
| Too little shallow habitat in deep water | Shape a shallow riffle over gravel |
| Shallow water without refuge pockets | Make a cool two- or three-block-deep refuge |
| Narrow, exposed water with suitable bank space | Reconnect a side pool |
| Too little woody cover | Add woody shelter |
| Missing leafy cover beside exposed water | Restore patches of leafy shade |
| Whole-reach condition | Meet the tier's quality target |

Targets and quantities stay fixed after the plan is created. Close the view and alter the marked terrain or planting; tracked local progress updates while you work. Removing habitat can make a completed task incomplete again. **Shape a shallow riffle** counts suitable water columns: each needs exactly one water block over Riffle Gravel or natural gravel. An 8-column task therefore needs eight qualifying marked columns; adding eight gravel items to a deep or misplaced stack does not meet that habitat condition. Beaver engineering can supply real improvements measured by the same checks; a beaver encounter is not required to finish a plan.

### Useful rewards

| Reward | Price | Function |
| --- | ---: | --- |
| Riverkeeper Hood | 10 Marks | Longer underwater breathing |
| Riverkeeper Trousers | 12 Marks | Protection from reed-bed Slowness |
| Riverkeeper Coat | 16 Marks | Crouch to brace against water currents |
| Marsh Waders | 20 Marks | Native Depth Strider III for underwater travel |
| Riverbed Spade | 12 Marks | Diamond-speed shovel; removes the ordinary held-tool underwater mining penalty |
| Beaver Forage Bundle | 4 Marks | Attracts a small colony to suitable freshwater habitat |

Wear the hood, coat, trousers and waders together to gain **Quiet Approach** while crouching: herons and beavers tolerate close observation. Attacking suppresses the effect for five seconds at normal tick rate, and hurting a creature still causes its normal response. Clothing uses vanilla leather armor rendering, dyed marsh green. Its original inventory icons and gameplay attributes are included.

The sidebar separates your Mark balance, earned task awards and pending quality-uplift credit. Each freshly verified local task pays 5 Marks automatically; Living River pays 10. The **Bonus +N** button requests a fresh assessment for additional quality-uplift credit; task awards do not require that button or a change in the overall score. Spend them in the **Rewards** tab. The first ten earned Marks also grant a forage bundle, followed by another for each eighty earned.

Credit uses positive absolute quality uplift multiplied by the measured water footprint. Poor-to-good restoration therefore earns more than a small improvement to an already excellent reach of the same size. Original generated quality and the first accepted live observation protect the starting baseline. Persistent spatial records prevent a moved table, resized project or damage-and-repair loop from paying for the same improvement twice. Completing the plan grants the site's River Steward Plaque separately. See `docs/RESTORATION_REWARDS.md` for the exact formula and migration behavior.

Reed Planter and Watershed Staff area planting is disabled. Their registry entries remain only to migrate existing items into Marks when brought to a table. The ordinary craftable **Survey Staff** remains available for habitat readings.

Unknown terrain and explicit scan-capacity truncation prevent claims. Retained field observations must be recent at the start of a scan: a five-minute fieldwork window, plus the time spent running that accepted scan. Revisit older sections before claiming. Evidence is rebuilt after a world reload, while the chosen tier and fixed plan remain saved.

Survey work is spread through a shared per-world tick budget, including retained-evidence indexing, water traversal, bank work and result assembly. Default refresh is 200 ticks (10 seconds at 20 TPS); larger/queued projects take longer. Water caps are 8,192 / 24,576 / 49,152 / 98,304 columns. Reaching a capacity cap is reported explicitly and prevents whole-reach uplift or plaque claims. A previously saved local task can still earn its first payment through the independent loaded field check.

### Table and habitat recipes

| Craft | Ingredients | Result |
| --- | --- | --- |
| River Survey Table | `RCR / PBP / S S`: R = reed bed, C = compass, P = oak planks, B = book, S = stick | 1 table |
| Riffle Gravel | 3 gravel + 1 cobblestone, shapeless | 4 stable riverbed blocks |
| Brushwood Bundle | `SSS / RRR / SSS`: S = stick, R = reed bed | 3 bundles |

Riffle Gravel remains in place underwater and supports wetland planting. Brushwood is low, passable and waterloggable. The table is in Functional Blocks, habitat materials in Natural Blocks, tools in Tools & Utilities, and enchanted Marsh Waders in Combat.

## Habitat appearance and field notes

Nearby **Thriving** water has clear-water and insect-like motes; **Sparse** water has occasional murky/algal flecks; **Normal** water has quieter bubble activity. These small effects follow the existing cached watershed assessment.

The **Survey Staff** retains quick chunk habitat readings and advice. Sneak-use it to open a nearby River Survey Table. The **Field Journal** retains its 12 discoveries, recent surveys and saved completed-site count, and explains how to use the new table. Notes belong to the player in the world, so replacing a lost book does not erase them.

The table's connected-reach quality score adds local depth, diversity and cover evidence to the new challenge system. The existing chunk-based watershed still controls fishing bonuses and wildlife opportunities. Both respond to physical habitat, with different survey footprints.

## Fishing rewards

Bonuses are measured from the **bobber**, not from the player. By default, a valid lower reed within **six blocks horizontally** and a small vertical range gives **+1 local fishing luck**. More reeds do not stack this luck bonus.

The initial waiting time before a bite is adjusted once per fishing cycle:

| Habitat | No nearby reed | Nearby reed |
| --- | ---: | ---: |
| Normal | 100% of vanilla wait | 88% |
| Thriving | 92% | 80% |
| Sparse | 118% | 106% |

For example, an initially sampled 20-second wait becomes 16 seconds in Thriving habitat near reeds, before any later weather-driven vanilla countdown behaviour. The player's bite reaction window is unchanged.

The mod augments the fishing loot context and leaves vanilla loot tables, rod enchantments, and open-water treasure requirements intact. Above-water reed stems can obstruct the open-water area if you cast too close. Leave at least a two-block clear margin around the bobber and cast 3–6 blocks from the reeds.

## The watershed

The server records one of three states per assessed chunk:

| State | Meaning | Effects |
| --- | --- | --- |
| **Thriving** | Enough open water, abundant local vegetation, relatively few constructed barriers | Faster fishing; favourable heron behaviour/spawning; occasional locally capped salmon and heron additions |
| **Normal** | Mixed or intermediate habitat conditions | Baseline fishing, with the separate nearby-reed bonus when applicable |
| **Sparse** | Bare or heavily enclosed water, or too little open water | Slower fishing and reduced heron natural spawning |

The system considers rivers, swamps, and suitable freshwater ponds/canals. Oceans, dry chunks, insufficiently observed areas, and unassessed chunks remain neutral. It is a gameplay habitat model, not a water-flow or pollution simulation.

### What it measures

Each scan samples a **32×32 area** centred on the chunk, including an eight-block fringe. A staggered checkerboard gives 512 sample columns and can detect straight one-block-wide canals. Only already loaded chunks are read. Water must also be present in the core chunk before it is classified.

At each water surface the scanner looks for exposed water, vegetation near the surface/bank, and constructed barriers in the channel margins. A bounded vertical search excludes ordinary cave water and distant canopy features. Constructed walls, fences, bricks, concrete, and similar materials count as barriers; bare natural stone does not automatically count as a wall.

Watershed and table reports now use the same form-aware ecological model: open water, planted margins, appropriate plant diversity, shallow and deeper habitat, woody cover and constructed barriers. They assess different footprints, so their displayed scores can differ. Rocky, dry and frozen rivers have suitable targets rather than being judged as missing a lush marsh. A small reed monoculture is useful restoration, but complete river quality also considers channel structure and other habitat.

Entering Thriving normally requires a score of at least 0.70, at least 35% open-water samples, and a barrier ratio below 25%. Leaving Thriving uses a lower score threshold (0.60). Sparse similarly uses different entry/exit thresholds to avoid rapid flicker. Very low open water or a very high barrier ratio can force Sparse. Filling the whole channel with reeds cannot make it Thriving.

### Performance and persistence

- Default budget: **12 sampled columns per server-world tick**.
- Default refresh interval: **1,200 ticks**, approximately 60 seconds at 20 TPS.
- Player discovery runs in small round-robin batches.
- Work queues are capped; duplicate requests coalesce.
- No extra chunk tickets, forced loading, or synchronous full-radius scans.
- States persist per dimension, with up to **8,192 records** by default.
- Wildlife additions are checked every 400 ticks, for one player per world per pulse, with local caps of 12 fish and 2 herons. These are occasional opportunities, not guaranteed spawns.

## Commands

| Command | Purpose | Permission |
| --- | --- | --- |
| `/riversandroots` | Show current chunk habitat and sample counts | Any player |
| `/riversandroots watershed inspect` | Same inspection report | Any player |
| `/riversandroots journal` | Open your field journal | Any player |
| `/riversandroots survey` | Survey the current chunk | Any player |
| `/riversandroots restoration start` | Open a nearby River Survey Table, or explain how to craft one | Any player |
| `/riversandroots restoration status` | Open a nearby River Survey Table | Any player |
| `/riversandroots restoration abandon` | Clear a legacy 1.3 timed-project record; table goals remain with their block | Any player |
| `/riversandroots watershed rescan` | Queue a fresh scan of the current chunk and loaded neighbours | Operator level 2 / cheats |
| `/give @s riversandroots:reed_bed 32` | Obtain reeds for a Creative test | Cheats/operator |
| `/give @s riversandroots:heron_spawn_egg` | Obtain the spawn egg | Cheats/operator |

Scans are queued, not instantaneous. Run inspect again after the queued work has had time to finish. The command reports state, score, sampled water/open/vegetated/barrier counts, and loaded coverage.

## Configuration and customization

On first launch, `config/riversandroots.json` is created. Settings are server-authoritative; restart the world/server after changing them. Invalid/extreme values are clamped.

Common options are `reedFishingRadius`, `reedFishingLuckBonus`, `reedCatchRateBonus`, `thrivingCatchRateBonus`, `sparseCatchRatePenalty`, `watershedColumnsPerTick`, `watershedRescanIntervalTicks`, `thrivingWildlifeEnabled`, `maxNearbyFish`, and `maxNearbyHerons`.

Wildlife options include `heronFlightEnabled`, `heronNestingEnabled`, `heronEggHatchTicks` (6000), `heronChickGrowthTicks` (12000), `maxNearbyNestingHerons` (default 4, from 2 to 16: the most herons on a 24-block stretch of river, besides four per chunk; lower it for fewer herons), `whiteTailedEaglesEnabled` (default true: eagles come to crowded rivers and take the surplus herons) and `habitatParticlesEnabled`. Table options are `restorationRange` (initial tier; 50, 100, 175 or 300), `restorationColumnsPerTick` (128; shared across each world) and `restorationRescanTicks` (200). The old `restorationHoldTicks` setting no longer drives challenges. Times are in game ticks; 20 ticks are approximately one second at normal speed. New settings use their defaults when absent from an existing config. See `docs/riversandroots.example.json`.

Data packs can extend `riversandroots:watershed_vegetation`, `riversandroots:watershed_barriers`, and `riversandroots:reed_substrates` for other mods' blocks.

## Source and editable model

The source project contains common/server logic, separate client rendering, textures, data resources, a Gradle wrapper, policy tests, and real Minecraft GameTests.

`art/heron.bbmodel` is the editable **Blockbench Modded Entity** project. It includes the texture, organized bones, and reference animation clips, including the curious watch and bill-wiping gestures. Existing preview images are labelled by the release that generated them. Version 1.26.0 adds code-built transport hull, hub, landing-attachment and tiered module models through `art/transport_network_assets.py`. The [transport model preview](art/transport_network/model-geometry-preview.png) shows the actual cuboid geometry at simplified material colours and equal boat scales; it is not an in-game screenshot. Version 1.28 updates the landing through `art/river_delivery_assets.py --landing-only`; [the orientation review](art/landing_orientation/orientation-preview.png) compares its old/new geometry and marked river side. Model/resource checks and any graphical testing actually performed are described in `VALIDATION.md`.

`art/beaver.bbmodel` contains the original beaver geometry and embedded texture. `art/beaver_assets.py` regenerates the matching Java mesh, beaver block/item artwork and software model preview. The beaver model's swimming, walking, carrying, gnawing, grooming, resting, hauling, dragging and depositing poses are driven by synchronized entity states. Its maintained animation source is `art/beaver_model.java.template`; `art/gnawed_log_models.py` regenerates every physical gnaw stage and all Creative item parents, referencing the original vanilla textures. `art/gnawed_log_stage4.py` remains a compatibility entry point to that generator.

The model uses built-in Minecraft rendering and code-driven animation. `HeronAnimation.java` calculates poses, and `HeronEntityModel.java` applies them to the rendered bird. Blockbench animation clips are editable references generated from the same curves. The heron's shape is edited in Blockbench in `art/heron.bbmodel`; `art/heron_design.py` reads it and paints the heron's original texture, writing `art/heron-geometry.json` and `art/heron-texture.png`.

`art/generate_heron.py` regenerates the Blockbench project, Java geometry and pose calculator, and textured previews from that design and the animation definitions. Run `python3 art/heron_design.py` first after changing the model. Art regeneration requires Python, Pillow, and NumPy; those are development tools, not Minecraft runtime dependencies. Re-running the generator overwrites its outputs, so preserve any manual edits first.

### Build

Install a **JDK 21**, open a terminal in the source project, then run:

```text
Windows:  gradlew.bat build
macOS/Linux:  ./gradlew build
```

The remapped mod is written to `build/libs/rivers-and-roots-1.29.0.jar`. Use this jar for installation; the `-sources.jar` is for reading code.

The build runs habitat, restoration, daily-schedule and animation policy tests, plus Minecraft server GameTests covering the actual blocks, entities, persistence and project rewards. To run just the gameplay suite use `./gradlew runGameTest`; set `RR_CALIBRATION=1` as well to run the slow river-reach measurements behind woodland's Mark rate (several minutes). Java sources are formatted with palantir-java-format: run `./gradlew spotlessApply` before committing, because `build` fails on unformatted code. GitHub Actions runs the full build, including every GameTest, on each push and pull request. Development launch commands are `./gradlew runClient` and `./gradlew runServer`. A normal development server has Minecraft's usual EULA requirement.

## Validation and limitations

See `VALIDATION.md` for the checks completed for this release and their practical limits. Compatibility with other mods and longer-term balance still benefit from playtesting in a separate world.

## License

Original Rivers and Roots code and original assets, including the grey heron model and texture: MIT. Audio recordings are CC0 1.0 or CC BY 4.0 (see `AUDIO_CREDITS.txt`), and other separately licensed material is listed in `THIRD_PARTY_NOTICES.txt`.
