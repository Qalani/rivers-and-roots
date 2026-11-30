package dev.riversandroots.entity;

import net.minecraft.entity.mob.MobEntity;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.ServerWorldAccess;
import net.minecraft.world.WorldView;

/** Habitat checks use the supplied generation region, never its backing live world. */
public final class WetlandSpawnRules {
    private WetlandSpawnRules() {}

    public static boolean readable(WorldView world, BlockPos pos) {
        if (world instanceof ServerWorld server) {
            // isChunkLoaded only promises a FULL ticket, not a completed chunk.
            return server.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null;
        }
        return world.isChunkLoaded(pos);
    }

    public static boolean hasFreshWater(ServerWorldAccess world, BlockPos center, int radius) {
        for (int dx = -radius; dx <= radius; dx++)
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                BlockPos column = center.add(dx, 0, dz);
                if (!readable(world, column)) continue;
                for (int dy = -3; dy <= 2; dy++) {
                    BlockPos water = column.up(dy);
                    if (world.getFluidState(water).isIn(FluidTags.WATER)
                            && !world.getFluidState(water.up()).isIn(FluidTags.WATER)
                            && world.isSkyVisible(water.up())
                            && !world.getBiome(water).isIn(BiomeTags.IS_OCEAN)) return true;
                }
            }
        return false;
    }

    /** Vanilla MobEntity rejects all fluids here; these animals may occupy water, but never lava. */
    public static boolean canOccupy(MobEntity entity, WorldView world) {
        var box = entity.getBoundingBox();
        for (BlockPos p : BlockPos.iterate(
                MathHelper.floor(box.minX),
                MathHelper.floor(box.minY),
                MathHelper.floor(box.minZ),
                MathHelper.floor(box.maxX - 1.0E-7),
                MathHelper.floor(box.maxY - 1.0E-7),
                MathHelper.floor(box.maxZ - 1.0E-7))) {
            if (!readable(world, p)) return false;
            var fluid = world.getFluidState(p);
            if (!fluid.isEmpty() && !fluid.isIn(FluidTags.WATER)) return false;
        }
        return world.isSpaceEmpty(entity) && world.doesNotIntersectEntities(entity);
    }
}
