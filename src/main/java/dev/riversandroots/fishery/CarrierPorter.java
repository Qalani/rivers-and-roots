package dev.riversandroots.fishery;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtLongArray;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import org.jetbrains.annotations.Nullable;

/**
 * One Porter Hut Cogling's round trip: out along the footpath with Send cargo, unload into the other hut's
 * storage, pick up Bring back cargo, walk home and unload. The Cogling holds the one real stack the whole way;
 * storage is debited only when the stack is in its arms and credited only by what actually fits. Nothing is ever
 * discarded: a Cogling that cannot unload waits, and players can take the stack from it at any time.
 */
public final class CarrierPorter {
    /** Blocks per tick: about one block a second, an unhurried Cogling's pace under a load. */
    static final double SPEED = .052, SETTLE = .045;

    static final int HANDLE_TICKS = 16, RETRY_TICKS = 20, REROUTE_TICKS = 60, BLOCKED_REPORT = 20, GIVE_UP_AT_B = 200;

    /**
     * Sideways place on a footpath: each slot's own lane, the wider lane a Cogling sidesteps into to pass someone,
     * and how fast it drifts between them (blocks a tick).
     */
    static final double LANE = .17, DODGE = .30, LANE_RATE = .02, DODGE_RATE = .045;

    /**
     * Patience, in ticks. A Cogling asks a player or mob to step aside after {@code ASK}, edges past another
     * Cogling it cannot get round after {@code SQUEEZE_COGLING}, and past a mob after {@code SQUEEZE_MOB}. It never
     * walks through a player: it waits, asks, and looks for another way.
     */
    static final int DODGE_TICKS = 50, ASK = 30, ASK_AGAIN = 240, SQUEEZE_COGLING = 160, SQUEEZE_MOB = 240;

    /** How near its resting spot a Cogling has to be before it asks anyone standing there to make room. */
    static final double DOORWAY = 1.6;

    /** How long a Cogling waits for someone standing on its resting spot before working from where it is. */
    static final int PATIENCE = 120;

    /** Waiting for another Cogling to pass is ordinary traffic; the hut only reports it once it lasts. */
    static final int COGLING_REPORT = 100;

    /** How close two Coglings stand for each gesture where they touch. */
    static double contactDistance(int type) {
        return switch (type) {
            case FisherySocialState.HUG -> .30;
            case FisherySocialState.HANDSHAKE -> .36;
            case FisherySocialState.PASS_LOAD -> .38;
            case FisherySocialState.HIGH_FIVE -> .40;
            default -> .50;
        };
    }

    /** What a Cogling standing in a doorway is doing to let someone through. */
    private static final class Yield {
        final UUID arriver;
        int response, variant, delay, ticks, approach, asideAt = -1;
        final int arriverVariant;

        @Nullable
        Vec3d spot;

        boolean responded, passed;

        Yield(UUID arriver, int response, int variant, int arriverVariant, @Nullable Vec3d spot, int delay) {
            this.arriver = arriver;
            this.response = response;
            this.variant = variant;
            this.arriverVariant = arriverVariant;
            this.spot = spot;
            this.delay = delay;
        }
    }

    enum Phase {
        /** On the doorstep, ready for the next trip. */
        HOME,
        /** Walking the footpath to the other hut. */
        OUT,
        /** At the other hut's door: unloading, then picking up anything to bring back. */
        AT_DESTINATION,
        /** Walking home along the same path, reversed. */
        BACK,
        /** At home: putting the carried stack into this hut's storage. */
        UNLOAD
    }

    private final BlockPos hut;
    private final UUID generation;
    private final int slot;
    private Phase phase = Phase.HOME;
    /** The cells of the current leg, start to finish; a re-route keeps the cells already walked. */
    private List<BlockPos> leg = List.of();

    private int index, ticks, blockedTicks;
    private double progress, fromFloor = Double.NaN, toFloor = Double.NaN;

    @Nullable
    private BlockPos target;

    @Nullable
    private UUID targetGeneration;

    private boolean recall, waitingForRoom;
    private String blocked = "";
    private int reportAfter = BLOCKED_REPORT;

    // Traffic: none of this is saved; after a reload a Cogling simply finds its way again.
    private double lane = Double.NaN, dodgeLane;
    private int dodgeTicks, waitTicks, settleWait, squeezeTicks, greetTicks;
    private boolean squeezeMobs, handedOver;

    @Nullable
    private UUID waitingFor;

    /** How much less than a body width a settling Cogling keeps from others: just what the planner keeps. */
    private static final double KEEP = 2 * CarrierTraffic.HALF - CarrierTraffic.CLEAR;

    /** A corner this Cogling is walking to on its way round someone, settling into place. */
    @Nullable
    private Vec3d waypoint;

    /** Who stopped this tick's step, if anyone; read and cleared straight after {@link #move}. */
    @Nullable
    private Entity stoppedBy;

    @Nullable
    private Yield yield;

    CarrierPorter(BlockPos hut, UUID generation, int slot) {
        this.hut = hut.toImmutable();
        this.generation = generation;
        this.slot = slot;
    }

    public BlockPos hut() {
        return hut;
    }

    public UUID generation() {
        return generation;
    }

    public int slot() {
        return slot;
    }

    /** The hut this Cogling is carrying to, or last carried to; null before its first trip. */
    @Nullable
    BlockPos target() {
        return target;
    }

    @Nullable
    UUID targetGeneration() {
        return targetGeneration;
    }

    public boolean atHome() {
        return phase == Phase.HOME;
    }

    public boolean waitingForRoom() {
        return waitingForRoom;
    }

    /** Why the Cogling cannot go on, once it has waited a moment; empty while walking or working. */
    public String blockedReason() {
        return blockedTicks >= reportAfter ? blocked : "";
    }

    Phase phase() {
        return phase;
    }

    /** On the footpath, between huts. */
    boolean walking() {
        return phase == Phase.OUT || phase == Phase.BACK;
    }

    /** The way this Cogling is walking, flat and of unit length; zero when it is not on a footpath. */
    Vec3d heading() {
        if (!walking() || leg.size() < 2 || index >= leg.size() - 1) return Vec3d.ZERO;
        BlockPos from = leg.get(index), to = leg.get(index + 1);
        return new Vec3d(to.getX() - from.getX(), 0, to.getZ() - from.getZ());
    }

    /** A one-line account of what this Cogling is doing, for test failures. */
    String debug() {
        return phase + " step " + index + "/" + leg.size() + " at " + String.format("%.2f", progress) + " lane "
                + String.format("%.2f", lane) + " dodge " + dodgeTicks + " wait " + waitTicks + " squeeze "
                + squeezeTicks + (yield == null ? "" : " yielding r" + yield.response + " spot " + yield.spot);
    }

    /** True while this Cogling is making room for {@code arriver}. */
    boolean yieldingTo(Entity arriver) {
        return yield != null && yield.arriver.equals(arriver.getUuid());
    }

    /** Standing on its doorstep with empty hands: someone who can be asked to step aside. */
    boolean standingBy() {
        return phase == Phase.HOME;
    }

