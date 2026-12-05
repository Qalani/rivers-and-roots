# Restoration rewards — Rivers and Roots 1.21.0

Completing a verified local task automatically earns **5 Restoration Marks**. The whole-reach **A living river reach** goal earns **10 Marks**. These task payments work even when the habitat-quality score has not increased. Measured quality uplift remains an additional bonus that can be collected at the River Survey Table. The table also offers useful Riverkeeper equipment at substantially lower prices.

The Small, Medium, Large and Huge buttons choose how much connected river to survey; selecting a larger label does not itself grant a reward. Task criteria and the ecology score are unchanged.

Woodland restoration uses the same wallet, shop and anti-replay rules, with its own conversion of 1 Mark per 150 cell quality points. See [the woodland guide](WOODLAND_RESTORATION.md) for its survey, tasks and baselines. The rest of this page describes rivers.

## The normal play loop

1. Place a River Survey Table beside the river and choose the reach size. Finish the field survey so that the table has a trustworthy starting observation of the selected habitat.
2. Inspect the local objectives, select one to track, and restore the highlighted areas. Keep existing healthy habitat intact while improving the poorer stretches.
3. When a tracked task is freshly verified, its Marks enter your balance automatically. Both the task card and the top-right field HUD show **+5 Marks awarded**. A completed full survey also pays any verified, unpaid goals in the current plan. Return to the table to collect any separate **Uplift bonus**; this requests a new survey and can be done **before every task is complete**.
4. Redeem Marks in the table's rewards panel. Your balance belongs to your player and follows you between tables and dimensions.
5. Completing the whole plan also grants its River Steward Plaque and restoration advancements. The final plaque can be collected even when earlier incremental claims have already paid every whole Mark.

The first **10 lifetime earned Marks** grant a **Beaver Forage Bundle**, independently of spending those Marks. This allows beaver recruitment during the restoration project rather than only after it is finished.

## What the equipment does

| Reward | Cost | Function |
| --- | ---: | --- |
| Riverkeeper Hood | 10 Marks | Adds **+2 to Minecraft's native oxygen-bonus attribute** while worn, extending underwater breathing. It does not provide unlimited air. |
| Riverkeeper Coat | 16 Marks | **Crouch to brace against water currents.** The coat suppresses acceleration from water flow while crouching; ordinary movement and swimming remain available. Standing restores normal current behavior. |
| Riverkeeper Trousers | 12 Marks | Prevent the **Reed Bed's collision slowness**. Other sources of slowness retain their normal effects. |
| Marsh Waders | 20 Marks | Durable leather boots supplied with **Depth Strider III**, using Minecraft's normal enchanted underwater movement. |
| Riverbed Spade | 12 Marks | A diamond-class shovel with the normal submerged mining penalty removed while held in the main hand. Normal shovel suitability, block drops and the separate airborne mining penalty still apply. |
| Beaver Forage Bundle | 4 Marks | A further supply of the beaver-recruitment item for suitable freshwater sites. Recruitment and habitat suitability follow the beaver system's normal rules. |

The four clothing pieces together cost **58 Marks**. Adding the spade brings the total to **70 Marks**, previously 280. Two ordinary local tasks fund the hood and also trigger the first free forage bundle. Three fund trousers or the spade; four fund waders. Purchases deduct the displayed cost and give the actual item; an item that cannot fit in the inventory drops beside the player.

| Generated plan budget | Local task slots | Living-reach reward | Task Marks if every slot is present and newly rewarded |
| --- | ---: | ---: | ---: |
| Small | Up to 4 | 10 | Up to 30 |
| Medium | Up to 7 | 10 | Up to 45 |
| Large | Up to 11 | 10 | Up to 65 |
| Huge | Up to 15 | 10 | Up to 85 |

Plans are based on real deficiencies. Naturally healthy reaches can offer fewer tasks, and overlapping tasks cannot reuse already rewarded work. These are plan-budget examples, not a guaranteed payout from each river. Completing distinct projects and collecting genuine quality bonuses provide further progression. A full huge plan can fund all five equipment pieces from task payments alone.

