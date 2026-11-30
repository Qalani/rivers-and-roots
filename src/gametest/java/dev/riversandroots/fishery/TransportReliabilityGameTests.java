package dev.riversandroots.fishery;

import dev.riversandroots.network.TransportActionPayload;
import dev.riversandroots.network.TransportHubPayload;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/** Regressions for ordinary living rivers and the real open-hub lifecycle, rather than injected completed paths. */
public final class TransportReliabilityGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static void water(TestContext test, List<BlockPos> cells) {
        var world = test.getWorld();
        for (BlockPos p : cells) {
            world.setBlockState(p.down(), Blocks.STONE.getDefaultState(), FLAGS);
            world.setBlockState(p, Blocks.WATER.getDefaultState(), FLAGS);
            world.setBlockState(p.up(), Blocks.AIR.getDefaultState(), FLAGS);
            world.setBlockState(p.up(2), Blocks.AIR.getDefaultState(), FLAGS);
        }
    }

    private static RiverSection evidence(List<BlockPos> path, boolean limited) {
        List<RiverSection.WaterCell> cells = new ArrayList<>();
        for (int i = 0; i < path.size(); i++)
            cells.add(new RiverSection.WaterCell(path.get(i), i, 1, true, 0, false, 0, false));
        return new RiverSection(path.getFirst(), cells, List.of(), limited, false, 0, limited, 0, 0, 0, List.of());
    }

    private static TransportRoutePlanner planner(RiverSection section, BlockPos start, BlockPos end, int range) {
        return new TransportRoutePlanner(
                section,
                List.of(
                        new TransportRoutePlanner.Endpoint(start.north(), UUID.randomUUID(), start, range),
                        new TransportRoutePlanner.Endpoint(end.south(), UUID.randomUUID(), end, range)));
    }

    private static void finish(TestContext test, TransportRoutePlanner planner, int budget) {
        for (int n = 0; n < 20_000 && planner.hasWork(test.getWorld()); n++)
            test.assertTrue(
                    planner.step(test.getWorld(), budget) <= budget,
                    "Planner and cache maintenance share the explicit slice budget");
        test.assertFalse(planner.hasWork(test.getWorld()), "Bounded planning completes");
    }

    private static RiverDeliveryLandingBlockEntity landing(TestContext test, BlockPos pos, Direction facing) {
        var world = test.getWorld();
        for (int y = 1; y <= 3; y++) world.setBlockState(pos.up(y), Blocks.AIR.getDefaultState(), FLAGS);
        world.setBlockState(
                pos,
                RiverDeliveryContent.LANDING
                        .getDefaultState()
                        .with(RiverDeliveryLandingBlock.FACING, facing)
                        .with(RiverDeliveryLandingBlock.WATERLOGGED, true),
                FLAGS);
        var landing = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(pos);
        TransportHubManager.touch(world, landing);
        return landing;
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_living_river", skyAccess = true)
    public void continuousHarmlessChangesInTheRiverChunkCannotStarveOrEraseRoutePreviews(TestContext test) {
        var world = test.getWorld();
        BlockPos start = test.getAbsolutePos(new BlockPos(5, 14, 20));
        List<BlockPos> path = java.util.stream.IntStream.rangeClosed(0, 50)
                .mapToObj(start::east)
                .toList();
        water(test, path);
        var planner = planner(evidence(path, false), path.getFirst(), path.getLast(), 160);
        BlockPos activity = path.get(10).up(4);
        for (int n = 0; n < 3000 && planner.candidates(world).isEmpty(); n++) {
            world.setBlockState(
                    activity, n % 2 == 0 ? Blocks.OAK_LEAVES.getDefaultState() : Blocks.AIR.getDefaultState(), FLAGS);
            test.assertTrue(
                    planner.step(world, 7) <= 7,
                    "Constant bank/plant changes never increase the per-slice work allowance");
        }
        test.assertTrue(
                planner.candidates(world).size() == 1,
                "A real route resolves despite a changed block in its chunk before every planning slice");
        var original = planner.candidates(world);
        long revision = planner.revision();
        for (int n = 0; n < 80; n++) {
            world.setBlockState(
                    activity, n % 2 == 0 ? Blocks.STONE.getDefaultState() : Blocks.AIR.getDefaultState(), FLAGS);
            test.assertFalse(
                    planner.searching(world),
                    "Maintenance on a completed graph is not a new search and cannot indefinitely suppress the hub's periodic survey");
            planner.step(world, 7);
            test.assertTrue(
                    planner.candidates(world) == original && planner.revision() == revision,
                    "Harmless changes preserve the published route identity and overlay geometry");
        }
        world.setBlockState(activity, Blocks.AIR.getDefaultState(), FLAGS);
        finish(test, planner, 7);
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_partial_basin", skyAccess = true)
    public void capacityLimitedBasinStillAllowsItsFullyObservedLocalRoutes(TestContext test) {
        var world = test.getWorld();
        BlockPos start = test.getAbsolutePos(new BlockPos(6, 14, 40));
        List<BlockPos> path = java.util.stream.IntStream.rangeClosed(0, 32)
                .mapToObj(start::east)
                .toList();
        water(test, path);
        RiverSection partial = evidence(path, true);
        var planner = planner(partial, path.getFirst(), path.getLast(), 160);
        finish(test, planner, 11);
        test.assertTrue(
                planner.candidates(world).size() == 1
                        && planner.candidates(world).getFirst().path().equals(path),
                "A large basin's safety cap does not discard a completely observed local route");
        var dispatch = new RiverDeliveryRoute(partial, path.getFirst(), path.getLast(), 160);
        for (int n = 0; n < 2000 && !dispatch.done(); n++)
            test.assertTrue(dispatch.step(world, 11) <= 11, "Partial-basin dispatch remains incremental");
        test.assertTrue(dispatch.result().equals(path), "The actual cargo voyage accepts the same proven local path");
        var absent =
                new RiverDeliveryRoute(partial, path.getFirst(), path.getLast().east(), 160);
        for (int n = 0; n < 2000 && !absent.done(); n++) absent.step(world, 11);
        test.assertTrue(
                absent.done() && absent.result().isEmpty(),
                "Partial evidence never invents unobserved water beyond its frontier");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_full_upgrade_range", skyAccess = true)
    public void actualTransportSurveyCoversTheLastTwentyBlocksOfTheRangeTower(TestContext test) {
        List<BlockPos> path = new ArrayList<>();
        for (int row = 0; row < 10; row++) {
            for (int offset = 0; offset < 30; offset++)
                path.add(test.getAbsolutePos(new BlockPos(row % 2 == 0 ? 6 + offset : 35 - offset, 14, 8 + row * 3)));
            if (row < 9)
                for (int step = 1; step < 3; step++)
                    path.add(test.getAbsolutePos(new BlockPos(row % 2 == 0 ? 35 : 6, 14, 8 + row * 3 + step)));
        }
        water(test, path);
        var world = test.getWorld();
        BlockPos start = path.getFirst(), end = path.getLast();
        var survey = ConnectedRiverScanner.forTransport(world, start, start, 320, null);
        var ordinary = ConnectedRiverScanner.fromExactSurface(world, start, 320);
        for (int n = 0; n < 20_000 && (!survey.isDone() || !ordinary.isDone()); n++) {
            test.assertTrue(
                    survey.step(127) <= 127 && ordinary.step(127) <= 127,
                    "Both scanner modes retain their bounded implementation");
        }
        test.assertTrue(survey.isDone() && ordinary.isDone(), "Real connected surveys complete");
        test.assertTrue(
                ordinary.result().water().stream().noneMatch(c -> c.pos().equals(end)),
                "The ordinary Survey Table's established 300-step cap remains unchanged");
        test.assertTrue(
                survey.result().water().stream().anyMatch(c -> c.pos().equals(end)),
                "Transport observes the full 317-step channel allowed by its range tower");
        var planner = planner(survey.result(), start, end, 320);
        finish(test, planner, 17);
        test.assertTrue(
                planner.candidates(world).size() == 1
                        && planner.candidates(world).getFirst().steps() == 317,
                "An upgraded route beyond 300 steps appears in the hub");
        var dispatch = new RiverDeliveryRoute(survey.result(), start, end, 320);
        for (int n = 0; n < 3000 && !dispatch.done(); n++) dispatch.step(world, 17);
        test.assertTrue(dispatch.result().equals(path), "The same beyond-300 route is usable for actual transport");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "transport_live_hub_refresh",
            skyAccess = true,
            tickLimit = 900)
    public void realOpenHubChoosesItsDocksRiverAndRefreshesANewlyOpenedConnection(TestContext test) {
        var world = test.getWorld();
        BlockPos start = test.getAbsolutePos(new BlockPos(7, 14, 40));
        List<BlockPos> path = java.util.stream.IntStream.rangeClosed(0, 46)
                .mapToObj(start::east)
                .toList();
        water(test, path);
        var source = landing(test, start.west(), Direction.EAST);
        var target = landing(test, path.getLast().east(), Direction.WEST);
        BlockPos hubPos = test.getAbsolutePos(new BlockPos(6, 15, 20));
        // This closer isolated water formerly stole the scan seed; the actual river is more than12 blocks from the
        // desk.
        BlockPos ornamental = test.getAbsolutePos(new BlockPos(8, 14, 20));
        water(test, List.of(ornamental));
        world.setBlockState(hubPos, RiverDeliveryContent.HUB.getDefaultState(), FLAGS);
        var hub = (TransportHubBlockEntity) world.getBlockEntity(hubPos);
        BlockPos obstruction = path.get(23);
        world.setBlockState(obstruction, Blocks.STONE.getDefaultState(), FLAGS);
        var player = test.createMockCreativeServerPlayerInWorld();
        ServerNetworkingImpl.getAddon(player.networkHandler)
                .handle(new RegistrationPayload(RegistrationPayload.REGISTER, List.of(TransportHubPayload.ID.id())));
        player.refreshPositionAndAngles(hubPos.getX() + .5, hubPos.getY() + 1, hubPos.getZ() + .5, 0, 0);
        player.setNoGravity(true);
        UUID session = TransportHubManager.open(player, hubPos);
        test.assertTrue(session != null, "An actual negotiated planning session opens");
        for (int tick = 80; tick <= 800; tick += 80)
            test.runAtTick(
                    tick,
                    () -> TransportHubManager.handleAction(
                            player,
                            new TransportActionPayload(
                                    session,
                                    hubPos,
                                    TransportActionPayload.PING,
                                    source.getPos(),
                                    source.generationId(),
                                    target.getPos(),
                                    target.generationId(),
                                    new UUID(0, 0),
                                    -1)));
        test.runAtTick(160, () -> {
            test.assertTrue(
                    hub.section() != null && hub.section().seed().equals(source.launchWater()),
                    "Normal world ticks choose a valid dock entrance instead of the closer ornamental pond");
            var current = TransportHubManager.snapshot(session, 100, hub, false, false, "");
            test.assertTrue(
                    current.candidates().stream()
                            .noneMatch(r ->
                                    r.start().equals(source.getPos()) && r.end().equals(target.getPos())
                                            || r.start().equals(target.getPos())
                                                    && r.end().equals(source.getPos())),
                    "An unopened water connection never becomes a fake preview");
            world.setBlockState(obstruction, Blocks.WATER.getDefaultState(), FLAGS);
        });
        test.runAtTick(760, () -> {
            var current = TransportHubManager.snapshot(session, 101, hub, false, false, "");
            test.assertTrue(
                    current.candidates().stream()
                            .anyMatch(r ->
                                    r.start().equals(source.getPos()) && r.end().equals(target.getPos())
                                            || r.start().equals(target.getPos())
                                                    && r.end().equals(source.getPos())),
                    "The still-open hub periodically rescans and discovers newly connected water without manual refresh or a Survey Table");
            test.assertTrue(
                    source.assignedSkiffs().isEmpty() && target.assignedSkiffs().isEmpty(),
                    "Planning does not create boats or cargo");
            player.networkHandler.disconnect(Text.literal("Live transport planning fixture complete"));
            test.complete();
        });
    }
}
