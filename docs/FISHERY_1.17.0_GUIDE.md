# Riverfront fisheries and live fieldwork — Rivers and Roots 1.17.0

The Sustainable Fishery has one main building and a real working crew. Its physical landing, docks, scanner canopy and catch store determine what it can do. Old tier II–IV block IDs remain readable so existing buildings and their inventories survive, but those IDs provide no extra production and use the same model as the current core. The old tier recipes and Creative entries are removed; harvesting an old building returns the current core.

## Build from the bank into the water

Place the main building on a dry supported riverbank, facing the water. Its launch/front side is the side facing you when you place it. Keep a River Survey Table within 16 horizontal blocks and survey the same connected reach.

| Block | Position | Maximum | Effect |
| --- | --- | --- | --- |
| Fishery Landing | One block in front of the core and one block lower, in water | 1 | Required central bank connection and first skiff berth |
| Fishery Dock | Beside the landing, at its height, extending one or two blocks to either side | 4, two each side | One additional skiff and one additional unit of fleet capacity per dock |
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

## Slow, varied skiff journeys

Boats cruise at about **0.44–0.70 blocks per second** at normal 20 TPS, easing into movement and slowing further through bends. They follow curves with small lateral drift, occasional safe water detours, individual departure delays and 3–8-second pauses. Turns are gradual, and each boat spends about five seconds settling into its berth after returning. Paddle rotation follows actual distance travelled, so the wheels ease and pause with the boat.

Each trip gets new random decisions. Individual routes, timing and curves remain consistent across client updates and saves. The destination range still scales with the measured basin, from roughly five connected water steps up to a 200-step excursion in a sufficiently large reach. Short detours can increase total travelled path length; they do not extend the destination range. Routes require loaded, connected, unobstructed water, and curved hull clearance is checked in narrow channels.

Long-distance journeys are deliberately leisurely and can last several minutes. A fleet's catch enters its boats' real inventories only after all skiffs return and moor. The dockhand then collects it into storage; the next trip waits for unloading. Unloaded time does not produce fish. The displayed status explains missing landings, blocked berths, survey problems and full storage.

## Open, repair and unload the real boats

Each skiff is a persistent entity with a physical hitbox, **20 health** and **nine cargo slots**. Right-click a boat to open its inventory. You can take its catch or store your own items; leave room for the next catch. The screen closes when the boat is out of reach. Sneak-right-click a damaged skiff with any plank to consume one plank and repair **four health**. Destroying a hull drops the items it actually contains.

A small clockwork **dockhand** appears with the working landing. It matches the boats' little operators and has **12 health**. Once a skiff moors, the worker walks along the connected decking, lifts up to **16 fish**, carries them back to the fishery entrance and unloads. Larger loads need another collection walk. You can right-click a worker carrying fish to take that stack into your inventory; any amount that does not fit remains with the worker.

The catch moves from boat to worker to storage. Full core/store capacity leaves it in the worker's arms for another attempt. A broken or obstructed dock can stop the worker's route: restore the connected walkway, or retrieve the carried fish yourself. The next fishing trip waits until the boats and worker have finished unloading.

If a skiff or dockhand is destroyed, the fishery can replace it after **30 seconds of game time**. An entity merely being in an unloaded chunk does not trigger replacement. Cancelling unfinished work sends surviving skiffs home along their checked water routes; they keep the relaxed movement and must have loaded, open water to return. Saves retain crew identities, positions, health and actual cargo.

Removing a berth releases its old skiff. A released skiff containing items remains available for collection; once empty, it retires after 30 seconds of loaded time. Removing the main building preserves a loaded hull's cargo and causes the dockhand to drop any carried catch when it retires. Destruction does not award an extra catch or a free boat item.

## Scanner patches and fish movement

