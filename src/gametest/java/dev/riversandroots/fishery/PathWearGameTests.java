package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.fishery.PathWearRules.Trend;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Ruts and footprints building up on real ground, giving way, and growing back. */
public final class PathWearGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static void set(TestContext test, int x, int y, int z, BlockState state) {
        test.getWorld().setBlockState(test.getAbsolutePos(new BlockPos(x, y, z)), state, FLAGS);
    }

    private static void ground(TestContext test, BlockState top) {
        for (int x = 0; x < 8; x++)
            for (int z = 0; z < 8; z++) {
                set(test, x, 1, z, top);
                for (int y = 2; y < 5; y++) set(test, x, y, z, Blocks.AIR.getDefaultState());
            }
    }

    private static BlockState at(TestContext test, BlockPos cell) {
        return test.getWorld().getBlockState(cell);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "path_wear")
    public void regularWheelsWearRutsThatDeepenStageByStageAndKeepTheirLine(TestContext test) {
        var world = test.getWorld();
        ground(test, Blocks.GRASS_BLOCK.getDefaultState());
        BlockPos cell = test.getAbsolutePos(new BlockPos(3, 2, 3));
        test.assertFalse(
                PathWear.pass(world, cell, Trend.NORTH_SOUTH, PathWearBlock.Kind.RUTS, .99F),
                "A pass that misses its chance leaves the grass alone");
        test.assertTrue(at(test, cell).isAir(), "No mark yet");
        test.assertTrue(
                PathWear.pass(world, cell, Trend.NORTH_SOUTH, PathWearBlock.Kind.RUTS, 0), "A pass marks the grass");
        BlockState mark = at(test, cell);
        test.assertTrue(
                mark.isOf(PathWear.RUTS)
                        && mark.get(PathWearBlock.WEAR) == 1
                        && mark.get(PathWearBlock.PROGRESS) == 0
                        && mark.get(PathWearBlock.TREND) == Trend.NORTH_SOUTH,
                "Faint ruts run the way the wagon went: " + mark);
        test.assertTrue(
                world.getBlockState(cell.down()).isOf(Blocks.GRASS_BLOCK), "The grass block itself is unchanged");
        for (int n = 0; n < PathWearRules.STEPS; n++)
            PathWear.pass(world, cell, Trend.NORTH_SOUTH, PathWearBlock.Kind.RUTS, 0);
        test.assertTrue(at(test, cell).get(PathWearBlock.WEAR) == 2, "Four more passes deepen it a stage");
        // Once worn, a sideways pass does not turn the ruts.
        PathWear.pass(world, cell, Trend.EAST_WEST, PathWearBlock.Kind.RUTS, 0);
        test.assertTrue(at(test, cell).get(PathWearBlock.TREND) == Trend.NORTH_SOUTH, "A worn road keeps its line");
        for (int n = 0; n < 40; n++) PathWear.pass(world, cell, Trend.NORTH_SOUTH, PathWearBlock.Kind.RUTS, 0);
        test.assertTrue(
                at(test, cell).get(PathWearBlock.WEAR) == PathWearRules.STAGES
                        && at(test, cell).get(PathWearBlock.PROGRESS) == PathWearRules.STEPS - 1,
                "Wear stops at the deepest stage");
        test.assertTrue(LandRoutes.problem(world, cell) == null, "Wagons still drive over their own ruts");
        test.assertTrue(world.isSpaceEmpty(new net.minecraft.util.math.Box(cell)), "Ruts have nothing to bump into");

        // Unused, they grow back step by step until the grass is whole again.
        int steps = 0;
        while (at(test, cell).getBlock() instanceof PathWearBlock && steps < 100) {
            PathWear.regrow(world, cell, at(test, cell));
            steps++;
        }
        test.assertTrue(at(test, cell).isAir(), "The marks grow over completely");
        test.assertTrue(
                steps
                        == PathWearRules.pack(PathWearRules.STAGES, PathWearRules.STEPS - 1)
                                - PathWearRules.pack(1, 0)
                                + 1,
                "One step at a time: " + steps);
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "path_wear")
    public void footprintsFlattenIntoRutsAndOnlyNaturalOpenGroundWears(TestContext test) {
        var world = test.getWorld();
        ground(test, Blocks.SAND.getDefaultState());
        BlockPos walk = test.getAbsolutePos(new BlockPos(1, 2, 1));
        PathWear.pass(world, walk, Trend.EAST_WEST, PathWearBlock.Kind.FOOTPRINTS, 0);
        for (int n = 0; n < 6; n++) PathWear.pass(world, walk, Trend.EAST_WEST, PathWearBlock.Kind.FOOTPRINTS, 0);
        BlockState prints = at(test, walk);
        test.assertTrue(
                prints.isOf(PathWear.FOOTPRINTS) && prints.get(PathWearBlock.WEAR) == 2,
                "Coglings leave footprints in sand: " + prints);
        PathWear.pass(world, walk, Trend.EAST_WEST, PathWearBlock.Kind.RUTS, 0);
        BlockState flattened = at(test, walk);
        test.assertTrue(
                flattened.isOf(PathWear.RUTS) && PathWearBlock.packed(flattened) == PathWearBlock.packed(prints) + 1,
                "A wheel flattens footprints into ruts as worn as they were: " + flattened);
        PathWear.pass(world, walk, Trend.EAST_WEST, PathWearBlock.Kind.FOOTPRINTS, 0);
        test.assertTrue(at(test, walk).isOf(PathWear.RUTS), "Feet deepen ruts rather than replacing them");

        // Short grass is trodden flat; flowers, crops, slabs and paved or watery ground are left alone.
        BlockPos grassy = test.getAbsolutePos(new BlockPos(2, 2, 2));
        world.setBlockState(grassy, Blocks.SHORT_GRASS.getDefaultState(), FLAGS);
        set(test, 2, 1, 2, Blocks.GRASS_BLOCK.getDefaultState());
        test.assertTrue(
                PathWear.pass(world, grassy, Trend.NORTH_SOUTH, PathWearBlock.Kind.FOOTPRINTS, 0)
                        && at(test, grassy).isOf(PathWear.FOOTPRINTS),
                "Short grass is trodden into footprints");
        BlockPos flower = test.getAbsolutePos(new BlockPos(3, 2, 2));
        world.setBlockState(flower, Blocks.POPPY.getDefaultState(), FLAGS);
        set(test, 3, 1, 2, Blocks.GRASS_BLOCK.getDefaultState());
        test.assertFalse(
                PathWear.pass(world, flower, Trend.NORTH_SOUTH, PathWearBlock.Kind.RUTS, 0), "Flowers are spared");
        BlockPos paved = test.getAbsolutePos(new BlockPos(4, 2, 2));
        set(test, 4, 1, 2, Blocks.STONE_BRICKS.getDefaultState());
        test.assertFalse(
                PathWear.pass(world, paved, Trend.NORTH_SOUTH, PathWearBlock.Kind.RUTS, 0),
                "Paved ground does not wear");
        BlockPos farmed = test.getAbsolutePos(new BlockPos(5, 2, 2));
        set(test, 5, 1, 2, Blocks.FARMLAND.getDefaultState());
        test.assertFalse(
                PathWear.pass(world, farmed, Trend.NORTH_SOUTH, PathWearBlock.Kind.RUTS, 0), "Farmland does not");
        BlockPos slab = test.getAbsolutePos(new BlockPos(6, 2, 2));
        world.setBlockState(slab, Blocks.OAK_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM), FLAGS);
        test.assertFalse(
                PathWear.pass(world, slab, Trend.NORTH_SOUTH, PathWearBlock.Kind.RUTS, 0),
                "A slab laid on the ground is ridden over unmarked");

        // A mark gives way: to a block placed there, and when its ground goes.
        test.assertTrue(at(test, walk).isReplaceable(), "A mark is replaced by anything built there");
        world.setBlockState(walk.down(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        test.assertTrue(at(test, walk).isAir(), "Marks vanish with the ground under them");

        // The pathWear setting in riversandroots.json turns wear off entirely.
        boolean before = RiversAndRoots.CONFIG.pathWear;
        try {
            RiversAndRoots.CONFIG.pathWear = false;
            BlockPos off = test.getAbsolutePos(new BlockPos(1, 2, 5));
            test.assertFalse(
                    PathWear.pass(world, off, Trend.NORTH_SOUTH, PathWearBlock.Kind.RUTS, 0)
                            || !at(test, off).isAir(),
                    "With pathWear off, nothing wears");
        } finally {
            RiversAndRoots.CONFIG.pathWear = before;
        }
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "path_wear")
    public void aTravellerOnlyCountsRealStepsIntoNewGround(TestContext test) {
        var world = test.getWorld();
        ground(test, Blocks.GRASS_BLOCK.getDefaultState());
        var tracker = new PathWear.Tracker();
        Vec3d origin = Vec3d.of(test.getAbsolutePos(new BlockPos(1, 2, 1))).add(.5, 0, .5);
        // Walking east along the row: each new block is a pass. Over enough walks the row wears.
        for (int trip = 0; trip < 60; trip++) {
            tracker.reset();
            for (int step = 0; step <= 40; step++)
                tracker.moved(world, origin.add(step * .125, 0, 0), .05, PathWearBlock.Kind.RUTS);
        }
        int marked = 0;
        for (int x = 2; x <= 6; x++) {
            BlockState state = world.getBlockState(test.getAbsolutePos(new BlockPos(x, 2, 1)));
            if (state.isOf(PathWear.RUTS)) {
                marked++;
                test.assertTrue(
                        state.get(PathWearBlock.TREND) == Trend.EAST_WEST, "Ruts follow the way east: " + state);
            }
        }
        test.assertTrue(marked == 5, "Every block crossed sixty times is rutted: " + marked);
        test.assertTrue(
                world.getBlockState(test.getAbsolutePos(new BlockPos(1, 2, 1))).isAir(),
                "The block a trip starts in is not stepped into");
        // A jump of several blocks is a teleport, not a step.
        tracker.reset();
        BlockPos far = test.getAbsolutePos(new BlockPos(5, 2, 6));
        tracker.moved(world, origin.add(0, 0, 5), .05, PathWearBlock.Kind.RUTS);
        for (int n = 0; n < 50; n++) {
            tracker.moved(world, origin.add(0, 0, 5), .05, PathWearBlock.Kind.RUTS);
            tracker.moved(world, Vec3d.ofBottomCenter(far), .05, PathWearBlock.Kind.RUTS);
        }
        test.assertTrue(world.getBlockState(far).isAir(), "Teleporting four blocks wears nothing");
        test.complete();
    }
}
