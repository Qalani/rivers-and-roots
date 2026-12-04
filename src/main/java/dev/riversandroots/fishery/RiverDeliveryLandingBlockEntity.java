package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.performance.AiWorkBudget;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.*;
import java.util.stream.IntStream;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.LockableContainerBlockEntity;
import net.minecraft.component.ComponentChanges;
import net.minecraft.component.ComponentMap;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventories;
import net.minecraft.inventory.Inventory;
import net.minecraft.inventory.SidedInventory;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.screen.PropertyDelegate;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** A physical landing owns up to five supplied hulls; every parcel has one real custodian. */
public final class RiverDeliveryLandingBlockEntity extends LockableContainerBlockEntity implements SidedInventory {
    public static final double ASSIGNMENT_RADIUS = 4.0;
    /** A cargo skiff's road keeps its hull, and a hair more, over open water. */
    static final double TRANSPORT_HALF = FisherySkiffEntity.TRANSPORT_DIMENSIONS.width() * .5 + .02;

    public enum AssignmentStatus {
        READY,
        BOAT_UNAVAILABLE,
        WRONG_HULL,
        NO_CREW,
        HAS_CARGO,
        ALREADY_ASSIGNED_HERE,
        ALREADY_ASSIGNED_ELSEWHERE,
        NO_FREE_BERTH,
        TOO_FAR,
        WRONG_WATER_LEVEL,
        NO_OPEN_WATER,
        APPROACH_BLOCKED
    }

    public record AssignmentCheck(AssignmentStatus status, @Nullable BlockPos berth, String message) {
        public boolean eligible() {
            return status == AssignmentStatus.READY;
        }
    }

    public enum Status {
        NO_ROUTE,
        NO_CREW,
        NO_BOAT,
        SURVEYING,
        NO_SURVEY,
        NO_WATER,
        READY,
        LOADING,
        OUTBOUND,
        UNLOADING,
        RETURNING,
        DESTINATION_UNAVAILABLE,
        DESTINATION_FULL,
        PAUSED,
        ROUTE_BLOCKED,
        NO_CARGO,
        WORKER_BUSY,
        BOAT_UNAVAILABLE,
        SOURCE_NO_CREW,
        DESTINATION_NO_CREW,
        DESTINATION_NO_BERTH,
        NO_MATCHING_CARGO,
        WORKER_PATH_BLOCKED,
        RETURN_LOADING,
        RECEIVED_CARGO_ONLY,
        ROUTE_CHANGE_PENDING,
        WAITING_FOR_TERRAIN
    }

    private enum Phase {
        HOME,
        LOADING,
        OUTBOUND,
        UNLOADING,
        RETURNING,
        HOME_UNLOADING,
        RETURN_LOADING
    }

    private static final int[] SLOTS = IntStream.range(0, 27).toArray();
    /** A Loading Crane swings this many whole stacks between storage and hold per cycle. */
    static final int CRANE_STACKS = 4, CRANE_CYCLE_TICKS = 20;

    private DefaultedList<ItemStack> inventory = DefaultedList.ofSize(27, ItemStack.EMPTY);
    private final DeliveryCargoLedger cargoLedger = new DeliveryCargoLedger(27);
    private UUID generation = UUID.randomUUID();
    @Nullable
    private UUID workerId, hubGeneration;

    @Nullable
    private UUID lastServedBoat;

    @Nullable
    private BlockPos boundTable, transportHub;
    /** Server time of the last tick with delivery work; chunks stay held for a short grace after it. */
    private long lastWorkTick = -1_000_000L;

    private static final long CHUNK_HOLD_GRACE = 1200;
    private static final EnumSet<Status> IDLE_STATUSES = EnumSet.of(
            Status.NO_CARGO,
            Status.NO_MATCHING_CARGO,
            Status.RECEIVED_CARGO_ONLY,
            Status.DESTINATION_FULL,
            Status.NO_ROUTE,
            Status.NO_BOAT,
            Status.NO_CREW,
            Status.SOURCE_NO_CREW,
            Status.DESTINATION_NO_CREW,
            Status.PAUSED);
    /** A stop runs one route per berth: the central one, plus one for each Fishery Dock or Hitching Post. */
    public static final int MAX_ROUTES = 5;

    /**
     * One route from this stop: where it goes, what it sends and brings back, and whether it is paused. Each route
     * has boats of its own, so a stop with docks can serve several destinations at once.
     */
    private static final class Line {
        @Nullable
        BlockPos destination;

        @Nullable
        UUID destinationGeneration;
        /** The destination's last known name, so this stop's menu can show it while that stop is unloaded. */
        String destinationName = "";
        /** A relink or release waiting for every boat on this route to be home and empty. */
        @Nullable
        BlockPos pendingDestination;

        @Nullable
        UUID pendingDestinationGeneration;

        boolean pendingClear;
        CargoFilter filter = CargoFilter.ANY;
        CargoFilter returnFilter = CargoFilter.ANY;
        boolean returnCargoEnabled, paused, returnAllRequested;
        Status idleStatus = Status.NO_ROUTE;

        boolean matches(@Nullable BlockPos candidate, @Nullable UUID id) {
            return candidate != null && candidate.equals(destination) && id != null && id.equals(destinationGeneration);
        }

        boolean pending() {
            return pendingDestination != null || pendingClear;
        }

        void unlink() {
            pendingClear = false;
            pendingDestination = null;
            pendingDestinationGeneration = null;
            destination = null;
            destinationName = "";
            destinationGeneration = null;
            idleStatus = Status.NO_ROUTE;
            returnAllRequested = false;
        }

        /** The first route keeps the keys a stop has always used, so older saves load and newer ones stay readable. */
        void write(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
            if (destination != null && destinationGeneration != null) {
                nbt.putLong("Destination", destination.asLong());
                nbt.putUuid("DestinationGeneration", destinationGeneration);
                if (!destinationName.isEmpty()) nbt.putString("DestinationName", destinationName);
            }
            if (!filter.any()) {
                nbt.put("DeliveryFilters", filter.write(lookup));
                // The first sample keeps the pre-1.30 tag readable by older versions.
                nbt.put("DeliveryFilter", filter.first().encode(lookup));
            }
            nbt.putBoolean("DeliveryReturnEnabled", returnCargoEnabled);
            if (!returnFilter.any()) {
                nbt.put("DeliveryReturnFilters", returnFilter.write(lookup));
                nbt.put("DeliveryReturnFilter", returnFilter.first().encode(lookup));
            }
            if (pendingDestination != null && pendingDestinationGeneration != null) {
                nbt.putLong("PendingDestination", pendingDestination.asLong());
                nbt.putUuid("PendingDestinationGeneration", pendingDestinationGeneration);
            }
            nbt.putBoolean("PendingClear", pendingClear);
            nbt.putBoolean("Paused", paused);
            nbt.putBoolean("ReturnAllRequested", returnAllRequested);
        }

        void read(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup, BlockPos pos, boolean land) {
            destination = nbt.contains("Destination", NbtElement.LONG_TYPE) && nbt.containsUuid("DestinationGeneration")
                    ? BlockPos.fromLong(nbt.getLong("Destination"))
                    : null;
            destinationGeneration = destination == null ? null : nbt.getUuid("DestinationGeneration");
            if (destination != null
                    && ((!land && destination.getY() != pos.getY())
                            || Math.abs((long) destination.getX() - pos.getX())
                                            + Math.abs((long) destination.getZ() - pos.getZ())
                                    > 324)) {
                destination = null;
                destinationGeneration = null;
            }
            destinationName = destination == null ? "" : nbt.getString("DestinationName");
            if (destinationName.length() > 120) destinationName = destinationName.substring(0, 120);
            filter = CargoFilter.read(nbt, "DeliveryFilters", "DeliveryFilter", lookup);
            returnCargoEnabled = nbt.getBoolean("DeliveryReturnEnabled");
            returnFilter = CargoFilter.read(nbt, "DeliveryReturnFilters", "DeliveryReturnFilter", lookup);
            pendingDestination = nbt.contains("PendingDestination", NbtElement.LONG_TYPE)
                            && nbt.containsUuid("PendingDestinationGeneration")
                    ? BlockPos.fromLong(nbt.getLong("PendingDestination"))
                    : null;
            pendingDestinationGeneration =
                    pendingDestination == null ? null : nbt.getUuid("PendingDestinationGeneration");
            pendingClear = nbt.getBoolean("PendingClear");
            paused = nbt.getBoolean("Paused");
            returnAllRequested = nbt.getBoolean("ReturnAllRequested") || nbt.getBoolean("ReturnRequested");
            idleStatus = destination == null ? Status.NO_ROUTE : Status.NO_BOAT;
        }
    }

    private final Line[] lines = {new Line(), new Line(), new Line(), new Line(), new Line()};
    private int depositTicks, deliveredTrips;

    @Nullable
    private FisheryManager.BindingSearch bindingSearch;

    private final LinkedHashMap<UUID, Journey> journeys = new LinkedHashMap<>();
    private final LinkedHashMap<UUID, Incoming> incoming = new LinkedHashMap<>();
    private DeliveryUpgrades.Layout layout = new DeliveryUpgrades.Layout(0, false, false, false);
    private long layoutTick = Long.MIN_VALUE;
    private List<BlockPos> liveBerths = List.of();

    private static final class Journey {
        final UUID boat;
        BlockPos home;
        /** Which of the stop's routes this boat runs. */
        int line;

        @Nullable
        BlockPos arrival;

        Phase phase = Phase.HOME;
        Status status = Status.NO_ROUTE;
        boolean returnRequested;
        List<BlockPos> route = List.of();

        @Nullable
        FisheryTrip trip;

        @Nullable
        RiverDeliveryTransfer transfer;

        @Nullable
        RiverDeliveryRoute search;

        /** A wagon route searched directly when no Transport Hub is available to plan it. Not saved. */
        @Nullable
        LandRouteSearch landSearch;

        float progress;
        int pickupSlot = -1, pickupTicks;
        ItemStack pickupItem = ItemStack.EMPTY;
        long searchRetryAt;
        boolean cyclePlanned, returnCargo, returnSnapshot, visitGreeted, outwardCargo, returnCargoAboard;
        CargoFilter cycleReturnFilter = CargoFilter.ANY;
        /** The boat itself while it crosses river nobody is near: its complete saved entity data. */
        @Nullable
        NbtCompound stowedBoat;

        float stowedSpeed = 1;
        /** Where the boat was last seen, so a hull saved into an unloaded chunk can be fetched back. */
        long lastBoatPos = Long.MIN_VALUE;

        DeliveryCargoBatch outboundBatch = new DeliveryCargoBatch(), returnBatch = new DeliveryCargoBatch();

        Journey(UUID boat, BlockPos home) {
            this.boat = boat;
            this.home = home.toImmutable();
        }
    }

    private record Incoming(UUID boat, BlockPos source, UUID generation, BlockPos berth) {}

    public record BoatView(UUID id, BlockPos berth, Status status, String phase, float travel, List<BlockPos> route) {}

    /** The menu's numbers for one route; each open menu reads the route its viewer picked. */
    public PropertyDelegate properties(java.util.function.IntSupplier route) {
        return new PropertyDelegate() {
            @Override
            public int size() {
                return RiverDeliveryScreenHandler.PROPERTY_COUNT;
            }

            @Override
            public void set(int index, int value) {}

            @Override
            public int get(int index) {
                int r = Math.clamp(route.getAsInt(), 0, MAX_ROUTES - 1);
                Line line = lines[r];
                BlockPos destination = line.destination;
                Journey j = primary(r);
                return switch (index) {
                    case 0 -> status(r).ordinal();
                    case 1 -> line.paused ? 1 : 0;
                    case 2 -> destination == null ? 0 : 1;
                    case 3 -> destination == null ? 0 : destination.getX() & 65535;
                    case 4 -> destination == null ? 0 : destination.getY();
                    case 5 -> destination == null ? 0 : destination.getZ() & 65535;
                    case 6 -> loadedWorker() != null ? 1 : 0;
                    case 7 -> loadedBoat() != null
                                    || journeys.values().stream().anyMatch(stowed -> stowed.stowedBoat != null)
                            ? 1
                            : 0;
                    case 8 -> j == null ? 0 : Math.max(0, j.route.size() - 1);
                    case 9 -> j == null || j.trip == null
                            ? 0
                            : (int) Math.round(Math.max(0, j.route.size() - 1)
                                    * (j.phase == Phase.RETURNING
                                            ? 1
                                                    - Math.clamp(
                                                            (j.progress - j.trip.returnStart())
                                                                    / (float) j.trip.returnTicks(),
                                                            0,
                                                            1)
                                            : Math.clamp(
                                                    (j.progress - j.trip.departure())
                                                            / (float) Math.max(
                                                                    1, j.trip.outwardTicks() + j.trip.pauseTicks()),
                                                    0,
                                                    1)));
                    case 10 -> canClearRoute(r) ? 1 : 0;
                    case 11 -> Math.min(32767, deliveredTrips);
                    case 12 -> destination == null ? 0 : destination.getX() >> 16;
                    case 13 -> destination == null ? 0 : destination.getZ() >> 16;
                    case 14 -> boatsOn(r);
                    case 15 -> berthPositions().size();
                    case 16 -> maxRouteSteps();
                    case 17 -> handlingTicks();
                    case 18 -> canRotateLanding() ? 1 : 0;
                    case 19 -> launchFacing().getId();
                    case 20 -> line.returnCargoEnabled ? 1 : 0;
                    case 21 -> line.pending() ? 1 : 0;
                    case 22 -> land() ? 1 : 0;
                    case 23 -> r;
                    case 24 -> visibleRoutes();
                    case 25 -> linkedRoutes();
                    case 26 -> journeys.size();
                    default -> 0;
                };
            }
        };
    }

    public RiverDeliveryLandingBlockEntity(BlockPos pos, BlockState state) {
        super(RiverDeliveryContent.LANDING_ENTITY, pos, state);
    }

    @Nullable
    private Journey primary() {
        return journeys.isEmpty() ? null : journeys.values().iterator().next();
    }

    /** The first boat on the route, or null when it has none. */
    @Nullable
    private Journey primary(int route) {
        for (Journey j : journeys.values()) if (j.line == route) return j;
        return null;
    }

    private Line line(Journey j) {
        return lines[Math.clamp(j.line, 0, MAX_ROUTES - 1)];
    }

    private Line line(int route) {
        return lines[Math.clamp(route, 0, MAX_ROUTES - 1)];
    }

    /** How many routes this stop can run: one per berth, so each Fishery Dock or Hitching Post opens another. */
    public int routeCapacity() {
        return Math.clamp(berthPositions().size(), 1, MAX_ROUTES);
    }

    /**
     * How many routes a menu or the hub lets you page through: every route a berth opens, plus any still linked
     * beyond that after a dock or post was taken away, so they can be seen and cleared.
     */
    public int visibleRoutes() {
        int shown = routeCapacity();
        for (int route = shown; route < MAX_ROUTES; route++)
            if (lines[route].destination != null || boatsOn(route) > 0) shown = route + 1;
        return shown;
    }

    /** The first route a berth has opened that is not linked yet, or -1 when every one is in use. */
    public int freeRoute() {
        for (int route = 0; route < routeCapacity(); route++)
            if (lines[route].destination == null && !lines[route].pending() && boatsOn(route) == 0) return route;
        return -1;
    }

    /** How many of this stop's routes are linked to a destination. */
    public int linkedRoutes() {
        int count = 0;
        for (Line line : lines) if (line.destination != null) count++;
        return count;
    }

    public int boatsOn(int route) {
        int count = 0;
        for (Journey j : journeys.values()) if (j.line == route) count++;
        return count;
    }

