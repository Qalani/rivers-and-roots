package dev.riversandroots.fishery;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/**
 * Who a walking Carrier's Hut Cogling must not walk through, and where a Cogling standing in the doorway can step
 * aside to. Everything here is a plain question about the world as it is this tick; the porters decide what to do.
 */
final class CarrierTraffic {
    /** A Cogling's own width, half of it, and the small margin two passing Coglings keep. */
    static final double HALF = .15, MARGIN = .02;

    private CarrierTraffic() {}

    /**
     * Something a porter walks round rather than through: any living thing with a body, so players, mobs and other
     * Coglings, but not spectators, riders, marker armour stands or the dead.
     */
    static boolean solid(Entity entity) {
        return entity instanceof LivingEntity living
                && living.isAlive()
                && !living.isSpectator()
                && !living.hasVehicle()
                && !(living instanceof ArmorStandEntity stand && stand.isMarker());
    }

    /**
     * The first body in the way of {@code mover} stepping to {@code next}. A move that starts already overlapping a
     * body is allowed as long as it does not close in on it, so two Coglings that ever end up overlapping can always
     * walk apart.
     */
    @Nullable
    static Entity obstacle(ServerWorld world, Entity mover, Vec3d next, @Nullable Predicate<Entity> ignore) {
        return obstacle(world, mover, next, ignore, MARGIN);
    }

    /**
     * The same, keeping {@code margin} less than a full body width from anyone: {@link #MARGIN} on the footpath,
     * and the planner's own {@link #CLEAR} when shuffling round someone into place, so a step the planner would walk
     * round is never taken straight.
     */
    @Nullable
    static Entity obstacle(
            ServerWorld world, Entity mover, Vec3d next, @Nullable Predicate<Entity> ignore, double margin) {
        Box now = mover.getBoundingBox().contract(margin, 0, margin);
        Box then = now.offset(next.subtract(mover.getPos()));
        Entity first = null;
        double nearest = Double.MAX_VALUE;
        for (Entity other : world.getOtherEntities(mover, then, CarrierTraffic::solid)) {
            if (ignore != null && ignore.test(other)) continue;
            Box body = other.getBoundingBox();
            if (!then.intersects(body)) continue;
            // Already overlapping: any move that does not push further in is a way out.
            if (now.intersects(body) && depth(then, body) <= depth(now, body) + 1e-6) continue;
            double distance = flat(mover.getPos(), other.getPos());
            if (distance < nearest) {
                nearest = distance;
                first = other;
            }
        }
        return first;
    }

    /** How far two boxes overlap across, along the flatter of the two ground axes; zero when apart. */
    static double depth(Box a, Box b) {
        double x = Math.min(a.maxX, b.maxX) - Math.max(a.minX, b.minX);
        double z = Math.min(a.maxZ, b.maxZ) - Math.max(a.minZ, b.minZ);
        return x > 0 && z > 0 ? Math.min(x, z) : 0;
    }

    static double flat(Vec3d a, Vec3d b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return dx * dx + dz * dz;
    }

    /** A Cogling-sized box standing at {@code spot}. */
    static Box body(Vec3d spot) {
        return new Box(spot.x - HALF, spot.y, spot.z - HALF, spot.x + HALF, spot.y + .58, spot.z + HALF);
    }

    /** True when nothing but {@code self} (and anything {@code ignore} accepts) stands on {@code spot}. */
    static boolean free(ServerWorld world, Entity self, Vec3d spot, @Nullable Predicate<Entity> ignore) {
        Box box = body(spot).contract(MARGIN, 0, MARGIN);
        for (Entity other : world.getOtherEntities(self, box, CarrierTraffic::solid))
            if (ignore == null || !ignore.test(other)) return false;
        return true;
    }

    /** The space a Cogling sweeps walking straight from {@code from} to {@code to}, with a little elbow room. */
    static Box corridor(Vec3d from, Vec3d to, double margin) {
        double reach = HALF + margin;
        return new Box(
                Math.min(from.x, to.x) - reach,
                Math.min(from.y, to.y),
                Math.min(from.z, to.z) - reach,
                Math.max(from.x, to.x) + reach,
                Math.max(from.y, to.y) + .58,
                Math.max(from.z, to.z) + reach);
    }

