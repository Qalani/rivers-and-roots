package dev.riversandroots.fishery;

import dev.riversandroots.network.TransportActionPayload;
import dev.riversandroots.network.TransportHubPayload;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Actual hub scans, authenticated commands, bounded packets and old-stack migration. */
public final class TransportHubGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static TransportHubBlockEntity hub(TestContext test, BlockPos relative) {
        BlockPos pos = test.getAbsolutePos(relative);
        test.getWorld().setBlockState(pos, RiverDeliveryContent.HUB.getDefaultState(), FLAGS);
        return (TransportHubBlockEntity) test.getWorld().getBlockEntity(pos);
    }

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
        var landing = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(pos);
        TransportHubManager.touch(world, landing);
        return landing;
    }

    private static ServerPlayerEntity player(TestContext test, TransportHubBlockEntity hub) {
        var player = test.createMockCreativeServerPlayerInWorld();
        ServerNetworkingImpl.getAddon(player.networkHandler)
                .handle(new RegistrationPayload(RegistrationPayload.REGISTER, List.of(TransportHubPayload.ID.id())));
        player.refreshPositionAndAngles(
                hub.getPos().getX() + .5, hub.getPos().getY() + 1, hub.getPos().getZ() + .5, 0, 0);
        return player;
    }

    private static TransportActionPayload command(
            UUID session,
            TransportHubBlockEntity hub,
            int action,
            RiverDeliveryLandingBlockEntity source,
            RiverDeliveryLandingBlockEntity target,
            UUID boat,
            int slot) {
        return new TransportActionPayload(
                session,
                hub.getPos(),
                action,
                source.getPos(),
                source.generationId(),
                target.getPos(),
                target.generationId(),
                boat,
                slot);
    }

    private static int logs(net.minecraft.inventory.Inventory inventory) {
        int total = 0;
        for (int n = 0; n < inventory.size(); n++)
            if (inventory.getStack(n).isOf(Items.OAK_LOG))
                total += inventory.getStack(n).getCount();
        return total;
    }

    private static void close(ServerPlayerEntity player) {
        player.networkHandler.disconnect(Text.literal("Transport hub fixture complete"));
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_hub_empty_plan", skyAccess = true)
    public void emptyUncrewedLandingsShowARealBoundedRouteBeforeAnyCargoIsSupplied(TestContext test) {
        var river = SustainableFisheryGameTests.river(test, 1, false);
        var world = test.getWorld();
        world.setBlockState(river.table().getPos(), Blocks.AIR.getDefaultState(), FLAGS);
        var hub = hub(test, new BlockPos(20, 6, 14));
        var source = landing(test, new BlockPos(12, 5, 17), Direction.SOUTH);
        var target = landing(test, new BlockPos(36, 5, 23), Direction.NORTH);
        test.assertTrue(
                source.configureDestination(target),
                "An empty network can be planned before construction is fully staffed");
        hub.requestSurvey(false);
        for (int n = 0; n < 6000 && hub.scanning(); n++)
            test.assertTrue(hub.stepPlanning(17) <= 17, "Survey work respects the supplied per-step budget");
        test.assertTrue(
                hub.section() != null && hub.progress() == 100,
                "The real terrain survey completes with small bounded steps");
        UUID session = UUID.randomUUID();
        List<BlockPos> route = List.of();
        for (int n = 0; n < 6000 && route.isEmpty(); n++) {
            var snapshot = TransportHubManager.snapshot(session, n, hub, false, false, "");
            route = snapshot.landings().stream()
                    .filter(l -> l.pos().equals(source.getPos()))
                    .findFirst()
                    .orElseThrow()
                    .route();
            test.assertTrue(
                    hub.stepPlanning(13) <= 13, "Preview indexing and traversal share the bounded work contract");
        }
        test.assertTrue(
                route.size() > 20
                        && route.getFirst().equals(source.launchWater())
                        && route.getLast().equals(target.launchWater()),
                "The planner displays a connected route between the real water entrances");
        for (BlockPos p : route)
            test.assertTrue(
                    FisheryManager.navigableSurface(world, p),
                    "A planned line uses currently loaded navigable river cells");
        test.assertTrue(
                source.route().isEmpty()
                        && source.assignedSkiffs().isEmpty()
                        && source.loadedWorker() == null
                        && target.loadedWorker() == null
                        && source.isEmpty(),
                "Planning never fabricates a working voyage, boat, crew or cargo");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "transport_hub_delivery",
            skyAccess = true,
            tickLimit = 2400)
    public void actualHubSurveyReplacesTheWaybillAndSeparateSurveyTableForARealDelivery(TestContext test) {
        var river = SustainableFisheryGameTests.river(test, 1, false);
        var world = test.getWorld();
        world.setBlockState(river.table().getPos(), Blocks.AIR.getDefaultState(), FLAGS);
        var hub = hub(test, new BlockPos(20, 6, 14));
        var source = landing(test, new BlockPos(12, 5, 17), Direction.SOUTH);
        var target = landing(test, new BlockPos(36, 5, 23), Direction.NORTH);
        var hiring = test.createMockPlayer(GameMode.SURVIVAL);
        hiring.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.CREW_ITEM, 2));
        hiring.setPosition(source.getPos().toCenterPos().add(0, 1, 0));
        test.assertTrue(source.installCrew(hiring, Hand.MAIN_HAND), "The source has a separately supplied worker");
        hiring.setPosition(target.getPos().toCenterPos().add(0, 1, 0));
        test.assertTrue(target.installCrew(hiring, Hand.MAIN_HAND), "The receiving worker is separately supplied");
        var boat = FisheryTestProvisioning.placeTransportCrewed(test, source.launchWater(), source.launchFacing());
        var player = player(test, hub);
        UUID session = TransportHubManager.open(player, hub.getPos());
        test.assertTrue(session != null, "A real negotiated hub session opens beside the chart desk");
        test.assertTrue(
                TransportHubManager.handleAction(
                        player, command(session, hub, TransportActionPayload.LINK, source, target, boat.getUuid(), -1)),
                "Selecting two actual landings links the source through the hub command");
        boolean[] provisioned = {false};
        test.runAtTick(
                12,
                () -> test.assertTrue(
                        TransportHubManager.handleAction(
                                player,
                                command(
                                        session,
                                        hub,
                                        TransportActionPayload.ASSIGN,
                                        source,
                                        target,
                                        boat.getUuid(),
                                        -1)),
                        "The fleet command assigns the supplied transport hull"));
        test.runAtTick(24, () -> {
            player.getInventory().setStack(0, new ItemStack(Items.OAK_LOG, 5));
            test.assertTrue(
                    TransportHubManager.handleAction(
                            player,
                            command(session, hub, TransportActionPayload.FILTER, source, target, boat.getUuid(), 0)),
                    "The cargo choice comes from the actual server hotbar");
            test.assertTrue(player.getInventory().getStack(0).getCount() == 5, "A filter never consumes the sample");
            source.setStack(0, new ItemStack(Items.OAK_LOG, 16));
            source.setStack(1, new ItemStack(Items.COD, 3));
            provisioned[0] = true;
            TransportHubManager.handleAction(
                    player, command(session, hub, TransportActionPayload.CLOSE, source, target, boat.getUuid(), -1));
            close(player);
        });
        boolean[] realRoute = {false};
        test.runAtEveryTick(() -> {
            if (!provisioned[0]) return;
            int total = logs(source) + logs(target) + logs(boat);
            for (var worker : new FisheryDockhandEntity[] {source.loadedWorker(), target.loadedWorker()})
                if (worker != null && worker.carriedStack().isOf(Items.OAK_LOG))
                    total += worker.carriedStack().getCount();
            test.assertTrue(total == 16, "A hub-planned journey conserves actual logs across all actors");
            if (!source.route().isEmpty()) {
                realRoute[0] = true;
                test.assertTrue(
                        source.route().getFirst().equals(source.launchWater())
                                && source.route().getLast().equals(target.launchWater()),
                        "The direct graph joins the actual landing entrances without waiting for ecological surveying");
                for (int i = 0; i < source.route().size(); i++) {
                    BlockPos p = source.route().get(i);
                    test.assertTrue(
                            FisheryManager.navigableSurface(world, p),
                            "Every journey cell is currently loaded navigable surface water");
                    if (i > 0)
                        test.assertTrue(
                                p.getManhattanDistance(source.route().get(i - 1)) == 1,
                                "The proved voyage never skips a water column");
                }
            }
            if (logs(target) == 16) {
                test.assertTrue(
                        realRoute[0]
                                && source.getStack(1).isOf(Items.COD)
                                && source.getStack(1).getCount() == 3,
                        "The real route delivered only its selected cargo");
                var view = TransportHubManager.snapshot(session, 5, hub, false, false, "");
                test.assertTrue(
                        view.landings().stream()
                                .anyMatch(l -> l.pos().equals(source.getPos())
                                        && l.assigned() == 1
                                        && l.destination().equals(target.getPos())),
                        "The live plan reports actual fleet and destination");
                test.complete();
            }
        });
        test.runAtTick(
                2300,
                () -> test.assertTrue(
                        false,
                        "A hub-only delivery must reach the receiver: " + source.status() + " / " + source.phaseName()
                                + " / " + hub.notice()));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_hub_authority")
    public void commandsRejectForgedSessionsReplacedBlocksAndRemoteBodiesWithoutChangingInventory(TestContext test) {
        var hub = hub(test, new BlockPos(2, 3, 2));
        var source = landing(test, new BlockPos(5, 2, 2), Direction.SOUTH);
        var target = landing(test, new BlockPos(8, 2, 2), Direction.SOUTH);
        var player = player(test, hub);
        try {
            test.assertTrue(
                    source.configureDestination(target),
                    "The authenticated cargo controls address this actual linked endpoint pair");
            player.getInventory().setStack(4, new ItemStack(Items.SALMON, 17));
            UUID session = TransportHubManager.open(player, hub.getPos());
            test.assertTrue(session != null, "A legitimate client can open the hub");
            test.assertFalse(
                    TransportHubManager.handleAction(
                            player,
                            command(
                                    UUID.randomUUID(),
                                    hub,
                                    TransportActionPayload.FILTER,
                                    source,
                                    target,
                                    TransportActionPayload.NONE,
                                    4)),
                    "A forged session cannot mutate a landing");
            test.assertTrue(source.filterStack().isEmpty(), "The failed action leaves its filter empty");
            test.assertTrue(
                    TransportHubManager.handleAction(
                            player,
                            command(
                                    session,
                                    hub,
                                    TransportActionPayload.FILTER,
                                    source,
                                    target,
                                    TransportActionPayload.NONE,
                                    4)),
                    "A real hotbar sample sets the filter");
            test.assertTrue(
                    source.filterStack().isOf(Items.SALMON)
                            && source.filterStack().getCount() == 1
                            && player.getInventory().getStack(4).getCount() == 17,
                    "The filter stores one matching sample without moving any of the player's seventeen fish");
            session = TransportHubManager.open(player, hub.getPos());
            var stale = command(
                    session, hub, TransportActionPayload.FILTER, source, target, TransportActionPayload.NONE, 4);
            test.getWorld().setBlockState(source.getPos(), Blocks.AIR.getDefaultState(), FLAGS);
            var replacement = landing(test, new BlockPos(5, 2, 2), Direction.SOUTH);
            test.assertFalse(
                    TransportHubManager.handleAction(player, stale),
                    "A replacement landing cannot inherit old-generation commands");
            test.assertTrue(replacement.filterStack().isEmpty(), "The new block remains untouched");
            session = TransportHubManager.open(player, hub.getPos());
            var remote = command(
                    session, hub, TransportActionPayload.FILTER, replacement, target, TransportActionPayload.NONE, 4);
            player.setPosition(player.getPos().add(4, 0, 0));
            test.assertFalse(
                    TransportHubManager.handleAction(player, remote),
                    "Moving the real body away ends planning authority");
            player.setPosition(hub.getPos().toCenterPos().add(0, 1, 0));
            session = TransportHubManager.open(player, hub.getPos());
            var broken = command(
                    session, hub, TransportActionPayload.FILTER, replacement, target, TransportActionPayload.NONE, 4);
            test.getWorld().setBlockState(hub.getPos(), Blocks.AIR.getDefaultState(), FLAGS);
            test.assertFalse(
                    TransportHubManager.handleAction(player, broken),
                    "Breaking the chart desk immediately invalidates its session");
            test.complete();
        } finally {
            close(player);
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_hub_codec")
    public void packetCodecsPreserveRoutesAndModulesAndRejectOversizedOrInvalidCommands(TestContext test) {
        UUID session = UUID.randomUUID(), generation = UUID.randomUUID();
        BlockPos pos = new BlockPos(-180000, 64, 200000), dest = pos.east(20);
        List<BlockPos> route = java.util.stream.IntStream.rangeClosed(0, 20)
                .mapToObj(pos::east)
                .toList();
        var landing = new TransportHubPayload.LandingView(
                pos, generation, "Riverside kitchen", 3, 320, 5, 4, true, false, false, true, dest, "Oak Log", route);
        List<TransportHubPayload.BoatView> boats = new ArrayList<>();
        for (int tier = 0; tier <= 4; tier++)
            boats.add(new TransportHubPayload.BoatView(
                    UUID.randomUUID(),
                    Vec3d.ofCenter(pos.east(tier)),
                    "Pip " + tier,
                    true,
                    true,
                    pos,
                    16 + tier,
                    tier,
                    tier));
        var payload = new TransportHubPayload(
                session, pos, generation, 81, true, false, 100, "Ready", route, List.of(landing), boats);
        var buffer = new RegistryByteBuf(Unpooled.buffer(), test.getWorld().getRegistryManager());
        try {
            TransportHubPayload.CODEC.encode(buffer, payload);
            test.assertTrue(
                    payload.equals(TransportHubPayload.CODEC.decode(buffer)),
                    "Exact world coordinates, routes, generations and every tier survive the production codec");
            buffer.clear();
            buffer.writeUuid(session);
            buffer.writeBlockPos(pos);
            buffer.writeUuid(generation);
            buffer.writeLong(0);
            buffer.writeBoolean(true);
            buffer.writeBoolean(false);
            buffer.writeVarInt(100);
            buffer.writeString("Ready");
            buffer.writeVarInt(TransportHubPayload.MAX_WATER + 1);
            boolean rejected = false;
            try {
                TransportHubPayload.CODEC.decode(buffer);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            test.assertTrue(rejected, "Oversized snapshot counts are rejected before allocating observations");
            for (int slot : new int[] {-2, 9, Integer.MAX_VALUE}) {
                buffer.clear();
                TransportActionPayload.CODEC.encode(
                        buffer,
                        new TransportActionPayload(
                                session,
                                pos,
                                TransportActionPayload.FILTER,
                                pos,
                                generation,
                                dest,
                                generation,
                                boats.getFirst().id(),
                                slot));
                rejected = false;
                try {
                    TransportActionPayload.CODEC.decode(buffer);
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                test.assertTrue(rejected, "A network filter cannot address a non-hotbar or invented inventory slot");
            }
            buffer.clear();
            var action = new TransportActionPayload(
                    session,
                    pos,
                    TransportActionPayload.LINK,
                    pos,
                    generation,
                    dest,
                    generation,
                    boats.getFirst().id(),
                    -1);
            TransportActionPayload.CODEC.encode(buffer, action);
            test.assertTrue(
                    action.equals(TransportActionPayload.CODEC.decode(buffer)),
                    "Valid route selections roundtrip without any client-supplied cargo stack");
        } finally {
            buffer.release();
        }
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_hub_loaded_only")
    public void missingOrWrongGenerationHubsNeverLoadRemoteChunksAndCopiedHubsRefreshSurvey(TestContext test) {
        var world = test.getWorld();
        BlockPos far = new BlockPos(23000000, 64, 23000000);
        test.assertTrue(
                world.getChunkManager().getWorldChunk(far.getX() >> 4, far.getZ() >> 4) == null,
                "The remote fixture starts unloaded");
        for (int i = 0; i < 100; i++)
            test.assertTrue(
                    TransportHubManager.surveyFor(world, far, UUID.randomUUID()) == null,
                    "A missing hub supplies no fabricated survey");
        test.assertTrue(
                world.getChunkManager().getWorldChunk(far.getX() >> 4, far.getZ() >> 4) == null,
                "Repeated route requests never load the remote chunk");
        var hub = hub(test, new BlockPos(2, 3, 2));
        UUID original = hub.generationId();
        test.assertTrue(
                TransportHubManager.surveyFor(world, hub.getPos(), UUID.randomUUID()) == null && !hub.scanning(),
                "A wrong generation cannot start surveying a replacement hub");
        var saved = hub.createNbt(world.getRegistryManager());
        hub.read(saved, world.getRegistryManager());
        test.assertTrue(
                hub.generationId().equals(original) && hub.section() == null && !hub.scanning(),
                "Ordinary reload preserves identity while requiring fresh terrain observations");
        hub.removeFromCopiedStackNbt(saved);
        hub.read(saved, world.getRegistryManager());
        test.assertFalse(
                hub.generationId().equals(original), "A copied chart desk cannot reuse another network's authority");
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_waybill_salvage")
    public void oldWaybillsSalvageThroughTheRealSneakingItemInteractionWithoutCreatingRoutes(TestContext test) {
        var hub = hub(test, new BlockPos(2, 2, 2));
        var player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setPosition(hub.getPos().toCenterPos().add(0, 1, 0));
        player.setSneaking(true);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(RiverDeliveryContent.WAYBILL));
        var before = TransportHubManager.terminals(test.getWorld(), hub.getPos()).stream()
                .map(RiverDeliveryLandingBlockEntity::generationId)
                .toList();
        var hit = new BlockHitResult(hub.getPos().toCenterPos(), Direction.UP, hub.getPos(), false);
        var context = new ItemUsageContext(player, Hand.MAIN_HAND, hit);
        test.assertTrue(
                RiverDeliveryContent.WAYBILL.useOnBlock(context).isAccepted(),
                "Sneaking uses the actual item fallback when vanilla bypasses block interactions");
        int paper = 0, string = 0, waybills = 0;
        for (int i = 0; i < player.getInventory().size(); i++) {
            ItemStack stack = player.getInventory().getStack(i);
            if (stack.isOf(Items.PAPER)) paper += stack.getCount();
            if (stack.isOf(Items.STRING)) string += stack.getCount();
            if (stack.isOf(RiverDeliveryContent.WAYBILL)) waybills += stack.getCount();
        }
        test.assertTrue(
                paper == 2 && string == 1 && waybills == 0,
                "One obsolete waybill returns its exact paper and string once");
        test.assertTrue(
                TransportHubManager.terminals(test.getWorld(), hub.getPos()).stream()
                        .map(RiverDeliveryLandingBlockEntity::generationId)
                        .toList()
                        .equals(before),
                "Salvaging old setup items cannot alter network membership");
        test.complete();
    }
}
