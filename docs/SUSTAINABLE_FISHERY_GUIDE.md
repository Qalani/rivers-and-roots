# Riverfront fisheries and live fieldwork — Rivers and Roots 1.26.0

The Sustainable Fishery has one main building and a real working crew. Its physical landing, docks, scanner canopy and catch store determine what it can do. Old tier II–IV block IDs remain readable so existing buildings and their inventories survive, but those IDs provide no extra production and use the same model as the current core. The old tier recipes and Creative entries are removed; harvesting an old building returns the current core.

## Build from the bank into the water

Place the main building on a dry supported riverbank, facing the water. Its launch/front side is the side facing you when you place it. Keep a River Survey Table within 16 horizontal blocks and survey the same connected reach.

| Block | Position | Maximum | Effect |
| --- | --- | --- | --- |
| Fishery Landing | One block in front of the core and one block lower, in water | 1 | Required central bank connection and first skiff berth |
| Fishery Dock | Beside the landing, at its height, extending one or two blocks to either side | 4, two each side | One additional berth for a separately crafted and crewed skiff |
| Fishery Scanner Canopy | Directly above the core | 1 | Finds several habitat-based fishing patches, directs skiffs there and grants a patch catch bonus; protects stored catches from heron raids |
| Fishery Catch Store | Immediately behind the core, at the core's height | 1 | Adds 27 storage slots, receives catches automatically and supports hoppers |

To place the landing at the right level, aim at the waterside face of the bank block **supporting** the fishery. The landing occupies the water cell in front of that support block. Its deck and mooring posts protrude above the water, and its rear step meets the building's floor. Use sneak-place when attaching upgrades to an inventory block.

The landing and all functioning dock extensions must be waterlogged. Place them into water; a bucket can also fill an existing dry module. Dry modules remain decorative. Leave the water cell immediately in front of every berth clear for its skiff. An outer dock needs the inner dock. Removing the landing disconnects the entire fleet; removing or relocating a berth invalidates its unfinished trip. Stored fish and earned fractional catches remain intact.

The complete dock row is five blocks wide: central landing plus two extensions to each side. It sits in front of and below the bank building. The catch store remains on the bank behind the building. Boats float in the next row of open water in front of their own berths.

## Crafting recipes

Each recipe makes one block in a 3×3 crafting table. Read each cell below from left to right. Logs and planks use the normal Minecraft tags, so any matching wood works.

| Upgrade | Top row | Middle row | Bottom row |
| --- | --- | --- | --- |
| **Fishery Dock** | String · Copper ingot · String | Log · Beaver tooth · Log | Plank · Plank · Plank |
| **Fishery Landing** | Copper ingot · String · Copper ingot | Log · Fishery Dock · Log | Plank · Plank · Plank |
| **Fishery Scanner Canopy** | Thatch · Thatch · Thatch | Copper ingot · Amethyst shard · Copper ingot | Log · Spyglass · Log |
| **Fishery Catch Store** | Reed Bed · Copper ingot · Reed Bed | Log · Barrel · Log | Plank · Plank · Plank |

Craft a normal dock first, then use it in the landing recipe. The central landing is a distinct block; a normal dock in that position cannot substitute for it. The three existing module recipes are unchanged from 1.15. All current fishery blocks are in the mod's Creative tab. Their recipes unlock after obtaining a fishery or dock, including an old saved fishery item.

The main building's recipe is unchanged: top row Copper ingot · Beaver tooth · Copper ingot; middle row String · Barrel · String; bottom row Log · Reed Bed · Log.

## Supply the crew and boats

Craft a **Cogling** and use it on the fishery to hire its dockhand. Craft a **Fishing Skiff**, place it in open water directly in front of an empty berth, and use another Cogling on the hull to seat its operator. The fishery adopts that nearby crewed, empty, unassigned fishing boat. You can start with one working boat and fill the other berths later. Empty berths do not grant catch credit. New fisheries and docks do not create boats or workers automatically. The larger **Transport Skiff** is a separate hull for delivery routes; see [the transport guide](RIVER_DELIVERIES.md) for both recipes and its upgrade modules.

The same craft can work a delivery route instead; see `RIVER_DELIVERIES.md`. A boat already assigned to another owner is not adopted by proximity.

## Slow, varied skiff journeys

Boats cruise at **1.0–1.3 blocks per second** at normal 20 TPS, easing into movement and slowing further through bends. They follow curves with individual departure delays and 3–8-second pauses. Across open water a skiff rows a straight line rather than the route's block-by-block staircase: the fishery pulls each trip's route taut, checking every point against the hull's footprint, and rounds the bends. Turns are gradual, at most 8° a tick, and each boat spends about five seconds settling into its berth after returning. Paddle rotation follows actual distance travelled, so the wheels ease and pause with the boat.