    /** The route leading to that stop, or -1 when none of this stop's routes does. */
    public int routeTo(@Nullable BlockPos target, @Nullable UUID id) {
        for (int i = 0; i < MAX_ROUTES; i++) if (lines[i].matches(target, id)) return i;
        return -1;
    }

    /** Which route a boat assigned here runs, or -1 when it is not this stop's. */
    public int routeOf(UUID boat) {
        Journey j = journeys.get(boat);
        return j == null ? -1 : j.line;
    }

    public UUID generationId() {
        return generation;
    }
    /** Keep the standard container custom name, so saves and item components agree with the hub. */
    public void setLandingName(String name) {
        ComponentChanges.Builder changes = ComponentChanges.builder();
        createComponentMap().forEach(changes::add);
        if (name.isEmpty()) changes.remove(DataComponentTypes.CUSTOM_NAME);
        else changes.add(DataComponentTypes.CUSTOM_NAME, Text.literal(name));
        readComponents(ComponentMap.EMPTY, changes.build());
        markDirty();
    }

    /** Follows a rename at the destination whenever that landing is loaded. */
    private void refreshDestinationName(ServerWorld server) {
        for (Line line : lines) {
            if (line.destination == null) continue;
            var target = loaded(server, line.destination);
            if (target == null || !target.generationId().equals(line.destinationGeneration)) continue;
            String name = target.getDisplayName().getString();
            if (!name.equals(line.destinationName)) {
                line.destinationName = name;
                markDirty();
            }
        }
    }

    /** The route's destination's name, or empty when unlinked or never seen loaded. */
    public String destinationName(int route) {
        return line(route).destination == null ? "" : line(route).destinationName;
    }

    public String destinationName() {
        return destinationName(0);
    }

    /** A river-flavoured name that no other loaded landing near this one is using. */
    public String generatedName(ServerWorld server) {
        java.util.Set<String> taken = new java.util.HashSet<>();
        for (var other : TransportHubManager.terminals(server, pos))
            if (other != this) taken.add(other.getDisplayName().getString());
        return LandingNames.pick(pos.asLong(), taken, land());
    }

    public UUID stationId() {
        return generation;
    }

    public Direction launchFacing() {
        return getCachedState().get(RiverDeliveryLandingBlock.FACING);
    }

    public Direction facing() {
        return launchFacing();
    }

    /** A Wagon Depot runs the same fleet, cargo and crew rules over drivable ground instead of water. */
    public boolean land() {
        return getCachedState().getBlock() instanceof WagonDepotBlock;
    }

    /** Whether a hull can wait at or pass through this cell: open water for skiffs, firm ground for wagons. */
    boolean passable(ServerWorld server, BlockPos cell) {
        return land() ? LandRoutes.drivable(server, cell) : FisheryManager.navigableSurface(server, cell);
    }

    /** Only the matching kind of cargo hull works from this stop: Transport Skiffs at landings, wagons at depots. */
    public boolean acceptsHull(FisherySkiffEntity boat) {
        return boat.isTransportSkiff() && boat.isWagon() == land();
    }

    private String hull() {
        return land() ? "wagon" : "skiff";
    }

    private String stop() {
        return land() ? "depot" : "landing";
    }

    private FisheryAnimation.Pose voyagePose(FisheryTrip trip, float ticks) {
        float yaw = FisheryFleet.yaw(launchFacing());
        return land() ? FisheryAnimation.wagonPose(trip, ticks, yaw) : FisheryAnimation.transportPose(trip, ticks, yaw);
    }

    public BlockPos launchWater() {
        return pos.offset(launchFacing());
    }

    private BlockPos launchWater(BlockPos berth) {
        return berth.offset(launchFacing());
    }

    public Vec3d mooringPosition() {
        return mooringPosition(pos);
    }

    public Vec3d mooringPosition(BlockPos berth) {
        BlockPos lane = launchWater(berth);
        if (!land()) return Vec3d.of(lane).add(.5, .91, .5);
        // A wagon parks on the ground in front of its bay, whatever that ground is: grass, path or a slab.
        double floor = world == null ? Double.NaN : LandRoutes.floor(world, lane);
        return new Vec3d(
                lane.getX() + .5, (Double.isNaN(floor) ? lane.getY() : floor) + LandRoutes.RIDE, lane.getZ() + .5);
    }

    /** Where a worker's feet rest on this stop's deck, above its own block. */
    public double deckHeight() {
        return land() ? LandRoutes.DEPOT_DECK + .001 : 1.126;
    }

    public Vec3d workerPosition(boolean edge) {
        return workerPosition(edge, null);
    }

    public Vec3d workerPosition(boolean edge, @Nullable UUID boat) {
        BlockPos berth = pos;
        if (edge && boat != null && world instanceof ServerWorld server) {
            if (server.getEntity(boat) instanceof FisherySkiffEntity hull
                    && hull.berthPos() != null
                    && berthPositions().contains(hull.berthPos())) berth = hull.berthPos();
            else if (journeys.containsKey(boat)) berth = journeys.get(boat).home;
            else if (incoming.containsKey(boat)) berth = incoming.get(boat).berth;
        }
        Direction front = launchFacing();
        return Vec3d.of(berth)
                .add(
                        .5 + (edge ? front.getOffsetX() * .40 : 0),
                        deckHeight(),
                        .5 + (edge ? front.getOffsetZ() * .40 : 0));
    }

    public boolean workerSupported(Vec3d at) {
        return berthPositions().contains(new BlockPos((int) Math.floor(at.x), pos.getY(), (int) Math.floor(at.z)));
    }

    public boolean ownsSkiff(UUID id) {
        return id != null && journeys.containsKey(id);
    }

    public boolean ownsDockhand(UUID id) {
        return id != null && id.equals(workerId);
    }

    public List<UUID> assignedSkiffs() {
        return List.copyOf(journeys.keySet());
    }

    public List<BoatView> boatViews() {
        return journeys.values().stream()
                .map(j -> new BoatView(
                        j.boat,
                        j.home,
                        line(j).paused ? Status.PAUSED : j.status,
                        j.phase.name(),
                        j.progress,
                        List.copyOf(j.route)))
                .toList();
    }

    /** The first outward sample, or empty for any cargo. */
    public ItemStack filterStack() {
        return lines[0].filter.first();
    }

    public CargoFilter cargoFilter(int route) {
        return line(route).filter;
    }

    public CargoFilter returnCargoFilter(int route) {
        return line(route).returnFilter;
    }

    public boolean returnCargoEnabled(int route) {
        return line(route).returnCargoEnabled;
    }

    /** Configuration changes are captured at the next departure loading cycle. */
    public void setReturnCargoEnabled(int route, boolean enabled) {
        line(route).returnCargoEnabled = enabled;
        markDirty();
    }

    public void setReturnFilter(int route, CargoFilter next) {
        line(route).returnFilter = next.copy();
        markDirty();
    }

    public void setFilter(int route, CargoFilter next) {
        line(route).filter = next.copy();
        markDirty();
    }

    /** What the route is doing: its first boat's status, or why it has none at work. */
    public Status status(int route) {
        Line line = line(route);
        Journey j = primary(route);
        return line.paused ? Status.PAUSED : j == null ? line.idleStatus : j.status;
    }

    public boolean paused(int route) {
        return line(route).paused;
    }

    @Nullable
    public BlockPos destination(int route) {
        return line(route).destination;
    }

    @Nullable
    public BlockPos pendingDestination(int route) {
        return line(route).pendingDestination;
    }

    public boolean routeChangePending(int route) {
        return line(route).pending();
    }

    public boolean matchesDestination(int route, BlockPos candidate, UUID id) {
        return line(route).matches(candidate, id);
    }

    public boolean destinationMatches(int route, RiverDeliveryLandingBlockEntity target) {
        return target != null && target.world == world && matchesDestination(route, target.pos, target.generation);
    }

    // The first route, as stops had before they had several: kept for older callers' convenience.

    public CargoFilter cargoFilter() {
        return cargoFilter(0);
    }

    public CargoFilter returnCargoFilter() {
        return returnCargoFilter(0);
    }

    public boolean returnCargoEnabled() {
        return returnCargoEnabled(0);
    }

    public ItemStack returnFilterStack() {
        return lines[0].returnFilter.first();
    }

    public void setReturnCargoEnabled(boolean enabled) {
        setReturnCargoEnabled(0, enabled);
    }

    public void setReturnFilter(ItemStack stack) {
        setReturnFilter(0, CargoFilter.of(stack));
    }

    public void setReturnFilter(CargoFilter next) {
        setReturnFilter(0, next);
    }

    public Status status() {
        return status(0);
    }

    public String phaseName() {
        return primary() == null ? Phase.HOME.name() : primary().phase.name();
    }

    public int completedDeliveries() {
        return deliveredTrips;
    }

    public boolean paused() {
        return paused(0);
    }

    @Nullable
    public BlockPos destination() {
        return destination(0);
    }

    /** The cells the route's first boat is following this trip, or empty when it has none under way. */
    public List<BlockPos> route(int route) {
        Journey j = primary(route);
        return j == null ? List.of() : List.copyOf(j.route);
    }

    public List<BlockPos> route() {
        return primary() == null ? List.of() : List.copyOf(primary().route);
    }

    /** The corners of the road the first wagon is driving this trip, or empty (no trip, a skiff, or an older trip). */
    public List<Integer> road() {
        return primary() == null || primary().trip == null
                ? List.of()
                : primary().trip.road();
    }

    public float travelTicks() {
        return primary() == null ? 0 : primary().progress;
    }

    public PropertyDelegate properties() {
        return properties(() -> 0);
    }

    public void setFilter(ItemStack stack) {
        setFilter(0, CargoFilter.of(stack));
    }

    public void setFilter(CargoFilter next) {
        setFilter(0, next);
    }

    public boolean matchesDestination(BlockPos candidate, UUID id) {
        return matchesDestination(0, candidate, id);
    }

    public boolean destinationMatches(RiverDeliveryLandingBlockEntity target) {
        return destinationMatches(0, target);
    }

    public void bindTransportHub(BlockPos hub, UUID id) {
        transportHub = hub.toImmutable();
        hubGeneration = id;
        markDirty();
    }

    @Nullable
    public BlockPos transportHub() {
        return transportHub;
    }

    public List<BlockPos> berthPositions() {
        refreshLayout();
        return liveBerths;
    }

    public int maxRouteSteps() {
        refreshLayout();
        return layout.maxRouteSteps();
    }

    public int handlingTicks() {
        refreshLayout();
        return layout.handlingTicks();
    }

    public DeliveryUpgrades.Layout upgrades() {
        refreshLayout();
        return layout;
    }

    public void invalidateLayout() {
        layoutTick = Long.MIN_VALUE;
    }
    /** Reorient an idle bare deck without replacing its inventory, name or persistent identities. */
    public String rotationBlocker() {
        if (!(world instanceof ServerWorld server) || isRemoved())
            return "This " + stop() + " is unavailable. Reopen its menu beside the loaded deck.";
        if (!journeys.isEmpty())
            return "Return and release this " + stop() + "'s " + hull() + "s before turning its deck.";
        if (!incoming.isEmpty())
            return "An incoming " + hull() + " has reserved this " + stop()
                    + ". Finish or return that delivery before turning the deck.";
        refreshLayout();
        if (layout.docks() > 0 || layout.range() || layout.storage() || layout.crane())
            return "Remove this " + stop() + "'s attached " + (land() ? "hitching posts" : "docks")
                    + " and upgrades before turning its deck.";
        var worker = loadedWorker();
        if (workerId != null && worker == null)
            return "Wait for this " + stop() + "'s assigned worker to load before turning the deck.";
        if (worker != null && (worker.hasCargo() || worker.deliveryReserved() || !worker.deliveryAt(false)))
            return "Wait until this " + stop() + "'s worker is empty-handed and back at the centre.";
        if (nextWaterFacing(server) != null) return "";
        return land()
                ? "No other side has open ground a wagon can stand on. Clear the approach in front first."
                : "No other side has clear surface water. Clear the river-facing approach first.";
    }

    public boolean canRotateLanding() {
        return rotationBlocker().isEmpty();
    }

    @Nullable
    private Direction nextWaterFacing(ServerWorld server) {
        Direction front = launchFacing();
        for (Direction candidate :
                new Direction[] {front.rotateYClockwise(), front.getOpposite(), front.rotateYCounterclockwise()})
            if (passable(server, pos.offset(candidate))) return candidate;
        return null;
    }

    public boolean rotateTowardWater() {
        if (!(world instanceof ServerWorld server)) return false;
        cleanIncoming(server);
        forgetDestroyed(server);
        if (!canRotateLanding()) return false;
        Direction next = nextWaterFacing(server);
        if (next == null) return false;
        server.setBlockState(
                pos,
                getCachedState().with(RiverDeliveryLandingBlock.FACING, next),
                net.minecraft.block.Block.NOTIFY_ALL);
        invalidateLayout();
        bindingSearch = null;
        var worker = loadedWorker();
        if (worker != null) {
            worker.setYaw(next.asRotation());
            worker.setBodyYaw(worker.getYaw());
            worker.setHeadYaw(worker.getYaw());
        }
        markDirty();
        return true;
    }

    private void refreshLayout() {
        if (world == null) {
            liveBerths = List.of(pos);
            return;
        }
        if (layoutTick == world.getTime()) return;
        layoutTick = world.getTime();
        liveBerths = DeliveryUpgrades.berths(world, pos, getCachedState());
        layout = DeliveryUpgrades.inspect(world, pos, getCachedState());
    }

    public static @Nullable RiverDeliveryLandingBlockEntity loaded(ServerWorld world, @Nullable BlockPos pos) {
        return pos != null
                        && world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null
                        && world.getBlockEntity(pos) instanceof RiverDeliveryLandingBlockEntity landing
                        && !landing.isRemoved()
                ? landing
                : null;
    }

    @Nullable
    public FisheryDockhandEntity loadedWorker() {
        if (!(world instanceof ServerWorld server) || workerId == null) return null;
        return server.getEntity(workerId) instanceof FisheryDockhandEntity worker
                        && worker.isAlive()
                        && pos.equals(worker.ownerPos())
                        && generation.equals(worker.fleetId())
                ? worker
                : null;
    }

    @Nullable
    public FisherySkiffEntity loadedBoat() {
        return primary() == null ? null : loadedBoat(primary());
    }

    @Nullable
    private FisherySkiffEntity loadedBoat(Journey j) {
        if (!(world instanceof ServerWorld server)) return null;
        return server.getEntity(j.boat) instanceof FisherySkiffEntity boat
                        && boat.isAlive()
                        && pos.equals(boat.ownerPos())
                        && generation.equals(boat.fleetId())
                ? boat
                : null;
    }

    public List<FisherySkiffEntity> loadedBoats() {
        return journeys.values().stream()
                .map(this::loadedBoat)
                .filter(Objects::nonNull)
                .toList();
    }

    @Nullable
    public Vec3d deliveryMooring(UUID boat, BlockPos berth) {
        Journey j = journeys.get(boat);
        if (j == null || berth == null || !(world instanceof ServerWorld server)) return null;
        if (berth.equals(j.home) && berthPositions().contains(berth)) return mooringPosition(berth);
        var target = targetFor(server, j);
        return target != null
                        && berth.equals(j.arrival)
                        && target.berthPositions().contains(berth)
                ? target.mooringPosition(berth)
                : null;
    }

    @Nullable
    public Direction deliveryBerthFacing(UUID boat, BlockPos berth) {
        if (deliveryMooring(boat, berth) == null) return null;
        Journey j = journeys.get(boat);
        return berth.equals(j.home)
                ? launchFacing()
                : targetFor((ServerWorld) world, j).launchFacing();
    }

