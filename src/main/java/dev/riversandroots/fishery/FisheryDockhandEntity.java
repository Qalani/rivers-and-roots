package dev.riversandroots.fishery;

import dev.riversandroots.performance.AiWorkBudget;
import dev.riversandroots.sound.RiverSounds;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/** A small clockwork dock worker. Every carried fish is an actual removed inventory stack. */
public final class FisheryDockhandEntity extends PathAwareEntity {
    public static final int IDLE = 0, WALKING = 1, COLLECTING = 2, RETURNING = 3, UNLOADING = 4;
    private static final double WALK_SPEED = .028;
    private static final int UNLOAD_TICKS = 20, CARRY_LIMIT = 16;
    private static final TrackedData<Integer> ACTIVITY =
            DataTracker.registerData(FisheryDockhandEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<ItemStack> CARGO =
            DataTracker.registerData(FisheryDockhandEntity.class, TrackedDataHandlerRegistry.ITEM_STACK);
    private static final TrackedData<Boolean> WALKING_NOW =
            DataTracker.registerData(FisheryDockhandEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> HANDOVER_GIVING =
            DataTracker.registerData(FisheryDockhandEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    /** Set for a Porter Hut Cogling, so the client draws its walking carry poses. */
    private static final TrackedData<Boolean> PORTER =
            DataTracker.registerData(FisheryDockhandEntity.class, TrackedDataHandlerRegistry.BOOLEAN);

    private static final FisherySocialState.Keys SOCIAL = FisherySocialState.register(FisheryDockhandEntity.class);
    private final FisherySocialState social = new FisherySocialState(this, SOCIAL);
    private static final FisheryCrewIdentity.Keys CREW = FisheryCrewIdentity.register(FisheryDockhandEntity.class);
    private final FisheryCrewIdentity crew = new FisheryCrewIdentity(this, CREW);

    @Nullable
    private UUID handoverReceipt;

    private ItemStack offeredFish = ItemStack.EMPTY;
    private boolean handoverTaken, handoverPair;
    private int handoverSourceSlot, handoverVariant, handoverBoatVariant;
    private int arrivalGreetingType, arrivalGreetingTicks;
    private boolean arrivalGreetingDone;
    @Nullable
    private BlockPos owner, berth;
    @Nullable
    private UUID fleet, targetBoat;
    private int waypoint, actionTicks, missingOwnerTicks;
    private boolean deliveryWorker, deliveryWalking, deliveryEdge;
    private boolean crewReturned;

    @Nullable
    private UUID deliveryReservation;

    @Nullable
    private UUID settledDeliveryReceipt;

    @Nullable
    private UUID deliveryCargoOrigin;

    private final LinkedHashMap<UUID, Integer> pickupCargoOrigins = new LinkedHashMap<>();
    private long deliveryLeaseUntil;
    private int deliveryBlockedTicks;
    /** Idle gestures: the same world-clock plan on both sides; the client fades poses, the server voices them. */
    private final FisheryIdleAnimation.Clock idleClock = new FisheryIdleAnimation.Clock();

    @Nullable
    private CarrierPorter porter;

    private final PathWear.Tracker wear = new PathWear.Tracker();

    public FisheryDockhandEntity(EntityType<? extends PathAwareEntity> type, World world) {
        super(type, world);
        setPersistent();
        setAiDisabled(true);
        setNoGravity(true);
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 12)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, .1)
                .add(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE, 1);
    }

    @Override
    protected void initGoals() {}

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(ACTIVITY, IDLE);
        builder.add(CARGO, ItemStack.EMPTY);
        builder.add(WALKING_NOW, false);
        builder.add(HANDOVER_GIVING, false);
        builder.add(PORTER, false);
        SOCIAL.initialize(builder);
        CREW.initialize(builder);
    }

