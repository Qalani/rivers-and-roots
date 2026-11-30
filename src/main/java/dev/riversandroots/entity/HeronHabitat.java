package dev.riversandroots.entity;

import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiPerformance;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;

/** The same shore rule is used for spawning, destinations, and every path node. */
public final class HeronHabitat {
    private static final int SHALLOW = 1, WADING = 2;
    private static final int MAX_CELLS = 8192;
    private static final long MAX_AGE = 80;
    // Only the server thread uses these caches. Values never retain their world.
    private static final Map<ServerWorld, Cells> WORLDS = new WeakHashMap<>();

    private HeronHabitat() {}

    public static boolean isWater(BlockView world, BlockPos pos) {
        if (world instanceof ServerWorld server && !server.isChunkLoaded(pos)) return false;
        return water(world, pos);
    }

    private static boolean water(BlockView world, BlockPos pos) {
        return world.getFluidState(pos).isIn(FluidTags.WATER);
    }

    public static boolean isShallowWater(BlockView world, BlockPos feet) {
        if (world instanceof ServerWorld server) return (cell(server, feet) & SHALLOW) != 0;
        return shallow(world, feet);
    }

    private static boolean shallow(BlockView world, BlockPos feet) {
        return water(world, feet)
                && !water(world, feet.up())
                && !water(world, feet.down())
                && !world.getBlockState(feet.down())
                        .getCollisionShape(world, feet.down())
                        .isEmpty();
    }

    public static boolean isWadingCell(BlockView world, BlockPos feet) {
        if (world instanceof ServerWorld server) return (cell(server, feet) & WADING) != 0;
        return wading(world, feet);
    }

    private static boolean wading(BlockView world, BlockPos feet) {
        if (shallow(world, feet)) return true;
        if (!world.getFluidState(feet).isEmpty()
                || !world.getBlockState(feet).getCollisionShape(world, feet).isEmpty()
                || world.getBlockState(feet.down())
                        .getCollisionShape(world, feet.down())
                        .isEmpty()) return false;
        for (Direction direction : Direction.Type.HORIZONTAL) {
            BlockPos edge = feet.offset(direction);
            if (water(world, edge) || water(world, edge.down())) return true;
        }
        return false;
    }

    /** Checks the complete shore footprint, including a neighbouring chunk at a border. */
    public static boolean readable(ServerWorld world, BlockPos feet) {
        int x = feet.getX(), z = feet.getZ();
        if (!world.isChunkLoaded(x >> 4, z >> 4)) return false;
        if ((x & 15) == 0 && !world.isChunkLoaded((x - 1) >> 4, z >> 4)) return false;
        if ((x & 15) == 15 && !world.isChunkLoaded((x + 1) >> 4, z >> 4)) return false;
        if ((z & 15) == 0 && !world.isChunkLoaded(x >> 4, (z - 1) >> 4)) return false;
        return (z & 15) != 15 || world.isChunkLoaded(x >> 4, (z + 1) >> 4);
    }

    private static int cell(ServerWorld world, BlockPos feet) {
        if (!readable(world, feet)) return 0;
        // Other mods may make asynchronous reads; do not share a mutable cache
        // with those threads or turn their request into a server chunk load.
        if (!world.getServer().isOnThread()) return classify(world, feet);
        AiPerformance.flushPending(world);
        Cells cells = WORLDS.computeIfAbsent(world, ignored -> new Cells());
        long key = feet.asLong(), now = world.getTime();
        Entry known = cells.entries.getAndMoveToLast(key);
        if (known != null && now >= known.at && now - known.at < MAX_AGE) {
            AiDiagnostics.increment(world, "heron.habitat.hit");
            return known.flags;
        }
        AiDiagnostics.increment(world, "heron.habitat.miss");
        AiDiagnostics.increment(world, "heron.habitat.scan");
        int flags = classify(world, feet);
        // Context-dependent shapes / block entities may change without a block
        // update. Keep evaluating those live rather than caching their answer.
        BlockState state = world.getBlockState(feet), below = world.getBlockState(feet.down());
        if (!dynamic(state) && !dynamic(below)) cells.put(key, new Entry(now, flags));
        else cells.remove(key);
        return flags;
    }

    private static boolean dynamic(BlockState state) {
        return state.getBlock().hasDynamicBounds() || state.hasBlockEntity();
    }

    private static int classify(BlockView world, BlockPos feet) {
        if (shallow(world, feet)) return SHALLOW | WADING;
        if (!world.getFluidState(feet).isEmpty()
                || !world.getBlockState(feet).getCollisionShape(world, feet).isEmpty()
                || world.getBlockState(feet.down())
                        .getCollisionShape(world, feet.down())
                        .isEmpty()) return 0;
        for (Direction direction : Direction.Type.HORIZONTAL) {
            BlockPos edge = feet.offset(direction);
            if (water(world, edge) || water(world, edge.down())) return WADING;
        }
        return 0;
    }

    /** No world reads or scans: only cells whose fluid/bed footprint touched this edit. */
    public static void blockChanged(ServerWorld world, BlockPos changed) {
        Cells cells = WORLDS.get(world);
        if (cells == null) return;
        cells.remove(changed.asLong());
        cells.remove(changed.up().asLong());
        cells.remove(changed.down().asLong());
        for (Direction side : Direction.Type.HORIZONTAL) {
            BlockPos adjacent = changed.offset(side);
            cells.remove(adjacent.asLong());
            cells.remove(adjacent.up().asLong());
        }
    }

    /** Chunk lifecycle invalidation includes the neighbouring one-cell shore rim. */
    public static void chunkChanged(ServerWorld world, int x, int z) {
        Cells cells = WORLDS.get(world);
        if (cells == null) return;
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                LongOpenHashSet keys = cells.byChunk.get(ChunkPos.toLong(x + dx, z + dz));
                if (keys == null) continue;
                for (long key : keys.toLongArray()) {
                    int px = BlockPos.unpackLongX(key), pz = BlockPos.unpackLongZ(key);
                    if (px >= (x << 4) - 1 && px <= (x << 4) + 16 && pz >= (z << 4) - 1 && pz <= (z << 4) + 16)
                        cells.remove(key);
                }
            }
    }

    public static void clear(ServerWorld world) {
        WORLDS.remove(world);
    }

    public static void clearAll() {
        WORLDS.clear();
    }

    private record Entry(long at, int flags) {}

    private static final class Cells {
        final Long2ObjectLinkedOpenHashMap<Entry> entries = new Long2ObjectLinkedOpenHashMap<>();
        final Long2ObjectOpenHashMap<LongOpenHashSet> byChunk = new Long2ObjectOpenHashMap<>();

        void put(long key, Entry entry) {
            if (!entries.containsKey(key)) {
                if (entries.size() >= MAX_CELLS) remove(entries.firstLongKey());
                long chunk = chunk(key);
                byChunk.computeIfAbsent(chunk, ignored -> new LongOpenHashSet()).add(key);
            }
            entries.putAndMoveToLast(key, entry);
        }

        void remove(long key) {
            if (entries.remove(key) == null) return;
            long chunk = chunk(key);
            LongOpenHashSet keys = byChunk.get(chunk);
            if (keys != null) {
                keys.remove(key);
                if (keys.isEmpty()) byChunk.remove(chunk);
            }
        }

        static long chunk(long key) {
            return ChunkPos.toLong(BlockPos.unpackLongX(key) >> 4, BlockPos.unpackLongZ(key) >> 4);
        }
    }
}
