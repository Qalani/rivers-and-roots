package dev.riversandroots.fishery;

import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/** Old working-fleet fixtures explicitly supply the same physical craft and workers as players now do. */
final class FisheryTestProvisioning {
    private FisheryTestProvisioning() {}

    static void supply(TestContext test, SustainableFisheryBlockEntity station) {
        ServerWorld world = test.getWorld();
        if (station.dockhand() == null)
            test.assertTrue(
                    station.installWorker(new ItemStack(FisheryContent.CREW_ITEM)),
                    "Supply a crafted dockhand to the fixture");
        Direction facing = station.getCachedState().get(SustainableFisheryBlock.FACING);
        for (BlockPos berth : FisheryUpgrades.berthPositions(world, station.getPos(), station.getCachedState())) {
            if (station.loadedSkiffs().stream().anyMatch(h -> berth.equals(h.berthPos()))) continue;
            placeCrewed(test, berth.offset(facing), facing);
        }
        station.adoptNearbyCraft(world);
    }

    static FisherySkiffEntity placeCrewed(TestContext test, BlockPos launch, Direction facing) {
        return place(test, launch, facing, false);
    }

    static FisherySkiffEntity placeTransportCrewed(TestContext test, BlockPos launch, Direction facing) {
        return place(test, launch, facing, true);
    }

    private static FisherySkiffEntity place(TestContext test, BlockPos launch, Direction facing, boolean transport) {
        var hull = (transport ? FisheryEntities.TRANSPORT_SKIFF : FisheryEntities.SKIFF).create(test.getWorld());
        test.assertTrue(hull != null, "The registered craft creates a real hull");
        hull.prepareUncrewed();
        test.assertTrue(
                hull.installCrew(new ItemStack(FisheryContent.CREW_ITEM)),
                "A separate crafted crew fills the empty seat once");
        hull.refreshPositionAndAngles(
                launch.getX() + .5, launch.getY() + .91, launch.getZ() + .5, FisheryFleet.yaw(facing), 0);
        test.assertTrue(test.getWorld().spawnEntity(hull), "The physically supplied hull enters the world");
        return hull;
    }
}
