package dev.riversandroots.fishery;

import static dev.riversandroots.fishery.CarrierHutGameTests.arena;
import static dev.riversandroots.fishery.CarrierHutGameTests.carried;
import static dev.riversandroots.fishery.CarrierHutGameTests.count;
import static dev.riversandroots.fishery.CarrierHutGameTests.hirer;
import static dev.riversandroots.fishery.CarrierHutGameTests.hut;
import static dev.riversandroots.fishery.CarrierHutGameTests.set;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Carrier's Hut Coglings in each other's way, and in a player's: they make room, pass, wait and never walk through. */
public final class CarrierTrafficGameTests implements FabricGameTest {
    private static ChestBlockEntity chest(TestContext test, int x, int z, Direction facing) {
        BlockPos pos = test.getAbsolutePos(new BlockPos(x, 2, z));
        test.getWorld().setBlockState(pos, Blocks.CHEST.getDefaultState().with(ChestBlock.FACING, facing));
        return (ChestBlockEntity) test.getWorld().getBlockEntity(pos);
    }

    /** No two Coglings ever stand inside one another, except a hug, which is close by design. */
    private static void apart(TestContext test, List<FisheryDockhandEntity> all) {
        for (int i = 0; i < all.size(); i++)
            for (int j = i + 1; j < all.size(); j++) {
                var a = all.get(i);
                var b = all.get(j);
                if (a.socialActive() && a.socialType() == FisherySocialState.HUG) continue;
                double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
                test.assertTrue(
                        Math.abs(dx) >= .24 || Math.abs(dz) >= .24,
                        "Coglings walk round each other, not through: " + a.getCrewNickname() + " ["
                                + a.porter().debug() + " social " + a.socialType() + "] and "
                                + b.getCrewNickname() + " [" + b.porter().debug() + " social " + b.socialType()
                                + "] at " + test.getRelative(a.getPos()) + " / " + test.getRelative(b.getPos()));
            }
    }

    /**
     * Hut B's three Coglings stand shoulder to shoulder on its doorstep; hut A's Cogling walks straight up to it
     * with a load. It asks them to make room, they do, it hands the load in, and they all go back to their places.
     */
    private void doorwayCrowd(TestContext test, int forced) {
        var world = test.getWorld();
        arena(test);
        var chestB = chest(test, 3, 1, Direction.SOUTH);
        var b = hut(test, 3, 2, Direction.SOUTH);
        set(test, 3, 2, 7, Blocks.AIR.getDefaultState());
        set(test, 3, 3, 7, Blocks.STONE.getDefaultState());
        var chestA = chest(test, 3, 7, Direction.NORTH);
        var a = hut(test, 3, 6, Direction.NORTH);
        test.assertTrue(a.storage() != null && b.storage() != null, "Both huts back onto a chest");
        test.assertTrue(a.link(world, b) == null, "Hut A carries to hut B, straight across");
        test.assertTrue(b.installCrew(hirer(test, b, 3), Hand.MAIN_HAND), "Hut B hires");
        test.assertTrue(b.installCrew(hirer(test, b, 2), Hand.MAIN_HAND), "Hut B hires");
        test.assertTrue(b.installCrew(hirer(test, b, 1), Hand.MAIN_HAND), "Hut B hires three");
        test.assertTrue(a.installCrew(hirer(test, a, 1), Hand.MAIN_HAND), "Hut A hires one");
        chestA.setStack(0, new ItemStack(Items.OAK_LOG, 16));
        CarrierPorter.forcedResponse = forced;
        List<FisheryDockhandEntity> crowd = new ArrayList<>();
        List<Vec3d> homes = new ArrayList<>();
        boolean[] moved = new boolean[3];
        Set<Integer> seen = new HashSet<>();
        int[] started = {-1};
        test.runAtEveryTick(() -> {
            if (crowd.isEmpty()) {
                crowd.addAll(b.loadedPorters(world));
                for (var worker : crowd) homes.add(b.homeSpot(worker.porter().slot()));
            }
            var mine = a.loadedPorters(world);
            List<FisheryDockhandEntity> all = new ArrayList<>(crowd);
            all.addAll(mine);
            apart(test, all);
            int logs = count(chestA, Items.OAK_LOG) + count(chestB, Items.OAK_LOG) + carried(all, Items.OAK_LOG);
            test.assertTrue(logs == 16, "Every log is in a chest or in a Cogling's hands, even when passed over");
            for (var worker : all) {
                if (worker.socialActive()) seen.add(worker.socialType());
                test.assertTrue(
                        world.isSpaceEmpty(worker, worker.getBoundingBox().contract(.05)),
                        "Stepping aside never clips into a wall");
            }
            for (int i = 0; i < crowd.size(); i++)
                if (crowd.get(i).getPos().distanceTo(homes.get(i)) > .25) moved[i] = true;
            if (started[0] < 0 && !mine.isEmpty() && !mine.getFirst().porter().atHome()) started[0] = 1;
            boolean settled = crowd.size() == 3;
            for (int i = 0; i < crowd.size(); i++)
                settled &= crowd.get(i).getPos().distanceTo(homes.get(i)) < .05
                        && !crowd.get(i).hasCargo();
            if (started[0] > 0
                    && count(chestB, Items.OAK_LOG) == 16
                    && mine.size() == 1
                    && mine.getFirst().porter().atHome()
                    && settled) {
                CarrierPorter.forcedResponse = -1;
                test.assertTrue(seen.contains(FisherySocialState.MAKE_WAY), "The newcomer asked for room: " + seen);
                int made = 0;
                for (boolean m : moved) if (m) made++;
                test.assertTrue(made >= 2, "The Coglings in the way stepped aside: " + made);
                if (forced >= 0) test.assertTrue(seen.contains(forced), "They answered as asked: " + seen);
                test.complete();
            }
        });
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "carrier_traffic_doorway",
            skyAccess = true,
            tickLimit = 1600)
    public void aDoorwayCrowdMakesRoomForAnArrivingCogling(TestContext test) {
        doorwayCrowd(test, -1);
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "carrier_traffic_hug",
            skyAccess = true,
            tickLimit = 1600)
    public void aCoglingInTheDoorwayHugsTheNewcomerThenStepsAside(TestContext test) {
        doorwayCrowd(test, FisherySocialState.HUG);
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "carrier_traffic_pass",
            skyAccess = true,
            tickLimit = 1600)
    public void aCoglingInTheDoorwayTakesTheLoadInWithNothingLost(TestContext test) {
        doorwayCrowd(test, FisherySocialState.PASS_LOAD);
    }

