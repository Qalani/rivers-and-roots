package dev.riversandroots.performance;

import dev.riversandroots.beaver.engineering.BeaverEngineering;
import dev.riversandroots.beaver.engineering.BeaverTreeEligibilityCache;
import dev.riversandroots.entity.HeronHabitat;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/** Server-thread invalidation hooks; neither reads terrain nor changes another system's work schedule. */
public final class AiPerformance {
    private static final java.util.Set<ServerWorld> PENDING = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private AiPerformance() {}

    public static void register() {
        ServerTickEvents.START_WORLD_TICK.register(AiPerformance::flushPending);
        ServerChunkEvents.CHUNK_LOAD.register(
                (world, chunk) -> chunkChanged(world, chunk.getPos().x, chunk.getPos().z));
        ServerChunkEvents.CHUNK_UNLOAD.register(
                (world, chunk) -> chunkChanged(world, chunk.getPos().x, chunk.getPos().z));
        ServerWorldEvents.UNLOAD.register((server, world) -> {
            PENDING.remove(world);
            BeaverTreeEligibilityCache.clear(world);
            HeronHabitat.clear(world);
            AiWorldRevision.clear(world);
            AiWorkBudget.clear(world);
            AiDiagnostics.clear(world);
        });
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, manager, success) -> {
            if (!success) return;
            BeaverTreeEligibilityCache.clearAll();
            HeronHabitat.clearAll();
            AiWorldRevision.invalidateAll();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            PENDING.clear();
            BeaverTreeEligibilityCache.clearAll();
            HeronHabitat.clearAll();
            AiWorldRevision.clearAll();
            AiWorkBudget.clearAll();
            AiDiagnostics.clearAll();
        });
    }

    public static void blockChanged(ServerWorld world, BlockPos pos) {
        if (!world.getServer().isOnThread()) {
            PENDING.add(world);
            return;
        }
        BeaverTreeEligibilityCache.blockChanged(world, pos);
        HeronHabitat.blockChanged(world, pos);
        AiWorldRevision.blockChanged(world, pos);
        BeaverEngineering.blockStateChanged(world, pos);
    }

    private static void chunkChanged(ServerWorld world, int x, int z) {
        if (!world.getServer().isOnThread()) {
            PENDING.add(world);
            return;
        }
        BeaverTreeEligibilityCache.chunkChanged(world, x, z);
        HeronHabitat.chunkChanged(world, x, z);
        AiWorldRevision.chunkChanged(world, x, z);
    }

    /** Coalesce any worker-thread notifications without touching server-owned maps off-thread. */
    public static void flushPending(ServerWorld world) {
        if (!PENDING.contains(world) || !world.getServer().isOnThread() || !PENDING.remove(world)) return;
        BeaverTreeEligibilityCache.clear(world);
        HeronHabitat.clear(world);
        AiWorldRevision.invalidate(world);
    }
}
