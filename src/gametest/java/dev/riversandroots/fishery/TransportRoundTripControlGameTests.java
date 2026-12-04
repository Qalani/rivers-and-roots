package dev.riversandroots.fishery;

import dev.riversandroots.network.TransportActionPayload;
import dev.riversandroots.network.TransportHubPayload;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/** Independently configured directions use real authenticated menus and server-owned samples. */
public final class TransportRoundTripControlGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private record Fixture(
            TransportHubBlockEntity hub,
            RiverDeliveryLandingBlockEntity a,
            RiverDeliveryLandingBlockEntity b,
            ServerPlayerEntity player) {}

    private static RiverDeliveryLandingBlockEntity landing(TestContext test, BlockPos relative) {
        BlockPos pos = test.getAbsolutePos(relative);
        test.getWorld()
                .setBlockState(
                        pos,
                        RiverDeliveryContent.LANDING
                                .getDefaultState()
                                .with(RiverDeliveryLandingBlock.FACING, Direction.SOUTH)
                                .with(RiverDeliveryLandingBlock.WATERLOGGED, true),
                        FLAGS);
        var landing = (RiverDeliveryLandingBlockEntity) test.getWorld().getBlockEntity(pos);
        TransportHubManager.touch(test.getWorld(), landing);
        return landing;
    }

    private static Fixture fixture(TestContext test) {
        return fixture(test, true);
    }

    private static Fixture fixture(TestContext test, boolean currentProtocol) {
        var world = test.getWorld();
        BlockPos pos = test.getAbsolutePos(new BlockPos(1, 3, 1));
        world.setBlockState(pos, RiverDeliveryContent.HUB.getDefaultState(), FLAGS);
        var hub = (TransportHubBlockEntity) world.getBlockEntity(pos);
        // A short open channel in front of both decks, inside the test area, so the hub can verify a real route.
        for (int x = 1; x <= 6; x++) {
            BlockPos cell = test.getAbsolutePos(new BlockPos(x, 3, 4));
            world.setBlockState(cell.down(), net.minecraft.block.Blocks.STONE.getDefaultState(), FLAGS);
            world.setBlockState(cell.south(), net.minecraft.block.Blocks.STONE.getDefaultState(), FLAGS);
            world.setBlockState(cell, net.minecraft.block.Blocks.WATER.getDefaultState(), FLAGS);
        }
        var a = landing(test, new BlockPos(2, 3, 3));
        var b = landing(test, new BlockPos(5, 3, 3));
        var player = test.createMockCreativeServerPlayerInWorld();
        if (currentProtocol)
            ServerNetworkingImpl.getAddon(player.networkHandler)
                    .handle(new RegistrationPayload(
                            RegistrationPayload.REGISTER, List.of(TransportHubPayload.ID.id())));
        player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
        return new Fixture(hub, a, b, player);
    }

    private static TransportActionPayload action(Fixture f, UUID session, int type, int slot) {
        return new TransportActionPayload(
                session,
                f.hub().getPos(),
                type,
                f.a().getPos(),
                f.a().generationId(),
                f.b().getPos(),
                f.b().generationId(),
                TransportActionPayload.NONE,
                slot);
    }

    private static UUID open(TestContext test, Fixture f) {
        UUID session = TransportHubManager.open(f.player(), f.hub().getPos());
        test.assertTrue(session != null, "A negotiated client beside the actual hub opens the planner");
        return session;
    }

    private static void close(Fixture f) {
        f.player().networkHandler.disconnect(Text.literal("Round-trip control fixture complete"));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_roundtrip_controls", tickLimit = 100)
    public void hubSamplesAddToTheLandingsSavedListInsteadOfReplacingIt(TestContext test) {
        var f = fixture(test);
        UUID session = open(test, f);
        f.player().getInventory().setStack(0, new ItemStack(Items.STONE, 31));
        f.player().getInventory().setStack(1, new ItemStack(Items.COD, 5));
        f.player().getInventory().setStack(2, new ItemStack(Items.OAK_LOG, 9));
        // Two samples chosen in the landing menu, before the hub is used.
        f.a().setFilter(CargoFilter.of(new ItemStack(Items.COD), new ItemStack(Items.SALMON)));
        test.assertTrue(
                TransportHubManager.handleAction(f.player(), action(f, session, TransportActionPayload.LINK, -1)),
                "The real link command establishes A and B: " + f.a().linkProblem(f.b()));
        test.runAtTick(10, () -> {
            test.assertTrue(
                    TransportHubManager.handleAction(f.player(), action(f, session, TransportActionPayload.FILTER, 0)),
                    "Adding a new hub sample is accepted");
            var filter = f.a().cargoFilter();
            test.assertTrue(
                    filter.size() == 3
                            && filter.sample(0).isOf(Items.COD)
                            && filter.sample(1).isOf(Items.SALMON)
                            && filter.sample(2).isOf(Items.STONE),
                    "The hub sample joins the two the landing menu saved, in order");
        });
        test.runAtTick(20, () -> {
            test.assertFalse(
                    TransportHubManager.handleAction(f.player(), action(f, session, TransportActionPayload.FILTER, 1)),
                    "A sample that is already listed is not added twice");
            test.assertTrue(f.a().cargoFilter().size() == 3, "The duplicate leaves the list unchanged");
            f.a().setFilter(CargoFilter.of(
                    new ItemStack(Items.COD),
                    new ItemStack(Items.SALMON),
                    new ItemStack(Items.STONE),
                    new ItemStack(Items.DIRT),
                    new ItemStack(Items.SAND),
                    new ItemStack(Items.GRAVEL)));
        });
        test.runAtTick(30, () -> {
            test.assertFalse(
                    TransportHubManager.handleAction(f.player(), action(f, session, TransportActionPayload.FILTER, 2)),
                    "A full list refuses a seventh sample rather than dropping one");
            test.assertTrue(
                    f.a().cargoFilter().size() == CargoFilter.SLOTS
                            && !f.a().cargoFilter().matches(new ItemStack(Items.OAK_LOG)),
                    "All six saved samples survive the refused addition");
        });
        test.runAtTick(40, () -> {
            test.assertTrue(
                    TransportHubManager.handleAction(
                            f.player(), action(f, session, TransportActionPayload.RETURN_FILTER, 2)),
                    "The return direction has its own list");
            test.assertTrue(
                    f.a().returnCargoFilter().size() == 1
                            && f.a().returnFilterStack().isOf(Items.OAK_LOG)
                            && f.a().cargoFilter().size() == CargoFilter.SLOTS,
                    "Adding a return sample leaves the outward list intact");
        });
        test.runAtTick(50, () -> {
            try {
                test.assertTrue(
                        TransportHubManager.handleAction(
                                f.player(), action(f, session, TransportActionPayload.FILTER, -1)),
                        "Any cargo is an explicit clear");
                test.assertTrue(
                        f.a().cargoFilter().any() && f.a().returnFilterStack().isOf(Items.OAK_LOG),
                        "Any cargo clears only the outward list");
                test.assertTrue(
                        f.player().getInventory().getStack(0).getCount() == 31
                                && f.player().getInventory().getStack(1).getCount() == 5
                                && f.player().getInventory().getStack(2).getCount() == 9,
                        "No sample is consumed");
                test.complete();
            } finally {
                close(f);
            }
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_roundtrip_controls", tickLimit = 80)
    public void separateDirectionCommandsPreserveSamplesAndPublishSavedReturnChoice(TestContext test) {
        var f = fixture(test);
        UUID session = open(test, f);
        ItemStack fish = new ItemStack(Items.COD, 17);
        fish.set(DataComponentTypes.CUSTOM_NAME, Text.literal("River fish"));
        f.player().getInventory().setStack(0, fish);
        f.player().getInventory().setStack(1, new ItemStack(Items.STONE, 31));
        test.assertTrue(
                TransportHubManager.handleAction(f.player(), action(f, session, TransportActionPayload.LINK, -1)),
                "The real link command establishes A and B over their real channel: " + f.a().linkProblem(f.b()));
        test.runAtTick(10, () -> {
            test.assertTrue(
                    TransportHubManager.handleAction(f.player(), action(f, session, TransportActionPayload.FILTER, 0)),
                    "A → B takes its sample from the actual server hotbar");
            test.assertTrue(
                    ItemStack.areItemsAndComponentsEqual(f.a().filterStack(), fish),
                    "The outbound filter retains the sample's components");
        });
        test.runAtTick(20, () -> {
            test.assertTrue(
                    TransportHubManager.handleAction(
                            f.player(), action(f, session, TransportActionPayload.RETURN_FILTER, 1)),
                    "B → A has its own authenticated filter command");
            test.assertTrue(
                    f.a().returnFilterStack().isOf(Items.STONE)
                            && ItemStack.areItemsAndComponentsEqual(f.a().filterStack(), fish),
                    "Changing return goods leaves the outgoing fish choice intact");
            test.assertFalse(
                    f.a().returnCargoEnabled(), "Choosing a return filter does not silently enable that direction");
        });
        test.runAtTick(30, () -> {
            test.assertTrue(
                    TransportHubManager.handleAction(
                            f.player(), action(f, session, TransportActionPayload.ENABLE_RETURN, -1)),
                    "An explicit command enables return collection");
            var view = TransportHubManager.snapshot(session, 4, f.hub(), false, false, "").landings().stream()
                    .filter(l -> l.pos().equals(f.a().getPos()))
                    .findFirst()
                    .orElseThrow();
            test.assertTrue(
                    view.returnCargoEnabled()
                            && view.returnFilter()
                                    .equals(f.a().returnFilterStack().getName().getString())
                            && view.filter().equals(fish.getName().getString()),
                    "The live planner separately publishes both cargo choices and return enablement");
            var saved = f.a().createNbt(test.getWorld().getRegistryManager());
            f.a().setReturnFilter(ItemStack.EMPTY);
            f.a().setReturnCargoEnabled(false);
            f.a().read(saved, test.getWorld().getRegistryManager());
            test.assertTrue(
                    f.a().returnCargoEnabled()
                            && f.a().returnFilterStack().isOf(Items.STONE)
                            && ItemStack.areItemsAndComponentsEqual(f.a().filterStack(), fish),
                    "Both directions and their independent enablement survive an actual block-entity save/read");
        });
        test.runAtTick(40, () -> {
            try {
                test.assertTrue(
                        TransportHubManager.handleAction(
                                f.player(), action(f, session, TransportActionPayload.DISABLE_RETURN, -1)),
                        "Return collection can be explicitly disabled again");
                test.assertFalse(f.a().returnCargoEnabled(), "The disabled state is authoritative");
                test.assertTrue(
                        f.a().returnFilterStack().isOf(Items.STONE)
                                && ItemStack.areItemsAndComponentsEqual(f.a().filterStack(), fish),
                        "Disabling return collection preserves both saved choices");
                test.assertTrue(
                        f.player().getInventory().getStack(0).getCount() == 17
                                && f.player().getInventory().getStack(1).getCount() == 31,
                        "No configuration command consumes or transfers either player's sample");
                test.assertTrue(f.a().isEmpty() && f.b().isEmpty(), "Configuration never fabricates transport cargo");
                test.complete();
            } finally {
                close(f);
            }
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_roundtrip_authority")
    public void returnControlsRejectUnlinkedReplacedForgedAndRemoteEndpoints(TestContext test) {
        var f = fixture(test);
        try {
            f.player().getInventory().setStack(2, new ItemStack(Items.STONE, 19));
            UUID session = open(test, f);
            test.assertFalse(
                    TransportHubManager.handleAction(
                            f.player(), action(f, session, TransportActionPayload.RETURN_FILTER, 2)),
                    "A return filter cannot accidentally edit an unlinked pair");
            test.assertTrue(f.a().configureDestination(f.b()), "Fixture links actual same-world landings");
            session = open(test, f);
            test.assertFalse(
                    TransportHubManager.handleAction(
                            f.player(), action(f, UUID.randomUUID(), TransportActionPayload.ENABLE_RETURN, -1)),
                    "Forged session identity cannot enable return collection");
            var stale = new TransportActionPayload(
                    session,
                    f.hub().getPos(),
                    TransportActionPayload.RETURN_FILTER,
                    f.a().getPos(),
                    f.a().generationId(),
                    f.b().getPos(),
                    UUID.randomUUID(),
                    TransportActionPayload.NONE,
                    2);
            test.assertFalse(
                    TransportHubManager.handleAction(f.player(), stale),
                    "Return edits validate the destination generation, not only the source");
            test.assertTrue(
                    f.a().returnFilterStack().isEmpty() && !f.a().returnCargoEnabled(),
                    "Rejected edits preserve both settings");
            session = open(test, f);
            var staleOutward = new TransportActionPayload(
                    session,
                    f.hub().getPos(),
                    TransportActionPayload.FILTER,
                    f.a().getPos(),
                    f.a().generationId(),
                    f.b().getPos(),
                    UUID.randomUUID(),
                    TransportActionPayload.NONE,
                    2);
            test.assertFalse(
                    TransportHubManager.handleAction(f.player(), staleOutward),
                    "A stale outward selection also validates the selected destination generation");
            test.assertTrue(
                    f.a().filterStack().isEmpty(),
                    "A stale client cannot alter an outward filter for another endpoint pair");
            session = open(test, f);
            var beforeReplacement = action(f, session, TransportActionPayload.ENABLE_RETURN, -1);
            test.getWorld().setBlockState(f.b().getPos(), Blocks.AIR.getDefaultState(), FLAGS);
            var replacement = landing(test, new BlockPos(5, 3, 3));
            test.assertFalse(
                    TransportHubManager.handleAction(f.player(), beforeReplacement),
                    "A replacement landing cannot inherit its predecessor's return authority");
            session = open(test, f);
            var currentReplacement = new TransportActionPayload(
                    session,
                    f.hub().getPos(),
                    TransportActionPayload.ENABLE_RETURN,
                    f.a().getPos(),
                    f.a().generationId(),
                    replacement.getPos(),
                    replacement.generationId(),
                    TransportActionPayload.NONE,
                    -1);
            test.assertFalse(
                    TransportHubManager.handleAction(f.player(), currentReplacement),
                    "Even a current destination ID must match the source's actual saved route");
            test.assertTrue(
                    f.a().configureDestination(replacement), "A legitimate relink establishes the new block identity");
            session = open(test, f);
            var moved = new TransportActionPayload(
                    session,
                    f.hub().getPos(),
                    TransportActionPayload.ENABLE_RETURN,
                    f.a().getPos(),
                    f.a().generationId(),
                    replacement.getPos(),
                    replacement.generationId(),
                    TransportActionPayload.NONE,
                    -1);
            f.player().setPosition(f.player().getPos().add(4, 0, 0));
            test.assertFalse(
                    TransportHubManager.handleAction(f.player(), moved),
                    "Moving away ends the same planning authority for return settings");
            test.assertFalse(f.a().returnCargoEnabled(), "No rejected action changes route behaviour");
            test.assertTrue(
                    f.player().getInventory().getStack(2).getCount() == 19, "Invalid commands cannot move the sample");
            test.complete();
        } finally {
            close(f);
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_roundtrip_codec")
    public void wireFormatCarriesIndependentFiltersAndRejectsInventedActionsOrSlots(TestContext test) {
        UUID id = UUID.randomUUID();
        BlockPos a = new BlockPos(-180000, 64, 200000), b = a.east(3);
        var view = new TransportHubPayload.LandingView(
                a,
                id,
                "Fish landing",
                7,
                320,
                5,
                2,
                true,
                false,
                false,
                true,
                b,
                "Cod",
                List.of(a, a.east(), a.east(2), b),
                true,
                "Stone");
        var payload = new TransportHubPayload(
                id, a, id, 7, true, false, 0, "Routes ready", List.of(), List.of(view), List.of());
        var buffer = new RegistryByteBuf(Unpooled.buffer(), test.getWorld().getRegistryManager());
        try {
            TransportHubPayload.CODEC.encode(buffer, payload);
            test.assertTrue(
                    payload.equals(TransportHubPayload.CODEC.decode(buffer)) && buffer.readableBytes() == 0,
                    "Partial-survey snapshots carry distinct outward and return labels plus the enabled flag exactly");
            for (int type : new int[] {
                TransportActionPayload.FILTER,
                TransportActionPayload.RETURN_FILTER,
                TransportActionPayload.ENABLE_RETURN,
                TransportActionPayload.DISABLE_RETURN
            }) {
                buffer.clear();
                var action = new TransportActionPayload(id, a, type, a, id, b, id, TransportActionPayload.NONE, 4);
                TransportActionPayload.CODEC.encode(buffer, action);
                test.assertTrue(
                        action.equals(TransportActionPayload.CODEC.decode(buffer)),
                        "Every actual direction command roundtrips without a client-supplied stack");
            }
            // ROUTE is the last action; it carries the route to show in the sample slot.
            buffer.clear();
            var route = new TransportActionPayload(
                    id,
                    a,
                    TransportActionPayload.ROUTE,
                    a,
                    id,
                    BlockPos.ORIGIN,
                    TransportActionPayload.NONE,
                    TransportActionPayload.NONE,
                    0,
                    2);
            TransportActionPayload.CODEC.encode(buffer, route);
            test.assertTrue(route.equals(TransportActionPayload.CODEC.decode(buffer)), "A route choice roundtrips");
            // {action, inventory slot, sample slot}: SAMPLE is the only action that may name a main-inventory
            // slot; its sample slot must be one of the twelve Send and Bring back slots.
            for (int[] invalid : new int[][] {
                {-1, -1, 0},
                {TransportActionPayload.ROUTE + 1, -1, 0},
                {TransportActionPayload.RETURN_FILTER, -2, 0},
                {TransportActionPayload.RETURN_FILTER, 9, 0},
                {TransportActionPayload.SAMPLE, TransportActionPayload.INVENTORY_SLOTS, 0},
                {TransportActionPayload.SAMPLE, -2, 0},
                {TransportActionPayload.SAMPLE, 3, TransportActionPayload.SAMPLE_SLOTS},
                {TransportActionPayload.SAMPLE, 3, -1}
            }) {
                buffer.clear();
                TransportActionPayload.CODEC.encode(
                        buffer,
                        new TransportActionPayload(
                                id, a, invalid[0], a, id, b, id, TransportActionPayload.NONE, invalid[1], invalid[2]));
                boolean rejected = false;
                try {
                    TransportActionPayload.CODEC.decode(buffer);
                } catch (IllegalArgumentException expected) {
                    rejected = true;
                }
                test.assertTrue(rejected, "Unknown actions and out-of-range sample slots are rejected before handling");
            }
            buffer.clear();
            var sample = new TransportActionPayload(
                    id, a, TransportActionPayload.SAMPLE, a, id, b, id, TransportActionPayload.NONE, 35, 11);
            TransportActionPayload.CODEC.encode(buffer, sample);
            test.assertTrue(
                    sample.equals(TransportActionPayload.CODEC.decode(buffer)),
                    "A Cargo tab edit from the last main-inventory slot into the last Bring back slot roundtrips");
        } finally {
            buffer.release();
        }
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_roundtrip_protocol")
    public void legacyClientCapabilityCannotOpenTheNewSnapshotFormat(TestContext test) {
        var f = fixture(test, false);
        try {
            var old = dev.riversandroots.RiversAndRoots.id("transport_hub");
            ServerNetworkingImpl.getAddon(f.player().networkHandler)
                    .handle(new RegistrationPayload(RegistrationPayload.REGISTER, List.of(old)));
            test.assertTrue(
                    TransportHubManager.open(f.player(), f.hub().getPos()) == null,
                    "Advertising the legacy1.28 payload receives update guidance instead of an incompatible snapshot");
            test.assertTrue(
                    f.a().isEmpty() && f.b().isEmpty() && !f.a().returnCargoEnabled(),
                    "A protocol mismatch cannot start or change a route");
            ServerNetworkingImpl.getAddon(f.player().networkHandler)
                    .handle(new RegistrationPayload(
                            RegistrationPayload.REGISTER, List.of(TransportHubPayload.ID.id())));
            test.assertTrue(
                    TransportHubManager.open(f.player(), f.hub().getPos()) != null,
                    "Advertising the current capability opens the same actual hub normally");
            test.complete();
        } finally {
            close(f);
        }
    }
}
