package dev.riversandroots.riverkeeper;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Boardwalks build out across water like scaffolding, and old corners become plain boardwalks. */
public final class BoardwalkGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    /** Open water one block deep over stone, from x 2 to 44 and z 10 to 30, surface at y 2. */
    private static void pond(TestContext c) {
        for (int x = 2; x <= 44; x++)
            for (int z = 10; z <= 30; z++) {
                c.setBlockState(x, 1, z, Blocks.STONE);
                c.setBlockState(x, 2, z, Blocks.WATER);
                for (int y = 3; y <= 5; y++) c.setBlockState(x, y, z, Blocks.AIR);
            }
    }

    private static BlockState plank(Direction facing) {
        return RiverkeeperBuildings.BOARDWALK
                .getDefaultState()
                .with(RiverkeeperBoardwalkBlock.FACING, facing)
                .with(RiverkeeperBoardwalkBlock.WATERLOGGED, true);
    }

    private static ActionResult use(PlayerEntity player, ItemStack stack, BlockPos clicked, Direction side) {
        player.setStackInHand(Hand.MAIN_HAND, stack);
        Vec3d hit = Vec3d.ofCenter(clicked).add(Vec3d.of(side.getVector()).multiply(.5));
        return stack.useOnBlock(
                new ItemUsageContext(player, Hand.MAIN_HAND, new BlockHitResult(hit, side, clicked, false)));
    }

    private static PlayerEntity facing(TestContext c, Direction direction, BlockPos near) {
        PlayerEntity player = c.createMockPlayer(GameMode.SURVIVAL);
        BlockPos at = c.getAbsolutePos(near);
        player.refreshPositionAndAngles(at.getX() + .5, at.getY() + 1, at.getZ() + .5, direction.asRotation(), 30);
        return player;
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "boardwalk_extend", skyAccess = true)
    public void aBoardwalkUsedOnTheTopOfAWalkwayIsLaidAtItsFarEndHoweverLongItIs(TestContext c) {
        pond(c);
        for (int x = 4; x <= 23; x++) c.setBlockState(x, 2, 20, plank(Direction.WEST));
        PlayerEntity player = facing(c, Direction.EAST, new BlockPos(4, 2, 20));
        ItemStack stack = new ItemStack(RiverkeeperBuildings.BOARDWALK, 3);
        c.assertTrue(
                use(player, stack, c.getAbsolutePos(new BlockPos(4, 2, 20)), Direction.UP)
                        .isAccepted(),
                "Using a boardwalk on the walkway places one");
        BlockState laid = c.getBlockState(new BlockPos(24, 2, 20));
        c.assertTrue(laid.isOf(RiverkeeperBuildings.BOARDWALK), "Laid at the far end, twenty planks on: " + laid);
        c.assertTrue(laid.get(RiverkeeperBoardwalkBlock.WATERLOGGED), "Laid in the water, it holds the water");
        c.assertTrue(laid.get(RiverkeeperBoardwalkBlock.FACING) == Direction.WEST, "Straight on, it keeps the grain");
        c.assertTrue(stack.getCount() == 2, "One plank is used: " + stack.getCount());
        c.assertTrue(c.getBlockState(new BlockPos(4, 3, 20)).isAir(), "Nothing is stacked on the clicked plank");
        c.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "boardwalk_extend", skyAccess = true)
    public void aSideClickBuildsOutThatWayAndTurnsTheGrainWithTheWalkway(TestContext c) {
        pond(c);
        for (int z = 20; z >= 16; z--) c.setBlockState(8, 2, z, plank(Direction.SOUTH));
        PlayerEntity player = facing(c, Direction.SOUTH, new BlockPos(8, 2, 21));
        ItemStack stack = new ItemStack(RiverkeeperBuildings.BOARDWALK, 4);
        // The north end of the walkway, clicked on its north face: straight on, past the end.
        use(player, stack, c.getAbsolutePos(new BlockPos(8, 2, 20)), Direction.NORTH);
        c.assertTrue(
                c.getBlockState(new BlockPos(8, 2, 15)).isOf(RiverkeeperBuildings.BOARDWALK),
                "Laid past the north end");
        // Its east side: a branch, whose first plank turns to run east-west.
        use(player, stack, c.getAbsolutePos(new BlockPos(8, 2, 18)), Direction.EAST);
        BlockState branch = c.getBlockState(new BlockPos(9, 2, 18));
        c.assertTrue(branch.isOf(RiverkeeperBuildings.BOARDWALK), "A side click lays the next plank that side");
        c.assertTrue(
                branch.get(RiverkeeperBoardwalkBlock.FACING) == Direction.WEST,
                "Round the turn the grain follows the new arm: " + branch);
        c.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "boardwalk_extend", skyAccess = true)
    public void aWalkwayEndingAtABlockTakesNothingAndSneakingPlacesNormally(TestContext c) {
        pond(c);
        for (int x = 4; x <= 9; x++) c.setBlockState(x, 2, 20, plank(Direction.WEST));
        c.setBlockState(10, 2, 20, Blocks.STONE);
        PlayerEntity player = facing(c, Direction.EAST, new BlockPos(4, 2, 20));
        ItemStack stack = new ItemStack(RiverkeeperBuildings.BOARDWALK, 2);
        c.assertFalse(
                use(player, stack, c.getAbsolutePos(new BlockPos(4, 2, 20)), Direction.UP)
                        .isAccepted(),
                "No room at the end, nothing placed");
        c.assertTrue(stack.getCount() == 2, "Nothing is used when nothing is placed");
        player.setSneaking(true);
        use(player, stack, c.getAbsolutePos(new BlockPos(4, 2, 20)), Direction.UP);
        c.assertTrue(
                c.getBlockState(new BlockPos(4, 3, 20)).isOf(RiverkeeperBuildings.BOARDWALK),
                "Sneaking places on the clicked face as usual");
        c.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "boardwalk_legacy", skyAccess = true)
    public void oldCornersBecomeStraightBoardwalksKeepingTheirWaterAndCornerItemsDoToo(TestContext c) {
        pond(c);
        var world = c.getWorld();
        BlockPos wet = c.getAbsolutePos(new BlockPos(12, 2, 14)), dry = c.getAbsolutePos(new BlockPos(12, 3, 14));
        world.setBlockState(
                wet,
                RiverkeeperBuildings.BOARDWALK_CORNER
                        .getDefaultState()
                        .with(RiverkeeperBoardwalkBlock.FACING, Direction.EAST)
                        .with(RiverkeeperBoardwalkBlock.WATERLOGGED, true),
                FLAGS);
        world.setBlockState(
                dry,
                RiverkeeperBuildings.BOARDWALK_CORNER
                        .getDefaultState()
                        .with(RiverkeeperBoardwalkBlock.FACING, Direction.SOUTH),
                FLAGS);
        int converted = LegacyBoardwalkCorner.convert(world, world.getWorldChunk(wet));
        c.assertTrue(converted == 2, "Both corners in the chunk are converted: " + converted);
        c.assertTrue(
                world.getBlockState(wet).equals(plank(Direction.EAST)),
                "A wet corner becomes a wet boardwalk facing the same way: " + world.getBlockState(wet));
        c.assertTrue(
                world.getBlockState(dry)
                        .equals(plank(Direction.SOUTH).with(RiverkeeperBoardwalkBlock.WATERLOGGED, false)),
                "A dry one stays dry: " + world.getBlockState(dry));

        PlayerEntity player = c.createMockPlayer(GameMode.SURVIVAL);
        ItemStack corners = new ItemStack(RiverkeeperBuildings.BOARDWALK_CORNER_ITEM, 5);
        player.getInventory().setStack(3, corners);
        corners.inventoryTick(world, player, 3, false);
        ItemStack now = player.getInventory().getStack(3);
        c.assertTrue(
                now.isOf(RiverkeeperBuildings.BOARDWALK.asItem()) && now.getCount() == 5,
                "Carried corners turn into as many boardwalks: " + now);
        c.complete();
    }
}
