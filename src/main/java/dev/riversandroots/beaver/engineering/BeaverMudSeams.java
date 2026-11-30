package dev.riversandroots.beaver.engineering;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.block.Block;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;

/** Gradually repairs pre-1.14 stacked banks when their already-loaded chunks return. */
public final class BeaverMudSeams {
    private static final int CELLS_PER_TICK = 1024;
    private static final Map<ServerWorld, LinkedHashMap<Long, Cursor>> WORK = new IdentityHashMap<>();
    private static boolean registered;

    private BeaverMudSeams() {}

    public static void register() {
        if (registered) return;
        registered = true;
        ServerChunkEvents.CHUNK_LOAD.register((world, chunk) -> enqueue(world, chunk));
        ServerChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> {
            var queue = WORK.get(world);
            if (queue != null) queue.remove(chunk.getPos().toLong());
        });
        ServerTickEvents.END_WORLD_TICK.register(world -> step(world, CELLS_PER_TICK));
        ServerWorldEvents.UNLOAD.register((server, world) -> WORK.remove(world));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> WORK.clear());
    }

    static void enqueue(ServerWorld world, WorldChunk chunk) {
        for (var section : chunk.getSectionArray())
            if (section.hasAny(s -> s.isOf(BeaverStructures.REINFORCED_MUD))) {
                WORK.computeIfAbsent(world, ignored -> new LinkedHashMap<>())
                        .putIfAbsent(chunk.getPos().toLong(), new Cursor());
                return;
            }
    }

    static int step(ServerWorld world, int budget) {
        var queue = WORK.get(world);
        if (queue == null) return 0;
        int used = 0;
        while (used < budget && !queue.isEmpty()) {
            var entry = queue.entrySet().iterator().next();
            ChunkPos key = new ChunkPos(entry.getKey());
            WorldChunk chunk = world.getChunkManager().getWorldChunk(key.x, key.z);
            if (chunk == null) {
                queue.remove(entry.getKey());
                used++;
                continue;
            }
            Cursor cursor = entry.getValue();
            if (cursor.section >= chunk.getSectionArray().length) {
                queue.remove(entry.getKey());
                used++;
                continue;
            }
            var section = chunk.getSection(cursor.section);
            if (cursor.cell == 0 && !section.hasAny(s -> s.isOf(BeaverStructures.REINFORCED_MUD))) {
                cursor.section++;
                used++;
                continue;
            }
            int index = cursor.cell++, x = index & 15, z = (index >> 4) & 15, y = (index >> 8) & 15;
            var state = section.getBlockState(x, y, z);
            if (state.isOf(BeaverStructures.REINFORCED_MUD)) {
                BlockPos pos = new BlockPos(
                        key.getStartX() + x, world.getBottomY() + cursor.section * 16 + y, key.getStartZ() + z);
                var corrected = BeaverReinforcedMudBlock.withCover(state, world, pos);
                if (corrected != state) world.setBlockState(pos, corrected, Block.NOTIFY_ALL);
            }
            if (cursor.cell == 4096) {
                cursor.cell = 0;
                cursor.section++;
            }
            used++;
        }
        if (queue.isEmpty()) WORK.remove(world);
        return used;
    }

    private static final class Cursor {
        int section, cell;
    }
}
