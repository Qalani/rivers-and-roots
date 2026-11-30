package dev.riversandroots.beaver;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.performance.AiDiagnostics;
import dev.riversandroots.performance.AiWorldRevision;
import dev.riversandroots.sound.SoundCadence;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.ai.pathing.LandPathNodeMaker;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.particle.ItemStackParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;
import org.jetbrains.annotations.Nullable;

/**
 * Dropped food, a dry dinner spot and a full-belly nap. The item is split only
 * after physical arrival; no inventory/timber is credited by this behaviour.
 * Searches and routes are bounded, and an abandoned mouthful is dropped intact.
 */
public final class BeaverMeals {
    public static final TagKey<Item> FOOD = TagKey.of(RegistryKeys.ITEM, RiversAndRoots.id("beaver_food"));
    private static final int SEARCH_RADIUS = 16, ROUTE_TIMEOUT = 900, STALL_TIMEOUT = 180;
    private final BeaverEntity beaver;
    private @Nullable UUID target;
    private @Nullable BlockPos dinnerSpot;
    private final Set<BlockPos> failedDinnerSpots = new HashSet<>();
    private int searchDelay, planned, eaten, eatingTicks, eatingDuration = 120, sleepTicks, snoreDelay;
    /** Read-only audio look-ahead; neither the nap nor the existing snore deadline changes. */
    boolean snoreDueWithin(int ticks) {
        return sleepTicks > 0 && snoreDelay <= ticks;
    }

    private int routeTicks, stillTicks, heldTicks, recoveryAttempts;
    private boolean returnInvalidPayload, shorelineSearchPending;
    private @Nullable DinnerSearch pendingDinnerSearch;

    private record DinnerSearch(
            ServerWorld world,
            BlockPos center,
            BlockPos origin,
            int radius,
            boolean shoreline,
            long revision,
            int expiresAt,
            float width,
            float height,
            Set<BlockPos> goals) {}

    private Vec3d lastProgress = Vec3d.ZERO;
    private @Nullable java.util.Random mealRandom;
    private @Nullable UUID randomOwner;
    /** Food searches must not consume the construction/navigation random stream. */
    private java.util.Random random() {
        UUID id = beaver.getUuid();
        if (mealRandom == null || !id.equals(randomOwner)) {
            randomOwner = id;
            mealRandom = new java.util.Random(id.getMostSignificantBits()
                    ^ Long.rotateLeft(id.getLeastSignificantBits(), 17)
                    ^ beaver.getWorld().getTime());
        }
        return mealRandom;
    }

    BeaverMeals(BeaverEntity beaver) {
        this.beaver = beaver;
    }

    public int sleepTicks() {
        return sleepTicks;
    }

    public int itemsEaten() {
        return eaten;
    }

    public static boolean isFood(ItemStack stack) {
        if (stack.isEmpty() || !stack.isIn(FOOD) || stack.contains(DataComponentTypes.BLOCK_ENTITY_DATA)) return false;
        var contents = stack.get(DataComponentTypes.CONTAINER);
        return contents == null || contents.streamNonEmpty().findAny().isEmpty();
    }
    /** One independently drawn decision per sitting; a merged stack still contains real items. */
    public static int mealSize(int available, float roll) {
        return available >= 4 && roll < .25f ? 4 : available > 0 ? 1 : 0;
    }
    /** Three portions mean 3–4 minutes, four portions 4–5 minutes (20 game ticks/second). */
    public static int napLength(int eaten, int randomExtra) {
        return eaten < 3 ? 0 : Math.min(6000, 3600 + Math.min(1, eaten - 3) * 1200 + Math.clamp(randomExtra, 0, 1200));
    }

    /** Defer save repairs until the entity has its actual loaded world position. */
    void reconcile() {
        if (returnInvalidPayload) {
            returnInvalidPayload = false;
            abandonFood();
        }
    }

