package dev.riversandroots.beaver.engineering;

import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiPerformance;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

/**
 * Read-only hints for tree selection. A destructive gnaw always runs a fresh
 * scan. No entry holds a world or chunk reference, and all access is on the
 * server thread. Block edits invalidate only the cached trees they can affect.
 */
public final class BeaverTreeEligibilityCache {
    public static final int MAX_TREES = 1024, MAX_MATERIALS = 4096, TTL_TICKS = 200;
    private static final int RADIUS = 2, HEIGHT = dev.riversandroots.beaver.BeaverTreeFelling.MAX_HEIGHT;
    private static final Map<ServerWorld, WorldCache> WORLDS = new WeakHashMap<>();

    record Scan(boolean eligible, boolean cacheable) {}

    private record Entry(BlockPos root, boolean eligible, long checkedAt) {}

    private static final class WorldCache {
        final LinkedHashMap<Long, Entry> trees = new LinkedHashMap<>(128, .75f, true);
        final Map<Long, Set<Long>> byChunk = new HashMap<>();
        final IdentityHashMap<BlockState, Boolean> materials = new IdentityHashMap<>();

        void remove(long rootKey) {
            Entry old = trees.remove(rootKey);
            if (old == null) return;
            for (int x = (old.root.getX() - RADIUS) >> 4; x <= ((old.root.getX() + RADIUS) >> 4); x++)
                for (int z = (old.root.getZ() - RADIUS) >> 4; z <= ((old.root.getZ() + RADIUS) >> 4); z++) {
                    long chunk = ChunkPos.toLong(x, z);
                    Set<Long> keys = byChunk.get(chunk);
                    if (keys != null) {
                        keys.remove(rootKey);
                        if (keys.isEmpty()) byChunk.remove(chunk);
                    }
                }
        }

        void put(BlockPos root, boolean eligible, long now) {
            long key = root.asLong();
            remove(key);
            if (trees.size() >= MAX_TREES) remove(trees.firstEntry().getKey());
            trees.put(key, new Entry(root.toImmutable(), eligible, now));
            for (int x = (root.getX() - RADIUS) >> 4; x <= ((root.getX() + RADIUS) >> 4); x++)
                for (int z = (root.getZ() - RADIUS) >> 4; z <= ((root.getZ() + RADIUS) >> 4); z++)
                    byChunk.computeIfAbsent(ChunkPos.toLong(x, z), ignored -> new HashSet<>())
                            .add(key);
        }
    }

    private BeaverTreeEligibilityCache() {}

    static boolean canopy(ServerWorld world, BlockPos root, boolean fresh, Supplier<Scan> scan) {
        AiPerformance.flushPending(world);
        if (fresh) return scan.get().eligible;
        WorldCache cache = WORLDS.computeIfAbsent(world, ignored -> new WorldCache());
        Entry previous = cache.trees.get(root.asLong());
        long now = world.getTime();
        if (previous != null && now >= previous.checkedAt && now - previous.checkedAt < TTL_TICKS) {
            AiDiagnostics.increment(world, "beaver.tree.hit");
            return previous.eligible;
        }
        AiDiagnostics.increment(world, "beaver.tree.miss");
        if (previous != null) cache.remove(root.asLong());
        Scan result = scan.get();
        if (result.cacheable) cache.put(root, result.eligible, now);
        return result.eligible;
    }

    static boolean constructed(ServerWorld world, BlockState state, boolean fresh, BooleanSupplier classify) {
        AiPerformance.flushPending(world);
        if (fresh) return classify.getAsBoolean();
        WorldCache cache = WORLDS.computeIfAbsent(world, ignored -> new WorldCache());
        Boolean previous = cache.materials.get(state);
        if (previous != null) {
            AiDiagnostics.increment(world, "beaver.material.hit");
            return previous;
        }
        AiDiagnostics.increment(world, "beaver.material.miss");
        boolean result = classify.getAsBoolean();
        // Classification is cheap to rebuild; clearing at the hard cap avoids
        // unbounded modded block states or an additional per-query LRU allocation.
        if (cache.materials.size() >= MAX_MATERIALS) cache.materials.clear();
        cache.materials.put(state, result);
        return result;
    }

    /** Successful terrain edits and provenance-only player edits use this hook. */
    public static void blockChanged(ServerWorld world, BlockPos pos) {
        WorldCache cache = WORLDS.get(world);
        if (cache == null || cache.trees.isEmpty()) return;
        Set<Long> candidates = cache.byChunk.get(ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4));
        if (candidates == null) return;
        for (long key : candidates.toArray(Long[]::new)) {
            Entry entry = cache.trees.get(key);
            if (entry == null) continue;
            BlockPos root = entry.root;
            if (Math.abs((long) pos.getX() - root.getX()) <= RADIUS
                    && Math.abs((long) pos.getZ() - root.getZ()) <= RADIUS
                    && pos.getY() >= root.getY()
                    && pos.getY() <= root.getY() + HEIGHT) cache.remove(key);
        }
    }

    /** Loading an unseen corner may reveal a building; unloading hides evidence. */
    public static void chunkChanged(ServerWorld world, int chunkX, int chunkZ) {
        WorldCache cache = WORLDS.get(world);
        if (cache == null) return;
        Set<Long> affected = cache.byChunk.get(ChunkPos.toLong(chunkX, chunkZ));
        if (affected == null) return;
        for (long key : affected.toArray(Long[]::new)) cache.remove(key);
    }

    public static void clear(ServerWorld world) {
        WORLDS.remove(world);
    }
    /** Block tags can change classification without a block-state edit. */
    public static void clearAll() {
        WORLDS.clear();
    }

    static int treeCount(ServerWorld world) {
        WorldCache cache = WORLDS.get(world);
        return cache == null ? 0 : cache.trees.size();
    }

    static int materialCount(ServerWorld world) {
        WorldCache cache = WORLDS.get(world);
        return cache == null ? 0 : cache.materials.size();
    }
}