    public boolean installCrew(PlayerEntity player, Hand hand) {
        if (!(world instanceof ServerWorld server)
                || !canPlayerUse(player)
                || !player.canModifyAt(world, pos)
                || !(player.getStackInHand(hand).getItem() instanceof RiverCrewItem)) return false;
        forgetDestroyed(server);
        if (workerId != null) {
            player.sendMessage(
                    Text.literal("This " + stop() + " already has a worker; an unloaded worker is still assigned."),
                    true);
            return false;
        }
        FisheryDockhandEntity worker = FisheryEntities.DOCKHAND.create(server);
        if (worker == null) return false;
        worker.bindDelivery(pos, generation, workerPosition(false));
        worker.applyCrewItem(player.getStackInHand(hand));
        worker.setYaw(launchFacing().asRotation());
        worker.setHeadYaw(worker.getYaw());
        worker.setBodyYaw(worker.getYaw());
        if (!server.isSpaceEmpty(worker)) {
            player.sendMessage(
                    Text.literal("Clear the centre of this " + stop()
                            + " and the space above its deck so a worker can stand there."),
                    true);
            return false;
        }
        if (!server.spawnEntity(worker)) return false;
        workerId = worker.getUuid();
        if (!player.getAbilities().creativeMode) player.getStackInHand(hand).decrement(1);
        markDirty();
        player.sendMessage(Text.literal(worker.getCrewNickname() + " is ready to load and receive deliveries."), true);
        return true;
    }
    /** Diagnostic discovery and the hub use this same physical berth footprint. */
    public boolean isAssignmentNearby(FisherySkiffEntity boat) {
        if (boat == null || boat.getWorld() != world) return false;
        for (BlockPos berth : berthPositions()) {
            Vec3d delta = boat.getPos().subtract(mooringPosition(berth));
            if (delta.horizontalLengthSquared() <= ASSIGNMENT_RADIUS * ASSIGNMENT_RADIUS
                    && Math.abs(delta.y) <= ASSIGNMENT_RADIUS) return true;
        }
        return false;
    }
    /**
     * A route's home landing takes on crewed, empty, unassigned transport skiffs moored at its free berths, so a
     * boat only needs to be launched and crewed. Receiving landings without a route of their own never adopt.
     */
    private void adoptNearbySkiffs(ServerWorld server) {
        if (neediestRoute() < 0 || journeys.size() >= 5) return;
        for (BlockPos berth : berthPositions()) {
            if (!FisheryUpgrades.loaded(server, berth)) continue;
            Vec3d mooring = mooringPosition(berth);
            var nearby = server.getEntitiesByClass(
                    FisherySkiffEntity.class,
                    new Box(mooring, mooring).expand(ASSIGNMENT_RADIUS, 1, ASSIGNMENT_RADIUS),
                    boat -> acceptsHull(boat) && boat.ownerPos() == null && boat.hasCrew() && boat.isEmpty());
            for (FisherySkiffEntity boat : nearby) {
                int route = neediestRoute();
                if (route < 0 || !checkAssignment(boat).eligible() || !assignSkiff(boat, route)) continue;
                String to = destinationName(route);
                Text message = Text.literal(getDisplayName().getString() + " took on ")
                        .append(boat.getDisplayName())
                        .append(" for route " + (route + 1) + (to.isEmpty() ? "." : " to " + to + "."));
                for (var player : server.getPlayers(player -> player.squaredDistanceTo(pos.toCenterPos()) < 24 * 24))
                    player.sendMessage(message, true);
                if (journeys.size() >= 5) return;
            }
        }
    }

    /** Read-only, authoritative eligibility: snapshots and the actual command share every guard. */
    public AssignmentCheck checkAssignment(@Nullable FisherySkiffEntity boat) {
        if (!(world instanceof ServerWorld server)
                || isRemoved()
                || boat == null
                || boat.getWorld() != world
                || !boat.isAlive()
                || boat.isRemoved())
            return assignment(
                    AssignmentStatus.BOAT_UNAVAILABLE,
                    null,
                    "That " + hull() + " is no longer loaded. Return to it and refresh the fleet.");
        if (!acceptsHull(boat))
            return assignment(
                    AssignmentStatus.WRONG_HULL,
                    null,
                    land()
                            ? "Wagon Depots dispatch Cargo Wagons. Set a crewed Cargo Wagon down in front of this depot."
                            : boat.isWagon()
                                    ? "Cargo Wagons travel overland. Assign this wagon at a Wagon Depot."
                                    : "This is a Fishing Skiff. Craft and launch a Transport Skiff for deliveries.");
        String noun = boat.isWagon() ? "wagon" : "skiff";
        if (!boat.hasCrew())
            return assignment(
                    AssignmentStatus.NO_CREW,
                    null,
                    "This " + noun + " has an empty seat. Right-click it with a Cogling.");
        if (!boat.isEmpty())
            return assignment(
                    AssignmentStatus.HAS_CARGO,
                    null,
                    "Empty the " + noun + "'s cargo before assigning it. Installed upgrade modules can stay fitted.");
        if (boat.ownerPos() != null) {
            boolean here = pos.equals(boat.ownerPos())
                    && generation.equals(boat.fleetId())
                    && journeys.containsKey(boat.getUuid());
            return assignment(
                    here ? AssignmentStatus.ALREADY_ASSIGNED_HERE : AssignmentStatus.ALREADY_ASSIGNED_ELSEWHERE,
                    boat.berthPos(),
                    here
                            ? "This " + noun + " is already assigned to this " + stop() + "."
                            : "This " + noun + " belongs to another " + stop()
                                    + ". Return and release it there before assigning it here.");
        }
        var berths = berthPositions();
        var free = berths.stream()
                .filter(p -> journeys.values().stream().noneMatch(j -> j.home.equals(p))
                        && incoming.values().stream().noneMatch(i -> i.berth.equals(p)))
                .sorted(Comparator.comparingDouble(
                        p -> boat.getPos().subtract(mooringPosition(p)).horizontalLengthSquared()))
                .toList();
        if (journeys.size() >= 5 || free.isEmpty())
            return assignment(
                    AssignmentStatus.NO_FREE_BERTH,
                    null,
                    "All " + berths.size()
                            + " connected berths are assigned or reserved for arrivals. Free a berth or add a "
                            + (land() ? "Hitching Post." : "side dock."));
        boolean near = false, level = false, open = false;
        for (BlockPos berth : free) {
            Vec3d mooring = mooringPosition(berth), delta = boat.getPos().subtract(mooring);
            if (delta.horizontalLengthSquared() > ASSIGNMENT_RADIUS * ASSIGNMENT_RADIUS) continue;
            near = true;
            if (Math.abs(delta.y) > (land() ? 2.5 : .35)) continue;
            level = true;
            if (!passable(server, launchWater(berth))) continue;
            open = true;
            if (!boat.hasClearMooringApproach(mooring)) continue;
            return assignment(
                    AssignmentStatus.READY,
                    berth,
                    land()
                            ? "Ready to assign. The wagon will roll to this free bay over open ground."
                            : "Ready to assign. The skiff will approach this free berth through clear water.");
        }
        if (!near)
            return assignment(
                    AssignmentStatus.TOO_FAR,
                    null,
                    land()
                            ? "Move the wagon within 4 blocks of a free bay, on the ground in front of this depot."
                            : "Move the skiff within 4 blocks of a free berth's mooring water, in front of this landing.");
        if (!level)
            return assignment(
                    AssignmentStatus.WRONG_WATER_LEVEL,
                    null,
                    land()
                            ? "The wagon is on much higher or lower ground than this depot. Set it down in front of a free bay."
                            : "The skiff and landing are at different water heights. Place the landing in the river's surface-water block.");
        if (!open)
            return assignment(
                    AssignmentStatus.NO_OPEN_WATER,
                    null,
                    land()
                            ? "The free bay has no open ground immediately in front. Check the depot's facing and clear that approach."
                            : "The free berth has no clear surface water immediately in front. Check the landing's facing and clear that approach.");
        return assignment(
                AssignmentStatus.APPROACH_BLOCKED,
                null,
                land()
                        ? "The wagon's approach crosses a wall, a drop, another wagon or unloaded ground. Set it down directly in front of a free bay."
                        : "The skiff's approach crosses a bank, obstacle, another boat or unloaded water. Launch it directly in front of a free berth.");
    }

    private static AssignmentCheck assignment(AssignmentStatus status, @Nullable BlockPos berth, String message) {
        return new AssignmentCheck(status, berth, message);
    }

    /**
     * The linked route a new boat should join: the one with the fewest boats, so every route gets one before any
     * gets two. -1 when no route is linked and settled.
     */
    public int neediestRoute() {
        int best = -1;
        for (int route = 0; route < routeCapacity(); route++) {
            Line line = lines[route];
            if (line.destination == null || line.pending()) continue;
            if (best < 0 || boatsOn(route) < boatsOn(best)) best = route;
        }
        return best;
    }

    /** Assigns the boat to the route that needs it most, or to the first route before any is linked. */
    public boolean assignSkiff(FisherySkiffEntity boat) {
        return assignSkiff(boat, Math.max(0, neediestRoute()));
    }

    public boolean assignSkiff(FisherySkiffEntity boat, int route) {
        if (!(world instanceof ServerWorld server)) return false;
        forgetDestroyed(server);
        cleanIncoming(server);
        AssignmentCheck check = checkAssignment(boat);
        if (!check.eligible()) return false;
        BlockPos berth = check.berth();
        Journey j = new Journey(boat.getUuid(), berth);
        j.line = Math.clamp(route, 0, MAX_ROUTES - 1);
        journeys.put(boat.getUuid(), j);
        boat.bindDelivery(pos, berth, generation);
        markDirty();
        return true;
    }

    /** Why these landings cannot be linked, or null when they can. Boats being away is not a reason. */
    @Nullable
    public String linkProblem(RiverDeliveryLandingBlockEntity target) {
        return linkProblem(0, target);
    }

    /** Why this route cannot be linked to the target, or null when it can. Boats being away is not a reason. */
    @Nullable
    public String linkProblem(int route, RiverDeliveryLandingBlockEntity target) {
        if (target == this || target.pos.equals(pos)) return "Choose two different " + stop() + "s.";
        if (target.world != world) return "Both " + stop() + "s must be in the same dimension.";
        if (target.land() != land())
            return land()
                    ? "Wagons only travel between Wagon Depots. Choose another depot as the destination."
                    : "Skiffs only travel between Delivery Landings. Choose another landing as the destination.";
        if (!land() && target.pos.getY() != pos.getY())
            return "The landings sit in different water levels (Y " + pos.getY() + " and Y " + target.pos.getY()
                    + "). Boats cannot change level, so place both landings in the same water surface.";
        double straight = Math.sqrt(launchWater().getSquaredDistance(target.launchWater()));
        if (straight > maxRouteSteps())
            return "The destination is " + (int) straight + " blocks away in a straight line, beyond this " + stop()
                    + "'s "
                    + maxRouteSteps() + "-block route range"
                    + (maxRouteSteps() < RiverDeliveryRoute.MAX_STEPS
                            ? ". A Range Tower above it extends the range."
                            : ".");
        if (route >= routeCapacity())
            return "Route " + (route + 1) + " needs another berth. Each " + (land() ? "Hitching Post" : "Fishery Dock")
                    + " beside this " + stop() + " opens one more route, up to " + MAX_ROUTES + ".";
        int already = routeTo(target.pos, target.generation);
        if (already >= 0 && already != route)
            return "Route " + (already + 1) + " already goes to "
                    + target.getDisplayName().getString() + ".";
        return null;
    }

    /**
     * Links a destination. Applies at once when the fleet is home and empty; otherwise the change waits while
     * boats finish their current trip, and a boat still loading for the old destination unloads at home.
     */
    public boolean configureDestination(RiverDeliveryLandingBlockEntity target) {
        return configureDestination(0, target);
    }

    /** Links one route; the route's own boats finish their trip first, and other routes carry on untouched. */
    public boolean configureDestination(int route, RiverDeliveryLandingBlockEntity target) {
        if (linkProblem(route, target) != null) return false;
        Line line = line(route);
        line.pendingClear = false;
        if (!canClearRoute(route)) {
            if (destinationMatches(route, target)) {
                line.pendingDestination = null;
                line.pendingDestinationGeneration = null;
            } else {
                line.pendingDestination = target.pos.toImmutable();
                line.pendingDestinationGeneration = target.generation;
            }
            markDirty();
            return true;
        }
        applyDestination(route, target);
        return true;
    }

    private void applyDestination(int route, RiverDeliveryLandingBlockEntity target) {
        Line line = line(route);
        line.pendingDestination = null;
        line.pendingDestinationGeneration = null;
        releaseHomeReservations(route);
        line.destination = target.pos.toImmutable();
        line.destinationName = target.getDisplayName().getString();
        line.destinationGeneration = target.generation;
        if (linkedRoutes() == 1) {
            bindingSearch = null;
            boundTable = null;
        }
        line.returnAllRequested = false;
        for (Journey j : journeys.values()) {
            if (j.line != route) continue;
            j.route = List.of();
            j.trip = null;
            j.search = null;
            j.arrival = null;
            j.searchRetryAt = 0;
            j.returnRequested = false;
            j.status = Status.SURVEYING;
        }
        line.idleStatus = Status.SURVEYING;
        markDirty();
    }

    /** True while a relink or release waits for the fleet to come home. */
    public boolean routeChangePending() {
        return routeChangePending(0);
    }

    @Nullable
    public BlockPos pendingDestination() {
        return pendingDestination(0);
    }

    /** Releases the fleet once every boat is home and empty; boats finish the trip they are on. */
    public boolean requestClear() {
        return requestClear(0);
    }

    /** Releases one route and its boats once they are home and empty; boats finish the trip they are on. */
    public boolean requestClear(int route) {
        if (clearRoute(route)) return true;
        Line line = line(route);
        if (boatsOn(route) == 0 && line.destination == null) return false;
        line.pendingClear = true;
        line.pendingDestination = null;
        line.pendingDestinationGeneration = null;
        markDirty();
        return true;
    }

    private void applyPendingChange(ServerWorld server, int route) {
        Line line = line(route);
        if (!line.pending() || !canClearRoute(route)) return;
        if (line.pendingClear) {
            line.pendingClear = false;
            clearRoute(route);
            return;
        }
        var target = loaded(server, line.pendingDestination);
        // Wait for unloaded terrain, but drop a change whose landing was broken or replaced.
        if (target == null && !FisheryUpgrades.loaded(server, line.pendingDestination)) return;
        if (target == null
                || !target.generation.equals(line.pendingDestinationGeneration)
                || linkProblem(route, target) != null) {
            line.pendingDestination = null;
            line.pendingDestinationGeneration = null;
            markDirty();
            return;
        }
        applyDestination(route, target);
    }

    public boolean canClearRoute() {
        for (int route = 0; route < MAX_ROUTES; route++) if (!canClearRoute(route)) return false;
        return true;
    }

    /** Whether every boat on the route is home, moored and empty, so the route can change without losing cargo. */
    public boolean canClearRoute(int route) {
        for (Journey j : journeys.values()) {
            if (j.line != route) continue;
            if (j.phase != Phase.HOME || j.transfer != null) return false;
            var boat = loadedBoat(j);
            if (boat == null
                    || !boat.isEmpty()
                    || boat.getPos().squaredDistanceTo(mooringPosition(j.home)) >= .14 * .14) return false;
        }
        return true;
    }

    /** Clears every route and releases every boat, once all of them are home and empty. */
    public boolean clearRoute() {
        if (!canClearRoute()) return false;
        for (int route = 0; route < MAX_ROUTES; route++) clearRoute(route);
        boundTable = null;
        bindingSearch = null;
        return true;
    }

    /** Clears one route and releases its boats, once they are home and empty. */
    public boolean clearRoute(int route) {
        if (!canClearRoute(route)) return false;
        releaseHomeReservations(route);
        for (var iterator = journeys.values().iterator(); iterator.hasNext(); ) {
            Journey j = iterator.next();
            if (j.line != route) continue;
            var boat = loadedBoat(j);
            if (boat != null) boat.releaseFromFishery();
            iterator.remove();
        }
        line(route).unlink();
        markDirty();
        return true;
    }