    /** Sets out along a copy of the hut's footpath holding the stack already taken from storage. */
    void depart(FisheryDockhandEntity worker, List<BlockPos> path, BlockPos target, UUID generation, ItemStack cargo) {
        this.target = target.toImmutable();
        this.targetGeneration = generation;
        yield = null;
        startLeg(path);
        recall = false;
        waitingForRoom = false;
        worker.carry(cargo);
        worker.act(FisheryDockhandEntity.WALKING);
        phase = Phase.OUT;
    }

    /** Turns for home; returns false when the Cogling is already home or unloading there. */
    boolean recall() {
        if (phase == Phase.HOME || phase == Phase.UNLOAD || phase == Phase.BACK) return false;
        recall = true;
        if (phase == Phase.OUT) {
            // Walk back over the cells already passed, starting from the step in progress.
            int last = progress > 0 ? Math.min(index + 1, leg.size() - 1) : index;
            List<BlockPos> walked = new ArrayList<>(leg.subList(0, last + 1));
            double done = progress;
            startLeg(walked.reversed());
            if (done > 0 && leg.size() >= 2) progress = 1 - done;
            phase = Phase.BACK;
        }
        return true;
    }

    private void startLeg(List<BlockPos> cells) {
        leg = List.copyOf(cells);
        index = 0;
        progress = 0;
        fromFloor = toFloor = Double.NaN;
        blockedTicks = 0;
        blocked = "";
        ticks = 0;
        lane = Double.NaN;
        dodgeTicks = waitTicks = squeezeTicks = settleWait = 0;
        waitingFor = null;
        waypoint = null;
    }

    /** Called by the Cogling that took this one's load in a doorway: the leg ends where it stands. */
    void handedOver() {
        handedOver = true;
    }

    void tick(ServerWorld world, FisheryDockhandEntity worker, CarrierHutBlockEntity home) {
        if (greetTicks > 0) greetTicks--;
        if (squeezeTicks > 0) squeezeTicks--;
        switch (phase) {
            case HOME -> {
                waitingForRoom = false;
                blockedTicks = 0;
                // Restored or handed-back cargo always goes into storage before anything else.
                if (worker.hasCargo()) {
                    yield = null;
                    phase = Phase.UNLOAD;
                    ticks = 0;
                    return;
                }
                if (yield != null && tickYield(world, worker, home)) return;
                if (worker.socialState().holdsMovement()) {
                    worker.act(FisheryDockhandEntity.IDLE);
                    return;
                }
                if (settle(world, worker, home.homeSpot(slot))) {
                    worker.act(FisheryDockhandEntity.IDLE);
                    worker.turnTo(worker.getPos().add(Vec3d.of(home.facing().getVector())));
                    idleCompany(world, worker, home);
                }
            }
            case OUT, BACK -> {
                if (handedOver) {
                    // Its load went to a Cogling in the doorway: done here, wherever "here" is.
                    handedOver = false;
                    ticks = 0;
                    if (phase == Phase.OUT) {
                        endLegHere();
                        phase = Phase.AT_DESTINATION;
                    } else phase = Phase.UNLOAD;
                    return;
                }
                if (walk(world, worker, home)) {
                    ticks = 0;
                    blockedTicks = 0;
                    blocked = "";
                    if (phase == Phase.OUT) phase = Phase.AT_DESTINATION;
                    else phase = Phase.UNLOAD;
                }
            }
            case AT_DESTINATION -> {
                if (!worker.socialState().holdsMovement()) atDestination(world, worker, home);
            }
            case UNLOAD -> {
                if (!worker.socialState().holdsMovement()) unloadHome(world, worker, home);
            }
        }
    }

    /** Moves toward a resting spot, round anyone in the way; true once there. */
    private boolean settle(ServerWorld world, FisheryDockhandEntity worker, Vec3d spot) {
        Vec3d here = worker.getPos();
        double distance = here.distanceTo(spot);
        if (distance < .02) {
            settleWait = 0;
            waypoint = null;
            return true;
        }
        // Only a Cogling restored far from home (its saved path lost) jumps; otherwise it shuffles into place.
        if (distance > 2) {
            worker.stepTo(spot, spot);
            waypoint = null;
            return false;
        }
        if (waypoint != null && (here.squaredDistanceTo(waypoint) < 1e-3 || waypoint.squaredDistanceTo(spot) > 9))
            waypoint = null;
        Vec3d aim = waypoint != null ? waypoint : spot;
        Vec3d next = toward(here, aim, SETTLE);
        if (!open(world, worker, next)) {
            // Slide along a wall rather than stopping dead at a corner; after a while just shuffle on, as before.
            Vec3d alongX = new Vec3d(next.x, next.y, here.z), alongZ = new Vec3d(here.x, next.y, next.z);
            if (open(world, worker, alongX)) next = alongX;
            else if (open(world, worker, alongZ)) next = alongZ;
            else if (++settleWait < 40) {
                waypoint = null;
                return false;
            }
        }
        Entity in = CarrierTraffic.obstacle(world, worker, next, passable(), KEEP);
        if (in == null) {
            worker.stepTo(next, spot);
            waitingFor = null;
            settleWait = 0;
            return false;
        }
        // Someone between here and the spot: walk round them, by whichever corner has room. Someone on the spot
        // itself: wait for them, and if they are waiting on this Cogling in turn, step out of their way.
        boolean onSpot = CarrierTraffic.body(spot)
                .contract(CarrierTraffic.MARGIN, 0, CarrierTraffic.MARGIN)
                .intersects(in.getBoundingBox());
        if (!onSpot)
            for (Vec3d corner : CarrierTraffic.around(here, spot, in.getPos())) {
                if (!CarrierTraffic.roomFor(world, worker, corner)) continue;
                Vec3d step = toward(here, corner, SETTLE);
                if (open(world, worker, step)
                        && CarrierTraffic.obstacle(world, worker, step, passable(), KEEP) == null) {
                    waypoint = corner;
                    worker.stepTo(step, spot);
                    waitingFor = null;
                    return false;
                }
            }
        if (in instanceof FisheryDockhandEntity other && heldUp(other, worker)) {
            Vec3d away = new Vec3d(worker.getX() - other.getX(), 0, worker.getZ() - other.getZ());
            if (away.lengthSquared() > 1e-6) {
                away = away.normalize();
                for (Vec3d way : new Vec3d[] {away, new Vec3d(-away.z, 0, away.x), new Vec3d(away.z, 0, -away.x)}) {
                    Vec3d step = here.add(way.multiply(SETTLE));
                    if (open(world, worker, step)
                            && CarrierTraffic.obstacle(world, worker, step, passable(), KEEP) == null) {
                        worker.stepTo(step, spot);
                        waypoint = null;
                        return false;
                    }
                }
            }
        }
        waitingFor = in.getUuid();
        settleWait++;
        if (!onSpot && in instanceof FisheryDockhandEntity && settleWait > SQUEEZE_COGLING) squeezeTicks = 40;
        return false;
    }

