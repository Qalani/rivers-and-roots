package dev.riversandroots.beaver.engineering;

import static dev.riversandroots.util.Columns.horizontalSquared;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.performance.AiDiagnostics;
import java.util.*;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.block.*;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** Server-authoritative, bounded colony engineering. Every environmental edit is separately revalidated. */
public final class BeaverEngineering {
    /** Free records needed before construction resumes after an overflow, so it does not flap. */
    static final int OVERFLOW_RESUME_MARGIN = 4096;

    public static final int HABITAT_RADIUS = 64, POOL_RADIUS = 48, MAX_RISE = 2;
    /** The full recruitment selector, including lateral scout positions and width probes. */
    public static final int FORAGE_SCOUT_RADIUS = 34;

    public static final int MAX_DAM_SPAN = 31;
    public static final int PLANNING_RETRY_COOLDOWN = 120;
    /** Cobblestone's resistance is the lower bound for material beavers cannot damage. */
    public static final float PROTECTED_BLAST_RESISTANCE = 6.0f;

    public static final String PLACEMENT_WARNING =
            "Beaver habitat: blocks placed here may be damaged or destroyed by beaver activity.";

    public enum WorkKind {
        BANK,
        DAM,
        LODGE,
        EXCAVATE,
        ACCESS
    }

    public record WorkTarget(BlockPos pos, WorkKind kind, BlockState state) {
        public WorkTarget {
            pos = pos.toImmutable();
        }

        public boolean needsWood() {
            return kind == WorkKind.DAM
                    || kind == WorkKind.LODGE
                    || kind == WorkKind.ACCESS
                    || state.isOf(BeaverStructures.REINFORCED_MUD);
        }
    }

    public record Habitat(
            UUID id,
            BlockPos anchor,
            BlockPos lodge,
            int poolSurface,
            String phase,
            String notice,
            int remainingWork,
            int addedWater) {}

    public record PlanningRetry(boolean queued, String message) {}
    /** Claim/protection integrations can veto any autonomous mutation, including pond fill. */
    @FunctionalInterface
    public interface ChangePermission {
        boolean allow(ServerWorld world, BlockPos pos, @Nullable UUID colony);
    }

    public static final Event<ChangePermission> ALLOW_CHANGE =
            EventFactory.createArrayBacked(ChangePermission.class, listeners -> (world, pos, colony) -> {
                for (var listener : listeners) if (!listener.allow(world, pos, colony)) return false;
                return true;
            });
    private static final String SAVE_KEY = "riversandroots_beaver_engineering";
    private static final Map<ServerWorld, Map<UUID, BeaverSettlementPlanner>> PLANNERS = new WeakHashMap<>();
    private static final Map<ServerWorld, Map<UUID, Map<UUID, Long>>> WARNINGS = new WeakHashMap<>();
    private static final Map<ServerWorld, Map<UUID, Set<UUID>>> CHAT_WARNED = new WeakHashMap<>();
    private static final Map<ServerWorld, Integer> TICK_CURSORS = new WeakHashMap<>();
    private static boolean registered;

    private BeaverEngineering() {}

    public static void register() {
        if (registered) return;
        registered = true;
        BeaverStructures.register();
        ServerTickEvents.END_WORLD_TICK.register(BeaverEngineering::tickWorld);
        ServerWorldEvents.UNLOAD.register((server, world) -> {
            BeaverPlanningChunks.releaseWorld(world);
            BeaverRiverCondition.clear(world);
            PLANNERS.remove(world);
            WARNINGS.remove(world);
            CHAT_WARNED.remove(world);
            TICK_CURSORS.remove(world);
        });
    }

    static BeaverEngineeringState state(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(BeaverEngineeringState.TYPE, SAVE_KEY);
    }
    /** Joins an existing habitat or queues an uncommitted plan. Attraction is health-gated by callers. */
    @Nullable
    public static UUID recruit(ServerWorld world, BlockPos waterAnchor, @Nullable UUID owner) {
        return recruit(world, waterAnchor, null, owner);
    }

