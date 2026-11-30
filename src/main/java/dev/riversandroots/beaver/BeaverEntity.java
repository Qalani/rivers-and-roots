package dev.riversandroots.beaver;

import dev.riversandroots.beaver.engineering.BeaverDamBlock;
import dev.riversandroots.beaver.engineering.BeaverEngineering;
import dev.riversandroots.beaver.engineering.BeaverLodgeBlock;
import dev.riversandroots.beaver.engineering.BeaverRiverCondition;
import dev.riversandroots.beaver.engineering.BeaverStockpileBlock;
import dev.riversandroots.beaver.engineering.BeaverStructures;
import dev.riversandroots.content.RiverkeeperEquipment;
import dev.riversandroots.entity.WetlandSpawnRules;
import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiWorkBudget;
import dev.riversandroots.performance.AiWorldRevision;
import dev.riversandroots.sound.RiverSounds;
import dev.riversandroots.sound.SoundCadence;
import dev.riversandroots.sound.WildlifeAnimationAudio;
import dev.riversandroots.sound.WildlifeSoundEffects;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.entity.*;
import net.minecraft.entity.ai.control.AquaticMoveControl;
import net.minecraft.entity.ai.control.LookControl;
import net.minecraft.entity.ai.control.MoveControl;
import net.minecraft.entity.ai.pathing.AmphibiousPathNodeMaker;
import net.minecraft.entity.ai.pathing.AmphibiousSwimNavigation;
import net.minecraft.entity.ai.pathing.EntityNavigation;
import net.minecraft.entity.ai.pathing.LandPathNodeMaker;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.ai.pathing.PathContext;
import net.minecraft.entity.ai.pathing.PathNode;
import net.minecraft.entity.ai.pathing.PathNodeNavigator;
import net.minecraft.entity.ai.pathing.PathNodeType;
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
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.*;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.*;
import org.jetbrains.annotations.Nullable;

/** A visible amphibious worker. Engineering plans are persisted separately from its navigation. */
public final class BeaverEntity extends AnimalEntity {
    private final SoundCadence chatterCadence = new SoundCadence();
    private final WildlifeAnimationAudio animationAudio = new WildlifeAnimationAudio();
    private int lastMealSnoreAge = -1000;
    public static final int IDLE = 0,
            WALKING = 1,
            SWIMMING = 2,
            GNAWING = 3,
            CARRYING = 4,
            BUILDING = 5,
            RESTING = 6,
            FLEEING = 7,
            GROOMING = 8,
            TAIL_SLAP = 9,
            HAULING = 10,
            DRAGGING = 11,
            DEPOSITING = 12,
            FORAGING = 13,
            CARRYING_FOOD = 14,
            EATING = 15,
            SLEEPING = 16;
    public static final int NO_TIMBER = 0, BRANCH_TIMBER = 1, FULL_TIMBER = 2;
    private static final TrackedData<Integer> ACTIVITY =
            DataTracker.registerData(BeaverEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Boolean> BRANCH =
            DataTracker.registerData(BeaverEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Integer> TIMBER_LOAD =
            DataTracker.registerData(BeaverEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<Integer> CONSTRUCTION_TIMBER =
            DataTracker.registerData(BeaverEntity.class, TrackedDataHandlerRegistry.INTEGER);
    private static final TrackedData<ItemStack> MEAL_FOOD =
            DataTracker.registerData(BeaverEntity.class, TrackedDataHandlerRegistry.ITEM_STACK);
    private final BeaverMeals meals = new BeaverMeals(this);
    private @Nullable UUID colony;
    private @Nullable BlockPos gnawTarget;
    private @Nullable BlockPos deferredTree;
    private @Nullable BlockPos destination;
    private @Nullable BlockPos workDestination;
    private @Nullable BlockPos timberDestination;
    private int timberMaterials, timberDepositTicks, timberTravelTicks, timberRoute, timberSearchAt = -1000;
    public static final int CONSTRUCTION_CAPACITY = 8;
    private int constructionHandlingTicks;
    private @Nullable BlockPos constructionStore;
    // Preserve old reserves until their physical delivery. New work uses the separately
    // persisted construction inventory, filled only by a nearby stockpile withdrawal.
    private int materials, actionTicks, failedPaths, treeCooldown, tailSlapTicks, treeSearchRetryAt = -1;
    private int lastWorkPathAt = -1000,
            workProgressAt,
            approachRoute,
            clearanceSearchAt = -40,
            bankJumpAt = -20,
            deferredWorkSince = -1;
    private final Map<BlockPos, Integer> blockedWorkGoals = new LinkedHashMap<>();
    private final Map<BlockPos, Integer> recentDetours = new LinkedHashMap<>();
    // Transient per-animal failures are scoped to this world's geometry and actual
    // starting position. Never persist them: a reload must immediately see new access.
    private final Map<BlockPos, RouteFailure> failedWorkRoutes = new LinkedHashMap<>();
    private @Nullable ServerWorld failureWorld;

    private record RouteFailure(Vec3d origin, long revision, int retryAt, int attempts, float width, float height) {}

    private @Nullable Path progressPath;
    private int progressNode = -1, recoveryNodes, workGoalProgressAt;
    private double closestRouteNode = Double.POSITIVE_INFINITY, closestWorkGoal = Double.POSITIVE_INFINITY;
    private boolean routeDetour, needsDetour, deferredDetour;
    private @Nullable BlockPos accessHelpTarget;
    private int driftwoodTicks;
    private int driftwoodSearchAt = -40;
    private @Nullable BlockPos driftwoodWater;
    private int gnawStartedAt, gnawProgressAt, deferredTreeUntil;
    private @Nullable TreeSearch pendingTreeSearch;

    private record TreeSearch(
            ServerWorld world,
            BlockPos center,
            BlockPos origin,
            int radius,
            long revision,
            int expiresAt,
            float width,
            float height,
            Map<BlockPos, BlockPos> goals) {}

    private long frightenedUntil;
    private Vec3d gnawProgress = Vec3d.ZERO;
    private boolean surfacing;
    private @Nullable BlockPos airDestination, airSearchOrigin;
    private int airSearchIndex, nextAirSearchAt, airProgressAt, airTargetSince;
    private Vec3d airProgress = Vec3d.ZERO;
    private static final java.util.List<BlockPos> AIR_COLUMNS = airColumns();

    public BeaverEntity(EntityType<? extends AnimalEntity> type, World world) {
        super(type, world);
        moveControl = new BeaverMoveControl(this);
        lookControl = new LookControl(this) {
            @Override
            protected boolean shouldStayHorizontal() {
                // Default land LookControl zeroes the pitch after every swim tick,
                // preventing the aquatic controller from ever completing a dive.
                return !entity.isTouchingWater() || entity.getNavigation().isIdle();
            }
        };
        setPathfindingPenalty(PathNodeType.WATER, 0f);
        setPathfindingPenalty(PathNodeType.WATER_BORDER, 0f);
        setAir(getMaxAir());
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 20)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, .23)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 40)
                .add(EntityAttributes.GENERIC_STEP_HEIGHT, 1);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(ACTIVITY, IDLE);
        builder.add(BRANCH, false);
        builder.add(TIMBER_LOAD, NO_TIMBER);
        builder.add(CONSTRUCTION_TIMBER, 0);
        builder.add(MEAL_FOOD, ItemStack.EMPTY);
    }

    @Override
    protected void initGoals() {}

    @Override
    protected EntityNavigation createNavigation(World world) {
        return new BeaverNavigation(this, world);
    }

    @Override
    public boolean isBreedingItem(ItemStack stack) {
        return false;
    }

    @Override
    public @Nullable PassiveEntity createChild(ServerWorld world, PassiveEntity mate) {
        return BeaverContent.BEAVER.create(world);
    }

    @Override
    public int getMaxAir() {
        return 1200;
    }

    @Override
    public boolean isPushedByFluids() {
        return false;
    }

    public @Nullable UUID colonyId() {
        return colony;
    }

    public void setColony(UUID id) {
        colony = id;
        setPersistent();
    }

    public int activity() {
        return dataTracker.get(ACTIVITY);
    }

    public boolean carryingBranch() {
        return dataTracker.get(BRANCH);
    }
    /** Synced separately from the pose so an interrupted or swimming worker retains its load. */
    public int timberLoad() {
        return dataTracker.get(TIMBER_LOAD);
    }

    public boolean haulingTimber() {
        return timberLoad() != NO_TIMBER;
    }

    public boolean draggingTimber() {
        return timberLoad() == FULL_TIMBER;
    }

    public int pendingTimberMaterials() {
        return timberMaterials;
    }

    public @Nullable BlockPos timberDestination() {
        return timberDestination;
    }

    public int materials() {
        return materials + constructionTimber();
    }
    /** Actual timber in this animal's mouth, distinct from undelivered harvested logs. */
    public int constructionTimber() {
        return dataTracker.get(CONSTRUCTION_TIMBER);
    }

    public int constructionCapacityRemaining() {
        return CONSTRUCTION_CAPACITY - constructionTimber();
    }

    public int receiveConstructionTimber(int quantity) {
        int accepted = Math.min(Math.max(0, quantity), constructionCapacityRemaining());
        if (accepted > 0) {
            dataTracker.set(CONSTRUCTION_TIMBER, constructionTimber() + accepted);
            dataTracker.set(BRANCH, true);
        }
        return accepted;
    }

    public boolean consumeConstructionTimber(int quantity) {
        if (quantity <= 0 || constructionTimber() < quantity) return false;
        dataTracker.set(CONSTRUCTION_TIMBER, constructionTimber() - quantity);
        dataTracker.set(BRANCH, haulingTimber() || constructionTimber() > 0);
        return true;
    }
    /** An actual single item, synced with its original components and persisted until eaten. */
    public ItemStack mealFood() {
        return dataTracker.get(MEAL_FOOD);
    }

    public boolean isEating() {
        return activity() == EATING;
    }

    public boolean isMealSleeping() {
        return activity() == SLEEPING;
    }

    public int mealSleepTicks() {
        return meals.sleepTicks();
    }

    public int mealItemsEaten() {
        return meals.itemsEaten();
    }

    void mealFood(ItemStack food) {
        dataTracker.set(MEAL_FOOD, food);
    }

    void mealActivity(int state) {
        activity(state);
    }

    void mealNavigate(BlockPos pos, double speed) {
        navigate(pos, speed);
    }

    void mealStartRoute(BlockPos target, Path path, double speed) {
        selectWorkTarget(target);
        if (startUsefulPath(path, target, speed)) lastWorkPathAt = age;
    }

    void stopMealRoute() {
        getNavigation().stop();
        workDestination = null;
        destination = null;
        progressPath = null;
        routeDetour = false;
        needsDetour = false;
    }

    public @Nullable BlockPos destination() {
        return destination;
    }
    /** A scheduler deferral is not evidence that a destination is unreachable. */
    public boolean pathSearchDeferred() {
        return ((BeaverNavigation) getNavigation()).searchDeferred;
    }

