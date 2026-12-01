package dev.riversandroots.fishery;

import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.network.TransportActionPayload;
import dev.riversandroots.network.TransportHubPayload;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Ordinary placement and menus, genuine scanning, actual parcel custody and actionable recovery. */
public final class DeliveryLoadingRecoveryGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private record Fixture(
            RiverDeliveryLandingBlockEntity source,
            RiverDeliveryLandingBlockEntity target,
            TransportHubBlockEntity hub,
            PlayerEntity builder) {}

    private static Fixture fixture(TestContext test) {
        var world = test.getWorld();
        for (int x = 5; x <= 40; x++)
            for (int z = 13; z <= 29; z++) {
                for (int y = 3; y <= 5; y++)
                    world.setBlockState(
                            test.getAbsolutePos(new BlockPos(x, y, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 6; y <= 10; y++)
                    world.setBlockState(
                            test.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
        for (int x = 8; x <= 37; x++)
            for (int z = 18; z <= 24; z++) {
                BlockPos p = test.getAbsolutePos(new BlockPos(x, 5, z));
                world.setBlockState(p.down(), Blocks.GRAVEL.getDefaultState(), FLAGS);
                world.setBlockState(p, Blocks.WATER.getDefaultState(), FLAGS);
            }
        var builder = test.createMockPlayer(GameMode.SURVIVAL);
        var source = placeLanding(test, builder, test.getAbsolutePos(new BlockPos(10, 5, 17)), Direction.SOUTH);
        var target = placeLanding(test, builder, test.getAbsolutePos(new BlockPos(34, 5, 25)), Direction.NORTH);
        BlockPos hubPos = test.getAbsolutePos(new BlockPos(20, 6, 14));
        placeBlock(test, builder, hubPos, new ItemStack(RiverDeliveryContent.HUB), Direction.SOUTH);
        var hub = (TransportHubBlockEntity) world.getBlockEntity(hubPos);
        test.assertTrue(hub != null, "The crafted hub is placed through its real block item");
        return new Fixture(source, target, hub, builder);
    }

    private static void placeBlock(
            TestContext test, PlayerEntity builder, BlockPos pos, ItemStack stack, Direction toward) {
        builder.refreshPositionAndAngles(
                pos.getX() + .5 - toward.getOffsetX() * 2,
                pos.getY() + 1,
                pos.getZ() + .5 - toward.getOffsetZ() * 2,
                toward.asRotation(),
                25);
        builder.setStackInHand(Hand.MAIN_HAND, stack);
        var hit = new BlockHitResult(Vec3d.of(pos).add(.5, 0, .5), Direction.UP, pos.down(), false);
        var result = stack.getItem().useOnBlock(new ItemUsageContext(builder, Hand.MAIN_HAND, hit));
        test.assertTrue(
                result.isAccepted() && stack.isEmpty(),
                "Ordinary survival block placement consumes the crafted block at " + pos);
    }

    private static RiverDeliveryLandingBlockEntity placeLanding(
            TestContext test, PlayerEntity builder, BlockPos pos, Direction river) {
        test.getWorld().setBlockState(pos, Blocks.WATER.getDefaultState(), FLAGS);
        placeBlock(test, builder, pos, new ItemStack(RiverDeliveryContent.LANDING), river);
        var landing = RiverDeliveryLandingBlockEntity.loaded(test.getWorld(), pos);
        test.assertTrue(
                landing != null
                        && landing.launchFacing() == river
                        && FisheryManager.navigableSurface(test.getWorld(), landing.launchWater()),
                "Standing on the bank and looking at the river places the functional berth toward the water");
        return landing;
    }

    private static void hire(TestContext test, PlayerEntity builder, RiverDeliveryLandingBlockEntity landing) {
        builder.setPosition(landing.getPos().toCenterPos().add(0, 1, -2));
        var item = new ItemStack(FisheryContent.CREW_ITEM);
        builder.setStackInHand(Hand.MAIN_HAND, item);
        var hit = new BlockHitResult(landing.getPos().toCenterPos(), Direction.UP, landing.getPos(), false);
        var result = FisheryContent.CREW_ITEM.useOnBlock(new ItemUsageContext(builder, Hand.MAIN_HAND, hit));
        test.assertTrue(
                result.isAccepted() && item.isEmpty() && landing.loadedWorker() != null,
                "A real River Crew item hires this landing's worker");
    }

    private static FisherySkiffEntity launch(TestContext test, PlayerEntity builder, BlockPos water) {
        builder.refreshPositionAndAngles(water.getX() + .5, water.getY() + 2.4, water.getZ() + .5, 0, 90);
        var item = new ItemStack(FisheryContent.TRANSPORT_SKIFF_ITEM);
        builder.setStackInHand(Hand.MAIN_HAND, item);
        var result = FisheryContent.TRANSPORT_SKIFF_ITEM.use(test.getWorld(), builder, Hand.MAIN_HAND);
        var found = test.getWorld()
                .getEntitiesByClass(
                        FisherySkiffEntity.class, new Box(water).expand(.5), e -> e.isAlive() && e.ownerPos() == null);
        test.assertTrue(
                result.getResult().isAccepted() && item.isEmpty() && found.size() == 1,
                "The actual hull item raycasts onto water and places one transport skiff");
        var boat = found.getFirst();
        var crew = new ItemStack(FisheryContent.CREW_ITEM);
        builder.setStackInHand(Hand.MAIN_HAND, crew);
        boat.interactMob(builder, Hand.MAIN_HAND);
        test.assertTrue(
                crew.isEmpty() && boat.hasCrew(), "The boat receives its separately crafted crew through interaction");
        return boat;
    }

    private static void deposit(
            TestContext test, PlayerEntity builder, RiverDeliveryLandingBlockEntity landing, int amount) {
        builder.setPosition(landing.getPos().toCenterPos().add(0, 1, -2));
        builder.getInventory().setStack(9, new ItemStack(Items.OAK_LOG, amount));
        var menu = new RiverDeliveryScreenHandler(71, builder.getInventory(), landing);
        builder.currentScreenHandler = menu;
        menu.quickMove(builder, 27);
        builder.currentScreenHandler = builder.playerScreenHandler;
        menu.onClosed(builder);
        test.assertTrue(
                count(landing) == amount && builder.getInventory().getStack(9).isEmpty(),
                "Actual shift-click menu insertion moves the player's logs into source storage");
    }

    private static int count(Inventory inventory) {
        int result = 0;
        for (int i = 0; i < inventory.size(); i++)
            if (inventory.getStack(i).isOf(Items.OAK_LOG))
                result += inventory.getStack(i).getCount();
        return result;
    }

    private static int carried(FisheryDockhandEntity worker) {
        return worker != null && worker.carriedStack().isOf(Items.OAK_LOG)
                ? worker.carriedStack().getCount()
                : 0;
    }

    private static int total(Fixture f, FisherySkiffEntity boat) {
        return count(f.source)
                + count(f.target)
                + count(boat)
                + carried(f.source.loadedWorker())
                + carried(f.target.loadedWorker());
    }

    private static void tick(TestContext test, RiverDeliveryLandingBlockEntity landing) {
        RiverDeliveryLandingBlockEntity.tick(test.getWorld(), landing.getPos(), landing.getCachedState(), landing);
    }

    private static void status(
            TestContext test,
            RiverDeliveryLandingBlockEntity landing,
            RiverDeliveryLandingBlockEntity.Status expected) {
        tick(test, landing);
        test.assertTrue(
                landing.status() == expected,
                "Expected actionable readiness " + expected + ", got " + landing.status());
    }

    private static TransportActionPayload command(UUID session, Fixture f, int action, UUID boat) {
        return new TransportActionPayload(
                session,
                f.hub.getPos(),
                action,
                f.source.getPos(),
                f.source.generationId(),
                f.target.getPos(),
                f.target.generationId(),
                boat,
                -1);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_normal_placement_pipeline",
            skyAccess = true,
            tickLimit = 2600)
    public void ordinaryBankPlacementHubCommandsAndCargoMenuLoadTheRealBoatThenRecoverFromABlockedWorker(
            TestContext test) {
        Fixture f = fixture(test);
        hire(test, f.builder, f.source);
        hire(test, f.builder, f.target);
        var boat = launch(test, f.builder, f.source.launchWater().south(2));
        deposit(test, f.builder, f.source, 16);
        UUID identity = boat.getUuid();
        String crew = boat.getCrewNickname();
        ServerPlayerEntity planner = test.createMockCreativeServerPlayerInWorld();
        planner.refreshPositionAndAngles(
                f.hub.getPos().getX() + .5,
                f.hub.getPos().getY() + 1,
                f.hub.getPos().getZ() + .5,
                0,
                0);
        ServerNetworkingImpl.getAddon(planner.networkHandler)
                .handle(new RegistrationPayload(RegistrationPayload.REGISTER, List.of(TransportHubPayload.ID.id())));
        UUID session = TransportHubManager.open(planner, f.hub.getPos());
        test.assertTrue(
                session != null
                        && TransportHubManager.handleAction(
                                planner, command(session, f, TransportActionPayload.LINK, identity)),
                "A real hub session links the normally placed source and receiver");
        test.runAtTick(12, () -> {
            test.assertTrue(
                    TransportHubManager.handleAction(
                            planner, command(session, f, TransportActionPayload.ASSIGN, identity)),
                    "The actual hub command assigns the normally placed and crewed hull");
            TransportHubManager.handleAction(planner, command(session, f, TransportActionPayload.CLOSE, identity));
            planner.networkHandler.disconnect(Text.literal("Normal placement setup complete"));
        });
        boolean[] observed = new boolean[6];
        long[] blockedAt = {-1};
        Vec3d[] previous = {boat.getPos()};
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    total(f, boat) == 16,
                    "All sixteen logs retain one real inventory custodian throughout loading, waiting and delivery");
            test.assertTrue(
                    boat.getUuid().equals(identity) && boat.getCrewNickname().equals(crew),
                    "Recovery preserves the actual boat and crew");
            test.assertTrue(
                    boat.getPos().distanceTo(previous[0])
                            < FisherySkiffEntity.DELIVERY_CRUISE_STEP * boat.transportSpeedMultiplier() + .01,
                    "The craft approaches and travels at ordinary physical speed");
            previous[0] = boat.getPos();
            var worker = f.source.loadedWorker();
            if (worker != null && worker.hasCargo() && !observed[0]) {
                observed[0] = true;
                test.getWorld().setBlockState(f.source.getPos().up(), Blocks.GLASS.getDefaultState(), FLAGS);
            }
            if (observed[0]
                    && !observed[1]
                    && f.source.status() == RiverDeliveryLandingBlockEntity.Status.WORKER_PATH_BLOCKED) {
                observed[1] = true;
                blockedAt[0] = test.getTick();
                test.assertTrue(
                        carried(worker) == 16 && boat.isEmpty(),
                        "A blocked loader reports the obstacle while retaining every item in its hands");
            }
            if (observed[1] && !observed[2] && test.getTick() - blockedAt[0] >= 20) {
                observed[2] = true;
                test.getWorld().setBlockState(f.source.getPos().up(), Blocks.AIR.getDefaultState(), FLAGS);
            }
            if (worker != null && worker.socialType() == FisherySocialState.HANDOFF && worker.handoverGiving()) {
                if (!worker.handoverTransferred()) {
                    observed[3] = true;
                    test.assertTrue(
                            carried(worker) == 16 && boat.isEmpty(),
                            "Before hand contact the parcel belongs to the visible loading worker");
                } else {
                    observed[4] = true;
                    test.assertTrue(
                            carried(worker) == 0 && count(boat) == 16,
                            "The physical loading contact inserts the real parcel into the skiff inventory");
                }
            }
            if (f.source.phaseName().equals("OUTBOUND") && count(boat) == 16) observed[5] = true;
            if (count(f.target) == 16) {
                for (boolean check : observed)
                    test.assertTrue(
                            check,
                            "Ordinary setup, obstruction feedback/recovery, hand contact and actual outbound cargo were all observed");
                test.assertTrue(
                        f.hub.section() != null && !f.source.route().isEmpty(),
                        "Delivery used the hub's real live scan without any survey-table or route injection");
                test.complete();
            }
        });
        test.runAtTick(
                2500,
                () -> test.assertTrue(
                        false,
                        "Normally placed transport must load and deliver: " + f.source.status() + " / "
                                + f.source.phaseName() + " / " + f.hub.notice()));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_readiness_diagnostics",
            skyAccess = true)
    public void loadingExplainsMissingWorkersFiltersFullStorageAndBothAssignedAndLooseReceivingHullObstructions(
            TestContext test) {
        Fixture f = fixture(test);
        var boat = launch(test, f.builder, f.source.launchWater());
        test.assertTrue(
                f.source.configureDestination(f.target) && f.source.assignSkiff(boat),
                "The setup has a real linked and crewed transport boat");
        deposit(test, f.builder, f.source, 16);
        status(test, f.source, RiverDeliveryLandingBlockEntity.Status.SOURCE_NO_CREW);
        hire(test, f.builder, f.source);
        status(test, f.source, RiverDeliveryLandingBlockEntity.Status.DESTINATION_NO_CREW);
        hire(test, f.builder, f.target);
        f.source.setFilter(new ItemStack(Items.DIAMOND));
        status(test, f.source, RiverDeliveryLandingBlockEntity.Status.NO_MATCHING_CARGO);
        f.source.setFilter(ItemStack.EMPTY);
        for (int i = 0; i < f.target.size(); i++) f.target.setStack(i, new ItemStack(Items.STONE, 64));
        status(test, f.source, RiverDeliveryLandingBlockEntity.Status.DESTINATION_FULL);
        f.target.removeStack(0);
        var parked = launch(test, f.builder, f.target.launchWater());
        test.assertTrue(
                f.target.assignSkiff(parked), "A second assigned boat physically occupies the receiver's sole berth");
        status(test, f.source, RiverDeliveryLandingBlockEntity.Status.DESTINATION_NO_BERTH);
        tick(test, f.target);
        test.assertTrue(f.target.clearRoute(), "The receiving boat is safely released at its actual berth");
        status(test, f.source, RiverDeliveryLandingBlockEntity.Status.DESTINATION_NO_BERTH);
        test.assertTrue(
                count(f.source) == 16
                        && boat.isEmpty()
                        && !f.source.loadedWorker().hasCargo(),
                "Every blocked setup retains cargo in source storage, including an unassigned hull still occupying arrival water");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_safe_orientation_repair",
            skyAccess = true)
    public void turningAnExistingBareLandingPreservesCargoNameWorkerAndGenerationButRejectsActiveAttachmentsAndBoats(
            TestContext test) {
        Fixture f = fixture(test);
        hire(test, f.builder, f.source);
        deposit(test, f.builder, f.source, 23);
        f.source.setLandingName("Willow Landing");
        var world = test.getWorld();
        UUID generation = f.source.generationId(),
                worker = f.source.loadedWorker().getUuid();
        Vec3d workerPos = f.source.loadedWorker().getPos();
        world.setBlockState(
                f.source.getPos(),
                f.source.getCachedState().with(RiverDeliveryLandingBlock.FACING, Direction.NORTH),
                FLAGS);
        f.source.invalidateLayout();
        test.assertTrue(
                f.source.canRotateLanding() && f.source.rotateTowardWater(),
                "An idle backwards landing can turn toward the actual open river");
        test.assertTrue(
                f.source.launchFacing() == Direction.SOUTH
                        && f.source.generationId().equals(generation)
                        && count(f.source) == 23
                        && f.source.getDisplayName().getString().equals("Willow Landing")
                        && f.source.loadedWorker().getUuid().equals(worker)
                        && f.source.loadedWorker().getPos().equals(workerPos),
                "Turning keeps the same named block, inventory and idle worker; no decommission or teleport occurs");
        world.setBlockState(f.source.getPos().north(), Blocks.WATER.getDefaultState(), FLAGS);
        world.setBlockState(
                f.source.getPos().up(),
                DeliveryUpgrades.RANGE.getDefaultState().with(DeliveryUpgradeBlock.FACING, Direction.SOUTH),
                FLAGS);
        f.source.invalidateLayout();
        test.assertFalse(
                f.source.rotateTowardWater(),
                "Connected roof and other physical upgrades must be removed before turning");
        test.assertTrue(
                f.source.rotationBlocker().contains("upgrades"),
                "The rotation refusal names the attached upgrade blocker");
        world.setBlockState(f.source.getPos().up(), Blocks.AIR.getDefaultState(), FLAGS);
        f.source.invalidateLayout();
        ItemStack held = f.source.removeStack(0, 2);
        f.source.loadedWorker().setDeliveryCargo(held);
        test.assertFalse(f.source.rotateTowardWater(), "A worker holding a real parcel prevents turning the deck");
        f.source.insertCargo(f.source.loadedWorker().carriedStack());
        f.source.loadedWorker().setDeliveryCargo(ItemStack.EMPTY);
        var boat = launch(test, f.builder, f.source.launchWater());
        test.assertTrue(f.source.assignSkiff(boat), "The original berth can accept a supplied hull");
        test.assertFalse(
                f.source.rotateTowardWater(),
                "Assigned boats prevent turning a berth out from under its saved journey");
        tick(test, f.source);
        test.assertTrue(f.source.clearRoute(), "The empty moored hull can be explicitly released");
        boat.discard();
        hire(test, f.builder, f.target);
        var incoming = launch(test, f.builder, f.target.launchWater());
        f.target.setStack(0, new ItemStack(Items.OAK_LOG));
        test.assertTrue(
                f.target.configureDestination(f.source) && f.target.assignSkiff(incoming),
                "The other landing can request this empty receiving deck");
        f.hub.requestSurvey(false);
        for (int i = 0; i < 4000 && f.hub.scanning(); i++) f.hub.stepPlanning(128);
        test.assertTrue(f.hub.section() != null, "A genuine hub survey supports the incoming reservation");
        f.target.bindTransportHub(f.hub.getPos(), f.hub.generationId());
        tick(test, f.target);
        test.assertFalse(f.source.rotateTowardWater(), "A real incoming reservation also prevents orientation changes");
        test.assertTrue(
                f.source.rotationBlocker().contains("incoming")
                        && count(f.source) == 23
                        && f.source.generationId().equals(generation),
                "Incoming work is explained and retained inventory/identity stay intact");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_partial_table_evidence",
            skyAccess = true,
            tickLimit = 2400)
    public void aCapacityLimitedTableSnapshotStillAllowsACompleteLocallyVerifiedCargoRoute(TestContext test) {
        Fixture f = fixture(test);
        var world = test.getWorld();
        world.setBlockState(f.hub.getPos(), RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), FLAGS);
        var table = (RiverSurveyTableBlockEntity) world.getBlockEntity(f.hub.getPos());
        var scanner = new ConnectedRiverScanner(world, table.getPos(), null, 50);
        for (int i = 0; i < 4000 && !scanner.isDone(); i++) scanner.step(128);
        test.assertTrue(scanner.isDone(), "The fixture is measured by the real connected-river scanner");
        var measured = scanner.result();
        // Preserve the measured cells exactly, exercising the saved partial-survey flag independently of scan size.
        table.accept(
                new RiverSection(
                        measured.seed(),
                        measured.water(),
                        measured.banks(),
                        measured.limited(),
                        measured.unloadedEdges(),
                        measured.surveyedAt(),
                        true,
                        measured.retainedWaterCells(),
                        measured.retainedBankCells(),
                        measured.missingColumns(),
                        measured.missingTargetPositions()),
                50);
        test.assertTrue(
                table.section().capacityLimited(),
                "The existing survey explicitly reports partial ecological coverage");
        hire(test, f.builder, f.source);
        hire(test, f.builder, f.target);
        var boat = launch(test, f.builder, f.source.launchWater());
        deposit(test, f.builder, f.source, 16);
        test.assertTrue(
                f.source.configureDestination(f.target) && f.source.assignSkiff(boat),
                "A previously configured local table route retains its supplied crew and hull");
        test.runAtEveryTick(() -> {
            test.assertTrue(total(f, boat) == 16, "Partial survey status never bypasses real inventory custody");
            if (count(f.target) == 16) {
                test.assertTrue(
                        !f.source.route().isEmpty() && table.section().capacityLimited(),
                        "A complete locally checked route delivers despite the unrelated ecological capacity flag");
                test.complete();
            }
        });
        test.runAtTick(
                2300,
                () -> test.assertTrue(
                        false,
                        "A locally complete partial-survey route should deliver: " + f.source.status() + " / "
                                + f.source.phaseName()));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_partial_parcel",
            skyAccess = true,
            tickLimit = 3000)
    public void aReceiverWithFourFreeSpacesGetsAFourItemParcelWhileTheRemainderStaysAtSource(TestContext test) {
        Fixture f = fixture(test);
        hire(test, f.builder, f.source);
        hire(test, f.builder, f.target);
        var boat = launch(test, f.builder, f.source.launchWater());
        deposit(test, f.builder, f.source, 16);
        f.target.setStack(0, new ItemStack(Items.OAK_LOG, 60));
        for (int i = 1; i < f.target.size(); i++) f.target.setStack(i, new ItemStack(Items.STONE, 64));
        test.assertTrue(
                f.target.capacityFor(new ItemStack(Items.OAK_LOG)) == 4,
                "The receiving inventory has exactly four compatible spaces");
        test.assertTrue(
                f.source.configureDestination(f.target) && f.source.assignSkiff(boat),
                "The supplied hull is assigned to the physical destination");
        f.source.bindTransportHub(f.hub.getPos(), f.hub.generationId());
        f.hub.requestSurvey(false);
        boolean[] seen = new boolean[3];
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    total(f, boat) == 76,
                    "The original sixty receiver logs and sixteen source logs are conserved through both handovers and return");
            int sender = carried(f.source.loadedWorker()),
                    aboard = count(boat),
                    receiver = carried(f.target.loadedWorker());
            test.assertTrue(
                    sender <= 4 && aboard <= 4 && receiver <= 4,
                    "Only the four items that fit are carried; the source remainder never leaves storage");
            if (sender == 4) {
                seen[0] = true;
                test.assertTrue(
                        count(f.source) == 12, "Pickup removes exactly four logs and leaves twelve in the source");
            }
            if (aboard == 4) seen[1] = true;
            if (receiver == 4) seen[2] = true;
            if (count(f.target) == 64
                    && f.source.phaseName().equals("HOME")
                    && f.source.status() == RiverDeliveryLandingBlockEntity.Status.DESTINATION_FULL) {
                for (boolean check : seen)
                    test.assertTrue(
                            check,
                            "The smaller parcel was observed in source worker, real skiff inventory and receiving worker");
                test.assertTrue(
                        count(f.source) == 12
                                && boat.isEmpty()
                                && sender == 0
                                && receiver == 0
                                && f.source.completedDeliveries() == 1,
                        "The empty boat returns and waits only once the receiver is actually full, with all remaining cargo at its source");
                test.complete();
            }
        });
        test.runAtTick(
                2900,
                () -> test.assertTrue(
                        false,
                        "Available destination capacity must permit a smaller real delivery: " + f.source.status()
                                + " / " + f.source.phaseName()));
    }
}
