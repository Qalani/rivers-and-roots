package dev.riversandroots.test;

import dev.riversandroots.beaver.engineering.BeaverDamBlock;
import dev.riversandroots.beaver.engineering.BeaverStructures;
import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.entity.HeronHabitat;
import dev.riversandroots.entity.ModEntities;
import dev.riversandroots.fishery.FisheryContent;
import dev.riversandroots.fishery.FisheryManager;
import dev.riversandroots.fishery.FisheryUpgradeBlock;
import dev.riversandroots.fishery.SustainableFisheryBlock;
import dev.riversandroots.fishery.SustainableFisheryBlockEntity;
import dev.riversandroots.nesting.HeronNestBlock;
import dev.riversandroots.nesting.Nesting;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ai.goal.GoalSelector;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.test.AfterBatch;
import net.minecraft.test.BeforeBatch;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;

/** Long physical lifecycles: unsuccessful goals must give ordinary river behaviour another turn. */
public final class HeronContinuityGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;
    private static final Map<ServerWorld, Boolean> RAID_RULE = new WeakHashMap<>();

    @BeforeBatch(batchId = "heron_canopy_raid_cancellation")
    public void enableRaidsForCanopyFixture(ServerWorld world) {
        RAID_RULE.put(world, world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING));
        world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(true, world.getServer());
    }

    @AfterBatch(batchId = "heron_canopy_raid_cancellation")
    public void restoreRaidRuleAfterPassOrFailure(ServerWorld world) {
        Boolean previous = RAID_RULE.remove(world);
        if (previous != null)
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(previous, world.getServer());
    }

    private static void river(TestContext c) {
        c.setTime(6000);
        c.getWorld().resetWeather();
        for (int x = 8; x <= 40; x++)
            for (int z = 15; z <= 34; z++) {
                c.getWorld()
                        .setBlockState(c.getAbsolutePos(new BlockPos(x, 1, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                c.getWorld()
                        .setBlockState(
                                c.getAbsolutePos(new BlockPos(x, 2, z)),
                                z >= 22 && z <= 26
                                        ? Blocks.WATER.getDefaultState()
                                        : Blocks.GRASS_BLOCK.getDefaultState(),
                                FLAGS);
                for (int y = 3; y <= 9; y++)
                    c.getWorld()
                            .setBlockState(
                                    c.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
    }

    private static HeronEntity bird(TestContext c, BlockPos relative, BlockPos nest, int raidAge) {
        HeronEntity bird = ModEntities.HERON.create(c.getWorld());
        c.assertTrue(bird != null, "A real adult must be constructible");
        bird.setUuid(UUID.nameUUIDFromBytes(
                ("rr.heron.continuity/" + relative.toShortString()).getBytes(StandardCharsets.UTF_8)));
        NbtCompound saved = new NbtCompound();
        saved.putInt("RRNextFlight", 6000);
        saved.putInt("RRNextFisheryRaid", raidAge);
        if (nest != null) saved.putLong("RRNest", nest.asLong());
        bird.readCustomDataFromNbt(saved);
        BlockPos at = c.getAbsolutePos(relative);
        bird.refreshPositionAndAngles(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
        // Stable ambient starting choices; the canopy fixture separately primes
        // its actual raid decision after registration and entity-ID staggering.
        seedRaidChoice(bird);
        bird.setPersistent();
        c.assertTrue(
                c.getWorld().spawnEntity(bird), "The real adult must enter the server world with a unique identity");
        return bird;
    }

    private static void seedRaidChoice(HeronEntity bird) {
        for (long seed = 0; seed < 10000; seed++) {
            bird.getRandom().setSeed(seed);
            if (bird.getRandom().nextInt(4) == 0) {
                bird.getRandom().setSeed(seed);
                break;
            }
        }
    }

    private static long seedRaidAfterAmbientCheck(HeronEntity bird) {
        // The next normal MobEntity.baseTick consumes an ambient-sound roll
        // before tickNewAi. Keep it above the actual threshold so neither the
        // sound-delay branch nor pitch variation consumes another random value.
        // This fixture creates a fresh bird: the counter starts at zero, grows
        // once per living tick and can only reset downward when a sound plays.
        // Age is therefore a safe upper bound without naming a private vanilla
        // field, whose Yarn name does not exist in remapped production.
        int threshold = Math.max(100, bird.age + 2);
        for (long seed = 0; seed < 10000; seed++) {
            bird.getRandom().setSeed(seed);
            int ambient = bird.getRandom().nextInt(1000);
            if (ambient >= threshold && bird.getRandom().nextInt(4) == 0) {
                bird.getRandom().setSeed(seed);
                return seed;
            }
        }
        throw new AssertionError(
                "A bounded seed search must select a genuine raid opportunity after the ambient check");
    }

    private static boolean running(HeronEntity bird, String name) {
        try {
            // Both vanilla selectors have the same type. Locate the behaviour
            // selector by our own goals instead of relying on a mapped private
            // field name that changes between named and production runtimes.
            for (var field : MobEntity.class.getDeclaredFields()) {
                if (field.getType() != GoalSelector.class) continue;
                field.setAccessible(true);
                GoalSelector selector = (GoalSelector) field.get(bird);
                if (selector == null
                        || selector.getGoals().stream()
                                .noneMatch(goal -> goal.getGoal().getClass().getEnclosingClass() == HeronEntity.class))
                    continue;
                return selector.getGoals().stream()
                        .anyMatch(goal -> goal.isRunning()
                                && goal.getGoal().getClass().getSimpleName().equals(name));
            }
            throw new AssertionError("The real heron behaviour selector must contain its own registered goals");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static boolean ordinaryDisplay(byte phase) {
        return phase == HeronEntity.SCANNING
                || phase == HeronEntity.PREENING
                || phase == HeronEntity.STRETCHING
                || phase == HeronEntity.SHAKING
                || phase == HeronEntity.WATCHING
                || phase == HeronEntity.BILL_WIPING;
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_bank_step_continuity",
            skyAccess = true,
            tickLimit = 260)
    public void AnAutonomousWadingStepLeavesTheUpperBankAndEntersActualShallowWater(TestContext c) {
        river(c);
        HeronEntity bird = bird(c, new BlockPos(16, 3, 21), null, 2400);
        Vec3d start = bird.getPos();
        boolean[] entered = {false}, routineAfterEntry = {false};
        double[] distance = {0};
        c.runAtEveryTick(() -> {
            entered[0] |= bird.getY() < start.y - .75 && HeronHabitat.isShallowWater(c.getWorld(), bird.getBlockPos());
            distance[0] = Math.max(distance[0], bird.squaredDistanceTo(start));
            routineAfterEntry[0] |= entered[0] && ordinaryDisplay(bird.getFishingPhase());
        });
        c.runAtTick(240, () -> {
            System.out.println("RR_HERON_BANK_STEP entered=" + entered[0] + ", distanceSquared=" + distance[0]
                    + ", routineAfterEntry=" + routineAfterEntry[0]);
            c.assertTrue(
                    entered[0] && distance[0] > 2.25,
                    "A real autonomous bank-to-water step must descend into shallow water instead of being turned back while the body still overlaps the bank");
            c.assertTrue(
                    routineAfterEntry[0] && bird.isAlive(),
                    "The same bird must settle into its ordinary river routine after the physical descent");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_exposed_dam_continuity",
            skyAccess = true,
            tickLimit = 1450)
    public void ExposedRainOnADamCannotKeepTheBirdMotionlessForTheWholeStorm(TestContext c) {
        river(c);
        for (int x = 20; x <= 26; x++)
            for (int z = 22; z <= 26; z++)
                c.getWorld()
                        .setBlockState(
                                c.getAbsolutePos(new BlockPos(x, 2, z)),
                                BeaverStructures.DAM.getDefaultState().with(BeaverDamBlock.SOLID, true),
                                FLAGS);
        HeronEntity bird = bird(c, new BlockPos(23, 3, 24), null, 2400);
        Vec3d start = bird.getPos();
        c.getWorld().setWeather(0, 1800, true, true);
        boolean[] huddled = {false}, safeWhileWet = {false}, resumed = {false};
        double[] wetDistance = {0};
        Vec3d[] clearPosition = {start};
        Set<Byte> wetPhases = new HashSet<>();
        c.runAtEveryTick(() -> {
            if (c.getTick() < 520) {
                huddled[0] |= bird.getFishingPhase() == HeronEntity.SHELTERING;
                wetPhases.add(bird.getFishingPhase());
                wetDistance[0] = Math.max(wetDistance[0], bird.squaredDistanceTo(start));
                safeWhileWet[0] |= HeronHabitat.isWadingCell(c.getWorld(), bird.getBlockPos());
            }
            if (c.getTick() > 650)
                resumed[0] |= ordinaryDisplay(bird.getFishingPhase()) && bird.squaredDistanceTo(clearPosition[0]) > 1;
        });
        c.runAtTick(520, () -> {
            clearPosition[0] = bird.getPos();
            c.getWorld().resetWeather();
        });
        // Weather fades after reset, and a quiet heron's ordinary sequence can
        // legitimately contain two scans and grooming before its next wade.
        // Observe a full existing routine cycle instead of requiring more frequent movement.
        c.runAtTick(1400, () -> {
            System.out.println("RR_HERON_EXPOSED_DAM wetDistanceSquared=" + wetDistance[0] + ", safe=" + safeWhileWet[0]
                    + ", phases=" + wetPhases + ", resumed=" + resumed[0]);
            c.assertTrue(huddled[0], "The real storm must first produce a sheltering episode on the dam");
            c.assertTrue(
                    wetDistance[0] > 2.25 && safeWhileWet[0],
                    "An exposed fallback huddle must release MOVE and physically recover to the river during the same storm");
            c.assertTrue(
                    resumed[0] && bird.isAlive(),
                    "The same bird must continue ordinary movement and displays after the weather clears");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_covered_shelter_continuity",
            skyAccess = true,
            tickLimit = 1000)
    public void ReachableCoverRemainsSafeThenReleasesTheBirdAfterTheStorm(TestContext c) {
        river(c);
        for (int x = 22; x <= 27; x++)
            for (int z = 20; z <= 22; z++)
                c.getWorld()
                        .setBlockState(
                                c.getAbsolutePos(new BlockPos(x, 5, z)),
                                Blocks.OAK_LEAVES.getDefaultState().with(Properties.PERSISTENT, true),
                                FLAGS);
        HeronEntity bird = bird(c, new BlockPos(24, 2, 24), null, 2400);
        c.getWorld().setWeather(0, 1800, true, true);
        Vec3d[] resting = {bird.getPos()};
        boolean[] resumed = {false};
        Set<Byte> afterClearActions = new HashSet<>();
        double[] afterClearDistance = {0};
        c.runAtTick(300, () -> {
            c.assertTrue(
                    bird.getFishingPhase() == HeronEntity.SHELTERING
                            && !c.getWorld().isSkyVisible(BlockPos.ofFloored(bird.getEyePos())),
                    "A reachable real canopy must still shelter the bird");
            resting[0] = bird.getPos();
        });
        c.runAtTick(580, () -> {
            c.assertTrue(
                    bird.getFishingPhase() == HeronEntity.SHELTERING && bird.squaredDistanceTo(resting[0]) < .25,
                    "A successfully sheltered bird should retain its safe resting place during the storm");
            c.getWorld().resetWeather();
        });
        c.runAtEveryTick(() -> {
            if (c.getTick() > 700) {
                afterClearDistance[0] = Math.max(afterClearDistance[0], bird.squaredDistanceTo(resting[0]));
                if (ordinaryDisplay(bird.getFishingPhase())) afterClearActions.add(bird.getFishingPhase());
                resumed[0] |= ordinaryDisplay(bird.getFishingPhase()) && running(bird, "RiverRoutineGoal");
            }
        });
        c.runAtTick(960, () -> {
            System.out.println("RR_HERON_COVERED_REST phase=" + bird.getFishingPhase() + ", delta="
                    + bird.squaredDistanceTo(resting[0])
                    + ", resumed=" + resumed[0] + ", weather=" + c.getWorld().isRaining() + "/"
                    + c.getWorld().isThundering()
                    + ", ground=" + bird.isOnGround() + ", habitat="
                    + HeronHabitat.isWadingCell(c.getWorld(), bird.getBlockPos())
                    + ", resting=" + running(bird, "DailyRestGoal") + ", routine=" + running(bird, "RiverRoutineGoal")
                    + ", actions=" + afterClearActions + ", maxDistanceSquared=" + afterClearDistance[0]);
            c.assertTrue(
                    resumed[0] && afterClearActions.size() >= 2 && afterClearDistance[0] > .09 && bird.isAlive(),
                    "Covered rest must release normal routines and real footsteps after the rain ends; a quiet bank does not require a whole-block relocation");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_unreachable_saved_nest",
            skyAccess = true,
            tickLimit = 900)
    public void ABlockedSavedNestCannotRepeatedlyCaptureMovementWithoutAUsableRoute(TestContext c) {
        river(c);
        BlockPos nest = c.getAbsolutePos(new BlockPos(31, 3, 21));
        c.getWorld().setBlockState(nest, Nesting.HERON_NEST.getDefaultState().with(HeronNestBlock.EGGS, 1), FLAGS);
        for (int z = 19; z <= 29; z++)
            for (int y = 2; y <= 8; y++)
                c.getWorld()
                        .setBlockState(c.getAbsolutePos(new BlockPos(24, y, z)), Blocks.STONE.getDefaultState(), FLAGS);
        for (int x = 8; x <= 23; x++)
            for (int z = 20; z <= 28; z++)
                c.getWorld()
                        .setBlockState(
                                c.getAbsolutePos(new BlockPos(x, 5, z)),
                                Blocks.OAK_LEAVES.getDefaultState().with(Properties.PERSISTENT, true),
                                FLAGS);
        HeronEntity bird = bird(c, new BlockPos(15, 3, 21), nest, 2400);
        int[] held = {0}, longest = {0};
        Set<Byte> actions = new HashSet<>();
        Vec3d[] later = {bird.getPos()};
        double[] laterDistance = {0};
        c.runAtTick(400, () -> later[0] = bird.getPos());
        c.runAtEveryTick(() -> {
            held[0] = running(bird, "FamilyReturnGoal") ? held[0] + 1 : 0;
            longest[0] = Math.max(longest[0], held[0]);
            if (c.getTick() > 400) {
                laterDistance[0] = Math.max(laterDistance[0], bird.squaredDistanceTo(later[0]));
                if (ordinaryDisplay(bird.getFishingPhase())) actions.add(bird.getFishingPhase());
            }
        });
        c.runAtTick(850, () -> {
            System.out.println("RR_HERON_BLOCKED_NEST longestHold=" + longest[0] + ", laterDistanceSquared="
                    + laterDistance[0] + ", actions=" + actions);
            c.assertTrue(
                    longest[0] < 100,
                    "An unreachable nest must not repeatedly reserve MOVE for the full 240-tick timeout");
            c.assertTrue(
                    laterDistance[0] > 1 && actions.size() >= 2,
                    "While the nest remains blocked, the same parent must resume real wading and varied ordinary actions");
            c.assertTrue(
                    nest.equals(bird.getNestPos()) && bird.isAlive(),
                    "Route failure must preserve the existing parent and its nest relationship");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_canopy_raid_cancellation",
            skyAccess = true,
            tickLimit = 3900)
    public void AddingACanopyDuringARealRaidReleasesMovementAndPreservesTheCatch(TestContext c) {
        // Centre the station in the available river. A missed initial chance at
        // the former18-block separation could let ordinary wading leave the
        // 20-block detection radius before the next attempt.
        river(c);
        BlockPos pos = c.getAbsolutePos(new BlockPos(24, 3, 21));
        c.getWorld()
                .setBlockState(
                        pos,
                        FisheryContent.FISHERIES
                                .getFirst()
                                .getDefaultState()
                                .with(SustainableFisheryBlock.FACING, Direction.SOUTH),
                        FLAGS);
        SustainableFisheryBlockEntity station =
                (SustainableFisheryBlockEntity) c.getWorld().getBlockEntity(pos);
        station.setStack(0, new ItemStack(Items.SALMON, 8));
        HeronEntity bird = bird(c, new BlockPos(14, 2, 22), null, 2400);
        int[] prepared = {-1}, installed = {-1}, protectedAt = {-1}, releasedAt = {-1};
        boolean[] resumed = {false};
        Vec3d[] released = {bird.getPos()};
        c.runAtEveryTick(() -> {
            if (prepared[0] < 0 && bird.age >= 4 && ((bird.age + 1 + bird.getId()) & 1) == 0) {
                c.assertTrue(
                        FisheryManager.raidTarget(bird) == station,
                        "The loaded central station must be indexed and raid-eligible before priming the decision");
                // Vanilla evaluates goal starts on (age+entityId)%2==0. Seed
                // immediately before that next real decision, not at spawn:
                // intervening LookAround choices previously consumed the roll
                // differently in a full suite. All goals and physics remain live.
                long seed = seedRaidAfterAmbientCheck(bird);
                try {
                    var deadline = HeronEntity.class.getDeclaredField("nextFisheryRaidAge");
                    deadline.setAccessible(true);
                    deadline.setInt(bird, bird.age + 1);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                prepared[0] = (int) c.getTick();
                System.out.println("RR_HERON_RAID_PRECONDITION tick=" + prepared[0] + ", entityAge=" + bird.age
                        + ", entityId=" + bird.getId() + ", seed=" + seed + ", rule="
                        + c.getWorld().getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING));
            }
            if (installed[0] < 0 && running(bird, "FisheryRaidGoal")) {
                c.getWorld()
                        .setBlockState(
                                pos.up(),
                                FisheryContent.SCANNER
                                        .getDefaultState()
                                        .with(FisheryUpgradeBlock.FACING, Direction.SOUTH),
                                Block.NOTIFY_ALL);
                installed[0] = (int) c.getTick();
            }
            if (installed[0] >= 0 && protectedAt[0] < 0 && station.hasScanner()) protectedAt[0] = (int) c.getTick();
            if (protectedAt[0] >= 0 && releasedAt[0] < 0 && !running(bird, "FisheryRaidGoal")) {
                releasedAt[0] = (int) c.getTick();
                released[0] = bird.getPos();
            }
            if (releasedAt[0] >= 0 && c.getTick() > releasedAt[0] + 80)
                resumed[0] |= ordinaryDisplay(bird.getFishingPhase()) && bird.squaredDistanceTo(released[0]) > 1;
        });
        c.runAtTick(
                40,
                () -> c.assertTrue(
                        installed[0] >= 0,
                        "The prepared genuine raid must start before ordinary wandering; its phase and goal are never forced"));
        c.runAtTick(3800, () -> {
            System.out.println("RR_HERON_CANOPY_ABORT installed=" + installed[0] + ", protected=" + protectedAt[0]
                    + ", released=" + releasedAt[0] + ", resumed=" + resumed[0]);
            c.assertTrue(
                    installed[0] >= 0 && protectedAt[0] >= 0,
                    "The canopy must be added during a genuine running raid and become functional");
            c.assertTrue(
                    releasedAt[0] >= protectedAt[0] && releasedAt[0] - protectedAt[0] <= 16,
                    "Once protection is live, the invalid raid must promptly release MOVE instead of keeping the old approach for its full timeout");
            c.assertTrue(
                    station.storedFish() == 8 && !bird.isHoldingFish(),
                    "A protected station must keep its actual stored fish");
            c.assertTrue(
                    resumed[0] && bird.isAlive(),
                    "The same bird must resume ordinary physical behaviour after its cancelled raid");
            c.complete();
        });
    }
}