    void clearPathDeferral() {
        ((BeaverNavigation) getNavigation()).searchDeferred = false;
    }

    private boolean decisionDue(int period) {
        return Math.floorMod(getWorld().getTime() + getUuid().getLeastSignificantBits(), period) == 0;
    }

    /** A real route timeout, not ordinary swimming/bobbing, can request a local access repair. */
    public @Nullable BlockPos stalledWorkTarget() {
        return accessHelpTarget != null && accessHelpTarget.equals(workDestination) ? accessHelpTarget : null;
    }

    private void activity(int state) {
        dataTracker.set(ACTIVITY, state);
        dataTracker.set(BRANCH, haulingTimber() || constructionTimber() > 0);
    }

    @Override
    public void tick() {
        super.tick();
        boolean moving = animationAudio.moved(getX(), getY(), getZ());
        if (getWorld().isClient || !isAlive() || isAiDisabled()) return;
        long cues = animationAudio.tick(
                WildlifeAnimationAudio.Species.BEAVER,
                activity(),
                age,
                -1,
                getUuid().hashCode(),
                isTouchingWater(),
                moving,
                false);
        WildlifeSoundEffects.beaver(this, cues);
        boolean chatterDue = chatterCadence.due(age, getUuid(), 280, 320);
        if (chatterDue
                && hurtTime == 0
                && activity() != SLEEPING
                && activity() != EATING
                && activity() != GNAWING
                && activity() != FLEEING
                && !haulingTimber()
                && constructionTimber() == 0
                && mealFood().isEmpty()
                && !isSubmergedInWater())
            RiverSounds.playWildlife(this, RiverSounds.BEAVER_CHATTER, .25F, riverSoundPitch());
    }

    float riverSoundPitch() {
        return SoundCadence.pitch(getUuid(), 1F);
    }

    void playMealSnore() {
        if (RiverSounds.playWildlife(this, RiverSounds.BEAVER_SNORE, .23F, riverSoundPitch())) lastMealSnoreAge = age;
    }

    public boolean breathingWouldOverlapSnore() {
        return age >= lastMealSnoreAge && age - lastMealSnoreAge < 60 || isMealSleeping() && meals.snoreDueWithin(60);
    }

    @Override
    protected void mobTick() {
        super.mobTick();
        if (!(getWorld() instanceof ServerWorld world) || isAiDisabled()) return;
        meals.reconcile();
        if (treeCooldown > 0) treeCooldown--;
        if (decisionDue(20) && colony == null) {
            colony = BeaverEngineering.colonyAt(world, getBlockPos());
            if (colony == null && decisionDue(200)) {
                BlockPos water = BeaverForageBlockEntity.findWater(world, getBlockPos(), 8);
                if (water != null && BeaverRiverCondition.request(world, water).good())
                    colony = BeaverEngineering.recruit(world, water, null);
            }
            if (colony != null) setPersistent();
        }
        if (seekAirIfNeeded(world)) {
            meals.interrupt();
            return;
        }
        if (tailSlapTicks > 0) {
            tailSlapTicks--;
            getNavigation().stop();
            activity(TAIL_SLAP);
            return;
        }
        BlockPos lodge = colony == null ? null : BeaverEngineering.lodge(world, colony);
        boolean safeLodge = lodge != null
                && world.isChunkLoaded(lodge)
                && world.getBlockState(lodge).isOf(BeaverStructures.LODGE);
        boolean injured = getHealth() < getMaxHealth() * .5f || world.getTime() < frightenedUntil;
        if (injured) {
            meals.interrupt();
            gnawTarget = null;
            actionTicks = 0;
            if (safeLodge) {
                if (enterLodge(world, lodge, 1.35)) {
                    getNavigation().stop();
                    destination = lodge;
                    activity(RESTING);
                    if (age % 80 == 0 && world.getTime() > frightenedUntil - 80) heal(1);
                } else activity(FLEEING);
            } else {
                if (decisionDue(40) || destination == null)
                    destination = BeaverForageBlockEntity.findWater(world, getBlockPos(), 10);
                if (destination != null) navigate(destination, 1.3);
                activity(FLEEING);
            }
            return;
        }
        // A cautious close approach startles ordinary wildlife; the earned set allows observation.
        if (decisionDue(40)) {
            PlayerEntity nearby = world.getClosestPlayer(this, 2.5);
            if (nearby != null
                    && !nearby.isSpectator()
                    && !nearby.isCreative()
                    && !RiverkeeperEquipment.quietApproach(nearby)
                    && nearby.getVelocity().horizontalLengthSquared() > .015) {
                frightenedUntil = world.getTime() + 100;
                tailSlapTicks = 10;
                meals.interrupt();
                activity(TAIL_SLAP);
                if (isTouchingWater())
                    world.spawnParticles(ParticleTypes.SPLASH, getX(), getY() + .2, getZ(), 8, .3, .1, .3, .03);
                return;
            }
        }
        // A meal is independent of the construction payload. Emergency escape and
        // breathing always win; wood in the mouth is delivered before looking for food.
        if (!haulingTimber()
                && materials() == 0
                && (gnawTarget == null || !mealFood().isEmpty())
                && meals.tick(world, safeLodge ? lodge : null)) return;
        // The single empty staging pile is placed outside the works first. This is
        // logistics setup: every bank, dam and lodge job remains gated by tree clearance.
        if (colony != null && BeaverEngineering.stockpile(world, colony) == null) {
            // Safe access cuts can open an abrupt natural bank before staging. The
            // executor exposes only approved soil removals here, never a placement.
            var access = BeaverEngineering.nextWork(world, colony);
            if (access != null && access.kind() == BeaverEngineering.WorkKind.EXCAVATE) {
                if (squaredDistanceTo(Vec3d.ofCenter(access.pos())) < 9) {
                    getNavigation().stop();
                    activity(BUILDING);
                    if (age % 40 == 0 && BeaverEngineering.work(world, colony, this)) {
                        workDestination = null;
                        destination = null;
                    }
                } else {
                    approachBlock(world, access.pos(), .95, 6.25, true);
                    activity(isTouchingWater() ? SWIMMING : WALKING);
                }
                return;
            }
            BlockPos planned = BeaverEngineering.plannedStockpile(world, colony);
            if (planned != null) {
                if (squaredDistanceTo(Vec3d.ofCenter(planned)) < 9
                        && !stockpileEnvelope(planned).intersects(getBoundingBox())
                        && BeaverEngineering.prepareStockpile(world, colony, this)) {
                    getNavigation().stop();
                    workDestination = null;
                    destination = null;
                    activity(IDLE);
                } else {
                    approachBlock(world, planned, .9, 6.25, true);
                    activity(isTouchingWater() ? SWIMMING : WALKING);
                }
                return;
            }
        }
        // Old personal reserves are migrated in physical, persisted deliveries. They
        // are never spent privately and cannot be credited twice after reloading.
        if (!haulingTimber() && materials > 0 && colony != null && BeaverEngineering.stockpile(world, colony) != null) {
            int quantity = Math.min(12, materials);
            materials -= quantity;
            beginTimberHaul(world, BRANCH_TIMBER, quantity);
        }
        // A loaded animal may need to repair its planned approach before it can
        // reach the pile. It may split off one unit from its real held load, never
        // withdraw it remotely from shared stock. The remaining payload stays finite.
        if (haulingTimber() && colony != null && (constructionTimber() > 0 || timberMaterials > 0)) {
            var access = BeaverEngineering.nextWork(world, colony);
            if (access != null && access.kind() == BeaverEngineering.WorkKind.ACCESS) {
                if (squaredDistanceTo(Vec3d.ofCenter(access.pos())) < 9
                        && !BeaverEngineering.wouldCollide(world, access, this)) {
                    getNavigation().stop();
                    activity(BUILDING);
                    if (age % 40 == 0) {
                        if (constructionTimber() == 0 && timberMaterials > 0) {
                            timberMaterials--;
                            receiveConstructionTimber(1);
                        }
                        if (BeaverEngineering.work(world, colony, this)) {
                            workDestination = null;
                            destination = null;
                        }
                        if (timberMaterials == 0) {
                            dataTracker.set(TIMBER_LOAD, NO_TIMBER);
                            timberDestination = null;
                            activity(BUILDING);
                        }
                    }
                } else {
                    approachBlock(world, access.pos(), draggingTimber() ? .57 : .88, 6.25, true);
                    activity(draggingTimber() ? DRAGGING : HAULING);
                }
                return;
            }
        }
        // A collected branch is brought to the shared stockpile before collecting
        // again or working. Damage and low air may interrupt without losing the load.
        if (haulingTimber() && haulTimber(world)) return;
        boolean clearing = colony != null && BeaverEngineering.clearingTrees(world, colony);
        if (constructionTimber() > 0
                && colony != null
                && (clearing || BeaverEngineering.nextWork(world, colony) == null)
                && handleConstructionTimber(world, true)) return;
        if (clearing && gnawTarget == null && age - clearanceSearchAt >= 20) {
            clearanceSearchAt = age;
            BlockPos required = BeaverEngineering.nextTreeToClear(world, colony, getBlockPos());
            if (required != null && !(required.equals(deferredTree) && age < deferredTreeUntil))
                startTreeRoute(world, required);
        }
        long day = Math.floorMod(world.getTimeOfDay(), 24000);
        long nap = Math.floorMod(world.getTime() + getUuid().getLeastSignificantBits(), 2400);
        if (!clearing && safeLodge && day > 1500 && day < 10500 && nap < 240) {
            if (enterLodge(world, lodge, .8)) {
                getNavigation().stop();
                activity(RESTING);
                if (age % 100 == 0) heal(.5f);
            } else activity(isTouchingWater() ? SWIMMING : WALKING);
            return;
        }
        if (gnawTarget != null) {
            if (!GnawedLogBlock.eligible(world, gnawTarget)) {
                gnawTarget = null;
                actionTicks = 0;
            } else if (squaredDistanceTo(Vec3d.ofCenter(gnawTarget)) < 5) {
                getNavigation().stop();
                getLookControl().lookAt(gnawTarget.getX() + .5, gnawTarget.getY() + .5, gnawTarget.getZ() + .5, 25, 25);
                activity(GNAWING);
                actionTicks++;
                if (actionTicks >= 100) {
                    BlockPos finished = gnawTarget;
                    if (gnawNow(world, finished)) treeCooldown = clearing ? 20 : 400;
                    else {
                        deferredTree = finished;
                        deferredTreeUntil = age + 1200;
                        treeCooldown = 80;
                    }
                    gnawTarget = null;
                    actionTicks = 0;
                }
                return;
            } else {
                // A route can change after selection. Do not keep an eligible but now
                // unreachable trunk forever, or mistake bobbing in water for progress.
                if (getPos().subtract(gnawProgress).horizontalLengthSquared() >= 1) {
                    gnawProgress = getPos();
                    gnawProgressAt = age;
                }
                if (age - gnawProgressAt >= 200 || age - gnawStartedAt >= 1200) {
                    deferredTree = gnawTarget;
                    deferredTreeUntil = age + 400;
                    gnawTarget = null;
                    actionTicks = 0;
                    treeCooldown = 80;
                    getNavigation().stop();
                    destination = null;
                    workDestination = null;
                } else {
                    approachBlock(world, gnawTarget, .85, 3.5, false);
                    activity(isTouchingWater() ? SWIMMING : WALKING);
                    return;
                }
            }
        }
        // A temporarily unreachable clearance tree never turns into permission to build.
        if (clearing) {
            activity(getNavigation().isIdle() ? IDLE : isTouchingWater() ? SWIMMING : WALKING);
            return;
        }
        if (colony != null) {
            var work = BeaverEngineering.nextWork(world, colony);
            if (work != null) {
                if (work.needsWood()
                        && constructionTimber() == 0
                        && BeaverEngineering.availableTimber(world, colony) > 0) {
                    handleConstructionTimber(world, false);
                    return;
                }
                if (!haulingTimber()
                        && work.needsWood()
                        && constructionTimber() == 0
                        && BeaverEngineering.availableTimber(world, colony) == 0
                        && treeCooldown == 0
                        && (decisionDue(40) || treeSearchRetryAt >= 0 && age >= treeSearchRetryAt))
                    gnawTarget = findTree(world, getBlockPos(), 28);
                if (gnawTarget != null) {
                    driftwoodTicks = 0;
                    return;
                }
                if (!haulingTimber()
                        && work.needsWood()
                        && constructionTimber() == 0
                        && BeaverEngineering.availableTimber(world, colony) == 0
                        && collectDriftwood(world)) return;
                if (!work.needsWood() || constructionTimber() > 0) {
                    if (squaredDistanceTo(Vec3d.ofCenter(work.pos())) < 9
                            && !BeaverEngineering.wouldCollide(world, work, this)) {
                        getNavigation().stop();
                        getLookControl()
                                .lookAt(
                                        work.pos().getX() + .5,
                                        work.pos().getY() + .4,
                                        work.pos().getZ() + .5,
                                        20,
                                        20);
                        activity(BUILDING);
                        if (age % 40 == 0) {
                            // Earth shaping can move a few adjoining cells per visible action;
                            // wood is still gathered and consumed for each actual structural part.
                            for (int n = 0; n < 6; n++) {
                                var next = BeaverEngineering.nextWork(world, colony);
                                if (next == null
                                        || next.needsWood() && constructionTimber() == 0
                                        || squaredDistanceTo(Vec3d.ofCenter(next.pos())) >= 9) break;
                                if (!BeaverEngineering.work(world, colony, this)) break;
                                // The successful placement consumes only the wood in this animal's mouth.
                                workDestination = null;
                                destination = null;
                                activity(BUILDING);
                            }
                        }
                        return;
                    }
                    approachBlock(world, work.pos(), .95, 6.25, true);
                    activity(CARRYING);
                    return;
                }
            }
        }
        if (colony != null
                && !haulingTimber()
                && constructionTimber() == 0
                && treeCooldown == 0
                && (decisionDue(200) || treeSearchRetryAt >= 0 && age >= treeSearchRetryAt)
                && BeaverEngineering.availableTimber(world, colony) < 24) {
            gnawTarget = findTree(world, getBlockPos(), 14);
            if (gnawTarget != null) return;
        }
        if (getNavigation().isIdle() && (decisionDue(120) || destination == null)) {
            BlockPos home = colony == null ? getBlockPos() : BeaverEngineering.anchor(world, colony);
            if (home == null) home = getBlockPos();
            for (int attempt = 0; attempt < 12; attempt++) {
                BlockPos p = home.add(random.nextInt(25) - 12, 0, random.nextInt(25) - 12);
                if (!world.isChunkLoaded(p)) continue;
                for (int dy = -1; dy <= 2; dy++) {
                    BlockPos q = p.up(dy);
                    if (world.getBlockState(q).isAir()
                                    && world.getBlockState(q.down()).isSolidBlock(world, q.down())
                            || world.getFluidState(q).isIn(FluidTags.WATER)) {
                        navigate(q, .65);
                        break;
                    }
                }
                if (!getNavigation().isIdle() || pathSearchDeferred()) break;
            }
        }
        activity(
                getNavigation().isIdle() ? (age % 200 < 45 ? GROOMING : IDLE) : isTouchingWater() ? SWIMMING : WALKING);
    }

