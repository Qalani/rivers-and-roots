package dev.riversandroots.fishery;

import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Finite full loads, actual slots, independent return cargo and parcel custody across interruptions. */
public final class DeliveryRoundTripCapacityGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private record Fixture(
            RiverDeliveryLandingBlockEntity source,
            RiverDeliveryLandingBlockEntity target,
            FisherySkiffEntity boat,
            FisheryDockhandEntity sender,
            FisheryDockhandEntity receiver) {}

    private static Fixture fixture(TestContext test) {
        var surveyed = SustainableFisheryGameTests.river(test, 1, false);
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
        test.assertTrue(source.installCrew(player, Hand.MAIN_HAND), "The source has its own crafted worker");
        player.setPosition(targetPos.toCenterPos().add(0, 1, 0));
        test.assertTrue(target.installCrew(player, Hand.MAIN_HAND), "The receiver has its own crafted worker");
        test.assertTrue(source.configureDestination(target), "Distinct generation-bound endpoints link over the river");
        var boat = FisheryTestProvisioning.placeTransportCrewed(test, source.launchWater(), source.launchFacing());
        test.assertTrue(
                source.assignSkiff(boat), "One actual crewed transport hull belongs to the source for both legs");
        test.assertTrue(surveyed.table().section() != null, "The fixture uses the actual ecological survey fallback");
        return new Fixture(source, target, boat, source.loadedWorker(), target.loadedWorker());
    }

    private static int count(Inventory inventory, Item item) {
        int sum = 0;
        for (int i = 0; i < inventory.size(); i++)
            if (inventory.getStack(i).isOf(item)) sum += inventory.getStack(i).getCount();
        return sum;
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

    private static void reload(Fixture f) {
        var lookup = f.source.getWorld().getRegistryManager();
        f.source.read(f.source.createNbt(lookup), lookup);
        f.target.read(f.target.createNbt(lookup), lookup);
        for (var worker : new FisheryDockhandEntity[] {f.sender, f.receiver}) {
            NbtCompound n = new NbtCompound();
            worker.writeCustomDataToNbt(n);
            worker.readCustomDataFromNbt(n);
        }
        NbtCompound boat = new NbtCompound();
        f.boat.writeCustomDataToNbt(boat);
        f.boat.readCustomDataFromNbt(boat);
    }

    private static String trace(Fixture f) {
        return "phase=" + f.source.phaseName() + ", status=" + f.source.status() + ", trip="
                + f.source.completedDeliveries()
                + ", ticks=" + f.source.travelTicks() + ", sender=" + f.sender.carriedStack() + "/"
                + f.sender.activity() + ", receiver=" + f.receiver.carriedStack() + "/" + f.receiver.activity()
                + ", boat=" + f.boat.getPos().subtract(Vec3d.of(f.source.getPos()));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_finite_multistack",
            skyAccess = true,
            tickLimit = 6500)
    public void multiplePhysicalParcelsFillOneFiniteVoyageAndKeepTheSavedLoadingSnapshot(TestContext test) {
        Fixture f = fixture(test);
        // Three stacks fill three of the four base slots; the replenishment would fit in the fourth if the
        // loading snapshot let it.
        f.source.setStack(0, new ItemStack(Items.OAK_LOG, 16));
        f.source.setStack(1, new ItemStack(Items.OAK_LOG, 16));
        f.source.setStack(2, new ItemStack(Items.OAK_LOG, 16));
        f.source.setStack(3, new ItemStack(Items.COD, 3));
        f.source.setFilter(new ItemStack(Items.OAK_LOG));
        boolean[] added = {false}, outbound = {false}, loaded = {false};
        int[] loadContacts = {0};
        boolean[] previousContact = {false};
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    total(f, Items.OAK_LOG) == (added[0] ? 64 : 48),
                    "Every log remains in exactly one real inventory: " + trace(f));
            test.assertTrue(count(f.source, Items.COD) == 3, "The outbound filter leaves unmatched supplies behind");
            boolean contact = f.sender.socialType() == FisherySocialState.HANDOFF
                    && f.sender.handoverGiving()
                    && f.sender.handoverTransferred();
            if (contact && !previousContact[0]) loadContacts[0]++;
            previousContact[0] = contact;
            if (!added[0] && contact) {
                test.assertTrue(
                        f.source.insertCargo(new ItemStack(Items.OAK_LOG, 16)).isEmpty(),
                        "A hopper-like replenishment enters real storage during loading");
                added[0] = true;
                f.source.setFilter(new ItemStack(Items.STONE));
                reload(f);
                loaded[0] = true;
            }
            if (f.source.phaseName().equals("OUTBOUND")) {
                outbound[0] = true;
                test.assertTrue(
                        count(f.boat, Items.OAK_LOG) == 48 && count(f.source, Items.OAK_LOG) == 16,
                        "Departure carries all three original stacks through repeated handovers, while later stock belongs to the next load: "
                                + trace(f));
                test.assertTrue(
                        loadContacts[0] == 3,
                        "The base worker loads three visible sixteen-item parcels rather than minting a larger contact");
            }
            if (outbound[0] && f.source.phaseName().equals("HOME") && count(f.target, Items.OAK_LOG) == 48) {
                test.assertTrue(
                        loaded[0] && f.boat.isEmpty() && f.source.completedDeliveries() == 1,
                        "The saved finite cycle unloads every real parcel and returns its empty hull");
                test.complete();
            }
        });
        test.runAtTick(6400, () -> test.assertTrue(false, "A finite multistack voyage must finish: " + trace(f)));
    }

    private static void distinctSlots(TestContext test, boolean upgrade) {
        Fixture f = fixture(test);
        if (upgrade)
            test.assertTrue(
                    f.boat.setTransportModule(1, new ItemStack(TransportSkiffModules.CAPACITY.getLast())),
                    "The real capacity socket accepts Tier IV");
        // One more distinct parcel than the base hold has slots.
        int parcels = TransportSkiffModules.BASE_CARGO_SLOTS + 1;
        for (int i = 0; i < parcels; i++) {
            ItemStack stack = new ItemStack(Items.OAK_LOG);
            stack.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Parcel " + i));
            f.source.setStack(i, stack);
        }
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    total(f, Items.OAK_LOG) == parcels,
                    "Distinct item components remain conserved while the worker fills cargo slots");
            if (!f.source.phaseName().equals("OUTBOUND")) return;
            int expected = upgrade ? parcels : parcels - 1;
            test.assertTrue(
                    count(f.boat, Items.OAK_LOG) == expected && count(f.source, Items.OAK_LOG) == parcels - expected,
                    "The actual unlocked slot count determines the finite load: " + trace(f));
            for (int i = 0; i < expected; i++)
                test.assertTrue(
                        f.boat.getStack(i).getCount() == 1
                                && f.boat.getStack(i).contains(DataComponentTypes.CUSTOM_NAME),
                        "Separate component-bearing parcels keep separate physical slots");
            test.assertTrue(
                    upgrade
                            ? !f.boat.getStack(TransportSkiffModules.BASE_CARGO_SLOTS)
                                    .isEmpty()
                            : f.boat.getStack(TransportSkiffModules.BASE_CARGO_SLOTS)
                                    .isEmpty(),
                    "Locked slots remain empty until a capacity module unlocks them");
            test.complete();
        });
        test.runAtTick(
                4400, () -> test.assertTrue(false, "Every usable slot should be filled before departure: " + trace(f)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_base_slot_capacity",
            skyAccess = true,
            tickLimit = 4500)
    public void baseSkiffFillsAllFourRealSlotsAndLeavesOverflowAtSource(TestContext test) {
        distinctSlots(test, false);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_upgraded_slot_capacity",
            skyAccess = true,
            tickLimit = 4500)
    public void capacityUpgradeLoadsTheNextRowThroughTheSamePhysicalHandovers(TestContext test) {
        distinctSlots(test, true);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_two_way_filters",
            skyAccess = true,
            tickLimit = 7500)
    public void oneSkiffTakesFishOutAndStoneHomeWithIndependentSavedDirectionChoices(TestContext test) {
        Fixture f = fixture(test);
        // Eighty fish out and ninety-six stone back need the eight slots of a Capacity II hold.
        test.assertTrue(
                f.boat.setTransportModule(1, new ItemStack(TransportSkiffModules.CAPACITY.get(1))),
                "The real capacity socket accepts Tier II");
        f.source.setStack(0, new ItemStack(Items.COD, 64));
        f.source.setStack(1, new ItemStack(Items.COD, 16));
        f.target.setStack(0, new ItemStack(Items.STONE, 64));
        f.target.setStack(1, new ItemStack(Items.STONE, 32));
        f.target.setStack(2, new ItemStack(Items.SALMON, 9));
        f.source.setFilter(new ItemStack(Items.COD));
        f.source.setReturnFilter(new ItemStack(Items.STONE));
        f.source.setReturnCargoEnabled(true);
        boolean[] seen = new boolean[6];
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    total(f, Items.COD) == 80 && total(f, Items.STONE) == 96 && total(f, Items.SALMON) == 9,
                    "Both directions retain every physical item through all handovers and reloads: " + trace(f));
            if (f.source.phaseName().equals("OUTBOUND")) {
                seen[0] = true;
                test.assertTrue(
                        count(f.boat, Items.COD) == 80 && count(f.boat, Items.STONE) == 0,
                        "The outward leg contains the complete selected fish load");
                if (!seen[1]) {
                    seen[1] = true;
                    f.source.setFilter(new ItemStack(Items.DIRT));
                    f.source.setReturnFilter(new ItemStack(Items.DIAMOND));
                    f.source.setReturnCargoEnabled(false);
                    reload(f);
                }
            }
            if (f.source.phaseName().equals("RETURN_LOADING")) {
                seen[2] = true;
                test.assertTrue(
                        count(f.target, Items.COD) == 80,
                        "All outward cargo reaches receiving storage before return loading starts");
                if (!seen[3]
                        && f.receiver.socialType() == FisherySocialState.HANDOFF
                        && f.receiver.handoverGiving()
                        && f.receiver.handoverTransferred()) {
                    seen[3] = true;
                    reload(f);
                }
            }
            if (f.source.phaseName().equals("RETURNING")) {
                seen[4] = true;
                test.assertTrue(
                        count(f.boat, Items.STONE) == 96 && count(f.boat, Items.COD) == 0,
                        "The same owned hull returns with the whole saved stone selection");
            }
            if (f.sender.socialType() == FisherySocialState.HANDOFF
                    && !f.sender.handoverGiving()
                    && f.sender.handoverTransferred()) seen[5] = true;
            if (f.source.phaseName().equals("HOME") && count(f.source, Items.STONE) == 96) {
                for (boolean check : seen)
                    test.assertTrue(check, "Both directions and their receiving contacts must actually run");
                test.assertTrue(
                        count(f.target, Items.COD) == 80 && count(f.target, Items.SALMON) == 9 && f.boat.isEmpty(),
                        "Different outgoing and return goods reach the intended endpoints");
                test.assertTrue(
                        f.source.completedDeliveries() == 2
                                && !f.source.returnCargoEnabled()
                                && f.source.returnFilterStack().isOf(Items.DIAMOND),
                        "Two successful legs are counted and later configuration remains ready for the next cycle");
                test.complete();
            }
        });
        test.runAtTick(7400, () -> test.assertTrue(false, "A full two-direction cycle must finish: " + trace(f)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_empty_outward_collection",
            skyAccess = true,
            tickLimit = 3800)
    public void anEmptyOutwardLegCollectsReturnSuppliesAndThenWaitsWhenBothSelectionsAreEmpty(TestContext test) {
        Fixture f = fixture(test);
        f.target.setStack(0, new ItemStack(Items.STONE, 20));
        f.source.setFilter(new ItemStack(Items.COD));
        f.source.setReturnFilter(new ItemStack(Items.STONE));
        f.source.setReturnCargoEnabled(true);
        boolean[] outward = {false}, returning = {false};
        long[] home = {-1};
        test.runAtEveryTick(() -> {
            test.assertTrue(total(f, Items.STONE) == 20, "Collecting at the far endpoint retains actual stone custody");
            if (f.source.phaseName().equals("OUTBOUND")) {
                outward[0] = true;
                test.assertTrue(f.boat.isEmpty(), "No dummy cargo is required to sail out for a collection");
            }
            if (f.source.phaseName().equals("RETURNING")) {
                returning[0] = true;
                test.assertTrue(count(f.boat, Items.STONE) == 20, "The empty outward hull comes home loaded");
            }
            if (f.source.phaseName().equals("HOME") && count(f.source, Items.STONE) == 20) {
                if (home[0] < 0) home[0] = test.getTick();
                if (test.getTick() - home[0] >= 200) {
                    test.assertTrue(
                            outward[0] && returning[0] && f.source.completedDeliveries() == 1 && f.boat.isEmpty(),
                            "No further empty voyage is created when neither direction has eligible supplies");
                    test.complete();
                }
            } else if (home[0] >= 0)
                test.assertTrue(false, "An idle empty route must not start another pointless trip: " + trace(f));
        });
        test.runAtTick(
                3700,
                () -> test.assertTrue(false, "A return-only collection must finish and become idle: " + trace(f)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_any_filter_no_echo",
            skyAccess = true,
            tickLimit = 4200)
    public void anyCargoDoesNotBounceFreshDeliveriesBackOnThisOrTheFollowingVisit(TestContext test) {
        Fixture f = fixture(test);
        f.source.setStack(0, new ItemStack(Items.COD, 32));
        f.source.setReturnCargoEnabled(true);
        long[] home = {-1};
        boolean[] returning = {false};
        test.runAtEveryTick(() -> {
            test.assertTrue(total(f, Items.COD) == 32, "Anti-echo annotations never create or remove actual cargo");
            if (f.source.phaseName().equals("RETURNING")) {
                returning[0] = true;
                test.assertTrue(f.boat.isEmpty(), "Newly delivered fish were not part of the return-stock snapshot");
            }
            if (returning[0] && f.source.phaseName().equals("HOME")) {
                if (home[0] < 0) {
                    home[0] = test.getTick();
                    reload(f);
                }
                test.assertTrue(
                        count(f.target, Items.COD) == 32 && count(f.source, Items.COD) == 0,
                        "The completed delivery stays at B even with Any cargo in both directions");
                if (test.getTick() - home[0] >= 200) {
                    test.assertTrue(
                            f.source.status() == RiverDeliveryLandingBlockEntity.Status.RECEIVED_CARGO_ONLY,
                            "The idle route explains why received cargo is left at its destination");
                    test.complete();
                }
            } else if (home[0] >= 0)
                test.assertTrue(
                        false,
                        "A subsequent empty outward trip must not retrieve this route's own completed delivery: "
                                + trace(f));
        });
        test.runAtTick(
                4100, () -> test.assertTrue(false, "Any/Any must finish its useful delivery and stop: " + trace(f)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_cancel_return_loading",
            skyAccess = true,
            tickLimit = 4200)
    public void returningDuringASecondPickupKeepsLoadedCargoAndReturnsTheWorkersParcelToItsOwnDock(TestContext test) {
        Fixture f = fixture(test);
        f.source.setStack(0, new ItemStack(Items.COD, 16));
        f.target.setStack(0, new ItemStack(Items.STONE, 32));
        f.source.setFilter(new ItemStack(Items.COD));
        f.source.setReturnFilter(new ItemStack(Items.STONE));
        f.source.setReturnCargoEnabled(true);
        boolean[] cancelled = {false};
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    total(f, Items.COD) == 16 && total(f, Items.STONE) == 32,
                    "Cancellation and reload conserve both direction inventories: " + trace(f));
            if (!cancelled[0]
                    && f.source.phaseName().equals("RETURN_LOADING")
                    && count(f.boat, Items.STONE) == 16
                    && carried(f.receiver, Items.STONE) == 16) {
                cancelled[0] = true;
                reload(f);
                test.assertTrue(
                        f.source.requestReturn(),
                        "The requested physical return interrupts an unfinished second return parcel");
            }
            if (cancelled[0] && f.source.paused()) {
                test.assertTrue(
                        f.boat.isEmpty() && !f.sender.hasCargo() && !f.receiver.hasCargo(),
                        "Both workers settle their actual carried parcels before the returning hull is idle");
                test.assertTrue(
                        count(f.source, Items.STONE) == 16
                                && count(f.target, Items.STONE) == 16
                                && count(f.target, Items.COD) == 16,
                        "Already-loaded stone travels home; the not-yet-handed parcel stays at its own sending dock");
                test.complete();
            }
        });
        test.runAtTick(
                4100, () -> test.assertTrue(false, "Interrupted return loading must settle safely: " + trace(f)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_cancel_forwarding_origins",
            skyAccess = true,
            tickLimit = 1200)
    public void cancellingAForwardedPickupRestoresItsOriginalReceivedPortionsAfterReload(TestContext test) {
        Fixture f = fixture(test);
        UUID upstream = UUID.randomUUID();
        test.assertTrue(
                f.source
                        .insertReceivedCargo(new ItemStack(Items.COD, 16), upstream)
                        .isEmpty(),
                "The source holds actual fish received from another generation-bound landing");
        f.source.setFilter(new ItemStack(Items.COD));
        boolean[] cancelled = {false};
        test.runAtEveryTick(() -> {
            test.assertTrue(total(f, Items.COD) == 16, "Forwarding cancellation never duplicates its received parcel");
            if (!cancelled[0]
                    && f.source.phaseName().equals("LOADING")
                    && carried(f.sender, Items.COD) == 16
                    && f.boat.isEmpty()) {
                test.assertTrue(
                        f.sender.pickupCargoOrigins().getOrDefault(upstream, 0) == 16,
                        "The picked-up parcel keeps its old origin while the worker walks");
                cancelled[0] = true;
                reload(f);
                test.assertTrue(f.source.requestReturn(), "The physical pending handover can be cancelled");
            }
            if (cancelled[0] && f.source.paused() && !f.sender.hasCargo() && count(f.source, Items.COD) == 16) {
                test.assertTrue(
                        f.boat.isEmpty() && f.source.eligibleCargo(0, upstream) == 0,
                        "Returning the worker's parcel to its own storage restores the upstream exclusion, rather than making it bounceable fresh cargo");
                test.assertTrue(
                        f.source.eligibleCargo(0, f.target.generationId()) == 16,
                        "The same stock remains eligible to forward to the intended different landing");
                test.complete();
            }
        });
        test.runAtTick(
                1100,
                () -> test.assertTrue(
                        false,
                        "An interrupted deck pickup must physically settle with provenance intact: " + trace(f)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_cancel_loaded_forwarding",
            skyAccess = true,
            tickLimit = 1700)
    public void cancellingAfterForwardedCargoReachedTheHullRefundsTheOriginalMixedPortions(TestContext test) {
        Fixture f = fixture(test);
        UUID upstream = UUID.randomUUID();
        test.assertTrue(
                f.source
                        .insertReceivedCargo(new ItemStack(Items.COD, 16), upstream)
                        .isEmpty(),
                "Sixteen fish were delivered by an upstream landing");
        test.assertTrue(
                f.source.insertCargo(new ItemStack(Items.COD, 8)).isEmpty(),
                "Eight additional fish are fresh local stock in the same slot");
        f.source.setFilter(new ItemStack(Items.COD));
        boolean[] cancelled = {false}, refunding = {false};
        test.runAtEveryTick(() -> {
            test.assertTrue(total(f, Items.COD) == 24, "A loaded cancellation conserves the mixed real cargo");
            if (!cancelled[0]
                    && f.source.phaseName().equals("LOADING")
                    && count(f.boat, Items.COD) == 16
                    && f.sender.handoverTransferred()) {
                cancelled[0] = true;
                reload(f);
                test.assertTrue(
                        f.source.requestReturn(),
                        "A home-docked loaded parcel can be cancelled after the actual giving contact");
            }
            if (cancelled[0] && f.source.phaseName().equals("HOME_UNLOADING")) refunding[0] = true;
            if (cancelled[0] && f.source.paused() && !f.sender.hasCargo() && count(f.source, Items.COD) == 24) {
                test.assertTrue(
                        refunding[0] && f.boat.isEmpty(),
                        "The loaded parcel returns through a real boat-to-worker refund and deposit");
                test.assertTrue(
                        f.source.eligibleCargo(0, upstream) == 8,
                        "Only the original eight fresh fish may go back upstream; the sixteen received portions retain their exclusion after a hull reload");
                test.assertTrue(
                        f.source.eligibleCargo(0, f.target.generationId()) == 24,
                        "All twenty-four fish remain available to forward to the different destination");
                test.complete();
            }
        });
        test.runAtTick(
                1600,
                () -> test.assertTrue(false, "A loaded refund must settle with its original portions: " + trace(f)));
    }
}
