package dev.riversandroots.beaver;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.engineering.BeaverEngineering;
import dev.riversandroots.beaver.engineering.BeaverRiverCondition;
import java.util.*;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** Loaded-time arrival, capped locally. Neither a hidden ticking ticket nor an infinite spawner. */
public final class BeaverForageBlockEntity extends BlockEntity {
    private @Nullable UUID owner;
    private @Nullable UUID colony;
    public static final int WATER_RADIUS = 12;
    private static final Map<ServerWorld, LinkedHashMap<HintKey, EntranceHint>> HINTS = new WeakHashMap<>();
    private static final List<int[]> ARRIVAL_CELLS = arrivalCells();

    private record HintKey(long forage, UUID owner) {}

    private record EntranceHint(UUID owner, BlockPos water, long expires) {}

    private @Nullable BlockPos preferredWater;
    private @Nullable UUID retryRequester, retryColony;
    private @Nullable String retryFeedback;
    private int waited;
    private String status = "Beavers investigate after about a minute of loaded time.";

    public BeaverForageBlockEntity(BlockPos pos, BlockState state) {
        super(BeaverContent.FORAGE_ENTITY, pos, state);
    }

    public void setOwner(UUID id) {
        owner = id;
        if (world instanceof ServerWorld server) {
            var hints = HINTS.get(server);
            var hint = hints == null ? null : hints.get(new HintKey(pos.asLong(), id));
            if (hint != null
                    && hint.owner.equals(id)
                    && hint.expires >= server.getTime()
                    && withinSearch(pos, hint.water, WATER_RADIUS)) preferredWater = hint.water;
        }
        markDirty();
    }
    /** A reviewed green marker carries its chosen connected entrance into actual placement. */
    public static void recommendEntrance(ServerWorld world, BlockPos forage, UUID owner, BlockPos water) {
        var hints = HINTS.computeIfAbsent(world, w -> new LinkedHashMap<>());
        hints.entrySet().removeIf(e -> e.getValue().expires < world.getTime());
        while (hints.size() >= 512) hints.remove(hints.keySet().iterator().next());
        hints.put(
                new HintKey(forage.asLong(), owner),
                new EntranceHint(owner, water.toImmutable(), world.getTime() + 12000));
    }

    private @Nullable BlockPos settlementWater(ServerWorld world) {
        if (preferredWater != null
                && withinSearch(pos, preferredWater, WATER_RADIUS)
                && usableWater(world, preferredWater)) return preferredWater;
        preferredWater = findWater(world, pos, WATER_RADIUS);
        return preferredWater;
    }

    public String status() {
        if (retryRequester != null && world instanceof ServerWorld server) {
            BlockPos water = settlementWater(server);
            return water == null
                    ? "The requested retry is waiting for an accessible freshwater entrance."
                    : BeaverRiverCondition.request(server, water).summary()
                            + " Your retry is queued and will run once this check finishes.";
        }
        if (retryFeedback != null) {
            if (world instanceof ServerWorld server) {
                BlockPos water = settlementWater(server);
                if (water != null) {
                    var condition = BeaverRiverCondition.request(server, water);
                    return condition.good() ? condition.summary() + " " + retryFeedback : condition.summary();
                }
            }
            return retryFeedback;
        }
        if (!getCachedState().get(BeaverForageBlock.SPENT)) {
            if (world instanceof ServerWorld server) {
                BlockPos water = settlementWater(server);
                if (water == null)
                    return "Place this forage within 12 blocks of an accessible freshwater river or wetland.";
                var condition = BeaverRiverCondition.request(server, water);
                if (!condition.good()) return condition.summary();
                UUID stopped = BeaverEngineering.recoverableColonyNear(server, pos, owner);
                if (stopped != null)
                    return condition.summary()
                            + " The existing unbuilt colony can settle here with its surviving workers.";
                return condition.summary() + " " + status;
            }
            return status;
        }
        if (colony != null && world instanceof ServerWorld server) {
            var habitat = BeaverEngineering.habitat(server, colony);
            if (habitat != null) {
                if (BeaverEngineering.canRetryPlanning(server, colony)) return stoppedPlanningStatus(habitat);
                return "Colony " + habitat.phase() + ". " + habitat.notice();
            }
        }
        return "Forage collected. The colony now manages its own habitat.";
    }

