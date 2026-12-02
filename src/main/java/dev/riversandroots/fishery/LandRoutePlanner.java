package dev.riversandroots.fishery;

import dev.riversandroots.network.TransportHubPayload;
import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiWorldRevision;
import java.util.*;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * Overland route discovery for one Transport Hub. Every pair of Wagon Depots within range gets its own bounded
 * search, nearest pairs first. Found roads are kept and re-driven cell by cell when their terrain changes; pairs
 * with no route are retried after the ground around them changes. Unloaded terrain is never read.
 */
final class LandRoutePlanner {
    static final int MAX_EXACT_QUERIES = 32, MAX_SLICE = 512;
    /**
     * A pair without a route is searched again only this long after its last attempt, doubling with each further
     * failure up to 64 times as long, so unreachable depots in a busy world do not keep the planner busy.
     */
    static final long RETRY_TICKS = 200;

    private record Key(BlockPos start, BlockPos end, int range) {}

    private static final class Query {
        final Key key;
        final int a, b;
        List<BlockPos> path = List.of();
        boolean done, verify, queued, limited, outOfRange;
        long checkedAt = Long.MIN_VALUE, stamp = -1;
        int failures;
        int verifyCursor;

        @Nullable
        LandRouteSearch search;

        Query(Key key, int a, int b) {
            this.key = key;
            this.a = a;
            this.b = b;
        }
    }

    private final List<TransportRoutePlanner.Endpoint> endpoints;
    private final List<Query> primary = new ArrayList<>();
    private final LinkedHashMap<Key, Query> exact = new LinkedHashMap<>(16, .75F, true);
    private final ArrayDeque<Query> queue = new ArrayDeque<>();
    private List<TransportHubPayload.RouteView> published = List.of();
    private long revision, lastRefresh = Long.MIN_VALUE;
    private boolean limited;

    LandRoutePlanner(List<TransportRoutePlanner.Endpoint> endpoints) {
        this.endpoints =
                List.copyOf(endpoints.subList(0, Math.min(TransportHubPayload.MAX_LANDINGS, endpoints.size())));
        List<Query> searches = new ArrayList<>();
        for (int i = 0; i < this.endpoints.size(); i++)
            for (int j = i + 1; j < this.endpoints.size(); j++) {
                var a = this.endpoints.get(i);
                var b = this.endpoints.get(j);
                int range = Math.max(a.range(), b.range());
                Query query = new Query(new Key(a.water(), b.water(), range), i, j);
                primary.add(query);
                if (a.water().equals(b.water()) || LandRoutes.horizontal(a.water(), b.water()) > range)
                    query.done = query.outOfRange = true;
                else searches.add(query);
            }
        searches.sort(Comparator.comparingInt(q -> LandRoutes.horizontal(q.key.start(), q.key.end())));
        for (Query query : searches) enqueue(query);
    }

    List<TransportRoutePlanner.Endpoint> endpoints() {
        return endpoints;
    }

    int total() {
        return primary.size();
    }

    int checked() {
        int count = 0;
        for (Query query : primary) if (query.done) count++;
        return count;
    }

    boolean limited() {
        return limited;
    }

    long revision() {
        return revision;
    }

    boolean searching(ServerWorld world) {
        refresh(world);
        for (Query query : primary) if (!query.done) return true;
        return false;
    }

    boolean hasWork(ServerWorld world) {
        refresh(world);
        return !queue.isEmpty();
    }

    List<TransportHubPayload.RouteView> candidates(ServerWorld world) {
        refresh(world);
        return published;
    }

    private void enqueue(Query query) {
        if (query.queued) return;
        query.queued = true;
        queue.addLast(query);
    }

    /** Wake routes and dead ends whose surrounding terrain changed since they were last checked. */
    private void refresh(ServerWorld world) {
        long now = world.getTime();
        if (lastRefresh != Long.MIN_VALUE && now >= lastRefresh && now - lastRefresh < 20) return;
        lastRefresh = now;
        for (Query query : allQueries()) {
            if (!query.done || query.queued) continue;
            long stamp = AiWorldRevision.areaRevision(world, query.key.start(), query.key.end(), 4);
            if (stamp == query.stamp) continue;
            if (!query.path.isEmpty()) {
                query.verify = true;
                query.verifyCursor = 0;
                enqueue(query);
            } else if (!query.outOfRange
                    && (query.checkedAt == Long.MIN_VALUE
                            || now - query.checkedAt >= RETRY_TICKS << Math.min(6, Math.max(0, query.failures - 1)))) {
                query.done = false;
                enqueue(query);
            }
        }
    }

    private List<Query> allQueries() {
        List<Query> all = new ArrayList<>(primary.size() + exact.size());
        all.addAll(primary);
        all.addAll(exact.values());
        return all;
    }

    /** Refresh after exploring: every dead end is searched again and every road is re-driven. */
    void refreshAll(ServerWorld world) {
        for (Query query : allQueries()) {
            if (!query.done || query.queued) continue;
            if (query.path.isEmpty()) {
                if (query.outOfRange) continue;
                // An explicit refresh after exploring retries at once and restarts the back-off.
                query.failures = 0;
                query.done = false;
            } else {
                query.verify = true;
                query.verifyCursor = 0;
            }
            enqueue(query);
        }
        lastRefresh = world.getTime();
    }

    /** A departure check found this cell blocked: withdraw every road through it and search those pairs again. */
    void recheckCell(ServerWorld world, BlockPos cell) {
        if (LandRoutes.drivable(world, cell)) return;
        boolean changed = false;
        for (Query query : allQueries())
            if (query.path.contains(cell)) {
                query.path = List.of();
                query.done = false;
                query.verify = false;
                query.search = null;
                enqueue(query);
                changed |= query.a >= 0;
            }
        if (changed) publish();
    }

