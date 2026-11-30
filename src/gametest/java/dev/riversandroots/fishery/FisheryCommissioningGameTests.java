package dev.riversandroots.fishery;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.world.GameMode;

/** Player-supplied craft, fishing-time inventory receipts and genuine schema-4 save migration. */
public final class FisheryCommissioningGameTests implements FabricGameTest {
    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_manual_partial",
            skyAccess = true,
            tickLimit = 260)
    public void newFisheriesCreateNothingAndOneSuppliedBoatWorksWithFourAvailableBerths(TestContext test) {
        var f = SustainableFisheryGameTests.river(test, 4, false);
        var station = f.fishery();
        test.runAtTick(80, () -> {
            test.assertTrue(
                    station.loadedSkiffs().isEmpty() && station.dockhand() == null && !station.active(),
                    "A surveyed building with docks never supplies free hulls or a free worker");
            var player = test.createMockPlayer(GameMode.SURVIVAL);
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.CREW_ITEM, 2));
            test.assertTrue(
                    station.installCrew(player, Hand.MAIN_HAND)
                            && player.getMainHandStack().getCount() == 1,
                    "Installing the real dockhand consumes exactly one worker item");
            test.assertFalse(
                    station.installCrew(player, Hand.MAIN_HAND),
                    "An occupied dockhand post refuses a duplicate worker");
            test.assertTrue(
                    player.getMainHandStack().getCount() == 1,
                    "Rejected commissioning does not consume another worker");
            var berth = FisheryUpgrades.berthPositions(test.getWorld(), station.getPos(), station.getCachedState())
                    .getFirst();
            var laden = FisheryTestProvisioning.placeCrewed(test, berth.south(), Direction.SOUTH);
            laden.insertCargo(new ItemStack(Items.OAK_LOG, 4));
            station.adoptNearbyCraft(test.getWorld());
            test.assertTrue(
                    laden.ownerPos() == null
                            && station.loadedSkiffs().isEmpty()
                            && laden.getStack(0).getCount() == 4,
                    "Nearby cargo-bearing orphan hulls retain their own inventory and are not silently assigned");
            laden.discard();
            FisheryTestProvisioning.placeCrewed(test, berth.south(), Direction.SOUTH);
        });
        test.runAtTick(180, () -> {
            test.assertTrue(
                    station.active()
                            && station.loadedSkiffs().size() == 1
                            && station.boatTrips().size() == 1
                            && station.boatCount() == 4,
                    "The supplied boat starts a real route while three unused upgrade berths remain empty: "
                            + station.status());
            test.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_craft_item",
            skyAccess = true,
            tickLimit = 50)
    public void itemPlacesEmptyHullCrewConsumesOnceAndRecoveredIdentityAndHealthSurvive(TestContext test) {
        SustainableFisheryGameTests.river(test, 1, false);
        var world = test.getWorld();
        var player = test.createMockPlayer(GameMode.SURVIVAL);
        BlockPos water = test.getAbsolutePos(new BlockPos(30, 5, 20));
        player.refreshPositionAndAngles(water.getX() + .5, water.getY() + 2.4, water.getZ() + .5, 0, 90);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.SKIFF_ITEM));
        var result = FisheryContent.SKIFF_ITEM.use(world, player, Hand.MAIN_HAND);
        var hulls = world.getEntitiesByClass(FisherySkiffEntity.class, new Box(water).expand(1), h -> true);
        test.assertTrue(
                result.getResult().isAccepted() && player.getMainHandStack().isEmpty() && hulls.size() == 1,
                "A real item raycast places exactly one hull and consumes its item on open water");
        var hull = hulls.getFirst();
        test.assertFalse(hull.hasCrew(), "A crafted hull has a genuinely empty seat");
        test.assertFalse(
                hull.socialState().audio().play(FisheryCrewAudio.Cue.GREETING, .3F, true),
                "An empty seat has no crew voice");
        ItemStack workers = new ItemStack(FisheryContent.CREW_ITEM, 2);
        workers.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Parcel Pip"));
        player.setStackInHand(Hand.MAIN_HAND, workers);
        hull.interactMob(player, Hand.MAIN_HAND);
        test.assertTrue(
                hull.hasCrew()
                        && workers.getCount() == 1
                        && "Parcel Pip".equals(hull.getCustomName().getString()),
                "Right-clicking seats one real worker and retains its custom name");
        hull.interactMob(player, Hand.MAIN_HAND);
        test.assertTrue(workers.getCount() == 1, "An occupied seat does not consume more workers");
        hull.setHealth(11);
        String nickname = hull.getCrewNickname();
        var personality = hull.getCrewPersonality();
        NbtCompound saved = new NbtCompound();
        hull.writeNbt(saved);
        var copy = FisheryEntities.SKIFF.create(world);
        copy.readNbt(saved);
        test.assertTrue(
                copy.hasCrew()
                        && copy.getHealth() == 11
                        && copy.getCrewNickname().equals(nickname),
                "Crew, nickname and damaged hull survive save/load");
        ItemStack packedCrew = RiverCrewItem.createFor(hull);
        var empty = FisheryEntities.SKIFF.create(world);
        empty.prepareUncrewed();
        test.assertTrue(
                empty.installCrew(packedCrew)
                        && empty.getCrewPersonality() == personality
                        && empty.getCrewNickname().equals(nickname),
                "A packed worker retains its individual identity when installed on another hull");
        empty.prepareUncrewed();
        for (int tick = 0; tick < 650; tick++) empty.tick();
        test.assertTrue(
                !empty.isRemoved(), "An unassigned empty craft is not automatically discarded after thirty seconds");
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "fishery_item_unloaded_ray", tickLimit = 40)
    public void placementRayRefusesUnknownChunksBeforeVanillaRaycastReadsThem(TestContext test) {
        var world = test.getWorld();
        var origin = test.getAbsolutePos(BlockPos.ORIGIN);
        int x = origin.getX() >> 4, z = origin.getZ() >> 4, steps = 0;
        while (FisheryUpgrades.loaded(world, new BlockPos(x * 16, origin.getY(), z * 16)) && steps++ < 1024) x++;
        test.assertTrue(steps < 1024, "The loaded region has a finite edge");
        final int absent = x;
        var player = test.createMockPlayer(GameMode.SURVIVAL);
        player.refreshPositionAndAngles(x * 16 - 1.2, origin.getY() + 2, z * 16 + 8, -90, 0);
        player.setHeadYaw(0); // Head interpolation may lag the interaction yaw on the server.
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.SKIFF_ITEM));
        test.assertFalse(
                RiverSkiffItem.loadedPlacementRay(world, player), "The interaction ray crosses absent terrain");
        FisheryContent.SKIFF_ITEM.use(world, player, Hand.MAIN_HAND);
        test.assertTrue(
                player.getMainHandStack().getCount() == 1
                        && !FisheryUpgrades.loaded(world, new BlockPos(absent * 16, origin.getY(), z * 16)),
                "Rejected placement preserves the item and does not synchronously load the missing chunk");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_harvest_receipt",
            skyAccess = true,
            tickLimit = 360)
    public void fullCargoPausesFishingThenCaughtFishAndItsReceiptSurviveReloadAndCancellation(TestContext test) {
        var f = SustainableFisheryGameTests.river(test, 1);
        var station = f.fishery();
        var world = test.getWorld();
        final float[] progress = {0};
        final int[] fish = {0};
        final boolean[] sawRealCatchLift = {false};
        test.runAtEveryTick(() -> {
            for (var hull : station.loadedSkiffs())
                if (hull.fishing() && !hull.carriedFish().isEmpty() && hull.catchLift(1) > .15F)
                    sawRealCatchLift[0] = true;
        });
        test.runAtTick(80, () -> {
            FisheryTrip trip = station.boatTrips().getFirst();
            var hull = station.loadedSkiffs().getFirst();
            progress[0] = trip.outwardEnd() + 20;
            restoreAt(test, station, hull, trip, progress[0], false);
            for (int i = 0; i < hull.size(); i++) hull.setStack(i, new ItemStack(Items.DIAMOND, 64));
        });
        test.runAtTick(110, () -> {
            var hull = station.loadedSkiffs().getFirst();
            var nbt = station.createNbt(world.getRegistryManager());
            test.assertTrue(
                    nbt.getList("FleetMembers", 10).getCompound(0).getFloat("PlanProgress") == progress[0],
                    "A full working hull pauses only its fishing clock rather than deleting or inventing cargo");
            test.assertTrue(hull.carriedFish().isEmpty(), "No catch replaces a player's full cargo");
            hull.removeStack(0);
        });
        test.runAtTick(150, () -> {
            var hull = station.loadedSkiffs().getFirst();
            fish[0] = hull.carriedFish().getCount();
            test.assertTrue(
                    fish[0] == 1 && hull.fishing() && !hull.docked(),
                    "A real fish is already aboard during fishing after capacity becomes available");
            test.assertTrue(
                    sawRealCatchLift[0],
                    "The inserted real fish triggers a short catch lift while the boat is still working");
            NbtCompound saved = new NbtCompound();
            hull.writeNbt(saved);
            hull.readNbt(saved);
            var stationSave = station.createNbt(world.getRegistryManager());
            station.read(stationSave, world.getRegistryManager());
        });
        test.runAtTick(190, () -> {
            var hull = station.loadedSkiffs().getFirst();
            test.assertTrue(
                    hull.carriedFish().getCount() == fish[0],
                    "Reloading the same earned-unit receipt cannot issue that fish again");
            station.requestRebind();
            world.setBlockState(f.table().getPos(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        });
        test.runAtTick(230, () -> {
            var hull = station.loadedSkiffs().getFirst();
            test.assertTrue(
                    hull.carriedFish().getCount() == fish[0] && station.storedFish() == 0,
                    "Cancelling unfinished work preserves already caught cargo without any dock-time award");
            test.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_legacy_fishing_receipt",
            skyAccess = true,
            tickLimit = 260)
    public void anOldReturningSaveConvertsItsUnclaimedEntitlementOnboardExactlyOnce(TestContext test) {
        var f = SustainableFisheryGameTests.river(test, 1);
        var station = f.fishery();
        var world = test.getWorld();
        final int[] fish = {0};
        test.runAtTick(80, () -> {
            var trip = station.boatTrips().getFirst();
            var hull = station.loadedSkiffs().getFirst();
            restoreAt(test, station, hull, trip, trip.returnStart() + 5, true);
            test.assertTrue(
                    hull.carriedFish().isEmpty() && !hull.docked(),
                    "Fixture is a genuine old returning boat with unclaimed work and no onboard fish");
        });
        test.runAtTick(125, () -> {
            var hull = station.loadedSkiffs().getFirst();
            fish[0] = hull.carriedFish().getCount();
            test.assertTrue(
                    fish[0] == 1 && !hull.docked(),
                    "The old completed fishing share is converted to real cargo before docking");
            var saved = station.createNbt(world.getRegistryManager());
            station.read(saved, world.getRegistryManager());
            NbtCompound boat = new NbtCompound();
            hull.writeNbt(boat);
            hull.readNbt(boat);
        });
        test.runAtTick(165, () -> {
            var hull = station.loadedSkiffs().getFirst();
            test.assertTrue(
                    hull.carriedFish().getCount() == fish[0],
                    "Repeated post-migration reloads cannot repeat the old entitlement");
            test.complete();
        });
    }

    private static void restoreAt(
            TestContext test,
            SustainableFisheryBlockEntity station,
            FisherySkiffEntity hull,
            FisheryTrip trip,
            float progress,
            boolean legacy) {
        var nbt = station.createNbt(test.getWorld().getRegistryManager());
        nbt.putLong("FractionalCatch", FisheryPolicy.UNIT - 1);
        nbt.putInt("FisherySchema", legacy ? 4 : 5);
        nbt.putInt("TripTicks", (int) progress);
        var member = nbt.getList("FleetMembers", 10).getCompound(0);
        member.putFloat("PlanProgress", progress);
        member.putLong("HarvestedUnits", 0);
        member.putBoolean("Settled", false);
        station.read(nbt, test.getWorld().getRegistryManager());
        // Replace the complete saved voyage state, including any random dockside exchange
        // from the fixture's first eighty ticks. Such an exchange correctly blocks live
        // drivePose calls, but does not belong to this already-working/returning snapshot.
        hull.socialState().interrupt();
        var pose = FisheryAnimation.pose(trip, progress);
        hull.refreshPositionAndAngles(pose.position().x, pose.position().y, pose.position().z, pose.yaw(), 0);
        test.assertTrue(
                hull.drivePose(pose, false),
                "The controlled saved voyage restores its physical pose before checking its catch ledger");
    }
}
