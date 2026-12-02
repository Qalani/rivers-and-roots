package dev.riversandroots.fishery;

import dev.riversandroots.network.TransportHubPayload;
import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiWorldRevision;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.*;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;

/**
 * Direct, resumable multi-target BFS. Ecological surveying never gates production route discovery. Each found path
 * is then shaped ({@link TransportRouteShaper}) into the most natural of the equally short paths before it is shown.
 */
final class TransportRoutePlanner {
    static final int MAX_NODES = ConnectedRiverScanner.MAX_WATER_CELLS,
            MAX_CHUNKS = 2048,
            MAX_SLICE = 512,
            MAX_EXACT_QUERIES = 32;

    record Endpoint(BlockPos pos, UUID generation, BlockPos water, int range) {
        Endpoint {
            pos = pos.toImmutable();
            water = water.toImmutable();
            range = Math.clamp(range, 1, RiverDeliveryRoute.MAX_STEPS);
        }
    }

    private record ExactKey(BlockPos start, BlockPos end, int range) {
        ExactKey {
            start = start.toImmutable();
            end = end.toImmutable();
            range = Math.clamp(range, 1, RiverDeliveryRoute.MAX_STEPS);
        }
    }

    private static final class ExactQuery {
        final ExactKey key;
        boolean done;
        List<BlockPos> path = List.of();

        ExactQuery(ExactKey key) {
            this.key = key;
        }
    }

    private static final class ChunkWatch {
        final BlockPos representative;
        final IntArrayList nodes = new IntArrayList();
        long revision, epoch = 1, checkingEpoch;
        boolean loaded, queued;
        int cursor;

        ChunkWatch(ServerWorld world, BlockPos p) {
            representative = p;
            revision = AiWorldRevision.at(world, p);
            loaded = loaded(world, p);
        }
    }

    private static final class Node {
        final BlockPos pos;
        final int chunk;
        long navigationEpoch;
        boolean navigable;

        Node(BlockPos pos, int chunk) {
            this.pos = pos;
            this.chunk = chunk;
        }
    }
    /** Two reusable workspaces share the navigation cache: chart discovery and exact side-berth requests. */
    private static final class Search {
        int[] visited = new int[128], parents = new int[128], distances = new int[128], queue = new int[128];
        int stamp, head, tail;

        void reset() {
            head = tail = 0;
            if (++stamp == 0) {
                Arrays.fill(visited, 0);
                stamp = 1;
            }
        }

        boolean seen(int node) {
            return node < visited.length && visited[node] == stamp;
        }

        void visit(int node, int parent, int distance) {
            if (node >= visited.length) {
                int size = Math.min(MAX_NODES, Math.max(node + 1, visited.length * 2));
                visited = Arrays.copyOf(visited, size);
                parents = Arrays.copyOf(parents, size);
                distances = Arrays.copyOf(distances, size);
            }
            if (tail >= queue.length) queue = Arrays.copyOf(queue, Math.min(MAX_NODES, queue.length * 2));
            visited[node] = stamp;
            parents[node] = parent;
            distances[node] = distance;
            queue[tail++] = node;
        }
    }

    private final RiverSection survey;
    private final boolean direct;
    private final List<Endpoint> endpoints;
    private final LongOpenHashSet observed = new LongOpenHashSet();
    private final Long2IntOpenHashMap nodeIndex = new Long2IntOpenHashMap(),
            chunkIndex = new Long2IntOpenHashMap(),
            targets = new Long2IntOpenHashMap();
    private final List<Node> nodes = new ArrayList<>();
    private final List<ChunkWatch> chunks = new ArrayList<>();
    private final ArrayDeque<ChunkWatch> rechecks = new ArrayDeque<>();
    private final LinkedHashMap<Integer, TransportHubPayload.RouteView> routes = new LinkedHashMap<>();
    private final Set<Integer> completedPairs = new HashSet<>();
    private final LinkedHashMap<ExactKey, ExactQuery> exact = new LinkedHashMap<>(16, .75F, true);
    private final Search main = new Search(), side = new Search();
    private final int[] sourceOrder;
    private List<TransportHubPayload.RouteView> published = List.of();
    private ServerWorld owner;
    private int indexed, source = -1, sourceCursor = -1, checked, remainingTargets, maxDistance;
    private int reconstructTarget = -1, pendingTargets;
    private TransportRouteShaper shaping, sideShaping;
    private ExactQuery activeExact;
    private boolean indexComplete, done, limited, geometryChanged, reoptimizing;
    private long worldRevision = -1, revision, workUnits, expandedNodes, navigationChecks, firstRouteWork = -1;

