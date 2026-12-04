package dev.riversandroots.fishery;

import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * The line a Cargo Wagon, or a skiff, actually travels. A route is planned block by block in the four compass
 * directions, so across open ground or open water a diagonal is a staircase; followed literally, the hull turns
 * ninety degrees every block. Before each trip the route is pulled taut: from each corner the hull heads straight for
 * the furthest route cell it can reach while its whole footprint stays on usable ground, or on open water, and every
 * bend is then rounded as widely as the ground or water beside it allows.
 *
 * <p>The result is only a few corners, each a route index and a rounding distance. They are saved with the trip, so
 * the voyage clock, stowed travel across unloaded terrain and reloads all follow the same road, whatever is loaded
 * later. The hull still checks its footprint against the live world every tick as it goes.
 */
public final class WagonRoad {
    /** How far one straight stretch may reach along the route, in route steps. */
    static final int MAX_SKIP = 20;
    /** The widest rounding: the bend starts this many blocks before its corner and ends as far after it. */
    static final double MAX_CUT = 2.5;
    /** Roundings are saved in sixteenths of a block. */
    static final int CUT_STEPS = 16;
    /** Spacing of the points checked against the ground; finer than a cruising wagon's travel per tick. */
    static final double CHECK_SPACING = .1;
    /** Spacing of the points of the drawn curve. */
    static final double CURVE_SPACING = 1 / 16.0;
    /** Ground checks one plan may make before it gives up and keeps the plain route. */
    static final int MAX_WORK = 150_000;
    /** The route cells' own height is the expected ground; a shortcut may not stray further from it. */
    static final double HEIGHT_TOLERANCE = .85;
    /** Half the wagon's footprint as checked here: a little wider than the wheels' own check while driving. */
    static final double HALF = .46;

    private WagonRoad() {}

    /** The ground height a wagon would rest on in a cell, or NaN where it cannot stand (or the ground is unknown). */
    @FunctionalInterface
    public interface Ground {
        double floor(BlockPos cell);
    }

    /** One kind of stretch check: the ground a wagon's wheels need, or the open water a skiff's hull needs. */
    interface Clearance {
        boolean clear(List<Point> points);

        boolean exhausted();

        /** The straight line from one route cell's centre to another's. */
        default boolean straight(List<BlockPos> route, int a, int b) {
            return clear(trace(route, List.of(corner(a, 0), corner(b, 0)), CHECK_SPACING));
        }

        /** Only the rounded part of one bend; the straight parts either side were checked as whole stretches. */
        default boolean bend(List<BlockPos> route, List<Integer> road, int k) {
            List<Point> points = new ArrayList<>();
            fillet(points, corners(route, road), k, CHECK_SPACING);
            return clear(points);
        }
    }

    /** Loaded terrain, read through {@link LandRoutes#floor}, each cell read at most once per plan. */
    static Ground of(World world) {
        Long2DoubleOpenHashMap seen = new Long2DoubleOpenHashMap();
        return cell -> seen.computeIfAbsent(cell.asLong(), key -> LandRoutes.floor(world, cell));
    }

    // ---- Encoding ----

    static int corner(int index, double cut) {
        int code = MathHelper.clamp((int) Math.floor(cut * CUT_STEPS + 1e-6), 0, 255);
        return (index & 0xffff) | code << 16;
    }

    static int index(int corner) {
        return corner & 0xffff;
    }

    static double cut(int corner) {
        return (corner >>> 16 & 0xff) / (double) CUT_STEPS;
    }

    /** Whether saved corners belong to a route of this length: the first and last cells, in order, unrounded. */
    public static boolean valid(List<Integer> road, int routeSize) {
        if (road == null || road.size() < 2 || routeSize < 2) return false;
        if (road.getFirst() != 0 || road.getLast() != routeSize - 1) return false;
        int previous = -1;
        for (int corner : road) {
            int index = index(corner);
            if (index <= previous || index >= routeSize || corner >>> 24 != 0) return false;
            previous = index;
        }
        return true;
    }

    // ---- Geometry ----

    /** A point of the road: where it is, which way it runs, and how far along the route cells it corresponds to. */
    record Point(double x, double z, double dx, double dz, double along) {}

    private record Corner(double x, double z, int index, double cut) {}

    private static List<Corner> corners(List<BlockPos> route, List<Integer> road) {
        List<Corner> result = new ArrayList<>(road.size());
        for (int encoded : road) {
            BlockPos cell = route.get(index(encoded));
            result.add(new Corner(cell.getX() + .5, cell.getZ() + .5, index(encoded), cut(encoded)));
        }
        return result;
    }

