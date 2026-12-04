package dev.riversandroots.fishery;

import static dev.riversandroots.util.Columns.column;

import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.restoration.RestorationManager;
import dev.riversandroots.restoration.RestorationTier;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.LockableContainerBlockEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventories;
import net.minecraft.inventory.SidedInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.packet.s2c.play.BlockEntityUpdateS2CPacket;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** A fresh survey licenses real loaded-time fishing; each caught fish enters its actual working hull. */
public final class SustainableFisheryBlockEntity extends LockableContainerBlockEntity implements SidedInventory {
    private static final int[] SLOTS = IntStream.range(0, 27).toArray();
    private static final ItemStack ORDINARY_COD = new ItemStack(Items.COD),
            ORDINARY_SALMON = new ItemStack(Items.SALMON);
    private DefaultedList<ItemStack> inventory = DefaultedList.ofSize(27, ItemStack.EMPTY);
    private final FisheryFleet fleet = new FisheryFleet();
    private boolean awaitingCollection;
    private boolean legacyFishingLedger;

    @Nullable
    private BlockPos tablePos;

    @Nullable
    private FisheryManager.BindingSearch bindingSearch;

    @Nullable
    private FisheryManager.Evidence evidence;

    private List<BlockPos> route = List.of();
    private List<FisheryTrip> trips = List.of();

    @Nullable
    private FisheryManager.RouteSearch routeSearch;

    private int tripDuration = FisheryPolicy.TRIP_TICKS, routeCheckBoat, routeCheckPoint;
    private int docks;
    private boolean landing, scanner, storage;
    private List<FisheryFishingPatches.Patch> patches = List.of();
    private int patchCount, tripPatchPermille = 1000;
    private long nextFishAttraction;
    private int quality, zoneScale, zoneRange = 50, tripTicks;
    private boolean active, codTrip;
    private long fractionalCatch, tripUnits, tripBaseUnits, currentUnits;
    private long nextService, nextBindSearch, nextRaidAt, lastSyncAt, displaySyncTime;
    private String status = "Place beside a surveyed river and within 16 blocks of its River Survey Table.";

    public SustainableFisheryBlockEntity(BlockPos pos, BlockState state) {
        super(FisheryContent.BLOCK_ENTITY, pos, state);
    }
    /** Kept for old integrations; all building IDs now represent the same un-tiered core. */
    public int tier() {
        return 1;
    }

    public int quality() {
        return quality;
    }

    public int zoneScale() {
        return zoneScale;
    }

    public int zoneRange() {
        return zoneRange;
    }

    public boolean active() {
        return active;
    }

    public int tripTicks() {
        return tripTicks;
    }

    public int tripDuration() {
        return tripDuration;
    }

    public int dockCount() {
        return docks;
    }

    public boolean hasLanding() {
        return landing;
    }

    public int patchCount() {
        return patchCount;
    }

    public List<FisheryFishingPatches.Patch> fishingPatches() {
        if (!scanner || trips.isEmpty()) return List.of();
        if (world instanceof ServerWorld server) {
            var table = tablePos == null ? null : FisheryManager.loadedTable(server, tablePos);
            // A range change or reassessment can happen before the station's
            // next service. Never relabel old scanner evidence as that new scope.
            if (table == null
                    || evidence == null
                    || !evidence.belongsTo(table)
                    || !evidence.currentAt(server.getTime())) return List.of();
        }
        return List.copyOf(patches);
    }

    public int catchBonusPermille() {
        return scanner ? tripPatchPermille : 1000;
    }

    public boolean hasScanner() {
        return scanner;
    }

    public boolean hasStorageUpgrade() {
        return storage;
    }

    public int boatCount() {
        return landing ? Math.clamp(1 + docks, 1, 5) : 0;
    }

    public List<FisheryTrip> boatTrips() {
        return trips;
    }

    public UUID fleetId() {
        return fleet.id();
    }

    public boolean ownsSkiff(UUID entityId) {
        return fleet.ownsSkiff(entityId);
    }

    public boolean ownsDockhand(UUID entityId) {
        return fleet.ownsDockhand(entityId);
    }

    public List<FisherySkiffEntity> loadedSkiffs() {
        return world instanceof ServerWorld server ? fleet.loadedBoats(server) : List.of();
    }

    @Nullable
    public FisheryDockhandEntity dockhand() {
        return world instanceof ServerWorld server ? fleet.worker(server) : null;
    }

    public List<BlockPos> assignedBerths(ServerWorld server) {
        return fleet.assignedBerths(FisheryUpgrades.berthPositions(server, pos, getCachedState()));
    }