    private static String stoppedPlanningStatus(BeaverEngineering.Habitat habitat) {
        return "Planning stopped: " + habitat.notice() + ". Sneak-right-click with both hands empty to retry.";
    }
    /** Terminal reasons belong in wrapping, persistent chat rather than a clipped action bar. */
    public boolean planningStopped() {
        if (!(world instanceof ServerWorld server)) return false;
        UUID target = colony;
        if (target == null && !getCachedState().get(BeaverForageBlock.SPENT))
            target = BeaverEngineering.recoverableColonyNear(server, pos, owner);
        var habitat = target == null ? null : BeaverEngineering.habitat(server, target);
        return habitat != null && habitat.phase().equals("abandoned");
    }
    /** Ordinary inspection is read-only. An explicit sneak-use can retry the same eligible colony. */
    public String interact(PlayerEntity player) {
        if (!(world instanceof ServerWorld server)) return status();
        UUID target = colony;
        if (target == null && !getCachedState().get(BeaverForageBlock.SPENT))
            target = BeaverEngineering.recoverableColonyNear(server, pos, player.getUuid());
        if (target == null) return status();
        var habitat = BeaverEngineering.habitat(server, target);
        if (habitat == null || !habitat.phase().equals("abandoned")) return status();
        // Checking progress must not discard the completed failure and silently restart
        // a new survey. This also keeps repeated normal uses safe at high tick rates.
        if (!player.isSneaking()) return status();
        if (owner != null && !owner.equals(player.getUuid()))
            return "Only the player who placed this forage cache can use it to restart a failed survey.";
        BlockPos water = settlementWater(server);
        if (water == null) return "Restore an accessible freshwater entrance within 12 blocks before retrying.";
        var condition = BeaverRiverCondition.request(server, water);
        if (condition.pending()) {
            retryRequester = player.getUuid();
            retryColony = target;
            retryFeedback = null;
            markDirty();
            return condition.summary() + " Your retry is queued; it will run once the condition check finishes.";
        }
        if (!condition.good()) {
            retryFeedback = "The requested retry could not start. Restore the river, then request another retry.";
            return condition.summary();
        }
        return condition.summary() + " " + retry(server, target, water, player.getUuid());
    }

    private String retry(ServerWorld server, UUID target, BlockPos water, UUID requester) {
        UUID resumed = BeaverEngineering.resumeUnbuiltColony(server, pos, water, requester, target);
        var retry = resumed != null
                ? new BeaverEngineering.PlanningRetry(
                        true, "The existing colony is trying alternative banks on this Good river.")
                : BeaverEngineering.retryPlanning(server, target, requester);
        if (retry.queued()) {
            colony = resumed != null ? resumed : target;
            retryFeedback = null;
            if (!getCachedState().get(BeaverForageBlock.SPENT))
                server.setBlockState(pos, getCachedState().with(BeaverForageBlock.SPENT, true), Block.NOTIFY_ALL);
            markDirty();
        } else retryFeedback = retry.message();
        return retry.message();
    }

    public static void tick(World world, BlockPos pos, BlockState state, BeaverForageBlockEntity cache) {
        if (!(world instanceof ServerWorld server)) return;
        if (cache.retryRequester != null && world.getTime() % 20 == 0) cache.finishRequestedRetry(server);
        if (state.get(BeaverForageBlock.SPENT)) return;
        cache.waited++;
        if (cache.waited % 100 == 0) {
            cache.markDirty();
            if (cache.waited >= 1200) cache.tryRecruit(server);
        }
    }

