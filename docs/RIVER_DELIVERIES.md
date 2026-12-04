# Transport Hub and river deliveries — 1.29.0

> Overland deliveries with Cargo Wagons and Wagon Depots use this same system; see [the wagon guide](WAGON_DELIVERIES.md) for what differs on land.

The **Transport Hub is a planning desk; Delivery Landings are the route endpoints.** The hub gives you a bird's-eye view of the real river for linking those landings and assigning their boats. It shares the River Survey Table's actual camera and input implementation, including tilt. Opening the hub starts a direct search for connected water between nearby landings; the search does not wait for the ecological survey. Your character stays beside the hub while you plan.

Craft a **Transport Skiff** for deliveries and a **Fishing Skiff** for a sustainable fishery. Both need a separately crafted **Cogling** operator. The transport hull is larger, with dark timber, teal trim, copper fittings, visible storage and a small jib crane; its worker remains the same size as a fishing operator. Transport skiffs have two upgrade sockets to the right of their cargo inventory.

A landing worker takes parcels from real storage, walks to the skiff and hands them aboard until the visit's available load is ready. The boat follows connected water to another landing, where its worker receives and deposits the cargo. If return loading is enabled, that worker loads the separately chosen return goods into the same skiff. Nicknames, personalities, conversations, bump reactions, ropes, pennants and their animation sounds remain part of the journey. Cargo stays with its actual holder throughout.

## Build your first route

