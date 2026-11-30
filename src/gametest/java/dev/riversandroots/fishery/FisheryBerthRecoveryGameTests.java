package dev.riversandroots.fishery;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.Vec3d;

/** Reproduces a curved final target caught behind an already moored neighbouring hull. */
public final class FisheryBerthRecoveryGameTests implements FabricGameTest {
    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_blocked_final_berth",
            skyAccess = true,
            tickLimit = 100)
    public void finalCurveInsideMooredNeighbourRecoversPhysicallyAndKeepsTheOriginalReturnClock(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 4);
        var world = test.getWorld();
        var station = fixture.fishery();
        // This test alone drives the physical poses; removing the table prevents unrelated new voyages.
        world.setBlockState(fixture.table().getPos(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        station.service(world, new FisheryManager.RuntimeState());
        var boats = station.loadedSkiffs();
        test.assertTrue(boats.size() == 4, "The actual four-berth fixture owns four physical hulls");
        Vec3d core = Vec3d.of(station.getPos());
        FisherySkiffEntity returning = null;
        for (var boat : boats) {
            Vec3d home = Vec3d.of(boat.berthPos().south()).add(.5, .91, .5);
            boat.drivePose(new FisheryAnimation.Pose(home, 180, 0, 18, false, false, 0, 1), true);
            NbtCompound saved = new NbtCompound();
            boat.writeCustomDataToNbt(saved);
            NbtCompound quiet = new NbtCompound();
            quiet.putInt("Cooldown", 2400);
            saved.put("FisherySocial", quiet);
            if (boat.berthPos().getX() == station.getPos().getX()) {
                returning = boat;
                saved.putBoolean("SkiffDocked", false);
                saved.putBoolean("Moored", false);
                saved.putDouble("RouteOffsetX", .04140976174839283);
                saved.putDouble("RouteOffsetZ", -.18855057715128576);
                boat.setPosition(core.add(2.228249317035079, -.08659459337644648, 2.3019209913909435));
            } else if (boat.berthPos().getX() == station.getPos().getX() + 2) {
                // The other returning hull leaves the same narrow, physically clear gap as the failure trace.
                saved.putBoolean("SkiffDocked", false);
                saved.putBoolean("Moored", false);
                boat.setPosition(core.add(3.0299417078495026, -.10199576204247052, 2.5005186884664));
            }
            boat.readCustomDataFromNbt(saved);
        }
        test.assertTrue(returning != null, "The central mooring identifies the affected returning boat");
        var boat = returning;
        boat.insertCargo(new ItemStack(Items.COD, 3));
        Vec3d home = core.add(.5, -.09, 2.5);
        Vec3d blockedCurve = core.add(2.1323522869497538, -.08577565253690977, 2.4912218984682113);
        int progress = 1854, returnArrival = 1913, returnEnd = 2013;
        boolean savedDuringRecovery = false, reachedBeforeDeadline = false;
        for (int frame = 0; frame < 600; frame++) {
            Vec3d before = boat.getPos();
            Vec3d planned = progress < returnArrival ? blockedCurve : home;
            var pose = new FisheryAnimation.Pose(planned, 180, -20, 18, false, true, 0, .96F);
            boolean advanced = boat.drivePose(pose, progress >= returnEnd);
            if (advanced && progress < returnEnd) progress++;
            test.assertTrue(
                    boat.getPos().distanceTo(before) <= .066,
                    "Every detour step is physical cruising motion, never a teleport to the berth");
            for (var other : boats)
                if (other != boat)
                    test.assertFalse(
                            boat.getBoundingBox().intersects(other.getBoundingBox()),
                            "Recovery preserves hull separation, including the narrow gap between the two neighbours");
            if (boat.getPos().squaredDistanceTo(home) < .001 && progress < returnEnd) {
                reachedBeforeDeadline = true;
                test.assertFalse(boat.docked(), "An early physical arrival waits for the existing return clock");
            }
            test.assertTrue(
                    boat.carriedFish().getCount() == 3 && !boat.hasClaimedCatch(),
                    "A clearance manoeuvre cannot alter cargo or create an earned-catch receipt");
            if (!savedDuringRecovery
                    && frame > 12
                    && boat.getPos().distanceTo(core.add(2.228249317035079, -.08659459337644648, 2.3019209913909435))
                            > .25) {
                NbtCompound saved = new NbtCompound();
                boat.writeCustomDataToNbt(saved);
                if (saved.getBoolean("RecoveringBerth")) {
                    boat.readCustomDataFromNbt(saved);
                    savedDuringRecovery = true;
                }
            }
            if (boat.docked() && boat.getPos().squaredDistanceTo(home) < .001) {
                test.assertTrue(
                        progress == returnEnd && savedDuringRecovery && reachedBeforeDeadline,
                        "The recovered hull waits through its original timing, resumes across reload and then moors at its own berth");
                boats.forEach(FisherySkiffEntity::discard);
                test.complete();
                return;
            }
            boat.tick();
        }
        boats.forEach(FisherySkiffEntity::discard);
        test.assertTrue(
                false,
                "A blocked final curve must recover around the tied neighbour; relative="
                        + boat.getPos().subtract(core) + ", progress=" + progress + "/" + returnEnd);
    }
}
