# Rivers and Roots 1.18.0 — animal AI performance

Version 1.18.0 reduces repeated tree checks, shoreline checks, collision probes and path searches. Animals continue to move, steer, react and animate at their normal tick rates. The changes address work visible in the supplied Spark profiles while preserving the existing ecological rules and construction protections.

The newer supplied capture already records approximately **20 TPS**, with **4.83 ms mean tick processing** and **5.92 ms at the 95th percentile** in its final one-minute statistics. This release therefore focuses on reducing redundant work and limiting bursts of new pathfinding. The supplied files do not demonstrate a need to recover a persistently overloaded server, and they do not measure version 1.18.0.

## What the supplied profiles show

The files were decoded using Spark's official protobuf schema. The decoder expands indexed call-tree references and sums a frame's recorded time windows. Frame totals include descendants, so they cannot be added together to obtain independent CPU costs. The decoded evidence is retained in `validation-evidence/performance/profile-analysis.json`, relative to the complete release bundle. Published fixture measurements are collected in `validation-evidence/performance/benchmark-results.json`.

| Recorded detail | Earlier capture | Newer capture |
|---|---:|---:|
| File | `ORJnmYEQfS(1).sparkprofile` | `063DIHKRaw.sparkprofile` |
| Rivers and Roots version | 1.16.0 | 1.17.0 |
| Capture duration | 695.604 seconds | 1,368.607 seconds |
| Recorded ticks | 6,952 | 27,372 |
| Sampling interval | 10 ms | 4 ms |
| Final one-minute TPS | 5.93 | 20.00 |
| Final one-minute mean tick processing | 5.07 ms | 4.83 ms |
| Final one-minute 95th-percentile tick processing | 6.90 ms | 5.92 ms |
| Server-thread parents whose child totals exceed their own total | 412 | 0 |
| Recorded beavers / herons | 12 / 19 | 12 / 25 |

Both captures identify Minecraft 1.21.1, Fabric Loader 0.20.1, Java 21, Lithium 0.15.4+mc1.21.1, C2ME 0.4.0-alpha.0.30+1.21.1 and Fabric API 0.116.18+1.21.1. The newer capture also records five fishery skiffs and one dockhand. These are details from the supplied recordings, rather than requirements added by this release.

The earlier file's low reported TPS appears alongside short tick-processing times and inconsistent call-tree totals. That combination does not establish which code caused its low TPS. Its animal AI frames are useful investigation leads, but assigning CPU percentages from those inconsistent totals would be misleading. The files also have different versions, durations, sampling intervals and animal populations, so they are not a controlled before-and-after experiment.

The inspected code confirms repeated work in `BeaverEngineering.canGnaw()`, heron wading searches and beaver collision/path evaluation. Those paths receive the changes described below. Watershed, restoration and fishery behavior keep their existing processing schedules and rules.

## Changes in 1.18.0

### Beaver tree selection and protection

A natural-tree eligibility check can inspect a 5 × 5 × 25 volume: **625 block positions**. Version 1.18.0 shares the environmental result between repeated selection checks and the equivalent grown-tree check. Immutable block-state classifications also reuse their construction-material result.

The cache keeps at most **1,024 tree entries** and **4,096 material classifications per world**. Nearby block edits and placement-provenance changes invalidate affected tree entries. Chunk load/unload events, world disposal and data-pack reloads invalidate the appropriate cached evidence. Tree entries also expire after 200 ticks as a fallback. The scan uses one mutable position cursor and obtains the engineering ledger once per traversal.

Permissions, `mobGriefing`, direct structural-log provenance, trunk orientation, rootedness and substrate are still checked when selecting a target. **Every actual gnaw performs a fresh eligibility check that bypasses both caches.** The final felling transaction also freshly checks each collected tree part. A selection hint therefore cannot authorize cutting a newly protected tree. Scans involving colony-owned structures are not retained when clearance permission could change without a terrain edit.

Sources: [tree cache](../src/main/java/dev/riversandroots/beaver/engineering/BeaverTreeEligibilityCache.java), [engineering checks](../src/main/java/dev/riversandroots/beaver/engineering/BeaverEngineering.java), [gnaw execution](../src/main/java/dev/riversandroots/beaver/GnawedLogBlock.java), [felling transaction](../src/main/java/dev/riversandroots/beaver/BeaverTreeFelling.java).

### Heron habitat checks and wading searches

Herons share cached shallow-water and bank classifications within each world. The cache holds at most **8,192 cells**, with an **80-tick fallback expiry**. Relevant edits invalidate the complete dependent shoreline footprint, including cells across a chunk boundary. Blocks with dynamic collision bounds or block entities retain live classification.

A wading search retains its candidate shortlist when the world pathfinding budget postpones it. An existing usable path continues to run. A completed search that finds no suitable route waits briefly before repeating the same scan; relevant terrain changes permit an earlier retry. Budget deferral is tracked separately from an unreachable destination, so postponement does not become a false failure.

