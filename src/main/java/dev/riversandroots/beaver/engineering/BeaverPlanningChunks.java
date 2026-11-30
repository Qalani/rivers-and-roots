package dev.riversandroots.beaver.engineering;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;

/** Temporary, asynchronous terrain residency for a nearby player's bounded survey. */
final class BeaverPlanningChunks {
    static final int MAX_PINNED_SURVEYS = 2, MAX_NEW_REQUESTS_PER_TICK = 2, PLAYER_RADIUS = 96, TICKET_TTL = 100;
    // Radius zero is FULL (level 33), not entity-ticking. A repeat add refreshes
    // the vanilla ticket's creation age; the expiry is a final cleanup fallback.
    static final ChunkTicketType<UUID> TICKET_TYPE =
            ChunkTicketType.create("riversandroots_beaver_survey", Comparator.<UUID>naturalOrder(), TICKET_TTL);
    private static final int RESIDENCY_RADIUS = BeaverEngineering.POOL_RADIUS + 1, REFRESH_INTERVAL = 20;
    private static final Map<ServerWorld, WorldState> WORLDS = new WeakHashMap<>();

    record Readiness(boolean ready, int readyChunks, int totalChunks, String notice) {}

    private static final class WorldState {
        final Map<UUID, List<ChunkPos>> footprints = new HashMap<>();
        final Map<UUID, BlockPos> centers = new HashMap<>();
        final Map<UUID, Lease> leases = new LinkedHashMap<>();
        long requestTick = Long.MIN_VALUE;
        int newRequests;
    }

    private static final class Lease {
        final List<ChunkPos> footprint;
        final Set<ChunkPos> ticketed = new LinkedHashSet<>();
        long refreshedAt;

        Lease(List<ChunkPos> footprint, long now) {
            this.footprint = footprint;
            refreshedAt = now;
        }
    }

    private BeaverPlanningChunks() {}

