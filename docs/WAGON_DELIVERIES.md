# Wagon deliveries (unreleased)

**Cargo Wagons carry the river delivery system over land.** A Wagon Depot is the overland Delivery Landing. The two share everything: workers, the cargo menu with Send and Bring back samples, Return cargo, fleets of up to five hulls, Speed and Capacity modules, the Range Tower, Cargo Store and Loading Crane, physical handovers, the Transport Hub and deliveries that keep running while you are away. This guide only covers what is different on land. Read [the river delivery guide](RIVER_DELIVERIES.md) for the rest.

| River | Land |
| --- | --- |
| Delivery Landing, placed in surface water | **Wagon Depot**, placed on firm ground |
| Transport Skiff | **Cargo Wagon**, a clockwork dray driven by a Cogling |
| Fishery Dock side berths | **Hitching Post** side bays |
| Follows connected surface water on one level | Rolls over any drivable ground, climbing or dropping one block at a time |
| Blue route lines in the hub | Amber road lines in the same hub |

## Build your first road

1. **Craft two Wagon Depots, one Cargo Wagon and three Coglings**, plus a Transport Hub if you do not have one. Recipes are below.
2. **Place the depots on open ground.** The copper arrow and teal edge point to the **bay**, the cell in front where the wagon parks. That cell needs firm ground and two blocks of headroom. Placement turns the depot towards a usable bay if the side you face has none. The message above your hotbar says why if no side does. Depots name themselves, for example Heron Yard or Willow Halt.
3. **Hire a worker at each depot**: right-click each one with a Cogling.
4. **Set the wagon down**: use the Cargo Wagon item on the depot itself and it parks in that depot's bay, facing out. You can also use it on any firm ground. Then right-click the wagon with a Cogling to seat its driver.
5. **Link the road at a Transport Hub.** Roads are drawn in amber, rivers in blue. Click a road line, choose the direction and press **Link route**, as for rivers. A crewed, empty wagon in a bay of the home depot joins the route by itself.
6. **Stock the home depot** (or its Cargo Store) and choose cargo in its menu, exactly as at a landing.

Depots only link to depots and wagons only work from depots. Landings only link to landings and skiffs only work from landings. The hub's To list only offers stops of the same kind as A, Shift-clicking a stop of the other kind is refused with an explanation, and a refused link or assignment says why.

## Where wagons can go

A road is a chain of **cells**: the open space a wagon occupies, one block wide. A cell is drivable when it meets all of these:

- **Firm ground.** The block below has a solid top above half a block: any full block, dirt path, farmland, stairs or a top slab. A bottom slab, carpet or low snow is ridden from the cell it sits in, on its top.
- **No fluid** in the cell or above it. Wagons do not ford water or lava, and do not drive over open water or treetops.
- **Headroom.** The block above the cell must be passable. Grass, flowers, crops, rails and other blocks without collision are rolled through.
- **Nothing unsafe**: fire, campfires, magma, cactus, powder snow, sweet berry bushes, wither roses and cobwebs block the way.

From one cell to the next the ground may rise or fall by **one block at most**. A wagon eases up and down each step like a short ramp. Two-block walls, fences and cliffs are impassable, so build a step or ramp of blocks or slabs where a road must climb. Bridges work: any firm ground over water is a road.

Off-road travel is allowed: wagons cross open fields, beaches, paths and village streets alike. A paved road helps only by keeping the ground firm and clear; the search does not prefer it.

## Route search

Open country has no banks to contain a search the way a river does. The hub therefore searches **each pair of depots separately**, nearest pairs first, and steers every search towards its destination. Each search expands at most 24,000 cells, then reports no route. The work shares the hub's existing per-tick allowance with river searches, and only loaded terrain is read. Range is counted in road steps, 320 normally or 640 with a Range Tower on the home depot, the same as rivers. A step counts once however steep it is.

Found roads are cached by the hub. When terrain near a road changes, the hub drives the road again cell by cell and withdraws it if a cell is no longer drivable. A pair with no road is searched again two hundred ticks after the ground around it changes, or at once when you press R. A wagon checks its whole loaded road before each departure. If something is in the way, the trip waits with **Road blocked** and the pair is searched again. A depot whose hub is gone finds its road itself, using the same bounded search.

## The road a wagon drives

The route search works cell by cell, so across open ground its road is a staircase: one block east, one south, one east. A wagon does not drive that staircase. When it sets off, the depot pulls the route taut:

- **Straight where the ground allows.** From each point the road runs straight to the farthest later route cell it can reach, up to 20 cells on. The straight is accepted only if every point along it, at a tenth of a block apart, passes the wagon's own driving check. All four wheels stand on drivable ground, no step between neighbouring points is more than one block, and the ground stays within about one block of the height the route had there. So a shortcut never cuts across a pond corner, through a tree or down a cliff the route went round.
- **Rounded at each bend.** Each corner becomes a curve, up to 2.5 blocks from the corner on each side. The curve is tightened until it also passes the driving check.
- **Never worse than the route.** Where no shortcut fits, for example a lane one block wide between trees, the road follows the route's own cells exactly.

The road is saved with the trip, so a wagon stowed while away from players, or a world reloaded mid-trip, drives the same line. The trip's time is measured along this road, so a diagonal journey is also quicker than the staircase. Trips saved by an older build keep the curve they started with.

A wagon also never swings its heading round in a single tick. Turning to face out of a bay on arrival, or round for home, it turns at up to 12° a tick, about 0.75 seconds for a full about-turn. While driving, the road alone steers it.