    public boolean installCrew(PlayerEntity player, Hand hand) {
        if (!(world instanceof ServerWorld server)
                || !player.canModifyAt(world, pos)
                || !player.getStackInHand(hand).isOf(FisheryContent.CREW_ITEM)) return false;
        if (!fleet.installWorker(server, this, player.getStackInHand(hand))) {
            player.sendMessage(
                    Text.literal(
                            "This fishery already has its dockhand, or its saved dockhand is temporarily unloaded."),
                    true);
            return false;
        }
        player.getStackInHand(hand).decrementUnlessCreative(1, player);
        adoptNearbyCraft(server);
        nextService = 0;
        sync();
        player.sendMessage(
                Text.literal("Dockhand ready. Place a skiff in the water in front of a dock and give it a Cogling."),
                true);
        return true;
    }
    /** Shared physical commissioning for item use and deterministic server fixtures. Caller consumes the worker item. */
    boolean installWorker(ItemStack worker) {
        if (!(world instanceof ServerWorld server) || !fleet.installWorker(server, this, worker)) return false;
        nextService = 0;
        sync();
        return true;
    }
    /** Commission supplied hulls without starting a survey or voyage in the same interaction. */
    void adoptNearbyCraft(ServerWorld server) {
        fleet.reconcile(server, this, FisheryUpgrades.berthPositions(server, pos, getCachedState()));
    }

    long tripCatchUnits() {
        return tripUnits;
    }

    boolean hasLegacyFishingLedger() {
        return legacyFishingLedger;
    }

    public boolean awaitingCollection() {
        return awaitingCollection;
    }

    public int pendingCatch() {
        return active || tripTicks > 0
                ? FisheryPolicy.earnedFish(fractionalCatch, fleet.unsettledUnits(trips, tripUnits))
                : 0;
    }

    public boolean isCodTrip() {
        return codTrip;
    }

    public List<BlockPos> waterRoute() {
        return route;
    }

    public String status() {
        return status;
    }

    @Nullable
    public BlockPos boundTable() {
        return tablePos;
    }

    @Nullable
    public BlockPos launch() {
        return route.isEmpty() ? null : route.getFirst();
    }

    public float interpolatedTripTicks(float partialTick) {
        if (!active || world == null) return tripTicks;
        long extra = world.isClient ? Math.clamp(world.getTime() - displaySyncTime, 0, 24) : 0;
        return Math.min(tripDuration, tripTicks + extra + Math.clamp(partialTick, 0, 1));
    }

    public static void tick(World world, BlockPos pos, BlockState state, SustainableFisheryBlockEntity station) {
        if (!(world instanceof ServerWorld server)) return;
        if (!FisheryManager.touch(server, station)) {
            station.pause("Too many loaded fisheries in this dimension; remove an unused station.", false);
            return;
        }
        station.advance(server);
        station.fleet.tick(server, station);
        station.finishReturnedFleet();
    }

    public void requestRebind() {
        tablePos = null;
        evidence = null;
        bindingSearch = new FisheryManager.BindingSearch(pos);
        clearRoutes();
        nextService = 0;
        nextBindSearch = 0;
        pause("Finding a nearby River Survey Table…", true);
        if (world instanceof ServerWorld server) FisheryManager.changedBinding(server);
        markDirty();
    }

