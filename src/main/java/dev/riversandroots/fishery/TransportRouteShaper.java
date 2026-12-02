package dev.riversandroots.fishery;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.jetbrains.annotations.Nullable;

/**
 * Picks the line a boatman would take from a breadth-first search. A grid search returns one of many equally short
 * paths, and its first choice runs square to the grid: straight, a right angle, straight again. Walking back from the
 * target through the search's step counts, this keeps off the banks where an equally short choice allows it, leans
 * towards the direct line, then pulls the result into straight runs across open water. The route never gains a step,
 * so ranges and step counts are unchanged, and {@link TransportCurve} can then sweep through the open water instead
 * of turning on the spot. Work is counted and resumable, like the search that feeds it.
 */
final class TransportRouteShaper {
    /** What a finished search knows. Positions it never reached have no distance. */
    interface Graph {
        /** Steps from the search's source, or -1 where it did not reach. */
        int distance(BlockPos pos);

        /** The search's own predecessor, used if the step counts ever disagree with the water. */
        @Nullable
        BlockPos parent(BlockPos pos);

        /** Whether a boat floats here. Cached lookups may record navigation, but never load terrain. */
        boolean water(BlockPos pos);
    }

    /** How far ahead a straight run may reach, and how many blocked candidates end the look-ahead. */
    static final int WINDOW = 40, MAX_MISSES = 6;

    private static final byte UNKNOWN = 0, OPEN = 1, CLOSE = 2;

    private final Graph graph;
    private final BlockPos source, target;
    private final double chordX, chordZ, chordLength;
    private final Long2ByteOpenHashMap open = new Long2ByteOpenHashMap();
    private final ArrayList<BlockPos> steered = new ArrayList<>(), shaped = new ArrayList<>();
    private final ArrayList<BlockPos> candidates = new ArrayList<>(4);
    private List<BlockPos> path, line = List.of();
    private BlockPos cursor;
    private int cursorDistance, anchor, probe, best, misses, lineCursor;
    private boolean steering = true, gathered, lineOpen, done;
    private List<BlockPos> result = List.of();

    TransportRouteShaper(Graph graph, BlockPos source, BlockPos target) {
        this.graph = graph;
        this.source = source.toImmutable();
        this.target = target.toImmutable();
        chordX = target.getX() - source.getX();
        chordZ = target.getZ() - source.getZ();
        chordLength = Math.max(1e-9, Math.hypot(chordX, chordZ));
        open.defaultReturnValue(UNKNOWN);
        cursor = this.target;
        cursorDistance = graph.distance(this.target);
        steered.add(this.target);
        if (cursorDistance < 0) finish(List.of());
        else if (cursorDistance == 0) finish(List.of(this.target));
    }

    boolean done() {
        return done;
    }

    /** The shaped route from source to target, or empty if the search's results no longer hold. */
    List<BlockPos> result() {
        return result;
    }

    /** Advances by at most {@code budget} units: one step back, one cell's banks checked, or one straight run tried. */
    int step(int budget) {
        int used = 0;
        while (!done && used < budget) {
            if (steering) used += steer();
            else used += pull();
        }
        return used;
    }

    /** One unit of walking back from the target, preferring open water and then the direct line. */
    private int steer() {
        if (cursorDistance == 0) {
            path = List.copyOf(steered.reversed());
            if (!path.getFirst().equals(source)) {
                finish(List.of());
                return 1;
            }
            steering = false;
            shaped.add(path.getFirst());
            beginAnchor(0);
            return 1;
        }
        if (!gathered) {
            candidates.clear();
            for (Direction direction : Direction.Type.HORIZONTAL) {
                BlockPos next = cursor.offset(direction);
                if (graph.distance(next) == cursorDistance - 1 && graph.water(next)) candidates.add(next);
            }
            if (candidates.isEmpty()) {
                BlockPos parent = graph.parent(cursor);
                if (parent == null
                        || parent.getManhattanDistance(cursor) != 1
                        || graph.distance(parent) != cursorDistance - 1
                        || !graph.water(parent)) {
                    finish(List.of());
                    return 1;
                }
                candidates.add(parent);
            }
            gathered = true;
            return 1;
        }
        if (candidates.size() > 1)
            for (BlockPos candidate : candidates)
                if (open.get(candidate.asLong()) == UNKNOWN) {
                    measure(candidate);
                    return 1;
                }
        BlockPos chosen = candidates.getFirst();
        for (int i = 1; i < candidates.size(); i++) if (better(candidates.get(i), chosen)) chosen = candidates.get(i);
        cursor = chosen;
        cursorDistance--;
        steered.add(chosen);
        gathered = false;
        return 0;
    }

