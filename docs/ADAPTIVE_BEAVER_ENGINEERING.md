# Beavers engineer workable colonies

Version 1.12.0 retains a **Good local connected river (60/100 by default)** as the primary attraction requirement. Once habitat qualifies, the planner adapts to imperfect banks instead of expecting a ready-made lodge platform and a single fixed basin.

## Finite alternative plans

A settlement considers up to eight distinct, connected dam positions. Each position tries six bounded profiles, sharing one terrain sample: compact one-block-rise pools, larger two-block-rise alternatives, then no-rise layouts around existing useful water. The first profile follows up to 20 connected water steps with a small bank margin. Positive rises are attempted before the no-rise fallback. A useful no-rise pool requires eight connected water columns; there is no minimum quantity of newly added water.

Main channels can span up to **31 blocks**. Proposed caches stay outside the planned pool. The complete footprint remains within the **48-block engineering radius** of its chosen anchor. Alternative positions remain connected to the river entrance that received the quality assessment.

An unsuccessful option advances to the next. After the finite alternatives are exhausted the colony stops with a reason; repeated status checks never restart it. Progress names the current colony option and planning stage. Missing required terrain pauses live planning while a nearby player's bounded temporary tickets can obtain it. Preview assessments use currently available terrain.

## Supported earthworks

The planner measures real river beds up to 12 blocks below the anchor; an unobserved bed is never invented. Dam and bank support can extend ten blocks below the anchor. Openings beneath retaining faces can be sealed with supported mud before access and lodge checks.

A local lodge adaptation can use up to **six blocks of supported fill**, **four blocks of natural-soil cutting** per column, a **16-block approach**, **512 local jobs**, and up to **12 committed lodge alternatives**. Dry replaceable vegetation and detached leaves can be cleared. Safe rooted trees intersecting the footprint become prerequisites for felling; hard construction and uneditable positions remain obstructions. Submerged support obeys the two-block mud depth/distance limit and otherwise uses solid waterlogged dam parts.

Retaining banks have supported, graded shoulders that meet the existing terrain. Their shore margins, shoulder width and additional upper courses vary with stable position-based contours. Main dams curve outside their central passage, spread into lower timber toes and vary their upper profile. Height variation is added above the required retaining level; it never cuts a notch below the approved waterline. A proposed repair is checked through the same connected-water, worker-access and complete containment passes as an existing natural bank. A cave with no buildable footing, protected wall or uncontained spill can still make a location unsuitable.

## Pool filling and water levels

The saved plan fixes the approved surface at zero, one or two blocks above its river anchor. Water is placed as real, stationary source blocks after the construction queue completes, in globally bottom-to-top order. Each new vertical layer waits for a complete incremental check of the recorded dam and water-facing retaining boundary. Live filling spends at most 32 verification/work units per colony tick and places at most four water cells every five ticks, within the manager's existing shared budget.

Required retaining chunks must remain loaded. An unavailable chunk pauses the fill without being treated as a breach and without synchronous chunk generation. A protected cell, changed solid block, missing lower support or failed placement keeps the same pending fill position; upper water cannot skip the obstruction. Save/reload preserves the work cursor and exact water ownership, while transient containment checks start afresh. Original sources and player water remain unowned. Opening an actual retaining face starts gradual recession of only this colony's owned water.

Drainage also charges each inspected entry to its work allowance, including unloaded or protected entries that must remain pending. A paused pool therefore cannot repeatedly scan its whole ownership map while reporting no tick work. Resuming still preserves original water, player replacements and protected cells.

Newly planned structures use the irregular profiles. Completed existing colonies are not reshaped into the new footprint. The existing safe upgrade for older submerged-sill dams remains separate and preserves its original migration rules.

## Visible work and materials

Plans preserve their full sequence: approach support before distant work, soil cuts before later replacement in the same cell, and support from the bottom upward. Workers travel to each job, animate and consume material for timber structures. Pond water is added only after retaining construction is complete.

Workers search for reachable eligible trees around their current position and reconsider stalled routes. Trees grown from recorded player-planted saplings can be gnawed; deliberately placed building logs remain protected. When construction needs wood and no usable tree is available, a worker can gather eight material units from loose river driftwood over six seconds at a nearby margin. Tree timber and river driftwood are visibly carried to the shared Stockpile before the material becomes usable. The first four gnaws supply small loads of 12 units each; only fifth-gnaw tree felling supplies the slower full-size load of 24. Driftwood supplies eight units. All intersecting trees are cleared before structure placement. Loads and pending quantities survive save/reload. This supplies construction material without cutting a building.

Restored soil and planted vegetation can be reshaped when they are not part of recognised construction. The existing successful-placement warning still tells players that blocks near a beaver habitat may be affected.

## Colony separation and recovery

The former 96-block colony exclusion is replaced with a 12-block minimum living-space separation and a check of actual work, lodge, retaining-boundary and pool footprints. Nearby colonies are allowed when their projects do not conflict. The default local population cap is 12.

Eligible failed colonies with surviving workers can reuse a new Good river entrance within the local recovery range. Their UUID, owner and animals remain intact. An explicit sneak-click on a stopped cache queues one retry, including waiting for a pending quality scan. Built, filled or deliberately dismantled habitats never become fresh unbuilt projects.

## Persistent protection

Save data retains the selected entrance, forage position, chosen anchor, deeper work queues, full retaining boundaries, player tree provenance and exact ownership of added water. Older saves remain readable. Existing built habitats keep their identity and ownership. Recorded legacy dams receive bounded, protected upgrades to solid layouts after a complete underwater passage is verified; changed or unsuitable structures keep their safe existing layout.

World borders, build height, loaded terrain, mobGriefing, spawn protection, recognised construction, recorded structural logs and the mod's protection hook still apply. Removing an actual retaining face or dam withdraws owned added water while preserving original water and later player construction.

The table's green recommendation reports a viable current plan. It does not reserve the terrain against later changes; the actual colony checks its current plan again. See `BEAVER_SITE_SURVEY.md` and `BEAVER_GUIDE.md` for the player workflow.

## Survey equipment and strong materials

Survey tables are neutral to the player-construction ledger and nearby-building checks, including older table placements. Their actual cells are immutable to engineering. All autonomous change paths reject block entities, redstone sources and solid materials with blast resistance of at least 6, including cobblestone and obsidian. Pure water remains eligible for hydrology. A later protected replacement of managed pond water is preserved, and the stale water-ownership record is retired during recession.