    public void togglePaused() {
        togglePaused(0);
    }

    public void togglePaused(int route) {
        Line line = line(route);
        line.paused = !line.paused;
        if (line.paused) releaseHomeReservations(route);
        markDirty();
    }

    public boolean requestReturn() {
        return requestReturn(0);
    }

    /** Brings the route's boats home, ending trips under way, and pauses the route once they are all moored. */
    public boolean requestReturn(int route) {
        if (boatsOn(route) == 0) return false;
        Line line = line(route);
        line.paused = false;
        line.returnAllRequested = true;
        for (Journey j : journeys.values()) {
            if (j.line != route) continue;
            j.returnRequested = true;
            if (j.phase == Phase.OUTBOUND && j.trip != null) {
                j.progress = FisheryAnimation.returnTickAt(j.trip, j.progress);
                j.phase = Phase.RETURNING;
            } else if ((j.phase == Phase.UNLOADING || j.phase == Phase.RETURN_LOADING) && j.trip != null) {
                cancelTransfer(j);
                var boat = loadedBoat(j);
                if (boat != null) beginReturn(j, boat);
            } else if (j.phase == Phase.LOADING) {
                cancelTransfer(j);
                j.pickupSlot = -1;
                j.pickupItem = ItemStack.EMPTY;
                j.pickupTicks = 0;
                j.phase = Phase.HOME;
                resetCycle(j);
            }
        }
        markDirty();
        return true;
    }

    private void cancelTransfer(Journey j) {
        if (j.transfer != null
                && world instanceof ServerWorld server
                && server.getEntity(j.transfer.workerId) instanceof FisheryDockhandEntity worker)
            j.transfer.cancel(worker);
        var boat = loadedBoat(j);
        if (boat != null) boat.socialState().interrupt();
        j.transfer = null;
    }

    public static void tick(World world, BlockPos pos, BlockState state, RiverDeliveryLandingBlockEntity landing) {
        if (world instanceof ServerWorld server) landing.serverTick(server);
    }

    private void serverTick(ServerWorld server) {
        TransportHubManager.touch(server, this);
        // New landings and unnamed ones from older saves take a distinct name, so the hub never lists
        // several identical "Delivery Landing" labels. Earlier landings this tick are already indexed.
        if (getCustomName() == null) setLandingName(generatedName(server));
        refreshLayout();
        if (Math.floorMod(server.getTime() + pos.asLong(), 20) == 0) {
            forgetDestroyed(server);
            cleanIncoming(server);
            refreshDestinationName(server);
        }
        // Removed side docks release the existing hull where it actually is, with its real cargo.
        for (var iterator = journeys.values().iterator(); iterator.hasNext(); ) {
            Journey j = iterator.next();
            if (liveBerths.contains(j.home) || !FisheryUpgrades.loaded(server, j.home) || j.stowedBoat != null)
                continue;
            cancelTransfer(j);
            var boat = loadedBoat(j);
            if (boat != null) boat.releaseFromFishery();
            iterator.remove();
            markDirty();
        }
        for (int route = 0; route < MAX_ROUTES; route++) applyPendingChange(server, route);
        if (Math.floorMod(server.getTime() + pos.asLong(), 20) == 0) refreshChunkHold(server);
        if (Math.floorMod(server.getTime() + pos.asLong(), 40) == 0) adoptNearbySkiffs(server);
        for (int route = 0; route < MAX_ROUTES; route++)
            if (boatsOn(route) == 0)
                lines[route].idleStatus = lines[route].destination == null ? Status.NO_ROUTE : Status.NO_BOAT;
        for (Journey j : journeys.values()) if (!line(j).paused) tickJourney(server, j);
        // A route called home pauses once all its boats are moored and empty.
        for (int route = 0; route < MAX_ROUTES; route++) {
            Line line = lines[route];
            if (!line.returnAllRequested) continue;
            boolean home = true;
            for (Journey j : journeys.values())
                if (j.line == route
                        && (j.phase != Phase.HOME
                                || j.transfer != null
                                || loadedBoat(j) == null
                                || !loadedBoat(j).isEmpty())) home = false;
            if (!home) continue;
            line.returnAllRequested = false;
            line.paused = true;
            for (Journey j : journeys.values()) if (j.line == route) j.returnRequested = false;
            markDirty();
        }
    }

    private void tickJourney(ServerWorld server, Journey j) {
        FisherySkiffEntity boat = loadedBoat(j);
        if (j.stowedBoat != null) {
            if (boat == null) {
                tickStowed(server, j);
                return;
            }
            // A live hull wins over a stowed copy, so a boat can never exist twice.
            RiversAndRoots.LOGGER.warn("Delivery boat {} was live while stowed; keeping the live hull", j.boat);
            j.stowedBoat = null;
            markDirty();
        }
        if (boat == null) {
            j.status = Status.BOAT_UNAVAILABLE;
            return;
        }
        j.lastBoatPos = boat.getBlockPos().asLong();
        if (!boat.hasCrew()) {
            j.status = Status.NO_CREW;
            return;
        }
        if (j.phase == Phase.LOADING) finishSwing(boat, this, j.home);
        if (j.phase == Phase.RETURNING) {
            travel(server, j, boat, true);
            return;
        }
        if (j.phase == Phase.HOME_UNLOADING) {
            unload(server, j, boat, this, j.home, true);
            return;
        }
        if (j.phase == Phase.HOME) {
            boat.bindDelivery(pos, j.home, generation);
            if (!dockAt(j, boat, this, j.home)) {
                j.status = Status.ROUTE_BLOCKED;
                return;
            }
            if (!boat.isEmpty()) {
                j.phase = Phase.HOME_UNLOADING;
                markDirty();
                return;
            }
            if (j.trip != null && j.progress >= j.trip.returnEnd()) {
                var oldTarget = targetFor(server, j);
                if (oldTarget != null) releaseUnusedReservation(j, oldTarget);
                j.trip = null;
                j.progress = 0;
                resetCycle(j);
                markDirty();
            }
            if (j.returnRequested) {
                j.status = Status.PAUSED;
                return;
            }
            if (line(j).pending()) {
                j.status = Status.ROUTE_CHANGE_PENDING;
                return;
            }
            if (line(j).destination == null) {
                j.status = Status.NO_ROUTE;
                return;
            }
        }
        var target = targetFor(server, j);
        if (target == null) {
            j.status = Status.DESTINATION_UNAVAILABLE;
            return;
        }
        if (j.phase == Phase.OUTBOUND) {
            travel(server, j, boat, false);
            return;
        }
        if (j.phase == Phase.UNLOADING) {
            unload(server, j, boat, target, j.arrival, false);
            return;
        }
        if (j.phase == Phase.RETURN_LOADING) {
            if (!dockAt(j, boat, target, j.arrival)) {
                j.status = Status.ROUTE_BLOCKED;
                return;
            }
            var worker = target.loadedWorker();
            if (worker == null) {
                j.status = Status.DESTINATION_NO_CREW;
                return;
            }
            tickLoading(server, j, boat, target, this, worker, true);
            return;
        }
        FisheryDockhandEntity worker = loadedWorker();
        if (worker == null) {
            j.status = Status.SOURCE_NO_CREW;
            return;
        }
        if (target.loadedWorker() == null) {
            j.status = Status.DESTINATION_NO_CREW;
            return;
        }
        if (j.phase == Phase.LOADING) {
            // Older saves may already be halfway through their first handover.
            // Snapshot only still-stored stock; the saved worker/boat retain their parcel.
            if (!j.cyclePlanned) planCycle(j, target);
            tickLoading(server, j, boat, this, target, worker, false);
            return;
        }
        Line line = line(j);
        int slot = nextSendableSlot(line.filter, target);
        int collection = line.returnCargoEnabled ? target.nextSendableSlot(line.returnFilter, this) : -1;
        boolean outward = slot >= 0, collect = collection >= 0;
        if (!outward && !collect) {
            releaseUnusedReservation(j, target);
            if (nextEligibleSlot(line.filter, target.generation) >= 0
                    || line.returnCargoEnabled && target.nextEligibleSlot(line.returnFilter, generation) >= 0)
                j.status = Status.DESTINATION_FULL;
            else if (nextFilteredSlot(line.filter) >= 0
                    || line.returnCargoEnabled && target.nextFilteredSlot(line.returnFilter) >= 0)
                j.status = Status.RECEIVED_CARGO_ONLY;
            else j.status = hasStoredCargo() ? Status.NO_MATCHING_CARGO : Status.NO_CARGO;
            return;
        }
        if (server.getTime() < j.searchRetryAt) {
            j.status = Status.NO_SURVEY;
            return;
        }
        BlockPos arrival = target.reserveIncoming(server, this, j.boat);
        if (arrival == null) {
            j.status = Status.DESTINATION_NO_BERTH;
            return;
        }
        if (!arrival.equals(j.arrival)) {
            j.arrival = arrival;
            // Another berth at the same landing: extend or trim the known route locally, so a route keeps
            // working while the hub and the river are unloaded.
            j.route = land()
                    ? LandRoutes.extend(server, j.route, target.launchWater(arrival), maxRouteSteps())
                    : rerouteToBerth(server, j.route, target.launchWater(arrival));
            j.search = null;
            j.landSearch = null;
            j.trip = null;
            j.searchRetryAt = 0;
        }
        if (!passable(server, launchWater(j.home)) || !passable(server, target.launchWater(j.arrival))) {
            j.status = Status.NO_WATER;
            return;
        }
        if (j.route.isEmpty() || j.route.size() - 1 > maxRouteSteps()) {
            j.route = List.of();
            prepareRoute(server, j, target);
            if (j.route.isEmpty()) return;
        }
        planCycle(j, target);
        j.phase = Phase.LOADING;
        j.status = Status.LOADING;
        markDirty();
    }

    private void planCycle(Journey j, RiverDeliveryLandingBlockEntity target) {
        j.cyclePlanned = true;
        Line line = line(j);
        j.returnCargo = line.returnCargoEnabled;
        j.cycleReturnFilter = line.returnFilter;
        j.outboundBatch = captureBatch(line.filter, target.generation);
        j.returnBatch = new DeliveryCargoBatch();
        j.returnSnapshot = false;
        j.visitGreeted = false;
        j.outwardCargo = false;
        j.returnCargoAboard = false;
    }

    private static void resetCycle(Journey j) {
        j.cyclePlanned = false;
        j.returnCargo = false;
        j.cycleReturnFilter = CargoFilter.ANY;
        j.returnSnapshot = false;
        j.visitGreeted = false;
        j.outboundBatch = new DeliveryCargoBatch();
        j.returnBatch = new DeliveryCargoBatch();
        j.outwardCargo = false;
        j.returnCargoAboard = false;
        j.pickupSlot = -1;
        j.pickupItem = ItemStack.EMPTY;
        j.pickupTicks = 0;
    }

    private void tickLoading(
            ServerWorld server,
            Journey j,
            FisherySkiffEntity boat,
            RiverDeliveryLandingBlockEntity source,
            RiverDeliveryLandingBlockEntity receiver,
            FisheryDockhandEntity worker,
            boolean returning) {
        j.status = returning ? Status.RETURN_LOADING : Status.LOADING;
        if (j.returnRequested || !returning && routeChangePending()) {
            cancelTransfer(j);
            j.pickupSlot = -1;
            j.pickupItem = ItemStack.EMPTY;
            j.pickupTicks = 0;
            if (returning) beginReturn(j, boat);
            else {
                j.phase = Phase.HOME;
                resetCycle(j);
            }
            markDirty();
            return;
        }
        if (!returning
                && (j.route.isEmpty()
                        || j.route.size() - 1 > maxRouteSteps()
                        || j.arrival == null
                        || !receiver.berthPositions().contains(j.arrival))) {
            if (server.getTime() < j.searchRetryAt) {
                j.status = Status.NO_SURVEY;
                return;
            }
            if (j.arrival == null || !receiver.berthPositions().contains(j.arrival)) {
                receiver.releaseIncoming(j.boat);
                j.arrival = receiver.reserveIncoming(server, this, j.boat);
                j.route = List.of();
                j.search = null;
                if (j.arrival == null) {
                    j.status = Status.DESTINATION_NO_BERTH;
                    return;
                }
            }
            j.route = List.of();
            prepareRoute(server, j, receiver);
            if (j.route.isEmpty()) return;
        }
        if (j.transfer != null) {
            if (!j.transfer.workerId.equals(worker.getUuid())) {
                cancelTransfer(j);
                j.pickupSlot = -1;
                j.pickupItem = ItemStack.EMPTY;
                markDirty();
                return;
            }
            var result = j.transfer.tick(worker, boat);
            if (result == RiverDeliveryTransfer.Result.DONE) {
                j.visitGreeted = true;
                j.transfer = null;
                markDirty();
            } else if (result == RiverDeliveryTransfer.Result.ABORTED) {
                j.transfer.cancel(worker);
                j.transfer = null;
                j.pickupSlot = -1;
                j.pickupItem = ItemStack.EMPTY;
                j.pickupTicks = 0;
                markDirty();
            } else {
                if (worker.deliveryPathBlocked()) j.status = Status.WORKER_PATH_BLOCKED;
                markDirty();
            }
            return;
        }
        DeliveryCargoBatch batch = returning ? j.returnBatch : j.outboundBatch;
        if (j.pickupSlot < 0
                || j.pickupItem.isEmpty()
                || !ItemStack.areItemsAndComponentsEqual(source.cargoStack(j.pickupSlot), j.pickupItem)
                || batch.remaining(j.pickupItem) <= 0
                || source.eligibleCargo(j.pickupSlot, receiver.generation) <= 0) {
            j.pickupSlot = source.nextBatchSlot(batch, receiver.generation, boat, receiver);
            j.pickupTicks = 0;
            j.pickupItem = j.pickupSlot < 0
                    ? ItemStack.EMPTY
                    : source.cargoStack(j.pickupSlot).copyWithCount(1);
        }
        if (j.pickupSlot < 0) {
            worker.releaseDelivery(boat.getUuid());
            if (returning) {
                beginReturn(j, boat);
                return;
            }
            boolean collection = j.returnCargo && targetReturnCargo(targetFor(server, j), j.cycleReturnFilter) >= 0;
            if (!boat.isEmpty() || collection) {
                beginTrip(server, j, boat);
                return;
            }
            j.phase = Phase.HOME;
            resetCycle(j);
            releaseUnusedReservation(j, receiver);
            j.status = Status.NO_CARGO;
            markDirty();
            return;
        }
        if (source.upgrades().crane()) {
            craneLoad(j, boat, source, receiver, worker, batch);
            return;
        }
        // Do not claim the worker during its return walk; another waiting hull can
        // take its turn when the centre becomes free.
        if (worker.hasCargo()
                || !worker.deliveryAt(false)
                || !source.workerTurn(boat.getUuid())
                || !worker.reserveDelivery(boat.getUuid())) {
            j.status = workerWaitStatus(worker);
            return;
        }
        if (j.pickupTicks == 0) source.lastServedBoat = boat.getUuid();
        worker.deliveryHold(FisheryDockhandEntity.UNLOADING, true);
        worker.deliveryFace(source.pos.toCenterPos());
        worker.socialState().audio().unloading(++j.pickupTicks);
        markDirty();
        if (j.pickupTicks < source.handlingTicks()) return;
        ItemStack stack = source.cargoStack(j.pickupSlot);
        int quantity = Math.min(
                Math.min(boat.deliveryParcelLimit(), batch.remaining(stack)),
                source.eligibleCargo(j.pickupSlot, receiver.generation));
        quantity = Math.min(quantity, Math.min(boatCapacityFor(boat, stack), receiver.capacityAfterCargo(boat, stack)));
        if (quantity <= 0) {
            worker.releaseDelivery(boat.getUuid());
            j.pickupSlot = -1;
            j.pickupItem = ItemStack.EMPTY;
            j.pickupTicks = 0;
            markDirty();
            return;
        }
        Map<UUID, Integer> priorOrigins = source.cargoOrigins(j.pickupSlot);
        ItemStack parcel = source.removeCargo(j.pickupSlot, quantity, receiver.generation);
        if (parcel.isEmpty()) {
            worker.releaseDelivery(boat.getUuid());
            j.pickupSlot = -1;
            j.pickupItem = ItemStack.EMPTY;
            j.pickupTicks = 0;
            return;
        }
        Map<UUID, Integer> remainingOrigins = source.cargoOrigins(j.pickupSlot), pickedOrigins = new LinkedHashMap<>();
        for (var entry : priorOrigins.entrySet()) {
            int taken = entry.getValue() - remainingOrigins.getOrDefault(entry.getKey(), 0);
            if (taken > 0) pickedOrigins.put(entry.getKey(), taken);
        }
        batch.taken(parcel, parcel.getCount());
        worker.setPickedUpCargo(parcel, pickedOrigins);
        worker.socialState().audio().delivered(parcel.getCount());
        j.pickupSlot = -1;
        j.pickupItem = ItemStack.EMPTY;
        j.pickupTicks = 0;
        j.transfer = new RiverDeliveryTransfer(worker, boat, true, !j.visitGreeted, boat.deliveryParcelLimit(), null);
        markDirty();
    }

