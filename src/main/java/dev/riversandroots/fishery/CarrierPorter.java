package dev.riversandroots.fishery;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtLongArray;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/**
 * One Carrier's Hut Cogling's round trip: out along the footpath with Send cargo, unload into the other hut's
 * storage, pick up Bring back cargo, walk home and unload. The Cogling holds the one real stack the whole way;
 * storage is debited only when the stack is in its arms and credited only by what actually fits. Nothing is ever
 * discarded: a Cogling that cannot unload waits, and players can take the stack from it at any time.
 */
public final class CarrierPorter {
    /** Blocks per tick: about one block a second, an unhurried Cogling's pace under a load. */
    static final double SPEED = .052, SETTLE = .045;

    static final int HANDLE_TICKS = 16, RETRY_TICKS = 20, REROUTE_TICKS = 60, BLOCKED_REPORT = 20, GIVE_UP_AT_B = 200;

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

    public boolean atHome() {
        return phase == Phase.HOME;
    }

    public boolean waitingForRoom() {
        return waitingForRoom;
    }

    /** Why the Cogling cannot go on, once it has waited a moment; empty while walking or working. */
    public String blockedReason() {
        return blockedTicks >= BLOCKED_REPORT ? blocked : "";
    }

    Phase phase() {
        return phase;
    }

    /** Sets out along a copy of the hut's footpath holding the stack already taken from storage. */
    void depart(FisheryDockhandEntity worker, List<BlockPos> path, BlockPos target, UUID generation, ItemStack cargo) {
        this.target = target.toImmutable();
        this.targetGeneration = generation;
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
    }

    void tick(ServerWorld world, FisheryDockhandEntity worker, CarrierHutBlockEntity home) {
        switch (phase) {
            case HOME -> {
                waitingForRoom = false;
                blockedTicks = 0;
                // Restored or handed-back cargo always goes into storage before anything else.
                if (worker.hasCargo()) {
                    phase = Phase.UNLOAD;
                    ticks = 0;
                    return;
                }
                if (settle(worker, home.homeSpot(slot))) {
                    worker.act(FisheryDockhandEntity.IDLE);
                    worker.turnTo(worker.getPos().add(Vec3d.of(home.facing().getVector())));
                }
            }
            case OUT, BACK -> {
                if (walk(world, worker)) {
                    ticks = 0;
                    blockedTicks = 0;
                    blocked = "";
                    if (phase == Phase.OUT) phase = Phase.AT_DESTINATION;
                    else phase = Phase.UNLOAD;
                }
            }
            case AT_DESTINATION -> atDestination(world, worker, home);
            case UNLOAD -> unloadHome(worker, home);
        }
    }

    /** Moves toward a resting spot; true once there. */
    private static boolean settle(FisheryDockhandEntity worker, Vec3d spot) {
        Vec3d delta = spot.subtract(worker.getPos());
        double distance = delta.length();
        if (distance < .02) return true;
        // Only a Cogling restored far from home (its saved path lost) jumps; otherwise it shuffles into place.
        worker.stepTo(
                distance <= SETTLE || distance > 2 ? spot : worker.getPos().add(delta.multiply(SETTLE / distance)),
                spot);
        return false;
    }

    /** One tick along the leg; true on arrival at its last cell. */
    private boolean walk(ServerWorld world, FisheryDockhandEntity worker) {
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
        Vec3d point = point(from, to, fromFloor, toFloor, Math.min(1, progress + SPEED));
        Vec3d here = worker.getPos();
        // Joining the path from the doorstep, a re-route or a corner: walk to the line before following it.
        Vec3d expected = point(from, to, fromFloor, toFloor, progress);
        if (here.squaredDistanceTo(expected) > SPEED * SPEED * 2.25) {
            Vec3d delta = expected.subtract(here);
            move(world, worker, here.add(delta.multiply(Math.min(1, SPEED / delta.length()))), expected);
            return false;
        }
        if (!move(world, worker, point, point.add(to.getX() - from.getX(), 0, to.getZ() - from.getZ()))) return false;
        progress += SPEED;
        if (progress >= 1) {
            progress = 0;
            index++;
            fromFloor = toFloor = Double.NaN;
        }
        return index >= leg.size() - 1;
    }

    private boolean move(ServerWorld world, FisheryDockhandEntity worker, Vec3d next, Vec3d look) {
        var box = worker.getBoundingBox().offset(next.subtract(worker.getPos()));
        if (!world.isSpaceEmpty(worker, box.contract(.02))) {
            block(world, worker, "something is in the way");
            return false;
        }
        worker.stepTo(next, look);
        blockedTicks = 0;
        blocked = "";
        return true;
    }

    /**
     * Waits where it stands. Now and then it looks for another way to the end of this leg from the cell it is on,
     * keeping the cells already walked so a later recall still leads home.
     */
    private void block(ServerWorld world, FisheryDockhandEntity worker, String reason) {
        blocked = reason;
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
        double lateral = (slot - 1) * .17;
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

    private Vec3d point(BlockPos from, BlockPos to, double a, double b, double t) {
        return point(from, to, a, b, t, slot);
    }

    private void atDestination(ServerWorld world, FisheryDockhandEntity worker, CarrierHutBlockEntity home) {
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
        if (mine != null && home.returnCargoEnabled() && !home.paused())
            worker.carry(CarrierStorage.extract(
                    theirs, home::wantsBack, CarrierHutBlockEntity.CARRY, s -> CarrierStorage.room(mine, s, 64)));
        homeward(worker);
    }

    private void homeward(FisheryDockhandEntity worker) {
        waitingForRoom = false;
        startLeg(leg.reversed());
        phase = Phase.BACK;
        worker.act(FisheryDockhandEntity.RETURNING);
    }

    private void unloadHome(FisheryDockhandEntity worker, CarrierHutBlockEntity home) {
        if (!settle(worker, home.homeSpot(slot))) return;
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
