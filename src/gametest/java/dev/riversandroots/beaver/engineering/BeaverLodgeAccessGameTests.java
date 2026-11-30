package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** The real generated-bank regression: a diagonal arrival from mud to the lodge's raised sill. */
public final class BeaverLodgeAccessGameTests implements FabricGameTest {
    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_mud_lodge_sill",
            skyAccess = true,
            tickLimit = 320)
    public void injuredBeaverStepsFromMudIntoTheLodgeInsteadOfStallingAtTheDiagonalSill(TestContext context) {
        var world = context.getWorld();
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        BlockPos lodge = context.getAbsolutePos(new BlockPos(16, 6, 16));
        // Relevant top contour from the unchanged NORMAL-world failure at (672,66,-778).
        // The 3x3 foundation is mud, whose collision top is 7/8 high. Its WEST entrance
        // therefore has a 3/16 step up into the lodge floor, not the former 0.1 probe.
        int[][] ground = {
            {5, 5, 5, 5, 5, 5, 5, 5},
            {5, 5, 5, 5, 5, 5, 5, 5},
            {5, 5, 5, 5, 5, 5, 4, 4},
            {4, 4, 5, 5, 5, 5, 4, 4},
            {4, 4, 4, 5, 5, 5, 3, 3},
            {3, 3, 4, 4, 3, 3, 3, 3},
            {2, 2, 3, 3, 2, 2, 2, 2},
            {2, 2, 2, 2, 2, 2, 2, 2}
        };
        for (int x = 0; x < 8; x++)
            for (int z = 0; z < 8; z++)
                for (int y = 1; y <= 9; y++) {
                    BlockPos pos = context.getAbsolutePos(new BlockPos(x + 12, y, z + 13));
                    var block = y <= ground[z][x] ? Blocks.MUD : y <= 4 ? BeaverStructures.POND_WATER : Blocks.AIR;
                    world.setBlockState(pos, block.getDefaultState(), flags);
                }
        world.setBlockState(
                lodge, BeaverStructures.LODGE.getDefaultState().with(BeaverLodgeBlock.FACING, Direction.WEST), flags);
        for (int dz = -1; dz <= 1; dz++)
            world.setBlockState(lodge.east().add(0, 0, dz), BeaverStructures.DAM.getDefaultState(), flags);
        var data = BeaverEngineering.state(world);
        var colony = new BeaverEngineeringState.Colony(
                UUID.randomUUID(), lodge.south(7).down(2), null, world.getTime());
        colony.lodge = lodge;
        colony.phase = BeaverEngineeringState.Phase.ABANDONED;
        data.colonies.put(colony.id, colony);

        var beaver = BeaverContent.BEAVER.create(world);
        context.assertTrue(beaver != null, "A real injured beaver is available");
        // Initial placement reproduces the reported stable stall exactly. All movement from
        // here to the chamber is production navigation/velocity; there are no later teleports.
        beaver.refreshPositionAndAngles(
                lodge.getX() - .4000000059605, lodge.getY() - .125, lodge.getZ() + 1.1322285356176, 0, 0);
        beaver.setColony(colony.id);
        beaver.setHealth(1);
        context.assertTrue(world.isSpaceEmpty(beaver), "The starting pose on the mud landing is physically clear");
        context.assertTrue(world.spawnEntity(beaver), "The worker starts its ordinary injury-retreat AI");
        context.addInstantFinalTask(() -> {
            Vec3d relative = beaver.getPos().subtract(Vec3d.of(lodge));
            String detail =
                    "position=" + relative + ", activity=" + beaver.activity() + ", goal=" + beaver.destination()
                            + ", grounded=" + beaver.isOnGround() + ", collision=" + beaver.horizontalCollision;
            double dx = relative.x - .5, dz = relative.z - .5;
            context.assertTrue(
                    beaver.isAlive() && dx * dx + dz * dz < .22 * .22,
                    "The injured worker must cross the diagonal sill into its chamber: " + detail);
            context.assertTrue(
                    Math.abs(relative.y - 1.0 / 16) < .025 && world.isSpaceEmpty(beaver),
                    "The worker stands on the actual hollow chamber floor without clipping: " + detail);
            context.assertTrue(
                    beaver.activity() == BeaverEntity.RESTING && beaver.getHealth() > 1,
                    "Entering the lodge must produce real sheltered rest and healing: " + detail);
            beaver.discard();
            data.colonies.remove(colony.id);
        });
    }
}
