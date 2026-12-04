package dev.riversandroots.entity;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.sound.RiverSounds;
import dev.riversandroots.sound.SoundCadence;
import java.util.Comparator;
import java.util.UUID;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityData;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.ai.goal.LookAroundGoal;
import net.minecraft.entity.ai.goal.LookAtEntityGoal;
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
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.particle.ItemStackParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LocalDifficulty;
import net.minecraft.world.ServerWorldAccess;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

/**
 * A white-tailed eagle that keeps to one stretch of river: it sits high on a perch, soars on flat wings in wide
 * circles, and when the herons there outnumber what the river holds it takes one of the surplus birds, strikes it dead
 * and feeds on the bank. It takes nothing else, never a heron the river has room for, and leaves players and pets
 * alone; hurt, it flies off. One eagle keeps each {@link #SPACING} blocks of river.
 */
public final class WhiteTailedEagleEntity extends PathAwareEntity {
    public enum Mode {
        PERCHED,
        SOARING,
        HUNTING,
        DIVING,
        LANDING,
        FEEDING,
        FLEEING;

        public boolean airborne() {
            return this != PERCHED && this != FEEDING;
        }
    }

    /** Blocks between resident eagles: no second eagle settles this close to another. */
    public static final int SPACING = 96;
    /** How far from its perch or wheeling eagle a surplus heron is noticed. */
    public static final int HUNT_RANGE = 48;
    /** How far the eagle wanders from the river it keeps. */
    static final int HOME_RANGE = 48;
    /** Ticks after a kill before it hunts again: at most a heron every couple of minutes. */
    static final int KILL_REST = 2400;

    private static final TrackedData<Byte> MODE =
            DataTracker.registerData(WhiteTailedEagleEntity.class, TrackedDataHandlerRegistry.BYTE);

    private @Nullable BlockPos home, perch, landing;
    private @Nullable UUID prey;
    private boolean feedAfterLanding;
    private int modeTicks, modeLength, rest, nextScan;
    private float circle;
    private boolean clockwise;
    private Vec3d fleeFrom = Vec3d.ZERO;

    // Client-side, eased each tick for the model.
    private float flight, lastFlight, dive, lastDive, feed, lastFeed, flap, lastFlap, phase, lastPhase, bank, lastBank;

    public WhiteTailedEagleEntity(EntityType<? extends WhiteTailedEagleEntity> type, World world) {
        super(type, world);
        experiencePoints = 0;
    }