    private static java.util.List<BlockPos> airColumns() {
        var positions = new java.util.ArrayList<BlockPos>();
        for (int x = -12; x <= 12; x++)
            for (int z = -12; z <= 12; z++) if (x * x + z * z <= 144) positions.add(new BlockPos(x, 0, z));
        positions.sort(java.util.Comparator.comparingInt(p -> p.getX() * p.getX() + p.getZ() * p.getZ()));
        return java.util.List.copyOf(positions);
    }
    /** A real breath at an exposed fluid surface, with a bounded search and no terrain edits. */
    private boolean seekAirIfNeeded(ServerWorld world) {
        if (!surfacing) {
            if (!isSubmergedInWater() || getAir() >= 400) return false;
            surfacing = true;
            airDestination = null;
            airSearchOrigin = getBlockPos();
            airSearchIndex = 0;
            nextAirSearchAt = age;
            getNavigation().stop();
            workDestination = null;
            destination = null;
        }
        // Refilling just above the trigger made a worker dive again almost empty.
        // Stay at the actual surface until its normal breathing restores the lungs.
        if (!isSubmergedInWater() && getAir() >= getMaxAir() - 20) {
            surfacing = false;
            airDestination = null;
            airSearchOrigin = null;
            workDestination = null;
            destination = null;
            getNavigation().stop();
            return false;
        }
        if (!isSubmergedInWater()) {
            getNavigation().stop();
            activity(isTouchingWater() ? SWIMMING : IDLE);
            return true;
        }
        Vec3d breath = airDestination == null ? null : breathingPoint(world, airDestination);
        if (airDestination != null) {
            if (getPos().squaredDistanceTo(airProgress) > .35 * .35) {
                airProgress = getPos();
                airProgressAt = age;
            }
            if (breath == null || age - airProgressAt >= 80 || age - airTargetSince >= 240) {
                // A nearby exposed patch may be sealed off by a wall. Continue the
                // saved search after that column instead of choosing it forever.
                airDestination = null;
                breath = null;
                workDestination = null;
                nextAirSearchAt = age;
                getNavigation().stop();
            }
        }
        if (airDestination == null && age >= nextAirSearchAt) {
            if (airSearchOrigin == null || airSearchOrigin.getSquaredDistance(getBlockPos()) > 16 * 16) {
                airSearchOrigin = getBlockPos();
                airSearchIndex = 0;
            }
            // At most twelve already-loaded columns per tick, at most twenty
            // blocks up each one. Roofs and waterlogged solid blocks are excluded.
            for (int n = 0; n < 12 && airSearchIndex < AIR_COLUMNS.size() && airDestination == null; n++) {
                BlockPos column = airSearchOrigin.add(AIR_COLUMNS.get(airSearchIndex++));
                if (!world.isChunkLoaded(column)) continue;
                for (int dy = -2; dy <= 20; dy++) {
                    BlockPos p = column.up(dy);
                    Vec3d point = breathingPoint(world, p);
                    if (point != null) {
                        airDestination = p.toImmutable();
                        breath = point;
                        workDestination = null;
                        airProgress = getPos();
                        airProgressAt = age;
                        airTargetSince = age;
                        break;
                    }
                }
            }
            if (airDestination == null && airSearchIndex >= AIR_COLUMNS.size()) {
                airSearchOrigin = getBlockPos();
                airSearchIndex = 0;
                nextAirSearchAt = age + 20;
            }
        }
        if (airDestination == null) {
            getNavigation().stop();
            activity(SWIMMING);
            return true;
        }
        if (breath == null) breath = breathingPoint(world, airDestination);
        if (breath != null) {
            Vec3d delta = breath.subtract(getPos());
            if (delta.horizontalLengthSquared() < .8 * .8) {
                Vec3d step =
                        new Vec3d(delta.x, 0, delta.z).normalize().multiply(Math.min(.055, delta.horizontalLength()));
                double rise = MathHelper.clamp(delta.y * .25, .045, .18);
                if (world.isBlockSpaceEmpty(this, getBoundingBox().offset(step).offset(0, rise, 0))) {
                    getNavigation().stop();
                    setVelocity(step.x, rise, step.z);
                    destination = airDestination;
                    activity(SWIMMING);
                    return true;
                }
            }
            // Path to the surface's water cell, not an unsupported AIR node above
            // it. The final controlled ascent puts the eyes above the fluid height.
            navigate(airDestination, 1.2);
        }
        activity(SWIMMING);
        return true;
    }

    private @Nullable Vec3d breathingPoint(ServerWorld world, BlockPos pos) {
        if (!world.isInBuildLimit(pos.up())
                || !world.isChunkLoaded(pos)
                || !world.getWorldBorder().contains(pos)) return null;
        var fluid = world.getFluidState(pos);
        if (!fluid.isIn(FluidTags.WATER) || world.getFluidState(pos.up()).isIn(FluidTags.WATER)) return null;
        double surface = pos.getY() + fluid.getHeight(world, pos);
        double feet = Math.max(surface - getStandingEyeHeight() + .12, LandPathNodeMaker.getFeetY(world, pos));
        Vec3d point = new Vec3d(pos.getX() + .5, feet, pos.getZ() + .5);
        return world.isBlockSpaceEmpty(this, getBoundingBox().offset(point.subtract(getPos()))) ? point : null;
    }
    /** Healthy river margins supply loose driftwood when no usable tree route is available. */
    private boolean collectDriftwood(ServerWorld world) {
        if (driftwoodWater != null
                && (!BeaverForageBlockEntity.usableWater(world, driftwoodWater)
                        || getBlockPos().getSquaredDistance(driftwoodWater) > 12 * 12)) driftwoodWater = null;
        if (age - driftwoodSearchAt >= 40) {
            driftwoodSearchAt = age;
            driftwoodWater = BeaverForageBlockEntity.findWater(world, getBlockPos(), 6);
        }
        BlockPos water = driftwoodWater;
        if (water == null) {
            driftwoodTicks = 0;
            return false;
        }
        BlockPos home = colony == null ? water : BeaverEngineering.anchor(world, colony);
        // Existing settlers retain access to local materials even if later quality fluctuates.
        if (home == null || getBlockPos().getSquaredDistance(home) > 64 * 64) {
            driftwoodTicks = 0;
            return false;
        }
        if (squaredDistanceTo(Vec3d.ofCenter(water)) > 9) {
            navigate(water, .8);
            activity(SWIMMING);
            driftwoodTicks = 0;
            return true;
        }
        getNavigation().stop();
        getLookControl().lookAt(water.getX() + .5, water.getY() + .6, water.getZ() + .5);
        activity(GNAWING);
        if (++driftwoodTicks >= 120) {
            beginTimberHaul(world, BRANCH_TIMBER, 8);
            driftwoodTicks = 0;
            treeCooldown = 120;
            world.spawnParticles(ParticleTypes.SPLASH, getX(), getY() + .2, getZ(), 3, .15, .05, .15, .01);
            // The visible gnaw pose already owns a spaced, non-overlapping audio cadence.
        }
        return true;
    }
    /** The actual completed gnaw, shared by the timed AI action and gameplay verification. */
    public boolean gnawNow(ServerWorld world, BlockPos pos) {
        if (getWorld() != world
                || !isAlive()
                || haulingTimber()
                || constructionTimber() > 0
                || !mealFood().isEmpty()
                || isMealSleeping()) return false;
        BlockState before = world.getBlockState(pos);
        boolean felling = before.isOf(BeaverContent.GNAWED_LOG) && before.get(GnawedLogBlock.STAGE) == 4;
        if (!GnawedLogBlock.gnaw(world, pos)) return false;
        // Four small branches, then a full log only when the fifth gnaw actually fells the tree.
        int load = felling ? FULL_TIMBER : BRANCH_TIMBER;
        beginTimberHaul(world, load, load == FULL_TIMBER ? 24 : 12);
        return true;
    }

