package dev.riversandroots.fishery;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

/**
 * A resumable, bounded A* search across loaded drivable ground between two wagon lanes. Open country has no
 * natural boundary the way a river has banks, so the search is steered towards its goal and stops after a fixed
 * number of expanded cells. Each step counts as one route step against the landing's range, however steep.
 */
final class LandRouteSearch {
    /** Cells a single search may expand before it reports that no route was found. */
    static final int MAX_EXPANSIONS = 24_000;
    /** A little greed keeps open-field searches narrow; routes stay within a few percent of the shortest. */
    private static final double GREED = 1.08, CLIMB_COST = .35;

    private record Open(long pos, double priority, double cost, int steps) {}

    private final BlockPos start, end;
    private final int maxSteps, maxExpansions;
    private final PriorityQueue<Open> open = new PriorityQueue<>(Comparator.comparingDouble(Open::priority)
            .thenComparing(Comparator.comparingInt(Open::steps).reversed()));
    private final Long2DoubleOpenHashMap costs = new Long2DoubleOpenHashMap(), floors = new Long2DoubleOpenHashMap();
    private final Long2LongOpenHashMap parents = new Long2LongOpenHashMap();
    private final Long2IntOpenHashMap steps = new Long2IntOpenHashMap();
    private final LongOpenHashSet closed = new LongOpenHashSet();
    /** Cells this search must not enter: where someone stands in a Cogling's way. The goal is always allowed. */
    private final LongOpenHashSet avoid = new LongOpenHashSet();

    private boolean started, done, limited;
    private int expanded;
    private List<BlockPos> result = List.of();

    LandRouteSearch(BlockPos start, BlockPos end, int maxSteps) {
        this(start, end, maxSteps, MAX_EXPANSIONS);
    }

    LandRouteSearch(BlockPos start, BlockPos end, int maxSteps, int maxExpansions) {
        this.start = start.toImmutable();
        this.end = end.toImmutable();
        this.maxSteps = Math.clamp(maxSteps, 1, RiverDeliveryRoute.MAX_STEPS);
        this.maxExpansions = Math.max(1, maxExpansions);
        costs.defaultReturnValue(Double.MAX_VALUE);
        if (start.equals(end) || LandRoutes.horizontal(start, end) > this.maxSteps) done = true;
    }

    LandRouteSearch avoiding(java.util.Collection<BlockPos> cells) {
        for (BlockPos cell : cells) if (!cell.equals(end)) avoid.add(cell.asLong());
        return this;
    }

    boolean done() {
        return done;
    }

    /** True when the search gave up at its expansion bound rather than proving there is no route. */
    boolean limited() {
        return limited;
    }

    int expanded() {
        return expanded;
    }

    List<BlockPos> result() {
        return result;
    }

    BlockPos start() {
        return start;
    }

    BlockPos end() {
        return end;
    }

    /** Runs up to {@code budget} units of work; each expanded cell and each terrain probe costs one. */
    int step(World world, int budget) {
        if (done) return 0;
        int used = 0;
        if (!started) {
            started = true;
            used += 2;
            double from = LandRoutes.floor(world, start), to = LandRoutes.floor(world, end);
            if (Double.isNaN(from) || Double.isNaN(to)) {
                done = true;
                return used;
            }
            long key = start.asLong();
            costs.put(key, 0);
            floors.put(key, from);
            steps.put(key, 0);
            parents.put(key, key);
            open.add(new Open(key, GREED * LandRoutes.horizontal(start, end), 0, 0));
        }
        while (!done && used < budget) {
            Open node = open.poll();
            if (node == null) {
                done = true;
                break;
            }
            if (!closed.add(node.pos())) continue;
            used++;
            if (node.pos() == end.asLong()) {
                finish(node.pos());
                break;
            }
            if (++expanded > maxExpansions) {
                limited = true;
                done = true;
                open.clear();
                break;
            }
            BlockPos at = BlockPos.fromLong(node.pos());
            double floor = floors.get(node.pos());
            for (Direction direction : LandRoutes.cardinals()) {
                used++;
                var next = LandRoutes.neighbour(world, at, floor, direction);
                if (next == null) continue;
                long key = next.pos().asLong();
                if (closed.contains(key) || avoid.contains(key)) continue;
                int nextSteps = node.steps() + 1;
                int remaining = LandRoutes.horizontal(next.pos(), end);
                if (nextSteps + remaining > maxSteps) continue;
                double cost = node.cost() + 1 + CLIMB_COST * Math.abs(next.floor() - floor);
                if (cost >= costs.get(key)) continue;
                costs.put(key, cost);
                floors.put(key, next.floor());
                steps.put(key, nextSteps);
                parents.put(key, node.pos());
                open.add(new Open(key, cost + GREED * remaining, cost, nextSteps));
            }
        }
        return used;
    }

    private void finish(long last) {
        List<BlockPos> path = new ArrayList<>(steps.get(last) + 1);
        for (long at = last; ; at = parents.get(at)) {
            path.add(BlockPos.fromLong(at));
            if (at == start.asLong()) break;
        }
        result = List.copyOf(path.reversed());
        done = true;
        open.clear();
    }
}
