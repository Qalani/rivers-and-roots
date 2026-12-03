package dev.riversandroots.fishery;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/** The station owns identities, while entities own every real cargo stack and their own health. */
final class FisheryFleet {
    static final int REPLACEMENT_DELAY = 600;
    private UUID id = UUID.randomUUID();
    private final Map<BlockPos, Member> boats = new LinkedHashMap<>();

    @Nullable
    private UUID workerId;

    private int nextCollection;

    private static final class Member {
        final UUID entity;

        @Nullable
        FisheryTrip returning;

        float returnTick, originalYaw;
        int turningTicks;
        boolean hasPlan, settled;
        long planSeed;
        float progress;
        long harvestedUnits;

        Member(UUID entity) {
            this.entity = entity;
        }
    }

    UUID id() {
        return id;
    }

    boolean ownsSkiff(UUID entity) {
        return boats.values().stream().anyMatch(member -> member.entity.equals(entity));
    }

    boolean ownsDockhand(UUID entity) {
        return entity.equals(workerId);
    }

    @Nullable
    FisherySkiffEntity boat(ServerWorld world, BlockPos berth) {
        Member member = boats.get(berth);
        return member != null
                        && world.getEntity(member.entity) instanceof FisherySkiffEntity skiff
                        && skiff.isAlive()
                        && id.equals(skiff.fleetId())
                ? skiff
                : null;
    }

    @Nullable
    FisheryDockhandEntity worker(ServerWorld world) {
        return workerId != null
                        && world.getEntity(workerId) instanceof FisheryDockhandEntity worker
                        && worker.isAlive()
                        && id.equals(worker.fleetId())
                ? worker
                : null;
    }

    List<FisherySkiffEntity> loadedBoats(ServerWorld world) {
        List<FisherySkiffEntity> result = new ArrayList<>();
        for (BlockPos berth : boats.keySet()) {
            var skiff = boat(world, berth);
            if (skiff != null) result.add(skiff);
        }
        return List.copyOf(result);
    }

