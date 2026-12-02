package dev.riversandroots.fishery;

import dev.riversandroots.network.TransportHubPayload;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.*;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** Direct cached route discovery runs alongside the table's optional background river survey. */
public final class TransportHubBlockEntity extends BlockEntity {
    /** The hub's ecological context survey; route discovery itself reaches the full delivery range. */
    public static final int SURVEY_RANGE = 320;

    private UUID generation = UUID.randomUUID();

    @Nullable
    private BlockPos seed;

    @Nullable
    private RiverSection section;

    @Nullable
    private ConnectedRiverScanner scanner;

    private long lastRequest = Long.MIN_VALUE;
    private int progress;
    private boolean resurveyRequested;
    private boolean queuedNetwork;
    private List<TransportRoutePlanner.Endpoint> terminals = List.of();

    @Nullable
    private TransportRoutePlanner planner;

    private long routesRevision, plannerRevision = -1;
    private String notice = "Open the chart desk to survey connected water and plan deliveries.";

    public TransportHubBlockEntity(BlockPos pos, BlockState state) {
        super(RiverDeliveryContent.HUB_ENTITY, pos, state);
    }

    public UUID generationId() {
        return generation;
    }

    @Nullable
    public RiverSection section() {
        return section;
    }

    public boolean scanning() {
        return scanner != null;
    }

    boolean hasPlanningWork() {
        return scanning()
                || queuedNetwork
                || planner != null && world instanceof ServerWorld server && planner.hasWork(server);
    }

    public int progress() {
        return progress;
    }

    public String notice() {
        if (terminals.size() < 2)
            return "The Transport Hub is a planning desk. Routes connect two Delivery Landings placed in the river; supply a worker at each landing to handle cargo.";
        if (queuedNetwork)
            return "Waiting for another river search to finish. This area is queued and will continue automatically.";
        if (planner != null && world instanceof ServerWorld server) {
            if (planner.searching(server))
                return "Tracing connected water between the landings. Found routes appear immediately and are cached.";
            if (planner.candidates(server).isEmpty())
                return "No clear route found. Check the marked fronts, matching water levels and loaded water within range. Opening a passage automatically retries the cached search.";
            return planner.limited()
                    ? "Routes found in the checked area are cached. Some distant connections reached the safe search limit."
                    : "Routes cached. Click a route line to choose its direction, then Link route.";
        }
        return notice;
    }

    public void requestSurvey(boolean force) {
        if (!(world instanceof ServerWorld server) || isRemoved() || scanner != null) return;
        planNetwork(TransportHubManager.terminals(server, pos));
        if (force && planner != null) planner.refreshAll(server);
        // Terrain changes are watched by the route graph. Reopening a desk does not resurvey the basin.
        if (!force && !resurveyRequested && section != null) return;
        long now = server.getTime();
        if (lastRequest != Long.MIN_VALUE
                && now >= lastRequest
                && now - lastRequest < (force || resurveyRequested ? 40 : 600)) return;
        // A planning desk can sit back from the bank. Its actual docks are better entrances than a closer ornamental
        // pond.
        BlockPos entrance = TransportHubManager.terminals(server, pos).stream()
                .map(RiverDeliveryLandingBlockEntity::launchWater)
                .filter(p -> FisheryManager.navigableSurface(server, p))
                .min(Comparator.comparingDouble(p -> p.getSquaredDistance(pos)))
                .orElse(null);
        if (entrance == null && seed != null && FisheryManager.navigableSurface(server, seed)) entrance = seed;
        lastRequest = now;
        progress = 0;
        resurveyRequested = false;
        notice = "Surveying the landings' connected river water...";
        scanner = ConnectedRiverScanner.forTransport(server, pos, entrance, SURVEY_RANGE, section);
    }

    int stepSurvey(int budget) {
        if (scanner == null) return 0;
        int used = scanner.step(budget);
        progress = Math.min(95, 5 + scanner.visitedWaterCells() / 16);
        if (scanner.isDone()) {
            section = scanner.result();
            scanner = null;
            progress = 100;
            if (!section.water().isEmpty()) {
                seed = section.seed();
                markDirty();
            }
            notice = section.water().isEmpty()
                    ? "No river found. Place the hub within 12 blocks of exposed freshwater."
                    : section.capacityLimited()
                            ? "Partial basin surveyed. Local routes within the observed water remain available; use a nearer desk for more distant reaches."
                            : section.missingColumns() > 0
                                    ? "Survey includes a loaded frontier. Explore the route normally to reveal more water."
                                    : "Finding connected routes between nearby landings. Click a route line to choose it.";
        }
        return used;
    }
    /** Names and cargo do not invalidate geometry; identities, facing and installed range do. */
    void planNetwork(List<RiverDeliveryLandingBlockEntity> landings) {
        var next = landings.stream()
                .limit(TransportHubPayload.MAX_LANDINGS)
                .map(l -> new TransportRoutePlanner.Endpoint(
                        l.getPos(), l.generationId(), l.launchWater(), l.maxRouteSteps()))
                .sorted(Comparator.comparingLong(e -> e.pos().asLong()))
                .toList();
        if (next.equals(terminals) && planner != null) {
            if (world instanceof ServerWorld server) TransportHubManager.keepNetwork(server, planner);
            return;
        }
        boolean changed = !next.equals(terminals);
        terminals = next;
        if (changed) resurveyRequested = section != null;
        planner = world instanceof ServerWorld server ? TransportHubManager.network(server, terminals, this) : null;
        queuedNetwork = planner == null && world instanceof ServerWorld;
        plannerRevision = -1;
        ++routesRevision;
    }

