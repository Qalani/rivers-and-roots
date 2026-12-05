# Woodland greybox playtest checklist

A manual checklist for the woodland greybox, to run in a normal client before woodland is called finished. The automated tests cover the arithmetic, the ledger and the anti-exploit rules; this list covers what only play can judge: whether the survey reads a real wood the way a player sees it, whether the tasks make sense, and whether the pay feels fair.

For each item, note **pass**, **fail** or **unsure**, with coordinates and a screenshot for anything that is not a pass. Record the seed and version on the first line of the notes.

## Setup

- [ ] A new world (default settings, a fixed seed noted down), and a copy of an existing 1.29.0 world.
- [ ] Two clients on one server for the multiplayer items.
- [ ] Creative mode for building, survival mode for the pay checks. `/time set day` and a cleared inventory before each section.
- [ ] Before starting, note the Mark balance shown at a table.

## 1. Choosing woodland

- [ ] A table placed inside a forest, more than 12 blocks from any water, opens on **Woodland** the first time.
- [ ] A table placed on a riverbank opens on **River**, even with trees around it.
- [ ] The **Ecosystem** button switches River ↔ Woodland. The heading reads WOODLAND SURVEY, the outline is green, and the Beavers and Fish tabs are hidden on Woodland and back on River.
- [ ] The size list on Woodland reads Small 24, Medium 36, Large 48 and Huge 64 blocks.
- [ ] Switching back and forth keeps each ecosystem's size and plan. Tracking a task and then switching clears the tracked task.
- [ ] Break and replace a table: it opens on the default again. Reload the world: a table that has surveyed keeps its setting.

## 2. The survey reads the wood correctly

Use a plain oak and birch forest first, then repeat the starred items in a taiga, a swamp, a dark forest and a savanna.

- [ ] ★ The outline covers the wood and stops at its edge, within about 4 blocks of the last canopy (12 in savanna).
- [ ] ★ The status line names the right form: Broadleaf, Conifer, Wet woodland or Wood pasture.
- [ ] ★ The starting quality of an untouched wood is roughly 30–50. A wood straight from generation scored 39 in the calibration test.
- [ ] A stream through the wood up to 3 cells wide does not split the survey; a wide river does.
- [ ] A small enclosed glade (under about 16 × 16 blocks) is included; a large field inside the wood is left out.
- [ ] Huge on a large forest finishes without "survey capacity reached" and without long pauses. Note the time it takes.
- [ ] Walk away from the table so part of the wood unloads, then refresh: the table asks you to **Survey this wood** and the marked unknown ground fills in as you walk.

## 3. Each score part responds

Start from a fresh Small woodland project in a plain forest. After each change, refresh and note the quality before and after. The change should be visible and in the stated direction.

- [ ] Plant azalea and sweet berry bushes on 10–15 cells: quality rises (understorey).
- [ ] Plant only saplings on many cells: quality rises a little, then stops rising (saplings count for at most half).
- [ ] Bone-meal grass into ferns and flowers: quality rises (field layer).
- [ ] Spread moss with bone meal: quality rises (ground layer).
- [ ] Grow a third and fourth tree species to full height: quality rises (tree mix). Saplings of a new species do not change it.
- [ ] Lay fallen logs on the ground; leave a standing dead trunk without leaves; put a mushroom on a log: each raises quality (dead wood).
- [ ] Grow a 2×2 dark oak or a tall jungle tree: quality rises (old trees).
- [ ] Plant shrubs and flowers just outside the wood's edge: quality rises (soft edges). Put a fence along the edge: it falls.
- [ ] Fell trees until canopy is very dense or very sparse: both directions lose canopy points.
- [ ] Build a fence line through the wood: quality falls.

## 4. Tasks

- [ ] The plan offers tasks that match what the wood lacks; a wood with plenty of dead wood is not asked for more.
- [ ] Each task's markers sit on sensible places, and its instruction can be followed without reading this guide.
- [ ] **Leave dead wood**: completing it pays 5 Marks once, automatically, with the HUD message.
- [ ] **Open a clearing**: the marked trees never include a 2×2 or very tall trunk; the task completes only once half the glade has flowers, ferns or grass.
- [ ] **Thicken the understorey**, **Mix the tree species**, **Soften a hard edge**: each completes when its count is met and pays once.
- [ ] **Shade the stream with bankside trees** appears only on a wood beside water, and completes when the bank cells grow canopy.
- [ ] **A living wood** pays 10 Marks when the whole wood reaches the target.
- [ ] Note any task that was confusing, impossible, or finished by accident.

## 5. Pay and anti-exploit, in survival

- [ ] In a newly generated forest, survey before any work. Improve one area, refresh, and collect the uplift bonus: it pays a believable number of Marks (about 1 for each 150 cell-points of gain, so 100 cells from 40 to 80 pay about 26).
- [ ] Fell the improved area and replant it exactly: no second uplift payment.
- [ ] Remove the logs of a paid dead-wood task, put them back: no second task payment. Move the table 10 blocks and re-survey: still no payment.
- [ ] In another new forest, clear-fell a whole chunk **before** placing a table, then survey: that chunk is not paid, and replanting it pays nothing beyond real improvement.
- [ ] Plant a new wood on plains next to a forest and survey both: the plains wood never adds to the area paid.
- [ ] Next to a river project, fill some river water and plant trees on it: the woodland pays nothing for columns the river already paid.
- [ ] Two players survey the same forest before the work. Each claims and each is paid once, from their own wallet.
- [ ] Completing a whole woodland plan grants **Living Wood** and records the site; there is no plaque.

## 6. Fairness against rivers

- [ ] Time a complete Small woodland plan and a complete Small river plan, start to finish, and note Marks earned for each.
- [ ] If time allows, do the same at Medium. The design assumes similar effort pays similar Marks; note which felt more rewarding for the time spent.
- [ ] Note the quality of three or four untouched woods of different forms. If they mostly start well above 50 or below 30, the uplift assumption behind 150 cell-points per Mark needs revisiting.

## 7. Saves, upgrades and multiplayer

- [ ] Open the 1.29.0 world: river tables, plans, wallets and receipts are unchanged. A river table can be switched to Woodland and back without losing its river plan.
- [ ] A table set to Woodland next to a Sustainable Fishery keeps the fishery working.
- [ ] Save and reload mid-project: the woodland size, plan, tracked task and paid records survive; the survey runs again.
- [ ] Join with a 1.29.0 client and try to open a table. Note what happens: the client must not crash, and the table should not open with stale or broken data.
- [ ] Watch the server log while surveying a Huge wood for warnings or slow-tick messages.

## Reporting

For every fail or unsure item, give the checklist number, the seed and coordinates, what you expected and what happened. Attach the table's status line text and a screenshot of the survey view.
