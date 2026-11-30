package dev.riversandroots.performance;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.UUID;

/** Tick quota with one reserved turn for recently deferred animals. No path work runs here. */
final class PathRequestBudget {
    static final int MAX_WAITERS = 2048;
    private final LinkedHashMap<UUID, Long> waiting = new LinkedHashMap<>();
    private final Set<UUID> reserved = new HashSet<>();
    private long tick = Long.MIN_VALUE;
    private int used;

    boolean tryAcquire(long now, UUID animal, int configuredLimit) {
        int limit = Math.max(1, Math.min(128, configuredLimit));
        if (tick != now) {
            tick = now;
            used = 0;
            reserved.clear();
            // Do not reserve capacity indefinitely for an unloaded animal or a goal that ended.
            waiting.entrySet().removeIf(entry -> now < entry.getValue() || now - entry.getValue() > 4);
            for (UUID candidate : waiting.keySet()) {
                if (reserved.size() == limit) break;
                reserved.add(candidate);
            }
        }
        int remaining = limit - used;
        if (remaining > 0 && (reserved.contains(animal) || remaining > reserved.size())) {
            used++;
            reserved.remove(animal);
            waiting.remove(animal);
            return true;
        }
        if (waiting.size() < MAX_WAITERS || waiting.containsKey(animal)) waiting.put(animal, now);
        return false;
    }

    int used() {
        return used;
    }

    int waitingCount() {
        return waiting.size();
    }
}