    private void beginTimberHaul(ServerWorld world, int load, int quantity) {
        dataTracker.set(TIMBER_LOAD, load);
        timberMaterials = quantity;
        pendingTreeSearch = null;
        treeSearchRetryAt = -1;
        timberDestination = null;
        timberDepositTicks = 0;
        timberTravelTicks = 0;
        timberRoute = 0;
        gnawTarget = null;
        workDestination = null;
        destination = null;
        getNavigation().stop();
        timberDestination = chooseTimberDestination(world);
        timberSearchAt = age;
        activity(load == FULL_TIMBER ? DRAGGING : HAULING);
    }
    /** Every collected load has exactly one authoritative destination: the shared pile. */
    private @Nullable BlockPos chooseTimberDestination(ServerWorld world) {
        if (colony == null) return null;
        if (BeaverEngineering.habitat(world, colony) == null) {
            colony = null;
            return null;
        }
        BlockPos pile = BeaverEngineering.stockpile(world, colony);
        return pile == null ? null : pile.toImmutable();
    }

    private boolean haulTimber(ServerWorld world) {
        timberTravelTicks = Math.min(24000, timberTravelTicks + 1);
        BlockPos livePile = colony == null ? null : BeaverEngineering.stockpile(world, colony);
        // A saved destination can outlive a relocated or destroyed pile. Revalidate
        // against the actual colony block before any quantity can be credited.
        if (timberDestination != null && !timberDestination.equals(livePile)) {
            timberDestination = null;
            timberDepositTicks = 0;
            workDestination = null;
            timberSearchAt = age - 40;
            getNavigation().stop();
        }
        if (timberDestination == null) {
            if (age - timberSearchAt >= 40) {
                timberDestination = chooseTimberDestination(world);
                timberSearchAt = age;
            }
            if (timberDestination == null) {
                activity(draggingTimber() ? DRAGGING : HAULING);
                return false;
            }
        }
        Vec3d target = Vec3d.ofCenter(timberDestination);
        if (squaredDistanceTo(target) < 9
                && !stockpileEnvelope(timberDestination).intersects(getBoundingBox())) {
            getNavigation().stop();
            getLookControl().lookAt(target.x, target.y, target.z, 18, 18);
            activity(DEPOSITING);
            if (++timberDepositTicks >= 20) {
                int accepted = BeaverEngineering.depositTimber(world, colony, this, timberMaterials);
                timberDepositTicks = 0;
                if (accepted > 0) {
                    timberMaterials -= accepted;
                    RiverSounds.playWildlife(this, RiverSounds.BEAVER_TIMBER, .35F, .8F);
                    if (timberMaterials == 0) {
                        dataTracker.set(TIMBER_LOAD, NO_TIMBER);
                        timberDestination = null;
                        timberTravelTicks = 0;
                        timberRoute = 0;
                        workDestination = null;
                        destination = null;
                        treeCooldown = Math.max(treeCooldown, 20);
                        activity(IDLE);
                    }
                }
            }
            return true;
        }
        timberDepositTicks = 0;
        // Use the same persistent route watchdog as other work. A second hauling
        // timer used to clear the failed-goal memory every 120 ticks, repeatedly
        // sending an animal back to the very same un-climbable bank lip.
        // The pile is two blocks wide. A two-block stand-off fits its real collision
        // even when overflowing, while remaining comfortably inside the deposit radius.
        approachBlock(world, timberDestination, draggingTimber() ? .57 : .88, 6.25, false);
        activity(draggingTimber() ? DRAGGING : HAULING);
        return true;
    }
    /** Walk to the live pile, handle the bundle for a second, then transfer its exact count. */
    private boolean handleConstructionTimber(ServerWorld world, boolean returning) {
        BlockPos pile = colony == null ? null : BeaverEngineering.stockpile(world, colony);
        if (pile == null) {
            constructionHandlingTicks = 0;
            constructionStore = null;
            return false;
        }
        if (!pile.equals(constructionStore)) {
            constructionStore = pile.toImmutable();
            constructionHandlingTicks = 0;
        }
        if (BeaverEngineering.canReachStockpile(world, colony, this)) {
            getNavigation().stop();
            Vec3d point = Vec3d.ofCenter(pile);
            getLookControl().lookAt(point.x, point.y, point.z, 18, 18);
            activity(DEPOSITING);
            if (++constructionHandlingTicks >= 20) {
                constructionHandlingTicks = 0;
                int moved = returning
                        ? BeaverEngineering.returnConstructionTimber(world, colony, this)
                        : BeaverEngineering.collectConstructionTimber(world, colony, this);
                if (moved > 0) {
                    RiverSounds.playWildlife(this, RiverSounds.BEAVER_TIMBER, .3F, .95F);
                    workDestination = null;
                    destination = null;
                    constructionStore = null;
                }
            }
        } else {
            constructionHandlingTicks = 0;
            approachBlock(world, pile, .92, 6.25, false);
            activity(constructionTimber() > 0 ? CARRYING : isTouchingWater() ? SWIMMING : WALKING);
        }
        return true;
    }

    private void approachBlock(ServerWorld world, BlockPos block, double speed, double reachSquared, boolean placing) {
        selectWorkTarget(block);
        if (followWorkRoute(world)) return;
        if (age - lastWorkPathAt < 12 || !retryWorkRoute(world, block)) return;
        lastWorkPathAt = age;
        clearPathDeferral();
        deferredWorkSince = -1;
        if (resumeDeferredDetour(world, block, speed)) return;
        Set<BlockPos> goals = workingPositions(world, block, reachSquared, placing);
        // A path node can finish just before its exact centre. A short collision-
        // checked step must precede another one-node path to that same centre.
        if (destination != null && goals.contains(destination) && stepTowardGoal(world, destination, speed)) return;
        Path path = goals.isEmpty() ? null : getNavigation().findPathTo(goals, 0);
        if (startUsefulPath(path, block, speed)) {
            failedWorkRoutes.remove(block);
            return;
        }
        if (pathSearchDeferred()) {
            deferWorkRoute();
            return;
        }
        if ((needsDetour || age - workProgressAt >= 40) && tryDetour(world, block, speed)) return;
        if (pathSearchDeferred()) {
            deferredDetour = true;
            deferWorkRoute();
            return;
        }
        rememberFailedWorkRoute(world, block);
    }

    private boolean resumeDeferredDetour(ServerWorld world, BlockPos target, double speed) {
        if (!deferredDetour) return false;
        if (tryDetour(world, target, speed)) {
            deferredDetour = false;
            return true;
        }
        if (pathSearchDeferred()) {
            deferWorkRoute();
            return true;
        }
        deferredDetour = false;
        rememberFailedWorkRoute(world, target);
        return true;
    }

    private void deferWorkRoute() {
        // Try again soon, retaining all progress/access history and carried items.
        lastWorkPathAt = age - 10;
        if (deferredWorkSince < 0) deferredWorkSince = age;
    }

    private long workRouteRevision(ServerWorld world) {
        int radius = (int) Math.ceil(getAttributeValue(EntityAttributes.GENERIC_FOLLOW_RANGE)) + 8;
        return AiWorldRevision.areaRevision(world, getBlockPos(), getBlockPos(), radius);
    }

    private boolean retryWorkRoute(ServerWorld world, BlockPos target) {
        if (failureWorld != world) {
            failedWorkRoutes.clear();
            failureWorld = world;
        }
        RouteFailure failure = failedWorkRoutes.get(target);
        if (failure == null || age >= failure.retryAt()) return true;
        if (getPos().squaredDistanceTo(failure.origin()) >= 1
                || failure.width() != getWidth()
                || failure.height() != getHeight()
                || failure.revision() != workRouteRevision(world)) {
            failedWorkRoutes.remove(target);
            return true;
        }
        AiDiagnostics.increment(world, "beaver.nav.failure_cache.hit");
        return false;
    }

    private void rememberFailedWorkRoute(ServerWorld world, BlockPos target) {
        if (failureWorld != world) {
            failedWorkRoutes.clear();
            failureWorld = world;
        }
        RouteFailure old = failedWorkRoutes.get(target);
        long revision = workRouteRevision(world);
        int attempts = old != null && old.revision() == revision && getPos().squaredDistanceTo(old.origin()) < 1
                ? Math.min(4, old.attempts() + 1)
                : 1;
        int delay = Math.min(80, 20 * attempts) + Math.floorMod(getUuid().hashCode(), 8);
        failedWorkRoutes.remove(target);
        failedWorkRoutes.put(
                target.toImmutable(),
                new RouteFailure(getPos(), revision, age + delay, attempts, getWidth(), getHeight()));
        while (failedWorkRoutes.size() > 12)
            failedWorkRoutes.remove(failedWorkRoutes.keySet().iterator().next());
        AiDiagnostics.increment(world, "beaver.nav.failure_cache.store");
    }