Each trip gets new random decisions. Individual routes, timing and curves remain consistent across client updates and saves. The destination range still scales with the measured basin, from roughly five connected water steps up to a 200-step excursion in a sufficiently large reach. Across open water the taut road straightens out short detours; they never extended the destination range. Routes require loaded, connected, unobstructed water, and curved hull clearance is checked in narrow channels.

Long-distance journeys are deliberately leisurely and can last several minutes. Earned fish enter each boat's real cargo during its fishing phase, and can be inspected or collected there before it returns. A full cargo inventory pauses that boat's fishing until there is room. The dockhand can collect it into storage while other boats are still away; the next fleet trip waits for unloading. Per-hull saved route clocks pause for collisions, and saved catch receipts prevent duplicate awards after reloading. Unloaded time does not produce fish. The displayed status explains missing landings, blocked berths, survey problems and full storage.

When hulls meet, they bump apart on checked water. The operators fall over, get up and perform different annoyed gestures before continuing. Four reaction variants keep a pair from mirroring each other. Moored hulls rock without leaving their berth. Ordinary bumps do not damage boats or lose cargo. A rope joins each moored boat's stern cleat to its actual dock post, and cod/salmon occupy distinct visible tray positions.

## Open, repair and unload the real boats

Each skiff is a persistent entity with a physical hitbox, **20 health** and **nine cargo slots**. Right-click a boat to open its inventory. You can take its catch or store your own items; leave room for the next catch. The screen closes when the boat is out of reach. Sneak-right-click a damaged skiff with any plank to consume one plank and repair **four health**. Destroying a hull drops the items it actually contains.

Use a crafted Cogling on the fishery to hire its small clockwork **dockhand**. It matches the boats' little operators and has **12 health**. Once a skiff moors, the worker walks along the connected decking, lifts up to **16 fish**, carries them back to the fishery entrance and unloads. Larger loads need another collection walk. You can right-click a worker carrying fish to take that stack into your inventory; any amount that does not fit remains with the worker.

The catch moves from boat to worker to storage. Full core/store capacity leaves it in the worker's arms for another attempt. A broken or obstructed dock can stop the worker's route: restore the connected walkway, or retrieve the carried fish yourself. The next fishing trip waits until the boats and worker have finished unloading.

Crews notice nearby boats and exchange waves, hat-tips, nods, cheers, chats, mock arguments, shrugs and catch-showing gestures. The initiator and responder use independent variations. Short conversations can pause a trip, then release it automatically; collisions and damage interrupt social activity.

Between jobs, a dockhand at a fishery, Delivery Landing or Wagon Depot fidgets in character: shading its eyes, peering about, foot tapping, folded arms, yawns, stretches, a head scratch, humming, dozing at night, checking for rain, leaning back, kicking a pebble or twiddling its thumbs. Gestures only start after two seconds of standing idle and fade out as soon as work, a greeting or damage interrupts it.

On arrival at a boat, the dockhand and operator have one brief, randomly selected exchange. The operator then lifts the visible catch from its tray and hands it across. The actual inventory transfers at contact (36 ticks into a 64-tick handover), and the receiver settles it into its carrying pose. One continuous fish visual follows this delivery, while any other species stays in its separate tray position. Saved receipts prevent the same delivery from being removed twice after reload. Missing owners and interrupted handshakes release their movement hold.

If a skiff or dockhand is destroyed, craft and supply a replacement. The fishery never creates a free replacement; an unloaded entity is still treated as its existing saved crew member. Cancelling unfinished work sends surviving skiffs home along their checked water routes; they keep the relaxed movement and must have loaded, open water to return. Saves retain crew identities, positions, health and actual cargo.

Removing a berth releases its old skiff. A released skiff remains available for collection, reassignment or safe recovery; an empty crafted hull does not disappear on a timer. Sneak-use a wooden shovel on an empty, unassigned, settled hull to recover the hull, crew and pennant separately. Removing the main building preserves a loaded hull's cargo and safely retires its dockhand, dropping any carried catch and returning that worker's crew item with its saved identity. Killing a worker or destroying a hull does not grant a free replacement.

## Scanner patches and fish movement

