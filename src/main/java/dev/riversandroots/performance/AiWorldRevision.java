package dev.riversandroots.performance;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

/** Bounded geometry epochs. Reading an epoch never reads a block or obtains a chunk. */
public final class AiWorldRevision {
    private static final int MAX_CHUNKS = 4096;
    private static final Map<ServerWorld, Revisions> WORLDS = new WeakHashMap<>();

    private AiWorldRevision() {}

    public static long at(ServerWorld world, BlockPos pos) {
        AiPerformance.flushPending(world);
        Revisions revisions = WORLDS.computeIfAbsent(world, ignored -> new Revisions());
        return Math.max(
                revisions.floor, revisions.chunks.getOrDefault(ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4), 0L));
    }

    public static long revision(ServerWorld world) {
        AiPerformance.flushPending(world);
        return WORLDS.computeIfAbsent(world, ignored -> new Revisions()).sequence;
    }

    public static long areaRevision(ServerWorld world, BlockPos from, BlockPos to, int marginBlocks) {
        AiPerformance.flushPending(world);
        Revisions revisions = WORLDS.computeIfAbsent(world, ignored -> new Revisions());
        int margin = Math.max(0, Math.min(128, marginBlocks));
        int minX = (Math.min(from.getX(), to.getX()) - margin) >> 4;
        int maxX = (Math.max(from.getX(), to.getX()) + margin) >> 4;
        int minZ = (Math.min(from.getZ(), to.getZ()) - margin) >> 4;
        int maxZ = (Math.max(from.getZ(), to.getZ()) + margin) >> 4;
        // Unusually distant targets use a conservative global stamp, avoiding large loops.
        if ((long) (maxX - minX + 1) * (maxZ - minZ + 1) > 256) return revisions.sequence;
        long newest = revisions.floor;
        for (int x = minX; x <= maxX; x++)
            for (int z = minZ; z <= maxZ; z++)
                newest = Math.max(newest, revisions.chunks.getOrDefault(ChunkPos.toLong(x, z), 0L));
        return newest;
    }

    public static void blockChanged(ServerWorld world, BlockPos pos) {
        chunkChanged(world, pos.getX() >> 4, pos.getZ() >> 4);
    }

    public static void chunkChanged(ServerWorld world, int x, int z) {
        Revisions revisions = WORLDS.get(world);
        if (revisions == null) return;
        long key = ChunkPos.toLong(x, z);
        long stamp = ++revisions.sequence;
        if (!revisions.chunks.containsKey(key) && revisions.chunks.size() == MAX_CHUNKS) {
            revisions.chunks.clear();
            revisions.floor = stamp; // Eviction must invalidate old readers, never resurrect a stamp.
        }
        revisions.chunks.put(key, stamp);
    }

    public static void invalidateAll() {
        for (Revisions revisions : WORLDS.values()) {
            revisions.floor = ++revisions.sequence;
            revisions.chunks.clear();
        }
    }

    public static void invalidate(ServerWorld world) {
        Revisions revisions = WORLDS.get(world);
        if (revisions != null) {
            revisions.floor = ++revisions.sequence;
            revisions.chunks.clear();
        }
    }

    public static void clear(ServerWorld world) {
        WORLDS.remove(world);
    }

    public static void clearAll() {
        WORLDS.clear();
    }

    private static final class Revisions {
        long sequence = 1;
        long floor = 1;
        final Long2LongOpenHashMap chunks = new Long2LongOpenHashMap();
    }
}