    private static Vec3d toward(Vec3d here, Vec3d aim, double speed) {
        Vec3d delta = aim.subtract(here);
        double length = delta.length();
        return length <= speed ? aim : here.add(delta.multiply(speed / length));
    }

    /** True when {@code other} is a porter standing still because {@code worker} is in its way. */
    private static boolean heldUp(FisheryDockhandEntity other, FisheryDockhandEntity worker) {
        var porter = other.porter();
        return porter != null && worker.getUuid().equals(porter.waitingFor) && !other.walkingNow();
    }

    private static boolean open(ServerWorld world, FisheryDockhandEntity worker, Vec3d next) {
        return world.isSpaceEmpty(
                worker,
                worker.getBoundingBox().offset(next.subtract(worker.getPos())).contract(.02));
    }

    /** Who this Cogling may walk through just now: nobody, unless it has waited long enough to squeeze past. */
    @Nullable
    private Predicate<Entity> passable() {
        if (squeezeTicks <= 0) return null;
        return squeezeMobs
                ? entity -> !(entity instanceof PlayerEntity)
                : entity -> entity instanceof FisheryDockhandEntity;
    }

    /** This slot's own lane: three Coglings walking one path keep a little apart. */
    private double homeLane() {
        return (slot - 1) * LANE;
    }

    /**
     * Where the leg ends exactly: its own place on the doorstep coming home, the visitor's place at the far hut.
     * Null when this leg ends somewhere else, such as the start of a recalled walk.
     */
    @Nullable
    private Vec3d finalSpot(ServerWorld world, CarrierHutBlockEntity home) {
        if (leg.isEmpty()) return null;
        BlockPos last = leg.getLast();
        if (phase == Phase.BACK) return last.equals(home.door()) ? home.homeSpot(slot) : null;
        var other = target == null ? null : CarrierHutBlockEntity.loaded(world, target);
        return other != null && last.equals(other.door()) ? other.visitorSpot() : null;
    }

    @Nullable
    private CarrierHutBlockEntity doorHut(ServerWorld world, CarrierHutBlockEntity home) {
        if (phase == Phase.BACK) return home;
        return target == null ? null : CarrierHutBlockEntity.loaded(world, target);
    }

    /** One tick along the leg; true on arrival at its last cell. */
    private boolean walk(ServerWorld world, FisheryDockhandEntity worker, CarrierHutBlockEntity home) {
        if (leg.size() < 2 || index >= leg.size() - 1) return true;
        BlockPos from = leg.get(index), to = leg.get(index + 1);
        if (Double.isNaN(fromFloor) || Double.isNaN(toFloor)) {
            fromFloor = LandRoutes.floor(world, from);
            toFloor = LandRoutes.floor(world, to);
            if (!LandRoutes.step(fromFloor, toFloor)) {
                String problem = LandRoutes.problem(world, to);
                if (problem == null) problem = LandRoutes.problem(world, from);
                fromFloor = toFloor = Double.NaN;
                block(world, worker, problem == null ? "the next step is too steep" : problem);
                return false;
            }
        }
        // Stopped for a hug, a squabble or to ask for room: the walk waits for the gesture.
        if (worker.socialState().holdsMovement()) return false;
        greetPassers(world, worker);
        boolean last = index == leg.size() - 2;
        Vec3d end = last ? finalSpot(world, home) : null;
        if (index >= leg.size() - 3) {
            Vec3d spot = finalSpot(world, home);
            var hut = doorHut(world, home);
            if (spot != null && hut != null && doorway(world, worker, spot, hut)) return false;
        }
        if (Double.isNaN(lane)) lane = homeLane();
        if (end != null && progress < .4 && squeezeTicks <= 0) {
            var holder = holder(world, worker, end, doorHut(world, home));
            if (holder != null) {
                queue(world, worker, holder, from, to, end);
                return false;
            }
        }
        if (dodgeTicks > 0) dodgeTicks--;
        double nextLane =
                approach(lane, dodgeTicks > 0 ? dodgeLane : homeLane(), dodgeTicks > 0 ? DODGE_RATE : LANE_RATE);
        Vec3d here = worker.getPos();
        // Joining the path from the doorstep, a re-route or a corner: walk to the line before following it.
        Vec3d expected = point(from, to, fromFloor, toFloor, progress, lane, end);
        if (here.squaredDistanceTo(expected) > SPEED * SPEED * 2.25) {
            Vec3d delta = expected.subtract(here);
            move(world, worker, here.add(delta.multiply(Math.min(1, SPEED / delta.length()))), expected, from, to);
            return false;
        }
        Vec3d point = point(from, to, fromFloor, toFloor, Math.min(1, progress + SPEED), nextLane, end);
        Vec3d look = end != null && progress > .5
                ? end.add(end.subtract(here).multiply(4))
                : point.add(to.getX() - from.getX(), 0, to.getZ() - from.getZ());
        if (!move(world, worker, point, look, from, to)) {
            Entity stopped = stoppedBy;
            stoppedBy = null;
            Vec3d spot = index >= leg.size() - 3 ? finalSpot(world, home) : null;
            if (spot != null
                    && stopped instanceof FisheryDockhandEntity other
                    && !other.walkingNow()
                    && !(other.porter() != null && other.porter().walking())
                    && here.squaredDistanceTo(spot) < 2.25
                    && !CarrierTraffic.body(spot)
                            .contract(CarrierTraffic.MARGIN, 0, CarrierTraffic.MARGIN)
                            .intersects(other.getBoundingBox())) {
                // A Cogling standing between here and the resting spot: the path is done, walk round them to it.
                index = leg.size() - 1;
                progress = 0;
                fromFloor = toFloor = Double.NaN;
                waitTicks = 0;
                return true;
            }
            // Blocked ahead: edge sideways into the passing lane while waiting.
            if (dodgeTicks > 0 && Math.abs(dodgeLane - lane) > 1e-3) {
                double side = approach(lane, dodgeLane, DODGE_RATE);
                Vec3d step = point(from, to, fromFloor, toFloor, progress, side, end);
                if (open(world, worker, step) && CarrierTraffic.obstacle(world, worker, step, passable()) == null) {
                    worker.stepTo(step, look);
                    lane = side;
                }
            }
            return false;
        }
        lane = nextLane;
        progress += SPEED;
        if (progress >= 1) {
            progress = 0;
            index++;
            fromFloor = toFloor = Double.NaN;
        }
        return index >= leg.size() - 1;
    }

    /**
     * Another Cogling standing on the spot this leg ends at, such as a hut-mate still handing goods in at the same
     * door. Coglings of that hut waiting on its doorstep are not counted: they are asked to make room instead.
     */
    @Nullable
    private static FisheryDockhandEntity holder(
            ServerWorld world, FisheryDockhandEntity worker, Vec3d end, @Nullable CarrierHutBlockEntity hut) {
        Box spot = CarrierTraffic.body(end).contract(CarrierTraffic.MARGIN, 0, CarrierTraffic.MARGIN);
        for (var other : world.getEntitiesByClass(FisheryDockhandEntity.class, spot, other -> other != worker))
            if (other.isAlive() && (hut == null || !yieldable(other, hut))) return other;
        return null;
    }