    /** The loaded stop the boat's route delivers to, or null when it is unloaded, gone or replaced. */
    @Nullable
    private RiverDeliveryLandingBlockEntity targetFor(ServerWorld server, Journey j) {
        Line line = line(j);
        var target = loaded(server, line.destination);
        return target != null && target.generation.equals(line.destinationGeneration) ? target : null;
    }

    private int targetReturnCargo(@Nullable RiverDeliveryLandingBlockEntity target, CargoFilter selected) {
        return target == null ? -1 : target.nextSendableSlot(selected, this);
    }

    private void beginTrip(ServerWorld server, Journey j, FisherySkiffEntity boat) {
        // A cached graph is discovery evidence, not permission to sail through a
        // freshly changed channel. This one departure check is at most321 loaded cells.
        for (BlockPos cell : j.route)
            // Unloaded stretches keep their verified water; the hull waits at the edge of loaded terrain.
            if (FisheryUpgrades.loaded(server, cell) && !passable(server, cell)) {
                var hub = transportHub == null ? null : TransportHubManager.loadedHub(server, transportHub);
                if (hub != null && hubGeneration != null && hubGeneration.equals(hub.generationId()))
                    hub.invalidateRoute(cell, land());
                j.route = List.of();
                j.search = null;
                j.searchRetryAt = 0;
                j.status = Status.ROUTE_BLOCKED;
                markDirty();
                return;
            }
        if (j.route.size() < 2) {
            j.status = Status.ROUTE_BLOCKED;
            return;
        }
        // A wagon or cargo skiff travels a road pulled straight across the ground or water it can use, not the
        // route's staircase.
        j.trip = FisheryTrip.delivery(
                j.route,
                server.getRandom().nextLong(),
                land() ? WagonRoad.plan(server, j.route) : WagonRoad.planWater(server, j.route, TRANSPORT_HALF));
        j.progress = 0;
        j.phase = Phase.OUTBOUND;
        j.outwardCargo = !boat.isEmpty();
        j.returnSnapshot = false;
        j.visitGreeted = false;
        boat.bindDelivery(pos, j.arrival, generation);
        markDirty();
    }

    private void beginReturn(Journey j, FisherySkiffEntity boat) {
        j.returnCargoAboard = j.phase == Phase.RETURN_LOADING && !boat.isEmpty();
        j.pickupSlot = -1;
        j.pickupItem = ItemStack.EMPTY;
        j.pickupTicks = 0;
        j.visitGreeted = false;
        if (j.trip == null) {
            j.status = Status.ROUTE_BLOCKED;
            return;
        }
        j.phase = Phase.RETURNING;
        j.progress = j.trip.returnStart();
        boat.bindDelivery(pos, j.home, generation);
        markDirty();
    }

    private boolean canDock(UUID boat, BlockPos berth) {
        return berth != null
                && berthPositions().contains(berth)
                && incoming.values().stream().noneMatch(i -> i.berth.equals(berth) && !i.boat.equals(boat));
    }

    private boolean dockAt(
            Journey j, FisherySkiffEntity boat, RiverDeliveryLandingBlockEntity landing, @Nullable BlockPos berth) {
        if (berth == null || !landing.canDock(boat.getUuid(), berth)) return false;
        boat.bindDelivery(pos, berth, generation);
        Vec3d mooring = landing.mooringPosition(berth);
        float yaw = FisheryFleet.yaw(landing.launchFacing());
        if (moored(boat, mooring) && boat.facing(yaw)) return true;
        boat.drivePose(new FisheryAnimation.Pose(mooring, yaw, boat.wheelAngle(1), 18, false, false, 0, 1), true);
        // Moored, a hull still swinging round to face out of the bay counts as docked: it turns while it loads.
        return moored(boat, mooring);
    }

    private static boolean moored(FisherySkiffEntity boat, Vec3d mooring) {
        return boat.docked() && boat.getPos().squaredDistanceTo(mooring) < .12 * .12;
    }

    /** A hull moored at {@code berth} that has not yet swung round to face out of the bay keeps turning. */
    private static void finishSwing(
            FisherySkiffEntity boat, RiverDeliveryLandingBlockEntity landing, @Nullable BlockPos berth) {
        if (berth == null) return;
        Vec3d mooring = landing.mooringPosition(berth);
        float yaw = FisheryFleet.yaw(landing.launchFacing());
        if (moored(boat, mooring) && !boat.facing(yaw))
            boat.drivePose(new FisheryAnimation.Pose(mooring, yaw, boat.wheelAngle(1), 18, false, false, 0, 1), true);
    }

    private void travel(ServerWorld server, Journey j, FisherySkiffEntity boat, boolean returning) {
        if (j.trip == null || j.route.isEmpty()) {
            j.status = Status.ROUTE_BLOCKED;
            return;
        }
        var target = returning ? this : targetFor(server, j);
        BlockPos berth = returning ? j.home : j.arrival;
        if (target == null) {
            j.status = Status.DESTINATION_UNAVAILABLE;
            return;
        }
        if (!returning && target.loadedWorker() == null) {
            j.status = Status.DESTINATION_NO_CREW;
            return;
        }
        if (berth == null || !target.berthPositions().contains(berth)) {
            j.status = Status.ROUTE_BLOCKED;
            return;
        }
        boat.bindDelivery(pos, berth, generation);
        int end = returning ? j.trip.returnEnd() : j.trip.outwardEnd();
        if (j.progress >= end) {
            if (dockAt(j, boat, target, berth)) {
                j.phase = returning ? Phase.HOME : Phase.UNLOADING;
                j.transfer = null;
                markDirty();
            } else j.status = Status.ROUTE_BLOCKED;
            return;
        }
        float next = Math.min(end, j.progress + (float) boat.transportSpeedMultiplier());
        FisheryAnimation.Pose pose = voyagePose(j.trip, next);
        FisheryAnimation.Pose delivery = new FisheryAnimation.Pose(
                pose.position(), pose.yaw(), pose.wheelAngle(), 18, false, returning, 0, pose.dockProgress());
        // Leaving the terrain where entities tick (near players or a held landing), the boat travels as stowed
        // data on the same voyage clock instead of stopping, or being saved into a chunk that then unloads.
        if (!ticking(server, boat.getPos()) || !ticking(server, pose.position())) {
            if (stow(j, boat)) {
                j.progress = next;
                j.status = returning ? Status.RETURNING : Status.OUTBOUND;
                markDirty();
                return;
            }
        }
        if (boat.drivePose(delivery, false)) {
            j.progress = next;
            j.status = returning ? Status.RETURNING : Status.OUTBOUND;
            markDirty();
        } else if (boat.getPos().squaredDistanceTo(target.mooringPosition(berth)) < .6 * .6) {
            // Beside its own mooring, a hull held off by a neighbour tied at the next berth can only make
            // separating moves; the remaining docking curve may edge closer to that neighbour forever. Finish
            // with the direct mooring approach, which moves away from it.
            j.progress = end;
            markDirty();
        } else
            j.status = server.isChunkLoaded(
                            ChunkSectionPos.getSectionCoord(pose.position().x),
                            ChunkSectionPos.getSectionCoord(pose.position().z))
                    ? Status.ROUTE_BLOCKED
                    : Status.WAITING_FOR_TERRAIN;
    }

    /**
     * Adapts a known route to another berth of the same destination: trims it if it already passes that berth's
     * water, or extends it through at most a dozen loaded, navigable cells at the destination. Returns an empty
     * route when neither works, so the hub plans it from scratch.
     */
    static List<BlockPos> rerouteToBerth(ServerWorld server, List<BlockPos> route, BlockPos end) {
        if (route.size() < 2 || route.getLast().getY() != end.getY()) return List.of();
        int passed = route.indexOf(end);
        if (passed > 0) return List.copyOf(route.subList(0, passed + 1));
        BlockPos from = route.getLast();
        if (from.getManhattanDistance(end) > 12) return List.of();
        Map<BlockPos, BlockPos> parents = new HashMap<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        parents.put(from, from);
        queue.add(from);
        while (!queue.isEmpty() && parents.size() < 512) {
            BlockPos cell = queue.poll();
            if (cell.equals(end)) {
                List<BlockPos> extension = new ArrayList<>();
                for (BlockPos at = end; !at.equals(from); at = parents.get(at)) extension.add(at);
                List<BlockPos> next = new ArrayList<>(route);
                next.addAll(extension.reversed());
                return next.size() - 1 <= RiverDeliveryRoute.MAX_STEPS ? List.copyOf(next) : List.of();
            }
            if (cell.getManhattanDistance(from) >= 12) continue;
            for (Direction direction : Direction.Type.HORIZONTAL) {
                BlockPos next = cell.offset(direction);
                if (!parents.containsKey(next) && FisheryManager.navigableSurface(server, next)) {
                    parents.put(next, cell);
                    queue.add(next);
                }
            }
        }
        return List.of();
    }

    /** GameTest areas are always force-loaded; tests mark river positions as unwatched through this. */
    @Nullable
    static java.util.function.Predicate<BlockPos> unwatchedForTests;

    private static boolean ticking(ServerWorld server, Vec3d at) {
        BlockPos pos = BlockPos.ofFloored(at);
        if (unwatchedForTests != null && unwatchedForTests.test(pos)) return false;
        return server.isChunkLoaded(
                        ChunkSectionPos.getSectionCoord(pos.getX()), ChunkSectionPos.getSectionCoord(pos.getZ()))
                && server.shouldTickEntity(pos);
    }

    /** Takes a travelling hull out of the world into this journey, keeping its whole saved state. */
    private boolean stow(Journey j, FisherySkiffEntity boat) {
        NbtCompound data = new NbtCompound();
        if (boat.hasVehicle() || !boat.saveNbt(data)) return false;
        j.stowedBoat = data;
        j.stowedSpeed = boat.transportSpeedMultiplier();
        j.lastBoatPos = boat.getBlockPos().asLong();
        boat.socialState().interrupt();
        // "Unloaded" rather than discarded: the hull is not destroyed, and nothing else saves it meanwhile.
        boat.remove(net.minecraft.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK);
        markDirty();
        return true;
    }

    /** Puts a stowed hull back into the world at a voyage pose. Returns false, still stowed, if it cannot. */
    private boolean materialize(ServerWorld server, Journey j, Vec3d at, float yaw, boolean force) {
        if (j.stowedBoat == null) return true;
        var created = net.minecraft.entity.EntityType.getEntityFromNbt(j.stowedBoat, server);
        if (created.isEmpty() || !(created.get() instanceof FisherySkiffEntity boat)) {
            RiversAndRoots.LOGGER.error("Could not restore stowed delivery boat {}; keeping its saved data", j.boat);
            return false;
        }
        boat.refreshPositionAndAngles(at.x, at.y, at.z, yaw, 0);
        if (!force && !boat.canAppearAt(server)) return false;
        if (!server.spawnEntity(boat)) return false;
        j.stowedBoat = null;
        j.lastBoatPos = boat.getBlockPos().asLong();
        markDirty();
        return true;
    }

    /** A stowed voyage keeps the planned clock and reappears wherever its pose reaches ticking terrain. */
    private void tickStowed(ServerWorld server, Journey j) {
        boolean returning = j.phase == Phase.RETURNING;
        if (j.trip == null || j.phase != Phase.OUTBOUND && !returning) {
            // Stowing only happens under way; restore the hull at its home berth if that ever changes.
            Vec3d home = mooringPosition(j.home);
            if (ticking(server, home)) materialize(server, j, home, FisheryFleet.yaw(launchFacing()), true);
            j.status = Status.BOAT_UNAVAILABLE;
            return;
        }
        int end = returning ? j.trip.returnEnd() : j.trip.outwardEnd();
        float next = Math.min(end, j.progress + j.stowedSpeed);
        var pose = voyagePose(j.trip, next);
        if (ticking(server, pose.position())) {
            if (materialize(server, j, pose.position(), pose.yaw(), false)) {
                j.progress = next;
                j.status = returning ? Status.RETURNING : Status.OUTBOUND;
            } else j.status = Status.ROUTE_BLOCKED;
            return;
        }
        if (j.progress >= end) {
            // Arrived on the clock, but the berth is not loaded and ticking: wait there, stowed.
            j.status = Status.WAITING_FOR_TERRAIN;
            return;
        }
        j.progress = next;
        j.status = returning ? Status.RETURNING : Status.OUTBOUND;
        markDirty();
    }

    /** Boats currently crossing river nobody is near, stored as data rather than entities. */
    public int stowedBoats() {
        return (int)
                journeys.values().stream().filter(j -> j.stowedBoat != null).count();
    }

    /** True while this route has something to do; idle routes let their chunks unload after a short grace. */
    boolean hasWork() {
        for (int route = 0; route < MAX_ROUTES; route++) if (hasWork(route)) return true;
        return false;
    }

    private boolean hasWork(int route) {
        Line line = line(route);
        if (line.paused || line.destination == null) return false;
        for (Journey j : journeys.values())
            if (j.line == route
                    && (j.stowedBoat != null
                            || j.phase != Phase.HOME
                            || j.transfer != null
                            || !IDLE_STATUSES.contains(j.status))) return true;
        return false;
    }

    /** Holds both landings (and any hull saved into an unloaded chunk) while the route works. */
    private void refreshChunkHold(ServerWorld server) {
        var loader = DeliveryChunkLoader.get(server);
        if (hasWork()) lastWorkTick = server.getTime();
        if (!DeliveryChunkLoader.enabled()
                || linkedRoutes() == 0
                || server.getTime() - lastWorkTick > CHUNK_HOLD_GRACE) {
            loader.release(server, pos);
            return;
        }
        var chunks = DeliveryChunkLoader.area(pos, new it.unimi.dsi.fastutil.longs.LongOpenHashSet());
        // Every route still at work keeps its destination loaded; a quiet one lets that stop go.
        boolean any = false;
        for (int route = 0; route < MAX_ROUTES; route++)
            if (hasWork(route)) {
                DeliveryChunkLoader.area(lines[route].destination, chunks);
                any = true;
            }
        if (!any)
            for (Line line : lines) if (line.destination != null) DeliveryChunkLoader.area(line.destination, chunks);
        for (Journey j : journeys.values())
            if (j.stowedBoat == null
                    && j.lastBoatPos != Long.MIN_VALUE
                    && (j.phase == Phase.OUTBOUND || j.phase == Phase.RETURNING)
                    && loadedBoat(j) == null) {
                BlockPos last = BlockPos.fromLong(j.lastBoatPos);
                chunks.add(net.minecraft.util.math.ChunkPos.toLong(last.getX() >> 4, last.getZ() >> 4));
            }
        loader.hold(server, pos, chunks);
    }

