package dev.riversandroots.beaver.engineering;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

/** Incremental containment checks and bottom-up, ownership-preserving pool filling. */
final class BeaverPoolHydrology {
    private BeaverPoolHydrology() {}

    static final class Verification {
        final List<Long> supports;
        final int damCount, boundaryCount, workCount, fillCount;
        final long[] chunks;
        int cursor, watchCursor;
        int layer = Integer.MIN_VALUE;
        boolean complete;

        Verification(BeaverEngineeringState.Colony c) {
            var unique = new LinkedHashSet<Long>(c.dam);
            unique.addAll(c.boundary);
            supports = new ArrayList<>(unique);
            damCount = c.dam.size();
            boundaryCount = c.boundary.size();
            workCount = c.work.size();
            fillCount = c.fill.size();
            var terrain = new LinkedHashSet<Long>();
            terrain.add(ChunkPos.toLong(c.anchor.getX() >> 4, c.anchor.getZ() >> 4));
            for (long key : supports) {
                BlockPos p = BlockPos.fromLong(key);
                terrain.add(ChunkPos.toLong(p.getX() >> 4, p.getZ() >> 4));
            }
            chunks = terrain.stream().mapToLong(Long::longValue).toArray();
        }

        boolean matches(BeaverEngineeringState.Colony c) {
            return damCount == c.dam.size()
                    && boundaryCount == c.boundary.size()
                    && workCount == c.work.size()
                    && fillCount == c.fill.size();
        }
    }

    static void invalidate(BeaverEngineeringState.Colony c) {
        c.poolHydrology = null;
    }

    private static Verification verification(BeaverEngineeringState.Colony c) {
        if (c.poolHydrology == null || !c.poolHydrology.matches(c)) c.poolHydrology = new Verification(c);
        return c.poolHydrology;
    }

    private static boolean terrainReady(ServerWorld world, BeaverEngineeringState.Colony c, Verification check) {
        // The fixed 52-block saved footprint spans at most eight chunks per axis.
        // This inexpensive availability check never loads terrain and does not
        // substitute a previous scan for an unloaded retaining bank.
        for (long key : check.chunks) {
            ChunkPos p = new ChunkPos(key);
            if (world.getChunkManager().getWorldChunk(p.x, p.z) == null) {
                // Its saved terrain may change while unavailable. Revalidate
                // the whole retaining boundary before resuming any layer.
                check.cursor = 0;
                check.complete = false;
                c.notice = "Pool filling is waiting for its retaining banks to load";
                return false;
            }
        }
        return true;
    }

    static boolean retains(ServerWorld world, BeaverEngineeringState.Colony c, BlockPos p) {
        BlockState state = world.getBlockState(p);
        return c.dam.contains(p.asLong())
                ? BeaverDamLayout.structural(state)
                : state.isSolidBlock(world, p) || BeaverDamLayout.retainsWater(state);
    }

    private static boolean supportIntact(
            ServerWorld world, BeaverEngineeringState data, BeaverEngineeringState.Colony c, long key) {
        BlockPos p = BlockPos.fromLong(key);
        if (!world.isInBuildLimit(p) || !world.getWorldBorder().contains(p) || !retains(world, c, p)) {
            BeaverEngineering.beginDrain(data, c, "The retaining structure was opened; withdrawing its added water");
            return false;
        }
        return true;
    }

    static int monitor(ServerWorld world, BeaverEngineeringState data, BeaverEngineeringState.Colony c, int budget) {
        if (budget <= 0) return 0;
        if (c.dam.isEmpty()) {
            BeaverEngineering.beginDrain(data, c, "The dam is missing; withdrawing its added water");
            return 0;
        }
        var check = verification(c);
        if (!terrainReady(world, c, check)) return 0;
        int used = 0;
        while (!check.complete && used < budget) {
            if (check.cursor >= check.supports.size()) {
                check.complete = true;
                break;
            }
            used++;
            if (!supportIntact(world, data, c, check.supports.get(check.cursor++))) return used;
        }
        if (check.cursor >= check.supports.size()) check.complete = true;
        while (check.complete && used < budget && !check.supports.isEmpty()) {
            used++;
            if (!supportIntact(world, data, c, check.supports.get(check.watchCursor))) return used;
            check.watchCursor = (check.watchCursor + 1) % check.supports.size();
        }
        return used;
    }