    /** Waits a step short of an occupied resting spot, keeping right so whoever is there can walk out past. */
    private void queue(
            ServerWorld world,
            FisheryDockhandEntity worker,
            FisheryDockhandEntity holder,
            BlockPos from,
            BlockPos to,
            Vec3d end) {
        double side = approach(lane, DODGE, DODGE_RATE);
        Vec3d step = point(from, to, fromFloor, toFloor, progress, side, end);
        if (Math.abs(side - lane) > 1e-4
                && open(world, worker, step)
                && CarrierTraffic.obstacle(world, worker, step, null) == null) {
            worker.stepTo(step, end);
            lane = side;
        } else worker.turnTo(end);
        dodgeTicks = 0;
        waitTicks = 0;
        worker.act(phase == Phase.OUT ? FisheryDockhandEntity.WALKING : FisheryDockhandEntity.RETURNING);
        blocked = "waiting for " + holder.getCrewNickname() + " to finish at the door";
        reportAfter = COGLING_REPORT;
        blockedTicks++;
    }

    private static double approach(double value, double target, double rate) {
        return value + MathHelper.clamp(target - value, -rate, rate);
    }

    private boolean move(
            ServerWorld world, FisheryDockhandEntity worker, Vec3d next, Vec3d look, BlockPos from, BlockPos to) {
        stoppedBy = null;
        var box = worker.getBoundingBox().offset(next.subtract(worker.getPos()));
        if (!world.isSpaceEmpty(worker, box.contract(.02))) {
            block(world, worker, "something is in the way");
            return false;
        }
        Entity in = CarrierTraffic.obstacle(world, worker, next, passable());
        if (in != null) {
            stoppedBy = in;
            obstructed(world, worker, in, from, to);
            return false;
        }
        worker.stepTo(next, look);
        blockedTicks = 0;
        blocked = "";
        waitTicks = 0;
        waitingFor = null;
        return true;
    }

    /**
     * Someone is in the way. Sidestep to pass them (both keep right when two Coglings meet head on), wait, ask a
     * player or mob to move, look for another way round, and only as a last resort squeeze past: never a player.
     */
    private void obstructed(ServerWorld world, FisheryDockhandEntity worker, Entity in, BlockPos from, BlockPos to) {
        if (waitingFor == null || !waitingFor.equals(in.getUuid())) {
            waitingFor = in.getUuid();
            waitTicks = 0;
        }
        waitTicks++;
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        Vec3d rel = in.getPos().subtract(worker.getPos());
        boolean cogling = in instanceof FisheryDockhandEntity;
        boolean headOn = in instanceof FisheryDockhandEntity other
                && other.porter() != null
                && other.porter().heading().dotProduct(new Vec3d(dx, 0, dz)) < -.5;
        if (in instanceof FisheryDockhandEntity other
                && other.porter() != null
                && other.porter().heading().dotProduct(new Vec3d(dx, 0, dz)) > .5
                && other.walkingNow()) {
            // Walking the same way and on the move: fall in behind rather than dodge about or push past.
            worker.act(phase == Phase.OUT ? FisheryDockhandEntity.WALKING : FisheryDockhandEntity.RETURNING);
            waitTicks = 0;
            dodgeTicks = 0;
            return;
        }
        if (dodgeTicks == 0) {
            double across = -dz * rel.x + dx * rel.z;
            dodgeLane = headOn || Math.abs(across) < .05 ? DODGE : across > 0 ? -DODGE : DODGE;
            dodgeTicks = DODGE_TICKS;
        }
        worker.act(phase == Phase.OUT ? FisheryDockhandEntity.WALKING : FisheryDockhandEntity.RETURNING);
        String who = in instanceof PlayerEntity player
                ? player.getName().getString() + " to step aside"
                : cogling
                        ? ((FisheryDockhandEntity) in).getCrewNickname() + " to pass"
                        : "a " + in.getName().getString() + " to move";
        blocked = "waiting for " + who;
        reportAfter = cogling ? COGLING_REPORT : BLOCKED_REPORT;
        blockedTicks++;
        if (!cogling
                && (waitTicks == ASK || waitTicks % ASK_AGAIN == 0)
                && worker.socialState().remaining() == 0)
            worker.socialState()
                    .startAlone(FisherySocialState.MAKE_WAY, makeWayVariant(worker, worker.getRandom()), in, 200);
        if (waitTicks % REROUTE_TICKS == 0) {
            // Round the cells the obstacle stands in, whatever its size.
            Set<BlockPos> avoid = new HashSet<>();
            var body = in.getBoundingBox();
            for (int x = MathHelper.floor(body.minX); x <= MathHelper.floor(body.maxX); x++)
                for (int z = MathHelper.floor(body.minZ); z <= MathHelper.floor(body.maxZ); z++)
                    avoid.add(new BlockPos(x, in.getBlockY(), z));
            reroute(world, avoid);
        }
        if (cogling && waitTicks > SQUEEZE_COGLING) {
            squeezeTicks = 40;
            squeezeMobs = false;
        } else if (!cogling && !(in instanceof PlayerEntity) && waitTicks > SQUEEZE_MOB) {
            squeezeTicks = 40;
            squeezeMobs = true;
        }
    }

    /** Looks for another way to the end of this leg, round the given cells; keeps it if it is not much longer. */
    private void reroute(ServerWorld world, Set<BlockPos> avoid) {
        if (leg.size() < 2 || index >= leg.size() - 1) return;
        BlockPos at = leg.get(index), end = leg.getLast();
        var search = new LandRouteSearch(at, end, CarrierHutBlockEntity.MAX_STEPS, 3_000).avoiding(avoid);
        while (!search.done()) if (search.step(world, 4096) == 0) break;
        var found = search.result();
        int remaining = leg.size() - index;
        if (found.size() < 2 || found.size() > remaining + 10 || found.equals(leg.subList(index, leg.size()))) return;
        List<BlockPos> next = new ArrayList<>(leg.subList(0, index));
        next.addAll(found);
        leg = List.copyOf(next);
        progress = 0;
        fromFloor = toFloor = Double.NaN;
        dodgeTicks = 0;
    }

    /** Ends the leg on the cell this Cogling is on, as if that were the far door. */
    private void endLegHere() {
        int keep = Math.min(leg.size() - 1, progress > .5 ? index + 1 : index);
        leg = List.copyOf(leg.subList(0, keep + 1));
        index = keep;
        progress = 0;
        fromFloor = toFloor = Double.NaN;
    }

    // ---- Doorways --------------------------------------------------------------------------------------------

    private static boolean yieldable(FisheryDockhandEntity other, CarrierHutBlockEntity hut) {
        var porter = other.porter();
        return other.isAlive()
                && porter != null
                && porter.standingBy()
                && !other.hasCargo()
                && porter.hut().equals(hut.getPos());
    }