    private void selectWorkTarget(BlockPos block) {
        if (block.equals(workDestination)) return;
        getNavigation().stop();
        workDestination = block.toImmutable();
        destination = null;
        blockedWorkGoals.clear();
        recentDetours.clear();
        failedPaths = 0;
        routeDetour = false;
        needsDetour = false;
        deferredDetour = false;
        accessHelpTarget = null;
        recoveryNodes = 0;
        progressPath = null;
        progressNode = -1;
        closestRouteNode = Double.POSITIVE_INFINITY;
        workProgressAt = age;
        lastWorkPathAt = age - 40;
        deferredWorkSince = -1;
        closestWorkGoal = getPos().distanceTo(Vec3d.ofCenter(block));
        workGoalProgressAt = age;
    }
    /** Keep a useful route, including a sideways/backward detour, until it actually stalls. */
    private boolean followWorkRoute(ServerWorld world) {
        if (deferredWorkSince >= 0) {
            // Only actual failed/motionless routing consumes the stall allowance;
            // time queued behind another animal must never request excavation.
            int waited = Math.max(0, age - deferredWorkSince);
            workProgressAt += waited;
            workGoalProgressAt += waited;
            deferredWorkSince = age;
        }
        Path path = getNavigation().getCurrentPath();
        if (workDestination != null) {
            double distance = getPos().distanceTo(Vec3d.ofCenter(workDestination));
            if (distance + .5 < closestWorkGoal) {
                closestWorkGoal = distance;
                workGoalProgressAt = age;
            }
            boolean completeWorkRoute = path != null && !path.isFinished() && !routeDetour && path.reachesTarget();
            if (!completeWorkRoute && age - workGoalProgressAt >= 180) {
                // Completing a short partial path, then walking sideways and back,
                // is still a work loop. Keep this objective clock across replans and
                // detours; a healthy complete path may legitimately travel away first.
                needsDetour = true;
                accessHelpTarget = workDestination;
            }
        }
        if (path != null && !path.isFinished() && !getNavigation().isIdle()) {
            observeRouteProgress(world, path);
            if (age - workProgressAt < 100) return true;
        } else if (routeDetour) {
            // Remember the escape endpoint as well as its starting point. A failed
            // alternate route must not shuttle between two ledges indefinitely.
            if (destination != null) remember(recentDetours, destination, 300);
            routeDetour = false;
        }
        if (age - workProgressAt >= 100) {
            if (destination != null) remember(blockedWorkGoals, destination, 400);
            approachRoute++;
            failedPaths = Math.min(32, failedPaths + 1);
            needsDetour = true;
            routeDetour = false;
            accessHelpTarget = workDestination;
            recoveryNodes = 0;
            if (haulingTimber()) timberRoute = timberRoute >= 1000000 ? 0 : timberRoute + 1;
            getNavigation().stop();
            progressPath = null;
            workProgressAt = age;
            lastWorkPathAt = age - 12;
        }
        return false;
    }

    private void observeRouteProgress(ServerWorld world, Path path) {
        int index = path.getCurrentNodeIndex();
        Vec3d point = ((BeaverNavigation) getNavigation()).currentPoint(path.getCurrentNodePos());
        if (point == null) return;
        double distance = point.distanceTo(getPos());
        if (progressPath != path) {
            progressPath = path;
            progressNode = index;
            closestRouteNode = distance;
            return;
        }
        if (index > progressNode) {
            workProgressAt = age;
            progressNode = index;
            closestRouteNode = distance;
            if (++recoveryNodes >= 3 && !routeDetour && path.reachesTarget()) {
                accessHelpTarget = null;
                failedPaths = 0;
            }
        } else if (distance + .15 < closestRouteNode) {
            // Best distance to this one waypoint is monotonic. Jumping up and down,
            // circling another worker or sliding off the same bank cannot reset it.
            closestRouteNode = distance;
            workProgressAt = age;
        }
    }

    private void remember(Map<BlockPos, Integer> history, BlockPos pos, int lifetime) {
        history.entrySet().removeIf(e -> age >= e.getValue());
        history.remove(pos);
        history.put(pos.toImmutable(), age + lifetime);
        while (history.size() > 12) history.remove(history.keySet().iterator().next());
    }

    private boolean recentlyBlocked(BlockPos pos) {
        return blockedWorkGoals.getOrDefault(pos, 0) > age;
    }

    private boolean startRoute(Path path, double speed, boolean detour) {
        var end = path.getEnd();
        if (end == null || !getNavigation().startMovingAlong(path, speed)) return false;
        if (path.reachesTarget() && workDestination != null) failedWorkRoutes.remove(workDestination);
        destination = new BlockPos(end.x, end.y, end.z);
        routeDetour = detour;
        progressPath = null;
        progressNode = -1;
        recoveryNodes = 0;
        closestRouteNode = Double.POSITIVE_INFINITY;
        // A replan alone is not physical progress. Preserve the watchdog clock.
        return true;
    }

    private boolean startUsefulPath(@Nullable Path path, BlockPos target, double speed) {
        if (path == null || path.getLength() == 0) return false;
        var end = path.getEnd();
        if (end == null) return false;
        BlockPos endpoint = new BlockPos(end.x, end.y, end.z);
        if (target.equals(workDestination) && recentlyBlocked(endpoint)) return false;
        Vec3d finish = new Vec3d(end.x + .5, end.y, end.z + .5);
        if (!path.reachesTarget()
                && (needsDetour
                        || finish.squaredDistanceTo(getPos()) < 2.25
                        || finish.squaredDistanceTo(Vec3d.ofCenter(target))
                                >= squaredDistanceTo(Vec3d.ofCenter(target)) - 1)) return false;
        if (!startRoute(path, speed, false)) return false;
        if (path.reachesTarget()) needsDetour = false;
        return true;
    }

    private Set<BlockPos> workingPositions(ServerWorld world, BlockPos block, double reachSquared, boolean placing) {
        Set<BlockPos> goals = new LinkedHashSet<>();
        Vec3d target = Vec3d.ofCenter(block);
        // The empty staging site has no world collision yet. Reserve its eventual
        // overflowing silhouette so all workers step clear before the pile is placed.
        boolean pile = colony != null && block.equals(BeaverEngineering.plannedStockpile(world, colony));
        Box reserved = pile ? stockpileEnvelope(block) : new Box(block);
        var neighbours = world.getEntitiesByClass(
                BeaverEntity.class, new Box(block).expand(4, 3, 4), b -> b != this && b.isAlive());
        // Rotate candidate order after a blocked approach so several workers do
        // not endlessly select the same side of the same tree or stockpile.
        for (int ix = 0; ix < 5; ix++)
            for (int iz = 0; iz < 5; iz++)
                for (int dy = -2; dy <= 2; dy++) {
                    int dx = Math.floorMod(ix + approachRoute, 5) - 2,
                            dz = Math.floorMod(iz + approachRoute / 5, 5) - 2;
                    // Keep workers beside the job, including when a low stockpile grows taller.
                    if (dx == 0 && dz == 0) continue;
                    BlockPos p = block.add(dx, dy, dz);
                    if (block.equals(workDestination) && recentlyBlocked(p)) continue;
                    Vec3d feet = standingPosition(world, p);
                    if (feet == null || feet.squaredDistanceTo(target) > reachSquared) continue;
                    Box body = getBoundingBox().offset(feet.subtract(getPos()));
                    double clearance = placing ? .45 : .08;
                    if (body.expand(pile ? .45 : clearance, 0, pile ? .45 : clearance)
                                    .intersects(reserved)
                            || !world.isSpaceEmpty(this, body)) continue;
                    boolean occupied = false;
                    for (var other : neighbours) {
                        if (other.getBoundingBox().expand(.15, 0, .15).intersects(body)
                                || !other.getNavigation().isIdle()
                                        && p.equals(other.destination)
                                        && block.equals(other.workDestination)) {
                            occupied = true;
                            break;
                        }
                    }
                    if (!occupied) goals.add(p);
                }
        return goals;
    }

    private static Box stockpileEnvelope(BlockPos p) {
        return new Box(p.getX() - .5, p.getY(), p.getZ() - .5, p.getX() + 1.5, p.getY() + 1.75, p.getZ() + 1.5);
    }

    private @Nullable Vec3d standingPosition(ServerWorld world, BlockPos p) {
        if (!world.isInBuildLimit(p)
                || !world.isChunkLoaded(p)
                || !world.getWorldBorder().contains(p)) return null;
        if (world.getBlockState(p).isOf(BeaverStructures.ACCESS_RAMP)) return null;
        if (BeaverLodgeBlock.hasNestFloor(world.getBlockState(p)))
            return new Vec3d(p.getX() + .5, p.getY() + 1 / 16.0 + .01, p.getZ() + .5);
        if (world.getFluidState(p).isIn(FluidTags.WATER))
            return new Vec3d(p.getX() + .5, p.getY() + .05, p.getZ() + .5);
        var floor = world.getBlockState(p.down()).getCollisionShape(world, p.down());
        // Mud, slabs and engineered bank blocks have real, non-integer top heights.
        // Requiring a full-square solid support rejected these perfectly usable banks.
        if (floor.isEmpty() || floor.getMax(Direction.Axis.Y) < .25) return null;
        double feetY = LandPathNodeMaker.getFeetY(world, p);
        return new Vec3d(p.getX() + .5, feetY + .01, p.getZ() + .5);
    }

    private boolean stepTowardGoal(ServerWorld world, BlockPos goal, double speed) {
        Vec3d feet = standingPosition(world, goal);
        if (feet == null) return false;
        Vec3d delta = feet.subtract(getPos());
        if (delta.horizontalLengthSquared() > .85 * .85 || Math.abs(delta.y) > .3) return false;
        Vec3d step =
                new Vec3d(delta.x, 0, delta.z).normalize().multiply(Math.min(.065 * speed, delta.horizontalLength()));
        if (step.horizontalLengthSquared() < .0001
                || !world.isSpaceEmpty(this, getBoundingBox().offset(step))) return false;
        setYaw((float) (MathHelper.atan2(step.z, step.x) * 180 / Math.PI) - 90);
        bodyYaw = getYaw();
        setVelocity(step.x, getVelocity().y, step.z);
        return true;
    }

