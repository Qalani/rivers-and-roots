package dev.riversandroots.fishery;

import dev.riversandroots.network.TransportActionPayload;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.enums.ChestType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.GameMode;

/** Carrier's Huts: real placement against a depot, hired Coglings walking both ways, and hub management. */
public final class CarrierHutGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    /** A stone floor whose top is at relative y 2, walled by two-high stone so footpaths stay in the area. */
    private static void arena(TestContext test) {
        for (int x = 0; x < 8; x++)
            for (int z = 0; z < 8; z++) {
                set(test, x, 1, z, Blocks.STONE.getDefaultState());
                boolean edge = x == 0 || x == 7 || z == 0 || z == 7;
                for (int y = 2; y < 6; y++)
                    set(test, x, y, z, edge && y <= 3 ? Blocks.STONE.getDefaultState() : Blocks.AIR.getDefaultState());
            }
    }

    private static void set(TestContext test, int x, int y, int z, BlockState state) {
        test.getWorld().setBlockState(test.getAbsolutePos(new BlockPos(x, y, z)), state, FLAGS);
    }

    private static RiverDeliveryLandingBlockEntity depot(TestContext test, int x, int z) {
        BlockPos pos = test.getAbsolutePos(new BlockPos(x, 2, z));
        test.getWorld()
                .setBlockState(
                        pos,
                        RiverDeliveryContent.DEPOT
                                .getDefaultState()
                                .with(RiverDeliveryLandingBlock.FACING, Direction.EAST),
                        FLAGS);
        var depot = (RiverDeliveryLandingBlockEntity) test.getWorld().getBlockEntity(pos);
        TransportHubManager.touch(test.getWorld(), depot);
        return depot;
    }

    private static CarrierHutBlockEntity hut(TestContext test, int x, int z, Direction door) {
        BlockPos pos = test.getAbsolutePos(new BlockPos(x, 2, z));
        test.getWorld()
                .setBlockState(pos, CarrierContent.HUT.getDefaultState().with(CarrierHutBlock.FACING, door), FLAGS);
        var hut = (CarrierHutBlockEntity) test.getWorld().getBlockEntity(pos);
        TransportHubManager.touchHut(test.getWorld(), hut);
        return hut;
    }

    private static int count(Inventory inventory, Item item) {
        int n = 0;
        for (int i = 0; i < inventory.size(); i++)
            if (inventory.getStack(i).isOf(item)) n += inventory.getStack(i).getCount();
        return n;
    }

    private static int carried(List<FisheryDockhandEntity> crew, Item item) {
        int n = 0;
        for (var worker : crew)
            if (worker.carriedStack().isOf(item)) n += worker.carriedStack().getCount();
        return n;
    }

    private static PlayerEntity hirer(TestContext test, CarrierHutBlockEntity hut, int coglings) {
        PlayerEntity player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.CREW_ITEM, coglings));
        player.setPosition(hut.door().toCenterPos().add(0, 1, -1));
        return player;
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "carrier_hut_placement", skyAccess = true)
    public void aHutPlacedOnADepotSideTurnsItsBackToTheDepotAndHiresAtTheDoor(TestContext test) {
        var world = test.getWorld();
        arena(test);
        var depot = depot(test, 3, 3);
        PlayerEntity player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setPosition(test.getAbsolutePos(new BlockPos(6, 2, 6)).toCenterPos());
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(CarrierContent.HUT.asItem()));
        var placed = CarrierContent.HUT
                .asItem()
                .useOnBlock(new ItemUsageContext(
                        player,
                        Hand.MAIN_HAND,
                        new BlockHitResult(
                                depot.getPos().toCenterPos().add(.5, 0, 0), Direction.EAST, depot.getPos(), false)));
        test.assertTrue(placed.isAccepted(), "The hut is placed against the depot's east side");
        BlockPos hutPos = depot.getPos().east();
        var hut = CarrierHutBlockEntity.loaded(world, hutPos);
        test.assertTrue(hut != null, "A hut block entity exists where it was placed");
        test.assertTrue(hut.facing() == Direction.EAST, "Its door faces the clicked side, away from the depot");
        test.assertTrue(
                hut.storage() != null
                        && hut.storage().kind() == CarrierStorage.Kind.DEPOT
                        && hut.storage().pos().equals(depot.getPos()),
                "The hut serves the Wagon Depot behind it");
        test.assertTrue(hut.porterCount() == 0, "A new hut has no Coglings");

        // A hut on bare ground has nothing to serve, and says so.
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(CarrierContent.HUT.asItem()));
        BlockPos ground = test.getAbsolutePos(new BlockPos(5, 1, 5));
        CarrierContent.HUT
                .asItem()
                .useOnBlock(new ItemUsageContext(
                        player,
                        Hand.MAIN_HAND,
                        new BlockHitResult(ground.toCenterPos().add(0, .5, 0), Direction.UP, ground, false)));
        var loose = CarrierHutBlockEntity.loaded(world, ground.up());
        test.assertTrue(loose != null && loose.storage() == null, "A hut on open ground is placed but serves nothing");

        // Coglings are hired with the real Cogling item, right-clicked on the hut.
        var hiring = hirer(test, hut, 4);
        for (int n = 0; n < CarrierHutBlockEntity.MAX_PORTERS; n++) {
            ActionResult result = FisheryContent.CREW_ITEM.useOnBlock(new ItemUsageContext(
                    hiring, Hand.MAIN_HAND, new BlockHitResult(hutPos.toCenterPos(), Direction.UP, hutPos, false)));
            test.assertTrue(result.isAccepted(), "Cogling " + (n + 1) + " is hired at the hut");
        }
        test.assertTrue(hut.porterCount() == CarrierHutBlockEntity.MAX_PORTERS, "A hut holds three Coglings");
        test.assertTrue(hiring.getStackInHand(Hand.MAIN_HAND).getCount() == 1, "Each hire uses one Cogling item");
        test.assertFalse(hut.installCrew(hiring, Hand.MAIN_HAND), "A fourth Cogling is refused");
        test.assertTrue(hiring.getStackInHand(Hand.MAIN_HAND).getCount() == 1, "A refused hire keeps the item");
        var crew = hut.loadedPorters(world);
        test.assertTrue(crew.size() == 3, "Every hired Cogling is a loaded porter");
        for (var worker : crew) {
            test.assertTrue(worker.isPorter() && worker.porter().atHome(), "A new porter waits at home");
            test.assertTrue(worker.getBlockPos().equals(hut.door()), "A new porter stands on the hut's doorstep");
        }
        String dismissed = hut.dismissPorter(world);
        test.assertTrue(hut.porterCount() == 2 && dismissed.contains("packed up"), "An idle porter can be dismissed");
        test.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "carrier_hut_round_trip",
            skyAccess = true,
            tickLimit = 1800)
    public void aCoglingCarriesLogsOverARiseAndBringsCobblestoneHomeWithNothingLost(TestContext test) {
        var world = test.getWorld();
        arena(test);
        // A one-block rise between the huts: Coglings step up onto it and down the other side.
        for (int z = 1; z < 7; z++) set(test, 3, 2, z, Blocks.STONE.getDefaultState());
        var depotA = depot(test, 1, 1);
        var depotB = depot(test, 6, 1);
        var a = hut(test, 1, 2, Direction.SOUTH);
        var b = hut(test, 6, 2, Direction.SOUTH);
        test.assertTrue(a.storage() != null && b.storage() != null, "Both huts back onto a depot");
        test.assertTrue(a.link(world, b) == null, "Two huts with clear doorways link");
        test.assertTrue(
                a.path().size() >= 6
                        && a.path().getFirst().equals(a.door())
                        && a.path().getLast().equals(b.door()),
                "The footpath runs from door to door");
        test.assertTrue(
                a.path().stream().anyMatch(p -> p.getY() == a.door().getY() + 1), "The footpath climbs over the rise");
        String reverse = b.link(world, a);
        test.assertTrue(
                reverse != null && reverse.contains("already carries here"),
                "A reverse link is refused, so goods cannot bounce between two huts");
        a.setFilter(CargoFilter.of(new ItemStack(Items.OAK_LOG)));
        a.setReturnFilter(CargoFilter.of(new ItemStack(Items.COBBLESTONE)));
        test.assertTrue(a.wantsBack(new ItemStack(Items.COBBLESTONE)), "Cobblestone comes back");
        test.assertFalse(a.wantsBack(new ItemStack(Items.OAK_LOG)), "Logs only go out");
        depotA.setStack(0, new ItemStack(Items.OAK_LOG, 16));
        depotA.setStack(1, new ItemStack(Items.DIRT, 5));
        depotB.setStack(0, new ItemStack(Items.COBBLESTONE, 8));
        test.assertTrue(a.installCrew(hirer(test, a, 1), Hand.MAIN_HAND), "Hut A hires a Cogling");
        boolean[] climbed = {false}, carrying = {false};
        test.runAtEveryTick(() -> {
            var crew = a.loadedPorters(world);
            int logs = count(depotA, Items.OAK_LOG) + count(depotB, Items.OAK_LOG) + carried(crew, Items.OAK_LOG);
            int stone = count(depotA, Items.COBBLESTONE)
                    + count(depotB, Items.COBBLESTONE)
                    + carried(crew, Items.COBBLESTONE);
            test.assertTrue(logs == 16, "Every log is in a depot or in a Cogling's hands, never lost or doubled");
            test.assertTrue(stone == 8, "Every cobblestone is in a depot or in a Cogling's hands");
            test.assertTrue(count(depotA, Items.DIRT) == 5, "Goods that match neither sample stay put");
            for (var worker : crew) {
                if (worker.getY() > a.door().getY() + .9) climbed[0] = true;
                if (!worker.porter().atHome()) carrying[0] = true;
                test.assertTrue(
                        world.isSpaceEmpty(worker, worker.getBoundingBox().contract(.05)),
                        "A walking Cogling never clips into blocks");
            }
            if (count(depotB, Items.OAK_LOG) == 16
                    && count(depotA, Items.COBBLESTONE) == 8
                    && crew.size() == 1
                    && crew.getFirst().porter().atHome()
                    && !crew.getFirst().hasCargo()
                    && a.status() == CarrierHutBlockEntity.Status.WAITING) {
                test.assertTrue(climbed[0] && carrying[0], "The Cogling really walked out over the rise");
                test.assertTrue(a.awayCount() == 0, "Nobody is out once the work is done");
                test.complete();
            }
        });
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "carrier_hut_recall",
            skyAccess = true,
            tickLimit = 900)
    public void aRecalledCoglingTurnsBackAndPutsItsLoadHome(TestContext test) {
        var world = test.getWorld();
        arena(test);
        var depotA = depot(test, 1, 1);
        var depotB = depot(test, 6, 1);
        var a = hut(test, 1, 2, Direction.SOUTH);
        var b = hut(test, 6, 2, Direction.SOUTH);
        test.assertTrue(a.link(world, b) == null, "The huts link");
        depotA.setStack(0, new ItemStack(Items.OAK_PLANKS, 12));
        test.assertTrue(a.installCrew(hirer(test, a, 1), Hand.MAIN_HAND), "Hut A hires a Cogling");
        boolean[] recalled = {false};
        test.runAtEveryTick(() -> {
            var crew = a.loadedPorters(world);
            int planks =
                    count(depotA, Items.OAK_PLANKS) + count(depotB, Items.OAK_PLANKS) + carried(crew, Items.OAK_PLANKS);
            test.assertTrue(planks == 12, "Recalling never loses or doubles cargo");
            if (!recalled[0]
                    && crew.size() == 1
                    && crew.getFirst().hasCargo()
                    && !crew.getFirst().porter().atHome()
                    && crew.getFirst().squaredDistanceTo(a.door().toCenterPos()) > 1.2) {
                recalled[0] = a.recall();
                test.assertTrue(recalled[0], "A Cogling on its way out can be recalled");
                a.togglePaused();
            }
            test.assertTrue(count(depotB, Items.OAK_PLANKS) == 0, "A recalled load never reaches depot B");
            if (recalled[0]
                    && count(depotA, Items.OAK_PLANKS) == 12
                    && crew.getFirst().porter().atHome()
                    && !crew.getFirst().hasCargo()
                    && a.status() == CarrierHutBlockEntity.Status.PAUSED) test.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "carrier_hut_rules", skyAccess = true)
    public void hutsRefuseBadLinksAndSendAnyNeverBringsAnythingBack(TestContext test) {
        var world = test.getWorld();
        arena(test);
        depot(test, 1, 1);
        depot(test, 6, 1);
        var a = hut(test, 1, 2, Direction.SOUTH);
        var b = hut(test, 6, 2, Direction.SOUTH);
        var loose = hut(test, 4, 5, Direction.NORTH);
        test.assertTrue(a.linkProblem(a) != null, "A hut cannot link to itself");
        test.assertTrue(
                a.linkProblem(loose) != null
                        && a.linkProblem(loose).contains("no chest, fishery, landing, depot or storage"),
                "A hut with nothing behind it cannot receive");
        test.assertTrue(loose.storage() == null, "An unattached hut serves nothing");
        test.assertTrue(
                CarrierHutBlockEntity.inRange(BlockPos.ORIGIN, new BlockPos(32, 16, 0)), "32 blocks is in range");
        test.assertFalse(
                CarrierHutBlockEntity.inRange(BlockPos.ORIGIN, new BlockPos(23, 0, 23)), "A long diagonal is not");
        test.assertFalse(CarrierHutBlockEntity.inRange(BlockPos.ORIGIN, new BlockPos(0, 17, 0)), "Nor is a tall climb");
        // With Send taking anything, Bring back would carry the same goods straight back: it stays idle.
        a.setReturnFilter(CargoFilter.of(new ItemStack(Items.COBBLESTONE)));
        test.assertTrue(a.cargoFilter().any(), "Send takes any cargo by default");
        test.assertFalse(a.wantsBack(new ItemStack(Items.COBBLESTONE)), "Send Any means nothing comes back");
        // Blocking B's doorway stops a footpath from being planned, and the message names the hut.
        set(test, 6, 2, 3, Blocks.STONE.getDefaultState());
        String blocked = a.link(world, b);
        test.assertTrue(blocked != null && blocked.contains("doorway is blocked"), "A blocked doorway refuses a link");
        test.assertTrue(a.destination() == null, "A refused link leaves the hut unlinked");
        test.complete();
    }

    private static Inventory chestHalf(TestContext test, int x, int z, ChestType type) {
        set(
                test,
                x,
                2,
                z,
                Blocks.CHEST
                        .getDefaultState()
                        .with(ChestBlock.FACING, Direction.SOUTH)
                        .with(ChestBlock.CHEST_TYPE, type));
        return (Inventory) test.getWorld().getBlockEntity(test.getAbsolutePos(new BlockPos(x, 2, z)));
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "carrier_hut_chest_landing",
            skyAccess = true,
            tickLimit = 2000)
    public void aDoubleChestAndADeliveryLandingTradeBreadForStoneOnFoot(TestContext test) {
        var world = test.getWorld();
        arena(test);
        // A double chest facing south: its right half at x 1, its left half at x 2.
        var right = chestHalf(test, 1, 1, ChestType.RIGHT);
        var left = chestHalf(test, 2, 1, ChestType.LEFT);
        // A waterlogged Delivery Landing at the far end, boxed in so its water cannot spread, with its Cargo Store.
        BlockPos landingPos = test.getAbsolutePos(new BlockPos(6, 2, 1));
        world.setBlockState(
                landingPos,
                RiverDeliveryContent.LANDING
                        .getDefaultState()
                        .with(RiverDeliveryLandingBlock.FACING, Direction.EAST)
                        .with(RiverDeliveryLandingBlock.WATERLOGGED, true),
                FLAGS);
        var landing = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(landingPos);
        set(
                test,
                5,
                2,
                1,
                DeliveryUpgrades.STORAGE.getDefaultState().with(DeliveryUpgradeBlock.FACING, Direction.EAST));
        var a = hut(test, 1, 2, Direction.SOUTH);
        var twin = hut(test, 2, 2, Direction.SOUTH);
        var b = hut(test, 6, 2, Direction.SOUTH);
        var store = hut(test, 5, 2, Direction.SOUTH);
        test.assertTrue(
                a.storage() != null
                        && a.storage().kind() == CarrierStorage.Kind.CHEST
                        && a.storage().inventory().size() == 54,
                "A hut against a double chest uses the whole double chest");
        test.assertTrue(
                twin.storage() != null
                        && twin.storage().pos().equals(a.storage().pos()),
                "Both halves of a double chest are one store");
        String same = a.linkProblem(twin);
        test.assertTrue(
                same != null && same.contains("same storage"),
                "Two huts on one double chest cannot carry to each other");
        test.assertTrue(
                b.storage() != null && b.storage().kind() == CarrierStorage.Kind.LANDING,
                "A hut beside a Delivery Landing serves the landing");
        test.assertTrue(
                store.storage() != null && store.storage().kind() == CarrierStorage.Kind.LANDING_STORE,
                "A hut beside a landing's Cargo Store serves that store");
        test.assertTrue(
                world.getFluidState(test.getAbsolutePos(new BlockPos(6, 2, 3))).isEmpty(),
                "The landing's water stays put, so B's doorway is dry");
        test.assertTrue(a.link(world, b) == null, "A chest hut links to a landing hut");
        a.setFilter(CargoFilter.of(new ItemStack(Items.BREAD)));
        a.setReturnFilter(CargoFilter.of(new ItemStack(Items.COBBLESTONE)));
        right.setStack(0, new ItemStack(Items.BREAD, 12));
        left.setStack(3, new ItemStack(Items.BREAD, 8));
        landing.setStack(0, new ItemStack(Items.COBBLESTONE, 5));
        var hiring = hirer(test, a, 2);
        test.assertTrue(
                a.installCrew(hiring, Hand.MAIN_HAND) && a.installCrew(hiring, Hand.MAIN_HAND),
                "The chest hut hires two Coglings");
        test.runAtEveryTick(() -> {
            var crew = a.loadedPorters(world);
            int bread = count(right, Items.BREAD)
                    + count(left, Items.BREAD)
                    + count(landing, Items.BREAD)
                    + carried(crew, Items.BREAD);
            int stone = count(right, Items.COBBLESTONE)
                    + count(left, Items.COBBLESTONE)
                    + count(landing, Items.COBBLESTONE)
                    + carried(crew, Items.COBBLESTONE);
            test.assertTrue(bread == 20, "Every loaf is in the chest, the landing or a Cogling's basket");
            test.assertTrue(stone == 5, "Every cobblestone is in the landing, the chest or on a Cogling's head");
            if (count(landing, Items.BREAD) == 20
                    && count(right, Items.COBBLESTONE) + count(left, Items.COBBLESTONE) == 5
                    && crew.size() == 2
                    && crew.stream().allMatch(w -> w.porter().atHome() && !w.hasCargo())
                    && a.status() == CarrierHutBlockEntity.Status.WAITING) test.complete();
        });
    }

    private static ServerPlayerEntity hubPlayer(TestContext test, TransportHubBlockEntity hub) {
        var player = test.createMockCreativeServerPlayerInWorld();
        ServerNetworkingImpl.getAddon(player.networkHandler)
                .handle(new RegistrationPayload(
                        RegistrationPayload.REGISTER, List.of(dev.riversandroots.network.TransportHubPayload.ID.id())));
        player.refreshPositionAndAngles(
                hub.getPos().getX() + .5, hub.getPos().getY() + 1, hub.getPos().getZ() + .5, 0, 0);
        return player;
    }

    private static TransportActionPayload hutCommand(
            UUID session,
            TransportHubBlockEntity hub,
            int action,
            CarrierHutBlockEntity source,
            CarrierHutBlockEntity target,
            int slot,
            int sample) {
        return new TransportActionPayload(
                session,
                hub.getPos(),
                action,
                source.getPos(),
                source.generationId(),
                target.getPos(),
                target.generationId(),
                TransportActionPayload.NONE,
                slot,
                sample);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "carrier_hut_hub", skyAccess = true)
    public void theTransportHubLinksHutsAndEditsTheSameFiltersAsTheHutMenu(TestContext test) {
        var world = test.getWorld();
        arena(test);
        depot(test, 1, 1);
        depot(test, 6, 1);
        var a = hut(test, 1, 2, Direction.SOUTH);
        var b = hut(test, 6, 2, Direction.SOUTH);
        BlockPos hubPos = test.getAbsolutePos(new BlockPos(4, 2, 6));
        world.setBlockState(hubPos, RiverDeliveryContent.HUB.getDefaultState(), FLAGS);
        var hub = (TransportHubBlockEntity) world.getBlockEntity(hubPos);
        var player = hubPlayer(test, hub);
        UUID session = TransportHubManager.open(player, hubPos);
        test.assertTrue(session != null, "A hub session opens beside the chart desk");
        var view = TransportHubManager.snapshot(session, 1, hub, false, false, "").landings().stream()
                .filter(l -> l.pos().equals(a.getPos()))
                .findFirst();
        test.assertTrue(
                view.isPresent()
                        && view.get().kind() == dev.riversandroots.network.TransportHubPayload.LandingView.WALK,
                "The hub lists the hut as a footpath stop");
        test.assertTrue(
                TransportHubManager.handleAction(
                        player, hutCommand(session, hub, TransportActionPayload.LINK, a, b, -1, 0)),
                "The hub links two huts");
        test.assertTrue(a.destinationMatches(b) && a.path().size() >= 2, "The hut itself now holds the footpath");
        player.getInventory().setStack(3, new ItemStack(Items.OAK_LOG, 7));
        player.getInventory().setStack(4, new ItemStack(Items.COBBLESTONE, 2));
        // The hub accepts one command every eight ticks, so each edit below is its own step.
        test.runAtTick(
                10,
                () -> test.assertTrue(
                        TransportHubManager.handleAction(
                                player, hutCommand(session, hub, TransportActionPayload.SAMPLE, a, b, 3, 0)),
                        "The hub sets a Send sample"));
        test.runAtTick(20, () -> {
            test.assertTrue(
                    TransportHubManager.handleAction(
                            player,
                            hutCommand(session, hub, TransportActionPayload.SAMPLE, a, b, 4, CargoFilter.SLOTS)),
                    "The hub sets a Bring back sample");
            test.assertTrue(
                    a.cargoFilter().matches(new ItemStack(Items.OAK_LOG))
                            && !a.cargoFilter().matches(new ItemStack(Items.DIRT))
                            && a.returnCargoFilter().matches(new ItemStack(Items.COBBLESTONE)),
                    "The hub edited the hut's own filters");
            test.assertTrue(
                    player.getInventory().getStack(3).getCount() == 7, "Setting a sample never consumes the item");
            // The menu at the hut reads those same filters through its ghost slots.
            var menu = new CarrierHutScreenHandler(1, player.getInventory(), a);
            test.assertTrue(
                    menu.getSlot(CarrierHutScreenHandler.SEND_SLOT).getStack().isOf(Items.OAK_LOG)
                            && menu.getSlot(CarrierHutScreenHandler.BACK_SLOT)
                                    .getStack()
                                    .isOf(Items.COBBLESTONE),
                    "The hut's menu shows the samples the hub set");
            var after = TransportHubManager.snapshot(session, 2, hub, false, false, "").landings().stream()
                    .filter(l -> l.pos().equals(a.getPos()))
                    .findFirst()
                    .orElseThrow();
            test.assertTrue(
                    after.hasDestination()
                            && after.destination().equals(b.getPos())
                            && after.route().equals(a.path())
                            && after.sendSamples().getFirst().isOf(Items.OAK_LOG),
                    "The hub's view of the hut follows the hut");
        });
        test.runAtTick(30, () -> {
            test.assertTrue(
                    TransportHubManager.handleAction(
                            player, hutCommand(session, hub, TransportActionPayload.SAMPLE, a, b, -1, 0)),
                    "The hub clears a sample");
            test.assertTrue(a.cargoFilter().any(), "Clearing the only Send sample makes Send take anything");
        });
        test.runAtTick(40, () -> {
            test.assertTrue(
                    TransportHubManager.handleAction(
                            player, hutCommand(session, hub, TransportActionPayload.CLEAR, a, b, -1, 0)),
                    "The hub clears the link");
            test.assertTrue(a.destination() == null, "The hut is unlinked");
            // A sample can only come from the 36 inventory slots: slot 36 is refused when the command is decoded.
            var buffer = new RegistryByteBuf(Unpooled.buffer(), world.getRegistryManager());
            TransportActionPayload.CODEC.encode(
                    buffer, hutCommand(session, hub, TransportActionPayload.SAMPLE, a, b, 36, 0));
            boolean refused = false;
            try {
                TransportActionPayload.CODEC.decode(buffer);
            } catch (IllegalArgumentException expected) {
                refused = true;
            } finally {
                buffer.release();
            }
            test.assertTrue(refused, "A sample from outside the player's inventory is refused");
            player.networkHandler.disconnect(Text.literal("Carrier's Hut hub fixture complete"));
            test.complete();
        });
    }
}
