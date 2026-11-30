package dev.riversandroots.beaver.engineering;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.GameRules;

/** Retires only the three recorded legacy lodge backing jobs, never nearby arbitrary dams. */
final class BeaverLodgeLayout {
    static final int CURRENT_REVISION = 1, SCAN_BUDGET = 64, WORLD_BUDGET = 128, RETRY_TICKS = 100;
    private static final int INSPECTION_COST = 4;

    private BeaverLodgeLayout() {}

    static boolean needsUpgrade(BeaverEngineeringState.Colony colony) {
        return colony.lodgeLayoutRevision < CURRENT_REVISION;
    }

    static boolean blocksWork(BeaverEngineeringState.Colony colony) {
        return needsUpgrade(colony) && (colony.lodgeLayoutPending == null || !colony.lodgeLayoutPending.queueRetired);
    }

    /** At most eight neighbouring queue positions are retained while reading a bounded slice. */
    static final class Pending {
        final int workSize;
        final BlockPos lodge;
        final Map<Long, Slot> neighbours = new HashMap<>();
        int cursor, chamberIndex = -1;
        BlockState chamber;
        boolean ambiguousChamber, queueRetired;
        long retryAfter = Long.MIN_VALUE;

        Pending(BeaverEngineeringState.Colony colony) {
            workSize = colony.work.size();
            lodge = colony.lodge.toImmutable();
        }
    }

    private static final class Slot {
        int index = -1;
        boolean ambiguous;
    }

    private record Candidate(int index, BlockPos pos, boolean removeBlock) {}

