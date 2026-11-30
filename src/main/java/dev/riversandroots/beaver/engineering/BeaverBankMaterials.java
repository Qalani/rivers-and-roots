package dev.riversandroots.beaver.engineering;

import static dev.riversandroots.util.Columns.column;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.jetbrains.annotations.Nullable;

/** Material selection uses the original bed and shoreline, never a previously queued fill. */
public final class BeaverBankMaterials {
    private BeaverBankMaterials() {}

    public record Column(boolean grounded, int ground, boolean water, int waterTop) {}

    @FunctionalInterface
    public interface Survey {
        @Nullable
        Column column(int x, int z);
    }

    public static boolean allowsMud(int x, int z, Survey survey) {
        Column column = survey.column(x, z);
        if (column == null || !column.grounded()) return false;
        if (!column.water()) return true;
        if (column.waterTop() - column.ground() > 2) return false;
        // Two orthogonal water-column steps is deliberately conservative: a new
        // mud column cannot make the next offshore column look close to shore.
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) + Math.abs(dz) > 2) continue;
                Column bank = survey.column(x + dx, z + dz);
                if (bank != null && bank.grounded() && !bank.water()) return true;
            }
        return false;
    }

    public static BlockState state(int x, int z, boolean currentlyWet, Direction facing, Survey survey) {
        return allowsMud(x, z, survey)
                ? BeaverStructures.REINFORCED_MUD.getDefaultState().with(BeaverReinforcedMudBlock.FACING, facing)
                : BeaverDamLayout.solidState(currentlyWet);
    }

    /**
     * Read once per column while upgrading an old queue, before any new blocks are
     * placed. Keep this snapshot for the whole pass; construction must not redefine shore.
     */
    public static Survey liveSurvey(ServerWorld world, int referenceY) {
        Map<Long, Column> sampled = new HashMap<>();
        return (x, z) -> {
            long key = column(x, z);
            if (sampled.containsKey(key)) return sampled.get(key);
            BlockPos at = new BlockPos(x, referenceY, z);
            if (!BeaverEngineering.loaded(world, at)) return null;
            int ground = referenceY - 13, waterTop = referenceY - 13, waterBed = referenceY - 13;
            boolean grounded = false, water = false, bedFound = false;
            for (int y = Math.min(world.getTopY() - 1, referenceY + 12);
                    y >= Math.max(world.getBottomY(), referenceY - 12);
                    y--) {
                BlockPos pos = new BlockPos(x, y, z);
                BlockState state = world.getBlockState(pos);
                if (state.getFluidState().isIn(FluidTags.WATER)) {
                    water = true;
                    waterTop = Math.max(waterTop, y);
                }
                boolean support = !state.isIn(BlockTags.LOGS)
                        && !state.isIn(BlockTags.LEAVES)
                        && !BeaverDamLayout.structural(state)
                        && state.isSolidBlock(world, pos);
                if (water && !bedFound && y < waterTop && support) {
                    waterBed = y;
                    bedFound = true;
                }
                // A legacy submerged timber sill is not the original river bed.
                if (!grounded && support) {
                    grounded = true;
                    ground = y;
                }
            }
            Column column = new Column(grounded, water ? waterBed : ground, water, waterTop);
            sampled.put(key, column);
            return column;
        };
    }

    /** Converts only bank-fill jobs; indices, excavation and every unrelated queued action are retained. */
    static BeaverEngineering.WorkTarget normalizeBankWork(
            ServerWorld world, BeaverEngineering.WorkTarget job, Direction facing, Survey original) {
        if (!job.state().isOf(Blocks.MUD) && !job.state().isOf(BeaverStructures.REINFORCED_MUD)) return job;
        BlockPos pos = job.pos();
        BlockState state =
                state(pos.getX(), pos.getZ(), world.getFluidState(pos).isIn(FluidTags.WATER), facing, original);
        return new BeaverEngineering.WorkTarget(
                pos,
                BeaverDamLayout.structural(state) ? BeaverEngineering.WorkKind.DAM : BeaverEngineering.WorkKind.BANK,
                state);
    }

    /** Recheck a newly water-filled work cell without treating already reclaimed shore as a new baseline. */
    static boolean waterStillSafeForMud(ServerWorld world, BlockPos pos, int referenceY) {
        if (!world.getFluidState(pos).isIn(FluidTags.WATER)) return true;
        return allowsMud(pos.getX(), pos.getZ(), liveSurvey(world, referenceY));
    }
}