The hood, coat and trousers use leather armor protection with increased durability and an initial muted green dye. Their worn appearance uses Minecraft's leather armor model. They can be repaired with leather and dyed using the normal leather-armor system. Marsh Waders also repair with leather; the Riverbed Spade repairs with diamonds. Existing enchantment rules apply to the relevant equipment categories.

### Full-set feature: Quiet Approach

Wear the hood, coat, trousers **and** Marsh Waders, then crouch to activate **Quiet Approach**. Herons and beavers ignore the normal close-approach startle check while the effect is active. Attacking suppresses the effect for **100 ticks, or five seconds at normal tick rate**. Standing or removing a piece ends it immediately.

Quiet Approach supports close wildlife observation; it does not override a creature's reaction to being hurt. The spade is a separate tool and is not required for the clothing-set effect.

## Automatic task payments and existing saves

Task payments depend on verified completion, not a change in the overall quality score. **HEALTHY 8/8**, **Baseline 68**, **uplift +0** can therefore correctly show **Marks: 5** and **Uplift bonus: +0**. The task card states that its five Marks were awarded. The bonus label refers only to additional quality credit.

Tracked local tasks use the existing small field survey, so their payments do not wait for a large basin scan. Their entire local footprint and supporting context must be loaded, recent and checked; queued or in-flight block changes defer payment until verification finishes. The living-reach goal still needs fresh, complete whole-reach evidence. None of these checks force unloaded terrain to load or perform a new synchronous block scan in the placement event.

Each player's receipts record the task kind and its actual horizontal evidence columns in the correct dimension, including supporting plant columns. Moving a table, changing range or radius, shifting a task's anchor or elevation, and removing/replacing the same gravel cannot pay for those columns again. A distinct overlapping task needs enough newly credited qualifying evidence to satisfy its full quantity. Living-reach payments require at least the selected tier's minimum water coverage in previously unpaid columns. Receipts stay paid if habitat later regresses; the live progress count still updates normally. Distinct players have independent progression for cooperative work.

Old saves have no task receipts because earlier versions did not pay for task completion. An existing healthy goal receives its first task payment after fresh verification. Loading a saved plan alone never authorizes payment. Existing quality-uplift payments are retained; they do not replace or erase the new task entitlement. A full wallet defers the entire task payment and its receipt until the player has enough room, and the task card explains this.

## How the quality-uplift bonus is calculated

Quality uses the same physical habitat evidence as the restoration survey: open water, vegetation distribution and plant groups, shallow/deeper water, woody cover and barriers. The local river form changes the habitat targets; a dry or cold river is assessed against its own form. A generated condition label does not directly add points.

The basic conversion is:

**1 Mark = 50 water-column quality points.**

For a previously unpaid patch:

**Credit units = positive quality increase × originally measured water columns.**

Quality is on the 0–100 scale. A water column is one horizontal block position containing the surveyed river surface, regardless of its water depth. The credit uses actual observed habitat extent, rather than the circle around the table or the chosen range label.

| Example, before prior claims | Quality increase | Measured water columns | Marks |
| --- | ---: | ---: | ---: |
| Restore a poor patch from 25 to 80 | 55 | 100 | 110 |
| Improve an excellent patch from 85 to 92 | 7 | 100 | 14 |
| Restore twice as much habitat from 25 to 80 | 55 | 200 | 220 |
| Improve a small patch from 50 to 60 | 10 | 40 | 8 |

These examples assume the other measured parts of the project have not deteriorated. The system pays for the **absolute gain**, so 25→80 earns substantially more than 85→92 over the same area.

Fractional credit is retained. An award rounds down to whole Marks and keeps the remaining units for later; repeatedly claiming small gains does not improve the rounding result. A claim with less than one available Mark leaves the unpaid evidence available for a later claim.

### Patch accounting and prior payments