    TransportRoutePlanner(List<Endpoint> endpoints) {
        this(null, endpoints, true);
    }
    /** Explicit Survey Table evidence remains bounded to its observed cells. */
    TransportRoutePlanner(RiverSection survey, List<Endpoint> endpoints) {
        this(survey, endpoints, false);
    }

    private TransportRoutePlanner(RiverSection survey, List<Endpoint> endpoints, boolean direct) {
        this.survey = survey;
        this.direct = direct;
        indexComplete = direct;
        this.endpoints =
                List.copyOf(endpoints.subList(0, Math.min(TransportHubPayload.MAX_LANDINGS, endpoints.size())));
        nodeIndex.defaultReturnValue(-1);
        chunkIndex.defaultReturnValue(-1);
        targets.defaultReturnValue(0);
        sourceOrder = java.util.stream.IntStream.range(0, Math.max(0, this.endpoints.size() - 1))
                .boxed()
                .sorted(Comparator.comparingInt(this::nearestTargetDistance).thenComparingInt(Integer::intValue))
                .mapToInt(Integer::intValue)
                .toArray();
        if (!direct && (survey == null || survey.water().size() > MAX_NODES)) {
            limited = survey != null;
            done = true;
            checked = total();
            indexComplete = true;
        }
        if (this.endpoints.size() < 2) {
            done = true;
            checked = total();
        }
    }

    private int nearestTargetDistance(int start) {
        int nearest = Integer.MAX_VALUE;
        Endpoint a = endpoints.get(start);
        for (int i = start + 1; i < endpoints.size(); i++) {
            Endpoint b = endpoints.get(i);
            if (a.water().getY() == b.water().getY())
                nearest = Math.min(nearest, a.water().getManhattanDistance(b.water()));
        }
        return nearest;
    }

    List<Endpoint> endpoints() {
        return endpoints;
    }

    int total() {
        return endpoints.size() * (endpoints.size() - 1) / 2;
    }

    int checked() {
        return checked;
    }

    boolean limited() {
        return limited;
    }

    long revision() {
        return revision;
    }

    long workUnits() {
        return workUnits;
    }

    long expandedNodes() {
        return expandedNodes;
    }

    long navigationChecks() {
        return navigationChecks;
    }

    long firstRouteWork() {
        return firstRouteWork;
    }

    int cachedCells() {
        return nodes.size();
    }

    int exactQueryCount() {
        return exact.size();
    }

    boolean hasWork(ServerWorld world) {
        refreshGeometry(world);
        return !done || !rechecks.isEmpty() || exact.values().stream().anyMatch(q -> !q.done);
    }

    boolean hasSearchWork(ServerWorld world) {
        refreshGeometry(world);
        return !done || exact.values().stream().anyMatch(q -> !q.done);
    }

    boolean searching(ServerWorld world) {
        refreshGeometry(world);
        return !done;
    }

    List<TransportHubPayload.RouteView> candidates(ServerWorld world) {
        refreshGeometry(world);
        return published;
    }

    private static boolean loaded(ServerWorld world, BlockPos p) {
        return world.getChunkManager().getWorldChunk(p.getX() >> 4, p.getZ() >> 4) != null;
    }

    private void bind(ServerWorld world) {
        if (owner == null) owner = world;
        else if (owner != world) throw new IllegalArgumentException("Transport caches belong to one world");
    }