    private void unload(
            ServerWorld server,
            Journey j,
            FisherySkiffEntity boat,
            RiverDeliveryLandingBlockEntity target,
            @Nullable BlockPos berth,
            boolean atHome) {
        if (!dockAt(j, boat, target, berth)) {
            j.status = Status.ROUTE_BLOCKED;
            return;
        }
        // Capture return stock before the first outward parcel reaches this dock.
        if (!atHome && !j.returnSnapshot) {
            j.returnBatch =
                    j.returnCargo ? target.captureBatch(j.cycleReturnFilter, generation) : new DeliveryCargoBatch();
            j.returnSnapshot = true;
            markDirty();
        }
        FisheryDockhandEntity worker = target.loadedWorker();
        if (worker == null) {
            j.status = atHome ? Status.SOURCE_NO_CREW : Status.DESTINATION_NO_CREW;
            return;
        }
        j.status = Status.UNLOADING;
        if (j.transfer != null) {
            if (!j.transfer.workerId.equals(worker.getUuid())) {
                cancelTransfer(j);
                markDirty();
                return;
            }
            var result = j.transfer.tick(worker, boat);
            if (result == RiverDeliveryTransfer.Result.DONE || result == RiverDeliveryTransfer.Result.ABORTED) {
                if (result == RiverDeliveryTransfer.Result.DONE) j.visitGreeted = true;
                j.transfer.cancel(worker);
                j.transfer = null;
                markDirty();
            } else {
                if (worker.deliveryPathBlocked()) j.status = Status.WORKER_PATH_BLOCKED;
                markDirty();
            }
            return;
        }
        if (worker.hasCargo() || worker.deliveryReserved() || !worker.deliveryAt(false)) {
            j.status = worker.hasCargo() && target.capacityFor(worker.carriedStack()) == 0
                    ? Status.DESTINATION_FULL
                    : workerWaitStatus(worker);
            return;
        }
        if (boat.isEmpty()) {
            if (atHome) {
                if (j.returnCargoAboard && deliveredTrips < Integer.MAX_VALUE) deliveredTrips++;
                var remote = targetFor(server, j);
                if (remote != null) releaseUnusedReservation(j, remote);
                j.phase = Phase.HOME;
                j.trip = null;
                j.progress = 0;
                resetCycle(j);
            } else if (j.trip != null) {
                if (j.outwardCargo && deliveredTrips < Integer.MAX_VALUE) deliveredTrips++;
                j.outwardCargo = false;
                if (j.returnCargo && !j.returnRequested) {
                    j.phase = Phase.RETURN_LOADING;
                    j.pickupSlot = -1;
                    j.pickupItem = ItemStack.EMPTY;
                    j.pickupTicks = 0;
                } else beginReturn(j, boat);
            }
            markDirty();
            return;
        }
        ItemStack first = RiverDeliveryTransfer.firstCargo(boat);
        int capacity = target.capacityFor(first);
        if (capacity <= 0) {
            j.status = Status.DESTINATION_FULL;
            return;
        }
        if (!target.workerTurn(boat.getUuid()) || !worker.reserveDelivery(boat.getUuid())) {
            j.status = Status.WORKER_BUSY;
            return;
        }
        target.lastServedBoat = boat.getUuid();
        UUID origin = atHome ? (j.returnCargoAboard ? line(j).destinationGeneration : null) : generation;
        if (target.upgrades().crane()) {
            craneUnload(j, boat, target, worker, origin);
            return;
        }
        j.transfer = new RiverDeliveryTransfer(
                worker, boat, false, !j.visitGreeted, Math.min(boat.deliveryParcelLimit(), capacity), origin);
        markDirty();
    }
    /**
     * Crane loading: the landing's crew works the crane, which lifts whole stacks straight from storage into the
     * hold. Each stack moves inside one tick, so it is only ever in one inventory, and the same batch, receiving
     * space and return-protection checks apply as for a carried parcel.
     */
    private void craneLoad(
            Journey j,
            FisherySkiffEntity boat,
            RiverDeliveryLandingBlockEntity source,
            RiverDeliveryLandingBlockEntity receiver,
            FisheryDockhandEntity worker,
            DeliveryCargoBatch batch) {
        if (worker.hasCargo()
                || !worker.deliveryAt(false)
                || !source.workerTurn(boat.getUuid())
                || !worker.reserveDelivery(boat.getUuid())) {
            j.status = workerWaitStatus(worker);
            return;
        }
        source.lastServedBoat = boat.getUuid();
        worker.deliveryHold(FisheryDockhandEntity.UNLOADING, true);
        worker.deliveryFace(boat.getPos());
        markDirty();
        // The crane works between cycles without holding the crew, so turns stay fair between hulls.
        if (++j.pickupTicks < CRANE_CYCLE_TICKS) {
            worker.releaseDelivery(boat.getUuid());
            return;
        }
        j.pickupTicks = 0;
        j.pickupSlot = -1;
        j.pickupItem = ItemStack.EMPTY;
        int moved = 0;
        for (int n = 0; n < CRANE_STACKS; n++) {
            int slot = source.nextBatchSlot(batch, receiver.generation, boat, receiver);
            if (slot < 0) break;
            ItemStack stack = source.cargoStack(slot);
            int quantity = Math.min(
                    Math.min(stack.getCount(), batch.remaining(stack)),
                    Math.min(
                            source.eligibleCargo(slot, receiver.generation),
                            Math.min(boatCapacityFor(boat, stack), receiver.capacityAfterCargo(boat, stack))));
            if (quantity <= 0) break;
            Map<UUID, Integer> prior = source.cargoOrigins(slot);
            ItemStack parcel = source.removeCargo(slot, quantity, receiver.generation);
            if (parcel.isEmpty()) break;
            Map<UUID, Integer> after = source.cargoOrigins(slot), picked = new LinkedHashMap<>();
            for (var entry : prior.entrySet()) {
                int taken = entry.getValue() - after.getOrDefault(entry.getKey(), 0);
                if (taken > 0) picked.put(entry.getKey(), taken);
            }
            int accepted = boat.receiveCargoHandover(UUID.randomUUID(), parcel, parcel.getCount(), picked);
            if (accepted < parcel.getCount()) source.insertCargo(parcel.copyWithCount(parcel.getCount() - accepted));
            batch.taken(parcel, accepted);
            moved += accepted;
            if (accepted < parcel.getCount()) break;
        }
        worker.releaseDelivery(boat.getUuid());
        if (moved > 0) craneSound(source);
    }

    /** Crane unloading: whole stacks go straight from the hold into the receiving landing and its store. */
    private void craneUnload(
            Journey j,
            FisherySkiffEntity boat,
            RiverDeliveryLandingBlockEntity target,
            FisheryDockhandEntity worker,
            @Nullable UUID origin) {
        worker.deliveryHold(FisheryDockhandEntity.UNLOADING, false);
        worker.deliveryFace(boat.getPos());
        markDirty();
        if (++j.pickupTicks < CRANE_CYCLE_TICKS) {
            worker.releaseDelivery(boat.getUuid());
            return;
        }
        j.pickupTicks = 0;
        int moved = 0;
        for (int n = 0; n < CRANE_STACKS; n++) {
            ItemStack first = RiverDeliveryTransfer.firstCargo(boat);
            if (first.isEmpty()) break;
            int capacity = target.capacityFor(first);
            if (capacity <= 0) {
                j.status = Status.DESTINATION_FULL;
                break;
            }
            var parcel = boat.transferCargoParcel(UUID.randomUUID(), first, Math.min(first.getMaxCount(), capacity));
            if (parcel.stack().isEmpty()) break;
            ItemStack left = target.depositCargo(parcel.stack(), parcel.origins(), origin);
            if (!left.isEmpty()) boat.receiveCargoHandover(UUID.randomUUID(), left, left.getCount(), Map.of());
            moved += parcel.stack().getCount() - left.getCount();
            if (!left.isEmpty()) break;
        }
        worker.releaseDelivery(boat.getUuid());
        if (moved > 0) craneSound(target);
    }

    private static void craneSound(RiverDeliveryLandingBlockEntity landing) {
        if (landing.world == null) return;
        BlockPos crane =
                landing.pos.offset(landing.launchFacing().getOpposite()).up();
        landing.world.playSound(
                null,
                crane,
                net.minecraft.sound.SoundEvents.BLOCK_CHAIN_STEP,
                net.minecraft.sound.SoundCategory.BLOCKS,
                .8F,
                .9F);
        landing.world.playSound(
                null,
                crane,
                net.minecraft.sound.SoundEvents.BLOCK_BARREL_CLOSE,
                net.minecraft.sound.SoundCategory.BLOCKS,
                .5F,
                1.1F);
    }

    /**
     * Puts unloaded cargo into storage with the same receipt rules as a worker's deposit: goods from the other end
     * are marked as received from it, and home cargo keeps its recorded origins. Returns what did not fit.
     */
    ItemStack depositCargo(ItemStack cargo, Map<UUID, Integer> origins, @Nullable UUID origin) {
        if (origin != null || origins.isEmpty()) return insertReceivedCargo(cargo, origin);
        ItemStack pending = cargo.copy();
        int recorded = 0;
        for (var entry : origins.entrySet()) {
            int amount = Math.min(entry.getValue(), pending.getCount());
            ItemStack left = insertReceivedCargo(cargo.copyWithCount(amount), entry.getKey());
            pending.decrement(amount - left.getCount());
            recorded += left.getCount();
        }
        int fresh = pending.getCount() - recorded;
        if (fresh > 0) {
            ItemStack left = insertCargo(cargo.copyWithCount(fresh));
            pending.decrement(fresh - left.getCount());
        }
        return pending;
    }

    /** One shared worker gives waiting home and visiting hulls turns between parcels. */
    private boolean workerTurn(UUID wanted) {
        if (!(world instanceof ServerWorld server)) return true;
        List<UUID> order = new ArrayList<>(journeys.keySet());
        for (UUID id : incoming.keySet()) if (!order.contains(id)) order.add(id);
        int start = lastServedBoat == null
                ? 0
                : Math.floorMod(order.indexOf(lastServedBoat) + 1, Math.max(1, order.size()));
        for (int n = 0; n < order.size(); n++) {
            UUID id = order.get((start + n) % order.size());
            Journey candidate = journeys.get(id);
            RiverDeliveryLandingBlockEntity source = this;
            if (candidate == null) {
                Incoming reservation = incoming.get(id);
                source = reservation == null ? null : loaded(server, reservation.source);
                if (source == null || !source.generation.equals(reservation.generation)) continue;
                candidate = source.journeys.get(id);
            }
            if (candidate == null) continue;
            var hull = source.loadedBoat(candidate);
            if (hull == null) continue;
            boolean loading = !candidate.returnRequested
                    && candidate.phase == (source == this ? Phase.LOADING : Phase.RETURN_LOADING)
                    && candidate.pickupSlot >= 0;
            boolean unloading = candidate.phase == (source == this ? Phase.HOME_UNLOADING : Phase.UNLOADING)
                    && !hull.isEmpty()
                    && capacityFor(RiverDeliveryTransfer.firstCargo(hull)) > 0;
            if (loading || unloading) return id.equals(wanted);
        }
        return true;
    }

    @Nullable
    private BlockPos reserveIncoming(ServerWorld server, RiverDeliveryLandingBlockEntity source, UUID boat) {
        cleanIncoming(server);
        Incoming existing = incoming.get(boat);
        if (existing != null
                && existing.source.equals(source.pos)
                && existing.generation.equals(source.generation)
                && berthPositions().contains(existing.berth)) return existing.berth;
        if (incoming.size() >= 5) return null;
        for (BlockPos berth : berthPositions()) {
            if (incoming.values().stream().anyMatch(i -> i.berth.equals(berth))) continue;
            boolean homeOccupied = false;
            for (Journey own : journeys.values())
                if (own.home.equals(berth)) {
                    var hull = loadedBoat(own);
                    if (hull == null
                            || own.phase == Phase.HOME
                            || own.phase == Phase.LOADING
                            || own.phase == Phase.HOME_UNLOADING
                            || hull.getPos().squaredDistanceTo(mooringPosition(berth)) < 4) {
                        homeOccupied = true;
                        break;
                    }
                }
            if (homeOccupied || !passable(server, launchWater(berth))) continue;
            // A loose player-placed hull still occupies real receiving water, even without an assignment.
            Vec3d mooring = mooringPosition(berth);
            var arriving = server.getEntity(boat);
            double half = arriving instanceof FisherySkiffEntity hull ? hull.getWidth() * .5 : .45;
            Box water = new Box(
                    mooring.x - half - .015,
                    mooring.y,
                    mooring.z - half - .015,
                    mooring.x + half + .015,
                    mooring.y + .66,
                    mooring.z + half + .015);
            if (!server.getEntitiesByClass(
                            FisherySkiffEntity.class,
                            water,
                            hull -> hull.isAlive() && !hull.getUuid().equals(boat))
                    .isEmpty()) continue;
            incoming.put(boat, new Incoming(boat, source.pos.toImmutable(), source.generation, berth));
            markDirty();
            return berth;
        }
        return null;
    }

    private void releaseIncoming(UUID boat) {
        if (incoming.remove(boat) != null) markDirty();
    }

    private void releaseUnusedReservation(Journey j, RiverDeliveryLandingBlockEntity target) {
        target.releaseIncoming(j.boat);
        j.arrival = null;
        j.route = List.of();
        j.search = null;
    }

    private void releaseHomeReservations(int route) {
        if (!(world instanceof ServerWorld server)) return;
        for (Journey j : journeys.values()) {
            if (j.line != route || j.phase != Phase.HOME) continue;
            var target = targetFor(server, j);
            if (target != null) releaseUnusedReservation(j, target);
        }
    }

    private void cleanIncoming(ServerWorld server) {
        boolean changed = incoming.values().removeIf(i -> {
            if (!FisheryUpgrades.loaded(server, i.berth)) return false;
            if (!berthPositions().contains(i.berth)) return true;
            if (!FisheryUpgrades.loaded(server, i.source)) return false;
            var source = loaded(server, i.source);
            if (source == null || !source.generation.equals(i.generation) || !source.ownsSkiff(i.boat)) return true;
            Journey j = source.journeys.get(i.boat);
            var boat = source.loadedBoat(j);
            if (!source.line(j).matches(pos, generation) || !i.berth.equals(j.arrival)) return true;
            return boat != null
                    && (j.phase == Phase.RETURNING
                            || j.phase == Phase.HOME_UNLOADING
                            || j.phase == Phase.HOME && j.trip != null && j.progress >= j.trip.returnEnd())
                    && boat.getPos().squaredDistanceTo(mooringPosition(i.berth)) > 4;
        });
        if (changed) markDirty();
    }

