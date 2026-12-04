package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import java.util.*;
import net.minecraft.item.ItemStack;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Bounded route snapshots for the actual world-camera view. Unknown chunks are never requested. */
public record TransportHubPayload(
        UUID session,
        BlockPos hub,
        UUID generation,
        long revision,
        boolean open,
        boolean closed,
        int progress,
        String notice,
        List<BlockPos> water,
        List<LandingView> landings,
        List<BoatView> boats,
        List<RouteView> candidates,
        int routesChecked,
        int routesTotal,
        boolean routePlanning,
        long routesRevision)
        implements CustomPayload {
    public static final int MAX_LANDINGS = 32,
            /** Porter Huts listed after the landings and depots; they never take part in route planning. */
            MAX_HUTS = 16,
            MAX_STOPS = MAX_LANDINGS + MAX_HUTS,
            MAX_BOATS = 160,
            MAX_WATER = 2048,
            MAX_ROUTE = 641,
            MAX_CANDIDATES = 496,
            MAX_REASONS = 1024,
            MAX_SAMPLES = 6,
            /** A landing or depot runs one route per berth, up to five; a Porter Hut up to three. */
            MAX_STOP_ROUTES = 5;
    // Distinct capability: older clients receive update guidance, never a shifted packet layout.
    public static final Id<TransportHubPayload> ID = new Id<>(RiversAndRoots.id("transport_hub_v6"));

    public record LandingView(
            BlockPos pos,
            UUID generation,
            String name,
            int status,
            int range,
            int berths,
            int assigned,
            boolean worker,
            boolean paused,
            boolean canClear,
            boolean hasDestination,
            BlockPos destination,
            String filter,
            List<BlockPos> route,
            boolean returnCargoEnabled,
            String returnFilter,
            int kind,
            List<ItemStack> sendSamples,
            List<ItemStack> returnSamples,
            int routeIndex,
            int routeSlots,
            List<OtherRoute> otherRoutes) {
        /** River Delivery Landing, Wagon Depot and Porter Hut stops; routes only join stops of one kind. */
        public static final int WATER = 0, LAND = 1, WALK = 2;

        /**
         * Every field above that describes one route (status, destination, cargo, path) describes {@code routeIndex},
         * the route this player has picked at this stop. The stop's other linked routes come with just enough to draw
         * them and to pick them.
         */
        public record OtherRoute(int index, BlockPos destination, List<BlockPos> path) {
            public OtherRoute {
                destination = destination.toImmutable();
                path = List.copyOf(path.subList(0, Math.min(MAX_ROUTE, path.size())));
            }
        }

        public LandingView {
            pos = pos.toImmutable();
            destination = destination.toImmutable();
            name = shorten(name, 120);
            filter = shorten(filter, 120);
            returnFilter = shorten(returnFilter, 120);
            route = List.copyOf(route.subList(0, Math.min(MAX_ROUTE, route.size())));
            if (kind < WATER || kind > WALK) throw new IllegalArgumentException("Invalid transport stop kind");
            sendSamples = samples(sendSamples);
            returnSamples = samples(returnSamples);
            routeSlots = Math.clamp(routeSlots, 1, MAX_STOP_ROUTES);
            routeIndex = Math.clamp(routeIndex, 0, routeSlots - 1);
            otherRoutes = List.copyOf(otherRoutes.subList(0, Math.min(MAX_STOP_ROUTES - 1, otherRoutes.size())));
        }

        /** A stop showing its first route only, as stops were before they had several. */
        public LandingView(
                BlockPos pos,
                UUID generation,
                String name,
                int status,
                int range,
                int berths,
                int assigned,
                boolean worker,
                boolean paused,
                boolean canClear,
                boolean hasDestination,
                BlockPos destination,
                String filter,
                List<BlockPos> route,
                boolean returnCargoEnabled,
                String returnFilter,
                int kind,
                List<ItemStack> sendSamples,
                List<ItemStack> returnSamples) {
            this(
                    pos,
                    generation,
                    name,
                    status,
                    range,
                    berths,
                    assigned,
                    worker,
                    paused,
                    canClear,
                    hasDestination,
                    destination,
                    filter,
                    route,
                    returnCargoEnabled,
                    returnFilter,
                    kind,
                    sendSamples,
                    returnSamples,
                    0,
                    1,
                    List.of());
        }

        /** The stop's route going to {@code destination}: the one shown, another, or -1 when none does. */
        public int routeTo(BlockPos destination) {
            if (hasDestination && this.destination.equals(destination)) return routeIndex;
            for (var other : otherRoutes) if (other.destination.equals(destination)) return other.index;
            return -1;
        }

        /** The first route slot with no destination, or -1 when every route is in use. */
        public int freeRoute() {
            for (int index = 0; index < routeSlots; index++) {
                if (index == routeIndex ? hasDestination : routeTo(index)) continue;
                return index;
            }
            return -1;
        }

        private boolean routeTo(int index) {
            for (var other : otherRoutes) if (other.index == index) return true;
            return false;
        }

        /** A stop with only its cargo descriptions, as older callers and tests build it. */
        public LandingView(
                BlockPos pos,
                UUID generation,
                String name,
                int status,
                int range,
                int berths,
                int assigned,
                boolean worker,
                boolean paused,
                boolean canClear,
                boolean hasDestination,
                BlockPos destination,
                String filter,
                List<BlockPos> route,
                boolean returnCargoEnabled,
                String returnFilter,
                boolean land) {
            this(
                    pos,
                    generation,
                    name,
                    status,
                    range,
                    berths,
                    assigned,
                    worker,
                    paused,
                    canClear,
                    hasDestination,
                    destination,
                    filter,
                    route,
                    returnCargoEnabled,
                    returnFilter,
                    land ? LAND : WATER,
                    List.of(),
                    List.of());
        }

        private static List<ItemStack> samples(List<ItemStack> stacks) {
            return stacks.stream()
                    .filter(stack -> !stack.isEmpty())
                    .limit(MAX_SAMPLES)
                    .map(stack -> stack.copyWithCount(1))
                    .toList();
        }

        public boolean land() {
            return kind == LAND;
        }

        public boolean walk() {
            return kind == WALK;
        }

        /** Whether a route may join this stop to the other: never across kinds. */
        public boolean pairs(LandingView other) {
            return kind == other.kind;
        }

        public LandingView(
                BlockPos pos,
                UUID generation,
                String name,
                int status,
                int range,
                int berths,
                int assigned,
                boolean worker,
                boolean paused,
                boolean canClear,
                boolean hasDestination,
                BlockPos destination,
                String filter,
                List<BlockPos> route) {
            this(
                    pos,
                    generation,
                    name,
                    status,
                    range,
                    berths,
                    assigned,
                    worker,
                    paused,
                    canClear,
                    hasDestination,
                    destination,
                    filter,
                    route,
                    false,
                    "Any item");
        }

        /** A river Delivery Landing; Wagon Depots pass {@code land}. */
        public LandingView(
                BlockPos pos,
                UUID generation,
                String name,
                int status,
                int range,
                int berths,
                int assigned,
                boolean worker,
                boolean paused,
                boolean canClear,
                boolean hasDestination,
                BlockPos destination,
                String filter,
                List<BlockPos> route,
                boolean returnCargoEnabled,
                String returnFilter) {
            this(
                    pos,
                    generation,
                    name,
                    status,
                    range,
                    berths,
                    assigned,
                    worker,
                    paused,
                    canClear,
                    hasDestination,
                    destination,
                    filter,
                    route,
                    returnCargoEnabled,
                    returnFilter,
                    false);
        }
    }

    public record AssignmentView(BlockPos source, UUID sourceGeneration, boolean eligible, String message) {
        public AssignmentView {
            source = source.toImmutable();
            message = shorten(message, 120);
        }
    }

    public record BoatView(
            UUID id,
            Vec3d pos,
            String name,
            boolean crew,
            boolean assigned,
            BlockPos owner,
            int cargo,
            int speedTier,
            int capacityTier,
            List<AssignmentView> assignments) {
        public BoatView {
            name = shorten(name, 120);
            owner = owner.toImmutable();
            if (!Double.isFinite(pos.x + pos.y + pos.z)) throw new IllegalArgumentException("Invalid boat position");
            assignments = List.copyOf(assignments.subList(0, Math.min(MAX_LANDINGS, assignments.size())));
        }

        public BoatView(
                UUID id,
                Vec3d pos,
                String name,
                boolean crew,
                boolean assigned,
                BlockPos owner,
                int cargo,
                int speedTier,
                int capacityTier) {
            this(id, pos, name, crew, assigned, owner, cargo, speedTier, capacityTier, List.of());
        }
    }
    /** One physical line per pair. The permitted outward direction may differ with range upgrades. */
    public record RouteView(
            BlockPos start,
            UUID startGeneration,
            BlockPos end,
            UUID endGeneration,
            boolean forwardAllowed,
            boolean reverseAllowed,
            List<BlockPos> path) {
        public RouteView {
            start = start.toImmutable();
            end = end.toImmutable();
            path = List.copyOf(path);
            if (path.size() < 2 || path.size() > MAX_ROUTE || !forwardAllowed && !reverseAllowed)
                throw new IllegalArgumentException("Invalid transport candidate");
            // River routes stay on one water level; overland routes may climb or drop one block per step.
            for (int i = 1; i < path.size(); i++) {
                BlockPos a = path.get(i - 1), b = path.get(i);
                if (Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ()) != 1
                        || Math.abs(a.getY() - b.getY()) > 1)
                    throw new IllegalArgumentException("Non-contiguous transport candidate");
            }
        }

        public int steps() {
            return path.size() - 1;
        }
    }

    public TransportHubPayload {
        hub = hub.toImmutable();
        progress = Math.clamp(progress, 0, 100);
        notice = shorten(notice, 800);
        water = List.copyOf(water.subList(0, Math.min(MAX_WATER, water.size())));
        landings = List.copyOf(landings.subList(0, Math.min(MAX_STOPS, landings.size())));
        boats = List.copyOf(boats.subList(0, Math.min(MAX_BOATS, boats.size())));
        candidates = List.copyOf(candidates.subList(0, Math.min(MAX_CANDIDATES, candidates.size())));
        routesTotal = Math.clamp(routesTotal, 0, MAX_CANDIDATES);
        routesChecked = Math.clamp(routesChecked, 0, routesTotal);
    }

    public TransportHubPayload(
            UUID session,
            BlockPos hub,
            UUID generation,
            long revision,
            boolean open,
            boolean closed,
            int progress,
            String notice,
            List<BlockPos> water,
            List<LandingView> landings,
            List<BoatView> boats) {
        this(
                session,
                hub,
                generation,
                revision,
                open,
                closed,
                progress,
                notice,
                water,
                landings,
                boats,
                List.of(),
                0,
                0,
                false,
                0);
    }

    private static String shorten(String value, int max) {
        return value.substring(0, Math.min(max, value.length()));
    }

    private static int count(RegistryByteBuf b, int max) {
        int n = b.readVarInt();
        if (n < 0 || n > max) throw new IllegalArgumentException("Invalid transport snapshot size");
        return n;
    }

    private static void positions(RegistryByteBuf b, List<BlockPos> positions) {
        b.writeVarInt(positions.size());
        for (var p : positions) b.writeBlockPos(p);
    }

    private static List<BlockPos> positions(RegistryByteBuf b, int max) {
        List<BlockPos> list = new ArrayList<>();
        for (int n = count(b, max); n > 0; n--) list.add(b.readBlockPos());
        return list;
    }

    private static void samples(RegistryByteBuf b, List<ItemStack> samples) {
        b.writeVarInt(samples.size());
        for (var stack : samples) ItemStack.PACKET_CODEC.encode(b, stack);
    }

    private static List<ItemStack> samples(RegistryByteBuf b) {
        List<ItemStack> list = new ArrayList<>();
        for (int n = count(b, MAX_SAMPLES); n > 0; n--) list.add(ItemStack.PACKET_CODEC.decode(b));
        return list;
    }

    private static int landingIndex(List<LandingView> landings, BlockPos pos, UUID generation) {
        for (int i = 0; i < landings.size(); i++)
            if (landings.get(i).pos.equals(pos) && landings.get(i).generation.equals(generation)) return i;
        throw new IllegalArgumentException("Unknown transport endpoint");
    }

    private static int index(RegistryByteBuf b, int size) {
        int value = b.readVarInt();
        if (value < 0 || value >= size) throw new IllegalArgumentException("Invalid transport reference");
        return value;
    }
    /** Each step needs four bits: a cardinal direction and whether it climbs, drops or stays level. */
    private static void path(RegistryByteBuf b, List<BlockPos> path) {
        b.writeBlockPos(path.getFirst());
        b.writeVarInt(path.size() - 1);
        for (int i = 1; i < path.size(); i += 2) {
            int packed = 0;
            for (int j = 0; j < 2 && i + j < path.size(); j++) {
                var a = path.get(i + j - 1);
                var z = path.get(i + j);
                int direction = z.getZ() < a.getZ() ? 0 : z.getX() > a.getX() ? 1 : z.getZ() > a.getZ() ? 2 : 3;
                int vertical = z.getY() > a.getY() ? 1 : z.getY() < a.getY() ? 2 : 0;
                packed |= (direction | vertical << 2) << (j * 4);
            }
            b.writeByte(packed);
        }
    }

    private static List<BlockPos> path(RegistryByteBuf b) {
        BlockPos at = b.readBlockPos();
        int steps = count(b, MAX_ROUTE - 1);
        if (steps < 1) throw new IllegalArgumentException("Empty transport candidate");
        List<BlockPos> path = new ArrayList<>(steps + 1);
        path.add(at);
        for (int i = 0; i < steps; i += 2) {
            int packed = b.readUnsignedByte();
            for (int j = 0; j < 2 && i + j < steps; j++) {
                int step = (packed >> (j * 4)) & 15;
                at = switch (step & 3) {
                    case 0 -> at.north();
                    case 1 -> at.east();
                    case 2 -> at.south();
                    default -> at.west();
                };
                int vertical = step >> 2;
                if (vertical == 3) throw new IllegalArgumentException("Invalid transport step");
                if (vertical == 1) at = at.up();
                else if (vertical == 2) at = at.down();
                path.add(at);
            }
        }
        return path;
    }

    public static final PacketCodec<RegistryByteBuf, TransportHubPayload> CODEC = PacketCodec.of(
            (p, b) -> {
                b.writeUuid(p.session);
                b.writeBlockPos(p.hub);
                b.writeUuid(p.generation);
                b.writeLong(p.revision);
                b.writeBoolean(p.open);
                b.writeBoolean(p.closed);
                b.writeVarInt(p.progress);
                b.writeString(p.notice, 800);
                positions(b, p.water);
                b.writeVarInt(p.landings.size());
                for (var l : p.landings) {
                    b.writeBlockPos(l.pos);
                    b.writeUuid(l.generation);
                    b.writeString(l.name, 120);
                    b.writeVarInt(l.status);
                    b.writeVarInt(l.range);
                    b.writeVarInt(l.berths);
                    b.writeVarInt(l.assigned);
                    b.writeBoolean(l.worker);
                    b.writeBoolean(l.paused);
                    b.writeBoolean(l.canClear);
                    b.writeBoolean(l.hasDestination);
                    b.writeBlockPos(l.destination);
                    b.writeString(l.filter, 120);
                    positions(b, l.route);
                    b.writeBoolean(l.returnCargoEnabled);
                    b.writeString(l.returnFilter, 120);
                    b.writeVarInt(l.kind);
                    samples(b, l.sendSamples);
                    samples(b, l.returnSamples);
                    b.writeVarInt(l.routeIndex);
                    b.writeVarInt(l.routeSlots);
                    b.writeVarInt(l.otherRoutes.size());
                    for (var other : l.otherRoutes) {
                        b.writeVarInt(other.index);
                        b.writeBlockPos(other.destination);
                        b.writeBoolean(other.path.size() >= 2);
                        if (other.path.size() >= 2) path(b, other.path);
                    }
                }
                Map<String, Integer> reasons = new LinkedHashMap<>();
                for (var v : p.boats)
                    for (var a : v.assignments) reasons.computeIfAbsent(a.message, unused -> reasons.size());
                if (reasons.size() > MAX_REASONS)
                    throw new IllegalArgumentException("Too many transport assignment messages");
                b.writeVarInt(reasons.size());
                for (String reason : reasons.keySet()) b.writeString(reason, 120);
                b.writeVarInt(p.boats.size());
                for (var v : p.boats) {
                    b.writeUuid(v.id);
                    b.writeDouble(v.pos.x);
                    b.writeDouble(v.pos.y);
                    b.writeDouble(v.pos.z);
                    b.writeString(v.name, 120);
                    b.writeBoolean(v.crew);
                    b.writeBoolean(v.assigned);
                    b.writeBlockPos(v.owner);
                    b.writeVarInt(v.cargo);
                    b.writeVarInt(v.speedTier);
                    b.writeVarInt(v.capacityTier);
                    b.writeVarInt(v.assignments.size());
                    for (var a : v.assignments) {
                        b.writeVarInt(landingIndex(p.landings, a.source, a.sourceGeneration));
                        b.writeBoolean(a.eligible);
                        b.writeVarInt(reasons.get(a.message));
                    }
                }
                b.writeVarInt(p.routesChecked);
                b.writeVarInt(p.routesTotal);
                b.writeBoolean(p.routePlanning);
                b.writeLong(p.routesRevision);
                b.writeVarInt(p.candidates.size());
                for (var route : p.candidates) {
                    b.writeVarInt(landingIndex(p.landings, route.start, route.startGeneration));
                    b.writeVarInt(landingIndex(p.landings, route.end, route.endGeneration));
                    b.writeBoolean(route.forwardAllowed);
                    b.writeBoolean(route.reverseAllowed);
                    path(b, route.path);
                }
            },
            b -> {
                UUID session = b.readUuid();
                BlockPos hub = b.readBlockPos();
                UUID generation = b.readUuid();
                long revision = b.readLong();
                boolean open = b.readBoolean(), closed = b.readBoolean();
                int progress = count(b, 100);
                String notice = b.readString(800);
                List<BlockPos> water = positions(b, MAX_WATER);
                List<LandingView> landings = new ArrayList<>();
                for (int n = count(b, MAX_STOPS); n > 0; n--) {
                    BlockPos pos = b.readBlockPos();
                    UUID id = b.readUuid();
                    String name = b.readString(120);
                    int status = count(b, 64), range = count(b, 640), berths = count(b, 5), assigned = count(b, 5);
                    boolean worker = b.readBoolean(),
                            paused = b.readBoolean(),
                            clear = b.readBoolean(),
                            hasDestination = b.readBoolean();
                    BlockPos dest = b.readBlockPos();
                    String filter = b.readString(120);
                    List<BlockPos> route = positions(b, MAX_ROUTE);
                    boolean returnCargoEnabled = b.readBoolean();
                    String returnFilter = b.readString(120);
                    int kind = count(b, LandingView.WALK);
                    List<ItemStack> sendSamples = samples(b), returnSamples = samples(b);
                    int routeIndex = count(b, MAX_STOP_ROUTES - 1), routeSlots = count(b, MAX_STOP_ROUTES);
                    List<LandingView.OtherRoute> others = new ArrayList<>();
                    for (int k = count(b, MAX_STOP_ROUTES - 1); k > 0; k--) {
                        int index = count(b, MAX_STOP_ROUTES - 1);
                        BlockPos to = b.readBlockPos();
                        others.add(new LandingView.OtherRoute(index, to, b.readBoolean() ? path(b) : List.of()));
                    }
                    landings.add(new LandingView(
                            pos,
                            id,
                            name,
                            status,
                            range,
                            berths,
                            assigned,
                            worker,
                            paused,
                            clear,
                            hasDestination,
                            dest,
                            filter,
                            route,
                            returnCargoEnabled,
                            returnFilter,
                            kind,
                            sendSamples,
                            returnSamples,
                            routeIndex,
                            routeSlots,
                            others));
                }
                List<String> reasons = new ArrayList<>();
                for (int n = count(b, MAX_REASONS); n > 0; n--) reasons.add(b.readString(120));
                List<BoatView> boats = new ArrayList<>();
                for (int n = count(b, MAX_BOATS); n > 0; n--) {
                    UUID id = b.readUuid();
                    Vec3d pos = new Vec3d(b.readDouble(), b.readDouble(), b.readDouble());
                    String name = b.readString(120);
                    boolean crew = b.readBoolean(), assigned = b.readBoolean();
                    BlockPos owner = b.readBlockPos();
                    int cargo = count(b, 1_000_000), speed = count(b, 4), capacity = count(b, 4);
                    List<AssignmentView> assignments = new ArrayList<>();
                    for (int a = count(b, MAX_LANDINGS); a > 0; a--) {
                        var source = landings.get(index(b, landings.size()));
                        boolean eligible = b.readBoolean();
                        String reason = reasons.get(index(b, reasons.size()));
                        assignments.add(new AssignmentView(source.pos, source.generation, eligible, reason));
                    }
                    boats.add(new BoatView(id, pos, name, crew, assigned, owner, cargo, speed, capacity, assignments));
                }
                int checked = count(b, MAX_CANDIDATES), total = count(b, MAX_CANDIDATES);
                if (checked > total) throw new IllegalArgumentException("Invalid transport planning progress");
                boolean planning = b.readBoolean();
                long routeRevision = b.readLong();
                List<RouteView> candidates = new ArrayList<>();
                Set<Long> pairs = new HashSet<>();
                for (int n = count(b, MAX_CANDIDATES); n > 0; n--) {
                    int a = index(b, landings.size()), z = index(b, landings.size());
                    if (a == z || !pairs.add(((long) Math.min(a, z) << 32) | Math.max(a, z)))
                        throw new IllegalArgumentException("Duplicate transport candidate");
                    var start = landings.get(a);
                    var end = landings.get(z);
                    boolean forward = b.readBoolean(), reverse = b.readBoolean();
                    candidates.add(new RouteView(
                            start.pos, start.generation, end.pos, end.generation, forward, reverse, path(b)));
                }
                return new TransportHubPayload(
                        session,
                        hub,
                        generation,
                        revision,
                        open,
                        closed,
                        progress,
                        notice,
                        water,
                        landings,
                        boats,
                        candidates,
                        checked,
                        total,
                        planning,
                        routeRevision);
            });

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
