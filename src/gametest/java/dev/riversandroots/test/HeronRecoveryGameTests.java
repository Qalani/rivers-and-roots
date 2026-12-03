package dev.riversandroots.test;

import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.entity.HeronPopulation;
import dev.riversandroots.entity.ModEntities;
import dev.riversandroots.nesting.HeronNestBlock;
import dev.riversandroots.nesting.HeronNestBlockEntity;
import dev.riversandroots.nesting.Nesting;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.DispenserBlock;
import net.minecraft.block.entity.DispenserBlockEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPointer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;

/** Regressions for an interrupted fishing state, real damage flight and bounded population dispersal. */
public final class HeronRecoveryGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static void river(TestContext c, boolean longRiver) {
        c.setTime(6000);
        c.getWorld().resetWeather();
        int end = longRiver ? 87 : 38;
        int z0 = longRiver ? 44 : 22;
        for (int x = 8; x <= end; x++)
            for (int z = z0 - 5; z <= z0 + 9; z++) {
                c.getWorld()
                        .setBlockState(c.getAbsolutePos(new BlockPos(x, 1, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                c.getWorld()
                        .setBlockState(
                                c.getAbsolutePos(new BlockPos(x, 2, z)),
                                z >= z0 && z <= z0 + 4
                                        ? Blocks.WATER.getDefaultState()
                                        : Blocks.GRASS_BLOCK.getDefaultState(),
                                FLAGS);
                for (int y = 3; y <= 9; y++)
                    c.getWorld()
                            .setBlockState(
                                    c.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
    }

    private static HeronEntity at(TestContext c, BlockPos feet, boolean inert) {
        HeronEntity bird = ModEntities.HERON.create(c.getWorld());
        c.assertTrue(bird != null, "A heron is constructible");
        bird.refreshPositionAndAngles(feet.getX() + .5, feet.getY(), feet.getZ() + .5, 0, 0);
        bird.setAiDisabled(inert);
        bird.getRandom().setSeed(0x67151);
        c.getWorld().spawnEntity(bird);
        return bird;
    }

    private static void phase(HeronEntity bird, byte phase) {
        try {
            var method = HeronEntity.class.getDeclaredMethod("setPhase", byte.class, boolean.class);
            method.setAccessible(true);
            method.invoke(bird, phase, false);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_interrupted_fishing",
            skyAccess = true,
            tickLimit = 650)
    public void interruptedFishingCannotPermanentlyHoldTheMovementGoal(TestContext c) {
        river(c, false);
        HeronEntity bird = at(c, c.getAbsolutePos(new BlockPos(20, 2, 24)), false);
        boolean[] injected = {false}, recovered = {false};
        long[] at = {0};
        c.runAtEveryTick(() -> {
            if (!injected[0] && bird.getFishingPhase() == HeronEntity.SCANNING) {
                // The previous fishing goal held MOVE forever if a handoff reset
                // its shared display phase to IDLE. Exercise that actual failure path.
                injected[0] = true;
                at[0] = c.getTick();
                phase(bird, HeronEntity.IDLE);
            } else if (injected[0] && c.getTick() > at[0] + 5 && bird.getFishingPhase() != HeronEntity.IDLE)
                recovered[0] = true;
        });
        c.runAtTick(600, () -> {
            c.assertTrue(injected[0], "The live AI must enter a real fishing scan before interruption");
            c.assertTrue(recovered[0], "An interrupted fishing goal must release MOVE and resume ordinary actions");
            c.assertTrue(bird.isAlive(), "Recovery preserves the existing bird");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_orphan_display",
            skyAccess = true,
            tickLimit = 400)
    public void staleDisplayInAnExistingBirdRecoversWithoutRespawningIt(TestContext c) {
        river(c, false);
        HeronEntity bird = at(c, c.getAbsolutePos(new BlockPos(20, 2, 24)), false);
        Vec3d origin = bird.getPos();
        boolean[] moved = {false};
        phase(bird, HeronEntity.STRIKING);
        c.runAtEveryTick(() -> moved[0] |= bird.getPos().squaredDistanceTo(origin) > 1);
        c.runAtTick(360, () -> {
            c.assertTrue(moved[0], "A transient state with no owner must recover and move again");
            c.assertTrue(bird.isAlive(), "Recovery never deletes or replaces an existing bird");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_damage_escape",
            skyAccess = true,
            tickLimit = 220)
    public void acceptedDamageStartsRealEscapeFlight(TestContext c) {
        river(c, false);
        HeronEntity bird = at(c, c.getAbsolutePos(new BlockPos(20, 2, 24)), false);
        Vec3d origin = bird.getPos();
        boolean[] flew = {false};
        double[] height = {origin.y}, distance = {0};
        c.runAtTick(10, () -> bird.damage(c.getWorld().getDamageSources().generic(), 1));
        c.runAtEveryTick(() -> {
            flew[0] |= bird.isFlying();
            height[0] = Math.max(height[0], bird.getY());
            distance[0] = Math.max(distance[0], bird.getPos().squaredDistanceTo(origin));
        });
        c.runAtTick(180, () -> {
            c.assertTrue(
                    flew[0] && height[0] > origin.y + 1 && distance[0] > 9,
                    "Damage must produce a physical takeoff and escape, not merely a wing pose");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_sleeping_damage_escape",
            skyAccess = true,
            tickLimit = 450)
    public void sleepingHeronWakesOnTheDamageTickAndPhysicallyFliesAway(TestContext c) {
        river(c, false);
        c.setTime(18000);
        HeronEntity bird = at(c, c.getAbsolutePos(new BlockPos(20, 2, 24)), false);
        Vec3d[] origin = {bird.getPos()};
        boolean[] flew = {false};
        double[] height = {0}, distance = {0};
        c.runAtTick(220, () -> {
            c.assertTrue(
                    bird.getFishingPhase() == HeronEntity.SLEEPING,
                    "The live night-time AI must actually be asleep before the hit");
            origin[0] = bird.getPos();
            height[0] = origin[0].y;
            c.assertTrue(bird.damage(c.getWorld().getDamageSources().generic(), 1), "The hit must be accepted");
            c.assertTrue(
                    bird.getFishingPhase() != HeronEntity.SLEEPING,
                    "Accepted damage must release the sleeping pose immediately");
        });
        c.runAtEveryTick(() -> {
            if (c.getTick() <= 220) return;
            flew[0] |= bird.isFlying();
            height[0] = Math.max(height[0], bird.getY());
            distance[0] = Math.max(distance[0], bird.getPos().squaredDistanceTo(origin[0]));
        });
        c.runAtTick(420, () -> {
            c.assertTrue(
                    flew[0] && height[0] > origin[0].y + 1 && distance[0] > 9,
                    "A sleeping bird must physically take off and escape after damage, even while it is still night");
            c.assertTrue(bird.isAlive(), "Escape preserves the injured bird");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_damage_retry",
            skyAccess = true,
            tickLimit = 450)
    public void temporarilyBlockedDamageEscapeRetriesBeforeReturningToSleep(TestContext c) {
        river(c, false);
        c.setTime(18000);
        HeronEntity bird = at(c, c.getAbsolutePos(new BlockPos(20, 2, 24)), false);
        List<BlockPos> temporaryRoof = new ArrayList<>();
        boolean[] flew = {false};
        c.runAtTick(220, () -> {
            c.assertTrue(
                    bird.getFishingPhase() == HeronEntity.SLEEPING,
                    "The bird must naturally settle before testing a blocked escape");
            BlockPos feet = bird.getBlockPos();
            for (int x = -1; x <= 1; x++)
                for (int z = -1; z <= 1; z++) {
                    BlockPos roof = feet.add(x, 2, z);
                    temporaryRoof.add(roof);
                    c.getWorld().setBlockState(roof, Blocks.STONE.getDefaultState(), FLAGS);
                }
            c.assertTrue(
                    bird.damage(c.getWorld().getDamageSources().generic(), 1),
                    "The blocked-flight hit must be accepted");
        });
        c.runAtTick(
                235,
                () -> temporaryRoof.forEach(
                        pos -> c.getWorld().setBlockState(pos, Blocks.AIR.getDefaultState(), FLAGS)));
        c.runAtEveryTick(() -> {
            if (c.getTick() > 235) flew[0] |= bird.isFlying();
        });
        c.runAtTick(285, () -> {
            c.assertTrue(
                    flew[0],
                    "A rejected first escape must retry promptly after the obstruction clears, not consume the whole fear window");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_deep_bank_recovery",
            skyAccess = true,
            tickLimit = 380)
    public void deepWaterRecoveryDoesNotRepeatFoldedWingLaunchesAtNight(TestContext c) {
        river(c, false);
        c.setTime(18000);
        // A two-block-deep pocket beside a one-block shallower ledge. In the
        // report video the bird repeatedly launches vertically with folded wings.
        for (int x = 8; x <= 38; x++)
            for (int z = 22; z <= 26; z++) {
                c.getWorld()
                        .setBlockState(c.getAbsolutePos(new BlockPos(x, 0, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                if (z >= 23 && z <= 25)
                    c.getWorld()
                            .setBlockState(
                                    c.getAbsolutePos(new BlockPos(x, 1, z)), Blocks.WATER.getDefaultState(), FLAGS);
            }
        HeronEntity bird = at(c, c.getAbsolutePos(new BlockPos(20, 1, 24)), false);
        double surface = c.getAbsolutePos(new BlockPos(20, 3, 24)).getY();
        double[] highestUnflapped = {bird.getY()}, highestUp = {0};
        int[] highFoldedTicks = {0};
        boolean[] safe = {false};
        c.runAtEveryTick(() -> {
            if (!bird.isFlying()) {
                highestUnflapped[0] = Math.max(highestUnflapped[0], bird.getY());
                highestUp[0] = Math.max(highestUp[0], bird.getVelocity().y);
                if (bird.getY() > surface + 1.25) highFoldedTicks[0]++;
            }
            safe[0] |= !bird.isFlying()
                    && dev.riversandroots.entity.HeronHabitat.isWadingCell(c.getWorld(), bird.getBlockPos());
        });
        c.runAtTick(330, () -> {
            System.out.println("RR_HERON_WATER_RECOVERY maxUnflapped=" + highestUnflapped[0] + ", surface=" + surface
                    + ", maxUp=" + highestUp[0] + ", highFoldedTicks=" + highFoldedTicks[0] + ", safe=" + safe[0]
                    + ", phase=" + bird.getFishingPhase());
            c.assertTrue(
                    highFoldedTicks[0] == 0,
                    "A recovery bird must not repeatedly launch above the bank with its wings folded");
            c.assertTrue(
                    safe[0], "The bird must reach a supported wading cell instead of hovering forever in deep water");
            c.assertTrue(bird.isAlive(), "Recovery preserves the stranded bird");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_egg_trampling",
            skyAccess = true,
            tickLimit = 80)
    public void JumpingBreaksEggsAndAngersOnlyTheirParentsEvenWithMobGriefingOff(TestContext c) {
        river(c, false);
        BlockPos home = c.getAbsolutePos(new BlockPos(24, 3, 21));
        c.getWorld().setBlockState(home, Nesting.HERON_NEST.getDefaultState().with(HeronNestBlock.EGGS, 2), FLAGS);
        HeronEntity parent = at(c, c.getAbsolutePos(new BlockPos(23, 3, 21)), true);
        HeronEntity other = at(c, c.getAbsolutePos(new BlockPos(26, 3, 21)), true);
        parent.claimNest(home);
        PlayerEntity player = c.createMockPlayer(GameMode.SURVIVAL);
        boolean before = c.getWorld().getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
        c.getWorld()
                .getGameRules()
                .get(GameRules.DO_MOB_GRIEFING)
                .set(false, c.getWorld().getServer());
        try {
            for (int i = 0; i < 80 && c.getWorld().getBlockState(home).get(HeronNestBlock.EGGS) > 0; i++)
                Nesting.HERON_NEST.onLandedUpon(c.getWorld(), c.getWorld().getBlockState(home), home, player, 1.2F);
            c.assertTrue(
                    c.getWorld().getBlockState(home).isOf(Nesting.HERON_NEST)
                            && c.getWorld().getBlockState(home).get(HeronNestBlock.EGGS) == 0,
                    "Trampling destroys eggs and leaves the empty nest");
            c.assertTrue(
                    parent.isDefendingNest() && !other.isDefendingNest(),
                    "The actual parent remembers the vandal; unrelated birds stay calm");
        } finally {
            c.getWorld()
                    .getGameRules()
                    .get(GameRules.DO_MOB_GRIEFING)
                    .set(before, c.getWorld().getServer());
        }
        c.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "heron_newborn_migration",
            skyAccess = true,
            tickLimit = 900)
    public void SurplusYoungBirdFollowsTheRiverToAnUnoccupiedChunk(TestContext c) {
        river(c, true);
        BlockPos sample = c.getAbsolutePos(new BlockPos(28, 2, 46));
        BlockPos origin = new BlockPos(((sample.getX() >> 4) << 4) + 5, sample.getY(), sample.getZ());
        List<HeronEntity> residents = new ArrayList<>();
        for (int i = 0; i < 4; i++) residents.add(at(c, origin.add(i, 0, 0), true));
        // Chicks hatch on the dry nest rim, not submerged in the river (which
        // legitimately invokes vanilla-style rescue jumps before migration begins).
        BlockPos home = origin.add(4, 1, (origin.getZ() & 15) >= 3 ? -3 : 3);
        c.getWorld().setBlockState(home, Nesting.HERON_NEST.getDefaultState(), FLAGS);
        HeronEntity youngster = at(c, home, false);
        youngster.refreshPositionAndAngles(home.getX() + .5, home.getY() + 3.0 / 16, home.getZ() + .5, 0, 0);
        youngster.initializeChick(home);
        Vec3d start = youngster.getPos();
        boolean[] airborne = {false}, wasFlying = {false};
        double[] largestStep = {0}, largestAirStep = {0};
        Vec3d[] previous = {start};
        c.runAtEveryTick(() -> {
            airborne[0] |= youngster.isFlying();
            double step = youngster.getPos().distanceTo(previous[0]);
            if (youngster.isFlying() || wasFlying[0]) largestAirStep[0] = Math.max(largestAirStep[0], step);
            largestStep[0] = Math.max(largestStep[0], step);
            previous[0] = youngster.getPos();
            wasFlying[0] = youngster.isFlying();
        });
        c.runAtTick(800, () -> {
            c.assertTrue(
                    airborne[0] && youngster.squaredDistanceTo(start) > 16 * 16,
                    "The surplus youngster physically migrates along the river");
            c.assertTrue(
                    largestAirStep[0] < .45 && largestStep[0] < 1.0,
                    "Migration uses bounded physical flight steps rather than teleporting; air=" + largestAirStep[0]
                            + ", all=" + largestStep[0]);
            c.assertTrue(
                    HeronPopulation.inChunk(c.getWorld(), origin).size() == 4,
                    "The original chunk keeps exactly four resident herons");
            c.assertTrue(
                    HeronPopulation.inChunk(c.getWorld(), youngster.getBlockPos())
                                    .size()
                            == 1,
                    "The migrant settles in a previously heron-free chunk");
            c.assertTrue(
                    residents.stream().allMatch(HeronEntity::isAlive) && youngster.isAlive(),
                    "Crowding does not delete existing wildlife");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_population_cap",
            skyAccess = true,
            tickLimit = 80)
    public void FullChunkRefusesSpawnEggAndAnotherClutch(TestContext c) {
        river(c, false);
        BlockPos sample = c.getAbsolutePos(new BlockPos(22, 2, 24));
        BlockPos origin = new BlockPos(((sample.getX() >> 4) << 4) + 6, sample.getY(), sample.getZ());
        List<HeronEntity> birds = new ArrayList<>();
        for (int i = 0; i < 4; i++) birds.add(at(c, origin.add(i, 0, 0), true));
        PlayerEntity player = c.createMockPlayer(GameMode.SURVIVAL);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(ModEntities.HERON_SPAWN_EGG));
        ItemUsageContext use = new ItemUsageContext(
                player, Hand.MAIN_HAND, new BlockHitResult(origin.toCenterPos(), Direction.UP, origin, false));
        ActionResult result = ModEntities.HERON_SPAWN_EGG.useOnBlock(use);
        c.assertTrue(
                result == ActionResult.FAIL && player.getMainHandStack().getCount() == 1,
                "A full chunk refuses a spawn egg without consuming it");
        c.assertTrue(!HeronPopulation.canAdd(c.getWorld(), origin), "Four herons fill a chunk at every Y level");
        BlockPos machine = origin.west();
        var machineState = Blocks.DISPENSER.getDefaultState().with(DispenserBlock.FACING, Direction.EAST);
        c.getWorld().setBlockState(machine, machineState, FLAGS);
        var machineEntity = (DispenserBlockEntity) c.getWorld().getBlockEntity(machine);
        ItemStack supply = new ItemStack(ModEntities.HERON_SPAWN_EGG);
        ItemStack retained = DispenserBlock.BEHAVIORS
                .get(ModEntities.HERON_SPAWN_EGG)
                .dispense(new BlockPointer(c.getWorld(), machine, machineState, machineEntity), supply);
        c.assertTrue(
                retained.getCount() == 1
                        && HeronPopulation.inChunk(c.getWorld(), origin).size() == 4,
                "The real dispenser behavior also preserves its egg and cannot create a fifth bird");
        BlockPos home =
                new BlockPos(origin.getX(), sample.getY() + 1, sample.getZ() + ((sample.getZ() & 15) >= 3 ? -3 : 3));
        c.getWorld().setBlockState(home, Nesting.HERON_NEST.getDefaultState(), FLAGS);
        HeronNestBlockEntity nest = Nesting.nest(c.getWorld(), home);
        c.assertTrue(
                nest != null && !nest.layClutch(birds.get(0), birds.get(1)),
                "A saturated chunk cannot lay another clutch");
        c.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "heron_full_neighbor_corridor",
            skyAccess = true,
            tickLimit = 80)
    public void FullNeighboringChunksCannotBeCrossedToJustifyAnotherSpawn(TestContext c) {
        river(c, true);
        // Keep the channel within one Z chunk at every generated structure
        // offset: a wider river may legitimately offer a parallel free chunk.
        for (int x = 8; x <= 87; x++)
            for (int z = 44; z <= 48; z++)
                if (z != 46)
                    c.getWorld()
                            .setBlockState(
                                    c.getAbsolutePos(new BlockPos(x, 2, z)),
                                    Blocks.GRASS_BLOCK.getDefaultState(),
                                    FLAGS);
        BlockPos sample = c.getAbsolutePos(new BlockPos(44, 2, 46));
        BlockPos home = new BlockPos(((sample.getX() >> 4) << 4) + 5, sample.getY(), sample.getZ());
        for (int i = 0; i < 3; i++) at(c, home.add(i, 0, 0), true);
        List<HeronEntity> left = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            left.add(at(c, home.add(-16 + i, 0, 0), true));
            at(c, home.add(16 + i, 0, 0), true);
        }
        c.assertTrue(
                HeronPopulation.findRoute(c.getWorld(), home, null) == null
                        && !HeronPopulation.canPlace(c.getWorld(), home),
                "A full chunk in each river direction blocks spawning even when distant chunks are empty");
        left.forEach(HeronEntity::discard);
        c.assertTrue(
                HeronPopulation.findRoute(c.getWorld(), home, null) != null
                        && HeronPopulation.canPlace(c.getWorld(), home),
                "An available neighbouring river territory lets a player place one more bird");
        c.assertFalse(
                HeronPopulation.canAdd(c.getWorld(), home),
                "Births and natural spawns still wait: a free stretch elsewhere never makes room here");
        c.complete();
    }
}