    @Override
    public void travel(Vec3d movementInput) {
        setVelocity(Vec3d.ZERO);
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isPushedByFluids() {
        return false;
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Nullable
    public BlockPos ownerPos() {
        return owner;
    }

    @Nullable
    public UUID fleetId() {
        return fleet;
    }

    public int activity() {
        return dataTracker.get(ACTIVITY);
    }

    public boolean walkingNow() {
        return dataTracker.get(WALKING_NOW);
    }

    public boolean hasCargo() {
        return !dataTracker.get(CARGO).isEmpty();
    }

    public ItemStack carriedStack() {
        return dataTracker.get(CARGO).copy();
    }

    public boolean isBusy() {
        return activity() != IDLE || hasCargo();
    }

    /** Standing about with nothing to carry, say or fetch: free to yawn, stretch or tap a foot. */
    public boolean idleForGestures() {
        return isAlive() && activity() == IDLE && !hasCargo() && !social.active() && !walkingNow() && hurtTime == 0;
    }

    public FisheryIdleAnimation.Clock idleClock() {
        return idleClock;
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
        return crew == null
                ? super.getDefaultName()
                : Text.translatable("crew.riversandroots.dockhand_name", getCrewNickname());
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

    public boolean handoverGiving() {
        return dataTracker.get(HANDOVER_GIVING);
    }

    public boolean isDeliveryWorker() {
        return deliveryWorker;
    }

    /** True for a Porter Hut Cogling, on both sides. */
    public boolean isPorter() {
        return dataTracker.get(PORTER);
    }

    /** The server-side trip of a Porter Hut Cogling, or null for any other Cogling. */
    @Nullable
    public CarrierPorter porter() {
        return porter;
    }

    /** Binds a newly hired Porter Hut Cogling and stands it on the doorstep. */
    public void bindPorter(BlockPos hut, UUID generation, int slot, Vec3d home) {
        owner = hut.toImmutable();
        fleet = generation;
        deliveryWorker = false;
        porter = new CarrierPorter(owner, generation, slot);
        dataTracker.set(PORTER, true);
        setPersistent();
        setPosition(home);
    }

    void carry(ItemStack stack) {
        setCargo(stack);
    }

    void act(int state) {
        setActivity(state);
    }

    void turnTo(Vec3d target) {
        face(target);
    }

    /** One walking step for a porter: moves, faces the way ahead and patters. */
    void stepTo(Vec3d next, Vec3d look) {
        double moved = next.squaredDistanceTo(getPos());
        face(look);
        setPosition(next);
        dataTracker.set(WALKING_NOW, true);
        social.audio().footstep(moved);
    }

    FisheryCrewAudio audio() {
        return social.audio();
    }

    boolean readyForSocial() {
        return isAlive() && owner != null && !isBusy() && hurtTime == 0 && social.ready();
    }

    /** Called once for a newly created worker. A restored worker keeps its position and its cargo. */
    public void bindOwner(BlockPos ownerPos, UUID stationId) {
        boolean newlyBound = owner == null;
        owner = ownerPos.toImmutable();
        fleet = stationId;
        setPersistent();
        if (newlyBound
                && FisheryUpgrades.loaded(getWorld(), owner)
                && getWorld().getBlockState(owner).getBlock() instanceof SustainableFisheryBlock) {
            BlockState state = getWorld().getBlockState(owner);
            setPosition(homePosition(owner, state));
            setYaw(state.get(SustainableFisheryBlock.FACING).asRotation());
            setBodyYaw(getYaw());
            setHeadYaw(getYaw());
        }
    }

    /** The crafted worker retains its saved personality, nickname and optional player name. */
    public void applyCrewItem(ItemStack stack) {
        crew.read(RiverCrewItem.identity(stack));
        if (stack.contains(net.minecraft.component.DataComponentTypes.CUSTOM_NAME))
            setCustomName(stack.get(net.minecraft.component.DataComponentTypes.CUSTOM_NAME));
        crew.ensure();
    }

    public void bindDelivery(BlockPos ownerPos, UUID generation) {
        bindDelivery(ownerPos, generation, Vec3d.of(ownerPos).add(.5, 1.126, .5));
    }

    /** Binds a stop's worker, standing a newly hired one at the centre of that stop's own deck. */
    public void bindDelivery(BlockPos ownerPos, UUID generation, Vec3d home) {
        boolean fresh = owner == null;
        owner = ownerPos.toImmutable();
        fleet = generation;
        deliveryWorker = true;
        setPersistent();
        setAiDisabled(true);
        setNoGravity(true);
        if (fresh) setPosition(home);
    }

    boolean reserveDelivery(UUID boat) {
        if (!deliveryWorker || !isAlive() || hurtTime > 0 || getWorld().isClient) return false;
        if (deliveryReservation != null
                && !deliveryReservation.equals(boat)
                && getWorld().getTime() <= deliveryLeaseUntil) return false;
        deliveryReservation = boat;
        deliveryLeaseUntil = getWorld().getTime() + 80;
        return true;
    }

    void releaseDelivery(UUID boat) {
        if (deliveryReservation == null || !deliveryReservation.equals(boat)) return;
        deliveryReservation = null;
        deliveryBlockedTicks = 0;
        social.interrupt();
        dataTracker.set(HANDOVER_GIVING, false);
        deliveryGoTo(false);
    }

    boolean deliveryReserved() {
        return deliveryReservation != null && getWorld().getTime() <= deliveryLeaseUntil;
    }

    boolean deliveryPathBlocked() {
        return deliveryBlockedTicks >= 40;
    }

    boolean deliveryAt(boolean edge) {
        if (owner == null || !(getWorld() instanceof ServerWorld server)) return false;
        var landing = RiverDeliveryLandingBlockEntity.loaded(server, owner);
        return landing != null
                && getPos().squaredDistanceTo(landing.workerPosition(edge, deliveryReservation)) < .025 * .025;
    }

    void deliveryGoTo(boolean edge) {
        deliveryWalking = true;
        deliveryEdge = edge;
        setActivity(edge ? WALKING : RETURNING);
    }

    void deliveryHold(int activity, boolean giving) {
        deliveryWalking = false;
        setActivity(activity);
        dataTracker.set(HANDOVER_GIVING, giving);
    }

    void setDeliveryCargo(ItemStack stack) {
        deliveryCargoOrigin = null;
        pickupCargoOrigins.clear();
        setCargo(stack);
    }

    void setReceivedDeliveryCargo(ItemStack stack, @Nullable UUID origin) {
        pickupCargoOrigins.clear();
        setCargo(stack);
        deliveryCargoOrigin = stack.isEmpty() ? null : origin;
    }

    void setPickedUpCargo(ItemStack stack, Map<UUID, Integer> origins) {
        setDeliveryCargo(stack);
        int remaining = stack.getCount();
        for (var entry : origins.entrySet()) {
            int amount = Math.clamp(entry.getValue(), 0, remaining);
            if (amount > 0) {
                pickupCargoOrigins.put(entry.getKey(), amount);
                remaining -= amount;
            }
            if (remaining <= 0) break;
        }
    }

    Map<UUID, Integer> pickupCargoOrigins() {
        return new LinkedHashMap<>(pickupCargoOrigins);
    }

    private void debitPickupOrigins(int count) {
        for (var iterator = pickupCargoOrigins.entrySet().iterator(); iterator.hasNext() && count > 0; ) {
            var entry = iterator.next();
            int taken = Math.min(count, entry.getValue());
            count -= taken;
            if (taken == entry.getValue()) iterator.remove();
            else entry.setValue(entry.getValue() - taken);
        }
    }

    @Nullable
    UUID deliveryCargoOrigin() {
        return deliveryCargoOrigin;
    }

    void retainDeliveryCargo(ItemStack stack) {
        setCargo(stack);
    }
    /** Reconcile the receiver's accepted count once, including a replayed loading contact. */
    void settleDeliveryGiving(UUID receipt, ItemStack offered, int accepted) {
        if (receipt == null || accepted <= 0 || receipt.equals(settledDeliveryReceipt)) return;
        ItemStack carried = carriedStack();
        if (!carried.isEmpty() && ItemStack.areItemsAndComponentsEqual(carried, offered)) {
            int given = Math.min(accepted, carried.getCount());
            debitPickupOrigins(given);
            carried.decrement(given);
            setCargo(carried);
        }
        settledDeliveryReceipt = receipt;
    }

    void deliveryFace(Vec3d target) {
        face(target);
    }

    boolean deliveryContactClear(FisherySkiffEntity skiff) {
        if (!(getWorld() instanceof ServerWorld world)
                || !isAlive()
                || !skiff.isAlive()
                || !skiff.hasCrew()
                || !skiff.docked()
                || skiff.collisionActive()
                || hurtTime > 0
                || skiff.hurtTime > 0
                || squaredDistanceTo(skiff) > .9 * .9) return false;
        Vec3d from = getPos().add(0, .15, 0), to = skiff.getPos().add(0, .31, 0);
        for (int x = MathHelper.floor(Math.min(from.x, to.x)) >> 4;
                x <= MathHelper.floor(Math.max(from.x, to.x)) >> 4;
                x++)
            for (int z = MathHelper.floor(Math.min(from.z, to.z)) >> 4;
                    z <= MathHelper.floor(Math.max(from.z, to.z)) >> 4;
                    z++) if (world.getChunkManager().getWorldChunk(x, z) == null) return false;
        boolean clear = world.raycast(new RaycastContext(
                                from, to, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, this))
                        .getType()
                == HitResult.Type.MISS;
        deliveryBlockedTicks = clear ? 0 : Math.min(80, deliveryBlockedTicks + 1);
        return clear;
    }

    /** The entrance lip clears the central catch barrel and sits on the landing's bank step. */
    public static Vec3d homePosition(BlockPos core, BlockState state) {
        Direction front = state.get(SustainableFisheryBlock.FACING);
        return Vec3d.of(core).add(.5 + front.getOffsetX() * .52, .1885, .5 + front.getOffsetZ() * .52);
    }

    /** Reservations hold only a boat identity; fish stay in that boat until the worker physically arrives. */
    public boolean offerCollection(FisherySkiffEntity skiff, BlockPos berthPos) {
        if (!(getWorld() instanceof ServerWorld world)
                || !isAlive()
                || isBusy()
                || owner == null
                || fleet == null
                || !owner.equals(skiff.ownerPos())
                || !fleet.equals(skiff.fleetId())
                || !skiff.docked()
                || skiff.collisionActive()
                || skiff.hurtTime > 0
                || !berthPos.equals(skiff.berthPos())
                || skiff.carriedFish().isEmpty()) return false;
        SustainableFisheryBlockEntity station = ownerStation(world);
        if (station == null
                || !connectedBerth(world, berthPos, station.getCachedState())
                || getPos().squaredDistanceTo(homePosition(owner, station.getCachedState())) > .12 * .12) return false;
        social.interrupt();
        skiff.socialState().interrupt();
        berth = berthPos.toImmutable();
        targetBoat = skiff.getUuid();
        waypoint = 1;
        actionTicks = 0;
        handoverReceipt = UUID.randomUUID();
        offeredFish = ItemStack.EMPTY;
        handoverTaken = false;
        arrivalGreetingType = skiff.getCrewPersonality().chooseSocial(random, true);
        arrivalGreetingTicks = 0;
        arrivalGreetingDone = false;
        handoverVariant = getCrewPersonality().chooseVariant(random);
        handoverBoatVariant = skiff.getCrewPersonality().replyVariant(random, handoverVariant);
        int greeting = getCrewPersonality().chooseGreeting(random);
        social.start(greeting, FisherySocialState.INITIATOR, handoverVariant, skiff, 300 + random.nextInt(300));
        skiff.socialState()
                .start(greeting, FisherySocialState.RESPONDER, handoverBoatVariant, this, 360 + random.nextInt(300));
        setActivity(WALKING);
        return true;
    }

    @Override
    public void tick() {
        crew.ensure();
        social.tick();
        setAir(getMaxAir());
        super.tick();
        setVelocity(Vec3d.ZERO);
        setAir(getMaxAir());
        tickIdleGestures();
        if (!(getWorld() instanceof ServerWorld world) || !isAlive()) return;
        dataTracker.set(WALKING_NOW, false);
        if (owner == null || fleet == null) return;
        // The worker never force-loads its owner. Pausing also preserves a mid-walk carried stack.
        if (!FisheryUpgrades.loaded(world, owner)) return;
        if (porter != null) {
            tickPorter(world);
            return;
        }
        if (deliveryWorker) {
            tickDeliveryWorker(world);
            return;
        }
        SustainableFisheryBlockEntity station = ownerStation(world);
        if (station == null || !station.ownsDockhand(getUuid())) {
            // Block entities and entities can finish loading on different ticks.
            if (++missingOwnerTicks >= 80) retireWithCargo();
            return;
        }
        missingOwnerTicks = 0;
        social.audio().idle(activity() == IDLE && !hasCargo() && !social.active() && hurtTime == 0);
        switch (activity()) {
            case WALKING -> {
                FisherySkiffEntity skiff = targetSkiff(world);
                if (!validTarget(skiff) || berth == null || !connectedBerth(world, berth, station.getCachedState())) {
                    beginReturn(station.getCachedState(), false);
                    return;
                }
                if (walkRoute(world, station.getCachedState(), false)) {
                    setActivity(COLLECTING);
                    actionTicks = 0;
                }
            }
            case COLLECTING -> {
                FisherySkiffEntity skiff = targetSkiff(world);
                if (!validTarget(skiff)
                        || skiff.collisionActive()
                        || skiff.hurtTime > 0
                        || hurtTime > 0
                        || berth == null
                        || !connectedBerth(world, berth, station.getCachedState())
                        || squaredDistanceTo(skiff) > .9 * .9) {
                    beginReturn(station.getCachedState(), true);
                    return;
                }
                face(skiff.getPos());
                if (!finishArrivalGreeting(skiff)) return;
                if (!ensureHandover(skiff)) {
                    beginReturn(station.getCachedState(), true);
                    return;
                }
                actionTicks++;
                if (!handoverTaken && actionTicks >= FisherySocialState.HANDOFF_CONTACT_TICK) {
                    if (!clearHandoverContact(world, skiff)) {
                        beginReturn(station.getCachedState(), true);
                        return;
                    }
                    if (hasCargo() || skiff.hasHandoverReceipt(handoverReceipt)) handoverTaken = true;
                    else {
                        ItemStack taken = skiff.transferHandover(handoverReceipt, offeredFish, CARRY_LIMIT);
                        if (taken.isEmpty()) {
                            beginReturn(station.getCachedState(), true);
                            return;
                        }
                        // The source inventory is debited before the receiver owns the same stack.
                        setCargo(taken);
                        handoverTaken = true;
                    }
                }
                updateHandover(skiff);
                if (actionTicks >= FisherySocialState.HANDOFF_DURATION) beginReturn(station.getCachedState(), true);
            }
            case RETURNING -> {
                if (walkRoute(world, station.getCachedState(), true)) {
                    setActivity(UNLOADING);
                    actionTicks = 0;
                }
            }
            case UNLOADING -> {
                Vec3d home = homePosition(owner, station.getCachedState());
                if (getPos().squaredDistanceTo(home) > .14 * .14) return;
                face(Vec3d.ofCenter(owner));
                social.audio().unloading(++actionTicks);
                if (actionTicks < UNLOAD_TICKS) return;
                actionTicks = 0;
                if (hasCargo()) {
                    int before = carriedStack().getCount();
                    setCargo(station.acceptDockhandCatch(carriedStack()));
                    social.audio().delivered(before - carriedStack().getCount());
                }
                // Full storage leaves the same real stack in the worker's arms for a later attempt.
                if (!hasCargo()) {
                    setActivity(IDLE);
                    targetBoat = null;
                    berth = null;
                    waypoint = 0;
                    handoverReceipt = null;
                    offeredFish = ItemStack.EMPTY;
                    handoverTaken = false;
                }
            }
            default -> {
                // Restored cargo can never be discarded just because its old animation state was idle.
                if (hasCargo()) {
                    setActivity(UNLOADING);
                    actionTicks = 0;
                } else if (readyForSocial()
                        && AiWorkBudget.isDecisionTick(world, getUuid(), 80)
                        && getCrewPersonality().noticesSomeone(random, true)) {
                    var boats = station.loadedSkiffs().stream()
                            .filter(boat -> boat.readyForSocial() && squaredDistanceTo(boat) <= 25)
                            .toList();
                    if (!boats.isEmpty())
                        boats.get(random.nextInt(boats.size()))
                                .beginSocialWith(this, getCrewPersonality().chooseSocial(random, false));
                }
            }
        }
    }

    private void tickIdleGestures() {
        World world = getWorld();
        long time = world.getTime();
        idleClock.tick(
                getUuid(),
                time,
                idleForGestures(),
                getCrewPersonality(),
                world.getTimeOfDay(),
                world.hasRain(getBlockPos().up()),
                world.isClient);
        var moment = idleClock.moment(getUuid(), time, 0);
        if (!moment.active()) return;
        int elapsed = (int) moment.elapsed();
        if (world.isClient) {
            if (FisheryIdleAnimation.humNote(moment.fidget(), elapsed) && !isInvisible())
                world.addParticle(
                        ParticleTypes.NOTE,
                        getX(),
                        getY() + .62,
                        getZ(),
                        FisheryCrewAudio.variation(getUuid(), time, 25) / 24.0,
                        0,
                        0);
            if (moment.fidget() == FisheryIdleAnimation.SNEEZE
                    && elapsed == FisheryIdleAnimation.SNEEZE_TICK
                    && !isInvisible()) {
                // Atchoo: a little puff of dust in front of the copper face.
                double fx = -Math.sin(Math.toRadians(getYaw())), fz = Math.cos(Math.toRadians(getYaw()));
                for (int i = 0; i < 3; i++)
                    world.addParticle(
                            ParticleTypes.CLOUD,
                            getX() + fx * .18,
                            getY() + .42,
                            getZ() + fz * .18,
                            fx * .03 + (i - 1) * .008,
                            .006,
                            fz * .03 + (i - 1) * .008);
            }
        } else social.audio().idleGesture(FisheryIdleAnimation.cue(moment.fidget(), moment.variant(), elapsed));
    }

    private void tickPorter(ServerWorld world) {
        var hut = CarrierHutBlockEntity.loaded(world, owner);
        if (hut == null || !fleet.equals(hut.generationId()) || !hut.ownsPorter(getUuid())) {
            if (++missingOwnerTicks >= 80) retireWithCargo();
            return;
        }
        missingOwnerTicks = 0;
        porter.tick(world, this, hut);
        // Out on a trip, a porter's feet wear footprints into the footpath; doorstep shuffling does not count.
        if (porter.atHome()) wear.reset();
        else wear.moved(world, getPos(), .05, PathWearBlock.Kind.FOOTPRINTS);
        social.audio().idle(activity() == IDLE && !hasCargo() && !social.active() && hurtTime == 0);
    }

    private void tickDeliveryWorker(ServerWorld world) {
        var landing = RiverDeliveryLandingBlockEntity.loaded(world, owner);
        if (landing == null || !fleet.equals(landing.generationId()) || !landing.ownsDockhand(getUuid())) {
            if (++missingOwnerTicks >= 80) retireWithCargo();
            return;
        }
        missingOwnerTicks = 0;
        if (deliveryReservation != null && world.getTime() > deliveryLeaseUntil) {
            deliveryReservation = null;
            social.interrupt();
            dataTracker.set(HANDOVER_GIVING, false);
            deliveryGoTo(false);
        }
        if (deliveryReservation == null) landing.serviceUnreservedWorker(this);
        if (deliveryWalking) {
            Vec3d destination = landing.workerPosition(deliveryEdge, deliveryReservation);
            Vec3d target = deliveryWalkWaypoint(landing, destination), delta = target.subtract(getPos());
            double distance = delta.horizontalLength();
            if (distance < .016) {
                if (Math.abs(delta.y) < .025) {
                    deliveryWalking = false;
                    deliveryBlockedTicks = 0;
                    if (!hasCargo()) setActivity(IDLE);
                } else deliveryBlockedTicks = Math.min(80, deliveryBlockedTicks + 1);
            } else {
                Vec3d next = getPos().add(
                                delta.x / distance * Math.min(distance, WALK_SPEED),
                                0,
                                delta.z / distance * Math.min(distance, WALK_SPEED));
                Box box = getBoundingBox().offset(next.subtract(getPos()));
                boolean loaded = true;
                for (int x = MathHelper.floor(box.minX) >> 4; x <= MathHelper.floor(box.maxX) >> 4; x++)
                    for (int z = MathHelper.floor(box.minZ) >> 4; z <= MathHelper.floor(box.maxZ) >> 4; z++)
                        loaded &= world.getChunkManager().getWorldChunk(x, z) != null;
                if (loaded
                        && Math.abs(next.y - landing.workerPosition(false).y) < .15
                        && landing.workerSupported(next)
                        && world.isSpaceEmpty(this, box)) {
                    double moved = next.squaredDistanceTo(getPos());
                    face(target);
                    setPosition(next);
                    dataTracker.set(WALKING_NOW, true);
                    social.audio().footstep(moved);
                    deliveryBlockedTicks = 0;
                } else deliveryBlockedTicks = Math.min(80, deliveryBlockedTicks + 1);
            }
        }
        social.audio().idle(activity() == IDLE && !hasCargo() && !social.active() && hurtTime == 0);
    }

    /** Cross connected deck centres before approaching a berth; diagonals hit the corner mooring posts. */
    private Vec3d deliveryWalkWaypoint(RiverDeliveryLandingBlockEntity landing, Vec3d destination) {
        Vec3d centre = landing.workerPosition(false);
        Direction front = landing.launchFacing();
        double dx = destination.x - getX(), dz = destination.z - getZ();
        double lateral = Math.abs(dx * front.getOffsetZ() - dz * front.getOffsetX());
        if (lateral < .016) return destination;
        double forward = (getX() - centre.x) * front.getOffsetX() + (getZ() - centre.z) * front.getOffsetZ();
        if (Math.abs(forward) >= .016)
            return getPos().add(-forward * front.getOffsetX(), 0, -forward * front.getOffsetZ());
        return new Vec3d(
                front.getOffsetX() == 0 ? destination.x : centre.x,
                destination.y,
                front.getOffsetZ() == 0 ? destination.z : centre.z);
    }

    /** A once-per-arrival chat happens within speaking distance, before anyone offers the fish. */
    private boolean finishArrivalGreeting(FisherySkiffEntity skiff) {
        if (arrivalGreetingDone) return true;
        if (arrivalGreetingType < FisherySocialState.WAVE || arrivalGreetingType > FisherySocialState.SHOW_CATCH)
            arrivalGreetingType = skiff.getCrewPersonality().chooseSocial(random, true);
        if (arrivalGreetingTicks == 0) {
            social.interrupt();
            skiff.socialState().interrupt();
            social.start(arrivalGreetingType, FisherySocialState.RESPONDER, handoverVariant, skiff, 300);
            skiff.socialState()
                    .start(arrivalGreetingType, FisherySocialState.INITIATOR, handoverBoatVariant, this, 420);
        }
        int duration = Math.max(
                FisherySocialState.duration(arrivalGreetingType, handoverVariant),
                FisherySocialState.duration(arrivalGreetingType, handoverBoatVariant));
        if (++arrivalGreetingTicks >= duration
                || arrivalGreetingTicks > 1 && !social.active() && !skiff.socialActive()) {
            arrivalGreetingDone = true;
            social.interrupt();
            return true;
        }
        return false;
    }

    private boolean ensureHandover(FisherySkiffEntity skiff) {
        if (handoverReceipt == null) handoverReceipt = UUID.randomUUID();
        if (offeredFish.isEmpty()) {
            if (handoverTaken) return false;
            offeredFish = skiff.carriedFish().copyWithCount(1);
            if (offeredFish.isEmpty()) return false;
            handoverSourceSlot = 0;
            handoverPair = !skiff.visibleCargoFish(1).isEmpty();
        }
        // A preview follows its current real owner; an interrupted offer cannot restart after withdrawal.
        if (handoverTaken
                ? !hasCargo() || !ItemStack.areItemsAndComponentsEqual(carriedStack(), offeredFish)
                : !skiff.hasHandoverFish(offeredFish)) return false;
        if (social.type() != FisherySocialState.HANDOFF
                || !social.pairedWith(skiff)
                || skiff.socialType() != FisherySocialState.HANDOFF
                || !skiff.socialState().pairedWith(this)) {
            social.interrupt();
            skiff.socialState().interrupt();
            social.start(FisherySocialState.HANDOFF, FisherySocialState.RESPONDER, handoverVariant, skiff, 300);
            skiff.socialState()
                    .start(FisherySocialState.HANDOFF, FisherySocialState.INITIATOR, handoverBoatVariant, this, 420);
            updateHandover(skiff);
        }
        return true;
    }

    private void updateHandover(FisherySkiffEntity skiff) {
        social.setHandover(offeredFish, handoverTaken, actionTicks, handoverSourceSlot, handoverPair);
        skiff.socialState().setHandover(offeredFish, handoverTaken, actionTicks, handoverSourceSlot, handoverPair);
    }

    private boolean clearHandoverContact(ServerWorld world, FisherySkiffEntity skiff) {
        if (!validTarget(skiff) || skiff.collisionActive() || squaredDistanceTo(skiff) > .9 * .9) return false;
        Vec3d from = getPos().add(0, .15, 0), to = skiff.getPos().add(0, .31, 0);
        for (int x = MathHelper.floor(Math.min(from.x, to.x)) >> 4;
                x <= (MathHelper.floor(Math.max(from.x, to.x)) >> 4);
                x++)
            for (int z = MathHelper.floor(Math.min(from.z, to.z)) >> 4;
                    z <= (MathHelper.floor(Math.max(from.z, to.z)) >> 4);
                    z++) if (world.getChunkManager().getWorldChunk(x, z) == null) return false;
        return world.raycast(new RaycastContext(
                                from, to, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, this))
                        .getType()
                == HitResult.Type.MISS;
    }

    @Nullable
    private SustainableFisheryBlockEntity ownerStation(ServerWorld world) {
        return owner != null
                        && fleet != null
                        && FisheryUpgrades.loaded(world, owner)
                        && world.getBlockEntity(owner) instanceof SustainableFisheryBlockEntity station
                        && fleet.equals(station.fleetId())
                ? station
                : null;
    }

    @Nullable
    private FisherySkiffEntity targetSkiff(ServerWorld world) {
        return targetBoat != null && world.getEntity(targetBoat) instanceof FisherySkiffEntity skiff ? skiff : null;
    }

    private boolean validTarget(@Nullable FisherySkiffEntity skiff) {
        return skiff != null
                && skiff.isAlive()
                && skiff.docked()
                && owner != null
                && owner.equals(skiff.ownerPos())
                && fleet != null
                && fleet.equals(skiff.fleetId())
                && berth != null
                && berth.equals(skiff.berthPos());
    }

    private boolean connectedBerth(ServerWorld world, BlockPos candidate, BlockState coreState) {
        return owner != null
                && FisheryUpgrades.berthPositions(world, owner, coreState).contains(candidate);
    }

    private List<Vec3d> route(BlockState state, boolean returning) {
        if (owner == null || berth == null) return List.of();
        Direction front = state.get(SustainableFisheryBlock.FACING);
        BlockPos landing = FisheryUpgrades.landingPosition(owner, state);
        List<Vec3d> points = new ArrayList<>();
        points.add(homePosition(owner, state));
        points.add(Vec3d.of(landing).add(.5 - front.getOffsetX() * .35, 1.1885, .5 - front.getOffsetZ() * .35));
        points.add(Vec3d.of(landing).add(.5, 1.126, .5));
        Vec3d destination = Vec3d.of(berth).add(.5, 1.126, .5);
        if (points.getLast().squaredDistanceTo(destination) > .001) points.add(destination);
        // Both feet remain supported by the broad deck while the operator reaches the boat.
        points.add(destination.add(front.getOffsetX() * .40, 0, front.getOffsetZ() * .40));
        if (returning) Collections.reverse(points);
        return points;
    }

    private void beginReturn(BlockState state, boolean atEndpoint) {
        social.interrupt();
        int size = route(state, false).size();
        waypoint = atEndpoint ? 1 : Math.clamp(size - waypoint, 1, Math.max(1, size - 1));
        actionTicks = 0;
        setActivity(RETURNING);
    }

    private boolean walkRoute(ServerWorld world, BlockState state, boolean returning) {
        List<Vec3d> points = route(state, returning);
        if (points.isEmpty()) return false;
        if (waypoint >= points.size()) return true;
        Vec3d target = points.get(Math.max(0, waypoint));
        Vec3d delta = target.subtract(getPos());
        double distance = Math.hypot(delta.x, delta.z);
        if (distance < .016) {
            waypoint++;
            return waypoint >= points.size();
        }
        Vec3d step = getPos().add(
                        delta.x / distance * Math.min(distance, WALK_SPEED),
                        0,
                        delta.z / distance * Math.min(distance, WALK_SPEED));
        Double floor = supportedFloor(world, step.x, step.z, state);
        if (floor == null) return false;
        Vec3d next = new Vec3d(step.x, floor + .001, step.z);
        if (Math.abs(next.y - getY()) > .15) return false;
        Box box = getBoundingBox().offset(next.subtract(getPos()));
        for (int x = MathHelper.floor(box.minX) >> 4; x <= (MathHelper.floor(box.maxX)) >> 4; x++)
            for (int z = MathHelper.floor(box.minZ) >> 4; z <= (MathHelper.floor(box.maxZ)) >> 4; z++)
                if (world.getChunkManager().getWorldChunk(x, z) == null) return false;
        if (!world.isSpaceEmpty(this, box)) return false;
        double distanceSquared = next.squaredDistanceTo(getPos());
        face(target);
        setPosition(next);
        dataTracker.set(WALKING_NOW, true);
        social.audio().footstep(distanceSquared);
        return false;
    }

    @Nullable
    private Double supportedFloor(ServerWorld world, double x, double z, BlockState coreState) {
        if (owner == null) return null;
        BlockPos below = BlockPos.ofFloored(x, owner.getY() - 1, z);
        if (below.getX() == owner.getX() && below.getZ() == owner.getZ()) below = owner;
        if (!FisheryUpgrades.loaded(world, below)) return null;
        BlockState state = world.getBlockState(below);
        if (!below.equals(owner) && !connectedBerth(world, below, coreState)) return null;
        double localX = x - below.getX(), localZ = z - below.getZ(), result = Double.NEGATIVE_INFINITY;
        double halfWidth = getWidth() * .5;
        boolean centralSupport = false;
        for (Box box : state.getCollisionShape(world, below).getBoundingBoxes()) {
            double y = below.getY() + box.maxY;
            if (y > owner.getY() + .3) continue;
            if (localX >= box.minX && localX <= box.maxX && localZ >= box.minZ && localZ <= box.maxZ)
                centralSupport = true;
            // Keep the trailing foot above the bank step until the whole body clears its edge.
            if (localX + halfWidth > box.minX
                    && localX - halfWidth < box.maxX
                    && localZ + halfWidth > box.minZ
                    && localZ - halfWidth < box.maxZ) result = Math.max(result, y);
        }
        return centralSupport && Double.isFinite(result) ? result : null;
    }

    private void face(Vec3d target) {
        Vec3d d = target.subtract(getPos());
        if (d.horizontalLengthSquared() < .00001) return;
        float wanted = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        setYaw(MathHelper.stepUnwrappedAngleTowards(getYaw(), wanted, 10));
        setHeadYaw(getYaw());
        setBodyYaw(getYaw());
    }

    private void setCargo(ItemStack stack) {
        dataTracker.set(CARGO, stack.isEmpty() ? ItemStack.EMPTY : stack.copy());
        if (stack.isEmpty()) {
            deliveryCargoOrigin = null;
            pickupCargoOrigins.clear();
        }
    }

    private void setActivity(int state) {
        dataTracker.set(ACTIVITY, state);
    }

    /** An interrupted worker remains an accessible source of its real carried fish. */
    @Override
    protected ActionResult interactMob(PlayerEntity player, Hand hand) {
        if (player.isSneaking() && player.getStackInHand(hand).isEmpty()) {
            if (!getWorld().isClient) {
                player.sendMessage(crew.description(), true);
                social.audio().play(FisheryCrewAudio.Cue.GREETING, .22F, false);
            }
            return ActionResult.success(getWorld().isClient);
        }
        if (!getWorld().isClient) {
            if (hasCargo()) {
                social.interrupt();
                if (activity() == COLLECTING && getWorld() instanceof ServerWorld server) {
                    var station = ownerStation(server);
                    if (station != null) beginReturn(station.getCachedState(), true);
                }
                ItemStack remaining = carriedStack();
                int before = remaining.getCount();
                player.getInventory().insertStack(remaining);
                debitPickupOrigins(before - remaining.getCount());
                setCargo(remaining);
                social.audio()
                        .play(hasCargo() ? FisheryCrewAudio.Cue.GRUMBLE : FisheryCrewAudio.Cue.HANDOVER, .23F, false);
                player.sendMessage(
                        Text.literal(
                                hasCargo()
                                        ? "Your inventory is full; I'm keeping this catch safe."
                                        : "Catch collected."),
                        true);
            } else {
                player.sendMessage(
                        Text.literal(getCrewNickname() + " · "
                                + getCrewPersonality().label() + " · " + Math.round(getHealth()) + "/12 health · "
                                + (porter != null
                                        ? isBusy() ? "Carrying for the hut." : "Waiting on the doorstep for cargo."
                                        : isBusy()
                                                ? "Collecting the boats' catches."
                                                : "Waiting for a returning skiff.")),
                        true);
                social.audio().play(FisheryCrewAudio.Cue.GREETING, .22F, false);
            }
        }
        return ActionResult.success(getWorld().isClient);
    }

    private void dropCargo() {
        ItemStack stack = carriedStack();
        setCargo(ItemStack.EMPTY);
        if (!getWorld().isClient && !stack.isEmpty()) dropStack(stack);
    }

    public void retireWithCargo() {
        if (isRemoved()) return;
        social.interrupt();
        dropCargo();
        if (isAlive() && !crewReturned && !getWorld().isClient) {
            crewReturned = true;
            dropStack(RiverCrewItem.createFor(this));
        }
        discard();
    }

    @Override
    public void onDeath(DamageSource source) {
        social.interrupt();
        dropCargo();
        super.onDeath(source);
    }

    @Override
    public boolean damage(DamageSource source, float amount) {
        boolean applied = super.damage(source, amount);
        if (applied && !getWorld().isClient) social.interrupt();
        return applied;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return RiverSounds.CREW_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return RiverSounds.CREW_HURT;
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
    public void playSound(SoundEvent sound, float volume, float pitch) {
        if (sound == RiverSounds.CREW_HURT) RiverSounds.playNativeVoice(this, sound, volume, pitch);
        else super.playSound(sound, volume, pitch);
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        social.write(nbt);
        crew.write(nbt);
        nbt.putBoolean("DeliveryWorker", deliveryWorker);
        if (porter != null) nbt.put("CarrierPorter", porter.write());
        nbt.putBoolean("DeliveryWalking", deliveryWalking);
        nbt.putBoolean("DeliveryEdge", deliveryEdge);
        nbt.putBoolean("CrewReturned", crewReturned);
        nbt.putBoolean("DeliveryGiving", handoverGiving());
        if (deliveryReservation != null) nbt.putUuid("DeliveryReservation", deliveryReservation);
        if (settledDeliveryReceipt != null) nbt.putUuid("SettledDeliveryReceipt", settledDeliveryReceipt);
        if (deliveryCargoOrigin != null && hasCargo()) nbt.putUuid("DeliveryCargoOrigin", deliveryCargoOrigin);
        if (!pickupCargoOrigins.isEmpty() && hasCargo()) {
            NbtList origins = new NbtList();
            for (var entry : pickupCargoOrigins.entrySet()) {
                NbtCompound n = new NbtCompound();
                n.putUuid("Generation", entry.getKey());
                n.putInt("Count", entry.getValue());
                origins.add(n);
            }
            nbt.put("DeliveryPickupOrigins", origins);
        }
        if (handoverReceipt != null) nbt.putUuid("HandoverReceipt", handoverReceipt);
        nbt.putBoolean("HandoverTaken", handoverTaken);
        nbt.putBoolean("HandoverPair", handoverPair);
        nbt.putInt("ArrivalGreetingType", arrivalGreetingType);
        nbt.putInt("ArrivalGreetingTicks", arrivalGreetingTicks);
        nbt.putBoolean("ArrivalGreetingDone", arrivalGreetingDone);
        nbt.putInt("HandoverSourceSlot", handoverSourceSlot);
        nbt.putInt("HandoverVariant", handoverVariant);
        nbt.putInt("HandoverBoatVariant", handoverBoatVariant);
        if (!offeredFish.isEmpty()) nbt.put("OfferedFish", offeredFish.encode(getRegistryManager()));
        if (owner != null) nbt.putLong("FisheryOwner", owner.asLong());
        if (fleet != null) nbt.putUuid("FisheryFleet", fleet);
        if (berth != null) nbt.putLong("CollectionBerth", berth.asLong());
        if (targetBoat != null) nbt.putUuid("CollectionBoat", targetBoat);
        nbt.putInt("DockhandPhase", activity());
        nbt.putInt("DockhandWaypoint", waypoint);
        nbt.putInt("DockhandAction", actionTicks);
        if (hasCargo()) nbt.put("CarriedCatch", carriedStack().encode(getRegistryManager()));
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        social.read(nbt);
        crew.read(nbt);
        deliveryWorker = nbt.getBoolean("DeliveryWorker");
        porter = nbt.contains("CarrierPorter", NbtElement.COMPOUND_TYPE)
                ? CarrierPorter.read(nbt.getCompound("CarrierPorter"))
                : null;
        dataTracker.set(PORTER, porter != null);
        deliveryWalking = nbt.getBoolean("DeliveryWalking");
        deliveryEdge = nbt.getBoolean("DeliveryEdge");
        crewReturned = nbt.getBoolean("CrewReturned");
        dataTracker.set(HANDOVER_GIVING, nbt.getBoolean("DeliveryGiving"));
        deliveryReservation = nbt.containsUuid("DeliveryReservation") ? nbt.getUuid("DeliveryReservation") : null;
        settledDeliveryReceipt =
                nbt.containsUuid("SettledDeliveryReceipt") ? nbt.getUuid("SettledDeliveryReceipt") : null;
        deliveryLeaseUntil = getWorld().getTime() + 80;
        handoverReceipt = nbt.containsUuid("HandoverReceipt") ? nbt.getUuid("HandoverReceipt") : null;
        handoverTaken = nbt.getBoolean("HandoverTaken");
        handoverPair = nbt.getBoolean("HandoverPair");
        arrivalGreetingType = Math.clamp(nbt.getInt("ArrivalGreetingType"), 0, 8);
        arrivalGreetingTicks = Math.clamp(nbt.getInt("ArrivalGreetingTicks"), 0, 108);
        arrivalGreetingDone =
                nbt.getBoolean("ArrivalGreetingDone") || handoverTaken || social.type() == FisherySocialState.HANDOFF;
        handoverSourceSlot = Math.clamp(nbt.getInt("HandoverSourceSlot"), 0, 1);
        handoverVariant = Math.floorMod(nbt.getInt("HandoverVariant"), 4);
        handoverBoatVariant = Math.floorMod(nbt.getInt("HandoverBoatVariant"), 4);
        offeredFish = nbt.contains("OfferedFish", NbtElement.COMPOUND_TYPE)
                ? ItemStack.fromNbt(getRegistryManager(), nbt.getCompound("OfferedFish"))
                        .orElse(ItemStack.EMPTY)
                : ItemStack.EMPTY;
        owner = nbt.contains("FisheryOwner", NbtElement.LONG_TYPE)
                ? BlockPos.fromLong(nbt.getLong("FisheryOwner"))
                : null;
        fleet = nbt.containsUuid("FisheryFleet") ? nbt.getUuid("FisheryFleet") : null;
        berth = nbt.contains("CollectionBerth", NbtElement.LONG_TYPE)
                ? BlockPos.fromLong(nbt.getLong("CollectionBerth"))
                : null;
        targetBoat = nbt.containsUuid("CollectionBoat") ? nbt.getUuid("CollectionBoat") : null;
        setActivity(Math.clamp(nbt.getInt("DockhandPhase"), IDLE, UNLOADING));
        waypoint = Math.clamp(nbt.getInt("DockhandWaypoint"), 0, 5);
        actionTicks = Math.clamp(nbt.getInt("DockhandAction"), 0, FisherySocialState.HANDOFF_DURATION);
        setCargo(
                nbt.contains("CarriedCatch", NbtElement.COMPOUND_TYPE)
                        ? ItemStack.fromNbt(getRegistryManager(), nbt.getCompound("CarriedCatch"))
                                .orElse(ItemStack.EMPTY)
                        : ItemStack.EMPTY);
        deliveryCargoOrigin =
                hasCargo() && nbt.containsUuid("DeliveryCargoOrigin") ? nbt.getUuid("DeliveryCargoOrigin") : null;
        pickupCargoOrigins.clear();
        NbtList origins = nbt.getList("DeliveryPickupOrigins", NbtElement.COMPOUND_TYPE);
        int remaining = carriedStack().getCount();
        for (int i = 0; i < Math.min(99, origins.size()) && remaining > 0; i++) {
            NbtCompound n = origins.getCompound(i);
            if (!n.containsUuid("Generation")) continue;
            int amount = Math.clamp(n.getInt("Count"), 0, remaining);
            if (amount > 0) {
                pickupCargoOrigins.merge(n.getUuid("Generation"), amount, Integer::sum);
                remaining -= amount;
            }
        }
        if (!pickupCargoOrigins.isEmpty()) deliveryCargoOrigin = null;
        if (berth != null
                && (owner == null
                        || Math.abs(berth.getY() - owner.getY()) != 1
                        || berth.getSquaredDistance(owner) > 10)) {
            berth = null;
            targetBoat = null;
            setActivity(IDLE);
        }
        setPersistent();
        setAiDisabled(true);
        setNoGravity(true);
    }
}
