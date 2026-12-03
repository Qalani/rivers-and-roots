package dev.riversandroots.fishery;

import dev.riversandroots.network.TransportActionPayload;
import dev.riversandroots.network.TransportHubPayload;
import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiWorkBudget;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.Nullable;

/** Nearby loaded terminals, bounded survey work and authenticated planning sessions. No chunk tickets. */
public final class TransportHubManager {
    public static final int NETWORK_RADIUS = 512, MAX_TERMINALS = 512, MAX_HUBS = 64;
    static final int MAX_CACHED_NETWORKS = 8, PLANNING_WORK_PER_WORLD_TICK = 2048, OPENING_WORK = 128;

    private record Stamp(UUID generation, long time) {}

    private static final class CachedNetwork {
        final TransportRoutePlanner planner;
        long lastUse;
        final LinkedHashSet<TransportHubBlockEntity> users = new LinkedHashSet<>();

        CachedNetwork(TransportRoutePlanner planner, long time) {
            this.planner = planner;
            lastUse = time;
        }

        void attach(TransportHubBlockEntity hub) {
            if (users.contains(hub)) return;
            if (users.size() >= MAX_HUBS) {
                var iterator = users.iterator();
                var oldest = iterator.next();
                iterator.remove();
                oldest.dropPlanner(planner);
            }
            users.add(hub);
        }
    }

    private static final class WorldIndex {
        final LinkedHashMap<BlockPos, Stamp> landings = new LinkedHashMap<>(),
                hubs = new LinkedHashMap<>(),
                huts = new LinkedHashMap<>();
        final LinkedHashMap<List<TransportRoutePlanner.Endpoint>, CachedNetwork> networks =
                new LinkedHashMap<>(16, .75F, true);
        int cursor, planningWork;
        long budgetTick = Long.MIN_VALUE, cacheHits;
    }

    private static final Map<ServerWorld, WorldIndex> WORLDS = new IdentityHashMap<>();
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private static final class Session {
        final UUID id = UUID.randomUUID();
        final ServerWorld world;
        final TransportHubBlockEntity hub;
        final Vec3d body;
        final float health;
        long revision, lastSent = -10000, lastAction = -10000, lastPing;
        String feedback = "";
        /** The route this player is looking at, per stop; a stop not listed shows its first route. */
        final Map<BlockPos, Integer> routes = new HashMap<>();

        int route(BlockPos stop) {
            return routes.getOrDefault(stop, 0);
        }

        Session(ServerPlayerEntity player, TransportHubBlockEntity hub) {
            world = player.getServerWorld();
            this.hub = hub;
            body = player.getPos();
            health = player.getHealth();
            lastPing = world.getTime();
        }
    }

    private TransportHubManager() {}

