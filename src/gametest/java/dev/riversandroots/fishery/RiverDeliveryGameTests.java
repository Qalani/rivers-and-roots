package dev.riversandroots.fishery;

import java.lang.reflect.Constructor;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.ArrayPropertyDelegate;
import net.minecraft.screen.PropertyDelegate;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Real surveyed water, moving actors and stack ownership at both visible hand contacts. */
public final class RiverDeliveryGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private record Fixture(
            RiverDeliveryLandingBlockEntity source,
            RiverDeliveryLandingBlockEntity target,
            FisherySkiffEntity boat,
            FisheryDockhandEntity sender,
            FisheryDockhandEntity receiver,
            PlayerEntity player) {}

    private static Fixture fixture(TestContext test) {
        var river = SustainableFisheryGameTests.river(test, 1, false);
        var world = test.getWorld();
        BlockPos sourcePos = test.getAbsolutePos(new BlockPos(12, 5, 17)),
                targetPos = test.getAbsolutePos(new BlockPos(36, 5, 23));
        for (BlockPos p : new BlockPos[] {sourcePos, targetPos})
            for (int y = 1; y <= 4; y++) world.setBlockState(p.up(y), Blocks.AIR.getDefaultState(), FLAGS);
        world.setBlockState(
                sourcePos,
                RiverDeliveryContent.LANDING
                        .getDefaultState()
                        .with(RiverDeliveryLandingBlock.FACING, Direction.SOUTH)
                        .with(RiverDeliveryLandingBlock.WATERLOGGED, true),
                FLAGS);
        world.setBlockState(
                targetPos,
                RiverDeliveryContent.LANDING
                        .getDefaultState()
                        .with(RiverDeliveryLandingBlock.FACING, Direction.NORTH)
                        .with(RiverDeliveryLandingBlock.WATERLOGGED, true),
                FLAGS);
        var source = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(sourcePos);
        var target = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(targetPos);
        var player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.CREW_ITEM, 2));
        player.setPosition(sourcePos.toCenterPos().add(0, 1, 0));
        test.assertTrue(
                source.installCrew(player, Hand.MAIN_HAND), "A crafted source worker is installed at the real landing");
        player.setPosition(targetPos.toCenterPos().add(0, 1, 0));
        test.assertTrue(
                target.installCrew(player, Hand.MAIN_HAND),
                "A second crafted worker receives cargo at the destination");
        test.assertTrue(player.getMainHandStack().isEmpty(), "Two workers cost two actual crew items");
        test.assertTrue(source.configureDestination(target), "The two distinct generation-bound landings link");
        var boat = FisheryTestProvisioning.placeTransportCrewed(test, source.launchWater(), source.launchFacing());
        test.assertTrue(
                source.assignSkiff(boat),
                "The separately crafted, crewed empty boat is explicitly assigned at the source");
        test.assertTrue(
                river.table().section() != null
                        && river.table().section().water().stream()
                                .anyMatch(c -> c.pos().equals(target.launchWater())),
                "A genuine terrain survey already includes the destination's open-water entrance");
        return new Fixture(source, target, boat, source.loadedWorker(), target.loadedWorker(), player);
    }

    private static int count(Inventory inventory, Item item) {
        int n = 0;
        for (int i = 0; i < inventory.size(); i++)
            if (inventory.getStack(i).isOf(item)) n += inventory.getStack(i).getCount();
        return n;
    }

    private static int carried(FisheryDockhandEntity worker, Item item) {
        return worker.carriedStack().isOf(item) ? worker.carriedStack().getCount() : 0;
    }

    private static int total(Fixture f, Item item) {
        return count(f.source, item)
                + count(f.target, item)
                + count(f.boat, item)
                + carried(f.sender, item)
                + carried(f.receiver, item);
    }

    private static void reload(FisherySkiffEntity boat) {
        NbtCompound tag = new NbtCompound();
        boat.writeCustomDataToNbt(tag);
        boat.readCustomDataFromNbt(tag);
    }

    private static void reload(FisheryDockhandEntity worker) {
        NbtCompound tag = new NbtCompound();
        worker.writeCustomDataToNbt(tag);
        worker.readCustomDataFromNbt(tag);
    }

    private static void reload(RiverDeliveryLandingBlockEntity landing) {
        landing.read(
                landing.createNbt(landing.getWorld().getRegistryManager()),
                landing.getWorld().getRegistryManager());
    }

    private static String trace(Fixture f) {
        return "phase=" + f.source.phaseName() + ", status=" + f.source.status() + ", ticks=" + f.source.travelTicks()
                + ", path=" + f.source.route().size()
                + ", boat=" + f.boat.getPos().subtract(Vec3d.of(f.source.getPos())) + ", sender=" + f.sender.activity()
                + "/" + f.sender.socialType() + "/" + f.sender.socialAge(1)
                + ", receiver=" + f.receiver.activity() + "/" + f.receiver.socialType() + "/" + f.receiver.socialAge(1);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_real_survey_roundtrip",
            skyAccess = true,
            tickLimit = 2600)
    public void surveyedRiverDeliveryHasTwoPhysicalContactsAndAnEmptyReturnWithoutChangingCargoOnReload(
            TestContext test) {
        Fixture f = fixture(test);
        f.source.setStack(0, new ItemStack(Items.OAK_LOG, 16));
        f.source.setStack(1, new ItemStack(Items.COD, 3));
        f.source.setFilter(new ItemStack(Items.OAK_LOG));
        boolean[] seen = new boolean[8];
        Vec3d[] previous = {f.boat.getPos()};
        String nickname = f.sender.getCrewNickname();
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    total(f, Items.OAK_LOG) == 16,
                    "The same sixteen logs are always in source, worker, boat or destination inventories: " + trace(f));
            test.assertTrue(
                    count(f.source, Items.COD) == 3, "The selected item filter leaves the source's cod untouched");
            test.assertTrue(
                    f.boat.getPos().distanceTo(previous[0])
                            < FisherySkiffEntity.DELIVERY_CRUISE_STEP * f.boat.transportSpeedMultiplier() + .01,
                    "A delivery hull travels locally, including after reload");
            previous[0] = f.boat.getPos();
            if (f.sender.socialType() == FisherySocialState.HANDOFF && f.sender.handoverGiving()) {
                if (f.sender.socialAge(1) < 36) {
                    seen[0] = true;
                    test.assertTrue(
                            carried(f.sender, Items.OAK_LOG) == 16 && count(f.boat, Items.OAK_LOG) == 0,
                            "Before loading hand contact the sender owns every log");
                }
                if (f.sender.handoverTransferred()) {
                    seen[1] = true;
                    test.assertTrue(
                            carried(f.sender, Items.OAK_LOG) == 0 && count(f.boat, Items.OAK_LOG) == 16,
                            "Loading contact transfers the real stack into the boat");
                }
                if (!seen[4] && f.sender.socialAge(1) >= 20 && f.sender.socialAge(1) < 36) {
                    seen[4] = true;
                    reload(f.source);
                    reload(f.sender);
                    reload(f.boat);
                }
            }
            // Mid-voyage: rowed taut, this 29-step route takes only about 200 ticks, so reload well before then.
            if (f.source.phaseName().equals("OUTBOUND") && f.source.travelTicks() > 80 && !seen[5]) {
                seen[5] = true;
                reload(f.source);
                reload(f.boat);
            }
            if (f.receiver.socialType() == FisherySocialState.HANDOFF && !f.receiver.handoverGiving()) {
                if (f.receiver.socialAge(1) < 36) {
                    seen[2] = true;
                    test.assertTrue(
                            count(f.boat, Items.OAK_LOG) == 16 && carried(f.receiver, Items.OAK_LOG) == 0,
                            "Before receiving contact all cargo remains aboard");
                }
                if (f.receiver.handoverTransferred()) {
                    seen[3] = true;
                    test.assertTrue(
                            count(f.boat, Items.OAK_LOG) == 0 && carried(f.receiver, Items.OAK_LOG) == 16,
                            "The receiving worker owns the same stack after contact");
                }
                if (!seen[6] && f.receiver.socialAge(1) >= 42) {
                    seen[6] = true;
                    reload(f.source);
                    reload(f.target);
                    reload(f.receiver);
                    reload(f.boat);
                }
            }
            seen[7] |= f.source.phaseName().equals("RETURNING") && f.boat.isEmpty();
            if (f.source.completedDeliveries() == 1
                    && f.source.phaseName().equals("HOME")
                    && count(f.target, Items.OAK_LOG) == 16) {
                for (boolean check : seen)
                    test.assertTrue(
                            check,
                            "Both contact sequences, all three reload points and the empty return are observed: "
                                    + java.util.Arrays.toString(seen));
                test.assertTrue(
                        f.source.route().size() > 20
                                && f.source.route().getFirst().equals(f.source.launchWater())
                                && f.source.route().getLast().equals(f.target.launchWater()),
                        "The route was actually built over the surveyed connected river");
                test.assertTrue(
                        nickname.equals(f.sender.getCrewNickname()),
                        "Reloaded loading work preserves its individual worker identity");
                test.assertTrue(
                        f.source.clearRoute() && f.boat.ownerPos() == null && f.boat.isEmpty(),
                        "Clearing a completed route releases the same empty home hull for reuse");
                test.complete();
            }
        });
        test.runAtTick(2500, () -> test.assertTrue(false, "A full surveyed roundtrip must finish: " + trace(f)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_full_destination",
            skyAccess = true,
            tickLimit = 2600)
    public void destinationFillingDuringTravelKeepsTheParcelAboardUntilSpaceReturns(TestContext test) {
        Fixture f = fixture(test);
        f.source.setStack(0, new ItemStack(Items.OAK_LOG, 16));
        boolean[] filled = {false}, released = {false};
        long[] waited = {-1};
        test.runAtEveryTick(() -> {
            test.assertTrue(total(f, Items.OAK_LOG) == 16, "A full receiver cannot destroy or duplicate the parcel");
            if (!filled[0] && f.source.phaseName().equals("OUTBOUND")) {
                for (int i = 0; i < f.target.size(); i++) f.target.setStack(i, new ItemStack(Items.COBBLESTONE, 64));
                filled[0] = true;
            }
            if (filled[0]
                    && !released[0]
                    && f.source.status() == RiverDeliveryLandingBlockEntity.Status.DESTINATION_FULL) {
                test.assertTrue(
                        count(f.boat, Items.OAK_LOG) == 16 && !f.receiver.hasCargo(),
                        "A full target leaves the parcel in the physically docked boat");
                if (waited[0] < 0) waited[0] = test.getTick();
                if (test.getTick() - waited[0] >= 80) {
                    f.target.removeStack(0);
                    released[0] = true;
                }
            }
            if (released[0] && count(f.target, Items.OAK_LOG) == 16 && f.source.completedDeliveries() == 1) {
                test.assertTrue(waited[0] >= 0, "The unavailable inventory produced a real safe pause");
                test.complete();
            }
        });
        test.runAtTick(2500, () -> test.assertTrue(false, "Delivery must resume when storage has space: " + trace(f)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_generation_and_return",
            skyAccess = true,
            tickLimit = 2400)
    public void replacingADestinationCannotInheritOldCargoAndCancelReturnsItToItsSource(TestContext test) {
        Fixture f = fixture(test);
        f.source.setStack(0, new ItemStack(Items.OAK_LOG, 16));
        long[] replaced = {-1};
        float[] progress = {0};
        boolean[] returning = {false};
        UUID old = f.target.generationId();
        test.runAtEveryTick(() -> {
            if (replaced[0] < 0
                    && f.receiver.socialType() == FisherySocialState.HANDOFF
                    && f.receiver.socialAge(1) >= 20
                    && f.receiver.socialAge(1) < 36) {
                var state = f.target.getCachedState();
                test.getWorld().setBlockState(f.target.getPos(), Blocks.AIR.getDefaultState(), FLAGS);
                test.getWorld().setBlockState(f.target.getPos(), state, FLAGS);
                var replacement = RiverDeliveryLandingBlockEntity.loaded(test.getWorld(), f.target.getPos());
                test.assertTrue(
                        replacement != null && !replacement.generationId().equals(old),
                        "A replacement landing has a new generation identity");
                replaced[0] = test.getTick();
                progress[0] = f.source.travelTicks();
            }
            if (replaced[0] >= 0 && !returning[0]) {
                test.assertTrue(
                        count(f.boat, Items.OAK_LOG) == 16 && f.source.travelTicks() == progress[0],
                        "An interrupted unloading handover pauses with its actual cargo when the named destination is replaced");
                if (test.getTick() - replaced[0] >= 80) {
                    test.assertTrue(
                            f.source.requestReturn(),
                            "The player can request a physical return with the retained parcel");
                    returning[0] = true;
                }
            }
            if (returning[0] && f.source.paused() && count(f.source, Items.OAK_LOG) == 16) {
                test.assertTrue(
                        f.boat.isEmpty() && !f.sender.hasCargo(),
                        "The returned stack goes boat→source worker→source storage before pausing");
                test.complete();
            }
        });
        test.runAtTick(
                2300, () -> test.assertTrue(false, "A cancelled delivery must return its real inventory: " + trace(f)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_load_receipt",
            skyAccess = true,
            tickLimit = 100)
    public void partialLoadingContactReplaysWithoutAnotherInsertOrAnotherWorkerDebit(TestContext test) {
        Fixture f = fixture(test);
        f.source.togglePaused();
        int last = f.boat.availableCargoSlots() - 1;
        for (int i = 0; i < last; i++) f.boat.setStack(i, new ItemStack(Items.STONE, 64));
        f.boat.setStack(last, new ItemStack(Items.OAK_LOG, 63));
        f.sender.setDeliveryCargo(new ItemStack(Items.OAK_LOG, 16));
        f.sender.setPosition(f.source.workerPosition(true));
        RiverDeliveryTransfer transfer = new RiverDeliveryTransfer(f.sender, f.boat, true);
        NbtCompound oldWorker = new NbtCompound();
        f.sender.writeCustomDataToNbt(oldWorker);
        NbtCompound oldTransfer = transfer.write(test.getWorld().getRegistryManager());
        for (int i = 0; i < 220; i++) transfer.tick(f.sender, f.boat);
        test.assertTrue(
                count(f.boat, Items.OAK_LOG) == 64 && carried(f.sender, Items.OAK_LOG) == 15,
                "Exactly one item fits and fifteen remain in the sender's actual inventory");
        reload(f.boat);
        f.sender.readCustomDataFromNbt(oldWorker);
        var replay = RiverDeliveryTransfer.read(oldTransfer, test.getWorld().getRegistryManager());
        for (int i = 0; i < 220; i++) replay.tick(f.sender, f.boat);
        test.assertTrue(
                count(f.boat, Items.OAK_LOG) == 64 && carried(f.sender, Items.OAK_LOG) == 15,
                "A receiver ahead of the sender snapshot reconciles once without another insertion");
        reload(f.sender);
        var settledReplay =
                RiverDeliveryTransfer.read(oldTransfer, test.getWorld().getRegistryManager());
        for (int i = 0; i < 220; i++) settledReplay.tick(f.sender, f.boat);
        test.assertTrue(
                count(f.boat, Items.OAK_LOG) == 64 && carried(f.sender, Items.OAK_LOG) == 15,
                "Replaying against the already settled worker cannot debit it again");
        UUID receipt = oldTransfer.getUuid("Receipt");
        test.assertTrue(
                f.boat.receiveCargoHandover(receipt, new ItemStack(Items.DIAMOND), 1) == 0,
                "One inbound receipt cannot be reused for another item");
        UUID retry = UUID.randomUUID();
        test.assertTrue(
                f.boat.receiveCargoHandover(retry, new ItemStack(Items.OAK_LOG), 1) == 0,
                "A full hull does not commit a zero-item receipt");
        f.boat.removeStack(last, 1);
        test.assertTrue(
                f.boat.receiveCargoHandover(retry, new ItemStack(Items.OAK_LOG), 1) == 1,
                "The same pending transaction can make progress once real capacity appears");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_source_destruction",
            skyAccess = true,
            tickLimit = 900)
    public void breakingTheSourceDropsTheWorkersRealParcelAndReleasesTheOriginalHull(TestContext test) {
        Fixture f = fixture(test);
        f.source.setStack(0, new ItemStack(Items.OAK_LOG, 16));
        test.runAtEveryTick(() -> {
            if (!f.sender.hasCargo()
                    || f.sender.socialType() != FisherySocialState.HANDOFF
                    || f.sender.handoverTransferred()) return;
            test.getWorld().setBlockState(f.source.getPos(), Blocks.AIR.getDefaultState(), FLAGS);
            int dropped = test
                    .getWorld()
                    .getEntitiesByClass(ItemEntity.class, new Box(f.source.getPos()).expand(3), e -> e.getStack()
                            .isOf(Items.OAK_LOG))
                    .stream()
                    .mapToInt(e -> e.getStack().getCount())
                    .sum();
            test.assertTrue(dropped == 16, "Destroying the source drops the one real carried parcel exactly once");
            test.assertTrue(
                    f.boat.isAlive() && f.boat.ownerPos() == null && f.boat.isEmpty(),
                    "The same manually crafted hull remains accessible and reusable");
            test.assertTrue(
                    f.sender.isRemoved(), "The orphaned dockhand retires once after returning its actual cargo");
            test.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_controls_and_coordinates",
            skyAccess = true,
            tickLimit = 100)
    public void remoteMenuButtonsAreRejectedAndSignedCoordinatePropertiesSurviveTheirWireWidth(TestContext test)
            throws Exception {
        Fixture f = fixture(test);
        var player = f.player;
        player.setPosition(f.source.getPos().toCenterPos());
        var handler = new RiverDeliveryScreenHandler(7, player.getInventory(), f.source);
        player.currentScreenHandler = handler;
        test.assertTrue(
                handler.onButtonClick(player, 0) && f.source.paused(),
                "A current nearby menu controls its own landing");
        player.setPosition(f.source.getPos().toCenterPos().add(40, 0, 0));
        test.assertFalse(handler.onButtonClick(player, 0), "A stale remote menu cannot mutate a route");
        test.assertTrue(f.source.paused(), "Rejected remote input does not silently unpause the route");
        test.assertTrue(
                f.source.canInsert(0, new ItemStack(Items.OAK_LOG), Direction.DOWN)
                        && f.source.canExtract(0, new ItemStack(Items.OAK_LOG), Direction.UP),
                "Ordinary hoppers can connect a landing to real external storage");
        Constructor<RiverDeliveryScreenHandler> constructor = RiverDeliveryScreenHandler.class.getDeclaredConstructor(
                int.class,
                net.minecraft.entity.player.PlayerInventory.class,
                Inventory.class,
                PropertyDelegate.class,
                RiverDeliveryLandingBlockEntity.class);
        constructor.setAccessible(true);
        for (int[] coords : new int[][] {{-30_000_000, 29_999_999}, {40_001, -70_003}, {0, 0}}) {
            ArrayPropertyDelegate wire = new ArrayPropertyDelegate(RiverDeliveryScreenHandler.PROPERTY_COUNT);
            wire.set(2, 1);
            wire.set(3, (short) (coords[0] & 65535));
            wire.set(4, (short) -57);
            wire.set(5, (short) (coords[1] & 65535));
            wire.set(12, (short) (coords[0] >> 16));
            wire.set(13, (short) (coords[1] >> 16));
            var client = constructor.newInstance(
                    8, player.getInventory(), new net.minecraft.inventory.SimpleInventory(27), wire, null);
            test.assertTrue(
                    client.destination().equals(new BlockPos(coords[0], -57, coords[1])),
                    "Destination coordinates survive the real signed-short property width at Minecraft world limits");
        }
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_obstructed_route",
            skyAccess = true,
            tickLimit = 2800)
    public void aNewBarrierStopsTheLoadedBoatAndRemovingItResumesTheSameVoyage(TestContext test) {
        Fixture f = fixture(test);
        f.source.setStack(0, new ItemStack(Items.OAK_LOG, 16));
        boolean[] blocked = {false}, opened = {false};
        int[] blockedTicks = {0};
        float[] previousClock = {0};
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    total(f, Items.OAK_LOG) == 16, "A changed riverbed cannot destroy or duplicate actual cargo");
            // Close the channel once the loaded hull is under way but still well short of the barrier.
            if (!blocked[0]
                    && f.source.phaseName().equals("OUTBOUND")
                    && f.boat.getX()
                            > test.getAbsolutePos(new BlockPos(16, 5, 18)).getX()
                    && f.boat.getX()
                            < test.getAbsolutePos(new BlockPos(20, 5, 18)).getX()) {
                for (int z = 18; z <= 22; z++)
                    test.getWorld()
                            .setBlockState(
                                    test.getAbsolutePos(new BlockPos(24, 5, z)), Blocks.STONE.getDefaultState(), FLAGS);
                blocked[0] = true;
            }
            if (blocked[0] && !opened[0])
                test.assertTrue(
                        f.boat.getX()
                                        < test.getAbsolutePos(new BlockPos(24, 5, 18))
                                                .getX()
                                && count(f.boat, Items.OAK_LOG) == 16,
                        "The obstructed hull stays on the near side with its actual parcel aboard: " + trace(f));
            if (blocked[0]
                    && !opened[0]
                    && f.source.status() == RiverDeliveryLandingBlockEntity.Status.ROUTE_BLOCKED
                    && f.boat.getX()
                            > test.getAbsolutePos(new BlockPos(21, 5, 18)).getX()) {
                // A cached local clearance may make a safe step between failed poses. A failed
                // pose itself must never advance the clock or cross the solid channel barrier.
                test.assertTrue(
                        f.source.travelTicks() == previousClock[0] && count(f.boat, Items.OAK_LOG) == 16,
                        "Each blocked pose preserves its preceding journey clock and actual parcel: " + trace(f));
                if (++blockedTicks[0] >= 60) {
                    for (int z = 18; z <= 22; z++)
                        test.getWorld()
                                .setBlockState(
                                        test.getAbsolutePos(new BlockPos(24, 5, z)),
                                        Blocks.WATER.getDefaultState(),
                                        FLAGS);
                    opened[0] = true;
                }
            }
            previousClock[0] = f.source.travelTicks();
            if (opened[0] && count(f.target, Items.OAK_LOG) == 16) {
                test.assertTrue(blockedTicks[0] >= 60, "The real obstruction caused an observed pause before recovery");
                test.complete();
            }
        });
        test.runAtTick(
                2700,
                () -> test.assertTrue(false, "The same route must resume after restoring its water: " + trace(f)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_unloaded_endpoint",
            skyAccess = true,
            tickLimit = 100)
    public void aSavedRouteWithAnUnloadedDestinationPreservesItsCargoAndNeverLoadsThatChunk(TestContext test) {
        var world = test.getWorld();
        BlockPos origin = test.getAbsolutePos(BlockPos.ORIGIN);
        int x = origin.getX() >> 4, z = origin.getZ() >> 4, probes = 0;
        while (world.getChunkManager().getWorldChunk(x, z) != null && probes++ < 2048) x++;
        test.assertTrue(probes < 2048, "The fixture finds a finite loaded frontier using read-only probes");
        BlockPos sourcePos = new BlockPos(x * 16 - 6, origin.getY() + 5, z * 16 + 8), destination = sourcePos.east(14);
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 3; dz++) {
                BlockPos water = sourcePos.add(dx, 0, dz);
                world.setBlockState(water.down(), Blocks.DIRT.getDefaultState(), FLAGS);
                world.setBlockState(water, Blocks.WATER.getDefaultState(), FLAGS);
                for (int y = 1; y <= 4; y++) world.setBlockState(water.up(y), Blocks.AIR.getDefaultState(), FLAGS);
            }
        var state = RiverDeliveryContent.LANDING
                .getDefaultState()
                .with(RiverDeliveryLandingBlock.FACING, Direction.SOUTH)
                .with(RiverDeliveryLandingBlock.WATERLOGGED, true);
        world.setBlockState(sourcePos, state, FLAGS);
        var source = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(sourcePos);
        var boat = FisheryTestProvisioning.placeTransportCrewed(test, source.launchWater(), Direction.SOUTH);
        test.assertTrue(source.assignSkiff(boat), "The original saved hull belongs to the loaded source");
        boat.setStack(0, new ItemStack(Items.OAK_LOG, 16));
        test.assertTrue(
                world.getChunkManager().getWorldChunk(destination.getX() >> 4, destination.getZ() >> 4) == null,
                "The saved destination is genuinely unloaded before execution");
        NbtCompound saved = source.createNbt(world.getRegistryManager());
        saved.remove("DeliveryFleet");
        saved.putLong("Destination", destination.asLong());
        saved.putUuid("DestinationGeneration", UUID.randomUUID());
        saved.putString("DeliveryPhase", "OUTBOUND");
        long[] path = new long[15];
        for (int i = 0; i < path.length; i++)
            path[i] = source.launchWater().east(i).asLong();
        saved.putLongArray("DeliveryRoute", path);
        NbtCompound trip = new NbtCompound();
        trip.putLong("Seed", 125003L);
        trip.putInt("Departure", 0);
        trip.putInt("Outward", 300);
        trip.putInt("PauseAfter", 80);
        trip.putInt("Pause", 0);
        trip.putInt("Fishing", 160);
        trip.putInt("Return", 300);
        trip.putFloat("Progress", 40);
        saved.put("DeliveryTrip", trip);
        source.read(saved, world.getRegistryManager());
        Vec3d before = boat.getPos();
        for (int i = 0; i < 128; i++) RiverDeliveryLandingBlockEntity.tick(world, sourcePos, state, source);
        test.assertTrue(
                source.status() == RiverDeliveryLandingBlockEntity.Status.DESTINATION_UNAVAILABLE
                        && source.travelTicks() == 40,
                "An unavailable endpoint pauses the saved trip before any progress");
        test.assertTrue(
                boat.getPos().equals(before) && count(boat, Items.OAK_LOG) == 16,
                "The same physical boat keeps every saved cargo item while paused");
        test.assertTrue(
                world.getChunkManager().getWorldChunk(destination.getX() >> 4, destination.getZ() >> 4) == null,
                "Neither owner validation nor paused route service loads the absent destination chunk");
        test.assertFalse(
                source.clearRoute(), "A clear-route request cannot remotely release an in-flight boat and its cargo");
        boat.discard();
        test.complete();
    }
}
