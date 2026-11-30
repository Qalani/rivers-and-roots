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

/** Physical assembly, loaded ownership, disconnection and exact catch preservation. */
public final class FisheryUpgradeGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_ALL | Block.FORCE_STATE;

    private static BlockPos core(TestContext test, Direction facing, int x, int z) {
        var world = test.getWorld();
        BlockPos at = test.getAbsolutePos(new BlockPos(x, 5, z));
        for (int dx = -4; dx <= 4; dx++)
            for (int dz = -4; dz <= 4; dz++) {
                world.setBlockState(at.add(dx, -1, dz), Blocks.STONE.getDefaultState(), FLAGS);
                for (int y = 0; y <= 2; y++)
                    world.setBlockState(at.add(dx, y, dz), Blocks.AIR.getDefaultState(), FLAGS);
            }
        world.setBlockState(
                at,
                FisheryContent.FISHERIES.getFirst().getDefaultState().with(SustainableFisheryBlock.FACING, facing),
                FLAGS);
        return at;
    }

    private static void module(TestContext test, BlockPos pos, FisheryUpgradeBlock block, Direction facing) {
        test.getWorld()
                .setBlockState(
                        pos,
                        block.getDefaultState()
                                .with(FisheryUpgradeBlock.FACING, facing)
                                .with(
                                        FisheryUpgradeBlock.WATERLOGGED,
                                        block == FisheryContent.DOCK || block == FisheryContent.LANDING),
                        FLAGS);
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_modules_layout", tickLimit = 100)
    public void waterLandingsSideChainsTopAndRearSlotsWorkInAllFourFacings(TestContext test) {
        int index = 0;
        for (Direction facing : new Direction[] {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            BlockPos at = core(test, facing, 10 + (index % 2) * 17, 10 + (index / 2) * 17);
            index++;
            BlockPos landing = at.offset(facing).down();
            module(test, landing, FisheryContent.LANDING, facing);
            for (Direction side : new Direction[] {facing.rotateYClockwise(), facing.rotateYCounterclockwise()})
                for (int n = 1; n <= 3; n++) module(test, landing.offset(side, n), FisheryContent.DOCK, facing);
            module(test, at.up(), FisheryContent.SCANNER, facing);
            module(test, at.offset(facing.getOpposite()), FisheryContent.CATCH_STORE, facing);
            var layout =
                    FisheryUpgrades.inspect(test.getWorld(), at, test.getWorld().getBlockState(at));
            test.assertTrue(
                    layout.landing()
                            && layout.berths() == 5
                            && layout.docks() == 4
                            && layout.scanner()
                            && layout.storage(),
                    "One water landing, four actual side docks, the roof scanner and rear storage attach for "
                            + facing);
            test.assertTrue(
                    FisheryUpgrades.owner(
                                    test.getWorld(),
                                    landing.offset(facing.rotateYClockwise(), 3),
                                    test.getWorld().getBlockState(landing.offset(facing.rotateYClockwise(), 3)))
                            == null,
                    "A third side dock cannot exceed the four-dock maximum");
            test.getWorld()
                    .setBlockState(landing.offset(facing.rotateYClockwise()), Blocks.AIR.getDefaultState(), FLAGS);
            test.assertTrue(
                    FisheryUpgrades.inspect(test.getWorld(), at, test.getWorld().getBlockState(at))
                                    .docks()
                            == 2,
                    "Removing an inner dock immediately disconnects the outer dock");
        }
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_landing_water", tickLimit = 100)
    public void dryMissingAndOldHeightDocksCannotGrantBerths(TestContext test) {
        BlockPos at = core(test, Direction.NORTH, 20, 20), landing = at.north().down();
        module(test, at.east(), FisheryContent.DOCK, Direction.NORTH);
        module(test, landing.east(), FisheryContent.DOCK, Direction.NORTH);
        test.assertTrue(
                FisheryUpgrades.inspect(test.getWorld(), at, test.getWorld().getBlockState(at))
                                .berths()
                        == 0,
                "A side dock cannot replace the required central landing; old same-height attachments are decorative");
        module(test, landing, FisheryContent.LANDING, Direction.NORTH);
        test.assertTrue(
                FisheryUpgrades.inspect(test.getWorld(), at, test.getWorld().getBlockState(at))
                                .berths()
                        == 2,
                "A real waterlogged landing activates its adjacent wing");
        test.getWorld()
                .setBlockState(
                        landing,
                        test.getWorld().getBlockState(landing).with(FisheryUpgradeBlock.WATERLOGGED, false),
                        FLAGS);
        test.assertTrue(
                FisheryUpgrades.inspect(test.getWorld(), at, test.getWorld().getBlockState(at))
                                .berths()
                        == 0,
                "A drained landing disconnects every berth immediately");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_modules_invalid", tickLimit = 100)
    public void DecorativeMisplacedAndBackwardsModulesGrantNoBenefits(TestContext test) {
        BlockPos at = core(test, Direction.NORTH, 20, 20);
        module(test, at.east(2), FisheryContent.DOCK, Direction.NORTH);
        module(test, at.west(), FisheryContent.DOCK, Direction.EAST);
        module(test, at.up(2), FisheryContent.SCANNER, Direction.NORTH);
        module(test, at.north(), FisheryContent.CATCH_STORE, Direction.NORTH);
        test.assertTrue(
                FisheryUpgrades.inspect(test.getWorld(), at, test.getWorld().getBlockState(at))
                        .equals(FisheryUpgrades.Layout.EMPTY),
                "A gap, wrong facing, too-high scanner and front storage do not grant invisible upgrades");
        module(test, at.up(), FisheryContent.SCANNER, Direction.NORTH);
        test.runAtTick(4, () -> {
            test.assertTrue(
                    test.getWorld().getBlockState(at.up()).get(FisheryUpgradeBlock.CONNECTED),
                    "Connected feedback is updated in the world");
            test.getWorld().setBlockState(at, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        });
        test.runAtTick(10, () -> {
            test.assertFalse(
                    test.getWorld().getBlockState(at.up()).get(FisheryUpgradeBlock.CONNECTED),
                    "Removing the core disconnects its roof");
            test.complete();
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_modules_inventory", tickLimit = 100)
    public void CatchTransferSaveReloadDisconnectAndBreakingConserveExactStacks(TestContext test) {
        BlockPos at = core(test, Direction.NORTH, 20, 20), storePos = at.south();
        module(test, storePos, FisheryContent.CATCH_STORE, Direction.NORTH);
        var fishery = (SustainableFisheryBlockEntity) test.getWorld().getBlockEntity(at);
        var store = (FisheryCatchStoreBlockEntity) test.getWorld().getBlockEntity(storePos);
        fishery.setStack(0, new ItemStack(Items.SALMON, 64));
        fishery.setStack(1, new ItemStack(Items.COD, 17));
        FisheryUpgrades.transferCatch(fishery);
        FisheryUpgrades.transferCatch(fishery);
        test.assertTrue(
                fishery.storedFish() == 0 && count(store) == 81, "Repeated transfers move each fish exactly once");
        NbtCompound saved = store.createNbt(test.getWorld().getRegistryManager());
        var copy = new FisheryCatchStoreBlockEntity(storePos, test.getWorld().getBlockState(storePos));
        copy.read(saved, test.getWorld().getRegistryManager());
        test.assertTrue(count(copy) == 81, "Stored catches survive NBT persistence independently of the fishery");
        NbtCompound copiedItem = saved.copy();
        store.removeFromCopiedStackNbt(copiedItem);
        test.assertFalse(copiedItem.contains("Items"), "A copied Creative block-item cannot clone stored fish");
        test.getWorld().setBlockState(at, Blocks.AIR.getDefaultState(), FLAGS);
        test.assertTrue(count(store) == 81, "Detaching a catch store preserves its inventory");
        test.getWorld().breakBlock(storePos, true);
        int dropped = test
                .getWorld()
                .getEntitiesByClass(
                        ItemEntity.class,
                        new Box(storePos).expand(2),
                        e -> SustainableFisheryBlockEntity.isFish(e.getStack()))
                .stream()
                .mapToInt(e -> e.getStack().getCount())
                .sum();
        test.assertTrue(
                dropped == 81, "Breaking an attached or detached store scatters exact contents once; got " + dropped);
        test.complete();
    }

    private static int count(FisheryCatchStoreBlockEntity store) {
        int n = 0;
        for (int i = 0; i < store.size(); i++) n += store.getStack(i).getCount();
        return n;
    }
}
