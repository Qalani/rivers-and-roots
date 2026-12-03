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
 * A Carrier's Hut: up to three Coglings who walk cargo along a footpath to another hut within 32 blocks and,
 * on the same round trip, bring matching goods back. Each hut uses only the storage its back touches (a fishery,
 * its Catch Store, a chest, a Delivery Landing, a Wagon Depot or either's Cargo Store), exactly as a hopper on that side would. The Send and Bring
 * back samples, the link and the pause switch are this block's own state; its menu and the Transport Hub both
 * edit that one copy.
 */
public final class CarrierHutBlockEntity extends BlockEntity
        implements ExtendedScreenHandlerFactory<CarrierHutScreenHandler.Opening> {
    public static final int MAX_PORTERS = 3, RANGE = 32, MAX_STEPS = 64, CARRY = 16, DEPARTURE_GAP = 40;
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

    @Nullable
    private BlockPos target;

    @Nullable
    private UUID targetGeneration;

    private String targetName = "";
    private List<BlockPos> path = List.of();
    private CargoFilter send = CargoFilter.ANY, back = CargoFilter.ANY;
    private boolean returnEnabled = true, paused;
    // Runtime state, rebuilt after loading.
    private long lastDeparture = Long.MIN_VALUE / 2;
    private int refreshes;
    private Status status = Status.NO_STORAGE;
    private String detail = "";

    @Nullable
    private LandRouteSearch repair;

    private final PropertyDelegate properties = new PropertyDelegate() {
        @Override
        public int get(int index) {
            return switch (index) {
                case 0 -> status.ordinal();
                case 1 -> porterCount();
                case 2 -> paused ? 1 : 0;
                case 3 -> returnEnabled ? 1 : 0;
                case 4 -> Math.max(0, path.size() - 1);
                case 5 -> awayCount;
                case 6 -> target == null ? 0 : 1;
                case 7 -> facing().getId();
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

    private int awayCount;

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
        return name.isEmpty() ? "Carrier's Hut" : name;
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

    public CargoFilter cargoFilter() {
        return send;
    }

    public CargoFilter returnCargoFilter() {
        return back;
    }

    public void setFilter(CargoFilter filter) {
        send = filter.copy();
        markDirty();
    }

    public void setReturnFilter(CargoFilter filter) {
        back = filter.copy();
        markDirty();
    }

    public boolean returnCargoEnabled() {
        return returnEnabled;
    }

    public void setReturnCargoEnabled(boolean enabled) {
        returnEnabled = enabled;
        markDirty();
    }

    public boolean paused() {
        return paused;
    }

    public void togglePaused() {
        paused = !paused;
        markDirty();
    }

    /**
     * Whether a Cogling should bring this stack home. Anything Send would carry straight back out is skipped, so
     * two directions can never bounce the same goods to and fro; with Send on Any cargo, nothing comes back.
     */
    public boolean wantsBack(ItemStack stack) {
        return back.matches(stack) && !send.matches(stack);
    }

    @Nullable
    public BlockPos destination() {
        return target;
    }

    public String destinationName() {
        return target == null ? "" : targetName;
    }

    public List<BlockPos> path() {
        return path;
    }

    public boolean destinationMatches(CarrierHutBlockEntity other) {
        return other.pos.equals(target) && other.generation.equals(targetGeneration);
    }

    public Status status() {
        return status;
    }

    /** Extra words for the current status, such as what blocks the path; may be empty. */
    public String detail() {
        return detail;
    }

    public int awayCount() {
        return awayCount;
    }

    public PropertyDelegate properties() {
        return properties;
    }

    static boolean inRange(BlockPos a, BlockPos b) {
        double x = a.getX() - b.getX(), z = a.getZ() - b.getZ();
        return x * x + z * z <= RANGE * (double) RANGE && Math.abs(a.getY() - b.getY()) <= RANGE_UP;
    }

    /** Why this hut cannot carry to the other, in words for players, or null when a footpath may be tried. */
    @Nullable
    public String linkProblem(CarrierHutBlockEntity other) {
        if (other == this || other.pos.equals(pos)) return "A hut cannot carry to itself.";
        if (other.world != world) return "That hut is in another dimension.";
        if (!inRange(pos, other.pos))
            return other.name() + " is more than " + RANGE + " blocks away. Coglings only carry to nearby huts.";
        var mine = storage();
        if (mine == null) return name() + " has no chest, fishery, landing, depot or storage behind it.";
        var theirs = other.storage();
        if (theirs == null) return other.name() + " has no chest, fishery, landing, depot or storage behind it.";
        if (mine.pos().equals(theirs.pos())) return "Both huts serve the same storage, so there is nothing to carry.";
        if (generation.equals(other.targetGeneration) && pos.equals(other.target))
            return other.name() + " already carries here. Use its Bring back samples instead, so goods never bounce.";
        return null;
    }

    /** Plans a footpath and links to the other hut; returns null on success or the reason it failed. */
    @Nullable
    public String link(ServerWorld world, CarrierHutBlockEntity other) {
        String problem = linkProblem(other);
        if (problem != null) return problem;
        if (destinationMatches(other) && !path.isEmpty()) return null;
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
        target = other.pos.toImmutable();
        targetGeneration = other.generation;
        targetName = other.name();
        path = List.copyOf(search.result());
        repair = null;
        markDirty();
        return null;
    }

    /** Forgets the link; Coglings that are out walk home with what they carry. */
    public boolean clearRoute() {
        boolean changed = target != null || awayCount > 0;
        target = null;
        targetGeneration = null;
        targetName = "";
        path = List.of();
        repair = null;
        recall();
        markDirty();
        return changed;
    }

    /** Turns every Cogling that is out for home. Returns whether any were out. */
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
        if (target != null && result.stream().noneMatch(this::destinationMatches)) {
            var linked = loaded(world, target);
            if (linked != null && destinationMatches(linked)) {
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
        if (repair != null) tickRepair(world);
        if (phase % 10 != 0) return;
        forgetDestroyed(world);
        refresh(world, time);
    }

    /** Re-plans a broken footpath a slice at a time, so a hut with no way through never stalls the server. */
    private void tickRepair(ServerWorld world) {
        repair.step(world, 512);
        if (!repair.done()) return;
        if (repair.result().size() >= 2) {
            path = List.copyOf(repair.result());
            markDirty();
        } else path = List.of();
        repair = null;
    }

    private boolean intact(ServerWorld world) {
        for (int i = 0; i + 1 < path.size(); i++) {
            if (!FisheryUpgrades.loaded(world, path.get(i + 1))) return true;
            if (!LandRoutes.connected(world, path.get(i), path.get(i + 1))) return false;
        }
        return true;
    }

    private void refresh(ServerWorld world, long time) {
        refreshes++;
        detail = "";
        var crew = loadedPorters(world);
        awayCount = 0;
        FisheryDockhandEntity blocked = null, waiting = null, free = null;
        for (var worker : crew) {
            var porter = worker.porter();
            if (!porter.atHome()) awayCount++;
            if (blocked == null && !porter.blockedReason().isEmpty()) blocked = worker;
            if (waiting == null && porter.waitingForRoom()) waiting = worker;
            if (free == null && porter.atHome() && !worker.hasCargo()) free = worker;
        }
        var mine = storage();
        if (mine == null) {
            status = Status.NO_STORAGE;
            return;
        }
        String door = LandRoutes.problem(world, door());
        if (door != null) {
            status = Status.DOOR_BLOCKED;
            detail = door;
            return;
        }
        if (porterCount() == 0) {
            status = Status.NO_PORTERS;
            return;
        }
        if (blocked != null) {
            status = Status.BLOCKED;
            detail = blocked.getCrewNickname() + ": " + blocked.porter().blockedReason();
            return;
        }
        if (waiting != null) {
            status = Status.WAITING_FOR_ROOM;
            detail = waiting.getCrewNickname() + " is holding "
                    + waiting.carriedStack().getCount() + " "
                    + waiting.carriedStack().getName().getString() + ".";
            return;
        }
        if (target == null) {
            status = awayCount > 0 ? Status.RECALLING : Status.NOT_LINKED;
            return;
        }
        var other = loaded(world, target);
        if (other == null || !destinationMatches(other)) {
            status = Status.TARGET_MISSING;
            return;
        }
        targetName = other.name();
        var theirs = other.storage();
        if (theirs == null) {
            status = Status.TARGET_UNATTACHED;
            return;
        }
        // Every ten seconds the footpath is walked in the mind; a broken one is re-planned in small slices.
        if (repair == null && refreshes % 20 == 0 && (path.size() < 2 || !intact(world)))
            repair = new LandRouteSearch(door(), other.door(), MAX_STEPS, SEARCH_EXPANSIONS);
        if (path.size() < 2) {
            status = Status.NO_PATH;
            return;
        }
        if (paused) {
            status = Status.PAUSED;
            return;
        }
        if (free != null && time - lastDeparture >= DEPARTURE_GAP) {
            ItemStack outbound =
                    CarrierStorage.extract(mine, send::matches, CARRY, s -> CarrierStorage.room(theirs, s, CARRY));
            boolean inbound = returnEnabled
                    && CarrierStorage.has(theirs, s -> wantsBack(s) && CarrierStorage.room(mine, s, 1) > 0);
            if (!outbound.isEmpty() || inbound) {
                free.porter().depart(free, path, other.pos, other.generation, outbound);
                lastDeparture = time;
                awayCount++;
            } else if (awayCount == 0) detail = idleReason(mine, theirs);
        }
        status = awayCount > 0 ? Status.CARRYING : Status.WAITING;
    }

    private String idleReason(CarrierStorage.Attached mine, CarrierStorage.Attached theirs) {
        boolean anyOut = CarrierStorage.has(mine, send::matches);
        String out =
                !anyOut ? "nothing here matches Send" : "the other storage has no room for it, or will not take it";
        String in = !returnEnabled
                ? "Bring back is off"
                : send.any() ? "Bring back is idle while Send takes any cargo" : "nothing there to bring back";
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
                    other.generation.equals(targetGeneration) && other.pos.equals(target)));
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
        if (target != null && targetGeneration != null) {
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
        if (nbt.contains("Target", NbtElement.LONG_TYPE) && nbt.containsUuid("TargetGeneration")) {
            target = BlockPos.fromLong(nbt.getLong("Target"));
            targetGeneration = nbt.getUuid("TargetGeneration");
            targetName = nbt.getString("TargetName");
        } else {
            target = null;
            targetGeneration = null;
            targetName = "";
        }
        List<BlockPos> cells = new ArrayList<>();
        long[] saved = nbt.getLongArray("Path");
        for (int i = 0; i < Math.min(saved.length, MAX_STEPS + 1); i++) cells.add(BlockPos.fromLong(saved[i]));
        path = target == null ? List.of() : List.copyOf(cells);
        send = CargoFilter.read(nbt, "SendSamples", "", lookup);
        back = CargoFilter.read(nbt, "ReturnSamples", "", lookup);
        returnEnabled = !nbt.contains("ReturnCargo") || nbt.getBoolean("ReturnCargo");
        paused = nbt.getBoolean("Paused");
    }
}
