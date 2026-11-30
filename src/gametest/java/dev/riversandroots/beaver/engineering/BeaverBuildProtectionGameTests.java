package dev.riversandroots.beaver.engineering;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;

/**
 * Player build-protection records track blocks that still exist, so the bounded record cannot silently fill up and
 * pause beaver construction forever.
 */
public final class BeaverBuildProtectionGameTests implements FabricGameTest {
    /** Far outside any loaded chunk, so pruning can never treat these synthetic records as cleared. */
    private static final int FAR = 20_000_000;

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "beaver_build_protection")
    public void recordIsForgottenWhenThePlacedBlockIsRemovedByAnyMeans(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1));
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            world.setBlockState(pos, Blocks.DIRT.getDefaultState());
            BeaverEngineering.recordPlayerPlacement(world, player, pos);
            context.assertTrue(data.playerPlaced.contains(pos.asLong()), "A player placement is recorded");
            world.setBlockState(pos, Blocks.STONE.getDefaultState());
            context.assertTrue(
                    data.playerPlaced.contains(pos.asLong()),
                    "Replacing the block with another solid keeps the record");
            // Not a player break: models an explosion, piston, command or another mod clearing the block.
            world.setBlockState(pos, Blocks.AIR.getDefaultState());
            context.assertFalse(
                    data.playerPlaced.contains(pos.asLong()), "A block that became air is no longer a build");
        } finally {
            data.forgetPlacement(pos.asLong());
        }
        context.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "beaver_build_protection_overflow")
    public void overflowPausesConstructionAndResumesOnceRecordsFreeUp(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos local = context.getAbsolutePos(new BlockPos(1, 2, 1)), extra = local.east();
        BlockPos probe = context.getAbsolutePos(new BlockPos(2, 1, 2));
        var player = context.createMockCreativeServerPlayerInWorld();
        boolean wasOverflowing = data.placementOverflow;
        int synthetic = 0;
        try {
            world.setBlockState(local, Blocks.DIRT.getDefaultState());
            BeaverEngineering.recordPlayerPlacement(world, player, local);
            while (data.playerPlaced.size() < BeaverEngineeringState.MAX_PLACED)
                data.playerPlaced.add(BlockPos.asLong(FAR + synthetic++, 64, FAR));
            world.setBlockState(extra, Blocks.DIRT.getDefaultState());
            BeaverEngineering.recordPlayerPlacement(world, player, extra);
            context.assertTrue(data.placementOverflow, "A placement that cannot be recorded flags the overflow");
            context.assertFalse(
                    BeaverEngineering.permitted(world, probe, null),
                    "Overflow pauses beaver changes to protect builds");

            // Records free up as players mine their blocks; the next cleared block resumes construction.
            for (int i = 0; i <= BeaverEngineering.OVERFLOW_RESUME_MARGIN; i++)
                data.playerPlaced.remove(BlockPos.asLong(FAR + --synthetic, 64, FAR));
            world.setBlockState(local, Blocks.AIR.getDefaultState());
            context.assertFalse(data.placementOverflow, "Construction resumes once the record has room again");
        } finally {
            for (int i = 0; i < synthetic; i++) data.playerPlaced.remove(BlockPos.asLong(FAR + i, 64, FAR));
            data.forgetPlacement(local.asLong());
            data.forgetPlacement(extra.asLong());
            data.placementOverflow = wasOverflowing;
        }
        context.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "beaver_build_protection_prune")
    public void fullRecordPrunesClearedBlocksBeforeGivingUp(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos stale = context.getAbsolutePos(new BlockPos(1, 2, 1)), fresh = stale.east();
        var player = context.createMockCreativeServerPlayerInWorld();
        boolean wasOverflowing = data.placementOverflow;
        int synthetic = 0;
        try {
            // A record left behind by an older version, whose block has since been cleared.
            world.setBlockState(stale, Blocks.AIR.getDefaultState());
            data.playerPlaced.add(stale.asLong());
            while (data.playerPlaced.size() < BeaverEngineeringState.MAX_PLACED)
                data.playerPlaced.add(BlockPos.asLong(FAR + synthetic++, 64, FAR));
            world.setBlockState(fresh, Blocks.DIRT.getDefaultState());
            BeaverEngineering.recordPlayerPlacement(world, player, fresh);
            context.assertFalse(data.playerPlaced.contains(stale.asLong()), "The stale cleared record is pruned");
            context.assertTrue(data.playerPlaced.contains(fresh.asLong()), "The new placement fits after pruning");
            context.assertFalse(data.placementOverflow, "Pruning avoids an unnecessary overflow");
        } finally {
            for (int i = 0; i < synthetic; i++) data.playerPlaced.remove(BlockPos.asLong(FAR + i, 64, FAR));
            data.forgetPlacement(stale.asLong());
            data.forgetPlacement(fresh.asLong());
            data.placementOverflow = wasOverflowing;
        }
        context.complete();
    }
}
