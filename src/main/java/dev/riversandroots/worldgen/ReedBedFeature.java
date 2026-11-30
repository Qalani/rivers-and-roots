package dev.riversandroots.worldgen;

import dev.riversandroots.block.ModBlocks;
import dev.riversandroots.block.ReedBedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.util.FeatureContext;

/** Small, irregular patches restricted to actual shorelines and one-block shallows. */
public final class ReedBedFeature extends Feature<DefaultFeatureConfig> {
    public ReedBedFeature() {
        super(DefaultFeatureConfig.CODEC);
    }

    @Override
    public boolean generate(FeatureContext<DefaultFeatureConfig> context) {
        StructureWorldAccess world = context.getWorld();
        Random random = context.getRandom();
        BlockPos origin = context.getOrigin();
        int placed = 0;
        for (int attempt = 0; attempt < 32; attempt++) {
            int x = origin.getX() + random.nextInt(9) - random.nextInt(9);
            int z = origin.getZ() + random.nextInt(9) - random.nextInt(9);
            BlockPos surface = world.getTopPosition(Heightmap.Type.WORLD_SURFACE_WG, new BlockPos(x, origin.getY(), z));
            // WORLD_SURFACE includes water and replaceable vegetation. Try the
            // exposed surface and one block below, never excavate or fill a river.
            for (int depth = 0; depth <= 1; depth++) {
                BlockPos pos = surface.down(depth);
                if (!world.getBlockState(pos).isReplaceable()
                        || !world.getBlockState(pos.up()).isReplaceable()
                        || !world.getFluidState(pos.up()).isEmpty()) continue;
                boolean waterlogged = world.getFluidState(pos).isIn(FluidTags.WATER)
                        && world.getFluidState(pos).isStill();
                if (!world.getFluidState(pos).isEmpty() && !waterlogged) continue;
                BlockState lower = ModBlocks.REED_BED.getDefaultState().with(ReedBedBlock.WATERLOGGED, waterlogged);
                if (!lower.canPlaceAt(world, pos)) continue;
                world.setBlockState(pos, lower, Block.NOTIFY_LISTENERS);
                world.setBlockState(
                        pos.up(),
                        ModBlocks.REED_BED.getDefaultState().with(ReedBedBlock.HALF, DoubleBlockHalf.UPPER),
                        Block.NOTIFY_LISTENERS);
                placed++;
                break;
            }
        }
        return placed > 0;
    }
}