    void service(ServerWorld server, FisheryManager.RuntimeState runtime) {
        long now = server.getTime();
        if (now < nextService && nextService - now < 200) return;
        nextService = now + 20;
        var layout = FisheryUpgrades.inspect(server, pos, getCachedState());
        if (landing != layout.landing()
                || docks != layout.docks()
                || scanner != layout.scanner()
                || storage != layout.storage()) {
            int previousFleet = boatCount();
            landing = layout.landing();
            docks = layout.docks();
            scanner = layout.scanner();
            storage = layout.storage();
            if (previousFleet != boatCount()) {
                // Losing a physical dock cancels its unlanded work; already stored fish remain.
                clearRoutes();
                tripTicks = 0;
                tripUnits = 0;
                active = false;
            }
            sync();
        }
        FisheryUpgrades.transferCatch(this);
        var liveBerths = FisheryUpgrades.berthPositions(server, pos, getCachedState());
        fleet.reconcile(server, this, liveBerths);
        liveBerths = fleet.assignedBerths(liveBerths);
        if (!trips.isEmpty() && !matchesPlannedBerths(server)) {
            clearRoutes();
            tripTicks = 0;
            tripUnits = 0;
            active = false;
        }
        if (!landing) {
            pause(
                    "Place a central Fishery Landing in water, one block in front of and one block below the building.",
                    true);
            return;
        }
        if (liveBerths.isEmpty() || fleet.worker(server) == null) {
            pause(
                    "Craft a Cogling for this building, then place a crafted skiff in front of a dock and seat its own Cogling.",
                    false);
            return;
        }
        if (awaitingCollection) {
            if (!fleet.readyForTrip(server, this, liveBerths)) {
                pause("The dockhand is collecting the returned catch. Open a skiff to inspect its cargo.", false);
                return;
            }
            awaitingCollection = false;
            clearRoutes();
            tripTicks = 0;
            tripUnits = 0;
            tripBaseUnits = 0;
            sync();
        }
        if (trips.isEmpty() && !fleet.readyForTrip(server, this, liveBerths)) {
            pause(
                    "Waiting for the skiffs and dockhand to return, unload or finish repairs. Cargo remains in its real inventory.",
                    false);
            return;
        }
        RiverSurveyTableBlockEntity table = tablePos == null ? null : FisheryManager.loadedTable(server, tablePos);
        if (table == null) {
            evidence = null;
            if (now < nextBindSearch) {
                pause("No nearby River Survey Table. Sneak-use to reconnect after placing one.", false);
                return;
            }
            if (bindingSearch == null) bindingSearch = new FisheryManager.BindingSearch(pos);
            if (!bindingSearch.step(server)) {
                nextService = now + 1;
                pause("Finding a nearby River Survey Table…", false);
                return;
            }
            table = bindingSearch.result();
            bindingSearch = null;
            nextBindSearch = now + 200;
            if (table == null) {
                pause("Place a River Survey Table within 16 blocks, then survey this river.", false);
                return;
            }
            tablePos = table.getPos().toImmutable();
            FisheryManager.changedBinding(server);
            markDirty();
        }
        RestorationManager.requestSurvey(server, table, false);
        if (table.assessment() != null) quality = table.assessment().quality();
        zoneRange = table.selectedRange();
        var assessment = FisheryManager.evidence(runtime, table);
        if (assessment == null) {
            pause("Survey this connected river and complete the selected zone's measurements.", false);
            return;
        }
        if (!assessment.ready) {
            pause("Preparing the surveyed fishing reach…", false);
            return;
        }
        if (!assessment.currentAt(now)) {
            pause("The survey is incomplete or out of date. Explore and refresh the connected reach.", true);
            return;
        }
        quality = assessment.quality;
        zoneScale = assessment.measuredScale();
        if (quality < FisheryPolicy.MIN_QUALITY) {
            pause("Restore river quality to 80/100 before this fishery can work. Current: " + quality + "/100.", true);
            return;
        }
        if (zoneScale == 0) {
            pause("The selected size needs more measured connected water. Reduce the size or extend the survey.", true);
            return;
        }
        boolean sameRoute = true;
        for (FisheryTrip trip : trips)
            for (BlockPos water : trip.route())
                if (!assessment.water.containsKey(column(water))) {
                    sameRoute = false;
                    break;
                }
        if (!sameRoute) {
            clearRoutes();
            tripTicks = 0;
            tripUnits = 0;
        }
        if (tripTicks == 0 && trips.isEmpty()) {
            if (routeSearch == null || routeSearch.evidence != assessment || !routeSearch.matchesBerths(server, pos))
                routeSearch = new FisheryManager.RouteSearch(server, assessment, pos, server.random.nextLong());
            if (!routeSearch.step(server, 256)) {
                nextService = now + 1;
                pause("Charting independent skiff routes through the measured river…", false);
                return;
            }
            // Each skiff rows a road pulled taut across the open water, not the search's block-by-block staircase.
            trips = routeSearch.trips(server.random.nextLong(), liveBerths.size(), scanner).stream()
                    .map(trip -> FisheryTrip.random(
                            trip.route(),
                            trip.seed(),
                            WagonRoad.planWater(server, trip.route(), FisherySkiffEntity.FISHING_HALF + .02)))
                    .toList();
            if (trips.isEmpty()) {
                routeSearch = null;
                pause(
                        "Place the station beside open water in this table's connected reach, with room for the skiffs.",
                        true);
                return;
            }
            route = trips.getFirst().route();
            patches = scanner ? routeSearch.patches() : List.of();
            patchCount = patches.size();
            tripPatchPermille = scanner
                    ? (int) trips.stream()
                            .mapToInt(trip -> FisheryFishingPatches.bonusForDestination(
                                    patches, trip.route().getLast()))
                            .average()
                            .orElse(1000)
                    : 1000;
            tripDuration = Math.max(
                    FisheryPolicy.TRIP_TICKS,
                    trips.stream().mapToInt(FisheryTrip::returnEnd).max().orElse(580) + 20);
            routeCheckBoat = 0;
            routeCheckPoint = 0;
            FisheryManager.changedBinding(server);
        }
        evidence = assessment;
        long baseUnits = FisheryPolicy.catchUnits(
                quality, zoneScale, liveBerths.size(), FisheryManager.sharingStations(server, runtime, assessment));
        currentUnits = FisheryPolicy.withPatchBonus(baseUnits, scanner ? tripPatchPermille : 1000);
        if (tripTicks == 0) {
            codTrip = server.random.nextInt(4) == 0;
            if (spaceFor(codTrip ? Items.COD : Items.SALMON)
                    < Math.max(1, FisheryPolicy.earnedFish(fractionalCatch, currentUnits))) codTrip = !codTrip;
            tripUnits = currentUnits;
            tripBaseUnits = baseUnits;
        } else {
            tripUnits = Math.min(tripUnits, currentUnits);
            tripBaseUnits = Math.min(tripBaseUnits, baseUnits);
        }
        if (tripTicks == 0
                && spaceFor(codTrip ? Items.COD : Items.SALMON) < Math.max(1, pendingCatchForCurrentTrip())) {
            pause("Fish storage is full. Collect the catch or attach a hopper.", false);
            return;
        }
        boolean changed = !active;
        active = true;
        status = "Fishing sustainably — quality " + quality + "/100, "
                + RestorationTier.fromRange(zoneRange).displayName()
                + " reach; " + liveBerths.size() + " relaxed skiffs"
                + (scanner
                        ? "; " + patchCount + " fish patches, +" + ((tripPatchPermille - 1000) / 10)
                                + "% catch at selected patches."
                        : ".");
        if (scanner && routeSearch != null && !patches.isEmpty() && now >= nextFishAttraction) {
            nextFishAttraction = now + 100;
            FisheryFishingPatches.attract(server, patches, routeSearch.reachableSurface(), pos.asLong());
        }
        if (changed) sync();
    }