    /**
     * Nearing the door: anyone standing in the way to it is asked, once, to make room. The arriving Cogling then
     * waits a step short until they have, rather than walking into the crowd. True while it waits.
     */
    private boolean doorway(ServerWorld world, FisheryDockhandEntity worker, Vec3d spot, CarrierHutBlockEntity hut) {
        if (worker.getPos().squaredDistanceTo(spot) > DOORWAY * DOORWAY) return false;
        Box corridor = CarrierTraffic.corridor(worker.getPos(), spot, .06);
        var standing = world.getEntitiesByClass(
                FisheryDockhandEntity.class, corridor, other -> other != worker && yieldable(other, hut));
        if (standing.isEmpty()) return false;
        var ask = standing.stream()
                .filter(other -> !other.porter().yieldingTo(worker))
                .toList();
        if (!ask.isEmpty()) requestWay(world, worker, ask, spot, corridor, hut);
        double nearest = Double.MAX_VALUE;
        for (var other : standing)
            nearest = Math.min(nearest, Math.sqrt(CarrierTraffic.flat(worker.getPos(), other.getPos())));
        if (nearest > .8) return false;
        waitTicks++;
        boolean stuck = standing.stream().allMatch(other -> {
            var y = other.porter().yield;
            return y != null && y.arriver.equals(worker.getUuid()) && y.responded && y.spot == null;
        });
        // Nobody asked has anywhere to go: stop waiting and walk round them to the spot.
        if (stuck && waitTicks > 30) return false;
        worker.act(phase == Phase.OUT ? FisheryDockhandEntity.WALKING : FisheryDockhandEntity.RETURNING);
        if (waitTicks > 300) {
            // They could not get out of the way: edge in beside them.
            squeezeTicks = 40;
            squeezeMobs = false;
            return false;
        }
        worker.turnTo(spot);
        return true;
    }

    private void requestWay(
            ServerWorld world,
            FisheryDockhandEntity worker,
            List<FisheryDockhandEntity> ask,
            Vec3d spot,
            Box corridor,
            CarrierHutBlockEntity hut) {
        Random random = worker.getRandom();
        List<FisheryDockhandEntity> blockers = new ArrayList<>(ask);
        blockers.sort(Comparator.comparingDouble(other -> CarrierTraffic.flat(worker.getPos(), other.getPos())));
        Set<BlockPos> approach = new HashSet<>(leg.subList(Math.max(0, leg.size() - 4), leg.size()));
        List<Vec3d> spots =
                new ArrayList<>(CarrierTraffic.asideSpots(world, hut.door(), hut.facing(), approach, corridor));
        spots.removeIf(place -> !CarrierTraffic.free(world, worker, place, blockers::contains));
        for (var other : world.getEntitiesByClass(
                FisheryDockhandEntity.class,
                worker.getBoundingBox().expand(4),
                other -> other.porter() != null && other.porter().yield != null && other.porter().yield.spot != null))
            spots.removeIf(place -> CarrierTraffic.flat(place, other.porter().yield.spot) < .09);
        boolean first = world.getEntitiesByClass(
                        FisheryDockhandEntity.class,
                        worker.getBoundingBox().expand(3),
                        other -> other.porter() != null && other.porter().yieldingTo(worker))
                .isEmpty();
        int request = makeWayVariant(worker, random);
        for (int i = 0; i < blockers.size(); i++) {
            var other = blockers.get(i);
            Vec3d place = null;
            double best = Double.MAX_VALUE;
            for (Vec3d candidate : spots) {
                double distance = CarrierTraffic.flat(candidate, other.getPos());
                if (distance < best) {
                    best = distance;
                    place = candidate;
                }
            }
            if (place != null) spots.remove(place);
            int response = first && i == 0 ? respond(world, worker, other, hut, random) : FisherySocialState.STEP_ASIDE;
            if (response == FisherySocialState.STEP_ASIDE && random.nextInt(8) == 0)
                response = FisherySocialState.CHEER;
            int variant =
                    response == FisherySocialState.STEP_ASIDE ? stepAsideVariant(other, random) : random.nextInt(4);
            if (response == FisherySocialState.HAND_GAME) variant &= 1;
            other.porter().yield =
                    new Yield(worker.getUuid(), response, variant, request, place, 14 + i * 7 + random.nextInt(6));
        }
        if (first && worker.socialState().remaining() == 0)
            worker.socialState().startAlone(FisherySocialState.MAKE_WAY, request, blockers.getFirst(), 200);
    }

    /** GameTests pin the doorway answer here to check each one; -1 lets the Coglings choose. */
    static int forcedResponse = -1;

    /** How the first Cogling asked answers: mostly it just steps aside, but not always quietly. */
    private static int respond(
            ServerWorld world,
            FisheryDockhandEntity arriver,
            FisheryDockhandEntity other,
            CarrierHutBlockEntity hut,
            Random random) {
        boolean hands = !arriver.hasCargo()
                || CarrierPose.of(arriver.carriedStack(), arriver.getCrewPersonality(), arriver.getUuid())
                        .handFree();
        boolean pass = arriver.hasCargo() && canTake(hut, arriver);
        if (forcedResponse >= 0)
            return forcedResponse != FisherySocialState.PASS_LOAD || pass
                    ? forcedResponse
                    : FisherySocialState.STEP_ASIDE;
        return pickResponse(random, arriver.getCrewPersonality(), other.getCrewPersonality(), hands, pass);
    }

    static final int[] RESPONSES = {
        FisherySocialState.STEP_ASIDE,
        FisherySocialState.SQUABBLE,
        FisherySocialState.HUG,
        FisherySocialState.HIGH_FIVE,
        FisherySocialState.HANDSHAKE,
        FisherySocialState.PASS_LOAD
    };

    /**
     * Relative chances of each answer, in {@link #RESPONSES} order. Grumblers squabble, shy Coglings and
     * storytellers hug, show-offs high-five; a high five or handshake needs a free hand, and a load is only taken
     * where it was going anyway.
     */
    static int[] responseWeights(
            FisheryCrewPersonality mine, FisheryCrewPersonality theirs, boolean hands, boolean pass) {
        boolean grumpy = mine == FisheryCrewPersonality.GRUMBLER || theirs == FisheryCrewPersonality.GRUMBLER;
        return new int[] {
            34,
            grumpy ? 26 : 9,
            theirs == FisheryCrewPersonality.SHY || theirs == FisheryCrewPersonality.STORYTELLER ? 16 : 10,
            hands ? (theirs == FisheryCrewPersonality.SHOW_OFF ? 18 : 12) : 0,
            hands ? 11 : 0,
            pass ? 18 : 0
        };
    }

    static int pickResponse(
            Random random, FisheryCrewPersonality mine, FisheryCrewPersonality theirs, boolean hands, boolean pass) {
        int[] weights = responseWeights(mine, theirs, hands, pass);
        int total = 0;
        for (int weight : weights) total += weight;
        int roll = random.nextInt(total);
        for (int i = 0; i < RESPONSES.length; i++) {
            roll -= weights[i];
            if (roll < 0) return RESPONSES[i];
        }
        return FisherySocialState.STEP_ASIDE;
    }

