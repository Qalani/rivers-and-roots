package dev.riversandroots.beaver.engineering;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.*;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.PersistentState;
import org.jetbrains.annotations.Nullable;

/** Per-dimension, restart-safe work queues and exact ownership of the added water layer. */
public final class BeaverEngineeringState extends PersistentState {
    public static final Type<BeaverEngineeringState> TYPE =
            new Type<>(BeaverEngineeringState::new, BeaverEngineeringState::readNbt, null);
    static final int MAX_COLONIES = 1024, MAX_WORK = 24576, MAX_POOL = 16384, MAX_PLACED = 524288, MAX_BOUNDARY = 4096;
    final LinkedHashMap<UUID, Colony> colonies = new LinkedHashMap<>();
    /**
     * Blocks placed by players that still exist. Primitive long sets keep a full record to a few megabytes; a
     * {@code HashSet<Long>} of the same size costs roughly 30 MB per dimension.
     */
    final LongSet playerPlaced = new LongOpenHashSet();
    /** Durable teardown intentions for structures crossing an unloaded chunk edge. */
    record LodgeDismantle(Direction facing, boolean drop) {}

    final Map<Long, LodgeDismantle> pendingLodgeDismantles = new LinkedHashMap<>();
    /** Distinguish planted trees from deliberately placed structural logs after growth. */
    final LongSet plantedRoots = new LongOpenHashSet(), placedLogs = new LongOpenHashSet();

    /** Set when a placement could not be recorded; beaver changes pause until the record has room again. */
    boolean placementOverflow;

    /** Forgets one placement record, returning true when something was removed. */
    boolean forgetPlacement(long pos) {
        if (!playerPlaced.remove(pos)) return false;
        plantedRoots.remove(pos);
        placedLogs.remove(pos);
        markDirty();
        return true;
    }

    /**
     * Drops records for loaded positions that are now air. Such blocks were removed by something other than a player
     * mining them (explosions, pistons, commands, other mods), so they are no longer player builds.
     */
    int pruneClearedPlacements(ServerWorld world) {
        int removed = 0;
        for (LongIterator it = playerPlaced.iterator(); it.hasNext(); ) {
            long packed = it.nextLong();
            int chunkX = BlockPos.unpackLongX(packed) >> 4, chunkZ = BlockPos.unpackLongZ(packed) >> 4;
            if (world.getChunkManager().getWorldChunk(chunkX, chunkZ) == null) continue;
            if (!world.getBlockState(BlockPos.fromLong(packed)).isAir()) continue;
            it.remove();
            plantedRoots.remove(packed);
            placedLogs.remove(packed);
            removed++;
        }
        if (removed > 0) markDirty();
        return removed;
    }

    enum Phase {
        PLANNING,
        BUILDING,
        FILLING,
        ESTABLISHED,
        DRAINING,
        ABANDONED
    }

    static final class Colony {
        final UUID id;
        BlockPos anchor;
        @Nullable
        BlockPos forage, entrance;

        @Nullable
        BlockPos stockpile;

        @Nullable
        UUID owner;

        final long createdAt;
        Phase phase = Phase.PLANNING;
        Direction upstream = Direction.NORTH;
        boolean directionChosen;
        BlockPos lodge;
        int surfaceY, workIndex, fillIndex, boundaryIndex;
        int clearanceScanIndex, clearanceWorkSize = -1, stockpileSearchIndex;
        boolean clearanceComplete;
        final LinkedHashSet<Long> clearanceRoots = new LinkedHashSet<>();
        /** Exact surveyed water outline, including original water that needs no fill job. */
        final List<Long> poolColumns = new ArrayList<>();
        /** Completed outline includes enclosed dry islands; the terrain cursor survives reloads. */
        final List<Long> clearanceColumns = new ArrayList<>();

        int clearanceAreaRevision, clearanceColumnIndex;
        boolean clearanceAreaInvalid;

        @Nullable
        BeaverClearanceArea.Pending clearanceAreaPending;

        @Nullable
        Set<Long> clearanceColumnLookup;

        @Nullable
        Map<Long, BlockState> clearanceBuiltWork;