    private void advance(ServerWorld server) {
        if (!active) return;
        long now = server.getTime();
        if (!fleet.available(server, trips)) {
            pause(
                    "A skiff is unavailable. The surviving boats are returning; craft and crew a replacement for any destroyed hull.",
                    true);
            nextService = 0;
            return;
        }
        var table = tablePos == null ? null : FisheryManager.loadedTable(server, tablePos);
        // Reloads, table changes, a newly poor survey, or stale observations never award an old licence.
        if (evidence == null
                || table != evidence.table
                || table.section() != evidence.section
                || table.selectedRange() != evidence.range
                || table.assessment() == null
                || table.assessment().quality() < FisheryPolicy.MIN_QUALITY
                || !evidence.currentAt(now)) {
            pause(
                    "Waiting for a fresh eligible river survey…",
                    table != null
                            && table.assessment() != null
                            && table.assessment().quality() < FisheryPolicy.MIN_QUALITY);
            nextService = 0;
            return;
        }
        // Spread obstruction checks over ticks; a long trip never scans every path on one tick.
        if (!validateRouteSlice(server, 16)) {
            pause("A skiff route is blocked or unloaded. Waiting for open loaded water.", true);
            clearRoutes();
            nextService = 0;
            return;
        }
        tripTicks = Math.min(tripDuration, tripTicks + 1);
        if (now - lastSyncAt >= 20 || now < lastSyncAt) sync();
    }
    /** Incremental earned work is committed during the fishing pose, never on reaching the dock. */
    boolean harvestShare(FisherySkiffEntity skiff, long seed, long cumulativeUnits, long dueUnits) {
        return commitFishingShare(skiff, seed, cumulativeUnits, dueUnits, false);
    }

    boolean migrateLegacyFishingShare(FisherySkiffEntity skiff, long seed, long cumulativeUnits, long dueUnits) {
        return commitFishingShare(skiff, seed, cumulativeUnits, dueUnits, true);
    }