    public static DefaultAttributeContainer.Builder createAttributes() {
        return MobEntity.createMobAttributes()
                .add(EntityAttributes.GENERIC_MAX_HEALTH, 24)
                .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, .25)
                .add(EntityAttributes.GENERIC_FLYING_SPEED, .6)
                .add(EntityAttributes.GENERIC_FOLLOW_RANGE, HUNT_RANGE)
                .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 6);
    }

    /** On the perch or feeding it watches what goes on; in the air it looks where it flies. */
    @Override
    protected void initGoals() {
        goalSelector.add(1, new LookAtEntityGoal(this, PlayerEntity.class, 16, .02F) {
            @Override
            public boolean canStart() {
                return !mode().airborne() && super.canStart();
            }

            @Override
            public boolean shouldContinue() {
                return !mode().airborne() && super.shouldContinue();
            }
        });
        goalSelector.add(2, new LookAroundGoal(this) {
            @Override
            public boolean canStart() {
                return !mode().airborne() && super.canStart();
            }

            @Override
            public boolean shouldContinue() {
                return !mode().airborne() && super.shouldContinue();
            }
        });
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        super.initDataTracker(builder);
        builder.add(MODE, (byte) Mode.PERCHED.ordinal());
    }

    public Mode mode() {
        byte value = dataTracker.get(MODE);
        return value >= 0 && value < Mode.values().length ? Mode.values()[value] : Mode.PERCHED;
    }

    private void setMode(Mode mode) {
        Mode previous = mode();
        dataTracker.set(MODE, (byte) mode.ordinal());
        modeTicks = 0;
        modeLength = switch (mode) {
            case PERCHED -> 600 + random.nextInt(900);
            case SOARING -> 900 + random.nextInt(900);
            case FEEDING -> 200 + random.nextInt(120);
            case FLEEING -> 80 + random.nextInt(40);
            default -> 0;
        };
        setNoGravity(mode.airborne());
        if (mode.airborne() && !previous.airborne()) {
            setVelocity(getVelocity().add(0, .45, 0));
            RiverSounds.playWildlife(this, RiverSounds.EAGLE_FLAP, .5F, .8F + random.nextFloat() * .1F);
        }
        if (!mode.airborne()) setVelocity(Vec3d.ZERO);
    }

    /** The river stretch this eagle keeps, or null before it has settled. */
    public @Nullable BlockPos home() {
        return home;
    }

    /** Settles the eagle on a stretch of river; used when it arrives and by tests. */
    public void settle(BlockPos river) {
        home = river.toImmutable();
        perch = null;
    }

    public boolean resting() {
        return rest > 0;
    }

    @Override
    public @Nullable EntityData initialize(
            ServerWorldAccess world, LocalDifficulty difficulty, SpawnReason reason, @Nullable EntityData data) {
        setPersistent();
        if (home == null) home = getBlockPos();
        if (!getWorld()
                        .getBlockState(getBlockPos().down())
                        .isSolidBlock(getWorld(), getBlockPos().down())
                && !isOnGround()) setMode(Mode.SOARING);
        return super.initialize(world, difficulty, reason, data);
    }

    /** Whether an eagle takes this heron: one of the surplus birds on a stretch over its limit. */
    public static boolean isPrey(HeronEntity heron) {
        return heron.isAlive()
                && !heron.isInvulnerable()
                && !heron.anchored()
                && (heron.isDeparting() || HeronPopulation.surplus(heron));
    }

    @Override
    protected void mobTick() {
        super.mobTick();
        if (!(getWorld() instanceof ServerWorld world)) return;
        if (home == null) home = getBlockPos();
        modeTicks++;
        if (rest > 0) rest--;
        switch (mode()) {
            case PERCHED -> perched(world);
            case SOARING -> soaring(world);
            case HUNTING -> hunting(world);
            case DIVING -> diving(world);
            case LANDING -> landing(world);
            case FEEDING -> feeding(world);
            case FLEEING -> fleeing();
        }
    }

    private void perched(ServerWorld world) {
        if (isTouchingWater() || (!isOnGround() && modeTicks > 20)) {
            setMode(Mode.SOARING);
            return;
        }
        if (huntIfPrey(world)) return;
        if (modeTicks >= modeLength) setMode(Mode.SOARING);
    }

    private void soaring(ServerWorld world) {
        // Wide, slow circles high over the river, never far from it.
        double radius = 14 + 6 * MathHelper.sin(modeTicks * .004F);
        circle += (clockwise ? -1 : 1) * (float) (.45 / radius);
        Vec3d centre = Vec3d.ofCenter(home);
        double x = centre.x + Math.cos(circle) * radius, z = centre.z + Math.sin(circle) * radius;
        Vec3d point = new Vec3d(x, altitude(world, BlockPos.ofFloored(x, centre.y, z)), z);
        fly(point, .42, .06, 6);
        if (huntIfPrey(world)) return;
        if (modeTicks >= modeLength) {
            if (perch == null || !perchable(world, perch)) perch = findPerch(world);
            if (perch != null) {
                landing = perch;
                feedAfterLanding = false;
                setMode(Mode.LANDING);
            } else modeLength += 600;
        }
    }

    private void hunting(ServerWorld world) {
        HeronEntity heron = target(world);
        if (heron == null || (modeTicks % 40 == 0 && !isPrey(heron)) || modeTicks > 400) {
            setMode(Mode.SOARING);
            return;
        }
        Vec3d above = heron.getPos().add(0, 7, 0);
        fly(above, .62, .1, 9);
        double dx = heron.getX() - getX(), dz = heron.getZ() - getZ();
        if (dx * dx + dz * dz < 30 || modeTicks > 240) {
            setMode(Mode.DIVING);
            RiverSounds.playWildlife(this, RiverSounds.EAGLE_CALL, .7F, getSoundPitch());
        }
    }

    private void diving(ServerWorld world) {
        HeronEntity heron = target(world);
        if (heron == null || !heron.isAlive() || modeTicks > 100) {
            setMode(Mode.SOARING);
            return;
        }
        Vec3d body = heron.getBoundingBox().getCenter();
        fly(body, 1.05, .28, 24);
        if (getBoundingBox().expand(.5).intersects(heron.getBoundingBox())
                || getBoundingBox().getCenter().squaredDistanceTo(body) < 2.25) strike(world, heron);
        else if (isOnGround() || isTouchingWater()) setMode(Mode.SOARING);
    }

    /** Talons first: the heron dies on the spot, in a burst of feathers, and the eagle goes down to feed. */
    private void strike(ServerWorld world, HeronEntity heron) {
        Vec3d at = heron.getPos();
        if (!heron.damage(getDamageSources().mobAttack(this), Float.MAX_VALUE) || heron.isAlive()) heron.kill();
        if (heron.isAlive()) {
            setMode(Mode.SOARING);
            return;
        }
        world.spawnParticles(
                new ItemStackParticleEffect(ParticleTypes.ITEM, new ItemStack(Items.FEATHER)),
                at.x,
                at.y + .6,
                at.z,
                24,
                .4,
                .3,
                .4,
                .12);
        world.spawnEntity(
                new ItemEntity(world, at.x, at.y + .4, at.z, new ItemStack(Items.FEATHER, 1 + random.nextInt(2))));
        RiverSounds.playWildlife(this, RiverSounds.EAGLE_STRIKE, .8F, .9F + random.nextFloat() * .2F);
        prey = null;
        rest = KILL_REST + random.nextInt(1200);
        landing = findGround(world, BlockPos.ofFloored(at));
        feedAfterLanding = true;
        if (landing == null) {
            // Nowhere dry to land by the kill: carry it to the perch.
            if (perch == null || !perchable(world, perch)) perch = findPerch(world);
            landing = perch;
        }
        setMode(landing == null ? Mode.SOARING : Mode.LANDING);
    }

    private void landing(ServerWorld world) {
        if (landing == null || modeTicks > 400 || !standable(world, landing)) {
            perch = null;
            setMode(Mode.SOARING);
            return;
        }
        Vec3d spot = Vec3d.ofBottomCenter(landing);
        double dx = spot.x - getX(), dz = spot.z - getZ(), horizontal = Math.sqrt(dx * dx + dz * dz);
        // Come in from above, then settle straight down onto the spot.
        Vec3d aim = horizontal > 3 ? spot.add(0, Math.min(6, 1.5 + horizontal * .25), 0) : spot.add(0, .05, 0);
        fly(aim, Math.min(.5, .08 + horizontal * .08 + Math.abs(spot.y - getY()) * .05), .16, 14);
        if (horizontal < .45 && Math.abs(spot.y - getY()) < .5) {
            refreshPositionAndAngles(spot.x, spot.y, spot.z, getYaw(), 0);
            setMode(feedAfterLanding ? Mode.FEEDING : Mode.PERCHED);
        }
    }

    private void feeding(ServerWorld world) {
        if (modeTicks % 30 == 12) {
            Vec3d beak =
                    getPos().add(getRotationVector(0, getYaw()).multiply(.45)).add(0, .3, 0);
            world.spawnParticles(
                    new ItemStackParticleEffect(ParticleTypes.ITEM, new ItemStack(Items.FEATHER)),
                    beak.x,
                    beak.y,
                    beak.z,
                    2,
                    .1,
                    .05,
                    .1,
                    .05);
            RiverSounds.playWildlife(this, RiverSounds.EAGLE_FEED, .4F, getSoundPitch());
        }
        if (isTouchingWater() || modeTicks >= modeLength) setMode(Mode.SOARING);
    }

    private void fleeing() {
        Vec3d away = getPos().subtract(fleeFrom).multiply(1, 0, 1);
        if (away.lengthSquared() < 1e-4) away = getRotationVector(0, getYaw());
        fly(getPos().add(away.normalize().multiply(8)).add(0, 4, 0), .7, .15, 14);
        if (modeTicks >= modeLength) setMode(Mode.SOARING);
    }

    private boolean huntIfPrey(ServerWorld world) {
        if (rest > 0 || age < nextScan) return false;
        nextScan = age + 20;
        BlockPos centre = home == null ? getBlockPos() : home;
        Box area = new Box(centre).expand(HUNT_RANGE, 32, HUNT_RANGE);
        HeronEntity heron = world.getEntitiesByClass(HeronEntity.class, area, WhiteTailedEagleEntity::isPrey).stream()
                .min(Comparator.comparingDouble(this::squaredDistanceTo))
                .orElse(null);
        if (heron == null) return false;
        prey = heron.getUuid();
        setMode(Mode.HUNTING);
        return true;
    }

    private @Nullable HeronEntity target(ServerWorld world) {
        if (prey == null) return null;
        Entity entity = world.getEntity(prey);
        return entity instanceof HeronEntity heron && heron.isAlive() && squaredDistanceTo(heron) < 96 * 96
                ? heron
                : null;
    }

    /** Steers toward {@code point}: velocity eases to the wanted one, and the bird turns to face where it goes. */
    private void fly(Vec3d point, double speed, double agility, float turn) {
        setNoGravity(true);
        Vec3d offset = point.subtract(getPos());
        double distance = offset.length();
        Vec3d wanted = distance < 1e-4 ? Vec3d.ZERO : offset.multiply(speed / distance);
        if (distance < speed * 3) wanted = wanted.multiply(Math.max(.2, distance / (speed * 3)));
        Vec3d velocity = getVelocity().lerp(wanted, agility);
        if (horizontalCollision) velocity = velocity.multiply(.4, 1, .4).add(0, .12, 0);
        setVelocity(velocity);
        double horizontal = velocity.horizontalLength();
        if (horizontal > .02) {
            float yaw = (float) (MathHelper.atan2(velocity.z, velocity.x) * MathHelper.DEGREES_PER_RADIAN) - 90;
            setYaw(MathHelper.stepUnwrappedAngleTowards(getYaw(), yaw, turn));
        }
        setPitch((float) -(MathHelper.atan2(velocity.y, Math.max(horizontal, .05)) * MathHelper.DEGREES_PER_RADIAN));
        bodyYaw = getYaw();
        headYaw = getYaw();
    }

    @Override
    public void travel(Vec3d input) {
        if (mode().airborne()) {
            move(MovementType.SELF, getVelocity());
            return;
        }
        super.travel(input);
    }

    /** Soaring height over a point: well above both the river and whatever grows there, if it is loaded. */
    private double altitude(ServerWorld world, BlockPos column) {
        double floor = home.getY() + 16;
        if (world.isChunkLoaded(column))
            floor = Math.max(floor, world.getTopY(Heightmap.Type.MOTION_BLOCKING, column.getX(), column.getZ()) + 9);
        return Math.min(floor, world.getTopY() - 4);
    }

    /** The tallest tree or crag near the river: where the eagle sits and watches. */
    private @Nullable BlockPos findPerch(ServerWorld world) {
        BlockPos best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int attempt = 0; attempt < 48; attempt++) {
            BlockPos column = home.add(random.nextInt(41) - 20, 0, random.nextInt(41) - 20);
            if (!world.isChunkLoaded(column)) continue;
            BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING, column);
            if (!perchable(world, top)) continue;
            BlockState below = world.getBlockState(top.down());
            double score = top.getY()
                    + (below.isIn(BlockTags.LEAVES) || below.isIn(BlockTags.LOGS) ? 4 : 0)
                    - Math.sqrt(top.getSquaredDistance(home)) / 8;
            if (score > bestScore) {
                bestScore = score;
                best = top;
            }
        }
        return best;
    }

    private static boolean perchable(World world, BlockPos spot) {
        return standable(world, spot) && world.getFluidState(spot.down()).isEmpty();
    }

    /** Room to stand in {@code spot}, on something firm. */
    private static boolean standable(World world, BlockPos spot) {
        if (!world.isChunkLoaded(spot)) return false;
        BlockState below = world.getBlockState(spot.down());
        return world.getBlockState(spot).getCollisionShape(world, spot).isEmpty()
                && world.getBlockState(spot.up())
                        .getCollisionShape(world, spot.up())
                        .isEmpty()
                && world.getFluidState(spot).isEmpty()
                && below.isSideSolidFullSquare(world, spot.down(), Direction.UP);
    }

    /** Dry ground on the bank nearest a kill in the shallows, within a few blocks. */
    private static @Nullable BlockPos findGround(ServerWorld world, BlockPos near) {
        BlockPos best = null;
        double nearest = Double.MAX_VALUE;
        for (int dx = -5; dx <= 5; dx++)
            for (int dz = -5; dz <= 5; dz++) {
                BlockPos column = near.add(dx, 0, dz);
                if (!world.isChunkLoaded(column)) continue;
                BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, column);
                if (Math.abs(top.getY() - near.getY()) > 4
                        || world.getFluidState(top.down()).isIn(FluidTags.WATER)
                        || !perchable(world, top)) continue;
                double distance = top.getSquaredDistance(near);
                if (distance < nearest) {
                    nearest = distance;
                    best = top;
                }
            }
        return best;
    }

    @Override
    public boolean damage(DamageSource source, float amount) {
        boolean hurt = super.damage(source, amount);
        if (hurt && !getWorld().isClient && isAlive()) {
            Entity attacker = source.getAttacker();
            fleeFrom = attacker != null ? attacker.getPos() : getPos().subtract(getRotationVector(0, getYaw()));
            prey = null;
            setMode(Mode.FLEEING);
        }
        return hurt;
    }

    @Override
    public boolean handleFallDamage(float distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    protected void fall(double heightDifference, boolean onGround, BlockState state, BlockPos landedPosition) {}

    @Override
    public boolean isPushable() {
        return !mode().airborne();
    }

    @Override
    public boolean canImmediatelyDespawn(double distanceSquared) {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (!getWorld().isClient) return;
        Mode mode = mode();
        lastFlight = flight;
        lastDive = dive;
        lastFeed = feed;
        lastFlap = flap;
        lastPhase = phase;
        lastBank = bank;
        flight = approach(flight, mode.airborne() ? 1 : 0, .07F);
        dive = approach(dive, mode == Mode.DIVING ? 1 : 0, .12F);
        feed = approach(feed, mode == Mode.FEEDING ? 1 : 0, .08F);
        double climb = getY() - prevY, speed = Math.hypot(getX() - prevX, getZ() - prevZ);
        float wanted = mode.airborne()
                ? MathHelper.clamp((float) (climb * 5 + (speed < .25 ? .8 : 0) + (mode == Mode.FLEEING ? .6 : 0)), 0, 1)
                : 0;
        flap = approach(flap, wanted, .05F);
        phase += .3F + .12F * flap;
        float turn = MathHelper.wrapDegrees(getYaw() - prevYaw);
        bank = MathHelper.lerp(.12F, bank, MathHelper.clamp(turn * .07F, -.6F, .6F) * flight);
    }

    private static float approach(float value, float target, float step) {
        return value < target ? Math.min(target, value + step) : Math.max(target, value - step);
    }

    public float flight(float delta) {
        return MathHelper.lerp(delta, lastFlight, flight);
    }

    public float dive(float delta) {
        return MathHelper.lerp(delta, lastDive, dive);
    }

    public float feed(float delta) {
        return MathHelper.lerp(delta, lastFeed, feed);
    }

    public float flap(float delta) {
        return MathHelper.lerp(delta, lastFlap, flap);
    }

    public float phase(float delta) {
        return MathHelper.lerp(delta, lastPhase, phase);
    }

    public float bank(float delta) {
        return MathHelper.lerp(delta, lastBank, bank);
    }

    @Override
    protected @Nullable SoundEvent getAmbientSound() {
        return mode() == Mode.FEEDING ? null : RiverSounds.EAGLE_CALL;
    }

    @Override
    public int getMinAmbientSoundDelay() {
        return 600;
    }

    @Override
    protected @Nullable SoundEvent getHurtSound(DamageSource source) {
        return RiverSounds.EAGLE_HURT;
    }

    @Override
    protected @Nullable SoundEvent getDeathSound() {
        return RiverSounds.EAGLE_HURT;
    }

    @Override
    protected float getSoundVolume() {
        return .7F * RiverSounds.wildlifeVolume();
    }

    @Override
    public float getSoundPitch() {
        return SoundCadence.pitch(getUuid(), 1F);
    }

    @Override
    public void writeCustomDataToNbt(NbtCompound nbt) {
        super.writeCustomDataToNbt(nbt);
        if (home != null) nbt.put("Home", NbtHelper.fromBlockPos(home));
        if (perch != null) nbt.put("Perch", NbtHelper.fromBlockPos(perch));
        nbt.putInt("Rest", rest);
        nbt.putBoolean("Perched", !mode().airborne());
    }

    @Override
    public void readCustomDataFromNbt(NbtCompound nbt) {
        super.readCustomDataFromNbt(nbt);
        home = NbtHelper.toBlockPos(nbt, "Home").orElse(null);
        perch = NbtHelper.toBlockPos(nbt, "Perch").orElse(null);
        rest = nbt.getInt("Rest");
        // A bird saved mid-hunt picks up again circling over its river.
        Mode mode = nbt.getBoolean("Perched") ? Mode.PERCHED : Mode.SOARING;
        dataTracker.set(MODE, (byte) mode.ordinal());
        setNoGravity(mode.airborne());
    }

    /**
     * Brings an eagle to a river whose herons are crowding it, from high overhead, if no other eagle keeps this
     * stretch. Called from the wildlife pulse; returns the newcomer or null.
     */
    public static @Nullable WhiteTailedEagleEntity arrive(ServerWorld world, BlockPos water) {
        if (RiversAndRoots.CONFIG != null && !RiversAndRoots.CONFIG.whiteTailedEaglesEnabled) return null;
        Box range = new Box(water).expand(SPACING, world.getHeight(), SPACING);
        if (!world.getEntitiesByClass(WhiteTailedEagleEntity.class, range, Entity::isAlive)
                .isEmpty()) return null;
        int herons = HeronPopulation.nearby(world, water);
        boolean crowded = herons >= HeronPopulation.neighbourhoodCap();
        // Eagles follow plenty: where herons crowd the river they soon arrive, elsewhere only rarely.
        if (herons < 2 || world.random.nextInt(crowded ? 6 : 60) != 0) return null;
        double angle = world.random.nextDouble() * Math.PI * 2;
        BlockPos from = water.add((int) (Math.cos(angle) * 40), 0, (int) (Math.sin(angle) * 40));
        if (!world.isChunkLoaded(from)) return null;
        int height = Math.min(
                world.getTopY() - 6, world.getTopY(Heightmap.Type.MOTION_BLOCKING, from.getX(), from.getZ()) + 24);
        WhiteTailedEagleEntity eagle = ModEntities.WHITE_TAILED_EAGLE.create(world);
        if (eagle == null) return null;
        eagle.refreshPositionAndAngles(from.getX() + .5, height, from.getZ() + .5, world.random.nextFloat() * 360, 0);
        if (!world.isSpaceEmpty(eagle)) return null;
        eagle.settle(water);
        eagle.initialize(world, world.getLocalDifficulty(from), SpawnReason.NATURAL, null);
        eagle.setMode(Mode.SOARING);
        return world.spawnEntity(eagle) ? eagle : null;
    }

    /** For tests: whether this eagle is in the given mode. */
    public boolean is(Mode mode) {
        return mode() == mode;
    }
}
