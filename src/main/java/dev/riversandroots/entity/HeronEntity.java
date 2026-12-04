package dev.riversandroots.entity;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.animation.HeronAnimation;
import dev.riversandroots.fishery.FisheryManager;
import dev.riversandroots.fishery.SustainableFisheryBlockEntity;
import dev.riversandroots.nesting.HeronNestBlock;
import dev.riversandroots.nesting.HeronNestBlockEntity;
import dev.riversandroots.nesting.Nesting;
import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiWorldRevision;
import dev.riversandroots.sound.RiverSounds;
import dev.riversandroots.sound.SoundCadence;
import dev.riversandroots.sound.WildlifeAnimationAudio;
import dev.riversandroots.sound.WildlifeSoundEffects;
import dev.riversandroots.watershed.WatershedManager;
import dev.riversandroots.watershed.WatershedState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.EntityData;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.goal.LookAroundGoal;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
import net.minecraft.entity.ai.pathing.EntityNavigation;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.passive.FishEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;
import net.minecraft.world.LocalDifficulty;
import net.minecraft.world.ServerWorldAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldView;
import org.jetbrains.annotations.Nullable;

/** A patient, visibly animated shoreline bird whose fishing displays indicate real fish. */
public final class HeronEntity extends PathAwareEntity {
    @Override
    public boolean canSpawn(WorldView world) {
        return WetlandSpawnRules.canOccupy(this, world)
                && (!(world instanceof ServerWorld server) || HeronPopulation.canAdd(server, getBlockPos()));
    }

    public static final byte IDLE = HeronAnimation.IDLE;
    public static final byte SCANNING = HeronAnimation.SCANNING;
    public static final byte STRIKING = HeronAnimation.STRIKING;
    public static final byte RECOVERING = HeronAnimation.RECOVERING;
    public static final byte PREENING = HeronAnimation.PREENING;
    public static final byte STRETCHING = HeronAnimation.STRETCHING;
    public static final byte SHAKING = HeronAnimation.SHAKING;
    public static final byte TAKEOFF = 7,
            FLYING = 8,
            LANDING = 9,
            RESTING = 10,
            SLEEPING = 11,
            SHELTERING = 12,
            FEEDING = 13,
            BUILDING = 14,
            WATCHING = HeronAnimation.WATCHING,
            BILL_WIPING = HeronAnimation.BILL_WIPING;
    public static final int TAKEOFF_TICKS = 20, LANDING_TICKS = 20, FEEDING_TICKS = 40, BUILDING_TICKS = 60;
    /** A pair nests again three days after laying; a young bird first nests two days after growing up. */
    public static final int NESTING_COOLDOWN = 72000, MATURING_COOLDOWN = 48000;
    /** A departing bird with no player this close just goes; nearer, it is seen to fly away. */
    private static final double DEPARTURE_UNSEEN = 48;

    public static final int SCAN_TICKS = HeronAnimation.SCAN_TICKS;
    public static final int STRIKE_TICKS = HeronAnimation.STRIKE_TICKS;
    public static final int RECOVERY_TICKS = HeronAnimation.RECOVERY_TICKS;
    public static final int PREEN_TICKS = HeronAnimation.PREEN_TICKS;
    public static final int STRETCH_TICKS = HeronAnimation.STRETCH_TICKS;
    public static final int SHAKE_TICKS = HeronAnimation.SHAKE_TICKS;