    public static void register() {
        ServerTickEvents.END_WORLD_TICK.register(TransportHubManager::tick);
        ServerWorldEvents.UNLOAD.register((server, world) -> {
            WORLDS.remove(world);
            SESSIONS.values().removeIf(s -> s.world == world);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            WORLDS.clear();
            SESSIONS.clear();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> SESSIONS.remove(handler.player.getUuid()));
        ServerPlayNetworking.registerGlobalReceiver(TransportActionPayload.ID, (payload, context) -> context.server()
                .execute(() -> handleAction(context.player(), payload)));
    }

    public static void touch(ServerWorld world, RiverDeliveryLandingBlockEntity landing) {
        index(world).landings.compute(landing.getPos().toImmutable(), (p, old) -> {
            if (old == null && index(world).landings.size() >= MAX_TERMINALS) return null;
            return new Stamp(landing.generationId(), world.getTime());
        });
    }

    /** Porter Huts announce themselves the same way, for the hub and for each other's destination lists. */
    public static void touchHut(ServerWorld world, CarrierHutBlockEntity hut) {
        index(world).huts.compute(hut.getPos().toImmutable(), (p, old) -> {
            if (old == null && index(world).huts.size() >= MAX_TERMINALS) return null;
            return new Stamp(hut.generationId(), world.getTime());
        });
    }

    /** Loaded huts within a horizontal radius of a point, nearest first. */
    public static List<CarrierHutBlockEntity> huts(ServerWorld world, BlockPos centre, int radius) {
        var map = index(world).huts;
        map.entrySet()
                .removeIf(e -> world.getTime() - e.getValue().time() > 160
                        || world.getTime() < e.getValue().time());
        List<CarrierHutBlockEntity> result = new ArrayList<>();
        for (var entry : map.entrySet()) {
            if (horizontalDistance(entry.getKey(), centre) > radius * (double) radius) continue;
            var hut = CarrierHutBlockEntity.loaded(world, entry.getKey());
            if (hut != null && hut.generationId().equals(entry.getValue().generation())) result.add(hut);
        }
        result.sort(Comparator.comparingDouble(h -> horizontalDistance(h.getPos(), centre)));
        return result;
    }

    public static void touchHub(ServerWorld world, TransportHubBlockEntity hub) {
        var map = index(world).hubs;
        if (map.containsKey(hub.getPos()) || map.size() < MAX_HUBS)
            map.put(hub.getPos().toImmutable(), new Stamp(hub.generationId(), world.getTime()));
    }

    private static WorldIndex index(ServerWorld world) {
        return WORLDS.computeIfAbsent(world, unused -> new WorldIndex());
    }

    @Nullable
    static TransportRoutePlanner network(
            ServerWorld world, List<TransportRoutePlanner.Endpoint> endpoints, TransportHubBlockEntity hub) {
        var index = index(world);
        List<TransportRoutePlanner.Endpoint> key = List.copyOf(endpoints);
        var cached = index.networks.get(key);
        if (cached != null) {
            cached.lastUse = world.getTime();
            cached.attach(hub);
            index.cacheHits++;
            AiDiagnostics.increment(world, "transport.network_cache_hits");
            return cached.planner;
        }
        while (index.networks.size() >= MAX_CACHED_NETWORKS) {
            var iterator = index.networks.entrySet().iterator();
            CachedNetwork evicted = null;
            while (iterator.hasNext()) {
                var entry = iterator.next();
                var candidate = entry.getValue();
                boolean inUse = candidate.users.stream()
                        .anyMatch(user -> user.planner() == candidate.planner
                                && loadedHub(world, user.getPos()) == user
                                && !user.isRemoved());
                if (!inUse || !candidate.planner.hasSearchWork(world)) {
                    iterator.remove();
                    evicted = candidate;
                    break;
                }
            }
            if (evicted == null) {
                AiDiagnostics.increment(world, "transport.network_deferred");
                return null;
            }
            dropNetwork(evicted);
        }
        var planner = new TransportRoutePlanner(key);
        var fresh = new CachedNetwork(planner, world.getTime());
        fresh.attach(hub);
        index.networks.put(key, fresh);
        AiDiagnostics.increment(world, "transport.network_cache_misses");
        return planner;
    }

    static void keepNetwork(ServerWorld world, TransportRoutePlanner planner) {
        var index = index(world);
        var cached = index.networks.get(planner.endpoints());
        if (cached != null && cached.planner == planner) {
            cached.lastUse = world.getTime();
            index.cacheHits++;
            AiDiagnostics.increment(world, "transport.network_cache_hits");
        }
    }

    private static void dropNetwork(CachedNetwork cached) {
        // Dropping the strong hub references makes the cache's memory limit real, not just a map-entry limit.
        for (var hub : cached.users) hub.dropPlanner(cached.planner);
        cached.users.clear();
    }

    static int cachedNetworkCount(ServerWorld world) {
        var index = WORLDS.get(world);
        return index == null ? 0 : index.networks.size();
    }

    static long networkCacheHits(ServerWorld world) {
        var index = WORLDS.get(world);
        return index == null ? 0 : index.cacheHits;
    }

    static int planningWorkThisTick(ServerWorld world) {
        var index = WORLDS.get(world);
        return index == null || index.budgetTick != world.getTime() ? 0 : index.planningWork;
    }

    private static int workAllowance(ServerWorld world, WorldIndex index, int requested) {
        if (index.budgetTick != world.getTime()) {
            index.budgetTick = world.getTime();
            index.planningWork = 0;
        }
        return Math.min(Math.max(0, requested), PLANNING_WORK_PER_WORLD_TICK - index.planningWork);
    }

    private static int advance(ServerWorld world, WorldIndex index, TransportHubBlockEntity hub, int requested) {
        int allowance = workAllowance(world, index, requested);
        if (allowance <= 0 || !hub.hasPlanningWork() || !AiWorkBudget.tryAcquire(world, hub.generationId())) return 0;
        long started = AiDiagnostics.start(world);
        int used = hub.stepPlanning(allowance);
        index.planningWork += used;
        AiDiagnostics.finish(world, "transport.planning", started);
        return used;
    }

    @Nullable
    public static TransportHubBlockEntity loadedHub(ServerWorld world, @Nullable BlockPos pos) {
        return pos != null
                        && world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null
                        && world.getBlockEntity(pos) instanceof TransportHubBlockEntity hub
                        && !hub.isRemoved()
                ? hub
                : null;
    }

    @Nullable
    public static RiverSection surveyFor(ServerWorld world, @Nullable BlockPos pos, @Nullable UUID generation) {
        var hub = loadedHub(world, pos);
        if (hub == null || generation == null || !generation.equals(hub.generationId())) return null;
        touchHub(world, hub);
        hub.requestSurvey(false);
        return hub.section();
    }

    public static List<RiverDeliveryLandingBlockEntity> terminals(ServerWorld world, BlockPos hub) {
        var map = index(world).landings;
        map.entrySet()
                .removeIf(e -> world.getTime() - e.getValue().time() > 160
                        || world.getTime() < e.getValue().time());
        List<RiverDeliveryLandingBlockEntity> result = new ArrayList<>();
        for (var entry : map.entrySet()) {
            if (horizontalDistance(entry.getKey(), hub) > NETWORK_RADIUS * (double) NETWORK_RADIUS) continue;
            var landing = RiverDeliveryLandingBlockEntity.loaded(world, entry.getKey());
            if (landing != null
                    && landing.generationId().equals(entry.getValue().generation())) result.add(landing);
        }
        result.sort(Comparator.comparingDouble(p -> horizontalDistance(p.getPos(), hub)));
        return List.copyOf(result.subList(0, Math.min(TransportHubPayload.MAX_LANDINGS, result.size())));
    }

    private static double horizontalDistance(BlockPos a, BlockPos b) {
        double x = (double) a.getX() - b.getX(), z = (double) a.getZ() - b.getZ();
        return x * x + z * z;
    }

    @Nullable
    public static UUID open(ServerPlayerEntity player, BlockPos pos) {
        if (!ServerPlayNetworking.canSend(player, TransportHubPayload.ID)) {
            player.sendMessage(
                    Text.literal("Update Rivers and Roots on both client and server to use the Transport Hub."), false);
            return null;
        }
        UUID id = openSession(player, pos);
        if (id != null) send(player, SESSIONS.get(player.getUuid()), true, false);
        return id;
    }
    /** Shared session construction; network capability is checked by the block-facing open method. */
    @Nullable
    static UUID openSession(ServerPlayerEntity player, BlockPos pos) {
        var hub = loadedHub(player.getServerWorld(), pos);
        if (hub == null || !canUse(player, player.getServerWorld(), pos)) return null;
        var session = new Session(player, hub);
        SESSIONS.put(player.getUuid(), session);
        touchHub(session.world, hub);
        hub.planNetwork(terminals(session.world, pos));
        hub.requestSurvey(false);
        // A small first slice runs during opening; repeated opens share the same per-world allowance.
        advance(session.world, index(session.world), hub, OPENING_WORK);
        return session.id;
    }

    private static boolean canUse(ServerPlayerEntity player, ServerWorld world, BlockPos pos) {
        return player.isAlive()
                && !player.isSpectator()
                && player.getServerWorld() == world
                && !player.hasVehicle()
                && player.squaredDistanceTo(pos.toCenterPos()) <= 64
                && player.canModifyAt(world, pos);
    }

    private static boolean valid(ServerPlayerEntity player, Session session) {
        return canUse(player, session.world, session.hub.getPos())
                && loadedHub(session.world, session.hub.getPos()) == session.hub
                && player.getPos().squaredDistanceTo(session.body) <= 9
                && player.hurtTime == 0
                && player.getHealth() >= session.health;
    }

    public static boolean handleAction(ServerPlayerEntity player, TransportActionPayload action) {
        Session session = SESSIONS.get(player.getUuid());
        if (session == null
                || !session.id.equals(action.session())
                || !session.hub.getPos().equals(action.hub())) return false;
        if (!valid(player, session)) {
            close(player, session, "Transport planning closed: return to the hub.");
            return false;
        }
        long now = session.world.getTime();
        session.lastPing = now;
        if (action.action() == TransportActionPayload.CLOSE) {
            close(player, session, "");
            return true;
        }
        if (action.action() == TransportActionPayload.PING) return true;
        if (now >= session.lastAction && now - session.lastAction < 8) return false;
        session.lastAction = now;
        if (action.action() == TransportActionPayload.REFRESH) {
            session.feedback = "";
            session.hub.requestSurvey(true);
            send(player, session, false, false);
            return true;
        }
        if (action.action() == TransportActionPayload.ROUTE) {
            boolean accepted = selectRoute(player, session, action);
            send(player, session, false, false);
            return accepted;
        }
        var hut = selectedHut(player, session, action.source(), action.sourceGeneration());
        if (hut != null) {
            boolean accepted = handleHutAction(player, session, hut, action);
            send(player, session, false, false);
            return accepted;
        }
        var source = selectedLanding(player, session, action.source(), action.sourceGeneration());
        if (source == null) {
            session.feedback = "That source landing is no longer available. Refresh the plan.";
            send(player, session, false, false);
            return false;
        }
        boolean accepted = false;
        int route = Math.clamp(session.route(source.getPos()), 0, RiverDeliveryLandingBlockEntity.MAX_ROUTES - 1);
        String named = source.linkedRoutes() > 1 || source.routeCapacity() > 1 ? "Route " + (route + 1) : "Route";
        switch (action.action()) {
            case TransportActionPayload.LINK -> {
                var destination =
                        selectedLanding(player, session, action.destination(), action.destinationGeneration());
                if (destination != null) {
                    // Linking a stop already served picks that route; otherwise a new destination takes a free route
                    // while a berth has one, and only changes the route shown once every route is in use.
                    int existing = source.routeTo(destination.getPos(), destination.generationId());
                    int free = source.freeRoute();
                    if (existing >= 0) route = existing;
                    else if (source.destination(route) != null && free >= 0) route = free;
                    session.routes.put(source.getPos(), route);
                    named = source.routeCapacity() > 1 ? "Route " + (route + 1) : "Route";
                }
                String problem = destination == null
                        ? "That destination landing is no longer available. Refresh the plan."
                        : source.linkProblem(route, destination);
                if (problem == null) {
                    BlockPos start = source.launchWater(), end = destination.launchWater();
                    int range = source.maxRouteSteps();
                    boolean land = source.land();
                    if (session.hub.plannedRoute(start, end, range, land).isEmpty()
                            && !session.hub.routePending(start, end, range, land))
                        problem = land
                                ? "No overland route between "
                                        + source.getDisplayName().getString() + " and "
                                        + destination.getDisplayName().getString() + " within " + range
                                        + " steps. Check the route lines: wagons need loaded open ground, climb or drop one block at a time and cannot ford water."
                                : "No connected water route between "
                                        + source.getDisplayName().getString() + " and "
                                        + destination.getDisplayName().getString() + " within " + range
                                        + " blocks. Check the route lines: water must be open, at one level and loaded.";
                }
                accepted = problem == null && source.configureDestination(route, destination);
                if (accepted) source.bindTransportHub(session.hub.getPos(), session.hub.generationId());
                session.feedback = !accepted
                        ? problem == null ? "That route could not be linked. Refresh the plan." : problem
                        : source.routeChangePending(route)
                                ? named
                                        + " change saved. Its boats finish their current trip, then switch to the new destination."
                                : source.land()
                                        ? named
                                                + " linked. Crewed Cargo Wagons at its bays join the route automatically."
                                        : named
                                                + " linked. Crewed transport skiffs at its berths join the route automatically.";
            }
            case TransportActionPayload.ASSIGN -> {
                var boat = session.world.getEntity(action.boat()) instanceof FisherySkiffEntity skiff ? skiff : null;
                var check = source.checkAssignment(boat);
                boolean already =
                        check.status() == RiverDeliveryLandingBlockEntity.AssignmentStatus.ALREADY_ASSIGNED_HERE;
                if (check.eligible()) accepted = source.assignSkiff(boat, route);
                else accepted = already;
                if (accepted) source.bindTransportHub(session.hub.getPos(), session.hub.generationId());
                String noun = source.land() ? "wagon" : "skiff";
                session.feedback = already
                        ? "This " + noun + " already works this route."
                        : accepted
                                ? (source.land()
                                        ? "Cargo Wagon assigned to the source depot's "
                                                + named.toLowerCase(java.util.Locale.ROOT) + "."
                                        : "Transport skiff assigned to the source landing's "
                                                + named.toLowerCase(java.util.Locale.ROOT) + ".")
                                : source.checkAssignment(boat).message();
            }
            case TransportActionPayload.PAUSE -> {
                source.togglePaused(route);
                accepted = true;
                session.feedback = source.paused(route)
                        ? named + " paused; cargo stays with its current holder."
                        : named + " resumed.";
            }
            case TransportActionPayload.RETURN -> {
                accepted = source.requestReturn(route);
                session.feedback = accepted
                        ? named + "'s boats are returning with their remaining cargo."
                        : source.land()
                                ? "This depot has no assigned Cargo Wagon."
                                : "This landing has no assigned transport skiff.";
            }
            case TransportActionPayload.CLEAR -> {
                accepted = source.requestClear(route);
                session.feedback = !accepted
                        ? "This route has no destination or boats to release."
                        : source.routeChangePending(route)
                                ? "Release saved. Boats finish their current trip, then the route clears and they are released."
                                : "Route cleared. Its empty home boats are released for reuse.";
            }
            case TransportActionPayload.FILTER -> {
                var target = selectedLanding(player, session, action.destination(), action.destinationGeneration());
                if (target == null || !source.destinationMatches(route, target)) {
                    session.feedback = "Link these landings first. The outward filter belongs to that saved route.";
                } else if (action.hotbarSlot() >= -1 && action.hotbarSlot() < 9) {
                    var stack = action.hotbarSlot() < 0
                            ? net.minecraft.item.ItemStack.EMPTY
                            : player.getInventory().getStack(action.hotbarSlot());
                    var next = stack.isEmpty()
                            ? CargoFilter.ANY
                            : source.cargoFilter(route).with(stack);
                    accepted = stack.isEmpty()
                            || next.size() > source.cargoFilter(route).size();
                    session.feedback = sampleFeedback("A → B", source.cargoFilter(route), stack, accepted, "");
                    if (accepted) source.setFilter(route, next);
                }
            }
            case TransportActionPayload.RETURN_FILTER,
                    TransportActionPayload.ENABLE_RETURN,
                    TransportActionPayload.DISABLE_RETURN -> {
                var target = selectedLanding(player, session, action.destination(), action.destinationGeneration());
                // The hub's Cargo tab switches A's own Bring back setting without naming B, as A's menu does.
                boolean ownSetting = action.action() != TransportActionPayload.RETURN_FILTER
                        && action.destinationGeneration().equals(TransportActionPayload.NONE);
                if (!ownSetting && (target == null || !source.destinationMatches(route, target))) {
                    session.feedback = "Link these landings first. Return cargo belongs to that saved round trip.";
                } else if (action.action() == TransportActionPayload.RETURN_FILTER) {
                    if (action.hotbarSlot() >= -1 && action.hotbarSlot() < 9) {
                        var stack = action.hotbarSlot() < 0
                                ? net.minecraft.item.ItemStack.EMPTY
                                : player.getInventory().getStack(action.hotbarSlot());
                        var next = stack.isEmpty()
                                ? CargoFilter.ANY
                                : source.returnCargoFilter(route).with(stack);
                        accepted = stack.isEmpty()
                                || next.size() > source.returnCargoFilter(route).size();
                        session.feedback = sampleFeedback(
                                "B → A",
                                source.returnCargoFilter(route),
                                stack,
                                accepted,
                                source.returnCargoEnabled(route) ? "" : " Switch Return cargo on to collect it.");
                        if (accepted) source.setReturnFilter(route, next);
                    }
                } else {
                    boolean enabled = action.action() == TransportActionPayload.ENABLE_RETURN;
                    source.setReturnCargoEnabled(route, enabled);
                    accepted = true;
                    session.feedback = enabled
                            ? "Return cargo enabled for the next round trip: unload at B, then collect its matching supplies for home."
                            : "Return cargo disabled for the next round trip. The current journey keeps its saved cargo choices.";
                }
            }
            case TransportActionPayload.SAMPLE -> {
                boolean returning = action.sampleSlot() >= CargoFilter.SLOTS;
                var stack = action.hotbarSlot() < 0
                        ? ItemStack.EMPTY
                        : player.getInventory().getStack(action.hotbarSlot());
                var before = returning ? source.returnCargoFilter(route) : source.cargoFilter(route);
                var next = before.withSlot(action.sampleSlot() % CargoFilter.SLOTS, stack);
                accepted = !next.equals(before);
                if (accepted && returning) source.setReturnFilter(route, next);
                else if (accepted) source.setFilter(route, next);
                session.feedback = sampleSlotFeedback(
                        returning ? "Bring back (B → A)" : "Send (A → B)",
                        stack,
                        accepted,
                        next,
                        returning && !source.returnCargoEnabled(route) ? " Switch Bring back on to collect it." : "");
            }
            default -> {
                return false;
            }
        }
        send(player, session, false, false);
        return accepted;
    }

    /** Shows another route of the stop: this player's choice, kept while the hub stays open. */
    private static boolean selectRoute(ServerPlayerEntity player, Session session, TransportActionPayload action) {
        int route = action.sampleSlot();
        var hut = selectedHut(player, session, action.source(), action.sourceGeneration());
        if (hut != null) {
            route = Math.floorMod(route, CarrierHutBlockEntity.MAX_ROUTES);
            session.routes.put(hut.getPos(), route);
            String to = hut.destinationName(route);
            session.feedback = hut.name() + ", route " + (route + 1) + " of " + CarrierHutBlockEntity.MAX_ROUTES + ": "
                    + (hut.destination(route) == null
                            ? "not linked. Pick another hut as B, then Link route."
                            : "carries to " + (to.isEmpty() ? "another hut" : to) + "."
                                    + (hut.staffed(route) ? "" : " Hire another Cogling to run it."));
            return true;
        }
        var landing = selectedLanding(player, session, action.source(), action.sourceGeneration());
        if (landing == null) {
            session.feedback = "That stop is no longer available. Refresh the plan.";
            return false;
        }
        int slots = Math.max(1, landing.visibleRoutes());
        route = Math.floorMod(route, slots);
        session.routes.put(landing.getPos(), route);
        String to = landing.destinationName(route);
        String name = landing.getDisplayName().getString();
        session.feedback = name + ", route " + (route + 1) + " of " + slots + ": "
                + (landing.destination(route) == null
                        ? route < landing.routeCapacity()
                                ? "not linked. Pick B, then Link route."
                                : "needs another berth before it can be linked."
                        : "goes to " + (to.isEmpty() ? "another stop" : to) + " with "
                                + landing.boatsOn(route) + " " + (landing.land() ? "wagon" : "skiff")
                                + (landing.boatsOn(route) == 1 ? "." : "s."));
        return true;
    }

    /**
     * A Porter Hut edited from the hub: the same link, samples and switches as its own menu, for the route this
     * player has picked. Huts need no hull assignment; their Coglings are hired at the hut.
     */
    private static boolean handleHutAction(
            ServerPlayerEntity player, Session session, CarrierHutBlockEntity hut, TransportActionPayload action) {
        boolean accepted = false;
        String name = hut.name();
        int route = Math.clamp(session.route(hut.getPos()), 0, CarrierHutBlockEntity.MAX_ROUTES - 1);
        switch (action.action()) {
            case TransportActionPayload.LINK -> {
                var other = selectedHut(player, session, action.destination(), action.destinationGeneration());
                if (other != null) {
                    int existing = hut.routeTo(other.getPos(), other.generationId());
                    int free = hut.freeRoute();
                    if (existing >= 0) route = existing;
                    else if (hut.destination(route) != null && free >= 0) route = free;
                    session.routes.put(hut.getPos(), route);
                }
                String problem = other == null
                        ? "That hut is no longer available. Refresh the plan."
                        : hut.link(route, session.world, other);
                accepted = problem == null;
                session.feedback = accepted
                        ? "Route " + (route + 1) + " linked: a "
                                + Math.max(0, hut.path(route).size() - 1)
                                + "-step footpath from " + name + " to " + other.name() + ". "
                                + (hut.staffed(route)
                                        ? "Its Coglings set out when there is cargo."
                                        : "Hire another Cogling at " + name + ": every route needs its own.")
                        : problem;
            }
            case TransportActionPayload.ASSIGN -> session.feedback =
                    "Coglings are hired at the hut itself: right-click " + name + " with a Cogling.";
            case TransportActionPayload.PAUSE -> {
                hut.togglePaused(route);
                accepted = true;
                session.feedback = hut.paused(route)
                        ? name + " route " + (route + 1) + " paused. Coglings already out finish their trip."
                        : name + " route " + (route + 1) + " resumed.";
            }
            case TransportActionPayload.RETURN -> {
                accepted = hut.recall(route);
                session.feedback = accepted
                        ? "Coglings on " + name + "'s route " + (route + 1) + " are walking home with what they carry."
                        : "No Cogling is out on " + name + "'s route " + (route + 1) + ".";
            }
            case TransportActionPayload.CLEAR -> {
                accepted = hut.clearRoute(route);
                session.feedback = accepted
                        ? "Route " + (route + 1)
                                + " cleared. Coglings that are out on it walk home; they stay hired at " + name + "."
                        : name + "'s route " + (route + 1) + " is not linked.";
            }
            case TransportActionPayload.ENABLE_RETURN, TransportActionPayload.DISABLE_RETURN -> {
                boolean enabled = action.action() == TransportActionPayload.ENABLE_RETURN;
                hut.setReturnCargoEnabled(route, enabled);
                accepted = true;
                session.feedback = enabled
                        ? "Bring back on: after unloading, Coglings carry matching goods home to " + name + "."
                        : "Bring back off: Coglings walk home empty-handed.";
            }
            case TransportActionPayload.SAMPLE -> {
                boolean returning = action.sampleSlot() >= CargoFilter.SLOTS;
                var stack = action.hotbarSlot() < 0
                        ? ItemStack.EMPTY
                        : player.getInventory().getStack(action.hotbarSlot());
                var before = returning ? hut.returnCargoFilter(route) : hut.cargoFilter(route);
                var next = before.withSlot(action.sampleSlot() % CargoFilter.SLOTS, stack);
                accepted = !next.equals(before);
                if (accepted && returning) hut.setReturnFilter(route, next);
                else if (accepted) hut.setFilter(route, next);
                session.feedback = sampleSlotFeedback(
                        returning ? "Bring back (B → A)" : "Send (A → B)",
                        stack,
                        accepted,
                        next,
                        returning && !hut.returnCargoEnabled(route) ? " Switch Bring back on to collect it." : "");
            }
            default -> session.feedback = "The Cargo tab edits a hut's samples.";
        }
        return accepted;
    }

    @Nullable
    private static CarrierHutBlockEntity selectedHut(
            ServerPlayerEntity player, Session session, BlockPos pos, UUID generation) {
        if (horizontalDistance(pos, session.hub.getPos()) > NETWORK_RADIUS * (double) NETWORK_RADIUS
                || !player.canModifyAt(session.world, pos)) return null;
        var hut = CarrierHutBlockEntity.loaded(session.world, pos);
        return hut != null && hut.generationId().equals(generation) ? hut : null;
    }

    /** Feedback for one edited sample slot; the same filter is shown in the stop's own menu. */
    static String sampleSlotFeedback(
            String direction, ItemStack stack, boolean accepted, CargoFilter now, String suffix) {
        if (!accepted)
            return stack.isEmpty()
                    ? "That sample slot is already empty."
                    : stack.getName().getString() + " is already a " + direction + " sample.";
        return direction + " now takes " + (now.any() ? "any cargo" : now.describe())
                + ". Changes apply to the next round trip." + suffix;
    }

    static List<ItemStack> samples(CargoFilter filter) {
        List<ItemStack> list = new ArrayList<>(filter.size());
        for (int i = 0; i < filter.size(); i++) list.add(filter.sample(i));
        return list;
    }

    /**
     * Hub samples add to a direction's list, matching the landing menu, so one click never discards the other
     * samples saved there. An empty sample is the explicit Any cargo command.
     */
    private static String sampleFeedback(
            String direction, CargoFilter before, ItemStack stack, boolean accepted, String suffix) {
        if (stack.isEmpty()) return "Next round trip, " + direction + ": any cargo." + suffix;
        String name = stack.getName().getString();
        if (!accepted)
            return before.size() >= CargoFilter.SLOTS
                    ? direction + " already has " + CargoFilter.SLOTS
                            + " samples. Choose Any cargo, or remove one in the home landing's menu."
                    : name + " is already a " + direction + " sample.";
        int count = before.size() + 1;
        return (count == 1
                        ? "Next round trip, " + direction + " takes " + name + "."
                        : "Added " + name + ": next round trip, " + direction + " takes any of " + count + " samples.")
                + " The sample stays in your inventory." + suffix;
    }

    @Nullable
    private static RiverDeliveryLandingBlockEntity selectedLanding(
            ServerPlayerEntity player, Session session, BlockPos pos, UUID generation) {
        if (horizontalDistance(pos, session.hub.getPos()) > NETWORK_RADIUS * (double) NETWORK_RADIUS
                || !player.canModifyAt(session.world, pos)) return null;
        var landing = RiverDeliveryLandingBlockEntity.loaded(session.world, pos);
        return landing != null && landing.generationId().equals(generation) ? landing : null;
    }

    private static void tick(ServerWorld world) {
        var index = WORLDS.get(world);
        if (index != null) {
            index.hubs
                    .entrySet()
                    .removeIf(e -> world.getTime() - e.getValue().time() > 160
                            || world.getTime() < e.getValue().time());
            var hubs = index.hubs.keySet().stream()
                    .map(p -> loadedHub(world, p))
                    .filter(Objects::nonNull)
                    .filter(TransportHubBlockEntity::hasPlanningWork)
                    .toList();
            int rounds = 0, idle = 0;
            while (!hubs.isEmpty()
                    && workAllowance(world, index, 1) > 0
                    && rounds < hubs.size() * 4
                    && idle < hubs.size()) {
                var hub = hubs.get(Math.floorMod(index.cursor + rounds, hubs.size()));
                rounds++;
                int used = advance(world, index, hub, TransportRoutePlanner.MAX_SLICE);
                if (used == 0) idle++;
                else idle = 0;
            }
            if (!hubs.isEmpty()) index.cursor = (index.cursor + 1) % hubs.size();
        }
        for (var player : world.getPlayers()) {
            var session = SESSIONS.get(player.getUuid());
            if (session == null || session.world != world) continue;
            long now = world.getTime();
            if (!valid(player, session) || now - session.lastPing > 600) {
                close(player, session, "Transport planning closed. Your body remains beside the hub.");
                continue;
            }
            if (now < session.lastSent || now - session.lastSent >= 20) send(player, session, false, false);
        }
    }

    static TransportHubPayload snapshot(
            UUID id, long revision, TransportHubBlockEntity hub, boolean open, boolean closed, String feedback) {
        return snapshot(id, revision, hub, open, closed, feedback, stop -> 0);
    }

    /** {@code routeOf} names the route the viewer has picked at each stop; the view describes that route. */
    static TransportHubPayload snapshot(
            UUID id,
            long revision,
            TransportHubBlockEntity hub,
            boolean open,
            boolean closed,
            String feedback,
            java.util.function.ToIntFunction<BlockPos> routeOf) {
        if (!(hub.getWorld() instanceof ServerWorld world))
            throw new IllegalStateException("A hub snapshot needs a server world");
        var loaded = closed ? List.<RiverDeliveryLandingBlockEntity>of() : terminals(world, hub.getPos());
        if (!closed) {
            hub.planNetwork(loaded);
            hub.requestSurvey(false);
        }
        var candidates = closed ? List.<TransportHubPayload.RouteView>of() : hub.candidateRoutes();
        List<TransportHubPayload.LandingView> terminals = new ArrayList<>();
        Map<UUID, FisherySkiffEntity> boats = new LinkedHashMap<>();
        // Preserve the whole assigned fleet before filling remaining space with launch candidates.
        for (var landing : loaded)
            for (var boat : landing.loadedBoats())
                if (boats.size() < TransportHubPayload.MAX_BOATS) boats.put(boat.getUuid(), boat);
        for (var landing : loaded) {
            int slots = Math.max(1, landing.visibleRoutes());
            int shown = Math.clamp(routeOf.applyAsInt(landing.getPos()), 0, slots - 1);
            var dest = landing.destination(shown);
            var route = routeLine(world, hub, landing, shown);
            List<TransportHubPayload.LandingView.OtherRoute> others = new ArrayList<>();
            for (int r = 0; r < slots; r++)
                if (r != shown && landing.destination(r) != null)
                    others.add(new TransportHubPayload.LandingView.OtherRoute(
                            r, landing.destination(r), routeLine(world, hub, landing, r)));
            terminals.add(new TransportHubPayload.LandingView(
                    landing.getPos(),
                    landing.generationId(),
                    landing.getDisplayName().getString(),
                    landing.status(shown).ordinal(),
                    landing.maxRouteSteps(),
                    landing.berthPositions().size(),
                    landing.boatsOn(shown),
                    landing.loadedWorker() != null,
                    landing.paused(shown),
                    landing.canClearRoute(shown),
                    dest != null,
                    dest == null ? BlockPos.ORIGIN : dest,
                    landing.cargoFilter(shown).describe(),
                    route,
                    landing.returnCargoEnabled(shown),
                    landing.returnCargoFilter(shown).describe(),
                    landing.land() ? TransportHubPayload.LandingView.LAND : TransportHubPayload.LandingView.WATER,
                    samples(landing.cargoFilter(shown)),
                    samples(landing.returnCargoFilter(shown)),
                    shown,
                    slots,
                    others));
            for (var berth : landing.berthPositions()) {
                Vec3d centre = landing.mooringPosition(berth);
                for (var boat : world.getEntitiesByClass(
                        FisherySkiffEntity.class,
                        new Box(centre, centre)
                                .expand(
                                        RiverDeliveryLandingBlockEntity.ASSIGNMENT_RADIUS,
                                        4,
                                        RiverDeliveryLandingBlockEntity.ASSIGNMENT_RADIUS),
                        b -> b.isAlive() && landing.isAssignmentNearby(b))) {
                    if (boats.size() < TransportHubPayload.MAX_BOATS) boats.put(boat.getUuid(), boat);
                }
            }
        }
        if (!closed) {
            var huts = huts(world, hub.getPos(), NETWORK_RADIUS);
            for (var hut : huts.subList(0, Math.min(TransportHubPayload.MAX_HUTS, huts.size())))
                terminals.add(hutView(hut, routeOf.applyAsInt(hut.getPos())));
        }
        List<TransportHubPayload.BoatView> views = new ArrayList<>();
        for (var boat : boats.values()) {
            if (views.size() >= TransportHubPayload.MAX_BOATS) break;
            int cargo = 0;
            for (int i = 0; i < boat.size(); i++) cargo += boat.getStack(i).getCount();
            List<TransportHubPayload.AssignmentView> assignments = new ArrayList<>();
            for (var landing : loaded)
                if (landing.ownsSkiff(boat.getUuid()) || landing.isAssignmentNearby(boat)) {
                    var check = landing.checkAssignment(boat);
                    assignments.add(new TransportHubPayload.AssignmentView(
                            landing.getPos(), landing.generationId(), check.eligible(), check.message()));
                }
            views.add(new TransportHubPayload.BoatView(
                    boat.getUuid(),
                    boat.getPos(),
                    boat.getDisplayName().getString(),
                    boat.hasCrew(),
                    boat.ownerPos() != null,
                    boat.ownerPos() == null ? BlockPos.ORIGIN : boat.ownerPos(),
                    cargo,
                    boat.speedTier(),
                    boat.capacityTier(),
                    assignments));
        }
        List<BlockPos> water = new ArrayList<>();
        var section = hub.section();
        if (!closed && section != null) {
            int stride = Math.max(
                    1, (section.water().size() + TransportHubPayload.MAX_WATER - 1) / TransportHubPayload.MAX_WATER);
            for (int i = 0; i < section.water().size() && water.size() < TransportHubPayload.MAX_WATER; i += stride)
                water.add(section.water().get(i).pos());
        }
        String message = feedback.isBlank() ? hub.notice() : feedback;
        return new TransportHubPayload(
                id,
                hub.getPos(),
                hub.generationId(),
                revision,
                open,
                closed,
                hub.progress(),
                message,
                water,
                terminals,
                views,
                candidates,
                closed ? 0 : hub.routesChecked(),
                closed ? 0 : hub.routesTotal(),
                !closed && hub.routePlanning(),
                hub.routesRevision());
    }

    /** The cells of a stop's route for the hub to draw: the one a boat is on, else the hub's planned line. */
    private static List<BlockPos> routeLine(
            ServerWorld world, TransportHubBlockEntity hub, RiverDeliveryLandingBlockEntity landing, int route) {
        var line = landing.route(route);
        var dest = landing.destination(route);
        if (line.isEmpty() && dest != null) {
            var target = RiverDeliveryLandingBlockEntity.loaded(world, dest);
            if (target != null && landing.destinationMatches(route, target))
                line = hub.plannedRoute(
                        landing.launchWater(), target.launchWater(), landing.maxRouteSteps(), landing.land());
        }
        return line;
    }

    static TransportHubPayload.LandingView hutView(CarrierHutBlockEntity hut) {
        return hutView(hut, 0);
    }

    /**
     * A hut as the hub lists it: berths are hiring places, assigned are hired Coglings, the route its footpath. The
     * view describes the route the viewer picked; the hut's other routes come along to be drawn.
     */
    static TransportHubPayload.LandingView hutView(CarrierHutBlockEntity hut, int route) {
        int shown = Math.clamp(route, 0, CarrierHutBlockEntity.MAX_ROUTES - 1);
        var dest = hut.destination(shown);
        List<TransportHubPayload.LandingView.OtherRoute> others = new ArrayList<>();
        for (int r = 0; r < CarrierHutBlockEntity.MAX_ROUTES; r++)
            if (r != shown && hut.destination(r) != null)
                others.add(new TransportHubPayload.LandingView.OtherRoute(r, hut.destination(r), hut.path(r)));
        return new TransportHubPayload.LandingView(
                hut.getPos(),
                hut.generationId(),
                hut.name(),
                hut.status(shown).ordinal(),
                CarrierHutBlockEntity.MAX_STEPS,
                CarrierHutBlockEntity.MAX_PORTERS,
                hut.porterCount(),
                hut.porterCount() > 0,
                hut.paused(shown),
                dest != null || hut.awayCount(shown) > 0,
                dest != null,
                dest == null ? BlockPos.ORIGIN : dest,
                hut.cargoFilter(shown).describe(),
                hut.path(shown),
                hut.returnCargoEnabled(shown),
                hut.returnCargoFilter(shown).describe(),
                TransportHubPayload.LandingView.WALK,
                samples(hut.cargoFilter(shown)),
                samples(hut.returnCargoFilter(shown)),
                shown,
                CarrierHutBlockEntity.MAX_ROUTES,
                others);
    }

    private static void send(ServerPlayerEntity player, Session session, boolean open, boolean closed) {
        session.lastSent = session.world.getTime();
        if (ServerPlayNetworking.canSend(player, TransportHubPayload.ID))
            ServerPlayNetworking.send(
                    player,
                    snapshot(
                            session.id,
                            ++session.revision,
                            session.hub,
                            open,
                            closed,
                            session.feedback,
                            session::route));
    }

    private static void close(ServerPlayerEntity player, Session session, String reason) {
        session.feedback = reason;
        SESSIONS.remove(player.getUuid());
        send(player, session, false, true);
    }
}