The persistent accounting unit is a **16×16 chunk patch in a particular dimension**. Each player has an immutable accepted baseline, a fixed mask of original measured water columns, and the amount already credited for that patch.

For a patch with baseline quality `B`, current quality `Q`, original measured columns `N`, and already credited units `H`, its positive unpaid credit is:

```text
max(0, max(0, Q − B) × N − H)
```

The project's payable units are also capped by its net remaining improvement:

```text
max(0, sum((Q − B) × N) − sum(H))
```

The lower of those limits is used. Consequently, degrading one part of the selected reach cannot be hidden by claiming only the positive patches in that same project. The table remembers previously observed patch coverage, and a missing or disconnected original water column causes that patch to lose its quality contribution until the original coverage returns.

Credit is stored before items are given. Destroying and repairing already rewarded habitat does not pay again, and moving or resizing a table does not reset the patch's accepted baseline or paid history. Completion flags use the same spatial patches, so moving a table over entirely completed habitat does not issue another plaque. The existing one-plaque-per-anchored-site rule also survives project expansion.

The displayed reward baseline and uplift are weighted by the original credited water columns. Boundary clipping can make these values differ slightly from the broader whole-reach quality display; rewards use the consistent patch evidence on both sides of the comparison.

## Where the starting baseline comes from

### Newly generated river terrain

New river chunks store immutable habitat evidence after their terrain and vegetation have generated. When a player first accepts a project observation, the reward baseline is the **higher of the generated quality and the live accepted quality**.

This serves two purposes: damaging a naturally healthy river before placing the table cannot create a cheap quality-uplift bonus, and arriving after an unowned beaver colony has already improved a river does not earn uplift credit for that historical work. Improvements observed after the accepted project baseline can earn uplift credit, including beneficial beaver engineering during the project. Once-only task payments are independent of this baseline and can be backfilled after fresh verification.

The generated reference covers the entire chunk's river habitat. A tiny survey slice cannot be compared with that full reference. A generated patch is registered for rewards only after the observed water-column count covers at least the original generated count. Survey more of the connected reach when boundary patches are not yet represented. The scanner preserves generated reference metadata with cached field observations, so an unloaded chunk cannot accidentally become a legacy patch.

### Terrain from existing saves

Old chunks have no reliable pre-mod record of their original quality. Their **first accepted live survey observation** becomes the quality-uplift baseline. Historical quality gains are not reconstructed. Begin surveying before work that you want counted toward an uplift bonus. Existing completed tasks can still receive the new once-only task payment after fresh verification, as described above.

Once accepted, this baseline is saved and cannot be reset through table movement, changing range, leaving the world or restarting the server. Records are per player: participants should survey before collaborative restoration if they want the subsequent shared improvement reflected in their own progression.

### New pools and altered channels

Original measured water-column masks remain fixed. Digging extra water inside an already registered patch does not inflate the area multiplier. A new pool can still help the measured habitat through its associated vegetation, woody cover and improved depth distribution at the original river positions. Newly surveyed patches establish their own accepted baselines before later work earns credit.

This accounting deliberately rewards restoring the surveyed reach without creating a repeatable reward for simply enlarging and refilling a pond.

## Reach sizes and evidence requirements

| Selection | Maximum connected survey range | Minimum measured path span | Minimum connected water columns |
| --- | ---: | ---: | ---: |
| Small | 50 blocks | 20 water steps | 40 |
| Medium | 100 blocks | 70 water steps | 160 |
| Large | 175 blocks | 130 water steps | 350 |
| Huge | 300 blocks | 230 water steps | 700 |

The scanner follows connected river/wetland water. The radius is a maximum reach, not a promise that every block inside it is suitable habitat. A larger completed restoration usually earns more because it contains more **actual improved water columns**, with the same fair conversion at every size.