    private boolean commitFishingShare(
            FisherySkiffEntity skiff, long seed, long cumulativeUnits, long dueUnits, boolean legacy) {
        if (!(world instanceof ServerWorld server)
                || !active
                || !skiff.hasCrew()
                || (!skiff.fishing() && !(legacy && legacyFishingLedger))
                || !ownsSkiff(skiff.getUuid())
                || dueUnits <= 0
                || cumulativeUnits < dueUnits) return false;
        if (skiff.harvestedUnits(seed) >= cumulativeUnits) return true;
        Item fish = codTrip ? Items.COD : Items.SALMON;
        int amount = FisheryPolicy.earnedFish(fractionalCatch, dueUnits);
        if (FisheryFleet.capacity(skiff, fish) < amount) {
            status = "A fishing skiff's cargo is full. Its fishing pauses until there is room.";
            return false;
        }
        if (amount > 0) {
            var liveLayout = FisheryUpgrades.inspect(server, pos, getCachedState());
            if (!liveLayout.landing() || !matchesPlannedBerths(server)) {
                pause("Dock layout changed. Preparing the supplied fleet.", true);
                nextService = 0;
                return false;
            }
            if (!skiff.insertCargo(new ItemStack(fish, amount)).isEmpty())
                throw new IllegalStateException("Skiff capacity changed during a server-tick catch grant");
            skiff.showCaughtFish();
        }
        fractionalCatch = FisheryPolicy.remainingUnits(fractionalCatch, dueUnits);
        skiff.recordHarvest(seed, cumulativeUnits);
        markDirty();
        return true;
    }

    private void finishReturnedFleet() {
        if (!active || tripTicks < tripDuration || !fleet.allReturnedAndSettled(trips)) return;
        tripUnits = 0;
        tripBaseUnits = 0;
        legacyFishingLedger = false;
        active = false;
        nextService = 0;
        awaitingCollection = true;
        sync();
    }

    private void clearRoutes() {
        fleet.cancel(trips, tripTicks, world instanceof ServerWorld server ? server : null);
        trips = List.of();
        route = List.of();
        routeSearch = null;
        legacyFishingLedger = false;
        patches = List.of();
        patchCount = 0;
        tripPatchPermille = 1000;
        routeCheckBoat = 0;
        routeCheckPoint = 0;
        tripDuration = FisheryPolicy.TRIP_TICKS;
    }

    private boolean matchesPlannedBerths(ServerWorld server) {
        var berths = assignedBerths(server);
        if (berths.size() != trips.size()) return false;
        Direction front = getCachedState().get(SustainableFisheryBlock.FACING);
        for (int i = 0; i < trips.size(); i++)
            if (trips.get(i).route().isEmpty()
                    || !trips.get(i).route().getFirst().equals(berths.get(i).offset(front))) return false;
        return true;
    }

    private final Map<FisheryTrip, List<BlockPos>> checkedWater = new IdentityHashMap<>();

    /** The water a trip's skiff relies on: its route's cells, then any its road's shortcuts cross besides. */
    private List<BlockPos> checkedWater(FisheryTrip trip) {
        if (trip.road().isEmpty()) return trip.route();
        if (checkedWater.size() > 10) checkedWater.keySet().retainAll(trips);
        return checkedWater.computeIfAbsent(trip, t -> {
            List<BlockPos> cells = new ArrayList<>(t.route());
            cells.addAll(WagonRoad.shortcutCells(t.route(), t.road(), FisherySkiffEntity.FISHING_HALF));
            return List.copyOf(cells);
        });
    }

    private boolean validateRouteSlice(ServerWorld server, int budget) {
        if (trips.isEmpty()) return false;
        for (int n = 0; n < budget; n++) {
            if (routeCheckBoat >= trips.size()) {
                routeCheckBoat = 0;
                routeCheckPoint = 0;
            }
            List<BlockPos> path = checkedWater(trips.get(routeCheckBoat));
            if (path.isEmpty()) return false;
            if (routeCheckPoint >= path.size()) {
                routeCheckPoint = 0;
                routeCheckBoat++;
                n--;
                continue;
            }
            if (!FisheryManager.navigableSurface(server, path.get(routeCheckPoint++))) return false;
        }
        return true;
    }

    private int pendingCatchForCurrentTrip() {
        return FisheryPolicy.earnedFish(fractionalCatch, tripUnits);
    }

    private void pause(String reason, boolean resetTrip) {
        boolean changed = active || !status.equals(reason) || resetTrip && tripTicks != 0;
        active = false;
        status = reason;
        if (resetTrip) {
            clearRoutes();
            tripTicks = 0;
            tripUnits = 0;
            tripBaseUnits = 0;
            awaitingCollection = false;
        }
        if (changed) sync();
    }

