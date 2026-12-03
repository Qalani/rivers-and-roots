package dev.riversandroots.vole;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.content.RiverkeeperEquipment;
import dev.riversandroots.entity.WetlandSpawnRules;
import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiWorkBudget;
import dev.riversandroots.performance.AiWorldRevision;
import dev.riversandroots.riverkeeper.ViewingHideBlock;
import dev.riversandroots.sound.RiverSounds;
import dev.riversandroots.sound.SoundCadence;
import dev.riversandroots.sound.WildlifeAnimationAudio;
import dev.riversandroots.sound.WildlifeSoundEffects;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.*;
import net.minecraft.entity.ai.control.AquaticMoveControl;
import net.minecraft.entity.ai.control.LookControl;
import net.minecraft.entity.ai.control.MoveControl;
import net.minecraft.entity.ai.pathing.*;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.particle.ItemStackParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.*;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;
import net.minecraft.world.WorldView;
import org.jetbrains.annotations.Nullable;

/** A shy, continuously moving bank animal with bounded decisions and real single-item ownership. */
public final class WaterVoleEntity extends AnimalEntity {
    public static final int IDLE = 0,
            SCURRYING = 1,
            SWIMMING = 2,
            PEEKING = 3,
            CARRYING = 4,
            NIBBLING = 5,
            HIDING = 6,
            FLEEING = 7;
    public static final TagKey<Item> FOOD = TagKey.of(RegistryKeys.ITEM, RiversAndRoots.id("water_vole_food"));
    private static final TrackedData<Integer> ACTIVITY =
            DataTracker.registerData(WaterVoleEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> PREVIOUS_ACTIVITY =
            DataTracker.registerData(WaterVoleEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> COAT =
            DataTracker.registerData(WaterVoleEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<ItemStack> FOOD_STACK =
            DataTracker.registerData(WaterVoleEntity.class, TrackedDataHandlerRegistry.ITEM_STACK);
    private static final List<BlockPos> HOME_OFFSETS = homeOffsets();
    private @Nullable BlockPos burrow, destination, mealSpot, plantTarget, homeSearchOrigin;
    private @Nullable UUID foodTarget;
    private @Nullable Vec3d frighteningPosition;
    private boolean coatChosen, clippedFood, returnInvalidFood, swimmingStraight;
    private int actionTicks,
            frightenedTicks,
            foodCooldown = 100,
            nextDecision,
            nextPath,
            routeStarted,
            routeProgressAt,
            homeSearchIndex,
            heldTicks,
            bankJumpAt = -20;
    private int animationTicks, previousAnimationTicks, lastActivity = IDLE;
    private final SoundCadence squeakCadence = new SoundCadence();
    private final WildlifeAnimationAudio animationAudio = new WildlifeAnimationAudio();
    private Vec3d routeProgress = Vec3d.ZERO;
    private final Map<BlockPos, Failure> failedDestinations = new LinkedHashMap<>();
    private @Nullable ServerWorld routeWorld;

    private record Failure(long revision, int retryAt) {}

    public WaterVoleEntity(EntityType<? extends AnimalEntity> type, World world) {
        super(type, world);
        moveControl = new VoleMoveControl(this);
        lookControl = new LookControl(this) {
            @Override
            protected boolean shouldStayHorizontal() {
                return !entity.isTouchingWater();
            }
        };
        setPathfindingPenalty(PathNodeType.WATER, 0);
        setPathfindingPenalty(PathNodeType.WATER_BORDER, 0);
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 8)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, .20)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 16)
                .add(EntityAttributes.GENERIC_STEP_HEIGHT, 1);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(ACTIVITY, IDLE);
        builder.add(PREVIOUS_ACTIVITY, IDLE);
        builder.add(COAT, 0);
        builder.add(FOOD_STACK, ItemStack.EMPTY);
    }

    @Override
    protected void initGoals() {}

    @Override
    protected EntityNavigation createNavigation(World world) {
        return new VoleNavigation(this, world);
    }

    @Override
    public boolean isBreedingItem(ItemStack stack) {
        return false;
    }

    @Override
    public @Nullable PassiveEntity createChild(ServerWorld world, PassiveEntity mate) {
        return WaterVoleContent.WATER_VOLE.create(world);
    }

    @Override
    public boolean canSpawn(WorldView world) {
        return WetlandSpawnRules.canOccupy(this, world);
    }

    @Override
    public boolean isPushedByFluids() {
        return false;
    }

    @Override
    public int getMaxAir() {
        return 600;
    }

    public int activity() {
        return dataTracker.get(ACTIVITY);
    }

    public int previousActivity() {
        return dataTracker.get(PREVIOUS_ACTIVITY);
    }

    public float activityTicks(float tickDelta) {
        return MathHelper.lerp(Math.clamp(tickDelta, 0, 1), previousAnimationTicks, animationTicks);
    }

    public int coatVariant() {
        return dataTracker.get(COAT);
    }

