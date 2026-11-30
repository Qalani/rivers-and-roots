package dev.riversandroots.test;

import dev.riversandroots.block.ModBlocks;
import dev.riversandroots.content.BrushwoodBundleBlock;
import dev.riversandroots.content.RestorationContent;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;

public final class RestorationContentGameTests implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void compactedRiffleGravelStaysPlacedAndSupportsReeds(TestContext context) {
        BlockPos p = new BlockPos(1, 1, 1);
        context.setBlockState(p, RestorationContent.RIFFLE_GRAVEL);
        context.setBlockState(p.down(), Blocks.AIR);
        context.setBlockState(p.up(), Blocks.WATER);
        context.waitAndRun(4, () -> {
            context.expectBlock(RestorationContent.RIFFLE_GRAVEL, p);
            context.assertTrue(
                    ModBlocks.REED_BED
                            .getDefaultState()
                            .with(dev.riversandroots.block.ReedBedBlock.WATERLOGGED, true)
                            .canPlaceAt(context.getWorld(), context.getAbsolutePos(p.up())),
                    "The stable riffle bed must be a valid wetland planting substrate");
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void brushwoodProvidesPassableCoverAndPreservesItsWaterWhenHarvested(TestContext context) {
        BlockPos p = new BlockPos(1, 1, 1), absolute = context.getAbsolutePos(p);
        context.setBlockState(p.down(), Blocks.DIRT);
        var state = RestorationContent.BRUSHWOOD_BUNDLE.getDefaultState().with(BrushwoodBundleBlock.WATERLOGGED, true);
        context.setBlockState(p, state);
        context.assertTrue(
                state.getCollisionShape(context.getWorld(), absolute, ShapeContext.absent())
                        .isEmpty(),
                "Brushwood cover must remain passable, including for waterway wildlife");
        context.assertTrue(state.getFluidState().isIn(FluidTags.WATER), "Brushwood must retain its source water");
        context.getWorld().breakBlock(absolute, true);
        context.assertTrue(
                context.getWorld().getFluidState(absolute).isIn(FluidTags.WATER),
                "Harvesting waterlogged brushwood must leave the original water behind");
        context.complete();
    }
}