    /** The rounding actually used at an inner corner: never more than half of either neighbouring stretch. */
    private static double usedCut(List<Corner> corners, int k) {
        if (k <= 0 || k >= corners.size() - 1) return 0;
        Corner before = corners.get(k - 1), at = corners.get(k), after = corners.get(k + 1);
        double in = Math.hypot(at.x - before.x, at.z - before.z), out = Math.hypot(after.x - at.x, after.z - at.z);
        return Math.min(at.cut, Math.min(in, out) * .5);
    }

    /** The road's points, start to finish, about {@code spacing} apart. */
    static List<Point> trace(List<BlockPos> route, List<Integer> road, double spacing) {
        List<Corner> corners = corners(route, road);
        List<Point> points = new ArrayList<>();
        Corner first = corners.getFirst(), second = corners.get(1);
        double[] lead = unit(second.x - first.x, second.z - first.z);
        points.add(new Point(first.x, first.z, lead[0], lead[1], first.index));
        for (int k = 0; k + 1 < corners.size(); k++) {
            Corner a = corners.get(k), b = corners.get(k + 1);
            double length = Math.hypot(b.x - a.x, b.z - a.z);
            double[] d = unit(b.x - a.x, b.z - a.z);
            double from = usedCut(corners, k), to = length - usedCut(corners, k + 1);
            straight(points, a, b, d, length, from, to, spacing);
            if (k + 2 < corners.size()) fillet(points, corners, k + 1, spacing);
        }
        return points;
    }

    private static void straight(
            List<Point> points, Corner a, Corner b, double[] d, double length, double from, double to, double spacing) {
        int steps = Math.max(1, (int) Math.ceil((to - from) / spacing));
        for (int n = 1; n <= steps; n++) {
            double s = from + (to - from) * n / steps;
            points.add(new Point(
                    a.x + d[0] * s,
                    a.z + d[1] * s,
                    d[0],
                    d[1],
                    a.index + (b.index - a.index) * s / Math.max(1e-9, length)));
        }
    }

    /** A quadratic bend from the end of one stretch, past the corner as its control point, to the next stretch. */
    private static void fillet(List<Point> points, List<Corner> corners, int k, double spacing) {
        double cut = usedCut(corners, k);
        if (cut <= 1e-6) return;
        Corner before = corners.get(k - 1), at = corners.get(k), after = corners.get(k + 1);
        double in = Math.hypot(at.x - before.x, at.z - before.z), out = Math.hypot(after.x - at.x, after.z - at.z);
        double[] din = unit(at.x - before.x, at.z - before.z), dout = unit(after.x - at.x, after.z - at.z);
        double px = at.x - din[0] * cut, pz = at.z - din[1] * cut, qx = at.x + dout[0] * cut, qz = at.z + dout[1] * cut;
        double startAlong = at.index - (at.index - before.index) * cut / in;
        double endAlong = at.index + (after.index - at.index) * cut / out;
        int steps = Math.max(2, (int) Math.ceil(2 * cut / spacing));
        for (int n = 1; n <= steps; n++) {
            double t = n / (double) steps, u = 1 - t;
            double x = u * u * px + 2 * u * t * at.x + t * t * qx, z = u * u * pz + 2 * u * t * at.z + t * t * qz;
            double[] tangent =
                    unit(2 * u * (at.x - px) + 2 * t * (qx - at.x), 2 * u * (at.z - pz) + 2 * t * (qz - at.z));
            points.add(new Point(x, z, tangent[0], tangent[1], startAlong + (endAlong - startAlong) * t));
        }
    }

    private static double[] unit(double x, double z) {
        double length = Math.hypot(x, z);
        return length < 1e-9 ? new double[] {0, -1} : new double[] {x / length, z / length};
    }

    /** The expected ground at a fractional position along the route: its cells' own heights, blended. */
    static double expectedFloor(List<BlockPos> route, double along) {
        double clamped = Math.clamp(along, 0, route.size() - 1);
        int low = (int) Math.floor(clamped), high = Math.min(route.size() - 1, low + 1);
        return MathHelper.lerp(
                clamped - low, route.get(low).getY(), route.get(high).getY());
    }

