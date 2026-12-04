package dev.riversandroots.fishery;

import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiWorkBudget;
import dev.riversandroots.riverkeeper.RiverkeeperPennants;
import dev.riversandroots.sound.RiverSounds;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventories;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.NamedScreenHandlerFactory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * A persistent, damageable crewed hull: a fishing boat, a Transport Skiff, or a Cargo Wagon that rolls the same
 * delivery routes overland. Its cargo is real inventory, never a render-only reward.
 */
public final class FisherySkiffEntity extends PathAwareEntity implements Inventory, NamedScreenHandlerFactory {
    public static final int CARGO_SLOTS = 9;
    static final EntityDimensions TRANSPORT_DIMENSIONS =
            EntityDimensions.fixed(.90F, .66F).withEyeHeight(.45F);
    private static final Direction[] CARDINALS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    private static final TrackedData<Float> WHEEL =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Float> ROD =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Float> CATCH_LIFT =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Integer> CATCH_PULSE =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Boolean> FISHING =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> HAS_CREW =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> DELIVERY =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> TRANSPORT =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> DOCKED =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<ItemStack> VISIBLE_FISH =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.ITEM_STACK);
    private static final TrackedData<ItemStack> SECOND_VISIBLE_FISH =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.ITEM_STACK);
    private static final TrackedData<ItemStack> PENNANT =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.ITEM_STACK);
    private static final TrackedData<Integer> COLLISION_AGE =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> COLLISION_VARIANT =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> COLLISION_SIDE =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Boolean> MOORED =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<BlockPos> MOORING_BERTH =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.BLOCK_POS);
    private static final TrackedData<Integer> MOORING_FACING =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> MOORING_SIDE =
            DataTracker.registerData(FisherySkiffEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final FisherySocialState.Keys SOCIAL = FisherySocialState.register(FisherySkiffEntity.class);
    private final FisherySocialState social = new FisherySocialState(this, SOCIAL);
    private static final FisheryCrewIdentity.Keys CREW = FisheryCrewIdentity.register(FisherySkiffEntity.class);
    private final FisheryCrewIdentity crew = new FisheryCrewIdentity(this, CREW);
    private final FisherySkiffAudio animationAudio = new FisherySkiffAudio(this);
    private @Nullable UUID lastHandoverReceipt;
    private @Nullable UUID lastReceivedCargoReceipt;
    private ItemStack lastReceivedCargoSample = ItemStack.EMPTY;
    private int lastReceivedCargoCount;
    private boolean transferringHandover;
    private final DefaultedList<ItemStack> cargo =
            DefaultedList.ofSize(TransportSkiffModules.MAX_CARGO_SLOTS, ItemStack.EMPTY);

    @Nullable
    private DeliveryCargoLedger cargoOrigins;

    private final DefaultedList<ItemStack> modules = DefaultedList.ofSize(2, ItemStack.EMPTY);
    private final Inventory moduleInventory = new Inventory() {
        @Override
        public int size() {
            return 2;
        }

        @Override
        public boolean isEmpty() {
            return modules.stream().allMatch(ItemStack::isEmpty);
        }

        @Override
        public ItemStack getStack(int index) {
            return modules.get(index);
        }

        @Override
        public int getMaxCountPerStack() {
            return 1;
        }

        @Override
        public boolean isValid(int index, ItemStack stack) {
            return canSetTransportModule(index, stack);
        }

        @Override
        public ItemStack removeStack(int index, int amount) {
            if (amount <= 0 || !canSetTransportModule(index, ItemStack.EMPTY)) return ItemStack.EMPTY;
            ItemStack taken = Inventories.splitStack(modules, index, amount);
            markDirty();
            return taken;
        }

        @Override
        public ItemStack removeStack(int index) {
            if (!canSetTransportModule(index, ItemStack.EMPTY)) return ItemStack.EMPTY;
            ItemStack taken = Inventories.removeStack(modules, index);
            markDirty();
            return taken;
        }

        @Override
        public void setStack(int index, ItemStack stack) {
            setTransportModule(index, stack);
        }

        @Override
        public void clear() {
            for (int i = 0; i < 2; i++) removeStack(i);
        }

        @Override
        public void markDirty() {
            FisherySkiffEntity.this.markDirty();
        }

        @Override
        public boolean canPlayerUse(PlayerEntity player) {
            return FisherySkiffEntity.this.canPlayerUse(player);
        }
    };
    private @Nullable BlockPos owner;
    private @Nullable BlockPos berth;
    private @Nullable UUID fleet;
    private int slot;
    private boolean claimedCatch;
    private long lastClaimedSeed;
    private long harvestSeed, harvestUnits;
    private boolean hasHarvestReceipt;
    private float previousWheel, previousRod = 18, previousCatchLift;
    private int previousCatchPulse;
    private int missingOwnerTicks, emptyReleasedTicks;
    private int previousCollisionAge = 100, collisionCooldown;
    private Vec3d routeOffset = Vec3d.ZERO, bumpVelocity = Vec3d.ZERO, lastTravelDirection = Vec3d.ZERO;
    private List<Vec3d> clearancePath = List.of();
    private int clearanceIndex, clearanceRetry;
    private static final double MAX_CLEARANCE_OFFSET = 4;
    private static final int MAX_CLEARANCE_NODES = 192;
    private @Nullable Vec3d audioPosition;
    private final PathWear.Tracker wear = new PathWear.Tracker();
    private int paddleSoundDelay = -1, hullSoundDelay = -1;
    private boolean recoveringBerth;

    public FisherySkiffEntity(EntityType<? extends PathAwareEntity> type, World world) {
        super(type, world);
        setNoGravity(true);
        setPersistent();
        setAiDisabled(true);
        setCanPickUpLoot(false);
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 20)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 1);
    }

    @Override
    protected void initGoals() {}

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(WHEEL, 0F);
        builder.add(ROD, 18F);
        builder.add(CATCH_LIFT, 0F);
        builder.add(CATCH_PULSE, 0);
        builder.add(HAS_CREW, true);
        builder.add(DELIVERY, false);
        builder.add(TRANSPORT, false);
        builder.add(FISHING, false);
        builder.add(DOCKED, true);
        builder.add(VISIBLE_FISH, ItemStack.EMPTY);
        builder.add(SECOND_VISIBLE_FISH, ItemStack.EMPTY);
        builder.add(PENNANT, ItemStack.EMPTY);
        builder.add(COLLISION_AGE, 100);
        builder.add(COLLISION_VARIANT, 0);
        builder.add(COLLISION_SIDE, 1);
        builder.add(MOORED, false);
        builder.add(MOORING_BERTH, BlockPos.ORIGIN);
        builder.add(MOORING_FACING, Direction.NORTH.getId());
        builder.add(MOORING_SIDE, 1);
        SOCIAL.initialize(builder);
        CREW.initialize(builder);
    }

    /** Binding is a generation identity, so replacing a fishery never adopts an old skiff by accident. */
    public void configure(BlockPos owner, BlockPos berth, UUID fleet, int slot) {
        dataTracker.set(DELIVERY, false);
        this.owner = owner.toImmutable();
        this.berth = berth.toImmutable();
        this.fleet = fleet;
        this.slot = Math.clamp(slot, 0, 4);
        missingOwnerTicks = 0;
        emptyReleasedTicks = 0;
        setPersistent();
        dataTracker.set(MOORING_BERTH, this.berth);
        dataTracker.set(MOORING_SIDE, (slot & 1) == 0 ? -1 : 1);
        if (FisheryUpgrades.loaded(getWorld(), owner)
                && getWorld().getBlockState(owner).getBlock() instanceof SustainableFisheryBlock)
            dataTracker.set(
                    MOORING_FACING,
                    getWorld()
                            .getBlockState(owner)
                            .get(SustainableFisheryBlock.FACING)
                            .getId());
    }
    /** Only crafted item placement creates an empty seat; missing old save fields retain their operator. */
    public void prepareUncrewed() {
        if (getWorld().isClient) return;
        releaseFromFishery();
        dataTracker.set(HAS_CREW, false);
        dataTracker.set(CATCH_PULSE, 0);
        social.interrupt();
    }

    public boolean hasCrew() {
        return dataTracker.get(HAS_CREW);
    }

    public boolean isDeliverySkiff() {
        return dataTracker.get(DELIVERY);
    }

    /** A cargo hull with module sockets and a large hold: a Transport Skiff or a Cargo Wagon. */
    public boolean isTransportSkiff() {
        return getType() == FisheryEntities.TRANSPORT_SKIFF
                || isWagon()
                || dataTracker != null && Boolean.TRUE.equals(dataTracker.get(TRANSPORT));
    }

    /** A Cargo Wagon: the same crewed cargo hull and rules, rolling over drivable ground instead of floating. */
    public boolean isWagon() {
        return getType() == FisheryEntities.CARGO_WAGON;
    }

    /** The word players see for this kind of hull. */
    public String hullNoun() {
        return isWagon() ? "wagon" : "skiff";
    }

    @Override
    protected EntityDimensions getBaseDimensions(EntityPose pose) {
        return isTransportSkiff() && !isWagon() ? TRANSPORT_DIMENSIONS : super.getBaseDimensions(pose);
    }

    @Override
    public void onTrackedDataSet(TrackedData<?> data) {
        super.onTrackedDataSet(data);
        if (TRANSPORT.equals(data)) calculateDimensions();
    }

    @Override
    public boolean recalculateDimensions(EntityDimensions previous) {
        // A saved delivery hull grows in place. Vanilla's growth escape search can move a
        // mob or query outside the loaded route; normal boat clearance handles obstructions.
        return !isTransportSkiff() && super.recalculateDimensions(previous);
    }

    public int speedTier() {
        return isTransportSkiff() ? TransportSkiffModules.tier(modules.get(0), TransportSkiffModules.Kind.SPEED) : 0;
    }

    public int capacityTier() {
        return isTransportSkiff() ? TransportSkiffModules.tier(modules.get(1), TransportSkiffModules.Kind.CAPACITY) : 0;
    }

    public int availableCargoSlots() {
        return isTransportSkiff() ? TransportSkiffModules.cargoSlots(capacityTier()) : CARGO_SLOTS;
    }

    public float transportSpeedMultiplier() {
        return isTransportSkiff() ? TransportSkiffModules.speedMultiplier(speedTier()) : 1;
    }

    public int deliveryParcelLimit() {
        return isTransportSkiff() ? TransportSkiffModules.parcelLimit(capacityTier()) : 16;
    }

    public Inventory moduleInventory() {
        return moduleInventory;
    }

    public boolean canSetTransportModule(int socket, ItemStack stack) {
        if (!isTransportSkiff() || socket < 0 || socket > 1) return false;
        var kind = socket == 0 ? TransportSkiffModules.Kind.SPEED : TransportSkiffModules.Kind.CAPACITY;
        if (!stack.isEmpty() && (stack.getCount() != 1 || TransportSkiffModules.tier(stack, kind) == 0)) return false;
        if (socket == 0) return true;
        int capacity = TransportSkiffModules.cargoSlots(TransportSkiffModules.tier(stack, kind));
        if (capacity >= availableCargoSlots()) return true;
        for (int i = capacity; i < cargo.size(); i++) if (!cargo.get(i).isEmpty()) return false;
        return true;
    }

    public boolean setTransportModule(int socket, ItemStack stack) {
        if (!canSetTransportModule(socket, stack)) return false;
        modules.set(socket, stack.copy());
        markDirty();
        return true;
    }

    private List<ItemStack> removeTransportModules() {
        ArrayList<ItemStack> result = new ArrayList<>();
        for (int i = 0; i < modules.size(); i++) {
            ItemStack stack = Inventories.removeStack(modules, i);
            if (!stack.isEmpty()) result.add(stack);
        }
        return result;
    }

    public boolean installCrew(ItemStack worker) {
        if (getWorld().isClient || !isAlive() || hasCrew() || !worker.isOf(FisheryContent.CREW_ITEM)) return false;
        crew.read(RiverCrewItem.identity(worker));
        if (worker.contains(DataComponentTypes.CUSTOM_NAME)) setCustomName(worker.get(DataComponentTypes.CUSTOM_NAME));
        dataTracker.set(HAS_CREW, true);
        social.audio().play(FisheryCrewAudio.Cue.GREETING, .3F, false);
        return true;
    }

    public void bindDelivery(BlockPos home, BlockPos visitedBerth, UUID generation) {
        Direction facing = getHorizontalFacing();
        if (getWorld().isChunkLoaded(home)
                && getWorld().getBlockEntity(home) instanceof RiverDeliveryLandingBlockEntity source
                && source.deliveryBerthFacing(getUuid(), visitedBerth) != null)
            facing = source.deliveryBerthFacing(getUuid(), visitedBerth);
        else if (getWorld().isChunkLoaded(visitedBerth)
                && getWorld().getBlockEntity(visitedBerth) instanceof RiverDeliveryLandingBlockEntity landing)
            facing = landing.launchFacing();
        bindDelivery(home, visitedBerth, generation, facing);
    }

    public void bindDelivery(BlockPos home, BlockPos visitedBerth, UUID generation, Direction facing) {
        configure(home, visitedBerth, generation, 0);
        dataTracker.set(DELIVERY, true);
        dataTracker.set(TRANSPORT, true);
        dataTracker.set(MOORING_FACING, facing.getId());
    }

    public void configureDelivery(BlockPos home, UUID generation) {
        bindDelivery(home, home, generation);
    }

    public void setDeliveryMooring(BlockPos visitedBerth, Direction facing) {
        if (owner != null && fleet != null && isDeliverySkiff()) bindDelivery(owner, visitedBerth, fleet, facing);
    }

    public long harvestedUnits(long seed) {
        return hasHarvestReceipt && harvestSeed == seed ? harvestUnits : 0;
    }
    /** The receipt advances alongside the actual inventory credit, so a reload cannot replay a fishing pulse. */
    void recordHarvest(long seed, long cumulativeUnits) {
        if (!hasHarvestReceipt || harvestSeed != seed) harvestUnits = 0;
        hasHarvestReceipt = true;
        harvestSeed = seed;
        harvestUnits = Math.max(harvestUnits, Math.clamp(cumulativeUnits, 0, FisheryPolicy.MAX_TRIP_UNITS));
    }
    /** Presentation follows a successful inventory insertion; blocked or replayed work does not celebrate. */
    void showCaughtFish() {
        if (getWorld().isClient || !hasCrew() || !isAlive()) return;
        dataTracker.set(CATCH_PULSE, 32);
        previousCatchPulse = 32;
        RiverSounds.playSkiff(
                this,
                RiverSounds.SKIFF_REEL,
                .20F,
                .98F + FisheryCrewAudio.variation(getUuid(), age + harvestUnits, 9) * .015F);
        RiverSounds.playSkiff(this, RiverSounds.SKIFF_FLOAT, .13F, 1.16F);
        social.audio().play(FisheryCrewAudio.Cue.EFFORT, .15F, false);
    }

    public @Nullable BlockPos ownerPos() {
        return owner;
    }

    public @Nullable BlockPos berthPos() {
        return berth;
    }

    public @Nullable UUID fleetId() {
        return fleet;
    }

    public int fleetSlot() {
        return slot;
    }

    public boolean docked() {
        return dataTracker.get(DOCKED);
    }

    public boolean fishing() {
        return dataTracker.get(FISHING);
    }

    public long lastClaimedSeed() {
        return lastClaimedSeed;
    }

    public boolean hasClaimedCatch() {
        return claimedCatch;
    }
    /** A copy prevents inventory or rendering callers from mutating an attachment without a sync. */
    public ItemStack pennantStack() {
        return dataTracker.get(PENNANT).copy();
    }

    public boolean hasPennant() {
        return !dataTracker.get(PENNANT).isEmpty();
    }

    public int pennantColor() {
        return RiverkeeperPennants.color(dataTracker.get(PENNANT));
    }

    private ItemStack detachPennant() {
        ItemStack removed = dataTracker.get(PENNANT);
        dataTracker.set(PENNANT, ItemStack.EMPTY);
        return removed;
    }

    /** Decommissioned craft remain accessible until players have taken every stored item. */
    public void releaseFromFishery() {
        social.interrupt();
        recoveringBerth = false;
        owner = null;
        fleet = null;
        berth = null;
        missingOwnerTicks = 0;
        emptyReleasedTicks = 0;
        dataTracker.set(DELIVERY, false);
        dataTracker.set(FISHING, false);
        dataTracker.set(DOCKED, true);
        dataTracker.set(CATCH_LIFT, 0F);
        dataTracker.set(MOORED, false);
        setVelocity(Vec3d.ZERO);
    }

    /** The station commits one earned catch to this hull; repeated calls/reloads cannot mint it again. */
    public boolean claimCatch(long tripSeed) {
        if (!isAlive() || claimedCatch && lastClaimedSeed == tripSeed) return false;
        claimedCatch = true;
        lastClaimedSeed = tripSeed;
        return true;
    }

    /** Only a loaded server owner drives movement. Vanilla entity packets interpolate this position on clients. */
    /** Per-tick speed cap of a working delivery hull; above the planned cruise's eased peak (1.09 x 0.14). */
    static final double DELIVERY_CRUISE_STEP = .16;
    /**
     * No hull swings through a heading in one tick: where its pose changes facing at once (the stop's own facing on
     * arrival, the way home on leaving) a wagon swings round at this many degrees a tick instead.
     */
    static final float WAGON_TURN_RATE = 12;
    /** A skiff swings round under its paddles a little more slowly than a wagon on its wheels. */
    static final float SKIFF_TURN_RATE = 8;
    /** How far a skiff's hull reaches either side of its centre, as its water footprint is checked. */
    static final double FISHING_HALF = .30;

    public boolean drivePose(FisheryAnimation.Pose pose, boolean docked) {
        if (!(getWorld() instanceof ServerWorld world) || !isAlive() || !hasCrew()) return false;
        Vec3d planned = pose.position();
        if (!Double.isFinite(planned.x) || !Double.isFinite(planned.y) || !Double.isFinite(planned.z)) return false;
        // A wagon steers along the curve; the ground under it, not the curve, decides its height.
        if (isWagon()) planned = new Vec3d(planned.x, getY(), planned.z);
        if (!world.isChunkLoaded(BlockPos.ofFloored(planned))) return false;
        if (collisionActive() || social.holdsMovement()) return false;
        if (recoveringBerth) {
            if (pose.returning()) return driveBerthRecovery(world, pose, docked);
            recoveringBerth = false;
            clearancePath = List.of();
            clearanceIndex = 0;
            routeOffset = Vec3d.ZERO;
        }
        if (clearanceIndex < clearancePath.size()) {
            followClearance(world, planned);
            return false;
        }
        // After a bump each hull keeps its own small passing lane until the other hull clears.
        // It then eases back onto the approved curve instead of snapping to the fleet's clock.
        Vec3d nextOffset = routeOffset;
        if (routeOffset.horizontalLengthSquared() > .000001
                && (docked
                        || world.getEntitiesByClass(
                                        FisherySkiffEntity.class,
                                        getBoundingBox().expand(1.8, .3, 1.8),
                                        other -> other != this && other.isAlive())
                                .isEmpty())) {
            double length = routeOffset.horizontalLength();
            nextOffset = length <= .006 ? Vec3d.ZERO : routeOffset.multiply((length - .006) / length);
        }
        Vec3d target = planned.add(nextOffset);
        Vec3d delta = target.subtract(getPos());
        double length = delta.horizontalLength();
        // Normal owners provide one curve tick at a time. A restored/cancelled detour rejoins
        // at cruising speed; direct unbound entity poses retain their ordinary utility behavior.
        double cruiseStep = isDeliverySkiff() ? DELIVERY_CRUISE_STEP * transportSpeedMultiplier() : .065;
        boolean reached = owner == null || length <= cruiseStep + .0001;
        Vec3d next = reached ? target : getPos().add(delta.multiply(cruiseStep / Math.max(cruiseStep, delta.length())));
        if (owner != null && !clearWaterFootprint(world, next)) {
            // A passing lane ends at the next bank or bend. Ease back toward the approved
            // curve and let collision clearance decide whether another hull must go first.
            nextOffset = Vec3d.ZERO;
            target = planned;
            delta = target.subtract(getPos());
            length = delta.horizontalLength();
            reached = length <= cruiseStep + .0001;
            next = reached ? target : getPos().add(delta.multiply(cruiseStep / Math.max(cruiseStep, delta.length())));
            if (!clearWaterFootprint(world, next)) {
                slideAroundCorner(world, planned);
                return false;
            }
        }
        FisherySkiffEntity obstruction = firstHullOnSegment(getPos(), next);
        if (obstruction != null) {
            boolean berthRecovery = beginBerthRecovery(world, pose, obstruction);
            // A detour follows the contact; it must not silently swallow the playful reaction.
            // The persistent recovery flag then prevents another bump against the same tied hull.
            if (!docked() || !obstruction.docked()) beginBump(obstruction, delta);
            if (!collisionActive()) {
                if (berthRecovery) return driveBerthRecovery(world, pose, docked);
                slideAroundCorner(world, planned);
            }
            return false;
        }
        if (delta.horizontalLengthSquared() > .000001) lastTravelDirection = new Vec3d(delta.x, 0, delta.z).normalize();
        double rolled = next.subtract(getPos()).horizontalLength();
        setPosition(settle(world, next));
        routeOffset = nextOffset;
        float yaw = finite(pose.yaw(), getYaw());
        yaw = FisheryAnimation.turnToward(getYaw(), yaw, isWagon() ? WAGON_TURN_RATE : SKIFF_TURN_RATE);
        setYaw(yaw);
        setBodyYaw(yaw);
        setHeadYaw(yaw);
        setVelocity(Vec3d.ZERO);
        // A wagon's wheels turn with the ground actually covered; a skiff's paddles follow the voyage curve.
        dataTracker.set(
                WHEEL,
                isWagon()
                        ? MathHelper.wrapDegrees(dataTracker.get(WHEEL) - (float) (rolled * wheelDegrees()))
                        : finite(pose.wheelAngle(), 0));
        dataTracker.set(ROD, finite(pose.rodAngle(), 18));
        dataTracker.set(CATCH_LIFT, MathHelper.clamp(finite(pose.catchLift(), 0), 0, 1));
        dataTracker.set(FISHING, pose.fishing());
        dataTracker.set(DOCKED, docked && reached && routeOffset.horizontalLengthSquared() < .01);
        updateMooring();
        return reached;
    }

    /** True once the hull has swung round to face the way it was told to. */
    public boolean facing(float yaw) {
        return Math.abs(MathHelper.wrapDegrees(getYaw() - yaw)) < .5F;
    }

    /** A final curve point can fall inside a neighbour already tied to the dock row. That point is
     * unreachable, even after a harmless bump. Recover toward this hull's own validated mooring;
     * ordinary trips, open-water passing and the fleet's earned-return clock remain unchanged. */
    private boolean beginBerthRecovery(ServerWorld world, FisheryAnimation.Pose pose, FisherySkiffEntity obstacle) {
        if (!pose.returning() || pose.dockProgress() < .75F || !obstacle.dataTracker.get(MOORED)) return false;
        Vec3d home = recoveryMooring(world);
        if (home == null
                || pose.position().squaredDistanceTo(home) > 16
                || squaredDistanceTo(home) > 16
                || !clearWaterFootprint(world, home)
                || firstHullOnSegment(home, home) != null) return false;
        recoveringBerth = true;
        clearancePath = List.of();
        clearanceIndex = 0;
        clearanceRetry = 0;
        return true;
    }

    @Nullable
    private Vec3d recoveryMooring(World world) {
        if (owner == null
                || berth == null
                || !FisheryUpgrades.loaded(world, owner)
                || !FisheryUpgrades.loaded(world, berth)) return null;
        if (isDeliverySkiff()) {
            if (!(world.getBlockEntity(owner) instanceof RiverDeliveryLandingBlockEntity source)
                    || !source.ownsSkiff(getUuid())
                    || !source.generationId().equals(fleet)) return null;
            return source.deliveryMooring(getUuid(), berth);
        }
        if (!owner.equals(FisheryUpgrades.owner(world, berth, world.getBlockState(berth)))) return null;
        Direction front = Direction.byId(dataTracker.get(MOORING_FACING));
        return Vec3d.of(berth.offset(front)).add(.5, .91, .5);
    }

    private boolean driveBerthRecovery(ServerWorld world, FisheryAnimation.Pose pose, boolean dockingTime) {
        Vec3d home = recoveryMooring(world);
        if (home == null) {
            recoveringBerth = false;
            clearancePath = List.of();
            clearanceIndex = 0;
            dataTracker.set(MOORED, false);
            return false;
        }
        if (clearanceIndex < clearancePath.size()) {
            followClearance(world, home);
            return false;
        }
        Vec3d delta = home.subtract(getPos());
        double distance = delta.length();
        double step = .045 * (isDeliverySkiff() ? transportSpeedMultiplier() : 1);
        Vec3d next = distance <= step ? home : getPos().add(delta.multiply(step / distance));
        if (!clearWaterFootprint(world, next) || firstHullOnSegment(getPos(), next) != null) {
            slideAroundCorner(world, home);
            return false;
        }
        Vec3d moved = next.subtract(getPos());
        setPosition(settle(world, next));
        setVelocity(Vec3d.ZERO);
        routeOffset = new Vec3d(next.x - home.x, 0, next.z - home.z);
        if (moved.horizontalLengthSquared() > .000001) {
            lastTravelDirection = moved.normalize();
            float heading = (float) Math.toDegrees(Math.atan2(-moved.x, -moved.z));
            setYaw(MathHelper.lerpAngleDegrees(.12F, getYaw(), heading));
            dataTracker.set(WHEEL, dataTracker.get(WHEEL) - (float) (moved.horizontalLength() * wheelDegrees()));
        }
        boolean arrived = distance <= step;
        if (arrived) {
            routeOffset = Vec3d.ZERO;
            setYaw(MathHelper.lerpAngleDegrees(.12F, getYaw(), pose.yaw()));
        }
        setBodyYaw(getYaw());
        setHeadYaw(getYaw());
        dataTracker.set(ROD, finite(pose.rodAngle(), 18));
        dataTracker.set(CATCH_LIFT, MathHelper.clamp(finite(pose.catchLift(), 0), 0, 1));
        dataTracker.set(FISHING, false);
        dataTracker.set(DOCKED, arrived && dockingTime);
        updateMooring();
        // The caller advances at most one original voyage tick. Until physically home it advances none;
        // an early arrival then waits through the original returnEnd before any catch receipt is eligible.
        return arrived;
    }
    /** A tiny, cached local detour is needed only when a bump leaves a hull behind a dock corner. */
    private void slideAroundCorner(ServerWorld world, Vec3d planned) {
        if (clearanceRetry > 0 || !AiWorkBudget.tryAcquire(world, getUuid())) return;
        clearanceRetry = 20;
        long timing = AiDiagnostics.start(world);
        try {
            clearancePath = findClearance(world, planned);
            clearanceIndex = 0;
            if (!clearancePath.isEmpty()) followClearance(world, planned);
        } finally {
            AiDiagnostics.finish(world, "fishery.clearance", timing);
        }
    }

    private record ClearanceNode(int x, int z, double cost, double distance, @Nullable ClearanceNode parent) {}

    private List<Vec3d> findClearance(ServerWorld world, Vec3d planned) {
        Vec3d origin = getPos();
        List<Box> neighbours = world
                .getEntitiesByClass(
                        FisherySkiffEntity.class, getBoundingBox().expand(4), other -> other != this && other.isAlive())
                .stream()
                .map(FisherySkiffEntity::getBoundingBox)
                .toList();
        Vec3d centre = origin.add(0, getHeight() * .5, 0);
        boolean insideComfortPadding = neighbours.stream()
                .anyMatch(box -> box.expand(getWidth() * .5 + .085, 0, getWidth() * .5 + .085)
                        .contains(centre));
        boolean insideBerthPadding = neighbours.stream()
                .anyMatch(box -> box.expand(getWidth() * .5 + .02, 0, getWidth() * .5 + .02)
                        .contains(centre));
        // A collision can leave a real, usable gap inside the search's wider comfort padding.
        // Requiring the very first grid step to escape that entire inflated area caused repeated
        // failed detours around unmoored neighbours. Tighten only this search (or berth recovery),
        // retaining .02 clearance where possible. A recoil can end between .012 and .02;
        // in that tiny band, match the unchanged physical swept-hull buffer to permit escape.
        double clearanceMargin = insideBerthPadding ? .012 : recoveringBerth || insideComfortPadding ? .02 : .085;
        List<Box> hulls = neighbours.stream()
                .map(box -> box.expand(getWidth() * .5 + clearanceMargin, 0, getWidth() * .5 + clearanceMargin))
                .toList();
        PriorityQueue<ClearanceNode> open =
                new PriorityQueue<>(Comparator.comparingDouble(node -> node.cost() + node.distance()));
        Map<Integer, Double> costs = new HashMap<>();
        Map<Integer, Boolean> water = new HashMap<>();
        var start = new ClearanceNode(0, 0, 0, origin.subtract(planned).horizontalLength(), null);
        open.add(start);
        costs.put(12 * 25 + 12, 0.0);
        ClearanceNode nearest = null;
        double best = Double.MAX_VALUE;
        int expanded = 0;
        while (!open.isEmpty() && expanded < MAX_CLEARANCE_NODES) {
            expanded++;
            ClearanceNode node = open.poll();
            if (node.parent() != null) {
                double rank = node.distance() + node.cost() * .025;
                if (rank < best) {
                    nearest = node;
                    best = rank;
                }
                if (node.distance() < .16) break;
            }
            for (Direction direction : CARDINALS) {
                int x = node.x() + direction.getOffsetX(), z = node.z() + direction.getOffsetZ();
                if (Math.abs(x) > 12 || Math.abs(z) > 12) continue;
                int key = (x + 12) * 25 + z + 12;
                double cost = node.cost() + .25;
                if (costs.getOrDefault(key, Double.MAX_VALUE) <= cost) continue;
                Vec3d point = origin.add(x * .25, 0, z * .25);
                if (point.subtract(planned).horizontalLengthSquared() > MAX_CLEARANCE_OFFSET * MAX_CLEARANCE_OFFSET)
                    continue;
                boolean safe = water.computeIfAbsent(
                        key,
                        ignored -> clearWaterFootprint(world, point)
                                && outsideHulls(hulls, point.add(0, getHeight() * .5, 0)));
                if (!safe) continue;
                costs.put(key, cost);
                open.add(new ClearanceNode(x, z, cost, point.subtract(planned).horizontalLength(), node));
            }
        }
        AiDiagnostics.add(world, "fishery.clearance.nodes", expanded);
        if (nearest == null) return List.of();
        ArrayList<Vec3d> points = new ArrayList<>();
        for (ClearanceNode at = nearest; at.parent() != null; at = at.parent())
            points.add(origin.add(at.x() * .25, 0, at.z() * .25));
        java.util.Collections.reverse(points);
        return List.copyOf(points);
    }

    private static boolean outsideHulls(List<Box> hulls, Vec3d point) {
        for (Box hull : hulls) if (hull.contains(point)) return false;
        return true;
    }

    private void followClearance(ServerWorld world, Vec3d planned) {
        if (clearanceIndex >= clearancePath.size()) return;
        Vec3d point = clearancePath.get(clearanceIndex);
        Vec3d delta = point.subtract(getPos());
        double distance = delta.horizontalLength();
        double step = .045 * (isDeliverySkiff() ? transportSpeedMultiplier() : 1);
        Vec3d next = distance <= step ? point : getPos().add(delta.multiply(step / distance));
        if (!clearWaterFootprint(world, next) || firstHullOnSegment(getPos(), next) != null) {
            clearancePath = List.of();
            clearanceIndex = 0;
            clearanceRetry = Math.min(clearanceRetry, 4);
            return;
        }
        Vec3d moved = next.subtract(getPos());
        setPosition(settle(world, next));
        routeOffset = new Vec3d(next.x - planned.x, 0, next.z - planned.z);
        if (moved.horizontalLengthSquared() > .000001) {
            lastTravelDirection = moved.normalize();
            float heading = (float) Math.toDegrees(Math.atan2(-moved.x, -moved.z));
            setYaw(MathHelper.lerpAngleDegrees(.12F, getYaw(), heading));
            setBodyYaw(getYaw());
            setHeadYaw(getYaw());
        }
        dataTracker.set(WHEEL, dataTracker.get(WHEEL) - (float) (moved.horizontalLength() * wheelDegrees()));
        dataTracker.set(DOCKED, false);
        dataTracker.set(MOORED, false);
        if (distance <= step) clearanceIndex++;
        if (clearanceIndex >= clearancePath.size()) {
            clearancePath = List.of();
            clearanceIndex = 0;
        }
    }

    private static float finite(float value, float fallback) {
        return Float.isFinite(value) ? value : fallback;
    }

    public float wheelAngle(float delta) {
        return MathHelper.lerpAngleDegrees(delta, previousWheel, dataTracker.get(WHEEL));
    }

    public float rodAngle(float delta) {
        return MathHelper.lerp(delta, previousRod, dataTracker.get(ROD)) - catchPulse(delta) * 20;
    }

    public float catchLift(float delta) {
        return Math.max(MathHelper.lerp(delta, previousCatchLift, dataTracker.get(CATCH_LIFT)), catchPulse(delta));
    }

    private float catchPulse(float delta) {
        if (!hasCrew()) return 0;
        float remaining =
                MathHelper.lerp(MathHelper.clamp(delta, 0, 1), previousCatchPulse, dataTracker.get(CATCH_PULSE));
        return remaining > 0 ? (float) Math.sin(Math.PI * MathHelper.clamp(remaining / 32F, 0, 1)) : 0;
    }

    public ItemStack visibleFish() {
        return dataTracker.get(VISIBLE_FISH);
    }
    /** Two distinct one-item representatives; renderers give each its own tray position. */
    public ItemStack visibleCargoFish(int displaySlot) {
        return displaySlot == 0
                ? dataTracker.get(VISIBLE_FISH)
                : displaySlot == 1 ? dataTracker.get(SECOND_VISIBLE_FISH) : ItemStack.EMPTY;
    }

    /** Stable server-owned identity; renderers only read the synchronized profile. */
    public FisheryCrewPersonality getCrewPersonality() {
        return crew.personality();
    }

    public String getCrewNickname() {
        return crew.nickname();
    }

    public int getCrewOutfitVariant() {
        return crew.outfitVariant();
    }

    public int getCrewAccentColor() {
        return crew.accentColor();
    }

    @Override
    protected Text getDefaultName() {
        return crew == null || !hasCrew()
                ? super.getDefaultName()
                : Text.translatable(
                        isWagon() ? "crew.riversandroots.wagon_name" : "crew.riversandroots.skiff_name",
                        getCrewNickname());
    }

    FisherySocialState socialState() {
        return social;
    }

    public boolean socialActive() {
        return social.active();
    }

    public int socialType() {
        return social.type();
    }

    public int socialRole() {
        return social.role();
    }

    public int socialVariant() {
        return social.variant();
    }

    public float socialAge(float delta) {
        return social.age(delta);
    }

    public int socialDuration() {
        return social.duration();
    }

    public int socialPartnerId() {
        return social.partnerId();
    }

    public float socialLookYaw() {
        return social.lookYaw();
    }

    public ItemStack handoverStack() {
        return social.handover();
    }

    public boolean handoverTransferred() {
        return social.transferred();
    }

    public int handoverSourceSlot() {
        return social.handoverSlot();
    }

    public boolean handoverPair() {
        return social.handoverPair();
    }

    boolean readyForSocial() {
        return hasCrew() && isAlive() && owner != null && !collisionActive() && hurtTime == 0 && social.ready();
    }

    boolean beginSocialWith(net.minecraft.entity.Entity other, int type) {
        if (!readyForSocial()
                || other instanceof FisherySkiffEntity skiff && !skiff.readyForSocial()
                || other instanceof FisheryDockhandEntity worker && !worker.readyForSocial()) return false;
        FisheryCrewPersonality otherPersonality = other instanceof FisherySkiffEntity skiff
                ? skiff.getCrewPersonality()
                : other instanceof FisheryDockhandEntity worker ? worker.getCrewPersonality() : getCrewPersonality();
        int variant = getCrewPersonality().chooseVariant(random),
                reply = otherPersonality.replyVariant(random, variant);
        return FisherySocialState.startPair(
                this, other, type, variant, reply, getCrewPersonality().socialCooldown(random));
    }

    private void noticeOtherCrew(ServerWorld world) {
        if (!readyForSocial()
                || !AiWorkBudget.isDecisionTick(world, getUuid(), 40)
                || !getCrewPersonality().noticesSomeone(random, false)) return;
        var neighbours = world.getEntitiesByClass(
                FisherySkiffEntity.class,
                getBoundingBox().expand(4.5, .8, 4.5),
                other -> other != this && other.readyForSocial() && squaredDistanceTo(other) <= 25);
        if (!neighbours.isEmpty()) {
            beginSocialWith(
                    neighbours.get(random.nextInt(neighbours.size())),
                    getCrewPersonality().chooseSocial(random, !carriedFish().isEmpty()));
            return;
        }
        if (owner != null
                && FisheryUpgrades.loaded(world, owner)
                && world.getBlockEntity(owner) instanceof SustainableFisheryBlockEntity station) {
            var worker = station.dockhand();
            if (worker != null && worker.readyForSocial() && squaredDistanceTo(worker) <= 25)
                beginSocialWith(
                        worker,
                        getCrewPersonality().chooseSocial(random, !carriedFish().isEmpty()));
        }
    }
    /** One bounded receipt prevents a restored collection from removing the same offered catch twice. */
    boolean hasHandoverReceipt(UUID receipt) {
        return receipt != null && receipt.equals(lastHandoverReceipt);
    }

    boolean hasHandoverFish(ItemStack offered) {
        if (offered.isEmpty()) return false;
        for (ItemStack stack : cargo)
            if (!stack.isEmpty()
                    && SustainableFisheryBlockEntity.isFish(stack)
                    && ItemStack.areItemsAndComponentsEqual(stack, offered)) return true;
        return false;
    }

    ItemStack transferHandover(UUID receipt, ItemStack offered, int maximum) {
        if (receipt == null || hasHandoverReceipt(receipt) || offered.isEmpty() || maximum <= 0 || !isAlive())
            return ItemStack.EMPTY;
        for (int i = 0; i < size(); i++)
            if (SustainableFisheryBlockEntity.isFish(cargo.get(i))
                    && ItemStack.areItemsAndComponentsEqual(cargo.get(i), offered)) {
                // This debit is the physical contact itself, not an outside withdrawal of the offer.
                transferringHandover = true;
                try {
                    ItemStack taken = removeStack(i, maximum);
                    if (!taken.isEmpty()) lastHandoverReceipt = receipt;
                    return taken;
                } finally {
                    transferringHandover = false;
                }
            }
        return ItemStack.EMPTY;
    }

    public boolean hasHandoverCargo(ItemStack offered) {
        if (offered.isEmpty()) return false;
        for (ItemStack stack : cargo)
            if (!stack.isEmpty() && ItemStack.areItemsAndComponentsEqual(stack, offered)) return true;
        return false;
    }

    public ItemStack transferCargoHandover(UUID receipt, ItemStack offered, int maximum) {
        return transferCargoParcel(receipt, offered, maximum).stack();
    }

    record CargoParcel(ItemStack stack, Map<UUID, Integer> origins) {}

    CargoParcel transferCargoParcel(UUID receipt, ItemStack offered, int maximum) {
        if (receipt == null || hasHandoverReceipt(receipt) || offered.isEmpty() || maximum <= 0 || !isAlive())
            return new CargoParcel(ItemStack.EMPTY, Map.of());
        for (int i = 0; i < size(); i++)
            if (ItemStack.areItemsAndComponentsEqual(cargo.get(i), offered)) {
                transferringHandover = true;
                try {
                    Map<UUID, Integer> before = cargoOrigins == null ? Map.of() : cargoOrigins.origins(this, i);
                    ItemStack taken = removeStack(i, maximum);
                    if (!taken.isEmpty()) lastHandoverReceipt = receipt;
                    Map<UUID, Integer> removed = new LinkedHashMap<>();
                    if (cargoOrigins != null) {
                        var after = cargoOrigins.origins(this, i);
                        for (var entry : before.entrySet()) {
                            int count = entry.getValue() - after.getOrDefault(entry.getKey(), 0);
                            if (count > 0) removed.put(entry.getKey(), count);
                        }
                    }
                    return new CargoParcel(taken, removed);
                } finally {
                    transferringHandover = false;
                }
            }
        return new CargoParcel(ItemStack.EMPTY, Map.of());
    }

    /** A bounded inbound receipt reconciles a worker's saved contact without inserting a second parcel. */
    public int receivedCargoHandover(UUID receipt, ItemStack offered) {
        return receipt != null
                        && receipt.equals(lastReceivedCargoReceipt)
                        && !offered.isEmpty()
                        && ItemStack.areItemsAndComponentsEqual(offered, lastReceivedCargoSample)
                ? lastReceivedCargoCount
                : 0;
    }

    public int receiveCargoHandover(UUID receipt, ItemStack offered, int maximum) {
        return receiveCargoHandover(receipt, offered, maximum, Map.of());
    }

    int receiveCargoHandover(UUID receipt, ItemStack offered, int maximum, Map<UUID, Integer> origins) {
        if (getWorld().isClient || receipt == null || offered.isEmpty() || maximum <= 0 || !isAlive()) return 0;
        if (receipt.equals(lastReceivedCargoReceipt)) return receivedCargoHandover(receipt, offered);
        int attempted = Math.min(maximum, offered.getCount());
        ItemStack remainder = insertCargo(offered.copyWithCount(attempted), origins);
        int accepted = attempted - remainder.getCount();
        if (accepted > 0) {
            lastReceivedCargoReceipt = receipt;
            lastReceivedCargoSample = offered.copyWithCount(1);
            lastReceivedCargoCount = accepted;
        }
        return accepted;
    }

    public int collisionVariant() {
        return dataTracker.get(COLLISION_VARIANT);
    }

    public int collisionSide() {
        return dataTracker.get(COLLISION_SIDE);
    }

    public int collisionDuration() {
        return 68 + collisionVariant() * 4;
    }

    public boolean collisionActive() {
        return dataTracker.get(COLLISION_AGE) < collisionDuration();
    }

    public float collisionAge(float delta) {
        return MathHelper.lerp(
                MathHelper.clamp(delta, 0, 1),
                Math.min(previousCollisionAge, collisionDuration()),
                Math.min(dataTracker.get(COLLISION_AGE), collisionDuration()));
    }

    public float hullRock(float delta) {
        float elapsed = collisionAge(delta);
        return elapsed >= collisionDuration()
                ? 0
                : (float) (Math.sin(elapsed * .60) * Math.exp(-elapsed / 11.0) * 13 * collisionSide());
    }
    /** Exact rope-ring center on one of this berth's two existing front mooring posts. */
    @Nullable
    public Vec3d mooringAnchor() {
        if (!dataTracker.get(MOORED)) return null;
        BlockPos dock = dataTracker.get(MOORING_BERTH);
        Direction front = Direction.byId(dataTracker.get(MOORING_FACING));
        Direction side = front.rotateYClockwise();
        double sign = dataTracker.get(MOORING_SIDE);
        return Vec3d.of(dock)
                .add(
                        .5 + front.getOffsetX() * .375 + side.getOffsetX() * .375 * sign,
                        // A wagon is tied to the copper ring on its bay's front hitching post.
                        isWagon() ? 14.6 / 16.0 : 20.1 / 16.0,
                        .5 + front.getOffsetZ() * .375 + side.getOffsetZ() * .375 * sign);
    }

    private void updateMooring() {
        boolean wasMoored = dataTracker.get(MOORED);
        Vec3d mooring = docked() && !collisionActive() ? recoveryMooring(getWorld()) : null;
        boolean valid = mooring != null && getPos().squaredDistanceTo(mooring) < .04;
        dataTracker.set(MOORED, valid);
        if (valid && !wasMoored) RiverSounds.playSkiff(this, RiverSounds.SKIFF_MOOR, .30F, .96F);
    }

    @Nullable
    private FisherySkiffEntity firstHullOnSegment(Vec3d from, Vec3d to) {
        Box start = getBoundingBox().offset(from.subtract(getPos()));
        Box sweep = start.union(start.offset(to.subtract(from))).expand(.015, 0, .015);
        for (FisherySkiffEntity other : getWorld()
                .getEntitiesByClass(FisherySkiffEntity.class, sweep, hull -> hull != this && hull.isAlive())) {
            Box occupied = other.getBoundingBox().expand(getWidth() * .5 + .012, 0, getWidth() * .5 + .012);
            Vec3d lowFrom = from.add(0, getHeight() * .5, 0), lowTo = to.add(0, getHeight() * .5, 0);
            if (occupied.contains(lowFrom)) {
                // A newly loaded/placed hull may already overlap. Only allow a separating step.
                if (to.squaredDistanceTo(other.getPos()) > from.squaredDistanceTo(other.getPos()) + .000001) continue;
                return other;
            }
            if (occupied.contains(lowTo) || occupied.raycast(lowFrom, lowTo).isPresent()) return other;
        }
        return null;
    }

    private boolean clearWaterFootprint(ServerWorld world, Vec3d position) {
        if (isWagon()) return clearGroundFootprint(world, position);
        double half = isTransportSkiff() ? getWidth() * .5 : FISHING_HALF;
        for (int x = -1; x <= 1; x += 2)
            for (int z = -1; z <= 1; z += 2)
                if (!FisheryManager.navigableSurface(
                        world, BlockPos.ofFloored(position.x + x * half, position.y - .5, position.z + z * half)))
                    return false;
        return true;
    }
    /**
     * Every wheel of a wagon at this position stands on drivable ground: level with its height, or one block up
     * or down where it is part-way across a step.
     */
    private boolean clearGroundFootprint(World world, Vec3d position) {
        double half = getWidth() * .5 - .02, floor = position.y - LandRoutes.RIDE + .1;
        for (int x = -1; x <= 1; x += 2)
            for (int z = -1; z <= 1; z += 2) {
                BlockPos wheel = BlockPos.ofFloored(position.x + x * half, floor, position.z + z * half);
                if (!LandRoutes.drivable(world, wheel)
                        && !LandRoutes.drivable(world, wheel.up())
                        && !LandRoutes.drivable(world, wheel.down())) return false;
            }
        return true;
    }

    /** Wheel or paddle turn per block travelled: a wagon wheel of radius {@link #WAGON_WHEEL_RADIUS} rolls. */
    private float wheelDegrees() {
        return isWagon() ? (float) (180 / (Math.PI * WAGON_WHEEL_RADIUS)) : 430;
    }

    /** Outer radius of a rendered Cargo Wagon wheel, in blocks. */
    public static final double WAGON_WHEEL_RADIUS = .25;

    /** Most per-tick height change a rolling wagon makes, so a one-block step becomes a short ramp. */
    private static final double WAGON_CLIMB = .2;

    /** A wagon's next position, settled towards the ground under it; other hulls keep their planned height. */
    private Vec3d settle(World world, Vec3d next) {
        if (!isWagon()) return next;
        double ground = LandRoutes.groundNear(world, next.x, next.z, getY() - LandRoutes.RIDE);
        if (Double.isNaN(ground)) return new Vec3d(next.x, getY(), next.z);
        double change = Math.clamp(ground + LandRoutes.RIDE - getY(), -WAGON_CLIMB, WAGON_CLIMB);
        return new Vec3d(next.x, getY() + change, next.z);
    }

    /** Whether a restored hull fits at its current position: open water under it and no other hull there. */
    boolean canAppearAt(ServerWorld world) {
        return clearWaterFootprint(world, getPos())
                && world.getEntitiesByClass(
                                FisherySkiffEntity.class, getBoundingBox(), other -> other != this && other.isAlive())
                        .isEmpty();
    }

    /** Small assignment approach only; movement still happens through ordinary checked delivery ticks. */
    public boolean hasClearMooringApproach(Vec3d target) {
        if (!(getWorld() instanceof ServerWorld world) || !isAlive() || target == null) return false;
        Vec3d from = getPos(), delta = target.subtract(from);
        if (!Double.isFinite(delta.lengthSquared()) || delta.lengthSquared() > 17) return false;
        int samples = Math.max(1, (int) Math.ceil(delta.length() / .20));
        for (int i = 0; i <= samples; i++)
            if (!clearWaterFootprint(world, from.add(delta.multiply(i / (double) samples)))) return false;
        return firstHullOnSegment(from, target) == null;
    }

    private void beginBump(FisherySkiffEntity other, Vec3d movement) {
        if (collisionCooldown > 0 || other.collisionCooldown > 0 || collisionActive() || other.collisionActive())
            return;
        Vec3d away = getPos().subtract(other.getPos());
        away = new Vec3d(away.x, 0, away.z);
        if (away.horizontalLengthSquared() < .00001) away = new Vec3d(1, 0, 0);
        away = away.normalize();
        Vec3d heading = movement.horizontalLengthSquared() > .00001
                ? new Vec3d(movement.x, 0, movement.z).normalize()
                : heading();
        int variant = random.nextInt(4), partnerVariant = (variant + 1 + random.nextInt(3)) % 4;
        startBump(away, heading, variant);
        Vec3d partnerHeading = other.heading();
        if (heading.dotProduct(partnerHeading) > 0) partnerHeading = partnerHeading.multiply(-1);
        other.startBump(away.multiply(-1), partnerHeading, partnerVariant);
        // The contact belongs to the pair, so only one wooden bump is dispatched.
        RiverSounds.playSkiff(this, RiverSounds.SKIFF_BUMP, .38F, 1.02F);
    }

    private Vec3d heading() {
        if (lastTravelDirection.horizontalLengthSquared() > .00001) return lastTravelDirection;
        double yaw = Math.toRadians(getYaw());
        return new Vec3d(-Math.sin(yaw), 0, -Math.cos(yaw));
    }

    private void startBump(Vec3d away, Vec3d heading, int variant) {
        social.interrupt();
        boolean secured = dataTracker.get(MOORED);
        Vec3d right = new Vec3d(-heading.z, 0, heading.x);
        // Opposite headings choose opposite world sides. Water/solid checks below retain narrow-channel safety.
        bumpVelocity = secured ? Vec3d.ZERO : away.multiply(.034).add(right.multiply(.080));
        dataTracker.set(COLLISION_VARIANT, variant);
        dataTracker.set(COLLISION_SIDE, away.dotProduct(right) < 0 ? -1 : 1);
        dataTracker.set(COLLISION_AGE, 0);
        previousCollisionAge = 0;
        collisionCooldown = collisionDuration() + 70;
        dataTracker.set(MOORED, secured);
        dataTracker.set(DOCKED, secured);
        dataTracker.set(FISHING, false);
    }

    private void tickCollision(ServerWorld world) {
        if (clearanceRetry > 0) clearanceRetry--;
        if (collisionCooldown > 0) collisionCooldown--;
        int elapsed = dataTracker.get(COLLISION_AGE);
        if (elapsed >= collisionDuration()) return;
        if (hasCrew()) social.audio().collision(elapsed, collisionVariant());
        if (elapsed < 18 && bumpVelocity.horizontalLengthSquared() > .000001) {
            Vec3d step = bumpVelocity.multiply(1 - elapsed / 18.0);
            Vec3d next = getPos().add(step);
            if (routeOffset.add(step).horizontalLengthSquared() <= 2
                    && clearWaterFootprint(world, next)
                    && firstHullOnSegment(getPos(), next) == null) {
                setPosition(settle(world, next));
                routeOffset = routeOffset.add(step);
            } else {
                // When a bank blocks the sideways nudge, preserve a small safe recoil.
                Vec3d recoil = step.multiply(.4);
                next = getPos().add(recoil);
                if (clearWaterFootprint(world, next) && firstHullOnSegment(getPos(), next) == null) {
                    setPosition(settle(world, next));
                    routeOffset = routeOffset.add(recoil);
                }
            }
        }
        dataTracker.set(COLLISION_AGE, elapsed + 1);
    }

    @Override
    public void tick() {
        if (hasCrew()) crew.ensure();
        previousWheel = dataTracker.get(WHEEL);
        previousRod = dataTracker.get(ROD);
        previousCatchLift = dataTracker.get(CATCH_LIFT);
        previousCatchPulse = dataTracker.get(CATCH_PULSE);
        previousCollisionAge = dataTracker.get(COLLISION_AGE);
        if (hasCrew()) social.tick();
        // These working craft stay afloat without vanilla mob swimming, gravity, or current drift.
        setNoGravity(true);
        setAir(getMaxAir());
        super.tick();
        setAir(getMaxAir());
        if (!getWorld().isClient && isAlive()) {
            // A parked, unassigned wagon rests on the ground under it, even after that ground changes.
            if (isWagon() && owner == null && !collisionActive()) {
                Vec3d rest = settle(getWorld(), getPos());
                if (rest.y != getY()) setPosition(rest);
            }
            if (dataTracker.get(CATCH_PULSE) > 0) dataTracker.set(CATCH_PULSE, dataTracker.get(CATCH_PULSE) - 1);
            // A working wagon's wheels wear ruts into the ground it crosses again and again.
            if (isWagon() && owner != null && !collisionActive())
                wear.moved((ServerWorld) getWorld(), getPos(), .05, PathWearBlock.Kind.RUTS);
            else wear.reset();
            tickCollision((ServerWorld) getWorld());
            if (!collisionActive()) noticeOtherCrew((ServerWorld) getWorld());
            if (owner != null && getWorld().isChunkLoaded(owner)) {
                var blockOwner = getWorld().getBlockEntity(owner);
                boolean attached = isDeliverySkiff()
                        ? blockOwner instanceof RiverDeliveryLandingBlockEntity landing
                                && landing.ownsSkiff(getUuid())
                                && landing.generationId().equals(fleet)
                        : blockOwner instanceof SustainableFisheryBlockEntity station
                                && station.ownsSkiff(getUuid())
                                && station.fleetId().equals(fleet);
                if (attached) missingOwnerTicks = 0;
                else if (++missingOwnerTicks >= 80) releaseFromFishery();
            } else if (owner != null) missingOwnerTicks = 0;
            // Crafted and decommissioned hulls remain physical possessions, even empty.
            emptyReleasedTicks = 0;
            tickHullAudio((ServerWorld) getWorld());
            animationAudio.tick();
            social.audio()
                    .idle(hasCrew()
                            && owner != null
                            && !social.active()
                            && !collisionActive()
                            && hurtTime == 0
                            && (fishing() || docked()));
        }
    }

    /** Short samples follow actual horizontal travel; vertical bobbing and stationary wheels stay quiet. */
    private void tickHullAudio(ServerWorld world) {
        Vec3d current = getPos();
        double distanceSquared =
                audioPosition == null ? 0 : current.subtract(audioPosition).horizontalLengthSquared();
        audioPosition = current;
        if (paddleSoundDelay < 0) paddleSoundDelay = 4 + FisheryCrewAudio.variation(getUuid(), 0, 25);
        else if (paddleSoundDelay > 0) paddleSoundDelay--;
        if (hullSoundDelay < 0) hullSoundDelay = 100 + FisheryCrewAudio.variation(getUuid(), 1, 220);
        else if (hullSoundDelay > 0) hullSoundDelay--;
        if (owner == null) return;
        boolean moving = FisheryCrewAudio.paddling(
                distanceSquared, true, docked(), fishing(), collisionActive() || social.holdsMovement());
        // Most ticks do only arithmetic: no extra fluid lookup until a movement/creak sample can actually play.
        if (!(moving && paddleSoundDelay == 0) && !(!collisionActive() && (moving || docked()) && hullSoundDelay == 0))
            return;
        if (!FisheryUpgrades.loaded(world, owner)) return;
        if (isWagon()) {
            tickWheelAudio(world, moving);
            return;
        }
        BlockPos surface = BlockPos.ofFloored(getX(), getY() - .5, getZ());
        boolean water =
                world.isChunkLoaded(surface) && world.getFluidState(surface).isIn(FluidTags.WATER);
        boolean paddling = moving && water;
        if (paddling && paddleSoundDelay == 0) {
            paddleSoundDelay = 28 + FisheryCrewAudio.variation(getUuid(), age, 14);
            RiverSounds.playSkiff(
                    this,
                    RiverSounds.SKIFF_PADDLE,
                    .20F,
                    .96F + FisheryCrewAudio.variation(getUuid(), age + 1L, 13) * .006F);
        }
        if (water && !collisionActive() && hullSoundDelay == 0 && (paddling || docked())) {
            hullSoundDelay = 200 + FisheryCrewAudio.variation(getUuid(), age + 2L, 220);
            RiverSounds.playSkiff(
                    this,
                    RiverSounds.SKIFF_CREAK,
                    .12F,
                    .88F + FisheryCrewAudio.variation(getUuid(), age + 3L, 20) * .008F);
        }
    }

    /** Wheels crunch on whatever they roll over, and the timber body creaks now and then. */
    private void tickWheelAudio(ServerWorld world, boolean moving) {
        if (moving && paddleSoundDelay == 0) {
            paddleSoundDelay = 7 + FisheryCrewAudio.variation(getUuid(), age, 6);
            BlockPos ground = BlockPos.ofFloored(getX(), getY() - LandRoutes.RIDE - .2, getZ());
            if (world.isChunkLoaded(ground)) {
                var group = world.getBlockState(ground).getSoundGroup();
                world.playSound(
                        null,
                        getX(),
                        getY() - LandRoutes.RIDE,
                        getZ(),
                        group.getStepSound(),
                        SoundCategory.NEUTRAL,
                        group.getVolume() * .16F,
                        group.getPitch() * (1.15F + FisheryCrewAudio.variation(getUuid(), age + 1L, 9) * .02F));
            }
        }
        if (!collisionActive() && hullSoundDelay == 0 && (moving || docked())) {
            hullSoundDelay = 160 + FisheryCrewAudio.variation(getUuid(), age + 2L, 180);
            RiverSounds.playSkiff(
                    this,
                    RiverSounds.SKIFF_CREAK,
                    .10F,
                    .80F + FisheryCrewAudio.variation(getUuid(), age + 3L, 20) * .008F);
        }
    }

    @Override
    public void travel(Vec3d movementInput) {
        setVelocity(Vec3d.ZERO);
    }

    @Override
    public boolean isPushedByFluids() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    public void checkDespawn() {}

    @Override
    public boolean damage(DamageSource source, float amount) {
        boolean applied = super.damage(source, amount);
        if (applied && !getWorld().isClient) {
            social.interrupt();
            RiverSounds.playSkiff(this, RiverSounds.SKIFF_BUMP, .28F, .9F);
        }
        return applied;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return hasCrew() ? RiverSounds.CREW_HURT : null;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return hasCrew() ? RiverSounds.CREW_HURT : null;
    }

    @Override
    public void playSound(SoundEvent sound, float volume, float pitch) {
        if (sound == RiverSounds.CREW_HURT) RiverSounds.playNativeVoice(this, sound, volume, pitch);
        else super.playSound(sound, volume, pitch);
    }

    @Override
    protected float getSoundVolume() {
        return .35F * RiverSounds.crewVolume();
    }

    @Override
    public float getSoundPitch() {
        return FisheryCrewAudio.voicePitch(getUuid(), getCrewPersonality());
    }

    @Override
    public SoundCategory getSoundCategory() {
        return SoundCategory.NEUTRAL;
    }

    @Override
    protected ActionResult interactMob(PlayerEntity player, Hand hand) {
        if (!isAlive()) return ActionResult.PASS;
        ItemStack held = player.getStackInHand(hand);
        if (held.isOf(FisheryContent.CREW_ITEM)) {
            if (!getWorld().isClient) {
                if (installCrew(held)) held.decrementUnlessCreative(1, player);
                else player.sendMessage(Text.literal("This " + hullNoun() + " already has its worker."), true);
            }
            return ActionResult.success(getWorld().isClient);
        }
        if (held.isOf(RiverDeliveryContent.WAYBILL)) return RiverDeliveryContent.useWaybillOnSkiff(player, hand, this);
        if (player.isSneaking() && held.isOf(Items.WOODEN_SHOVEL) && owner == null) {
            if (!getWorld().isClient) {
                if (!isEmpty() || collisionActive() || social.active()) {
                    player.sendMessage(
                            Text.literal(
                                    "Empty the " + hullNoun() + " and let its worker finish before packing it up."),
                            true);
                } else {
                    ItemStack hull = RiverSkiffItem.recovered(this);
                    ItemStack worker = hasCrew() ? RiverCrewItem.createFor(this) : ItemStack.EMPTY;
                    ItemStack flag = detachPennant();
                    List<ItemStack> recoveredModules = removeTransportModules();
                    dataTracker.set(HAS_CREW, false);
                    discard();
                    player.getInventory().offerOrDrop(hull);
                    if (!worker.isEmpty()) player.getInventory().offerOrDrop(worker);
                    if (!flag.isEmpty()) player.getInventory().offerOrDrop(flag);
                    for (ItemStack module : recoveredModules)
                        player.getInventory().offerOrDrop(module);
                }
            }
            return ActionResult.success(getWorld().isClient);
        }
        if (held.isOf(RiverkeeperPennants.BOAT_PENNANT)) {
            if (!getWorld().isClient && !ItemStack.areItemsAndComponentsEqual(held, dataTracker.get(PENNANT))) {
                ItemStack previous = detachPennant();
                dataTracker.set(PENNANT, held.copyWithCount(1));
                held.decrementUnlessCreative(1, player);
                if (!previous.isEmpty()) player.getInventory().offerOrDrop(previous);
                playSound(SoundEvents.BLOCK_WOOL_PLACE, .6F, 1.15F);
            }
            return ActionResult.success(getWorld().isClient);
        }
        if (held.isOf(Items.SHEARS) && hasPennant()) {
            if (!getWorld().isClient) {
                // Clear ownership before returning the exact stack, including its dye and custom name.
                ItemStack removed = detachPennant();
                player.getInventory().offerOrDrop(removed);
                held.damage(1, player, hand == Hand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
                playSound(SoundEvents.ENTITY_SHEEP_SHEAR, .6F, 1.2F);
            }
            return ActionResult.success(getWorld().isClient);
        }
        if (player.isSneaking() && held.isIn(ItemTags.PLANKS) && getHealth() < getMaxHealth()) {
            if (!getWorld().isClient) {
                held.decrementUnlessCreative(1, player);
                heal(4);
                playSound(SoundEvents.BLOCK_WOOD_PLACE, .6F, 1.2F);
                player.sendMessage(
                        Text.literal((isWagon() ? "Wagon" : "Skiff") + " repaired · " + Math.round(getHealth()) + "/"
                                + Math.round(getMaxHealth()) + " health"),
                        true);
            }
            return ActionResult.success(getWorld().isClient);
        }
        if (player.isSneaking() && held.isEmpty()) {
            if (!getWorld().isClient) {
                player.sendMessage(
                        hasCrew()
                                ? crew.description()
                                : Text.literal("Empty " + hullNoun() + " · use a Cogling to seat its worker."),
                        true);
                if (hasCrew()) social.audio().play(FisheryCrewAudio.Cue.GREETING, .22F, false);
            }
            return ActionResult.success(getWorld().isClient);
        }
        if (!getWorld().isClient) {
            player.openHandledScreen(this);
            if (hasCrew()) social.audio().play(FisheryCrewAudio.Cue.GREETING, .22F, false);
        }
        return ActionResult.success(getWorld().isClient);
    }

    @Override
    public @Nullable ScreenHandler createMenu(int syncId, PlayerInventory inventory, PlayerEntity player) {
        if (isTransportSkiff()) return new TransportSkiffScreenHandler(syncId, inventory, this);
        return new GenericContainerScreenHandler(ScreenHandlerType.GENERIC_9X1, syncId, inventory, this, 1);
    }

    @Override
    public int size() {
        return isTransportSkiff() ? TransportSkiffModules.MAX_CARGO_SLOTS : CARGO_SLOTS;
    }

    @Override
    public boolean isValid(int slot, ItemStack stack) {
        return slot >= 0 && slot < availableCargoSlots();
    }

    @Override
    public boolean isEmpty() {
        return cargo.stream().allMatch(ItemStack::isEmpty);
    }

    @Override
    public ItemStack getStack(int slot) {
        return cargo.get(slot);
    }

    @Override
    public ItemStack removeStack(int slot, int amount) {
        ItemStack result = Inventories.splitStack(cargo, slot, amount);
        if (!result.isEmpty()) markDirty();
        return result;
    }

    @Override
    public ItemStack removeStack(int slot) {
        ItemStack result = Inventories.removeStack(cargo, slot);
        if (!result.isEmpty()) markDirty();
        return result;
    }

    @Override
    public void setStack(int slot, ItemStack stack) {
        if (cargoOrigins != null) cargoOrigins.clearSlot(slot);
        cargo.set(slot, stack);
        stack.capCount(getMaxCount(stack));
        markDirty();
    }

    @Override
    public void clear() {
        cargo.clear();
        if (cargoOrigins != null) cargoOrigins.clear();
        markDirty();
    }

    @Override
    public boolean canPlayerUse(PlayerEntity player) {
        return isAlive() && !isRemoved() && player.getWorld() == getWorld() && squaredDistanceTo(player) <= 64;
    }

    @Override
    public void markDirty() {
        if (cargoOrigins != null) cargoOrigins.reconcile(this);
        if (!getWorld().isClient) {
            ItemStack first = ItemStack.EMPTY, second = ItemStack.EMPTY;
            for (ItemStack stack : cargo)
                if (!stack.isEmpty()) {
                    if (first.isEmpty()) first = stack.copyWithCount(1);
                    else if (!ItemStack.areItemsAndComponentsEqual(first, stack)) {
                        second = stack.copyWithCount(1);
                        break;
                    }
                }
            dataTracker.set(VISIBLE_FISH, first);
            dataTracker.set(SECOND_VISIBLE_FISH, second);
            // A GUI withdrawal invalidates the shared preview in the same inventory update.
            if (!transferringHandover
                    && social.type() == FisherySocialState.HANDOFF
                    && social.role() == FisherySocialState.INITIATOR
                    && !social.transferred()
                    && !hasHandoverCargo(social.handover())) social.interrupt();
        }
    }

    /** Transfers the supplied stack into available slots; the caller retains only the returned remainder. */
    public ItemStack insertCargo(ItemStack offered) {
        return insertCargo(offered, Map.of());
    }

    private ItemStack insertCargo(ItemStack offered, Map<UUID, Integer> origins) {
        ItemStack remaining = offered.copy();
        Map<UUID, Integer> pending = origins.isEmpty() ? Map.of() : new LinkedHashMap<>(origins);
        if (!pending.isEmpty() && cargoOrigins == null) {
            cargoOrigins = new DeliveryCargoLedger(TransportSkiffModules.MAX_CARGO_SLOTS);
            cargoOrigins.reconcile(this);
        }
        for (int i = 0; i < availableCargoSlots() && !remaining.isEmpty(); i++) {
            ItemStack existing = cargo.get(i);
            if (!existing.isEmpty() && ItemStack.areItemsAndComponentsEqual(existing, remaining)) {
                int moved = Math.min(remaining.getCount(), getMaxCount(existing) - existing.getCount());
                if (moved > 0) {
                    existing.increment(moved);
                    remaining.decrement(moved);
                    recordCargoOrigins(i, moved, pending);
                }
            }
        }
        for (int i = 0; i < availableCargoSlots() && !remaining.isEmpty(); i++)
            if (cargo.get(i).isEmpty()) {
                int moved = Math.min(remaining.getCount(), getMaxCount(remaining));
                cargo.set(i, remaining.copyWithCount(moved));
                remaining.decrement(moved);
                recordCargoOrigins(i, moved, pending);
            }
        markDirty();
        return remaining;
    }

    private void recordCargoOrigins(int slot, int count, Map<UUID, Integer> pending) {
        if (cargoOrigins == null) return;
        for (var iterator = pending.entrySet().iterator(); iterator.hasNext() && count > 0; ) {
            var entry = iterator.next();
            int amount = Math.min(count, entry.getValue());
            if (amount > 0) {
                cargoOrigins.received(this, slot, entry.getKey(), amount);
                count -= amount;
            }
            if (amount >= entry.getValue()) iterator.remove();
            else entry.setValue(entry.getValue() - amount);
        }
    }

    public ItemStack carriedFish() {
        for (ItemStack stack : cargo) if (SustainableFisheryBlockEntity.isFish(stack)) return stack.copy();
        return ItemStack.EMPTY;
    }
    /** The dockhand takes one real stack and carries it until delivered. Components are preserved. */
    public ItemStack removeFish(int maximum) {
        if (maximum <= 0) return ItemStack.EMPTY;
        for (int i = 0; i < size(); i++)
            if (SustainableFisheryBlockEntity.isFish(cargo.get(i))) return removeStack(i, maximum);
        return ItemStack.EMPTY;
    }

    @Override
    protected void dropInventory() {
        super.dropInventory();
        ItemStack pennant = detachPennant();
        if (!pennant.isEmpty()) dropStack(pennant);
        // Remove each stack before spawning it: a second death/drop callback cannot duplicate cargo.
        for (int i = 0; i < cargo.size(); i++) {
            ItemStack stack = removeStack(i);
            if (!stack.isEmpty()) dropStack(stack);
        }
        for (ItemStack module : removeTransportModules()) dropStack(module);
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        Inventories.writeNbt(nbt, cargo, getRegistryManager());
        social.write(nbt);
        crew.write(nbt);
        if (cargoOrigins != null) nbt.put("DeliveryCargoOrigins", cargoOrigins.write(this, getRegistryManager()));
        NbtCompound moduleData = new NbtCompound();
        Inventories.writeNbt(moduleData, modules, getRegistryManager());
        nbt.put("TransportModules", moduleData);
        nbt.putBoolean("TransportSkiff", isTransportSkiff());
        if (hasPennant()) nbt.put("RiverkeeperPennant", dataTracker.get(PENNANT).encode(getRegistryManager()));
        else nbt.remove("RiverkeeperPennant");
        if (lastHandoverReceipt != null) nbt.putUuid("LastHandoverReceipt", lastHandoverReceipt);
        if (lastReceivedCargoReceipt != null && !lastReceivedCargoSample.isEmpty() && lastReceivedCargoCount > 0) {
            nbt.putUuid("LastReceivedCargoReceipt", lastReceivedCargoReceipt);
            nbt.put("LastReceivedCargoSample", lastReceivedCargoSample.encode(getRegistryManager()));
            nbt.putInt("LastReceivedCargoCount", lastReceivedCargoCount);
        }
        if (owner != null) nbt.putLong("FisheryOwner", owner.asLong());
        if (berth != null) nbt.putLong("FisheryBerth", berth.asLong());
        if (fleet != null) nbt.putUuid("FisheryFleet", fleet);
        nbt.putBoolean("HasCrew", hasCrew());
        nbt.putBoolean("DeliverySkiff", isDeliverySkiff());
        nbt.putBoolean("HasHarvestReceipt", hasHarvestReceipt);
        nbt.putLong("HarvestSeed", harvestSeed);
        nbt.putLong("HarvestUnits", harvestUnits);
        nbt.putInt("FisherySlot", slot);
        nbt.putBoolean("CatchClaimed", claimedCatch);
        nbt.putLong("ClaimedTrip", lastClaimedSeed);
        nbt.putBoolean("SkiffDocked", docked());
        nbt.putBoolean("SkiffFishing", fishing());
        nbt.putFloat("SkiffWheel", dataTracker.get(WHEEL));
        nbt.putFloat("SkiffRod", dataTracker.get(ROD));
        nbt.putFloat("SkiffCatchLift", dataTracker.get(CATCH_LIFT));
        nbt.putInt("SkiffCatchPulse", dataTracker.get(CATCH_PULSE));
        nbt.putInt("ReleasedEmptyTicks", emptyReleasedTicks);
        nbt.putInt("CollisionAge", dataTracker.get(COLLISION_AGE));
        nbt.putInt("CollisionVariant", collisionVariant());
        nbt.putInt("CollisionSide", collisionSide());
        nbt.putInt("CollisionCooldown", collisionCooldown);
        nbt.putDouble("RouteOffsetX", routeOffset.x);
        nbt.putDouble("RouteOffsetZ", routeOffset.z);
        nbt.putDouble("BumpX", bumpVelocity.x);
        nbt.putDouble("BumpZ", bumpVelocity.z);
        nbt.putBoolean("Moored", dataTracker.get(MOORED));
        nbt.putInt("MooringFacing", dataTracker.get(MOORING_FACING));
        nbt.putBoolean("RecoveringBerth", recoveringBerth);
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        cargo.clear();
        Inventories.readNbt(nbt, cargo, getRegistryManager());
        social.read(nbt);
        crew.read(nbt);
        cargoOrigins = null;
        modules.clear();
        if (nbt.contains("TransportModules", NbtElement.COMPOUND_TYPE))
            Inventories.readNbt(nbt.getCompound("TransportModules"), modules, getRegistryManager());
        // 1.25 used the fishing entity ID for all delivery boats. Retain their UUID, crew,
        // cargo and receipts while adopting the transport hull/menu, without replacing an entity.
        dataTracker.set(
                TRANSPORT,
                getType() == FisheryEntities.TRANSPORT_SKIFF
                        || nbt.getBoolean("TransportSkiff")
                        || nbt.getBoolean("DeliverySkiff"));
        if (isTransportSkiff() && nbt.contains("DeliveryCargoOrigins", NbtElement.LIST_TYPE)) {
            cargoOrigins = new DeliveryCargoLedger(TransportSkiffModules.MAX_CARGO_SLOTS);
            cargoOrigins.read(
                    nbt.getList("DeliveryCargoOrigins", NbtElement.COMPOUND_TYPE), this, getRegistryManager());
        }
        ItemStack pennant = nbt.contains("RiverkeeperPennant", NbtElement.COMPOUND_TYPE)
                ? ItemStack.fromNbt(getRegistryManager(), nbt.getCompound("RiverkeeperPennant"))
                        .orElse(ItemStack.EMPTY)
                : ItemStack.EMPTY;
        dataTracker.set(
                PENNANT, pennant.isOf(RiverkeeperPennants.BOAT_PENNANT) ? pennant.copyWithCount(1) : ItemStack.EMPTY);
        lastHandoverReceipt = nbt.containsUuid("LastHandoverReceipt") ? nbt.getUuid("LastHandoverReceipt") : null;
        lastReceivedCargoReceipt =
                nbt.containsUuid("LastReceivedCargoReceipt") ? nbt.getUuid("LastReceivedCargoReceipt") : null;
        lastReceivedCargoSample = nbt.contains("LastReceivedCargoSample", NbtElement.COMPOUND_TYPE)
                ? ItemStack.fromNbt(getRegistryManager(), nbt.getCompound("LastReceivedCargoSample"))
                        .orElse(ItemStack.EMPTY)
                : ItemStack.EMPTY;
        lastReceivedCargoCount =
                Math.clamp(nbt.getInt("LastReceivedCargoCount"), 0, TransportSkiffModules.MAX_CARGO_SLOTS * 64);
        if (lastReceivedCargoSample.isEmpty() || lastReceivedCargoCount == 0) lastReceivedCargoReceipt = null;
        owner = nbt.contains("FisheryOwner", NbtElement.LONG_TYPE)
                ? BlockPos.fromLong(nbt.getLong("FisheryOwner"))
                : null;
        berth = nbt.contains("FisheryBerth", NbtElement.LONG_TYPE)
                ? BlockPos.fromLong(nbt.getLong("FisheryBerth"))
                : null;
        fleet = nbt.containsUuid("FisheryFleet") ? nbt.getUuid("FisheryFleet") : null;
        dataTracker.set(HAS_CREW, !nbt.contains("HasCrew") || nbt.getBoolean("HasCrew"));
        dataTracker.set(DELIVERY, nbt.getBoolean("DeliverySkiff"));
        hasHarvestReceipt = nbt.getBoolean("HasHarvestReceipt");
        harvestSeed = nbt.getLong("HarvestSeed");
        harvestUnits = Math.clamp(nbt.getLong("HarvestUnits"), 0, FisheryPolicy.MAX_TRIP_UNITS);
        slot = Math.clamp(nbt.getInt("FisherySlot"), 0, 4);
        claimedCatch = nbt.getBoolean("CatchClaimed");
        lastClaimedSeed = nbt.getLong("ClaimedTrip");
        dataTracker.set(DOCKED, nbt.getBoolean("SkiffDocked"));
        dataTracker.set(FISHING, nbt.getBoolean("SkiffFishing"));
        dataTracker.set(WHEEL, finite(nbt.getFloat("SkiffWheel"), 0));
        dataTracker.set(ROD, finite(nbt.getFloat("SkiffRod"), 18));
        dataTracker.set(CATCH_LIFT, MathHelper.clamp(finite(nbt.getFloat("SkiffCatchLift"), 0), 0, 1));
        dataTracker.set(CATCH_PULSE, Math.clamp(nbt.getInt("SkiffCatchPulse"), 0, 32));
        previousCatchPulse = dataTracker.get(CATCH_PULSE);
        previousWheel = dataTracker.get(WHEEL);
        previousRod = dataTracker.get(ROD);
        previousCatchLift = dataTracker.get(CATCH_LIFT);
        missingOwnerTicks = 0;
        emptyReleasedTicks = Math.clamp(nbt.getInt("ReleasedEmptyTicks"), 0, 600);
        dataTracker.set(COLLISION_VARIANT, Math.clamp(nbt.getInt("CollisionVariant"), 0, 3));
        dataTracker.set(COLLISION_SIDE, nbt.getInt("CollisionSide") < 0 ? -1 : 1);
        dataTracker.set(
                COLLISION_AGE, nbt.contains("CollisionAge") ? Math.clamp(nbt.getInt("CollisionAge"), 0, 100) : 100);
        previousCollisionAge = dataTracker.get(COLLISION_AGE);
        collisionCooldown = Math.clamp(nbt.getInt("CollisionCooldown"), 0, 150);
        routeOffset = boundedVector(nbt.getDouble("RouteOffsetX"), nbt.getDouble("RouteOffsetZ"), MAX_CLEARANCE_OFFSET);
        bumpVelocity = boundedVector(nbt.getDouble("BumpX"), nbt.getDouble("BumpZ"), .10);
        dataTracker.set(MOORING_BERTH, berth == null ? BlockPos.ORIGIN : berth);
        Direction front = Direction.byId(nbt.getInt("MooringFacing"));
        dataTracker.set(MOORING_FACING, front.getAxis().isHorizontal() ? front.getId() : Direction.NORTH.getId());
        dataTracker.set(MOORING_SIDE, (slot & 1) == 0 ? -1 : 1);
        dataTracker.set(MOORED, berth != null && owner != null && docked() && nbt.getBoolean("Moored"));
        recoveringBerth = owner != null && berth != null && nbt.getBoolean("RecoveringBerth");
        clearancePath = List.of();
        clearanceIndex = 0;
        clearanceRetry = 0;
        audioPosition = null;
        animationAudio.reset();
        setPersistent();
        setAiDisabled(true);
        setNoGravity(true);
        markDirty();
    }

    private static Vec3d boundedVector(double x, double z, double maximum) {
        if (!Double.isFinite(x) || !Double.isFinite(z)) return Vec3d.ZERO;
        Vec3d result = new Vec3d(x, 0, z);
        return result.horizontalLengthSquared() <= maximum * maximum
                ? result
                : result.normalize().multiply(maximum);
    }
}