1. **Craft one Transport Hub, two Delivery Landings, one Transport Skiff and three Coglings.** One Cogling operates the boat and the other two work at the landings. The recipes below produce one item each. A River Waybill is no longer needed.
2. **Place the landings in the river's surface water.** Their decks and mooring posts remain above the water. The large **copper arrow and teal front edge point towards the boat's mooring water**; the dark board marks the rear Cargo Store side. Place from the bank while looking towards the river. Placement prefers that direction and can choose another clear adjacent water approach. Keep the marked front, worker deck and headroom clear. Both landings must share the same water level. Each landing names itself, such as Heron Wharf or Willow Quay, choosing a name no nearby landing is using; right-click it to rename it.
3. **Place the Transport Hub near the connected landings and open it.** The search begins at the landings' actual water entrances. Possible routes appear progressively and can reuse results from another nearby hub. A new route does not require a separate River Survey Table or a completed ecological survey. The hub is not itself a boat stop.
4. **Hire both landing workers.** Use one Cogling on each landing. Survival placement consumes the Cogling item. An assigned worker keeps its personality, nickname and outfit details.
5. **Launch and crew the Transport Skiff.** Use the hull item on clear water in front of a free source berth, then use a Cogling on the empty hull. If the launch fails, the message above your hotbar says why (no water, something in the way, a block sitting on the water, too little headroom). Keep the hull within four horizontal blocks of that berth's mooring water, at the same water height with a clear direct approach. An empty seat cannot operate the boat.
6. **Select and link a route in the hub's Routes tab.** Click a glowing route line when it appears. If several routes share that stretch, or both directions are available, choose the named source → destination in the chooser. Click **Link route** to apply the selected connection. You can also click a numbered landing marker for the source and Shift-click another for the destination, or open the Source and To buttons: each drops down a searchable list of stops (type part of a name, then pick with the mouse, the arrow keys and Enter). The To list only offers stops of the same kind as A, routes already found first, so a landing can never be paired with a Wagon Depot. **A** is the source and home of this fleet; **B** is its destination. The route must fit A's range and follow suitable connected water. If a link is refused, the hub names the reason: different water levels, out of range, or no connected water found.
7. **The boat joins the route by itself.** Once A has a linked route, a crewed, empty, unassigned Transport Skiff at one of A's free berths is taken on automatically within a couple of seconds, and nearby players see a message. A receiving landing without a route of its own never takes boats. The hub's **Fleet** tab lists A's skiffs and any nearby hulls, with crew, cargo and where each boat is; select a nearby hull and press **Assign skiff** if it did not join by itself, and hover it for anything that stops it. Add more hulls later as you expand the docks.
8. **Choose and supply outward cargo.** Right-click A. Its menu has two grids of six sample slots on the right. Click a **Send** slot while holding an item to add that item as a sample; the item is copied, never taken. Right-click a sample, or click it with an empty hand, to remove it. No samples means any cargo. Put supplies in A's 27 slots, its attached Cargo Store, or feed it with a hopper. If the route is paused, press **Resume**. The hub's **Cargo** tab edits the same samples: click a slot, then pick an item from your inventory in the list beside it.
9. **Optionally choose return cargo.** In A's menu or the hub's **Cargo** tab, add samples to the **Bring back** grid and switch **Return: On** (the hub's **Bring back: On/Off** does the same). Put those goods in B's landing or rear store. The same A-owned boat brings them home after delivering the outward load. Return loading starts off on new and existing routes.

A landing starts with **one route** and can run **one route per berth**: the landing itself plus each connected Fishery Dock, so up to five routes, each to a different destination. A landing has at most five boats in all, shared between its routes. Each route has its own destination, Send and Bring back samples, Return setting, Pause, Return home and Clear, and its boats keep their own cargo, travel and handover state. A return leg does not need a second boat or a separate B-owned route. Add receiving docks when several boats or routes need access to the same landing. See [Several routes from one landing](#several-routes-from-one-landing).

## Several routes from one landing

Each **Fishery Dock** beside a landing (each **Hitching Post** beside a depot) opens one more route, up to five.

- **The landing menu's Route 1 of 2 ▸ button** steps through the routes. Every control in the menu, Send and Bring back samples, Return, Pause, Return home and Clear, edits the route shown, and the status line starts with its number. The button is greyed out until a second berth exists.
- **The hub's Route 1/2 ▸ button**, beside Source, does the same; the Routes, Cargo and Fleet tabs follow the route shown, and every route's line is drawn. **Link route** picks the route for you: the route that already goes to B, otherwise a free route when the shown one is already linked (the button then reads **Link route 2**), otherwise it changes the shown route (**Change route**).
- **Two routes never share a destination.** Linking a second route to a stop the landing already serves is refused and names the route that goes there.
- **New boats go where they are needed.** A crewed, empty boat placed at a berth joins the linked route with the fewest boats, so every route gets a boat before any gets two. Changing or clearing one route never disturbs the boats on another.
- **Removing a dock** releases the boat at that berth, as before. A route beyond the remaining berths keeps its link and any boats still on it, and stays in the menus so you can clear it, but no new boats join it.

## Fill the available hold

The source worker makes **repeated physical handovers across all unlocked cargo slots** before departure. With a **Loading Crane** fitted, the crew works the crane instead: it lifts up to **four whole stacks a second** straight between storage and hold, in both directions, so a full hold loads in seconds rather than minutes. A base skiff has 18 cargo slots. Its 16-item parcel limit describes what the worker carries at once; it does not limit the whole trip to 16 items. Capacity modules unlock 27, 36, 45 or 54 slots and increase individual handovers to 24, 32, 48 or 64 items. Normal item stack limits still apply.

Loading takes a finite allowance from matching stock available at the beginning of that visit. The boat leaves when that allowance is handled, its hold is full, or the receiver cannot accept more. It does not wait indefinitely for a full hold, and new hopper deliveries cannot extend the same visit forever. Additional supplies can travel on a later visit. Cargo stays in the landing, store, worker or boat that currently holds it; the allowance itself contains no items.

The receiving landing and its rear Cargo Store must have compatible space. If only four matching items fit, a worker can load four and leave the rest at the sending stop. With no compatible receiving space, loading waits. Both collection and deposit recheck the real inventories, so another player or hopper can change what is available while the route is running.

## Choose goods for both directions

For a **fish outward, stone homeward** route, link A to B, then in A's menu put a fish sample in **Send**, stone in **Bring back**, and switch **Return: On**. Supply fish at A and stone at B. After unloading at B, the skiff receives stone from B's worker and returns to A's worker for unloading. Three crews operate the complete route: one at each stop and one aboard.

Each direction holds up to **six samples**; a stack matching any of them is eligible. A **plain** sample (an item with its default components) matches every stack of that item, so a fresh iron pickaxe also matches worn ones. A sample with its own components, such as a custom name or enchantments, matches only stacks with exactly those components. Edit the samples in the source landing's menu or in the hub's Cargo tab; both edit the same saved samples, and the Routes tab shows them. Samples are never consumed. Filter and return-loading changes apply to the **next round trip**, so a voyage already underway keeps its chosen job.

With return loading enabled, a boat may sail outward empty when B has eligible goods to send home. If neither direction has eligible stock, it waits at A. Switching **Return: Off** keeps the saved return filter but stops return collection on subsequent round trips; ordinary travel home still takes place.

Items delivered from A to B are excluded from B's automatic cargo back to A, and the same rule protects goods delivered from B to A. This prevents two **Any cargo** filters from repeatedly shipping the same supplies back and forth. Those items remain in the real inventory for normal use. Adding fresh stock makes that portion eligible. Taking items out and reinserting them, manually or through a hopper, also makes those withdrawn items eligible for a deliberate return. The receipt records survive saving and loading, and follow real withdrawals from the landing and rear store.

## Plan in the overhead view

The hub displays real loaded terrain, named and numbered landing markers, route lines and transport-boat markers. The selected source is gold with an **A** tag and the selected destination is amber with a **B** tag. Every landing with a route has a small status dot: green while it works, amber while it waits or needs setting up, red when it needs attention. The header counts how many linked routes need attention. The Routes tab lists A's whole setup at once while anything is missing: route, a worker at A, a worker at B, a crewed skiff, open water and cargo, each marked done, needed, or not checked yet; hover it for what to do about each. Below it are the route's status and next step, then A's saved cargo. **Possible routes are searched as soon as the hub opens, before you link them or supply workers, boats or cargo.** Connections can appear progressively within the world's shared work allowance. Each search explores connected water from a landing towards multiple other landings, without waiting for a complete ecological survey or a separate survey index.

Nearby hubs with the same endpoints share their search and cached results, including checked pairs that cannot connect. Reopening one of those hubs can reuse the work. The world keeps at most eight cached endpoint networks; finished or unused networks can be replaced when other areas need the space. If all eight are actively searching, another area waits for an available slot, preserving the existing progress. Results have no fixed five-minute expiry, but relevant changes to water, endpoints, range or chunk availability trigger rechecks. The cache belongs to the running world; reopening a game can require new searches.

Harmless bank or plant changes preserve usable searches and existing lines. Obstructed water is rechecked and affected routes are withdrawn; unloaded chunks are never treated as navigable shortcuts. Use Refresh after exploring to update available observations. Naming a landing or changing its cargo does not discard the route geometry.

Routes use the River Survey Table's overlay colours. Available routes are **thin glowing pale blue lines**, the route under the cursor brightens, and the **selected route turns a slightly thicker gold**. Drawing and selection use the same camera projection. The clickable area is wider than the thin visible core, so selecting a route does not require aiming at a single pixel.

Click a line to select a route. Shared stretches can belong to several pairs of landings, and a pair may support either delivery direction; the chooser shows named source → destination options when a click is ambiguous. Choose the intended direction, then press **Link route**. The button names what it will do: **Link route** for a landing without a route, or to add another route when a berth is free, **Change route** when every route A has berths for is in use, **Keep route** to cancel a pending change or release, and **Linked** (inactive) when the selected pair is already A's saved route. Selecting a preview does not assign a skiff or change cargo. Dragging the map, even back to the original point, remains a camera gesture.

A Range Tower extends its own fleet's route allowance, so a long preview can be available for A-owned departures only. That same fleet can carry return cargo without a second tower at B. B would need its own tower to originate a separate long-distance route. The side panel shows the selected route's saved cargo, then its status and next step; hover the cargo lines for the full sample lists. Hover the header for the route allowance, assigned boat count and total berths. The same information remains available at a compact GUI scale.

| Control | Result |
| --- | --- |
| Click a route line | Select its endpoints, or choose a named direction when several routes match. Press Link route to apply it. |
| Click a landing marker | Select that source. |
| Shift-click a different landing marker | Select that destination. A Wagon Depot is refused: landings only pair with landings. |
| Source / To buttons | Open a searchable drop-down of stops. Type to filter; Up/Down, Page Up/Down and the wheel move; Enter or a click picks; right-click the search box to clear it; Esc closes the list. |
| Routes / Fleet tabs | Switch between route selection, the setup checklist and saved cargo, or the boat roster with Assign, Pause/Return and Clear. |
| Click a roster row (Fleet) | Select that skiff for Assign skiff or Focus; the wheel scrolls a long roster. |
| WASD or arrow keys | Pan the camera; hold Shift for faster panning. |
| Left-drag or middle-drag the river view | Move the view by grabbing the terrain. |
| Mouse wheel, + / −, or keypad + / − | Zoom in or out. |
| Q / E or right-drag horizontally | Rotate the camera. |
| Right-drag vertically | Adjust the camera tilt. |
| T / Tilt view button | Switch between the overhead and tilted views. |
| H, Home key or Home button | Return to the overview, using loaded terrain. |
| F | Focus the selected source. |
| Focus button | Focus the selected destination in Routes, or the selected boat in Fleet. |
| R | Refresh the planner's observations of available landings and water. |
| Escape / Close | Return to your character. |

The camera does not move your character or load distant chunks. Planning closes if you take damage, leave the hub, enter a vehicle, lose the connection or remove the hub. Closing or changing screens restores your previous camera perspective and HUD.

## Name your landings

Right-click a Delivery Landing to open its cargo menu. Enter a name in the name field and use **Save** or **Enter**. Names are plain text, up to **48 characters**, with Unicode supported; leading and trailing spaces are removed. A landing without a name, newly placed or from an older world, picks a river-flavoured name (such as Heron Wharf or Osier Staithe) that no other loaded landing nearby is using, so the hub never lists two identical labels. Save an empty field to get a generated name again. Names are stored on the landing and appear in hub landing labels, route choices and the sending landing's menu (**To: Willow Quay**), so you can select Heron Wharf → Willow Quay instead of relying on coordinates. Rename each destination at its own landing menu.

Naming does not reset cargo, crews, berth assignments or the route. The server checks that the same nearby landing menu is still open before applying an edit.

## Correct an existing backwards landing

Existing landings keep their saved facing; the update never rotates a working dock automatically. The new arrow shows that saved functional front, even when it points back at the bank. The landing menu also identifies its current direction.

Use **Face water** in the landing's cargo menu to turn an idle deck towards the next clear adjacent water side. The same landing, stored cargo, name and persistent identity remain in place. An existing worker keeps its identity and position and turns to match the deck. If several sides are open, use the control again to choose the desired side.

Return and release the landing's own skiffs first, finish or return incoming deliveries, and temporarily remove connected docks and upgrades. An assigned worker must be loaded, empty-handed and back at the centre with no reserved handover. The control stays disabled until these conditions are met and another side has clear surface water; hover it for the explanation. No active boat, carried parcel or worker is teleported. Replace attachments relative to the corrected front and rear, then link and assign the intended route again as needed. Remove samples in the landing menu to clear its cargo filter.

## Two transport upgrade sockets

Right-click a Transport Skiff to open its inventory. The **Speed** socket is above the **Capacity** socket on the right. Each accepts one matching module from tiers I–IV. Modules belong to that boat, persist when the world is saved, and do not occupy cargo slots.

| Installed tier | Speed multiplier from Speed module | Cargo slots from Capacity module | Maximum items per delivery parcel from Capacity module |
| --- | ---: | ---: | ---: |
| None | 1.0× | 18 | 16 |
| I | 1.2× | 27 | 24 |
| II | 1.4× | 36 | 32 |
| III | 1.6× | 45 | 48 |
| IV | 1.8× | 54 | 64 |

The families work independently: a Speed II module and Capacity IV module give 1.4× cruise speed, 54 cargo slots and a 64-item parcel limit. Speed affects travel; turns, safe docking, worker walks and physical handovers retain their own pacing. The larger hold is also an ordinary accessible inventory. Automated loading makes repeated parcel handovers across those unlocked slots, using available stock and compatible receiving space. It can leave with a partial load when that visit's allowance is finished.

Locked cargo rows are visible but cannot receive items. Before removing or lowering a Capacity module, empty every row that would become locked. You can exchange it directly for an equal or higher tier without temporarily losing the extra rows. Ordinary stack limits still apply to every slot and parcel. Fishing Skiffs retain their nine cargo slots and do not accept transport modules.

## Physical landing upgrades

The **Delivery Landing itself is the central berth**. Use the existing **Fishery Dock** blocks for its side extensions; a separate central Fishery Landing is only part of the fishery building's layout.

| Attachment | Place it here | Capability |
| --- | --- | --- |
| Fishery Dock, up to four | At the landing's water-level height, extending up to two blocks to each side | One additional berth per connected dock; five berths including the landing. The inner dock must connect before the outer one works. |
| Delivery Range Tower | Directly above the landing | Raises that source's outgoing route limit from 320 to 640 connected water steps. Its roof has four small turrets and leaves the worker bay clear. |
| Delivery Cargo Store | Directly behind the landing, at the same block height | Adds a separate 27-slot inventory, for 54 local cargo slots across landing and store. Workers can collect from it and deposit into it; it supports hoppers. |
| Delivery Loading Crane | Directly above the attached rear Cargo Store | The landing's crew works the crane, which moves up to four whole stacks a second straight between the landing's storage and a moored hold, for loading and unloading. Without a crane the worker carries parcels by hand. Requires the store beneath it. |

Attachments align to the landing when placed in a valid position. A misplaced or disconnected block gives no upgrade; right-click it to see its placement/connection message. Keep the open water in front of every active berth clear. Destination berths are also used by incoming boats, so a busy receiver can make another source wait for room.

For an example landing that faces **north**, use these relative positions. Coordinates describe block positions; its base is `(0, 0, 0)`.

| Part | Relative position |
| --- | --- |
| Base landing | `(0, 0, 0)` |
| Centre boat's open-water column | `(0, 0, -1)` |
| Left/right inner docks | `(-1, 0, 0)` and `(1, 0, 0)` |
| Left/right outer docks | `(-2, 0, 0)` and `(2, 0, 0)` |
| Range Tower | `(0, 1, 0)` |
| Cargo Store | `(0, 0, 1)` |
| Loading Crane | `(0, 1, 1)` |

Turn the same layout with the landing's facing. Each side boat moors in the open-water column directly in front of its own dock. The shared dock cannot belong to two buildings at once. Landing upgrades use dark timber, teal and copper materials; the fishery retains its reed canopy and existing material palette.

## Connected water, range and safe pauses

The hub shows up to **32 loaded landings within 512 horizontal blocks**. Its direct route search starts at their usable entrances and checks live water independently of the background ecological survey. Being listed in the hub does not by itself prove a navigable connection. The ordinary River Survey Table keeps its existing survey behavior.

Delivery paths follow suitable surface water on one level, with a maximum of **320 steps normally or 640 with a Range Tower on A, the fleet's home landing**. Meanders count toward this length. The same allowance covers that fleet's return journey, including return cargo; B does not need a tower for that leg. A tower on B alone does not extend an A-owned route. A separately assigned B-owned fleet uses B's allowance.

Hulls brush through soft plants: seagrass, tall seagrass, kelp, rushes and marsh iris in the surface water, and lily pads on it. Reed beds stay solid to boats, as they are to vanilla boats, and so do waterlogged solid blocks, blocks sitting on the water and anything solid two blocks above it. Ocean biomes are not searched. Cargo boats cruise at about three blocks a second before Speed modules, with no stops mid-river.

**Skiffs row straight across open water.** The route search works cell by cell, so across a wide reach its route is a staircase. When a boat sets off, its landing pulls the route taut, as a Wagon Depot does for a wagon road: each straight runs as far along the route as the hull's full footprint stays on open surface water of the route's own level, and each bend is rounded. A shortcut never clips a bank, a reed bed or a moored hull's water that the route went round. The road is saved with the trip, so stowed boats and reloads follow the same line, and the trip is timed along it. Boats also turn at most 8° a tick: a skiff swings round to face out of its berth over a second or so instead of snapping, and it may finish that swing while it loads or unloads. Routes that change water level, and trips saved by an older build, keep the curve they started with.

**Deliveries keep running while you are away.** While a route has work to do, both of its landings stay loaded and ticking at the same level as `/forceload`, using the mod's own chunk tickets so a `/forceload remove` never cuts a route off (a few chunks around each landing). The river between them is not loaded. When a boat leaves terrain where entities are active (near a player, or at a held landing), it is stowed: the boat, its crew, cargo and modules are kept as saved data and the voyage carries on by its planned clock. The boat reappears where its route enters active terrain again, which is usually the destination berth, and then unloads normally. A stowed boat survives saves and restarts. While any route holds chunks, the world keeps ticking even with nobody online (vanilla otherwise pauses entities and block entities in an empty world after 15 seconds). A route that has run out of work releases its chunks after about a minute and picks up again when you return. Server owners can switch this off with `deliveryChunkLoading` or cap it with `deliveryMaxLoadedChunks` in `riversandroots.json`.

A route is found through loaded terrain, and a route already found is kept when parts of the river unload. Place the hub near the middle of a long route so the whole river loads while you plan.

Both berth approaches and the complete route must be suitable when they are checked in loaded terrain. Loading can reuse a matching valid hub route; the wider basin need not be fully surveyed first. Searches and terrain rechecks have bounded work and memory, and no preview or delivery supplies chunk-loading tickets. A route needs its controller, current boat, relevant water and destination available through ordinary chunk loading. Transport continues with the hub screen closed when those parts are loaded.

| Status or situation | What to check |
| --- | --- |
| No source or destination listed | Place a Delivery Landing in loaded terrain within the hub's network area. Refresh after exploration. |
| No river found / no route lines | Check the listed landings' surface water and clear entrances in front of their arrows. Direct route discovery uses those entrances; a background ecological survey is not required to finish first. |
| Sending landing needs a Cogling / Receiving landing needs a Cogling | Use a Cogling on the named landing as well as on the hull. A route needs three workers in total. An unloaded assigned worker is not replaced with a duplicate. |
| No available skiff / too far from a free berth | Launch a Transport Skiff within four horizontal blocks of a free berth's mooring water, in front of the landing or one of its connected side docks. With a linked route it joins automatically once crewed. |
| Empty seat / cargo aboard | Add a Cogling; empty the cargo inventory before assignment. Installed speed and capacity modules can stay fitted. |
| Already assigned elsewhere | Return and release the boat at its existing source first. |
| All berths assigned or reserved | Release a boat, wait for an incoming reservation to clear, or add another connected side dock. |
| Different water heights | Place the landing in the same surface-water block level as the skiff. A landing on the bank above the water cannot use that lower approach. |
| No clear water in front / approach blocked | Check the copper arrow and teal front edge. Use Face water on an idle bare landing if it points towards the bank. Clear the mooring water and approach of solids and other hulls; load that terrain normally. Fishing Skiffs cannot be assigned to deliveries. |
| Finding routes / no connected water route found | Allow the bounded search to progress. Check both launch columns, one water level, ordinarily loaded terrain and A's 320/640-step allowance. A dam, reed bed, a block on the water or a low bridge can cut the river. A listed landing may be on disconnected water or beyond the allowed water-path length. |
| Waiting for the landing to load | A stowed boat reached the berth on its voyage clock, but that landing is not active. This happens when delivery chunk loading is off or at its limit; the boat docks as soon as the landing loads. |
| Switching route after the current trip | A relink or release is waiting for every boat to come home and unload. A boat still loading puts its cargo back first. |
| Route blocked / no open water | Restore open water and physical clearance at the obstruction or launch. The transport hull needs more room than the fishing hull. |
| Destination unavailable | Load the destination normally. If it was broken or replaced, return the fleet before deliberately linking its replacement. |
| Destination full | Free compatible space in the landing or rear Cargo Store. Smaller available space permits a smaller outgoing parcel; zero space pauses loading. Actual cargo remains with its current holder. |
| Receiving berth is occupied | Move an unassigned hull away from the arrival berth, let the current arrival finish, or add a connected receiving dock. A parked real boat still occupies the water even when it has no route assignment. |
| Waiting for the landing worker | Allow that worker's current handover/deposit to finish. Add a crane to speed pickup/deposit handling. |
| Dock worker cannot reach the boat | Clear the worker's walk, deck and handover space. Loading resumes after physical contact becomes possible; waiting does not teleport a parcel into the skiff. |
| No cargo matches the filter | Put matching stock in the sending landing or attached store. Check item components as well as the item type; remove the Send samples in the landing menu to allow any cargo. |
| Matching cargo was already delivered here | The matching stock came from the opposite landing and is protected against an immediate automatic return. Add fresh stock, or deliberately remove and reinsert the items you want to send back. |
| Loading cargo for the return journey | B's worker is filling the same skiff for A. Allow the visible handovers to finish; check A's receiving space if the load cannot proceed. |
| Return goods are not collected | Link the intended A and B, then in A's menu add the goods to Bring back and switch Return: On. Changes apply on the next round trip. Keep B's worker, storage, berth and A's receiving space available. |
| Only part of the hold is loaded | Check matching stock, normal stack limits, unlocked cargo rows and receiving space. A visit uses a finite allowance of the stock available when loading began; new supplies can travel on a later visit. |

## Route controls, recovery and ownership

The hub's **Fleet** tab and the local landing inventory provide **Pause/Resume**, **Return** and **Clear route** controls, each for the route shown. **Link route** and **Clear** work at any time: if boats are away, the change waits until every boat is home and unloaded, then applies by itself. **Return: On/Off** in the landing menu is a separate setting for ordinary collection at B; **Return home** in Fleet recalls the boats and pauses the route.

| Control | Result |
| --- | --- |
| Pause / Resume | Holds or resumes the source fleet at its current stage. Cargo remains with its current holder. |
| Return home | Brings the source fleet home on checked water. Cargo still aboard is unloaded at home and the route then pauses. Cargo already handed to a worker stays with that worker. |
| Clear route & release | Clears the route and releases the fleet for reassignment. If boats are away, they finish their trip and unload first; the release then applies by itself. |
| Face water in the landing menu | Turns an idle, unattached deck towards another clear water side, retaining its inventory, name and worker. Return/release boats and finish incoming transfers first. |
| Return: On/Off in the landing menu | Enables or disables collecting eligible Bring back cargo on the next round trip. Keeps the chosen samples. |
| Click a Send or Bring back sample slot in a landing menu | Adds the held item as a sample without taking it; right-click or click empty-handed to remove one. |
| Right-click a skiff | Opens its actual cargo inventory and, for a Transport Skiff, its two module sockets. |
| Sneak-use an empty hand on a skiff | Shows its crew identity or reports an empty seat. |
| Sneak-use a plank on a damaged skiff | Consumes one plank and repairs four health. |
| Sneak-use a wooden shovel on an empty, unassigned, settled skiff | Packs the hull and crew separately, retaining hull health/name and crew identity. Its pennant and installed modules are returned separately. |

To change a working route, link the new destination. Boats that are away finish their trip; a boat still loading puts its cargo back; then the new route applies. Use **Return** first only if you want the boats home immediately. Resume a source that remains paused. Both hulls have 20 health; their real inventories drop if the hull is destroyed.

Breaking a landing drops the items stored there and decommissions its loaded worker. Removing a side dock releases a boat assigned to that berth; its cargo stays aboard. A side dock whose chunk is simply unloaded retains its saved boat assignment and incoming reservations until the terrain can be checked again. Breaking a Cargo Store drops its own inventory. Transfers keep saved actor identities and hand-contact receipts through reloads, so the parcel has one owner at a time.

## Exact crafting recipes

Each recipe below produces **one item**. Planks, wooden slabs, logs and wool accept their corresponding vanilla tags. `Empty` means leave that crafting cell empty. Recipes also appear in the normal recipe book after their ingredient unlock.

### Fishing Skiff

| String | Empty | String |
| --- | --- | --- |
| Planks | Barrel | Planks |
| Planks | Wooden shovel | Planks |

Total: **4 planks, 2 string, 1 barrel, 1 wooden shovel**. This retains the earlier `fishery_skiff` item identifier and recipe.

### Transport Skiff

| Planks | Iron ingot | Planks |
| --- | --- | --- |
| Planks | Chest | Planks |
| Planks | Chain | Planks |

Total: **6 planks, 1 iron ingot, 1 chest, 1 chain**.

### Cogling

| Empty | Wool | Empty |
| --- | --- | --- |
| Stick | Copper ingot | Stick |
| Empty | Redstone | Empty |

Total: **1 wool, 2 sticks, 1 copper ingot, 1 redstone**. Use the same Cogling on either skiff, a Cargo Wagon, a fishery core, a Delivery Landing or a Wagon Depot. Coglings were called River Crew in earlier versions; the item ID is still `riversandroots:river_crew`, so commands, datapacks and existing worlds are unaffected.

### Delivery Landing

| String | Empty | String |
| --- | --- | --- |
| Planks | Barrel | Planks |
| Wooden slab | Wooden slab | Wooden slab |

Total: **2 planks, 3 wooden slabs, 2 string, 1 barrel**.

### Transport Hub

| Paper | Empty map | Paper |
| --- | --- | --- |
| Barrel | Compass | Barrel |
| Wooden slab | Wooden slab | Wooden slab |

Total: **2 paper, 1 empty map, 2 barrels, 1 compass, 3 wooden slabs**. Use an unused `minecraft:map` item, not an explored filled map.

### Shared Fishery Dock

| String | Copper ingot | String |
| --- | --- | --- |
| Log | Beaver Tooth | Log |
| Planks | Planks | Planks |

Total: **2 string, 1 copper ingot, 2 logs, 1 Beaver Tooth, 3 planks**. The same dock works beside a Delivery Landing or in the fishery's established dock row.

### Delivery Range Tower

| Copper ingot | Copper ingot | Copper ingot |
| --- | --- | --- |
| Stick | Spyglass | Stick |
| Planks | Planks | Planks |

Total: **3 copper ingots, 2 sticks, 1 spyglass, 3 planks**.

### Delivery Cargo Store

| String | Planks | String |
| --- | --- | --- |
| Planks | Chest | Planks |
| Copper ingot | Planks | Copper ingot |

Total: **4 planks, 2 string, 2 copper ingots, 1 chest**.

### Delivery Loading Crane

| Iron ingot | Chain | Iron ingot |
| --- | --- | --- |
| Log | Chain | Log |
| Copper ingot | Barrel | Copper ingot |

Total: **2 iron ingots, 2 chains, 2 logs, 2 copper ingots, 1 barrel**.

### Speed Module I

| Empty | Copper ingot | Empty |
| --- | --- | --- |
| Redstone | Wooden shovel | Redstone |
| Empty | Copper ingot | Empty |

Total: **2 copper ingots, 2 redstone, 1 wooden shovel**.

### Capacity Module I

| Empty | Copper ingot | Empty |
| --- | --- | --- |
| String | Barrel | String |
| Empty | Copper ingot | Empty |

Total: **2 copper ingots, 2 string, 1 barrel**.

### Tiers II and III for either module family

Put the previous tier in the centre, with four matching metal ingots around it:

| Empty | Metal ingot | Empty |
| --- | --- | --- |
| Metal ingot | Previous module | Metal ingot |
| Empty | Metal ingot | Empty |

| Output | Centre module | Four surrounding ingots |
| --- | --- | --- |
| Speed II | Speed I | Iron |
| Speed III | Speed II | Gold |
| Capacity II | Capacity I | Iron |
| Capacity III | Capacity II | Gold |

Each recipe consumes the previous module. Speed and Capacity recipes keep their own family.

### Tier IV for either module family

| Empty | Amethyst shard | Empty |
| --- | --- | --- |
| Diamond | Tier III module | Diamond |
| Empty | Amethyst shard | Empty |

Total: **the matching Tier III module, 2 diamonds and 2 amethyst shards**. A Speed III module makes Speed IV; Capacity III makes Capacity IV.

## Updating existing worlds

Replace the old mod JAR with **1.29.0** on the server and all clients, keeping Minecraft **1.21.1**, Java 21 and the required Fabric dependencies. Keep a backup of the world and only one Rivers and Roots JAR. Follow [UPDATING_TO_1.29.0.txt](UPDATING_TO_1.29.0.txt). The transport messages use a new protocol, so older peers must update before using this version together.

**Changes after 1.29.0 (unreleased).** Saved routes, boats, crews and cargo load unchanged. An existing single-item cargo filter becomes the first sample in the new six-sample grid. Existing routes gain the larger 320/640-step range automatically. The hub's network message changed, so clients and the server must run the same build.

Existing **1.28 routes, crews, boats, cargo, names and upgrades** retain their saved state. Return collection defaults to **off**; enable it and choose B → A goods when ready. Parcels already held by a worker or boat migrate with their saved custody, and continue through the physical handover system. Filter and return-loading changes take effect on the next round trip. No dock or fleet rebuild is needed for the new loading behavior.

Landing facings are not changed automatically; use the guarded Face water control for a backwards landing. Recipes, module multipliers, parcel sizes, cargo-slot counts and physical upgrade positions are unchanged. The loading change makes use of the already available slots through repeated parcels. Models, textures and sound files retain their 1.28 definitions. The search cache is rebuilt as needed in a running world and is not a replacement for saved route ownership or cargo records.

Existing **1.25 delivery boats** adopt the transport appearance, dimensions and inventory interface when loaded, keeping their entity identity, crew, cargo, pennant and saved transfer receipts. Existing one-boat landings migrate into the new fleet representation with their route state retained. Existing delivery routes can retain their local survey-table binding; use a Transport Hub for subsequent planning. An ordinary unassigned old River Skiff item remains a **Fishing Skiff**. Craft the separate Transport Skiff for new cargo hulls.

The **Old River Waybill** remains readable in saved inventories but is no longer craftable or listed in Creative. It no longer links routes or assigns boats. In Survival, sneak-use one on a Transport Hub to reclaim **2 paper and 1 string**; the ink sac is not refunded. Existing route data lives on its landing, so the old paper item is not required to retain that route.

Established fishing fleets keep their existing hulls and crews. For a new fishery, craft Fishing Skiffs, launch them beside its connected berths and seat Coglings; hire the dockhand separately on the core. Fishing boats still put earned fish into their inventory while actually fishing, and the dockhand physically collects those same stacks after each return. Full holds pause further catch progress. The [fishery guide](SUSTAINABLE_FISHERY_GUIDE.md) covers its river-quality requirements and separate upgrades.

## Source and visual evidence

Recipe JSONs in `src/main/resources/data/riversandroots/recipe/` are the authoritative crafting definitions. `TransportSkiffModules.java` defines the module effects; `DeliveryUpgrades.java` defines physical positions and range/handling effects. `TransportRoutePlanner.java` and `TransportHubManager.java` implement direct route discovery and the shared world cache. The landing's delivery state and the cargo batch/receipt helpers govern loading, custody and return eligibility.

Version 1.29 retains the 1.28 models, raster textures, crafting recipes and audio resources. `art/transport_network_assets.py` retains the native model and resource generator from 1.26. `art/river_delivery_assets.py --landing-only` builds the directional landing markings introduced in 1.28, with their retained audit at `art/landing_orientation/resource-audit.json`.

[The retained 1.26 model preview](../art/transport_network/model-geometry-preview.png) compares the two hulls at the same world scale and shows the turret roof and modules. It is a **geometry inspection with simplified material colours, not an in-game screenshot**. [The retained 1.28 landing orientation preview](../art/landing_orientation/orientation-preview.png) compares the old and new top views and the river-facing front, also using simplified material colours. Neither preview demonstrates a new graphical playtest of the 1.29 planner. Executed build, gameplay and compatibility checks, including their limits, belong in [VALIDATION.md](../VALIDATION.md).