    List<BlockPos> exactRoute(ServerWorld world, BlockPos start, BlockPos end, int range) {
        refresh(world);
        int allowed = Math.clamp(range, 1, RiverDeliveryRoute.MAX_STEPS);
        if (start.equals(end) || LandRoutes.horizontal(start, end) > allowed) return List.of();
        for (var route : published)
            if (route.steps() <= allowed) {
                if (route.path().getFirst().equals(start)
                        && route.path().getLast().equals(end)) return route.path();
                if (route.path().getFirst().equals(end)
                        && route.path().getLast().equals(start))
                    return List.copyOf(route.path().reversed());
            }
        Query pair = primaryFor(start, end, allowed);
        if (pair != null) return List.of();
        Key key = new Key(start.toImmutable(), end.toImmutable(), allowed);
        Query query = exact.get(key);
        if (query != null) {
            AiDiagnostics.increment(world, "transport.land_exact_cache_hits");
            return query.done ? query.path : List.of();
        }
        if (exact.size() >= MAX_EXACT_QUERIES) {
            var iterator = exact.values().iterator();
            boolean removed = false;
            while (iterator.hasNext()) {
                Query candidate = iterator.next();
                if (candidate.done && !candidate.queued) {
                    iterator.remove();
                    removed = true;
                    break;
                }
            }
            if (!removed) return List.of();
        }
        query = new Query(key, -1, -1);
        exact.put(key, query);
        enqueue(query);
        AiDiagnostics.increment(world, "transport.land_exact_requests");
        return List.of();
    }

    boolean routePending(ServerWorld world, BlockPos start, BlockPos end, int range) {
        refresh(world);
        int allowed = Math.clamp(range, 1, RiverDeliveryRoute.MAX_STEPS);
        if (start.equals(end) || LandRoutes.horizontal(start, end) > allowed) return false;
        for (var route : published)
            if (route.steps() <= allowed
                    && (route.path().getFirst().equals(start)
                                    && route.path().getLast().equals(end)
                            || route.path().getFirst().equals(end)
                                    && route.path().getLast().equals(start))) return false;
        Query pair = primaryFor(start, end, allowed);
        if (pair != null) return !pair.done || pair.verify;
        Query query = exact.get(new Key(start, end, allowed));
        return query == null || !query.done || query.verify;
    }

    @Nullable
    private Query primaryFor(BlockPos start, BlockPos end, int allowed) {
        for (Query query : primary)
            if (allowed <= query.key.range()
                    && (query.key.start().equals(start) && query.key.end().equals(end)
                            || query.key.start().equals(end) && query.key.end().equals(start))) return query;
        return null;
    }

    int step(ServerWorld world, int budget) {
        refresh(world);
        int limit = Math.clamp(budget, 0, MAX_SLICE), used = 0;
        while (used < limit && !queue.isEmpty()) {
            Query query = queue.peekFirst();
            if (query.verify) {
                used += verify(world, query, limit - used);
                continue;
            }
            if (query.done) {
                finish(world, query);
                continue;
            }
            if (query.search == null)
                query.search = new LandRouteSearch(query.key.start(), query.key.end(), query.key.range());
            int spent = query.search.step(world, limit - used);
            used += Math.max(1, spent);
            if (query.search.done()) {
                query.path = query.search.result();
                query.limited = query.search.limited();
                limited |= query.limited;
                AiDiagnostics.add(world, "transport.land_expanded", query.search.expanded());
                query.search = null;
                query.done = true;
                query.checkedAt = world.getTime();
                query.failures = query.path.isEmpty() ? query.failures + 1 : 0;
                finish(world, query);
            }
        }
        AiDiagnostics.add(world, "transport.land_search_work", used);
        return used;
    }

    private int verify(ServerWorld world, Query query, int budget) {
        int used = 0;
        var path = query.path;
        while (used < budget && query.verifyCursor < path.size()) {
            int i = query.verifyCursor++;
            used++;
            if (i == 0) continue;
            BlockPos a = path.get(i - 1), b = path.get(i);
            // A road kept through terrain that has since unloaded stays usable; a wagon stops at loaded edges.
            if (!FisheryUpgrades.loaded(world, a) || !FisheryUpgrades.loaded(world, b)) continue;
            if (!LandRoutes.connected(world, a, b)) {
                query.path = List.of();
                query.verify = false;
                query.done = false;
                query.search = null;
                if (query.a >= 0) publish();
                return used;
            }
        }
        if (query.verifyCursor >= path.size()) {
            query.verify = false;
            query.verifyCursor = 0;
            finish(world, query);
        }
        return used;
    }

    private void finish(ServerWorld world, Query query) {
        query.stamp = AiWorldRevision.areaRevision(world, query.key.start(), query.key.end(), 4);
        query.queued = false;
        queue.remove(query);
        if (query.a >= 0) publish();
    }

    private void publish() {
        List<TransportHubPayload.RouteView> next = new ArrayList<>();
        for (Query query : primary) {
            if (!query.done || query.path.size() < 2 || query.path.size() > TransportHubPayload.MAX_ROUTE) continue;
            var a = endpoints.get(query.a);
            var b = endpoints.get(query.b);
            int steps = query.path.size() - 1;
            boolean forward = steps <= a.range(), reverse = steps <= b.range();
            if (!forward && !reverse) continue;
            next.add(new TransportHubPayload.RouteView(
                    a.pos(), a.generation(), b.pos(), b.generation(), forward, reverse, query.path));
        }
        if (!next.equals(published)) {
            published = List.copyOf(next);
            revision++;
        }
    }
}