    /** A hut Cogling may take a load off an arriving one only to put it exactly where it was going anyway. */
    private static boolean canTake(CarrierHutBlockEntity hut, FisheryDockhandEntity arriver) {
        var porter = arriver.porter();
        if (porter == null) return false;
        if (porter.phase == Phase.BACK) return porter.hut.equals(hut.getPos());
        if (porter.phase != Phase.OUT || !hut.getPos().equals(porter.target)) return false;
        var storage = hut.storage();
        ItemStack load = arriver.carriedStack();
        return storage != null && CarrierStorage.room(storage, load, load.getCount()) >= load.getCount();
    }

    static int makeWayVariant(FisheryDockhandEntity worker, Random random) {
        if (random.nextInt(5) < 2) return random.nextInt(4);
        return switch (worker.getCrewPersonality()) {
            case GRUMBLER -> 0;
            case STORYTELLER -> 1;
            case SHY -> 2;
            case SHOW_OFF -> 3;
        };
    }

    static int stepAsideVariant(FisheryDockhandEntity worker, Random random) {
        if (random.nextInt(5) < 2) return random.nextInt(4);
        return switch (worker.getCrewPersonality()) {
            case SHY -> 0;
            case STORYTELLER -> 1;
            case GRUMBLER -> 2;
            case SHOW_OFF -> 3;
        };
    }

    /** One tick of making room; false once it is over and the Cogling may go home. */
    private boolean tickYield(ServerWorld world, FisheryDockhandEntity worker, CarrierHutBlockEntity home) {
        Yield y = yield;
        y.ticks++;
        if (!(world.getEntity(y.arriver) instanceof FisheryDockhandEntity arriver)
                || !arriver.isAlive()
                || worker.squaredDistanceTo(arriver) > 36
                || y.ticks > 900) {
            yield = null;
            return false;
        }
        var social = worker.socialState();
        boolean pair = FisherySocialState.contact(y.response) || y.response == FisherySocialState.SQUABBLE;
        if (!y.responded) {
            worker.act(FisheryDockhandEntity.IDLE);
            worker.turnTo(arriver.getPos());
            if (y.ticks < y.delay) return true;
            if (y.response == FisherySocialState.PASS_LOAD && !arriver.hasCargo())
                y.response = FisherySocialState.HANDSHAKE;
            if (!pair) {
                social.startAlone(y.response, y.variant, arriver, 300);
                y.responded = true;
                return true;
            }
            double want = contactDistance(y.response),
                    gap = Math.sqrt(CarrierTraffic.flat(worker.getPos(), arriver.getPos()));
            if (gap > want + .04 && y.approach < 40) {
                // Steps up to meet the newcomer for a hug, a handshake or a proper argument.
                y.approach++;
                Vec3d toward = new Vec3d(arriver.getX() - worker.getX(), 0, arriver.getZ() - worker.getZ()).normalize();
                Vec3d next = worker.getPos().add(toward.multiply(Math.min(SPEED, gap - want)));
                if (open(world, worker, next) && CarrierTraffic.obstacle(world, worker, next, null) == null)
                    worker.stepTo(next, arriver.getPos());
                return true;
            }
            if (arriver.socialState().type() == FisherySocialState.MAKE_WAY
                    && arriver.socialState().remaining() > 0
                    && y.approach++ < 90) return true;
            boolean hugger = y.response == FisherySocialState.HUG;
            FisheryDockhandEntity first = hugger ? worker : arriver, second = hugger ? arriver : worker;
            int a = hugger ? y.variant : y.arriverVariant, b = hugger ? y.arriverVariant : y.variant;
            FisherySocialState.force(first, second, y.response, a, b, 300);
            y.responded = true;
            return true;
        }
        if (social.holdsMovement()) {
            worker.act(FisheryDockhandEntity.IDLE);
            if (y.response == FisherySocialState.PASS_LOAD
                    && social.type() == FisherySocialState.PASS_LOAD
                    && social.age() >= FisherySocialState.PASS_CONTACT_TICK
                    && !y.passed) {
                y.passed = true;
                if (arriver.hasCargo() && !worker.hasCargo() && arriver.porter() != null) {
                    // The real stack changes hands here, all at once: nothing is copied and nothing is lost.
                    ItemStack load = arriver.carriedStack();
                    arriver.carry(ItemStack.EMPTY);
                    worker.carry(load);
                    arriver.porter().handedOver();
                    worker.audio().delivered(load.getCount());
                }
            }
            return true;
        }
        if (y.passed || worker.hasCargo()) {
            yield = null;
            return false;
        }
        if (y.response == FisherySocialState.SQUABBLE && y.asideAt < 0 && social.remaining() == 0 && y.approach >= 0) {
            // Loses the argument and shuffles off muttering.
            social.startAlone(FisherySocialState.STEP_ASIDE, 2, arriver, 300);
            y.approach = -1;
        }
        if (y.spot != null && y.asideAt < 0) {
            if (!settle(world, worker, y.spot)) {
                // Somebody else got there first: stay put rather than stand waiting for them.
                if (settleWait > 40 && !CarrierTraffic.free(world, worker, y.spot, null)) y.spot = null;
                return true;
            }
            y.asideAt = y.ticks;
        }
        if (y.asideAt < 0) y.asideAt = y.ticks;
        worker.act(FisheryDockhandEntity.IDLE);
        if (social.remaining() == 0) worker.turnTo(arriver.getPos());
        // Home again once the newcomer is through and its place on the step is free.
        Vec3d mine = home.homeSpot(slot);
        boolean through = !CarrierTraffic.corridor(worker.getPos(), mine, .02).intersects(arriver.getBoundingBox())
                && !(arriver.porter() != null && arriver.porter().walking() && arriver.squaredDistanceTo(mine) < 2.25);
        if (y.ticks - y.asideAt > 20 && through && CarrierTraffic.free(world, worker, mine, null)) {
            yield = null;
            return false;
        }
        return true;
    }

    // ---- Company on the way and at home ---------------------------------------------------------------------

    /** Two Coglings meeting head on greet each other in passing, or now and then stop for something more. */
    private void greetPassers(ServerWorld world, FisheryDockhandEntity worker) {
        if (greetTicks > 0 || (worker.age & 3) != 0 || !worker.socialState().ready()) return;
        Vec3d mine = heading();
        if (mine.lengthSquared() < .5) return;
        for (var other : world.getEntitiesByClass(
                FisheryDockhandEntity.class,
                worker.getBoundingBox().expand(1.4, .6, 1.4),
                other -> other != worker
                        && other.isAlive()
                        && other.porter() != null
                        && other.porter().walking())) {
            Vec3d theirs = other.porter().heading(), rel = other.getPos().subtract(worker.getPos());
            if (mine.dotProduct(theirs) > -.5 || mine.dotProduct(rel) <= 0 || worker.getId() > other.getId()) continue;
            if (!other.socialState().ready()) continue;
            Random random = worker.getRandom();
            greetTicks = other.porter().greetTicks = 400;
            double gap = Math.sqrt(CarrierTraffic.flat(worker.getPos(), other.getPos()));
            boolean hands = handFree(worker) && handFree(other);
            int type;
            if (random.nextInt(10) < 6 || gap > .9) {
                int[] passing = {FisherySocialState.WAVE, FisherySocialState.NOD, FisherySocialState.HAT_TIP};
                type = passing[random.nextInt(passing.length)];
            } else {
                List<Integer> stops = new ArrayList<>(List.of(FisherySocialState.CHAT, FisherySocialState.BANTER));
                if (hands && gap < .75) {
                    stops.add(FisherySocialState.HIGH_FIVE);
                    stops.add(FisherySocialState.HANDSHAKE);
                }
                if (!worker.hasCargo() && !other.hasCargo() && gap < .75) stops.add(FisherySocialState.HUG);
                type = stops.get(random.nextInt(stops.size()));
            }
            FisherySocialState.startPair(
                    worker, other, type, random.nextInt(4), random.nextInt(4), 500 + random.nextInt(400));
            return;
        }
    }