Claims require a complete enough measured selection, no unresolved missing coverage, no explicit scan-capacity limit, recent field observations, and a living non-spectator player close to the actual table. The normal claim action refreshes the survey before the server checks it. Shop purchases use the active table session and proximity checks but do not require completing a restoration plan.

## Beaver Forage Bundle grants

The lifetime earned-Marks counter grants:

- One bundle when earned Marks first reach **10**.
- One additional bundle at **80**, **160**, **240**, and each further multiple of **80** earned Marks.

Both automatic task payments and collected quality bonuses advance this counter. Spending Marks does not reset it. Crossing several milestones in one award grants the corresponding bundles, capped at **64 bundles per award**. Bundles normally stack in groups of **16** in the inventory. For example, a first award of 160 Marks grants three bundles: the early 10-Mark reward and the 80- and 160-Mark rewards. Further bundles can be bought for **4 Marks** each.

## Retired planting tools and old saves

**Reed Planter** and **Watershed Staff** no longer appear in the creative equipment group or in new restoration rewards. Their old item identifiers remain registered as inert compatibility items so that existing saved stacks load safely. They no longer perform area planting.

Carry an old tool to a River Survey Table and open the table to exchange it automatically:

| Retired item | Exchange |
| --- | ---: |
| Reed Planter | 15 Marks per item |
| Watershed Staff | 45 Marks per item |

The carried item is consumed once when its credit is recorded. Tools left in chests remain there until brought to a table. Migration credit raises the spendable balance, but **does not count as earned restoration** and therefore does not trigger the forage milestones. Damage on an old tool does not change its exchange value. If the wallet cannot fit the full exchange, that stack is left intact.

Existing journal discoveries, survey history, completed sites and old reward-history fields are preserved. Wallet balances, fractional credit, original water masks, baseline quality, paid units, spatial completion flags, task receipts and task-column masks are saved in the player's journal state. Save bounds are explicit: a wallet can hold 1,000,000 Marks, and a player can retain 4,096 quality-patch records, 4,096 task-patch records and 16,384 paid task receipts. Full ledgers stop accepting further entries rather than evicting old anti-replay history. Task cards explain a reached task-record limit.

## Implementation and validation reference

Uplift arithmetic is in `RestorationCredit`; task policy is in `RestorationTaskRewards` and `TaskRewardEvidence`; persistence is in `FieldJournalState`; patch evaluation, wallet grants, redemption and old-item migration are in `RiverkeeperRewardService`; table/session/freshness checks are in `RestorationManager` and `LiveFieldwork`. `RiverEcology` supplies the unchanged habitat-quality calculation and generated evidence.

The test suites exercise a real tracked eight-column riffle payment while the basin survey is still running, removal/replacement without replay, existing-save backfill at zero uplift, table relocation and range subdivision, shared plant sources, independent multiplayer receipts, journal save/reload, wallet/history bounds, reachable hood and forage purchases, and all prior uplift/quality/equipment behavior. Build and test results belong in the release verification record; the presence of these tests alone is not a claim that a particular build passed them.


## Riverkeeper building collection

These offers appear after equipment and forage in the scrollable Rewards tab. Crafting recipes also provide every item without spending Marks. A local 5-Mark task can fund eight boardwalks, two planted baskets and one pennant. The whole set of eight reward bundles costs 22 Marks.

| Reward | Quantity | Marks |
| --- | ---: | ---: |
| Riverkeeper Boardwalk | 8 | 2 |
| Boardwalk Steps | 4 | 2 |
| Riverkeeper Footbridge | 1 | 4 |
| Riverkeeper Viewing Hide | 1 | 8 |
| Riverkeeper Marker Sign | 2 | 1 |
| Planted Habitat Basket | 2 | 2 |
| Riverkeeper Lantern | 2 | 2 |
| Boat Pennant | 1 | 1 |

See [the collection guide](RIVERKEEPER_BUILDING_COLLECTION.md) for placement, crafting and pennant controls. The planted basket supplies the same reed habitat group as rushes; decorative timber does not supply natural tree cover or extra plant diversity.