    public ItemStack carriedFood() {
        return dataTracker.get(FOOD_STACK);
    }

    public boolean isVoleSwimming() {
        return isTouchingWater();
    }

    public @Nullable BlockPos burrow() {
        return burrow;
    }

    public @Nullable BlockPos destination() {
        return destination;
    }

    public int remainingActionTicks() {
        return actionTicks;
    }

    public int frightenedTicks() {
        return frightenedTicks;
    }
    /** Actual food can be recovered once; a cosmetic clipping is never a newly created item drop. */
    public boolean isPlantClipping() {
        return clippedFood;
    }

    public static boolean isFood(ItemStack stack) {
        if (stack.isEmpty() || !stack.isIn(FOOD) || stack.contains(DataComponentTypes.BLOCK_ENTITY_DATA)) return false;
        var contents = stack.get(DataComponentTypes.CONTAINER);
        return contents == null || contents.streamNonEmpty().findAny().isEmpty();
    }

    private void activity(int next) {
        if (next == activity()) return;
        dataTracker.set(PREVIOUS_ACTIVITY, activity());
        dataTracker.set(ACTIVITY, next);
        previousAnimationTicks = animationTicks = 0;
        lastActivity = next;
    }

    @Override
    public void tick() {
        previousAnimationTicks = animationTicks;
        if (activity() != lastActivity) {
            lastActivity = activity();
            previousAnimationTicks = animationTicks = 0;
        }
        super.tick();
        animationTicks = Math.min(12000, animationTicks + 1);
        boolean moving = animationAudio.moved(getX(), getY(), getZ());
        if (!getWorld().isClient && isAlive() && !isAiDisabled()) {
            long cues = animationAudio.tick(
                    WildlifeAnimationAudio.Species.VOLE,
                    activity(),
                    age,
                    animationTicks,
                    getUuid().hashCode(),
                    isTouchingWater(),
                    moving,
                    false);
            WildlifeSoundEffects.vole(this, cues);
        }
        if (!getWorld().isClient
                && isAlive()
                && !isAiDisabled()
                && squeakCadence.due(age, getUuid(), 360, 440)
                && hurtTime == 0
                && frightenedTicks == 0
                && activity() != HIDING
                && activity() != NIBBLING
                && carriedFood().isEmpty()
                && !isSubmergedInWater())
            RiverSounds.playWildlife(this, RiverSounds.VOLE_SQUEAK, .14F, SoundCadence.pitch(getUuid(), 1.1F));
    }

    private boolean decisionDue(ServerWorld world, int interval) {
        return AiWorkBudget.isDecisionTick(world, getUuid(), interval);
    }

    @Override
    protected void mobTick() {
        super.mobTick();
        if (!(getWorld() instanceof ServerWorld world) || isAiDisabled()) return;
        if (routeWorld != world) {
            routeWorld = world;
            failedDestinations.clear();
            stopRoute();
        }
        if (!coatChosen) {
            dataTracker.set(COAT, Math.floorMod(getUuid().hashCode(), 3));
            coatChosen = true;
        }
        if (returnInvalidFood) {
            returnInvalidFood = false;
            releaseFood();
        }
        if (foodCooldown > 0) foodCooldown--;
        if (decisionDue(world, 20)) {
            if (burrow != null && WaterVoleHabitat.readable(world, burrow) && !validBurrow(world, burrow))
                burrow = null;
            PlayerEntity player = world.getClosestPlayer(this, 3.5);
            if (player != null
                    && !player.isCreative()
                    && !player.isSpectator()
                    && !player.isSneaking()
                    && !RiverkeeperEquipment.quietApproach(player)
                    && !ViewingHideBlock.isQuietlyWatchingFromHide(player)
                    && player.getVelocity().horizontalLengthSquared() > .005) frighten(player.getPos(), 100);
        }
        if (frightenedTicks > 0) {
            tickFlee(world);
            return;
        }
        if (!carriedFood().isEmpty()) {
            tickMeal(world);
            return;
        }
        if (foodTarget != null || plantTarget != null) {
            if (tickForage(world)) return;
        }
        if (activity() == HIDING || activity() == PEEKING) {
            if (isTouchingWater() || !isOnGround() || !WaterVoleHabitat.hasCover(world, getBlockPos())) {
                actionTicks = 0;
                activity(IDLE);
            } else if (actionTicks > 0) {
                getNavigation().stop();
                still();
                actionTicks--;
                return;
            } else {
                activity(IDLE);
                nextDecision = age + 10 + random.nextInt(30);
            }
        }
        if (destination != null) {
            if (arrived(destination)) {
                boolean sheltered = burrow != null && burrow.equals(destination);
                stopRoute();
                activity(
                        sheltered && random.nextBoolean()
                                ? HIDING
                                : WaterVoleHabitat.hasCover(world, getBlockPos()) ? PEEKING : IDLE);
                actionTicks = 35 + random.nextInt(66);
                nextDecision = age + actionTicks;
                return;
            }
            if (routeExpired()) {
                failDestination(world);
                nextDecision = age + 40;
                activity(IDLE);
            } else {
                navigate(world, destination, .8);
                activity(isTouchingWater() ? SWIMMING : SCURRYING);
                return;
            }
        }
        if (decisionDue(world, 40)) searchBurrow(world);
        if (age < nextDecision || !decisionDue(world, 20)) {
            activity(isTouchingWater() ? SWIMMING : IDLE);
            return;
        }
        nextDecision = age + 55 + random.nextInt(65);
        if (foodCooldown == 0 && seekFood(world)) return;
        BlockPos target = null;
        if (burrow != null && validBurrow(world, burrow) && random.nextInt(4) == 0) target = burrow;
        if (target == null && !isTouchingWater() && random.nextInt(4) == 0)
            target = WaterVoleHabitat.findSurfaceWater(world, getBlockPos(), 4, random);
        // Swimming, it makes for the nearest shore it can climb, covered banks first, rather than floating.
        if (target == null && isTouchingWater()) target = exit(world);
        if (target == null) target = WaterVoleHabitat.findCoveredBank(world, getBlockPos(), 5, random);
        // A vole already standing in good habitat still needs distinct destinations.
        if (target != null && arrived(target)) {
            for (int n = 0; n < 12; n++) {
                BlockPos alternative =
                        getBlockPos().add(random.nextInt(9) - 4, random.nextInt(3) - 1, random.nextInt(9) - 4);
                if (WaterVoleHabitat.isCoveredBank(world, alternative) && !arrived(alternative)) {
                    target = alternative;
                    break;
                }
            }
        }
        if (target != null && !arrived(target) && !temporarilyBlocked(world, target)) {
            startRoute(target);
            navigate(world, target, .8);
            activity(isTouchingWater() ? SWIMMING : SCURRYING);
        } else if (!isTouchingWater() && isOnGround()) {
            activity(PEEKING);
            actionTicks = 35 + random.nextInt(60);
        }
    }