Regression testing also exposed two physical route traps: a narrow heron could start its path in the deeper cell under the edge of its body, and generic pathfinding could send it directly into a moored skiff. Wading routes now start from the bird’s actual suitable feet cell and account for a bounded snapshot of nearby boat hitboxes during each search. The snapshot is discarded after that search. Saved raid deadlines are retained, and approach endpoints are checked against the existing strike distance. The original theft test remains unchanged, with an additional farther-starting fixture requiring a real approach and visible strike.

The existing shallow-water, dry-bank, flight, nest-defense, migration and population rules continue to govern behavior. Decisions use loaded terrain; an unavailable neighboring chunk does not cause a synchronous load.

Sources: [habitat cache](../src/main/java/dev/riversandroots/entity/HeronHabitat.java), [heron decisions](../src/main/java/dev/riversandroots/entity/HeronEntity.java), [navigation](../src/main/java/dev/riversandroots/entity/HeronNavigation.java).

### Beaver navigation

Beavers retain useful active routes and reuse collision samples during a single path search. The collision sample cache is bounded at **4,096 entries per search** and is discarded between searches. Waypoint reuse is tied to the current tick, local terrain revision, entity position and dimensions.

Each beaver remembers at most **12 failed work destinations**, using short increasing retry delays. A relevant geometry change, movement away from the failed starting position or a size change invalidates that failure. Opening a doorway therefore permits an immediate fresh attempt. The path-budget deferral state is kept separate from failed-route memory, access-repair decisions and destructive obstruction clearance.

Sources: [beaver navigation and work routes](../src/main/java/dev/riversandroots/beaver/BeaverEntity.java), [navigation regression tests](../src/gametest/java/dev/riversandroots/beaver/BeaverNavigationPerformanceGameTests.java).

### Shared scheduling

New beaver and heron pathfinding searches share a **default budget of 16 searches per world tick**. Reusing an existing valid path does not spend another search. Expensive periodic decisions are staggered using each animal's identity, and recently deferred animals receive reserved opportunities to retry.

This budget limits the number of new searches, rather than promising a fixed millisecond cost: a complicated route can cost more than a simple route. Movement, steering, collision response and animations continue on ordinary ticks while a decision waits. Budget-only deferrals retry promptly and preserve their ongoing task.

Caches and quotas are scoped to the world and have explicit limits. Revision tracking reads no terrain. Worker-thread block notifications are coalesced and applied on the server thread before affected AI cache reads, keeping mutable cache access on its owning thread.

Sources: [world budget](../src/main/java/dev/riversandroots/performance/AiWorkBudget.java), [reservation policy](../src/main/java/dev/riversandroots/performance/PathRequestBudget.java), [invalidation lifecycle](../src/main/java/dev/riversandroots/performance/AiPerformance.java), [terrain revisions](../src/main/java/dev/riversandroots/performance/AiWorldRevision.java).

### Reed-bed collisions

Inspection found that reed beds already return reusable shapes: one stored outline, the shared full-cube shape for boats and the shared empty shape for other collision contexts. Rebuilding shapes was not the issue in the inspected code.

A regression fixture made **4,000 collision calls** and found only **two collision-shape objects**; **1,000 outline calls** reused **one outline object**. The entity-dependent distinction remains necessary: boats must be obstructed while living creatures can wade through. The navigation changes reduce repeated collision probing without changing that rule.

Sources: [reed-bed collision implementation](../src/main/java/dev/riversandroots/block/ReedBedBlock.java), the `RR_REED_SHAPE_REUSE` fixture record in the release benchmark evidence.

## Measured reductions in controlled fixtures

These results measure repeated work on fixed test fixtures. They are not whole-world TPS or FPS predictions. The tree comparison uses current fresh validation as its reference; the heron habitat comparison replays the copied 1.17 shoreline rule. Diagnostic counters were enabled for the measurements.

| Controlled workload | Reference work | Work after reuse | Observed result |
|---|---:|---:|---|
| 200 identical natural-tree selection requests | 200 scans; 125,000 inspected cells | 1 scan; 625 inspected cells | **99.5% fewer scan traversals/cells**, with identical eligibility decisions |
| 100 repeated habitat queries across 192 heron cells | 19,200 classifications | 192 classifications; 19,008 cache hits | **99.0% fewer classifications**, with identical answers |
| 20 unchanged failed heron destination searches | 20 candidate scans | 1 candidate scan | **95.0% fewer scans**; a terrain edit triggered another search |
| 1,152 beaver path transitions | 3,408 collision probes | 1,487 collision probes | **56.4% fewer probes**, with all pass/block decisions matching |
| 100 requests for an already active beaver route | An existing valid route | 0 additional path searches | The same path object and its progress were retained |
| 80 repeated blocked beaver work decisions | Fixed closed-pocket fixture | 6 actual searches; 44 failed-destination cache hits | Opening the doorway triggered a fresh successful route |

The blocked-work row records the optimized behavior; it does not claim that all 80 decisions previously launched a search. The tree fixture records seven paired timing arrays in its raw log, but those local Java timings include warmup and diagnostic overhead. The stable work counts above are the reported improvement. These observations were recorded in the focused fixtures; the final release evidence records the measurements from its completed validation run.

