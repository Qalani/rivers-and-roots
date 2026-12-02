package dev.riversandroots.fishery;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/**
 * The line a delivery hull steers along a route of grid cells. Each point of the line is a weighted average of the
 * route cells around it, so a staircase across open water becomes a straight run and a corner becomes a rounded
 * turn, instead of square steps along the grid. The averaging only reaches as wide as the water recorded in the
 * route's {@link TransportRouteChart} allows: where the whole hull would not fit, it narrows, down to the original
 * cell-by-cell line, which always fits.
 */
public final class TransportCurve {
    /** One cubic Bézier piece between neighbouring route cells. A tight piece stays inside its two cells. */
    public record Cubic(Vec3d a, Vec3d b, Vec3d c, Vec3d d, boolean dense) {
        public Vec3d at(double t) {
            double u = 1 - t;
            return a.multiply(u * u * u)
                    .add(b.multiply(3 * u * u * t))
                    .add(c.multiply(3 * u * t * t))
                    .add(d.multiply(t * t * t));
        }

        public Vec3d tangent(double t) {
            double u = 1 - t;
            Vec3d tangent = b.subtract(a)
                    .multiply(3 * u * u)
                    .add(c.subtract(b).multiply(6 * u * t))
                    .add(d.subtract(c).multiply(3 * t * t))
                    .normalize();
            return tangent.horizontalLengthSquared() < 1e-8 ? d.subtract(a).normalize() : tangent;
        }

        /** The control polygon's longest leg; the curve never moves faster than three of these per unit t. */
        double longestLeg() {
            return Math.max(a.distanceTo(b), Math.max(b.distanceTo(c), c.distanceTo(d)));
        }
    }

    /** Route cells averaged on either side of each point: about the radius of the widest turn, in blocks. */
    static final int REACH = 5;
    /** Verification samples are at most this far apart, so each checks the .45 hull half width plus half of it. */
    static final double CHECK_SPACING = .1, CHECK_HALF = .45 + CHECK_SPACING / 2;
    /** A tight piece keeps the whole .90 hull within its two neighbouring cells. */
    static final double STRIP_INSET = .455;
    /** Height of a hull's waterline above its cell. */
    public static final double SURFACE_HEIGHT = .91;

    private TransportCurve() {}

    /** A delivery voyage's line, kept where the chart shows the whole hull fits. */
    public static List<Cubic> plan(List<BlockPos> route, TransportRouteChart chart) {
        if (route.size() < 2) return List.of();
        if (chart.size() != route.size()) throw new IllegalArgumentException("Chart does not match its route");
        return shape(route, water(route, chart));
    }

    /** The same shape for a map line, where nothing has to fit. */
    public static List<Cubic> preview(List<BlockPos> route) {
        return route.size() < 2 ? List.of() : shape(route, null);
    }

    /** Points along a preview: short chords around turns, merged into single spans where the line runs straight. */
    public static List<Vec3d> previewPoints(List<BlockPos> route) {
        List<Vec3d> points = new ArrayList<>();
        if (route.isEmpty()) return points;
        points.add(centre(route.getFirst()));
        for (Cubic cubic : preview(route)) {
            points.add(cubic.at(.5));
            points.add(cubic.d());
        }
        // Drop points that sit on the line between their neighbours; a drawn line then has few, long segments.
        List<Vec3d> kept = new ArrayList<>();
        kept.add(points.getFirst());
        for (int i = 1; i < points.size() - 1; i++) {
            Vec3d from = kept.getLast(), next = points.get(i + 1), at = points.get(i);
            Vec3d line = next.subtract(from);
            double length = line.horizontalLength();
            double off = length < 1e-9 ? 0 : Math.abs(cross(at.subtract(from), line)) / length;
            if (off > .02) kept.add(at);
        }
        if (points.size() > 1) kept.add(points.getLast());
        return kept;
    }

    static Vec3d centre(BlockPos cell) {
        return new Vec3d(cell.getX() + .5, cell.getY() + SURFACE_HEIGHT, cell.getZ() + .5);
    }

    private static LongOpenHashSet water(List<BlockPos> route, TransportRouteChart chart) {
        LongOpenHashSet water = new LongOpenHashSet(route.size() * 3);
        for (int i = 0; i < route.size(); i++) {
            BlockPos cell = route.get(i);
            water.add(ChunkPos.toLong(cell.getX(), cell.getZ()));
            for (int k = 0; k < 8; k++)
                if (chart.neighbour(i, k))
                    water.add(ChunkPos.toLong(
                            cell.getX() + TransportRouteChart.DX[k], cell.getZ() + TransportRouteChart.DZ[k]));
        }
        return water;
    }