    void dropPlanner(TransportRoutePlanner removed) {
        if (planner == removed) {
            planner = null;
            queuedNetwork = false;
            plannerRevision = -1;
            ++routesRevision;
        }
    }

    @Nullable
    TransportRoutePlanner planner() {
        return planner;
    }

    List<TransportHubPayload.RouteView> candidateRoutes() {
        if (planner == null || !(world instanceof ServerWorld server)) return List.of();
        var result = planner.candidates(server);
        syncRouteRevision();
        return result;
    }

    int routesChecked() {
        return planner == null ? 0 : planner.checked();
    }

    int routesTotal() {
        return terminals.size() * (terminals.size() - 1) / 2;
    }

    boolean routePlanning() {
        return queuedNetwork || planner != null && world instanceof ServerWorld server && planner.searching(server);
    }

    long routesRevision() {
        syncRouteRevision();
        return routesRevision;
    }

    private void syncRouteRevision() {
        if (planner != null && planner.revision() != plannerRevision) {
            plannerRevision = planner.revision();
            ++routesRevision;
        }
    }
    /** Existing linked-route overlays can reuse the same graph result instead of starting another search. */
    List<BlockPos> plannedRoute(BlockPos start, BlockPos end, int range) {
        if (!(world instanceof ServerWorld server)) return List.of();
        if (planner == null) planNetwork(TransportHubManager.terminals(server, pos));
        return planner == null ? List.of() : planner.exactRoute(server, start, end, range);
    }

    /** Whether the route cache has seen this cell as navigable water; never reads or loads terrain. */
    boolean knownWater(BlockPos cell) {
        return planner != null && planner.knownWater(cell);
    }

    boolean routePending(BlockPos start, BlockPos end, int range) {
        return planner == null
                || !(world instanceof ServerWorld server)
                || planner.routePending(server, start, end, range);
    }

    void invalidateRoute(BlockPos changedCell) {
        if (planner != null && world instanceof ServerWorld server) {
            planner.recheckCell(server, changedCell);
            syncRouteRevision();
        }
    }

    int stepPlanning(int budget) {
        if (!(world instanceof ServerWorld server)) return 0;
        int limit = Math.clamp(budget, 0, TransportRoutePlanner.MAX_SLICE), used = 0;
        if (queuedNetwork && limit > 0) {
            planner = TransportHubManager.network(server, terminals, this);
            queuedNetwork = planner == null;
            if (planner != null) {
                plannerRevision = -1;
                ++routesRevision;
            }
        }
        if (planner != null && planner.hasWork(server)) {
            int allowance = scanning() ? Math.max(1, limit - limit / 4) : limit;
            used = planner.step(server, Math.min(limit, allowance));
            syncRouteRevision();
        }
        if (scanning() && used < limit) used += stepSurvey(limit - used);
        return used;
    }

    public static void tick(World world, BlockPos pos, BlockState state, TransportHubBlockEntity hub) {
        if (world instanceof ServerWorld server) TransportHubManager.touchHub(server, hub);
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.writeNbt(nbt, lookup);
        nbt.putUuid("TransportHubGeneration", generation);
        if (seed != null) nbt.putLong("TransportSurveySeed", seed.asLong());
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.readNbt(nbt, lookup);
        generation =
                nbt.containsUuid("TransportHubGeneration") ? nbt.getUuid("TransportHubGeneration") : UUID.randomUUID();
        seed = nbt.contains("TransportSurveySeed", NbtElement.LONG_TYPE)
                ? BlockPos.fromLong(nbt.getLong("TransportSurveySeed"))
                : null;
        if (seed != null && seed.getSquaredDistance(pos) > 512L * 512) seed = null;
        section = null;
        scanner = null;
        progress = 0;
        lastRequest = Long.MIN_VALUE;
        terminals = List.of();
        planner = null;
        plannerRevision = -1;
        resurveyRequested = false;
        queuedNetwork = false;
        ++routesRevision;
    }

    @Override
    public void removeFromCopiedStackNbt(NbtCompound nbt) {
        super.removeFromCopiedStackNbt(nbt);
        nbt.remove("TransportHubGeneration");
        nbt.remove("TransportSurveySeed");
    }
}
