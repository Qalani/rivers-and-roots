# Changelog

## Unreleased

- Add woodland restoration to the River Survey Table, as a greybox with no new creatures, models or textures. See [the woodland guide](docs/WOODLAND_RESTORATION.md).
  - An **Ecosystem** button switches a table between River and Woodland. Each ecosystem keeps its own project, size, plan and survey on the table. A new table starts on River when freshwater lies within 12 blocks, otherwise on Woodland when tree canopy does. Switching clears the task tracked from that table.
  - The woodland survey follows connected canopy outwards from the table across whole chunks, in two-column cells. It crosses streams up to 3 cells wide and takes in enclosed glades. Sizes are Small (24 blocks), Medium (36), Large (48) and Huge (64), with final quality targets of 70, 73, 76 and 79.
  - Woodland quality scores canopy and glades, understorey, field and ground layers, tree mix, dead wood, old trees and regeneration, and soft edges, minus barriers, against the wood's form: broadleaf, conifer, wet woodland or wood pasture, chosen by biome. Datapacks can tune the forms in `habitat_forms/woodland`; Mark values cannot be changed.
  - Seven woodland tasks: Leave dead wood, Open a clearing, Thicken the understorey, Mix the tree species, Soften a hard edge, Shade the stream with bankside trees, and A living wood. They pay 5 and 10 Marks, as river tasks do.
  - Woodland uplift pays 1 Mark per 150 cell quality points (rivers pay 1 per 50 water-column points), aiming to pay about as well as rivers for the same amount of work. The value is provisional until playtesting; the design document records the calibration.
  - New forest chunks record their generated woodland quality and cells. A patch registers only once all of them are measured as woodland, at the higher of the generated and first measured quality, so felling a wood before surveying it creates no uplift. New woodland on plains or meadow never pays by area, a registered patch never grows, and a column paid by the river ledger is never paid by the woodland ledger, or the reverse.
  - Completing a woodland plan records the site and grants a new **Living Wood** advancement. A Woodland Steward Plaque is deferred until it has art.
- Generalise restoration behind one ecosystem-agnostic core: the ledger, credit arithmetic, table session, task tracking and reward shop no longer depend on rivers. River surveys, scores, plans, Marks and saved records are unchanged, and the tests pin them against recorded results.
  - The journal keeps one wallet and a separate ledger for each ecosystem. River records stay where they were saved before, and ledgers of ecosystems a build does not know are kept unchanged.
  - The table's network messages are now `restoration_view_v2`, `restoration_action_v2` and `restoration_tracking_v2`. Clients and the server must run the same build.
  - **Back up before downgrading.** Opening a world saved by this build in 1.29.0 or older keeps river progress but drops woodland projects and woodland ledgers.
- Replace the heron with an original grey heron model, rig and texture. The heron is edited in Blockbench (`art/heron.bbmodel`), with layered wing feathers, breast plumes, a swept crest and a tapering bill, and stands exactly on the ground.
- Give each wing a wrist joint halfway along it. In flight the hands fold back and droop on the upstroke, straighten through the downstroke and bow in a glide, so wings no longer move as flat boards; the feather shake flutters them too.
- Fold the heron's tail fan in line with its tail as it takes off and keep it folded in flight; it spreads again as a brake for landing.
- Rework the heron's take-off, flight and landing:
  - Fix landing herons stopping about 0.2 blocks above the ground and hanging there for a second before dropping, with their legs still trailing behind them in the air. The descent now brakes to a gentle touchdown on the landing spot, halfway through the landing animation, and the bird stands up as soon as the animation ends.
  - Landing now reads as a heron's: the body flares upright, the neck stretches towards the ground, the tail spreads, the legs swing forward to meet the ground and the wings brake in quick strokes, held high at touchdown and then folded.
  - Taking off, the neck stretches forward and the legs hang below the bird as it climbs, before the legs swing back and the neck folds into flight's S.
  - In the air the toes close along the trailing legs instead of standing out at right angles; the downstroke is a little shallower and the hands droop less on the upstroke.
  - A resting heron curls the toes of its tucked-up foot.
- Tuck the sleeping heron's head under its wing. The head used to sink about halfway into the back; now the neck folds into the shoulder feathers, the head lies along one flank with the bill pointing back, and that wing lifts slightly to cover it. Settling in is staged so the head never passes through the wing.
- Rework the heron animations for the two-joint neck: the strike now thrusts the neck forward and stabs the bill down and forward, and sleep draws the neck in with the head laid back over the shoulders.
- Make river deliveries much easier to set up and run:
  - Find more routes. Routes reach 320 water steps (640 with a Range Tower), boats pass through seagrass, kelp, rushes, iris and lily pads, and a route already found survives parts of the river unloading instead of being lost. Measured on 264 bank-to-bank pairs along eight generated rivers (all terrain loaded), routes found rose from 66% to 97%, and for banks 130–180 blocks apart from 10% to 88%.
  - Keep deliveries running while players are away. A route with work keeps both landings loaded and ticking with this mod's own chunk tickets (at `/forceload` level, but never merged with or removed by `/forceload`; reference-counted, re-applied after restarts, capped by `deliveryMaxLoadedChunks`, switched off with `deliveryChunkLoading`), and keeps an otherwise empty world from idling. Boats do not load the river: outside active terrain a boat is stowed as saved data and its voyage continues on the planned clock, then it reappears where the route enters active terrain, usually at the destination berth. Stowed boats survive saves, restarts and landing removal. Checked end to end on a generated river with no players online: a 147-step route delivered 576 items and returned home in 2.5 minutes with only three chunks held.
  - Explain problems. The hub names why a link fails (water level, range, no connected water) and refuses pairs it has found unconnected; failed skiff launches say why; the landing menu and hub always show the route's status and next step.
  - Remove manual steps. A crewed, empty Transport Skiff at a linked landing's berth joins the route by itself. Link route and Clear work at any time: boats away finish their trip, then the change applies.
  - Better filters. Each landing menu has Send and Bring back grids of six sample slots. Plain samples match every stack of an item (worn tools included); named or enchanted samples match exactly. The documented sneak-click filter gesture never worked, because vanilla does not pass a sneaking, item-holding click to the block; it is removed.
  - Faster deliveries. Cargo boats cruise at about three blocks a second without mid-river pauses, so Speed modules now matter. A Loading Crane moves up to four whole stacks a second between storage and hold; a full base hold that took about seven minutes to load by hand now loads in seconds.
- Add overland deliveries with Cargo Wagons. They use the same system as river deliveries: workers, cargo menus and samples, return cargo, fleets of five, Speed and Capacity modules, Range Tower, Cargo Store, Loading Crane, physical handovers, chunk holding and stowed travel. See [the wagon guide](docs/WAGON_DELIVERIES.md).
  - **Wagon Depot**: a low timber loading deck on open ground, the overland Delivery Landing. Its copper arrow points to the bay where the wagon parks. Depots name themselves (Heron Yard, Willow Halt) and link only to other depots.
  - **Cargo Wagon**: a clockwork dray in the Transport Skiff's dark timber, teal and copper livery, with four spoked wheels, a stern barrel, a storage chest, a lantern post and a wind-up key. A Cogling drives it from the centre of the bed, so handovers and personalities are unchanged. Use the item on a depot to park it in that depot's bay.
  - **Hitching Post**: a side bay beside a depot, up to two per side, as Fishery Docks are for landings.
  - Wagons roll over any drivable ground: firm footing with headroom, no fluids, and rises or drops of one block at a time. They climb steps smoothly, pass through grass and crops, and refuse water, treetops, fences and hazards.
  - Wagons drive straight across open ground instead of following the route's block-by-block staircase. On setting off, the depot pulls the route taut into long straights and rounds each bend. Every point of the road is checked against the wagon's own wheel footprint and one-block step limit, so it never cuts a pond corner, a tree or a cliff. The road is saved with the trip, so stowed travel and reloads follow the same line, and trips are timed along it, so diagonal journeys are shorter. Wagons also turn at most 12° a tick. They no longer snap to face a depot's bay on arrival or snap round on leaving it.
  - Skiffs get the same treatment. Fishing skiffs and Transport Skiffs row straight across open water instead of the route's staircase, with every point checked against the hull's footprint on the route's own water level, and the road is saved and timed with the trip. All hulls now turn gradually (skiffs at most 8° a tick): they no longer snap to face out of a berth, and a moored skiff finishes its swing while it loads.
  - Run several routes from one landing or depot: one per berth, so each Fishery Dock or Hitching Post opens another, up to five. Each route has its own destination, Send and Bring back samples, Return, Pause, Return home and Clear; two routes never share a destination. A new boat joins the linked route with the fewest boats. The landing menu's **Route 1 of 2 ▸** button and the hub's route button beside Source choose which route the controls edit; the hub's **Link route** adds a route on a free berth instead of replacing the one shown, and draws every route. Landings saved with one route load it as route 1. The hub's network messages are now `transport_hub_v6` and `transport_action_v4`.
  - Wear paths into the ground. Working wagons leave wheel ruts and porter Coglings leave footprints in grass, dirt, sand, gravel and clay, building up through four stages into a worn track and fading again when a route falls out of use. The marks are a translucent overlay, so the ground block is untouched; they have no collision, give way to anything built there and drop nothing. Short grass on the way is flattened; flowers, crops, slabs and paved or farmed ground are spared. `pathWear` in `riversandroots.json` turns it off, and the `riversandroots:wears_into_path` block tag sets which ground wears. Textures, models and blockstates come from `art/path_wear_assets.py`.
  - Fix a depot forgetting its route on reload when the destination depot stands at a different height, and a wagon on its way there forgetting which bay it was heading for.
  - Fix two reload bugs for routes that climb: a saved wagon route with a step up or down was discarded on load, and a destination depot forgot reservations from wagons whose home stood at a different height.
  - The Transport Hub plans roads beside rivers and draws them in amber. Each pair of depots gets its own bounded search, at most 24,000 cells, and found roads are cached, re-driven when nearby terrain changes and checked before every departure. A depot without a hub finds its own road.
  - The depot menu, hub checklist, fleet roster and status messages use overland wording.
  - The hub's network message is now `transport_hub_v4`, because route steps can climb and drop. Clients and the server must run the same build.