    /**
     * Reads at most SCAN_BUDGET queue entries plus four exact loaded positions per call.
     * The caller shares WORLD_BUDGET across colonies. No lookup here acquires chunk tickets.
     */
    static int step(ServerWorld world, BeaverEngineeringState data, BeaverEngineeringState.Colony colony, int budget) {
        if (!needsUpgrade(colony) || budget <= 0 || !world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING))
            return 0;
        Pending pending = colony.lodgeLayoutPending;
        if (pending == null || pending.workSize != colony.work.size() || !pending.lodge.equals(colony.lodge)) {
            pending = new Pending(colony);
            colony.lodgeLayoutPending = pending;
        }
        long now = world.getTime();
        // A changed world clock must not postpone a retry indefinitely.
        if (pending.retryAfter != Long.MIN_VALUE && now < pending.retryAfter && now >= pending.retryAfter - RETRY_TICKS)
            return 0;
        int used = 0, scanLimit = Math.min(SCAN_BUDGET, budget);
        while (pending.cursor < colony.work.size() && used < scanLimit) {
            inspectJob(pending, colony.work.get(pending.cursor), pending.cursor);
            pending.cursor++;
            used++;
        }
        if (pending.cursor < colony.work.size() || budget - used < INSPECTION_COST) return used;
        used += INSPECTION_COST;
        if (pending.ambiguousChamber
                || pending.chamber == null
                || data.placementOverflow
                || data.playerPlaced.contains(colony.lodge.asLong())) {
            finish(data, colony);
            return used;
        }
        if (!BeaverEngineering.loaded(world, colony.lodge)
                || !world.getWorldBorder().contains(colony.lodge)) {
            retry(pending, now);
            return used;
        }
        BlockState chamber = world.getBlockState(colony.lodge);
        // A changed, player-replaced, or missing completed chamber cannot establish ownership.
        if (chamber.isOf(BeaverStructures.LODGE)
                ? !chamber.equals(pending.chamber)
                : pending.chamberIndex < colony.workIndex
                        || !chamber.isReplaceable()
                        || !chamber.getFluidState().isEmpty()) {
            finish(data, colony);
            return used;
        }
        Direction entrance = pending.chamber.get(BeaverLodgeBlock.FACING);
        // Queue retirement is independent of completed-block cleanup. A protected
        // historical backing must never hold later legitimate construction hostage.
        List<Integer> unbuilt = new ArrayList<>(3);
        for (int offset = -1; offset <= 1; offset++) {
            BlockPos pos = colony.lodge.offset(entrance.getOpposite()).offset(entrance.rotateYClockwise(), offset);
            Slot slot = pending.neighbours.get(pos.asLong());
            if (slot != null
                    && slot.index >= colony.workIndex
                    && !slot.ambiguous
                    && pos.getY() > colony.surfaceY
                    && !retaining(data, pos)) unbuilt.add(slot.index);
        }
        if (!unbuilt.isEmpty()) {
            unbuilt.sort(Comparator.reverseOrder());
            for (int index : unbuilt) colony.work.remove(index);
            // Indices changed. Rebuild only the bounded inspection, with legitimate
            // work already released. A reload repeats this safe review from its queue.
            Pending corrected = new Pending(colony);
            corrected.queueRetired = true;
            colony.lodgeLayoutPending = corrected;
            data.markDirty();
            return used;
        }
        pending.queueRetired = true;
        List<Candidate> candidates = new ArrayList<>(3);
        for (int offset = -1; offset <= 1; offset++) {
            BlockPos pos = colony.lodge.offset(entrance.getOpposite()).offset(entrance.rotateYClockwise(), offset);
            Slot slot = pending.neighbours.get(pos.asLong());
            if (slot == null
                    || slot.index < 0
                    || slot.ambiguous
                    || pos.getY() <= colony.surfaceY
                    || retaining(data, pos)) continue;
            if (slot.index >= colony.workIndex) continue;
            if (data.playerPlaced.contains(pos.asLong())) continue;
            if (!BeaverEngineering.loaded(world, pos)
                    || !world.getWorldBorder().contains(pos)
                    || !BeaverEngineering.permitted(world, pos, colony.id)) {
                retry(pending, now);
                return used;
            }
            BlockState actual = world.getBlockState(pos);
            // Saved progress proves placement. Changed cells (including wet dams)
            // are preserved with their historical entry rather than reinterpreted.
            if (!actual.equals(BeaverStructures.DAM.getDefaultState()) && !actual.isAir()) continue;
            candidates.add(new Candidate(slot.index, pos, actual.equals(BeaverStructures.DAM.getDefaultState())));
        }
        // All candidates are loaded and authorised before the first mutation. If a write is
        // refused, retain the queue and retry; already cleared air is safe after save/reload.
        for (Candidate candidate : candidates)
            if (candidate.removeBlock) {
                if (data.playerPlaced.contains(candidate.pos.asLong())
                        || retaining(data, candidate.pos)
                        || !BeaverEngineering.permitted(world, candidate.pos, colony.id)
                        || !world.getBlockState(candidate.pos).equals(BeaverStructures.DAM.getDefaultState())
                        || !world.setBlockState(candidate.pos, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL)) {
                    retry(pending, now);
                    return used;
                }
                data.markDirty();
            }
        candidates.sort(Comparator.comparingInt(Candidate::index).reversed());
        for (Candidate candidate : candidates) {
            colony.work.remove(candidate.index);
            if (candidate.index < colony.workIndex) colony.workIndex--;
        }
        finish(data, colony);
        return used;
    }

    private static void inspectJob(Pending pending, BeaverEngineering.WorkTarget job, int index) {
        if (job.pos().equals(pending.lodge) && job.kind() == BeaverEngineering.WorkKind.LODGE) {
            if (pending.chamber != null || !job.state().isOf(BeaverStructures.LODGE)) pending.ambiguousChamber = true;
            else {
                pending.chamber = job.state();
                pending.chamberIndex = index;
            }
        }
        long dx = (long) job.pos().getX() - pending.lodge.getX(),
                dz = (long) job.pos().getZ() - pending.lodge.getZ();
        if (job.pos().getY() != pending.lodge.getY() || Math.abs(dx) > 1 || Math.abs(dz) > 1 || dx == 0 && dz == 0)
            return;
        Slot slot = pending.neighbours.computeIfAbsent(job.pos().asLong(), ignored -> new Slot());
        if (job.kind() == BeaverEngineering.WorkKind.LODGE
                && job.state().equals(BeaverStructures.DAM.getDefaultState())) {
            if (slot.index >= 0) slot.ambiguous = true;
            else slot.index = index;
        } else if (!job.state().isAir()) slot.ambiguous = true;
    }

    private static boolean retaining(BeaverEngineeringState data, BlockPos pos) {
        long packed = pos.asLong();
        for (var other : data.colonies.values())
            if (other.dam.contains(packed) || other.boundary.contains(packed)) return true;
        return false;
    }

    private static void retry(Pending pending, long now) {
        pending.retryAfter = now + RETRY_TICKS;
    }

    private static void finish(BeaverEngineeringState data, BeaverEngineeringState.Colony colony) {
        colony.lodgeLayoutRevision = CURRENT_REVISION;
        colony.lodgeLayoutPending = null;
        data.markDirty();
    }
}
