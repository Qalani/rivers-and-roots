package dev.riversandroots.fishery;

import dev.riversandroots.network.TransportHubPayload;
import dev.riversandroots.restoration.survey.RiverSection;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Automatic route discovery, live geometry invalidation and the real maximum-size wire format. */
public final class TransportRoutePlanningGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static RiverDeliveryLandingBlockEntity landing(TestContext test, BlockPos relative, Direction facing) {
        BlockPos pos = test.getAbsolutePos(relative);
        var world = test.getWorld();
        for (int y = 1; y <= 4; y++) world.setBlockState(pos.up(y), Blocks.AIR.getDefaultState(), FLAGS);
        world.setBlockState(
                pos,
                RiverDeliveryContent.LANDING
                        .getDefaultState()
                        .with(RiverDeliveryLandingBlock.FACING, facing)
                        .with(RiverDeliveryLandingBlock.WATERLOGGED, true),
                FLAGS);
        var result = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(pos);
        TransportHubManager.touch(world, result);
        return result;
    }

    private static RiverSection section(List<BlockPos> path) {
        List<RiverSection.WaterCell> water = new ArrayList<>();
        for (int i = 0; i < path.size(); i++)
            water.add(new RiverSection.WaterCell(path.get(i), i, 1, true, 0, false, 0, false));
        return new RiverSection(path.getFirst(), water, List.of(), false, false, 0);
    }

    private static void water(TestContext test, List<BlockPos> path) {
        var world = test.getWorld();
        for (BlockPos p : path) {
            world.setBlockState(p.down(), Blocks.STONE.getDefaultState(), FLAGS);
            world.setBlockState(p, Blocks.WATER.getDefaultState(), FLAGS);
            world.setBlockState(p.up(), Blocks.AIR.getDefaultState(), FLAGS);
            world.setBlockState(p.up(2), Blocks.AIR.getDefaultState(), FLAGS);
        }
    }

    private static void finish(TestContext test, TransportRoutePlanner planner, int budget) {
        int steps = 0;
        while (planner.hasWork(test.getWorld()) && steps++ < 100_000)
            test.assertTrue(
                    planner.step(test.getWorld(), budget) <= budget,
                    "Every index, traversal and reconstruction slice respects its requested budget");
        test.assertFalse(planner.hasWork(test.getWorld()), "The bounded planner eventually finishes");
        test.assertTrue(
                planner.checked() == planner.total(),
                "Every terminal pair is accounted for, including disconnected pairs");
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_all_pairs", skyAccess = true)
    public void unlinkedUncrewedLandingsAutomaticallyPreviewEveryConnectedPairAndReuseTheirGeometry(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 1, false);
        var world = test.getWorld();
        world.setBlockState(fixture.table().getPos(), Blocks.AIR.getDefaultState(), FLAGS);
        BlockPos hubPos = test.getAbsolutePos(new BlockPos(20, 6, 14));
        world.setBlockState(hubPos, RiverDeliveryContent.HUB.getDefaultState(), FLAGS);
        var hub = (TransportHubBlockEntity) world.getBlockEntity(hubPos);
        var a = landing(test, new BlockPos(12, 5, 17), Direction.SOUTH);
        var b = landing(test, new BlockPos(25, 5, 17), Direction.SOUTH);
        var c = landing(test, new BlockPos(36, 5, 23), Direction.NORTH);
        var isolated = landing(test, new BlockPos(43, 5, 19), Direction.SOUTH);
        water(test, List.of(isolated.launchWater()));
        hub.requestSurvey(false);
        for (int n = 0; n < 10_000 && hub.scanning(); n++)
            test.assertTrue(hub.stepPlanning(17) <= 17, "Survey slices stay bounded");
        test.assertTrue(hub.section() != null && !hub.scanning(), "The real connected-water scan completes");
        UUID session = UUID.randomUUID();
        TransportHubManager.snapshot(session, 0, hub, false, false, "");
        for (int n = 0; n < 20_000 && hub.hasPlanningWork(); n++)
            test.assertTrue(hub.stepPlanning(13) <= 13, "All-pairs work stays bounded");
        var snapshot = TransportHubManager.snapshot(session, 1, hub, false, false, "");
        Set<BlockPos> connected = Set.of(a.getPos(), b.getPos(), c.getPos());
        var routes = snapshot.candidates().stream()
                .filter(r -> connected.contains(r.start()) && connected.contains(r.end()))
                .toList();
        test.assertTrue(
                routes.size() == 3, "Three unlinked landings produce all three connected pair previews automatically");
        test.assertTrue(
                snapshot.candidates().stream()
                        .noneMatch(r ->
                                r.start().equals(isolated.getPos()) || r.end().equals(isolated.getPos())),
                "A nearby separate pond never receives a misleading straight-line route");
        test.assertTrue(
                !snapshot.routePlanning() && snapshot.routesChecked() == snapshot.routesTotal(),
                "The chart reports completed pair discovery");
        for (var route : routes) {
            test.assertTrue(
                    route.forwardAllowed() && route.reverseAllowed(), "Both short outgoing directions are available");
            for (BlockPos p : route.path())
                test.assertTrue(
                        FisheryManager.navigableSurface(world, p),
                        "Every visible route step uses actual navigable water");
        }
        for (var l : List.of(a, b, c, isolated))
            test.assertTrue(
                    l.destination() == null && l.assignedSkiffs().isEmpty() && l.loadedWorker() == null && l.isEmpty(),
                    "Previews create no links, boats, workers or cargo");
        var geometry = hub.candidateRoutes();
        long revision = hub.routesRevision();
        a.setLandingName("Willow Kitchen");
        for (int i = 0; i < 12; i++) {
            var live = TransportHubManager.snapshot(session, 2 + i, hub, false, false, "");
            test.assertTrue(
                    live.routesRevision() == revision && hub.candidateRoutes() == geometry && !hub.hasPlanningWork(),
                    "Names and ordinary snapshots reuse completed geometry without another traversal");
            test.assertTrue(
                    live.landings().stream()
                            .anyMatch(
                                    l -> l.pos().equals(a.getPos()) && l.name().equals("Willow Kitchen")),
                    "Renaming updates the chart immediately without invalidating routes");
        }
        UUID old = b.generationId();
        world.setBlockState(b.getPos(), Blocks.AIR.getDefaultState(), FLAGS);
        var replacement = landing(test, new BlockPos(25, 5, 17), Direction.SOUTH);
        TransportHubManager.snapshot(session, 20, hub, false, false, "");
        test.assertTrue(
                !old.equals(replacement.generationId())
                        && hub.routesRevision() > revision
                        && hub.candidateRoutes().isEmpty(),
                "Replacing an endpoint immediately invalidates old identities and previews");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_route_invalidation", skyAccess = true)
    public void changingRiverGeometryInvalidatesRoutesButUnrelatedChangesKeepTheCompletedGraph(TestContext test) {
        BlockPos origin = test.getAbsolutePos(new BlockPos(6, 14, 10));
        List<BlockPos> path = java.util.stream.IntStream.rangeClosed(0, 30)
                .mapToObj(origin::east)
                .toList();
        water(test, path);
        var start =
                new TransportRoutePlanner.Endpoint(path.getFirst().north(), UUID.randomUUID(), path.getFirst(), 160);
        var end = new TransportRoutePlanner.Endpoint(path.getLast().south(), UUID.randomUUID(), path.getLast(), 160);
        var planner = new TransportRoutePlanner(section(path), List.of(start, end));
        finish(test, planner, 7);
        test.assertTrue(planner.candidates(test.getWorld()).size() == 1, "An unobstructed real corridor has a route");
        long revision = planner.revision();
        var original = planner.candidates(test.getWorld());
        test.getWorld()
                .setBlockState(test.getAbsolutePos(new BlockPos(55, 14, 55)), Blocks.STONE.getDefaultState(), FLAGS);
        test.assertTrue(
                planner.candidates(test.getWorld()) == original
                        && !planner.hasWork(test.getWorld())
                        && planner.revision() == revision,
                "An unrelated chunk edit leaves the cached graph usable");
        BlockPos barrier = path.get(15);
        test.getWorld().setBlockState(barrier, Blocks.STONE.getDefaultState(), FLAGS);
        for (int n = 0; n < 100 && !planner.candidates(test.getWorld()).isEmpty(); n++)
            test.assertTrue(
                    planner.step(test.getWorld(), 7) <= 7,
                    "Live obstacle checks stay inside the requested work budget");
        test.assertTrue(
                planner.candidates(test.getWorld()).isEmpty() && planner.revision() > revision,
                "Bounded live checks withdraw a genuinely obstructed preview");
        finish(test, planner, 7);
        test.assertTrue(planner.candidates(test.getWorld()).isEmpty(), "The rebuilt graph cannot cross the new bank");
        test.getWorld().setBlockState(barrier, Blocks.WATER.getDefaultState(), FLAGS);
        finish(test, planner, 7);
        test.assertTrue(
                planner.candidates(test.getWorld()).size() == 1
                        && planner.candidates(test.getWorld()).getFirst().path().equals(path),
                "Restoring water restores its real route using the retained shared index");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_route_directions", skyAccess = true)
    public void longRiverRoutesRetainPerDirectionRangeAndAgreeWithActualDispatch(TestContext test) {
        List<BlockPos> path = new ArrayList<>();
        for (int row = 0; row < 6; row++) {
            for (int offset = 0; offset < 30; offset++)
                path.add(test.getAbsolutePos(new BlockPos(row % 2 == 0 ? 6 + offset : 35 - offset, 14, 8 + row * 3)));
            if (row < 5)
                for (int step = 1; step < 3; step++)
                    path.add(test.getAbsolutePos(new BlockPos(row % 2 == 0 ? 35 : 6, 14, 8 + row * 3 + step)));
        }
        water(test, path);
        var river = section(path);
        var start =
                new TransportRoutePlanner.Endpoint(path.getFirst().north(), UUID.randomUUID(), path.getFirst(), 160);
        var end = new TransportRoutePlanner.Endpoint(path.getLast().south(), UUID.randomUUID(), path.getLast(), 320);
        var planner = new TransportRoutePlanner(river, List.of(start, end));
        finish(test, planner, 11);
        test.assertTrue(
                planner.candidates(test.getWorld()).size() == 1,
                "The long winding river has one physical pair preview");
        var candidate = planner.candidates(test.getWorld()).getFirst();
        test.assertTrue(
                candidate.steps() == 189 && !candidate.forwardAllowed() && candidate.reverseAllowed(),
                "Only the upgraded source can start this 189-step route; it is not measured by straight-line distance");
        var shortRoute = new RiverDeliveryRoute(river, path.getFirst(), path.getLast(), 160);
        var longRoute = new RiverDeliveryRoute(river, path.getLast(), path.getFirst(), 320);
        for (int n = 0; n < 10_000 && (!shortRoute.done() || !longRoute.done()); n++) {
            test.assertTrue(
                    shortRoute.step(test.getWorld(), 19) <= 19 && longRoute.step(test.getWorld(), 19) <= 19,
                    "Dispatch also remains incremental");
        }
        test.assertTrue(
                shortRoute.done()
                        && shortRoute.result().isEmpty()
                        && longRoute.done()
                        && longRoute.result().equals(path.reversed()),
                "Preview direction availability agrees with the actual voyage solver");
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_route_unloaded")
    public void retainedObservationsOfUnloadedWaterNeverBecomeRoutesOrLoadChunks(TestContext test) {
        BlockPos far = new BlockPos(23_000_000, 64, 23_000_000);
        List<BlockPos> path = java.util.stream.IntStream.rangeClosed(0, 80)
                .mapToObj(far::east)
                .toList();
        var world = test.getWorld();
        for (var p : path)
            test.assertTrue(
                    world.getChunkManager().getWorldChunk(p.getX() >> 4, p.getZ() >> 4) == null,
                    "Remote evidence starts unloaded");
        var start = new TransportRoutePlanner.Endpoint(far.north(), UUID.randomUUID(), far, 160);
        var end = new TransportRoutePlanner.Endpoint(path.getLast().south(), UUID.randomUUID(), path.getLast(), 160);
        var planner = new TransportRoutePlanner(section(path), List.of(start, end));
        finish(test, planner, 5);
        test.assertTrue(
                planner.candidates(world).isEmpty(),
                "Retained survey observations cannot manufacture a currently navigable route");
        for (var p : path)
            test.assertTrue(
                    world.getChunkManager().getWorldChunk(p.getX() >> 4, p.getZ() >> 4) == null,
                    "Indexing and failed traversal never synchronously load remote chunks");
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_route_max_packet")
    public void everyBoundedRouteAndAssignmentFitsOnePacketAndRoundTripsWithoutDroppingPairs(TestContext test) {
        BlockPos origin = new BlockPos(-180_000, 64, 200_000);
        String label = "\u0800".repeat(120);
        List<BlockPos> longest = java.util.stream.IntStream.rangeClosed(0, 320)
                .mapToObj(origin::east)
                .toList();
        List<TransportHubPayload.LandingView> landings = new ArrayList<>();
        for (int i = 0; i < 32; i++)
            landings.add(new TransportHubPayload.LandingView(
                    origin.south(i),
                    UUID.randomUUID(),
                    label,
                    3,
                    320,
                    5,
                    5,
                    true,
                    false,
                    false,
                    true,
                    origin,
                    label,
                    longest));
        List<TransportHubPayload.RouteView> routes = new ArrayList<>();
        for (int i = 0; i < 32; i++)
            for (int j = i + 1; j < 32; j++) {
                var a = landings.get(i);
                var b = landings.get(j);
                routes.add(new TransportHubPayload.RouteView(
                        a.pos(), a.generation(), b.pos(), b.generation(), true, true, longest));
            }
        List<String> messages = new ArrayList<>();
        for (int i = 0; i < 1024; i++) messages.add("\u0800".repeat(116) + "%04d".formatted(i));
        List<TransportHubPayload.BoatView> boats = new ArrayList<>();
        for (int i = 0; i < 160; i++) {
            List<TransportHubPayload.AssignmentView> options = new ArrayList<>();
            for (int j = 0; j < 32; j++) {
                var l = landings.get(j);
                options.add(new TransportHubPayload.AssignmentView(
                        l.pos(), l.generation(), true, messages.get((i * 32 + j) % 1024)));
            }
            boats.add(new TransportHubPayload.BoatView(
                    UUID.randomUUID(), Vec3d.ofCenter(origin), label, true, true, origin, 1_000_000, 4, 4, options));
        }
        List<BlockPos> water =
                java.util.stream.IntStream.range(0, 2048).mapToObj(origin::east).toList();
        var payload = new TransportHubPayload(
                UUID.randomUUID(),
                origin,
                UUID.randomUUID(),
                Long.MAX_VALUE,
                true,
                false,
                100,
                "\u0800".repeat(800),
                water,
                landings,
                boats,
                routes,
                496,
                496,
                false,
                99);
        var buffer = new RegistryByteBuf(Unpooled.buffer(), test.getWorld().getRegistryManager());
        try {
            TransportHubPayload.CODEC.encode(buffer, payload);
            int bytes = buffer.readableBytes();
            test.assertTrue(
                    bytes < 700 * 1024,
                    "All 496 longest routes, 160 boats, 5,120 assignment options and maximal UTF-8 text fit comfortably under 1 MiB; bytes="
                            + bytes);
            test.assertTrue(
                    payload.equals(TransportHubPayload.CODEC.decode(buffer)) && buffer.readableBytes() == 0,
                    "The maximum production payload roundtrips every endpoint, route, direction and diagnostic exactly");
            buffer.clear();
            buffer.writeUuid(payload.session());
            buffer.writeBlockPos(origin);
            buffer.writeUuid(payload.generation());
            buffer.writeLong(0);
            buffer.writeBoolean(false);
            buffer.writeBoolean(false);
            buffer.writeVarInt(100);
            buffer.writeString("");
            buffer.writeVarInt(0);
            buffer.writeVarInt(0);
            buffer.writeVarInt(0);
            buffer.writeVarInt(0);
            buffer.writeVarInt(0);
            buffer.writeVarInt(496);
            buffer.writeBoolean(false);
            buffer.writeLong(0);
            buffer.writeVarInt(497);
            boolean rejected = false;
            try {
                TransportHubPayload.CODEC.decode(buffer);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            test.assertTrue(rejected, "Oversized all-pairs counts are rejected before decoding paths");
            rejected = false;
            try {
                new TransportHubPayload.RouteView(
                        origin,
                        UUID.randomUUID(),
                        origin.east(2),
                        UUID.randomUUID(),
                        true,
                        true,
                        List.of(origin, origin.east(2)));
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            test.assertTrue(rejected, "A candidate cannot contain fabricated gaps between water columns");
        } finally {
            buffer.release();
        }
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_broad_dispatch", skyAccess = true)
    public void broadBasinPreviewAlsoDispatchesBeyondTheFormerSixteenThousandNodeCutoff(TestContext test) {
        // Build and restore a high, temporary basin in this one synchronous fixture invocation.
        // Its far corner requires visiting more than the old 16,384-node dispatch limit.
        var world = test.getWorld();
        BlockPos origin = test.getAbsolutePos(new BlockPos(-32, 64, -32));
        Map<BlockPos, BlockState> previous = new LinkedHashMap<>();
        List<BlockPos> water = new ArrayList<>();
        try {
            for (int x = 0; x < 130; x++)
                for (int z = 0; z < 130; z++) {
                    BlockPos p = origin.add(x, 0, z);
                    water.add(p);
                    for (int dy = 0; dy <= 2; dy++) {
                        BlockPos at = p.up(dy);
                        previous.put(at, world.getBlockState(at));
                        world.setBlockState(
                                at, dy == 0 ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState(), FLAGS);
                    }
                }
            var river = section(water);
            BlockPos end = origin.add(129, 0, 129);
            var startTerminal = new TransportRoutePlanner.Endpoint(origin.north(), UUID.randomUUID(), origin, 320);
            var endTerminal = new TransportRoutePlanner.Endpoint(end.south(), UUID.randomUUID(), end, 320);
            var planner = new TransportRoutePlanner(river, List.of(startTerminal, endTerminal));
            finish(test, planner, 127);
            test.assertTrue(
                    planner.candidates(world).size() == 1
                            && planner.candidates(world).getFirst().steps() == 258,
                    "The broad real basin has a 258-step feasible preview");
            var dispatch = new RiverDeliveryRoute(river, origin, end, 320);
            for (int n = 0; n < 2000 && !dispatch.done(); n++)
                test.assertTrue(
                        dispatch.step(world, 127) <= 127,
                        "The broader dispatch search keeps the same work-per-slice bound");
            test.assertTrue(
                    dispatch.done() && dispatch.result().size() == 259,
                    "A feasible preview still dispatches after more than 16,384 visited water columns");
        } finally {
            for (var entry : previous.entrySet()) world.setBlockState(entry.getKey(), entry.getValue(), FLAGS);
        }
        test.complete();
    }
}
