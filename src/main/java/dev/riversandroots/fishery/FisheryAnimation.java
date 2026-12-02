package dev.riversandroots.fishery;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/** Interpolates independently randomized server plans, always within approved water columns. */
public final class FisheryAnimation {
    public static final int TRIP_TICKS = 600;

    private FisheryAnimation() {}

    public record Pose(
            Vec3d position,
            float yaw,
            float wheelAngle,
            float rodAngle,
            boolean fishing,
            boolean returning,
            float catchLift,
            float dockProgress) {}

    public static Pose pose(List<BlockPos> waterRoute, float ticks, int helper, int fleetSize) {
        if (waterRoute.isEmpty()) return new Pose(Vec3d.ZERO, 0, 0, 18, false, false, 0, 0);
        int boat = Math.clamp(helper, 0, Math.clamp(fleetSize, 1, 4) - 1);
        double t = Math.clamp(Float.isFinite(ticks) ? ticks : 0, 0, TRIP_TICKS);
        double outwardStart = boat * 8,
                outwardEnd = 180 + boat * 3,
                returnStart = 420 + boat * 3,
                returnEnd = 570 + boat * 5;
        double outbound = clamp((t - outwardStart) / (outwardEnd - outwardStart));
        double inbound = clamp((t - returnStart) / (returnEnd - returnStart));
        double far = Math.max(.25, waterRoute.size() - 1 - boat * .8);
        double distance = far * (smooth(outbound) - smooth(inbound));
        Vec3d position = along(waterRoute, distance);
        boolean returning = t >= returnStart, fishing = t >= outwardEnd && t < returnStart;
        double direction = returning ? -1 : 1;
        Vec3d tangent = along(waterRoute, Math.clamp(distance + .08 * direction, 0, waterRoute.size() - 1))
                .subtract(along(waterRoute, Math.clamp(distance - .08 * direction, 0, waterRoute.size() - 1)));
        if (tangent.horizontalLengthSquared() < 1e-8 && waterRoute.size() > 1) {
            tangent = Vec3d.of(waterRoute.get(1))
                    .subtract(Vec3d.of(waterRoute.getFirst()))
                    .multiply(direction);
        }
        float yaw = (float) Math.toDegrees(Math.atan2(-tangent.x, -tangent.z));
        double bob = Math.sin((t + boat * 21) * .115) * .014;
        float paddle = (float)
                ((fishing || t >= returnEnd) ? Math.sin((t + boat * 9) * .08) * 9 : (-t * 20 - boat * 70) % 360);
        float rod = (float)
                (18 + 48 * smooth(clamp((t - outwardEnd + 24) / 24)) * (1 - smooth(clamp((t - returnStart) / 28))));
        float lift = (float) (returning ? 1 - smooth(clamp((t - returnStart) / 35)) : 0);
        return new Pose(position.add(0, bob, 0), yaw, paddle, rod, fishing, returning, lift, (float) inbound);
    }

    /**
     * Cache contains only reproducible curve geometry, never animation clocks or mutable simulation state. A charted
     * transport voyage follows its smooth {@link TransportCurve}; one saved without a chart keeps its original line.
     */
    private record CurveKey(FisheryTrip trip, boolean transport, @Nullable TransportRouteChart chart) {}