    /** The road as curve points at the same height convention as a skiff's water curve (0.91 above the cell). */
    static List<Vec3d[]> curve(List<BlockPos> route, List<Integer> road) {
        List<Vec3d[]> result = new ArrayList<>();
        for (Point p : trace(route, road, CURVE_SPACING))
            result.add(new Vec3d[] {
                new Vec3d(p.x(), expectedFloor(route, p.along()) + .91, p.z()), new Vec3d(p.dx(), 0, p.dz())
            });
        return result;
    }

    // ---- Planning ----

    /** Plans the road for a route over loaded terrain; an empty result means "drive the route as planned". */
    public static List<Integer> plan(World world, List<BlockPos> route) {
        return plan(of(world), route);
    }

    static List<Integer> plan(Ground ground, List<BlockPos> route) {
        return plan(route, new Check(ground, route));
    }

    /**
     * Plans the road for a skiff whose hull reaches {@code half} blocks either side of its centre, across loaded
     * water at the route's own level; an empty result means "follow the route as planned".
     */
    public static List<Integer> planWater(ServerWorld world, List<BlockPos> route, double half) {
        if (route.isEmpty()) return List.of();
        Long2BooleanOpenHashMap seen = new Long2BooleanOpenHashMap();
        return planWater(
                cell -> seen.computeIfAbsent(cell.asLong(), key -> FisheryManager.navigableSurface(world, cell)),
                route,
                half);
    }

    static List<Integer> planWater(Water water, List<BlockPos> route, double half) {
        if (route.size() < 2) return List.of();
        int level = route.getFirst().getY();
        for (BlockPos cell : route) if (cell.getY() != level) return List.of();
        return plan(route, new WaterCheck(water, level, half));
    }

    /** Whether a hull can float with its footprint over this water cell. */
    @FunctionalInterface
    public interface Water {
        boolean open(BlockPos cell);
    }

    /**
     * Every water cell a hull reaching {@code half} either side of its centre passes over along the road, other than
     * the route's own cells: the extra water a road's shortcuts rely on, to recheck while the route is in use.
     */
    public static List<BlockPos> shortcutCells(List<BlockPos> route, List<Integer> road, double half) {
        if (!valid(road, route.size())) return List.of();
        int level = route.getFirst().getY();
        Set<Long> own = new HashSet<>();
        for (BlockPos cell : route) own.add(cell.asLong());
        Set<Long> extra = new LinkedHashSet<>();
        for (Point p : trace(route, road, CHECK_SPACING * 2))
            for (int sx = -1; sx <= 1; sx += 2)
                for (int sz = -1; sz <= 1; sz += 2) {
                    long cell = BlockPos.asLong(
                            MathHelper.floor(p.x() + sx * half), level, MathHelper.floor(p.z() + sz * half));
                    if (!own.contains(cell)) extra.add(cell);
                }
        List<BlockPos> cells = new ArrayList<>(extra.size());
        for (long cell : extra) cells.add(BlockPos.fromLong(cell));
        return cells;
    }

    static List<Integer> plan(List<BlockPos> route, Clearance check) {
        int n = route.size();
        if (n < 2) return List.of();
        // Pull out of the bay and into the far one along the route itself, then cut straight across between.
        List<Integer> indices = new ArrayList<>();
        indices.add(0);
        int last = n - 1, anchor = 0;
        if (n >= 4) {
            indices.add(1);
            anchor = 1;
        }
        int end = n >= 4 ? n - 2 : last;
        while (anchor < end) {
            int best = anchor + 1;
            for (int b = anchor + 2; b <= Math.min(end, anchor + MAX_SKIP); b++) {
                if (!check.straight(route, anchor, b)) break;
                best = b;
            }
            if (check.exhausted()) return List.of();
            indices.add(best);
            anchor = best;
        }
        if (indices.getLast() != last) indices.add(last);
        // A corner on a straight line is no corner. The joined stretch is checked again, since its heights are
        // now expected along the whole of it rather than from that corner.
        for (int k = indices.size() - 2; k >= 1; k--)
            if (!turns(route, indices.get(k - 1), indices.get(k), indices.get(k + 1))
                    && check.straight(route, indices.get(k - 1), indices.get(k + 1))) indices.remove(k);
        if (check.exhausted()) return List.of();
        // Round each bend as widely as the ground beside it allows.
        List<Integer> road = new ArrayList<>(indices.size());
        for (int index : indices) road.add(corner(index, 0));
        for (int k = 1; k + 1 < road.size(); k++) {
            int index = index(road.get(k));
            if (!turns(route, index(road.get(k - 1)), index, index(road.get(k + 1)))) continue;
            double cut = Math.min(MAX_CUT, limit(route, road, k));
            while (cut >= .125) {
                road.set(k, corner(index, cut));
                if (check.bend(route, road, k)) break;
                cut *= .5;
            }
            if (cut < .125) road.set(k, corner(index, 0));
            if (check.exhausted()) return List.of();
        }
        return List.copyOf(road);
    }

