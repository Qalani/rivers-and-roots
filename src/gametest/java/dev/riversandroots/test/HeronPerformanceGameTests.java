package dev.riversandroots.test;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.entity.HeronHabitat;
import dev.riversandroots.entity.HeronNavigation;
import dev.riversandroots.entity.ModEntities;
import dev.riversandroots.fishery.FisheryContent;
import dev.riversandroots.fishery.SustainableFisheryBlockEntity;
import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiWorkBudget;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;

/** Real-world checks of cache correctness, work reduction and deferred movement decisions. */
public final class HeronPerformanceGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static void pool(TestContext context) {
        context.setTime(6000);
        context.getWorld().resetWeather();
        for (int x = 1; x <= 10; x++)
            for (int z = 1; z <= 10; z++) {
                BlockPos base = context.getAbsolutePos(new BlockPos(x, 1, z));
                context.getWorld().setBlockState(base, Blocks.STONE.getDefaultState(), FLAGS);
                boolean rim = x == 1 || x == 10 || z == 1 || z == 10;
                context.getWorld()
                        .setBlockState(base.up(), (rim ? Blocks.STONE : Blocks.WATER).getDefaultState(), FLAGS);
                for (int y = 2; y <= 5; y++)
                    context.getWorld().setBlockState(base.up(y), Blocks.AIR.getDefaultState(), FLAGS);
            }
    }

    private static long counter(ServerWorld world, String name) {
        return AiDiagnostics.snapshot(world).counters().getOrDefault(name, 0L);
    }

    private static Path wading(HeronEntity bird, int radius, boolean recovery) {
        try {
            Method method = HeronEntity.class.getDeclaredMethod("findWadingPath", int.class, boolean.class);
            method.setAccessible(true);
            return (Path) method.invoke(bird, radius, recovery);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "heron_performance_cache_edits", tickLimit = 40)
    public void CachedHabitatImmediatelyReflectsWaterBedAndWallEdits(TestContext context) {
        pool(context);
        ServerWorld world = context.getWorld();
        boolean enabled = AiDiagnostics.enabled(world);
        AiDiagnostics.setEnabled(world, true);
        AiDiagnostics.reset(world);
        HeronHabitat.clear(world);
        try {
            BlockPos feet = context.getAbsolutePos(new BlockPos(5, 2, 5));
            context.assertTrue(
                    HeronHabitat.isShallowWater(world, feet) && HeronHabitat.isWadingCell(world, feet),
                    "A source-water column with a solid bed is shallow habitat");
            long scans = counter(world, "heron.habitat.scan");
            HeronHabitat.isWadingCell(world, feet);
            context.assertTrue(
                    counter(world, "heron.habitat.scan") == scans, "Unchanged cells reuse a single classification");
            world.setBlockState(feet.down(), Blocks.WATER.getDefaultState(), FLAGS);
            context.assertFalse(
                    HeronHabitat.isWadingCell(world, feet),
                    "Removing the bed must invalidate the previously safe shallow cell immediately");
            world.setBlockState(feet.down(), Blocks.STONE.getDefaultState(), FLAGS);
            context.assertTrue(
                    HeronHabitat.isWadingCell(world, feet),
                    "Restoring the bed must invalidate a cached negative answer immediately");
            BlockPos bank = context.getAbsolutePos(new BlockPos(1, 3, 5));
            context.assertTrue(HeronHabitat.isWadingCell(world, bank), "The rim is a dry bank beside lower water");
            world.setBlockState(bank, Blocks.STONE.getDefaultState(), FLAGS);
            context.assertFalse(HeronHabitat.isWadingCell(world, bank), "A new wall invalidates bank clearance");
            world.setBlockState(bank, Blocks.AIR.getDefaultState(), FLAGS);
            context.assertTrue(HeronHabitat.isWadingCell(world, bank), "A removed wall reopens the bank");
            world.setBlockState(bank.east().down(), Blocks.STONE.getDefaultState(), FLAGS);
            context.assertFalse(
                    HeronHabitat.isWadingCell(world, bank),
                    "Removing the adjacent water invalidates the dry-bank answer");

            long beforeChunkEvent = counter(world, "heron.habitat.scan");
            HeronHabitat.chunkChanged(world, feet.getX() >> 4, feet.getZ() >> 4);
            HeronHabitat.isWadingCell(world, feet);
            context.assertTrue(
                    counter(world, "heron.habitat.scan") > beforeChunkEvent,
                    "A chunk unload/reload event discards old answers even if the block state looks unchanged");
            int loaded = world.getChunkManager().getLoadedChunkCount();
            context.assertFalse(
                    HeronHabitat.isWadingCell(world, new BlockPos(29000000, 64, 29000000)),
                    "Unloaded habitat is unavailable");
            context.assertTrue(
                    loaded == world.getChunkManager().getLoadedChunkCount(),
                    "Checking unavailable habitat cannot synchronously load a chunk");
        } finally {
            AiDiagnostics.setEnabled(world, enabled);
        }
        context.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "heron_performance_cache_work", tickLimit = 40)
    public void RepeatedRealHabitatQueriesPreserveAnswersAndAvoidRepeatedScans(TestContext context) {
        pool(context);
        ServerWorld world = context.getWorld();
        List<BlockPos> positions = new ArrayList<>();
        for (int x = 2; x <= 9; x++)
            for (int z = 2; z <= 9; z++)
                for (int y = 2; y <= 4; y++) positions.add(context.getAbsolutePos(new BlockPos(x, y, z)));
        int repetitions = 100;
        long baselineTrue = 0;
        for (int repeat = 0; repeat < repetitions; repeat++)
            for (BlockPos pos : positions) if (legacyWading(world, pos)) baselineTrue++;
        boolean enabled = AiDiagnostics.enabled(world);
        AiDiagnostics.setEnabled(world, true);
        AiDiagnostics.reset(world);
        HeronHabitat.clear(world);
        try {
            long optimizedTrue = 0;
            for (int repeat = 0; repeat < repetitions; repeat++)
                for (BlockPos pos : positions) if (HeronHabitat.isWadingCell(world, pos)) optimizedTrue++;
            long scans = counter(world, "heron.habitat.scan"), hits = counter(world, "heron.habitat.hit");
            long queries = (long) positions.size() * repetitions;
            context.assertTrue(
                    optimizedTrue == baselineTrue,
                    "The optimized answers must match the copied 1.17 shore rule for every query");
            context.assertTrue(
                    scans == positions.size() && hits == queries - scans,
                    "Each unique static cell is scanned once, with every subsequent query using the bounded cache; scans="
                            + scans + ", hits=" + hits);
            RiversAndRoots.LOGGER.info(
                    "RR_PERF_HERON_HABITAT {\"baseline_evaluations\":{},\"optimized_scans\":{},\"cache_hits\":{},\"same_answers\":true}",
                    queries,
                    scans,
                    hits);
        } finally {
            AiDiagnostics.setEnabled(world, enabled);
        }
        context.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "heron_performance_failed_search", tickLimit = 40)
    public void FailedShoreSearchCoolsDownButARelevantEditAllowsAnImmediateRetry(TestContext context) {
        ServerWorld world = context.getWorld();
        for (int x = 8; x <= 40; x++)
            for (int z = 8; z <= 40; z++) {
                BlockPos base = context.getAbsolutePos(new BlockPos(x, 1, z));
                world.setBlockState(base, Blocks.STONE.getDefaultState(), FLAGS);
                for (int dy = 1; dy <= 5; dy++) world.setBlockState(base.up(dy), Blocks.AIR.getDefaultState(), FLAGS);
            }
        HeronEntity bird = context.spawnMob(ModEntities.HERON, 24.5F, 2, 24.5F);
        boolean enabled = AiDiagnostics.enabled(world);
        AiDiagnostics.setEnabled(world, true);
        AiDiagnostics.reset(world);
        try {
            for (int repeat = 0; repeat < 20; repeat++)
                context.assertTrue(wading(bird, 12, true) == null, "Dry land has no shoreline destination");
            context.assertTrue(
                    counter(world, "heron.wading.search") == 1 && counter(world, "heron.wading.cooldown") == 19,
                    "Twenty immediate failed decisions must perform one candidate scan, not twenty");
            world.setBlockState(bird.getBlockPos().east(4), Blocks.WATER.getDefaultState(), FLAGS);
            wading(bird, 12, true);
            context.assertTrue(
                    counter(world, "heron.wading.search") == 2,
                    "A player adding nearby water immediately cancels the failed-search cooldown");
            RiversAndRoots.LOGGER.info(
                    "RR_PERF_HERON_FAILED_SEARCH {\"baseline_candidate_scans\":20,\"optimized_candidate_scans\":1,\"edit_triggered_retry\":true}");
        } finally {
            AiDiagnostics.setEnabled(world, enabled);
        }
        context.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "heron_performance_path_reuse", tickLimit = 60)
    public void ValidRoutesReuseTheirPathAndBudgetDeferralDoesNotCancelMovement(TestContext context) {
        pool(context);
        ServerWorld world = context.getWorld();
        HeronEntity bird = context.spawnMob(ModEntities.HERON, 3.5F, 2, 3.5F);
        context.runAtTick(2, () -> {
            boolean enabled = AiDiagnostics.enabled(world);
            AiDiagnostics.setEnabled(world, true);
            AiDiagnostics.reset(world);
            AiWorkBudget.clear(world);
            try {
                BlockPos target = context.getAbsolutePos(new BlockPos(8, 2, 8));
                HeronNavigation navigation = (HeronNavigation) bird.getNavigation();
                Path path = navigation.findPathTo(target, 0);
                context.assertTrue(
                        path != null && path.reachesTarget() && navigation.startMovingAlong(path, .9),
                        "The real pathfinder must find a usable shallow-water route");
                for (int repeat = 0; repeat < 20; repeat++)
                    context.assertTrue(
                            navigation.findPathTo(target, 0) == path,
                            "An active unchanged destination reuses the same path object");
                context.assertTrue(
                        counter(world, "heron.path.request") == 1 && counter(world, "heron.path.reused") == 20,
                        "Repeated requests to an active destination must not consume further A* work or shared budget");
                exhaustBudget(world);
                Path denied = navigation.findPathTo(context.getAbsolutePos(new BlockPos(8, 2, 3)), 0);
                context.assertTrue(
                        denied == null && navigation.wasLastSearchDeferred(),
                        "A spent shared budget explicitly defers a new path");
                navigation.startMovingAlong(denied, .9);
                context.assertTrue(
                        navigation.getCurrentPath() == path && !navigation.isIdle(),
                        "Deferral preserves the previous valid route and its continuous steering");
                while (!path.isFinished() && path.getCurrentNodePos().equals(bird.getBlockPos())) path.next();
                context.assertFalse(
                        path.isFinished(), "The distant target provides a next node beyond the bird's feet");
                BlockPos next = path.getCurrentNodePos();
                world.setBlockState(next, Blocks.STONE.getDefaultState(), FLAGS);
                navigation.tick();
                context.assertTrue(
                        navigation.isIdle(), "A real new obstacle still invalidates the active route immediately");
            } finally {
                AiDiagnostics.setEnabled(world, enabled);
                AiWorkBudget.clear(world);
            }
            context.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_performance_deferred_shortlist",
            tickLimit = 60)
    public void DeferredWadingSearchKeepsItsShortlistUntilBudgetIsAvailable(TestContext context) {
        pool(context);
        ServerWorld world = context.getWorld();
        HeronEntity bird = context.spawnMob(ModEntities.HERON, 4.5F, 2, 4.5F);
        boolean[] enabled = {false};
        context.runAtTick(2, () -> {
            enabled[0] = AiDiagnostics.enabled(world);
            AiDiagnostics.setEnabled(world, true);
            AiDiagnostics.reset(world);
            AiWorkBudget.clear(world);
            exhaustBudget(world);
            context.assertTrue(wading(bird, 7, false) == null, "The first attempt must wait for the world path budget");
            for (int n = 0; n < 4; n++)
                context.assertTrue(
                        wading(bird, 7, false) == null, "Repeated budget deferrals cannot fabricate a route");
            context.assertTrue(
                    counter(world, "heron.wading.search") == 1 && counter(world, "heron.wading.resumed") == 4,
                    "One shortlist survives repeated deferred requests without resampling destinations");
        });
        context.runAtTick(3, () -> {
            try {
                Path path = wading(bird, 7, false);
                context.assertTrue(
                        path != null && path.reachesTarget(),
                        "The queued decision can find a route when budget becomes available");
                context.assertTrue(
                        counter(world, "heron.wading.search") == 1,
                        "An unchanged loaded pool reuses the existing shortlist on the next tick");
            } finally {
                AiDiagnostics.setEnabled(world, enabled[0]);
                AiWorkBudget.clear(world);
            }
            context.complete();
        });
    }

    private static void exhaustBudget(ServerWorld world) {
        for (int i = 0; i < 4096; i++) if (!AiWorkBudget.tryAcquire(world, new UUID(0x11800000L, i))) return;
        throw new AssertionError("The configured world path budget must be finite during this test");
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "heron_performance_shallow_edge", tickLimit = 100)
    public void ShallowEdgeStartsFromActualFeetAndSavedDecisionsKeepTheirDeadline(TestContext context) {
        pool(context);
        ServerWorld world = context.getWorld();
        for (int z = 2; z <= 9; z++) {
            world.setBlockState(context.getAbsolutePos(new BlockPos(4, 0, z)), Blocks.STONE.getDefaultState(), FLAGS);
            world.setBlockState(context.getAbsolutePos(new BlockPos(4, 1, z)), Blocks.WATER.getDefaultState(), FLAGS);
        }
        // Exact fractional X/Z from the frozen fishery regression: the body
        // overlaps a deep column, although its real centre feet remain shallow.
        HeronEntity bird = context.spawnMob(ModEntities.HERON, 5.274F, 2, 5.171F);
        var start = bird.getPos();
        double[] furthest = {0};
        HeronEntity restored = ModEntities.HERON.create(world);
        NbtCompound old = new NbtCompound();
        old.putInt("RRNextFisheryRaid", 20);
        restored.readCustomDataFromNbt(old);
        restored.setAiDisabled(true);
        BlockPos rest = context.getAbsolutePos(new BlockPos(8, 2, 8));
        restored.refreshPositionAndAngles(rest.getX() + .5, rest.getY(), rest.getZ() + .5, 0, 0);
        world.spawnEntity(restored);
        context.runAtTick(2, () -> {
            NbtCompound saved = new NbtCompound();
            restored.writeCustomDataToNbt(saved);
            context.assertTrue(
                    saved.getInt("RRNextFisheryRaid") == Math.max(0, 20 - restored.age),
                    "Initial staggering cannot rewrite an already restored raid deadline");
            BlockPos corner = BlockPos.ofFloored(bird.getBoundingBox().minX, bird.getY(), bird.getBoundingBox().minZ);
            context.assertTrue(
                    HeronHabitat.isWadingCell(world, bird.getBlockPos()) && !HeronHabitat.isWadingCell(world, corner),
                    "The fixture must reproduce shallow feet with the bounding-box corner over deep water");
            Path path = bird.getNavigation().findPathTo(context.getAbsolutePos(new BlockPos(8, 2, 5)), 0);
            context.assertTrue(
                    path != null && path.reachesTarget(),
                    "The real pathfinder can route out of the shallow/deep boundary");
            context.assertTrue(
                    path.getNodePos(0).equals(bird.getBlockPos()),
                    "The route starts at the bird's actual permitted feet, not an invalid deep corner");
            context.assertTrue(bird.getNavigation().startMovingAlong(path, .9), "The live route starts normally");
        });
        context.runAtEveryTick(() -> {
            if (context.getTick() < 2 || context.getTick() >= 75) return;
            furthest[0] = Math.max(furthest[0], bird.getPos().squaredDistanceTo(start));
            context.assertTrue(
                    HeronHabitat.isWadingCell(world, bird.getBlockPos()),
                    "Actual movement still remains inside the allowed shallow habitat");
        });
        context.runAtTick(75, () -> {
            context.assertTrue(
                    furthest[0] >= 1,
                    "The boundary bird must physically walk at least one block instead of choosing and immediately cancelling every route");
            context.complete();
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "heron_performance_raid_quota", tickLimit = 60)
    public void OnePathPerTickStillFindsTheSecondRaidApproachAndKeepsDeferredIntent(TestContext context) {
        pool(context);
        ServerWorld world = context.getWorld();
        BlockPos stationPos = context.getAbsolutePos(new BlockPos(7, 3, 5));
        world.setBlockState(stationPos, FisheryContent.FISHERIES.getFirst().getDefaultState(), FLAGS);
        SustainableFisheryBlockEntity station = (SustainableFisheryBlockEntity) world.getBlockEntity(stationPos);
        station.setStack(0, new ItemStack(Items.SALMON, 8));
        // This is the first suitable water cell in the original candidate order.
        // Its solid headroom prevents the actual pathfinder from reaching it.
        world.setBlockState(context.getAbsolutePos(new BlockPos(5, 3, 5)), Blocks.STONE.getDefaultState(), FLAGS);
        HeronEntity bird = context.spawnMob(ModEntities.HERON, 3.5F, 2, 5.5F);
        int originalLimit = RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick;
        boolean originalEnabled = AiDiagnostics.enabled(world);
        Goal[] pending = {null};
        context.runAtTick(2, () -> {
            RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick = 1;
            AiWorkBudget.clear(world);
            AiDiagnostics.setEnabled(world, true);
            AiDiagnostics.reset(world);
            try {
                field(bird, "nextFisheryRaidAge", 0);
                chooseRaidRoll(bird, true);
                Goal first = raidGoal(bird);
                context.assertTrue(
                        first.canStart(),
                        "A single budget token can find a reachable raid approach after the blocked first candidate");
                Path selected = (Path) field(first, "path");
                context.assertTrue(
                        selected.getTarget().toBottomCenterPos().squaredDistanceTo(stationPos.toCenterPos()) <= 6.25,
                        "The selected lower-bank endpoint must lie inside the same actual feet-to-station radius used by the visible strike");
                context.assertTrue(
                        counter(world, "heron.path.request") == 1, "The bounded raid approaches share one A* request");

                field(bird, "nextFisheryRaidAge", 0);
                chooseRaidRoll(bird, true);
                pending[0] = raidGoal(bird);
                context.assertFalse(pending[0].canStart(), "A second decision explicitly waits for next tick's budget");
                context.assertTrue(
                        (boolean) field(pending[0], "pathPending"),
                        "The denied decision retains its selected station and approach list");
            } catch (RuntimeException | Error failure) {
                RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick = originalLimit;
                AiDiagnostics.setEnabled(world, originalEnabled);
                AiWorkBudget.clear(world);
                throw failure;
            }
        });
        context.runAtTick(3, () -> {
            try {
                field(bird, "nextFisheryRaidAge", 0);
                // If resumption rerolled its original quarter-chance decision,
                // this deliberately chosen random state would cancel the raid.
                chooseRaidRoll(bird, false);
                context.assertTrue(
                        pending[0].canStart(),
                        "A deferred raid resumes its original intent without rerolling the chance or restarting an unreachable first approach");
                context.assertTrue(
                        counter(world, "heron.path.request") == 2,
                        "Exactly one real search ran in each of the two world ticks");
            } finally {
                RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick = originalLimit;
                AiDiagnostics.setEnabled(world, originalEnabled);
                AiWorkBudget.clear(world);
            }
            context.complete();
        });
    }

    private static Goal raidGoal(HeronEntity bird) {
        try {
            Class<?> type = Class.forName(HeronEntity.class.getName() + "$FisheryRaidGoal");
            var constructor = type.getDeclaredConstructor(HeronEntity.class);
            constructor.setAccessible(true);
            return (Goal) constructor.newInstance(bird);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void chooseRaidRoll(HeronEntity bird, boolean raid) {
        for (long seed = 0; seed < 10000; seed++) {
            bird.getRandom().setSeed(seed);
            if ((bird.getRandom().nextInt(4) == 0) == raid) {
                bird.getRandom().setSeed(seed);
                return;
            }
        }
        throw new AssertionError("Unable to select a deterministic raid decision");
    }

    private static Object field(Object object, String name) {
        try {
            var field = object.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(object);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void field(Object object, String name, Object value) {
        try {
            var field = object.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(object, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    // Exact pre-optimization 1.17 algorithm, retained only as a work/answer oracle.
    private static boolean legacyWater(BlockView world, BlockPos pos) {
        return world.getFluidState(pos).isIn(FluidTags.WATER);
    }

    private static boolean legacyShallow(BlockView world, BlockPos feet) {
        return legacyWater(world, feet)
                && !legacyWater(world, feet.up())
                && !legacyWater(world, feet.down())
                && !world.getBlockState(feet.down())
                        .getCollisionShape(world, feet.down())
                        .isEmpty();
    }

    private static boolean legacyWading(BlockView world, BlockPos feet) {
        if (legacyShallow(world, feet)) return true;
        if (!world.getFluidState(feet).isEmpty()
                || !world.getBlockState(feet).getCollisionShape(world, feet).isEmpty()
                || world.getBlockState(feet.down())
                        .getCollisionShape(world, feet.down())
                        .isEmpty()) return false;
        for (Direction direction : Direction.Type.HORIZONTAL) {
            BlockPos edge = feet.offset(direction);
            if (legacyWater(world, edge) || legacyWater(world, edge.down())) return true;
        }
        return false;
    }
}