    private static final Map<CurveKey, SmoothRoute> CURVES = new LinkedHashMap<>(64, .75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<CurveKey, SmoothRoute> entry) {
            return size() > 64;
        }
    };

    /**
     * Verified delivery lines are kept separately and more of them: they are small, but checking a long line against
     * its chart costs far more than resampling it, and fishing boats share the curve cache above.
     */
    private record PlanKey(List<BlockPos> route, TransportRouteChart chart) {}

    private static final Map<PlanKey, List<TransportCurve.Cubic>> PLANS = new LinkedHashMap<>(256, .75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<PlanKey, List<TransportCurve.Cubic>> entry) {
            return size() > 256;
        }
    };

    private static synchronized List<TransportCurve.Cubic> plan(List<BlockPos> route, TransportRouteChart chart) {
        return PLANS.computeIfAbsent(
                new PlanKey(route, chart), key -> List.copyOf(TransportCurve.plan(key.route(), key.chart())));
    }

    private static SmoothRoute curve(FisheryTrip trip) {
        return curve(trip, false);
    }

    private static SmoothRoute curve(FisheryTrip trip, boolean transport) {
        return curve(trip, transport, null);
    }

    private static synchronized SmoothRoute curve(
            FisheryTrip trip, boolean transport, @Nullable TransportRouteChart chart) {
        return CURVES.computeIfAbsent(
                new CurveKey(trip, transport, chart),
                key -> key.chart() != null
                        ? new SmoothRoute(plan(key.trip().route(), key.chart()))
                        : new SmoothRoute(key.trip().route(), key.trip().seed(), key.transport() ? .455 : .305));
    }

    public static double travelCost(List<BlockPos> route, long seed) {
        return new SmoothRoute(route, seed).cost;
    }

    /** Travel cost of the smooth line a charted delivery voyage actually follows. */
    public static double deliveryCost(List<BlockPos> route, TransportRouteChart chart) {
        return route.size() < 2 ? 0 : new SmoothRoute(plan(List.copyOf(route), chart)).cost;
    }

    /** Begin a cancelled voyage's return at its actual position, without teleporting a real hull home. */
    public static float returnTickAt(FisheryTrip trip, float ticks) {
        if (ticks >= trip.returnStart()) return Math.min(ticks, trip.returnEnd());
        double elapsed = Math.max(0, ticks - trip.departure());
        double progress = cruise(clamp(Math.max(0, elapsed - pausedTime(elapsed, trip)) / trip.outwardTicks()));
        double low = 0, high = 1;
        for (int n = 0; n < 30; n++) {
            double middle = (low + high) * .5;
            if (cruise(middle) < 1 - progress) low = middle;
            else high = middle;
        }
        return (float) (trip.returnStart() + (low + high) * .5 * trip.returnTicks());
    }

    public static Pose pose(FisheryTrip trip, float ticks) {
        SmoothRoute path = curve(trip);
        return pose(trip, ticks, yaw(path.at(0).tangent()));
    }

    /** The optional mooring yaw is the station's saved facing; no client-only heading state is used. */
    public static Pose pose(FisheryTrip trip, float ticks, float mooringYaw) {
        return pose(trip, ticks, mooringYaw, curve(trip));
    }

    /** A larger cargo hull follows the same saved voyage with bends inset for its full footprint. */
    public static Pose transportPose(FisheryTrip trip, float ticks, float mooringYaw) {
        return pose(trip, ticks, mooringYaw, curve(trip, true));
    }

    /** A charted cargo voyage sweeps through the open water its chart recorded; without one it keeps the old line. */
    public static Pose transportPose(
            FisheryTrip trip, @Nullable TransportRouteChart chart, float ticks, float mooringYaw) {
        return pose(trip, ticks, mooringYaw, curve(trip, true, chart));
    }

    private static Pose pose(FisheryTrip trip, float ticks, float mooringYaw, SmoothRoute path) {
        if (trip.route().isEmpty()) return new Pose(Vec3d.ZERO, mooringYaw, 0, 18, false, false, 0, 0);
        double t = Math.clamp(Float.isFinite(ticks) ? ticks : 0, 0, FisheryTrip.MAX_DURATION);
        double elapsed = Math.max(0, t - trip.departure());
        double movingTime = Math.max(0, elapsed - pausedTime(elapsed, trip));
        double outbound = cruise(clamp(movingTime / trip.outwardTicks()));
        double inbound = cruise(clamp((t - trip.returnStart()) / trip.returnTicks()));
        double progress = Math.clamp(outbound - inbound, 0, 1);
        Sample sample = path.at(progress * path.cost);
        boolean returning = t >= trip.returnStart();
        boolean fishing = t >= trip.outwardEnd() && !returning;
        double phase = (trip.seed() & 0xffff) * .001;
        float heading = yaw(sample.tangent());
        double turn = smooth(clamp((t - (trip.returnStart() - 100)) / 120));
        heading += (trip.seed() & 1) == 0 ? (float) (180 * turn) : (float) (-180 * turn);
        if (fishing) heading += (float) (Math.sin(t * .008 + phase) * 3 * (1 - turn));
        if (t < trip.departure() + 80)
            heading = blendYaw(mooringYaw, heading, smooth(clamp((t - trip.departure()) / 80)));
        if (t >= trip.returnArrival())
            heading = blendYaw(
                    heading, mooringYaw, smooth(clamp((t - trip.returnArrival()) / FisheryTrip.MOORING_TICKS)));
        double travelled = returning ? path.length * 2 - sample.distance() : sample.distance();
        // Local bow points down -Z. Lower paddles move astern, with speed tied to actual distance.
        float paddle = (float) (-travelled * 430.0 % 360);
        boolean paused = trip.pauseTicks() > 20
                && elapsed >= trip.pauseAfterTicks() + 10
                && elapsed <= trip.pauseAfterTicks() + trip.pauseTicks() - 10
                && !returning;
        if (fishing || paused || trip.docked((float) t)) paddle += (float) (Math.sin(t * .04 + phase) * 1.5);
        double cast = smooth(clamp((t - trip.outwardEnd() + 28) / 28));
        double retrieve = smooth(clamp((t - trip.returnStart()) / 35));
        float rod = (float) (18 + 48 * cast * (1 - retrieve));
        if (fishing) rod += (float) (Math.sin(t * (.022 + (trip.seed() & 7) * .002) + phase) * 2);
        float lift = (float) (returning ? 1 - smooth(clamp((t - trip.returnStart()) / 45)) : 0);
        double bob = Math.sin(t * (.07 + (trip.seed() & 7) * .002) + phase) * .012;
        return new Pose(sample.point().add(0, bob, 0), heading, paddle, rod, fishing, returning, lift, (float) inbound);
    }

    private static double pausedTime(double elapsed, FisheryTrip trip) {
        if (trip.pauseTicks() == 0) return 0;
        return rampIntegral(elapsed - trip.pauseAfterTicks() + 10, 20)
                - rampIntegral(elapsed - trip.pauseAfterTicks() - trip.pauseTicks() + 10, 20);
    }

    private static double rampIntegral(double elapsed, double width) {
        if (elapsed <= 0) return 0;
        if (elapsed >= width) return elapsed - width / 2;
        double x = elapsed / width;
        return width * (x * x * x - .5 * x * x * x * x);
    }
    /** Eight-percent acceleration/deceleration ramps; maximum rate is only 1/.92 of mean. */
    private static double cruise(double fraction) {
        double edge = .08;
        if (fraction < edge) return fraction * fraction / (2 * edge * (1 - edge));
        if (fraction > 1 - edge) {
            double left = 1 - fraction;
            return 1 - left * left / (2 * edge * (1 - edge));
        }
        return (fraction - edge / 2) / (1 - edge);
    }

    private static float yaw(Vec3d tangent) {
        return (float) Math.toDegrees(Math.atan2(-tangent.x, -tangent.z));
    }

    private static float blendYaw(float from, float to, double fraction) {
        double delta = ((to - from + 540) % 360 + 360) % 360 - 180;
        return (float) (from + delta * fraction);
    }

    private record Sample(Vec3d point, Vec3d tangent, double distance) {}

    /**
     * Cubic joins remain inside the strip formed by each pair of consecutive cardinal water cells.
     * Tiny cell-centre offsets and shallow round bends avoid rigid waypoint snaps without bank cuts.
     * Length is sampled once; angular cost then slows the skiff in bends instead of accelerating it.
     */
    private static final class SmoothRoute {
        private static final int SUBDIVISIONS = 16;
        final Vec3d[] points, tangents;
        final double[] costs, lengths;
        final double cost, length;

        SmoothRoute(List<BlockPos> route, long seed) {
            this(route, seed, .305);
        }

        /** Samples a delivery line: sixteen points per cell-by-cell piece, and at least eight a block on sweeps. */
        SmoothRoute(List<TransportCurve.Cubic> pieces) {
            if (pieces.isEmpty()) {
                points = new Vec3d[] {Vec3d.ZERO};
                tangents = new Vec3d[] {new Vec3d(0, 0, -1)};
                costs = new double[] {0};
                lengths = new double[] {0};
                cost = length = 0;
                return;
            }
            int[] subdivisions = new int[pieces.size()];
            int samples = 1;
            for (int i = 0; i < pieces.size(); i++) {
                var piece = pieces.get(i);
                subdivisions[i] =
                        piece.dense() ? SUBDIVISIONS : Math.max(SUBDIVISIONS, (int) Math.ceil(piece.longestLeg() * 8));
                samples += subdivisions[i];
            }
            points = new Vec3d[samples];
            tangents = new Vec3d[samples];
            costs = new double[samples];
            lengths = new double[samples];
            int cursor = 0;
            for (int i = 0; i < pieces.size(); i++) {
                var piece = pieces.get(i);
                for (int n = i == 0 ? 0 : 1; n <= subdivisions[i]; n++) {
                    double t = n / (double) subdivisions[i];
                    points[cursor] = piece.at(t);
                    tangents[cursor] = piece.tangent(t);
                    if (cursor > 0) {
                        double distance = points[cursor].distanceTo(points[cursor - 1]);
                        double angle = Math.acos(Math.clamp(tangents[cursor].dotProduct(tangents[cursor - 1]), -1, 1));
                        lengths[cursor] = lengths[cursor - 1] + distance;
                        costs[cursor] = costs[cursor - 1] + distance + angle * .60;
                    }
                    cursor++;
                }
            }
            length = lengths[samples - 1];
            cost = costs[samples - 1];
        }

        SmoothRoute(List<BlockPos> route, long seed, double inset) {
            if (route.isEmpty()) {
                points = new Vec3d[] {Vec3d.ZERO};
                tangents = new Vec3d[] {new Vec3d(0, 0, -1)};
                costs = new double[] {0};
                lengths = new double[] {0};
                cost = length = 0;
                return;
            }
            List<Vec3d> centres = new ArrayList<>();
            for (int i = 0; i < route.size(); i++) {
                BlockPos pos = route.get(i);
                long mixed = seed ^ pos.asLong();
                mixed ^= mixed >>> 33;
                mixed *= 0xff51afd7ed558ccdL;
                mixed ^= mixed >>> 33;
                mixed *= 0xc4ceb9fe1a85ec53L;
                mixed ^= mixed >>> 33;
                // Endpoints remain exact shared moorings/fishing patches. Small interior drift fits narrow channels.
                double dx = i < 2 || i >= route.size() - 2 ? 0 : (((mixed & 65535) / 65535.0) - .5) * .036;
                double dz = i < 2 || i >= route.size() - 2 ? 0 : ((((mixed >>> 16) & 65535) / 65535.0) - .5) * .036;
                centres.add(new Vec3d(pos.getX() + .5 + dx, pos.getY() + .91, pos.getZ() + .5 + dz));
            }
            Vec3d[] handles = new Vec3d[centres.size()];
            for (int i = 0; i < handles.length; i++) {
                Vec3d before = centres.get(Math.max(0, i - 1)),
                        after = centres.get(Math.min(centres.size() - 1, i + 1));
                handles[i] = after.subtract(before).multiply(i == 0 || i == handles.length - 1 ? 1.0 / 3 : 1.0 / 6);
            }
            int samples = Math.max(1, (centres.size() - 1) * SUBDIVISIONS + 1);
            points = new Vec3d[samples];
            tangents = new Vec3d[samples];
            costs = new double[samples];
            lengths = new double[samples];
            int cursor = 0;
            for (int i = 0; i < centres.size() - 1; i++) {
                Vec3d a = centres.get(i), b = a.add(handles[i]), d = centres.get(i + 1), c = d.subtract(handles[i + 1]);
                // Each entire hull fits the convex water corridor, including narrow 90-degree turns.
                // Cargo boats require a tighter centreline than the existing small fishing hulls.
                BlockPos cellA = route.get(i), cellB = route.get(i + 1);
                double minX = Math.min(cellA.getX(), cellB.getX()) + inset,
                        maxX = Math.max(cellA.getX(), cellB.getX()) + 1 - inset;
                double minZ = Math.min(cellA.getZ(), cellB.getZ()) + inset,
                        maxZ = Math.max(cellA.getZ(), cellB.getZ()) + 1 - inset;
                b = new Vec3d(Math.clamp(b.x, minX, maxX), b.y, Math.clamp(b.z, minZ, maxZ));
                c = new Vec3d(Math.clamp(c.x, minX, maxX), c.y, Math.clamp(c.z, minZ, maxZ));
                for (int n = i == 0 ? 0 : 1; n <= SUBDIVISIONS; n++) {
                    double t = n / (double) SUBDIVISIONS, u = 1 - t;
                    Vec3d point = a.multiply(u * u * u)
                            .add(b.multiply(3 * u * u * t))
                            .add(c.multiply(3 * u * t * t))
                            .add(d.multiply(t * t * t));
                    Vec3d tangent = b.subtract(a)
                            .multiply(3 * u * u)
                            .add(c.subtract(b).multiply(6 * u * t))
                            .add(d.subtract(c).multiply(3 * t * t))
                            .normalize();
                    if (tangent.horizontalLengthSquared() < 1e-8)
                        tangent = d.subtract(a).normalize();
                    points[cursor] = point;
                    tangents[cursor] = tangent;
                    if (cursor > 0) {
                        double distance = point.distanceTo(points[cursor - 1]);
                        double angle = Math.acos(Math.clamp(tangent.dotProduct(tangents[cursor - 1]), -1, 1));
                        lengths[cursor] = lengths[cursor - 1] + distance;
                        costs[cursor] = costs[cursor - 1] + distance + angle * .60;
                    }
                    cursor++;
                }
            }
            if (samples == 1) {
                points[0] = centres.getFirst();
                tangents[0] = new Vec3d(0, 0, -1);
            }
            length = lengths[samples - 1];
            cost = costs[samples - 1];
        }

        Sample at(double wanted) {
            if (wanted <= 0 || points.length == 1) return new Sample(points[0], tangents[0], 0);
            if (wanted >= cost) return new Sample(points[points.length - 1], tangents[tangents.length - 1], length);
            int low = 0, high = costs.length - 1;
            while (high - low > 1) {
                int middle = (low + high) >>> 1;
                if (costs[middle] <= wanted) low = middle;
                else high = middle;
            }
            double fraction = (wanted - costs[low]) / Math.max(1e-8, costs[high] - costs[low]);
            return new Sample(
                    points[low].lerp(points[high], fraction),
                    tangents[low].lerp(tangents[high], fraction).normalize(),
                    lengths[low] + (lengths[high] - lengths[low]) * fraction);
        }
    }

    /** No lateral offset: even a one-block-wide launch channel contains all skiffs. */
    static Vec3d along(List<BlockPos> route, double distance) {
        double d = Math.clamp(distance, 0, route.size() - 1);
        int index = Math.min(route.size() - 1, (int) Math.floor(d));
        BlockPos a = route.get(index), b = route.get(Math.min(index + 1, route.size() - 1));
        double fraction = d - index;
        return new Vec3d(
                a.getX() + .5 + (b.getX() - a.getX()) * fraction,
                a.getY() + .91 + (b.getY() - a.getY()) * fraction,
                a.getZ() + .5 + (b.getZ() - a.getZ()) * fraction);
    }

    private static double clamp(double value) {
        return Math.clamp(value, 0, 1);
    }

    private static double smooth(double value) {
        return value * value * (3 - 2 * value);
    }
}
