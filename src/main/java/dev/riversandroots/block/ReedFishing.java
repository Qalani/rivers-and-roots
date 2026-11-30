package dev.riversandroots.block;

import dev.riversandroots.watershed.WatershedState;
import net.minecraft.block.BlockState;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Shared, bounded fishing calculations; bonuses are per habitat, never per reed. */
public final class ReedFishing {
    private ReedFishing() {}

    public static boolean hasNearbyReeds(ServerWorld world, BlockPos bobberPos, int radius) {
        int safeRadius = Math.max(0, Math.min(12, radius));
        int radiusSquared = safeRadius * safeRadius;
        for (BlockPos pos : BlockPos.iterate(
                bobberPos.add(-safeRadius, -2, -safeRadius), bobberPos.add(safeRadius, 1, safeRadius))) {
            int dx = pos.getX() - bobberPos.getX();
            int dz = pos.getZ() - bobberPos.getZ();
            if (dx * dx + dz * dz > radiusSquared || !world.isChunkLoaded(pos)) continue;
            BlockState state = world.getBlockState(pos);
            if (state.isOf(ModBlocks.REED_BED)
                    && state.get(ReedBedBlock.HALF) == DoubleBlockHalf.LOWER
                    && state.canPlaceAt(world, pos)) {
                return true;
            }
        }
        return false;
    }

    /** Bonuses reduce the sampled pre-bite wait, not the player's reaction window. */
    public static double waitMultiplier(
            boolean nearReeds, WatershedState state, double reedBonus, double thrivingBonus, double sparsePenalty) {
        double multiplier = 1.0 - (nearReeds ? reedBonus : 0.0);
        if (state == WatershedState.THRIVING) multiplier -= thrivingBonus;
        if (state == WatershedState.SPARSE) multiplier += sparsePenalty;
        return Math.clamp(multiplier, 0.25, 2.0);
    }
}