    private boolean better(BlockPos a, BlockPos b) {
        boolean openA = open.get(a.asLong()) == OPEN, openB = open.get(b.asLong()) == OPEN;
        if (openA != openB) return openA;
        return offLine(a) < offLine(b) - 1e-9;
    }

    private double offLine(BlockPos pos) {
        double x = pos.getX() - source.getX(), z = pos.getZ() - source.getZ();
        return Math.abs(x * chordZ - z * chordX) / chordLength;
    }

    /** One unit of string pulling: the farthest cell ahead reachable by a straight run of open water. */
    private int pull() {
        int last = path.size() - 1;
        if (anchor >= last) {
            finish(List.copyOf(shaped));
            return 0;
        }
        BlockPos from = path.get(anchor);
        byte state = open.get(from.asLong());
        if (state == UNKNOWN) {
            measure(from);
            return 1;
        }
        int limit = Math.min(last, anchor + WINDOW);
        if (state == CLOSE || probe > limit || misses >= MAX_MISSES) {
            commit();
            return 0;
        }
        if (line.isEmpty()) {
            line = raster(from, path.get(probe));
            lineCursor = 1;
            lineOpen = line.size() - 1 == probe - anchor;
            if (!lineOpen) return endProbe();
        }
        while (lineCursor < line.size()) {
            BlockPos cell = line.get(lineCursor);
            byte known = open.get(cell.asLong());
            if (known == UNKNOWN) {
                measure(cell);
                return 1;
            }
            if (known == CLOSE) {
                lineOpen = false;
                break;
            }
            lineCursor++;
        }
        return endProbe();
    }

    private int endProbe() {
        if (lineOpen) {
            best = probe;
            misses = 0;
        } else misses++;
        probe++;
        line = List.of();
        return 1;
    }

    private void commit() {
        int next = best > anchor + 1 ? best : anchor + 1;
        if (next == best) {
            var run = raster(path.get(anchor), path.get(best));
            shaped.addAll(run.subList(1, run.size()));
        } else shaped.add(path.get(next));
        beginAnchor(next);
    }

    private void beginAnchor(int index) {
        anchor = index;
        probe = index + 2;
        best = index;
        misses = 0;
        line = List.of();
    }

    /** Open water: the cell and all eight around it, so the hull can swing across the cell in any direction. */
    private void measure(BlockPos cell) {
        boolean clear = graph.water(cell);
        for (int dx = -1; clear && dx <= 1; dx++)
            for (int dz = -1; clear && dz <= 1; dz++) if (dx != 0 || dz != 0) clear = graph.water(cell.add(dx, 0, dz));
        open.put(cell.asLong(), clear ? OPEN : CLOSE);
    }

    private void finish(List<BlockPos> route) {
        result = route;
        done = true;
    }

    /**
     * The four-connected cells along the straight line between two cell centres: exactly their Manhattan distance in
     * steps, so a run never adds to a shortest route. Each step goes whichever way keeps nearer the line.
     */
    static List<BlockPos> raster(BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        int nx = Math.abs(dx), nz = Math.abs(dz), sx = Integer.signum(dx), sz = Integer.signum(dz);
        List<BlockPos> cells = new ArrayList<>(nx + nz + 1);
        BlockPos at = from.toImmutable();
        cells.add(at);
        for (int ix = 0, iz = 0; ix < nx || iz < nz; ) {
            // Step along x while its next crossing comes first: (ix + .5) / nx < (iz + .5) / nz.
            if (iz >= nz || ix < nx && (long) (2 * ix + 1) * nz <= (long) (2 * iz + 1) * nx) {
                at = at.add(sx, 0, 0);
                ix++;
            } else {
                at = at.add(0, 0, sz);
                iz++;
            }
            cells.add(at);
        }
        return cells;
    }
}