    private void sync() {
        markDirty();
        if (world != null) {
            lastSyncAt = world.getTime();
            world.updateListeners(pos, getCachedState(), getCachedState(), Block.NOTIFY_LISTENERS);
        }
    }

    private int spaceFor(Item item) {
        int count = 0;
        for (ItemStack stack : inventory) {
            if (stack.isEmpty()) count += item.getMaxCount();
            else if (ordinaryFish(stack, item)) count += Math.max(0, stack.getMaxCount() - stack.getCount());
        }
        return count;
    }
    /** The worker calls this only at the receiving threshold; exact item components and leftovers survive. */
    public ItemStack acceptDockhandCatch(ItemStack offered) {
        if (!(world instanceof ServerWorld) || !isFish(offered)) return offered.copy();
        ItemStack remaining = offered.copy();
        for (int slot = 0; slot < inventory.size() && !remaining.isEmpty(); slot++) {
            ItemStack stack = inventory.get(slot);
            if (!stack.isEmpty() && ItemStack.areItemsAndComponentsEqual(stack, remaining)) {
                int amount = Math.min(remaining.getCount(), Math.max(0, stack.getMaxCount() - stack.getCount()));
                stack.increment(amount);
                remaining.decrement(amount);
            }
        }
        for (int slot = 0; slot < inventory.size() && !remaining.isEmpty(); slot++)
            if (inventory.get(slot).isEmpty()) {
                int amount = Math.min(remaining.getCount(), remaining.getMaxCount());
                inventory.set(slot, remaining.copyWithCount(amount));
                remaining.decrement(amount);
            }
        if (remaining.getCount() != offered.getCount()) {
            sync();
            FisheryUpgrades.transferCatch(this);
        }
        return remaining;
    }

    public int storedFish() {
        int count = 0;
        for (ItemStack stack : inventory) if (isFish(stack)) count += stack.getCount();
        return count;
    }