    /** Runs once per manager invocation; repeated calls in one world tick share one request cap. */
    static void beginTick(ServerWorld world, Collection<BeaverEngineeringState.Colony> colonies, boolean enabled) {
        if (!enabled) {
            releaseWorld(world);
            return;
        }
        var state = WORLDS.get(world);
        if (state == null) return;
        resetRequestBudget(world, state);
        Set<UUID> planning = new HashSet<>();
        Map<UUID, BlockPos> anchors = new HashMap<>();
        for (var colony : colonies)
            if (colony.phase == BeaverEngineeringState.Phase.PLANNING) {
                planning.add(colony.id);
                anchors.put(colony.id, colony.anchor);
            }
        state.footprints.keySet().retainAll(planning);
        state.centers.keySet().retainAll(planning);
        var iterator = state.leases.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            BlockPos anchor = anchors.get(entry.getKey());
            var lease = entry.getValue();
            if (anchor != null) anchor = state.centers.getOrDefault(entry.getKey(), anchor);
            if (anchor == null || !nearbyPlayer(world, anchor)) {
                removeTickets(world, entry.getKey(), lease);
                iterator.remove();
                continue;
            }
            long now = world.getTime();
            if (now < lease.refreshedAt || now - lease.refreshedAt >= REFRESH_INTERVAL) {
                for (ChunkPos chunk : lease.ticketed)
                    world.getChunkManager().addTicket(TICKET_TYPE, chunk, 0, entry.getKey());
                lease.refreshedAt = now;
            }
        }
    }

    /** Uses only nonblocking FULL lookups and vanilla's asynchronous ticket queue. */
    static Readiness prepare(ServerWorld world, BeaverEngineeringState.Colony colony) {
        return prepare(world, colony, colony.anchor);
    }

    static Readiness prepare(ServerWorld world, BeaverEngineeringState.Colony colony, BlockPos center) {
        var state = WORLDS.computeIfAbsent(world, w -> new WorldState());
        resetRequestBudget(world, state);
        if (!center.equals(state.centers.get(colony.id))) {
            release(world, colony.id);
            state.centers.put(colony.id, center.toImmutable());
        }
        var chunks = state.footprints.computeIfAbsent(colony.id, id -> footprint(center));
        int ready = 0;
        for (ChunkPos chunk : chunks) if (full(world, chunk)) ready++;
        int total = chunks.size();
        var lease = state.leases.get(colony.id);
        boolean nearby = nearbyPlayer(world, center);
        if (!nearby && lease != null) {
            removeTickets(world, colony.id, lease);
            state.leases.remove(colony.id);
            lease = null;
        }
        if (ready == total) {
            // Existing terrain can be used immediately, including prepared tests
            // and server-loaded terrain without players. It never needs a ticket.
            if (lease != null) requestMore(world, state, colony.id, lease);
            return new Readiness(true, ready, total, "Survey terrain ready: " + ready + "/" + total + " chunks");
        }
        if (!nearby)
            return new Readiness(
                    false,
                    ready,
                    total,
                    "Survey paused: " + ready + "/" + total + " chunks ready. Return within " + PLAYER_RADIUS
                            + " blocks of the original site");
        if (lease == null) {
            if (state.leases.size() >= MAX_PINNED_SURVEYS)
                return new Readiness(
                        false,
                        ready,
                        total,
                        "Survey queued: " + ready + "/" + total + " chunks ready; two surveys are loading terrain");
            lease = new Lease(chunks, world.getTime());
            state.leases.put(colony.id, lease);
        }
        requestMore(world, state, colony.id, lease);
        return new Readiness(
                false, ready, total, "Preparing river terrain: " + ready + "/" + total + " chunks; stay nearby");
    }

    private static void requestMore(ServerWorld world, WorldState state, UUID id, Lease lease) {
        // Request missing terrain first. Then pin the already-ready part of this
        // leased footprint, under the same cap, so it survives a nearby player moving.
        for (int pass = 0; pass < 2 && state.newRequests < MAX_NEW_REQUESTS_PER_TICK; pass++)
            for (ChunkPos chunk : lease.footprint) {
                if (state.newRequests >= MAX_NEW_REQUESTS_PER_TICK) break;
                if (lease.ticketed.contains(chunk) || (pass == 0) == full(world, chunk)) continue;
                world.getChunkManager().addTicket(TICKET_TYPE, chunk, 0, id);
                lease.ticketed.add(chunk);
                state.newRequests++;
            }
    }

    private static void resetRequestBudget(ServerWorld world, WorldState state) {
        long now = world.getTime();
        if (state.requestTick != now) {
            state.requestTick = now;
            state.newRequests = 0;
        }
    }

    private static boolean full(ServerWorld world, ChunkPos chunk) {
        return world.getChunkManager().getWorldChunk(chunk.x, chunk.z) != null;
    }

    private static boolean nearbyPlayer(ServerWorld world, BlockPos anchor) {
        Vec3d center = Vec3d.ofCenter(anchor);
        return world.getPlayers().stream()
                .anyMatch(player -> !player.isRemoved()
                        && player.squaredDistanceTo(center) <= (double) PLAYER_RADIUS * PLAYER_RADIUS);
    }

    /** Exact intersecting chunks for the survey disk plus one block of neighbour safety. */
    static List<ChunkPos> footprint(BlockPos anchor) {
        List<ChunkPos> chunks = new ArrayList<>();
        int radius = RESIDENCY_RADIUS;
        for (int x = (anchor.getX() - radius) >> 4; x <= (anchor.getX() + radius) >> 4; x++)
            for (int z = (anchor.getZ() - radius) >> 4; z <= (anchor.getZ() + radius) >> 4; z++) {
                int nearestX = Math.clamp(anchor.getX(), x * 16, x * 16 + 15),
                        nearestZ = Math.clamp(anchor.getZ(), z * 16, z * 16 + 15);
                long dx = (long) nearestX - anchor.getX(), dz = (long) nearestZ - anchor.getZ();
                if (dx * dx + dz * dz <= (long) radius * radius) chunks.add(new ChunkPos(x, z));
            }
        chunks.sort(Comparator.comparingLong(chunk -> {
            long dx = (long) chunk.getCenterX() - anchor.getX(), dz = (long) chunk.getCenterZ() - anchor.getZ();
            return dx * dx + dz * dz;
        }));
        return List.copyOf(chunks);
    }

    static void release(ServerWorld world, UUID id) {
        var state = WORLDS.get(world);
        if (state == null) return;
        var lease = state.leases.remove(id);
        if (lease != null) removeTickets(world, id, lease);
        state.footprints.remove(id);
        state.centers.remove(id);
    }

    static void releaseWorld(ServerWorld world) {
        var state = WORLDS.remove(world);
        if (state == null) return;
        for (var entry : state.leases.entrySet()) removeTickets(world, entry.getKey(), entry.getValue());
    }

    private static void removeTickets(ServerWorld world, UUID id, Lease lease) {
        for (ChunkPos chunk : lease.ticketed) world.getChunkManager().removeTicket(TICKET_TYPE, chunk, 0, id);
        lease.ticketed.clear();
    }
    // Package-visible counters expose actual live helper bookkeeping to lifecycle tests.
    static int activeSurveyCount(ServerWorld world) {
        var state = WORLDS.get(world);
        return state == null ? 0 : state.leases.size();
    }

    static int activeTicketCount(ServerWorld world) {
        var state = WORLDS.get(world);
        return state == null
                ? 0
                : state.leases.values().stream()
                        .mapToInt(lease -> lease.ticketed.size())
                        .sum();
    }

    static int newRequestsThisTick(ServerWorld world) {
        var state = WORLDS.get(world);
        return state == null || state.requestTick != world.getTime() ? 0 : state.newRequests;
    }
}