- Add the **Porter Hut** (the Carrier's Hut in earlier development builds), where Coglings carry goods on foot between nearby stores. See [the Porter Hut guide](docs/PORTER_HUT.md).
  - Set a hut with its back against a chest, a fishery or its Catch Store, or a Delivery Landing or Wagon Depot or its Cargo Store; its door faces the side you click. It uses that storage as a hopper on that side would: a fishery lets its catch out and takes nothing in, a Catch Store takes fish only, and chests, landings, depots and Cargo Stores take anything. A double chest is one store.
  - Right-click a hut with a Cogling to hire it; up to three work at one hut. Link it to another hut within 32 blocks (16 up or down) in the hut's menu or at the Transport Hub. The hut plans a footpath of up to 64 steps over firm, dry ground with headroom, one block up or down at a time, and re-plans it in small slices if it breaks.
  - Coglings carry up to 16 items per trip, and leave only when the far store has room. With **Bring back** samples they carry other goods home, or walk over empty-handed to fetch them. Goods never bounce: Bring back skips anything Send would take (so Send Any leaves it idle), and two huts cannot link to each other.
  - A blocked Cogling waits, the hut's status names what is in the way, and it looks for a way round every three seconds. A full store keeps a Cogling waiting with its load rather than dropping it. **Recall** turns everyone out for home, and they put their loads back.
  - The hut menu has a name, a Carry to list of huts in range, Send and Bring back grids, Bring back on/off, Pause, Recall, Unlink and Dismiss. The hub lists huts as footpath stops, draws footpaths in pale green, pairs huts only with huts, and edits the same link, samples, pause and recall, so both stay in sync.
  - What a Cogling carries decides how: rare or enchanted items held overhead, fish by the tail, fragile things cradled, tools over the shoulder, ore and stone on the head or as a tottering tower of crates, wood under one arm, produce in a back basket or on a yoke with two swinging baskets, blocks hugged or balanced on the head, and everything else in a crate or a shoulder sack. Grumblers drag heavy sacks; storytellers balance blocks on their heads; show-offs hold anything uncommon high. The pose depends only on the load, personality and Cogling, so every player sees the same thing. Props (sack, basket, yoke, rope) and the thatched hut come from `art/carrier_hut_assets.py`.
  - The hub's network messages are now `transport_hub_v5` and `transport_action_v3`: they carry up to 16 huts beside 32 landings and depots, each stop's sample grids, and Cargo tab edits. Clients and the server must run the same build.
  - Coglings no longer walk through players, mobs or each other. They keep right to pass head on, fall in behind a Cogling walking the same way, walk round anyone standing still, wait a step short of a doorstep someone else is using, and look for another way every three seconds. They never squeeze past a player: they ask the player to step aside, and the hut names who is in the way. They edge past a mob after twelve seconds, and past another Cogling only as a last resort after eight.
  - A Cogling arriving at a crowded doorstep asks the hut's own Coglings for room (shooing, pointing, bowing or calling out), and they make it: each steps aside to a free place by the door and returns once the newcomer is done. The first one asked may instead hug, high-five, shake hands, squabble, or take the load and carry it into the store itself, only when that is where it was going and the whole stack changes hands at once. Personality shapes the answer.
  - Coglings meeting on a footpath greet in passing or stop for a chat, banter, high five, handshake or hug. Hut-mates at a loose end chat, banter, play rock, paper, scissors, high-five, hug or squabble, and greet players who come near. Arms that are busy carrying stay busy: gestures use a free hand, and hugs, handshakes and handovers bring the two Coglings' hands together.
  - Idle hut Coglings stand 0.30 blocks apart on the doorstep, so three fit side by side without touching.
  - A hut runs up to three routes, each to a different hut, and each route needs a Cogling of its own. Linked routes are staffed in order, so with two Coglings a third route says **Needs its own Cogling**; spare Coglings take turns on whichever route has work, and departures alternate between routes. The hut menu's **Route ▸** button picks the route that Carry to, Unlink, Bring back, Pause, Recall and the sample grids edit. Huts saved with one route load it as route 1.
- Give the swaying Cogling's music notes a sound: it now whistles two short phrases, at its own pitch, instead of a hum. The four tunes are original synthesis (`art/audio/fishery/synth_whistle.py`), MIT like the code.
- Give every idle Cogling six more things to do: sit down for a rest (not in the rain), wind its own key, sneeze out a puff of steam, swat at a fly, dance a little jig (less often in the rain) and, on clear nights, gaze at the stars and trace a constellation. Each personality has its favourites and each has quiet sounds.
- Fix water voles getting stuck floating in rivers. A swimming vole with no covered bank in reach used to pick no destination and drift. It now heads for the nearest shore it can climb, preferring covered banks, then dry natural ones. It can swim straight to a bank its path search cannot reach, and climbs out onto a bank one block above the water.
- Fix herons multiplying without limit. Nothing ever removed a heron, pairs nested again every Minecraft day, and births were allowed whenever any free chunk lay within 64 blocks along the water, so numbers kept growing. Now:
  - A stretch of river (24 blocks around) holds at most `maxNearbyNestingHerons` herons, four by default, besides four per chunk. The setting was read nowhere before.
  - Nesting, hatching and natural spawns stop at the cap, and clutches fit the room left.
  - Over the cap, the birds that arrived last move on to a stretch of river with room or, if there is none, fly up and away and are gone. Out of a player's sight they simply go. A bird must be found surplus at two checks in a row, so a passing crowd moves nobody.
  - Named, leashed and spawn-egg herons, chicks, and parents with eggs or chicks stay.
  - Pairs wait three Minecraft days between clutches (was one), and young birds two days before their first (was half a day).
  - Spawn eggs and dispensers keep the old allowance: a full stretch takes one more bird while a stretch with room lies along the water.
  - A crowded existing world thins to the cap within about half a minute of loaded time. Lower the setting for fewer herons.
- Retire the Boardwalk Corner: a straight boardwalk does the same job. Corners in existing worlds become straight boardwalks with the same facing and water when their chunk loads, and corner items become boardwalks when carried. The corner's recipes and reward bundle are removed, so the Riverkeeper collection costs 22 Marks.
- Build boardwalks out like scaffolding. Use a boardwalk on one already placed and the new plank goes at the far end of that walkway, however long it is, so you can build across water from the bank. Clicking a side builds that way and turns the grain with a corner; clicking the top builds the way you face. Sneak to place one normally.
- Stand walkways on the riverbed. Boardwalks, steps and footbridge decks grow legs down through up to three blocks of water to the bed, and over deeper water a timber lattice arch springs from the legs on either side to carry the deck, sized to the gap: shallow for a short one, tall with diagonal webbing for a wide one. A deck reaching out from one side gets a braced bracket until the far side is reached. Legs and arches are free, drop nothing, follow the deck when it changes and are solid. A deck can stand at most 16 blocks from legs on the bed; further out it is refused, the item is kept and the action bar says why. Existing walkways get their supports when their chunk loads. Models come from `art/deck_support_assets.py`.
- Lay footbridges from the near end: the span starts at the block you click and runs three blocks away from you, instead of centring on it.
- Add the **Riverkeeper Railing**, the footbridge's rail on its own: three quarters of a block tall, along one edge of a path block, and as hard to jump as a fence. Use another on the same block to rail another side, so a corner can be railed on both. Breaking it returns one railing per side. Craft four from five sticks and a string.
- Add the **white-tailed eagle**. Where herons crowd a river, an eagle may arrive by day and stay, circling high over its stretch and perching on the tallest tree nearby. It hunts only the herons above `maxNearbyNestingHerons`, the ones that would leave anyway, never one the river has room for, nor a named, leashed or spawn-egg heron, a chick or a parent. It stoops, kills its bird outright in a burst of feathers, feeds on the bank and rests two to three minutes before hunting again. Hurt, it flies off and comes back. Eagles keep 96 blocks apart, don't despawn and have a spawn egg; `whiteTailedEaglesEnabled` turns arrivals off. The model is generated by `art/eagle/white_tailed_eagle.py`, with a Blockbench project and a labelled UV template. Its skin is pixel art painted in Blockbench: a pale buff head and neck, yellow bill and eyes, scalloped brown mantle, mottled pale coverts over blackish flight feathers, a dark underside and a white wedge tail ([preview](art/eagle/white-tailed-eagle-preview.png)). Each wing bends at the wrist: on a perch it folds in a Z down the flank, upper side out, with the primaries alongside the tail; in the air the hand spreads on the downstroke and flexes back on the upstroke, and folds right back along the body in a stoop. Taking off, the folded wings roll up off the flanks before the hands sweep out level with the back, and over a kill the wings droop forward to the ground. Its calls, hurt cries and strike are original synthesis (`art/audio/animals/synth_eagle.py`), MIT like the code.
- Crew gestures are now saved as a type, role and variant. Gestures saved by earlier builds are converted when loaded.
- Restyle Transport Hub route lines with the River Survey Table's overlay colours: available routes are a thin glowing pale blue (the survey's pool-edge blue), the route under the cursor brightens, and the selected route turns a slightly thicker gold (the survey's lodge and fish-patch golds). Widths are set in screen pixels, so lines stay fine at any GUI scale. Fix the beaded, white-looking selected route: a linked route was drawn a second time block by block over its candidate line, and its translucent glow doubled at every joint. Each stretch is now drawn once, with mitred bends.
- Tidy the Transport Hub:
  - Show each status once. The header now counts landings, possible routes and linked routes, and flags how many need attention; the selected route's status sits in the side panel, coloured like the survey's green/amber/red, with its next step written out instead of only in a tooltip. The map notice is kept for guidance and feedback, so a working route leaves the map clear. Fix "1 possible routes".
  - Label the map markers with the same A and B as the side panel, and give every landing with a route a small status dot.
  - Make Link route say what a click does: Link route, Change route, Keep route (cancels a pending change or release), or Linked when the pair is already saved.
  - Edit cargo in the hub or at the stop. A new **Cargo** tab shows A's Send and Bring back grids: click a slot, then pick an item from your inventory in the list that opens beside it (the item is copied, never taken), or right-click a slot to clear it. It edits the same saved samples as the stop's own menu, so a change in either place shows in both. The Routes tab shows the saved cargo. The server still accepts the old hub filter commands, now adding a sample instead of replacing all six.
  - Add a setup checklist to the Routes tab: route, worker at A, worker at B, crewed skiff, open water and cargo, each marked done, needed or not checked yet, with what to do on hover. It replaces discovering one blocker at a time.
  - Turn the Fleet tab into a roster: A's skiffs and nearby hulls in a selectable, scrollable list showing crew, cargo and whether each is at A, at B or on the river, plus a count of boats crossing unloaded river. Assign skiff and Focus act on the selected row.
- Give landings distinct names. A landing without a name, new or from an existing world, takes a river-flavoured one (Heron Wharf, Osier Staithe, …) that no loaded landing nearby is using; saving an empty name generates one again. Player-chosen names are never replaced.
- Name the destination in the landing menu ("To: Willow Quay") instead of showing coordinates. The name follows renames at the destination and is saved for when it is unloaded.
- Pick Transport Hub stops from searchable drop-down lists. The Source and To buttons used to cycle one stop per click; each now opens a list under the button with a search box (it matches whole words first, then name starts, then anywhere in the name, ignores accents and case, and also understands words such as "linked", "unstaffed", "wagon", "skiff" or a coordinate). Each row in the To list shows the stop's name and whether a route was found, is still being searched, or is beyond A's range, with its distance. Arrow keys, Page Up/Down, the wheel, Enter and clicks pick; right-click clears the search; Esc closes the list.
- Keep hub routes to one kind of stop: landings pair with landings, depots with depots. The server already refused mixed links, but the hub could still offer one: the To list now only lists stops of A's kind, choosing a new A picks a matching B, Shift-clicking a stop of the other kind explains why it is refused, and Link route stays inactive for a mixed pair.
- Rename the little clockwork crew to **Coglings** (one Cogling). The item, entity, subtitles, menus, hub, journal and guides use the new name. The item ID stays `riversandroots:river_crew`, so existing worlds, recipes, advancements and commands keep working.
- Give idle Coglings personality. A dockhand at a fishery, Delivery Landing or Wagon Depot that has stood idle for two seconds sometimes shades its eyes and scans the horizon, peers around with its hands behind its back, taps a foot with its arms folded, folds its arms, yawns, stretches, scratches under its hat, hums (with floating notes), dozes off at night and jerks awake, holds out a palm for rain, leans back with its hands behind its head, kicks a pebble or twiddles its thumbs, and it now blinks. Each gesture has left- and right-handed variants and a quiet sound cue. Personalities favour their own habits (grumblers tap and fold their arms, shy greeters twiddle, show-offs fidget most); time of day and weather decide what fits (no sun-shading at night, rain checks only in rain, dozing mostly at night). Gestures are scheduled from the worker's ID and the world clock, so clients and the server agree with no extra network traffic; work, social exchanges and damage interrupt them, with a short fade on the client. New model parts (folded arms, eyelids) come from `art/fishery_dockhand_assets.py`.
- Fix the Delivery Landing item tooltip, which described a removed sneak-use gesture and sent players to the hub for return cargo.
- Fix beaver construction pausing permanently in long-lived worlds. Player build-protection records now forget blocks that no longer exist, whatever removed them; a full record prunes stale entries before pausing, logs a warning, and resumes once records free up. The records use about a fifth of the memory.
- Write newly added options into existing `riversandroots.json` files while keeping players' values.
- Log the real mod version at startup.
- Stop saving a duplicate fishery route copy in chunk data.
- Vary the outline of large beaver ponds by location. Their wobble was derived from the bits of a block position that store its height, so every such pond at one height had the same shape.
- Track block and bucket placement with MixinExtras `@WrapOperation` instead of `@Redirect`, so other mods can wrap the same calls without a startup conflict.
- Name the Falling Timber entity, unlock the beaver access ramp in the recipe book, and accept any planks for the River Survey Table.
- Development: CI builds stamp the GitHub Actions run number into the mod version and jar name (`1.29.0+build.42`), and the uploaded artifact is named `rivers-and-roots-build-42`, so every downloaded build is distinguishable. Local builds keep the plain version.
- Development: restore the repository as a normal source tree, format all Java with palantir-java-format (verified bytecode-identical), share one column-key helper instead of 20 copies, and add CI that runs Spotless, JUnit tests and GameTests. Fix intermittent GameTest failures (about one full run in three failed): clear leftover animals and beaver colonies between batches, because beavers in later tests were joining colonies left by earlier ones; keep meals out of the timber hauling tests; and let the excavation test find a suitable terrain case at every test origin.

## 1.29.0 — cached route planning, fuller holds and return cargo

- Start direct, resumable multi-target breadth-first searches when a Transport Hub opens. Discover routes between nearby loaded landing entrances without waiting for a full ecological survey or survey-index pass. Publish usable connections progressively within a shared per-world work allowance.
- Share positive and negative route results between hubs using the same nearby endpoints. Bound the world cache to eight networks, retain active search progress when admitting new work, and reuse results without a fixed five-minute expiry. Recheck relevant water and endpoint changes, reject unloaded terrain and avoid chunk-loading tickets. Names and cargo edits do not discard route geometry.
- Replace heavy route outlines with thin glowing teal lines using the River Survey Table's shared highlight palette. Keep the shared camera controls, projection, viewport clipping and wider route click area. Named route choices still resolve overlapping lines before Link route saves the selection.
- Load all available unlocked skiff cargo slots through repeated physical parcels. Keep the existing 16/24/32/48/64 items per handover and 18/27/36/45/54 cargo slots; one handover is no longer a trip-wide limit. Capture a finite, component-aware allowance for each loading visit so continuous hopper supply cannot hold the skiff indefinitely. Available stock, real receiving space and normal item stack limits remain authoritative.
- Add separate A → B and B → A cargo choices in the hub's Routes tab, with a Sample picker, Use filter, Any cargo and an explicit Return cargo toggle. Samples are not consumed, item components are respected and each direction keeps its own filter. Changes apply to the next round trip. Move the hub's Pause/Resume, Return and Clear controls into Fleet alongside boat assignment.
- Let the same A-owned boat unload at B, collect B's matching supplies and physically deliver them home. Allow an empty outward collection trip when only B has eligible stock, and keep the fleet home when neither direction has goods. A's Range Tower covers that fleet's return leg; B does not need a second tower unless it originates its own long-distance route.
- Track delivered portions in landing and rear-store inventories so Any cargo in both directions cannot immediately circulate the same goods. Real manual, menu and hopper withdrawals retire those receipts, allowing deliberate withdrawal and reinsertion to send goods back. Preserve provenance, real cargo custody and in-flight parcels across saving, loading and migration; existing routes keep return loading off until enabled.
- Version the transport hub and action network channels for the changed payloads and provide update guidance for older clients or servers. Retain all 1.28 recipes, physical upgrade positions, module tiers, models, textures, audio assets, wildlife behavior and movement/animation timing. Add focused route/cache, cargo-capacity, round-trip, provenance and protocol regression coverage; executed results and practical limits are recorded in VALIDATION.md.

## 1.28.0 — clear landing orientation and reliable river deliveries

- Give the Delivery Landing a copper direction arrow on a teal deck inlay, a teal river-facing edge and copper front-post caps, with dark rear markings for its Cargo Store side. Normal bank-to-water placement follows the player's view and checks clear adjacent water; existing saved facings keep their meaning. Native material geometry keeps the original deck/worker collision and raster textures unchanged.
- Add a guarded Face water control to the landing menu. An idle bare landing can turn towards another clear water side without replacing its inventory, name, generation or worker. Assigned or incoming boats, attached docks/upgrades, unavailable workers and active/carrying/walking workers block rotation. Existing worlds are never rotated automatically, and empty-handed sneak interaction still clears the cargo filter.
- Start Transport Hub surveys from a nearby landing's usable water entrance, avoiding an unrelated pond beside the desk. Give transport surveys a 320-step reach to match the Range Tower while retaining the Survey Table's normal limit. Periodically refresh open sessions so newly connected or normally loaded water becomes visible.
- Accept fully observed local routes within partial large-basin surveys and reuse a matching valid hub route when loading. Check actual route cells against loaded terrain. Preserve searches and published geometry across harmless bank/plant updates, recheck changed water within bounded work, withdraw genuinely blocked routes and immediately reject unloaded chunks. Keep route search and maintenance budgets separate so maintenance cannot starve route discovery.
- Draw possible routes as outlined cyan screen overlays using the same camera projection as route selection, keeping the actual water path legible over the world view. Explain that the hub is the planning desk and Delivery Landings are the endpoints. Restore live readiness details after brief action feedback, including specific missing-worker, occupied-receiving-berth, filter and blocked-contact statuses.
- Let a source load a smaller parcel when the destination can only fit part of the normal amount, leaving the rest in source storage. Recheck available space at pickup and receipt. Real dockhands still walk to physical hand contact; parked unassigned hulls count as occupied receiving water. Cargo remains conserved through loading, travel, receipt, return and interruption.
- Retain recipes, module effects, physical upgrade positions, all other models, raster textures, licensed sounds, crew personalities and normal movement/animation timing. Add targeted placement, loading/recovery, partial-parcel, route-discovery and maintenance regressions plus a native landing resource audit. Executed validation and its limits are recorded in VALIDATION.md.

## 1.27.0 — shared planning camera, route previews and usable assignments

- Extract one shared camera lifetime, interpolation and input implementation for the River Survey Table and Transport Hub. Both screens now expose the same tilt/home/zoom buttons, T tilt toggle, H/Home reset, WASD/arrows, Shift boost, Q/E rotation, wheel/keypad zoom and left/middle/right mouse gestures. Preserve loaded-terrain bounds, the player's body, camera/HUD restoration and the existing movement/animation tick rates.
- Chart possible connected-water routes between nearby landings before linking them. Schedule bounded all-pairs preview work through the hub's existing per-world allowance, retain source-specific range limits and reject unloaded or obstructed water. Route lines can be clicked; named directional choices resolve shared stretches and reverse directions before Link route confirms the selected connection.
- Add a name field and save control to the Delivery Landing inventory. Persist plain-text names of up to 48 characters and use them in the planner; an empty saved name restores the default. Validate edits against the actual open landing menu and current block identity.
- Use one authoritative skiff-assignment check for Fleet observations and the assignment command. Accept an empty, crewed, unassigned Transport Skiff within four horizontal blocks of a free berth's mooring water, at the right water height with a physically clear approach. Give specific reasons for missing crew, cargo, another assignment, occupied/reserved berths, wrong water level, unavailable hulls and blocked water. Assigned boats travel into position through checked water.
- Keep existing recipes, tiered speed/capacity effects, physical upgrade layouts, models, textures, licensed sound files and saved transport cargo unchanged. Add camera-input, route-selection, route-preview, naming and assignment regressions; executed results and practical limits are recorded in VALIDATION.md.

## 1.26.0 — Transport Hub, cargo fleets and upgrades

- Add a craftable Transport Hub with a real overhead world-camera planner using the river survey's camera rig and bounded connected-water scanner. Numbered landing markers, source/destination selection, cargo filters and a Fleet tab replace waybill interaction. Preview actual connected routes between linked empty landings before supplying workers, boats or cargo, sharing bounded work with the hub survey. Preserve the player's body position and restore camera/HUD state on exit, damage and screen changes.
- Add a separate Transport Skiff recipe, entity type and cargo appearance: a larger dark timber hull with teal/copper trim, storage and a jib crane, retaining the original worker scale and physical handover positions. Keep the original skiff item/recipe as Fishing Skiff and restrict new fishery adoption and delivery assignment to their appropriate hulls.
- Add two visible module sockets to the right of the transport inventory. Speed I–IV gives 1.2×/1.4×/1.6×/1.8× cruise multipliers. Capacity grows from 18 base slots to 27/36/45/54, with parcel limits of 16 base and 24/32/48/64 items. Prevent capacity removal/downgrades from hiding occupied cargo rows, and retain modules through saving and safe recovery.
- Expand a Delivery Landing from one berth to five using the existing Fishery Dock blocks, with up to two contiguous extensions on each side. Track each supplied boat's journey separately, reserve real destination berths and let the shared landing worker handle individual arrivals.
- Add a four-turret Delivery Range Tower directly above the landing for 160→320-step outgoing routes, a rear 27-slot Delivery Cargo Store, and a Loading Crane above that store for 20→10-tick pickup/deposit handling. Their dark timber/teal/copper materials distinguish them from fishery attachments.
- Preserve real cargo ownership through source pickup, worker/boat hand contact, travel and receiving storage. Preserve loaded-water checks, physical collision recovery, mooring ropes, personalities, gestures and animation sounds; retain normal movement and animation timing while routing decisions use the shared bounded AI allowance.
- Keep existing 1.25 delivery boat identities, crew, inventories and handover receipts while migrating their hull/menu to transport. Read existing one-boat landing routes into the new fleet representation. Existing fishing fleets and ordinary old skiff items remain fishing hulls.
- Retire the River Waybill recipe, unlock and Creative entry while retaining the saved item ID. Survival players can sneak-use an old waybill on the hub to recover two paper and one string. Existing routes retain their landing data and local survey compatibility.
- Add native geometry/material sources, distinct module icons, recipe-book entries, tooltips, physical-layout instructions and exact recipes in `docs/RIVER_DELIVERIES.md`. Native model previews are labelled geometry inspections, not in-game screenshots. Executed validation and limitations are recorded separately in `VALIDATION.md`.

## 1.25.0 — working river deliveries

- Add craftable River Skiffs and River Crews. Place an empty hull in open water and use a crew item to seat its operator; hire a fishery dockhand separately. New fisheries adopt player-supplied boats at connected berths and no longer create free fleets or replacements. Partly staffed fisheries can work without filling every upgraded berth.
- Add waterlogged Delivery Landings with visible decks/posts, 27-slot real inventories, hopper/comparator support and separately hired workers. A reusable River Waybill links source, destination and one supplied crewed skiff; a held sample sets an item/component-aware cargo filter without consuming the sample.
- Plan modest delivery routes through real surveyed, connected, loaded surface water, up to 160 steps on one water level. Spread bounded route work through the existing per-world AI allowance. Pause safely for absent destinations, full inventories, blocked approaches and unloaded terrain.
- Animate source pickup, walking, personality-driven greetings, physical worker-to-boat handover, curved travel, boat-to-worker receipt and destination deposit. Generic items travel in a visible open parcel; actual inventories and saved transfer receipts govern each contact. Retain distinct fish tray positions, crew identities, ropes, collision reactions and existing animation sounds.
- Add landing controls for pause/resume, return and safe route clearing, with destination, filter and live progress. Clearing an empty home route releases its boat for reassignment. Safely packed skiffs and decommissioned workers retain names and crew identity.
- Put successful catches into skiff cargo while fishing. A short catch lift and reel/splash cue follows actual insertion. Full cargo holds pause further catch progress. Returning dockhands withdraw existing fish; docking no longer mints the catch.
- Persist catch progress and receipts through cancellation and reload. Preserve an already-earned, unsettled 1.24 returning catch with a one-time migration ledger, and retain existing saved fleets without requiring players to craft them again.
- Add recipe-book entries, native models made from existing materials, item tooltips, River Journal notes and a complete setup/recipe guide in `docs/RIVER_DELIVERIES.md`. Exact executed test results and compatibility limits are recorded in `VALIDATION.md`.

## 1.24.0 — animation sounds and skiff recovery

- Added corresponding sounds for all 17 heron phases, 17 beaver activities and 8 water-vole activities, including quiet idle/rest/breathing layers and real movement contacts.
- Completed every crew social role/variant, all four collision reaction timelines, physical handover stages, dockhand walking/unloading, fishing cast/retrieve, rope settling/unmooring and pennant flutter.
- Retained the 64 licensed recordings and added 26 named vanilla event aliases: 53 sound events with subtitles. Crew voice pools now include small, pitched villager reactions. Minecraft sound recordings are referenced from the installed game, not included in the mod.
- Bound sound cues to animation contacts, real movement and actual item transfer; duplicate, interrupted, paused and restored actions cannot release a burst of old sounds. Quiet breathing pauses before and after beaver snores.
- Isolated the custom injury/death sound packets and snore choices from gameplay random streams while retaining Minecraft's lifecycle timing.
- Restored the visible bump-and-tumble reaction before final-berth recovery. After the contact, the boat continues its bounded recovery instead of repeatedly restarting the reaction.
- Corrected crowded-dock clearance where search padding could trap a hull despite a physically passable gap. Normal passing retains its wider clearance and every step still uses solid swept collision checks.
- Added physical nearby return-to-berth recovery for saved/replacement boats that have no active trip, preventing the fleet from waiting indefinitely for an off-mooring hull.
- Added deterministic regressions for the reproduced missing collision, narrow-gap and no-plan failures, plus five-boat repeated voyages and displaced returners. The existing saved-return regression now uses one real fleet controller instead of competing manual and automatic movement.

## 1.23.0 — Sounds of a living river

- Add 64 distinct short mono Vorbis clips across 27 registered sound events, with multiple recorded takes or excerpts for every event and English subtitles.
- Add real grey-heron calls, reaction cries, wing flaps following flight phases and water-strike splashes.
- Give beavers stylised chattering/reactions, gnawing, eating, soft post-meal snores and tail-splash audio. Give water voles quieter squeaks and nibbling.
- Give existing fishery personalities stable individual voice character, alternating short social phrases, occasional idle murmurs and actual-contact handover cues. Add collision surprise/recovery grumbles and player greetings with cooldowns.
- Add movement-gated paddle strokes, occasional wooden hull creaks, paired bump sounds and one-shot mooring settling. No stationary paddle loops.
- Use independent per-entity audio clocks and explicit packet seeds, avoiding additional gameplay/world random draws for the new sound choices. Preserve movement and animation tick rates, use loaded local state and respect Silent/mute settings.
- Add independent wildlife, crew and skiff volume multipliers. Include all online source attribution, exact edit records and portable source-processing scripts.
- Recover a final curved docking approach when its intermediate target is blocked by an already moored neighbour. Keep hull collisions, physical travel, save/reload continuity and the original earned-return clock intact.
- Validate gameplay regressions, native Minecraft sound parsing/decoding and OpenAL playback; see VALIDATION.md for exact executed results and limits.

## 1.22.0 — familiar crews and water voles

- Give each skiff operator and dockhand a saved personality, nickname, outfit variation and accent colour. Existing workers receive deterministic individual identities; custom entity names retain priority.
- Weight the existing greetings, conversations, catch displays and mock arguments by four lasting temperaments, with independent reply variants and finite work pauses. Add empty-handed sneak interaction to inspect a worker.
- Add water voles with three original coats, continuous scurrying/swimming/peeking/nibbling animations, real single-item food carrying, safe vegetation clippings and damage escape.
- Tie natural and supplemental vole arrivals to connected, covered freshwater banks, a configurable local population cap and loaded terrain. Existing planted habitat baskets contribute shelter beside traversable bank routes.
- Add craftable hollow waterloggable burrows, safe dry entrance navigation, and sparse natural shelters restricted to new, unprotected generation chunks.
- Reuse the shared animal pathfinding allowance; stagger bounded habitat decisions, retain active paths and briefly remember unreachable destinations. Movement and visual animation retain normal tick rates.
- Add field notes for voles, foraging, burrows and crews, plus focused gameplay, persistence, generation and visual validation. See VALIDATION.md for measured results and testing limits.

## 1.21.0 — Riverkeeper building collection

- Add weathered boardwalks, corner modules and four-tread steps, with reusable collision shapes and waterlogging.
- Add a single-item three-block footbridge and a usable 3-by-3 viewing hide, with real local multiblock parts, checked placement and conserved dismantling drops.
- Add editable standing/wall marker signs, planted rush baskets and floor/hanging lanterns. Baskets use the existing reed habitat classification; crouched hide visitors do not trigger ordinary heron startle.
- Add dyeable, removable boat pennants with saved attachments, item conservation and client-only interpolated flutter.
- Add nine affordable reward offers, inexpensive crafting recipes, recipe-book unlocks and Creative catalogue entries. Existing equipment prices and task payments remain available.
- Include focused gameplay regressions and model/resource validation; see VALIDATION.md for the exact results and limits.

## 1.20.0 — responsive wildlife, earned Marks and social crews

- Release exposed shelter, unreachable nest routes and invalidated fishery raids so herons cannot repeatedly monopolise movement without progress. Keep successful shelter and sleep, with quiet living gestures.
- Award 5 Marks for each verified local task and 10 for Living River; retain quality-uplift credit as an additional reward. Persist physical-contribution receipts across overlapping tables, changed ranges, regression and reload. Backfill previously completed goals after fresh verification.
- Reduce equipment prices to 10/12/16/20/12 Marks and forage to 4. Show task earnings and pending quality-uplift credit separately.
- Add eight varied paired social actions for skiff operators and the dockhand, including random endpoint conversations, with finite holds and interruption recovery.
- Animate one continuous fish from tray through both characters' hands into the worker's carrying pose. Transfer real inventory only at contact; preserve cargo and delivery receipts through reload and damage.
- Articulate the dockhand's existing head/hat separately while retaining its material palette. Keep separate cod/salmon tray positions, boat collisions, mooring ropes and 1.0–1.3 blocks/second cruising.
- Add focused regressions, production compatibility checks and native model/pose evidence. Exact final counts and limits are recorded in VALIDATION.md.
- Include a proposed feature roadmap in docs/NEXT_FEATURES.md; no roadmap feature is silently added to this release.


## 1.19.0 — Busy docks and living riverbanks

- Wake resting or sleeping herons immediately on damage and retry initially obstructed escape flights. Replace repeated deep-water jump requests with bounded buoyancy and real bank/flight recovery, including at night; prevent resting in unsupported deep water.
- Add curious head-cocking and bill-wiping gestures, with individually varied later routine orders and smooth wake-to-takeoff animation.
- Add a Fish view to the River Survey Table using the actual patches discovered by its linked sustainable fisheries. Show gold water footprints, habitat abundance, catch multipliers and focusable coordinates, refreshed from loaded station data without extra river scans.
- Give skiffs independent clocks and 1.0–1.3 blocks/second cruising. Physical hull collisions produce safe recoil, different crew tumbles, recovery and four annoyed gesture variants, then resume the existing journey.
- Settle each boat's earned catch when that boat returns. The dockhand can immediately collect it while the rest of the fleet remains away. Saved receipts and fractional credit prevent duplicate catches.
- Draw sagging mooring ropes from stern cleats to the actual post on each corresponding berth. Render mixed cod/salmon cargo in separate tray positions.
- Give each beaver a saved eight-unit construction bundle, filled by physically visiting its stockpile. Work spends carried materials; raw tree hauling/depositing remains separate and conserved.
- Replace the lodge's central vertical mud liner with a contour fitted beneath the original stick mound. Local multiblock collision follows the same mesh across a 3×3 footprint and upper roof layer, with a usable entrance, safe legacy migration and one-item dismantling.
- Preserve the 1.18 AI decision caches, shared pathfinding budget, ecological safeguards and normal movement/animation tick rates. Existing fishery recipes and upgrade positions remain valid.

## 1.18.0 — Less repeated animal AI work

- Corrected heron route starts at shallow/deep boundaries and planned around real moored skiff hitboxes; preserved restored raid deadlines and actual strike distance.
- Cache the shared 625-cell beaver tree-selection scan and immutable construction-material classifications with bounded world-specific storage. Invalidate affected entries after terrain, player-provenance, chunk and data-pack changes; retain fresh uncached protection checks before every real gnaw and final tree felling.
- Cache heron shallow-water and bank classifications, persist candidate lists across path-budget deferrals, reuse usable active routes and apply short cooldowns to unchanged failed destination searches. Preserve dynamic collision checks and retry after relevant habitat edits.
- Reuse beaver collision samples within each path search and valid waypoints within their current context. Keep bounded failed-work-destination memory, invalidate it when terrain or the animal changes, and preserve ongoing paths and access-repair state when a search is postponed.
- Stagger expensive decisions between individual animals and add a shared per-world pathfinding allowance: 16 new searches per tick by default, configurable from 1 to 128. Movement, steering, reactions and animation continue at normal tick rates. A deferred request never authorizes destructive access clearing.
- Add optional per-dimension cache, scan, collision and pathfinding counters with aggregate timings through `/riversandroots performance`. Diagnostics are disabled by default; start, status, dump, stop and reset commands support controlled follow-up profiling.
- Verify existing reed-bed shape reuse and retain its boat-versus-living-entity collision behavior. Apply no new reed shape construction or animation changes.
- Record controlled work reductions: 200 repeated tree selections use one 625-cell scan instead of 200; 19,200 heron habitat queries use 192 classifications; a 1,152-transition replay reduces collision probes from 3,408 to 1,487 with matching decisions. These are fixture measurements, not whole-world TPS predictions.
- Include analysis of both supplied Spark captures. The newer 1.17 recording already reports approximately 20 TPS; the older recording's inconsistent call-tree totals are treated as investigation leads. Preserve existing watershed, restoration and fishery processing behavior.

## 1.17.0 — Live fieldwork and a working dock crew

- Tracked local restoration tasks now recheck their loaded work sites and update the survey table, world markers and top-right panel while the player works. Whole-river quality and rewards still require the connected-reach survey.
- Fixed stale shallow-riffle progress after riverbed changes. The task measures one-block-deep water over Riffle Gravel or natural gravel at its marked sites, including reversals when suitable habitat is removed.
- Replaced the fishery's visual-only skiffs with persistent entities, each with a hitbox, 20 health and a nine-slot inventory. Right-click opens cargo; sneak-use a plank repairs four health. Real cargo and its item components survive saving, collection and hull destruction.
- Added a matching little dockhand with 12 health who walks along connected docks, lifts up to 16 fish from a moored skiff, carries them home and unloads into the fishery. Right-click retrieves a carried catch; full storage or a broken path keeps that catch safe until it can be delivered or collected.
- Catch is granted once into returned hulls and transferred through actual worker inventory. New trips wait for unloading. Confirmed crew destruction starts a 30-second replacement delay; an unloaded entity is never treated as a missing replacement.
- Kept slow independent curved journeys, existing recipes, dock positions, scanner bonuses and the sustainability gate. Cancelled trips return surviving hulls along checked water; unloading and reloading do not teleport boats or create catch.
- Existing stored catches and earned fractions survive the update. Older virtual fleet plans restart with real entities. No additional crafting is needed for an existing 1.16 fishery.

## 1.16.0 — Riverfront fisheries

- Slowed skiffs to relaxed cruising with eased acceleration, safe curved turns, small water-only detours, independent pauses and gentle mooring turns. Paddle speed follows actual travel.
- Added a required central Fishery Landing one block forward and one block below the bank core, plus two ordinary waterlogged dock extensions on each side. Boats now moor afloat in front of their own berths.
- Rebuilt and retextured dock decking, piles, ropes and mooring posts; deck and posts remain above water. The central step meets the bank building.
- Removed main-building tier progression. Legacy IDs preserve inventories and use one core geometry; old tier recipes/Creative entries are removed and old buildings drop the current core.
- Connected berths supply fleet capacity, up to five. The scanner finds up to six separated terrain-derived fishing patches, directs boats to them and applies a bounded 1.25–1.50× patch catch bonus.
- Nearby idle cod/salmon can receive short loaded-water navigation nudges toward multiple patches, with crowd, activity and cooldown limits.
- Added landing crafting and retained the three existing module recipes. Existing fast plans restart; stored catches and earned fractions remain.
- Added regression checks for safe curved hull motion and speed, water-level connections, legacy migration, actual crafting, same-count berth relocation, scanner dispatch/accounting and fish attraction.


## 1.15.0 — Dockside life

- Independently seeded skiff routes, departure delays, speeds, mid-route pauses, cast timing and fresh plans each trip. Reach limits use measured connected water, capped at 200 steps. Correct paddlewheel direction. Longer journeys use longer return times; catches are committed only after the fleet returns.
- Four placeable side docks (two per side), a scanner canopy directly above the core, and a rear catch store. Exact physical connection controls benefits. Legacy tier IDs, existing catches and earned fractions remain supported. Scanner canopy covers the catch against heron raids; the catch store adds 27 hopper-accessible slots.
- Rebuilt fishery/skiff/paddle meshes with hidden and overlapping coplanar faces clipped from the solid union. Native material references preserve the established timber, reeds, wicker, copper and patina palette.
- Recovery from orphaned and interrupted heron fishing phases, bounded fishing tasks, damage escape, parent-only nest defence and vanilla-style footstep/jump egg trampling.
- Four-heron resident chunk cap, bounded migration along connected loaded freshwater, destination reservations, and capacity checks for natural, supplementary, spawn-egg and hatch pathways. Full or unsuitable surroundings prevent new clutches and arrivals.
- Heron wing frames compensate the mesh and body rotation during flight. Faster cruising flaps and rapid braking strokes before landing.
- Beavers pick up one eligible dropped wooden/plant item at a time while their timber/mouth is free, carry it to a dry lodge-side or shoreline meal site, sit upright and eat with both front paws and real item particles. Filled containers are protected. A four-item sitting is selected 25% of the time when enough food is available, followed by a 3–5 minute game-time nap with breathing, closed eyes, occasional snoring and floating Zzzs. Danger interrupts sleep.

## 1.14.0 — Living rivers and sustainable fisheries

- Scale supplemental fish population targets and replenishment continuously with measured river quality; healthier reaches support larger schools and more heron interest, with bounded loaded-terrain work and local caps.
- Add smoothly blended freshwater colour, healthy ripples and daylight bank insects, and poor-water silt and algal flecks. Preserve biome influence, ordinary ocean/cave/roofed water and client lifecycle cleanup.
- Add four Sustainable Fishery tiers with tooth-based recipes, Creative/Search entries, 27-slot storage, hopper extraction and comparator output. Require a fresh measured connected survey at quality 80 or higher; quality, real zone size and machine tier determine catch output, with a shared allowance for nearby overlapping stations.
- Animate log-float clockwork skiffs with copper paddlewheels, reed hats, casting rods, bobbers and returning catches. Deposit fish only after the loaded-time trip; pause on blocked routes or full storage and cancel unearned work when quality drops.
- Add a real heron approach, inspection and beak-strike raid that removes one stored fish and respects line of sight, mobGriefing and theft cooldowns.
- Clear safe trees across the entire enclosed unfinished-colony area, including dry interior islands and trunks above low work. Preserve five-cut felling, physical timber deliveries, bounded saved scans and player protections; keep exterior woodland and established colonies intact.
- Fill the top two-pixel seam in reinforced mud when any real block covers it. Use matching full-height collision, update on neighbour changes, repair loaded legacy stacks, and preserve exact supplied timber geometry/UVs and vanilla mud material.

## 1.13.0 — Beaver route recovery, bank ramps and physical wood cuts

- Keep valid work and hauling detours active; measure actual route advancement rather than counting repeated bobbing or side-to-side motion as progress. Retain bounded failed-approach memory and remove the repeated haul-destination reset that restarted blocked routes.
- Let genuinely stalled workers request small, supported access repairs during construction. Paid ACCESS work uses only timber already in the shared Stockpile and preserves pending carried loads through repair and reload.
- Add the Beaver Access Ramp, with matching quarter-step collision, official mud and the original full-length cross timbers. New plans can add spaced ramp pairs to two-block-high managed walls; access additions never cut the retaining seal or occupy the planned pool. Add its recipe, loot, Creative and search entries.
- Replace the lodge's rectangular internal mud box with separate tapered wall panels and a vaulted shell. Preserve all 42 original exterior elements and their exact log UVs; keep a real open chamber and aligned entrance with tested world collision.
- Rebuild all 64 gnawed-log models using their exact vanilla log parents, bark, end grain and matching stripped wood. All four stages now have progressively deeper circumferential 3D cuts, with matching physical shapes on X, Y and Z axes.
- Correct all eight fourth-stage Creative icons, which previously selected the third-stage model. Preserve existing fragment collection, fifth-gnaw felling, wood species and saved gnaw counts.

## 1.12.0 — Creative catalogue, natural dam profiles and reliable pool rises

- Added the Rivers and Roots Creative tab and search entries for all current items and all 21 custom blocks, including lodges, dams, openings, reinforced mud, stockpiles and forage caches.
- Added 32 placeable gnawed-log variants covering eight woods and four stages, plus a functioning pool-water bucket. Creative gnawed logs do not grant free tooth fragments; manually placed pool water retains player provenance.
- Removed coplanar mud-binding and timber faces in assembled dam openings. Preserved the supplied full-size log geometry, face UVs, original atlas, official mud references and the continuous submerged passage.
- Gave newly planned dams bowed bodies, differing upstream/downstream contours, broader lower timber toes and varied upper courses. Retaining banks now vary across their length and height while keeping continuous supported containment.
- Prioritised bounded one- and two-block-rise profiles before the useful-existing-pool fallback. Added actual planner and source-water checks for both rises, save/resume and ownership-preserving recession.
- Replaced repeated whole-boundary fill scans with bounded containment verification. Filling waits for completed construction and loaded retaining terrain, checks every new layer, pauses at protected or changed lower cells, and records ownership only after successful water placement.
- Added immediate retaining-block change handling and retained gradual drainage that preserves original water and later player edits. Existing completed structures keep their placed layouts; existing opening blocks receive the visual fix.
- Charged unavailable and protected drainage cells to the shared work allowance, so paused recession cannot repeatedly scan an entire pool without spending its tick budget.

## 1.11.0 — Stockpiles and complete colony construction

- Added an incremental prerequisite scan of the actual construction and fill footprint. Workers fell its safe natural trees through their normal five gnaws before bank, dam or lodge placement; detached leaves remain light vegetation and unrelated woodland is retained.
- Added a shared, saved Stockpile with Empty, Low, Stocked and Overflowing models built from the original two-block timber. Every collected load is physically deposited; actual successful structural work spends the shared supply. Filled stockpiles keep their timber in their dropped item.
- Made gnaws one through four always produce the small mouth log. Only successful fifth-gnaw felling produces the full trailing log. Removed random oversized pickups and phantom carried wood after delivery or construction.
- Added reinforced mud with visible skewed horizontal timbers and official Minecraft mud. Mud may reclaim only original water columns no deeper than two blocks and no farther than two orthogonal columns from original dry shore; deeper or offshore support uses structural dams.
- Rebuilt planned dams from solid blocks with a contiguous submerged 2x1, 2x2 or 3x2 passage as river width/depth permit. Outer rim masks and parallel side abutments keep the centre clear through the full dam thickness.
- Added bounded saved-dam upgrades that open the passage before solidifying former submerged sills, preserving protected/changed cells and exact pool ownership.
- Reworked approach positions around actual collision heights, mud ledges, broad stockpiles, changing terrain and water exits; retained player-structure and high-resistance block protections.
- Added bounded searches for reachable breathing surfaces. Loaded workers can leave submerged roofs, refill their air naturally and resume delivery; swimming commands no longer keep replaying a stopped route.
- Retained the Good river-quality attraction requirement, survey-table neutrality, supplied lodge model, original timber atlas, heron features and the pinned Minecraft/Fabric target.

## 1.10.0 — Beaver timber journeys

- Added synchronized hauling, full-log dragging and depositing states after successful tree gnaws. The load uses the supplied dam/lodge timber geometry and unchanged texture, with a proportional mouth load normally and an original-size two-block log on one in six adult pickups.
- Made gathered timber available only after the worker physically returns to a dam or lodge site and deposits it. Full loads move more slowly and supply more construction material. Driftwood follows the same delivery cycle. Pending loads persist through interruption and saves.
- Expanded each eligible trunk block to four persistent gnaw stages, including a deeper fourth-stage notch. The fifth successful gnaw animates a bounded connected tree falling, then releases its ordinary loot; cutting the second trunk block leaves the stump.
- Preserved neighbouring rooted trees, individually placed foliage, structural logs, claims and strong blocks during felling. Falling pieces retain their animation progress and pending drops through reload, with a per-world cap and no terrain mutation at their landing positions.
- Removed survey tables from beaver construction provenance and nearby-building checks, including legacy placement records, while protecting the actual workstation from removal, replacement and flooding. Tables no longer trigger the habitat damage warning.
- Centralized immunity for blocks with blast resistance of at least 6, including cobblestone and obsidian, plus block entities and redstone sources. The narrow path-clearing exception cannot bypass it.
- Fixed stale pond-water ownership cleanup when a player replaces managed water with a protected block.
- Retained healthy-river attraction, adaptive colony planning, existing colonies, the supplied dam/lodge artwork, original log atlas and vanilla mud references.

## 1.9.0 — Healthy rivers, adaptable beaver colonies

- Made local connected river condition the main attraction requirement: 60/100 by default, using the existing restoration score within 48 water steps. Forage and survey share one bounded server assessment and show the score, target and restoration advice.
- Expanded forage water reach to 12 blocks and a wider vertical window; tree canopy no longer disqualifies freshwater. Survey choices prefer water in the selected connected reach and carry the reviewed entrance into placed caches.
- Added finite alternatives for dam positions and pool layouts. Compact terrain-following pools and smaller rises are attempted before larger impoundments; a useful existing pool does not require an arbitrary quantity of added water.
- Expanded supported lodge foundations, soft-soil cutting and approaches; added deeper real-bed checks and supported repairs to openings beneath retaining banks. Unsafe, protected or uncontained plans still fail with a reason.
- Replaced the blanket 96-block colony exclusion with a small living-space separation and actual planned-footprint conflicts. Increased the default local population cap to 12 and broadened table bank sampling to up to 96 candidates.
- Removed natural trees as a separate attraction veto. Workers search more broadly for accessible trees and can collect loose river driftwood when they need construction material.
- Aligned planning and actual construction for dry flowers, cane and other light habitat plants; retired superseded planting records so pond recession can restore displaced plants.
- Distinguished player-planted trees and restoration soil from structural building logs; tree provenance survives saves and recognised buildings remain protected.
- Reused eligible failed unbuilt colonies and surviving workers. Explicit retries wait for a pending quality assessment and run once; ordinary inspection does not restart a failed plan.
- Preserved the supplied lodge and full-size dam artwork, official vanilla mud references, existing built habitats, water ownership, protection hooks and bounded tick processing.


## 1.8.4 — Full-size dam timbers

- Rebuilt all four dry dam layouts and four submerged layouts using the supplied 4 × 4 × 32 log at its original scale and UV mapping.
- Added overlapping full-length logs with varied gentle rotations and official Minecraft mud packed into the gaps.
- Recessed the full-size submerged timbers into the foundation so the existing swimming sill remains clear above two model units.
- Added reload-aware dam mesh loading using the existing lodge renderer, with matching inventory display transforms.
- Retained the supplied lodge artwork, dam collision and water behaviour, colony construction, and survey systems.
- Included the editable dam projects, reproducible generator, connected-structure preview and current validation evidence.

## 1.8.3 — Your lodge model

- Replaced the generated lodge mound with the user-supplied Blockbench lodge geometry and log UV mapping.
- Added client model loading for the supplied free rotations, retaining Minecraft 1.21.1 and Fabric compatibility.
- Used the official `minecraft:block/mud` atlas material for gap filling and the interior lining; the custom mud image embedded in the source project is not used.
- Preserved the lodge block identifier, saved facing, existing colonies, construction behaviour and all dam artwork.
- Included the adapted editable Blockbench project, original JSON reference, reproducible importer, rendered exterior/interior views and current validation evidence.

## 1.8.2 — Natural lodge mounds

- Reshaped both lodge variants around the broad base, tapered slopes and uneven dome in the user's reference images.
- Replaced the upright log courses and square roof with overlapping inclined branches, irregular crossed sticks and recessed mud patches.
- Recessed the entrance and retained a clear approach sized for the adult beaver, with all four saved facing directions supported.
- Reused the supplied log atlas unchanged; the reference photos serve as design inspiration and are not embedded in the mod or source bundle.
- Removed the three obsolete full-height backing blocks from new lodge construction plans so the completed structure has the mound silhouette.
- Added a bounded, restart-safe correction for legacy colony backing, using saved LODGE work entries, completed progress, exact positions and block states, and the existing player/protection safeguards.
- Preserved the layered dam artwork, submerged sill, chamber collision shape, retaining dams, pool ownership and adaptive engineering from the previous release.
- Updated the editable Blockbench lodge models, reproducible generator and actual-model previews.

## 1.8.1 — Layered logs and mud

- Rebuilt the dam and lodge models around the user-supplied long-log texture and its bark/cut-end UV layout.
- Added varied arrangements of staggered logs, crossing branches and recessed Minecraft mud between the wood layers.
- Added four dry dam layouts, four matching low waterlogged layouts, and two lodge layouts for every entrance direction.
- Kept the submerged row within its thin swimming sill and retained a clear lodge interior and entrance.
- Preserved saved block identifiers, collision shapes, water behavior, construction work, colony planning and the adaptive engineering changes from 1.8.0.
- Included the original texture/model reference, a reproducible asset generator, editable Blockbench models and rendered model previews.

## 1.8.0 — Beavers reshape their banks

- Added bounded lodge-site adaptation: supported mud foundations, modest natural-soil excavation and short stepped approaches when a bank lacks a ready-made platform or access route.
- Preserved the actual earthwork sequence in colony construction queues, including excavation before later structures at the same position. The survey validates the same ordered work without changing the world.
- Broadened the shared forage-aware anchor search to follow a wider range of nearby river bends while keeping the forage bank outside the raised basin.
- Raised the supported main-channel span from 15 to 21 blocks, with matching real dam geometry and unchanged containment checks.
- Made timber selection check a complete path to a usable gnawing position. Workers reconsider stalled tree targets instead of holding an inaccessible tree indefinitely.
- Replaced the first-128-bank sampling limit with bounded representatives across the full observed reach. Assessments prioritise loaded terrain, check up to 24 alternatives and show the best eight results, with early completion after four suitable alternatives.
- Added planned mud, vegetation-clearance and excavation counts and earthwork markers to site previews. Successful adapted locations are labelled Suitable after earthworks.
- Retained the 48-block basin limit, real containment and access checks, player-build protections, natural timber requirements, incremental planning and deliberate retries for existing failed colonies.

## 1.7.0 — Beaver site survey

- Added a Beaver sites view to the live River Survey Table camera, with selectable forage-bundle placement markers and proposed pond, dam and lodge outlines.
- Assessed a bounded sample of banks from the selected connected reach using read-only runs of the actual colony planner. The preview accounts for dry placement, recruitment anchor selection, accessible lodge and contained pool geometry, trees, existing colonies and applicable protection checks.
- Distinguished suitable, tree-limited, rejected and unexplored candidates with both labels and colours, including a reason for each result and live assessment progress.
- Kept preview work incremental and limited per world, with no terrain edits, spawned beavers, consumed rewards, registered colonies or preview chunk-loading tickets.
- Preserved assessment progress across routine unchanged-reach observations; explicit refresh, scope changes and session cleanup invalidate the corresponding preview.
- Retained the ordinary-click inspection and deliberate sneak-click retry controls from 1.6.4.

## 1.6.4 — Beaver survey inspection hotfix

- Made ordinary forage-cache right-click a status check that never restarts a completed failed plan. Repeated progress checks now preserve its terminal reason instead of replacing it with another survey.
- Required an explicit sneak-right-click with both hands empty to retry an eligible failed, unbuilt colony through its original or replacement cache. Existing ownership, cooldown, protection, overlap and construction-history checks remain in place.
- Showed the actual stopped colony's reason through a replacement cache as well as the original cache. Terminal reasons appear in wrapping, persistent chat so the action bar cannot clip their explanation.
- Numbered the eight planning stages, distinguishing terrain sampling, bank contours, connected-pool tracing, access before and after filling, shoreline selection, lodge checks and containment. A fresh stage counter no longer looks like a new survey.
- Retained bounded asynchronous terrain loading, existing-colony identity and workers, and all physical engineering rules.

## 1.6.3 — Beaver survey progress hotfix

- Fixed a terrain survey waiting indefinitely for an unloaded chunk at the edge of its search. Nearby active surveys now request their local terrain asynchronously, with bounded temporary chunk tickets and no blocking chunk waits.
- Limited terrain-loading leases and new chunk requests per world, and released survey tickets when the survey finishes, the player leaves, autonomous editing is disabled or the world unloads.
- Added live survey-stage and progress information, plus specific waiting and paused reasons, to the existing forage-cache status.
- Rechecked terrain readiness before each incremental planning step, so a chunk unloading between stages cannot trigger an implicit blocking world read.
- Kept unfinished dam, boundary and lodge markers within the transient planner until its complete plan is accepted. Unbuilt planning records from earlier saves discard only stale tentative markers when their survey restarts.
- Retained the 1.6.2 lodge-site, mud-entrance, dam-integrity and existing-colony recovery fixes.

## 1.6.2 — Beaver settlement hotfix

- Replaced the two fixed lodge positions and fixed chamber elevation with a bounded search along the planned pool's actual shoreline.
- Adapted lodge support to natural bank elevations, checked an approach to the chamber, and handled replaceable vegetation while preserving protected construction and solid terrain.
- Reserved the full dam footprint during lodge selection and checked the final work plan, preventing lodge foundations from replacing their own dam and immediately draining the finished pool.
- Corrected the beaver's final step into a lodge from mud, whose lower collision surface previously left an otherwise reachable entrance unusable.
- Separated dam-site obstruction messages from lodge-site failures so an unrelated obstacle is no longer reported as a missing natural lodge bank.
- Added explicit forage-cache retries for abandoned colonies that failed before any construction or water changes. Retries keep the colony identity, owner, anchor and existing workers; they do not spawn extra beavers or replenish rewards.
- Added recovery through a replacement cache when an eligible nearby failed colony still has living workers. Owner, retry-cooldown and active-project overlap checks apply.
- Excluded previously built, filled or deliberately dismantled colonies from this recovery path, including retained evidence from older saves.
- Retained the 1.6.1 chunk-generation deadlock and amphibious-spawn fixes.

## 1.6.1 — Wildlife and simulation hotfix

- Fixed a circular wait during beaver population in newly generated chunks. Habitat checks now read the supplied generation region instead of requesting a finished chunk from the live server world.
- Kept heron generation checks out of the live watershed cache. Normal loaded-world spawning still uses watershed quality; generation uses the bounded habitat predicate.
- Replaced ticket-only loaded checks in the shared spawning helper with nonblocking completed-chunk lookups for live server worlds.
- Allowed herons and beavers to occupy valid water cells during vanilla's final spawn validation, while retaining solid-block, entity and non-water-fluid collision checks.
- Changed the heron generation heightmap to place its feet in the shallow-water cell. Existing habitat checks continue to reject deep-water positions.
- Added regression coverage for the real vanilla natural-spawn and chunk-population paths, server progress, water occupancy and unsafe generation-to-live-world access.
- Added a client-ready diagnostic after renderer, journal and survey registration completes. Existing models, textures, cameras, progression and saved registry identifiers are preserved.

## 1.6.0 — River Engineers

- Added actual river-channel shaping in newly generated vanilla Overworld river chunks, with six landscape forms and coherent excellent, mixed, poor and severe physical habitat conditions.
- Unified survey and watershed scoring around form-appropriate water, planting, biodiversity, depth, cover and barrier evidence. Generated quality is saved as a restoration reference, not granted as a permanent score bonus.
- Replaced size-locked equipment payouts with Restoration Marks earned from verified absolute quality uplift and measured habitat extent, with persistent baselines, overlap accounting, high-water credit and separate completion plaques.
- Added a Survey Table rewards tab and Riverkeeper Hood, Coat and Trousers. Together with Marsh Waders they unlock crouched Quiet Approach around herons and beavers. Retained the functional Riverbed Spade and Depth Strider III waders.
- Retired the Reed Planter and Watershed Staff area-planting effects; old items exchange for Marks at the table. The ordinary Survey Staff remains craftable.
- Added Beaver Forage Bundles, including an early restoration milestone, and original animated beavers with swimming, walking, grooming, gnawing, carrying, construction, resting and retreat behavior.
- Added persistent colony plans for dams, hollow lodges and real pools up to two blocks higher within a 48-block radius. Open banks receive broad, irregular graded mud embankments before controlled filling. Dam removal withdraws owned water while preserving original and later player changes.
- Added successful-player-placement warnings within 64 blocks of active beaver habitat. Action-bar messages are rate limited; beaver construction does not trigger the warning.
- Added conservative protection for player structures and a narrow, detour-first exception for essential log/fence obstructions. Autonomous work respects mobGriefing and protection callbacks.
- Added partially gnawed lower logs, one collectible tooth fragment per fresh gnaw and a four-fragment Beaver Tooth recipe. Trees remain standing and the assembled tooth has no use yet.
- Added live-world survey annotations for nearby planned beaver pools, dams and lodges.
- Reworked the heron walking gait with clearer articulated leg flexion, swing-foot clearance and a hold-and-advance head/neck cycle; retained the heron's appearance and rapid takeoff strokes.
- Added actual normal-noise world-generation probes, basin/ownership/fluid tests, player-placement hooks, beaver behavior and reward regression coverage, plus updated source, editable assets and guides.

## 1.5.0 — River Fieldwork

- Added tracked improvements with persistent normal-camera world highlights and a matching top-right progress HUD. J clears the tracked task.
- Corrected A/D and terrain-grab mouse movement using Minecraft camera orientation.
- Added selectable Small 50, Medium 100, Large 175 and Huge 300 connected-water project ranges.
- Replaced the universal seven-task template with stable, condition-based local plans, including aquatic planting, flowering banks, leafy shade and planted-margin recovery.
- Added measured-size eligibility and progressively higher quality targets, with cumulative once-per-tier functional rewards: Reed Planter, Riverbed Spade, Marsh Waders and Watershed Staff.
- Added supply-consuming patch planting, underwater digging efficiency and native Depth Strider III travel equipment, with repair materials and original item art.
- Added frontier exploration and retained observations for larger projects, bounded all scanner phases, and retained only the table chunk during active nearby fieldwork.
- Preserved river anchors and old plaque/discovery history while migrating older fixed plans to local generation.
- Added movement-direction, dynamic-planning, large-reach, fieldwork-session, payload, reward persistence and actual equipment-behavior regression checks.

## 1.4.0 — River Survey

- Replaced timed chunk-restoration projects with a craftable River Survey Table and seven measurable habitat challenges.
- Added an actual live overhead world camera, bounded pan/orbit/zoom, direct bird’s-eye view, challenge sidebar, world-space work-site highlights and safe return to the original view.
- Connected scans follow water up to 50 steps, exclude disconnected ponds, handle water-level changes/low bridges, and keep their original anchors across rescans and saves.
- Added mixed-bank planting, open-channel, shallow-riffle, deep-refuge, connected-side-pool, woody-shelter and balanced-reach goals with exact counts and adaptive targets.
- Added original River Survey Table, Riffle Gravel and Brushwood Bundle models/textures, recipes, loot and habitat integration.
- Preserved journal discoveries and previously claimed rewards; retired the nearby waiting timer. Side-pool work prepares habitat for future beavers without requiring an unavailable mob.
- Reworked heron takeoff into three rapid power strokes with planted anticipation, stronger ascent, delayed leg tuck and smooth cruising transition.
- Added connected-terrain, seven-challenge completion, persistence, packet, reward, camera-math and takeoff regression checks.


## 1.3.0 — Living Wetlands

- Added real short heron flights with takeoff, flapping/gliding and landing animation; checked routes avoid solid obstacles and unloaded terrain.
- Added dawn/dusk fishing preferences, midday one-legged rest, nighttime sleep and storm shelter behavior.
- Added beak-held fish displays, swallowing/recovery motion and parent delivery/feeding without removing live fish or spawning farmable drops.
- Added craftable heron nests, two-egg clutches, attended incubation, chicks, gradual growth, raw-fish feeding, persisted home/cooldowns and local family limits.
- Added rushes, marsh iris, thatch blocks/stairs/slabs, woven reed mats and nine-slot wicker baskets, with recipes, loot, models, textures, tags and natural plant patches.
- Added subtle habitat-dependent ambient particles using the cached server assessment.
- Added a field journal, survey staff, paginated screen, 12 discoveries, recent surveys and actionable habitat explanations.
- Added optional restoration projects, three milestones, persisted progress, once-per-site plaque rewards and advancements. Observations pause when away; fresh deterioration resets the healthy hold.
- Extended the editable Blockbench project to 18 animation clips while preserving the heron's geometry/UVs and texture.
- Added lifecycle, storage, plant, networking, journal persistence, restoration reward, schedule and animation checks. Existing reed, fishing and watershed gameplay remains covered.
- Kept Minecraft 1.21.1/Fabric targets and existing registry identifiers. Existing herons gain the new AI; new natural plant patches appear in new terrain.


## 1.2.0 — New heron model

- Retargeted the lively idle, wading, preening, wing-stretching, feather-shaking, and fishing animations to the new model's proportions and articulated legs.
- Matched the entity's height, eye position, and shadow to the new adult model.
- Updated the editable Blockbench project and previews to match the new appearance.

### Updating

Close Minecraft, replace the older Rivers and Roots JAR with `rivers-and-roots-1.2.0.jar`, and reopen your existing Minecraft 1.21.1 world. Existing herons update automatically. Keep a single copy of Rivers and Roots and a compatible Fabric API.

## 1.1.0 — Livelier herons

This update gives the heron a visible idle repertoire and a reliable activity routine.

- Added preening, wing stretches, and short feather-shaking gestures, including on dry ground without fish nearby.
- Added clearer continuous idle movement, head/neck attention, blinking, and individual animation timing.
- Improved the walking gait and the transitions between scanning, striking, and recovery.
- Replaced infrequent independent action rolls with an alternating routine that allows a shoreline walk to finish before another action begins.
- Improved destination selection: ignore standing-still targets, check several reachable options, and use the bird's actual collision bounds.
- Added attention to nearby players.
- Synchronized action timing and retained the correct recovery pose after a strike.
- Added regression checks for actual autonomous movement, visible inland activity, activity without fish, and complete genuine fishing displays.
- Updated the editable Blockbench project and animation previews alongside the runtime model.

### Updating

Close Minecraft, replace `rivers-and-roots-1.0.0.jar` with `rivers-and-roots-1.1.0.jar`, and reopen your existing Minecraft 1.21.1 world. Existing herons use the update after reloading. Keep a single copy of the mod in the mods folder. Multiplayer clients and the server should use the same version.

## 1.0.0 — Initial release

Introduced the heron, water-dependent reed beds with boat barriers and fishing rewards, and saved dynamic watershed states with habitat-dependent wildlife activity.
