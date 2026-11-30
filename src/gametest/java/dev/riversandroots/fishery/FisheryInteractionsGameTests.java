package dev.riversandroots.fishery;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Physical hull traffic and independent inventory settlement in real Minecraft worlds. */
public final class FisheryInteractionsGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private static void water(TestContext test, int x0, int x1, int z0, int z1) {
        for (int x = x0; x <= x1; x++)
            for (int z = z0; z <= z1; z++) {
                var at = test.getAbsolutePos(new BlockPos(x, 5, z));
                test.getWorld().setBlockState(at.down(), Blocks.STONE.getDefaultState(), FLAGS);
                test.getWorld().setBlockState(at, Blocks.WATER.getDefaultState(), FLAGS);
                for (int y = 1; y <= 4; y++)
                    test.getWorld().setBlockState(at.up(y), Blocks.AIR.getDefaultState(), FLAGS);
            }
    }

    private static FisherySkiffEntity hull(TestContext test, Vec3d point, float yaw) {
        var hull = FisheryEntities.SKIFF.create(test.getWorld());
        hull.refreshPositionAndAngles(point.x, point.y, point.z, yaw, 0);
        test.assertTrue(test.getWorld().spawnEntity(hull), "A real hull enters the world");
        return hull;
    }

    private static FisheryAnimation.Pose pose(Vec3d position, float yaw) {
        return new FisheryAnimation.Pose(position, yaw, -20, 18, false, false, 0, 0);
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "skiff_bump_and_recover", tickLimit = 100)
    public void opposingRealHullsBumpApartWithDifferentCrewReactionsThenContinue(TestContext test) {
        water(test, 9, 40, 10, 32);
        Vec3d start = Vec3d.of(test.getAbsolutePos(new BlockPos(16, 5, 20))).add(.5, .91, .5);
        var a = hull(test, start, -90);
        var b = hull(test, start.add(4, 0, 0), 90);
        a.insertCargo(new ItemStack(Items.SALMON, 3));
        b.insertCargo(new ItemStack(Items.COD, 5));
        double progressA = 0, progressB = 0;
        boolean bumped = false, rocked = false, saved = false;
        for (int tick = 0; tick < 400; tick++) {
            if (a.drivePose(pose(start.add(Math.min(8, progressA + .055), 0, 0), -90), false))
                progressA = Math.min(8, progressA + .055);
            if (b.drivePose(pose(start.add(4 - Math.min(8, progressB + .060), 0, 0), 90), false))
                progressB = Math.min(8, progressB + .060);
            test.assertFalse(
                    a.getBoundingBox().intersects(b.getBoundingBox()),
                    "Swept hull checks prevent boats crossing through each other at tick " + tick);
            if (a.collisionActive() && b.collisionActive()) {
                bumped = true;
                test.assertTrue(
                        a.collisionVariant() != b.collisionVariant(),
                        "The two operators use different fall/recovery variants");
                rocked |= Math.abs(a.hullRock(1)) > .1 || Math.abs(b.hullRock(1)) > .1;
                if (!saved && a.collisionAge(1) > 5) {
                    NbtCompound nbt = new NbtCompound();
                    a.writeNbt(nbt);
                    var copy = FisheryEntities.SKIFF.create(test.getWorld());
                    copy.readNbt(nbt);
                    test.assertTrue(
                            copy.collisionActive()
                                    && copy.collisionVariant() == a.collisionVariant()
                                    && copy.carriedFish().getCount() == 3,
                            "A save preserves the reaction, passing offset and real cargo rather than replaying or losing the catch");
                    saved = true;
                }
            }
            a.tick();
            b.tick();
        }
        test.assertTrue(
                bumped && rocked && saved,
                "Actual contact triggers a visible hull rock and a persisted operator reaction");
        test.assertTrue(
                !a.collisionActive() && !b.collisionActive() && a.getX() > b.getX() + 3,
                "Both hulls pass in available water and continue their own journeys after recovering");
        test.assertTrue(
                a.carriedFish().getCount() == 3
                        && b.carriedFish().getCount() == 5
                        && a.getHealth() == 20
                        && b.getHealth() == 20,
                "A whimsical bump does not damage boats or copy, drop or consume their inventories");
        a.discard();
        b.discard();
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "skiff_moored_clearance",
            skyAccess = true,
            tickLimit = 1800)
    public void returningHullClearsMooredNeighboursAndDockCornersWithoutTeleporting(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 4);
        var station = fixture.fishery();
        station.service(test.getWorld(), new FisheryManager.RuntimeState());
        var boats = station.loadedSkiffs();
        test.assertTrue(boats.size() == 4, "Four real berths own four hulls");
        Vec3d core = Vec3d.of(station.getPos());
        for (var boat : boats)
            boat.drivePose(pose(Vec3d.of(boat.berthPos().south()).add(.5, .91, .5), 180), true);
        var returning = boats.stream()
                .filter(b -> b.berthPos().getX() < station.getPos().getX())
                .findFirst()
                .orElseThrow();
        Vec3d target = core.add(2.92, -.09, 2.5), displaced = core.add(3.318, -.09, 1.746);
        NbtCompound saved = new NbtCompound();
        returning.writeCustomDataToNbt(saved);
        saved.putDouble("RouteOffsetX", displaced.x - target.x);
        saved.putDouble("RouteOffsetZ", displaced.z - target.z);
        saved.putBoolean("SkiffDocked", false);
        saved.putBoolean("Moored", false);
        returning.readCustomDataFromNbt(saved);
        returning.setPosition(displaced);
        returning.insertCargo(new ItemStack(Items.COD, 3));
        test.getWorld().setBlockState(fixture.table().getPos(), Blocks.AIR.getDefaultState(), FLAGS);
        Vec3d home = Vec3d.of(returning.berthPos().south()).add(.5, .91, .5);
        List<BlockPos> recoveryRoute = new ArrayList<>();
        for (int n = 0; n <= 4; n++)
            recoveryRoute.add(returning.berthPos().south().east(n));
        var recoveryTrip = new FisheryTrip(recoveryRoute, 124017, 0, 120, 25, 0, 160, 180);
        float low = recoveryTrip.returnStart(), high = recoveryTrip.returnArrival();
        for (int n = 0; n < 24; n++) {
            float mid = (low + high) * .5F;
            if (FisheryAnimation.pose(recoveryTrip, mid).position().x > target.x) low = mid;
            else high = mid;
        }
        NbtCompound stationState = station.createNbt(test.getWorld().getRegistryManager());
        NbtList members = stationState.getList("FleetMembers", NbtElement.COMPOUND_TYPE);
        for (int n = 0; n < members.size(); n++)
            if (members.getCompound(n).getUuid("Entity").equals(returning.getUuid())) {
                NbtCompound member = members.getCompound(n);
                member.put("RecoveryTrip", plan(recoveryTrip));
                member.putFloat("RecoveryTick", (low + high) * .5F - 1);
                member.putFloat("RecoveryYaw", 90);
                member.putInt("RecoveryTurn", 80);
            }
        station.read(stationState, test.getWorld().getRegistryManager());
        // The saved return now has one real fleet controller. A second manual pose callback would
        // compete with the newly supported idle-fleet recovery instead of testing actual traffic.
        final Vec3d[] previous = {returning.getPos()};
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    returning.getPos().distanceTo(previous[0]) < .11,
                    "Returning clearance and animated bumps move locally, never teleport through a dock row");
            previous[0] = returning.getPos();
            for (var other : boats)
                if (other != returning)
                    test.assertFalse(
                            returning.getBoundingBox().intersects(other.getBoundingBox()),
                            "A returning hull cannot overlap any neighbour tied at its own berth");
            if (returning.docked() && returning.getPos().squaredDistanceTo(home) < .01) {
                test.assertTrue(
                        returning.carriedFish().getCount() == 3, "Local clearance preserves the actual inventory");
                test.complete();
            }
        });
        test.runAtTick(
                1790,
                () -> test.assertTrue(
                        false,
                        "A displaced returning hull must pass three moored neighbours and reach its own berth; relative="
                                + returning.getPos().subtract(core)));
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "delivery_moored_clearance", tickLimit = 80)
    public void deliveryHullRecoversAroundAMooredNeighbourToItsActualGenerationBoundBerth(TestContext test) {
        water(test, 12, 30, 16, 28);
        var world = test.getWorld();
        var state = RiverDeliveryContent.LANDING
                .getDefaultState()
                .with(RiverDeliveryLandingBlock.FACING, Direction.SOUTH)
                .with(RiverDeliveryLandingBlock.WATERLOGGED, true);
        BlockPos sourcePos = test.getAbsolutePos(new BlockPos(16, 5, 20));
        BlockPos visitedPos = test.getAbsolutePos(new BlockPos(20, 5, 20));
        BlockPos neighbourPos = test.getAbsolutePos(new BlockPos(22, 5, 20));
        for (var pos : List.of(sourcePos, visitedPos, neighbourPos)) world.setBlockState(pos, state, FLAGS);
        var source = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(sourcePos);
        var visited = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(visitedPos);
        var neighbour = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(neighbourPos);
        test.assertTrue(
                source.configureDestination(visited), "The visited berth is bound to its actual landing generation");
        var returning = FisheryTestProvisioning.placeTransportCrewed(test, source.launchWater(), Direction.SOUTH);
        var tied = FisheryTestProvisioning.placeTransportCrewed(test, neighbour.launchWater(), Direction.SOUTH);
        test.assertTrue(
                source.assignSkiff(returning) && neighbour.assignSkiff(tied),
                "Both hulls have distinct real delivery owners");
        source.togglePaused();
        neighbour.togglePaused();
        var routeSave = source.createNbt(world.getRegistryManager());
        routeSave.getList("DeliveryFleet", 10).getCompound(0).putLong("ArrivalBerth", visitedPos.asLong());
        source.read(routeSave, world.getRegistryManager());
        tied.drivePose(pose(neighbour.mooringPosition(), 180), true);
        test.assertTrue(tied.mooringAnchor() != null, "The neighbouring hull is physically tied to its own post");
        returning.bindDelivery(sourcePos, visitedPos, source.generationId());
        returning.setPosition(neighbour.mooringPosition().add(.918, 0, 0));
        returning.insertCargo(new ItemStack(Items.OAK_LOG, 3));
        NbtCompound displaced = new NbtCompound();
        returning.writeCustomDataToNbt(displaced);
        displaced.putBoolean("SkiffDocked", false);
        displaced.putBoolean("Moored", false);
        returning.readCustomDataFromNbt(displaced);
        boolean bumped = false, arrived = false;
        for (int tick = 0; tick < 650; tick++) {
            Vec3d before = returning.getPos();
            returning.drivePose(
                    new FisheryAnimation.Pose(neighbour.mooringPosition(), 90, -20, 18, false, true, 0, .9F), true);
            returning.tick();
            tied.tick();
            bumped |= returning.collisionActive();
            test.assertTrue(
                    returning.getPos().distanceTo(before) < .11,
                    "Delivery recovery moves locally around the occupied mooring");
            test.assertFalse(
                    returning.getBoundingBox().intersects(tied.getBoundingBox()),
                    "The delivery hull never overlaps its tied neighbour");
            if (returning.docked() && returning.getPos().squaredDistanceTo(visited.mooringPosition()) < .01) {
                arrived = true;
                break;
            }
        }
        test.assertTrue(
                bumped
                        && arrived
                        && returning.mooringAnchor() != null
                        && returning.getStack(0).getCount() == 3,
                "The delivery recovers to the visited berth, retains its parcel and ties to that berth's post");
        world.setBlockState(visitedPos, Blocks.AIR.getDefaultState(), FLAGS);
        world.setBlockState(visitedPos, state, FLAGS);
        returning.drivePose(pose(visited.mooringPosition(), 180), true);
        test.assertTrue(
                returning.mooringAnchor() == null && returning.getStack(0).getCount() == 3,
                "A replacement destination cannot inherit the old route's mooring or cargo entitlement");
        returning.discard();
        tied.discard();
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "skiff_mooring_anchors", tickLimit = 100)
    public void eachDockAnchorsItsRopeToARealPostInEveryFacingAndUntiesOnDeparture(TestContext test) {
        int index = 0;
        for (Direction front : new Direction[] {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            int x = 10 + (index % 2) * 18, z = 10 + (index / 2) * 18;
            index++;
            water(test, x - 4, x + 4, z - 4, z + 4);
            BlockPos core = test.getAbsolutePos(new BlockPos(x, 6, z));
            test.getWorld().setBlockState(core.down(), Blocks.STONE.getDefaultState(), FLAGS);
            test.getWorld()
                    .setBlockState(
                            core,
                            FisheryContent.FISHERIES
                                    .getFirst()
                                    .getDefaultState()
                                    .with(SustainableFisheryBlock.FACING, front),
                            FLAGS);
            BlockPos dock = core.offset(front).down();
            test.getWorld()
                    .setBlockState(
                            dock,
                            FisheryContent.LANDING
                                    .getDefaultState()
                                    .with(FisheryUpgradeBlock.FACING, front)
                                    .with(FisheryUpgradeBlock.WATERLOGGED, true),
                            FLAGS);
            var station = (SustainableFisheryBlockEntity) test.getWorld().getBlockEntity(core);
            FisheryTestProvisioning.supply(test, station);
            var skiff = station.loadedSkiffs().getFirst();
            Vec3d home = Vec3d.of(dock.offset(front)).add(.5, .91, .5);
            skiff.drivePose(pose(home, FisheryFleet.yaw(front)), true);
            Vec3d anchor = skiff.mooringAnchor();
            test.assertTrue(
                    anchor != null && Math.abs(anchor.y - (dock.getY() + 20.1 / 16.0)) < .00001,
                    "A docked hull ties at the modeled rope-ring height for " + front);
            Vec3d local = anchor.subtract(Vec3d.ofCenter(dock));
            double forward = local.x * front.getOffsetX() + local.z * front.getOffsetZ();
            Direction side = front.rotateYClockwise();
            double sideways = local.x * side.getOffsetX() + local.z * side.getOffsetZ();
            test.assertTrue(
                    Math.abs(forward - .375) < .00001 && Math.abs(Math.abs(sideways) - .375) < .00001,
                    "The tether ends at one of its corresponding berth's actual front posts");
            skiff.drivePose(
                    pose(home.add(front.getOffsetX() * .05, 0, front.getOffsetZ() * .05), FisheryFleet.yaw(front)),
                    false);
            test.assertTrue(skiff.mooringAnchor() == null, "The rope unties when its own boat departs");
        }
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "dockhand_independent_arrival",
            skyAccess = true,
            tickLimit = 1400)
    public void firstReturningBoatIsCollectedWhileTheOtherBoatIsStillFishing(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 2);
        var station = fixture.fishery();
        final long fastSeed = 99119, slowSeed = 77119;
        final boolean[] sawFirstCargo = {false}, sawCarry = {false};
        final int[] firstStoredAtTripTick = {-1};
        test.runAtTick(60, () -> {
            var berths = FisheryUpgrades.berthPositions(test.getWorld(), station.getPos(), station.getCachedState());
            BlockPos first = berths.get(0).south(), second = berths.get(1).south();
            List<BlockPos> shortRoute = List.of(
                    first,
                    first.south(),
                    first.south(2),
                    first.south(2).west(),
                    first.south(2).west(2));
            List<BlockPos> longRoute = new ArrayList<>();
            for (int n = 0; n <= 10; n++) longRoute.add(second.east(n));
            var fast = new FisheryTrip(shortRoute, fastSeed, 0, 120, 25, 0, 160, 120);
            var slow = new FisheryTrip(longRoute, slowSeed, 100, 400, 100, 0, 700, 400);
            NbtCompound saved = station.createNbt(test.getWorld().getRegistryManager());
            NbtList plans = new NbtList();
            plans.add(plan(fast));
            plans.add(plan(slow));
            saved.put("SkiffTrips", plans);
            saved.putInt("TripTicks", 0);
            saved.putInt("TripDuration", slow.returnEnd() + 20);
            saved.putBoolean("Active", true);
            saved.putBoolean("AwaitingCollection", false);
            saved.putLong("FractionalCatch", 999_999);
            NbtList members = saved.getList("FleetMembers", NbtElement.COMPOUND_TYPE);
            for (int n = 0; n < members.size(); n++) {
                members.getCompound(n).putBoolean("HasPlan", false);
                members.getCompound(n).remove("RecoveryTrip");
            }
            station.read(saved, test.getWorld().getRegistryManager());
            for (var skiff : station.loadedSkiffs()) {
                Vec3d at = Vec3d.of(skiff.berthPos().south()).add(.5, .91, .5);
                skiff.refreshPositionAndAngles(at.x, at.y, at.z, 180, 0);
            }
            station.service(test.getWorld(), new FisheryManager.RuntimeState());
        });
        test.runAtEveryTick(() -> {
            if (test.getTick() < 65) return;
            var boats = station.loadedSkiffs();
            var first = boats.stream()
                    .filter(s -> s.hasClaimedCatch() && s.lastClaimedSeed() == fastSeed)
                    .findFirst()
                    .orElse(null);
            if (first == null) return;
            var second = boats.stream().filter(s -> s != first).findFirst().orElse(null);
            sawFirstCargo[0] |= !first.carriedFish().isEmpty();
            sawCarry[0] |= station.dockhand() != null && station.dockhand().hasCargo();
            test.assertTrue(
                    second != null
                            && !second.docked()
                            && (!second.hasClaimedCatch() || second.lastClaimedSeed() != slowSeed),
                    "The independently returned catch is secured while the other boat is genuinely still away");
            if (station.storedFish() > 0) {
                test.assertTrue(
                        sawFirstCargo[0] && sawCarry[0] && first.carriedFish().isEmpty(),
                        "The first boat, then the walking dockhand, then station storage own the same physical catch");
                test.assertTrue(
                        !station.awaitingCollection(),
                        "Collecting one boat does not wait for the rest of the fleet; status=" + station.status()
                                + ", trip=" + station.tripTicks() + "/" + station.tripDuration() + ", collecting="
                                + station.awaitingCollection());
                if (firstStoredAtTripTick[0] < 0) firstStoredAtTripTick[0] = station.tripTicks();
                // A bounded survey refresh can briefly pause the licence on this exact tick.
                // Require actual subsequent voyage progress within the original test deadline,
                // while continuing to prove that the second boat is away and custody is intact.
                if (station.active() && station.tripTicks() > firstStoredAtTripTick[0]) test.complete();
            }
        });
    }

    private static NbtCompound plan(FisheryTrip trip) {
        NbtCompound n = new NbtCompound();
        n.putLongArray(
                "Route", trip.route().stream().mapToLong(BlockPos::asLong).toArray());
        n.putLong("Seed", trip.seed());
        n.putInt("Departure", trip.departure());
        n.putInt("Outward", trip.outwardTicks());
        n.putInt("PauseAt", trip.pauseAfterTicks());
        n.putInt("Pause", trip.pauseTicks());
        n.putInt("Fishing", trip.fishingTicks());
        n.putInt("Return", trip.returnTicks());
        return n;
    }
}
