package dev.riversandroots.beaver.engineering;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.GnawedLogBlock;
import dev.riversandroots.performance.AiDiagnostics;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;

/** Cache hints never weaken mutation permissions or retain stale local terrain. */
public final class BeaverPerformanceGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_cache_edits", skyAccess = true)
    public void cachedTreeSelectionTracksTerrainAndProvenanceEdits(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos root = tree(context);
        BeaverTreeEligibilityCache.clear(world);
        context.assertTrue(BeaverEngineering.canGnaw(world, root), "An ordinary rooted tree is selectable");
        context.assertTrue(BeaverTreeEligibilityCache.treeCount(world) == 1, "The environmental scan is cached");
        world.setBlockState(root.east(4), Blocks.OAK_PLANKS.getDefaultState(), FLAGS);
        context.assertTrue(
                BeaverTreeEligibilityCache.treeCount(world) == 1, "A distant edit preserves this tree's cached scan");
        BlockPos nearby = root.east(2);
        world.setBlockState(nearby, Blocks.OAK_PLANKS.getDefaultState(), FLAGS);
        context.assertTrue(
                BeaverTreeEligibilityCache.treeCount(world) == 0,
                "A successful nearby block edit invalidates the cached scan immediately");
        context.assertFalse(BeaverEngineering.canGnaw(world, root), "A newly built structure protects the tree");
        world.setBlockState(nearby, Blocks.AIR.getDefaultState(), FLAGS);
        context.assertTrue(
                BeaverEngineering.canGnaw(world, root),
                "Removing the structure makes the natural tree selectable again");
        world.setBlockState(nearby, Blocks.OAK_LOG.getDefaultState(), FLAGS);
        context.assertTrue(
                BeaverEngineering.canGnaw(world, root),
                "Unrecorded neighboring natural wood is not a construction claim");
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        try {
            BeaverEngineering.recordPlayerPlacement(world, player, nearby);
            context.assertFalse(
                    BeaverEngineering.canGnaw(world, root),
                    "A provenance-only placement update invalidates the scan and protects structural wood");
            BeaverEngineering.recordPlayerBreak(world, nearby);
            context.assertTrue(
                    BeaverEngineering.canGnaw(world, root),
                    "Removing placement provenance also invalidates negative tree hints");
            context.complete();
        } finally {
            BeaverEngineering.recordPlayerBreak(world, nearby);
            BeaverTreeEligibilityCache.clear(world);
        }
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_cache_mutation", skyAccess = true)
    public void everyGnawRevalidatesEvenWhenASelectionHintWasNotInvalidated(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos root = tree(context), nearby = root.east(2);
        world.setBlockState(nearby, Blocks.OAK_LOG.getDefaultState(), FLAGS);
        BeaverTreeEligibilityCache.clear(world);
        context.assertTrue(GnawedLogBlock.eligible(world, root), "The worker can choose a natural tree");
        // Deliberately bypass the public edit hook to emulate a stale hint from
        // an integration changing provenance between selection and the next bite.
        var data = BeaverEngineering.state(world);
        data.placedLogs.add(nearby.asLong());
        try {
            context.assertTrue(
                    BeaverEngineering.canGnaw(world, root), "The deliberately stale selection hint still exists");
            context.assertFalse(
                    GnawedLogBlock.gnaw(world, root),
                    "The destructive gnaw independently detects the new structural log");
            context.assertTrue(
                    world.getBlockState(root).isOf(Blocks.OAK_LOG),
                    "Rejected gnaw leaves the exact original trunk intact");
            data.placedLogs.remove(nearby.asLong());
            context.assertTrue(
                    GnawedLogBlock.gnaw(world, root), "Removing the obstruction permits a fully revalidated gnaw");
            context.assertTrue(
                    world.getBlockState(root).isOf(BeaverContent.GNAWED_LOG),
                    "A valid gnaw still advances the physical trunk");
            boolean griefing = world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
            try {
                world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(false, world.getServer());
                context.assertFalse(
                        BeaverEngineering.canGnaw(world, root) || GnawedLogBlock.gnaw(world, root),
                        "A changed gamerule immediately denies cached selection and mutation");
            } finally {
                world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(griefing, world.getServer());
            }
            context.complete();
        } finally {
            data.placedLogs.remove(nearby.asLong());
            BeaverTreeEligibilityCache.clear(world);
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_cache_bounds", skyAccess = true)
    public void cacheBoundsChunkInvalidationAndWorldSeparationAreFinite(TestContext context) {
        ServerWorld world = context.getWorld();
        BeaverTreeEligibilityCache.clear(world);
        AtomicInteger scans = new AtomicInteger();
        var probe = (java.util.function.Supplier<BeaverTreeEligibilityCache.Scan>) () -> {
            scans.incrementAndGet();
            return new BeaverTreeEligibilityCache.Scan(true, true);
        };
        BlockPos root = context.getAbsolutePos(new BlockPos(15, 3, 15));
        BeaverTreeEligibilityCache.canopy(world, root, false, probe);
        BeaverTreeEligibilityCache.canopy(world, root, false, probe);
        context.assertTrue(scans.get() == 1, "Repeated hints reuse their environmental scan");
        BeaverTreeEligibilityCache.chunkChanged(world, (root.getX() + 2) >> 4, (root.getZ() + 2) >> 4);
        BeaverTreeEligibilityCache.canopy(world, root, false, probe);
        context.assertTrue(scans.get() == 2, "A boundary chunk load or unload invalidates the whole dependent tree");
        ServerWorld other = world.getServer().getWorld(net.minecraft.world.World.NETHER);
        if (other != null) {
            BeaverTreeEligibilityCache.clear(other);
            BeaverTreeEligibilityCache.canopy(other, root, false, probe);
            context.assertTrue(
                    scans.get() == 3, "Identical coordinates in another dimension have an independent cache");
            BeaverTreeEligibilityCache.clear(other);
        }
        for (int n = 0; n < BeaverTreeEligibilityCache.MAX_TREES + 20; n++)
            BeaverTreeEligibilityCache.canopy(world, root.add(n * 8, 0, 0), false, probe);
        context.assertTrue(
                BeaverTreeEligibilityCache.treeCount(world) == BeaverTreeEligibilityCache.MAX_TREES,
                "Selection cache cannot exceed its per-world hard cap");
        int materials = 0;
        states:
        for (var block : net.minecraft.registry.Registries.BLOCK)
            for (var state : block.getStateManager().getStates()) {
                BeaverTreeEligibilityCache.constructed(world, state, false, () -> false);
                materials++;
                if (materials > BeaverTreeEligibilityCache.MAX_MATERIALS + 10) break states;
            }
        context.assertTrue(
                BeaverTreeEligibilityCache.materialCount(world) <= BeaverTreeEligibilityCache.MAX_MATERIALS,
                "Modded state diversity cannot grow material classifications without bound");
        BlockPos unloaded = new BlockPos(28_000_000, 64, 28_000_000);
        context.assertTrue(
                world.getChunkManager().getWorldChunk(unloaded.getX() >> 4, unloaded.getZ() >> 4) == null,
                "The unloaded-area fixture starts without a world chunk");
        context.assertFalse(
                BeaverEngineering.canGnaw(world, unloaded),
                "An unloaded destination is rejected without querying its blocks");
        context.assertTrue(
                world.getChunkManager().getWorldChunk(unloaded.getX() >> 4, unloaded.getZ() >> 4) == null,
                "Eligibility never synchronously loads its destination");
        BeaverTreeEligibilityCache.clearAll();
        context.assertTrue(
                BeaverTreeEligibilityCache.treeCount(world) == 0
                        && BeaverTreeEligibilityCache.materialCount(world) == 0,
                "Tag reload/world disposal clears cached classifications and tree hints");
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_cache_expiry",
            skyAccess = true,
            tickLimit = 240)
    public void cachedHintsExpireAndVolatileColonyClearanceIsNeverRetained(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos root = context.getAbsolutePos(new BlockPos(8, 3, 8));
        BeaverTreeEligibilityCache.clear(world);
        AtomicInteger scans = new AtomicInteger();
        var stable = (java.util.function.Supplier<BeaverTreeEligibilityCache.Scan>) () -> {
            scans.incrementAndGet();
            return new BeaverTreeEligibilityCache.Scan(true, true);
        };
        BeaverTreeEligibilityCache.canopy(world, root, false, stable);
        BeaverTreeEligibilityCache.canopy(world, root, false, stable);
        context.assertTrue(scans.get() == 1, "A new entry is reused before expiry");
        BlockPos volatileRoot = root.east(8);
        var volatileScan = (java.util.function.Supplier<BeaverTreeEligibilityCache.Scan>) () -> {
            scans.incrementAndGet();
            return new BeaverTreeEligibilityCache.Scan(true, false);
        };
        BeaverTreeEligibilityCache.canopy(world, volatileRoot, false, volatileScan);
        BeaverTreeEligibilityCache.canopy(world, volatileRoot, false, volatileScan);
        context.assertTrue(scans.get() == 3, "A colony permission that can change without terrain is recomputed");
        context.runAtTick(BeaverTreeEligibilityCache.TTL_TICKS + 2, () -> {
            BeaverTreeEligibilityCache.canopy(world, root, false, stable);
            context.assertTrue(scans.get() == 4, "A fallback expiry rechecks unchanged-looking evidence");
            BeaverTreeEligibilityCache.clear(world);
            context.complete();
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_cache_benchmark", skyAccess = true)
    public void repeatSelectionEliminatesRedundantScansWithIdenticalDecisions(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos root = tree(context);
        boolean wasEnabled = AiDiagnostics.snapshot(world).enabled();
        AiDiagnostics.setEnabled(world, true);
        int requests = 200;
        try {
            // Warm Java execution before collecting seven paired observations.
            for (int n = 0; n < 100; n++) {
                BeaverEngineering.canGnawFresh(world, root);
                BeaverEngineering.canGnaw(world, root);
            }
            long[] freshNanos = new long[7], cachedNanos = new long[7];
            long freshScans = 0, cachedScans = 0, freshCells = 0, cachedCells = 0;
            for (int round = 0; round < 7; round++) {
                BeaverTreeEligibilityCache.clear(world);
                AiDiagnostics.reset(world);
                long started = System.nanoTime();
                int accepted = 0;
                for (int n = 0; n < requests; n++) if (BeaverEngineering.canGnawFresh(world, root)) accepted++;
                freshNanos[round] = System.nanoTime() - started;
                context.assertTrue(
                        accepted == requests, "Every uncached reference decision accepts the same rooted tree");
                var fresh = AiDiagnostics.snapshot(world);
                freshScans = fresh.counters().getOrDefault("beaver.tree.scan", 0L);
                freshCells = fresh.counters().getOrDefault("beaver.tree.cells", 0L);
                BeaverTreeEligibilityCache.clear(world);
                AiDiagnostics.reset(world);
                started = System.nanoTime();
                accepted = 0;
                for (int n = 0; n < requests; n++) if (BeaverEngineering.canGnaw(world, root)) accepted++;
                cachedNanos[round] = System.nanoTime() - started;
                context.assertTrue(accepted == requests, "Every cached decision agrees with the fresh reference");
                var cached = AiDiagnostics.snapshot(world);
                cachedScans = cached.counters().getOrDefault("beaver.tree.scan", 0L);
                cachedCells = cached.counters().getOrDefault("beaver.tree.cells", 0L);
                context.assertTrue(
                        freshScans == requests && cachedScans == 1,
                        "Two hundred identical decisions need one scan instead of two hundred");
                context.assertTrue(
                        freshCells == requests * 625L && cachedCells == 625,
                        "The exact 625-cell footprint is retained while 199 redundant traversals disappear");
            }
            RiversAndRoots.LOGGER.info(
                    "BEAVER_TREE_CACHE_BENCHMARK requests={} rounds=7 freshScans={} cachedScans={} freshCells={} cachedCells={} freshNanos={} cachedNanos={}",
                    requests,
                    freshScans,
                    cachedScans,
                    freshCells,
                    cachedCells,
                    Arrays.toString(freshNanos),
                    Arrays.toString(cachedNanos));
            context.complete();
        } finally {
            BeaverTreeEligibilityCache.clear(world);
            AiDiagnostics.reset(world);
            AiDiagnostics.setEnabled(world, wasEnabled);
        }
    }

    private static BlockPos tree(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos root = context.getAbsolutePos(new BlockPos(12, 3, 12));
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++)
                for (int dy = 0; dy <= 24; dy++)
                    world.setBlockState(root.add(dx, dy, dz), Blocks.AIR.getDefaultState(), FLAGS);
        world.setBlockState(root.down(), Blocks.DIRT.getDefaultState(), FLAGS);
        for (int y = 0; y < 4; y++) world.setBlockState(root.up(y), Blocks.OAK_LOG.getDefaultState(), FLAGS);
        world.setBlockState(root.up(4), Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true), FLAGS);
        return root;
    }
}