    /** The nearest shore this swimming vole can climb onto, skipping any it recently failed to reach. */
    private @Nullable BlockPos exit(ServerWorld world) {
        return WaterVoleHabitat.findExit(world, getPos(), getBlockPos(), pos -> temporarilyBlocked(world, pos));
    }

    private boolean validBurrow(ServerWorld world, BlockPos pos) {
        if (!WaterVoleHabitat.readable(world, pos)) return false;
        BlockState state = world.getBlockState(pos);
        if (!WaterVoleBurrowBlock.usable(state) || !state.canPlaceAt(world, pos)) return false;
        BlockPos entrance = WaterVoleBurrowBlock.entrance(state, pos);
        return WaterVoleHabitat.isDryBank(world, entrance)
                && world.getEntitiesByClass(WaterVoleEntity.class, new Box(pos), e -> e != this && e.isAlive())
                        .isEmpty();
    }
    /** Twelve cells per scheduled search, never a full cube every animal tick. */
    private void searchBurrow(ServerWorld world) {
        if (burrow != null) return;
        if (homeSearchOrigin == null || homeSearchOrigin.getSquaredDistance(getBlockPos()) > 64) {
            homeSearchOrigin = getBlockPos();
            homeSearchIndex = 0;
        }
        for (int n = 0; n < 12; n++) {
            BlockPos candidate = homeSearchOrigin.add(HOME_OFFSETS.get(homeSearchIndex));
            homeSearchIndex = (homeSearchIndex + 1) % HOME_OFFSETS.size();
            if (validBurrow(world, candidate)) {
                burrow = candidate;
                return;
            }
        }
    }