    private static boolean turns(List<BlockPos> route, int a, int b, int c) {
        BlockPos p = route.get(a), q = route.get(b), r = route.get(c);
        double[] in = unit(q.getX() - p.getX(), q.getZ() - p.getZ()),
                out = unit(r.getX() - q.getX(), r.getZ() - q.getZ());
        return in[0] * out[0] + in[1] * out[1] < Math.cos(Math.toRadians(2));
    }

    private static double limit(List<BlockPos> route, List<Integer> road, int k) {
        BlockPos before = route.get(index(road.get(k - 1))),
                at = route.get(index(road.get(k))),
                after = route.get(index(road.get(k + 1)));
        double in = Math.hypot(at.getX() - before.getX(), at.getZ() - before.getZ());
        double out = Math.hypot(after.getX() - at.getX(), after.getZ() - at.getZ());
        return Math.min(in, out) * .5;
    }

    /** Checks stretches of road against open water at one level, for a hull of a given half-width. */
    static final class WaterCheck implements Clearance {
        private final Water water;
        private final int level;
        private final double half;
        private int work;

        WaterCheck(Water water, int level, double half) {
            this.water = water;
            this.level = level;
            this.half = half;
        }

        @Override
        public boolean exhausted() {
            return work > MAX_WORK;
        }

        @Override
        public boolean clear(List<Point> points) {
            for (Point p : points) {
                if (++work > MAX_WORK) return false;
                for (int sx = -1; sx <= 1; sx += 2)
                    for (int sz = -1; sz <= 1; sz += 2)
                        if (!water.open(new BlockPos(
                                MathHelper.floor(p.x() + sx * half), level, MathHelper.floor(p.z() + sz * half))))
                            return false;
            }
            return true;
        }
    }

    /** Checks stretches of road against the ground, counting its work. */
    static final class Check implements Clearance {
        private final Ground ground;
        private final List<BlockPos> route;
        private int work;

        Check(Ground ground, List<BlockPos> route) {
            this.ground = ground;
            this.route = route;
        }

        @Override
        public boolean exhausted() {
            return work > MAX_WORK;
        }

        @Override
        public boolean clear(List<Point> points) {
            double previous = Double.NaN;
            for (Point p : points) {
                if (++work > MAX_WORK) return false;
                double expected = expectedFloor(route, p.along());
                double floor = groundNear(p.x(), p.z(), Double.isNaN(previous) ? expected : previous);
                if (Double.isNaN(floor) || Math.abs(floor - expected) > HEIGHT_TOLERANCE) return false;
                if (!Double.isNaN(previous) && Math.abs(floor - previous) > LandRoutes.MAX_STEP) return false;
                // Every wheel stands on drivable ground both where the wagon settles and where the plan expects it.
                if (!footprint(p.x(), p.z(), floor) || !footprint(p.x(), p.z(), expected)) return false;
                previous = floor;
            }
            return true;
        }

        /** The same wheel test a driving wagon makes: each corner on drivable ground, level or a block up or down. */
        private boolean footprint(double x, double z, double floor) {
            for (int sx = -1; sx <= 1; sx += 2)
                for (int sz = -1; sz <= 1; sz += 2) {
                    BlockPos wheel = BlockPos.ofFloored(x + sx * HALF, floor + .1, z + sz * HALF);
                    if (Double.isNaN(ground.floor(wheel))
                            && Double.isNaN(ground.floor(wheel.up()))
                            && Double.isNaN(ground.floor(wheel.down()))) return false;
                }
            return true;
        }

        /** As {@link LandRoutes#groundNear}: the drivable ground under a point nearest an expected height. */
        private double groundNear(double x, double z, double expected) {
            int column = MathHelper.floor(expected + .1);
            double best = Double.NaN;
            for (int dy : new int[] {0, 1, -1, 2, -2}) {
                double floor = ground.floor(BlockPos.ofFloored(x, column + dy, z));
                if (Double.isNaN(floor)) continue;
                if (Double.isNaN(best) || Math.abs(floor - expected) < Math.abs(best - expected)) best = floor;
            }
            return best;
        }
    }
}
