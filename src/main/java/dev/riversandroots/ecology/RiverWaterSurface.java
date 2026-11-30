package dev.riversandroots.ecology;

import net.minecraft.block.BlockState;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.Chunk;
import org.jetbrains.annotations.Nullable;

/** Four reads in one supplied loaded column: never follows a world/chunk lookup or enters a roofed pool. */
public final class RiverWaterSurface {
    private RiverWaterSurface() {}

    @Nullable
    public static BlockPos exposedFreshwater(Chunk chunk, BlockView view, int x, int z) {
        if (chunk == null || (x >> 4) != chunk.getPos().x || (z >> 4) != chunk.getPos().z) return null;
        int top = chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
        for (int d = 0; d < 4 && top - d >= view.getBottomY(); d++) {
            BlockPos p = new BlockPos(x, top - d, z);
            BlockState state = view.getBlockState(p);
            if (state.getFluidState().isIn(FluidTags.WATER)) {
                if (!RiverEcology.openWater(state, view.getBlockState(p.up()), false)) return null;
                var biome = chunk.getBiomeForNoiseGen(x >> 2, p.getY() >> 2, z >> 2);
                return biome.isIn(BiomeTags.IS_OCEAN) || biome.isIn(BiomeTags.IS_NETHER) || biome.isIn(BiomeTags.IS_END)
                        ? null
                        : p;
            }
            if (!state.isAir() && !state.isIn(BlockTags.LEAVES) && RiverEcology.plantMask(state) == 0) return null;
        }
        return null;
    }
}