    private void prepareRoute(ServerWorld server, Journey j, RiverDeliveryLandingBlockEntity target) {
        j.status = Status.SURVEYING;
        if (server.getTime() < j.searchRetryAt) {
            j.status = Status.NO_SURVEY;
            return;
        }
        if (!AiWorkBudget.isDecisionTick(server, j.boat, 5) || !AiWorkBudget.tryAcquire(server, j.boat)) return;
        var hub = transportHub == null || hubGeneration == null
                ? null
                : TransportHubManager.loadedHub(server, transportHub);
        if (hub != null && hubGeneration.equals(hub.generationId())) {
            List<BlockPos> planned =
                    hub.plannedRoute(launchWater(j.home), target.launchWater(j.arrival), maxRouteSteps(), land());
            if (!planned.isEmpty()) {
                j.route = planned;
                j.search = null;
                j.status = Status.READY;
                markDirty();
                return;
            }
            if (!hub.routePending(launchWater(j.home), target.launchWater(j.arrival), maxRouteSteps(), land())) {
                releaseUnusedReservation(j, target);
                j.status = Status.NO_SURVEY;
                j.searchRetryAt = server.getTime() + 100;
            }
            return;
        }
        if (land()) {
            // Without its hub a depot still finds its own road, with the same bounded search the hub uses.
            BlockPos from = launchWater(j.home), to = target.launchWater(j.arrival);
            if (j.landSearch == null
                    || !j.landSearch.start().equals(from)
                    || !j.landSearch.end().equals(to)) j.landSearch = new LandRouteSearch(from, to, maxRouteSteps());
            j.landSearch.step(server, LandRoutePlanner.MAX_SLICE);
            if (!j.landSearch.done()) return;
            j.route = j.landSearch.result();
            j.landSearch = null;
            if (j.route.isEmpty()) {
                releaseUnusedReservation(j, target);
                j.status = Status.NO_SURVEY;
                j.searchRetryAt = server.getTime() + 100;
            } else j.status = Status.READY;
            markDirty();
            return;
        }
        RiverSection hubSurvey = null;
        RiverSurveyTableBlockEntity table = null;
        if (hubSurvey == null) {
            table = boundTable == null ? null : FisheryManager.loadedTable(server, boundTable);
            if (table == null) {
                if (bindingSearch == null) bindingSearch = new FisheryManager.BindingSearch(pos);
                if (!bindingSearch.step(server)) return;
                table = bindingSearch.result();
                bindingSearch = null;
                if (table == null) {
                    releaseUnusedReservation(j, target);
                    j.status = Status.NO_SURVEY;
                    j.searchRetryAt = server.getTime() + 100;
                    return;
                }
                boundTable = table.getPos().toImmutable();
                markDirty();
            }
            // A survey's ecological capacity limit is not a disconnected-water verdict.
            // Dispatch still proves every route cell within that bounded snapshot against live terrain.
            if (table.section() == null) {
                releaseUnusedReservation(j, target);
                j.status = Status.NO_SURVEY;
                j.searchRetryAt = server.getTime() + 100;
                return;
            }
        }
        if (j.search == null || !j.search.validTable())
            j.search = hubSurvey != null
                    ? new RiverDeliveryRoute(
                            hubSurvey, launchWater(j.home), target.launchWater(j.arrival), maxRouteSteps())
                    : new RiverDeliveryRoute(
                            table, launchWater(j.home), target.launchWater(j.arrival), maxRouteSteps());
        j.search.step(server, 128);
        if (j.search.done()) {
            j.route = j.search.result();
            j.search = null;
            if (j.route.isEmpty()) {
                releaseUnusedReservation(j, target);
                j.status = Status.NO_SURVEY;
                j.searchRetryAt = server.getTime() + 100;
            } else j.status = Status.READY;
            markDirty();
        }
    }

    void serviceUnreservedWorker(FisheryDockhandEntity worker) {
        if (!worker.deliveryAt(false)) {
            worker.deliveryGoTo(false);
            return;
        }
        if (!worker.hasCargo()) {
            worker.deliveryHold(FisheryDockhandEntity.IDLE, false);
            depositTicks = 0;
            return;
        }
        worker.deliveryHold(FisheryDockhandEntity.UNLOADING, false);
        worker.deliveryFace(pos.toCenterPos());
        worker.socialState().audio().unloading(++depositTicks);
        if (depositTicks < handlingTicks()) return;
        depositTicks = 0;
        int before = worker.carriedStack().getCount();
        depositWorkerCargo(worker);
        worker.socialState().audio().delivered(before - worker.carriedStack().getCount());
        markDirty();
    }

    private void depositWorkerCargo(FisheryDockhandEntity worker) {
        ItemStack carried = worker.carriedStack();
        Map<UUID, Integer> origins = worker.pickupCargoOrigins();
        if (origins.isEmpty()) {
            worker.retainDeliveryCargo(insertReceivedCargo(carried, worker.deliveryCargoOrigin()));
            return;
        }
        // A cancelled pickup restores the actual portions' old origins. Merely
        // carrying stock across the deck must not turn received cargo into fresh stock.
        ItemStack pending = carried.copy();
        Map<UUID, Integer> leftOrigins = new LinkedHashMap<>();
        for (var entry : origins.entrySet()) {
            int amount = Math.min(entry.getValue(), pending.getCount());
            ItemStack left = insertReceivedCargo(carried.copyWithCount(amount), entry.getKey());
            int moved = amount - left.getCount();
            pending.decrement(moved);
            if (left.getCount() > 0) leftOrigins.put(entry.getKey(), left.getCount());
        }
        int fresh = pending.getCount()
                - leftOrigins.values().stream().mapToInt(Integer::intValue).sum();
        if (fresh > 0) {
            ItemStack left = insertCargo(carried.copyWithCount(fresh));
            pending.decrement(fresh - left.getCount());
        }
        worker.setPickedUpCargo(pending, leftOrigins);
    }

    @Nullable
    private DeliveryCargoStoreBlockEntity store() {
        return world == null ? null : DeliveryUpgrades.store(world, pos, getCachedState());
    }

    private ItemStack cargoStack(int slot) {
        if (slot >= 0 && slot < 27) return inventory.get(slot);
        var store = store();
        return store != null && slot >= 27 && slot < 54 ? store.getStack(slot - 27) : ItemStack.EMPTY;
    }

    ItemStack removeCargo(int slot, int amount, UUID recipient) {
        if (slot >= 0 && slot < 27) {
            cargoLedger.protect(recipient);
            try {
                return removeStack(slot, amount);
            } finally {
                cargoLedger.protect(null);
            }
        }
        var store = store();
        return store != null && slot >= 27 && slot < 54
                ? store.takeCargo(slot - 27, amount, recipient)
                : ItemStack.EMPTY;
    }

    int eligibleCargo(int slot, UUID recipient) {
        if (slot >= 0 && slot < 27) return cargoLedger.eligible(this, slot, recipient);
        var store = store();
        return store != null && slot >= 27 && slot < 54 ? store.eligibleCargo(slot - 27, recipient) : 0;
    }

    private Map<UUID, Integer> cargoOrigins(int slot) {
        if (slot >= 0 && slot < 27) return cargoLedger.origins(this, slot);
        var store = store();
        return store != null && slot >= 27 && slot < 54 ? store.cargoOrigins(slot - 27) : Map.of();
    }

    private int nextFilteredSlot(CargoFilter selected) {
        for (int i = 0; i < 54; i++) {
            var stack = cargoStack(i);
            if (!stack.isEmpty() && selected.matches(stack)) return i;
        }
        return -1;
    }

    private int nextEligibleSlot(CargoFilter selected, UUID recipient) {
        for (int i = 0; i < 54; i++) {
            var stack = cargoStack(i);
            if (!stack.isEmpty() && selected.matches(stack) && eligibleCargo(i, recipient) > 0) return i;
        }
        return -1;
    }

    private int nextSendableSlot(CargoFilter selected, RiverDeliveryLandingBlockEntity receiver) {
        for (int i = 0; i < 54; i++) {
            var stack = cargoStack(i);
            if (!stack.isEmpty()
                    && selected.matches(stack)
                    && eligibleCargo(i, receiver.generation) > 0
                    && receiver.capacityFor(stack) > 0) return i;
        }
        return -1;
    }

    private DeliveryCargoBatch captureBatch(CargoFilter selected, UUID recipient) {
        DeliveryCargoBatch batch = new DeliveryCargoBatch();
        for (int i = 0; i < 54; i++) {
            ItemStack stack = cargoStack(i);
            if (!stack.isEmpty() && selected.matches(stack)) batch.add(stack, eligibleCargo(i, recipient));
        }
        return batch;
    }

    private int nextBatchSlot(
            DeliveryCargoBatch batch,
            UUID recipient,
            FisherySkiffEntity boat,
            RiverDeliveryLandingBlockEntity receiver) {
        for (int i = 0; i < 54; i++) {
            ItemStack stack = cargoStack(i);
            if (!stack.isEmpty()
                    && batch.remaining(stack) > 0
                    && eligibleCargo(i, recipient) > 0
                    && boatCapacityFor(boat, stack) > 0
                    && receiver.capacityAfterCargo(boat, stack) > 0) return i;
        }
        return -1;
    }

    private boolean hasStoredCargo() {
        for (int i = 0; i < 54; i++) if (!cargoStack(i).isEmpty()) return true;
        return false;
    }

    private static Status workerWaitStatus(FisheryDockhandEntity worker) {
        return worker.deliveryPathBlocked() ? Status.WORKER_PATH_BLOCKED : Status.WORKER_BUSY;
    }

    public int capacityFor(ItemStack offered) {
        int capacity = capacityIn(this, offered);
        var store = store();
        return capacity + (store == null ? 0 : capacityIn(store, offered));
    }

    private int capacityAfterCargo(FisherySkiffEntity boat, ItemStack offered) {
        var store = store();
        SimpleInventory projection = new SimpleInventory(store == null ? 27 : 54);
        for (int i = 0; i < projection.size(); i++)
            projection.setStack(i, cargoStack(i).copy());
        for (int i = 0; i < boat.size(); i++)
            if (!boat.getStack(i).isEmpty()
                    && !insertInto(projection, boat.getStack(i), null).isEmpty()) return 0;
        return capacityIn(projection, offered);
    }

    private static int boatCapacityFor(FisherySkiffEntity boat, ItemStack offered) {
        int capacity = 0;
        for (int i = 0; i < boat.availableCargoSlots(); i++) {
            ItemStack stack = boat.getStack(i);
            if (stack.isEmpty()) capacity += Math.min(boat.getMaxCountPerStack(), offered.getMaxCount());
            else if (ItemStack.areItemsAndComponentsEqual(stack, offered))
                capacity += Math.max(0, Math.min(boat.getMaxCountPerStack(), stack.getMaxCount()) - stack.getCount());
        }
        return capacity;
    }

    private static int capacityIn(Inventory inv, ItemStack offered) {
        int capacity = 0;
        for (int i = 0; i < inv.size(); i++) {
            ItemStack stack = inv.getStack(i);
            if (stack.isEmpty()) capacity += Math.min(inv.getMaxCountPerStack(), offered.getMaxCount());
            else if (ItemStack.areItemsAndComponentsEqual(stack, offered))
                capacity += Math.max(0, Math.min(inv.getMaxCountPerStack(), stack.getMaxCount()) - stack.getCount());
        }
        return capacity;
    }

    public ItemStack insertCargo(ItemStack offered) {
        return insertReceivedCargo(offered, null);
    }

    ItemStack insertReceivedCargo(ItemStack offered, @Nullable UUID origin) {
        ItemStack remainder = insertInto(this, offered, origin);
        var store = store();
        if (store != null && !remainder.isEmpty()) remainder = insertInto(store, remainder, origin);
        if (remainder.getCount() != offered.getCount() && world != null)
            world.updateComparators(pos, getCachedState().getBlock());
        return remainder;
    }

    private static void recordReceived(Inventory inventory, int slot, @Nullable UUID origin, int count) {
        if (origin == null || count <= 0) return;
        if (inventory instanceof RiverDeliveryLandingBlockEntity landing) {
            landing.cargoLedger.received(landing, slot, origin, count);
            landing.markDirty();
        } else if (inventory instanceof DeliveryCargoStoreBlockEntity store) store.receivedCargo(slot, origin, count);
    }

    private static ItemStack insertInto(Inventory inventory, ItemStack offered, @Nullable UUID origin) {
        ItemStack remaining = offered.copy();
        if (remaining.isEmpty()) return remaining;
        for (int pass = 0; pass < 2; pass++)
            for (int i = 0; i < inventory.size() && !remaining.isEmpty(); i++) {
                ItemStack existing = inventory.getStack(i);
                if (pass == 0 && !existing.isEmpty() && ItemStack.areItemsAndComponentsEqual(existing, remaining)) {
                    int n = Math.min(
                            remaining.getCount(),
                            Math.max(
                                    0,
                                    Math.min(inventory.getMaxCountPerStack(), existing.getMaxCount())
                                            - existing.getCount()));
                    if (n > 0) {
                        existing.increment(n);
                        remaining.decrement(n);
                        inventory.markDirty();
                        recordReceived(inventory, i, origin, n);
                    }
                } else if (pass == 1 && existing.isEmpty()) {
                    int n = Math.min(
                            remaining.getCount(), Math.min(inventory.getMaxCountPerStack(), remaining.getMaxCount()));
                    inventory.setStack(i, remaining.copyWithCount(n));
                    remaining.decrement(n);
                    recordReceived(inventory, i, origin, n);
                }
            }
        return remaining;
    }

    private void forgetDestroyed(ServerWorld server) {
        var state = FisheryCrewState.get(server);
        if (workerId != null && state.destroyedAt(workerId) != Long.MIN_VALUE) {
            state.forget(workerId);
            workerId = null;
            markDirty();
        }
        for (var it = journeys.values().iterator(); it.hasNext(); ) {
            Journey j = it.next();
            if (state.destroyedAt(j.boat) != Long.MIN_VALUE) {
                cancelTransfer(j);
                state.forget(j.boat);
                it.remove();
                markDirty();
            }
        }
    }

    public void decommission() {
        var worker = loadedWorker();
        if (worker != null) worker.retireWithCargo();
        for (Journey j : journeys.values()) {
            cancelTransfer(j);
            // A stowed hull comes back at this landing's water with its cargo rather than vanishing.
            if (j.stowedBoat != null && world instanceof ServerWorld server)
                materialize(server, j, mooringPosition(j.home), FisheryFleet.yaw(launchFacing()), true);
            var boat = loadedBoat(j);
            if (boat != null) boat.releaseFromFishery();
        }
        bindingSearch = null;
        if (world instanceof ServerWorld server) DeliveryChunkLoader.get(server).release(server, pos);
    }

    @Override
    public int size() {
        return 27;
    }

    @Override
    protected DefaultedList<ItemStack> getHeldStacks() {
        return inventory;
    }

    @Override
    protected void setHeldStacks(DefaultedList<ItemStack> stacks) {
        inventory = stacks;
    }

    @Override
    public ItemStack removeStack(int slot, int count) {
        ItemStack taken = Inventories.splitStack(inventory, slot, count);
        if (!taken.isEmpty()) markDirty();
        return taken;
    }

    @Override
    public ItemStack removeStack(int slot) {
        ItemStack taken = Inventories.removeStack(inventory, slot);
        if (!taken.isEmpty()) markDirty();
        return taken;
    }

    @Override
    public void setStack(int slot, ItemStack stack) {
        cargoLedger.clearSlot(slot);
        inventory.set(slot, stack);
        stack.capCount(getMaxCount(stack));
        markDirty();
    }

    @Override
    public void clear() {
        inventory.clear();
        cargoLedger.clear();
        markDirty();
    }

    @Override
    public void markDirty() {
        if (cargoLedger != null) cargoLedger.reconcile(this);
        super.markDirty();
    }

    @Override
    protected Text getContainerName() {
        return Text.translatable(land() ? "block.riversandroots.wagon_depot" : "block.riversandroots.delivery_landing");
    }

    @Override
    protected ScreenHandler createScreenHandler(int syncId, PlayerInventory player) {
        return new RiverDeliveryScreenHandler(syncId, player, this);
    }

    @Override
    public int[] getAvailableSlots(Direction side) {
        return SLOTS;
    }

    @Override
    public boolean canInsert(int slot, ItemStack stack, @Nullable Direction side) {
        return true;
    }