    /**
     * Places a Cogling standing in a doorway can step aside to: the open cells round the door at its own level that
     * the arriving Cogling is not walking through, two places to a cell. Diagonal cells count only when both cells
     * beside them are open too, so nobody cuts a corner through a wall. Nearest to the door first.
     */
    static List<Vec3d> asideSpots(
            ServerWorld world, BlockPos door, Direction facing, Collection<BlockPos> approach, Box corridor) {
        double floor = LandRoutes.floor(world, door);
        List<Vec3d> spots = new ArrayList<>();
        if (Double.isNaN(floor)) return spots;
        BlockPos hut = door.offset(facing.getOpposite());
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                BlockPos cell = door.add(dx, 0, dz);
                if (cell.equals(hut) || approach.contains(cell)) continue;
                double here = LandRoutes.floor(world, cell);
                if (Double.isNaN(here) || Math.abs(here - floor) > .5) continue;
                if (dx != 0
                        && dz != 0
                        && (Double.isNaN(LandRoutes.floor(world, door.add(dx, 0, 0)))
                                || Double.isNaN(LandRoutes.floor(world, door.add(0, 0, dz)))
                                || hut.equals(door.add(dx, 0, 0))
                                || hut.equals(door.add(0, 0, dz)))) continue;
                // Two places in the cell, side by side across the line from the door.
                double sx = -dz, sz = dx, length = Math.hypot(sx, sz);
                for (int side = -1; side <= 1; side += 2) {
                    Vec3d spot = new Vec3d(
                            cell.getX() + .5 + side * .2 * sx / length - dx * .12,
                            here,
                            cell.getZ() + .5 + side * .2 * sz / length - dz * .12);
                    if (!body(spot).intersects(corridor)) spots.add(spot);
                }
            }
        Vec3d centre = Vec3d.ofBottomCenter(door);
        spots.sort(Comparator.comparingDouble(spot -> flat(spot, centre)));
        // Pressed to the side of the doorstep itself, only when no neighbouring cell is open.
        Direction across = facing.rotateYClockwise();
        for (int side = -1; side <= 1; side += 2) {
            Vec3d spot = new Vec3d(
                    door.getX() + .5 + across.getOffsetX() * side * .35,
                    floor,
                    door.getZ() + .5 + across.getOffsetZ() * side * .35);
            if (!body(spot).intersects(corridor)) spots.add(spot);
        }
        return spots;
    }

    /** How far a Cogling's centre keeps from another body's centre, along either ground axis, to pass it. */
    static final double CLEAR = 2 * HALF - .01;

    /**
     * Ways round a body standing between {@code here} and {@code goal}. A Cogling's centre has to stay out of the
     * square of half-width {@link #CLEAR} round the body's centre, so the shortest ways round run via that square's
     * corners. Returns the first corner of each way that works, shortest walk first; empty when the straight line is
     * already clear, or when the goal itself is up against the body. Standing too close to start with, the way out
     * of the square comes first: straight back along whichever axis is quicker, then the other.
     */
    static List<Vec3d> around(Vec3d here, Vec3d goal, Vec3d body) {
        // A goal just inside the square, though clear of the body itself, narrows the square to fit it.
        double reach = Math.min(CLEAR, Math.max(Math.abs(goal.x - body.x), Math.abs(goal.z - body.z)) - .002);
        if (reach < 2 * HALF - MARGIN) return List.of();
        double inner = reach - 1e-3, c = reach + .01;
        double dx = here.x - body.x, dz = here.z - body.z;
        if (Math.abs(dx) < inner && Math.abs(dz) < inner) {
            Vec3d alongX = new Vec3d(body.x + (dx >= 0 ? c : -c), here.y, here.z);
            Vec3d alongZ = new Vec3d(here.x, here.y, body.z + (dz >= 0 ? c : -c));
            return Math.abs(dx) >= Math.abs(dz) ? List.of(alongX, alongZ) : List.of(alongZ, alongX);
        }
        if (!crosses(here, goal, body, inner)) return List.of();
        Vec3d[] corners = new Vec3d[4];
        int[][] signs = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
        for (int i = 0; i < 4; i++) corners[i] = new Vec3d(body.x + signs[i][0] * c, here.y, body.z + signs[i][1] * c);
        // Every way via one corner, or two neighbouring ones, whose legs all stay outside the square.
        List<Vec3d> firsts = new ArrayList<>();
        List<Double> lengths = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Vec3d first = corners[i];
            if (crosses(here, first, body, inner)) continue;
            if (!crosses(first, goal, body, inner)) {
                firsts.add(ahead(here, first, goal));
                lengths.add(flatLength(here, first) + flatLength(first, goal));
            }
            for (int step = -1; step <= 1; step += 2) {
                Vec3d second = corners[(i + step + 4) % 4];
                if (crosses(second, goal, body, inner)) continue;
                firsts.add(ahead(here, first, second));
                lengths.add(flatLength(here, first) + flatLength(first, second) + flatLength(second, goal));
            }
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < firsts.size(); i++) order.add(i);
        order.sort(Comparator.comparingDouble(lengths::get));
        List<Vec3d> ways = new ArrayList<>();
        for (int i : order) if (!ways.contains(firsts.get(i))) ways.add(firsts.get(i));
        return ways;
    }

    /** The next place to walk to: {@code corner}, or what follows it when already standing there. */
    private static Vec3d ahead(Vec3d here, Vec3d corner, Vec3d then) {
        return flat(here, corner) < 1e-4 ? new Vec3d(then.x, here.y, then.z) : corner;
    }

    /** True when the flat segment {@code a}-{@code b} passes through the open square of half-width {@code r}. */
    static boolean crosses(Vec3d a, Vec3d b, Vec3d centre, double r) {
        double x0 = a.x - centre.x, z0 = a.z - centre.z, dx = b.x - a.x, dz = b.z - a.z;
        double enter = 0, exit = 1;
        double[] p = {-dx, dx, -dz, dz}, q = {x0 + r, r - x0, z0 + r, r - z0};
        for (int i = 0; i < 4; i++) {
            if (Math.abs(p[i]) < 1e-12) {
                if (q[i] <= 0) return false;
                continue;
            }
            double t = q[i] / p[i];
            if (p[i] < 0) enter = Math.max(enter, t);
            else exit = Math.min(exit, t);
            if (enter >= exit) return false;
        }
        return exit - enter > 1e-9;
    }

    static double flatLength(Vec3d a, Vec3d b) {
        return Math.sqrt(flat(a, b));
    }

    /** True when a Cogling could stand at {@code spot}: no wall there and nobody else in the way. */
    static boolean roomFor(ServerWorld world, Entity self, Vec3d spot) {
        Box box = body(spot).contract(MARGIN, 0, MARGIN);
        return world.isSpaceEmpty(self, box)
                && world.getOtherEntities(self, box, CarrierTraffic::solid).isEmpty();
    }

    /** A sideways offset from the line of a step, positive to the walker's right, kept inside its cell. */
    static double clampLane(double lane) {
        return MathHelper.clamp(lane, -.32, .32);
    }
}