    /** Exact berth requests reuse chart routes or the same sparse cache, without another basin survey. */
    List<BlockPos> exactRoute(ServerWorld world, BlockPos start, BlockPos end, int range) {
        refreshGeometry(world);
        int allowed = Math.clamp(range, 1, RiverDeliveryRoute.MAX_STEPS);
        if (start.equals(end) || start.getY() != end.getY() || start.getManhattanDistance(end) > allowed)
            return List.of();
        for (var route : published)
            if (route.steps() <= allowed) {
                if (route.path().getFirst().equals(start)
                        && route.path().getLast().equals(end)) return route.path();
                if (route.path().getFirst().equals(end)
                        && route.path().getLast().equals(start))
                    return List.copyOf(route.path().reversed());
            }
        if (primaryPair(start, end, allowed) >= 0) return List.of();
        ExactKey key = new ExactKey(start, end, allowed);
        ExactQuery query = exact.get(key);
        if (query != null) {
            AiDiagnostics.increment(world, "transport.exact_cache_hits");
            return query.path;
        }
        if (exact.size() >= MAX_EXACT_QUERIES) {
            var iterator = exact.entrySet().iterator();
            boolean removed = false;
            while (iterator.hasNext()) {
                var candidate = iterator.next();
                if (candidate.getValue() != activeExact && candidate.getValue().done) {
                    iterator.remove();
                    removed = true;
                    break;
                }
            }
            if (!removed) return List.of();
        }
        exact.put(key, new ExactQuery(key));
        AiDiagnostics.increment(world, "transport.exact_requests");
        return List.of();
    }

    boolean routePending(ServerWorld world, BlockPos start, BlockPos end, int range) {
        refreshGeometry(world);
        int allowed = Math.clamp(range, 1, RiverDeliveryRoute.MAX_STEPS);
        if (start.equals(end) || start.getY() != end.getY() || start.getManhattanDistance(end) > allowed) return false;
        int pair = primaryPair(start, end, allowed);
        if (pair >= 0) return !completedPairs.contains(pair);
        var query = exact.get(new ExactKey(start, end, allowed));
        return query == null || !query.done;
    }

    private int primaryPair(BlockPos start, BlockPos end, int range) {
        int a = -1, b = -1;
        for (int i = 0; i < endpoints.size() && (a < 0 || b < 0); i++) {
            if (endpoints.get(i).water().equals(start)) a = i;
            if (endpoints.get(i).water().equals(end)) b = i;
        }
        if (a >= 0
                && b >= 0
                && a != b
                && range <= Math.max(endpoints.get(a).range(), endpoints.get(b).range()))
            return Math.min(a, b) * TransportHubPayload.MAX_LANDINGS + Math.max(a, b);
        return -1;
    }

    /** Watch rejected frontier cells as well as water, so opening a connection wakes negative results. */
    private void refreshGeometry(ServerWorld world) {
        bind(world);
        long current = AiWorldRevision.revision(world);
        if (worldRevision == current) {
            if (geometryChanged) invalidateSearch();
            return;
        }
        for (var watch : chunks) {
            long stamp = AiWorldRevision.at(world, watch.representative);
            boolean present = loaded(world, watch.representative);
            if (stamp != watch.revision || present != watch.loaded) {
                watch.revision = stamp;
                watch.loaded = present;
                // Water that unloads keeps its last verified state: nothing changes there while it is
                // unloaded, and hulls stop at loaded terrain. Its cells are checked again once it loads.
                if (present) {
                    watch.epoch++;
                    queueCheck(watch);
                }
            }
        }
        worldRevision = current;
        if (geometryChanged) invalidateSearch();
    }

    void refreshAll(ServerWorld world) {
        refreshGeometry(world);
        for (var watch : chunks) {
            watch.epoch++;
            queueCheck(watch);
        }
        reoptimizing = true;
        invalidateSearch();
    }
    /** A departure guard can invalidate the single changed cell before returning a cached route again. */
    void recheckCell(ServerWorld world, BlockPos pos) {
        refreshGeometry(world);
        int index = nodeIndex.get(pos.asLong());
        if (index < 0) return;
        Node node = nodes.get(index);
        boolean next = navigable(world, pos);
        navigationChecks++;
        if (node.navigable != next) {
            if (next) reoptimizing = true;
            node.navigable = next;
            geometryChanged = true;
        }
        node.navigationEpoch = chunks.get(node.chunk).epoch;
        if (!next) {
            withdrawCell(pos);
            geometryChanged = true;
        }
        if (geometryChanged) invalidateSearch();
    }

    private void queueCheck(ChunkWatch watch) {
        if (!watch.queued) {
            watch.queued = true;
            watch.cursor = 0;
            watch.checkingEpoch = watch.epoch;
            rechecks.addLast(watch);
        }
    }