    private static List<BlockPos> homeOffsets() {
        List<BlockPos> offsets = new ArrayList<>();
        for (int x = -4; x <= 4; x++)
            for (int z = -4; z <= 4; z++) for (int y = -1; y <= 1; y++) offsets.add(new BlockPos(x, y, z));
        offsets.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(BlockPos.ORIGIN)));
        return List.copyOf(offsets);
    }

    private boolean seekFood(ServerWorld world) {
        if (!world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)) return false;
        ItemEntity item = world
                .getEntitiesByClass(
                        ItemEntity.class,
                        getBoundingBox().expand(6, 2, 6),
                        e -> e.isAlive() && !e.cannotPickup() && isFood(e.getStack()))
                .stream()
                .filter(e -> !temporarilyBlocked(world, e.getBlockPos()))
                .min(Comparator.comparingDouble(this::squaredDistanceTo))
                .orElse(null);
        if (item != null) {
            foodTarget = item.getUuid();
            startRoute(item.getBlockPos());
            activity(SCURRYING);
            return true;
        }
        for (int n = 0; n < 16; n++) {
            BlockPos plant = getBlockPos().add(random.nextInt(7) - 3, random.nextInt(3) - 1, random.nextInt(7) - 3);
            if (WaterVoleHabitat.readable(world, plant)
                    && world.getBlockState(plant).isIn(WaterVoleHabitat.FORAGE)
                    && WaterVoleHabitat.isDryBank(world, plant)
                    && !temporarilyBlocked(world, plant)) {
                plantTarget = plant;
                startRoute(plant);
                activity(SCURRYING);
                return true;
            }
        }
        foodCooldown = 80 + random.nextInt(80);
        return false;
    }

    private boolean tickForage(ServerWorld world) {
        if (!world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)) {
            foodTarget = null;
            plantTarget = null;
            stopRoute();
            return false;
        }
        if (foodTarget != null) {
            ItemEntity item = world.getEntity(foodTarget) instanceof ItemEntity found ? found : null;
            if (item == null
                    || !item.isAlive()
                    || item.cannotPickup()
                    || !isFood(item.getStack())
                    || squaredDistanceTo(item) > 100
                    || temporarilyBlocked(world, item.getBlockPos())) {
                foodTarget = null;
                foodCooldown = 80;
                stopRoute();
                return false;
            }
            if (getBoundingBox().expand(.3, .25, .3).intersects(item.getBoundingBox())
                    && getVisibilityCache().canSee(item)) {
                ItemStack rest = item.getStack().copy(), one = rest.split(1);
                if (rest.isEmpty()) item.discard();
                else item.setStack(rest);
                carry(one, false);
                foodTarget = null;
                stopRoute();
                return true;
            }
            if (routeExpired()) {
                failDestination(world);
                foodTarget = null;
                foodCooldown = 80;
                return false;
            }
            if (destination == null || destination.getSquaredDistance(item.getBlockPos()) > 1)
                startRoute(item.getBlockPos());
            navigate(world, item.getBlockPos(), .85);
            activity(isTouchingWater() ? SWIMMING : SCURRYING);
            return true;
        }
        if (plantTarget != null) {
            if (!WaterVoleHabitat.readable(world, plantTarget)
                    || !world.getBlockState(plantTarget).isIn(WaterVoleHabitat.FORAGE)
                    || temporarilyBlocked(world, plantTarget)) {
                plantTarget = null;
                foodCooldown = 80;
                stopRoute();
                return false;
            }
            if (arrived(plantTarget)) {
                // This is a visible blade clipping, not a minted plant block. It has no recoverable drop.
                carry(new ItemStack(Items.SHORT_GRASS), true);
                plantTarget = null;
                stopRoute();
                return true;
            }
            if (routeExpired()) {
                failDestination(world);
                plantTarget = null;
                foodCooldown = 80;
                return false;
            }
            navigate(world, plantTarget, .8);
            activity(isTouchingWater() ? SWIMMING : SCURRYING);
            return true;
        }
        return false;
    }

    private void carry(ItemStack food, boolean clipping) {
        dataTracker.set(FOOD_STACK, food.copyWithCount(1));
        clippedFood = clipping;
        heldTicks = 0;
        actionTicks = 0;
        mealSpot = null;
        activity(CARRYING);
    }

    private void tickMeal(ServerWorld world) {
        heldTicks++;
        if (activity() == NIBBLING && isOnGround() && !isTouchingWater()) {
            getNavigation().stop();
            still();
            if (actionTicks > 0) {
                actionTicks--;
                if (actionTicks % 10 == 0)
                    world.spawnParticles(
                            new ItemStackParticleEffect(
                                    ParticleTypes.ITEM, carriedFood().copy()),
                            getX(),
                            getY() + .27,
                            getZ(),
                            2,
                            .055,
                            .035,
                            .055,
                            .015);
                // Chewing audio follows the visible seated animation clock.
                return;
            }
            dataTracker.set(FOOD_STACK, ItemStack.EMPTY);
            clippedFood = false;
            heal(1);
            mealSpot = null;
            heldTicks = 0;
            foodCooldown = 400 + random.nextInt(301);
            stopRoute();
            activity(IDLE);
            nextDecision = age + 25;
            return;
        }
        activity(CARRYING);
        if (mealSpot == null && decisionDue(world, 20)) {
            if (burrow != null && validBurrow(world, burrow)) {
                BlockPos doorstep = WaterVoleBurrowBlock.entrance(world.getBlockState(burrow), burrow);
                // The upright meal pose is taller than the sleeping hollow. Sit on the doorstep.
                if (!temporarilyBlocked(world, doorstep)) mealSpot = doorstep;
            } else {
                if (isTouchingWater()) mealSpot = exit(world);
                if (mealSpot == null) mealSpot = WaterVoleHabitat.findCoveredBank(world, getBlockPos(), 5, random);
            }
            // Emergency meals can finish on ordinary dry soil if a restored patch disappeared.
            if (mealSpot == null && heldTicks > 160 && WaterVoleHabitat.isDryBank(world, getBlockPos()))
                mealSpot = getBlockPos();
            if (mealSpot != null) startRoute(mealSpot);
        }
        if (mealSpot != null) {
            if (arrived(mealSpot) && isOnGround() && !isTouchingWater()) {
                stopRoute();
                activity(NIBBLING);
                actionTicks = 85 + random.nextInt(36);
                return;
            }
            if (routeExpired()
                    || !(WaterVoleHabitat.isDryBank(world, mealSpot) || WaterVoleHabitat.canStand(world, mealSpot))) {
                failDestination(world);
                mealSpot = null;
            } else navigate(world, mealSpot, .8);
        }
        if (heldTicks > 600) {
            releaseFood();
            foodCooldown = 120;
            stopRoute();
            activity(IDLE);
        }
    }

    private void releaseFood() {
        if (!carriedFood().isEmpty() && !clippedFood) dropStack(carriedFood().copy());
        dataTracker.set(FOOD_STACK, ItemStack.EMPTY);
        clippedFood = false;
        heldTicks = 0;
        mealSpot = null;
    }

    private void frighten(@Nullable Vec3d from, int ticks) {
        frighteningPosition = from;
        frightenedTicks = Math.max(frightenedTicks, ticks);
        actionTicks = 0;
        foodTarget = null;
        plantTarget = null;
        mealSpot = null;
        stopRoute();
        activity(FLEEING);
        nextDecision = age;
    }

    private void tickFlee(ServerWorld world) {
        frightenedTicks--;
        if (frightenedTicks == 0) {
            stopRoute();
            activity(IDLE);
            nextDecision = age + 10;
            return;
        }
        if (destination != null && arrived(destination)) {
            stopRoute();
            activity(HIDING);
            actionTicks = 0;
            nextDecision = age + 30;
        }
        if (activity() == HIDING && !isTouchingWater() && WaterVoleHabitat.hasCover(world, getBlockPos())) {
            still();
            return;
        }
        if (destination == null && age >= nextDecision && decisionDue(world, 10)) {
            nextDecision = age + 30;
            BlockPos target = burrow != null && validBurrow(world, burrow) ? burrow : null;
            if (target == null) {
                for (int n = 0; n < 16; n++) {
                    BlockPos p =
                            getBlockPos().add(random.nextInt(13) - 6, random.nextInt(3) - 1, random.nextInt(13) - 6);
                    if (frighteningPosition != null
                            && p.toCenterPos().squaredDistanceTo(frighteningPosition)
                                    < squaredDistanceTo(frighteningPosition) + 2) continue;
                    if (WaterVoleHabitat.isCoveredBank(world, p) || WaterVoleHabitat.isSurfaceWater(world, p)) {
                        target = p;
                        break;
                    }
                }
            }
            if (target != null && !temporarilyBlocked(world, target)) startRoute(target);
        }
        if (destination != null) {
            if (routeExpired()) failDestination(world);
            else navigate(world, destination, 1.35);
        }
        activity(FLEEING);
    }

    private void still() {
        setVelocity(0, getVelocity().y, 0);
        setForwardSpeed(0);
        setSidewaysSpeed(0);
    }

    private boolean arrived(BlockPos pos) {
        boolean water = WaterVoleHabitat.isSurfaceWater(getWorld(), pos);
        double y = water ? pos.getY() + .78 : pos.getY() + .01;
        boolean shelter = WaterVoleHabitat.readable(getWorld(), pos)
                && WaterVoleBurrowBlock.usable(getWorld().getBlockState(pos));
        double reach = shelter ? .2 : water ? .4 : .32;
        Vec3d point = new Vec3d(pos.getX() + .5, y, pos.getZ() + .5);
        return Math.abs(getY() - y) < .5 && getPos().subtract(point).horizontalLengthSquared() < reach * reach;
    }

    private void startRoute(BlockPos target) {
        if (target.equals(destination)) return;
        swimmingStraight = false;
        getNavigation().stop();
        destination = target.toImmutable();
        routeStarted = routeProgressAt = age;
        routeProgress = getPos();
        nextPath = age;
    }

    private void stopRoute() {
        swimmingStraight = false;
        getNavigation().stop();
        destination = null;
    }

    private boolean routeExpired() {
        if (getPos().squaredDistanceTo(routeProgress) > .07) {
            routeProgress = getPos();
            routeProgressAt = age;
        }
        return age - routeStarted > 220 || age - routeProgressAt > 70;
    }

    private long revision(ServerWorld world, BlockPos pos) {
        return AiWorldRevision.areaRevision(world, pos, pos, 1);
    }

    private boolean temporarilyBlocked(ServerWorld world, BlockPos pos) {
        Failure failure = failedDestinations.get(pos);
        if (failure == null) return false;
        if (age >= failure.retryAt || revision(world, pos) != failure.revision) {
            failedDestinations.remove(pos);
            return false;
        }
        return true;
    }

    private void failDestination(ServerWorld world) {
        if (destination != null) {
            if (failedDestinations.size() >= 8)
                failedDestinations.remove(failedDestinations.keySet().iterator().next());
            failedDestinations.put(destination, new Failure(revision(world, destination), age + 160));
        }
        stopRoute();
    }

    private void navigate(ServerWorld world, BlockPos target, double speed) {
        if (!WaterVoleHabitat.readable(world, target)) {
            stopRoute();
            return;
        }
        if (swimmingStraight) {
            swimStraight(target, speed);
            return;
        }
        if (!getNavigation().isIdle() && target.equals(getNavigation().getTargetPos())) {
            getNavigation().setSpeed(speed);
            return;
        }
        if (age < nextPath || temporarilyBlocked(world, target)) return;
        nextPath = age + 20;
        var nav = (VoleNavigation) getNavigation();
        Path path = nav.findPathTo(target, 0);
        if (path != null && path.reachesTarget()) {
            nav.startMovingAlong(path, speed);
            return;
        }
        if (nav.searchDeferred) {
            nextPath = age + 5;
            routeProgressAt = age;
            return;
        }
        // Vanilla's amphibious paths never step from the surface onto a bank a block higher. Across open water to
        // a shore it can leap onto, it simply swims there.
        if (isTouchingWater() && WaterVoleHabitat.straightSwim(world, getPos(), getBlockPos(), target)) {
            swimmingStraight = true;
            swimStraight(target, speed);
            return;
        }
        failDestination(world);
    }

    private void swimStraight(BlockPos target, double speed) {
        getNavigation().stop();
        getMoveControl().moveTo(target.getX() + .5, target.getY(), target.getZ() + .5, speed);
    }

    @Override
    public void travel(Vec3d movement) {
        if (isLogicalSideForUpdatingMovement() && isTouchingWater() && age - bankJumpAt < 4 && getVelocity().y > 0) {
            // Mid-leap out onto a bank: no drag or buoyancy until it is clear of the water.
            move(MovementType.SELF, getVelocity());
            setVelocity(getVelocity().add(0, -.08, 0));
            updateLimbs(false);
        } else if (isLogicalSideForUpdatingMovement() && isTouchingWater()) {
            updateVelocity(getMovementSpeed(), movement);
            move(MovementType.SELF, getVelocity());
            Vec3d velocity = getVelocity().multiply(.86);
            // Surface swims are level. Buoyancy fades near the surface instead of repeatedly jumping.
            BlockPos water = getBlockPos();
            boolean submerged = WaterVoleHabitat.readable(getWorld(), water.up())
                    && getWorld().getFluidState(water.up()).isIn(FluidTags.WATER);
            double targetY = submerged ? getY() + 1.4 : water.getY() + .78;
            if (WaterVoleHabitat.readable(getWorld(), water)
                    && getWorld().getFluidState(water).isIn(FluidTags.WATER))
                velocity = velocity.add(0, Math.clamp((targetY - getY()) * .018, -.012, .025), 0);
            setVelocity(velocity);
            if (horizontalCollision && (!getNavigation().isIdle() || swimmingStraight) && age - bankJumpAt >= 12) {
                double rise = moveControl.getTargetY() - getY();
                Vec3d step =
                        new Vec3d(moveControl.getTargetX() - getX(), 0, moveControl.getTargetZ() - getZ()).normalize();
                if (rise > .1
                        && rise <= 1.4
                        && step.horizontalLengthSquared() > .1
                        && getWorld()
                                .isSpaceEmpty(
                                        this,
                                        getBoundingBox()
                                                .offset(step.multiply(.4))
                                                .offset(0, rise + .05, 0))) {
                    bankJumpAt = age;
                    setVelocity(step.multiply(.06).add(0, jump(rise), 0));
                }
            }
            updateLimbs(false);
        } else super.travel(movement);
    }

    /** Upward speed that clears a bank {@code rise} blocks above, with a little to spare, under normal gravity. */
    static double jump(double rise) {
        return Math.sqrt(2 * .08 * (Math.max(rise, 0) + .25)) + .04;
    }

    @Override
    public boolean damage(DamageSource source, float amount) {
        boolean applied = super.damage(source, amount);
        if (applied && !getWorld().isClient) frighten(source.getPosition(), 120 + random.nextInt(60));
        return applied;
    }

    @Override
    public ActionResult interactMob(PlayerEntity player, Hand hand) {
        ItemStack offered = player.getStackInHand(hand);
        if (!isFood(offered) || !carriedFood().isEmpty()) return super.interactMob(player, hand);
        if (getWorld().isClient) return ActionResult.SUCCESS;
        if (frightenedTicks > 0) return ActionResult.PASS;
        carry(offered.copyWithCount(1), false);
        offered.decrementUnlessCreative(1, player);
        foodTarget = null;
        plantTarget = null;
        stopRoute();
        setPersistent();
        return ActionResult.CONSUME;
    }

    @Override
    public void onDeath(DamageSource source) {
        if (!getWorld().isClient) releaseFood();
        super.onDeath(source);
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return RiverSounds.VOLE_HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return RiverSounds.VOLE_DEATH;
    }

    @Override
    protected float getSoundVolume() {
        return .2F * RiverSounds.wildlifeVolume();
    }

    @Override
    public float getSoundPitch() {
        return SoundCadence.pitch(getUuid(), 1.1F);
    }

    @Override
    public void playSound(SoundEvent sound, float volume, float pitch) {
        if (sound == RiverSounds.VOLE_HURT || sound == RiverSounds.VOLE_DEATH)
            RiverSounds.playNativeVoice(this, sound, volume, pitch);
        else super.playSound(sound, volume, pitch);
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        var cue = isTouchingWater() ? WildlifeAnimationAudio.Cue.SWIM : WildlifeAnimationAudio.Cue.STEP;
        if (animationAudio.claim(cue, age)) WildlifeSoundEffects.vole(this, cue.bit());
    }

    @Override
    protected void playSwimSound(float volume) {
        if (Float.isFinite(volume) && volume > 0 && animationAudio.claim(WildlifeAnimationAudio.Cue.SWIM, age))
            WildlifeSoundEffects.vole(this, WildlifeAnimationAudio.Cue.SWIM.bit());
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.putInt("VoleCoat", coatVariant());
        nbt.putBoolean("VoleCoatChosen", coatChosen);
        nbt.putInt("VoleActivity", activity());
        nbt.putInt("VoleActionTicks", actionTicks);
        nbt.putInt("VoleFrightened", frightenedTicks);
        nbt.putInt("VoleFoodCooldown", foodCooldown);
        nbt.putInt("VoleHeldTicks", heldTicks);
        nbt.putBoolean("VolePlantClipping", clippedFood);
        if (!carriedFood().isEmpty()) nbt.put("VoleFood", carriedFood().encode(getRegistryManager()));
        if (burrow != null) {
            nbt.putLong("VoleBurrow", burrow.asLong());
            nbt.putString(
                    "VoleBurrowDimension",
                    getWorld().getRegistryKey().getValue().toString());
        }
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        dataTracker.set(COAT, Math.clamp(nbt.getInt("VoleCoat"), 0, 2));
        coatChosen = nbt.getBoolean("VoleCoatChosen");
        actionTicks = Math.clamp(nbt.getInt("VoleActionTicks"), 0, 160);
        frightenedTicks = Math.clamp(nbt.getInt("VoleFrightened"), 0, 240);
        foodCooldown = Math.clamp(nbt.getInt("VoleFoodCooldown"), 0, 1200);
        heldTicks = Math.clamp(nbt.getInt("VoleHeldTicks"), 0, 600);
        ItemStack food = nbt.contains("VoleFood", NbtElement.COMPOUND_TYPE)
                ? ItemStack.fromNbt(getRegistryManager(), nbt.getCompound("VoleFood"))
                        .orElse(ItemStack.EMPTY)
                : ItemStack.EMPTY;
        dataTracker.set(FOOD_STACK, food.isEmpty() ? ItemStack.EMPTY : food.copyWithCount(1));
        clippedFood = nbt.getBoolean("VolePlantClipping") && !food.isEmpty();
        returnInvalidFood = !food.isEmpty() && !isFood(food);
        burrow = nbt.contains("VoleBurrow", NbtElement.LONG_TYPE)
                        && getWorld()
                                .getRegistryKey()
                                .getValue()
                                .toString()
                                .equals(nbt.getString("VoleBurrowDimension"))
                ? BlockPos.fromLong(nbt.getLong("VoleBurrow"))
                : null;
        int saved = nbt.getInt("VoleActivity");
        activity(frightenedTicks > 0 ? FLEEING : !food.isEmpty() ? (saved == NIBBLING ? NIBBLING : CARRYING) : IDLE);
        destination = mealSpot = plantTarget = null;
        foodTarget = null;
        failedDestinations.clear();
        routeWorld = null;
        nextDecision = age + 10;
    }

    private static final class VoleMoveControl extends MoveControl {
        private final AquaticMoveControl swimming;

        VoleMoveControl(MobEntity entity) {
            super(entity);
            swimming = new AquaticMoveControl(entity, 50, 30, .45F, 1F, false);
        }

        @Override
        public void tick() {
            if (entity.isTouchingWater() && entity instanceof WaterVoleEntity vole && vole.swimmingStraight) {
                // Vanilla's swimming control stands still without a path; heading straight for a shore, steer here.
                if (state != State.MOVE_TO) return;
                double dx = targetX - entity.getX(), dz = targetZ - entity.getZ();
                float heading = (float) (MathHelper.atan2(dz, dx) * MathHelper.DEGREES_PER_RADIAN) - 90;
                entity.setYaw(wrapDegrees(entity.getYaw(), heading, 30));
                entity.bodyYaw = entity.headYaw = entity.getYaw();
                entity.setPitch(0);
                float swim = (float) (speed * entity.getAttributeValue(EntityAttributes.GENERIC_MOVEMENT_SPEED)) * .45F;
                entity.setMovementSpeed(swim);
                entity.setForwardSpeed(swim);
                entity.setUpwardSpeed(0);
                return;
            }
            if (entity.isTouchingWater()) {
                if (state == State.MOVE_TO) {
                    swimming.moveTo(targetX, targetY, targetZ, speed);
                    state = State.WAIT;
                }
                swimming.tick();
            } else {
                entity.setUpwardSpeed(0);
                entity.setPitch(0);
                super.tick();
            }
        }
    }

    private static final class VoleNavigation extends AmphibiousSwimNavigation {
        private boolean searchDeferred;

        VoleNavigation(MobEntity entity, World world) {
            super(entity, world);
        }

        @Override
        protected @Nullable Path findPathToAny(
                Set<BlockPos> targets, int range, boolean useHeadPos, int distance, float followRange) {
            searchDeferred = false;
            if (currentPath != null && !currentPath.isFinished() && targets.contains(getTargetPos()))
                return currentPath;
            if (!(world instanceof ServerWorld server)) return null;
            // Vanilla's path-region constructor must never request an absent surrounding chunk.
            int radius = (int) Math.ceil(followRange) + range + 2;
            BlockPos origin = entity.getBlockPos();
            for (int x = (origin.getX() - radius) >> 4; x <= ((origin.getX() + radius) >> 4); x++)
                for (int z = (origin.getZ() - radius) >> 4; z <= ((origin.getZ() + radius) >> 4); z++)
                    if (server.getChunkManager().getWorldChunk(x, z) == null) {
                        searchDeferred = true;
                        return null;
                    }
            if (!AiWorkBudget.tryAcquire(server, entity.getUuid())) {
                searchDeferred = true;
                return null;
            }
            AiDiagnostics.increment(server, "vole.path.requests");
            long started = AiDiagnostics.start(server);
            try {
                return super.findPathToAny(targets, range, useHeadPos, distance, followRange);
            } finally {
                AiDiagnostics.finish(server, "vole.path", started);
            }
        }

        @Override
        public void recalculatePath() {
            Path previous = currentPath;
            searchDeferred = false;
            super.recalculatePath();
            if (searchDeferred) {
                currentPath = previous;
                inRecalculationCooldown = true;
                lastRecalculateTime = world.getTime() - 21;
            }
        }

        @Override
        protected PathNodeNavigator createPathNodeNavigator(int range) {
            nodeMaker = new VoleNodeMaker();
            return new PathNodeNavigator(nodeMaker, range);
        }

        @Override
        protected void continueFollowingPath() {
            if (currentPath != null
                    && !currentPath.isFinished()
                    && currentPath.getCurrentNodeIndex() == currentPath.getLength() - 1) {
                // Vanilla's ~0.55-block arrival radius is wider than this animal's doorway.
                // Walk the last fraction of a block before declaring a shelter or dinner spot reached.
                Vec3d point = currentPath.getNodePosition(entity);
                double y = adjustTargetY(point);
                nodeReachProximity = .18F;
                if (Math.abs(entity.getX() - point.x) < nodeReachProximity
                        && Math.abs(entity.getZ() - point.z) < nodeReachProximity
                        && Math.abs(entity.getY() - y) < .5) currentPath.next();
                checkTimeouts(getPos());
                return;
            }
            super.continueFollowingPath();
        }

        @Override
        protected double adjustTargetY(Vec3d point) {
            BlockPos pos = BlockPos.ofFloored(point);
            if (WaterVoleHabitat.readable(world, pos)) {
                if (WaterVoleBurrowBlock.usable(world.getBlockState(pos))) return pos.getY() + .01;
                if (WaterVoleHabitat.isSurfaceWater(world, pos)) return pos.getY() + .78;
            }
            return super.adjustTargetY(point);
        }

        private static final class VoleNodeMaker extends AmphibiousPathNodeMaker {
            VoleNodeMaker() {
                super(false);
            }

            @Override
            public PathNodeType getDefaultNodeType(PathContext context, int x, int y, int z) {
                if (WaterVoleBurrowBlock.usable(context.getWorld().getBlockState(new BlockPos(x, y, z))))
                    return PathNodeType.WALKABLE;
                return super.getDefaultNodeType(context, x, y, z);
            }

            @Override
            public int getSuccessors(PathNode[] successors, PathNode node) {
                int count = super.getSuccessors(successors, node), accepted = 0;
                BlockPos from = new BlockPos(node.x, node.y, node.z);
                for (int n = 0; n < count; n++) {
                    PathNode next = successors[n];
                    BlockPos to = new BlockPos(next.x, next.y, next.z);
                    if (!doorway(context, from, to) || !doorway(context, to, from)) continue;
                    successors[accepted++] = next;
                }
                return accepted;
            }

            private boolean doorway(PathContext context, BlockPos cell, BlockPos other) {
                BlockState state = context.getWorld().getBlockState(cell);
                return !WaterVoleBurrowBlock.usable(state)
                        || WaterVoleBurrowBlock.entrance(state, cell).equals(other);
            }
        }
    }
}
