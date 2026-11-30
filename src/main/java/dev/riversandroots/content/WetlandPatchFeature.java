package dev.riversandroots.content;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.util.FeatureContext;

/** Small mixed shoreline patches; never excavates substrate or fills channels. */
public final class WetlandPatchFeature extends Feature<DefaultFeatureConfig> {
    public WetlandPatchFeature() {
        super(DefaultFeatureConfig.CODEC);
    }

    @Override
    public boolean generate(FeatureContext<DefaultFeatureConfig> context) {
        var world = context.getWorld();
        var random = context.getRandom();
        var origin = context.getOrigin();
        int placed = 0;
        for (int attempt = 0; attempt < 24; attempt++) {
            int x = origin.getX() + random.nextInt(7) - random.nextInt(7);
            int z = origin.getZ() + random.nextInt(7) - random.nextInt(7);
            BlockPos surface = world.getTopPosition(Heightmap.Type.WORLD_SURFACE_WG, new BlockPos(x, origin.getY(), z));
            for (int depth = 0; depth <= 1; depth++) {
                BlockPos pos = surface.down(depth);
                BlockState current = world.getBlockState(pos);
                if (!(current.isAir() || current.isOf(Blocks.WATER))) continue;
                boolean wet = world.getFluidState(pos).isIn(FluidTags.WATER)
                        && world.getFluidState(pos).isStill();
                if (!world.getFluidState(pos).isEmpty() && !wet) continue;
                WetlandPlantBlock plant = random.nextInt(4) == 0 ? WetlandContent.MARSH_IRIS : WetlandContent.RUSHES;
                BlockState state = plant.getDefaultState().with(WetlandPlantBlock.WATERLOGGED, wet);
                if (!state.canPlaceAt(world, pos)) continue;
                world.setBlockState(pos, state, Block.NOTIFY_LISTENERS);
                placed++;
                break;
            }
        }
        return placed > 0;
    }
}