    private void withdrawCell(BlockPos pos) {
        if (routes.values().removeIf(r -> r.path().contains(pos))) publishRoutes();
        for (var query : exact.values())
            if (query.path.contains(pos)) {
                query.path = List.of();
                query.done = false;
            }
    }
    /** Preserve unaffected positive routes while retrying newly opened or obstructed pairs. */
    private void invalidateSearch() {
        source = sourceCursor = -1;
        checked = reoptimizing ? 0 : routes.size();
        completedPairs.clear();
        if (!reoptimizing) completedPairs.addAll(routes.keySet());
        remainingTargets = pendingTargets = 0;
        main.reset();
        reconstructTarget = -1;
        shaping = null;
        targets.clear();
        done = endpoints.size() < 2 || !direct && survey == null;
        geometryChanged = false;
        activeExact = null;
        sideShaping = null;
        side.reset();
        for (var query : exact.values()) if (query.path.isEmpty()) query.done = false;
        ++revision;
    }

    private int recheck(ServerWorld world, int budget) {
        int used = 0;
        while (!rechecks.isEmpty() && used < budget) {
            var watch = rechecks.getFirst();
            if (watch.cursor >= watch.nodes.size()) {
                rechecks.removeFirst();
                if (watch.checkingEpoch != watch.epoch) {
                    watch.cursor = 0;
                    watch.checkingEpoch = watch.epoch;
                    rechecks.addLast(watch);
                } else watch.queued = false;
                continue;
            }
            int node = watch.nodes.getInt(watch.cursor++);
            used++;
            walkable(world, node);
            if (geometryChanged) invalidateSearch();
        }
        return used;
    }

    int step(ServerWorld world, int budget) {
        refreshGeometry(world);
        int limit = Math.clamp(budget, 0, MAX_SLICE), used = 0;
        boolean discovery = !done || exact.values().stream().anyMatch(q -> !q.done);
        used += recheck(world, discovery ? limit / 4 : limit);
        if (indexComplete && used < limit)
            used += stepExact(world, done ? limit - used : Math.max(1, (limit - used) / 4));
        while (!done && used < limit) {
            if (geometryChanged) {
                invalidateSearch();
                continue;
            }
            if (!indexComplete) {
                if (indexed >= survey.water().size()) {
                    indexComplete = true;
                    continue;
                }
                observed.add(survey.water().get(indexed++).pos().asLong());
                used++;
                continue;
            }
            if (shaping != null) {
                used += shaping.step(limit - used);
                if (geometryChanged) {
                    invalidateSearch();
                    continue;
                }
                if (shaping.done()) {
                    var path = shaping.result();
                    shaping = null;
                    if (path.isEmpty()) {
                        invalidateSearch();
                        continue;
                    }
                    publishPath(path);
                    if (firstRouteWork < 0 && !published.isEmpty()) firstRouteWork = workUnits + used;
                }
                continue;
            }
            if (pendingTargets != 0) {
                reconstructTarget = Integer.numberOfTrailingZeros(pendingTargets);
                pendingTargets &= ~(1 << reconstructTarget);
                shaping = new TransportRouteShaper(
                        new SearchGraph(world, main),
                        endpoints.get(source).water(),
                        endpoints.get(reconstructTarget).water());
                continue;
            }
            if (source < 0 || main.head >= main.tail || remainingTargets == 0) {
                if (source >= 0) completeMissingTargets();
                if (!beginSource(world)) {
                    done = true;
                    reoptimizing = false;
                    break;
                }
                used++;
                continue;
            }
            int current = main.queue[main.head++];
            Node node = nodes.get(current);
            used++;
            expandedNodes++;
            if (!walkable(world, current)) {
                if (geometryChanged) invalidateSearch();
                continue;
            }
            pendingTargets = targets.get(node.pos.asLong()) & remainingTargets;
            if (pendingTargets != 0) remainingTargets &= ~pendingTargets;
            int distance = main.distances[current];
            if (distance >= maxDistance || !canReachTarget(node.pos, distance)) continue;
            for (Direction direction : Direction.Type.HORIZONTAL) {
                BlockPos pos = node.pos.offset(direction);
                if (!canReachTarget(pos, distance + 1)) continue;
                int next = node(world, pos);
                if (next < 0 || main.seen(next) || !walkable(world, next)) continue;
                main.visit(next, current, distance + 1);
            }
        }
        if (indexComplete && used < limit) used += stepExact(world, limit - used);
        workUnits += used;
        AiDiagnostics.add(world, "transport.search_work", used);
        return used;
    }

