package dev.riversandroots.fishery;

import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.*;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/**
 * Resumable membership indexing and breadth-first traversal of a real surveyed, loaded water graph. The found path
 * is shaped ({@link TransportRouteShaper}) into the most natural of the equally short paths.
 */
final class RiverDeliveryRoute {
    // A route shown by the shared hub planner must fit the dispatch search as well.
    // Traversal remains incremental; these are memory bounds, never work-per-tick limits.
    static final int BASE_STEPS = 320,
            MAX_STEPS = 640,
            MAX_VISITED = ConnectedRiverScanner.MAX_WATER_CELLS,
            MAX_INDEXED = ConnectedRiverScanner.MAX_WATER_CELLS;
    private final RiverSurveyTableBlockEntity table;
    private final RiverSection survey;
    private final BlockPos start, end;
    private final int maxSteps;
    private final Map<Long, BlockPos> surveyed = new HashMap<>(), parents = new HashMap<>();
    private final Map<Long, Integer> distances = new HashMap<>();
    private final ArrayDeque<BlockPos> queue = new ArrayDeque<>();
    private int index;
    private boolean indexed, done, overflow;
    private TransportRouteShaper shaping;
    private List<BlockPos> result = List.of();

    RiverDeliveryRoute(RiverSurveyTableBlockEntity table, BlockPos start, BlockPos end) {
        this(table, table.section(), start, end, BASE_STEPS);
    }

    RiverDeliveryRoute(RiverSurveyTableBlockEntity table, BlockPos start, BlockPos end, int maxSteps) {
        this(table, table.section(), start, end, maxSteps);
    }

    RiverDeliveryRoute(RiverSection survey, BlockPos start, BlockPos end, int maxSteps) {
        this(null, survey, start, end, maxSteps);
    }

    private RiverDeliveryRoute(
            RiverSurveyTableBlockEntity table, RiverSection survey, BlockPos start, BlockPos end, int maxSteps) {
        this.table = table;
        this.survey = survey;
        this.start = start.toImmutable();
        this.end = end.toImmutable();
        this.maxSteps = Math.clamp(maxSteps, 1, MAX_STEPS);
        if (survey == null
                || survey.water().size() > MAX_INDEXED
                || start.getY() != end.getY()
                || start.getManhattanDistance(end) > this.maxSteps) done = true;
    }
    // A periodic resurvey must not starve an in-progress bounded index. The immutable
    // accepted snapshot stays valid evidence; every traversed cell is checked live.
    boolean validTable() {
        return table == null || !table.isRemoved() && table.section() != null;
    }

    boolean done() {
        return done;
    }

    List<BlockPos> result() {
        return result;
    }

    /** Step counts of this search; water beside the path is read live, inside the surveyed, loaded river only. */
    private TransportRouteShaper.Graph graph(ServerWorld world) {
        return new TransportRouteShaper.Graph() {
            @Override
            public int distance(BlockPos pos) {
                return distances.getOrDefault(pos.asLong(), -1);
            }

            @Override
            public BlockPos parent(BlockPos pos) {
                return parents.get(pos.asLong());
            }

            @Override
            public boolean water(BlockPos pos) {
                return surveyed.containsKey(pos.asLong()) && FisheryManager.navigableSurface(world, pos);
            }
        };
    }

    int step(ServerWorld world, int budget) {
        int used = 0, limit = Math.clamp(budget, 0, 128);
        while (!done && used < limit) {
            if (shaping != null) {
                used += shaping.step(limit - used);
                if (shaping.done()) {
                    result = shaping.result();
                    shaping = null;
                    done = true;
                }
                continue;
            }
            if (!indexed) {
                if (index >= survey.water().size()) {
                    indexed = true;
                    if (!surveyed.containsKey(start.asLong())
                            || !surveyed.containsKey(end.asLong())
                            || !FisheryManager.navigableSurface(world, start)
                            || !FisheryManager.navigableSurface(world, end)) done = true;
                    else {
                        parents.put(start.asLong(), null);
                        distances.put(start.asLong(), 0);
                        queue.add(start);
                    }
                    continue;
                }
                BlockPos p = survey.water().get(index++).pos();
                used++;
                if (p.getY() == start.getY() && p.getManhattanDistance(start) <= maxSteps) {
                    if (surveyed.size() >= MAX_INDEXED) {
                        overflow = true;
                        done = true;
                        break;
                    }
                    surveyed.put(p.asLong(), p);
                }
                continue;
            }
            if (queue.isEmpty()) {
                done = true;
                break;
            }
            BlockPos current = queue.removeFirst();
            used++;
            if (current.equals(end)) {
                shaping = new TransportRouteShaper(graph(world), start, end);
                continue;
            }
            int distance = distances.get(current.asLong());
            if (distance >= maxSteps) continue;
            for (Direction direction : Direction.Type.HORIZONTAL) {
                BlockPos next = current.offset(direction);
                long key = next.asLong();
                if (parents.containsKey(key) || !surveyed.containsKey(key)) continue;
                if (parents.size() >= MAX_VISITED) {
                    overflow = true;
                    done = true;
                    break;
                }
                if (!FisheryManager.navigableSurface(world, next)) continue;
                parents.put(key, current);
                distances.put(key, distance + 1);
                queue.addLast(next);
            }
        }
        return used;
    }
}