    private boolean tryDetour(ServerWorld world, BlockPos target, double speed) {
        Vec3d direction = Vec3d.ofCenter(target).subtract(getPos());
        direction = new Vec3d(direction.x, 0, direction.z).normalize();
        if (direction.horizontalLengthSquared() < .01) direction = new Vec3d(1, 0, 0);
        Set<BlockPos> goals = new LinkedHashSet<>();
        int side = (getId() + approachRoute) % 2 == 0 ? 1 : -1;
        recentDetours.entrySet().removeIf(e -> age >= e.getValue());
        Vec3d sideways = new Vec3d(-direction.z, 0, direction.x);
        for (double distance : new double[] {2.5, 4.5, 6.5})
            for (int turn = 0; turn < 5; turn++) {
                Vec3d offset =
                        switch (turn) {
                            case 0 -> sideways.multiply(side * distance);
                            case 1 -> sideways.multiply(-side * distance);
                            case 2 -> direction.multiply(-distance);
                            case 3 -> sideways.multiply(side * distance * .7).add(direction.multiply(-distance * .7));
                            default -> sideways.multiply(-side * distance * .7).add(direction.multiply(-distance * .7));
                        };
                BlockPos column = BlockPos.ofFloored(getPos().add(offset));
                for (int dy = -2; dy <= 2; dy++) {
                    BlockPos p = column.up(dy);
                    if (recentlyBlocked(p)
                            || recentDetours.keySet().stream().anyMatch(old -> old.getSquaredDistance(p) < 2.25))
                        continue;
                    Vec3d feet = standingPosition(world, p);
                    if (feet != null
                            && world.isSpaceEmpty(this, getBoundingBox().offset(feet.subtract(getPos())))) goals.add(p);
                }
            }
        Path path = goals.isEmpty() ? null : getNavigation().findPathTo(goals, 0);
        if (path == null || !path.reachesTarget() || path.getLength() < 2) return false;
        if (!startRoute(path, speed, true)) return false;
        remember(recentDetours, getBlockPos(), 300);
        return true;
    }
    /** Navigation reaches the entrance; ordinary collision-checked movement seats the animal inside. */
    private boolean enterLodge(ServerWorld world, BlockPos lodge, double speed) {
        Vec3d center = new Vec3d(lodge.getX() + .5, lodge.getY() + 1.0 / 16, lodge.getZ() + .5);
        Vec3d delta = center.subtract(getPos());
        if (delta.horizontalLengthSquared() < .012 && Math.abs(delta.y) < .25) {
            getNavigation().stop();
            setVelocity(0, getVelocity().y, 0);
            destination = lodge;
            return true;
        }
        Direction entrance = world.getBlockState(lodge).get(BeaverLodgeBlock.FACING);
        if (delta.horizontalLengthSquared() < 6.25 && Math.abs(delta.y) < .6) {
            // A hollow lodge has real side walls. Align outside the narrow doorway
            // before moving inward, including after a diagonal approach across mud.
            double side = Math.abs(entrance.getAxis() == Direction.Axis.Z ? delta.x : delta.z);
            Vec3d mouth = center.add(entrance.getOffsetX() * 1.05, 0, entrance.getOffsetZ() * 1.05);
            Vec3d steering = (side > .025 ? mouth : center).subtract(getPos());
            Vec3d step = new Vec3d(steering.x, 0, steering.z)
                    .normalize()
                    .multiply(Math.min(.06 * speed, steering.horizontalLength()));
            // Mud's surface is 1/8 below its block top. Reaching the lodge's 1/16
            // floor therefore needs a 3/16 step; a fixed 0.1 probe clips the floor
            // and leaves a correctly routed beaver stuck beside the entrance.
            double rise = getY() < center.y - .025 ? Math.min(.25, center.y - getY() + 1.0 / 64) : 0;
            if (world.isSpaceEmpty(this, getBoundingBox().offset(step).offset(0, rise, 0))) {
                getNavigation().stop();
                destination = lodge;
                setYaw((float) (MathHelper.atan2(step.z, step.x) * 180 / Math.PI) - 90);
                bodyYaw = getYaw();
                setVelocity(step.x, rise > 0 ? Math.max(getVelocity().y, rise) : getVelocity().y, step.z);
                return false;
            }
        }
        navigate(lodge.offset(entrance), speed);
        return false;
    }

    private void navigate(BlockPos pos, double speed) {
        if (!(getWorld() instanceof ServerWorld world) || !world.isChunkLoaded(pos)) return;
        selectWorkTarget(pos);
        if (followWorkRoute(world) || age - lastWorkPathAt < 12 || !retryWorkRoute(world, pos)) return;
        lastWorkPathAt = age;
        clearPathDeferral();
        deferredWorkSince = -1;
        if (resumeDeferredDetour(world, pos, speed)) return;
        if (stepTowardGoal(world, pos, speed)) return;
        Path path = getNavigation().findPathTo(pos, 0);
        if (startUsefulPath(path, pos, speed)) {
            failedWorkRoutes.remove(pos);
            return;
        }
        if (pathSearchDeferred()) {
            deferWorkRoute();
            return;
        }
        if (tryDetour(world, pos, speed)) return;
        if (pathSearchDeferred()) {
            deferredDetour = true;
            deferWorkRoute();
            return;
        }
        rememberFailedWorkRoute(world, pos);
    }

    @Override
    public void travel(Vec3d movement) {
        if (isLogicalSideForUpdatingMovement() && isTouchingWater()) {
            updateVelocity(getMovementSpeed(), movement);
            move(MovementType.SELF, getVelocity());
            setVelocity(getVelocity().multiply(.88));
            // Check block collisions while allowing water in the probe. The generic
            // no-fluid helper rejects a legal swim-to-bank ascent in a stepped basin.
            if (horizontalCollision && !getNavigation().isIdle() && age - bankJumpAt >= 8) {
                double rise = moveControl.getTargetY() - getY();
                Vec3d direction =
                        new Vec3d(moveControl.getTargetX() - getX(), 0, moveControl.getTargetZ() - getZ()).normalize();
                double clearance = Math.max(.4, Math.min(1.15, rise + .05));
                if (rise > .08
                        && rise <= 1.25
                        && direction.horizontalLengthSquared() > .1
                        && getWorld().isSpaceEmpty(this, getBoundingBox().offset(0, clearance, 0))
                        && getWorld()
                                .isSpaceEmpty(
                                        this,
                                        getBoundingBox()
                                                .offset(direction.multiply(.4))
                                                .offset(0, clearance, 0))) {
                    bankJumpAt = age;
                    Vec3d velocity = getVelocity();
                    setVelocity(
                            velocity.x + direction.x * .055,
                            Math.max(velocity.y, .30),
                            velocity.z + direction.z * .055);
                }
            }
            updateLimbs(false);
        } else super.travel(movement);
    }

    @Override
    public boolean damage(DamageSource source, float amount) {
        boolean applied = super.damage(source, amount);
        if (applied && !getWorld().isClient) {
            meals.interrupt();
            frightenedUntil = getWorld().getTime() + 240;
            gnawTarget = null;
            actionTicks = 0;
            tailSlapTicks = 0;
            constructionHandlingTicks = 0;
            activity(FLEEING);
        }
        return applied;
    }

    @Override
    public void onDeath(DamageSource source) {
        if (!getWorld().isClient) {
            if (!mealFood().isEmpty()) {
                dropStack(mealFood().copy());
                mealFood(ItemStack.EMPTY);
            }
            int recoverable = materials + constructionTimber() + timberMaterials;
            if (recoverable > 0) {
                dropStack(BeaverStockpileBlock.filledStockpile(recoverable));
                materials = 0;
                timberMaterials = 0;
                dataTracker.set(CONSTRUCTION_TIMBER, 0);
                dataTracker.set(TIMBER_LOAD, NO_TIMBER);
                dataTracker.set(BRANCH, false);
            }
        }
        super.onDeath(source);
    }

    @Override
    protected @Nullable SoundEvent getHurtSound(DamageSource source) {
        return RiverSounds.BEAVER_HURT;
    }

    @Override
    protected @Nullable SoundEvent getDeathSound() {
        return RiverSounds.BEAVER_DEATH;
    }

    @Override
    protected float getSoundVolume() {
        return .35F * RiverSounds.wildlifeVolume();
    }

    @Override
    public float getSoundPitch() {
        return riverSoundPitch();
    }

