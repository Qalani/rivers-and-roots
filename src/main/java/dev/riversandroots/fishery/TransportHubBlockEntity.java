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

    /** Wagon Depots are planned by this hub alone; their roads are not shared with other hubs' river caches. */
    private List<TransportRoutePlanner.Endpoint> depots = List.of();

    @Nullable
    private LandRoutePlanner landPlanner;

    private long routesRevision, plannerRevision = -1, landRevision = -1;
    private List<TransportHubPayload.RouteView> combined = List.of(),
            combinedRivers = List.of(),
            combinedRoads = List.of();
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
                || planner != null && world instanceof ServerWorld server && planner.hasWork(server)
                || landPlanner != null && world instanceof ServerWorld landWorld && landPlanner.hasWork(landWorld);
    }

    public int progress() {
        return progress;
    }

    public String notice() {
        if (terminals.size() < 2 && depots.size() < 2)
            return "The Transport Hub is a planning desk. Routes connect two Delivery Landings placed in the river, or two Wagon Depots on open ground; supply a worker at each stop to handle cargo.";
        if (terminals.size() < 2 && landPlanner != null && world instanceof ServerWorld landWorld) {
            if (landPlanner.searching(landWorld))
                return "Tracing open ground between the Wagon Depots. Found roads appear immediately and are cached.";
            if (landPlanner.candidates(landWorld).isEmpty())
                return "No clear overland route found. Check each depot's marked front, the ground between them and that it is loaded and within range. Wagons climb or drop one block at a time and cannot ford water.";
            return "Roads cached. Click a route line to choose its direction, then Link route.";
        }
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
        if (force && landPlanner != null) landPlanner.refreshAll(server);
        // A desk planning only Wagon Depots has no river to survey.
        if (terminals.isEmpty() && !depots.isEmpty()) {
            progress = 100;
            return;
        }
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
    void planNetwork(List<RiverDeliveryLandingBlockEntity> all) {
        var stops = all.stream().limit(TransportHubPayload.MAX_LANDINGS).toList();
        var nextDepots = stops.stream()
                .filter(RiverDeliveryLandingBlockEntity::land)
                .map(l -> new TransportRoutePlanner.Endpoint(
                        l.getPos(), l.generationId(), l.launchWater(), l.maxRouteSteps()))
                .sorted(Comparator.comparingLong(e -> e.pos().asLong()))
                .toList();
        if (!nextDepots.equals(depots) || landPlanner == null && nextDepots.size() >= 2) {
            depots = nextDepots;
            landPlanner = depots.size() >= 2 ? new LandRoutePlanner(depots) : null;
            landRevision = -1;
            ++routesRevision;
        }
        var landings = stops.stream().filter(l -> !l.land()).toList();
        var next = landings.stream()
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

    /** River and road candidates together; the same list is returned until either planner publishes again. */
    List<TransportHubPayload.RouteView> candidateRoutes() {
        if (!(world instanceof ServerWorld server)) return List.of();
        var rivers = planner == null ? List.<TransportHubPayload.RouteView>of() : planner.candidates(server);
        var roads = landPlanner == null ? List.<TransportHubPayload.RouteView>of() : landPlanner.candidates(server);
        syncRouteRevision();
        if (roads.isEmpty()) return rivers;
        if (rivers.isEmpty()) return roads;
        if (rivers != combinedRivers || roads != combinedRoads) {
            List<TransportHubPayload.RouteView> both = new ArrayList<>(rivers);
            both.addAll(roads);
            combined = List.copyOf(both);
            combinedRivers = rivers;
            combinedRoads = roads;
        }
        return combined;
    }

    int routesChecked() {
        return (planner == null ? 0 : planner.checked()) + (landPlanner == null ? 0 : landPlanner.checked());
    }

    int routesTotal() {
        return terminals.size() * (terminals.size() - 1) / 2 + depots.size() * (depots.size() - 1) / 2;
    }

    boolean routePlanning() {
        if (!(world instanceof ServerWorld server)) return false;
        return queuedNetwork
                || planner != null && planner.searching(server)
                || landPlanner != null && landPlanner.searching(server);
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
        if (landPlanner != null && landPlanner.revision() != landRevision) {
            landRevision = landPlanner.revision();
            ++routesRevision;
        }
    }
    /** Existing linked-route overlays can reuse the same graph result instead of starting another search. */
    List<BlockPos> plannedRoute(BlockPos start, BlockPos end, int range, boolean land) {
        if (!(world instanceof ServerWorld server)) return List.of();
        if (land) {
            if (landPlanner == null) planNetwork(TransportHubManager.terminals(server, pos));
            return landPlanner == null ? List.of() : landPlanner.exactRoute(server, start, end, range);
        }
        if (planner == null) planNetwork(TransportHubManager.terminals(server, pos));
        return planner == null ? List.of() : planner.exactRoute(server, start, end, range);
    }

    List<BlockPos> plannedRoute(BlockPos start, BlockPos end, int range) {
        return plannedRoute(start, end, range, false);
    }

    boolean routePending(BlockPos start, BlockPos end, int range, boolean land) {
        if (!(world instanceof ServerWorld server)) return true;
        if (land) return landPlanner == null || landPlanner.routePending(server, start, end, range);
        return planner == null || planner.routePending(server, start, end, range);
    }

    boolean routePending(BlockPos start, BlockPos end, int range) {
        return routePending(start, end, range, false);
    }

    void invalidateRoute(BlockPos changedCell, boolean land) {
        if (!(world instanceof ServerWorld server)) return;
        if (land && landPlanner != null) landPlanner.recheckCell(server, changedCell);
        else if (!land && planner != null) planner.recheckCell(server, changedCell);
        syncRouteRevision();
    }

    void invalidateRoute(BlockPos changedCell) {
        invalidateRoute(changedCell, false);
    }

    @Nullable
    LandRoutePlanner landPlanner() {
        return landPlanner;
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
        boolean roads = landPlanner != null && landPlanner.hasWork(server);
        if (planner != null && planner.hasWork(server)) {
            int allowance = scanning() ? Math.max(1, limit - limit / 4) : limit;
            // River and road searches share the hub's slice when both have work.
            if (roads) allowance = Math.max(1, allowance / 2);
            used = planner.step(server, Math.min(limit, allowance));
            syncRouteRevision();
        }
        if (roads && used < limit) {
            used += landPlanner.step(server, limit - used);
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
        depots = List.of();
        landPlanner = null;
        landRevision = -1;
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