    /** Only physically supplied crewed hulls are adopted; no free hulls or replacements are spawned. */
    void reconcile(ServerWorld world, SustainableFisheryBlockEntity station, List<BlockPos> berths) {
        var iterator = boats.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var existing = world.getEntity(entry.getValue().entity);
            boolean destroyed = FisheryCrewState.get(world).destroyedAt(entry.getValue().entity) != Long.MIN_VALUE;
            boolean lostBinding = existing instanceof FisherySkiffEntity hull
                    && (!id.equals(hull.fleetId()) || hull.isDeliverySkiff());
            if (berths.contains(entry.getKey()) && !destroyed && !lostBinding) continue;
            var skiff = boat(world, entry.getKey());
            if (skiff != null) skiff.releaseFromFishery();
            FisheryCrewState.get(world).forget(entry.getValue().entity);
            iterator.remove();
            station.markDirty();
        }
        Direction front = station.getCachedState().get(SustainableFisheryBlock.FACING);
        for (int slot = 0; slot < berths.size(); slot++) {
            BlockPos berth = berths.get(slot);
            Member member = boats.get(berth);
            if (member != null) {
                // Absent saved hulls may be unloaded. Their UUID stays reserved instead of duplicating them.
                if (world.getEntity(member.entity) instanceof FisherySkiffEntity skiff && skiff.isAlive())
                    skiff.configure(station.getPos(), berth, id, slot);
                continue;
            }
            BlockPos launch = berth.offset(front);
            if (!FisheryManager.navigableSurface(world, launch)) continue;
            Vec3d centre = Vec3d.of(launch).add(.5, .91, .5);
            var candidates = world.getEntitiesByClass(
                    FisherySkiffEntity.class,
                    new net.minecraft.util.math.Box(centre, centre).expand(1.25, .5, 1.25),
                    hull -> hull.isAlive()
                            && hull.hasCrew()
                            && hull.isEmpty()
                            && !hull.isTransportSkiff()
                            && hull.ownerPos() == null
                            && !hull.isDeliverySkiff()
                            && hull.squaredDistanceTo(centre) <= 1.5625);
            if (candidates.isEmpty()) continue;
            candidates.sort(java.util.Comparator.comparingDouble(hull -> hull.squaredDistanceTo(centre)));
            FisherySkiffEntity skiff = candidates.getFirst();
            skiff.configure(station.getPos(), berth, id, slot);
            boats.put(berth.toImmutable(), new Member(skiff.getUuid()));
            station.markDirty();
        }
        if (workerId != null && FisheryCrewState.get(world).destroyedAt(workerId) != Long.MIN_VALUE) {
            FisheryCrewState.get(world).forget(workerId);
            workerId = null;
            station.markDirty();
        }
    }

    List<BlockPos> assignedBerths(List<BlockPos> physicallyPresent) {
        return physicallyPresent.stream().filter(boats::containsKey).toList();
    }

    boolean installWorker(ServerWorld world, SustainableFisheryBlockEntity station, ItemStack item) {
        if (workerId != null || !item.isOf(FisheryContent.CREW_ITEM)) return false;
        var worker = FisheryEntities.DOCKHAND.create(world);
        if (worker == null) return false;
        worker.applyCrewItem(item);
        worker.bindOwner(station.getPos(), id);
        Vec3d home = FisheryDockhandEntity.homePosition(station.getPos(), station.getCachedState());
        worker.refreshPositionAndAngles(
                home.x, home.y, home.z, yaw(station.getCachedState().get(SustainableFisheryBlock.FACING)), 0);
        if (!world.spawnEntity(worker)) return false;
        workerId = worker.getUuid();
        station.markDirty();
        return true;
    }

    boolean available(ServerWorld world, List<FisheryTrip> trips) {
        if (trips.isEmpty() || boats.size() != trips.size()) return false;
        for (FisheryTrip trip : trips) {
            var member = memberFor(trip);
            if (member == null || member.returning != null) return false;
            if (!(world.getEntity(member.entity) instanceof FisherySkiffEntity skiff)
                    || !skiff.isAlive()
                    || !skiff.hasCrew()) return false;
        }
        return true;
    }

    boolean readyForTrip(ServerWorld world, SustainableFisheryBlockEntity station, List<BlockPos> berths) {
        if (berths.isEmpty() || boats.size() != berths.size()) return false;
        Direction front = station.getCachedState().get(SustainableFisheryBlock.FACING);
        for (BlockPos berth : berths) {
            var skiff = boat(world, berth);
            Member member = boats.get(berth);
            if (skiff == null
                    || !skiff.hasCrew()
                    || member.returning != null
                    || !atMooring(skiff, berth.offset(front))
                    || !skiff.isEmpty()) return false;
        }
        var worker = worker(world);
        return worker != null && !worker.hasCargo() && !worker.isBusy();
    }

    private static boolean atMooring(FisherySkiffEntity skiff, BlockPos launch) {
        return skiff.getPos().squaredDistanceTo(Vec3d.of(launch).add(.5, .91, .5)) < .02;
    }

    private @Nullable Member memberFor(FisheryTrip trip) {
        if (trip.route().isEmpty()) return null;
        BlockPos launch = trip.route().getFirst();
        for (var entry : boats.entrySet())
            if (entry.getKey().getY() == launch.getY() && entry.getKey().getManhattanDistance(launch) == 1) {
                // The berth directly behind this launch is unique within a parallel dock row.
                return entry.getValue();
            }
        return null;
    }

    /** Cancellation stops further earning; surviving hulls sail home with their real cargo. */
    void cancel(List<FisheryTrip> trips, int ticks, @Nullable ServerWorld world) {
        for (FisheryTrip trip : trips) {
            Member member = memberFor(trip);
            if (member == null || member.returning != null) continue;
            float actualTicks = member.hasPlan && member.planSeed == trip.seed() ? member.progress : ticks;
            member.returning = trip;
            member.returnTick = FisheryAnimation.returnTickAt(trip, actualTicks);
            member.turningTicks = 0;
            member.originalYaw = world != null && world.getEntity(member.entity) instanceof FisherySkiffEntity skiff
                    ? skiff.getYaw()
                    : FisheryAnimation.pose(trip, actualTicks).yaw();
        }
    }

    void tick(ServerWorld world, SustainableFisheryBlockEntity station) {
        Direction front = station.getCachedState().get(SustainableFisheryBlock.FACING);
        float homeYaw = yaw(front);
        for (var entry : boats.entrySet()) {
            var skiff = boat(world, entry.getKey());
            if (skiff == null) continue;
            Member member = entry.getValue();
            if (member.returning != null) {
                FisheryTrip trip = member.returning;
                float nextTick = Math.min(trip.returnEnd(), member.returnTick + 1);
                var pose = FisheryAnimation.pose(trip, nextTick, homeYaw);
                if (!safe(world, pose.position())) continue;
                float turning = Math.min(1, ++member.turningTicks / 80F);
                float heading = MathHelper.lerpAngleDegrees(
                        turning * turning * (3 - 2 * turning), member.originalYaw, pose.yaw());
                boolean advanced = skiff.drivePose(
                        new FisheryAnimation.Pose(
                                pose.position(), heading, pose.wheelAngle(), 18, false, true, 0, pose.dockProgress()),
                        nextTick >= trip.returnEnd());
                if (advanced) member.returnTick = nextTick;
                if (member.returnTick >= trip.returnEnd() && skiff.docked()) member.returning = null;
                if (world.getTime() % 20 == 0 || member.returning == null) station.markDirty();
                continue;
            }
            FisheryTrip trip = station.boatTrips().stream()
                    .filter(plan -> memberFor(plan) == member)
                    .findFirst()
                    .orElse(null);
            if (trip != null) {
                if (!member.hasPlan || member.planSeed != trip.seed()) {
                    member.hasPlan = true;
                    member.planSeed = trip.seed();
                    member.settled = false;
                    member.harvestedUnits = skiff.harvestedUnits(trip.seed());
                    // An older save had one station clock. It resumes at its saved physical voyage.
                    member.progress = Math.max(0, station.tripTicks() - (station.active() ? 1 : 0));
                }
                float nextTick = Math.min(trip.returnEnd(), member.progress + (station.active() ? 1 : 0));
                var pose = FisheryAnimation.pose(trip, nextTick, homeYaw);
                // A suspended licence freezes the physical trip clock as well as its reward ledger.
                if (safe(world, pose.position())
                        && skiff.drivePose(pose, nextTick >= trip.returnEnd() || nextTick < trip.departure())) {
                    boolean canAdvance = true;
                    // Schema-4 saves deferred their already completed fishing share until docking.
                    // Move that old entitlement aboard once on load, with the same real-capacity receipt.
                    if (station.active()
                            && station.hasLegacyFishingLedger()
                            && nextTick >= trip.returnStart()
                            && !(skiff.hasClaimedCatch() && skiff.lastClaimedSeed() == trip.seed())) {
                        int index = station.boatTrips().indexOf(trip);
                        long target = shareUnits(
                                station.tripCatchUnits(), station.boatTrips().size(), index);
                        member.harvestedUnits = Math.max(member.harvestedUnits, skiff.harvestedUnits(trip.seed()));
                        long due = Math.max(0, target - member.harvestedUnits);
                        canAdvance = due == 0 || station.migrateLegacyFishingShare(skiff, trip.seed(), target, due);
                        if (canAdvance) member.harvestedUnits = Math.max(member.harvestedUnits, target);
                    }
                    if (station.active() && pose.fishing()) {
                        int index = station.boatTrips().indexOf(trip);
                        long share = shareUnits(
                                station.tripCatchUnits(), station.boatTrips().size(), index);
                        long elapsed =
                                Math.clamp((long) Math.floor(nextTick - trip.outwardEnd()) + 1, 0, trip.fishingTicks());
                        long target = share * elapsed / trip.fishingTicks();
                        // Existing 1.24 receipts mean this complete share was already paid at its old return.
                        member.harvestedUnits = Math.max(member.harvestedUnits, skiff.harvestedUnits(trip.seed()));
                        if (skiff.hasClaimedCatch() && skiff.lastClaimedSeed() == trip.seed())
                            member.harvestedUnits = Math.max(member.harvestedUnits, share);
                        long due = Math.max(0, target - member.harvestedUnits);
                        canAdvance = due == 0 || station.harvestShare(skiff, trip.seed(), target, due);
                        if (canAdvance) member.harvestedUnits = Math.max(member.harvestedUnits, target);
                    }
                    if (canAdvance) member.progress = nextTick;
                }
            } else {
                BlockPos launch = entry.getKey().offset(front);
                if (!FisheryManager.navigableSurface(world, launch)) continue;
                boolean atHome = atMooring(skiff, launch);
                // A restored/newly replaced hull can be nudged before its first tie-up. Requiring it
                // to already be home made readyForTrip wait forever with no plan left to move it.
                // Only recover the bounded dock vicinity; distant ships retain their saved return route.
                if (!atHome && skiff.squaredDistanceTo(Vec3d.of(launch).add(.5, .91, .5)) > 16) continue;
                double phase = (skiff.getUuid().getLeastSignificantBits() & 1023) * .017;
                double time = world.getTime();
                Vec3d position = Vec3d.of(launch).add(.5, .91 + Math.sin(time * .075 + phase) * .009, .5);
                skiff.drivePose(
                        new FisheryAnimation.Pose(
                                position,
                                homeYaw,
                                (float) (Math.sin(time * .04 + phase) * 2),
                                18,
                                false,
                                !atHome,
                                0,
                                1),
                        true);
            }
        }
        if (station.active()) landReturnedShares(world, station);
        var worker = worker(world);
        if (worker == null || worker.isBusy() || worker.hasCargo() || boats.isEmpty()) return;
        var berths = new ArrayList<>(boats.keySet());
        for (int i = 0; i < berths.size(); i++) {
            int selected = Math.floorMod(nextCollection + i, berths.size());
            BlockPos berth = berths.get(selected);
            var skiff = boat(world, berth);
            if (skiff == null || !skiff.docked() || skiff.carriedFish().isEmpty()) continue;
            worker.offerCollection(skiff, berth);
            nextCollection = (selected + 1) % berths.size();
            break;
        }
    }

    /** Docking acknowledges the completed physical journey. Its inventory was filled while fishing. */
    private void landReturnedShares(ServerWorld world, SustainableFisheryBlockEntity station) {
        List<FisheryTrip> trips = station.boatTrips();
        for (FisheryTrip trip : trips) {
            Member member = memberFor(trip);
            if (member == null
                    || member.settled
                    || member.returning != null
                    || !member.hasPlan
                    || member.planSeed != trip.seed()
                    || member.progress < trip.returnEnd()) continue;
            if (!(world.getEntity(member.entity) instanceof FisherySkiffEntity skiff)
                    || !skiff.isAlive()
                    || !skiff.docked()
                    || !atMooring(skiff, trip.route().getFirst())) continue;
            // The legacy claim flag records that this voyage has been finalized; it grants no cargo.
            skiff.claimCatch(trip.seed());
            member.settled = true;
            station.markDirty();
        }
    }

    boolean allReturnedAndSettled(List<FisheryTrip> trips) {
        if (trips.isEmpty()) return false;
        for (FisheryTrip trip : trips) {
            Member member = memberFor(trip);
            if (member == null
                    || !member.hasPlan
                    || member.planSeed != trip.seed()
                    || !member.settled
                    || member.returning != null
                    || member.progress < trip.returnEnd()) return false;
        }
        return true;
    }

    long unsettledUnits(List<FisheryTrip> trips, long units) {
        long pending = 0;
        for (int i = 0; i < trips.size(); i++) {
            Member member = memberFor(trips.get(i));
            if (member == null
                    || !member.hasPlan
                    || member.planSeed != trips.get(i).seed()
                    || !member.settled)
                pending +=
                        Math.max(0, shareUnits(units, trips.size(), i) - (member == null ? 0 : member.harvestedUnits));
        }
        return pending;
    }

    static long shareUnits(long units, int count, int index) {
        if (count < 1 || index < 0 || index >= count) return 0;
        return units / count + (index < units % count ? 1 : 0);
    }

    private static boolean safe(ServerWorld world, Vec3d position) {
        return FisheryManager.navigableSurface(world, BlockPos.ofFloored(position.x, position.y - .5, position.z));
    }

    static float yaw(Direction front) {
        return switch (front) {
            case EAST -> -90;
            case SOUTH -> 180;
            case WEST -> 90;
            default -> 0;
        };
    }

    static int capacity(FisherySkiffEntity skiff, Item fish) {
        int capacity = 0;
        ItemStack sample = new ItemStack(fish);
        for (int slot = 0; slot < skiff.size(); slot++) {
            ItemStack stack = skiff.getStack(slot);
            if (stack.isEmpty()) capacity += sample.getMaxCount();
            else if (ItemStack.areItemsAndComponentsEqual(stack, sample))
                capacity += Math.max(0, stack.getMaxCount() - stack.getCount());
        }
        return capacity;
    }

    void write(NbtCompound nbt) {
        nbt.putUuid("FleetId", id);
        if (workerId != null) nbt.putUuid("DockhandId", workerId);
        NbtList members = new NbtList();
        boats.forEach((berth, member) -> {
            NbtCompound data = new NbtCompound();
            data.putLong("Berth", berth.asLong());
            data.putUuid("Entity", member.entity);
            data.putBoolean("HasPlan", member.hasPlan);
            data.putLong("PlanSeed", member.planSeed);
            data.putFloat("PlanProgress", member.progress);
            data.putBoolean("Settled", member.settled);
            data.putLong("HarvestedUnits", member.harvestedUnits);
            if (member.returning != null) {
                FisheryTrip trip = member.returning;
                NbtCompound plan = new NbtCompound();
                plan.putLongArray(
                        "Route",
                        trip.route().stream().mapToLong(BlockPos::asLong).toArray());
                plan.putLong("Seed", trip.seed());
                plan.putInt("Departure", trip.departure());
                plan.putInt("Outward", trip.outwardTicks());
                plan.putInt("PauseAt", trip.pauseAfterTicks());
                plan.putInt("Pause", trip.pauseTicks());
                plan.putInt("Fishing", trip.fishingTicks());
                plan.putInt("Return", trip.returnTicks());
                trip.writeRoad(plan);
                data.put("RecoveryTrip", plan);
                data.putFloat("RecoveryTick", member.returnTick);
                data.putFloat("RecoveryYaw", member.originalYaw);
                data.putInt("RecoveryTurn", member.turningTicks);
            }
            members.add(data);
        });
        nbt.put("FleetMembers", members);
    }

    void read(NbtCompound nbt, BlockPos core) {
        id = nbt.containsUuid("FleetId") ? nbt.getUuid("FleetId") : UUID.randomUUID();
        workerId = nbt.containsUuid("DockhandId") ? nbt.getUuid("DockhandId") : null;
        boats.clear();
        NbtList members = nbt.getList("FleetMembers", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < Math.min(5, members.size()); i++) {
            NbtCompound data = members.getCompound(i);
            if (!data.containsUuid("Entity")) continue;
            BlockPos berth = BlockPos.fromLong(data.getLong("Berth"));
            if (berth.getSquaredDistance(core) > 12) continue;
            Member member = new Member(data.getUuid("Entity"));
            boats.put(berth, member);
            member.hasPlan = data.getBoolean("HasPlan");
            member.planSeed = data.getLong("PlanSeed");
            member.progress = Float.isFinite(data.getFloat("PlanProgress"))
                    ? Math.clamp(data.getFloat("PlanProgress"), 0, FisheryTrip.MAX_DURATION)
                    : 0;
            member.settled = data.getBoolean("Settled");
            member.harvestedUnits = Math.clamp(data.getLong("HarvestedUnits"), 0, FisheryPolicy.MAX_TRIP_UNITS);
            if (!data.contains("RecoveryTrip", NbtElement.COMPOUND_TYPE)) continue;
            NbtCompound plan = data.getCompound("RecoveryTrip");
            long[] packed = plan.getLongArray("Route");
            if (packed.length < 4 || packed.length > FisheryTrip.MAX_STEPS + 1) continue;
            List<BlockPos> path = new ArrayList<>();
            for (long point : packed) {
                BlockPos at = BlockPos.fromLong(point);
                if (at.getSquaredDistance(core) > 210 * 210
                        || !path.isEmpty()
                                && (at.getY() != path.getLast().getY()
                                        || at.getManhattanDistance(path.getLast()) != 1)) {
                    path.clear();
                    break;
                }
                path.add(at);
            }
            if (path.size() < 4) continue;
            member.returning = new FisheryTrip(
                    path,
                    plan.getLong("Seed"),
                    plan.getInt("Departure"),
                    plan.getInt("Outward"),
                    plan.getInt("PauseAt"),
                    plan.getInt("Pause"),
                    plan.getInt("Fishing"),
                    plan.getInt("Return"),
                    FisheryTrip.readRoad(plan));
            float tick = data.getFloat("RecoveryTick"), yaw = data.getFloat("RecoveryYaw");
            member.returnTick = Float.isFinite(tick)
                    ? Math.clamp(tick, member.returning.returnStart(), member.returning.returnEnd())
                    : member.returning.returnStart();
            member.originalYaw = Float.isFinite(yaw) ? yaw : 0;
            member.turningTicks = Math.clamp(data.getInt("RecoveryTurn"), 0, 80);
        }
    }
}