## Worn roads

Wagons that keep driving the same road wear it into the ground. Each time a working wagon rolls into a new block of grass, dirt, sand, gravel or clay, there is a chance it leaves faint wheel ruts there, or deepens the ruts already there. Ruts deepen through four stages, from a pair of faint lines to deep, dark ruts with raised edges, turned-up stones and a strip of bare soil, with grass hanging on between the wheels. A road driven a few dozen times is fully worn.

- **The ground stays as it is.** Ruts are a thin overlay lying on top, so the grass, sand or gravel shows through and nothing is dug up. Short grass and ferns on the road are flattened; flowers, crops, snow, carpets, slabs and paved or farmed ground are never marked.
- **Ruts follow the road.** They run the way the wagon was heading, straight or on the diagonal, and once worn they keep their line when another road crosses.
- **They grow back.** A road no longer used fades one step every quarter of an hour or so while players are nearby, until the grass is whole again. Regular trips easily outpace that.
- **They never get in the way.** Ruts have no collision, give way to any block you build there, vanish if the ground under them goes, drop nothing, and can be cleared by hand. Wagons, Coglings and mobs pass over them.

Server owners can switch wear off with `pathWear` in `riversandroots.json`. Which blocks wear is the `riversandroots:wears_into_path` block tag, so a datapack can change it.

## Hitching Posts

The **depot itself is the central bay**. Hitching Posts add side bays exactly like Fishery Docks beside a landing:

| Part | Relative position for a north-facing depot |
| --- | --- |
| Wagon Depot | `(0, 0, 0)` |
| Its bay (wagon parks here) | `(0, 0, -1)` |
| Inner Hitching Posts | `(-1, 0, 0)` and `(1, 0, 0)` |
| Outer Hitching Posts | `(-2, 0, 0)` and `(2, 0, 0)` |
| Range Tower | `(0, 1, 0)` |
| Cargo Store | `(0, 0, 1)` |
| Loading Crane | `(0, 1, 1)` |

Posts must face the same way as the depot, and an outer post needs the inner one. Each connected post adds one bay, for five in all, and **opens one more route**: a depot with two posts can send wagons to three different depots, each route with its own samples and switches. The depot menu's **Route ▸** button and the hub's route button pick which one you are editing, exactly as for [landings with docks](RIVER_DELIVERIES.md#several-routes-from-one-landing). Each bay needs drivable ground in front of it. Right-click a post to check it is connected. The depot worker walks across the posts' decks to reach wagons in side bays.

## Turning a depot

**Face open ground** in the depot menu works like Face water at a landing. It turns an idle, unattached depot towards the next side with a usable bay, keeping its cargo, name and worker.

## The Cargo Wagon

The wagon has the Transport Skiff's hold and two module sockets: 18 slots, or up to 54 with Capacity modules, and up to 1.8× speed with Speed modules. Its Cogling stands at the centre of the bed, so handovers, greetings, personalities and bumps look and sound as they do on the river. The wheels turn with the ground actually covered, and you hear the ground they roll over. At a depot the wagon is tied to the front hitching post with a rope. Repair, pennants, packing up with a wooden shovel and its 20 health all work as for skiffs.

## Status messages

The depot menu and hub use overland wording, for example *No overland route found*, *Needs open ground in front* and *Road blocked — waiting*, each with its next step. The hub's setup checklist lists Wagon and Road where a landing's lists Skiff and Water.

## Exact crafting recipes

Each recipe produces **one item**. Planks, wooden slabs and logs accept their vanilla tags.

### Cargo Wagon

| Planks | Iron ingot | Planks |
| --- | --- | --- |
| Copper ingot | Chest | Copper ingot |
| Planks | Chain | Planks |

Total: **4 planks, 1 iron ingot, 2 copper ingots, 1 chest, 1 chain**.

### Wagon Depot

| Log | Barrel | Log |
| --- | --- | --- |
| Planks | Planks | Planks |
| Wooden slab | Wooden slab | Wooden slab |

Total: **2 logs, 1 barrel, 3 planks, 3 wooden slabs**.

### Hitching Post

| Log | Empty | Log |
| --- | --- | --- |
| String | Copper ingot | String |
| Wooden slab | Wooden slab | Wooden slab |

Total: **2 logs, 2 string, 1 copper ingot, 3 wooden slabs**.

## Updating

Saved rivers, landings, skiffs and routes are unchanged. The hub's network message changed again (`transport_hub_v4`), because roads carry climbs and drops; clients and the server must run the same build. River route geometry is unchanged.

## Source and art

`LandRoutes.java` defines drivable cells, `LandRouteSearch.java` the bounded search, and `LandRoutePlanner.java` the hub's cached road planner. Wagon Depots share `RiverDeliveryLandingBlockEntity`, whose land mode switches water checks for ground checks. The Cargo Wagon is a third entity type of `FisherySkiffEntity`.

`art/wagon_transport_assets.py` generates the wagon, wheel, depot and hitching-post models, recipes, loot tables and language entries. It uses the same named-cuboid authoring, livery and existing textures as the Transport Skiff: dark oak, stripped dark oak, warped planks, cut and weathered copper, iron, barrel, the mod's rope and an ochre froglight lantern. No new raster textures are added. [The geometry preview](../art/wagon_transport/model-geometry-preview.png) is a model inspection in simplified material colours, not an in-game screenshot.