        int clearanceBuiltWorkIndex = -1, clearanceBuiltWorkSize = -1;
        long nextStockpileSearch;
        // Transient caches are reconstructed from the saved finite work queue.
        @Nullable
        Set<Long> preparationFootprint;

        int preparationFootprintSize = -1;
        int damLayoutRevision = 1;

        @Nullable
        BeaverDamMigration.Pending damUpgradePending;

        @Nullable
        BeaverPoolHydrology.Verification poolHydrology;

        int accessRepairs;
        long nextAccessRepair;

        @Nullable
        BeaverAccessRamps.RepairSearch accessRampSearch;

        int lodgeLayoutRevision = BeaverLodgeLayout.CURRENT_REVISION;
        // A bounded in-memory cursor may restart after reload; committed changes are
        // identified by the persisted queue/progress and final revision below.
        @Nullable
        BeaverLodgeLayout.Pending lodgeLayoutPending;

        int accessCleared;
        long lastAccessClear = -10000, lastWork = -10000;
        // A drained or dismantled habitat must never become a fresh planning job.
        boolean engineeringStarted;
        int planningRetries;
        long lastPlanningRetry = -600;
        String notice = "Choosing a river basin";
        final List<BeaverEngineering.WorkTarget> work = new ArrayList<>();
        final List<Long> fill = new ArrayList<>();
        final LinkedHashSet<Long> dam = new LinkedHashSet<>(), boundary = new LinkedHashSet<>();
        final LinkedHashMap<Long, BlockState> addedWater = new LinkedHashMap<>();

        Colony(UUID id, BlockPos anchor, @Nullable UUID owner, long createdAt) {
            this.id = id;
            this.anchor = anchor.toImmutable();
            this.owner = owner;
            this.createdAt = createdAt;
            this.lodge = anchor;
            this.surfaceY = anchor.getY() + 2;
        }
    }