    private boolean canReachTarget(BlockPos pos, int distance) {
        for (int bits = remainingTargets; bits != 0; bits &= bits - 1) {
            int target = Integer.numberOfTrailingZeros(bits);
            Endpoint end = endpoints.get(target);
            if (distance + pos.getManhattanDistance(end.water())
                    <= Math.max(endpoints.get(source).range(), end.range())) return true;
        }
        return false;
    }

    private boolean beginSource(ServerWorld world) {
        sourceCursor++;
        main.reset();
        remainingTargets = pendingTargets = 0;
        targets.clear();
        if (sourceCursor >= sourceOrder.length) return false;
        source = sourceOrder[sourceCursor];
        Endpoint start = endpoints.get(source);
        maxDistance = start.range();
        for (int j = source + 1; j < endpoints.size(); j++) {
            if (completedPairs.contains(source * TransportHubPayload.MAX_LANDINGS + j)) continue;
            Endpoint end = endpoints.get(j);
            int range = Math.max(start.range(), end.range());
            if (start.water().getY() != end.water().getY()
                    || start.water().equals(end.water())
                    || start.water().getManhattanDistance(end.water()) > range
                    || !direct && !observed.contains(end.water().asLong())) {
                checked++;
                completedPairs.add(source * TransportHubPayload.MAX_LANDINGS + j);
                continue;
            }
            remainingTargets |= 1 << j;
            targets.put(end.water().asLong(), targets.get(end.water().asLong()) | (1 << j));
            maxDistance = Math.max(maxDistance, range);
        }
        if (remainingTargets == 0) return true;
        int first = node(world, start.water());
        if (first < 0 || !walkable(world, first)) {
            completeMissingTargets();
            remainingTargets = 0;
            return true;
        }
        main.visit(first, -1, 0);
        return true;
    }

    private void completeMissingTargets() {
        checked += Integer.bitCount(remainingTargets);
        for (int bits = remainingTargets; bits != 0; bits &= bits - 1)
            completedPairs.add(source * TransportHubPayload.MAX_LANDINGS + Integer.numberOfTrailingZeros(bits));
    }

    private int node(ServerWorld world, BlockPos pos) {
        return node(world, pos, true);
    }