The canopy estimates good fishing habitat from the connected river survey: depth variation, shallow/deep transitions, planted and woody banks, riffles, open water and barriers. It does not need a large number of fish entities at a spot. It chooses **up to six separated patches**, with fewer in small or constrained reaches, and distributes boats among reachable patches instead of sending the fleet to one location.

Fishing at a selected patch gives that boat a **1.25×–1.50× catch multiplier**, depending on the estimated habitat quality. The fleet uses the mean bonus of its assigned destinations. A destination outside any patch receives no bonus. Removing the canopy before catches are landed removes its pending bonus; adding it mid-trip does not retroactively boost the current plan. The status readout shows the patch count and planned percentage bonus.

Nearby idle cod and salmon can receive a short ordinary swim route toward a local patch. Different fish choose among nearby patches. At most eight fish are nudged per scanner check and two per patch, with a shared cooldown and crowd limit. Busy, hurt or player-attended fish, and fish near a fishing bobber, keep their own behaviour. This does not spawn, teleport or consume fish entities, and does not draw the whole river into one school.

## Output and storage

The required landing supplies one berth; each connected side dock adds one, for a maximum of five. Building tiers no longer affect output. The basic amount licensed per completed fleet trip is:

`quality factor × measured reach scale × number of berths ÷ sharing fisheries`

The quality factor is 0.5 at quality 80, 0.75 at 90 and 1 at 100. Measured reach scales remain 1/2/3/4 for Small/Medium/Large/Huge. Selecting a large range without enough measured river does not qualify. The scanner applies the bounded mean patch bonus to that amount, and fractional catches carry forward until a whole fish is earned. The quality gate remains 80/100. Fisheries sharing surveyed water share its allowance.

Example: at quality 100, a Small reach with three berths licenses three fish per completed fleet trip before the scanner bonus. A 1.4× patch bonus makes this 4.2 fish worth of credit; four fish can land and the remaining 0.2 carries forward. Travel time varies, so this is a per-trip amount, not a fixed fish-per-minute promise.

The core and catch store each have 27 slots, in addition to each boat's nine cargo slots. Fish delivered by the dockhand transfer to an attached store automatically. Hoppers extract fish. Full storage pauses new work and any undeliverable catch stays with the worker or boat. Removing or breaking the store preserves/scatters its real inventory using normal block behaviour. The canopy retains covered-catch protection against heron raids.

## Live restoration progress

At the River Survey Table, select a task and click **Track**. Use **Close & work** or Escape to return to building. The top-right tracker and table now share fresh checks of the loaded task sites, so correctly placed blocks, planting and other local changes update progress while you work. Undoing a habitat improvement can reduce that progress again. **J** stops tracking.

For **Shape a shallow riffle**, each counted marked column must have **one water block directly above Riffle Gravel or natural gravel**. A goal of 8 means eight suitable water columns. Raise a deep bed until a single water block remains above the gravel, while keeping the channel connected. Gravel outside the task's marked work area or underneath deeper water does not yet satisfy that condition.

Local progress can update while the wider survey continues. The overall river-quality target and reward eligibility still require a complete, suitable connected-reach assessment. Explore unloaded portions when requested; tracking does not load the entire river for you.

## Updating an existing fishery

Close Minecraft and replace the previous mod JAR with **1.17.0** on clients and server. Keep Minecraft **1.21.1**, **Java 21**, **Fabric Loader 0.16.14 or later** and **Fabric API for 1.21.1**. Keep only one Rivers and Roots JAR.

Existing core inventories, catch stores and earned fractions are preserved. Older virtual boat trips restart with real skiffs and a dockhand. Your 1.16 landing, dock row, canopy and catch store remain in the same positions, with the same recipes. The new crew appears automatically; it needs no separate crafted item.

If updating directly from 1.15 or earlier, move the old side docks from the building's height to the water-level row, and craft/place the required central landing. Keep the canopy above the core and catch store behind it. Old tiered buildings behave as the single standard core; separate upgrades provide their capabilities. The existing heron and beaver improvements remain included.