    public boolean canBeRaided(long now) {
        return !scanner && now >= nextRaidAt && storedFish() > 0;
    }
    /** Called at the real beak strike. No distant, invisible, through-wall theft is permitted. */
    public boolean stealOne(HeronEntity bird) {
        if (!(world instanceof ServerWorld server)
                || bird.getWorld() != world
                || !bird.isAlive()
                || bird.isBaby()
                || !world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)
                || bird.isHoldingFish()
                || bird.isFlying()
                || bird.getFishingPhase() != HeronEntity.STRIKING
                || bird.squaredDistanceTo(pos.toCenterPos()) > 9
                || !canBeRaided(server.getTime())) return false;
        for (int x = Math.min(bird.getBlockX(), pos.getX()) >> 4;
                x <= (Math.max(bird.getBlockX(), pos.getX()) >> 4);
                x++)
            for (int z = Math.min(bird.getBlockZ(), pos.getZ()) >> 4;
                    z <= (Math.max(bird.getBlockZ(), pos.getZ()) >> 4);
                    z++) if (server.getChunkManager().getWorldChunk(x, z) == null) return false;
        Vec3d target = Vec3d.ofCenter(pos).add(0, .25, 0);
        var hit = world.raycast(new RaycastContext(
                bird.getEyePos(), target, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, bird));
        if (hit.getType() != HitResult.Type.MISS && !hit.getBlockPos().equals(pos)) return false;
        for (int slot = 0; slot < inventory.size(); slot++)
            if (isFish(inventory.get(slot))) {
                inventory.get(slot).decrement(1);
                nextRaidAt = server.getTime() + 1200;
                sync();
                return true;
            }
        return false;
    }

    public static boolean isFish(ItemStack stack) {
        return stack.isOf(Items.COD) || stack.isOf(Items.SALMON);
    }

    private static boolean ordinaryFish(ItemStack stack, Item item) {
        return ItemStack.areItemsAndComponentsEqual(stack, item == Items.COD ? ORDINARY_COD : ORDINARY_SALMON);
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
    protected Text getContainerName() {
        return Text.literal("Fishery · " + boatCount() + " berths · " + quality + "/100 · "
                + RestorationTier.fromRange(zoneRange).displayName());
    }

    @Override
    protected ScreenHandler createScreenHandler(int syncId, PlayerInventory inventory) {
        return GenericContainerScreenHandler.createGeneric9x3(syncId, inventory, this);
    }

    @Override
    public int[] getAvailableSlots(Direction side) {
        return SLOTS;
    }

    @Override
    public boolean canInsert(int slot, ItemStack stack, @Nullable Direction dir) {
        return false;
    }

    @Override
    public boolean canExtract(int slot, ItemStack stack, Direction dir) {
        return isFish(stack);
    }

    @Override
    public boolean isValid(int slot, ItemStack stack) {
        return isFish(stack);
    }

    private void writeVisualNbt(NbtCompound nbt) {
        nbt.putInt("FisherySchema", 5);
        nbt.putBoolean("AwaitingCollection", awaitingCollection);
        nbt.putBoolean("LegacyFishingLedger", legacyFishingLedger);
        nbt.putInt("Quality", quality);
        nbt.putInt("ZoneScale", zoneScale);
        nbt.putInt("ZoneRange", zoneRange);
        nbt.putBoolean("Active", active);
        nbt.putInt("TripTicks", tripTicks);
        nbt.putBoolean("CodTrip", codTrip);
        nbt.putLong("FractionalCatch", fractionalCatch);
        nbt.putLong("TripUnits", tripUnits);
        nbt.putLong("TripBaseUnits", tripBaseUnits);
        nbt.putString("Status", status);
        nbt.putInt("TripDuration", tripDuration);
        nbt.putInt("DockCount", docks);
        nbt.putBoolean("Landing", landing);
        nbt.putInt("PatchCount", patchCount);
        nbt.putInt("PatchBonus", tripPatchPermille);
        nbt.putBoolean("ScannerRoof", scanner);
        nbt.putBoolean("CatchStore", storage);
        NbtList plans = new NbtList();
        for (FisheryTrip trip : trips) {
            NbtCompound plan = new NbtCompound();
            plan.putLongArray(
                    "Route", trip.route().stream().mapToLong(BlockPos::asLong).toArray());
            plan.putLong("Seed", trip.seed());
            plan.putInt("Departure", trip.departure());
            plan.putInt("Outward", trip.outwardTicks());
            plan.putInt("PauseAt", trip.pauseAfterTicks());
            plan.putInt("Pause", trip.pauseTicks());
            plan.putInt("Fishing", trip.fishingTicks());
            plan.putInt("Return", trip.returnTicks());
            trip.writeRoad(plan);
            plans.add(plan);
        }
        nbt.put("SkiffTrips", plans);
    }

    @Override
    protected void writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.writeNbt(nbt, lookup);
        Inventories.writeNbt(nbt, inventory, lookup);
        writeVisualNbt(nbt);
        fleet.write(nbt);
        nbt.putLong("NextRaidAt", nextRaidAt);
        if (tablePos != null) nbt.putLong("SurveyTable", tablePos.asLong());
    }

    @Override
    protected void readNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        super.readNbt(nbt, lookup);
        if (nbt.contains("Items", NbtElement.LIST_TYPE)) {
            inventory = DefaultedList.ofSize(27, ItemStack.EMPTY);
            Inventories.readNbt(nbt, inventory, lookup);
        }
        quality = Math.clamp(nbt.getInt("Quality"), 0, 100);
        zoneScale = Math.clamp(nbt.getInt("ZoneScale"), 0, 4);
        zoneRange = RestorationTier.fromRange(nbt.getInt("ZoneRange")).range();
        tripDuration = Math.clamp(nbt.getInt("TripDuration"), FisheryPolicy.TRIP_TICKS, FisheryTrip.MAX_DURATION);
        awaitingCollection = nbt.getBoolean("AwaitingCollection");
        tripTicks = Math.clamp(nbt.getInt("TripTicks"), 0, tripDuration);
        active = nbt.getBoolean("Active");
        docks = Math.clamp(nbt.getInt("DockCount"), 0, 4);
        scanner = nbt.getBoolean("ScannerRoof");
        storage = nbt.getBoolean("CatchStore");
        landing = nbt.getBoolean("Landing");
        patchCount = Math.clamp(nbt.getInt("PatchCount"), 0, 6);
        tripPatchPermille = Math.clamp(nbt.getInt("PatchBonus"), 1000, 1500);
        patches = List.of();
        nextFishAttraction = 0;
        codTrip = nbt.getBoolean("CodTrip");
        fractionalCatch = Math.clamp(nbt.getLong("FractionalCatch"), 0, FisheryPolicy.UNIT - 1);
        tripUnits = Math.clamp(nbt.getLong("TripUnits"), 0, FisheryPolicy.MAX_TRIP_UNITS);
        currentUnits = 0;
        tripBaseUnits = Math.clamp(nbt.getLong("TripBaseUnits"), 0, 20 * FisheryPolicy.UNIT);
        List<FisheryTrip> readTrips = new ArrayList<>();
        NbtList plans = nbt.getList("SkiffTrips", NbtElement.COMPOUND_TYPE);
        for (int i = 0; i < Math.min(5, plans.size()); i++) {
            NbtCompound plan = plans.getCompound(i);
            List<BlockPos> path = readRoute(plan.getLongArray("Route"));
            if (path.size() < 4) {
                readTrips.clear();
                break;
            }
            FisheryTrip trip = new FisheryTrip(
                    path,
                    plan.getLong("Seed"),
                    plan.getInt("Departure"),
                    plan.getInt("Outward"),
                    plan.getInt("PauseAt"),
                    plan.getInt("Pause"),
                    plan.getInt("Fishing"),
                    plan.getInt("Return"),
                    FisheryTrip.readRoad(plan));
            if (trip.returnEnd() >= tripDuration) {
                readTrips.clear();
                break;
            }
            readTrips.add(trip);
        }
        trips = nbt.getInt("FisherySchema") >= 4 ? List.copyOf(readTrips) : List.of();
        route = trips.isEmpty() ? List.of() : trips.getFirst().route();
        legacyFishingLedger =
                !trips.isEmpty() && (nbt.getInt("FisherySchema") == 4 || nbt.getBoolean("LegacyFishingLedger"));
        // Virtual fleets restart as real entities. Stored catches and completed fractional work remain intact.
        if (trips.isEmpty()) {
            active = false;
            awaitingCollection = false;
            tripTicks = 0;
            tripUnits = 0;
        }
        if (!worldIsClient()) fleet.read(nbt, pos);
        routeSearch = null;
        routeCheckBoat = 0;
        routeCheckPoint = 0;
        status = nbt.getString("Status");
        if (status.length() > 240) status = "Waiting for a fresh river survey.";
        tablePos = null;
        if (nbt.contains("SurveyTable", NbtElement.LONG_TYPE)) {
            BlockPos candidate = BlockPos.fromLong(nbt.getLong("SurveyTable"));
            if (Math.abs(candidate.getX() - pos.getX()) <= 16
                    && Math.abs(candidate.getZ() - pos.getZ()) <= 16
                    && Math.abs(candidate.getY() - pos.getY()) <= 8) tablePos = candidate;
        }
        nextRaidAt = nbt.getLong("NextRaidAt");
        evidence = null;
        bindingSearch = null;
        nextService = 0;
        nextBindSearch = 0;
        displaySyncTime = world == null ? 0 : world.getTime();
    }

    private List<BlockPos> readRoute(long[] packedRoute) {
        if (packedRoute.length < 4 || packedRoute.length > FisheryTrip.MAX_STEPS + 1) return List.of();
        List<BlockPos> result = new ArrayList<>();
        for (long packed : packedRoute) {
            BlockPos point = BlockPos.fromLong(packed);
            if (point.getSquaredDistance(pos) > 210 * 210
                    || !result.isEmpty()
                            && (Math.abs(point.getX() - result.getLast().getX())
                                                    + Math.abs(point.getZ()
                                                            - result.getLast().getZ())
                                            != 1
                                    || point.getY() != result.getLast().getY())) return List.of();
            result.add(point);
        }
        return List.copyOf(result);
    }

    @Override
    public BlockEntityUpdateS2CPacket toUpdatePacket() {
        return BlockEntityUpdateS2CPacket.create(this);
    }

    @Override
    public NbtCompound toInitialChunkDataNbt(RegistryWrapper.WrapperLookup lookup) {
        NbtCompound nbt = new NbtCompound();
        writeVisualNbt(nbt);
        return nbt;
    }

    @Override
    public void removeFromCopiedStackNbt(NbtCompound nbt) {
        super.removeFromCopiedStackNbt(nbt);
        for (String key : new String[] {
            "Items",
            "Quality",
            "ZoneScale",
            "ZoneRange",
            "Active",
            "TripTicks",
            "CodTrip",
            "FractionalCatch",
            "TripUnits",
            "TripBaseUnits",
            "WaterRoute",
            "Status",
            "FisherySchema",
            "NextRaidAt",
            "SurveyTable",
            "TripDuration",
            "DockCount",
            "ScannerRoof",
            "CatchStore",
            "SkiffTrips",
            "Landing",
            "PatchCount",
            "PatchBonus",
            "AwaitingCollection",
            "FleetId",
            "DockhandId",
            "FleetMembers",
            "LegacyFishingLedger"
        }) nbt.remove(key);
    }

    private boolean worldIsClient() {
        return world != null && world.isClient;
    }
}