    boolean tick(ServerWorld world, @Nullable BlockPos lodge) {
        if (sleepTicks > 0) {
            // Flooding or a removed floor wakes the animal immediately. Breathing,
            // injury and startled-player checks happen before this method as well.
            if (beaver.isTouchingWater() || !beaver.isOnGround()) {
                interrupt();
                beaver.mealActivity(BeaverEntity.IDLE);
                return false;
            }
            beaver.stopMealRoute();
            beaver.setVelocity(0, beaver.getVelocity().y, 0);
            beaver.mealActivity(BeaverEntity.SLEEPING);
            sleepTicks--;
            if (--snoreDelay <= 0) {
                beaver.playMealSnore();
                snoreDelay = 110
                        + (int) Math.floorMod(
                                SoundCadence.sampleSeed(beaver.getUuid(), world.getTime(), 0x534E4F52), 110);
            }
            if (sleepTicks == 0) {
                clearSitting();
                searchDelay = 600 + random().nextInt(601);
                beaver.mealActivity(BeaverEntity.IDLE);
            }
            return true;
        }
        if (!beaver.mealFood().isEmpty()) return bringAndEat(world, lodge);
        if (target != null && !world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)) {
            target = null;
            finishSitting();
            return sleepTicks > 0;
        }
        if (target != null) {
            ItemEntity food = world.getEntity(target) instanceof ItemEntity item ? item : null;
            if (!usable(food) || beaver.squaredDistanceTo(food) > SEARCH_RADIUS * SEARCH_RADIUS * 2) {
                target = null;
                beaver.stopMealRoute();
            } else {
                boolean close = beaver.getBoundingBox().expand(.35, .35, .35).intersects(food.getBoundingBox());
                if (close && beaver.getVisibilityCache().canSee(food)) {
                    // Copy before mutation: the remaining ItemEntity gets a fresh
                    // tracked stack, and the mouth owns exactly one full component set.
                    ItemStack remainder = food.getStack().copy();
                    ItemStack one = remainder.split(1);
                    if (remainder.isEmpty()) food.discard();
                    else food.setStack(remainder);
                    beaver.mealFood(one);
                    target = null;
                    eatingTicks = 0;
                    heldTicks = 0;
                    eatingDuration = 100 + random().nextInt(61);
                    dinnerSpot = null;
                    shorelineSearchPending = false;
                    resetRoute();
                    beaver.stopMealRoute();
                    beaver.mealActivity(BeaverEntity.CARRYING_FOOD);
                    return true;
                }
                if (routeStalled()) {
                    target = null;
                    beaver.stopMealRoute();
                    finishSitting();
                    return sleepTicks > 0;
                }
                beaver.mealNavigate(food.getBlockPos(), .9);
                beaver.mealActivity(BeaverEntity.FORAGING);
                return true;
            }
        }
        if (!world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)) {
            if (planned > 0) finishSitting();
            return sleepTicks > 0;
        }
        if (searchDelay > 0) {
            searchDelay--;
            return false;
        }
        List<ItemEntity> nearby = world.getEntitiesByClass(
                ItemEntity.class, beaver.getBoundingBox().expand(SEARCH_RADIUS, 5, SEARCH_RADIUS), BeaverMeals::usable);
        nearby.sort(Comparator.comparingDouble(beaver::squaredDistanceTo));
        int available = nearby.stream()
                .mapToInt(e -> Math.min(4, e.getStack().getCount()))
                .sum();
        if (planned == 0 && available > 0) {
            planned = mealSize(available, random().nextFloat());
            eaten = 0;
            failedDinnerSpots.clear();
            recoveryAttempts = 0;
        }
        var targets = new LinkedHashMap<BlockPos, ItemEntity>();
        ItemEntity chosen = null;
        Path path = null;
        for (ItemEntity item : nearby.stream().limit(8).toList()) {
            if (!world.isChunkLoaded(item.getBlockPos())) continue;
            if (beaver.squaredDistanceTo(item) < 2.25
                    && beaver.getVisibilityCache().canSee(item)) {
                chosen = item;
                break;
            }
            targets.putIfAbsent(item.getBlockPos(), item);
        }
        if (chosen == null && !targets.isEmpty()) {
            path = beaver.getNavigation().findPathTo(targets.keySet(), 0);
            if (beaver.pathSearchDeferred()) {
                searchDelay = 2;
                return false;
            }
            if (path != null && path.reachesTarget()) chosen = targets.get(path.getTarget());
        }
        if (chosen != null) {
            target = chosen.getUuid();
            resetRoute();
            beaver.stopMealRoute();
            if (path != null) beaver.mealStartRoute(chosen.getBlockPos(), path, .9);
            beaver.mealActivity(BeaverEntity.FORAGING);
            return true;
        }
        if (planned > 0) finishSitting();
        else searchDelay = 60 + random().nextInt(81);
        return sleepTicks > 0;
    }

    private boolean bringAndEat(ServerWorld world, @Nullable BlockPos lodge) {
        heldTicks++;
        if (dinnerSpot != null && dryFeet(world, dinnerSpot) == null) {
            failedDinnerSpots.add(dinnerSpot);
            dinnerSpot = null;
            shorelineSearchPending = false;
            eatingTicks = 0;
            beaver.stopMealRoute();
        }
        if (dinnerSpot == null) {
            if (heldTicks == 1 || heldTicks % 40 == 0) {
                dinnerSpot = findDinnerSpot(world, lodge);
                if (beaver.pathSearchDeferred()) {
                    // Scheduler contention is not an unavailable dining bank. Keep
                    // the held item and its original sitting plan, then retry soon.
                    heldTicks--;
                    beaver.mealActivity(BeaverEntity.CARRYING_FOOD);
                    return true;
                }
                resetRoute();
            }
            if (dinnerSpot == null) {
                beaver.mealActivity(BeaverEntity.CARRYING_FOOD);
                if (heldTicks >= 400) abandonFood();
                return true;
            }
        }
        Vec3d feet = dryFeet(world, dinnerSpot);
        if (feet == null) {
            dinnerSpot = null;
            shorelineSearchPending = false;
            return true;
        }
        Vec3d delta = feet.subtract(beaver.getPos());
        boolean arrived = delta.horizontalLengthSquared() < .55 * .55
                && Math.abs(delta.y) < .35
                && beaver.isOnGround()
                && !beaver.isTouchingWater();
        if (!arrived) {
            eatingTicks = 0;
            if (routeStalled()) {
                failedDinnerSpots.add(dinnerSpot);
                dinnerSpot = null;
                shorelineSearchPending = false;
                beaver.stopMealRoute();
                if (++recoveryAttempts >= 3 || heldTicks > 1800) abandonFood();
                return true;
            }
            beaver.mealNavigate(dinnerSpot, .82);
            beaver.mealActivity(BeaverEntity.CARRYING_FOOD);
            return true;
        }
        beaver.stopMealRoute();
        beaver.setVelocity(0, beaver.getVelocity().y, 0);
        beaver.mealActivity(BeaverEntity.EATING);
        eatingTicks++;
        // The muzzle is lifted with the upright body. Crumbs use the real food's
        // appearance instead of generic wood dust for every item.
        if (eatingTicks % 6 == 0) {
            Vec3d ahead = Vec3d.fromPolar(0, beaver.bodyYaw).multiply(.28);
            world.spawnParticles(
                    new ItemStackParticleEffect(
                            ParticleTypes.ITEM, beaver.mealFood().copy()),
                    beaver.getX() + ahead.x,
                    beaver.getY() + .65,
                    beaver.getZ() + ahead.z,
                    3,
                    .09,
                    .07,
                    .09,
                    .025);
        }
        // The animation cursor owns chewing sounds, including the first upright bite.
        if (eatingTicks >= eatingDuration) {
            beaver.mealFood(ItemStack.EMPTY);
            eatingTicks = 0;
            heldTicks = 0;
            eaten++;
            beaver.heal(.5f);
            if (eaten >= planned) finishSitting();
            else {
                target = null;
                searchDelay = 0;
                resetRoute();
                beaver.mealActivity(BeaverEntity.IDLE);
            }
        }
        return true;
    }

    private static boolean usable(@Nullable ItemEntity item) {
        return item != null
                && item.isAlive()
                && !item.cannotPickup()
                && isFood(item.getStack())
                && (item.isOnGround() || item.isTouchingWater());
    }

    private void resetRoute() {
        routeTicks = 0;
        stillTicks = 0;
        lastProgress = beaver.getPos();
        pendingDinnerSearch = null;
    }

    private boolean routeStalled() {
        // Waiting for another animal's A* slot is not a failed food route.
        if (beaver.pathSearchDeferred()) return false;
        routeTicks++;
        if (beaver.getPos().subtract(lastProgress).horizontalLengthSquared() > .12) {
            lastProgress = beaver.getPos();
            stillTicks = 0;
        } else stillTicks++;
        return routeTicks > ROUTE_TIMEOUT || stillTicks > STALL_TIMEOUT;
    }

    private void finishSitting() {
        target = null;
        beaver.stopMealRoute();
        if (eaten >= 3 && beaver.isOnGround() && !beaver.isTouchingWater()) {
            sleepTicks = napLength(eaten, random().nextInt(1201));
            snoreDelay = 40;
            beaver.mealActivity(BeaverEntity.SLEEPING);
            planned = 0;
        } else {
            clearSitting();
            searchDelay = 600 + random().nextInt(601);
            beaver.mealActivity(BeaverEntity.IDLE);
        }
    }
    /** Danger cancels a nap/session but keeps the one uneaten mouthful for later. */
    void interrupt() {
        if (sleepTicks > 0 || planned > 0 || target != null || eatingTicks > 0) {
            sleepTicks = 0;
            target = null;
            planned = beaver.mealFood().isEmpty() ? 0 : 1;
            eaten = 0;
            eatingTicks = 0;
            dinnerSpot = null;
            shorelineSearchPending = false;
            heldTicks = 0;
            searchDelay = 200;
            failedDinnerSpots.clear();
            resetRoute();
        }
    }

    private void clearSitting() {
        planned = 0;
        eaten = 0;
        eatingTicks = 0;
        target = null;
        dinnerSpot = null;
        shorelineSearchPending = false;
        heldTicks = 0;
        sleepTicks = 0;
        recoveryAttempts = 0;
        failedDinnerSpots.clear();
        resetRoute();
    }

    private void abandonFood() {
        if (!beaver.mealFood().isEmpty()) beaver.dropStack(beaver.mealFood().copy());
        beaver.mealFood(ItemStack.EMPTY);
        beaver.stopMealRoute();
        clearSitting();
        searchDelay = 1200;
        beaver.mealActivity(BeaverEntity.IDLE);
    }

    private @Nullable BlockPos findDinnerSpot(ServerWorld world, @Nullable BlockPos lodge) {
        beaver.clearPathDeferral();
        // Retain the next stage across budget deferrals. At a quota of one path
        // per tick, repeating the failed lodge route would starve the shoreline.
        if (!shorelineSearchPending) {
            BlockPos spot = lodge == null ? null : findDryRoute(world, lodge, 6, false);
            if (beaver.pathSearchDeferred()) return null;
            if (spot != null) return spot;
            shorelineSearchPending = true;
        }
        BlockPos spot = findDryRoute(world, beaver.getBlockPos(), 10, true);
        if (!beaver.pathSearchDeferred()) shorelineSearchPending = false;
        return spot;
    }

    private @Nullable BlockPos findDryRoute(ServerWorld world, BlockPos center, int radius, boolean shoreline) {
        BlockPos origin = beaver.getBlockPos();
        long revision = AiWorldRevision.areaRevision(world, center, origin, radius + 3);
        DinnerSearch search = pendingDinnerSearch;
        if (search == null
                || search.world() != world
                || !search.center().equals(center)
                || !search.origin().equals(origin)
                || search.radius() != radius
                || search.shoreline() != shoreline
                || search.revision() != revision
                || beaver.age > search.expiresAt()
                || search.width() != beaver.getWidth()
                || search.height() != beaver.getHeight()) {
            AiDiagnostics.increment(world, "beaver.nav.dinner.scan");
            List<BlockPos> candidates = new ArrayList<>();
            for (int dx = -radius; dx <= radius; dx++)
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dz * dz > radius * radius) continue;
                    BlockPos column = center.add(dx, 0, dz);
                    if (!world.isChunkLoaded(column)) continue;
                    for (int dy = -3; dy <= 3; dy++) {
                        BlockPos pos = column.up(dy);
                        if (failedDinnerSpots.contains(pos)
                                || dryFeet(world, pos) == null
                                || shoreline && !nearWater(world, pos)) continue;
                        candidates.add(pos);
                    }
                }
            // Close-to-home spots win, while unreachable nearest banks don't block
            // a slightly further reachable landing on the same river margin.
            candidates.sort(Comparator.comparingDouble(
                    p -> p.getSquaredDistance(center) * .35 + beaver.squaredDistanceTo(Vec3d.ofCenter(p))));
            var goals = new LinkedHashSet<BlockPos>();
            for (BlockPos pos : candidates.stream().limit(24).toList()) {
                Vec3d point = dryFeet(world, pos);
                if (point != null && point.squaredDistanceTo(beaver.getPos()) < .5) {
                    pendingDinnerSearch = null;
                    return pos;
                }
                goals.add(pos);
            }
            search = new DinnerSearch(
                    world,
                    center.toImmutable(),
                    origin.toImmutable(),
                    radius,
                    shoreline,
                    revision,
                    beaver.age + 80,
                    beaver.getWidth(),
                    beaver.getHeight(),
                    goals);
            pendingDinnerSearch = search;
        } else AiDiagnostics.increment(world, "beaver.nav.dinner.resumed");
        Set<BlockPos> goals = search.goals();
        if (!goals.isEmpty()) {
            Path path = beaver.getNavigation().findPathTo(goals, 0);
            if (beaver.pathSearchDeferred()) return null;
            pendingDinnerSearch = null;
            if (path != null
                    && path.reachesTarget()
                    && goals.contains(path.getTarget())
                    && dryFeet(world, path.getTarget()) != null) {
                BlockPos target = path.getTarget().toImmutable();
                beaver.mealStartRoute(target, path, .8);
                return target;
            }
        } else pendingDinnerSearch = null;
        return null;
    }

    private @Nullable Vec3d dryFeet(ServerWorld world, BlockPos pos) {
        if (!world.isInBuildLimit(pos.up())
                || !world.isChunkLoaded(pos)
                || !world.getFluidState(pos).isEmpty()
                || !world.getFluidState(pos.up()).isEmpty()) return null;
        var ground = world.getBlockState(pos.down());
        if (ground.getCollisionShape(world, pos.down()).isEmpty()
                || ground.isOf(Blocks.MAGMA_BLOCK)
                || ground.isOf(Blocks.CAMPFIRE)
                || ground.isOf(Blocks.SOUL_CAMPFIRE)
                || ground.isOf(Blocks.CACTUS)) return null;
        Vec3d feet = new Vec3d(pos.getX() + .5, LandPathNodeMaker.getFeetY(world, pos) + .01, pos.getZ() + .5);
        Box sitting = new Box(feet.x - .42, feet.y, feet.z - .42, feet.x + .42, feet.y + 1.1, feet.z + .42);
        return world.isSpaceEmpty(beaver, sitting) ? feet : null;
    }

    private static boolean nearWater(ServerWorld world, BlockPos pos) {
        for (Direction d : Direction.Type.HORIZONTAL)
            for (int distance = 1; distance <= 3; distance++) {
                BlockPos beside = pos.offset(d, distance);
                if (!world.isChunkLoaded(beside)) continue;
                for (int dy = -2; dy <= 0; dy++)
                    if (world.getFluidState(beside.up(dy)).isIn(FluidTags.WATER)) return true;
            }
        return false;
    }

    void write(NbtCompound nbt) {
        if (!beaver.mealFood().isEmpty()) nbt.put("MealFood", beaver.mealFood().encode(beaver.getRegistryManager()));
        nbt.putInt("MealPlanned", planned);
        nbt.putInt("MealEaten", eaten);
        nbt.putInt("MealEatingTicks", eatingTicks);
        nbt.putInt("MealEatingDuration", eatingDuration);
        nbt.putInt("MealSleepTicks", sleepTicks);
        nbt.putInt("MealSearchDelay", searchDelay);
        if (dinnerSpot != null) nbt.putLong("MealDinnerSpot", dinnerSpot.asLong());
    }

    void read(NbtCompound nbt) {
        clearSitting();
        returnInvalidPayload = false;
        ItemStack food = nbt.contains("MealFood", NbtElement.COMPOUND_TYPE)
                ? ItemStack.fromNbt(beaver.getRegistryManager(), nbt.getCompound("MealFood"))
                        .orElse(ItemStack.EMPTY)
                : ItemStack.EMPTY;
        // New saves always hold one. Keep an unexpected old/modded stack intact
        // instead of silently deleting its surplus; it is returned on next tick.
        beaver.mealFood(food);
        planned = Math.clamp(nbt.getInt("MealPlanned"), 0, 4);
        eaten = Math.clamp(nbt.getInt("MealEaten"), 0, 4);
        eatingDuration = Math.clamp(nbt.getInt("MealEatingDuration"), 100, 160);
        eatingTicks = Math.clamp(nbt.getInt("MealEatingTicks"), 0, eatingDuration - 1);
        sleepTicks = Math.clamp(nbt.getInt("MealSleepTicks"), 0, 6000);
        searchDelay = Math.clamp(nbt.getInt("MealSearchDelay"), 0, 2400);
        dinnerSpot = nbt.contains("MealDinnerSpot", NbtElement.LONG_TYPE)
                ? BlockPos.fromLong(nbt.getLong("MealDinnerSpot"))
                : null;
        if (!food.isEmpty()) {
            sleepTicks = 0;
            if (planned <= eaten) planned = Math.min(4, eaten + 1);
            beaver.mealActivity(BeaverEntity.CARRYING_FOOD);
        } else if (sleepTicks > 0) beaver.mealActivity(BeaverEntity.SLEEPING);
        else if (planned > 0) searchDelay = 0;
        if (beaver.haulingTimber() && !food.isEmpty() || food.getCount() > 1) {
            // Preserve malformed/conflicting save payloads without allowing two
            // mouths or eating an entire stack for the price of one portion.
            returnInvalidPayload = true;
            sleepTicks = 0;
        }
        if (beaver.haulingTimber()) {
            sleepTicks = 0;
            beaver.mealActivity(beaver.draggingTimber() ? BeaverEntity.DRAGGING : BeaverEntity.HAULING);
        }
        snoreDelay = 60;
        resetRoute();
    }
}
