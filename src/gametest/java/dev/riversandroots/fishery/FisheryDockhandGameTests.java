package dev.riversandroots.fishery;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;

/** Tests actual entity movement and inventory handoffs; no simulated visual-only catches. */
public final class FisheryDockhandGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_ALL | Block.FORCE_STATE;

    record Fixture(
            BlockPos core,
            SustainableFisheryBlockEntity station,
            FisheryDockhandEntity worker,
            FisherySkiffEntity skiff,
            BlockPos berth) {}

    static Fixture setup(TestContext test, Direction facing, int x, int z, boolean outerBerth) {
        var world = test.getWorld();
        BlockPos core = test.getAbsolutePos(new BlockPos(x, 6, z));
        for (int dx = -5; dx <= 5; dx++)
            for (int dz = -5; dz <= 5; dz++) {
                world.setBlockState(core.add(dx, -2, dz), Blocks.STONE.getDefaultState(), FLAGS);
                world.setBlockState(core.add(dx, -1, dz), Blocks.WATER.getDefaultState(), FLAGS);
                for (int dy = 0; dy <= 3; dy++)
                    world.setBlockState(core.add(dx, dy, dz), Blocks.AIR.getDefaultState(), FLAGS);
            }
        world.setBlockState(core.down(), Blocks.STONE.getDefaultState(), FLAGS);
        world.setBlockState(
                core,
                FisheryContent.FISHERIES.getFirst().getDefaultState().with(SustainableFisheryBlock.FACING, facing),
                FLAGS);
        BlockPos landing = core.offset(facing).down();
        module(test, landing, FisheryContent.LANDING, facing);
        for (Direction side : new Direction[] {facing.rotateYClockwise(), facing.rotateYCounterclockwise()})
            for (int n = 1; n <= 2; n++) module(test, landing.offset(side, n), FisheryContent.DOCK, facing);
        // Verify the complete canopy assembly also leaves sufficient headroom along the entrance.
        module(test, core.up(), FisheryContent.SCANNER, facing);
        SustainableFisheryBlockEntity station = (SustainableFisheryBlockEntity) world.getBlockEntity(core);
        FisheryTestProvisioning.supply(test, station);
        FisheryDockhandEntity worker = station.dockhand();
        BlockPos berth = outerBerth ? landing.offset(facing.rotateYClockwise(), 2) : landing;
        FisherySkiffEntity skiff = station.loadedSkiffs().stream()
                .filter(s -> berth.equals(s.berthPos()))
                .findFirst()
                .orElse(null);
        test.assertTrue(
                worker != null && skiff != null,
                "Physical connected modules create a real worker and each berthed skiff before the survey gate");
        return new Fixture(core, station, worker, skiff, berth);
    }

    private static void module(TestContext test, BlockPos pos, FisheryUpgradeBlock block, Direction facing) {
        test.getWorld()
                .setBlockState(
                        pos,
                        block.getDefaultState()
                                .with(FisheryUpgradeBlock.FACING, facing)
                                .with(
                                        FisheryUpgradeBlock.WATERLOGGED,
                                        block == FisheryContent.LANDING || block == FisheryContent.DOCK),
                        FLAGS);
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "dockhand_all_facings", tickLimit = 100)
    public void outerDocksWalkPickUpCarryAndUnloadInAllFourFacings(TestContext test) {
        int index = 0;
        for (Direction facing : new Direction[] {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            Fixture f = setup(test, facing, 10 + (index % 2) * 18, 10 + (index / 2) * 18, true);
            index++;
            f.skiff.insertCargo(new ItemStack(Items.SALMON, 9));
            test.assertTrue(
                    f.worker.offerCollection(f.skiff, f.berth),
                    "A real docked boat can offer a collection job for " + facing);
            boolean carried = false;
            for (int tick = 0; tick < 480 && f.station.storedFish() < 9; tick++) {
                f.worker.tick();
                if (f.worker.hasCargo()) {
                    carried = true;
                    test.assertTrue(
                            f.skiff.carriedFish().isEmpty() && f.station.storedFish() == 0,
                            "Fish leave the boat exactly once and remain in the worker while walking home");
                    test.assertTrue(
                            f.worker.carriedStack().getCount() == 9,
                            "The visible carried stack contains the exact catch");
                }
                if (tick < 20)
                    test.assertTrue(
                            f.station.storedFish() == 0 && f.skiff.carriedFish().getCount() == 9,
                            "A remote outer boat is not emptied before the worker reaches it");
            }
            test.assertTrue(
                    carried
                            && f.station.storedFish() == 9
                            && !f.worker.hasCargo()
                            && f.skiff.carriedFish().isEmpty(),
                    "Outer dock collection crosses the real step, clears the barrel/canopy, and conserves nine fish for "
                            + facing + "; worker=" + f.worker.getPos() + ", phase=" + f.worker.activity());
            for (int tick = 0; tick < 40; tick++) f.worker.tick();
            test.assertTrue(
                    f.station.storedFish() == 9, "Idle repeat ticks cannot redeposit an already-delivered stack");
        }
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "dockhand_cargo_persistence", tickLimit = 100)
    public void fullStoreRetainsCarriedCatchAndReloadPreservesItsExactStack(TestContext test) {
        Fixture f = setup(test, Direction.NORTH, 20, 20, false);
        for (int slot = 0; slot < f.station.size(); slot++) f.station.setStack(slot, new ItemStack(Items.COD, 64));
        f.skiff.insertCargo(new ItemStack(Items.SALMON, 7));
        f.worker.offerCollection(f.skiff, f.berth);
        for (int tick = 0;
                tick < 360 && (f.worker.activity() != FisheryDockhandEntity.UNLOADING || !f.worker.hasCargo());
                tick++) f.worker.tick();
        test.assertTrue(
                f.worker.hasCargo()
                        && f.worker.carriedStack().getCount() == 7
                        && f.skiff.carriedFish().isEmpty(),
                "Full storage leaves the collected stack in the worker's arms");
        NbtCompound saved = new NbtCompound();
        f.worker.writeCustomDataToNbt(saved);
        FisheryDockhandEntity copy = FisheryEntities.DOCKHAND.create(test.getWorld());
        copy.readCustomDataFromNbt(saved);
        test.assertTrue(
                copy.carriedStack().isOf(Items.SALMON)
                        && copy.carriedStack().getCount() == 7
                        && copy.fleetId().equals(f.worker.fleetId())
                        && copy.ownerPos().equals(f.core),
                "Entity NBT retains exact cargo, owner and fleet generation through unload/reload");
        // Continue the actual original entity: its inventory, rather than a newly minted reward, is delivered.
        f.station.removeStack(0);
        for (int tick = 0; tick < 40; tick++) f.worker.tick();
        test.assertTrue(
                !f.worker.hasCargo()
                        && f.station.getStack(0).isOf(Items.SALMON)
                        && f.station.getStack(0).getCount() == 7,
                "Creating storage space delivers the waiting stack exactly once");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "dockhand_broken_connection", tickLimit = 100)
    public void removedDockStopsTheWalkAndOrphanRetirementDropsCarriedFishOnce(TestContext test) {
        Fixture f = setup(test, Direction.NORTH, 20, 20, true);
        f.skiff.insertCargo(new ItemStack(Items.COD, 5));
        f.worker.offerCollection(f.skiff, f.berth);
        for (int tick = 0; tick < 320 && !f.worker.hasCargo(); tick++) f.worker.tick();
        test.assertTrue(f.worker.hasCargo(), "The worker physically picked up cargo before the route is interrupted");
        BlockPos inner = f.core.north().down().east();
        test.getWorld().setBlockState(inner, Blocks.WATER.getDefaultState(), FLAGS);
        var stranded = f.worker.getPos();
        for (int tick = 0; tick < 100; tick++) f.worker.tick();
        test.assertTrue(
                f.worker.hasCargo()
                        && f.worker.getPos().squaredDistanceTo(stranded) < .01
                        && f.station.storedFish() == 0,
                "A missing dock does not teleport cargo across the water gap or deliver it remotely");
        test.getWorld().setBlockState(f.core, Blocks.AIR.getDefaultState(), FLAGS);
        for (int tick = 0; tick < 85; tick++) f.worker.tick();
        f.worker.retireWithCargo();
        int dropped = test
                .getWorld()
                .getEntitiesByClass(ItemEntity.class, new Box(f.berth).expand(3), item -> item.getStack()
                        .isOf(Items.COD))
                .stream()
                .mapToInt(item -> item.getStack().getCount())
                .sum();
        test.assertTrue(
                dropped == 5 && !f.worker.hasCargo(),
                "Removing the owner releases five actual carried fish exactly once");
        test.complete();
    }
}