    /**
     * Starts every point at the full reach (less near the ends, which stay on their mooring cells), then narrows the
     * reach wherever a piece does not fit, until every piece fits. Neighbouring reaches differ by at most one, so a
     * narrowing eases in and out rather than kinking the line.
     */
    private static List<Cubic> shape(List<BlockPos> route, @Nullable LongOpenHashSet water) {
        int n = route.size();
        Vec3d[] cells = new Vec3d[n];
        for (int i = 0; i < n; i++) cells[i] = centre(route.get(i));
        int[] reach = new int[n];
        for (int i = 0; i < n; i++) reach[i] = Math.min(REACH, Math.min(i, n - 1 - i));
        while (true) {
            List<Cubic> cubics = cubics(route, cells, reach);
            if (water == null) return cubics;
            boolean narrowed = false;
            for (int i = 0; i < cubics.size(); i++) {
                Cubic cubic = cubics.get(i);
                if (cubic.dense() || fits(cubic, water)) continue;
                // Narrow both ends; once both reach nothing the piece is tight and always fits.
                if (reach[i] > 0) reach[i]--;
                if (reach[i + 1] > 0) reach[i + 1]--;
                narrowed = true;
            }
            if (!narrowed) return cubics;
            for (int i = 1; i < n; i++) reach[i] = Math.min(reach[i], reach[i - 1] + 1);
            for (int i = n - 2; i >= 0; i--) reach[i] = Math.min(reach[i], reach[i + 1] + 1);
        }
    }

    /**
     * Triangle-weighted averages of the cells around each point, joined by a Catmull–Rom spline. A piece between two
     * unaveraged cells is tight: its handles stay inside those two cells, as the original line's did.
     */
    private static List<Cubic> cubics(List<BlockPos> route, Vec3d[] cells, int[] reach) {
        int n = cells.length;
        Vec3d[] at = new Vec3d[n];
        for (int i = 0; i < n; i++) {
            int r = reach[i];
            double x = 0, z = 0, total = 0;
            for (int k = -r; k <= r; k++) {
                double weight = r + 1 - Math.abs(k);
                x += cells[i + k].x * weight;
                z += cells[i + k].z * weight;
                total += weight;
            }
            at[i] = new Vec3d(x / total, cells[i].y, z / total);
        }
        List<Cubic> cubics = new ArrayList<>(n - 1);
        for (int i = 0; i < n - 1; i++) {
            Vec3d a = at[i], d = at[i + 1];
            Vec3d b = a.add(at[i + 1].subtract(at[Math.max(0, i - 1)]).multiply(i == 0 ? 1 / 3.0 : 1 / 6.0));
            Vec3d c = d.subtract(at[Math.min(n - 1, i + 2)].subtract(at[i]).multiply(i == n - 2 ? 1 / 3.0 : 1 / 6.0));
            boolean tight = reach[i] == 0 && reach[i + 1] == 0;
            if (tight) {
                BlockPos first = route.get(i), second = route.get(i + 1);
                double minX = Math.min(first.getX(), second.getX()) + STRIP_INSET,
                        maxX = Math.max(first.getX(), second.getX()) + 1 - STRIP_INSET;
                double minZ = Math.min(first.getZ(), second.getZ()) + STRIP_INSET,
                        maxZ = Math.max(first.getZ(), second.getZ()) + 1 - STRIP_INSET;
                b = new Vec3d(Math.clamp(b.x, minX, maxX), b.y, Math.clamp(b.z, minZ, maxZ));
                c = new Vec3d(Math.clamp(c.x, minX, maxX), c.y, Math.clamp(c.z, minZ, maxZ));
            }
            cubics.add(new Cubic(a, b, c, d, tight));
        }
        return cubics;
    }

    /** Whether the whole hull stays over charted water along this piece. */
    private static boolean fits(Cubic cubic, LongOpenHashSet water) {
        int samples = Math.max(1, (int) Math.ceil(cubic.longestLeg() * 3 / CHECK_SPACING));
        for (int n = 0; n <= samples; n++) {
            Vec3d p = cubic.at(n / (double) samples);
            int x0 = (int) Math.floor(p.x - CHECK_HALF + 1e-6), x1 = (int) Math.floor(p.x + CHECK_HALF - 1e-6);
            int z0 = (int) Math.floor(p.z - CHECK_HALF + 1e-6), z1 = (int) Math.floor(p.z + CHECK_HALF - 1e-6);
            for (int x = x0; x <= x1; x++)
                for (int z = z0; z <= z1; z++) if (!water.contains(ChunkPos.toLong(x, z))) return false;
        }
        return true;
    }

    private static double cross(Vec3d a, Vec3d b) {
        return a.x * b.z - a.z * b.x;
    }
}