    /** A one-block lane between two huts: stone on both sides, so nobody can step round anybody. */
    private static void lane(TestContext test) {
        arena(test);
        for (int x = 2; x <= 5; x++) for (int y = 2; y <= 3; y++) set(test, x, y, 2, Blocks.STONE.getDefaultState());
        for (int x = 1; x <= 6; x++)
            for (int z = 4; z <= 6; z++)
                for (int y = 2; y <= 3; y++) set(test, x, y, z, Blocks.STONE.getDefaultState());
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "carrier_traffic_player",
            skyAccess = true,
            tickLimit = 2400)
    public void aCoglingWaitsForAPlayerInItsWayAndNeverWalksThroughThem(TestContext test) {
        var world = test.getWorld();
        lane(test);
        // Wall off the row behind the huts too, so the lane is the only way and the Cogling cannot walk round.
        for (int x = 2; x <= 5; x++) for (int y = 2; y <= 3; y++) set(test, x, y, 1, Blocks.STONE.getDefaultState());
        var chestA = chest(test, 1, 1, Direction.SOUTH);
        var chestB = chest(test, 6, 1, Direction.SOUTH);
        var a = hut(test, 1, 2, Direction.SOUTH);
        var b = hut(test, 6, 2, Direction.SOUTH);
        test.assertTrue(a.link(world, b) == null, "The huts link along the lane");
        test.assertTrue(a.installCrew(hirer(test, a, 1), Hand.MAIN_HAND), "Hut A hires");
        chestA.setStack(0, new ItemStack(Items.COBBLESTONE, 16));
        var player = test.createMockCreativeServerPlayerInWorld();
        Vec3d standing = test.getAbsolute(new Vec3d(3.5, 2, 3.5));
        player.refreshPositionAndAngles(standing.x, standing.y, standing.z, 0, 0);
        // The player stands in the lane until the Cogling has waited in front of them for longer than it would
        // wait for a mob, then steps up onto the wall. Counting the wait, not the clock, keeps a slow start fair.
        int[] tick = {0}, waited = {0}, released = {-1};
        boolean[] named = {false}, asked = {false};
        test.runAtEveryTick(() -> {
            tick[0]++;
            var crew = a.loadedPorters(world);
            if (crew.isEmpty()) return;
            var worker = crew.getFirst();
            test.assertTrue(
                    count(chestA, Items.COBBLESTONE)
                                    + count(chestB, Items.COBBLESTONE)
                                    + carried(crew, Items.COBBLESTONE)
                            == 16,
                    "Nothing is lost while waiting");
            if (released[0] < 0) {
                player.refreshPositionAndAngles(standing.x, standing.y, standing.z, 0, 0);
                test.assertFalse(
                        worker.getBoundingBox().contract(.02, 0, .02).intersects(player.getBoundingBox()),
                        "A Cogling never walks through a player");
                if (worker.hasCargo() && !worker.walkingNow() && worker.squaredDistanceTo(player) < 1) waited[0]++;
                if (a.detail().contains("step aside")) named[0] = true;
                if (worker.socialActive() && worker.socialType() == FisherySocialState.MAKE_WAY) asked[0] = true;
                test.assertTrue(tick[0] < 1600, "It reached the player and waited: " + waited[0]);
                if (waited[0] > CarrierPorter.SQUEEZE_MOB + 60) {
                    test.assertTrue(named[0], "The hut says who is in the way: " + a.detail());
                    test.assertTrue(asked[0], "It asked the player to step aside");
                    // The player steps up onto the wall, out of the lane.
                    Vec3d wall = test.getAbsolute(new Vec3d(3.5, 4, 4.5));
                    player.refreshPositionAndAngles(wall.x, wall.y, wall.z, 0, 0);
                    released[0] = tick[0];
                }
            }
            if (released[0] > 0
                    && count(chestB, Items.COBBLESTONE) == 16
                    && worker.porter().atHome()) {
                player.networkHandler.disconnect(Text.literal("Carrier traffic fixture complete"));
                test.complete();
            }
        });
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "carrier_traffic_head_on",
            skyAccess = true,
            tickLimit = 2400)
    public void twoCoglingsMeetingHeadOnInALaneKeepRightAndPass(TestContext test) {
        var world = test.getWorld();
        lane(test);
        var chestA = chest(test, 1, 1, Direction.SOUTH);
        var chestB = chest(test, 6, 1, Direction.SOUTH);
        var a = hut(test, 1, 2, Direction.SOUTH);
        var b = hut(test, 6, 2, Direction.SOUTH);
        test.assertTrue(a.link(world, b) == null, "The huts link along the lane");
        a.setFilter(CargoFilter.of(new ItemStack(Items.OAK_LOG)));
        a.setReturnFilter(CargoFilter.of(new ItemStack(Items.COBBLESTONE)));
        test.assertTrue(a.installCrew(hirer(test, a, 2), Hand.MAIN_HAND), "Hut A hires");
        test.assertTrue(a.installCrew(hirer(test, a, 1), Hand.MAIN_HAND), "Hut A hires two");
        chestA.setStack(0, new ItemStack(Items.OAK_LOG, 32));
        chestB.setStack(0, new ItemStack(Items.COBBLESTONE, 32));
        boolean[] met = {false};
        test.runAtEveryTick(() -> {
            var crew = a.loadedPorters(world);
            apart(test, crew);
            test.assertTrue(
                    count(chestA, Items.OAK_LOG) + count(chestB, Items.OAK_LOG) + carried(crew, Items.OAK_LOG) == 32,
                    "Every log is accounted for");
            test.assertTrue(
                    count(chestA, Items.COBBLESTONE)
                                    + count(chestB, Items.COBBLESTONE)
                                    + carried(crew, Items.COBBLESTONE)
                            == 32,
                    "Every cobblestone is accounted for");
            if (crew.size() == 2) {
                var one = crew.get(0).porter();
                var two = crew.get(1).porter();
                if (one.walking()
                        && two.walking()
                        && one.heading().dotProduct(two.heading()) < -.5
                        && crew.get(0).squaredDistanceTo(crew.get(1)) < 1) met[0] = true;
                for (var worker : crew)
                    test.assertTrue(
                            world.isSpaceEmpty(worker, worker.getBoundingBox().contract(.05)),
                            "Keeping right never clips the lane's walls");
            }
            if (count(chestB, Items.OAK_LOG) == 32
                    && count(chestA, Items.COBBLESTONE) == 32
                    && crew.size() == 2
                    && crew.stream().allMatch(w -> w.porter().atHome() && !w.hasCargo())) {
                test.assertTrue(met[0], "The two really met head on in the lane");
                test.complete();
            }
        });
    }
}