    @Override
    public void playSound(SoundEvent sound, float volume, float pitch) {
        if (sound == RiverSounds.BEAVER_HURT || sound == RiverSounds.BEAVER_DEATH)
            RiverSounds.playNativeVoice(this, sound, volume, pitch);
        else super.playSound(sound, volume, pitch);
    }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        var cue = isTouchingWater() ? WildlifeAnimationAudio.Cue.SWIM : WildlifeAnimationAudio.Cue.STEP;
        if (animationAudio.claim(cue, age)) WildlifeSoundEffects.beaver(this, cue.bit());
    }

    @Override
    protected void playSwimSound(float volume) {
        if (Float.isFinite(volume) && volume > 0 && animationAudio.claim(WildlifeAnimationAudio.Cue.SWIM, age))
            WildlifeSoundEffects.beaver(this, WildlifeAnimationAudio.Cue.SWIM.bit());
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        meals.write(nbt);
        if (colony != null) nbt.putUuid("Colony", colony);
        nbt.putInt("Materials", materials);
        nbt.putInt("ConstructionTimber", constructionTimber());
        nbt.putInt("TreeCooldown", treeCooldown);
        nbt.putLong("FrightenedUntil", frightenedUntil);
        nbt.putBoolean("Surfacing", surfacing);
        if (haulingTimber()) {
            nbt.putInt("TimberLoad", timberLoad());
            nbt.putInt("TimberMaterials", timberMaterials);
            nbt.putInt("TimberDepositTicks", timberDepositTicks);
            nbt.putInt("TimberTravelTicks", timberTravelTicks);
            nbt.putInt("TimberRoute", timberRoute);
            if (timberDestination != null) nbt.putLong("TimberDestination", timberDestination.asLong());
        }
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        colony = nbt.containsUuid("Colony") ? nbt.getUuid("Colony") : null;
        materials = Math.clamp(nbt.getInt("Materials"), 0, 64);
        dataTracker.set(CONSTRUCTION_TIMBER, Math.clamp(nbt.getInt("ConstructionTimber"), 0, CONSTRUCTION_CAPACITY));
        constructionHandlingTicks = 0;
        constructionStore = null;
        treeCooldown = Math.clamp(nbt.getInt("TreeCooldown"), 0, 24000);
        frightenedUntil = nbt.getLong("FrightenedUntil");
        gnawTarget = null;
        destination = null;
        surfacing = nbt.getBoolean("Surfacing");
        airDestination = null;
        airSearchOrigin = null;
        airSearchIndex = 0;
        nextAirSearchAt = age;
        int load = Math.clamp(nbt.getInt("TimberLoad"), NO_TIMBER, FULL_TIMBER);
        timberMaterials = Math.clamp(nbt.getInt("TimberMaterials"), 0, 24);
        if (timberMaterials == 0) load = NO_TIMBER;
        if (load == NO_TIMBER) timberMaterials = 0;
        dataTracker.set(TIMBER_LOAD, load);
        timberDestination =
                load != NO_TIMBER && nbt.contains("TimberDestination", net.minecraft.nbt.NbtElement.LONG_TYPE)
                        ? BlockPos.fromLong(nbt.getLong("TimberDestination"))
                        : null;
        timberDepositTicks = Math.clamp(nbt.getInt("TimberDepositTicks"), 0, 19);
        timberTravelTicks = Math.clamp(nbt.getInt("TimberTravelTicks"), 0, 24000);
        timberRoute = Math.clamp(nbt.getInt("TimberRoute"), 0, 1000000);
        timberSearchAt = age - 40;
        workDestination = null;
        progressPath = null;
        blockedWorkGoals.clear();
        recentDetours.clear();
        failedWorkRoutes.clear();
        failureWorld = null;
        pendingTreeSearch = null;
        treeSearchRetryAt = -1;
        accessHelpTarget = null;
        routeDetour = false;
        needsDetour = false;
        deferredDetour = false;
        activity(load == FULL_TIMBER ? DRAGGING : load == BRANCH_TIMBER ? HAULING : IDLE);
        meals.read(nbt);
    }

    public static boolean canSpawn(
            EntityType<BeaverEntity> type, ServerWorldAccess world, SpawnReason reason, BlockPos pos, Random random) {
        if (reason == SpawnReason.SPAWN_EGG || reason == SpawnReason.COMMAND) return true;
        if (!WetlandSpawnRules.readable(world, pos)) return false;
        if (world.getBiome(pos).isIn(BiomeTags.IS_OCEAN) || world.getLightLevel(pos) < 7) return false;
        if (!WetlandSpawnRules.hasFreshWater(world, pos, 6)) return false;
        // Generation must remain inside its supplied region; the backing world
        // may be waiting for this very SPAWN step to complete its FULL future.
        return reason == SpawnReason.CHUNK_GENERATION
                || !(world instanceof ServerWorld server)
                || server.getEntitiesByClass(BeaverEntity.class, new Box(pos).expand(48, 12, 48), Entity::isAlive)
                                .size()
                        < 4;
    }

    @Override
    public boolean canSpawn(WorldView world) {
        return WetlandSpawnRules.canOccupy(this, world);
    }

    public static boolean hasFood(ServerWorld world, BlockPos center, int radius) {
        // Bounded columns; only the lowest two trunk blocks count, not a cabin roof.
        for (int dx = -radius; dx <= radius; dx++)
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius || !world.isChunkLoaded(center.add(dx, 0, dz))) continue;
                for (int dy = -2; dy <= 4; dy++) {
                    BlockPos p = center.add(dx, dy, dz);
                    if (isFoodTree(world, p)) return true;
                }
            }
        return false;
    }
    /** Shared exact timber predicate for recruitment and incremental survey previews. */
    public static boolean isFoodTree(ServerWorld world, BlockPos p) {
        return world.getChunkManager().getWorldChunk(p.getX() >> 4, p.getZ() >> 4) != null
                && world.isInBuildLimit(p.down())
                && world.getBlockState(p).isIn(BlockTags.LOGS)
                && BeaverEngineering.isNaturalSubstrate(world.getBlockState(p.down()))
                && GnawedLogBlock.eligible(world, p);
    }

    private @Nullable BlockPos findTree(ServerWorld world, @Nullable BlockPos center, int radius) {
        treeSearchRetryAt = -1;
        clearPathDeferral();
        if (center == null) center = getBlockPos();
        BlockPos origin = getBlockPos();
        long revision = AiWorldRevision.areaRevision(world, center, origin, radius + 3);
        TreeSearch search = pendingTreeSearch;
        if (search == null
                || search.world() != world
                || !search.center().equals(center)
                || !search.origin().equals(origin)
                || search.radius() != radius
                || search.revision() != revision
                || age > search.expiresAt()
                || search.width() != getWidth()
                || search.height() != getHeight()) {
            Set<BlockPos> trunks = new LinkedHashSet<>();
            Map<BlockPos, BlockPos> goals = new LinkedHashMap<>();
            // Keep the finite sampling allowance and compare usable trunks in one
            // search. A quota deferral retains this shortlist instead of repeating
            // up to 768 eligibility checks every two ticks while waiting its turn.
            AiDiagnostics.increment(world, "beaver.nav.tree.scan");
            for (int attempt = 0; attempt < 96 && trunks.size() < 6; attempt++) {
                int dx = random.nextInt(radius * 2 + 1) - radius, dz = random.nextInt(radius * 2 + 1) - radius;
                BlockPos column = center.add(dx, 0, dz);
                if (!world.isChunkLoaded(column)
                        || deferredTree != null
                                && age < deferredTreeUntil
                                && column.getX() == deferredTree.getX()
                                && column.getZ() == deferredTree.getZ()) continue;
                for (int dy = -2; dy <= 5; dy++) {
                    BlockPos p = center.add(dx, dy, dz);
                    if (!GnawedLogBlock.eligible(world, p)) continue;
                    BlockState down = world.getBlockState(p.down());
                    if (!(BeaverEngineering.isNaturalSubstrate(down)
                            || ((down.isIn(BlockTags.LOGS) || down.isOf(BeaverContent.GNAWED_LOG))
                                    && BeaverEngineering.isNaturalSubstrate(world.getBlockState(p.down(2)))))) continue;
                    if (trunks.add(p))
                        for (BlockPos goal : workingPositions(world, p, 3.5, false)) goals.putIfAbsent(goal, p);
                    break;
                }
            }
            search = new TreeSearch(
                    world,
                    center.toImmutable(),
                    origin.toImmutable(),
                    radius,
                    revision,
                    age + 80,
                    getWidth(),
                    getHeight(),
                    goals);
            pendingTreeSearch = search;
        } else AiDiagnostics.increment(world, "beaver.nav.tree.resumed");
        Map<BlockPos, BlockPos> goals = search.goals();
        if (goals.isEmpty()) {
            pendingTreeSearch = null;
            return null;
        }
        var path = getNavigation().findPathTo(goals.keySet(), 0);
        if (pathSearchDeferred()) {
            treeSearchRetryAt = age + 2;
            return null;
        }
        pendingTreeSearch = null;
        if (path == null || !path.reachesTarget()) return null;
        BlockPos tree = goals.get(path.getTarget());
        if (tree == null || !world.isChunkLoaded(tree) || !GnawedLogBlock.eligible(world, tree)) return null;
        selectWorkTarget(tree);
        if (!startRoute(path, .85, false) && squaredDistanceTo(Vec3d.ofCenter(tree)) >= 5) return null;
        lastWorkPathAt = age;
        gnawStartedAt = age;
        gnawProgressAt = age;
        gnawProgress = getPos();
        return tree;
    }

    private boolean startTreeRoute(ServerWorld world, BlockPos tree) {
        if (!GnawedLogBlock.eligible(world, tree)) return false;
        gnawTarget = tree.toImmutable();
        gnawStartedAt = age;
        gnawProgressAt = age;
        gnawProgress = getPos();
        actionTicks = 0;
        workDestination = null;
        destination = null;
        if (squaredDistanceTo(Vec3d.ofCenter(tree)) >= 5) approachBlock(world, tree, .85, 3.5, false);
        return true;
    }
    /** Swim steering in water, ordinary step/jump steering on a dry or partly built bank. */
    private static final class BeaverMoveControl extends MoveControl {
        private final AquaticMoveControl swimming;

        BeaverMoveControl(MobEntity entity) {
            super(entity);
            swimming = new AquaticMoveControl(entity, 55, 30, .55f, 1f, false);
        }

        @Override
        public void tick() {
            if (entity.isTouchingWater()) {
                if (state == State.MOVE_TO) {
                    swimming.moveTo(targetX, targetY, targetZ, speed);
                    state = State.WAIT;
                }
                swimming.tick();
                // Floating is an idle behaviour. Constant upward force while routing
                // offsets the requested depth and prevents fitting under a low dam rim.
                if (entity.getNavigation().isIdle())
                    entity.setVelocity(entity.getVelocity().add(0, .005, 0));
            } else {
                entity.setUpwardSpeed(0);
                entity.setPitch(0);
                super.tick();
            }
        }
    }
    /** Collision-aware amphibious routes, including the continuous dam aperture. */
    private static final class BeaverNavigation extends AmphibiousSwimNavigation {
        private boolean searchDeferred;
        private @Nullable BlockPos cachedPointPos;
        private @Nullable Vec3d cachedPoint, cachedEntityPos;
        private long cachedPointTick = Long.MIN_VALUE, cachedPointRevision;
        private float cachedWidth, cachedHeight;

        BeaverNavigation(MobEntity beaver, World world) {
            super(beaver, world);
        }

        @Override
        protected @Nullable Path findPathToAny(
                Set<BlockPos> targets, int range, boolean useHeadPos, int distance, float followRange) {
            searchDeferred = false;
            // Vanilla already knows how to reuse an active route. Do not charge a
            // world budget token for simply following those existing nodes.
            if (targets.isEmpty() || entity.getY() < world.getBottomY() || !isAtValidPosition()) return null;
            if (currentPath != null && !currentPath.isFinished() && targets.contains(getTargetPos())) {
                if (world instanceof ServerWorld serverWorld)
                    AiDiagnostics.increment(serverWorld, "beaver.nav.path.reused");
                return super.findPathToAny(targets, range, useHeadPos, distance, followRange);
            }
            if (!(world instanceof ServerWorld serverWorld))
                return super.findPathToAny(targets, range, useHeadPos, distance, followRange);
            if (!AiWorkBudget.tryAcquire(serverWorld, entity.getUuid())) {
                searchDeferred = true;
                return null;
            }
            AiDiagnostics.increment(serverWorld, "beaver.nav.path.requests");
            long started = AiDiagnostics.start(serverWorld);
            try {
                return super.findPathToAny(targets, range, useHeadPos, distance, followRange);
            } finally {
                AiDiagnostics.finish(serverWorld, "beaver.nav.path", started);
            }
        }

        @Override
        public void recalculatePath() {
            Path previous = currentPath;
            searchDeferred = false;
            super.recalculatePath();
            if (searchDeferred) {
                // Vanilla clears the previous route before asking for a new one.
                // A busy world must defer that replacement without discarding it.
                currentPath = previous;
                inRecalculationCooldown = true;
                lastRecalculateTime = world.getTime() - 21;
            }
        }

        private @Nullable Vec3d currentPoint(BlockPos pos) {
            long revision = world instanceof ServerWorld serverWorld
                    ? AiWorldRevision.areaRevision(serverWorld, pos, pos, 1)
                    : 0;
            Vec3d entityPos = entity.getPos();
            long tick = world.getTime();
            if (pos.equals(cachedPointPos)
                    && tick == cachedPointTick
                    && revision == cachedPointRevision
                    && entityPos.equals(cachedEntityPos)
                    && cachedWidth == entity.getWidth()
                    && cachedHeight == entity.getHeight()) {
                if (world instanceof ServerWorld serverWorld)
                    AiDiagnostics.increment(serverWorld, "beaver.nav.waypoint_cache.hit");
                return cachedPoint;
            }
            cachedPointPos = pos.toImmutable();
            cachedPointTick = tick;
            cachedPointRevision = revision;
            cachedEntityPos = entityPos;
            cachedWidth = entity.getWidth();
            cachedHeight = entity.getHeight();
            return cachedPoint = pointAt(world, entity, pos);
        }
        // These flags mean skipping a path node, not triggering a physical jump.
        // Preserve swimming and bank nodes whose clearance was explicitly checked.
        @Override
        public boolean canJumpToNext(PathNodeType type) {
            if (currentPath != null && !currentPath.isFinished() && rampNode(currentPath.getCurrentNodePos()))
                return false;
            return type != PathNodeType.WATER_BORDER && type != PathNodeType.WATER && super.canJumpToNext(type);
        }

        private boolean rampNode(BlockPos pos) {
            if (!world.isChunkLoaded(pos)) return false;
            return world.getBlockState(pos).isOf(BeaverStructures.ACCESS_RAMP)
                    || world.getBlockState(pos.down()).isOf(BeaverStructures.ACCESS_RAMP);
        }

        @Override
        protected void continueFollowingPath() {
            if (currentPath != null && !currentPath.isFinished() && rampNode(currentPath.getCurrentNodePos())) {
                Vec3d point = currentPoint(currentPath.getCurrentNodePos());
                if (point == null) {
                    stop();
                    return;
                }
                nodeReachProximity = Math.max(.2f, entity.getWidth() * .45f);
                // Actually climb each tread. Vanilla's one-block vertical arrival
                // tolerance otherwise advances to the next step while still below it.
                if (Math.abs(entity.getX() - point.x) < nodeReachProximity
                        && Math.abs(entity.getZ() - point.z) < nodeReachProximity
                        && Math.abs(entity.getY() - point.y) < .25) currentPath.next();
                checkTimeouts(getPos());
                return;
            }
            super.continueFollowingPath();
        }

        @Override
        public void tick() {
            super.tick();
            if (currentPath == null || currentPath.isFinished()) return;
            Vec3d point = currentPoint(currentPath.getCurrentNodePos());
            if (point == null) {
                stop();
                return;
            }
            // A 0.8-wide beaver needs a slight sideways offset from a framed cell's
            // centre to use the full width of a 2x1 or larger continuous aperture.
            entity.getMoveControl().moveTo(point.x, point.y, point.z, speed);
        }

        @Override
        protected double adjustTargetY(Vec3d point) {
            Vec3d usable = currentPoint(BlockPos.ofFloored(point));
            return usable == null ? point.y : usable.y;
        }

        @Override
        protected PathNodeNavigator createPathNodeNavigator(int range) {
            nodeMaker = new BeaverPathNodeMaker();
            nodeMaker.setCanEnterOpenDoors(true);
            return new PathNodeNavigator(nodeMaker, range);
        }

        private static @Nullable Vec3d pointAt(CollisionView view, MobEntity animal, BlockPos pos) {
            return pointAt(view, animal, pos, null);
        }

        private static @Nullable Vec3d pointAt(
                CollisionView view, MobEntity animal, BlockPos pos, @Nullable Map<Vec3d, Boolean> samples) {
            if (view instanceof World world && (!world.isInBuildLimit(pos) || !world.isChunkLoaded(pos))) return null;
            BlockState state = view.getBlockState(pos);
            boolean water = state.getFluidState().isIn(FluidTags.WATER);
            double y = BeaverLodgeBlock.hasNestFloor(state)
                    ? pos.getY() + 1 / 16.0 + .01
                    : water
                            ? pos.getY() + .01
                            : view.getBlockState(pos.down())
                                            .getCollisionShape(view, pos.down())
                                            .isEmpty()
                                    ? pos.getY()
                                    : LandPathNodeMaker.getFeetY(view, pos) + .01;
            Vec3d center = new Vec3d(pos.getX() + .5, y, pos.getZ() + .5);
            if (clearAt(view, animal, center, samples)) return center;
            // Ordinary occupied water cells are not swim routes. Only an actual
            // aperture (or old low dam sill) can offer a bounded in-cell adjustment.
            if (!water
                    || !state.isOf(BeaverStructures.DAM_OPENING)
                            && !(state.isOf(BeaverStructures.DAM) && !state.get(BeaverDamBlock.SOLID))) return null;
            for (double rise : new double[] {.135, .20, .26})
                for (double dx : new double[] {0, -.125, .125})
                    for (double dz : new double[] {0, -.125, .125}) {
                        Vec3d point = new Vec3d(pos.getX() + .5 + dx, pos.getY() + rise, pos.getZ() + .5 + dz);
                        if (clearAt(view, animal, point, samples)) return point;
                    }
            return null;
        }

        private static boolean clearAt(
                CollisionView view, MobEntity animal, Vec3d feet, @Nullable Map<Vec3d, Boolean> samples) {
            if (samples != null) {
                Boolean cached = samples.get(feet);
                if (cached != null) {
                    if (animal.getWorld() instanceof ServerWorld serverWorld)
                        AiDiagnostics.increment(serverWorld, "beaver.nav.collision_cache.hit");
                    return cached;
                }
            }
            Box body = animal.getBoundingBox()
                    .offset(feet.subtract(animal.getPos()))
                    .contract(.001);
            // Collision iterators must never turn an absent neighbour into a chunk request.
            boolean loaded = !(view instanceof World world)
                    || world.isRegionLoaded(
                            MathHelper.floor(body.minX) - 1,
                            MathHelper.floor(body.minY) - 1,
                            MathHelper.floor(body.minZ) - 1,
                            MathHelper.floor(body.maxX) + 1,
                            MathHelper.floor(body.maxY) + 1,
                            MathHelper.floor(body.maxZ) + 1);
            boolean clear = loaded && view.isBlockSpaceEmpty(animal, body);
            if (animal.getWorld() instanceof ServerWorld serverWorld)
                AiDiagnostics.increment(serverWorld, "beaver.nav.collision.probes");
            if (samples != null && samples.size() < 4096) samples.put(feet, clear);
            return clear;
        }

        private static boolean transitionClear(
                CollisionView view, MobEntity animal, Vec3d from, Vec3d to, Map<Vec3d, Boolean> samples) {
            // Step up before moving across a bank; step down after moving across it.
            // Checking both legs prevents entering a framed hole through its side or roof.
            double high = Math.max(from.y, to.y);
            if (to.y > from.y + .02)
                for (int i = 1; i <= 3; i++)
                    if (!clearAt(
                            view, animal, new Vec3d(from.x, MathHelper.lerp(i / 3.0, from.y, high), from.z), samples))
                        return false;
            for (int i = 1; i <= 3; i++)
                if (!clearAt(
                        view,
                        animal,
                        new Vec3d(MathHelper.lerp(i / 3.0, from.x, to.x), high, MathHelper.lerp(i / 3.0, from.z, to.z)),
                        samples)) return false;
            if (from.y > to.y + .02)
                for (int i = 1; i <= 3; i++)
                    if (!clearAt(view, animal, new Vec3d(to.x, MathHelper.lerp(i / 3.0, high, to.y), to.z), samples))
                        return false;
            return true;
        }

        private static final class BeaverPathNodeMaker extends AmphibiousPathNodeMaker {
            private final Map<Long, Vec3d> clearPoints = new java.util.HashMap<>();
            private final Set<Long> blockedPoints = new java.util.HashSet<>();
            // Valid only during this synchronous search, so no world-change listener
            // or entity-position cache can outlive the collision context it describes.
            private final Map<Vec3d, Boolean> collisionSamples = new java.util.HashMap<>();

            BeaverPathNodeMaker() {
                super(false);
            }

            @Override
            public void clear() {
                clearPoints.clear();
                blockedPoints.clear();
                collisionSamples.clear();
                super.clear();
            }

            private static boolean engineeringFloor(BlockState state) {
                return state.isOf(BeaverStructures.ACCESS_RAMP)
                        || state.isOf(BeaverStructures.REINFORCED_MUD)
                        || state.isOf(BeaverStructures.DAM) && state.get(BeaverDamBlock.SOLID);
            }

            @Override
            public PathNodeType getDefaultNodeType(PathContext context, int x, int y, int z) {
                var view = context.getWorld();
                BlockPos pos = new BlockPos(x, y, z);
                if (BeaverLodgeBlock.hasNestFloor(view.getBlockState(pos)))
                    return pointAt(view, entity, pos, collisionSamples) != null
                            ? PathNodeType.WALKABLE
                            : PathNodeType.BLOCKED;
                // Partial collision does not mean an animal fits inside the block.
                // Classify the actual solid cell, then let vanilla create the step
                // node ABOVE its top. Shifting an in-block waypoint up afterwards
                // leaves the next step's Y/cost inconsistent and creates false routes.
                if (engineeringFloor(view.getBlockState(pos))) return PathNodeType.BLOCKED;
                PathNodeType type = super.getDefaultNodeType(context, x, y, z);
                return type == PathNodeType.OPEN && engineeringFloor(view.getBlockState(pos.down()))
                        ? PathNodeType.WALKABLE
                        : type;
            }

            private @Nullable Vec3d point(PathNode node) {
                BlockPos pos = new BlockPos(node.x, node.y, node.z);
                long key = pos.asLong();
                if (blockedPoints.contains(key)) return null;
                Vec3d cached = clearPoints.get(key);
                if (cached != null) return cached;
                Vec3d found = pointAt(context.getWorld(), entity, pos, collisionSamples);
                if (found == null) {
                    if (blockedPoints.size() < 4096) blockedPoints.add(key);
                } else if (clearPoints.size() < 4096) clearPoints.put(key, found);
                return found;
            }

            @Override
            public PathNode getStart() {
                if (!entity.isTouchingWater()) return super.getStart();
                BlockPos feet = BlockPos.ofFloored(
                        entity.getBoundingBox().minX, entity.getBoundingBox().minY, entity.getBoundingBox().minZ);
                // A partly wet animal can already be standing on a 7/8 mud top.
                // Keep underwater starts at their feet, but do not start inside that bank.
                if (pointAt(context.getWorld(), entity, feet, collisionSamples) == null) {
                    Vec3d above = pointAt(context.getWorld(), entity, feet.up(), collisionSamples);
                    if (above != null && Math.abs(above.y - entity.getY()) < .55) feet = feet.up();
                }
                return getStart(feet);
            }

            @Override
            public int getSuccessors(PathNode[] successors, PathNode node) {
                int count = super.getSuccessors(successors, node), accepted = 0;
                Vec3d start = point(node);
                if (start == null) start = entity.getPos();
                var view = context.getWorld();
                BlockState fromState = view.getBlockState(new BlockPos(node.x, node.y, node.z));
                boolean fromFrame = fromState.isOf(BeaverStructures.DAM_OPENING);
                for (int i = 0; i < count; i++) {
                    PathNode next = successors[i];
                    Vec3d end = point(next);
                    if (end == null) continue;
                    BlockState toState = view.getBlockState(new BlockPos(next.x, next.y, next.z));
                    boolean swimmingRise = fromState.getFluidState().isIn(FluidTags.WATER)
                            && toState.getFluidState().isIn(FluidTags.WATER)
                            && !toState.isOf(BeaverStructures.ACCESS_RAMP);
                    // Match vanilla's minimum 1.125 step allowance (needed to leave
                    // mud's 7/8 top), while rejecting a two-high exposed ramp side.
                    if (!swimmingRise && end.y - start.y > Math.max(1.125, entity.getStepHeight()) + .025) continue;
                    boolean diagonal = next.x != node.x && next.z != node.z;
                    boolean toFrame = toState.isOf(BeaverStructures.DAM_OPENING);
                    if ((diagonal || fromFrame || toFrame || Math.abs(end.y - start.y) > .4)
                            && !transitionClear(view, entity, start, end, collisionSamples)) continue;
                    successors[accepted++] = next;
                }
                return accepted;
            }
        }
    }
}