    @Override
    public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        nbt.putInt("Schema", 1);
        nbt.putBoolean("PlacementOverflow", placementOverflow);
        nbt.putLongArray("PlayerPlaced", playerPlaced.toLongArray());
        nbt.putLongArray("PlantedRoots", plantedRoots.toLongArray());
        nbt.putLongArray("PlacedLogs", placedLogs.toLongArray());
        NbtList dismantles = new NbtList();
        pendingLodgeDismantles.forEach((pos, request) -> {
            NbtCompound entry = new NbtCompound();
            entry.putLong("Core", pos);
            entry.putString("Facing", request.facing().getName());
            entry.putBoolean("Drop", request.drop());
            dismantles.add(entry);
        });
        nbt.put("PendingLodgeDismantles", dismantles);
        NbtList saved = new NbtList();
        for (Colony c : colonies.values()) {
            NbtCompound n = new NbtCompound();
            n.putUuid("Id", c.id);
            n.putLong("Anchor", c.anchor.asLong());
            if (c.owner != null) n.putUuid("Owner", c.owner);
            if (c.forage != null) n.putLong("Forage", c.forage.asLong());
            if (c.entrance != null) n.putLong("Entrance", c.entrance.asLong());
            if (c.stockpile != null) n.putLong("Stockpile", c.stockpile.asLong());
            n.putInt("ClearanceScanIndex", c.clearanceScanIndex);
            n.putInt("ClearanceWorkSize", c.clearanceWorkSize);
            n.putBoolean("ClearanceComplete", c.clearanceComplete);
            n.putLongArray(
                    "ClearanceRoots",
                    c.clearanceRoots.stream().mapToLong(Long::longValue).toArray());
            n.putLongArray(
                    "PoolColumns",
                    c.poolColumns.stream().mapToLong(Long::longValue).toArray());
            n.putLongArray(
                    "ClearanceColumns",
                    c.clearanceColumns.stream().mapToLong(Long::longValue).toArray());
            n.putInt("ClearanceAreaRevision", c.clearanceAreaRevision);
            n.putInt("ClearanceColumnIndex", c.clearanceColumnIndex);
            n.putBoolean("ClearanceAreaInvalid", c.clearanceAreaInvalid);
            n.putInt("StockpileSearchIndex", c.stockpileSearchIndex);
            n.putInt("DamLayoutRevision", c.damLayoutRevision);
            n.putLong("Created", c.createdAt);
            n.putString("Phase", c.phase.name());
            n.putString("Upstream", c.upstream.getName());
            n.putBoolean("DirectionChosen", c.directionChosen);
            n.putLong("Lodge", c.lodge.asLong());
            n.putInt("Surface", c.surfaceY);
            n.putInt("WorkIndex", c.workIndex);
            n.putInt("FillIndex", c.fillIndex);
            n.putInt("AccessCleared", c.accessCleared);
            n.putLong("LastAccess", c.lastAccessClear);
            n.putInt("LodgeLayoutRevision", c.lodgeLayoutRevision);
            n.putInt("AccessRepairs", c.accessRepairs);
            n.putLong("NextAccessRepair", c.nextAccessRepair);
            n.putBoolean("EngineeringStarted", c.engineeringStarted);
            n.putInt("PlanningRetries", c.planningRetries);
            n.putLong("LastPlanningRetry", c.lastPlanningRetry);
            n.putString("Notice", c.notice);
            n.putLongArray("Fill", c.fill.stream().mapToLong(Long::longValue).toArray());
            n.putLongArray("Dam", c.dam.stream().mapToLong(Long::longValue).toArray());
            n.putLongArray(
                    "Boundary", c.boundary.stream().mapToLong(Long::longValue).toArray());
            NbtList jobs = new NbtList();
            for (var w : c.work) {
                NbtCompound j = new NbtCompound();
                j.putLong("Pos", w.pos().asLong());
                j.putString("Kind", w.kind().name());
                j.put("State", NbtHelper.fromBlockState(w.state()));
                jobs.add(j);
            }
            n.put("Work", jobs);
            // A palette keeps thousands of original air/plant states compact.
            List<BlockState> palette = new ArrayList<>();
            NbtList cells = new NbtList();
            for (var entry : c.addedWater.entrySet()) {
                int index = palette.indexOf(entry.getValue());
                if (index < 0) {
                    index = palette.size();
                    palette.add(entry.getValue());
                }
                NbtCompound cell = new NbtCompound();
                cell.putLong("Pos", entry.getKey());
                cell.putInt("State", index);
                cells.add(cell);
            }
            NbtList states = new NbtList();
            for (BlockState state : palette) states.add(NbtHelper.fromBlockState(state));
            n.put("OriginalPalette", states);
            n.put("AddedWater", cells);
            saved.add(n);
        }
        nbt.put("Colonies", saved);
        return nbt;
    }

    public static BeaverEngineeringState readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        BeaverEngineeringState state = new BeaverEngineeringState();
        if (nbt.getInt("Schema") != 1) return state;
        state.placementOverflow = nbt.getBoolean("PlacementOverflow");
        long[] placed = nbt.getLongArray("PlayerPlaced");
        for (int i = 0; i < Math.min(placed.length, MAX_PLACED); i++) state.playerPlaced.add(placed[i]);
        for (long pos : nbt.getLongArray("PlantedRoots"))
            if (state.playerPlaced.contains(pos)) state.plantedRoots.add(pos);
        for (long pos : nbt.getLongArray("PlacedLogs")) if (state.playerPlaced.contains(pos)) state.placedLogs.add(pos);
        if (placed.length > MAX_PLACED) state.placementOverflow = true;
        for (var entry : nbt.getList("PendingLodgeDismantles", NbtElement.COMPOUND_TYPE)) {
            var saved = (NbtCompound) entry;
            Direction facing = Direction.byName(saved.getString("Facing"));
            if (saved.contains("Core", NbtElement.LONG_TYPE)
                    && facing != null
                    && facing.getAxis().isHorizontal())
                state.pendingLodgeDismantles.put(
                        saved.getLong("Core"), new LodgeDismantle(facing, saved.getBoolean("Drop")));
        }
        NbtList list = nbt.getList("Colonies", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < Math.min(list.size(), MAX_COLONIES); i++) {
            NbtCompound n = list.getCompound(i);
            if (!n.containsUuid("Id")) continue;
            Colony c = new Colony(
                    n.getUuid("Id"),
                    BlockPos.fromLong(n.getLong("Anchor")),
                    n.containsUuid("Owner") ? n.getUuid("Owner") : null,
                    n.getLong("Created"));
            if (n.contains("Forage", NbtElement.LONG_TYPE)) c.forage = BlockPos.fromLong(n.getLong("Forage"));
            if (n.contains("Entrance", NbtElement.LONG_TYPE)) c.entrance = BlockPos.fromLong(n.getLong("Entrance"));
            if (n.contains("Stockpile", NbtElement.LONG_TYPE) && near(c, n.getLong("Stockpile")))
                c.stockpile = BlockPos.fromLong(n.getLong("Stockpile"));
            c.stockpileSearchIndex = Math.clamp(n.getInt("StockpileSearchIndex"), 0, 10000);
            c.damLayoutRevision = Math.clamp(n.getInt("DamLayoutRevision"), 0, 1);
            try {
                c.phase = Phase.valueOf(n.getString("Phase"));
            } catch (IllegalArgumentException ignored) {
                c.phase = Phase.DRAINING;
            }
            Direction direction = Direction.byName(n.getString("Upstream"));
            if (direction != null && direction.getAxis().isHorizontal()) c.upstream = direction;
            c.directionChosen = n.getBoolean("DirectionChosen");
            c.lodge = BlockPos.fromLong(n.getLong("Lodge"));
            if (c.lodge.getSquaredDistance(c.anchor) > 64 * 64) c.lodge = c.anchor;
            c.surfaceY = Math.clamp(n.getInt("Surface"), c.anchor.getY(), c.anchor.getY() + 2);
            c.lodgeLayoutRevision = Math.clamp(n.getInt("LodgeLayoutRevision"), 0, BeaverLodgeLayout.CURRENT_REVISION);
            c.accessRepairs = Math.clamp(n.getInt("AccessRepairs"), 0, BeaverAccessRamps.MAX_REPAIRS);
            c.nextAccessRepair = n.getLong("NextAccessRepair");
            c.accessCleared = Math.clamp(n.getInt("AccessCleared"), 0, 2);
            c.lastAccessClear = n.getLong("LastAccess");
            c.planningRetries = Math.clamp(n.getInt("PlanningRetries"), 0, 1000000);
            c.lastPlanningRetry =
                    n.contains("LastPlanningRetry", NbtElement.LONG_TYPE) ? n.getLong("LastPlanningRetry") : -600;
            c.notice = n.getString("Notice");
            if (c.notice.length() > 160) c.notice = c.notice.substring(0, 160);
            for (long value : n.getLongArray("Fill")) if (c.fill.size() < MAX_POOL && near(c, value)) c.fill.add(value);
            for (long value : n.getLongArray("Dam"))
                if (c.dam.size() < MAX_BOUNDARY && near(c, value)) c.dam.add(value);
            for (long value : n.getLongArray("Boundary"))
                if (c.boundary.size() < MAX_BOUNDARY && near(c, value)) c.boundary.add(value);
            NbtList jobs = n.getList("Work", NbtElement.COMPOUND_TYPE);
            for (int j = 0; j < Math.min(jobs.size(), MAX_WORK); j++) {
                NbtCompound job = jobs.getCompound(j);
                long pos = job.getLong("Pos");
                if (!near(c, pos)) continue;
                try {
                    var kind = BeaverEngineering.WorkKind.valueOf(job.getString("Kind"));
                    BlockState block = NbtHelper.toBlockState(
                            lookup.getWrapperOrThrow(RegistryKeys.BLOCK), job.getCompound("State"));
                    c.work.add(new BeaverEngineering.WorkTarget(BlockPos.fromLong(pos), kind, block));
                } catch (IllegalArgumentException ignored) {
                }
            }
            c.workIndex = Math.clamp(n.getInt("WorkIndex"), 0, c.work.size());
            c.fillIndex = Math.clamp(n.getInt("FillIndex"), 0, c.fill.size());
            c.clearanceWorkSize = n.contains("ClearanceWorkSize") ? n.getInt("ClearanceWorkSize") : -1;
            c.clearanceScanIndex = Math.clamp(n.getInt("ClearanceScanIndex"), 0, c.work.size());
            c.clearanceAreaInvalid = n.getBoolean("ClearanceAreaInvalid");
            long[] poolColumns = n.getLongArray("PoolColumns"), clearanceColumns = n.getLongArray("ClearanceColumns");
            if (poolColumns.length > BeaverClearanceArea.MAX_COLUMNS
                    || clearanceColumns.length > BeaverClearanceArea.MAX_COLUMNS) c.clearanceAreaInvalid = true;
            Set<Long> seenPool = new HashSet<>(), seenClearance = new HashSet<>();
            for (int j = 0; j < Math.min(poolColumns.length, BeaverClearanceArea.MAX_COLUMNS); j++) {
                long column = poolColumns[j];
                if (BeaverClearanceArea.near(c, column) && seenPool.add(column)) c.poolColumns.add(column);
                else c.clearanceAreaInvalid = true;
            }
            for (int j = 0; j < Math.min(clearanceColumns.length, BeaverClearanceArea.MAX_COLUMNS); j++) {
                long column = clearanceColumns[j];
                if (BeaverClearanceArea.near(c, column) && seenClearance.add(column)) c.clearanceColumns.add(column);
                else c.clearanceAreaInvalid = true;
            }
            c.clearanceAreaRevision = n.getInt("ClearanceAreaRevision") == BeaverClearanceArea.REVISION
                    ? BeaverClearanceArea.REVISION
                    : 0;
            c.clearanceColumnIndex = Math.clamp(n.getInt("ClearanceColumnIndex"), 0, c.clearanceColumns.size());
            c.clearanceComplete = n.getBoolean("ClearanceComplete")
                    && c.clearanceWorkSize == c.work.size()
                    && c.clearanceScanIndex == c.work.size()
                    && c.clearanceAreaRevision == BeaverClearanceArea.REVISION
                    && !c.clearanceAreaInvalid
                    && c.clearanceColumnIndex == c.clearanceColumns.size();
            long[] roots = n.getLongArray("ClearanceRoots");
            if (roots.length > 512) c.clearanceAreaInvalid = true;
            for (int j = 0; j < Math.min(roots.length, 512); j++) {
                long root = roots[j];
                BlockPos p = BlockPos.fromLong(root);
                if (c.clearanceRoots.size() < 512
                        && BeaverClearanceArea.near(c, BeaverClearanceArea.column(p))
                        && Math.abs((long) p.getY() - c.anchor.getY()) <= 512) c.clearanceRoots.add(root);
                else c.clearanceAreaInvalid = true;
            }
            NbtList paletteNbt = n.getList("OriginalPalette", NbtElement.COMPOUND_TYPE);
            List<BlockState> palette = new ArrayList<>();
            for (int j = 0; j < Math.min(paletteNbt.size(), 512); j++)
                palette.add(NbtHelper.toBlockState(
                        lookup.getWrapperOrThrow(RegistryKeys.BLOCK), paletteNbt.getCompound(j)));
            NbtList cells = n.getList("AddedWater", NbtElement.COMPOUND_TYPE);
            for (int j = 0; j < Math.min(cells.size(), MAX_POOL); j++) {
                NbtCompound cell = cells.getCompound(j);
                int p = cell.getInt("State");
                long pos = cell.getLong("Pos");
                if (p >= 0 && p < palette.size() && near(c, pos)) c.addedWater.put(pos, palette.get(p));
            }
            // Old saves retain their queues/progress after draining. Infer history
            // before accepting any manual recovery, even if malformed indices were clamped.
            c.engineeringStarted = n.getBoolean("EngineeringStarted")
                    || n.getInt("WorkIndex") > 0
                    || n.getInt("FillIndex") > 0
                    || c.accessCleared > 0
                    || !c.addedWater.isEmpty()
                    || c.phase == Phase.FILLING
                    || c.phase == Phase.ESTABLISHED
                    || c.phase == Phase.DRAINING;
            state.colonies.put(c.id, c);
        }
        return state;
    }

    private static boolean near(Colony c, long value) {
        BlockPos p = BlockPos.fromLong(value);
        long x = (long) p.getX() - c.anchor.getX(), z = (long) p.getZ() - c.anchor.getZ();
        return x * x + z * z <= 52 * 52 && Math.abs(p.getY() - c.anchor.getY()) <= 20;
    }
}
