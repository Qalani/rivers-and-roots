package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShapes;

/** Real collision and fluid tests for every direction and every supported opening size. */
public final class BeaverDamLayoutGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_dam_aperture_sizes", skyAccess = true)
    public void apertureSizeFollowsSpanAndDepthAndRejectsBuriedMouths(TestContext context) {
        var small = BeaverDamLayout.select(-2, 2, 64, (s, t, y) -> y == 64);
        var medium = BeaverDamLayout.select(-4, 4, 64, (s, t, y) -> y >= 63 && y <= 64);
        var large = BeaverDamLayout.select(-6, 6, 64, (s, t, y) -> y >= 62 && y <= 64);
        var shallow = BeaverDamLayout.select(-6, 6, 64, (s, t, y) -> y == 64);
        context.assertTrue(
                small != null && small.width() == 2 && small.height() == 1, "Small dams have one 2x1 opening");
        context.assertTrue(
                medium != null && medium.width() == 2 && medium.height() == 2,
                "Medium dams have one 2x2 opening when depth allows");
        context.assertTrue(
                large != null && large.width() == 3 && large.height() == 2, "Wide deep dams have one 3x2 opening");
        context.assertTrue(
                shallow != null && shallow.width() == 2 && shallow.height() == 1,
                "A shallow wide river keeps a real 2x1 passage rather than burying a two-high hole");
        context.assertTrue(
                BeaverDamLayout.select(-6, 6, 64, (s, t, y) -> Math.abs(t) < 2 && y >= 62 && y <= 64) == null,
                "A clear-looking opening is rejected if either mouth would terminate in a bank");
        context.assertTrue(
                BeaverDamLayout.select(Integer.MAX_VALUE, Integer.MIN_VALUE, 64, (s, t, y) -> true) == null,
                "Invalid saved extents cannot make an unbounded aperture scan");
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_dam_physical_openings",
            skyAccess = true,
            tickLimit = 100)
    public void oneFramedTunnelPassesARealBeaverInEveryRotationWhileTheRemainingDamIsSolid(TestContext context) {
        var world = context.getWorld();
        int fixture = 0;
        for (Direction direction : Direction.Type.HORIZONTAL)
            for (int[] size : new int[][] {{2, 1}, {2, 2}, {3, 2}}) {
                BlockPos anchor = new BlockPos(4_720_000 + fixture++ * 32, 64, 4_720_000);
                int half = 4, bottom = anchor.getY() - size[1] + 1;
                var aperture = new BeaverDamLayout.Aperture(-1, bottom, size[0], size[1]);
                for (int across = -half - 1; across <= half + 1; across++)
                    for (int along = -4; along <= 4; along++) {
                        for (int y = bottom - 1; y <= anchor.getY() + 3; y++) {
                            BlockPos p = BeaverDamLayout.position(anchor, direction, across, along, y);
                            BlockState state = y < bottom
                                    ? Blocks.DIRT.getDefaultState()
                                    : y <= anchor.getY()
                                            ? Blocks.WATER.getDefaultState()
                                            : Blocks.AIR.getDefaultState();
                            if (Math.abs(along) <= 1
                                    && Math.abs(across) <= half
                                    && y >= bottom
                                    && y <= anchor.getY() + 1) {
                                state = aperture.contains(across, y)
                                        ? BeaverDamLayout.openingState(direction, aperture, across, y)
                                        : BeaverDamLayout.solidState(
                                                y <= anchor.getY(),
                                                direction,
                                                BeaverDamLayout.besideOpening(aperture, across, y));
                            }
                            world.setBlockState(p, state, FLAGS);
                        }
                    }
                int openingCells = 0;
                for (int across = -half; across <= half; across++)
                    for (int along = -1; along <= 1; along++)
                        for (int y = bottom; y <= anchor.getY() + 1; y++) {
                            BlockPos p = BeaverDamLayout.position(anchor, direction, across, along, y);
                            BlockState state = world.getBlockState(p);
                            if (aperture.contains(across, y)) {
                                openingCells++;
                                context.assertTrue(
                                        state.isOf(BeaverStructures.DAM_OPENING)
                                                && state.get(BeaverDamOpeningBlock.RIM) == aperture.rim(across, y),
                                        "The same correctly oriented outer rim continues through all three dam layers");
                                context.assertTrue(
                                        world.getFluidState(p).isIn(FluidTags.WATER)
                                                && world.getFluidState(p).isStill(),
                                        "Every opening cell is actual source water");
                            } else
                                context.assertTrue(
                                        state.isOf(BeaverStructures.DAM)
                                                && state.get(BeaverDamBlock.SOLID)
                                                && state.getCollisionShape(world, p)
                                                        .equals(VoxelShapes.fullCube()),
                                        "All surrounding and crest dam cells have full solid collision, including submerged cells");
                        }
                context.assertTrue(
                        openingCells == size[0] * size[1] * 3,
                        "There is exactly one rectangular opening, with no extra porous lower row");
                var beaver = BeaverContent.BEAVER.create(world);
                context.assertTrue(beaver != null, "Physical resident exists");
                Direction cross = direction.rotateYClockwise();
                double center = aperture.left() + (aperture.width() - 1) / 2.0;
                try {
                    for (double along = -3; along <= 3; along += .125) {
                        beaver.refreshPositionAndAngles(
                                anchor.getX() + .5 + cross.getOffsetX() * center + direction.getOffsetX() * along,
                                bottom + .14,
                                anchor.getZ() + .5 + cross.getOffsetZ() * center + direction.getOffsetZ() * along,
                                0,
                                0);
                        context.assertTrue(
                                world.isSpaceEmpty(beaver),
                                "A real 0.8-wide, 0.65-high beaver passes the complete tunnel: " + direction + " "
                                        + size[0] + "x" + size[1]);
                    }
                    BlockPos blocked = BeaverDamLayout.position(anchor, direction, half, 0, bottom);
                    beaver.refreshPositionAndAngles(blocked.getX() + .5, bottom + .14, blocked.getZ() + .5, 0, 0);
                    context.assertFalse(
                            world.isSpaceEmpty(beaver),
                            "The solid submerged side of the dam is not a second swimming passage");
                } finally {
                    beaver.discard();
                }
            }
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_dam_rim_seams", skyAccess = true)
    public void framingStaysOnTheOutsideAndNeverCrossesInternalSeams(TestContext context) {
        var aperture = new BeaverDamLayout.Aperture(-1, 63, 3, 2);
        context.assertTrue(
                aperture.rim(-1, 63) == 5 && aperture.rim(0, 63) == 4 && aperture.rim(1, 63) == 6,
                "The lower 3x2 row uses corner, bottom-only, corner framing");
        context.assertTrue(
                aperture.rim(-1, 64) == 9 && aperture.rim(0, 64) == 8 && aperture.rim(1, 64) == 10,
                "The upper row has no internal vertical or horizontal timbers");
        var single = new BeaverDamLayout.Aperture(0, 64, 2, 1);
        context.assertTrue(
                single.rim(0, 64) == 13 && single.rim(1, 64) == 14,
                "A one-high opening receives top and bottom outer framing only");
        context.assertTrue(
                BeaverDamLayout.besideOpening(aperture, -2, 63)
                        && BeaverDamLayout.besideOpening(aperture, 2, 64)
                        && !BeaverDamLayout.besideOpening(aperture, 0, 63),
                "Parallel full-length log abutments are confined to the two outside columns");
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_dam_connected_survey",
            skyAccess = true,
            tickLimit = 100)
    public void connectedSurveyUsesTheActualOpeningAndCannotPassThroughSolidWetTimbers(TestContext context) {
        var world = context.getWorld();
        for (int depth : new int[] {1, 2}) {
            BlockPos anchor = new BlockPos(4_724_000 + depth * 32, 64, 4_724_000);
            int bottom = anchor.getY() - depth + 1;
            var aperture = new BeaverDamLayout.Aperture(0, bottom, 2, depth);
            for (int x = -3; x <= 4; x++)
                for (int z = -7; z <= 7; z++)
                    for (int y = bottom - 1; y <= anchor.getY() + 3; y++) {
                        boolean river = x >= 0 && x <= 1 && z >= -5 && z <= 5;
                        BlockState state = y < bottom || !river && y <= anchor.getY() + 2
                                ? Blocks.DIRT.getDefaultState()
                                : river && y <= anchor.getY()
                                        ? Blocks.WATER.getDefaultState()
                                        : Blocks.AIR.getDefaultState();
                        if (river && Math.abs(z) <= 1 && y >= bottom && y <= anchor.getY() + 1)
                            state = aperture.contains(x, y)
                                    ? BeaverDamLayout.openingState(Direction.NORTH, aperture, x, y)
                                    : BeaverDamLayout.solidState(false);
                        world.setBlockState(new BlockPos(anchor.getX() + x, y, anchor.getZ() + z), state, FLAGS);
                    }
            BlockPos seed = anchor.north(4), destination = anchor.south(4);
            var open = scan(context, world, seed);
            context.assertTrue(
                    open.water().stream().anyMatch(c -> c.pos().equals(destination)),
                    "A " + depth
                            + "-high framed tunnel under a solid crest keeps both river reaches in the same connected survey");
            for (int x = 0; x <= 1; x++)
                for (int z = -1; z <= 1; z++)
                    for (int y = bottom; y <= anchor.getY(); y++)
                        world.setBlockState(
                                new BlockPos(anchor.getX() + x, y, anchor.getZ() + z),
                                BeaverDamLayout.solidState(true),
                                FLAGS);
            var closed = scan(context, world, seed);
            context.assertFalse(
                    closed.water().stream().anyMatch(c -> c.pos().equals(destination)),
                    "Waterlogging a solid wall does not pretend it has a physical connecting passage");
        }
        context.complete();
    }

    private static dev.riversandroots.restoration.survey.RiverSection scan(
            TestContext context, net.minecraft.server.world.ServerWorld world, BlockPos seed) {
        var scanner = ConnectedRiverScanner.fromExactSurface(world, seed, 16);
        for (int n = 0; n < 2048 && !scanner.isDone(); n++)
            context.assertTrue(scanner.step(19) <= 19, "Opening-aware survey stays within its bounded work budget");
        context.assertTrue(scanner.isDone(), "The connected opening fixture finishes its finite survey");
        return scanner.result();
    }
}
