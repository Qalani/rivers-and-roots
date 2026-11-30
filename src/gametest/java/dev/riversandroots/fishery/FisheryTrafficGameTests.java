package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.Vec3d;

/** Crowded, real five-berth traffic: progress, one contact reaction and physical recovery. */
public final class FisheryTrafficGameTests implements FabricGameTest {
    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_clearance_padding_escape",
            skyAccess = true,
            tickLimit = 100)
    public void aPhysicallyClearGapRemainsNavigableWhileUnmooredNeighboursFinishTheirCollisionCooldown(
            TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 4);
        var station = fixture.fishery();
        var world = test.getWorld();
        world.setBlockState(fixture.table().getPos(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        station.service(world, new FisheryManager.RuntimeState());
        var boats = station.loadedSkiffs();
        Vec3d core = Vec3d.of(station.getPos());
        for (var b : boats) b.drivePose(pose(Vec3d.of(b.berthPos().south()).add(.5, .91, .5)), true);
        FisherySkiffEntity traveller = null;
        for (var boat : boats) {
            NbtCompound nbt = new NbtCompound();
            boat.writeCustomDataToNbt(nbt);
            NbtCompound quiet = new NbtCompound();
            quiet.putInt("Cooldown", 2400);
            nbt.put("FisherySocial", quiet);
            nbt.putInt("CollisionVariant", 0);
            nbt.putInt("CollisionAge", 68);
            nbt.putInt("CollisionCooldown", 70);
            if (boat.fleetSlot() == 0) {
                traveller = boat;
                boat.setPosition(core.add(2.228249317, -.086594593, 2.301920991));
                nbt.putBoolean("SkiffDocked", false);
                nbt.putBoolean("Moored", false);
                nbt.putDouble("RouteOffsetX", .041409762);
                nbt.putDouble("RouteOffsetZ", -.188550577);
            } else if (boat.fleetSlot() == 1) {
                // This neighbour is physically present but has not yet tied its mooring rope.
                nbt.putBoolean("SkiffDocked", false);
                nbt.putBoolean("Moored", false);
            } else if (boat.fleetSlot() == 2) {
                boat.setPosition(core.add(3.029941708, -.101995762, 2.500518688));
                nbt.putBoolean("SkiffDocked", false);
                nbt.putBoolean("Moored", false);
            }
            boat.readCustomDataFromNbt(nbt);
        }
        test.assertTrue(traveller != null, "The saved crowded dock has its original returning hull");
        var boat = traveller;
        Vec3d initial = boat.getPos(), blocked = core.add(2.132352287, -.085775653, 2.491221898);
        boat.insertCargo(new ItemStack(Items.COD, 3));
        int progress = 1854;
        for (int frame = 0; frame < 60; frame++) {
            Vec3d before = boat.getPos();
            if (boat.drivePose(pose(blocked), false)) progress++;
            test.assertTrue(
                    boat.getPos().distanceTo(before) < .066,
                    "Passing the real gap never teleports or accelerates the hull");
            for (var other : boats)
                if (other != boat)
                    test.assertFalse(
                            boat.getBoundingBox().intersects(other.getBoundingBox()),
                            "The gap is physically usable without ghosting through a neighbour");
            for (var hull : boats) hull.tick();
        }
        test.assertTrue(
                progress > 1854 && boat.getPos().distanceTo(initial) > .2,
                "Search-only comfort padding must not trap a real hull in a clear gap; progress=" + progress
                        + ", relative=" + boat.getPos().subtract(core));
        test.assertTrue(
                boat.carriedFish().getCount() == 3 && !boat.hasClaimedCatch() && !boat.collisionActive(),
                "The local escape preserves real cargo and completes during the existing collision cooldown");
        boats.forEach(FisherySkiffEntity::discard);
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_unplanned_displaced_hull",
            skyAccess = true,
            tickLimit = 600)
    public void aDisplacedSavedHullWithoutAPlanSailsHomeBeforeTheFleetCanRestart(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 5);
        var station = fixture.fishery();
        var world = test.getWorld();
        world.setBlockState(fixture.table().getPos(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        station.service(world, new FisheryManager.RuntimeState());
        var boats = station.loadedSkiffs();
        for (var b : boats) b.drivePose(pose(Vec3d.of(b.berthPos().south()).add(.5, .91, .5)), true);
        var boat = boats.stream().filter(b -> b.fleetSlot() == 0).findFirst().orElseThrow();
        Vec3d home = Vec3d.of(boat.berthPos().south()).add(.5, .91, .5);
        boat.setPosition(home.add(0, 0, 1.2));
        boat.setHealth(13);
        NbtCompound saved = new NbtCompound();
        boat.writeCustomDataToNbt(saved);
        saved.putBoolean("SkiffDocked", false);
        saved.putBoolean("Moored", false);
        saved.putDouble("RouteOffsetZ", 1.2);
        saved.putBoolean("RecoveringBerth", true);
        NbtCompound quiet = new NbtCompound();
        quiet.putInt("Cooldown", 2400);
        saved.put("FisherySocial", quiet);
        boat.readCustomDataFromNbt(saved);
        final Vec3d[] previous = {boat.getPos()};
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    station.boatTrips().isEmpty(),
                    "The test retains the real idle fleet, with no hidden replacement voyage");
            test.assertTrue(
                    boat.getPos().distanceTo(previous[0]) < .11,
                    "An unplanned recovery physically sails rather than teleporting");
            previous[0] = boat.getPos();
            for (var other : boats)
                if (other != boat)
                    test.assertFalse(
                            boat.getBoundingBox().intersects(other.getBoundingBox()),
                            "An idle recovery retains physical hull separation");
            if (boat.docked() && boat.getPos().squaredDistanceTo(home) < .02) {
                test.assertTrue(
                        boat.getHealth() == 13
                                && !boat.hasClaimedCatch()
                                && station.loadedSkiffs().contains(boat),
                        "The same persistent hull returns with its health, without replacement or an invented catch");
                test.complete();
            }
        });
        test.runAtTick(
                590,
                () -> test.assertTrue(
                        false,
                        "The idle fleet must recover an unplanned saved hull instead of waiting forever for it; relative="
                                + boat.getPos().subtract(home)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_displaced_berth_cycle",
            skyAccess = true,
            tickLimit = 2200)
    public void threeDisplacedReturningBoatsClearEachOthersBerthsWithoutRepeatingADockLoop(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 5);
        var station = fixture.fishery();
        var world = test.getWorld();
        world.setBlockState(fixture.table().getPos(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        station.service(world, new FisheryManager.RuntimeState());
        var boats = station.loadedSkiffs();
        Vec3d core = Vec3d.of(station.getPos());
        for (var boat : boats)
            boat.drivePose(pose(Vec3d.of(boat.berthPos().south()).add(.5, .91, .5)), true);
        for (var boat : boats) {
            Vec3d home = Vec3d.of(boat.berthPos().south()).add(.5, .91, .5);
            NbtCompound nbt = new NbtCompound();
            boat.writeCustomDataToNbt(nbt);
            NbtCompound quiet = new NbtCompound();
            quiet.putInt("Cooldown", 2400);
            nbt.put("FisherySocial", quiet);
            if (boat.fleetSlot() < 3) {
                double displacedX = boat.fleetSlot() == 0 ? 1.5 : boat.fleetSlot() == 1 ? 2.5 : .5;
                Vec3d actual = core.add(displacedX, -.09, 2.5);
                nbt.putBoolean("SkiffDocked", false);
                nbt.putBoolean("Moored", false);
                nbt.putDouble("RouteOffsetX", actual.x - home.x);
                nbt.putDouble("RouteOffsetZ", 0);
                boat.setPosition(actual);
            }
            boat.readCustomDataFromNbt(nbt);
        }
        final int[] contacts = {0};
        final boolean[] lastContact = new boolean[5];
        test.runAtEveryTick(() -> {
            for (var boat : boats) {
                Vec3d home = Vec3d.of(boat.berthPos().south()).add(.5, .91, .5), before = boat.getPos();
                if (boat.fleetSlot() < 3) boat.drivePose(pose(home), true);
                test.assertTrue(
                        boat.getPos().distanceTo(before) < .11, "Crowded recovery is continuous, never a teleport");
                if (boat.collisionActive() && !lastContact[boat.fleetSlot()]) contacts[0]++;
                lastContact[boat.fleetSlot()] = boat.collisionActive();
            }
            for (int a = 0; a < boats.size(); a++)
                for (int b = a + 1; b < boats.size(); b++)
                    test.assertFalse(
                            boats.get(a)
                                    .getBoundingBox()
                                    .intersects(boats.get(b).getBoundingBox()),
                            "The three-way queue remains physically solid");
            if (test.getTick() == 100)
                for (var boat : boats) {
                    NbtCompound nbt = new NbtCompound();
                    boat.writeCustomDataToNbt(nbt);
                    boat.readCustomDataFromNbt(nbt);
                }
            if (boats.stream()
                    .allMatch(b -> b.docked()
                            && b.getPos()
                                            .squaredDistanceTo(
                                                    Vec3d.of(b.berthPos().south())
                                                            .add(.5, .91, .5))
                                    < .02)) {
                test.assertTrue(
                        contacts[0] > 0 && contacts[0] <= 12,
                        "A few distinct contact reactions resolve instead of an endless chain of falls");
                test.complete();
            }
        });
        test.runAtTick(
                2190,
                () -> test.assertTrue(
                        false,
                        "Displaced returners must clear the cyclic berth queue; contacts=" + contacts[0] + "; "
                                + trace(station)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_five_boat_traffic",
            skyAccess = true,
            tickLimit = 15000)
    public void fiveBoatsKeepIndividualProgressAndCompleteRepeatedVoyages(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 5);
        var station = fixture.fishery();
        var world = test.getWorld();
        world.random.setSeed(1240);
        Map<UUID, Float> previous = new HashMap<>();
        Map<UUID, Integer> lastAdvance = new HashMap<>();
        Map<UUID, Set<Long>> receipts = new HashMap<>();
        test.runAtEveryTick(() -> {
            if (test.getTick() < 40 || test.getTick() % 20 != 0) return;
            var boats = station.loadedSkiffs();
            test.assertTrue(boats.size() == 5, "All five physical dock slots retain their own live hull");
            for (int a = 0; a < boats.size(); a++)
                for (int b = a + 1; b < boats.size(); b++)
                    test.assertFalse(
                            boats.get(a)
                                    .getBoundingBox()
                                    .intersects(boats.get(b).getBoundingBox()),
                            "Busy dock traffic never overlaps real hulls");
            var data = station.createNbt(world.getRegistryManager()).getList("FleetMembers", NbtElement.COMPOUND_TYPE);
            for (int n = 0; n < data.size(); n++) {
                NbtCompound member = data.getCompound(n);
                UUID id = member.getUuid("Entity");
                float progress = member.getFloat("PlanProgress");
                Float before = previous.put(id, progress);
                if (before == null
                        || progress != before
                        || !station.active()
                        || member.getBoolean("Settled")
                        || member.contains("RecoveryTrip")) lastAdvance.put(id, (int) test.getTick());
                test.assertTrue(
                        test.getTick() - lastAdvance.getOrDefault(id, (int) test.getTick()) < 650,
                        "A busy skiff must not repeat the same blocked voyage tick; " + trace(station));
            }
            for (var boat : boats)
                if (boat.hasClaimedCatch())
                    receipts.computeIfAbsent(boat.getUuid(), unused -> new HashSet<>())
                            .add(boat.lastClaimedSeed());
            if (boats.stream()
                    .allMatch(b -> receipts.getOrDefault(b.getUuid(), Set.of()).size() >= 2)) {
                test.assertTrue(
                        station.storedFish() > 0, "Repeated real voyages are followed by real dockhand deliveries");
                RiversAndRoots.LOGGER.info(
                        "RR_FIVE_BOAT_TRAFFIC_PASS tick={} receipts={}",
                        test.getTick(),
                        receipts.values().stream().mapToInt(Set::size).sum());
                test.complete();
            }
        });
        test.runAtTick(
                14990,
                () -> test.assertTrue(
                        false, "Five independent boats must finish two actual voyages each; " + trace(station)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_final_contact_reaction",
            skyAccess = true,
            tickLimit = 100)
    public void finalApproachContactPlaysBothReactionsOnceThenRecoversToItsOwnBerth(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 4);
        var station = fixture.fishery();
        var world = test.getWorld();
        world.setBlockState(fixture.table().getPos(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        station.service(world, new FisheryManager.RuntimeState());
        var boats = station.loadedSkiffs();
        Vec3d core = Vec3d.of(station.getPos());
        FisherySkiffEntity traveller = null, neighbour = null;
        for (var boat : boats)
            boat.drivePose(pose(Vec3d.of(boat.berthPos().south()).add(.5, .91, .5)), true);
        for (var boat : boats) {
            NbtCompound nbt = new NbtCompound();
            boat.writeCustomDataToNbt(nbt);
            NbtCompound quiet = new NbtCompound();
            quiet.putInt("Cooldown", 2400);
            nbt.put("FisherySocial", quiet);
            if (boat.berthPos().getX() == station.getPos().getX()) {
                traveller = boat;
                nbt.putBoolean("SkiffDocked", false);
                nbt.putBoolean("Moored", false);
                boat.setPosition(core.add(2.22, -.09, 2.5));
            } else if (boat.berthPos().getX() == station.getPos().getX() + 1) neighbour = boat;
            else if (boat.berthPos().getX() == station.getPos().getX() + 2) {
                nbt.putBoolean("SkiffDocked", false);
                nbt.putBoolean("Moored", false);
                boat.setPosition(core.add(3.05, -.09, 2.5));
            }
            boat.readCustomDataFromNbt(nbt);
        }
        test.assertTrue(
                traveller != null && neighbour != null,
                "The dock row contains the returning hull and its tied neighbour");
        var boat = traveller;
        var tied = neighbour;
        boat.insertCargo(new ItemStack(Items.COD, 3));
        Vec3d blocked = core.add(2.15, -.09, 2.5), home = core.add(.5, -.09, 2.5);
        int reactions = 0;
        boolean previouslyReacting = false, saved = false;
        for (int frame = 0; frame < 800; frame++) {
            Vec3d before = boat.getPos();
            boat.drivePose(pose(blocked), true);
            if (boat.collisionActive() && !previouslyReacting) {
                reactions++;
                test.assertTrue(
                        tied.collisionActive() && boat.collisionVariant() != tied.collisionVariant(),
                        "Actual contact still gives both operators different bump-and-tumble reactions");
            }
            previouslyReacting = boat.collisionActive();
            test.assertTrue(boat.getPos().distanceTo(before) < .11, "Recovery moves continuously without teleporting");
            for (var other : boats)
                if (other != boat)
                    test.assertFalse(
                            boat.getBoundingBox().intersects(other.getBoundingBox()),
                            "Contact and recovery retain solid hulls");
            if (!saved && frame > 12 && boat.collisionActive()) {
                NbtCompound nbt = new NbtCompound();
                boat.writeCustomDataToNbt(nbt);
                boat.readCustomDataFromNbt(nbt);
                saved = true;
            }
            if (boat.docked() && boat.getPos().squaredDistanceTo(home) < .01) {
                test.assertTrue(
                        reactions == 1 && saved,
                        "One playful contact is followed by durable recovery, never endless repeated falls; reactions="
                                + reactions + ", saved=" + saved);
                test.assertTrue(
                        boat.carriedFish().getCount() == 3 && !boat.hasClaimedCatch(),
                        "A bump preserves cargo and cannot mint a catch receipt");
                boats.forEach(FisherySkiffEntity::discard);
                test.complete();
                return;
            }
            for (var hull : boats) hull.tick();
        }
        test.assertTrue(
                false,
                "The contact must finish and the traveller must recover to its own berth; "
                        + boat.getPos().subtract(core));
    }

    private static FisheryAnimation.Pose pose(Vec3d at) {
        return new FisheryAnimation.Pose(at, 180, -20, 18, false, true, 0, .96F);
    }

    private static String trace(SustainableFisheryBlockEntity station) {
        var data = station.createNbt(station.getWorld().getRegistryManager())
                .getList("FleetMembers", NbtElement.COMPOUND_TYPE);
        StringBuilder out = new StringBuilder("status=" + station.status() + ", fleet=");
        Vec3d core = Vec3d.of(station.getPos());
        for (int n = 0; n < data.size(); n++) {
            var member = data.getCompound(n);
            var boat = station.loadedSkiffs().stream()
                    .filter(s -> s.getUuid().equals(member.getUuid("Entity")))
                    .findFirst()
                    .orElse(null);
            if (boat == null) continue;
            NbtCompound saved = new NbtCompound();
            boat.writeCustomDataToNbt(saved);
            var trip = station.boatTrips().stream()
                    .filter(t -> t.seed() == member.getLong("PlanSeed"))
                    .findFirst()
                    .orElse(null);
            out.append(" [slot=")
                    .append(boat.fleetSlot())
                    .append(",progress=")
                    .append(member.getFloat("PlanProgress"))
                    .append('/')
                    .append(trip == null ? 0 : trip.returnEnd())
                    .append(",pos=")
                    .append(boat.getPos().subtract(core))
                    .append(",target=")
                    .append(
                            trip == null
                                    ? "none"
                                    : FisheryAnimation.pose(trip, member.getFloat("PlanProgress") + 1)
                                            .position()
                                            .subtract(core))
                    .append(",offset=")
                    .append(saved.getDouble("RouteOffsetX"))
                    .append('/')
                    .append(saved.getDouble("RouteOffsetZ"))
                    .append(",recovering=")
                    .append(saved.getBoolean("RecoveringBerth"))
                    .append(",bump=")
                    .append(boat.collisionActive())
                    .append("]");
        }
        return out.toString();
    }
}