Evidence: the release bundle's `validation-evidence/performance/benchmark-results.json` collects the `BEAVER_TREE_CACHE_BENCHMARK`, `RR_PERF_HERON_HABITAT`, `RR_PERF_HERON_FAILED_SEARCH`, `RR_BEAVER_COLLISION_REPLAY` and `RR_BEAVER_FAILED_ROUTE_CACHE` records. The full-suite output is retained in `validation-evidence/final-validation.log`. The fixture implementations are [beaver cache tests](../src/gametest/java/dev/riversandroots/beaver/engineering/BeaverPerformanceGameTests.java), [heron performance tests](../src/gametest/java/dev/riversandroots/test/HeronPerformanceGameTests.java) and [beaver navigation tests](../src/gametest/java/dev/riversandroots/beaver/BeaverNavigationPerformanceGameTests.java).

## Configuration and optional diagnostics

The new settings belong in `config/riversandroots.json`:

```json
{
  "aiPathfindingBudgetPerWorldTick": 16,
  "aiDiagnosticsEnabled": false
}
```

These are additions to the existing configuration object. Existing configuration files use these defaults when the fields are absent. The path budget accepts **1–128** and applies separately to each dimension. A lower setting spreads new decisions over more ticks; a higher setting admits more searches at once. The default is the starting point for ordinary use. Restart the world/server after editing the configuration.

Diagnostics are disabled by default. An operator, or a single-player user with commands enabled, can collect them temporarily in the current dimension:

| Command | Effect |
|---|---|
| `/riversandroots performance start` | Clears old totals and begins recording |
| `/riversandroots performance status` | Shows counters, timing summaries and the configured budget |
| `/riversandroots performance dump` | Writes a structured snapshot to the server log under `RIVERS_AND_ROOTS_AI` |
| `/riversandroots performance stop` | Stops recording and displays the retained totals |
| `/riversandroots performance reset` | Clears totals while preserving the recording/stopped state |

Counters cover tree/material and habitat reuse, scan work, path requests, deferrals, route reuse and collision probes. Timers retain call count, total duration and maximum duration. The disabled path performs no diagnostic clock reads or per-sample allocation. Recording itself has overhead, so use matching settings when comparing two runs.

For a useful follow-up, run the same location with the same simulation distance, comparable animal counts and the same construction/fishing activity. Keep the integrated server unpaused, allow a similar warmup, then capture a fresh Spark profile and a diagnostic snapshot. The two supplied older captures cannot substitute for that controlled comparison.

Sources: [configuration](../src/main/java/dev/riversandroots/ModConfig.java), [diagnostics](../src/main/java/dev/riversandroots/performance/AiDiagnostics.java), [commands](../src/main/java/dev/riversandroots/performance/AiPerformanceCommands.java).

## Compatibility and validation scope

The mod remains a Minecraft **1.21.1 Fabric** mod targeting **Java 21**. The normal project keeps its Fabric Loader **0.16.14** baseline. The exact C2ME release in the supplied profile separately requires **Fabric Loader 0.18.3 or later**; the profile and optional compatibility setup use **0.20.1**. Lithium and C2ME are optional performance mods, rather than new Rivers and Roots dependencies.

The compatibility setup uses an ordinary production Fabric Loader runtime with the original official Lithium and C2ME JARs. Only Rivers and Roots' own test addon is remapped by its normal Loom toolchain; the external performance mods remain unchanged. An initial development-harness attempt correctly stopped because the official C2ME artifact was built with Loom 1.17.21 and the stable source project uses Loom 1.10.5. The production harness removes that remapping mismatch; it is a tooling limitation, rather than an observed mod runtime failure. No third-party metadata or version guard is bypassed.

C2ME's optional native-math module declares Java 25; its main distribution supports Java 21, with optional modules subject to Fabric's dependency resolution. The compatibility report identifies any module omitted by that resolution and its declared requirement. Fabric's official headless GameTest server exercises the real loaded world and test fixtures without starting an ordinary public server listener.

The cache hooks observe successful block changes after the underlying engine applies them. They do not replace Minecraft's pathfinder, run animal AI asynchronously or change performance-mod options.

Read [VALIDATION.md](../VALIDATION.md) and the release validation report for the final build, full gameplay suite and optional compatibility-run results, including their practical limits. The complete bundle retains `validation-evidence/final-validation.log` and `validation-evidence/compatibility-validation.log` for those runs. The focused fixtures above verify cache invalidation, fresh construction protection, loaded-chunk behavior, failure recovery and preserved movement paths. They cannot reproduce every combination of terrain, third-party mods, client rendering and long-running player activity.

Official dependency references: [Lithium 0.15.4 for Fabric](https://modrinth.com/mod/lithium/version/N08Z8wog), [C2ME 0.4.0-alpha.0.30 for 1.21.1](https://modrinth.com/mod/c2me-fabric/version/KxcgERSN), [Fabric Loader 0.20.1 metadata](https://meta.fabricmc.net/v2/versions/loader/1.21.1/0.20.1). Exact downloaded manifests and hashes are retained in `compatibility-dependencies.json` with the compatibility validation evidence.
