package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.network.TransportHubPayload;
import dev.riversandroots.performance.AiWorkBudget;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

/** Cold-open latency, real cache reuse, frontier invalidation, exact berth queries and bounded admission. */
public final class TransportRouteCacheGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static void water(TestContext test, Collection<BlockPos> positions) {
        for (var p : positions) {
            var world = test.getWorld();
            world.setBlockState(p.down(), Blocks.STONE.getDefaultState(), FLAGS);
            world.setBlockState(p, Blocks.WATER.getDefaultState(), FLAGS);
            world.setBlockState(p.up(), Blocks.AIR.getDefaultState(), FLAGS);
            world.setBlockState(p.up(2), Blocks.AIR.getDefaultState(), FLAGS);
        }
    }

    private static TransportHubBlockEntity hub(TestContext test, BlockPos absolute) {
        test.getWorld().setBlockState(absolute, RiverDeliveryContent.HUB.getDefaultState(), FLAGS);
        var hub = (TransportHubBlockEntity) test.getWorld().getBlockEntity(absolute);
        TransportHubManager.touchHub(test.getWorld(), hub);
        return hub;
    }

    private static RiverDeliveryLandingBlockEntity landing(TestContext test, BlockPos absolute, Direction facing) {
        var world = test.getWorld();
        for (int y = 1; y <= 3; y++) world.setBlockState(absolute.up(y), Blocks.AIR.getDefaultState(), FLAGS);
        world.setBlockState(
                absolute,
                RiverDeliveryContent.LANDING
                        .getDefaultState()
                        .with(RiverDeliveryLandingBlock.FACING, facing)
                        .with(RiverDeliveryLandingBlock.WATERLOGGED, true),
                FLAGS);
        var landing = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(absolute);
        TransportHubManager.touch(world, landing);
        return landing;
    }

    private static TransportRoutePlanner.Endpoint endpoint(BlockPos water) {
        return new TransportRoutePlanner.Endpoint(water.north(), UUID.randomUUID(), water, 160);
    }

    private static void finish(TestContext test, TransportRoutePlanner planner, int slice) {
        for (int n = 0; n < 100_000 && planner.hasWork(test.getWorld()); n++)
            test.assertTrue(
                    planner.step(test.getWorld(), slice) <= slice,
                    "Every graph/cache-maintenance slice respects its requested limit");
        test.assertFalse(planner.hasWork(test.getWorld()), "The finite route search and maintenance complete");
        test.assertTrue(
                planner.checked() == planner.total(), "Positive and negative terminal pairs are all accounted for");
    }

    private static void finishHub(TestContext test, TransportHubBlockEntity hub, int slice) {
        for (int n = 0; n < 100_000 && hub.hasPlanningWork(); n++)
            test.assertTrue(
                    hub.stepPlanning(slice) <= slice,
                    "Background ecology and direct graph share the explicit allowance");
        test.assertFalse(hub.hasPlanningWork(), "The hub completes its bounded pending work");
    }

    private static ServerPlayerEntity player(TestContext test, TransportHubBlockEntity hub) {
        var player = test.createMockCreativeServerPlayerInWorld();
        ServerNetworkingImpl.getAddon(player.networkHandler)
                .handle(new RegistrationPayload(RegistrationPayload.REGISTER, List.of(TransportHubPayload.ID.id())));
        player.refreshPositionAndAngles(
                hub.getPos().getX() + .5, hub.getPos().getY() + 1, hub.getPos().getZ() + .5, 0, 0);
        player.setNoGravity(true);
        return player;
    }

    private static void checkPath(TestContext test, List<BlockPos> path, BlockPos from, BlockPos to) {
        test.assertTrue(
                !path.isEmpty()
                        && path.getFirst().equals(from)
                        && path.getLast().equals(to),
                "A real route joins the requested water entrances");
        for (int i = 0; i < path.size(); i++) {
            test.assertTrue(
                    FisheryManager.navigableSurface(test.getWorld(), path.get(i)),
                    "Every route cell is currently loaded and navigable");
            if (i > 0)
                test.assertTrue(
                        path.get(i).getManhattanDistance(path.get(i - 1)) == 1,
                        "A route never skips intervening water");
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "transport_immediate_cached_open",
            skyAccess = true)
    public void realOpeningPublishesBeforeEcologyFinishesAndReopeningOrAnotherHubReusesTheSameSearch(TestContext test) {
        var world = test.getWorld();
        BlockPos origin = test.getAbsolutePos(new BlockPos(6, 14, 15));
        List<BlockPos> basin = new ArrayList<>();
        for (int x = 0; x <= 42; x++) basin.add(origin.east(x));
        for (int x = 14; x < 32; x++) for (int z = 1; z < 22; z++) basin.add(origin.add(x, 0, z));
        water(test, basin);
        var a = landing(test, origin.west(), Direction.EAST);
        var b = landing(test, origin.east(5).north(), Direction.SOUTH);
        var c = landing(test, origin.east(42).south(), Direction.NORTH);
        var desk = hub(test, origin.add(0, 1, -6));
        var player = player(test, desk);
        try {
            AiWorkBudget.clear(world);
            UUID session = TransportHubManager.open(player, desk.getPos());
            test.assertTrue(
                    session != null && desk.planner() != null && desk.planner().workUnits() > 0,
                    "Opening a negotiated real hub immediately advances direct BFS");
            test.assertTrue(
                    desk.planner().workUnits() <= TransportHubManager.OPENING_WORK,
                    "The opening call itself has only a small bounded allowance");
            test.assertTrue(
                    desk.scanning() && desk.section() == null,
                    "The broad ecological scan is still unfinished at the first preview");
            test.assertTrue(
                    desk.candidateRoutes().stream()
                            .anyMatch(r -> Set.of(r.start(), r.end()).equals(Set.of(a.getPos(), b.getPos()))),
                    "The nearby route is already visible during the opening call");
            for (int i = 0; i < 40; i++)
                test.assertTrue(
                        TransportHubManager.open(player, desk.getPos()) != null,
                        "Repeated legitimate opens remain usable");
            test.assertTrue(
                    TransportHubManager.planningWorkThisTick(world) <= TransportHubManager.PLANNING_WORK_PER_WORLD_TICK,
                    "Repeated opens cannot bypass the shared world work limit");
            var graph = desk.planner();
            finishHub(test, desk, 43);
            test.assertTrue(
                    desk.planner() == graph && desk.candidateRoutes().size() == 3,
                    "Finishing the ecological survey preserves all three already discovered cached pairs");
            var geometry = desk.candidateRoutes();
            long expanded = graph.expandedNodes(), hits = TransportHubManager.networkCacheHits(world);
            TransportHubManager.open(player, desk.getPos());
            test.assertTrue(
                    !desk.scanning() && desk.candidateRoutes() == geometry && graph.expandedNodes() == expanded,
                    "Reopening immediately reuses complete geometry and negative results without restarting either scan");
            var other = hub(test, origin.add(1, 1, -7));
            player.refreshPositionAndAngles(
                    other.getPos().getX() + .5,
                    other.getPos().getY() + 1,
                    other.getPos().getZ() + .5,
                    0,
                    0);
            test.assertTrue(
                    TransportHubManager.open(player, other.getPos()) != null,
                    "Another nearby desk opens against the same endpoint area");
            test.assertTrue(
                    other.planner() == graph
                            && other.candidateRoutes() == geometry
                            && graph.expandedNodes() == expanded,
                    "Nearby hubs share the same completed all-landings BFS cache");
            test.assertTrue(
                    TransportHubManager.networkCacheHits(world) > hits,
                    "Optional cache diagnostics distinguish actual reuse");
            test.assertTrue(
                    a.assignedSkiffs().isEmpty()
                            && b.assignedSkiffs().isEmpty()
                            && c.assignedSkiffs().isEmpty(),
                    "Discovery never needs or creates a boat");
            test.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Immediate route cache fixture complete"));
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "transport_route_work_benchmark",
            skyAccess = true)
    public void directFirstRouteAvoidsTheOldWholeBasinIndexBarrierWithMeasuredWork(TestContext test) {
        BlockPos origin = test.getAbsolutePos(new BlockPos(6, 14, 6));
        List<BlockPos> cells = new ArrayList<>();
        for (int x = 0; x < 36; x++) for (int z = 0; z < 36; z++) cells.add(origin.add(x, 0, z));
        water(test, cells);
        BlockPos start = origin.add(16, 0, 16), end = start.east(4);
        var endpoints = List.of(endpoint(start), endpoint(end));
        List<RiverSection.WaterCell> evidence = new ArrayList<>();
        for (var p : cells) evidence.add(new RiverSection.WaterCell(p, 0, 1, true, 0, false, 0, false));
        var oldIndex =
                new TransportRoutePlanner(new RiverSection(start, evidence, List.of(), false, false, 0), endpoints);
        var direct = new TransportRoutePlanner(endpoints);
        for (int n = 0; n < 10_000 && direct.candidates(test.getWorld()).isEmpty(); n++)
            test.assertTrue(direct.step(test.getWorld(), 7) <= 7, "Direct first-route work is incremental");
        for (int n = 0; n < 10_000 && oldIndex.candidates(test.getWorld()).isEmpty(); n++)
            test.assertTrue(
                    oldIndex.step(test.getWorld(), 7) <= 7,
                    "The retained evidence-index path uses the same measured work contract");
        test.assertTrue(
                direct.candidates(test.getWorld()).size() == 1
                        && oldIndex.candidates(test.getWorld()).size() == 1,
                "Both searches find the same real nearby connection");
        checkPath(test, direct.candidates(test.getWorld()).getFirst().path(), start, end);
        test.assertTrue(
                direct.firstRouteWork() > 0 && direct.firstRouteWork() <= 128,
                "Nearby direct discovery publishes inside a small first slice even in a broad basin");
        test.assertTrue(
                oldIndex.firstRouteWork() >= cells.size() && direct.firstRouteWork() * 10 < oldIndex.firstRouteWork(),
                "Measured graph work to first route falls by more than tenfold without even counting the old ecological scan");
        RiversAndRoots.LOGGER.info(
                "Transport route work benchmark: direct_first_route={}, observed_index_first_route={}, basin_cells={}, direct_navigation_checks={}, observed_index_navigation_checks={}",
                direct.firstRouteWork(),
                oldIndex.firstRouteWork(),
                cells.size(),
                direct.navigationChecks(),
                oldIndex.navigationChecks());
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_negative_frontier", skyAccess = true)
    public void cachedFailuresWakeWhenAFrontierOpensAndUnaffectedPositiveRoutesStayVisible(TestContext test) {
        var world = test.getWorld();
        BlockPos start = test.getAbsolutePos(new BlockPos(6, 14, 30));
        List<BlockPos> path = new ArrayList<>();
        for (int i = 0; i <= 36; i++) path.add(start.east(i));
        water(test, path);
        BlockPos barrier = start.east(22);
        world.setBlockState(barrier, Blocks.STONE.getDefaultState(), FLAGS);
        var ends = List.of(endpoint(start), endpoint(start.east(10)), endpoint(start.east(36)));
        var planner = new TransportRoutePlanner(ends);
        finish(test, planner, 13);
        test.assertTrue(
                planner.candidates(world).size() == 1 && planner.checked() == 3,
                "The cache records one connected and two disconnected pairs");
        var initial = planner.candidates(world);
        var stable = initial.getFirst();
        long expanded = planner.expandedNodes();
        for (int i = 0; i < 100; i++) {
            test.assertTrue(
                    planner.candidates(world) == initial && !planner.searching(world),
                    "Completed negative results are reused without a failed-search loop");
            planner.step(world, 0);
        }
        test.assertTrue(planner.expandedNodes() == expanded, "Cache reads do not perform another BFS");
        BlockPos harmless = start.east(4).up(4);
        world.setBlockState(harmless, Blocks.OAK_LEAVES.getDefaultState(), FLAGS);
        finish(test, planner, 7);
        test.assertTrue(
                planner.candidates(world) == initial && planner.expandedNodes() == expanded,
                "Harmless changes revalidate cached cells without repeating traversal");
        world.setBlockState(barrier, Blocks.WATER.getDefaultState(), FLAGS);
        finish(test, planner, 7);
        test.assertTrue(
                planner.candidates(world).size() == 3
                        && planner.candidates(world).stream().anyMatch(route -> route == stable),
                "Opening a rejected frontier discovers both new routes while keeping the prior route object");
        var unaffected = planner.candidates(world).stream()
                .filter(r -> Set.of(r.start(), r.end())
                        .equals(Set.of(ends.get(1).pos(), ends.get(2).pos())))
                .findFirst()
                .orElseThrow();
        world.setBlockState(start.east(6), Blocks.STONE.getDefaultState(), FLAGS);
        planner.recheckCell(world, start.east(6));
        test.assertTrue(
                planner.candidates(world).size() == 1
                        && planner.candidates(world).getFirst() == unaffected,
                "A departure guard withdraws its changed cell immediately, before another background slice");
        finish(test, planner, 7);
        test.assertTrue(
                planner.candidates(world).size() == 1
                        && planner.candidates(world).getFirst() == unaffected,
                "A real obstruction withdraws only routes which use it; the unaffected branch stays cached");
        List<BlockPos> winding = new ArrayList<>();
        for (int row = 0; row < 6; row++) {
            for (int x = 0; x < 30; x++)
                winding.add(test.getAbsolutePos(new BlockPos(row % 2 == 0 ? 6 + x : 35 - x, 14, 8 + row * 3)));
            if (row < 5)
                for (int z = 1; z < 3; z++)
                    winding.add(test.getAbsolutePos(new BlockPos(row % 2 == 0 ? 35 : 6, 14, 8 + row * 3 + z)));
        }
        water(test, winding);
        var directional = new TransportRoutePlanner(List.of(
                new TransportRoutePlanner.Endpoint(
                        winding.getFirst().north(), UUID.randomUUID(), winding.getFirst(), 160),
                new TransportRoutePlanner.Endpoint(
                        winding.getLast().south(), UUID.randomUUID(), winding.getLast(), 320)));
        finish(test, directional, 17);
        var longRoute = directional.candidates(world).getFirst();
        test.assertTrue(
                longRoute.steps() > 160 && !longRoute.forwardAllowed() && longRoute.reverseAllowed(),
                "The original winding connection only fits the upgraded end's outgoing range");
        List<BlockPos> shortcut = new ArrayList<>();
        for (int z = 8; z <= 23; z++) shortcut.add(test.getAbsolutePos(new BlockPos(6, 14, z)));
        water(test, shortcut);
        test.assertTrue(
                directional.candidates(world).contains(longRoute),
                "The valid old route remains visible while its new shortcut is investigated");
        finish(test, directional, 7);
        var shortRoute = directional.candidates(world).getFirst();
        test.assertTrue(
                shortRoute.steps() == 15 && shortRoute.forwardAllowed() && shortRoute.reverseAllowed(),
                "A newly opened shortcut reoptimizes the cached positive pair and enables the previously out-of-range direction");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_exact_berth_cache", skyAccess = true)
    public void sideBerthRoutesUseTheDirectGraphAndFailedQueriesAreBoundedWithoutLoadingChunks(TestContext test) {
        var world = test.getWorld();
        BlockPos start = test.getAbsolutePos(new BlockPos(6, 14, 40));
        List<BlockPos> cells = new ArrayList<>();
        for (int x = 0; x <= 32; x++) for (int z = 0; z <= 1; z++) cells.add(start.add(x, 0, z));
        water(test, cells);
        var planner = new TransportRoutePlanner(List.of(endpoint(start), endpoint(start.east(32))));
        finish(test, planner, 17);
        BlockPos sideStart = start.south(), sideEnd = start.east(32).south();
        test.assertTrue(
                planner.exactRoute(world, sideStart, sideEnd, 160).isEmpty()
                        && planner.routePending(world, sideStart, sideEnd, 160),
                "An actual side berth queues a direct query instead of waiting for ecological evidence");
        finish(test, planner, 11);
        var route = planner.exactRoute(world, sideStart, sideEnd, 160);
        checkPath(test, route, sideStart, sideEnd);
        long checks = planner.navigationChecks(), work = planner.workUnits();
        for (int i = 0; i < 60; i++)
            test.assertTrue(
                    planner.exactRoute(world, sideStart, sideEnd, 160) == route
                            && !planner.routePending(world, sideStart, sideEnd, 160),
                    "Exact berth requests retain their completed route");
        test.assertTrue(
                planner.navigationChecks() == checks && planner.workUnits() == work,
                "Repeated boat route requests do not scan or traverse again");
        BlockPos far = new BlockPos(23_000_000, 64, 23_000_000);
        for (int i = 0; i < TransportRoutePlanner.MAX_EXACT_QUERIES + 8; i++) {
            BlockPos a = far.east(i * 3), b = a.east();
            test.assertTrue(
                    world.getChunkManager().getWorldChunk(a.getX() >> 4, a.getZ() >> 4) == null,
                    "The query starts at genuinely unloaded terrain");
            planner.exactRoute(world, a, b, 16);
            finish(test, planner, 11);
            test.assertTrue(
                    !planner.routePending(world, a, b, 16)
                            && planner.exactRoute(world, a, b, 16).isEmpty(),
                    "An unloaded exact query is a cached failure");
            test.assertTrue(
                    world.getChunkManager().getWorldChunk(a.getX() >> 4, a.getZ() >> 4) == null,
                    "A negative cache never creates missing chunks");
            test.assertTrue(
                    planner.exactQueryCount() <= TransportRoutePlanner.MAX_EXACT_QUERIES,
                    "Exact route history stays bounded");
        }
        var other = world.getServer().getWorld(World.NETHER);
        test.assertTrue(other != null && other != world, "The ownership check uses a distinct real world");
        boolean rejected = false;
        try {
            planner.candidates(other);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        test.assertTrue(rejected, "A world-specific route cache cannot leak terrain across dimensions");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_cache_admission", skyAccess = true)
    public void cacheAdmissionPreservesInProgressNetworksAndEvictionReleasesOldHubReferences(TestContext test) {
        List<TransportHubBlockEntity> desks = new ArrayList<>();
        for (int i = 0; i < TransportHubManager.MAX_CACHED_NETWORKS + 1; i++) {
            BlockPos p = test.getAbsolutePos(new BlockPos(6, 14, 5 + i * 5));
            water(test, List.of(p, p.east(), p.east(2)));
            var a = landing(test, p.west(), Direction.EAST);
            var b = landing(test, p.east(3), Direction.WEST);
            var desk = hub(test, p.add(-2, 1, 0));
            desk.planNetwork(List.of(a, b));
            desks.add(desk);
        }
        var first = desks.getFirst();
        var retained = first.planner();
        var waiting = desks.getLast();
        test.assertTrue(
                retained != null && waiting.planner() == null && waiting.routePlanning(),
                "A ninth active area queues rather than erasing unfinished BFS work");
        test.assertTrue(
                TransportHubManager.cachedNetworkCount(test.getWorld()) == TransportHubManager.MAX_CACHED_NETWORKS,
                "The world graph cache obeys its strict memory-count bound");
        for (int i = 0; i < desks.size() - 1; i++) finishHub(test, desks.get(i), 17);
        test.assertTrue(first.planner() == retained, "The original in-progress planner survives until completion");
        finishHub(test, waiting, 17);
        test.assertTrue(
                waiting.planner() != null && !waiting.candidateRoutes().isEmpty(),
                "The queued area resumes once a completed cache entry is available");
        test.assertTrue(
                first.planner() == null && !first.hasPlanningWork(),
                "LRU eviction drops old strong hub references without automatically restarting that dormant area");
        test.assertTrue(
                TransportHubManager.cachedNetworkCount(test.getWorld()) == TransportHubManager.MAX_CACHED_NETWORKS,
                "Admitting the queued graph never exceeds the cache bound");
        BlockPos changed = test.getAbsolutePos(new BlockPos(5, 14, 5));
        var fixed = RiverDeliveryLandingBlockEntity.loaded(test.getWorld(), changed.east(4));
        for (int i = 0; i < TransportHubManager.MAX_CACHED_NETWORKS + 2; i++) {
            test.getWorld().setBlockState(changed, Blocks.AIR.getDefaultState(), FLAGS);
            var replacement = landing(test, changed, Direction.EAST);
            first.planNetwork(List.of(replacement, fixed));
            test.assertTrue(
                    first.planner() != null && first.planner().hasSearchWork(test.getWorld()),
                    "Changing an endpoint can replace its unfinished orphaned graph without blocking cache admission");
            test.assertTrue(
                    TransportHubManager.cachedNetworkCount(test.getWorld()) <= TransportHubManager.MAX_CACHED_NETWORKS,
                    "Repeated endpoint replacement retains the same strict memory bound");
        }
        test.complete();
    }
}