    private static boolean handFree(FisheryDockhandEntity worker) {
        return !worker.hasCargo()
                || CarrierPose.of(worker.carriedStack(), worker.getCrewPersonality(), worker.getUuid())
                        .handFree();
    }

    /**
     * Standing about at home: now and then a wave to a player passing by, or a game, a chat, a high five or a
     * squabble with a hut-mate on the step beside it.
     */
    private void idleCompany(ServerWorld world, FisheryDockhandEntity worker, CarrierHutBlockEntity home) {
        if (!worker.socialState().ready()
                || !dev.riversandroots.performance.AiWorkBudget.isDecisionTick(world, worker.getUuid(), 100)) return;
        Random random = worker.getRandom();
        var personality = worker.getCrewPersonality();
        if (!personality.noticesSomeone(random, true)) return;
        PlayerEntity player =
                world.getClosestPlayer(worker.getX(), worker.getY(), worker.getZ(), 6, entity -> !entity.isSpectator());
        if (player != null && random.nextInt(3) != 0) {
            int[] hello = {
                FisherySocialState.WAVE, FisherySocialState.HAT_TIP, FisherySocialState.NOD, FisherySocialState.CHEER
            };
            int type = personality == FisheryCrewPersonality.SHY
                    ? FisherySocialState.NOD
                    : personality == FisheryCrewPersonality.SHOW_OFF && random.nextBoolean()
                            ? FisherySocialState.CHEER
                            : hello[random.nextInt(hello.length)];
            worker.socialState().startAlone(type, random.nextInt(4), player, personality.socialCooldown(random));
            return;
        }
        List<FisheryDockhandEntity> mates = new ArrayList<>();
        for (var mate : home.loadedPorters(world))
            if (mate != worker
                    && mate.porter().phase == Phase.HOME
                    && mate.porter().yield == null
                    && !mate.hasCargo()
                    && mate.socialState().ready()
                    && worker.squaredDistanceTo(mate) < 1.5) mates.add(mate);
        if (mates.isEmpty()) return;
        var mate = mates.get(random.nextInt(mates.size()));
        int[] types = {
            FisherySocialState.CHAT,
            FisherySocialState.BANTER,
            FisherySocialState.HAND_GAME,
            FisherySocialState.HIGH_FIVE,
            FisherySocialState.HUG,
            FisherySocialState.SQUABBLE
        };
        boolean grumpy = personality == FisheryCrewPersonality.GRUMBLER;
        int[] weights = {
            personality == FisheryCrewPersonality.STORYTELLER ? 30 : 16,
            grumpy ? 20 : 8,
            18,
            personality == FisheryCrewPersonality.SHOW_OFF ? 16 : 9,
            personality == FisheryCrewPersonality.SHY ? 10 : 5,
            grumpy ? 10 : 2
        };
        int total = 0, roll;
        for (int weight : weights) total += weight;
        roll = random.nextInt(total);
        int type = FisherySocialState.CHAT;
        for (int i = 0; i < types.length; i++) {
            roll -= weights[i];
            if (roll < 0) {
                type = types[i];
                break;
            }
        }
        int a = random.nextInt(4), b = random.nextInt(4);
        if (type == FisherySocialState.HAND_GAME) {
            // Bit one is "I won": at most one of them can have it; neither means a draw.
            int outcome = random.nextInt(3);
            a = (a & 1) | (outcome == 0 ? 2 : 0);
            b = (b & 1) | (outcome == 1 ? 2 : 0);
        }
        FisherySocialState.startPair(worker, mate, type, a, b, personality.socialCooldown(random) + 200);
    }

    /**
     * Waits where it stands. Now and then it looks for another way to the end of this leg from the cell it is on,
     * keeping the cells already walked so a later recall still leads home.
     */
    private void block(ServerWorld world, FisheryDockhandEntity worker, String reason) {
        blocked = reason;
        reportAfter = BLOCKED_REPORT;
        // A wall beside the path ends any sidestep: back to the middle of the way.
        if (!Double.isNaN(lane) && Math.abs(lane - homeLane()) > .02) {
            lane = approach(lane, homeLane(), DODGE_RATE);
            dodgeTicks = 0;
        }
        worker.act(phase == Phase.OUT ? FisheryDockhandEntity.WALKING : FisheryDockhandEntity.RETURNING);
        if (++blockedTicks % REROUTE_TICKS != 0 || leg.size() < 2) return;
        BlockPos at = leg.get(index), end = leg.getLast();
        var search = new LandRouteSearch(at, end, CarrierHutBlockEntity.MAX_STEPS, 3_000);
        while (!search.done()) if (search.step(world, 4096) == 0) break;
        if (search.result().size() < 2 || search.result().equals(leg.subList(index, leg.size()))) return;
        List<BlockPos> next = new ArrayList<>(leg.subList(0, index));
        next.addAll(search.result());
        leg = List.copyOf(next);
        progress = 0;
        fromFloor = toFloor = Double.NaN;
    }

    /**
     * Where a Cogling walking this step is: cell centre to cell centre, a little to one side. A step up is climbed
     * before its body reaches the higher cell and a step down is taken after it has left the higher one, so the
     * body never clips the edge; a small hop shows the effort.
     */
    static Vec3d point(BlockPos from, BlockPos to, double a, double b, double t, int slot) {
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double lateral = (slot - 1) * LANE;
        return new Vec3d(
                from.getX() + .5 + dx * t - dz * lateral, height(a, b, t), from.getZ() + .5 + dz * t + dx * lateral);
    }

    /** Ground height across one step; level steps stay level. */
    static double height(double a, double b, double t) {
        if (Math.abs(b - a) < .01) return a;
        double window = .32, lift = b > a ? t / window : (t - (1 - window)) / window;
        lift = MathHelper.clamp(lift, 0, 1);
        double eased = lift * lift * (3 - 2 * lift);
        double hop = Math.abs(b - a) > .2 ? .12 * Math.sin(Math.PI * lift) : 0;
        return a + (b - a) * eased + hop;
    }

