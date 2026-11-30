package dev.riversandroots.performance;

import dev.riversandroots.RiversAndRoots;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.world.ServerWorld;

/** Shared server-thread quota for Rivers and Roots animal A* requests, scoped to each world. */
public final class AiWorkBudget {
    private static final Map<ServerWorld, PathRequestBudget> WORLDS = new WeakHashMap<>();

    private AiWorkBudget() {}

    public static boolean tryAcquire(ServerWorld world, UUID animal) {
        AiDiagnostics.increment(world, "path.requests");
        int limit = RiversAndRoots.CONFIG == null ? 16 : RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick;
        boolean granted = WORLDS.computeIfAbsent(world, ignored -> new PathRequestBudget())
                .tryAcquire(world.getTime(), animal, limit);
        AiDiagnostics.increment(world, granted ? "path.accepted" : "path.deferred");
        return granted;
    }

    public static boolean isDecisionTick(ServerWorld world, UUID animal, int interval) {
        return Math.floorMod(world.getTime() + animal.hashCode(), Math.max(1, interval)) == 0;
    }

    public static void clear(ServerWorld world) {
        WORLDS.remove(world);
    }

    public static void clearAll() {
        WORLDS.clear();
    }
}
