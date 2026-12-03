package dev.riversandroots.fishery;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtLongArray;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.screen.PropertyDelegate;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * A Porter Hut: up to three Coglings who walk cargo along footpaths to other huts within 32 blocks and, on the same
 * round trip, bring matching goods back. A hut runs up to three routes, each to a different hut with its own Send and
 * Bring back samples and pause switch, and each route needs a Cogling of its own: linked routes are staffed in order,
 * and Coglings left over help whichever route has work. Each hut uses only the storage its back touches (a fishery,
 * its Catch Store, a chest, a Delivery Landing, a Wagon Depot or either's Cargo Store), exactly as a hopper on that
 * side would. The routes are this block's own state; its menu and the Transport Hub both edit that one copy.
 */
public final class CarrierHutBlockEntity extends BlockEntity
        implements ExtendedScreenHandlerFactory<CarrierHutScreenHandler.Opening> {
    public static final int MAX_PORTERS = 3, MAX_ROUTES = 3, RANGE = 32, MAX_STEPS = 64, CARRY = 16, DEPARTURE_GAP = 40;
    /** Vertical reach of a link; footpaths climb one block per step, so this is never the limit in practice. */
    public static final int RANGE_UP = 16;

    static final int SEARCH_EXPANSIONS = 6_000, MAX_OPTIONS = 12;

    /** What a hut is doing, in the order its checks run. The hub and the menu show the same words. */
    public enum Status {
        NO_STORAGE(
                Tone.PROBLEM,
                "Not attached to storage",
                "Set its back against a chest, fishery, Catch Store, Delivery Landing, Wagon Depot or Cargo Store."),
        DOOR_BLOCKED(
                Tone.PROBLEM,
                "Doorway blocked",
                "The block in front of the door needs firm, dry ground and headroom for a Cogling."),
        NO_PORTERS(
                Tone.ATTENTION,
                "No Coglings",
                "Right-click the hut with a Cogling to hire a carrier. Up to " + MAX_PORTERS + " work here."),
        BLOCKED(Tone.PROBLEM, "A Cogling is stuck", "Something blocks the footpath. Clear it and they carry on."),
        WAITING_FOR_ROOM(
                Tone.ATTENTION,
                "Waiting for room",
                "A Cogling is holding cargo until the storage it is delivering to has space."),
        NOT_LINKED(
                Tone.ATTENTION,
                "Not linked",
                "Choose a hut within " + RANGE + " blocks to carry to, here or at a Transport Hub."),
        RECALLING(Tone.QUIET, "Coming home", "Coglings are walking home with whatever they carry."),
        TARGET_MISSING(Tone.ATTENTION, "Destination out of reach", "The other hut is gone, or its ground is unloaded."),
        TARGET_UNATTACHED(
                Tone.PROBLEM,
                "Destination not attached",
                "The other hut needs a chest, fishery, landing, depot or their storage behind it too."),
        NO_PATH(
                Tone.PROBLEM,
                "No footpath",
                "Coglings need firm, dry ground with headroom, stepping up or down one block at a time, within "
                        + MAX_STEPS + " steps. Clear a way; the hut checks again by itself."),
        NEEDS_PORTER(
                Tone.ATTENTION,
                "Needs its own Cogling",
                "Every route needs a Cogling of its own. Hire another at this hut; up to " + MAX_PORTERS
                        + " work here."),
        PAUSED(Tone.QUIET, "Paused", "Resume to send Coglings out again. Anything they hold stays with them."),
        WAITING(Tone.GOOD, "Waiting for cargo", "Nothing to carry yet. Stock this hut's storage or check the samples."),
        CARRYING(Tone.GOOD, "Carrying", "Coglings are walking cargo along the footpath.");

        private final Tone tone;
        private final String label, hint;

        Status(Tone tone, String label, String hint) {
            this.tone = tone;
            this.label = label;
            this.hint = hint;
        }

        public Tone tone() {
            return tone;
        }

        public String label() {
            return label;
        }

        public String hint() {
            return hint;
        }

        public static Status of(int ordinal) {
            var values = values();
            return values[Math.clamp(ordinal, 0, values.length - 1)];
        }
    }

    public enum Tone {
        GOOD,
        ATTENTION,
        PROBLEM,
        QUIET
    }

    private UUID generation = UUID.randomUUID();
    private String name = "";
    private final UUID[] porters = new UUID[MAX_PORTERS];

    /** One footpath this hut carries along: its own far hut, samples and switches, and how it is going. */
    private static final class Route {
        @Nullable
        BlockPos target;

        @Nullable
        UUID targetGeneration;

        String targetName = "";
        List<BlockPos> path = List.of();
        CargoFilter send = CargoFilter.ANY, back = CargoFilter.ANY;
        boolean returnEnabled = true, paused;
        // Runtime state, rebuilt after loading.
        @Nullable
        LandRouteSearch repair;

        Status status = Status.NOT_LINKED;
        String detail = "";
        int away;

        boolean linked() {
            return target != null && targetGeneration != null;
        }

        boolean leadsTo(@Nullable BlockPos pos, @Nullable UUID generation) {
            return linked() && target.equals(pos) && targetGeneration.equals(generation);
        }

        void unlink() {
            target = null;
            targetGeneration = null;
            targetName = "";
            path = List.of();
            repair = null;
        }

        NbtCompound write(RegistryWrapper.WrapperLookup lookup) {
            NbtCompound nbt = new NbtCompound();
            if (linked()) {
                nbt.putLong("Target", target.asLong());
                nbt.putUuid("TargetGeneration", targetGeneration);
                nbt.putString("TargetName", targetName);
            }
            long[] cells = new long[path.size()];
            for (int i = 0; i < cells.length; i++) cells[i] = path.get(i).asLong();
            nbt.put("Path", new NbtLongArray(cells));
            nbt.put("SendSamples", send.write(lookup));
            nbt.put("ReturnSamples", back.write(lookup));
            nbt.putBoolean("ReturnCargo", returnEnabled);
            nbt.putBoolean("Paused", paused);
            return nbt;
        }

        /** Reads one route; a hut saved before huts had several routes keeps these same keys at its top level. */
        void read(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
            if (nbt.contains("Target", NbtElement.LONG_TYPE) && nbt.containsUuid("TargetGeneration")) {
                target = BlockPos.fromLong(nbt.getLong("Target"));
                targetGeneration = nbt.getUuid("TargetGeneration");
                targetName = nbt.getString("TargetName");
            } else unlink();
            List<BlockPos> cells = new ArrayList<>();
            long[] saved = nbt.getLongArray("Path");
            for (int i = 0; i < Math.min(saved.length, MAX_STEPS + 1); i++) cells.add(BlockPos.fromLong(saved[i]));
            path = linked() ? List.copyOf(cells) : List.of();
            send = CargoFilter.read(nbt, "SendSamples", "", lookup);
            back = CargoFilter.read(nbt, "ReturnSamples", "", lookup);
            returnEnabled = !nbt.contains("ReturnCargo") || nbt.getBoolean("ReturnCargo");
            paused = nbt.getBoolean("Paused");
        }
    }

    private final Route[] routes = {new Route(), new Route(), new Route()};
    // Runtime state, rebuilt after loading.
    private long lastDeparture = Long.MIN_VALUE / 2;
    private int refreshes, nextRoute, awayCount;
    /** A problem that stops every route at once, such as no storage; null when each route speaks for itself. */
    @Nullable
    private Status hutStatus = Status.NO_STORAGE;

    private String hutDetail = "";

    public CarrierHutBlockEntity(BlockPos pos, BlockState state) {
        super(CarrierContent.HUT_ENTITY, pos, state);
    }

    @Nullable
    public static CarrierHutBlockEntity loaded(ServerWorld world, @Nullable BlockPos pos) {
        return pos != null
                        && world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4) != null
                        && world.getBlockEntity(pos) instanceof CarrierHutBlockEntity hut
                        && !hut.isRemoved()
                ? hut
                : null;
    }

    public UUID generationId() {
        return generation;
    }

    public String name() {
        return name.isEmpty() ? "Porter Hut" : name;
    }

    @Override
    public Text getDisplayName() {
        return Text.literal(name());
    }

    public void setName(String name) {
        this.name = name.strip();
        markDirty();
    }

    public Direction facing() {
        BlockState state = getCachedState();
        return state.contains(CarrierHutBlock.FACING) ? state.get(CarrierHutBlock.FACING) : Direction.NORTH;
    }

    /** The cell in front of the door, where Coglings wait and where every footpath starts and ends. */
    public BlockPos door() {
        return pos.offset(facing());
    }

    @Nullable
    public CarrierStorage.Attached storage() {
        return world == null ? null : CarrierStorage.resolve(world, pos, facing());
    }

    /**
     * Where a hired Cogling stands at home: on the doorstep, side by side, three abreast filling the step. Anyone
     * else wanting the door has to ask them to make room.
     */
    public Vec3d homeSpot(int slot) {
        Direction facing = facing(), side = facing.rotateYClockwise();
        BlockPos door = door();
        double floor = world == null ? Double.NaN : LandRoutes.floor(world, door);
        double lateral = (Math.clamp(slot, 0, MAX_PORTERS - 1) - 1) * .30;
        return new Vec3d(
                door.getX() + .5 + side.getOffsetX() * lateral - facing.getOffsetX() * .14,
                Double.isNaN(floor) ? door.getY() : floor,
                door.getZ() + .5 + side.getOffsetZ() * lateral - facing.getOffsetZ() * .14);
    }

    /** Where a Cogling from another hut stands to hand goods in: the middle of the doorstep, a little forward. */
    public Vec3d visitorSpot() {
        Direction facing = facing();
        BlockPos door = door();
        double floor = world == null ? Double.NaN : LandRoutes.floor(world, door);
        return new Vec3d(
                door.getX() + .5 + facing.getOffsetX() * .08,
                Double.isNaN(floor) ? door.getY() : floor,
                door.getZ() + .5 + facing.getOffsetZ() * .08);
    }

    public int porterCount() {
        int count = 0;
        for (UUID id : porters) if (id != null) count++;
        return count;
    }

    public boolean ownsPorter(UUID id) {
        for (UUID porter : porters) if (id.equals(porter)) return true;
        return false;
    }

    private Route route(int route) {
        return routes[Math.clamp(route, 0, MAX_ROUTES - 1)];
    }

    /** How many of this hut's routes are linked to another hut. */
    public int linkedRoutes() {
        int count = 0;
        for (Route route : routes) if (route.linked()) count++;
        return count;
    }

    /**
     * Whether a linked route has a Cogling of its own. Every route needs one: linked routes are staffed in order,
     * so with two Coglings the first two linked routes run and a third waits for a third Cogling.
     */
    public boolean staffed(int route) {
        if (!route(route).linked()) return false;
        int before = 0;
        for (int i = 0; i < route; i++) if (routes[i].linked()) before++;
        return before < porterCount();
    }

    /** The first route not linked yet, or -1 when all three are in use. */
    public int freeRoute() {
        for (int i = 0; i < MAX_ROUTES; i++) if (!routes[i].linked()) return i;
        return -1;
    }

    /** The route leading to that hut, or -1 when none of this hut's routes does. */
    public int routeTo(@Nullable BlockPos target, @Nullable UUID generation) {
        for (int i = 0; i < MAX_ROUTES; i++) if (routes[i].leadsTo(target, generation)) return i;
        return -1;
    }

    public CargoFilter cargoFilter(int route) {
        return route(route).send;
    }

    public CargoFilter returnCargoFilter(int route) {
        return route(route).back;
    }

    public void setFilter(int route, CargoFilter filter) {
        route(route).send = filter.copy();
        markDirty();
    }

    public void setReturnFilter(int route, CargoFilter filter) {
        route(route).back = filter.copy();
        markDirty();
    }

    public boolean returnCargoEnabled(int route) {
        return route(route).returnEnabled;
    }

    public void setReturnCargoEnabled(int route, boolean enabled) {
        route(route).returnEnabled = enabled;
        markDirty();
    }

    public boolean paused(int route) {
        return route(route).paused;
    }

    public void togglePaused(int route) {
        route(route).paused = !route(route).paused;
        markDirty();
    }

    /**
     * Whether a Cogling on this route should bring the stack home. Anything the route's Send would carry straight
     * back out is skipped, so it can never bounce the same goods to and fro; with Send on Any cargo, nothing comes
     * back.
     */
    /** Whether route 0 brings this back. */
    public boolean wantsBack(ItemStack stack) {
        return wantsBack(0, stack);
    }

    public boolean wantsBack(int route, ItemStack stack) {
        return route(route).back.matches(stack) && !route(route).send.matches(stack);
    }

    @Nullable
    public BlockPos destination(int route) {
        return route(route).target;
    }

    public String destinationName(int route) {
        return route(route).linked() ? route(route).targetName : "";
    }

    public List<BlockPos> path(int route) {
        return route(route).path;
    }

    public boolean destinationMatches(int route, CarrierHutBlockEntity other) {
        return route(route).leadsTo(other.pos, other.generation);
    }

    /** What the route is doing; a problem with the hut itself, such as no storage, stops every route. */
    public Status status(int route) {
        if (hutStatus != null) return hutStatus;
        return route(route).status;
    }

    /** Extra words for the route's status, such as what blocks its path; may be empty. */
    public String detail(int route) {
        return hutStatus != null ? hutDetail : route(route).detail;
    }

    /** Coglings out on this route. */
    public int awayCount(int route) {
        return route(route).away;
    }

    /** Every Cogling out, on any route or walking home from one that was unlinked. */
    public int awayCount() {
        return awayCount;
    }

    // The first route, as huts had before they had several: kept for the hub's and older callers' convenience.

    public CargoFilter cargoFilter() {
        return cargoFilter(0);
    }

    public CargoFilter returnCargoFilter() {
        return returnCargoFilter(0);
    }

    public void setFilter(CargoFilter filter) {
        setFilter(0, filter);
    }

    public void setReturnFilter(CargoFilter filter) {
        setReturnFilter(0, filter);
    }

    public boolean returnCargoEnabled() {
        return returnCargoEnabled(0);
    }

    public void setReturnCargoEnabled(boolean enabled) {
        setReturnCargoEnabled(0, enabled);
    }

    public boolean paused() {
        return paused(0);
    }

    public void togglePaused() {
        togglePaused(0);
    }

    @Nullable
    public BlockPos destination() {
        return destination(0);
    }

    public String destinationName() {
        return destinationName(0);
    }

    public List<BlockPos> path() {
        return path(0);
    }

    public boolean destinationMatches(CarrierHutBlockEntity other) {
        return destinationMatches(0, other);
    }

    public Status status() {
        return status(0);
    }

    public String detail() {
        return detail(0);
    }

    /** The menu's numbers for one route; each open menu reads the route its viewer picked. */
    public PropertyDelegate properties(java.util.function.IntSupplier route) {
        return new PropertyDelegate() {
            @Override
            public int get(int index) {
                int r = Math.clamp(route.getAsInt(), 0, MAX_ROUTES - 1);
                return switch (index) {
                    case 0 -> status(r).ordinal();
                    case 1 -> porterCount();
                    case 2 -> paused(r) ? 1 : 0;
                    case 3 -> returnCargoEnabled(r) ? 1 : 0;
                    case 4 -> Math.max(0, path(r).size() - 1);
                    case 5 -> awayCount(r);
                    case 6 -> route(r).linked() ? 1 : 0;
                    case 7 -> facing().getId();
                    case 8 -> r;
                    case 9 -> linkedRoutes();
                    case 10 -> staffed(r) ? 1 : 0;
                    case 11 -> awayCount;
                    default -> 0;
                };
            }

            @Override
            public void set(int index, int value) {}

            @Override
            public int size() {
                return CarrierHutScreenHandler.PROPERTY_COUNT;
            }
        };
    }

    static boolean inRange(BlockPos a, BlockPos b) {
        double x = a.getX() - b.getX(), z = a.getZ() - b.getZ();
        return x * x + z * z <= RANGE * (double) RANGE && Math.abs(a.getY() - b.getY()) <= RANGE_UP;
    }

    /** Why this route cannot carry to the other hut, in words for players, or null when a footpath may be tried. */
    @Nullable
    public String linkProblem(int route, CarrierHutBlockEntity other) {
        if (other == this || other.pos.equals(pos)) return "A hut cannot carry to itself.";
        if (other.world != world) return "That hut is in another dimension.";
        if (!inRange(pos, other.pos))
            return other.name() + " is more than " + RANGE + " blocks away. Coglings only carry to nearby huts.";
        var mine = storage();
        if (mine == null) return name() + " has no chest, fishery, landing, depot or storage behind it.";
        var theirs = other.storage();
        if (theirs == null) return other.name() + " has no chest, fishery, landing, depot or storage behind it.";
        if (mine.pos().equals(theirs.pos())) return "Both huts serve the same storage, so there is nothing to carry.";
        if (other.routeTo(pos, generation) >= 0)
            return other.name() + " already carries here. Use its Bring back samples instead, so goods never bounce.";
        int already = routeTo(other.pos, other.generation);
        if (already >= 0 && already != route)
            return "Route " + (already + 1) + " already carries to " + other.name() + ".";
        return null;
    }

    @Nullable
    public String linkProblem(CarrierHutBlockEntity other) {
        return linkProblem(0, other);
    }

    /** Plans a footpath and links the route to the other hut; returns null on success or the reason it failed. */
    @Nullable
    public String link(int route, ServerWorld world, CarrierHutBlockEntity other) {
        String problem = linkProblem(route, other);
        if (problem != null) return problem;
        Route r = route(route);
        if (destinationMatches(route, other) && !r.path.isEmpty()) return null;
        String door = LandRoutes.problem(world, door());
        if (door != null) return name() + "'s doorway is blocked: " + door + ".";
        door = LandRoutes.problem(world, other.door());
        if (door != null) return other.name() + "'s doorway is blocked: " + door + ".";
        var search = new LandRouteSearch(door(), other.door(), MAX_STEPS, SEARCH_EXPANSIONS);
        while (!search.done()) if (search.step(world, 4096) == 0) break;
        if (search.result().size() < 2)
            return "No footpath from " + name() + " to " + other.name() + " within " + MAX_STEPS
                    + " steps. Coglings need firm, dry ground with headroom and climb one block at a time.";
        // Coglings already out finish their trip along the old path; the next departure uses the new one.
        r.target = other.pos.toImmutable();
        r.targetGeneration = other.generation;
        r.targetName = other.name();
        r.path = List.copyOf(search.result());
        r.repair = null;
        markDirty();
        return null;
    }

    @Nullable
    public String link(ServerWorld world, CarrierHutBlockEntity other) {
        return link(0, world, other);
    }

    /** Forgets the route's link; its Coglings that are out walk home with what they carry. */
    public boolean clearRoute(int route) {
        Route r = route(route);
        boolean changed = r.linked() || r.away > 0;
        recall(route);
        r.unlink();
        markDirty();
        return changed;
    }

    public boolean clearRoute() {
        return clearRoute(0);
    }

    /** Turns every Cogling out on this route for home. Returns whether any were out. */
    public boolean recall(int route) {
        Route r = route(route);
        boolean any = false;
        if (world instanceof ServerWorld server && r.linked())
            for (var porter : loadedPorters(server))
                if (r.leadsTo(porter.porter().target(), porter.porter().targetGeneration()))
                    any |= porter.porter().recall();
        return any;
    }

    /** Turns every Cogling that is out, on any route, for home. Returns whether any were out. */
    public boolean recall() {
        boolean any = false;
        if (world instanceof ServerWorld server)
            for (var porter : loadedPorters(server)) any |= porter.porter().recall();
        return any;
    }

    public List<FisheryDockhandEntity> loadedPorters(ServerWorld world) {
        List<FisheryDockhandEntity> result = new ArrayList<>(MAX_PORTERS);
        for (UUID id : porters)
            if (id != null
                    && world.getEntity(id) instanceof FisheryDockhandEntity worker
                    && worker.isAlive()
                    && worker.porter() != null) result.add(worker);
        return result;
    }

    /** Hires the Cogling in the player's hand onto the doorstep. */
    public boolean installCrew(PlayerEntity player, Hand hand) {
        if (!(world instanceof ServerWorld server)
                || !player.canModifyAt(world, pos)
                || !(player.getStackInHand(hand).getItem() instanceof RiverCrewItem)) return false;
        forgetDestroyed(server);
        int slot = -1;
        for (int i = 0; i < MAX_PORTERS && slot < 0; i++) if (porters[i] == null) slot = i;
        if (slot < 0) {
            player.sendMessage(
                    Text.literal(name() + " already has " + MAX_PORTERS
                            + " Coglings. Dismiss one from its menu to make room."),
                    true);
            return false;
        }
        String door = LandRoutes.problem(server, door());
        if (door != null) {
            player.sendMessage(Text.literal("A Cogling needs to stand at the door, but " + door + "."), true);
            return false;
        }
        FisheryDockhandEntity worker = FisheryEntities.DOCKHAND.create(server);
        if (worker == null) return false;
        worker.bindPorter(pos, generation, slot, homeSpot(slot));
        worker.applyCrewItem(player.getStackInHand(hand));
        worker.setYaw(facing().asRotation());
        worker.setHeadYaw(worker.getYaw());
        worker.setBodyYaw(worker.getYaw());
        if (!server.isSpaceEmpty(worker)) {
            player.sendMessage(Text.literal("Clear the doorstep so a Cogling can stand there."), true);
            return false;
        }
        if (!server.spawnEntity(worker)) return false;
        porters[slot] = worker.getUuid();
        if (!player.getAbilities().creativeMode) player.getStackInHand(hand).decrement(1);
        markDirty();
        player.sendMessage(
                Text.literal(worker.getCrewNickname() + " joined " + name() + " as a carrier (" + porterCount() + " of "
                        + MAX_PORTERS + ")."),
                true);
        return true;
    }

    /** Sends home one Cogling who is idle on the doorstep, returning it as an item. */
    public String dismissPorter(ServerWorld world) {
        forgetDestroyed(world);
        if (porterCount() == 0) return name() + " has no Coglings to dismiss.";
        for (var worker : loadedPorters(world))
            if (worker.porter().atHome() && !worker.hasCargo()) {
                release(worker.getUuid());
                String nickname = worker.getCrewNickname();
                worker.retireWithCargo();
                return nickname + " packed up and left a Cogling item on the doorstep.";
            }
        return "Every Cogling here is out or holding cargo. Recall them, then dismiss one at the door.";
    }

    private void release(UUID id) {
        for (int i = 0; i < MAX_PORTERS; i++) if (id.equals(porters[i])) porters[i] = null;
        markDirty();
    }

    /** Called when the hut is removed: every loaded Cogling leaves its cargo and its item behind. */
    public void decommission() {
        if (!(world instanceof ServerWorld server)) return;
        for (var worker : loadedPorters(server)) worker.retireWithCargo();
    }

    private void forgetDestroyed(ServerWorld world) {
        var state = FisheryCrewState.get(world);
        for (int i = 0; i < MAX_PORTERS; i++)
            if (porters[i] != null && state.destroyedAt(porters[i]) != Long.MIN_VALUE) {
                state.forget(porters[i]);
                porters[i] = null;
                markDirty();
            }
    }

    /** A hut name no other hut near this one is using. */
    String generatedName(ServerWorld world) {
        Set<String> taken = new HashSet<>();
        for (var other : TransportHubManager.huts(world, pos, TransportHubManager.NETWORK_RADIUS))
            if (other != this) taken.add(other.name());
        return LandingNames.pickHut(pos.asLong(), taken);
    }

    /** Huts this one could carry to, nearest first, for the menu's destination list. */
    List<CarrierHutBlockEntity> options(ServerWorld world) {
        List<CarrierHutBlockEntity> result = new ArrayList<>();
        for (var other : TransportHubManager.huts(world, pos, RANGE))
            if (other != this && inRange(pos, other.pos) && result.size() < MAX_OPTIONS) result.add(other);
        for (Route route : routes) {
            if (!route.linked() || result.stream().anyMatch(o -> route.leadsTo(o.pos, o.generation))) continue;
            var linked = loaded(world, route.target);
            if (linked != null && route.leadsTo(linked.pos, linked.generation)) {
                if (result.size() >= MAX_OPTIONS) result.removeLast();
                result.add(linked);
            }
        }
        return result;
    }

    public static void tick(World world, BlockPos pos, BlockState state, CarrierHutBlockEntity hut) {
        if (world instanceof ServerWorld server) hut.serverTick(server);
    }

    private void serverTick(ServerWorld world) {
        long time = world.getTime();
        int phase = (int) Math.floorMod(time + pos.asLong(), 20L);
        if (phase == 0 || name.isEmpty()) TransportHubManager.touchHut(world, this);
        if (name.isEmpty()) {
            name = generatedName(world);
            markDirty();
        }
        for (Route route : routes) if (route.repair != null) tickRepair(route, world);
        if (phase % 10 != 0) return;
        forgetDestroyed(world);
        refresh(world, time);
    }

    /** Re-plans a broken footpath a slice at a time, so a hut with no way through never stalls the server. */
    private void tickRepair(Route route, ServerWorld world) {
        route.repair.step(world, 512);
        if (!route.repair.done()) return;
        if (route.repair.result().size() >= 2) {
            route.path = List.copyOf(route.repair.result());
            markDirty();
        } else route.path = List.of();
        route.repair = null;
    }

    private static boolean intact(ServerWorld world, List<BlockPos> path) {
        for (int i = 0; i + 1 < path.size(); i++) {
            if (!FisheryUpgrades.loaded(world, path.get(i + 1))) return true;
            if (!LandRoutes.connected(world, path.get(i), path.get(i + 1))) return false;
        }
        return true;
    }

    private void refresh(ServerWorld world, long time) {
        refreshes++;
        hutDetail = "";
        var crew = loadedPorters(world);
        awayCount = 0;
        int strays = 0;
        for (Route route : routes) {
            route.away = 0;
            route.detail = "";
        }
        FisheryDockhandEntity[] blocked = new FisheryDockhandEntity[MAX_ROUTES],
                waiting = new FisheryDockhandEntity[MAX_ROUTES];
        FisheryDockhandEntity free = null;
        for (var worker : crew) {
            var porter = worker.porter();
            int on = routeTo(porter.target(), porter.targetGeneration());
            if (!porter.atHome()) {
                awayCount++;
                if (on >= 0) routes[on].away++;
                else strays++;
            }
            if (on >= 0 && blocked[on] == null && !porter.blockedReason().isEmpty()) blocked[on] = worker;
            if (on >= 0 && waiting[on] == null && porter.waitingForRoom()) waiting[on] = worker;
            if (free == null && porter.atHome() && !worker.hasCargo()) free = worker;
        }
        var mine = storage();
        hutStatus = null;
        if (mine == null) {
            hutStatus = Status.NO_STORAGE;
            return;
        }
        String door = LandRoutes.problem(world, door());
        if (door != null) {
            hutStatus = Status.DOOR_BLOCKED;
            hutDetail = door;
            return;
        }
        if (porterCount() == 0) {
            hutStatus = Status.NO_PORTERS;
            return;
        }
        // Routes take turns at the door: each in turn may send the free Cogling out, starting after the last one.
        boolean departing = free != null && time - lastDeparture >= DEPARTURE_GAP;
        for (int n = 0; n < MAX_ROUTES; n++) {
            int index = Math.floorMod(nextRoute + n, MAX_ROUTES);
            Route route = routes[index];
            if (!refreshRoute(world, index, route, blocked[index], waiting[index], strays)) continue;
            var other = loaded(world, route.target);
            var theirs = other == null ? null : other.storage();
            if (!departing || theirs == null) continue;
            ItemStack outbound = CarrierStorage.extract(
                    mine, route.send::matches, CARRY, s -> CarrierStorage.room(theirs, s, CARRY));
            boolean inbound = route.returnEnabled
                    && CarrierStorage.has(theirs, s -> wantsBack(index, s) && CarrierStorage.room(mine, s, 1) > 0);
            if (!outbound.isEmpty() || inbound) {
                free.porter().depart(free, route.path, other.pos, other.generation, outbound);
                lastDeparture = time;
                departing = false;
                nextRoute = index + 1;
                route.away++;
                awayCount++;
                route.status = Status.CARRYING;
            } else if (route.away == 0) route.detail = idleReason(route, mine, theirs);
        }
    }

    /**
     * Works out one route's status. Returns true when the route is ready to send a Cogling out, leaving its status
     * as Carrying or Waiting for cargo.
     */
    private boolean refreshRoute(
            ServerWorld world,
            int index,
            Route route,
            @Nullable FisheryDockhandEntity blocked,
            @Nullable FisheryDockhandEntity waiting,
            int strays) {
        if (blocked != null) {
            route.status = Status.BLOCKED;
            route.detail = blocked.getCrewNickname() + ": " + blocked.porter().blockedReason();
            return false;
        }
        if (waiting != null) {
            route.status = Status.WAITING_FOR_ROOM;
            route.detail = waiting.getCrewNickname() + " is holding "
                    + waiting.carriedStack().getCount() + " "
                    + waiting.carriedStack().getName().getString() + ".";
            return false;
        }
        if (!route.linked()) {
            route.status = strays > 0 ? Status.RECALLING : Status.NOT_LINKED;
            return false;
        }
        var other = loaded(world, route.target);
        if (other == null || !route.leadsTo(other.pos, other.generation)) {
            route.status = Status.TARGET_MISSING;
            return false;
        }
        if (!other.name().equals(route.targetName)) {
            route.targetName = other.name();
            markDirty();
        }
        if (other.storage() == null) {
            route.status = Status.TARGET_UNATTACHED;
            return false;
        }
        // Every ten seconds the footpath is walked in the mind; a broken one is re-planned in small slices.
        if (route.repair == null
                && (refreshes + index * 7) % 20 == 0
                && (route.path.size() < 2 || !intact(world, route.path)))
            route.repair = new LandRouteSearch(door(), other.door(), MAX_STEPS, SEARCH_EXPANSIONS);
        if (route.path.size() < 2) {
            route.status = Status.NO_PATH;
            return false;
        }
        if (route.paused) {
            route.status = Status.PAUSED;
            return false;
        }
        if (!staffed(index)) {
            route.status = Status.NEEDS_PORTER;
            return false;
        }
        route.status = route.away > 0 ? Status.CARRYING : Status.WAITING;
        return true;
    }

    private String idleReason(Route route, CarrierStorage.Attached mine, CarrierStorage.Attached theirs) {
        boolean anyOut = CarrierStorage.has(mine, route.send::matches);
        String out =
                !anyOut ? "nothing here matches Send" : "the other storage has no room for it, or will not take it";
        String in = !route.returnEnabled
                ? "Bring back is off"
                : route.send.any() ? "Bring back is idle while Send takes any cargo" : "nothing there to bring back";
        return out + "; " + in + ".";
    }

    @Override
    public CarrierHutScreenHandler.Opening getScreenOpeningData(ServerPlayerEntity player) {
        List<CarrierHutScreenHandler.Option> options = new ArrayList<>();
        for (var other : options(player.getServerWorld())) {
            var storage = other.storage();
            options.add(new CarrierHutScreenHandler.Option(
                    other.pos,
                    other.name(),
                    (int) Math.round(Math.sqrt(other.pos.getSquaredDistance(pos))),
                    storage == null ? "no storage" : storage.kind().description(),
                    routeTo(other.pos, other.generation)));
        }
        var storage = storage();
        return new CarrierHutScreenHandler.Opening(
                pos, name(), storage == null ? "" : storage.kind().description(), options);
    }

    @Override
    public ScreenHandler createMenu(int syncId, PlayerInventory inventory, PlayerEntity player) {
        return new CarrierHutScreenHandler(syncId, inventory, this);
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.writeNbt(nbt, lookup);
        nbt.putUuid("Generation", generation);
        nbt.putString("HutName", name);
        NbtList crew = new NbtList();
        for (int i = 0; i < MAX_PORTERS; i++)
            if (porters[i] != null) {
                NbtCompound entry = new NbtCompound();
                entry.putUuid("Id", porters[i]);
                entry.putInt("Slot", i);
                crew.add(entry);
            }
        nbt.put("Porters", crew);
        NbtList saved = new NbtList();
        for (Route route : routes) saved.add(route.write(lookup));
        nbt.put("Routes", saved);
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.readNbt(nbt, lookup);
        if (nbt.containsUuid("Generation")) generation = nbt.getUuid("Generation");
        name = nbt.getString("HutName");
        if (name.length() > 48) name = name.substring(0, 48);
        java.util.Arrays.fill(porters, null);
        NbtList crew = nbt.getList("Porters", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < crew.size(); i++) {
            NbtCompound entry = crew.getCompound(i);
            int slot = entry.getInt("Slot");
            if (entry.containsUuid("Id") && slot >= 0 && slot < MAX_PORTERS) porters[slot] = entry.getUuid("Id");
        }
        if (nbt.contains("Routes", NbtElement.LIST_TYPE)) {
            NbtList saved = nbt.getList("Routes", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < MAX_ROUTES; i++)
                routes[i].read(i < saved.size() ? saved.getCompound(i) : new NbtCompound(), lookup);
        } else {
            // A hut from before huts had several routes: its one route becomes the first.
            routes[0].read(nbt, lookup);
            for (int i = 1; i < MAX_ROUTES; i++) routes[i].read(new NbtCompound(), lookup);
        }
    }
}