    /** Shaping looks at banks beside a found path; running out of room there limits the shape, not the search. */
    private int node(ServerWorld world, BlockPos pos, boolean search) {
        int known = nodeIndex.get(pos.asLong());
        if (known >= 0) return known;
        if (!direct && !observed.contains(pos.asLong())) return -1;
        if (nodes.size() >= MAX_NODES) {
            if (search) limited = true;
            return -1;
        }
        long chunk = ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4);
        int watch = chunkIndex.get(chunk);
        if (watch < 0) {
            if (chunks.size() >= MAX_CHUNKS) {
                if (search) limited = true;
                return -1;
            }
            watch = chunks.size();
            chunkIndex.put(chunk, watch);
            chunks.add(new ChunkWatch(world, pos));
        }
        int index = nodes.size();
        nodes.add(new Node(pos.toImmutable(), watch));
        nodeIndex.put(pos.asLong(), index);
        chunks.get(watch).nodes.add(index);
        return index;
    }

    /** A search's step counts and the shared navigation cache, as the shaper sees them. */
    private final class SearchGraph implements TransportRouteShaper.Graph {
        private final ServerWorld world;
        private final Search search;

        SearchGraph(ServerWorld world, Search search) {
            this.world = world;
            this.search = search;
        }

        @Override
        public int distance(BlockPos pos) {
            int index = nodeIndex.get(pos.asLong());
            return index >= 0 && search.seen(index) ? search.distances[index] : -1;
        }

        @Override
        public BlockPos parent(BlockPos pos) {
            int index = nodeIndex.get(pos.asLong());
            return index >= 0 && search.seen(index) && search.parents[index] >= 0
                    ? nodes.get(search.parents[index]).pos
                    : null;
        }

        @Override
        public boolean water(BlockPos pos) {
            int index = node(world, pos, false);
            return index >= 0 && walkable(world, index);
        }
    }

    /**
     * Whether this cache has seen the cell as navigable water, without reading the world. A voyage charts the
     * water beside its route from this where that river is not loaded.
     */
    boolean knownWater(BlockPos pos) {
        int index = nodeIndex.get(pos.asLong());
        if (index < 0) return false;
        Node node = nodes.get(index);
        return node.navigationEpoch != 0 && node.navigable;
    }

    private boolean walkable(ServerWorld world, int index) {
        Node node = nodes.get(index);
        var watch = chunks.get(node.chunk);
        // Unloaded water counts only if it was seen navigable while loaded; it is never read or loaded here.
        if (!loaded(world, node.pos)) return node.navigationEpoch != 0 && node.navigable;
        if (node.navigationEpoch != watch.epoch) {
            boolean next = navigable(world, node.pos);
            navigationChecks++;
            if (node.navigationEpoch != 0 && node.navigable != next) {
                geometryChanged = true;
                if (next) reoptimizing = true;
                else withdrawCell(node.pos);
            }
            node.navigationEpoch = watch.epoch;
            node.navigable = next;
        }
        return node.navigable;
    }

    private boolean navigable(ServerWorld world, BlockPos pos) {
        if (!FisheryManager.navigableSurface(world, pos)) return false;
        if (!direct) return true;
        // Read the already loaded chunk's stored biome, avoiding biome interpolation into absent neighbours.
        var chunk = world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        var biome = chunk.getBiomeForNoiseGen(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2);
        return !biome.isIn(BiomeTags.IS_OCEAN) && !biome.isIn(BiomeTags.IS_NETHER) && !biome.isIn(BiomeTags.IS_END);
    }

    private void publishPath(List<BlockPos> path) {
        checked++;
        completedPairs.add(source * TransportHubPayload.MAX_LANDINGS + reconstructTarget);
        Endpoint start = endpoints.get(source), end = endpoints.get(reconstructTarget);
        int steps = path.size() - 1;
        boolean forward = steps <= start.range(), reverse = steps <= end.range();
        if (steps > 0 && (forward || reverse)) {
            int key = source * TransportHubPayload.MAX_LANDINGS + reconstructTarget;
            var next = new TransportHubPayload.RouteView(
                    start.pos(), start.generation(), end.pos(), end.generation(), forward, reverse, path);
            if (!next.equals(routes.get(key))) {
                routes.put(key, next);
                publishRoutes();
            }
        }
        reconstructTarget = -1;
    }

    private void publishRoutes() {
        published = List.copyOf(routes.values());
        ++revision;
    }

    private int stepExact(ServerWorld world, int budget) {
        int used = 0;
        while (used < budget) {
            if (geometryChanged) {
                invalidateSearch();
                continue;
            }
            if (activeExact == null) {
                activeExact =
                        exact.values().stream().filter(q -> !q.done).findFirst().orElse(null);
                if (activeExact == null) break;
                side.reset();
                sideShaping = null;
                used++;
                int first = node(world, activeExact.key.start());
                if (first < 0 || !walkable(world, first)) {
                    activeExact.done = true;
                    activeExact = null;
                    continue;
                }
                side.visit(first, -1, 0);
                continue;
            }
            if (sideShaping != null) {
                used += sideShaping.step(budget - used);
                if (geometryChanged) {
                    invalidateSearch();
                    continue;
                }
                if (sideShaping.done()) {
                    var path = sideShaping.result();
                    sideShaping = null;
                    if (path.isEmpty()) {
                        invalidateSearch();
                        continue;
                    }
                    activeExact.path = path;
                    activeExact.done = true;
                    activeExact = null;
                }
                continue;
            }
            if (side.head >= side.tail) {
                activeExact.done = true;
                activeExact = null;
                continue;
            }
            int current = side.queue[side.head++];
            Node node = nodes.get(current);
            used++;
            expandedNodes++;
            if (!walkable(world, current)) {
                if (geometryChanged) invalidateSearch();
                continue;
            }
            if (node.pos.equals(activeExact.key.end())) {
                sideShaping = new TransportRouteShaper(
                        new SearchGraph(world, side), activeExact.key.start(), activeExact.key.end());
                continue;
            }
            int distance = side.distances[current];
            if (distance >= activeExact.key.range()) continue;
            for (Direction direction : Direction.Type.HORIZONTAL) {
                BlockPos pos = node.pos.offset(direction);
                if (distance + 1 + pos.getManhattanDistance(activeExact.key.end()) > activeExact.key.range()) continue;
                int next = node(world, pos);
                if (next < 0 || side.seen(next) || !walkable(world, next)) continue;
                side.visit(next, current, distance + 1);
            }
        }
        return used;
    }
}