    @Nullable
    public static UUID recruit(
            ServerWorld world, BlockPos waterAnchor, @Nullable BlockPos forage, @Nullable UUID owner) {
        if (!loaded(world, waterAnchor)
                || !world.getFluidState(waterAnchor).isIn(FluidTags.WATER)
                || !world.getWorldBorder().contains(waterAnchor)) return null;
        BeaverEngineeringState data = state(world);
        // A placed cache requests the separate habitat reviewed by the survey. It
        // must not silently join another river's colony merely because it is near.
        for (var c : data.colonies.values())
            if (forage == null
                    && c.phase != BeaverEngineeringState.Phase.ABANDONED
                    && c.phase != BeaverEngineeringState.Phase.DRAINING
                    && horizontalSquared(c.anchor, waterAnchor) <= 32 * 32) {
                if (c.owner == null && owner != null) {
                    c.owner = owner;
                    data.markDirty();
                }
                return c.id;
            }
        if (data.colonies.size() >= BeaverEngineeringState.MAX_COLONIES) return null;
        RiverSite site = siteOutsideForageBank(world, waterAnchor, forage);
        if (site == null) return null;
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), site.pos(), owner, world.getTime());
        colony.upstream = site.upstream();
        colony.directionChosen = true;
        colony.forage = forage;
        colony.entrance = waterAnchor.toImmutable();
        data.colonies.put(colony.id, colony);
        data.markDirty();
        return colony.id;
    }
    /** Roll back only this call's untouched reservation if no arriving worker could spawn. */
    public static void discardEmptyRecruitment(
            ServerWorld world, UUID id, BlockPos forage, BlockPos water, long createdAt) {
        var data = state(world);
        var c = data.colonies.get(id);
        if (c == null
                || c.createdAt != createdAt
                || c.phase != BeaverEngineeringState.Phase.PLANNING
                || !forage.equals(c.forage)
                || !water.equals(c.entrance)
                || c.engineeringStarted
                || !c.work.isEmpty()
                || !c.fill.isEmpty()
                || !c.addedWater.isEmpty()) return;
        if (!world.getEntitiesByClass(
                        dev.riversandroots.beaver.BeaverEntity.class,
                        new net.minecraft.util.math.Box(water).expand(80, 32, 80),
                        b -> b.isAlive() && id.equals(b.colonyId()))
                .isEmpty()) return;
        discardColony(world, id);
    }

    /** Forgets a colony entirely, releasing its planner and planning chunk tickets. */
    static void discardColony(ServerWorld world, UUID id) {
        var planners = PLANNERS.get(world);
        if (planners != null) planners.remove(id);
        BeaverPlanningChunks.release(world, id);
        var data = state(world);
        if (data.colonies.remove(id) != null) data.markDirty();
    }

    record RiverSite(BlockPos pos, Direction upstream) {}

    @Nullable
    private static RiverSite siteOutsideForageBank(ServerWorld world, BlockPos water) {
        return siteOutsideForageBank(world, water, null);
    }

    @Nullable
    static RiverSite siteOutsideForageBank(ServerWorld world, BlockPos water, @Nullable BlockPos proposedCache) {
        return BeaverRiverSites.first(world, water, proposedCache);
    }
    /** A small living-space separation; full overlap is checked against actual proposed edits. */
    public static boolean settlementOverlaps(ServerWorld world, BlockPos anchor, @Nullable UUID except) {
        for (var c : state(world).colonies.values())
            if (!c.id.equals(except) && active(c) && horizontalSquared(c.anchor, anchor) < 12L * 12) return true;
        return false;
    }

    private static boolean active(BeaverEngineeringState.Colony c) {
        return c.phase != BeaverEngineeringState.Phase.ABANDONED && c.phase != BeaverEngineeringState.Phase.DRAINING;
    }
    /** Two nearby colonies may coexist when their actual pool, lodge and work footprints are disjoint. */
    static boolean planOverlaps(ServerWorld world, BeaverEngineeringState.Colony candidate, @Nullable UUID except) {
        Set<Long> proposed = occupiedCells(candidate);
        for (var other : state(world).colonies.values()) {
            if (other.id.equals(except)
                    || !active(other)
                    || horizontalSquared(other.anchor, candidate.anchor) > 104L * 104) continue;
            for (long cell : occupiedCells(other)) if (proposed.contains(cell)) return true;
        }
        return false;
    }

    private static Set<Long> occupiedCells(BeaverEngineeringState.Colony colony) {
        Set<Long> cells = new HashSet<>(colony.fill);
        cells.addAll(colony.dam);
        cells.addAll(colony.boundary);
        cells.addAll(colony.addedWater.keySet());
        for (var work : colony.work) cells.add(work.pos().asLong());
        if (colony.stockpile != null)
            for (int x = -1; x <= 1; x++)
                for (int z = -1; z <= 1; z++)
                    for (int y = 0; y < 2; y++)
                        cells.add(colony.stockpile.add(x, y, z).asLong());
        if (!colony.work.isEmpty() || colony.engineeringStarted)
            for (int x = -1; x <= 1; x++)
                for (int z = -1; z <= 1; z++)
                    for (int y = 0; y <= 1; y++)
                        cells.add(colony.lodge.add(x, y, z).asLong());
        return cells;
    }
    /** Reuse the same unbuilt colony and workers, after the new local habitat has qualified. */
    public static @Nullable UUID resumeUnbuiltColony(
            ServerWorld world, BlockPos forage, BlockPos water, @Nullable UUID owner) {
        return resumeUnbuiltColony(world, forage, water, owner, null);
    }
    /** An original cache keeps its exact colony; replacement caches may choose the nearest eligible one. */
    public static @Nullable UUID resumeUnbuiltColony(
            ServerWorld world, BlockPos forage, BlockPos water, @Nullable UUID owner, @Nullable UUID preferredId) {
        if (!BeaverRiverCondition.request(world, water).good()) return null;
        UUID id = preferredId == null ? recoverableColonyNear(world, forage, owner) : preferredId;
        if (id == null) return null;
        var data = state(world);
        var c = data.colonies.get(id);
        if (!retryable(c)
                || c.owner != null && !c.owner.equals(owner)
                || horizontalSquared(c.anchor, forage) > 64 * 64
                || !permitted(world, water, id)
                || knownPlayerBuild(world, water)
                || settlementOverlaps(world, water, id)) return null;
        if (c.planningRetries > 0
                && world.getTime() >= c.lastPlanningRetry
                && world.getTime() - c.lastPlanningRetry < PLANNING_RETRY_COOLDOWN) return null;
        var options = BeaverRiverSites.candidates(world, water, forage);
        if (options.isEmpty()) return null;
        var planners = PLANNERS.get(world);
        if (planners != null) planners.remove(id);
        BeaverPlanningChunks.release(world, id);
        c.anchor = options.getFirst().pos();
        c.upstream = options.getFirst().upstream();
        c.directionChosen = true;
        c.forage = forage.toImmutable();
        c.entrance = water.toImmutable();
        c.lodge = c.anchor;
        c.surfaceY = c.anchor.getY() + 1;
        c.phase = BeaverEngineeringState.Phase.PLANNING;
        c.planningRetries = Math.min(1000000, c.planningRetries + 1);
        c.lastPlanningRetry = world.getTime();
        c.notice = "Good river habitat: the existing beavers are choosing a workable colony layout";
        data.markDirty();
        return id;
    }

    @Nullable
    public static UUID colonyAt(World world, BlockPos pos) {
        if (!(world instanceof ServerWorld server)) return null;
        BeaverEngineeringState.Colony closest = null;
        long distance = Long.MAX_VALUE;
        for (var c : state(server).colonies.values())
            if (c.phase != BeaverEngineeringState.Phase.ABANDONED) {
                long d = horizontalSquared(c.anchor, pos);
                if (d <= HABITAT_RADIUS * HABITAT_RADIUS && d < distance) {
                    distance = d;
                    closest = c;
                }
            }
        return closest == null ? null : closest.id;
    }

    @Nullable
    public static Habitat habitatAt(ServerWorld world, BlockPos pos) {
        UUID id = colonyAt(world, pos);
        return id == null ? null : habitat(world, id);
    }

    @Nullable
    public static Habitat habitat(ServerWorld world, UUID id) {
        var c = state(world).colonies.get(id);
        return c == null
                ? null
                : new Habitat(
                        c.id,
                        c.anchor,
                        c.lodge,
                        c.surfaceY,
                        c.phase.name().toLowerCase(Locale.ROOT),
                        c.notice,
                        Math.max(0, c.work.size() - c.workIndex),
                        c.addedWater.size());
    }

    @Nullable
    public static BlockPos anchor(ServerWorld world, UUID id) {
        var c = state(world).colonies.get(id);
        return c == null ? null : c.anchor;
    }

    @Nullable
    public static BlockPos lodge(ServerWorld world, UUID id) {
        var c = state(world).colonies.get(id);
        return c != null
                        && loaded(world, c.lodge)
                        && world.getBlockState(c.lodge).isOf(BeaverStructures.LODGE)
                ? c.lodge
                : null;
    }

    public static List<BlockPos> pondFootprint(ServerWorld world, UUID id) {
        var c = state(world).colonies.get(id);
        return c == null ? List.of() : c.fill.stream().map(BlockPos::fromLong).toList();
    }

    public static List<BlockPos> damSites(ServerWorld world, UUID id) {
        var c = state(world).colonies.get(id);
        return c == null ? List.of() : c.dam.stream().map(BlockPos::fromLong).toList();
    }

    @Nullable
    public static BlockPos plannedLodge(ServerWorld world, UUID id) {
        var c = state(world).colonies.get(id);
        return c == null ? null : c.lodge;
    }

    @Nullable
    public static BlockPos plannedStockpile(ServerWorld world, UUID id) {
        var c = state(world).colonies.get(id);
        return c == null ? null : c.stockpile;
    }

    @Nullable
    public static BlockPos stockpile(ServerWorld world, UUID id) {
        var c = state(world).colonies.get(id);
        return c != null
                        && c.stockpile != null
                        && loaded(world, c.stockpile)
                        && world.getBlockEntity(c.stockpile) instanceof BeaverStockpileBlockEntity pile
                        && id.equals(pile.colony())
                ? c.stockpile
                : null;
    }
    /** The only setup block: a clear staging spot outside the earthworks, reached by a real worker. */
    public static boolean prepareStockpile(ServerWorld world, UUID id, LivingEntity worker) {
        var data = state(world);
        var c = data.colonies.get(id);
        if (c == null
                || c.stockpile == null
                || !active(c)
                || !griefing(world)
                || worker.getWorld() != world
                || !worker.isAlive()
                || worker.squaredDistanceTo(Vec3d.ofCenter(c.stockpile)) > 9
                || !loaded(world, c.stockpile)
                || !world.getWorldBorder().contains(c.stockpile)
                || !ALLOW_CHANGE.invoker().allow(world, c.stockpile, id)) return false;
        if (world.getBlockEntity(c.stockpile) instanceof BeaverStockpileBlockEntity pile) return pile.bind(id);
        if (c.phase == BeaverEngineeringState.Phase.BUILDING
                && (c.clearanceAreaRevision != BeaverClearanceArea.REVISION || c.clearanceAreaInvalid)) return false;
        if (!BeaverColonyPreparation.validStockpileOrSite(world, c, c.stockpile)) return false;
        WorkTarget setup = new WorkTarget(
                c.stockpile,
                WorkKind.BANK,
                BeaverStructures.STOCKPILE.getDefaultState().with(BeaverStockpileBlock.FACING, c.upstream));
        if (wouldCollide(world, setup, worker) || occupiedWorkCell(world, setup)) return false;
        if (!world.setBlockState(c.stockpile, setup.state(), Block.NOTIFY_ALL)) return false;
        clearSupersededRestorationRecord(data, c.stockpile);
        data.markDirty();
        return world.getBlockEntity(c.stockpile) instanceof BeaverStockpileBlockEntity pile && pile.bind(id);
    }

    public static int depositTimber(ServerWorld world, UUID id, LivingEntity worker, int quantity) {
        BlockPos pos = stockpile(world, id);
        if (pos == null
                || quantity <= 0
                || !griefing(world)
                || worker.getWorld() != world
                || !worker.isAlive()
                || worker.squaredDistanceTo(Vec3d.ofCenter(pos)) > 9
                || !world.getWorldBorder().contains(pos)
                || !ALLOW_CHANGE.invoker().allow(world, pos, id)) return 0;
        var pile = (BeaverStockpileBlockEntity) world.getBlockEntity(pos);
        int accepted = pile.deposit(quantity);
        if (accepted == quantity) return accepted;
        // A pre-filled player store can already be at capacity before clearance
        // starts. Keep surplus as a recoverable, inventory-bearing bundle rather
        // than trapping every loaded worker until construction can consume wood.
        int surplus = Math.min(quantity - accepted, BeaverStockpileBlockEntity.CAPACITY);
        var bundle = new ItemEntity(
                world,
                worker.getX(),
                worker.getY() + .25,
                worker.getZ(),
                BeaverStockpileBlock.filledStockpile(surplus));
        bundle.setVelocity(Vec3d.ZERO);
        bundle.setToDefaultPickupDelay();
        return world.spawnEntity(bundle) ? accepted + surplus : accepted;
    }

    public static int availableTimber(ServerWorld world, UUID id) {
        BlockPos pos = stockpile(world, id);
        return pos == null ? 0 : ((BeaverStockpileBlockEntity) world.getBlockEntity(pos)).timber();
    }
    /** A real short, unobstructed handoff beside the current colony-owned pile. */
    public static boolean canReachStockpile(ServerWorld world, UUID id, BeaverEntity worker) {
        BlockPos pos = stockpile(world, id);
        if (pos == null
                || !id.equals(worker.colonyId())
                || !worker.isAlive()
                || worker.getWorld() != world
                || !griefing(world)
                || !world.getWorldBorder().contains(pos)
                || !ALLOW_CHANGE.invoker().allow(world, pos, id)
                || worker.squaredDistanceTo(Vec3d.ofCenter(pos)) > 9) return false;
        var shape = world.getBlockState(pos).getCollisionShape(world, pos, ShapeContext.of(worker));
        if (shape.getBoundingBoxes().stream().anyMatch(box -> box.offset(pos).intersects(worker.getBoundingBox())))
            return false;
        Vec3d eye = worker.getEyePos(), end = Vec3d.ofCenter(pos);
        // Raycasting must not acquire an unavailable edge chunk during a handoff.
        for (int cx = MathHelper.floor(Math.min(eye.x, end.x)) >> 4;
                cx <= (MathHelper.floor(Math.max(eye.x, end.x)) >> 4);
                cx++)
            for (int cz = MathHelper.floor(Math.min(eye.z, end.z)) >> 4;
                    cz <= (MathHelper.floor(Math.max(eye.z, end.z)) >> 4);
                    cz++) if (world.getChunkManager().getWorldChunk(cx, cz) == null) return false;
        var hit = world.raycast(new RaycastContext(
                eye, end, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, worker));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos);
    }
    /** A bounded bundle is removed only while the actual animal is beside the pile. */
    public static int collectConstructionTimber(ServerWorld world, UUID id, BeaverEntity worker) {
        if (!canReachStockpile(world, id, worker)
                || worker.haulingTimber()
                || !worker.mealFood().isEmpty()
                || worker.constructionCapacityRemaining() == 0) return 0;
        var c = state(world).colonies.get(id);
        if (c == null || nextWork(world, id) == null) return 0;
        int needed = 0, inspected = 0;
        for (int n = c.workIndex;
                n < c.work.size() && inspected++ < 64 && needed < BeaverEntity.CONSTRUCTION_CAPACITY;
                n++) if (c.work.get(n).needsWood()) needed++;
        var pile = (BeaverStockpileBlockEntity) world.getBlockEntity(stockpile(world, id));
        int count = Math.min(Math.min(needed, worker.constructionCapacityRemaining()), pile.timber());
        if (count <= 0 || !pile.consume(count)) return 0;
        worker.receiveConstructionTimber(count);
        return count;
    }
    /** Leftover supplies are returned physically if a plan finishes or becomes blocked by a tree. */
    public static int returnConstructionTimber(ServerWorld world, UUID id, BeaverEntity worker) {
        if (worker.constructionTimber() == 0 || !canReachStockpile(world, id, worker)) return 0;
        int moved = depositTimber(world, id, worker, worker.constructionTimber());
        if (moved > 0) worker.consumeConstructionTimber(moved);
        return moved;
    }

    public static boolean clearingTrees(ServerWorld world, UUID id) {
        var c = state(world).colonies.get(id);
        return c != null && c.phase == BeaverEngineeringState.Phase.BUILDING && !BeaverColonyPreparation.ready(c);
    }

    @Nullable
    public static BlockPos nextTreeToClear(ServerWorld world, UUID id, BlockPos worker) {
        var c = state(world).colonies.get(id);
        return c == null ? null : BeaverColonyPreparation.nearestTree(world, c, worker);
    }
    /** Compatibility query: a hauling destination is now only the current, bound physical store. */
    public static boolean timberDeliverySite(ServerWorld world, UUID id, BlockPos pos) {
        return pos.equals(stockpile(world, id));
    }

    /** Only an abandoned plan with no construction, fill, or access edits can be retried. */
    public static boolean canRetryPlanning(ServerWorld world, UUID id) {
        return retryable(state(world).colonies.get(id));
    }

    private static boolean retryable(@Nullable BeaverEngineeringState.Colony c) {
        return c != null
                && c.phase == BeaverEngineeringState.Phase.ABANDONED
                && !c.engineeringStarted
                && c.workIndex == 0
                && c.fillIndex == 0
                && c.accessCleared == 0
                && c.work.isEmpty()
                && c.fill.isEmpty()
                && c.dam.isEmpty()
                && c.boundary.isEmpty()
                && c.addedWater.isEmpty();
    }
    /** A replacement cache may reconnect to existing workers, never manufacture a replacement colony. */
    @Nullable
    public static UUID recoverableColonyNear(ServerWorld world, BlockPos cache, @Nullable UUID requester) {
        Set<UUID> workers = new HashSet<>();
        for (var beaver : world.getEntitiesByClass(
                dev.riversandroots.beaver.BeaverEntity.class,
                new net.minecraft.util.math.Box(cache).expand(HABITAT_RADIUS, 16, HABITAT_RADIUS),
                b -> b.isAlive() && b.colonyId() != null)) workers.add(beaver.colonyId());
        BeaverEngineeringState.Colony best = null;
        long nearest = Long.MAX_VALUE;
        for (var c : state(world).colonies.values()) {
            if (!retryable(c) || !workers.contains(c.id) || c.owner != null && !c.owner.equals(requester)) continue;
            long distance = horizontalSquared(c.anchor, cache);
            if (distance <= 64 * 64 && distance < nearest) {
                best = c;
                nearest = distance;
            }
        }
        return best == null ? null : best.id;
    }
    /** Explicit player action only. It queues normal bounded planning and changes no terrain or entities. */
    public static PlanningRetry retryPlanning(ServerWorld world, UUID id, UUID requester) {
        var data = state(world);
        var c = data.colonies.get(id);
        if (c == null) return new PlanningRetry(false, "This cache's colony record is unavailable.");
        if (c.owner != null && !c.owner.equals(requester))
            return new PlanningRetry(false, "Only the player who settled this colony can restart its failed survey.");
        if (c.phase == BeaverEngineeringState.Phase.PLANNING)
            return new PlanningRetry(
                    false,
                    "This colony is already surveying its original site. Stay nearby while the survey finishes.");
        if (!retryable(c))
            return new PlanningRetry(
                    false,
                    "This habitat has construction or pool history. Forage will not restart a dismantled or previously built project.");
        if (!griefing(world)) return new PlanningRetry(false, "Replanning is paused while mobGriefing is disabled.");
        if (!loaded(world, c.anchor))
            return new PlanningRetry(
                    false, "The colony's original river site is not loaded. Approach it before retrying.");
        if (!permitted(world, c.anchor, c.id) || knownPlayerBuild(world, c.anchor))
            return new PlanningRetry(
                    false,
                    "The original river site is protected or contains a player build; the colony cannot replan here.");
        if (!world.getFluidState(c.anchor).isIn(FluidTags.WATER))
            return new PlanningRetry(
                    false, "The colony's original river site needs its freshwater restored before replanning.");
        long now = world.getTime();
        if (c.planningRetries > 0) {
            if (now < c.lastPlanningRetry) {
                c.lastPlanningRetry = now;
                data.markDirty();
            }
            long elapsed = now - c.lastPlanningRetry;
            if (elapsed < PLANNING_RETRY_COOLDOWN)
                return new PlanningRetry(
                        false,
                        "Wait " + ((PLANNING_RETRY_COOLDOWN - elapsed + 19) / 20)
                                + " seconds before asking this colony to survey again.");
        }
        if (settlementOverlaps(world, c.anchor, c.id))
            return new PlanningRetry(
                    false, "Another colony occupies this immediate bank; choose a little farther along the river.");
        var planners = PLANNERS.get(world);
        if (planners != null) planners.remove(c.id);
        c.lodge = c.anchor;
        c.surfaceY = c.anchor.getY() + 1;
        c.boundaryIndex = 0;
        c.phase = BeaverEngineeringState.Phase.PLANNING;
        c.lastPlanningRetry = now;
        c.planningRetries = Math.min(1000000, c.planningRetries + 1);
        c.notice = "Resurveying this unbuilt site with the existing colony; stay nearby while the plan is checked";
        data.markDirty();
        return new PlanningRetry(
                true,
                "The existing colony is surveying its original site again. No new beavers are attracted; stay nearby while it checks the bank.");
    }

    @Nullable
    public static WorkTarget nextWork(ServerWorld world, UUID id) {
        var data = state(world);
        var c = data.colonies.get(id);
        if (c == null || c.phase != BeaverEngineeringState.Phase.BUILDING || !griefing(world)) return null;
        // Entity ticks can request work before END_WORLD_TICK. Hold unfinished
        // legacy queues until their obsolete backing jobs are resolved. A fully
        // completed queue may enter filling while safe cleanup waits for access.
        if (BeaverLodgeLayout.blocksWork(c) && c.workIndex < c.work.size()) return null;
        if (BeaverDamMigration.needed(c)) return null;
        // A steep bank may need its approved approach cut before a worker can
        // reach the dry staging pile. This removes soft ground only; no block is
        // placed and no tree's rooted support is disturbed before clearance.
        if (!BeaverColonyPreparation.ready(c) && !earlyAccessCut(world, c)) return null;
        while (c.workIndex < c.work.size()) {
            WorkTarget target = c.work.get(c.workIndex);
            if (!loaded(world, target.pos())) return null;
            if (!BeaverColonyPreparation.ready(c) && !earlyAccessCut(world, c)) return null;
            if (BeaverColonyPreparation.requiresTreeClearance(world, target.pos())) {
                BeaverColonyPreparation.invalidateForTree(world, data, c, target.pos());
                return null;
            }
            BlockState expected = constructionState(world, target);
            if (world.getBlockState(target.pos()).equals(expected)) {
                c.workIndex++;
                data.markDirty();
                continue;
            }
            if (expected != target.state()) target = new WorkTarget(target.pos(), target.kind(), expected);
            return target;
        }
        c.phase = BeaverEngineeringState.Phase.FILLING;
        c.notice = "The completed dam is gradually filling its basin";
        data.markDirty();
        return null;
    }

    private static boolean earlyAccessCut(ServerWorld world, BeaverEngineeringState.Colony c) {
        if (stockpile(world, c.id) != null || c.workIndex >= c.work.size()) return false;
        var target = c.work.get(c.workIndex);
        if (target.kind() != WorkKind.EXCAVATE
                || !target.state().isAir()
                || !loaded(world, target.pos())
                || !canAlterNaturalBlock(world, target.pos(), c.id)) return false;
        // A player or another worker may already have made the approved cut.
        // Advancing an AIR-to-AIR job cannot undermine a tree or place a block.
        if (world.getBlockState(target.pos()).isAir()) return true;
        if (!naturalSoil(world.getBlockState(target.pos()))) return false;
        for (int dy = 1; dy <= dev.riversandroots.beaver.BeaverTreeFelling.MAX_HEIGHT; dy++) {
            BlockPos above = target.pos().up(dy);
            if (!loaded(world, above)) return false;
            if (world.getBlockState(above).isIn(BlockTags.LOGS)) return false;
        }
        return true;
    }
    /** Invoke after a visible work animation. BANK actions can compact up to four adjacent natural cells. */
    public static boolean work(ServerWorld world, UUID id, LivingEntity beaver) {
        var data = state(world);
        var c = data.colonies.get(id);
        if (c == null || !beaver.isAlive() || beaver.getWorld() != world) return false;
        WorkTarget target = nextWork(world, id);
        if (target == null) return false;
        WorkKind actionKind = target.kind();
        int limit = target.kind() == WorkKind.BANK ? 4 : 1, changed = 0;
        while (changed < limit && (target = nextWork(world, id)) != null) {
            if (target.kind() != actionKind) break;
            if (beaver.squaredDistanceTo(Vec3d.ofCenter(target.pos())) > 9
                    || !permitted(world, target.pos(), id)
                    || knownPlayerBuild(world, target.pos())) break;
            BlockState old = world.getBlockState(target.pos());
            if ((target.state().isOf(Blocks.MUD) || target.state().isOf(BeaverStructures.REINFORCED_MUD))
                    && !BeaverBankMaterials.waterStillSafeForMud(world, target.pos(), c.anchor.getY())) {
                target = new WorkTarget(
                        target.pos(),
                        WorkKind.DAM,
                        BeaverDamLayout.solidState(old.getFluidState().isIn(FluidTags.WATER)));
                c.work.set(c.workIndex, target);
                c.dam.add(target.pos().asLong());
                data.markDirty();
                // Re-enter through the normal wood/job-kind path on the next action.
                c.notice = "The changed deep-water bank now needs solid dam timber";
                break;
            }
            boolean suitable = BeaverSettlementPlanner.canWork(target, old);
            if (!suitable) {
                c.notice = "A changed block obstructs this work site; the colony is waiting";
                break;
            }
            if (BeaverLodgeBlock.isCore(target.state())
                    && !BeaverLodgeBlock.canAssembleAt(
                            world, target.pos(), target.state().get(BeaverLodgeBlock.FACING), id)) {
                c.notice = "Waiting for the full lodge footprint to be loaded and clear";
                break;
            }
            // Water owned by another colony is never overwritten.
            if (old.isOf(BeaverStructures.POND_WATER)) break;
            BeaverEntity carrier = null;
            if (target.needsWood()) {
                if (!(beaver instanceof BeaverEntity worker)
                        || !id.equals(worker.colonyId())
                        || worker.constructionTimber() < 1) {
                    c.notice = "Collecting and carrying timber from the stockpile to the next construction job";
                    break;
                }
                carrier = worker;
            }
            if (wouldCollide(world, target, beaver) || occupiedWorkCell(world, target)) {
                c.notice = "Waiting for animals or players to leave the construction space";
                break;
            }
            if (world.setBlockState(target.pos(), target.state(), Block.NOTIFY_ALL)) {
                if (carrier != null) carrier.consumeConstructionTimber(1);
                clearSupersededRestorationRecord(data, target.pos());
                c.engineeringStarted = true;
                c.workIndex++;
                changed++;
                c.lastWork = world.getTime();
                c.notice = "Building reinforced banks, a solid dam with an underwater passage, and a lodge";
                data.markDirty();
            } else break;
            if (target.kind() != WorkKind.BANK) break;
        }
        return changed > 0;
    }
    /** Exact component-box intersection, including the hollow lodge and porous dam passage. */
    public static boolean wouldCollide(ServerWorld world, WorkTarget target, LivingEntity entity) {
        if (BeaverLodgeBlock.isCore(target.state()))
            return BeaverLodgeGeometry.intersects(
                    target.pos(), target.state().get(BeaverLodgeBlock.FACING), entity.getBoundingBox());
        var p = target.pos();
        var shape = constructionState(world, target).getCollisionShape(world, p, ShapeContext.of(entity));
        if (shape.isEmpty()) return false;
        var bounds = entity.getBoundingBox();
        return shape.getBoundingBoxes().stream()
                .anyMatch(box -> box.offset(p.getX(), p.getY(), p.getZ()).intersects(bounds));
    }

    private static boolean occupiedWorkCell(ServerWorld world, WorkTarget target) {
        if (BeaverLodgeBlock.isCore(target.state()))
            return !world.getEntitiesByClass(
                            LivingEntity.class,
                            new net.minecraft.util.math.Box(target.pos()).expand(1, 1, 1),
                            entity -> entity.isAlive() && wouldCollide(world, target, entity))
                    .isEmpty();
        var p = target.pos();
        var shape = constructionState(world, target).getCollisionShape(world, p, ShapeContext.absent());
        if (shape.isEmpty()) return false;
        var bounds = shape.getBoundingBox().offset(p.getX(), p.getY(), p.getZ());
        return !world.getEntitiesByClass(
                        LivingEntity.class, bounds, entity -> entity.isAlive() && wouldCollide(world, target, entity))
                .isEmpty();
    }

    private static BlockState constructionState(ServerWorld world, WorkTarget target) {
        if (BeaverLodgeBlock.isCore(target.state())) {
            BlockState current = world.getBlockState(target.pos());
            if (BeaverLodgeBlock.isCore(current)
                    && current.get(BeaverLodgeBlock.FACING) == target.state().get(BeaverLodgeBlock.FACING))
                return current;
        }
        return target.state().isOf(BeaverStructures.REINFORCED_MUD)
                ? BeaverReinforcedMudBlock.withCover(target.state(), world, target.pos())
                : target.state();
    }

    public static void tickWorld(ServerWorld world) {
        if (!registered) return;
        BeaverRiverCondition.tick(world, RiversAndRoots.CONFIG.beaverConditionColumnsPerTick);
        BeaverEngineeringState data = state(world);
        boolean enabled = griefing(world);
        BeaverPlanningChunks.beginTick(world, data.colonies.values(), enabled);
        if (!enabled) {
            for (var c : data.colonies.values())
                if (c.phase == BeaverEngineeringState.Phase.PLANNING)
                    c.notice = "Survey paused while mobGriefing is disabled";
            return;
        }
        int budget = 128, lodgeLayoutBudget = BeaverLodgeLayout.WORLD_BUDGET;
        List<BeaverEngineeringState.Colony> colonies = new ArrayList<>(data.colonies.values());
        if (colonies.isEmpty()) return;
        int start = Math.floorMod(TICK_CURSORS.getOrDefault(world, 0), colonies.size());
        TICK_CURSORS.put(world, (start + 1) % colonies.size());
        for (int n = 0; n < colonies.size(); n++) {
            var c = colonies.get((start + n) % colonies.size());
            if (budget <= 0) break;
            if (c.phase != BeaverEngineeringState.Phase.PLANNING && !loaded(world, c.anchor)) continue;
            // Clearance is assessed before any saved dam conversion or new
            // construction. Old BUILDING colonies receive the expanded enclosure
            // check once; already-established habitats are not retroactively felled.
            if (c.phase == BeaverEngineeringState.Phase.BUILDING)
                budget -= BeaverColonyPreparation.step(world, data, c, Math.min(24, budget));
            if (lodgeLayoutBudget > 0 && BeaverLodgeLayout.needsUpgrade(c))
                lodgeLayoutBudget -= BeaverLodgeLayout.step(world, data, c, lodgeLayoutBudget);
            if (BeaverDamMigration.needed(c)
                    && c.phase != BeaverEngineeringState.Phase.PLANNING
                    && c.phase != BeaverEngineeringState.Phase.DRAINING
                    && c.phase != BeaverEngineeringState.Phase.ABANDONED) {
                budget -= BeaverDamMigration.step(world, data, c, Math.min(40, budget));
                if (BeaverDamMigration.needed(c)) continue;
            }
            switch (c.phase) {
                case PLANNING -> {
                    var planners = PLANNERS.computeIfAbsent(world, w -> new HashMap<>());
                    var planner = planners.computeIfAbsent(c.id, id -> new BeaverSettlementPlanner(world, c));
                    // Preparation is opportunistic: a compact viable plan need not wait for
                    // every distant column in the largest possible basin to be loaded.
                    var readiness = BeaverPlanningChunks.prepare(world, c, planner.planningAnchor());
                    budget -= planner.step(Math.min(64, budget));
                    if (planner.done()) {
                        planners.remove(c.id);
                        BeaverPlanningChunks.release(world, c.id);
                        data.markDirty();
                    } else
                        c.notice = planner.waitingForTerrain() == null
                                ? planner.progressNotice()
                                : readiness.notice() + " · " + planner.progressNotice();
                }
                case BUILDING -> {
                    budget -= BeaverAccessRamps.repairStep(world, data, c, Math.min(8, budget));
                    nextWork(world, c.id);
                }
                case FILLING -> {
                    budget -= BeaverColonyPreparation.step(world, data, c, Math.min(12, budget));
                    budget -= BeaverPoolHydrology.fill(
                            world, data, c, Math.min(32, budget), world.getTime() % 5 == 0 ? 4 : 0);
                }
                case ESTABLISHED -> {
                    budget -= BeaverColonyPreparation.step(world, data, c, Math.min(12, budget));
                    if (world.getTime() % 10 == 0)
                        budget -= BeaverPoolHydrology.monitor(world, data, c, Math.min(16, budget));
                }
                case DRAINING -> {
                    if (world.getTime() % 5 == 0) budget -= drain(world, data, c, Math.min(8, budget));
                }
                default -> {}
            }
        }
    }

    static int fill(ServerWorld world, BeaverEngineeringState data, BeaverEngineeringState.Colony c, int budget) {
        if (!griefing(world)) return 0;
        return BeaverPoolHydrology.fill(world, data, c, budget, budget);
    }

    static int drain(ServerWorld world, BeaverEngineeringState data, BeaverEngineeringState.Colony c, int budget) {
        if (!griefing(world)) return 0;
        int used = 0;
        Iterator<Map.Entry<Long, BlockState>> it = c.addedWater.entrySet().iterator();
        while (it.hasNext() && used < budget) {
            // Inspections consume the shared allowance even when terrain is
            // unavailable or protected. Keep that cell pending for a later tick.
            used++;
            var entry = it.next();
            BlockPos p = BlockPos.fromLong(entry.getKey());
            if (!loaded(world, p)) continue;
            // A later replacement has already ended our water ownership. Forget
            // that historical cell without asking permission to mutate its new block.
            if (!world.getBlockState(p).isOf(BeaverStructures.POND_WATER)) {
                it.remove();
                data.markDirty();
                continue;
            }
            if (!permitted(world, p, c.id)) continue;
            // Player buckets become normal water. Player blocks and natural water are never removed.
            if (world.getBlockState(p).isOf(BeaverStructures.POND_WATER) && !data.playerPlaced.contains(p.asLong())) {
                BlockState restore = entry.getValue();
                if (!restore.isAir() && !restore.canPlaceAt(world, p)) restore = Blocks.AIR.getDefaultState();
                world.setBlockState(p, restore, Block.NOTIFY_ALL);
            }
            it.remove();
            data.markDirty();
        }
        if (c.addedWater.isEmpty()) {
            c.phase = BeaverEngineeringState.Phase.ABANDONED;
            c.notice = "The pond's added water has receded; original water and later builds remain";
            data.markDirty();
        }
        return used;
    }

    static void beginDrain(BeaverEngineeringState data, BeaverEngineeringState.Colony c, String why) {
        if (c.phase != BeaverEngineeringState.Phase.DRAINING) {
            var cells = new ArrayList<>(c.addedWater.entrySet());
            cells.sort(Comparator.comparingInt((Map.Entry<Long, BlockState> e) ->
                            BlockPos.fromLong(e.getKey()).getY())
                    .reversed());
            c.addedWater.clear();
            for (var entry : cells) c.addedWater.put(entry.getKey(), entry.getValue());
        }
        c.engineeringStarted = true;
        c.phase = BeaverEngineeringState.Phase.DRAINING;
        c.notice = why;
        data.markDirty();
        BeaverPoolHydrology.invalidate(c);
    }

    public static void damRemoved(ServerWorld world, BlockPos pos) {
        var data = state(world);
        for (var c : data.colonies.values())
            if (c.dam.contains(pos.asLong())
                    && c.phase != BeaverEngineeringState.Phase.PLANNING
                    && c.phase != BeaverEngineeringState.Phase.ABANDONED) {
                beginDrain(data, c, "The dam was dismantled; its pool is receding");
            }
    }
    /** Existing player-edit hooks and engineered banks invalidate containment immediately. */
    public static void retainingBlockChanged(ServerWorld world, BlockPos pos) {
        var data = state(world);
        long key = pos.asLong();
        for (var c : data.colonies.values())
            if ((c.phase == BeaverEngineeringState.Phase.FILLING || c.phase == BeaverEngineeringState.Phase.ESTABLISHED)
                    && (c.dam.contains(key) || c.boundary.contains(key))) {
                if (loaded(world, pos) && !BeaverPoolHydrology.retains(world, c, pos))
                    beginDrain(data, c, "The retaining bank was opened; its pool is receding");
                else BeaverPoolHydrology.invalidate(c);
            }
    }

    /** Called only after a successful player placement. Habitat warning concerns the player's new block. */
    public static void recordPlayerPlacement(ServerWorld world, PlayerEntity player, BlockPos pos) {
        BeaverTreeEligibilityCache.blockChanged(world, pos);
        BeaverRiverCondition.invalidate(world, pos);
        retainingBlockChanged(world, pos);
        BlockState placed = world.getBlockState(pos);
        var data = state(world);
        // Survey equipment is not a habitat-threatening construction. Remove any
        // stale provenance at this cell, but protect the actual table separately.
        if (surveyEquipment(placed)) {
            clearSupersededRestorationRecord(data, pos);
            data.markDirty();
            return;
        }
        recordPlacement(world, data, pos.asLong());
        if (placed.isIn(BlockTags.SAPLINGS)) {
            data.plantedRoots.add(pos.asLong());
            data.placedLogs.remove(pos.asLong());
        } else if (placed.isIn(BlockTags.LOGS)) {
            data.placedLogs.add(pos.asLong());
            data.plantedRoots.remove(pos.asLong());
        } else {
            data.plantedRoots.remove(pos.asLong());
            data.placedLogs.remove(pos.asLong());
        }
        data.markDirty();
        UUID id = warningHabitat(world, pos);
        if (id == null || !shouldWarn(world, player.getUuid(), id, world.getTime())) return;
        player.sendMessage(Text.literal(PLACEMENT_WARNING), true);
        boolean first = CHAT_WARNED
                .computeIfAbsent(world, w -> new HashMap<>())
                .computeIfAbsent(player.getUuid(), p -> new HashSet<>())
                .add(id);
        if (first && player instanceof ServerPlayerEntity server)
            server.sendMessage(Text.literal(PLACEMENT_WARNING), false);
    }

    @Nullable
    private static UUID warningHabitat(ServerWorld world, BlockPos pos) {
        UUID active = colonyAt(world, pos);
        if (active != null) return active;
        // An opened dam can leave an inhabited lodge. Dismantling the pond does not erase the habitat warning.
        for (var c : state(world).colonies.values())
            if (horizontalSquared(c.anchor, pos) <= HABITAT_RADIUS * HABITAT_RADIUS) {
                if (loaded(world, c.lodge) && world.getBlockState(c.lodge).isOf(BeaverStructures.LODGE)) return c.id;
                if (!world.getEntitiesByClass(
                                dev.riversandroots.beaver.BeaverEntity.class,
                                new net.minecraft.util.math.Box(c.anchor).expand(HABITAT_RADIUS, 16, HABITAT_RADIUS),
                                b -> b.isAlive() && c.id.equals(b.colonyId()))
                        .isEmpty()) return c.id;
            }
        return null;
    }

    private static void recordPlacement(ServerWorld world, BeaverEngineeringState data, long pos) {
        if (data.playerPlaced.size() >= BeaverEngineeringState.MAX_PLACED && !data.playerPlaced.contains(pos)) {
            int pruned = data.pruneClearedPlacements(world);
            if (pruned > 0)
                RiversAndRoots.LOGGER.info(
                        "Pruned {} stale beaver build-protection records in {}",
                        pruned,
                        world.getRegistryKey().getValue());
        }
        if (data.playerPlaced.size() < BeaverEngineeringState.MAX_PLACED) {
            data.playerPlaced.add(pos);
            return;
        }
        if (!data.placementOverflow)
            RiversAndRoots.LOGGER.warn(
                    "Beaver build-protection records are full in {} ({} placed blocks). Beaver construction is paused"
                            + " there until records free up, so player builds stay safe.",
                    world.getRegistryKey().getValue(),
                    data.playerPlaced.size());
        data.placementOverflow = true;
    }

    /**
     * Called for every successful server block change. A recorded player placement that has become air is no longer
     * a player build, whatever removed it. Before this, records only shrank when a player mined the block, so they
     * filled up over time and permanently paused beaver construction in the dimension.
     */
    public static void blockStateChanged(ServerWorld world, BlockPos pos) {
        if (!world.getBlockState(pos).isAir()) return;
        var data = state(world);
        if (data.playerPlaced.isEmpty() || !data.forgetPlacement(pos.asLong())) return;
        if (data.placementOverflow
                && data.playerPlaced.size() < BeaverEngineeringState.MAX_PLACED - OVERFLOW_RESUME_MARGIN) {
            data.placementOverflow = false;
            RiversAndRoots.LOGGER.info(
                    "Beaver build-protection records in {} have room again; beaver construction resumes.",
                    world.getRegistryKey().getValue());
        }
    }

    public static void recordPlayerBreak(ServerWorld world, BlockPos pos) {
        BeaverTreeEligibilityCache.blockChanged(world, pos);
        BeaverRiverCondition.invalidate(world, pos);
        var data = state(world);
        long key = pos.asLong();
        retainingBlockChanged(world, pos);
        boolean changed = data.playerPlaced.remove(key);
        changed |= data.plantedRoots.remove(key);
        changed |= data.placedLogs.remove(key);
        if (changed) data.markDirty();
    }
    /** Retire provenance only after an authorised autonomous removal actually succeeds. */
    public static void recordBeaverRemoval(ServerWorld world, BlockPos pos) {
        recordPlayerBreak(world, pos);
    }
    /** A beaver replacement ends the previous planting record; later player edits are recorded anew. */
    static void clearSupersededRestorationRecord(BeaverEngineeringState data, BlockPos pos) {
        long key = pos.asLong();
        data.playerPlaced.remove(key);
        data.plantedRoots.remove(key);
        data.placedLogs.remove(key);
    }
    /** Public for deterministic warning-behaviour verification; successful placements call this internally. */
    public static boolean shouldWarn(ServerWorld world, UUID player, UUID colony, long now) {
        var byPlayer =
                WARNINGS.computeIfAbsent(world, w -> new HashMap<>()).computeIfAbsent(player, p -> new HashMap<>());
        Long previous = byPlayer.get(colony);
        if (previous != null && now >= previous && now - previous < 200) return false;
        byPlayer.put(colony, now);
        return true;
    }

    static boolean loaded(ServerWorld world, BlockPos pos) {
        return world.isInBuildLimit(pos)
                && world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    private static boolean griefing(ServerWorld world) {
        return world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
    }

    static boolean permitted(ServerWorld world, BlockPos pos, @Nullable UUID colony) {
        if (!griefing(world)
                || !loaded(world, pos)
                || !world.getWorldBorder().contains(pos)
                || state(world).placementOverflow) return false;
        if (isProtectedMaterial(world.getBlockState(pos))) return false;
        if (world.getServer().isDedicated() && world.getRegistryKey() == World.OVERWORLD) {
            int radius = world.getServer().getSpawnProtectionRadius();
            BlockPos spawn = world.getSpawnPos();
            if (Math.max(Math.abs(pos.getX() - spawn.getX()), Math.abs(pos.getZ() - spawn.getZ())) <= radius)
                return false;
        }
        return ALLOW_CHANGE.invoker().allow(world, pos, colony);
    }

    static boolean knownPlayerBuild(ServerWorld world, BlockPos pos) {
        return knownPlayerBuild(world, pos, false);
    }

    private static boolean knownPlayerBuild(ServerWorld world, BlockPos pos, boolean fresh) {
        if (!loaded(world, pos)) return true;
        BlockState block = world.getBlockState(pos);
        // This also handles survey tables placed by older releases: their old
        // ledger entry must not reserve a bank or poison nearby tree detection.
        if (surveyEquipment(block)) return false;
        if (constructedMaterial(world, block, fresh)) return true;
        var data = state(world);
        if (!data.playerPlaced.contains(pos.asLong())) return false;
        // Soil shaping and planting are restoration, unless part of a recognisable building.
        if (restorationMaterial(block)) return nearConstructedArea(world, pos);
        if (block.isIn(BlockTags.LOGS) && !data.placedLogs.contains(pos.asLong()) && naturalTreeRoot(world, pos, fresh))
            return false;
        return true;
    }

    private static boolean constructedMaterial(ServerWorld world, BlockState s, boolean fresh) {
        return BeaverTreeEligibilityCache.constructed(world, s, fresh, () -> constructedMaterialUncached(s));
    }

    private static boolean constructedMaterialUncached(BlockState s) {
        if (surveyEquipment(s)) return false;
        if (s.isOf(BeaverStructures.DAM)
                || s.isOf(BeaverStructures.DAM_OPENING)
                || s.isOf(BeaverStructures.REINFORCED_MUD)
                || s.isOf(BeaverStructures.ACCESS_RAMP)
                || s.isOf(BeaverStructures.LODGE)
                || s.isOf(BeaverStructures.POND_WATER)
                || s.hasBlockEntity()
                || s.emitsRedstonePower()
                || s.isIn(BlockTags.PLANKS)
                || s.isIn(BlockTags.FENCES)
                || s.isIn(BlockTags.FENCE_GATES)
                || s.isIn(BlockTags.WALLS)
                || s.isIn(BlockTags.DOORS)
                || s.isIn(BlockTags.TRAPDOORS)) return true;
        String name = Registries.BLOCK.getId(s.getBlock()).getPath();
        return name.contains("bricks")
                || name.contains("cobblestone")
                || name.equals("smooth_stone")
                || name.contains("concrete")
                || name.contains("glass")
                || name.contains("polished")
                || name.contains("rail")
                || name.contains("redstone")
                || name.contains("piston")
                || name.contains("slab")
                || name.contains("stairs");
    }

    private static boolean restorationMaterial(BlockState s) {
        return naturalSoil(s)
                || s.isIn(BlockTags.SAPLINGS)
                || s.isIn(BlockTags.LEAVES)
                || s.isOf(Blocks.WATER)
                || isLightVegetation(s);
    }
    /** Dry habitat plants are clearable even when vanilla will not replace them with an item. */
    public static boolean isLightVegetation(BlockState s) {
        return !isProtectedMaterial(s)
                && !s.isIn(BlockTags.LOGS)
                && s.getFluidState().isEmpty()
                && (s.isAir()
                        || s.isReplaceable()
                        || s.getBlock() instanceof PlantBlock
                        || s.isIn(BlockTags.FLOWERS)
                        || s.isIn(BlockTags.SAPLINGS)
                        || s.isIn(BlockTags.LEAVES)
                        || s.isOf(Blocks.SUGAR_CANE));
    }
    /** Also recognises old player-grown trunks whose sapling records predate explicit tree tracking. */
    private static boolean naturalTreeRoot(ServerWorld world, BlockPos pos, boolean fresh) {
        BlockState trunk = world.getBlockState(pos);
        if (!trunk.isIn(BlockTags.LOGS)
                || trunk.contains(net.minecraft.state.property.Properties.AXIS)
                        && trunk.get(net.minecraft.state.property.Properties.AXIS) != Direction.Axis.Y) return false;
        BlockPos root = pos;
        for (int n = 0;
                n < 2
                        && loaded(world, root.down())
                        && world.getBlockState(root.down()).isIn(BlockTags.LOGS);
                n++) root = root.down();
        if (pos.getY() - root.getY() > 1
                || !loaded(world, root.down())
                || !naturalSoil(world.getBlockState(root.down()))) return false;
        var data = state(world);
        if (data.placedLogs.contains(root.asLong()) || data.placedLogs.contains(pos.asLong())) return false;
        return treeCanopy(world, root, fresh);
    }

    public static boolean isProtectedNaturalTarget(ServerWorld world, BlockPos pos) {
        return !canGnaw(world, pos);
    }
    /** Read-only selection reuses environmental evidence; permission checks remain live. */
    public static boolean canGnaw(ServerWorld world, BlockPos pos) {
        return canGnaw(world, pos, false);
    }
    /** Every actual gnaw bypasses both caches, including the final whole-tree cut. */
    public static boolean canGnawFresh(ServerWorld world, BlockPos pos) {
        AiDiagnostics.increment(world, "beaver.tree.revalidate");
        return canGnaw(world, pos, true);
    }

    private static boolean canGnaw(ServerWorld world, BlockPos pos, boolean fresh) {
        if (!permitted(world, pos, null) || knownPlayerBuild(world, pos, fresh)) return false;
        BlockState target = world.getBlockState(pos);
        if (!target.isIn(BlockTags.LOGS)
                || Registries.BLOCK.getId(target.getBlock()).getPath().startsWith("stripped_")) return false;
        if (target.contains(net.minecraft.state.property.Properties.AXIS)
                && target.get(net.minecraft.state.property.Properties.AXIS) != Direction.Axis.Y) return false;
        BlockPos root = pos;
        for (int n = 0;
                n < 2
                        && loaded(world, root.down())
                        && world.getBlockState(root.down()).isIn(BlockTags.LOGS);
                n++) root = root.down();
        if (pos.getY() - root.getY() > 1
                || !loaded(world, root.down())
                || !naturalSoil(world.getBlockState(root.down()))) return false;
        return treeCanopy(world, root, fresh);
    }

    private static boolean treeCanopy(ServerWorld world, BlockPos root, boolean fresh) {
        return BeaverTreeEligibilityCache.canopy(world, root, fresh, () -> scanTreeCanopy(world, root, fresh));
    }

    private static BeaverTreeEligibilityCache.Scan scanTreeCanopy(ServerWorld world, BlockPos root, boolean fresh) {
        long started = AiDiagnostics.start(world);
        int scanned = 0;
        AiDiagnostics.increment(world, "beaver.tree.scan");
        // Preserve the original footprint and its permissive unloaded-corner
        // rule. Chunk-load notifications invalidate hints when new evidence appears.
        boolean canopy = false, cacheable = true;
        var data = state(world);
        BlockPos.Mutable cursor = new BlockPos.Mutable();
        try {
            for (int dx = -2; dx <= 2; dx++)
                for (int dz = -2; dz <= 2; dz++)
                    for (int dy = 0; dy <= dev.riversandroots.beaver.BeaverTreeFelling.MAX_HEIGHT; dy++) {
                        BlockPos q = cursor.set(root.getX() + dx, root.getY() + dy, root.getZ() + dz);
                        if (!loaded(world, q)) continue;
                        BlockState nearby = world.getBlockState(q);
                        scanned++;
                        if (nearby.isOf(dev.riversandroots.beaver.BeaverContent.FORAGE_CACHE)
                                || nearby.isOf(BeaverStructures.STOCKPILE)
                                || surveyEquipment(nearby)) continue;
                        // An old colony's clearance exception can change when its phase
                        // changes, even with no block edit. Such scans are never cached.
                        if (engineeredClearanceMaterial(nearby)) cacheable = false;
                        if (constructedMaterial(world, nearby, fresh)
                                        && !ownedClearanceNeighbour(world, root, q, nearby)
                                || data.placedLogs.contains(q.asLong()))
                            return new BeaverTreeEligibilityCache.Scan(false, cacheable);
                        if (nearby.isIn(BlockTags.LEAVES)) canopy = true;
                    }
            return new BeaverTreeEligibilityCache.Scan(canopy, cacheable);
        } finally {
            AiDiagnostics.add(world, "beaver.tree.cells", scanned);
            AiDiagnostics.finish(world, "beaver.tree.scan_time", started);
        }
    }

    private static boolean engineeredClearanceMaterial(BlockState state) {
        return state.isOf(BeaverStructures.DAM)
                || state.isOf(BeaverStructures.DAM_OPENING)
                || state.isOf(BeaverStructures.REINFORCED_MUD)
                || state.isOf(BeaverStructures.ACCESS_RAMP)
                || state.isOf(BeaverStructures.LODGE);
    }
    /**
     * A partly built old colony may have timbers beside a newly required interior
     * tree. Its own exact completed work is not a player building. This exception
     * only admits tree gnawing: permissions for every felled tree part still apply,
     * and the surrounding structure is never changed by the felling transaction.
     */
    private static boolean ownedClearanceNeighbour(ServerWorld world, BlockPos root, BlockPos pos, BlockState actual) {
        if (!engineeredClearanceMaterial(actual)) return false;
        var data = state(world);
        if (data.playerPlaced.contains(pos.asLong())) return false;
        long column = BeaverClearanceArea.column(root);
        for (var c : data.colonies.values()) {
            if (c.phase != BeaverEngineeringState.Phase.BUILDING
                    || c.clearanceAreaRevision != BeaverClearanceArea.REVISION
                    || c.clearanceAreaInvalid
                    || !BeaverClearanceArea.near(c, column)) continue;
            if (c.clearanceColumnLookup == null) c.clearanceColumnLookup = new HashSet<>(c.clearanceColumns);
            if (!c.clearanceColumnLookup.contains(column)) continue;
            // Construction cannot advance while these roots are being cleared,
            // so an old completed prefix is indexed once, not for every leaf/log.
            if (c.clearanceBuiltWork == null
                    || c.clearanceBuiltWorkIndex != c.workIndex
                    || c.clearanceBuiltWorkSize != c.work.size()) {
                Map<Long, BlockState> completed = new HashMap<>();
                for (int i = 0; i < Math.min(c.workIndex, c.work.size()); i++) {
                    var work = c.work.get(i);
                    if (!work.state().isAir()) completed.put(work.pos().asLong(), work.state());
                }
                c.clearanceBuiltWork = completed;
                c.clearanceBuiltWorkIndex = c.workIndex;
                c.clearanceBuiltWorkSize = c.work.size();
            }
            BlockState recorded = c.clearanceBuiltWork.get(pos.asLong());
            if (recorded != null && recorded.isOf(BeaverStructures.REINFORCED_MUD))
                recorded = BeaverReinforcedMudBlock.withCover(recorded, world, pos);
            if (actual.equals(recorded)) return true;
        }
        return false;
    }
    /** Narrow path exception: two eligible wooden obstructions at most, after failed alternate routes. */
    public static boolean tryClearAccess(
            ServerWorld world, UUID id, LivingEntity beaver, BlockPos obstacle, int failedPaths) {
        var data = state(world);
        var c = data.colonies.get(id);
        if (c == null
                || failedPaths < 3
                || c.accessCleared >= 2
                || world.getTime() - c.lastAccessClear < 100
                || beaver.getWorld() != world
                || !beaver.isAlive()
                || beaver.squaredDistanceTo(Vec3d.ofCenter(obstacle)) > 9
                || !permitted(world, obstacle, id)) return false;
        BlockState s = world.getBlockState(obstacle);
        if (s.hasBlockEntity()
                || s.emitsRedstonePower()
                || !(s.isIn(BlockTags.LOGS) || s.isIn(BlockTags.FENCES))
                || nearConstructedArea(world, obstacle)) return false;
        BlockPos essential = lodge(world, id);
        WorkTarget work = nextWork(world, id);
        if (work != null && horizontalSquared(obstacle, work.pos()) <= 8 * 8) essential = work.pos();
        if (essential == null) return false;
        if (horizontalSquared(obstacle, essential) > 8 * 8
                || horizontalSquared(beaver.getBlockPos(), essential) > 20 * 20) return false;
        if (beaver instanceof PathAwareEntity mob) {
            var route = mob.getNavigation().findPathTo(essential, 1);
            // A shared-budget deferral proves nothing about reachability and
            // must never authorise destruction of a possible access obstacle.
            if (beaver instanceof dev.riversandroots.beaver.BeaverEntity worker && worker.pathSearchDeferred())
                return false;
            if (route != null && route.reachesTarget()) return false;
        }
        if (world.breakBlock(obstacle, true, beaver)) {
            data.playerPlaced.remove(obstacle.asLong());
            data.placedLogs.remove(obstacle.asLong());
            data.plantedRoots.remove(obstacle.asLong());
            c.engineeringStarted = true;
            c.accessCleared++;
            c.lastAccessClear = world.getTime();
            data.markDirty();
            return true;
        }
        return false;
    }

    private static boolean nearConstructedArea(ServerWorld world, BlockPos center) {
        int alignedLogs = 0;
        for (int dx = -3; dx <= 3; dx++)
            for (int dz = -3; dz <= 3; dz++)
                for (int dy = -2; dy <= 3; dy++) {
                    BlockPos p = center.add(dx, dy, dz);
                    if (!loaded(world, p)) return true;
                    BlockState s = world.getBlockState(p);
                    if (s.isOf(dev.riversandroots.beaver.BeaverContent.FORAGE_CACHE)
                            || s.isOf(BeaverStructures.STOCKPILE)
                            || surveyEquipment(s)) continue;
                    if (s.hasBlockEntity()
                            || s.emitsRedstonePower()
                            || s.isIn(BlockTags.PLANKS)
                            || s.isIn(BlockTags.DOORS)
                            || s.isIn(BlockTags.TRAPDOORS)
                            || s.isIn(BlockTags.WALLS)) return true;
                    String name = Registries.BLOCK.getId(s.getBlock()).getPath();
                    if (name.contains("bricks")
                            || name.contains("cobblestone")
                            || name.equals("smooth_stone")
                            || name.contains("glass")
                            || name.contains("concrete")
                            || name.contains("stairs")
                            || name.contains("slab")
                            || name.contains("polished")
                            || name.contains("rail")) return true;
                    if (dy == 0 && s.isIn(BlockTags.LOGS) && ++alignedLogs >= 5) return true;
                }
        return false;
    }

    public static boolean isNaturalSubstrate(BlockState s) {
        return naturalSoil(s);
    }

    private static boolean surveyEquipment(BlockState state) {
        return state.isOf(RestorationContent.RIVER_SURVEY_TABLE);
    }
    /** Material immunity is independent of the player-placement ledger and tag membership. */
    public static boolean isProtectedMaterial(BlockState state) {
        if (surveyEquipment(state) || state.hasBlockEntity() || state.emitsRedstonePower()) return true;
        // Still water has high vanilla blast resistance but is not a strong solid
        // structure. Waterlogged masonry is deliberately not covered by this exemption.
        if (state.isOf(Blocks.WATER) || state.isOf(BeaverStructures.POND_WATER)) return false;
        return state.getBlock().getBlastResistance() >= PROTECTED_BLAST_RESISTANCE;
    }
    /** Shared permission and provenance check for new autonomous mutation paths. */
    public static boolean canAlterNaturalBlock(ServerWorld world, BlockPos pos, @Nullable UUID colony) {
        return permitted(world, pos, colony)
                && !knownPlayerBuild(world, pos)
                && !state(world).placedLogs.contains(pos.asLong());
    }

    public static boolean wasPlayerPlaced(ServerWorld world, BlockPos pos) {
        return loaded(world, pos)
                && !surveyEquipment(world.getBlockState(pos))
                && state(world).playerPlaced.contains(pos.asLong());
    }
    /** Tree felling has no path-clearing exception and keeps individually placed foliage. */
    public static boolean canFellTreePart(ServerWorld world, BlockPos pos) {
        return canAlterNaturalBlock(world, pos, null)
                && (!world.getBlockState(pos).isIn(BlockTags.LEAVES) || !wasPlayerPlaced(world, pos));
    }
    /** Final felling transaction must not trust a cached planning classification. */
    public static boolean canFellTreePartFresh(ServerWorld world, BlockPos pos) {
        return permitted(world, pos, null)
                && !knownPlayerBuild(world, pos, true)
                && !state(world).placedLogs.contains(pos.asLong())
                && (!world.getBlockState(pos).isIn(BlockTags.LEAVES) || !wasPlayerPlaced(world, pos));
    }

    static boolean naturalSoil(BlockState s) {
        return s.isIn(BlockTags.DIRT)
                || s.isOf(Blocks.MUD)
                || s.isOf(BeaverStructures.REINFORCED_MUD)
                || s.isOf(Blocks.MUDDY_MANGROVE_ROOTS)
                || s.isOf(Blocks.SAND)
                || s.isOf(Blocks.GRAVEL);
    }
}
