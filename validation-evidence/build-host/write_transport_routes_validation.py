#!/usr/bin/env python3
"""Write release notes from the executed 1.29 reports, never from expected counts."""
from pathlib import Path
import json
import re
import xml.etree.ElementTree as ET

ROOT=Path(__file__).resolve().parent.parent
PROJECT=ROOT/'work/rivers-and-roots'
EVIDENCE=ROOT/'tooling/transport-1290'

def passed(path):
    rows=list(ET.parse(path).iter('testcase'))
    assert rows and all(row.find(tag) is None for row in rows for tag in ('failure','error','skipped')),path
    return len(rows)

def main():
    games=passed(EVIDENCE/'final-gametest-results.xml')
    focused=passed(EVIDENCE/'focused-final.xml')
    unit_files=sorted((PROJECT/'build/test-results/test').glob('TEST-*.xml'))
    units=sum(passed(path) for path in unit_files)
    compat=json.loads((ROOT/'tooling/compatibility-1290/production-compatibility.json').read_text())
    assert compat['passed'] and all(compat['checks'].values())
    build=(EVIDENCE/'final-build.log').read_text()
    assert 'BUILD SUCCESSFUL' in build
    metrics=re.findall(r'Transport route work benchmark: direct_first_route=(\d+), observed_index_first_route=(\d+), basin_cells=(\d+), direct_navigation_checks=(\d+), observed_index_navigation_checks=(\d+)',build)
    assert metrics,'Executed first-route work measurements are required'
    direct,gated,cells,direct_nav,gated_nav=map(int,metrics[-1])
    measurements={'direct_first_route_work':direct,'observed_index_first_route_work':gated,'basin_cells':cells,
                  'direct_navigation_checks':direct_nav,'observed_index_navigation_checks':gated_nav,
                  'scope':'Controlled Minecraft fixture: current direct BFS versus observed-basin indexing mode; work units, not CPU time or FPS.'}
    (EVIDENCE/'route-work-measurements.json').write_text(json.dumps(measurements,indent=2)+'\n')
    text=f'''# Validation — Rivers and Roots 1.29.0

This release targets Minecraft Java 1.21.1, Fabric and Java 21. It starts route discovery when the Transport Hub opens, reuses a bounded per-world route cache, matches route strokes to the survey's fine luminous highlights, loads multiple physical parcels into the skiff's unlocked hold, and supports independent outward and return goods on the same boat.

## Executed checks

| Check | Result |
| --- | --- |
| Main, client, unit and gameplay source compilation; production remapping | Passed |
| Complete Minecraft server GameTest suite | **{games}/{games} passed** |
| Complete JUnit suite | **{units}/{units} passed**, {len(unit_files)} suites |
| Focused transport, survey, route-cache, cargo and authority checks | **{focused}/{focused} passed** |
| Exact production JAR with original Lithium and C2ME | **{compat['test_count']}/{compat['test_count']} selected gameplay cases passed** |

These values are parsed from completed reports. Focused and compatibility runs repeat selected cases; they are not additional unique tests. The release packager checks declared test identities, failures/errors/skips, source freshness, original dependency hashes and the exact production JAR tested. Investigative runs are retained alongside final evidence.

## Route discovery and measured work

The 1.28 hub waited for its ecological ConnectedRiverScanner to finish and indexed every observed water cell before it could run its multi-target BFS. A periodic new survey could replace that planner and discard already completed work. This explains why a nearby connection could remain absent while a much larger river basin was being surveyed.

The production hub now starts a direct, resumable BFS from the actual loaded landing entrances. One search can find several destination landings; the planner does not run an independent whole-river flood for every pair. Nearer source/target combinations receive early priority, and each proved path is published while other searches continue. Ecology can continue in the background. Dispatch can use the proved route without waiting for an ecological RiverSection.

In the controlled **{cells}-cell** Minecraft river fixture, the first route required **{direct} work units** in direct mode, compared with **{gated} work units** in the observed-basin indexing mode. The same run recorded **{direct_nav}** and **{gated_nav}** navigability checks respectively. This measures the eliminated startup work in that fixture. It is **not** an FPS/TPS percentage, a wall-clock latency guarantee or a benchmark of the user's saved world. The comparison does not include the additional ecological scanning cost previously required before indexing. Exact observations are in `validation-evidence/route-work-measurements.json` and the final test log.

## Cache and scheduling behaviour

Canonical endpoint sets include landing identities, launch positions and installed route range. Nearby hubs with the same endpoint set share completed positive and negative results. Renaming a landing, changing cargo, finishing a background survey, closing or reopening a planner does not recreate that graph. Completed caches remain until bounded eviction, world lifecycle cleanup or relevant changes; there is no arbitrary five-minute expiry.

The cache holds at most eight area graphs per world. An additional requested area waits when every retained graph is still needed for active discovery, rather than repeatedly erasing unfinished work. Completed or genuinely unused graphs can be evicted, releasing their strong hub references. Queued work retries through normal ticks. Searches and exact side-berth queries are bounded, and missing chunks are never synchronously loaded.

Opening reserves a small work slice, counted against the same per-world allowance used by subsequent ticks. The world has a 2,048-work-unit planning ceiling per tick; individual calls are capped at 512. Requests also respect the existing shared AI request quota. This changes decision scheduling, not movement or animation tick rates. Optional diagnostics expose graph cache hits/misses, exact-query reuse, search work and planning time.

Cached navigability watches rejected frontier cells as well as accepted water. Opening a formerly blocked connection can therefore invalidate a negative result. A newly opened shortcut also reoptimizes existing connections while retaining their usable lines; one regression changes a 189-step route usable only from its upgraded end into a 15-step route usable in both directions. Harmless block updates preserve valid routes and search progress; changed passage cells are rechecked within the work budget. Affected routes are withdrawn, other positive routes remain available, and unloaded chunks immediately make their paths unavailable. An explicit invalidated cell can withdraw an affected path before the next background slice. Outward departure checks its finite loaded path before sailing, preserving cargo at the dock if the route needs repair.

Direct navigation retains the freshwater biome exclusions through already loaded chunk data. Routes still use connected, same-level, physically navigable surface water and the home landing's 160/320-step allowance. They do not gain chunk tickets, offline travel, elevation locks or unlimited reach.

## Loading the actual hold

The old state machine treated one completed dockhand transfer as a completed loading visit. The 16-item base limit was a parcel limit but became a whole-voyage limit. The dockhand now repeats actual pickup, walking and hand-contact transfers until the finite selected load, available unlocked skiff space or compatible receiving storage is exhausted.

Base transport holds have 18 cargo slots. Capacity I–IV still unlock 27/36/45/54 slots and set the per-hand parcel limits to 24/32/48/64 items, above the base 16. Ordinary item stack limits and components remain respected. The modules' recipes and numerical effects are unchanged; automated loading now uses the space they already provide. Items travel in source inventory, worker inventory, boat inventory, receiving worker inventory and destination storage, with one real custodian at every stage.

A visit captures a finite component-aware allowance of its available supplies. Newly arriving hopper items can be collected on a later visit; they cannot keep the current skiff loading forever. The destination capacity calculation accounts for cargo already aboard. Smaller receiving room still allows a smaller load, and unrelated items or components are not silently substituted. The shared worker gives waiting boats turns between parcels. Social greetings remain per visit, while every actual parcel retains its handover animation and contact cues.

The gameplay regressions include a 160-item finite multi-stack voyage with replenishment and saved loading state; all 18 base cargo slots; an upgraded additional row; partial receiving capacity; physical blockage and recovery; and conservation while source, worker, boat and receiving inventories change. Tests observe actual production movement and transfer ticks rather than inserting a completed cargo result directly into the boat.

## Independent return cargo

Each saved home route has an outward filter, a separate return filter and an explicit return-enabled flag. The hub's A/B labels identify the home and destination landings. Its A → B and B → A controls select which filter to edit; Sample selects an actual hotbar item, Use filter saves it, and Any cargo clears only the selected direction. Return cargo defaults off for existing worlds. Pause, Return home and Clear route are in Fleet.

For a fish-out/stone-back route, the same home-owned skiff loads fish at A, unloads them at B, loads B's selected stone and brings it home to A. This does not assign a second fleet or overwrite B's own outward route. The home landing's range governs this paired voyage. It can sail out empty to collect available return supplies, and waits when neither direction has eligible cargo.

The active round trip saves its cargo choices; edits apply to a later round trip. Return loading snapshots B's eligible stock before outgoing cargo is deposited. Bounded per-slot origin receipts prevent Any/Any filters from repeatedly returning already delivered goods. Receipts respect stack components, normal inventory withdrawals, direct stack mutation followed by markDirty, menu shift-click and real hopper extraction. Freshly inserted stock is eligible; intentional removal and reinsertion can deliberately send delivered items back. These are local saved inventory records, not a global item cache.

Pickup-origin portions remain with a worker and then with the actual loaded hull, so cancellation of a forwarded parcel can restore its original annotations as well as its actual items. The hull allocates these bounded slot annotations only when needed. A home refund restores the prior portions; a completed delivery to another landing records its immediate sending dock. Loading allowances, receipts, origin portions and handover state are bounded and saved. Malformed or duplicate receipt rows cannot annotate more items than physically exist.

Actual Minecraft regressions exercise 80 cod outward and 96 stone back with mid-voyage filter changes and reload; empty outward collection; Any/Any behaviour across the next visit; cancellation during a second pickup with split custody; and cancelled forwarding with save/reload. An additional post-contact refund case mixes 16 previously received fish with eight fresh fish, loads the first parcel onto the hull, reloads and cancels; all 24 return physically, with only the original eight fresh fish eligible for shipment to the upstream sender. Independent ledger cases exercise components, hopper/menu removal, restocking, copied-block scrubbing and malformed saved data.

## Interface and network review

Transport routes retain the established world-camera projection, viewport clipping and shared route-picking segments. Their visible strokes now use a thin teal core with translucent glow layers and a warm highlighted route, sharing palette values with the Survey Table. The former dark outline is removed. The seven-pixel mouse target stays generous despite the thinner stroke. Drawing remains in the GUI pass after world effects, so the glow does not require a particular shader's bloom setting. The camera controls and normal world-render state are unchanged.

The A → B/B → A controls fit the existing 152-pixel sidebar at the 320×240 minimum scaled view. Current saved filters remain visible in direction and Sample tooltips when the lower summary has no room. The sample is explicitly labelled as a proposed selection rather than pretending to be the saved filter. Return actions and outward filter actions validate both selected endpoint generations against the actual saved route. Server inventory supplies the sample; clients cannot send a cargo stack.

The changed hub and action packet layouts use versioned capability IDs. An older client receives the existing update guidance instead of attempting to decode shifted fields. Production codecs retain bounded strings, counts and compact route steps. New tests cover independent filters, persistence, actual sample conservation, stale/replaced/remote/forged endpoints, invalid commands and legacy capability rejection.

## Compatibility and practical limits

The ordinary development build uses the pinned Java 21/Fabric 1.21.1 dependencies. Production compatibility executes the exact remapped release JAR with Fabric Loader 0.20.1, original Lithium 0.15.4+mc1.21.1 and original C2ME 0.4.0-alpha.0.30+1.21.1. Third-party bytes and metadata are unchanged. Only the project's own gameplay addon is remapped for the production check. The host's known optional Mojang public-key DNS lookup failure is recorded separately; unexpected runtime errors fail validation. Authentication is outside this isolated offline server test.

This fresh workspace restored the verified 1.28 source package, then verified every baseline manifest entry before editing. Gradle 8.12 and the retained Temurin 21 toolchain were checksum-verified. The host-only Loom adapter reports unavailable optional Unix sockets so Loom can use its supported fallback. It opens no prohibited socket and is excluded from the mod.

No graphical Minecraft client playtest in the user's world was performed. Evidence consists of compiled client code, projection tests, code/layout review and actual headless Minecraft gameplay. Shader/resource-pack appearance and subjective pacing still require an in-game check. No new audio listening test or FPS/TPS benchmark is claimed. All packaged models, raster textures, blockstates, recipes, licensed audio and sound-event definitions are checked against immutable 1.28 bytes. Retained geometry previews are labelled historical native asset inspections, not screenshots of this update.

Install the 1.29 JAR on clients and server together. Existing boats, workers, inventories, routes, upgrades, names, wildlife and restoration state remain saved. Existing routes default to return cargo off; active older handovers retain their real parcel and resume conservatively. Follow `docs/UPDATING_TO_1.29.0.txt` and `docs/RIVER_DELIVERIES.md` for setup, controls and recipes. The complete archive includes editable source, exact evidence and a verified SHA-256 manifest.
'''
    (PROJECT/'VALIDATION.md').write_text(text)
    print(json.dumps({'full':games,'junit':units,'focused':focused,'compatibility':compat['test_count'],'route_work':measurements}))

if __name__=='__main__':main()
