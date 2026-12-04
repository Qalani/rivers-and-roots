# Porter Hut

**A Porter Hut lets Coglings carry goods on foot between two nearby stores.** Set a hut with its back against a chest, a fishery or its Catch Store, or a Delivery Landing or Wagon Depot or its Cargo Store, hire up to three Coglings at its door, and link it to up to three other huts within 32 blocks, one route each. The Coglings walk a footpath between the two doors, carrying up to 16 items each way, and you can see what they carry: a fish held up by the tail, logs under one arm, a sack over the shoulder, a wobbling tower of crates.

Huts suit short hops that boats and wagons are too big for: a fishery's catch to the Delivery Landing on the bank, planks from a storeroom chest to a wagon stop across the lane, a Catch Store to a Cargo Store up the hill.

## Getting started

1. **Craft a hut.** Wheat thatch over planks, a wooden door and a barrel:

   ```
   W W W      W  wheat
   P D P      P  any planks
   P B P      D  any wooden door
              B  barrel
   ```

   The recipe unlocks when you first hold a Cogling.
2. **Place it against the storage it serves.** Sneak and click a side of the chest, fishery, landing, depot or store (without sneaking, its own menu opens): the hut's door faces the side you clicked and its back touches the store. You can also place it on the ground right beside the store, and it turns its back to the store by itself. If no eligible storage is next to the hut, it faces you and says it is not attached. The chat line after placing names what the hut serves and which way its door faces.
3. **Hire Coglings.** Right-click the hut with a Cogling. It stands on the doorstep; up to three can work at one hut, each taking one Cogling item. Every route the hut runs needs a Cogling of its own (see [Several routes](#several-routes)).
4. **Do the same at the other end**, within 32 blocks horizontally and 16 up or down. The second hut needs storage behind it too, but it does not need Coglings of its own.
5. **Link the huts.** Right-click the sending hut (A) and pick the other hut from **Carry to**, or use the Transport Hub (below). The hut plans a footpath straight away and tells you how many steps it is, or why there is none.
6. **Choose cargo.** In A's menu, click a **Send** slot while holding an item to add it as a sample; the item is copied, never taken. No Send samples means any cargo. Click a slot with an empty hand, or right-click it, to remove a sample.

Coglings set out whenever there is something to carry. Each trip takes one stack of up to 16 items that the far store has room for, and leaves only when that room is there.

## Both ways

After unloading, a Cogling can bring goods back. Add samples to A's **Bring back** grid and leave **Bring back: On** (the default). A Cogling picks up matching goods at B, but only what A has room for, then carries them home. If there is nothing to send but something to bring back, a Cogling walks over empty-handed to fetch it.

Goods never bounce between two huts:

- **Bring back only takes goods that Send would not.** While Send takes any cargo, Bring back stays idle, because whatever it fetched would be sent straight back out. Set at least one Send sample to use both directions.
- **Two huts cannot link to each other.** If B already carries to A, linking A to B is refused; use A's Bring back samples instead.

## Several routes

A hut can run **up to three routes**, each to a different hut, and **each route needs a Cogling of its own**. A hut with three Coglings can carry logs to the sawmill's hut, fish to the landing's hut and stone to the depot's hut at the same time.

- **Pick the route first.** The hut menu's **Route 1 ▸** button (top left) steps through routes 1 to 3. Everything below it, **Carry to**, **Unlink**, **Bring back**, **Pause**, **Recall** and both sample grids, edits the route it shows. The status line starts with the route's number.
- **Staffing goes in order.** Linked routes take Coglings in route order: with two Coglings and three linked routes, the first two run and the third says **Needs its own Cogling** until you hire a third. Unlinking a route frees its Cogling for the next one.
- **Spare Coglings help out.** With more Coglings than linked routes, the spares take turns on whichever route has work, so one busy route can still have two or three Coglings walking it.
- **Departures take turns.** When several routes have work, Coglings set out for each in turn rather than draining one route first.
- **One route per destination.** Two of a hut's routes cannot go to the same hut, and the rule that two huts cannot carry to each other still holds for every route.

**Dismiss** still sends away one idle Cogling; if that leaves a linked route without one, that route waits until you hire another.

## What a hut can reach

A hut uses its storage the way a hopper on that side would:

| Behind the hut | Coglings take out | Coglings put in |
| --- | --- | --- |
| Chest or trapped chest | anything | anything |
| Sustainable Fishery | its catch | nothing |
| Fishery Catch Store | its contents | fish only |
| Delivery Landing | anything | anything |
| Wagon Depot | anything | anything |
| Cargo Store of a landing or depot | anything | anything |

A double chest is one store, whichever half the hut touches, so two huts on the same double chest cannot link to each other. Like a hopper, a hut still reaches a chest with a cat sitting on it. Other containers, such as barrels, shulker boxes and ender chests, are not eligible. A Catch Store or Cargo Store counts only while it is attached to its fishery, landing or depot. Goods a hut puts into a Delivery Landing or Wagon Depot are ordinary cargo there, so a linked skiff or wagon carries them on.

## Footpaths

Coglings walk the same ground rules as wagons:

- **Firm, dry footing with headroom.** Every cell needs solid ground below, no fluid, and two blocks of space. Coglings do not swim or wade.
- **One block up or down at a time.** They climb a step at the start of a stride and drop off a ledge at the end of one, so they never clip a corner.
- **At most 64 steps**, door to door.

A busy footpath wears in. Coglings out on a trip leave footprints in grass, dirt, sand, gravel and clay that build up through four stages into a trodden strip of bare soil, and fade again once the path is no longer used. They are a thin overlay, so the ground block never changes, and they never block anything; see [worn roads](WAGON_DELIVERIES.md#worn-roads) for the details, which are the same for wagon ruts. Where a wagon road and a footpath share ground, the wheels flatten the footprints into ruts.

The path is planned when you link, and the hut checks it again every ten seconds. If it breaks, the hut re-plans it in small slices, so a hut with no way through never stalls the server. A Cogling who finds its next step blocked waits, says so, and looks for a way around every three seconds; clear the block and it carries on. Coglings already out finish their trip along the old path after a change; the next departure uses the new one.

## Sharing the path

Coglings never walk through players, mobs or each other. On a busy footpath they behave like people on a narrow lane:

- **Passing.** Two Coglings walking towards each other both keep to their right and pass. A Cogling catching up with one walking the same way falls in behind it. Someone standing in the path is passed on whichever side has room.
- **Players.** A Cogling never pushes past a player. After a moment it gestures for you to step aside, and asks again every twelve seconds; the hut's status names you as the one in the way.
- **Mobs.** A Cogling asks a mob to move in the same way, and after twelve seconds edges past it.
- **Another way round.** Every three seconds a waiting Cogling looks for another path round whoever is in the way, and takes it if it is no more than ten steps longer. Only when another Cogling has blocked it for eight seconds and there is no way round does it squeeze past.
- **Busy doorsteps.** A Cogling arriving where another is still handing goods in waits a step short, to the right, so the other can walk out past it. If someone stands on its place for six seconds, it unloads from where it is.

### Making room at the door

A hut's idle Coglings wait on its doorstep, which is also where Coglings arriving with goods need to stand. When an arriving Cogling comes within about a block and a half and finds them in its way, it asks for room: it shoos them, points to one side, bows politely, or announces it is coming through. Each Cogling it asks moves to a free place beside the door, never into the newcomer's path and never round a wall corner, and goes back to its place once the newcomer has finished.

The first Cogling asked does not always just step aside:

| Answer | What happens |
| --- | --- |
| Steps aside | A startled hop, an after-you bow, a muttered grumble with folded arms, or a salute |
| Hug | It walks up and hugs the newcomer, then steps aside |
| High five or handshake | Needs a free hand on both sides, so not when the newcomer's load fills both arms |
| Squabble | A short argument, which the doorstep Cogling loses before it shuffles off muttering |
| Takes the load in | It takes the newcomer's stack and carries it into the hut's store itself. This happens only when the store is where the stack was going and has room, and the whole stack changes hands at once, so nothing is copied or lost |

Personality decides which answers are likely: grumblers squabble more, shy Coglings and storytellers hug, and show-offs high-five. Now and then one of the others gives a cheer as it steps aside.

### Company

Two Coglings meeting on a footpath greet each other in passing with a wave, a nod or a tip of the hat, or now and then stop for a chat, a bit of banter, a high five, a handshake or a hug. Hut-mates at a loose end on the doorstep do the same, play rock, paper, scissors (the winner cheers, the loser sulks) or squabble, and they greet a player who comes within six blocks.

## Managing a hut

The hut's menu and the Transport Hub show and edit the same hut, so a change in one appears in the other.

**At the hut**, right-click it:

- **Name**: type a name and press **Save**. An empty name restores a generated one, such as Heron Bothy or Willow Hut.
- **Route ▸**: show the hut's next route. The controls below edit the route shown.
- **Carry to**: pick another hut in range for the route shown. Huts are listed nearest first, with what they serve; a hut another route already carries to is marked with that route's number.
- **Unlink**: forget the shown route's link. Its Coglings who are out walk home with what they carry.
- **Bring back: On/Off**: whether Coglings fetch Bring back goods.
- **Pause / Resume**: a paused hut sends nobody out. Coglings already out finish their trip and wait at home.
- **Recall**: every Cogling out on the shown route turns round and walks home, then puts whatever it carries back into A's store.
- **Dismiss**: one idle Cogling at the door packs up and leaves its Cogling item on the doorstep.
- **Send** and **Bring back** grids: six samples each.

The status panel says what the hut is doing and what to do next, in green when it works, amber when it waits or needs setting up, and red when it needs you.

**At the Transport Hub**, huts within the hub's network appear beside landings and depots as footpath stops, drawn in green. Huts pair only with huts.

- **Routes tab**: pick a hut as A and another hut as B, then **Link route**. A hut with more than one route shows a **Route 1/3 ▸** button beside Source; it steps through the routes, and the panel, Cargo tab and Fleet tab follow the route shown. Linking picks the route for you: the route that already goes to B if there is one, otherwise a free route when the shown one is already linked, so **Link route 2** adds a second route rather than replacing the first. When all three are linked the button reads **Change route** and replaces the route shown. Every route's footpath is drawn, not just the one shown. The To list shows how far away each hut is; the footpath is checked when you link. **Clear link**, **Pause** and **Recall Coglings** work as at the hut. The setup checklist lists the link, A's storage, Coglings, B's storage, the footpath and cargo.
- **Cargo tab**: edit A's Send and Bring back samples. Click a slot, then pick an item from your inventory in the list that opens beside it; the item is copied, never taken. **Bring back: On/Off** is here too.
- **Fleet tab**: shows the hut's Coglings and how many are out. Coglings are hired at the hut itself, not at the hub.

## How Coglings carry things

What a Cogling holds decides how it carries it, so a busy footpath shows at a glance what is moving:

| Load | How it is carried |
| --- | --- |
| Rare or enchanted items | Held high overhead, turning slowly |
| Fish | Held up proudly by the tail |
| Eggs, glass, potions, pots and cake | Cradled like a baby |
| Tools, weapons and other single items | Over the shoulder like a woodcutter's axe |
| Ore, raw metal, stone and metal blocks | Balanced on the head, or a wobbling tower of crates when there are eight or more |
| Logs, planks, sticks and bamboo | Tucked under one arm |
| Food, seeds, wheat and sugar cane | In a basket on the back, or split between two baskets on a shoulder yoke for twelve or more |
| Other blocks | Hugged to the chest, balanced on the head, or stacked as a tower of crates for twelve or more |
| Anything else | Hugged to the chest in a crate, or in a sack over the shoulder for eight or more |

Personalities show through. Grumblers drag heavy sacks along behind them, storytellers balance blocks on their heads while they chatter, and show-offs hold anything uncommon overhead and stack towers sooner. The choice depends only on the item, the count, the Cogling's personality and its ID, so every player sees the same Cogling carry the same load the same way.

## Removing a hut

Break a hut with an axe and it drops itself. Its Coglings leave their Cogling items where they stand and drop anything they were carrying, so nothing is lost. A Cogling whose hut is gone does the same after four seconds.

## Troubleshooting

| Status | What to do |
| --- | --- |
| Not attached to storage | Set the hut's back against a chest, fishery, Catch Store, Delivery Landing, Wagon Depot or Cargo Store. |
| Doorway blocked | Clear the block in front of the door; it needs firm, dry ground and two blocks of headroom. |
| No Coglings | Right-click the hut with a Cogling. |
| Needs its own Cogling | This route has no Cogling to spare: each linked route needs one. Hire another, or unlink a route you no longer need. |
| Not linked | Pick a hut within 32 blocks in **Carry to**, or link at a Transport Hub. |
| Destination not attached | The other hut needs eligible storage behind it too. |
| Destination out of reach | The other hut was removed, or its ground is not loaded. |
| No footpath | Make a way of firm, dry ground with headroom, one-block steps, within 64 steps. The hut checks again by itself. |
| A Cogling is stuck | Clear whatever blocks the footpath; the status names the Cogling and the block. |
| Waiting for room | The store it is delivering to is full. Make room and it unloads, or press **Recall** to bring the load home. |
| Waiting for cargo | Stock A's store, or check the Send samples. The detail line says whether nothing matches Send or B has no room, and why Bring back is idle. |

A Cogling holds its load at B until there is room; nothing is dropped. If B's hut or storage disappears while it is there, it waits ten seconds and then carries the load home. You can right-click a Cogling to take what it holds.