    @Override
    public boolean canExtract(int slot, ItemStack stack, Direction side) {
        return true;
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.writeNbt(nbt, lookup);
        Inventories.writeNbt(nbt, inventory, lookup);
        nbt.putUuid("DeliveryGeneration", generation);
        nbt.put("DeliveryCargoOrigins", cargoLedger.write(this, lookup));
        if (workerId != null) nbt.putUuid("DeliveryWorker", workerId);
        if (lastServedBoat != null) nbt.putUuid("LastServedBoat", lastServedBoat);
        lines[0].write(nbt, lookup);
        NbtList extra = new NbtList();
        for (int route = 1; route < MAX_ROUTES; route++) {
            NbtCompound line = new NbtCompound();
            lines[route].write(line, lookup);
            extra.add(line);
        }
        nbt.put("ExtraRoutes", extra);
        if (boundTable != null) nbt.putLong("SurveyTable", boundTable.asLong());
        if (transportHub != null && hubGeneration != null) {
            nbt.putLong("TransportHub", transportHub.asLong());
            nbt.putUuid("TransportHubGeneration", hubGeneration);
        }
        nbt.putInt("DeliveredTrips", deliveredTrips);
        nbt.putInt("DepositTicks", depositTicks);
        NbtList fleet = new NbtList();
        for (Journey j : journeys.values()) fleet.add(writeJourney(j, lookup));
        nbt.put("DeliveryFleet", fleet);
        NbtList reservations = new NbtList();
        for (Incoming i : incoming.values()) {
            NbtCompound n = new NbtCompound();
            n.putUuid("Boat", i.boat);
            n.putLong("Source", i.source.asLong());
            n.putUuid("Generation", i.generation);
            n.putLong("Berth", i.berth.asLong());
            reservations.add(n);
        }
        nbt.put("IncomingBoats", reservations);
        // Keep the primary old keys readable for migration tooling; the bounded fleet is authoritative in new saves.
        if (primary() != null) {
            nbt.putUuid("DeliveryBoat", primary().boat);
            nbt.copyFrom(writeJourney(primary(), lookup));
        }
    }

    private NbtCompound writeJourney(Journey j, RegistryWrapper.WrapperLookup lookup) {
        NbtCompound nbt = new NbtCompound();
        nbt.putUuid("Boat", j.boat);
        nbt.putLong("HomeBerth", j.home.asLong());
        nbt.putInt("Route", j.line);
        if (j.arrival != null) nbt.putLong("ArrivalBerth", j.arrival.asLong());
        nbt.putBoolean("ReturnRequested", j.returnRequested);
        nbt.putString("DeliveryPhase", j.phase.name());
        nbt.putInt("DeliveryStatus", j.status.ordinal());
        nbt.putInt("PickupSlot", j.pickupSlot);
        nbt.putInt("PickupTicks", j.pickupTicks);
        if (!j.pickupItem.isEmpty()) nbt.put("PickupItem", j.pickupItem.encode(lookup));
        nbt.putBoolean("CargoCyclePlanned", j.cyclePlanned);
        nbt.putBoolean("CycleReturnCargo", j.returnCargo);
        nbt.putBoolean("ReturnCargoSnapshot", j.returnSnapshot);
        nbt.putBoolean("VisitGreeted", j.visitGreeted);
        nbt.putBoolean("OutwardCargo", j.outwardCargo);
        nbt.putBoolean("ReturnCargoAboard", j.returnCargoAboard);
        if (j.stowedBoat != null) {
            nbt.put("StowedBoat", j.stowedBoat.copy());
            nbt.putFloat("StowedSpeed", j.stowedSpeed);
        }
        if (j.lastBoatPos != Long.MIN_VALUE) nbt.putLong("LastBoatPos", j.lastBoatPos);
        if (!j.cycleReturnFilter.any()) {
            nbt.put("CycleReturnFilters", j.cycleReturnFilter.write(lookup));
            nbt.put("CycleReturnFilter", j.cycleReturnFilter.first().encode(lookup));
        }
        nbt.put("OutboundCargoBatch", j.outboundBatch.write(lookup));
        nbt.put("ReturnCargoBatch", j.returnBatch.write(lookup));
        if (!j.route.isEmpty())
            nbt.putLongArray(
                    "DeliveryRoute",
                    j.route.stream().mapToLong(BlockPos::asLong).toArray());
        if (j.trip != null) {
            NbtCompound t = new NbtCompound();
            t.putLong("Seed", j.trip.seed());
            t.putInt("Departure", j.trip.departure());
            t.putInt("Outward", j.trip.outwardTicks());
            t.putInt("PauseAfter", j.trip.pauseAfterTicks());
            t.putInt("Pause", j.trip.pauseTicks());
            t.putInt("Fishing", j.trip.fishingTicks());
            t.putInt("Return", j.trip.returnTicks());
            if (!j.trip.road().isEmpty())
                t.putIntArray(
                        "Road",
                        j.trip.road().stream().mapToInt(Integer::intValue).toArray());
            t.putFloat("Progress", j.progress);
            nbt.put("DeliveryTrip", t);
        }
        if (j.transfer != null) nbt.put("DeliveryTransfer", j.transfer.write(lookup));
        return nbt;
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.readNbt(nbt, lookup);
        inventory = DefaultedList.ofSize(27, ItemStack.EMPTY);
        Inventories.readNbt(nbt, inventory, lookup);
        cargoLedger.read(nbt.getList("DeliveryCargoOrigins", NbtElement.COMPOUND_TYPE), this, lookup);
        generation = nbt.containsUuid("DeliveryGeneration") ? nbt.getUuid("DeliveryGeneration") : UUID.randomUUID();
        workerId = nbt.containsUuid("DeliveryWorker") ? nbt.getUuid("DeliveryWorker") : null;
        lastServedBoat = nbt.containsUuid("LastServedBoat") ? nbt.getUuid("LastServedBoat") : null;
        lines[0].read(nbt, lookup, pos, land());
        NbtList extra = nbt.getList("ExtraRoutes", NbtElement.COMPOUND_TYPE);
        for (int route = 1; route < MAX_ROUTES; route++)
            lines[route].read(
                    route - 1 < extra.size() ? extra.getCompound(route - 1) : new NbtCompound(), lookup, pos, land());
        boundTable = nbt.contains("SurveyTable", NbtElement.LONG_TYPE)
                ? BlockPos.fromLong(nbt.getLong("SurveyTable"))
                : null;
        if (boundTable != null
                && (Math.abs(boundTable.getX() - pos.getX()) > 16
                        || Math.abs(boundTable.getZ() - pos.getZ()) > 16
                        || Math.abs(boundTable.getY() - pos.getY()) > 8)) boundTable = null;
        transportHub = nbt.contains("TransportHub", NbtElement.LONG_TYPE) && nbt.containsUuid("TransportHubGeneration")
                ? BlockPos.fromLong(nbt.getLong("TransportHub"))
                : null;
        hubGeneration = transportHub == null ? null : nbt.getUuid("TransportHubGeneration");
        deliveredTrips = Math.max(0, nbt.getInt("DeliveredTrips"));
        depositTicks = Math.clamp(nbt.getInt("DepositTicks"), 0, 20);
        journeys.clear();
        NbtList list = nbt.getList("DeliveryFleet", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < Math.min(5, list.size()); i++) {
            Journey j = readJourney(list.getCompound(i), lookup, false);
            if (j != null
                    && !journeys.containsKey(j.boat)
                    && journeys.values().stream().noneMatch(old -> old.home.equals(j.home))) journeys.put(j.boat, j);
        }
        if (!nbt.contains("DeliveryFleet", NbtElement.LIST_TYPE) && nbt.containsUuid("DeliveryBoat")) {
            Journey j = readJourney(nbt, lookup, true);
            if (j != null) journeys.put(j.boat, j);
        }
        incoming.clear();
        NbtList reservations = nbt.getList("IncomingBoats", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < Math.min(5, reservations.size()); i++) {
            var n = reservations.getCompound(i);
            if (!n.containsUuid("Boat") || !n.containsUuid("Generation")) continue;
            BlockPos berth = BlockPos.fromLong(n.getLong("Berth")), source = BlockPos.fromLong(n.getLong("Source"));
            if (berth.getY() != pos.getY()
                    || berth.getManhattanDistance(pos) > 2
                    // Wagon depots may stand at different heights; a Range Tower doubles the reach.
                    || !land() && source.getY() != pos.getY()
                    || LandRoutes.horizontal(source, pos) > RiverDeliveryRoute.MAX_STEPS + 4) continue;
            UUID id = n.getUuid("Boat");
            incoming.put(id, new Incoming(id, source, n.getUuid("Generation"), berth));
        }
        bindingSearch = null;
        layoutTick = Long.MIN_VALUE;
    }

    @Nullable
    private Journey readJourney(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup, boolean legacy) {
        if (!nbt.containsUuid(legacy ? "DeliveryBoat" : "Boat")) return null;
        BlockPos home = legacy ? pos : BlockPos.fromLong(nbt.getLong("HomeBerth"));
        if (home.getY() != pos.getY() || home.getManhattanDistance(pos) > 2) return null;
        Journey j = new Journey(nbt.getUuid(legacy ? "DeliveryBoat" : "Boat"), home);
        // Boats saved before stops had several routes all ran the first.
        j.line = Math.clamp(nbt.getInt("Route"), 0, MAX_ROUTES - 1);
        BlockPos destination = line(j).destination;
        j.arrival = nbt.contains("ArrivalBerth", NbtElement.LONG_TYPE)
                ? BlockPos.fromLong(nbt.getLong("ArrivalBerth"))
                : destination;
        if (j.arrival != null
                && (destination == null
                        || j.arrival.getY() != destination.getY()
                        || j.arrival.getManhattanDistance(destination) > 2)) j.arrival = destination;
        try {
            j.phase = Phase.valueOf(nbt.getString("DeliveryPhase"));
        } catch (IllegalArgumentException invalid) {
            j.phase = Phase.HOME;
        }
        j.status = Status.values()[Math.clamp(nbt.getInt("DeliveryStatus"), 0, Status.values().length - 1)];
        j.returnRequested = nbt.getBoolean("ReturnRequested");
        j.pickupSlot =
                nbt.contains("PickupSlot", NbtElement.INT_TYPE) ? Math.clamp(nbt.getInt("PickupSlot"), -1, 53) : -1;
        j.pickupTicks = Math.clamp(nbt.getInt("PickupTicks"), 0, 20);
        j.pickupItem = nbt.contains("PickupItem", NbtElement.COMPOUND_TYPE)
                ? ItemStack.fromNbt(lookup, nbt.getCompound("PickupItem")).orElse(ItemStack.EMPTY)
                : ItemStack.EMPTY;
        j.cyclePlanned = nbt.getBoolean("CargoCyclePlanned");
        j.returnCargo = nbt.getBoolean("CycleReturnCargo");
        j.returnSnapshot = nbt.getBoolean("ReturnCargoSnapshot");
        j.visitGreeted = nbt.getBoolean("VisitGreeted");
        j.returnCargoAboard = nbt.getBoolean("ReturnCargoAboard");
        j.outwardCargo = nbt.contains("OutwardCargo", NbtElement.BYTE_TYPE)
                ? nbt.getBoolean("OutwardCargo")
                : j.phase == Phase.OUTBOUND || j.phase == Phase.UNLOADING;
        j.cycleReturnFilter = CargoFilter.read(nbt, "CycleReturnFilters", "CycleReturnFilter", lookup);
        if (nbt.contains("StowedBoat", NbtElement.COMPOUND_TYPE)) {
            j.stowedBoat = nbt.getCompound("StowedBoat").copy();
            j.stowedSpeed = Math.clamp(nbt.getFloat("StowedSpeed"), 1F, 2F);
        }
        j.lastBoatPos = nbt.contains("LastBoatPos", NbtElement.LONG_TYPE) ? nbt.getLong("LastBoatPos") : Long.MIN_VALUE;
        j.outboundBatch = DeliveryCargoBatch.read(nbt.getList("OutboundCargoBatch", NbtElement.COMPOUND_TYPE), lookup);
        j.returnBatch = DeliveryCargoBatch.read(nbt.getList("ReturnCargoBatch", NbtElement.COMPOUND_TYPE), lookup);
        long[] points = nbt.getLongArray("DeliveryRoute");
        List<BlockPos> restored = new ArrayList<>();
        if (points.length >= 2 && points.length <= RiverDeliveryRoute.MAX_STEPS + 1) {
            for (long encoded : points) {
                BlockPos p = BlockPos.fromLong(encoded);
                // A river route stays on one water level; a wagon road climbs or drops a block at a time.
                boolean step = restored.isEmpty()
                        || (land()
                                ? LandRoutes.horizontal(restored.getLast(), p) == 1
                                        && Math.abs(restored.getLast().getY() - p.getY()) <= 1
                                : restored.getLast().getManhattanDistance(p) == 1);
                if (!land() && p.getY() != pos.getY() || !step) {
                    restored.clear();
                    break;
                }
                restored.add(p);
            }
            if (!restored.isEmpty() && !restored.getFirst().equals(launchWater(home))) restored.clear();
        }
        j.route = List.copyOf(restored);
        if (!j.route.isEmpty() && nbt.contains("DeliveryTrip", NbtElement.COMPOUND_TYPE)) {
            var t = nbt.getCompound("DeliveryTrip");
            j.trip = new FisheryTrip(
                    j.route,
                    t.getLong("Seed"),
                    t.getInt("Departure"),
                    t.getInt("Outward"),
                    t.getInt("PauseAfter"),
                    t.getInt("Pause"),
                    t.getInt("Fishing"),
                    t.getInt("Return"),
                    java.util.Arrays.stream(t.getIntArray("Road")).boxed().toList());
            float progress = t.getFloat("Progress");
            j.progress = Float.isFinite(progress) ? Math.clamp(progress, 0, j.trip.returnEnd()) : 0;
        }
        j.transfer = nbt.contains("DeliveryTransfer", NbtElement.COMPOUND_TYPE)
                ? RiverDeliveryTransfer.read(nbt.getCompound("DeliveryTransfer"), lookup)
                : null;
        if ((j.phase == Phase.OUTBOUND || j.phase == Phase.RETURNING || j.phase == Phase.RETURN_LOADING)
                && j.trip == null) {
            line(j).paused = true;
            j.status = Status.ROUTE_BLOCKED;
        }
        return j;
    }

    @Override
    public void removeFromCopiedStackNbt(NbtCompound nbt) {
        super.removeFromCopiedStackNbt(nbt);
        for (String key : new String[] {
            "Items",
            "DeliveryGeneration",
            "DeliveryWorker",
            "DeliveryBoat",
            "Destination",
            "DestinationGeneration",
            "DestinationName",
            "ExtraRoutes",
            "SurveyTable",
            "DeliveryFilter",
            "Paused",
            "ReturnRequested",
            "ReturnAllRequested",
            "DeliveryPhase",
            "DeliveryStatus",
            "DeliveredTrips",
            "DepositTicks",
            "PickupSlot",
            "PickupTicks",
            "PickupItem",
            "DeliveryRoute",
            "DeliveryTrip",
            "DeliveryTransfer",
            "DeliveryFleet",
            "IncomingBoats",
            "TransportHub",
            "TransportHubGeneration",
            "Boat",
            "HomeBerth",
            "ArrivalBerth",
            "DeliveryCargoOrigins",
            "LastServedBoat",
            "DeliveryReturnEnabled",
            "DeliveryReturnFilter",
            "CargoCyclePlanned",
            "CycleReturnCargo",
            "ReturnCargoSnapshot",
            "VisitGreeted",
            "OutwardCargo",
            "ReturnCargoAboard",
            "CycleReturnFilter",
            "OutboundCargoBatch",
            "ReturnCargoBatch"
        }) nbt.remove(key);
    }
}
