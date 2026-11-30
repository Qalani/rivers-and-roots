package dev.riversandroots.performance;

import dev.riversandroots.RiversAndRoots;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.world.ServerWorld;

/** Optional aggregates only: no per-tick log, sample history, allocation or clock read when disabled. */
public final class AiDiagnostics {
    private static final int MAX_METRICS = 96;
    private static final Map<ServerWorld, Counters> WORLDS = new WeakHashMap<>();

    private AiDiagnostics() {}

    public record Timing(long count, long totalNanos, long maxNanos) {
        public double meanMicros() {
            return count == 0 ? 0 : totalNanos / (count * 1000.0);
        }
    }

    public record Snapshot(
            boolean enabled, long elapsedTicks, Map<String, Long> counters, Map<String, Timing> timers) {}

    public static boolean enabled(ServerWorld world) {
        Counters counters = WORLDS.get(world);
        return counters != null
                ? counters.enabled
                : RiversAndRoots.CONFIG != null && RiversAndRoots.CONFIG.aiDiagnosticsEnabled;
    }

    public static void setEnabled(ServerWorld world, boolean enabled) {
        Counters counters = counters(world);
        if (counters.enabled == enabled) return;
        if (enabled) counters.activeSince = world.getTime();
        else counters.activeTicks += Math.max(0, world.getTime() - counters.activeSince);
        counters.enabled = enabled;
    }

    public static void reset(ServerWorld world) {
        boolean enabled = enabled(world);
        Counters replacement = new Counters(world.getTime(), enabled);
        WORLDS.put(world, replacement);
    }

    public static void increment(ServerWorld world, String name) {
        add(world, name, 1);
    }

    public static void add(ServerWorld world, String name, long amount) {
        if (!enabled(world)) return;
        Counters counters = counters(world);
        if (counters.values.size() < MAX_METRICS || counters.values.containsKey(name))
            counters.values.merge(name, amount, Long::sum);
    }

    public static long start(ServerWorld world) {
        return enabled(world) ? System.nanoTime() : 0;
    }

    public static void finish(ServerWorld world, String name, long started) {
        if (started == 0 || !enabled(world)) return;
        long elapsed = Math.max(0, System.nanoTime() - started);
        Counters counters = counters(world);
        if (counters.timings.size() >= MAX_METRICS && !counters.timings.containsKey(name)) return;
        long[] timing = counters.timings.computeIfAbsent(name, ignored -> new long[3]);
        timing[0]++;
        timing[1] += elapsed;
        timing[2] = Math.max(timing[2], elapsed);
    }

    public static Snapshot snapshot(ServerWorld world) {
        Counters counters = WORLDS.get(world);
        if (counters == null) return new Snapshot(enabled(world), 0, Map.of(), Map.of());
        Map<String, Timing> timings = new LinkedHashMap<>();
        counters.timings.forEach((key, value) -> timings.put(key, new Timing(value[0], value[1], value[2])));
        long elapsed =
                counters.activeTicks + (counters.enabled ? Math.max(0, world.getTime() - counters.activeSince) : 0);
        return new Snapshot(counters.enabled, elapsed, Map.copyOf(counters.values), Map.copyOf(timings));
    }

    public static void clear(ServerWorld world) {
        WORLDS.remove(world);
    }

    public static void clearAll() {
        WORLDS.clear();
    }

    private static Counters counters(ServerWorld world) {
        return WORLDS.computeIfAbsent(
                world,
                ignored -> new Counters(
                        world.getTime(), RiversAndRoots.CONFIG != null && RiversAndRoots.CONFIG.aiDiagnosticsEnabled));
    }

    private static final class Counters {
        long activeSince;
        long activeTicks;
        boolean enabled;
        final Map<String, Long> values = new LinkedHashMap<>();
        final Map<String, long[]> timings = new LinkedHashMap<>();

        Counters(long startTick, boolean enabled) {
            this.activeSince = startTick;
            this.enabled = enabled;
        }
    }
}