    /**
     * The same, at any sideways lane; on a leg's last step towards an exact resting spot, the walk bends from the
     * step's start straight to that spot.
     */
    static Vec3d point(BlockPos from, BlockPos to, double a, double b, double t, double lane, @Nullable Vec3d end) {
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double lateral = CarrierTraffic.clampLane(lane);
        double sx = from.getX() + .5 - dz * lateral, sz = from.getZ() + .5 + dx * lateral;
        if (end != null)
            return new Vec3d(MathHelper.lerp(t, sx, end.x), height(a, b, t), MathHelper.lerp(t, sz, end.z));
        return new Vec3d(sx + dx * t, height(a, b, t), sz + dz * t);
    }

    private void atDestination(ServerWorld world, FisheryDockhandEntity worker, CarrierHutBlockEntity home) {
        // Into the visitor's place first, unless someone has stood on it a good while: then unload from here.
        Vec3d spot = ticks == 0 ? finalSpot(world, home) : null;
        if (spot != null
                && worker.getPos().squaredDistanceTo(spot) < 4
                && settleWait < PATIENCE
                && !settle(world, worker, spot)) return;
        var other = target == null ? null : CarrierHutBlockEntity.loaded(world, target);
        boolean valid = other != null && other.generationId().equals(targetGeneration);
        if (valid) worker.turnTo(Vec3d.ofCenter(other.getPos()));
        worker.act(FisheryDockhandEntity.UNLOADING);
        worker.audio().unloading(++ticks);
        if (ticks < HANDLE_TICKS) return;
        var theirs = valid ? other.storage() : null;
        if (recall || theirs == null) {
            // A recalled Cogling, or one whose destination has gone, carries its stack home again.
            if (recall || ticks >= GIVE_UP_AT_B) homeward(worker);
            else waitingForRoom = worker.hasCargo();
            return;
        }
        if (worker.hasCargo()) {
            int before = worker.carriedStack().getCount();
            worker.carry(CarrierStorage.insert(theirs, worker.carriedStack()));
            worker.audio().delivered(before - worker.carriedStack().getCount());
            if (worker.hasCargo()) {
                waitingForRoom = true;
                ticks = HANDLE_TICKS - RETRY_TICKS;
                return;
            }
        }
        waitingForRoom = false;
        var mine = home.storage();
        // What comes back is the route's own business: the one this Cogling walked out along.
        int route = home.routeTo(target, targetGeneration);
        if (mine != null && route >= 0 && home.returnCargoEnabled(route) && !home.paused(route))
            worker.carry(CarrierStorage.extract(
                    theirs,
                    s -> home.wantsBack(route, s),
                    CarrierHutBlockEntity.CARRY,
                    s -> CarrierStorage.room(mine, s, 64)));
        homeward(worker);
    }

    private void homeward(FisheryDockhandEntity worker) {
        waitingForRoom = false;
        startLeg(leg.reversed());
        phase = Phase.BACK;
        worker.act(FisheryDockhandEntity.RETURNING);
    }

    private void unloadHome(ServerWorld world, FisheryDockhandEntity worker, CarrierHutBlockEntity home) {
        Vec3d spot = home.homeSpot(slot);
        boolean near = worker.getPos().squaredDistanceTo(spot) < 2.25;
        if (ticks == 0 && !(near && settleWait >= PATIENCE) && !settle(world, worker, spot)) return;
        worker.turnTo(Vec3d.ofCenter(home.getPos()));
        if (!worker.hasCargo()) {
            finish(worker);
            return;
        }
        worker.act(FisheryDockhandEntity.UNLOADING);
        worker.audio().unloading(++ticks);
        if (ticks < HANDLE_TICKS) return;
        var mine = home.storage();
        if (mine != null) {
            int before = worker.carriedStack().getCount();
            worker.carry(CarrierStorage.insert(mine, worker.carriedStack()));
            worker.audio().delivered(before - worker.carriedStack().getCount());
        }
        if (worker.hasCargo()) {
            waitingForRoom = true;
            ticks = HANDLE_TICKS - RETRY_TICKS;
            return;
        }
        finish(worker);
    }

    private void finish(FisheryDockhandEntity worker) {
        phase = Phase.HOME;
        yield = null;
        recall = false;
        waitingForRoom = false;
        leg = List.of();
        ticks = 0;
        worker.act(FisheryDockhandEntity.IDLE);
    }

    NbtCompound write() {
        NbtCompound nbt = new NbtCompound();
        nbt.putLong("Hut", hut.asLong());
        nbt.putUuid("HutGeneration", generation);
        nbt.putInt("Slot", slot);
        nbt.putString("Phase", phase.name());
        long[] cells = new long[leg.size()];
        for (int i = 0; i < cells.length; i++) cells[i] = leg.get(i).asLong();
        nbt.put("Leg", new NbtLongArray(cells));
        nbt.putInt("Index", index);
        nbt.putDouble("Progress", progress);
        nbt.putInt("Ticks", ticks);
        nbt.putBoolean("Recall", recall);
        if (target != null && targetGeneration != null) {
            nbt.putLong("Target", target.asLong());
            nbt.putUuid("TargetGeneration", targetGeneration);
        }
        return nbt;
    }

    @Nullable
    static CarrierPorter read(NbtCompound nbt) {
        if (!nbt.contains("Hut", NbtElement.LONG_TYPE) || !nbt.containsUuid("HutGeneration")) return null;
        var porter = new CarrierPorter(
                BlockPos.fromLong(nbt.getLong("Hut")),
                nbt.getUuid("HutGeneration"),
                Math.clamp(nbt.getInt("Slot"), 0, CarrierHutBlockEntity.MAX_PORTERS - 1));
        try {
            porter.phase = Phase.valueOf(nbt.getString("Phase"));
        } catch (IllegalArgumentException missing) {
            porter.phase = Phase.HOME;
        }
        List<BlockPos> cells = new ArrayList<>();
        long[] saved = nbt.getLongArray("Leg");
        for (int i = 0; i < Math.min(saved.length, 2 * CarrierHutBlockEntity.MAX_STEPS + 2); i++)
            cells.add(BlockPos.fromLong(saved[i]));
        porter.leg = List.copyOf(cells);
        porter.index = Math.clamp(nbt.getInt("Index"), 0, Math.max(0, cells.size() - 1));
        porter.progress = MathHelper.clamp(nbt.getDouble("Progress"), 0, .999);
        porter.ticks = Math.clamp(nbt.getInt("Ticks"), 0, GIVE_UP_AT_B);
        porter.recall = nbt.getBoolean("Recall");
        if (nbt.contains("Target", NbtElement.LONG_TYPE) && nbt.containsUuid("TargetGeneration")) {
            porter.target = BlockPos.fromLong(nbt.getLong("Target"));
            porter.targetGeneration = nbt.getUuid("TargetGeneration");
        }
        // A walk with no path left to follow ends where it is: the Cogling makes its way home to unload.
        if ((porter.phase == Phase.OUT || porter.phase == Phase.BACK) && porter.leg.size() < 2)
            porter.phase = Phase.UNLOAD;
        return porter;
    }
}