    private static final TrackedData<Byte> PHASE =
            DataTracker.registerData(HeronEntity.class, TrackedDataHandlerRegistry.BYTE);
    private static final TrackedData<Long> PHASE_STARTED_AT =
            DataTracker.registerData(HeronEntity.class, TrackedDataHandlerRegistry.LONG);
    private static final TrackedData<Boolean> RECOVERY_FROM_STRIKE =
            DataTracker.registerData(HeronEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Integer> FISH_DENSITY =
            DataTracker.registerData(HeronEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Boolean> HOLDING_FISH =
            DataTracker.registerData(HeronEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> CARRYING_TO_NEST =
            DataTracker.registerData(HeronEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> AIRBORNE =
            DataTracker.registerData(HeronEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Integer> CHICK_AGE =
            DataTracker.registerData(HeronEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> CHICK_TOTAL =
            DataTracker.registerData(HeronEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int[] WADING_HEIGHTS = {0, 1, -1};
    private static final int[] RECOVERY_HEIGHTS = {0, 1, -1, 2, -2};
    private static final RoutineAction[] ROUTINE = {
        RoutineAction.WADE, RoutineAction.FISH, RoutineAction.GESTURE,
        RoutineAction.WADE, RoutineAction.GESTURE, RoutineAction.FISH
    };

    private int nextRoutineAge = 30;
    private int nextRecoveryAttemptAge = 20;
    private int routineCursor;
    private int gestureCursor;
    private int nextFishObservationAge;
    private boolean routineInitialized;
    private FishEntity observedFish;
    private BlockPos lastWadingTarget;

    @Nullable
    private BlockPos nestPos;

    @Nullable
    private FlightPlan pendingFlight;

    private int nextFlightAge = 1200;
    private int nextThreatFlightAge;
    private int nextWaterFlightAge;
    private int nextNestingCheckAge = 300;
    private int nextRestAge = 1200;
    private int nextRestSearchAge;
    private int nextFamilyReturnAge;
    private int lastNestVisitAge = -200;
    private int lastParentFeedAge = -200;
    private int growingTicks;
    private int growingTotal = 12000;
    private int breedingCooldown;
    private int loveTicks;
    private int heldFishTicks;
    private int nextFisheryRaidAge = 200;
    private boolean restoredRaidSchedule;
    private long populationArrival = Long.MIN_VALUE;
    private boolean newcomer = true;
    private boolean dispersalRequired;
    private int nextPopulationCheckAge = 30;
    /** Set by a spawn egg, dispenser or command: a bird a player chose to put here never moves on by itself. */
    private boolean placed;
    /** Population checks in a row that found this bird surplus; a passing crowd does not move anyone on. */
    private int crowdedChecks;
    /** Surplus with no free river to go to: the bird leaves the area. */
    private boolean departing;

    @Nullable
    private HeronPopulation.Route migrationRoute;

    @Nullable
    private BlockPos migrationTarget;

    @Nullable
    private UUID nestThreat;

    @Nullable
    private BlockPos defendedNest;

    private int defenceTicks;
    private int forcedFleeUntil;

    @Nullable
    private Vec3d damageThreat;

    private boolean flightGoalRunning;

    @Nullable
    private WadingSearch pendingWadingSearch;

    @Nullable
    private BlockPos failedWadingOrigin;

    private long failedWadingRevision;
    private int failedWadingRadius;
    private boolean failedWadingRecovery;
    private int nextWadingSearchAge;
    private boolean wadingSearchDeferred;
    private final RoutineAction[] routine = ROUTINE.clone();
    private final byte[] gestures = {PREENING, STRETCHING, SHAKING, WATCHING, BILL_WIPING};
    private java.util.Random routineRandom;
    private final SoundCadence callCadence = new SoundCadence();
    private final WildlifeAnimationAudio animationAudio = new WildlifeAnimationAudio();
    private int nextWingSoundAge;
    private int nextNestAlarmAge;

    public HeronEntity(EntityType<? extends HeronEntity> type, World world) {
        super(type, world);
        setPathfindingPenalty(net.minecraft.entity.ai.pathing.PathNodeType.WATER, 0.0F);
        setPathfindingPenalty(net.minecraft.entity.ai.pathing.PathNodeType.WATER_BORDER, 0.0F);
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 10.0)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.18)
                .add(EntityAttributes.GENERIC_WATER_MOVEMENT_EFFICIENCY, 0.25)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 32.0)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 2.0);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(PHASE, IDLE);
        builder.add(PHASE_STARTED_AT, 0L);
        builder.add(RECOVERY_FROM_STRIKE, false);
        builder.add(FISH_DENSITY, 0);
        builder.add(HOLDING_FISH, false);
        builder.add(CARRYING_TO_NEST, false);
        builder.add(AIRBORNE, false);
        builder.add(CHICK_AGE, 0);
        builder.add(CHICK_TOTAL, 12000);
    }

    @Override
    protected void initGoals() {
        goalSelector.add(0, new FlightGoal());
        goalSelector.add(1, new NestDefenceGoal());
        goalSelector.add(2, new MigrationGoal());
        goalSelector.add(2, new DepartureGoal());
        goalSelector.add(3, new DeepWaterRescueGoal());
        goalSelector.add(4, new ChickGoal());
        goalSelector.add(5, new FamilyReturnGoal());
        goalSelector.add(6, new NestBuildingGoal());
        goalSelector.add(7, new DailyRestGoal());
        goalSelector.add(8, new ReturnToShoreGoal());
        goalSelector.add(9, new FisheryRaidGoal());
        goalSelector.add(10, new RiverRoutineGoal());
        goalSelector.add(11, new LookAtEntityGoal(this, PlayerEntity.class, 7.0F, 0.65F));
        goalSelector.add(12, new LookAroundGoal(this));
    }

    @Override
    protected EntityNavigation createNavigation(World world) {
        return new HeronNavigation(this, world);
    }

    @Override
    public void tick() {
        super.tick();
        if (!getWorld().isClient) {
            tickRiverSounds();
            if (!routineInitialized) {
                routineInitialized = true;
                int seed = getVisualSeed();
                // Cosmetic choice order must not consume the ecology/raid RNG.
                routineRandom = new java.util.Random(getUuid().getMostSignificantBits()
                        ^ Long.rotateLeft(getUuid().getLeastSignificantBits(), 13));
                nextRoutineAge = age + 30 + seed % 16;
                nextRecoveryAttemptAge = age + 20 + (seed >>> 4) % 20;
                nextPopulationCheckAge = age + 30 + (seed >>> 8) % 40;
                nextNestingCheckAge += (seed >>> 12) % 40;
                if (!restoredRaidSchedule) nextFisheryRaidAge += (seed >>> 16) % 40;
                nextFishObservationAge = age + seed % 30;
                byte firstGesture = gestures[seed % 3];
                gestures[seed % 3] = gestures[0];
                gestures[0] = firstGesture;
                gestureCursor = 0;
                // Give a new bird a complete initial wade/scan/groom sequence,
                // then vary its order without losing any part of the routine.
                shuffleRoutine();
                nextWaterFlightAge = age + 12 + seed % 8;
            }
            if (populationArrival == Long.MIN_VALUE)
                populationArrival = getWorld().getTime();
            if (defenceTicks > 0 && --defenceTicks == 0) {
                nestThreat = null;
                defendedNest = null;
                setTarget(null);
            }
            // A bird already flying away is committed to it; counting from up in the air would see nobody.
            if (!isAiDisabled()
                    && age >= nextPopulationCheckAge
                    && !(departing && isFlying())
                    && getWorld() instanceof ServerWorld server) {
                nextPopulationCheckAge = age + 200 + random.nextInt(80);
                dispersalRequired |= HeronPopulation.needsMigration(this, newcomer);
                boolean surplus = migrationTarget == null && HeronPopulation.surplus(this);
                crowdedChecks = surplus ? crowdedChecks + 1 : 0;
                // Crowded at two checks in a row: move on along the river, or leave if it is full.
                if (crowdedChecks >= 2) dispersalRequired = true;
                if (migrationTarget == null && dispersalRequired) {
                    migrationRoute = HeronPopulation.findRoute(server, getBlockPos(), this);
                    if (migrationRoute != null) {
                        migrationTarget = migrationRoute.landing();
                        pendingFlight = null;
                    }
                }
                departing = crowdedChecks >= 2 && migrationTarget == null && !anchored();
                // Out of sight a bird simply goes; in view it flies off (DepartureGoal).
                if (departing && !server.isPlayerInRange(getX(), getY(), getZ(), DEPARTURE_UNSEEN)) {
                    discard();
                    return;
                }
                newcomer = false;
            }
            // Old worlds or an interrupted goal can leave a transient display with
            // no progressing owner. Never let a stale phase permanently veto all AI.
            if (!isAiDisabled() && !isFlying() && age % 20 == 0) {
                byte phase = getFishingPhase();
                boolean stale = phase >= TAKEOFF && phase <= LANDING
                        || (phase >= SCANNING && phase <= SHAKING
                                        || phase == FEEDING
                                        || phase == BUILDING
                                        || phase == WATCHING
                                        || phase == BILL_WIPING)
                                && getPhaseTicks(0) > Math.max(160, HeronAnimation.duration(phase) + 60);
                if (stale) {
                    goalSelector.getGoals().stream()
                            .filter(goal ->
                                    goal.isRunning() && goal.getControls().contains(Goal.Control.MOVE))
                            .forEach(Goal::stop);
                    getNavigation().stop();
                    setPhase(IDLE, false);
                    nextRoutineAge = age + 1;
                }
            }
            if (isFlying() && (isAiDisabled() || hasVehicle() || !flightEnabled())) {
                dataTracker.set(AIRBORNE, false);
                setNoGravity(false);
                setPhase(IDLE, false);
                fallDistance = 0;
            }
            if (age >= nextFishObservationAge) refreshFishObservation();
            if (loveTicks > 0) loveTicks--;
            if (breedingCooldown > 0) breedingCooldown--;
            if (growingTicks > 0) {
                growingTicks--;
                if (growingTicks == 0) breedingCooldown = MATURING_COOLDOWN;
                if (growingTicks % 20 == 0 || growingTicks == 0) syncGrowth();
            }
            if (heldFishTicks > 0 && --heldFishTicks == 0) clearHeldFish();
            if (nestPos != null
                    && age % 100 == 0
                    && getWorld().isChunkLoaded(nestPos)
                    && Nesting.nest(getWorld(), nestPos) == null
                    && !isBaby()) {
                nestPos = null;
                dataTracker.set(CARRYING_TO_NEST, false);
            }
        }
    }

    public byte getFishingPhase() {
        return dataTracker.get(PHASE);
    }
    /** Sounds follow existing poses and never hold a movement or goal control. */
    private void tickRiverSounds() {
        boolean moving = animationAudio.moved(getX(), getY(), getZ());
        if (!isAlive() || isAiDisabled()) return;
        byte phase = getFishingPhase();
        long cues = animationAudio.tick(
                WildlifeAnimationAudio.Species.HERON,
                phase,
                getWorld().getTime(),
                (int) getPhaseTicks(0),
                getVisualSeed(),
                isTouchingWater(),
                moving,
                hasRecoveryFromStrike());
        WildlifeSoundEffects.heron(this, cues);
        boolean callDue = callCadence.due(age, getUuid(), 300, 340);
        if (callDue
                && hurtTime == 0
                && !isHoldingFish()
                && phase != SLEEPING
                && phase != SHELTERING
                && phase != SCANNING
                && phase != STRIKING
                && phase != FEEDING
                && !isSubmergedInWater())
            RiverSounds.playWildlife(
                    this, RiverSounds.HERON_CALL, .32F, SoundCadence.pitch(getUuid(), isBaby() ? 1.2F : 1F));
    }

    @Override
    protected @Nullable SoundEvent getHurtSound(DamageSource source) {
        return RiverSounds.HERON_HURT;
    }

    @Override
    protected @Nullable SoundEvent getDeathSound() {
        return RiverSounds.HERON_DEATH;
    }

    @Override
    protected float getSoundVolume() {
        return .4F * RiverSounds.wildlifeVolume();
    }

    @Override
    public float getSoundPitch() {
        return SoundCadence.pitch(getUuid(), isBaby() ? 1.2F : 1F);
    }

    @Override
    public void playSound(SoundEvent sound, float volume, float pitch) {
        if (sound == RiverSounds.HERON_HURT || sound == RiverSounds.HERON_DEATH) {
            RiverSounds.playNativeVoice(this, sound, volume, pitch);
        } else super.playSound(sound, volume, pitch);
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        if (isFlying()) return;
        var cue = isTouchingWater() ? WildlifeAnimationAudio.Cue.SWIM : WildlifeAnimationAudio.Cue.STEP;
        if (animationAudio.claim(cue, getWorld().getTime())) WildlifeSoundEffects.heron(this, cue.bit());
    }

    @Override
    protected void playSwimSound(float volume) {
        if (Float.isFinite(volume)
                && volume > 0
                && !isFlying()
                && animationAudio.claim(
                        WildlifeAnimationAudio.Cue.SWIM, getWorld().getTime()))
            WildlifeSoundEffects.heron(this, WildlifeAnimationAudio.Cue.SWIM.bit());
    }

    public int getNearbyFishCount() {
        return dataTracker.get(FISH_DENSITY);
    }

    public boolean isHoldingFish() {
        return dataTracker.get(HOLDING_FISH);
    }

    public boolean isCarryingFishToNest() {
        return dataTracker.get(CARRYING_TO_NEST);
    }

    public boolean isFlying() {
        return dataTracker.get(AIRBORNE);
    }

    public long populationArrival() {
        return populationArrival;
    }

    public boolean isMigrating() {
        return migrationTarget != null;
    }

    /** Leaving the area because its stretch of river is full. */
    public boolean isDeparting() {
        return departing;
    }

    /**
     * Birds that keep their place whatever the crowding: named, leashed, riding, placed by a player, still growing,
     * or raising eggs or chicks.
     */
    public boolean anchored() {
        return hasCustomName() || isLeashed() || hasVehicle() || placed || isBaby() || raisingFamily();
    }

    private boolean raisingFamily() {
        if (nestPos == null || !(getWorld() instanceof ServerWorld server)) return false;
        if (!server.isChunkLoaded(nestPos)) return true;
        BlockState nest = server.getBlockState(nestPos);
        return nest.isOf(Nesting.HERON_NEST) && nest.get(HeronNestBlock.EGGS) > 0 || Nesting.hasChicks(server, nestPos);
    }

    @Override
    public @Nullable EntityData initialize(
            ServerWorldAccess world, LocalDifficulty difficulty, SpawnReason reason, @Nullable EntityData data) {
        if (reason == SpawnReason.SPAWN_EGG || reason == SpawnReason.DISPENSER || reason == SpawnReason.COMMAND)
            placed = true;
        return super.initialize(world, difficulty, reason, data);
    }

    @Nullable
    public BlockPos getMigrationTarget() {
        return migrationTarget;
    }

    public boolean isDefendingNest() {
        return defenceTicks > 0 && nestThreat != null;
    }

    /** Parents remember the actual vandal; unrelated passers-by do not become targets. */
    public void defendNest(PlayerEntity player, BlockPos home) {
        if (getWorld().isClient || isBaby() || player.isSpectator() || player.getAbilities().creativeMode) return;
        nestThreat = player.getUuid();
        defendedNest = home.toImmutable();
        defenceTicks = 600;
        setTarget(player);
        nextThreatFlightAge = age + 40;
        if (age >= nextNestAlarmAge) {
            RiverSounds.playWildlife(this, RiverSounds.HERON_HURT, .35F, SoundCadence.pitch(getUuid(), .95F));
            nextNestAlarmAge = age + 40;
        }
        if (getWorld() instanceof ServerWorld server)
            server.spawnParticles(ParticleTypes.ANGRY_VILLAGER, getX(), getEyeY(), getZ(), 3, .2, .15, .2, .01);
    }

    @Override
    public boolean damage(DamageSource source, float amount) {
        boolean hurt = super.damage(source, amount);
        if (hurt && isAlive() && !getWorld().isClient) {
            forcedFleeUntil = age + 100;
            nextThreatFlightAge = 0;
            nextFlightAge = 0;
            damageThreat = source.getAttacker() != null ? source.getAttacker().getPos() : source.getPosition();
            pendingFlight = null;
            // A sleeping display is our own AI phase, not vanilla bed sleep.
            // End its owning goal on the actual damage tick, so a blocked first
            // flight cannot leave the bird asleep until the next night check.
            if (!isFlying()) {
                goalSelector.getGoals().stream()
                        .filter(goal -> goal.isRunning() && goal.getControls().contains(Goal.Control.MOVE))
                        .forEach(Goal::stop);
                getNavigation().stop();
                setJumping(false);
                setPhase(IDLE, false);
                nextRestAge = age + 1200;
            }
        }
        return hurt;
    }

    @Nullable
    public BlockPos getNestPos() {
        return nestPos;
    }

    @Override
    public boolean isBaby() {
        return dataTracker.get(CHICK_AGE) > 0;
    }

    public float getChickProgress() {
        return 1.0F - (float) dataTracker.get(CHICK_AGE) / Math.max(1, dataTracker.get(CHICK_TOTAL));
    }

    @Override
    public float getScaleFactor() {
        return 1.0F;
    }

    @Override
    public float getScale() {
        return super.getScale() * (isBaby() ? .55F + .45F * getChickProgress() : 1.0F);
    }

    public float getFlightProgress(float tickDelta) {
        return switch (getFishingPhase()) {
            case TAKEOFF -> MathHelper.clamp(getPhaseTicks(tickDelta) / TAKEOFF_TICKS, 0, 1);
            case FLYING -> 1.0F;
            case LANDING -> 1.0F - MathHelper.clamp(getPhaseTicks(tickDelta) / LANDING_TICKS, 0, 1);
            default -> 0.0F;
        };
    }

    public boolean hasRecoveryFromStrike() {
        return dataTracker.get(RECOVERY_FROM_STRIKE);
    }

    /** Stable across tracking/rejoining; neighbouring birds do not move in lockstep. */
    public int getVisualSeed() {
        return getUuid().hashCode() & Integer.MAX_VALUE;
    }

    /** World-time phase start makes late-tracking clients enter the current pose. */
    public float getPhaseTicks(float tickDelta) {
        long elapsed = getWorld().getTime() - dataTracker.get(PHASE_STARTED_AT);
        return (float) Math.clamp(elapsed, 0L, 6000L) + MathHelper.clamp(tickDelta, 0.0F, 1.0F);
    }

    private void setPhase(byte phase, boolean recoveringFromStrike) {
        dataTracker.set(PHASE_STARTED_AT, getWorld().getTime());
        dataTracker.set(RECOVERY_FROM_STRIKE, recoveringFromStrike);
        dataTracker.set(PHASE, phase);
    }

    private void refreshFishObservation() {
        nextFishObservationAge = age + 30;
        List<FishEntity> fish = getWorld()
                .getEntitiesByClass(
                        FishEntity.class,
                        getBoundingBox().expand(8.0, 3.0, 8.0),
                        entity -> entity.isAlive() && entity.isTouchingWater());
        dataTracker.set(FISH_DENSITY, Math.min(fish.size(), 8));
        observedFish = fish.stream()
                .min(Comparator.comparingDouble(this::squaredDistanceTo))
                .orElse(null);
    }

    private boolean hasObservedFish() {
        return observedFish != null
                && observedFish.isAlive()
                && !observedFish.isRemoved()
                && observedFish.isTouchingWater()
                && squaredDistanceTo(observedFish) <= 100.0;
    }

    @Override
    public float getPathfindingFavor(BlockPos pos, WorldView world) {
        if (!HeronHabitat.isWadingCell(world, pos)) return -20.0F;
        if (isBaby() && HeronHabitat.isWater(world, pos)) return -15.0F;
        return HeronHabitat.isShallowWater(world, pos) ? 12.0F : 6.0F;
    }

    @Override
    public boolean canImmediatelyDespawn(double distanceSquared) {
        return false;
    }

    @Override
    public boolean isPushedByFluids() {
        return false;
    }

    private boolean thriving(BlockPos pos) {
        return getWorld() instanceof ServerWorld server
                && WatershedManager.getState(server, pos) == WatershedState.THRIVING;
    }

    /**
     * Surface-aware candidate sampling, followed by bounded multi-target path
     * searches. A high-scoring unreachable point cannot veto every other route.
     */
    private Path findWadingPath(int radius, boolean recovery) {
        wadingSearchDeferred = false;
        if (!(getWorld() instanceof ServerWorld server)) return null;
        BlockPos origin = getBlockPos();
        long revision = AiWorldRevision.areaRevision(
                server, origin.add(-radius, -3, -radius), origin.add(radius, 3, radius), 1);
        if (age < nextWadingSearchAge
                && origin.equals(failedWadingOrigin)
                && radius == failedWadingRadius
                && recovery == failedWadingRecovery
                && revision == failedWadingRevision) {
            AiDiagnostics.increment(server, "heron.wading.cooldown");
            return null;
        }
        long started = AiDiagnostics.start(server);
        try {
            WadingSearch search = pendingWadingSearch;
            if (search == null
                    || !origin.equals(search.origin)
                    || search.radius != radius
                    || search.recovery != recovery
                    || search.revision != revision
                    || age > search.expiresAt) {
                AiDiagnostics.increment(server, "heron.wading.search");
                List<WadingCandidate> candidates = new ArrayList<>();
                Set<BlockPos> seen = new HashSet<>();
                for (int distance = 1; distance <= radius; distance++) {
                    for (int[] direction : DIRECTIONS) {
                        addWadingCandidate(
                                origin, direction[0] * distance, direction[1] * distance, recovery, candidates, seen);
                    }
                }
                for (int i = 0; i < 24; i++) {
                    addWadingCandidate(
                            origin,
                            random.nextInt(radius * 2 + 1) - radius,
                            random.nextInt(radius * 2 + 1) - radius,
                            recovery,
                            candidates,
                            seen);
                }
                candidates.sort(
                        Comparator.comparingDouble(WadingCandidate::score).reversed());
                search = new WadingSearch(origin.toImmutable(), radius, recovery, revision, age + 80, candidates);
                pendingWadingSearch = search;
            } else AiDiagnostics.increment(server, "heron.wading.resumed");
            // Keep the shortlist and offset across a denied budget request. Other
            // animals can have their turn without repeatedly rebuilding this scan.
            while (search.offset < Math.min(search.candidates.size(), 36)) {
                Set<BlockPos> destinations = new LinkedHashSet<>();
                for (int i = search.offset; i < Math.min(search.candidates.size(), search.offset + 12); i++) {
                    destinations.add(search.candidates.get(i).position());
                }
                Path path = getNavigation().findPathTo(destinations, 0);
                if (navigationDeferred()) {
                    wadingSearchDeferred = true;
                    return null;
                }
                search.offset += 12;
                if (path != null && path.reachesTarget() && path.getLength() > 1) {
                    pendingWadingSearch = null;
                    failedWadingOrigin = null;
                    nextWadingSearchAge = 0;
                    return path;
                }
            }
            pendingWadingSearch = null;
            failedWadingOrigin = origin.toImmutable();
            failedWadingRevision = revision;
            failedWadingRadius = radius;
            failedWadingRecovery = recovery;
            nextWadingSearchAge = age + (recovery ? 80 : 40) + getVisualSeed() % 20;
            return null;
        } finally {
            AiDiagnostics.finish(server, "heron.wading", started);
        }
    }

    private boolean navigationDeferred() {
        return getNavigation() instanceof HeronNavigation navigation && navigation.wasLastSearchDeferred();
    }

    private void addWadingCandidate(
            BlockPos origin, int dx, int dz, boolean recovery, List<WadingCandidate> candidates, Set<BlockPos> seen) {
        int distanceSquared = dx * dx + dz * dz;
        if (distanceSquared < (recovery ? 1 : 3)) return;
        int[] heights = recovery ? RECOVERY_HEIGHTS : WADING_HEIGHTS;
        for (int dy : heights) {
            BlockPos pos = origin.add(dx, dy, dz);
            if (!seen.add(pos)
                    || !getWorld().isChunkLoaded(pos)
                    || !HeronHabitat.isWadingCell(getWorld(), pos)
                    || isBaby() && HeronHabitat.isWater(getWorld(), pos)) continue;
            // Use the bird's narrow body, not a full 1x2x1 block, for clearances.
            Box targetBox =
                    getBoundingBox().offset(pos.getX() + 0.5 - getX(), pos.getY() - getY(), pos.getZ() + 0.5 - getZ());
            if (getWorld() instanceof ServerWorld server) AiDiagnostics.increment(server, "heron.wading.clearance");
            if (!getWorld().isSpaceEmpty(this, targetBox)) continue;
            double score = (HeronHabitat.isShallowWater(getWorld(), pos) ? 3.0 : 1.0)
                    + (thriving(pos) ? 2.0 : 0.0)
                    + random.nextDouble() * 0.7;
            if (recovery) score -= distanceSquared * 0.12;
            else score -= Math.abs(Math.sqrt(distanceSquared) - 3.5) * 0.45;
            if (lastWadingTarget != null && lastWadingTarget.getSquaredDistance(pos) < 4.0) score -= 3.0;
            if (hasObservedFish()) score -= pos.toCenterPos().squaredDistanceTo(observedFish.getPos()) * 0.04;
            candidates.add(new WadingCandidate(pos, score));
            return;
        }
    }

    private record WadingCandidate(BlockPos position, double score) {}

    private static final class WadingSearch {
        final BlockPos origin;
        final int radius, expiresAt;
        final boolean recovery;
        final long revision;
        final List<WadingCandidate> candidates;
        int offset;

        WadingSearch(
                BlockPos origin,
                int radius,
                boolean recovery,
                long revision,
                int expiresAt,
                List<WadingCandidate> candidates) {
            this.origin = origin;
            this.radius = radius;
            this.recovery = recovery;
            this.revision = revision;
            this.expiresAt = expiresAt;
            this.candidates = candidates;
        }
    }

    private enum RoutineAction {
        WADE,
        FISH,
        GESTURE
    }

    private void shuffleRoutine() {
        // Slot zero remains a wade; preserve the first scan/groom on initial
        // arrival so a new bird promptly shows every kind of daytime activity.
        // Later complete sets are shuffled, still offering each kind of action.
        int first = routineCursor == 0 ? 3 : 1;
        for (int i = routine.length - 1; i > first; i--) {
            int other = first + routineRandom.nextInt(i - first + 1);
            RoutineAction value = routine[i];
            routine[i] = routine[other];
            routine[other] = value;
        }
    }

    private byte nextGesture() {
        byte phase = gestures[gestureCursor++ % gestures.length];
        if (gestureCursor % gestures.length == 0) {
            for (int i = gestures.length - 1; i > 0; i--) {
                int other = routineRandom.nextInt(i + 1);
                byte value = gestures[i];
                gestures[i] = gestures[other];
                gestures[other] = value;
            }
            // A new shuffled set should not immediately repeat the last pose.
            if (gestures[0] == phase) {
                byte first = gestures[0];
                gestures[0] = gestures[1];
                gestures[1] = first;
            }
        }
        return phase;
    }

    public void initializeChick(BlockPos home) {
        nestPos = home.toImmutable();
        growingTotal = Math.max(20, Nesting.growthTicks());
        growingTicks = growingTotal;
        setPersistent();
        syncGrowth();
    }

    public void claimNest(BlockPos home) {
        nestPos = home.toImmutable();
        breedingCooldown = NESTING_COOLDOWN;
        loveTicks = 0;
        lastNestVisitAge = age;
        setPersistent();
    }

    public boolean feedByParent() {
        if (!isBaby() || age - lastParentFeedAge < 200) return false;
        lastParentFeedAge = age;
        growingTicks = Math.max(0, growingTicks - 200);
        if (growingTicks == 0) breedingCooldown = MATURING_COOLDOWN;
        syncGrowth();
        heal(1.0F);
        if (getWorld() instanceof ServerWorld server)
            server.spawnParticles(ParticleTypes.HAPPY_VILLAGER, getX(), getY() + .6, getZ(), 3, .2, .1, .2, .01);
        return true;
    }

    private void syncGrowth() {
        dataTracker.set(CHICK_TOTAL, Math.max(1, growingTotal));
        dataTracker.set(CHICK_AGE, Math.max(0, growingTicks));
        calculateDimensions();
    }

    private void clearHeldFish() {
        heldFishTicks = 0;
        dataTracker.set(HOLDING_FISH, false);
        dataTracker.set(CARRYING_TO_NEST, false);
    }

    @Override
    public void onTrackedDataSet(TrackedData<?> data) {
        super.onTrackedDataSet(data);
        if (CHICK_AGE.equals(data) || CHICK_TOTAL.equals(data)) calculateDimensions();
    }

    @Override
    protected ActionResult interactMob(PlayerEntity player, Hand hand) {
        ItemStack stack = player.getStackInHand(hand);
        if (!stack.isOf(Items.COD) && !stack.isOf(Items.SALMON)) return super.interactMob(player, hand);
        if (getWorld().isClient) return ActionResult.SUCCESS;
        if (isBaby()) {
            if (age - lastParentFeedAge < 20) return ActionResult.CONSUME;
            lastParentFeedAge = age;
            growingTicks = Math.max(0, growingTicks - 600);
            if (growingTicks == 0) breedingCooldown = MATURING_COOLDOWN;
            syncGrowth();
            heal(2);
        } else {
            if (!Nesting.enabled() || breedingCooldown > 0 || loveTicks > 0) {
                player.sendMessage(
                        Text.literal(
                                breedingCooldown > 0
                                        ? "This heron is resting before nesting again."
                                        : "This heron is already ready to find a partner."),
                        true);
                return ActionResult.CONSUME;
            }
            if (getWorld() instanceof ServerWorld server && !HeronPopulation.canAdd(server, getBlockPos())) {
                player.sendMessage(
                        Text.literal(
                                "This stretch of river is full: no more herons will nest here until there is room."),
                        true);
                return ActionResult.CONSUME;
            }
            loveTicks = 1200;
            nextNestingCheckAge = age + 10;
        }
        if (!player.getAbilities().creativeMode) stack.decrement(1);
        if (getWorld() instanceof ServerWorld server)
            server.spawnParticles(ParticleTypes.HEART, getX(), getY() + getHeight(), getZ(), 5, .3, .2, .3, .01);
        return ActionResult.CONSUME;
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        nbt.putInt("RRChickAge", growingTicks);
        nbt.putInt("RRChickTotal", growingTotal);
        nbt.putInt("RRBreedingCooldown", breedingCooldown);
        nbt.putInt("RRLoveTicks", loveTicks);
        nbt.putInt("RRNextFlight", Math.max(0, nextFlightAge - age));
        nbt.putInt("RRNextFisheryRaid", Math.clamp(nextFisheryRaidAge - age, 0, 2400));
        nbt.putLong(
                "RRPopulationArrival",
                populationArrival == Long.MIN_VALUE ? getWorld().getTime() : populationArrival);
        nbt.putBoolean("RRNeedsMigration", dispersalRequired || migrationTarget != null);
        if (migrationTarget != null) nbt.putLong("RRMigrationTarget", migrationTarget.asLong());
        if (nestPos != null) nbt.putLong("RRNest", nestPos.asLong());
        if (placed) nbt.putBoolean("RRPlaced", true);
        // A saved bird resumes safely under gravity, never frozen in mid-flight.
        if (isFlying()) nbt.putBoolean("NoGravity", false);
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        growingTotal = Math.clamp(
                nbt.contains("RRChickTotal") ? nbt.getInt("RRChickTotal") : Nesting.growthTicks(), 20, 144000);
        growingTicks = Math.clamp(nbt.getInt("RRChickAge"), 0, growingTotal);
        breedingCooldown = Math.clamp(nbt.getInt("RRBreedingCooldown"), 0, NESTING_COOLDOWN);
        loveTicks = Math.clamp(nbt.getInt("RRLoveTicks"), 0, 1200);
        nextFlightAge = age + Math.clamp(nbt.contains("RRNextFlight") ? nbt.getInt("RRNextFlight") : 1200, 20, 6000);
        nextFisheryRaidAge =
                age + Math.clamp(nbt.contains("RRNextFisheryRaid") ? nbt.getInt("RRNextFisheryRaid") : 200, 20, 2400);
        restoredRaidSchedule = nbt.contains("RRNextFisheryRaid");
        nestPos = nbt.contains("RRNest") ? BlockPos.fromLong(nbt.getLong("RRNest")) : null;
        placed = nbt.getBoolean("RRPlaced");
        populationArrival = nbt.contains("RRPopulationArrival")
                ? nbt.getLong("RRPopulationArrival")
                : getWorld().getTime() - 24000;
        newcomer = false;
        dispersalRequired = nbt.getBoolean("RRNeedsMigration") || nbt.contains("RRMigrationTarget");
        migrationTarget = null;
        migrationRoute = null;
        nextPopulationCheckAge = age + 30;
        setNoGravity(false);
        dataTracker.set(AIRBORNE, false);
        clearHeldFish();
        setPhase(IDLE, false);
        syncGrowth();
    }

    @Override
    public boolean handleFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    public void travel(Vec3d input) {
        if (isFlying()) {
            // Flight steering is server-side; regular collision-aware movement
            // still handles walls and roofs. No position teleport is involved.
            if (isLogicalSideForUpdatingMovement()) move(MovementType.SELF, getVelocity());
            updateLimbs(false);
        } else super.travel(input);
    }

    private boolean flightEnabled() {
        return RiversAndRoots.CONFIG == null || RiversAndRoots.CONFIG.heronFlightEnabled;
    }

    private boolean quietPhase() {
        return getFishingPhase() == IDLE
                || getFishingPhase() == RESTING
                || getFishingPhase() == SLEEPING
                || getFishingPhase() == SHELTERING;
    }

    private boolean sleepy() {
        return getWorld().getDimension().hasSkyLight()
                && HeronSchedule.sleepingHour(getWorld().getTimeOfDay());
    }

    private boolean storm() {
        // A wading bird's feet sit below the water surface, which vanilla
        // weather checks treat as covered. Exposure belongs at its head.
        BlockPos exposed = BlockPos.ofFloored(getX(), getEyeY(), getZ());
        return getWorld().hasRain(exposed)
                || getWorld().isThundering() && getWorld().isSkyVisible(exposed);
    }

    @Nullable
    private PlayerEntity nearbyThreat() {
        if (isDefendingNest() && age >= forcedFleeUntil) return null;
        return getWorld()
                .getClosestPlayer(
                        getX(),
                        getY(),
                        getZ(),
                        4.0,
                        entity -> entity instanceof PlayerEntity player
                                && !player.isSpectator()
                                && !player.getAbilities().creativeMode
                                && !dev.riversandroots.content.RiverkeeperEquipment.quietApproach(player)
                                && !dev.riversandroots.riverkeeper.ViewingHideBlock.isQuietlyWatchingFromHide(player)
                                && (!player.isSneaking() || squaredDistanceTo(player) < 1.75 * 1.75));
    }

    private void faceForward() {
        double yaw = Math.toRadians(bodyYaw);
        getLookControl().lookAt(getX() - Math.sin(yaw) * 3, getEyeY() - .2, getZ() + Math.cos(yaw) * 3, 5, 4);
    }

    private boolean landingCell(BlockPos pos) {
        // Habitat reads the four neighbouring water cells. Check that whole
        // footprint before querying it so a shore search cannot load a chunk.
        if (!getWorld().isChunkLoaded(pos.add(-1, 0, -1))
                || !getWorld().isChunkLoaded(pos.add(1, 0, 1))
                || !HeronHabitat.isWadingCell(getWorld(), pos)) return false;
        Box at =
                getBoundingBox().offset(pos.getX() + .5 - getX(), pos.getY() + .025 - getY(), pos.getZ() + .5 - getZ());
        return getWorld().isSpaceEmpty(this, at);
    }

    private boolean clearFlightSegment(Vec3d from, Vec3d to) {
        double length = from.distanceTo(to);
        int steps = Math.max(1, (int) Math.ceil(length / .45));
        if (steps > 80) return false;
        for (int i = 1; i <= steps; i++) {
            Vec3d point = from.lerp(to, (double) i / steps);
            Box at = getBoundingBox().offset(point.subtract(getPos()));
            if (!getWorld().isChunkLoaded(BlockPos.ofFloored(at.minX, at.minY, at.minZ))
                    || !getWorld().isChunkLoaded(BlockPos.ofFloored(at.maxX, at.maxY, at.maxZ))) return false;
            if (!getWorld().isSpaceEmpty(this, at)) return false;
        }
        return true;
    }

    private boolean clearFlightPath(Vec3d from, List<Vec3d> points) {
        Vec3d previous = from;
        for (Vec3d point : points) {
            if (!clearFlightSegment(previous, point)) return false;
            previous = point;
        }
        return true;
    }

    /** Where a bird standing on this cell has its feet; the small lift keeps collision checks off the ground. */
    private static Vec3d landingPoint(BlockPos cell) {
        return new Vec3d(cell.getX() + .5, cell.getY() + .025, cell.getZ() + .5);
    }

    @Nullable
    private FlightPlan planFlight(BlockPos target) {
        if (!landingCell(target) || target.getSquaredDistance(getBlockPos()) < 16) return null;
        return planRoute(target, landingPoint(target), false);
    }

    /**
     * Plans a flight to a landing point. A heron leaps forward and climbs at an angle, cruises, and glides in to
     * land, the glide steepening at the end as it flares and drops onto its feet. Where that shape is blocked,
     * steeper climbs and drops are tried, down to straight up and straight down into a tight spot. Every part is
     * collision-checked; null if no shape is clear. An airborne bird does not leap, and climbs only if it must.
     */
    @Nullable
    private FlightPlan planRoute(BlockPos target, Vec3d landing, boolean airborne) {
        Vec3d from = getPos();
        double dx = landing.x - from.x, dz = landing.z - from.z, distance = Math.sqrt(dx * dx + dz * dz);
        Vec3d heading = distance < 1.0E-3 ? Vec3d.ZERO : new Vec3d(dx / distance, 0, dz / distance);
        double climbRun = airborne ? AIRBORNE_CLIMB_RUN : CLIMB_RUN;
        double low = Math.max(from.y, landing.y) + (airborne ? 0 : HOP_HEIGHT);
        double high =
                airborne ? Math.max(from.y, landing.y + CRUISE_HEIGHT) : Math.max(from.y, landing.y) + CRUISE_HEIGHT;
        // The height at which the climb and the glide, each at its own angle, just fill the distance: a short hop
        // flies lower rather than steeper.
        double fit = (distance + climbRun * from.y + GLIDE_RUN * landing.y) / (climbRun + GLIDE_RUN);
        double cruise = Math.max(low, Math.min(fit, high));
        FlightPlan plan = planRoute(target, from, landing, heading, distance, cruise, climbRun, airborne);
        // A low hop can be blocked where the full cruising height is clear.
        if (plan == null && cruise < high)
            plan = planRoute(target, from, landing, heading, distance, high, climbRun, airborne);
        if (plan == null && airborne && clearFlightSegment(from, landing))
            plan = new FlightPlan(target.toImmutable(), List.of(landing), -1);
        return plan;
    }

    @Nullable
    private FlightPlan planRoute(
            BlockPos target,
            Vec3d from,
            Vec3d landing,
            Vec3d heading,
            double distance,
            double cruise,
            double climbRun,
            boolean airborne) {
        double climbHeight = Math.max(0, cruise - from.y), glideHeight = cruise - landing.y;
        double climb = climbRun * climbHeight, glide = GLIDE_RUN * glideHeight;
        // Too short for both at their own angles: both steepen alike.
        double scale = Math.min(1, distance / Math.max(1.0E-3, climb + glide));
        climb *= scale;
        glide *= scale;
        List<Vec3d> rising = null;
        for (double run : new double[] {climb, 0}) {
            List<Vec3d> points = climbCurve(from, heading, run, climbHeight, airborne ? 1 : CLIMB_CURVE);
            if (clearFlightPath(from, points)) {
                rising = points;
                break;
            }
            if (run == 0) return null;
        }
        List<Vec3d> falling = null;
        double tried = -1;
        for (double run : new double[] {glide, Math.min(glide, STEEP_RUN * glideHeight), 0}) {
            if (run == tried) continue;
            tried = run;
            List<Vec3d> points = glideCurve(landing, heading, run, glideHeight);
            if (clearFlightPath(points.getFirst(), points.subList(1, points.size()))) {
                falling = points;
                break;
            }
        }
        if (falling == null) return null;
        Vec3d top = rising.isEmpty() ? from : rising.getLast();
        if (!clearFlightSegment(top, falling.getFirst())) return null;
        List<Vec3d> path = new ArrayList<>(rising);
        path.addAll(falling);
        return new FlightPlan(target.toImmutable(), List.copyOf(path), rising.size());
    }

    /**
     * Waypoints climbing {@code height} over {@code run} along {@code heading}. A curve below 1 makes the first
     * stride the steepest, as the legs push off, and levels out towards the top. A run of 0 climbs straight up.
     */
    private static List<Vec3d> climbCurve(Vec3d from, Vec3d heading, double run, double height, double curve) {
        List<Vec3d> points = new ArrayList<>();
        if (height < 1.0E-3) return points;
        int steps = Math.max(1, (int) Math.ceil(run / WAYPOINT_SPACING));
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            points.add(from.add(heading.multiply(run * t)).add(0, height * Math.pow(t, curve), 0));
        }
        return points;
    }

    /**
     * Waypoints gliding down {@code height} over {@code run} onto {@code landing}, arriving along {@code heading};
     * the first is the top of the glide. The glide steepens towards the end, so the bird drops the last stretch
     * almost vertically. A run of 0 drops straight down.
     */
    private static List<Vec3d> glideCurve(Vec3d landing, Vec3d heading, double run, double height) {
        List<Vec3d> points = new ArrayList<>();
        int steps = Math.max(1, (int) Math.ceil(run / WAYPOINT_SPACING));
        for (int i = 0; i <= steps; i++) {
            double t = 1 - (double) i / steps;
            points.add(landing.subtract(heading.multiply(run * t)).add(0, height * Math.pow(t, GLIDE_CURVE), 0));
        }
        return points;
    }

    /** Request a checked flight, used by family returns as well as normal relocation. */
    public boolean requestFlightTo(BlockPos target) {
        if (getWorld().isClient || isBaby() || isFlying() || !flightEnabled() || hasVehicle()) return false;
        FlightPlan plan = planFlight(target);
        if (plan == null) return false;
        pendingFlight = plan;
        return true;
    }

    @Nullable
    private FlightPlan chooseFlight(@Nullable PlayerEntity threat) {
        List<BlockPos> candidates = new ArrayList<>();
        BlockPos origin = getBlockPos();
        for (int distance : new int[] {7, 10, 13})
            for (int[] direction : DIRECTIONS) {
                for (int dy : new int[] {0, 1, -1, 2, -2}) {
                    BlockPos p = origin.add(direction[0] * distance, dy, direction[1] * distance);
                    if (landingCell(p)) {
                        candidates.add(p);
                        break;
                    }
                }
            }
        Vec3d avoid = threat != null ? threat.getPos() : age < forcedFleeUntil ? damageThreat : null;
        candidates.sort(Comparator.comparingDouble((BlockPos p) -> avoid == null
                        ? -p.getSquaredDistance(origin)
                        : p.toCenterPos().squaredDistanceTo(avoid))
                .reversed());
        for (int i = 0; i < Math.min(12, candidates.size()); i++) {
            FlightPlan plan = planFlight(candidates.get(i));
            if (plan != null) return plan;
        }
        return null;
    }

    /**
     * A checked flight: waypoints ending on the landing point. Those before {@code descent} climb; the one at
     * {@code descent} is the top of the glide, reached at cruising speed; the rest glide in to land.
     */
    private record FlightPlan(BlockPos target, List<Vec3d> path, int descent) {
        Vec3d landing() {
            return path.getLast();
        }
    }

    /** Cruising height above the higher of take-off and landing. */
    private static final double CRUISE_HEIGHT = 2.4;

    /** The least a short hop climbs above the higher of take-off and landing. */
    private static final double HOP_HEIGHT = 1.2;

    /**
     * Take-off: horizontal run per block climbed, and the curve of the climb. The first stride is steep, the rest
     * flattens to about 20 degrees at cruising height; on average about 32 degrees.
     */
    private static final double CLIMB_RUN = 1.6, CLIMB_CURVE = .6;

    /** An airborne bird climbs, if it has to, in a straight line of about 35 degrees. */
    private static final double AIRBORNE_CLIMB_RUN = 1.4;

    /**
     * Glide in: horizontal run per block of descent for the usual glide (about 34 degrees on average) and the steep
     * drop into a tight spot (about 59). GLIDE_CURVE steepens the end of each, where the bird flares and drops.
     */
    private static final double GLIDE_RUN = 1.5, STEEP_RUN = .6, GLIDE_CURVE = .7;

    private static final double WAYPOINT_SPACING = .5;

    /**
     * The bird steers for the first waypoint at least this far ahead (squared), which rounds the path's corners. No
     * further than the old take-off corner was cut, so a straight climb out of a tight spot still clears its edge.
     */
    private static final double PURSUIT_SQUARED = .12;

    /**
     * Landing starts this far (squared, in blocks) from the landing point. The braking descent below then
     * touches down about halfway through the landing animation, as the legs reach the ground (HeronAnimation).
     */
    private static final double LANDING_REACH_SQUARED = 1.44;

    /** The final descent slows from cruising speed to a gentle touchdown over its last block or so. */
    private static double brakingSpeed(double cruise, double distance) {
        return Math.min(cruise, .05 + .11 * distance);
    }

    /** A step that would pass the landing point ends on it instead, so the bird stands on the ground. */
    private static Vec3d stopAt(Vec3d velocity, Vec3d difference) {
        return velocity.lengthSquared() > difference.lengthSquared() ? difference : velocity;
    }

    private boolean touchedDown(Vec3d difference) {
        return difference.lengthSquared() < .0004 || isOnGround() && difference.lengthSquared() < .25;
    }

    private boolean landingAnimationDone() {
        return getFishingPhase() == LANDING && getPhaseTicks(0) >= LANDING_TICKS;
    }

    /** Flies a FlightPlan from waypoint to waypoint, ending with a braking glide that lands halfway through LANDING. */
    private final class FlightPath {
        private final FlightPlan plan;
        private int waypoint, landedTicks;
        private boolean landed;

        FlightPath(FlightPlan plan) {
            this.plan = plan;
        }

        /** True once the bird has landed and the landing animation is over. */
        boolean landed() {
            return landed;
        }

        /**
         * One tick of flight. Returns true when the flight is over: landed (see {@link #landed()}), or blocked,
         * when the caller ends the flight and the bird drops.
         */
        boolean tick(boolean collisionEnds) {
            List<Vec3d> path = plan.path();
            int last = path.size() - 1;
            while (waypoint < last && getPos().squaredDistanceTo(path.get(waypoint)) < PURSUIT_SQUARED) waypoint++;
            Vec3d target = path.get(waypoint);
            Vec3d difference = target.subtract(getPos());
            double toLanding = getPos().distanceTo(plan.landing());
            if (toLanding * toLanding < LANDING_REACH_SQUARED && getFishingPhase() != LANDING) setPhase(LANDING, false);
            if (waypoint == last && (landedTicks > 0 || touchedDown(difference))) {
                // At touchdown the bird is within .02 of the landing point, which floats .025 above the block:
                // close that gap and step down onto the block, so the feet stand on it and nothing drops later.
                boolean settle = landedTicks == 0 && !isOnGround();
                setVelocity(settle ? difference.add(0, -.05, 0) : Vec3d.ZERO);
                landed = ++landedTicks >= LANDING_TICKS || landingAnimationDone();
                return landed;
            }
            double speed =
                    waypoint < plan.descent() ? .21 : waypoint == plan.descent() ? .26 : brakingSpeed(.16, toLanding);
            Vec3d desired = difference.lengthSquared() < 1.0E-4
                    ? Vec3d.ZERO
                    : difference.normalize().multiply(Math.min(speed, difference.length()));
            Vec3d velocity = getVelocity().lerp(desired, .35);
            if (waypoint == last) velocity = stopAt(velocity, difference);
            if (!clearFlightSegment(getPos(), getPos().add(velocity)) || horizontalCollision && collisionEnds)
                return true;
            setVelocity(velocity);
            turnTowards(velocity.x, velocity.z, 12);
            getLookControl().lookAt(target.x, target.y + getStandingEyeHeight(), target.z, 10, 8);
            return false;
        }
    }

    private void turnTowards(double dx, double dz, float maxStep) {
        if (dx * dx + dz * dz <= 1.0E-4) return;
        float yaw = (float) (Math.atan2(-dx, dz) * 180 / Math.PI);
        setYaw(MathHelper.stepUnwrappedAngleTowards(getYaw(), yaw, maxStep));
        setBodyYaw(getYaw());
        setHeadYaw(getYaw());
    }

    @Nullable
    private BlockPos approachNest(BlockPos nest) {
        List<BlockPos> banks = nestBanks(nest);
        return banks.isEmpty() ? null : banks.getFirst();
    }

    /** Safe dry bank cells within four blocks of a nest, nearest the bird first. */
    private List<BlockPos> nestBanks(BlockPos nest) {
        List<BlockPos> banks = new ArrayList<>();
        // Nests can sit four blocks back from water. Adults care for those
        // nests from the nearest safe bank; their normal walking stays on shore.
        for (int dx = -4; dx <= 4; dx++)
            for (int dz = -4; dz <= 4; dz++) {
                if (dx * dx + dz * dz > 16) continue;
                if (dx == 0 && dz == 0) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos p = nest.add(dx, dy, dz);
                    if (landingCell(p) && !HeronHabitat.isWater(getWorld(), p)) banks.add(p);
                }
            }
        // Stable: of equally near banks, the first found is still chosen.
        banks.sort(Comparator.comparingDouble(p -> p.toCenterPos().squaredDistanceTo(getPos())));
        return banks;
    }

    @Nullable
    private Path restPath(boolean shelter) {
        if (getNavigation() instanceof HeronNavigation navigation) navigation.clearSearchDeferral();
        List<BlockPos> candidates = new ArrayList<>();
        for (int distance = 1; distance <= 10; distance++)
            for (int[] direction : DIRECTIONS) {
                for (int dy : new int[] {0, 1, -1}) {
                    BlockPos p = getBlockPos().add(direction[0] * distance, dy, direction[1] * distance);
                    if (!landingCell(p)
                            || HeronHabitat.isWater(getWorld(), p)
                            || shelter && getWorld().isSkyVisible(p)) continue;
                    candidates.add(p);
                    break;
                }
            }
        if (nestPos != null) {
            BlockPos near = approachNest(nestPos);
            if (near != null && (!shelter || !getWorld().isSkyVisible(near))) candidates.add(0, near);
        }
        if (candidates.isEmpty()) return null;
        Path path =
                getNavigation().findPathTo(new HashSet<>(candidates.subList(0, Math.min(24, candidates.size()))), 0);
        return path != null && path.reachesTarget() ? path : null;
    }

    private final class FlightGoal extends Goal {
        private FlightPlan plan;
        private FlightPath flight;
        private int ticks;
        private boolean finished;

        FlightGoal() {
            setControls(EnumSet.of(Control.MOVE, Control.LOOK, Control.JUMP));
        }

        @Override
        public boolean canStart() {
            boolean injured = age < forcedFleeUntil;
            if (isBaby() && !injured
                    || !flightEnabled()
                    || hasVehicle()
                    || isSubmergedInWater()
                    || flightGoalRunning
                    || isMigrating() && !injured
                    || !(isOnGround() || isTouchingWater() || injured)) return false;
            if (pendingFlight != null) {
                plan = pendingFlight;
                pendingFlight = null;
                return true;
            }
            PlayerEntity threat = nearbyThreat();
            boolean scared = threat != null || injured;
            boolean waterRescue =
                    !isBaby() && isTouchingWater() && !HeronHabitat.isWadingCell(getWorld(), getBlockPos());
            if (scared && age < nextThreatFlightAge) return false;
            if (!scared && waterRescue && age < nextWaterFlightAge) return false;
            if (!scared && !waterRescue && (age < nextFlightAge || !quietPhase() || sleepy() || storm())) return false;
            plan = chooseFlight(threat);
            if (plan == null && injured) plan = emergencyEscape();
            // Failing to find a route is not a completed escape. Previously the
            // 100-tick threat cooldown consumed the entire 100-tick fear window,
            // so one obstruction let a damaged night-time bird go back to sleep.
            if (scared) nextThreatFlightAge = age + (plan == null ? 8 : 100);
            if (waterRescue) nextWaterFlightAge = age + (plan == null ? 40 : 160);
            nextFlightAge = age + (plan == null ? 80 : scared ? 120 : 600);
            return plan != null;
        }

        @Override
        public void start() {
            ticks = 0;
            finished = false;
            flight = new FlightPath(plan);
            flightGoalRunning = true;
            getNavigation().stop();
            setVelocity(Vec3d.ZERO);
            setNoGravity(true);
            setJumping(false);
            dataTracker.set(AIRBORNE, true);
            setPhase(TAKEOFF, false);
            fallDistance = 0;
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public boolean shouldContinue() {
            return !finished && ticks < 240 && isAlive() && isFlying() && !hasVehicle() && flightEnabled();
        }

        @Override
        public void tick() {
            ticks++;
            fallDistance = 0;
            // The first power stroke starts from a planted crouch. Let the synchronized three-tick anticipation
            // finish before the leap, turning in it to face the way the bird will go.
            if (ticks <= 3) {
                setVelocity(Vec3d.ZERO);
                turnTowards(plan.landing().x - getX(), plan.landing().z - getZ(), 45);
                return;
            }
            if (getFishingPhase() == TAKEOFF && ticks >= TAKEOFF_TICKS) setPhase(FLYING, false);
            finished = flight.tick(ticks > 4);
        }

        @Override
        public void stop() {
            flightGoalRunning = false;
            dataTracker.set(AIRBORNE, false);
            setNoGravity(false);
            fallDistance = 0;
            setVelocity(getVelocity().multiply(.3, .1, .3));
            setPhase(IDLE, false);
            nextFlightAge = age + 1200 + random.nextInt(1200);
            nextRoutineAge = age + 30;
        }
    }

    /** A damage reaction can use ordinary dry ground when no shoreline landing is available. */
    @Nullable
    private FlightPlan emergencyEscape() {
        List<BlockPos> candidates = new ArrayList<>();
        for (int distance : new int[] {6, 10, 14})
            for (int[] direction : DIRECTIONS) {
                for (int dy : new int[] {0, 1, -1, 2, -2, -3}) {
                    BlockPos p = getBlockPos().add(direction[0] * distance, dy, direction[1] * distance);
                    if (!getWorld().isChunkLoaded(p)
                            || !getWorld().getFluidState(p).isEmpty()
                            || getWorld()
                                    .getBlockState(p.down())
                                    .getCollisionShape(getWorld(), p.down())
                                    .isEmpty()) continue;
                    Box at = getBoundingBox()
                            .offset(p.getX() + .5 - getX(), p.getY() + .025 - getY(), p.getZ() + .5 - getZ());
                    if (getWorld().isSpaceEmpty(this, at)) {
                        candidates.add(p);
                        break;
                    }
                }
            }
        if (damageThreat != null)
            candidates.sort(
                    Comparator.comparingDouble((BlockPos p) -> p.toCenterPos().squaredDistanceTo(damageThreat))
                            .reversed());
        for (BlockPos p : candidates) {
            FlightPlan plan = planRoute(p, landingPoint(p), false);
            if (plan != null) return plan;
        }
        return null;
    }

    /**
     * Parents make real, collision-checked warning swoops and pecks close to their damaged nest. A parent still in the
     * air when the defence ends flies back and lands on a bank beside the nest.
     */
    private final class NestDefenceGoal extends Goal {
        @Nullable
        private PlayerEntity player;

        /** The defended nest, kept for the flight home after the defence (and defendedNest) has ended. */
        @Nullable
        private BlockPos home;

        @Nullable
        private FlightPath homeward;

        private int ticks;
        private int homewardTicks;
        private int nextPeck;
        private boolean aerial;
        private boolean finished;

        NestDefenceGoal() {
            setControls(EnumSet.of(Control.MOVE, Control.LOOK, Control.JUMP));
        }

        @Override
        public boolean canStart() {
            if (!isDefendingNest()
                    || isBaby()
                    || age < forcedFleeUntil
                    || hasVehicle()
                    || !(getWorld() instanceof ServerWorld server)) return false;
            player = server.getPlayerByUuid(nestThreat);
            return player != null
                    && player.isAlive()
                    && !player.isSpectator()
                    && !player.getAbilities().creativeMode
                    && defendedNest != null
                    && player.squaredDistanceTo(defendedNest.toCenterPos()) <= 24 * 24;
        }

        @Override
        public boolean shouldContinue() {
            if (homeward != null)
                return !finished && homewardTicks < 240 && isAlive() && isFlying() && !hasVehicle() && flightEnabled();
            if (ticks < 600 && canDefend()) return true;
            // The defence is over. Rather than drop from the air, land beside the nest; with no clear way down to
            // any bank there, stop and drop as before.
            if (!isFlying() || !isAlive() || hasVehicle() || !flightEnabled() || home == null) return false;
            FlightPlan plan = planLandingNear(home);
            if (plan == null) return false;
            homeward = new FlightPath(plan);
            homewardTicks = 0;
            return true;
        }

        /** A checked flight down to the reachable bank beside the nest that is nearest the bird. */
        @Nullable
        private FlightPlan planLandingNear(BlockPos nest) {
            List<BlockPos> banks = nestBanks(nest);
            for (int i = 0; i < Math.min(6, banks.size()); i++) {
                FlightPlan plan = planRoute(banks.get(i), landingPoint(banks.get(i)), true);
                if (plan != null) return plan;
            }
            return null;
        }

        private boolean canDefend() {
            return player != null
                    && player.isAlive()
                    && !player.isSpectator()
                    && !player.getAbilities().creativeMode
                    && isDefendingNest()
                    && age >= forcedFleeUntil
                    && !hasVehicle()
                    && defendedNest != null
                    && player.squaredDistanceTo(defendedNest.toCenterPos()) <= 24 * 24;
        }

        @Override
        public void start() {
            ticks = nextPeck = 0;
            home = defendedNest;
            homeward = null;
            finished = false;
            getNavigation().stop();
            setPhase(IDLE, false);
            aerial = flightEnabled() && clearFlightSegment(getPos(), getPos().add(0, 1.3, 0));
            if (aerial) {
                dataTracker.set(AIRBORNE, true);
                setNoGravity(true);
                setPhase(TAKEOFF, false);
            }
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            ticks++;
            fallDistance = 0;
            if (homeward != null) {
                homewardTicks++;
                if (getFishingPhase() == TAKEOFF && ticks >= TAKEOFF_TICKS) setPhase(FLYING, false);
                finished = homeward.tick(true);
                return;
            }
            if (defendedNest != null) home = defendedNest;
            if (player == null) return;
            getLookControl().lookAt(player, 25, 20);
            if (aerial) {
                if (ticks == TAKEOFF_TICKS) setPhase(FLYING, false);
                Vec3d aim = ticks <= TAKEOFF_TICKS
                        ? getPos().add(0, .14, 0)
                        : player.getPos().add(0, .45, 0);
                Vec3d d = aim.subtract(getPos());
                Vec3d velocity =
                        d.lengthSquared() < .01 ? Vec3d.ZERO : d.normalize().multiply(Math.min(.28, d.length()));
                if (clearFlightSegment(getPos(), getPos().add(velocity))) {
                    setVelocity(getVelocity().lerp(velocity, .35));
                    if (d.horizontalLengthSquared() > .01) {
                        setYaw((float) (Math.atan2(-d.x, d.z) * 180 / Math.PI));
                        setBodyYaw(getYaw());
                        setHeadYaw(getYaw());
                    }
                } else {
                    aerial = false;
                    dataTracker.set(AIRBORNE, false);
                    setNoGravity(false);
                    setPhase(IDLE, false);
                }
            } else if (ticks % 10 == 1) getNavigation().startMovingTo(player, 1.35);
            if (ticks >= nextPeck && squaredDistanceTo(player) < 4.8 && canSee(player)) {
                tryAttack(player);
                nextPeck = ticks + 25;
                if (!isFlying() && age >= nextWingSoundAge) {
                    RiverSounds.playWildlife(HeronEntity.this, RiverSounds.HERON_FLAP, .25F, 1.1F);
                    nextWingSoundAge = age + 12;
                }
            }
        }

        @Override
        public void stop() {
            getNavigation().stop();
            dataTracker.set(AIRBORNE, false);
            setNoGravity(false);
            setVelocity(getVelocity().multiply(.4, .1, .4));
            fallDistance = 0;
            setPhase(IDLE, false);
            setTarget(null);
            nextRoutineAge = age + 20;
            homeward = null;
        }
    }

    /** Follows the connected-water route rather than flying straight across bends or dry land. */
    private final class MigrationGoal extends Goal {
        private static final double HEIGHT = 3.2;
        private HeronPopulation.Route route;
        private int ticks, waypoint, stage, climbWaypoint, cruiseFrom;
        private boolean finished, success, walking;
        private List<Vec3d> climb;

        @Nullable
        private FlightPath glide;

        @Nullable
        private Path groundPath;

        private Vec3d lastProgress;

        MigrationGoal() {
            setControls(EnumSet.of(Control.MOVE, Control.LOOK, Control.JUMP));
        }

        @Override
        public boolean canStart() {
            if (migrationRoute == null
                    || migrationTarget == null
                    || hasVehicle()
                    || isSubmergedInWater()
                    || isDefendingNest()
                    || age < forcedFleeUntil) return false;
            route = migrationRoute;
            groundPath = null;
            walking = !flightEnabled() || !planClimb();
            if (walking) {
                groundPath = getNavigation().findPathTo(route.landing(), 0);
                if (navigationDeferred()) return false;
                boolean corridor = groundPath != null && getWorld() instanceof ServerWorld;
                if (corridor)
                    for (int n = 0; n < groundPath.getLength(); n++) {
                        if (!HeronPopulation.canTraverse(
                                (ServerWorld) getWorld(),
                                groundPath.getNodePos(n),
                                route.water().getFirst(),
                                HeronEntity.this)) {
                            corridor = false;
                            break;
                        }
                    }
                if (!corridor || !groundPath.reachesTarget() || groundPath.getLength() < 2) {
                    migrationTarget = null;
                    migrationRoute = null;
                    newcomer = true;
                    nextPopulationCheckAge = age + 240;
                    return false;
                }
            }
            return true;
        }

        /**
         * Leap and climb at an angle to cruising height over a point of the route far enough ahead for the whole
         * climb, skipping the route before it; straight up where that is blocked.
         */
        private boolean planClimb() {
            Vec3d from = getPos();
            List<BlockPos> water = route.water();
            int ahead = 0;
            while (ahead < water.size() - 1
                    && cruisePoint(water.get(ahead)).subtract(from).horizontalLength() < CLIMB_RUN * HEIGHT) ahead++;
            Vec3d top = cruisePoint(water.get(ahead));
            Vec3d run = top.subtract(from).multiply(1, 0, 1);
            if (top.y - from.y > 1 && run.horizontalLength() > 1) {
                climb = climbCurve(from, run.normalize(), run.horizontalLength(), top.y - from.y, CLIMB_CURVE);
                cruiseFrom = ahead + 1;
                if (clearFlightPath(from, climb)) return true;
            }
            climb = List.of(from.add(0, HEIGHT, 0));
            cruiseFrom = 0;
            return clearFlightPath(from, climb);
        }

        private static Vec3d cruisePoint(BlockPos water) {
            return new Vec3d(water.getX() + .5, water.getY() + HEIGHT, water.getZ() + .5);
        }

        @Override
        public void start() {
            ticks = waypoint = stage = climbWaypoint = 0;
            glide = null;
            finished = success = false;
            lastProgress = getPos();
            getNavigation().stop();
            setVelocity(Vec3d.ZERO);
            setNoGravity(!walking);
            dataTracker.set(AIRBORNE, !walking);
            setPhase(walking ? IDLE : TAKEOFF, false);
            fallDistance = 0;
            if (walking) finished = !getNavigation().startMovingAlong(groundPath, .95);
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public boolean shouldContinue() {
            return !finished
                    && ticks < 1400
                    && isAlive()
                    && (walking || isFlying() && flightEnabled())
                    && !hasVehicle()
                    && age >= forcedFleeUntil;
        }

        @Override
        public void tick() {
            ticks++;
            fallDistance = 0;
            if (walking) {
                Path current = getNavigation().getCurrentPath();
                if (current != null
                        && !current.isFinished()
                        && getWorld() instanceof ServerWorld server
                        && !HeronPopulation.canTraverse(
                                server,
                                current.getCurrentNodePos(),
                                route.water().getFirst(),
                                HeronEntity.this)) {
                    abort();
                    return;
                }
                if (getPos().squaredDistanceTo(route.landing().toBottomCenterPos()) < 1.5) {
                    success = getWorld() instanceof ServerWorld server
                            && HeronPopulation.freeDestination(server, route.landing(), HeronEntity.this);
                    finished = true;
                } else if (getNavigation().isIdle()) finished = true;
                if (ticks % 60 == 0) {
                    if (lastProgress.squaredDistanceTo(getPos()) < .04) finished = true;
                    lastProgress = getPos();
                }
                return;
            }
            if (stage == 0 && ticks <= 3) {
                // The take-off crouch, turning to face the way the climb goes.
                turnTowards(climb.getLast().x - getX(), climb.getLast().z - getZ(), 45);
                return;
            }
            if (getFishingPhase() == TAKEOFF && ticks >= TAKEOFF_TICKS) setPhase(FLYING, false);
            if (stage == 2) {
                tickGlide();
                return;
            }
            Vec3d target = null;
            if (stage == 0) {
                while (climbWaypoint < climb.size()
                        && getPos().squaredDistanceTo(climb.get(climbWaypoint)) < PURSUIT_SQUARED) climbWaypoint++;
                if (climbWaypoint < climb.size()) target = climb.get(climbWaypoint);
                else {
                    stage = 1;
                    waypoint = cruiseFrom;
                }
            }
            if (stage == 1) {
                BlockPos point =
                        route.water().get(Math.min(waypoint, route.water().size() - 1));
                if (!getWorld().isChunkLoaded(point)
                        || !HeronHabitat.isWater(getWorld(), point)
                        || getWorld() instanceof ServerWorld server
                                && !HeronPopulation.canTraverse(
                                        server, point, route.water().getFirst(), HeronEntity.this)) {
                    abort();
                    return;
                }
                target = cruisePoint(point);
                if (getPos().squaredDistanceTo(target) < .25) {
                    boolean end = ++waypoint >= route.water().size();
                    Vec3d landing = landingPoint(route.landing());
                    // Glide in once the landing is within a glide's reach, or at the latest from the end of the route.
                    if (end || landing.subtract(getPos()).horizontalLength() <= GLIDE_RUN * (getY() - landing.y)) {
                        FlightPlan plan = getWorld() instanceof ServerWorld server
                                        && landingCell(route.landing())
                                        && HeronPopulation.freeDestination(server, route.landing(), HeronEntity.this)
                                ? planRoute(route.landing(), landing, true)
                                : null;
                        if (plan != null) {
                            stage = 2;
                            glide = new FlightPath(plan);
                            tickGlide();
                            return;
                        }
                        if (end) {
                            abort();
                            return;
                        }
                    }
                }
            }
            Vec3d delta = target.subtract(getPos());
            double speed = stage == 0 ? .21 : .30;
            Vec3d desired = delta.lengthSquared() < .0001
                    ? Vec3d.ZERO
                    : delta.normalize().multiply(Math.min(speed, delta.length()));
            Vec3d velocity = getVelocity().lerp(desired, .45);
            if (!clearFlightSegment(getPos(), getPos().add(velocity)) || horizontalCollision && ticks > 4) {
                abort();
                return;
            }
            setVelocity(velocity);
            if (velocity.horizontalLengthSquared() > .001) {
                float yaw = (float) (Math.atan2(-velocity.x, velocity.z) * 180 / Math.PI);
                setYaw(MathHelper.stepUnwrappedAngleTowards(getYaw(), yaw, 15));
                setBodyYaw(getYaw());
                setHeadYaw(getYaw());
            }
        }

        private void tickGlide() {
            if (!glide.tick(ticks > 4)) return;
            if (glide.landed()) success = finished = true;
            else abort();
        }

        private void abort() {
            finished = true;
            setVelocity(Vec3d.ZERO);
            getNavigation().stop();
        }

        @Override
        public void stop() {
            dataTracker.set(AIRBORNE, false);
            setNoGravity(false);
            fallDistance = 0;
            setVelocity(getVelocity().multiply(.3, .1, .3));
            setPhase(IDLE, false);
            migrationRoute = null;
            migrationTarget = null;
            newcomer = !success;
            if (success) {
                dispersalRequired = false;
                nestPos = null;
                clearHeldFish();
                populationArrival = getWorld().getTime();
            }
            nextPopulationCheckAge = age + (success ? 400 : 200);
            nextRoutineAge = age + 20;
            nextFlightAge = age + 1200;
        }
    }

    /**
     * A surplus bird with no free river to move on to flies up and away from the area, then is gone: emigration,
     * which is how a crowded stretch of river loses its extra birds.
     */
    private final class DepartureGoal extends Goal {
        private static final int FLIGHT_TICKS = 200;
        private static final double CLIMB = 3.2;
        private int ticks, waypoint;
        private List<Vec3d> climb;
        private Vec3d heading;

        DepartureGoal() {
            setControls(EnumSet.of(Control.MOVE, Control.LOOK, Control.JUMP));
        }

        @Override
        public boolean canStart() {
            if (!departing
                    || !flightEnabled()
                    || isFlying()
                    || hasVehicle()
                    || isSubmergedInWater()
                    || isDefendingNest()
                    || age < forcedFleeUntil
                    || !(isOnGround() || isTouchingWater())) return false;
            Vec3d rise = getPos().add(0, CLIMB, 0);
            if (!clearFlightSegment(getPos(), rise)) return false;
            // Away from whoever is watching, or any way at all.
            PlayerEntity watcher = getWorld().getClosestPlayer(HeronEntity.this, 64);
            Vec3d away = watcher == null
                    ? Vec3d.ZERO
                    : getPos().subtract(watcher.getPos()).multiply(1, 0, 1);
            if (away.lengthSquared() < .01) away = Vec3d.fromPolar(0, random.nextFloat() * 360);
            heading = away.normalize();
            // Leap forward and climb away at an angle; straight up where that is blocked.
            climb = climbCurve(getPos(), heading, CLIMB_RUN * CLIMB, CLIMB, CLIMB_CURVE);
            if (!clearFlightPath(getPos(), climb)) climb = List.of(rise);
            return true;
        }

        @Override
        public void start() {
            ticks = waypoint = 0;
            getNavigation().stop();
            clearHeldFish();
            setVelocity(Vec3d.ZERO);
            setNoGravity(true);
            dataTracker.set(AIRBORNE, true);
            setPhase(TAKEOFF, false);
            fallDistance = 0;
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public boolean shouldContinue() {
            return departing && isAlive() && isFlying() && flightEnabled() && !hasVehicle();
        }

        @Override
        public void tick() {
            ticks++;
            fallDistance = 0;
            if (ticks >= FLIGHT_TICKS
                    || ticks > TAKEOFF_TICKS * 2 && !getWorld().isPlayerInRange(getX(), getY(), getZ(), 64)) {
                discard();
                return;
            }
            if (ticks <= 3) {
                // The take-off crouch, turning to face away.
                turnTowards(heading.x, heading.z, 45);
                return;
            }
            if (ticks >= TAKEOFF_TICKS && getFishingPhase() != FLYING) setPhase(FLYING, false);
            while (waypoint < climb.size() && getPos().squaredDistanceTo(climb.get(waypoint)) < PURSUIT_SQUARED)
                waypoint++;
            Vec3d desired;
            if (waypoint < climb.size()) {
                Vec3d delta = climb.get(waypoint).subtract(getPos());
                desired = delta.normalize().multiply(Math.min(.21, delta.length()));
            } else desired = heading.multiply(.32).add(0, .1, 0);
            Vec3d velocity = getVelocity().lerp(desired, .45);
            // Flying on past the edge of the simulated world: the bird has gone, rather than hang there frozen.
            if (getWorld() instanceof ServerWorld server
                    && !server.shouldTickEntity(BlockPos.ofFloored(getPos().add(velocity.multiply(4))))) {
                discard();
                return;
            }
            if (!clearFlightSegment(getPos(), getPos().add(velocity))) {
                // Something in the way: climb over it, or wheel round and try another way.
                Vec3d up = new Vec3d(0, .2, 0);
                velocity = clearFlightSegment(getPos(), getPos().add(up)) ? up : Vec3d.ZERO;
                if (velocity == Vec3d.ZERO) heading = heading.rotateY((float) Math.PI / 2);
            }
            setVelocity(velocity);
            if (velocity.horizontalLengthSquared() > .001) {
                float yaw = (float) (Math.atan2(-velocity.x, velocity.z) * 180 / Math.PI);
                setYaw(MathHelper.stepUnwrappedAngleTowards(getYaw(), yaw, 15));
                setBodyYaw(getYaw());
                setHeadYaw(getYaw());
            }
        }

        @Override
        public void stop() {
            if (isRemoved()) return;
            dataTracker.set(AIRBORNE, false);
            setNoGravity(false);
            fallDistance = 0;
            setVelocity(getVelocity().multiply(.3, .1, .3));
            setPhase(IDLE, false);
            nextRoutineAge = age + 20;
            nextFlightAge = age + 1200;
        }
    }

    private final class DailyRestGoal extends Goal {
        private Path path;
        private byte phase;
        private int ticks, settledTicks;
        private boolean finished;
        private Vec3d progressPosition;

        DailyRestGoal() {
            setControls(EnumSet.of(Control.MOVE, Control.LOOK));
        }

        @Override
        public boolean canStart() {
            if (isBaby()
                    || isFlying()
                    || isMigrating()
                    || isDefendingNest()
                    || !quietPhase()
                    || age < 30
                    || age < nextRestSearchAge
                    || age < forcedFleeUntil
                    || nearbyThreat() != null
                    || hurtTime > 0
                    || isSubmergedInWater()) return false;
            boolean rain = storm();
            if (!rain
                    && !sleepy()
                    && !(age >= nextRestAge
                            && HeronSchedule.restingHour(getWorld().getTimeOfDay()))) return false;
            phase = rain ? SHELTERING : sleepy() ? SLEEPING : RESTING;
            path = restPath(rain);
            nextRestSearchAge = age + (navigationDeferred() ? 2 + getVisualSeed() % 2 : 40);
            // A null route may mean there is no dry bank within reach. Only a
            // supported bird can rest in place; deep water is not a sleep site.
            return !navigationDeferred() && (path != null || supportedRestPosition());
        }

        @Override
        public void start() {
            ticks = settledTicks = 0;
            finished = false;
            progressPosition = getPos();
            if (path != null && path.getLength() > 1)
                finished = !getNavigation().startMovingAlong(path, .85);
            else {
                getNavigation().stop();
                setPhase(phase, false);
            }
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public boolean shouldContinue() {
            if (finished
                    || hurtTime > 0
                    || age < forcedFleeUntil
                    || nearbyThreat() != null
                    || isSubmergedInWater()
                    || getNavigation().isIdle() && !supportedRestPosition()) return false;
            if (phase == SLEEPING) return sleepy() && !storm();
            if (phase == SHELTERING) return getWorld().isRaining() || getWorld().isThundering();
            return ticks < 200 && HeronSchedule.restingHour(getWorld().getTimeOfDay());
        }

        @Override
        public void tick() {
            ticks++;
            if (!getNavigation().isIdle()) {
                if (ticks > 160 || ticks % 40 == 0 && progressPosition.squaredDistanceTo(getPos()) < .04) {
                    finished = true;
                    return;
                }
                if (ticks % 40 == 0) progressPosition = getPos();
            }
            if (getNavigation().isIdle()) {
                settledTicks++;
                if (getFishingPhase() != phase) setPhase(phase, false);
                faceForward();
                // Huddling on an exposed dam is only a fallback. The old goal
                // retained MOVE for the entire rain event after a failed shelter
                // search, preventing both shore recovery and normal activity.
                // Successful covered shelter and night sleep remain undisturbed.
                if (phase == SHELTERING && settledTicks >= 160 + getVisualSeed() % 80 && storm()) finished = true;
            }
        }

        @Override
        public void stop() {
            getNavigation().stop();
            setPhase(IDLE, false);
            nextRestAge = age + 1000;
            nextRoutineAge = age + 20;
            if (phase == SHELTERING) nextRestSearchAge = age + 120 + getVisualSeed() % 60;
        }
    }

    private boolean supportedRestPosition() {
        return isOnGround() && (!isTouchingWater() || HeronHabitat.isWadingCell(getWorld(), getBlockPos()));
    }

    private final class ChickGoal extends Goal {
        private int gestureTicks;

        ChickGoal() {
            setControls(EnumSet.of(Control.MOVE, Control.LOOK));
        }

        @Override
        public boolean canStart() {
            return isBaby() && !isMigrating();
        }

        @Override
        public boolean shouldContinue() {
            return isBaby() && !isMigrating();
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            if (nestPos != null
                    && (age + getVisualSeed() % 40) % 40 == 0
                    && getPos().squaredDistanceTo(nestPos.toCenterPos()) > 4) {
                BlockPos bank = approachNest(nestPos);
                if (bank != null) getNavigation().startMovingTo(bank.getX() + .5, bank.getY(), bank.getZ() + .5, .8);
            }
            if (getNavigation().isIdle() && isOnGround()) {
                if (sleepy()) {
                    if (getFishingPhase() != SLEEPING) setPhase(SLEEPING, false);
                } else if (getFishingPhase() == SLEEPING) setPhase(IDLE, false);
                else if (++gestureTicks >= 100) {
                    gestureTicks = 0;
                    setPhase(PREENING, false);
                } else if (getFishingPhase() == PREENING && getPhaseTicks(0) >= PREEN_TICKS) setPhase(IDLE, false);
            }
            HeronEntity parent = getWorld()
                    .getEntitiesByClass(
                            HeronEntity.class,
                            getBoundingBox().expand(6),
                            bird -> bird != HeronEntity.this && !bird.isBaby() && bird.isAlive())
                    .stream()
                    .findFirst()
                    .orElse(null);
            if (parent != null) getLookControl().lookAt(parent, 8, 6);
        }

        @Override
        public void stop() {
            getNavigation().stop();
            setPhase(IDLE, false);
            nextRoutineAge = age + 20;
        }
    }

    private final class FamilyReturnGoal extends Goal {
        private BlockPos bank;
        private Path path;
        private int ticks;
        private int displayTicks;
        private boolean finished;
        private Vec3d progressPosition;

        FamilyReturnGoal() {
            setControls(EnumSet.of(Control.MOVE, Control.LOOK));
        }

        @Override
        public boolean canStart() {
            if (isBaby()
                    || isFlying()
                    || age < nextFamilyReturnAge
                    || getFishingPhase() != IDLE
                    || nestPos == null
                    || !(getWorld() instanceof ServerWorld server)) return false;
            HeronNestBlockEntity nest = Nesting.nest(getWorld(), nestPos);
            if (nest == null) return false;
            boolean delivery = isHoldingFish() && isCarryingFishToNest();
            if (!delivery
                    && (age - lastNestVisitAge < 200 || nest.getCachedState().get(HeronNestBlock.EGGS) == 0))
                return false;
            nextFamilyReturnAge = age + 80 + getVisualSeed() % 40;
            path = null;
            bank = approachNest(nestPos);
            if (bank == null) return false;
            // A parent already beside its nest needs no pathfinding request.
            if (getPos().squaredDistanceTo(nestPos.toCenterPos()) <= 20.25) return true;
            if (bank.toCenterPos().squaredDistanceTo(getPos()) > 64 && requestFlightTo(bank)) return false;
            path = getNavigation().findPathTo(bank, 0);
            if (navigationDeferred()) {
                nextFamilyReturnAge = age + 2 + getVisualSeed() % 2;
                return false;
            }
            // Null and partial paths are failed decisions, not an excuse to own
            // MOVE for 240 ticks and immediately repeat the same failed visit.
            return path != null && path.reachesTarget();
        }

        @Override
        public void start() {
            ticks = displayTicks = 0;
            finished = false;
            lastNestVisitAge = age;
            progressPosition = getPos();
            if (path != null) finished = !getNavigation().startMovingAlong(path, .9);
            else getNavigation().stop();
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public boolean shouldContinue() {
            return !finished
                    && ticks < 240
                    && nestPos != null
                    && Nesting.nest(getWorld(), nestPos) != null
                    && hurtTime == 0;
        }

        @Override
        public void tick() {
            ticks++;
            if (nestPos == null) {
                finished = true;
                return;
            }
            getLookControl().lookAt(nestPos.getX() + .5, nestPos.getY() + .5, nestPos.getZ() + .5, 8, 6);
            if (getPos().squaredDistanceTo(nestPos.toCenterPos()) > 20.25) {
                if (getNavigation().isIdle() || ticks % 40 == 0 && progressPosition.squaredDistanceTo(getPos()) < .04)
                    finished = true;
                if (ticks % 40 == 0) progressPosition = getPos();
                return;
            }
            getNavigation().stop();
            if (displayTicks++ == 0) setPhase(isCarryingFishToNest() ? FEEDING : RESTING, false);
            if (getFishingPhase() == FEEDING && displayTicks == 20 && getWorld() instanceof ServerWorld server) {
                for (HeronEntity chick : server.getEntitiesByClass(
                        HeronEntity.class,
                        new Box(nestPos).expand(5, 3, 5),
                        bird -> bird.isBaby() && nestPos.equals(bird.getNestPos()))) chick.feedByParent();
                clearHeldFish();
            }
            finished = displayTicks >= (getFishingPhase() == FEEDING ? FEEDING_TICKS : 100);
        }

        @Override
        public void stop() {
            getNavigation().stop();
            setPhase(IDLE, false);
            nextRoutineAge = age + 20;
            nextFamilyReturnAge =
                    Math.max(nextFamilyReturnAge, age + (displayTicks == 0 ? 100 + getVisualSeed() % 40 : 20));
            path = null;
        }
    }

    private final class NestBuildingGoal extends Goal {
        private HeronEntity mate;
        private BlockPos site;
        private BlockPos bank;
        private Path path;
        private boolean create;
        private boolean finished;
        private int ticks;
        private int buildTicks;
        private Vec3d progressPosition;

        NestBuildingGoal() {
            setControls(EnumSet.of(Control.MOVE, Control.LOOK));
        }

        @Override
        public boolean canStart() {
            if (!Nesting.enabled()
                    || isBaby()
                    || isFlying()
                    || getFishingPhase() != IDLE
                    || breedingCooldown > 0
                    || age < nextNestingCheckAge
                    || !(getWorld() instanceof ServerWorld server)) return false;
            nextNestingCheckAge = age + 200;
            boolean natural = age >= 1200 && thriving(getBlockPos()) && hasObservedFish();
            if (loveTicks == 0 && !natural || !HeronPopulation.canAdd(server, getBlockPos())) return false;
            mate = server
                    .getEntitiesByClass(
                            HeronEntity.class,
                            getBoundingBox().expand(8, 3, 8),
                            bird -> bird != HeronEntity.this
                                    && bird.isAlive()
                                    && !bird.isBaby()
                                    && bird.breedingCooldown == 0
                                    && !bird.isFlying()
                                    && (loveTicks > 0 ? bird.loveTicks > 0 : bird.age >= 1200))
                    .stream()
                    .findFirst()
                    .orElse(null);
            if (mate == null || getId() > mate.getId()) return false;
            site = Nesting.findEmptyNest(server, getBlockPos(), 8);
            create = site == null;
            if (create) {
                if (!natural || !server.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)) return false;
                for (int n = 0; n < 64; n++) {
                    BlockPos p =
                            getBlockPos().add(random.nextInt(13) - 6, random.nextInt(3) - 1, random.nextInt(13) - 6);
                    if (server.isChunkLoaded(p)
                            && server.getBlockState(p).isAir()
                            && landingCell(p)
                            && !HeronHabitat.isWater(server, p)
                            && Nesting.validSite(server, p)) {
                        site = p;
                        break;
                    }
                }
            }
            if (site == null) return false;
            path = null;
            bank = approachNest(site);
            if (bank == null) return false;
            if (getPos().squaredDistanceTo(site.toCenterPos()) <= 20.25) return true;
            path = getNavigation().findPathTo(bank, 0);
            if (navigationDeferred()) {
                nextNestingCheckAge = age + 2 + getVisualSeed() % 2;
                return false;
            }
            return path != null && path.reachesTarget();
        }

        @Override
        public void start() {
            ticks = buildTicks = 0;
            finished = false;
            progressPosition = getPos();
            if (path != null) finished = !getNavigation().startMovingAlong(path, .8);
            else getNavigation().stop();
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public boolean shouldContinue() {
            return !finished
                    && ticks < 260
                    && mate != null
                    && mate.isAlive()
                    && site != null
                    && getWorld().isChunkLoaded(site)
                    && hurtTime == 0;
        }

        @Override
        public void tick() {
            ticks++;
            getLookControl().lookAt(site.getX() + .5, site.getY() + .2, site.getZ() + .5, 8, 6);
            if (getPos().squaredDistanceTo(site.toCenterPos()) > 20.25) {
                if (getNavigation().isIdle() || ticks % 40 == 0 && progressPosition.squaredDistanceTo(getPos()) < .04)
                    finished = true;
                if (ticks % 40 == 0) progressPosition = getPos();
                return;
            }
            getNavigation().stop();
            if (buildTicks++ == 0) {
                if (create) {
                    if (!getWorld().getBlockState(site).isAir()
                            || !Nesting.validSite(getWorld(), site)
                            || !getWorld().getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)) {
                        finished = true;
                        return;
                    }
                    getWorld().setBlockState(site, Nesting.HERON_NEST.getDefaultState(), Block.NOTIFY_ALL);
                }
                setPhase(BUILDING, false);
            }
            if (buildTicks >= BUILDING_TICKS) {
                HeronNestBlockEntity nest = Nesting.nest(getWorld(), site);
                if (nest != null && mate.squaredDistanceTo(HeronEntity.this) <= 144)
                    nest.layClutch(HeronEntity.this, mate);
                finished = true;
            }
        }

        @Override
        public void stop() {
            getNavigation().stop();
            setPhase(IDLE, false);
            nextRoutineAge = age + 20;
            nextNestingCheckAge = Math.max(nextNestingCheckAge, age + 100);
            path = null;
        }
    }

    private final class DeepWaterRescueGoal extends Goal {
        DeepWaterRescueGoal() {
            setControls(EnumSet.of(Control.JUMP));
        }

        @Override
        public boolean canStart() {
            // Keep the feet on the bed in shallows; floating is a rescue behaviour.
            return !isFlying()
                    && !hasVehicle()
                    && isTouchingWater()
                    && (isBaby() || !HeronHabitat.isWadingCell(getWorld(), getBlockPos()));
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            // Repeated vanilla jump requests can turn into full ground jumps at
            // a fractional bank edge. That launches a folded-wing bird over and
            // over. Keep rescue buoyancy small and continuous while the shore
            // route (or a genuine animated adult flight) does the travelling.
            setJumping(false);
            double immersion = getFluidHeight(FluidTags.WATER);
            double desired = MathHelper.clamp((immersion - .35) * .12, -.04, .08);
            Vec3d velocity = getVelocity();
            if (hurtTime == 0)
                setVelocity(
                        velocity.x, MathHelper.clamp(MathHelper.lerp(.45, velocity.y, desired), -.06, .08), velocity.z);
        }
    }

    private final class ReturnToShoreGoal extends Goal {
        private Path path;
        private int ticks;

        ReturnToShoreGoal() {
            setControls(EnumSet.of(Control.MOVE, Control.LOOK));
        }

        @Override
        public boolean canStart() {
            if (isBaby()
                    || isFlying()
                    || age < nextRecoveryAttemptAge
                    || HeronHabitat.isWadingCell(getWorld(), getBlockPos())) return false;
            // A narrow bird's back foot can still rest on the upper bank while
            // its centre is already above lower shallow water. Let the valid
            // wading step finish instead of preempting it and turning back.
            if (getNavigation() instanceof HeronNavigation navigation && navigation.isSteppingIntoShallowWater())
                return false;
            path = findWadingPath(12, true);
            nextRecoveryAttemptAge = age + (wadingSearchDeferred ? 2 + getVisualSeed() % 2 : 80);
            return path != null;
        }

        @Override
        public void start() {
            setPhase(IDLE, false);
            ticks = 0;
            getNavigation().startMovingAlong(path, 0.95);
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            ticks++;
        }

        @Override
        public boolean shouldContinue() {
            return ticks < 240 && !getNavigation().isIdle() && !HeronHabitat.isWadingCell(getWorld(), getBlockPos());
        }

        @Override
        public void stop() {
            getNavigation().stop();
            nextRoutineAge = age + 20;
        }
    }

    /** A visible approach, inspection and beak strike precede removal of a real stored fish. */
    private final class FisheryRaidGoal extends Goal {
        @Nullable
        private SustainableFisheryBlockEntity target;

        @Nullable
        private Path path;

        private final Set<BlockPos> approachCandidates = new LinkedHashSet<>();
        private long approachRevision;
        private int approachExpiresAt;
        private boolean pathPending;
        private int ticks, phaseTicks;
        private boolean finished, committed;
        private byte raidPhase;
        private Vec3d progressPosition;

        FisheryRaidGoal() {
            setControls(EnumSet.of(Control.MOVE, Control.LOOK));
        }

        private boolean targetPresent() {
            return target != null
                    && !target.isRemoved()
                    && target.getWorld() == getWorld()
                    && getWorld() instanceof ServerWorld server
                    && server.isChunkLoaded(target.getPos())
                    && server.getBlockEntity(target.getPos()) == target;
        }

        private boolean targetAvailable() {
            return targetPresent()
                    && getWorld().getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)
                    && target.canBeRaided(getWorld().getTime());
        }

        @Override
        public boolean canStart() {
            if (age < nextFisheryRaidAge
                    || isBaby()
                    || isFlying()
                    || isHoldingFish()
                    || hasVehicle()
                    || getFishingPhase() != IDLE
                    || isSubmergedInWater()
                    || !(getWorld() instanceof ServerWorld server)) return false;
            nextFisheryRaidAge = age + 200;
            if (!getWorld().getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)) return false;
            if (!pathPending
                    || !targetAvailable()
                    || squaredDistanceTo(target.getPos().toCenterPos()) >= 400) {
                pathPending = false;
                approachCandidates.clear();
                target = FisheryManager.raidTarget(HeronEntity.this);
                if (target == null || random.nextInt(4) != 0) return false;
            }
            path = null;
            if (squaredDistanceTo(target.getPos().toCenterPos()) <= 6.25) return true;
            BlockPos origin = target.getPos();
            long revision = AiWorldRevision.areaRevision(server, origin.add(-2, -1, -2), origin.add(2, 1, 2), 1);
            if (approachCandidates.isEmpty() || revision != approachRevision || age > approachExpiresAt) {
                approachCandidates.clear();
                // Keep the same four candidate limit, but offer them to one A*
                // search. A quota of one cannot repeatedly get stuck testing the
                // first unreachable approach before reaching the second.
                outer:
                for (int dy : new int[] {0, -1, 1})
                    for (int dx = -2; dx <= 2; dx++)
                        for (int dz = -2; dz <= 2; dz++) {
                            BlockPos approach = origin.add(dx, dy, dz);
                            // Use the same feet-to-station-centre distance as arrival.
                            // A lower bank has an extra half-block of vertical distance;
                            // a block-coordinate test could accept an unusable endpoint.
                            if (approach.toBottomCenterPos().squaredDistanceTo(origin.toCenterPos()) > 6.25
                                    || !getWorld().isChunkLoaded(approach)
                                    || !HeronHabitat.isWadingCell(getWorld(), approach)) continue;
                            approachCandidates.add(approach);
                            if (approachCandidates.size() == 4) break outer;
                        }
                approachRevision = revision;
                approachExpiresAt = age + 80;
            }
            if (approachCandidates.isEmpty()) {
                pathPending = false;
                return false;
            }
            path = getNavigation().findPathTo(approachCandidates, 0);
            if (navigationDeferred()) {
                pathPending = true;
                nextFisheryRaidAge = age + 2 + getVisualSeed() % 2;
                return false;
            }
            pathPending = false;
            return path != null && path.reachesTarget();
        }

        @Override
        public void start() {
            pathPending = false;
            approachCandidates.clear();
            ticks = 0;
            phaseTicks = 0;
            finished = committed = false;
            raidPhase = IDLE;
            progressPosition = getPos();
            nextFisheryRaidAge = age + 600;
            if (path != null) finished = !getNavigation().startMovingAlong(path, .9);
            else getNavigation().stop();
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public boolean shouldContinue() {
            return !finished
                    && targetPresent()
                    && ticks < 260
                    && hurtTime == 0
                    && !isFlying()
                    && !isSubmergedInWater()
                    && !hasVehicle()
                    && getFishingPhase() == raidPhase;
        }

        @Override
        public void tick() {
            ticks++;
            if (!targetPresent() || !committed && (ticks == 1 || ticks % 10 == 0) && !targetAvailable()) {
                finished = true;
                return;
            }
            Vec3d eyeTarget = target.getPos().toCenterPos().add(0, .2, 0);
            getLookControl().lookAt(eyeTarget.x, eyeTarget.y, eyeTarget.z, 8, 6);
            if (raidPhase == IDLE) {
                if (squaredDistanceTo(target.getPos().toCenterPos()) <= 6.25) {
                    getNavigation().stop();
                    raidPhase = SCANNING;
                    setPhase(raidPhase, false);
                    phaseTicks = 0;
                } else if (getNavigation().isIdle()
                        || ticks % 40 == 0 && progressPosition.squaredDistanceTo(getPos()) < .04) finished = true;
                if (ticks % 40 == 0) progressPosition = getPos();
                return;
            }
            phaseTicks++;
            if (raidPhase == SCANNING && phaseTicks >= 24) {
                if (!targetAvailable()) {
                    finished = true;
                    return;
                }
                raidPhase = STRIKING;
                setPhase(raidPhase, true);
                phaseTicks = 0;
            } else if (raidPhase == STRIKING) {
                if (phaseTicks == 7 && target.stealOne(HeronEntity.this)) {
                    committed = true;
                    boolean delivery = nestPos != null
                            && getWorld() instanceof ServerWorld server
                            && Nesting.hasChicks(server, nestPos);
                    heldFishTicks = delivery ? 400 : 100;
                    dataTracker.set(HOLDING_FISH, true);
                    dataTracker.set(CARRYING_TO_NEST, delivery);
                    nextFisheryRaidAge = age + 2400;
                    RiverSounds.playWildlife(HeronEntity.this, RiverSounds.HERON_EAT, .16F, getSoundPitch());
                }
                if (phaseTicks >= STRIKE_TICKS) {
                    raidPhase = RECOVERING;
                    setPhase(raidPhase, true);
                    phaseTicks = 0;
                }
            } else if (raidPhase == RECOVERING && phaseTicks >= RECOVERY_TICKS) finished = true;
        }

        @Override
        public void stop() {
            getNavigation().stop();
            setPhase(IDLE, false);
            nextRoutineAge = age + 40;
            target = null;
            path = null;
            pathPending = false;
            approachCandidates.clear();
        }
    }

    private final class RiverRoutineGoal extends Goal {
        private RoutineAction action;
        private Path path;
        private int ticks;
        private int phaseTicks;
        private int gestureDuration;
        private boolean finished;
        private Vec3d progressCheckPosition;

        RiverRoutineGoal() {
            setControls(EnumSet.of(Control.MOVE, Control.LOOK));
        }

        @Override
        public boolean canStart() {
            if (isBaby()
                    || isFlying()
                    || age < nextRoutineAge
                    || age < forcedFleeUntil
                    || getFishingPhase() != IDLE
                    || hasVehicle()
                    || isSubmergedInWater()
                    || !(isOnGround() || HeronHabitat.isWadingCell(getWorld(), getBlockPos()))) return false;
            boolean habitat = HeronHabitat.isWadingCell(getWorld(), getBlockPos());
            action = routine[routineCursor % routine.length];
            if (HeronSchedule.fishingHour(getWorld().getTimeOfDay()) && hasObservedFish() && routineCursor % 3 != 0)
                action = RoutineAction.FISH;
            path = null;
            if (action == RoutineAction.WADE && habitat) path = findWadingPath(7, false);
            if (action == RoutineAction.WADE && habitat && wadingSearchDeferred) {
                nextRoutineAge = age + 2 + getVisualSeed() % 2;
                return false;
            }
            if (action == RoutineAction.WADE && path == null)
                action = habitat ? RoutineAction.FISH : RoutineAction.GESTURE;
            if (action == RoutineAction.FISH && !habitat) action = RoutineAction.GESTURE;
            return true;
        }

        @Override
        public void start() {
            routineCursor++;
            if (routineCursor % routine.length == 0) shuffleRoutine();
            ticks = 0;
            phaseTicks = 0;
            finished = false;
            if (action == RoutineAction.WADE) {
                setPhase(IDLE, false);
                progressCheckPosition = getPos();
                lastWadingTarget = path.getTarget();
                finished = !getNavigation().startMovingAlong(path, 0.9);
            } else {
                getNavigation().stop();
                if (action == RoutineAction.FISH) {
                    refreshFishObservation();
                    setPhase(SCANNING, false);
                } else {
                    byte phase = nextGesture();
                    gestureDuration = HeronAnimation.duration(phase);
                    setPhase(phase, false);
                }
            }
        }

        @Override
        public boolean shouldRunEveryTick() {
            return true;
        }

        @Override
        public boolean shouldContinue() {
            if (finished || hurtTime > 0 || hasVehicle() || isSubmergedInWater()) return false;
            if (action == RoutineAction.WADE)
                return ticks < 120 && !getNavigation().isIdle();
            if (action == RoutineAction.FISH)
                return ticks < SCAN_TICKS + STRIKE_TICKS + RECOVERY_TICKS + 40
                        && HeronHabitat.isWadingCell(getWorld(), getBlockPos());
            return isOnGround() || HeronHabitat.isWadingCell(getWorld(), getBlockPos());
        }

        @Override
        public void tick() {
            ticks++;
            phaseTicks++;
            if (action == RoutineAction.WADE) tickWade();
            else if (action == RoutineAction.FISH) tickFishing();
            else {
                // Let the animation turn the neck to a wing from a calm baseline.
                lookForward();
                finished = phaseTicks >= gestureDuration;
            }
        }

        private void tickWade() {
            Path route = getNavigation().getCurrentPath();
            if (route != null && !route.isFinished()) {
                Vec3d point = Vec3d.ofCenter(route.getCurrentNodePos());
                getLookControl().lookAt(point.x, getEyeY() - 0.15, point.z, 7.0F, 4.0F);
            }
            if (ticks % 20 == 0) {
                if (progressCheckPosition.squaredDistanceTo(getPos()) < 0.04) finished = true;
                progressCheckPosition = getPos();
            }
            if (ticks % 10 == 0
                    && getVelocity().horizontalLengthSquared() > 0.0001
                    && HeronHabitat.isShallowWater(getWorld(), getBlockPos())
                    && getWorld() instanceof ServerWorld server) {
                server.spawnParticles(
                        ParticleTypes.SPLASH, getX(), getBlockY() + 0.98, getZ(), 1, 0.13, 0.015, 0.13, 0.005);
            }
        }

        private void tickFishing() {
            if (hasObservedFish()) {
                getLookControl()
                        .lookAt(observedFish.getX(), observedFish.getY() + 0.2, observedFish.getZ(), 6.0F, 5.0F);
            } else lookForward();
            byte phase = getFishingPhase();
            if (phase != SCANNING && phase != STRIKING && phase != RECOVERING) {
                finished = true;
                return;
            }
            if (phase == SCANNING && phaseTicks >= SCAN_TICKS) {
                // Recheck at the actual strike boundary; stale counts cannot fake a catch.
                refreshFishObservation();
                if (hasObservedFish()) setPhase(STRIKING, true);
                else setPhase(RECOVERING, false);
                phaseTicks = 0;
            } else if (phase == STRIKING) {
                if (phaseTicks == 7) {
                    makeStrikeSplash();
                    boolean delivery = nestPos != null
                            && getWorld() instanceof ServerWorld server
                            && Nesting.hasChicks(server, nestPos);
                    heldFishTicks = delivery ? 400 : STRIKE_TICKS - 7 + RECOVERY_TICKS - 3;
                    dataTracker.set(HOLDING_FISH, true);
                    dataTracker.set(CARRYING_TO_NEST, delivery);
                }
                if (phaseTicks >= STRIKE_TICKS) {
                    setPhase(RECOVERING, true);
                    phaseTicks = 0;
                }
            } else if (phase == RECOVERING && phaseTicks >= RECOVERY_TICKS) finished = true;
        }

        private void lookForward() {
            double yaw = Math.toRadians(bodyYaw);
            getLookControl()
                    .lookAt(getX() - Math.sin(yaw) * 3.0, getEyeY() - 0.2, getZ() + Math.cos(yaw) * 3.0, 5.0F, 4.0F);
        }

        private void makeStrikeSplash() {
            if (!(getWorld() instanceof ServerWorld server)) return;
            double yaw = Math.toRadians(getHeadYaw());
            double x = getX() - Math.sin(yaw) * 0.9;
            double z = getZ() + Math.cos(yaw) * 0.9;
            BlockPos surface = BlockPos.ofFloored(x, getY(), z);
            if (!server.isChunkLoaded(surface)) return;
            if (!HeronHabitat.isWater(server, surface)) {
                if (HeronHabitat.isWater(server, surface.down())) surface = surface.down();
                else if (HeronHabitat.isWater(server, getBlockPos())) {
                    surface = getBlockPos();
                    x = surface.getX() + 0.5;
                    z = surface.getZ() + 0.5;
                } else return;
            }
            server.spawnParticles(ParticleTypes.SPLASH, x, surface.getY() + 0.96, z, 7, 0.16, 0.035, 0.16, 0.02);
            RiverSounds.playWildlife(HeronEntity.this, RiverSounds.HERON_SPLASH, .22F, 1.15F);
        }

        @Override
        public void stop() {
            getNavigation().stop();
            setPhase(IDLE, false);
            nextRoutineAge = age + 20 + random.nextInt(16);
        }
    }
}