The canopy estimates good fishing habitat from the connected river survey: depth variation, shallow/deep transitions, planted and woody banks, riffles, open water and barriers. It does not need a large number of fish entities at a spot. It chooses **up to six separated patches**, with fewer in small or constrained reaches, and distributes boats among reachable patches instead of sending the fleet to one location.

Fishing at a selected patch gives that boat a **1.25×–1.50× catch multiplier**, depending on the estimated habitat quality. The fleet uses the mean bonus of its assigned destinations. A destination outside any patch receives no bonus. Removing the canopy reduces future unearned fishing credit; fish already aboard remain earned; adding it mid-trip does not retroactively boost the current plan. The status readout shows the patch count and planned percentage bonus.

Nearby idle cod and salmon can receive a short ordinary swim route toward a local patch. Different fish choose among nearby patches. At most eight fish are nudged per scanner check and two per patch, with a shared cooldown and crowd limit. Busy, hurt or player-attended fish, and fish near a fishing bobber, keep their own behaviour. This does not spawn, teleport or consume fish entities, and does not draw the whole river into one school.

Open the bound River Survey Table's **Fish** tab to see these same patches. Gold water highlights and cards show habitat abundance, radius, catch multiplier and coordinates. Selecting a card focuses the overhead camera. Live patches refresh every two seconds while the view is open; **Refresh** reads the latest existing station data without another terrain scan. Only current patches from loaded linked fisheries are shown. Abundance is a habitat estimate, not a fish-mob count.

## Output and storage

The required landing supplies one berth; each connected side dock adds one, for a maximum of five. Building tiers no longer affect output. The basic amount licensed per completed fleet trip is:

`quality factor × measured reach scale × number of supplied working skiffs ÷ sharing fisheries`

The quality factor is 0.5 at quality 80, 0.75 at 90 and 1 at 100. Measured reach scales remain 1/2/3/4 for Small/Medium/Large/Huge. Selecting a large range without enough measured river does not qualify. The scanner applies the bounded mean patch bonus to that amount, and fractional catches carry forward until a whole fish is earned. The quality gate remains 80/100. Fisheries sharing surveyed water share its allowance.

Example: at quality 100, a Small reach with three supplied working skiffs licenses three fish per completed fleet trip before the scanner bonus. A 1.4× patch bonus makes this 4.2 fish worth of credit; four fish can be caught and the remaining 0.2 carries forward. Travel time varies, so this is a per-trip amount, not a fixed fish-per-minute promise.

The core and catch store each have 27 slots, in addition to each boat's nine cargo slots. Fish delivered by the dockhand transfer to an attached store automatically. Hoppers extract fish. Full storage pauses new work and any undeliverable catch stays with the worker or boat. Removing or breaking the store preserves/scatters its real inventory using normal block behaviour. The canopy retains covered-catch protection against heron raids.

## Live restoration progress

At the River Survey Table, select a task and click **Track**. Use **Close & work** or Escape to return to building. The top-right tracker and table now share fresh checks of the loaded task sites, so correctly placed blocks, planting and other local changes update progress while you work. Undoing a habitat improvement can reduce that progress again. **J** stops tracking.

For **Shape a shallow riffle**, each counted marked column must have **one water block directly above Riffle Gravel or natural gravel**. A goal of 8 means eight suitable water columns. Raise a deep bed until a single water block remains above the gravel, while keeping the channel connected. Gravel outside the task's marked work area or underneath deeper water does not yet satisfy that condition.

Local progress can update while the wider survey continues. The overall river-quality target and reward eligibility still require a complete, suitable connected-reach assessment. Explore unloaded portions when requested; tracking does not load the entire river for you.

## Updating an existing fishery

Close Minecraft and replace the previous mod JAR with **1.26.0** on clients and server. Keep Minecraft **1.21.1**, **Java 21**, **Fabric Loader 0.16.14 or later** and **Fabric API for 1.21.1**. Keep only one Rivers and Roots JAR.

Existing core inventories, catch stores, earned fractions, real hulls and hired workers are preserved. Existing fishing boats keep their crews, identities and fishing role. New fisheries require separately supplied crew and Fishing Skiffs, and no destroyed member respawns for free. The landing, dock row, canopy and catch store retain their positions and recipes. Older worlds that never had real hull entities must supply crafted skiffs and crew. Existing 1.25 delivery boats migrate to the separate transport appearance/menu; this does not convert the fishing fleet.

If updating directly from 1.15 or earlier, move the old side docks from the building's height to the water-level row, and craft/place the required central landing. Keep the canopy above the core and catch store behind it. Old tiered buildings behave as the single standard core; separate upgrades provide their capabilities. The existing heron and beaver improvements remain included.