    private void finishRequestedRetry(ServerWorld world) {
        BlockPos water = settlementWater(world);
        var condition = water == null ? null : BeaverRiverCondition.request(world, water);
        if (condition != null && condition.pending()) return;
        UUID requester = retryRequester, target = retryColony;
        // A single explicit use authorises one retry, never a repeating planning loop.
        retryRequester = null;
        retryColony = null;
        markDirty();
        if (water == null) {
            retryFeedback = "The retry could not start: restore a freshwater entrance within twelve blocks.";
            return;
        }
        if (!condition.good()) {
            retryFeedback = "The requested retry could not start. Restore the river, then request another retry.";
            return;
        }
        if (requester == null || target == null) {
            retryFeedback = "Inspect the colony and request a new retry.";
            return;
        }
        retry(world, target, water, requester);
    }
    /** Public for gameplay verification; normal calls are throttled by the block ticker. */
    public boolean tryRecruit(ServerWorld world) {
        if (getCachedState().get(BeaverForageBlock.SPENT)) return false;
        if (!world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING)) {
            status = "Beaver arrivals are paused while mob spawning is disabled.";
            return false;
        }
        if (!world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)) {
            status = "Beaver settlement is paused while mobGriefing is disabled.";
            return false;
        }
        BlockPos water = settlementWater(world);
        if (water == null) {
            status = "No accessible freshwater within twelve blocks. Place the forage beside a river or wetland.";
            return false;
        }
        var condition = BeaverRiverCondition.request(world, water);
        status = "Beavers investigate after about a minute of loaded time.";
        if (!condition.good()) return false;
        // Good river condition is the attraction gate. Surviving workers are reused;
        // a failed, untouched project must not permanently veto all nearby banks.
        UUID resumed = BeaverEngineering.resumeUnbuiltColony(world, pos, water, owner);
        if (resumed != null) {
            settled(world, resumed);
            return true;
        }
        var all = world.getEntitiesByClass(BeaverEntity.class, new Box(water).expand(64, 16, 64), e -> e.isAlive());
        int cap = RiversAndRoots.CONFIG == null ? 12 : RiversAndRoots.CONFIG.beaverLocalPopulationCap;
        boolean unassigned = all.stream().anyMatch(e -> e.colonyId() == null);
        if (all.size() >= cap && !unassigned) {
            status = "This area already has its local beaver population; use an existing colony.";
            return false;
        }
        if (!hasRecruitmentEntrance(world, water, all)) {
            status = "Leave one collision-free water entrance for the arriving beavers.";
            return false;
        }
        long recruitmentTime = world.getTime();
        UUID newColony = BeaverEngineering.recruit(world, water, pos, owner);
        if (newColony == null) {
            status = "No separate colony can be registered here; inspect nearby existing habitats.";
            return false;
        }
        int recruited = 0, spawned = 0;
        for (BeaverEntity beaver : all) {
            if (recruited >= 2) break;
            if (beaver.colonyId() == null) {
                beaver.setColony(newColony);
                recruited++;
            }
        }
        for (int[] offset : ARRIVAL_CELLS) {
            if (recruited >= 2 || all.size() + spawned >= cap) break;
            BlockPos spot = water.add(offset[0], 0, offset[1]);
            if (!arrivalWater(world, spot) || !arrivalSpace(world, spot, null)) continue;
            BeaverEntity beaver = BeaverContent.BEAVER.create(world);
            if (beaver == null) continue;
            beaver.refreshPositionAndAngles(
                    spot.getX() + .5, spot.getY() + .5, spot.getZ() + .5, world.random.nextFloat() * 360, 0);
            if (!arrivalSpace(world, spot, beaver)) continue;
            beaver.initialize(world, world.getLocalDifficulty(spot), SpawnReason.EVENT, null);
            beaver.setColony(newColony);
            beaver.setPersistent();
            if (world.spawnEntity(beaver)) {
                recruited++;
                spawned++;
            }
        }
        if (recruited == 0) {
            BeaverEngineering.discardEmptyRecruitment(world, newColony, pos, water, recruitmentTime);
            status = "Beavers are interested, but the water entrance became occupied.";
            return false;
        }
        settled(world, newColony);
        return true;
    }

    private void settled(ServerWorld world, UUID id) {
        this.colony = id;
        retryFeedback = null;
        world.setBlockState(pos, getCachedState().with(BeaverForageBlock.SPENT, true), Block.NOTIFY_ALL);
        markDirty();
    }
    /** Read-only arrival preflight: existing unassigned workers or one of the real 9x9 spawn cells. */
    public static boolean hasRecruitmentEntrance(ServerWorld world, BlockPos water, List<BeaverEntity> nearby) {
        for (BeaverEntity beaver : nearby) if (beaver.isAlive() && beaver.colonyId() == null) return true;
        for (int dx = -4; dx <= 4; dx++)
            for (int dz = -4; dz <= 4; dz++) {
                BlockPos spot = water.add(dx, 0, dz);
                if (arrivalWater(world, spot) && arrivalSpace(world, spot, null)) return true;
            }
        return false;
    }

    private static boolean arrivalWater(ServerWorld world, BlockPos spot) {
        return world.isInBuildLimit(spot)
                && world.isInBuildLimit(spot.up())
                && world.getChunkManager().getWorldChunk(spot.getX() >> 4, spot.getZ() >> 4) != null
                && world.getFluidState(spot).isIn(FluidTags.WATER)
                && (world.getFluidState(spot.up()).isEmpty()
                        || world.getFluidState(spot.up()).isIn(FluidTags.WATER));
    }

    private static boolean arrivalSpace(ServerWorld world, BlockPos spot, @Nullable BeaverEntity beaver) {
        // Check the actual adult body, including the space immediately above the water.
        if (beaver != null) return world.isSpaceEmpty(beaver);
        // A preview uses the adult type's exact box, without even allocating an entity. Collision
        // iteration inspects neighbouring columns too, so refuse missing terrain before invoking it.
        for (int x = (spot.getX() - 1) >> 4; x <= (spot.getX() + 1) >> 4; x++)
            for (int z = (spot.getZ() - 1) >> 4; z <= (spot.getZ() + 1) >> 4; z++)
                if (world.getChunkManager().getWorldChunk(x, z) == null) return false;
        Box body = BeaverContent.BEAVER.getDimensions().getBoxAt(spot.getX() + .5, spot.getY() + .5, spot.getZ() + .5);
        return world.getWorldBorder().contains(body) && world.isSpaceEmpty(body);
    }

    public static @Nullable BlockPos findWater(ServerWorld world, BlockPos p, int radius) {
        return findWater(world, p, radius, null);
    }
    /** Prefer the table's connected columns; membership is not an exact-height trap. */
    public static @Nullable BlockPos findWater(
            ServerWorld world, BlockPos p, int radius, @Nullable Set<Long> connectedColumns) {
        BlockPos best = null;
        double distance = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++)
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius
                        || world.getChunkManager().getWorldChunk((p.getX() + dx) >> 4, (p.getZ() + dz) >> 4) == null)
                    continue;
                if (connectedColumns != null
                        && !connectedColumns.contains(ChunkPos.toLong(p.getX() + dx, p.getZ() + dz))) continue;
                for (int dy = -8; dy <= 6; dy++) {
                    BlockPos q = p.add(dx, dy, dz);
                    if (usableWater(world, q)) {
                        double d = q.getSquaredDistance(p);
                        if (d < distance) {
                            best = q.toImmutable();
                            distance = d;
                        }
                    }
                }
            }
        return best;
    }

    public static boolean usableWater(ServerWorld world, BlockPos q) {
        if (!world.isInBuildLimit(q) || !world.isInBuildLimit(q.up())) return false;
        var chunk = world.getChunkManager().getWorldChunk(q.getX() >> 4, q.getZ() >> 4);
        if (chunk == null) return false;
        var state = chunk.getBlockState(q);
        return state.getFluidState().isIn(FluidTags.WATER)
                && !chunk.getBlockState(q.up()).getFluidState().isIn(FluidTags.WATER)
                && state.getCollisionShape(world, q).isEmpty()
                && !chunk.getBiomeForNoiseGen(q.getX() >> 2, q.getY() >> 2, q.getZ() >> 2)
                        .isIn(net.minecraft.registry.tag.BiomeTags.IS_OCEAN);
    }

    private static boolean withinSearch(BlockPos forage, BlockPos water, int radius) {
        long dx = (long) forage.getX() - water.getX(), dz = (long) forage.getZ() - water.getZ();
        int dy = water.getY() - forage.getY();
        return dx * dx + dz * dz <= (long) radius * radius && dy >= -8 && dy <= 6;
    }

    private static List<int[]> arrivalCells() {
        List<int[]> values = new ArrayList<>();
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) values.add(new int[] {x, z});
        values.sort(Comparator.comparingInt(v -> v[0] * v[0] + v[1] * v[1]));
        return List.copyOf(values);
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.writeNbt(nbt, lookup);
        nbt.putInt("Waited", waited);
        if (owner != null) nbt.putUuid("Owner", owner);
        if (colony != null) nbt.putUuid("Colony", colony);
        if (preferredWater != null) nbt.putLong("EntranceWater", preferredWater.asLong());
        if (retryRequester != null) nbt.putUuid("RetryRequester", retryRequester);
        if (retryColony != null) nbt.putUuid("RetryColony", retryColony);
        if (retryFeedback != null) nbt.putString("RetryFeedback", retryFeedback);
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.readNbt(nbt, lookup);
        waited = Math.clamp(nbt.getInt("Waited"), 0, 120000);
        owner = nbt.containsUuid("Owner") ? nbt.getUuid("Owner") : null;
        colony = nbt.containsUuid("Colony") ? nbt.getUuid("Colony") : null;
        preferredWater = nbt.contains("EntranceWater", net.minecraft.nbt.NbtElement.LONG_TYPE)
                ? BlockPos.fromLong(nbt.getLong("EntranceWater"))
                : null;
        retryRequester = nbt.containsUuid("RetryRequester") ? nbt.getUuid("RetryRequester") : null;
        retryColony = nbt.containsUuid("RetryColony") ? nbt.getUuid("RetryColony") : null;
        String feedback = nbt.getString("RetryFeedback");
        retryFeedback = feedback.isEmpty() ? null : feedback.substring(0, Math.min(400, feedback.length()));
    }
}
