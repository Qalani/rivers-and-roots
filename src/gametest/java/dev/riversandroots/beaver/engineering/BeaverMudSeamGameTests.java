package dev.riversandroots.beaver.engineering;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

public final class BeaverMudSeamGameTests implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "reinforced_mud_seams")
    public void stackedBanksAndOtherCoversCloseAndReopenTheActualCollisionSeam(TestContext context) {
        var world = context.getWorld();
        var pos = context.getAbsolutePos(new BlockPos(2, 2, 2));
        world.setBlockState(pos, BeaverStructures.REINFORCED_MUD.getDefaultState(), Block.NOTIFY_ALL);
        context.assertTrue(
                world.getBlockState(pos).getCollisionShape(world, pos).getMax(Direction.Axis.Y) == .875,
                "Exposed mud keeps its original low top");
        for (var cover : new net.minecraft.block.Block[] {
            BeaverStructures.REINFORCED_MUD, Blocks.COBBLESTONE, Blocks.OAK_SLAB, Blocks.GLASS
        }) {
            world.setBlockState(pos.up(), cover.getDefaultState(), Block.NOTIFY_ALL);
            var state = world.getBlockState(pos);
            context.assertTrue(
                    state.get(BeaverReinforcedMudBlock.CAPPED),
                    "A real block above selects the filled mud model: " + cover);
            context.assertTrue(
                    state.getCollisionShape(world, pos).getMax(Direction.Axis.Y) == 1,
                    "The filled model and collision both meet the next block");
            world.setBlockState(pos.up(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            context.assertFalse(
                    world.getBlockState(pos).get(BeaverReinforcedMudBlock.CAPPED),
                    "Removing the cover restores exposed mud");
        }
        world.setBlockState(pos.up(), Blocks.WATER.getDefaultState(), Block.NOTIFY_ALL);
        context.assertFalse(
                world.getBlockState(pos).get(BeaverReinforcedMudBlock.CAPPED), "Water alone does not grow a mud cap");
        world.setBlockState(pos.up(), BeaverStructures.POND_WATER.getDefaultState(), Block.NOTIFY_ALL);
        context.assertFalse(
                world.getBlockState(pos).get(BeaverReinforcedMudBlock.CAPPED),
                "Managed pond water also leaves the exposed top");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "reinforced_mud_migration")
    public void oldLoadedStackRepairsWithinABoundedChunkScan(TestContext context) {
        var world = context.getWorld();
        var pos = context.getAbsolutePos(new BlockPos(2, 2, 2));
        world.setBlockState(pos, BeaverStructures.REINFORCED_MUD.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(pos.up(), Blocks.STONE.getDefaultState(), Block.NOTIFY_ALL);
        // A decoded legacy chunk palette has no CAPPED property yet. Bypass all placement callbacks.
        var chunk = world.getWorldChunk(pos);
        chunk.getSection((pos.getY() - world.getBottomY()) >> 4)
                .setBlockState(
                        pos.getX() & 15,
                        pos.getY() & 15,
                        pos.getZ() & 15,
                        BeaverStructures.REINFORCED_MUD.getDefaultState(),
                        false);
        context.assertFalse(
                world.getBlockState(pos).get(BeaverReinforcedMudBlock.CAPPED), "Fixture is a legacy unfilled seam");
        BeaverMudSeams.enqueue(world, world.getWorldChunk(pos));
        int passes = 0;
        while (!world.getBlockState(pos).get(BeaverReinforcedMudBlock.CAPPED) && passes++ < 200) {
            int used = BeaverMudSeams.step(world, 64);
            context.assertTrue(used <= 64, "Migration respects its supplied work budget");
        }
        context.assertTrue(
                world.getBlockState(pos).get(BeaverReinforcedMudBlock.CAPPED),
                "Existing loaded stacks receive a solid mud cap");
        context.complete();
    }
}
