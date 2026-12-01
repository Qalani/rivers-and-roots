package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Comparator;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.PersistentState;

/**
 * Keeps the landings of working delivery routes loaded and ticking, so their crews, cranes and route controllers keep
 * running while players are away.
 *
 * <p>Each held chunk gets one ticket of this mod's own type at the same level as {@code /forceload}: the chunk itself
 * ticks entities and block entities. A distinct ticket type matters: vanilla merges identical tickets, so reusing the
 * forced type would let a player's {@code /forceload remove} (or anything else releasing that chunk) silently drop the
 * route's hold. Holds are reference-counted per chunk, saved with the world, re-applied when it loads, and never
 * written to the world's force-load list. Boats crossing unloaded river do not need chunks: they travel as stowed
 * data (see {@link RiverDeliveryLandingBlockEntity}).
 */
public final class DeliveryChunkLoader extends PersistentState {
    private static final Type<DeliveryChunkLoader> TYPE =
            new Type<>(DeliveryChunkLoader::new, DeliveryChunkLoader::read, null);
    /** Radius 2 puts the held chunk at level 31, entity ticking, exactly like a force-loaded chunk. */
    private static final int TICKET_RADIUS = 2;

    private static final ChunkTicketType<ChunkPos> TICKET =
            ChunkTicketType.create("riversandroots_delivery", Comparator.comparingLong(ChunkPos::toLong));
    private static final int PRUNE_INTERVAL = 200;

    /** Landing position to the chunks it holds. */
    private final Long2ObjectOpenHashMap<LongSet> holds = new Long2ObjectOpenHashMap<>();
    /** Chunk to number of landings holding it; rebuilt from {@link #holds}. */
    private final Long2IntOpenHashMap counts = new Long2IntOpenHashMap();

    private boolean applied;

    public static DeliveryChunkLoader get(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE, "riversandroots_delivery_chunks");
    }

    public static void register() {
        ServerWorldEvents.LOAD.register((server, world) -> get(world).apply(world));
        // Vanilla stops ticking entities and block entities in a world with no players and no /forceload chunks
        // after 300 idle ticks; this mod's own tickets do not count, so a holding world stays awake.
        ServerTickEvents.START_WORLD_TICK.register(world -> {
            if (!get(world).counts.isEmpty()) world.resetIdleTimeout();
        });
        ServerTickEvents.END_WORLD_TICK.register(world -> {
            if (Math.floorMod(world.getTime(), PRUNE_INTERVAL) == 0) get(world).prune(world);
        });
    }

    static boolean enabled() {
        return RiversAndRoots.CONFIG == null || RiversAndRoots.CONFIG.deliveryChunkLoading;
    }

    private static int limit() {
        return RiversAndRoots.CONFIG == null ? 64 : RiversAndRoots.CONFIG.deliveryMaxLoadedChunks;
    }

    /** Chunks covering a landing, its side docks, rear store and the open water in front: three blocks each way. */
    static LongSet area(BlockPos landing, LongSet into) {
        for (int dx = -3; dx <= 3; dx += 3)
            for (int dz = -3; dz <= 3; dz += 3)
                into.add(ChunkPos.toLong((landing.getX() + dx) >> 4, (landing.getZ() + dz) >> 4));
        return into;
    }

    /**
     * Makes this landing hold exactly {@code wanted}. Returns false, holding nothing new, if the world's delivery
     * chunk limit would be exceeded.
     */
    boolean hold(ServerWorld world, BlockPos landing, LongSet wanted) {
        apply(world);
        long key = landing.asLong();
        LongSet current = holds.get(key);
        if (current == null ? wanted.isEmpty() : current.equals(wanted)) return true;
        int added = 0;
        for (long chunk : wanted)
            if ((current == null || !current.contains(chunk)) && !counts.containsKey(chunk)) added++;
        if (added > 0 && counts.size() + added > limit()) return false;
        for (long chunk : wanted) if (current == null || !current.contains(chunk)) increment(world, chunk);
        if (current != null) for (long chunk : current) if (!wanted.contains(chunk)) decrement(world, chunk);
        if (wanted.isEmpty()) holds.remove(key);
        else holds.put(key, new LongOpenHashSet(wanted));
        markDirty();
        return true;
    }

    void release(ServerWorld world, BlockPos landing) {
        hold(world, landing, LongSet.of());
    }

    /** Releases every hold in this world. */
    public void releaseAll(ServerWorld world) {
        for (long key : new LongOpenHashSet(holds.keySet())) release(world, BlockPos.fromLong(key));
    }

    boolean holding(BlockPos landing) {
        return holds.containsKey(landing.asLong());
    }

    int loadedChunks() {
        return counts.size();
    }

    private void increment(ServerWorld world, long chunk) {
        if (counts.addTo(chunk, 1) == 0) {
            ChunkPos pos = new ChunkPos(chunk);
            world.getChunkManager().addTicket(TICKET, pos, TICKET_RADIUS, pos);
        }
    }

    private void decrement(ServerWorld world, long chunk) {
        if (counts.addTo(chunk, -1) > 1) return;
        counts.remove(chunk);
        ChunkPos pos = new ChunkPos(chunk);
        world.getChunkManager().removeTicket(TICKET, pos, TICKET_RADIUS, pos);
    }

    /** Re-creates the tickets for saved holds once per running world. */
    private void apply(ServerWorld world) {
        if (applied) return;
        applied = true;
        counts.clear();
        if (!enabled()) {
            holds.clear();
            markDirty();
            return;
        }
        for (LongSet chunks : holds.values()) for (long chunk : chunks) increment(world, chunk);
    }

    /** Drops holds whose landing is gone. Each landing also refreshes its own hold every second. */
    private void prune(ServerWorld world) {
        apply(world);
        if (!enabled()) {
            for (long key : new LongOpenHashSet(holds.keySet())) release(world, BlockPos.fromLong(key));
            return;
        }
        for (long key : new LongOpenHashSet(holds.keySet())) {
            BlockPos landing = BlockPos.fromLong(key);
            if (FisheryUpgrades.loaded(world, landing)
                    && !(world.getBlockEntity(landing) instanceof RiverDeliveryLandingBlockEntity))
                release(world, landing);
        }
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        NbtList list = new NbtList();
        for (var entry : holds.long2ObjectEntrySet()) {
            NbtCompound hold = new NbtCompound();
            hold.putLong("Landing", entry.getLongKey());
            hold.putLongArray("Chunks", entry.getValue().toLongArray());
            list.add(hold);
        }
        nbt.put("Holds", list);
        return nbt;
    }

    private static DeliveryChunkLoader read(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        DeliveryChunkLoader state = new DeliveryChunkLoader();
        NbtList list = nbt.getList("Holds", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < list.size(); i++) {
            NbtCompound hold = list.getCompound(i);
            long[] chunks = hold.getLongArray("Chunks");
            if (chunks.length > 0 && chunks.length <= 64)
                state.holds.put(hold.getLong("Landing"), new LongOpenHashSet(chunks));
        }
        return state;
    }
}