    static int fill(
            ServerWorld world,
            BeaverEngineeringState data,
            BeaverEngineeringState.Colony c,
            int budget,
            int waterBudget) {
        if (budget <= 0 || c.phase != BeaverEngineeringState.Phase.FILLING) return 0;
        if (c.workIndex < c.work.size()) {
            c.notice = "Finishing the retaining structures before raising the pool";
            return 0;
        }
        if (c.surfaceY < c.anchor.getY() || c.surfaceY > c.anchor.getY() + BeaverEngineering.MAX_RISE) {
            BeaverEngineering.beginDrain(data, c, "The saved pool level exceeds the two-block rise limit");
            return 0;
        }
        if (c.dam.isEmpty()) {
            BeaverEngineering.beginDrain(data, c, "The dam is missing; withdrawing its added water");
            return 0;
        }
        var check = verification(c);
        if (!terrainReady(world, c, check)) return 0;
        int layer = c.fillIndex < c.fill.size()
                ? BlockPos.fromLong(c.fill.get(c.fillIndex)).getY()
                : c.surfaceY;
        if (check.layer != layer) {
            check.layer = layer;
            check.cursor = 0;
            check.complete = false;
        }
        int used = 0, placed = 0;
        while (!check.complete && used < budget) {
            if (check.cursor >= check.supports.size()) {
                check.complete = true;
                break;
            }
            used++;
            if (!supportIntact(world, data, c, check.supports.get(check.cursor++))) return used;
        }
        if (check.cursor >= check.supports.size()) check.complete = true;
        if (!check.complete) {
            c.notice = "Checking the retaining banks before the next water layer: " + check.cursor + "/"
                    + check.supports.size();
            return used;
        }
        // Continue observing changed natural banks between complete layer checks.
        // Player edits and the mod's structural blocks additionally invalidate the
        // check immediately. A one-unit caller can still make finite progress.
        int watch = Math.min(8, Math.max(0, (budget - used) / 4));
        for (int i = 0; i < watch && !check.supports.isEmpty(); i++) {
            used++;
            if (!supportIntact(world, data, c, check.supports.get(check.watchCursor))) return used;
            check.watchCursor = (check.watchCursor + 1) % check.supports.size();
        }
        while (c.fillIndex < c.fill.size() && used < budget && placed < waterBudget) {
            BlockPos p = BlockPos.fromLong(c.fill.get(c.fillIndex));
            if (p.getY() != check.layer) break;
            used++;
            if (p.getY() > c.surfaceY || p.getY() > c.anchor.getY() + BeaverEngineering.MAX_RISE) {
                BeaverEngineering.beginDrain(data, c, "The saved fill queue exceeds its approved water level");
                return used;
            }
            if (!BeaverEngineering.loaded(world, p) || !BeaverEngineering.loaded(world, p.down())) {
                c.notice = "Pool filling is waiting for the next water layer to load";
                break;
            }
            BlockState old = world.getBlockState(p);
            if (old.getFluidState().isIn(FluidTags.WATER) && old.getFluidState().isStill()) {
                // Natural water, player sources and another pool remain unowned.
                c.fillIndex++;
                data.markDirty();
                continue;
            }
            if (!BeaverEngineering.permitted(world, p, c.id) || BeaverEngineering.knownPlayerBuild(world, p)) {
                c.notice = "A protected position pauses the pool filling";
                break;
            }
            if (!old.getFluidState().isIn(FluidTags.WATER) && !BeaverEngineering.isLightVegetation(old)) {
                c.notice = "A changed block occupies the next water layer; clear it before filling continues";
                break;
            }
            BlockPos below = p.down();
            BlockState support = world.getBlockState(below);
            if (!support.getFluidState().isIn(FluidTags.WATER)
                    && !support.isSolidBlock(world, below)
                    && !BeaverDamLayout.retainsWater(support)) {
                c.notice = "The lower water layer needs a continuous bed or water before this layer can rise";
                break;
            }
            if (!world.setBlockState(p, BeaverStructures.POND_WATER.getDefaultState(), Block.NOTIFY_ALL)) {
                c.notice = "The next pool cell could not be filled; the colony will retry it";
                break;
            }
            // Ownership is committed only after the real placement succeeds.
            c.addedWater.put(p.asLong(), old);
            BeaverEngineering.clearSupersededRestorationRecord(data, p);
            c.engineeringStarted = true;
            c.fillIndex++;
            placed++;
            data.markDirty();
            c.notice = "Raising the pool by " + (c.surfaceY - c.anchor.getY()) + " block(s): " + c.fillIndex + "/"
                    + c.fill.size();
        }
        if (c.fillIndex >= c.fill.size()) {
            c.phase = BeaverEngineeringState.Phase.ESTABLISHED;
            c.notice = "An established beaver pool with an open lower dam passage";
            data.markDirty();
        }
        return used;
    }
}
