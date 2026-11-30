package dev.riversandroots.beaver;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiWorkBudget;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.CollisionView;
import net.minecraft.world.chunk.ChunkCache;

/** Real Minecraft collision replay and navigation recovery, with decisions isolated from movement. */
public final class BeaverNavigationPerformanceGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private record Edge(Vec3d from, Vec3d to) {}

    private static BeaverEntity fixture(TestContext context) {
        var world = context.getWorld();
        for (int x = 6; x <= 38; x++)
            for (int z = 6; z <= 38; z++) {
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 2, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 3; y <= 7; y++)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
        var beaver = BeaverContent.BEAVER.create(world);
        context.assertTrue(beaver != null, "The registered beaver must exist");
        beaver.setUuid(new UUID(0, 0));
        beaver.setAiDisabled(true);
        beaver.setNoGravity(true);
        beaver.setOnGround(true);
        Vec3d feet = Vec3d.ofBottomCenter(context.getAbsolutePos(new BlockPos(20, 3, 20)));
        beaver.refreshPositionAndAngles(feet.x, feet.y, feet.z, 0, 0);
        return beaver;
    }

    private static Method method(String name, Class<?>... arguments) {
        try {
            Class<?> navigation = Class.forName("dev.riversandroots.beaver.BeaverEntity$BeaverNavigation");
            Method method = navigation.getDeclaredMethod(name, arguments);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static boolean transition(
            Method method, CollisionView view, BeaverEntity beaver, Edge edge, Map<Vec3d, Boolean> samples) {
        try {
            return (boolean) method.invoke(null, view, beaver, edge.from(), edge.to(), samples);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static long counter(ServerWorld world, String key) {
        return AiDiagnostics.snapshot(world).counters().getOrDefault(key, 0L);
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_collision_replay", tickLimit = 20)
    public void searchLocalCollisionReusePreservesEveryTransitionAndReadsLessTerrain(TestContext context) {
        var world = context.getWorld();
        var beaver = fixture(context);
        // Include accepted diagonals and rejected solid transitions. The repeated
        // directed edges are the same samples visited by the A* successor filter.
        BlockPos obstacle = context.getAbsolutePos(new BlockPos(16, 3, 16));
        world.setBlockState(obstacle, Blocks.STONE.getDefaultState(), FLAGS);
        CollisionView view = new ChunkCache(
                world, context.getAbsolutePos(new BlockPos(4, 0, 4)), context.getAbsolutePos(new BlockPos(40, 10, 40)));
        List<Edge> edges = new ArrayList<>();
        for (int x = 10; x < 22; x++)
            for (int z = 10; z < 22; z++)
                for (int dx = -1; dx <= 1; dx++)
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dz == 0) continue;
                        Vec3d from = Vec3d.ofBottomCenter(context.getAbsolutePos(new BlockPos(x, 3, z)));
                        Vec3d to = Vec3d.ofBottomCenter(context.getAbsolutePos(new BlockPos(x + dx, 3, z + dz)));
                        edges.add(new Edge(from, to));
                    }
        Method transition =
                method("transitionClear", CollisionView.class, MobEntity.class, Vec3d.class, Vec3d.class, Map.class);
        AiDiagnostics.setEnabled(world, true);
        AiDiagnostics.reset(world);
        List<Boolean> baseline = new ArrayList<>();
        for (Edge edge : edges) baseline.add(transition(transition, view, beaver, edge, null));
        long uncached = counter(world, "beaver.nav.collision.probes");
        AiDiagnostics.reset(world);
        Map<Vec3d, Boolean> samples = new HashMap<>();
        int rejected = 0;
        for (int i = 0; i < edges.size(); i++) {
            boolean result = transition(transition, view, beaver, edges.get(i), samples);
            context.assertTrue(result == baseline.get(i), "Caching must preserve transition " + i);
            if (!result) rejected++;
        }
        long cached = counter(world, "beaver.nav.collision.probes"),
                hits = counter(world, "beaver.nav.collision_cache.hit");
        context.assertTrue(
                rejected > 0 && rejected < edges.size(), "The replay contains both passable and blocked geometry");
        context.assertTrue(
                hits > 0 && cached < uncached * 3 / 4,
                "Real collision probes fall by at least a quarter without changing a route decision");
        context.assertTrue(samples.size() <= 4096, "Per-search samples stay bounded");
        // A new search starts with a fresh map and sees an edited obstruction.
        world.setBlockState(obstacle, Blocks.AIR.getDefaultState(), FLAGS);
        samples.clear();
        Edge throughObstacle = new Edge(Vec3d.ofBottomCenter(obstacle.west()), Vec3d.ofBottomCenter(obstacle));
        context.assertTrue(
                transition(transition, view, beaver, throughObstacle, samples),
                "A new search immediately sees the opened route");
        System.out.println("RR_BEAVER_COLLISION_REPLAY transitions=" + edges.size() + " uncachedProbes=" + uncached
                + " cachedProbes=" + cached + " cacheHits=" + hits + " sameDecisions=true blockedTransitions="
                + rejected + " cacheBound=4096");
        AiDiagnostics.setEnabled(world, false);
        AiDiagnostics.reset(world);
        beaver.discard();
        context.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_failed_route_cache", tickLimit = 20)
    public void failedDestinationsBackOffButAnOpenedDoorIsRetriedImmediately(TestContext context) {
        var world = context.getWorld();
        var beaver = fixture(context);
        BlockPos pocket = beaver.getBlockPos(), target = pocket.west(10);
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                if (dx != 0 || dz != 0)
                    for (int dy = 0; dy <= 2; dy++)
                        world.setBlockState(pocket.add(dx, dy, dz), Blocks.STONE.getDefaultState(), FLAGS);
        // Keep the physical position fixed to isolate exactly the repeated failed
        // destination workload. Existing route-recovery tests cover real movement.
        AiWorkBudget.clear(world);
        AiDiagnostics.setEnabled(world, true);
        AiDiagnostics.reset(world);
        for (int tick = 0; tick < 80; tick++) {
            beaver.age = tick;
            beaver.mealNavigate(target, .9);
        }
        long requests = counter(world, "beaver.nav.path.requests"),
                hits = counter(world, "beaver.nav.failure_cache.hit");
        context.assertTrue(
                requests > 0 && requests <= 8,
                "Eighty repeated blocked decisions need at most eight actual A* searches, got " + requests);
        context.assertTrue(hits >= 30, "Unchanged unreachable destinations use their bounded cooldown, got " + hits);
        context.assertTrue(
                !beaver.pathSearchDeferred(), "This isolated test must measure failure reuse, not quota exhaustion");
        context.assertTrue(beaver.getNavigation().isIdle(), "A closed stone pocket never produces a traversable path");
        for (int dy = 0; dy <= 2; dy++)
            world.setBlockState(pocket.west().up(dy), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        beaver.age = 81;
        beaver.mealNavigate(target, .9);
        var path = beaver.getNavigation().getCurrentPath();
        context.assertTrue(
                path != null && path.reachesTarget(),
                "A geometry change invalidates the failure before its expiry and uses the actual doorway");
        context.assertTrue(
                counter(world, "beaver.nav.path.requests") > requests, "The open door triggers a fresh path search");
        // Asking for the still-productive destination retains the same route.
        long beforeReuse = counter(world, "beaver.nav.path.requests");
        for (int i = 0; i < 100; i++)
            context.assertTrue(
                    beaver.getNavigation().findPathTo(target, 0) == path,
                    "A valid route keeps its path object and progress");
        context.assertTrue(
                counter(world, "beaver.nav.path.requests") == beforeReuse, "Existing-path reuse spends no A* budget");
        System.out.println("RR_BEAVER_FAILED_ROUTE_CACHE decisions=80 actualPathRequests=" + requests + " cooldownHits="
                + hits + " openedDoorRetried=true reusedPathCalls=100 reusedPathSearches=0");
        AiDiagnostics.setEnabled(world, false);
        AiDiagnostics.reset(world);
        AiWorkBudget.clear(world);
        beaver.discard();
        context.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_budget_contention", tickLimit = 20)
    public void aOnePathBudgetRetainsDinnerCandidatesAndNeverTreatsWaitingAsAStall(TestContext context) {
        var world = context.getWorld();
        var beaver = fixture(context);
        BlockPos origin = beaver.getBlockPos();
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++)
                world.setBlockState(origin.add(dx, 0, dz), Blocks.WATER.getDefaultState(), FLAGS);
        beaver.mealFood(new ItemStack(Items.STICK));
        BeaverMeals meals;
        try {
            var field = BeaverEntity.class.getDeclaredField("meals");
            field.setAccessible(true);
            meals = (BeaverMeals) field.get(beaver);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        int savedLimit = RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick;
        try {
            RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick = 1;
            AiWorkBudget.clear(world);
            AiDiagnostics.setEnabled(world, true);
            AiDiagnostics.reset(world);
            context.assertTrue(
                    AiWorkBudget.tryAcquire(world, new UUID(0, 1)), "Another animal spends the only path slot");
            for (int i = 0; i < 6; i++) {
                beaver.age = i;
                context.assertTrue(
                        meals.tick(world, null), "A queued dinner search keeps the mouthful and its sitting");
                context.assertTrue(beaver.pathSearchDeferred(), "This fixture must actually encounter the path quota");
            }
            context.assertTrue(
                    counter(world, "beaver.nav.dinner.scan") == 1, "Six quota retries scan the shoreline only once");
            context.assertTrue(
                    counter(world, "beaver.nav.dinner.resumed") == 5,
                    "The five retries retain the 24-position shortlist");
            context.assertTrue(
                    beaver.mealFood().isOf(Items.STICK) && beaver.mealFood().getCount() == 1,
                    "Waiting never drops or duplicates the held item");
            AiWorkBudget.clear(world);
            beaver.age = 7;
            meals.tick(world, null);
            context.assertTrue(
                    beaver.getNavigation().getCurrentPath() != null
                            && !beaver.getNavigation().isIdle(),
                    "The queued dinner search starts a real route as soon as one path slot is available");
            // Lose the active route, then keep the world quota busy longer than
            // the ordinary 180-tick stall timeout. No animal movement is scripted.
            beaver.stopMealRoute();
            AiWorkBudget.clear(world);
            context.assertTrue(
                    AiWorkBudget.tryAcquire(world, new UUID(0, 2)),
                    "A different animal occupies the single replacement slot");
            for (int i = 0; i < 220; i++) {
                beaver.age = 8 + i;
                meals.tick(world, null);
            }
            context.assertTrue(
                    beaver.mealFood().isOf(Items.STICK) && beaver.mealFood().getCount() == 1,
                    "Quota wait time cannot blacklist the dinner spot, finish the sitting or abandon the food");
            AiWorkBudget.clear(world);
            beaver.age = 230;
            meals.tick(world, null);
            context.assertTrue(
                    beaver.getNavigation().getCurrentPath() != null
                            && !beaver.getNavigation().isIdle(),
                    "The same dining destination resumes after prolonged scheduling contention");
            System.out.println(
                    "RR_BEAVER_BUDGET_CONTENTION budget=1 dinnerRetries=6 dinnerScans=1 resumedScans=5 queuedRouteTicks=220 foodRetained=1 resumed=true");
        } finally {
            RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick = savedLimit;
            AiDiagnostics.setEnabled(world, false);
            AiDiagnostics.reset(world);
            AiWorkBudget.clear(world);
            beaver.discard();
        }
        context.complete();
    }
}
