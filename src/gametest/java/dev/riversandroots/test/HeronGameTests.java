package dev.riversandroots.test;

import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.entity.HeronHabitat;
import dev.riversandroots.entity.ModEntities;
import java.util.HashSet;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.passive.SalmonEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Integration checks exercise real block fluids, pathfinding, and entity ticks. */
public final class HeronGameTests implements FabricGameTest {
    private static void floor(TestContext context) {
        context.setTime(6000);
        context.getWorld().resetWeather();
        for (int x = 1; x <= 6; x++) {
            for (int z = 1; z <= 6; z++) {
                context.setBlockState(x, 0, z, Blocks.STONE);
                context.setBlockState(x, 1, z, Blocks.STONE);
                for (int y = 2; y <= 5; y++) context.setBlockState(x, y, z, Blocks.AIR);
            }
        }
    }

    private static boolean wading(TestContext context, int x, int y, int z) {
        return HeronHabitat.isWadingCell(context.getWorld(), context.getAbsolutePos(new BlockPos(x, y, z)));
    }

    /** A still, shallow pool with a two-block rim: movement cannot be caused by flowing water. */
    private static void containedPool(TestContext context) {
        floor(context);
        for (int x = 1; x <= 6; x++) {
            for (int z = 1; z <= 6; z++) {
                boolean rim = x == 1 || x == 6 || z == 1 || z == 6;
                context.setBlockState(x, 2, z, rim ? Blocks.STONE : Blocks.WATER);
                context.setBlockState(x, 3, z, rim ? Blocks.STONE : Blocks.AIR);
            }
        }
    }

    private static HeronEntity liveHeron(TestContext context, float x, float y, float z) {
        // spawnMob() clears the goal selector; the complaint concerns autonomous
        // behaviour, so every new regression keeps the production AI intact.
        HeronEntity heron = context.spawnEntity(ModEntities.HERON, x, y, z);
        heron.getRandom().setSeed(0xB17DL);
        return heron;
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void shallowsAndBanksAreAllowedButDeepWaterAndInlandAreNot(TestContext context) {
        floor(context);
        context.setBlockState(2, 2, 2, Blocks.WATER);
        context.setBlockState(5, 1, 2, Blocks.WATER);
        context.setBlockState(5, 2, 2, Blocks.WATER);
        context.assertTrue(wading(context, 2, 2, 2), "One-block-deep water on a solid bed must permit wading");
        context.assertTrue(wading(context, 2, 2, 3), "Dry bank immediately beside water must permit wading");
        context.assertFalse(wading(context, 5, 2, 2), "Two-block-deep water must not be a normal wading destination");
        context.assertFalse(wading(context, 5, 2, 5), "Inland floor without adjacent water must be excluded");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 80)
    public void normalRouteCannotCutAcrossInland(TestContext context) {
        floor(context);
        for (int n = 2; n <= 6; n++) {
            context.setBlockState(2, 2, n, Blocks.WATER);
            context.setBlockState(n, 2, 2, Blocks.WATER);
        }
        HeronEntity heron = context.spawnMob(ModEntities.HERON, 2.5F, 2.0F, 5.5F);
        // As in vanilla TestContext.startMovingTowards(), let the newly spawned
        // entity update its onGround / fluid flags before asking for a route.
        context.runAtTick(2, () -> {
            context.assertTrue(
                    HeronHabitat.isWadingCell(context.getWorld(), heron.getBlockPos()),
                    "The bird must start inside its normal wading habitat");
            BlockPos destination = context.getAbsolutePos(new BlockPos(5, 2, 2));
            Path path = heron.getNavigation().findPathTo(destination, 0);
            context.assertTrue(
                    path != null && path.reachesTarget(), "Heron must find the connected L-shaped shoreline");
            for (int i = 0; i < path.getLength(); i++) {
                context.assertTrue(
                        HeronHabitat.isWadingCell(context.getWorld(), path.getNodePos(i)),
                        "Every intermediate path node must stay in the permitted shore corridor");
            }
            Path inland = heron.getNavigation().findPathTo(context.getAbsolutePos(new BlockPos(5, 2, 5)), 0);
            context.assertTrue(
                    inland == null || !inland.reachesTarget(), "A normal route must not reach an inland target");
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 80)
    public void shallowWaterDoesNotTriggerSwimBobbing(TestContext context) {
        floor(context);
        for (int x = 1; x <= 6; x++) {
            for (int z = 1; z <= 6; z++) context.setBlockState(x, 2, z, Blocks.WATER);
        }
        // spawnMob clears AI goals; spawnEntity deliberately preserves the real
        // rescue/wading goals so this check can catch swim-jumping regressions.
        HeronEntity heron = context.spawnEntity(ModEntities.HERON, 3.5F, 2.0F, 3.5F);
        double bedY = context.getAbsolutePos(new BlockPos(3, 2, 3)).getY();
        context.runAtEveryTick(() -> {
            if (context.getTick() > 2 && context.getTick() <= 40) {
                context.assertTrue(
                        heron.getY() <= bedY + 0.15,
                        "A shallow-water heron must keep its feet on the bed rather than swim-jump");
                context.assertTrue(heron.getY() >= bedY - 0.05, "The riverbed must support the heron's feet");
            }
        });
        context.runAtTick(40, () -> {
            context.assertTrue(heron.isAlive(), "Heron must remain alive during the wading test");
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "heron_liveliness", tickLimit = 500)
    public void autonomousHeronActuallyWadesToAnotherSpot(TestContext context) {
        containedPool(context);
        HeronEntity heron = liveHeron(context, 3.5F, 2.0F, 3.5F);
        Vec3d start = heron.getPos();
        Vec3d[] previousPosition = {start};
        double[] furthestSquared = {0.0};
        int[] movingTicks = {0};
        String[] lastDamage = {"none"};

        context.assertTrue(
                context.getWorld().isSpaceEmpty(heron, heron.getBoundingBox()),
                "The autonomous wading fixture must spawn the complete heron hitbox in open space");

        Runnable observeWading = () -> {
            if (context.getTick() < 3) return;
            if (heron.getRecentDamageSource() != null)
                lastDamage[0] = heron.getRecentDamageSource().toString();
            context.assertTrue(
                    heron.isAlive(),
                    "Autonomous wading must keep the bird alive; tick=" + context.getTick()
                            + ", age=" + heron.age + ", health=" + heron.getHealth() + ", removed="
                            + heron.getRemovalReason()
                            + ", relative position=" + context.getRelative(heron.getPos()) + ", previous="
                            + context.getRelative(previousPosition[0])
                            + ", phase=" + heron.getFishingPhase() + ", air=" + heron.getAir() + ", submerged="
                            + heron.isSubmergedInWater()
                            + ", inside wall=" + heron.isInsideWall() + ", last damage=" + lastDamage[0]
                            + ", head block="
                            + context.getWorld()
                                    .getBlockState(BlockPos.ofFloored(heron.getX(), heron.getEyeY(), heron.getZ())));
            double dx = heron.getX() - start.x;
            double dz = heron.getZ() - start.z;
            furthestSquared[0] = Math.max(furthestSquared[0], dx * dx + dz * dz);
            if (heron.getPos().subtract(previousPosition[0]).horizontalLengthSquared() > 0.000001) movingTicks[0]++;
            previousPosition[0] = heron.getPos();
            context.assertTrue(
                    HeronHabitat.isWadingCell(context.getWorld(), heron.getBlockPos()),
                    "The live walking AI must keep the bird inside its permitted shallow habitat");
        };
        context.runAtEveryTick(() -> {
            // GameTestState executes same-tick callbacks in map order, and
            // complete() immediately discards the fixture's entities. Observe
            // the final tick inside the completion callback, before cleanup.
            if (context.getTick() < 460) observeWading.run();
        });
        context.runAtTick(460, () -> {
            observeWading.run();
            context.assertTrue(
                    furthestSquared[0] >= 1.5 * 1.5,
                    "A heron must autonomously travel at least 1.5 blocks, not merely choose a path or shuffle in place; maximum distance="
                            + Math.sqrt(furthestSquared[0]));
            context.assertTrue(
                    movingTicks[0] >= 10,
                    "Wading must produce sustained actual movement rather than a positional jump; moving ticks="
                            + movingTicks[0]);
            context.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_dry_idle",
            skyAccess = true,
            tickLimit = 640)
    public void inlandHeronPerformsRegularIdleGesturesWithoutFishOrWater(TestContext context) {
        context.setTime(6000);
        context.getWorld().resetWeather();
        // Clear a radius greater than the shoreline-recovery search. This also
        // isolates the test from any water left by other GameTest batches.
        for (int x = 8; x <= 40; x++) {
            for (int z = 8; z <= 40; z++) {
                context.setBlockState(x, 0, z, Blocks.STONE);
                context.setBlockState(x, 1, z, Blocks.GRASS_BLOCK);
                for (int y = 2; y <= 6; y++) context.setBlockState(x, y, z, Blocks.AIR);
            }
        }
        HeronEntity heron = liveHeron(context, 24.5F, 2.0F, 24.5F);
        Set<Byte> gestures = new HashSet<>();
        long[] firstGesture = {-1};

        context.runAtEveryTick(() -> {
            byte phase = heron.getFishingPhase();
            if (phase == HeronEntity.PREENING || phase == HeronEntity.STRETCHING || phase == HeronEntity.SHAKING) {
                gestures.add(phase);
                if (firstGesture[0] < 0) firstGesture[0] = context.getTick();
            }
            context.assertTrue(
                    phase != HeronEntity.STRIKING, "An inland idle gesture must not be advertised as a fish strike");
        });
        context.runAtTick(
                160,
                () -> context.assertTrue(
                        firstGesture[0] >= 0,
                        "A newly spawned inland heron must show a visible idle gesture within eight seconds"));
        context.runAtTick(600, () -> {
            context.assertTrue(
                    gestures.size() >= 2,
                    "A heron without water or fish must alternate visible idle gestures rather than remain in one pose; observed="
                            + gestures);
            context.assertFalse(
                    HeronHabitat.isWadingCell(context.getWorld(), heron.getBlockPos()),
                    "This regression must remain a genuinely inland fixture");
            context.assertTrue(heron.isAlive(), "Idle gestures must keep the bird alive");
            context.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_varied_idle",
            skyAccess = true,
            tickLimit = 900)
    public void quietHeronNaturallyWatchesAndCleansItsBillAlongsideExistingGrooming(TestContext context) {
        context.setTime(6000);
        context.getWorld().resetWeather();
        for (int x = 8; x <= 40; x++)
            for (int z = 8; z <= 40; z++) {
                context.setBlockState(x, 0, z, Blocks.STONE);
                context.setBlockState(x, 1, z, Blocks.GRASS_BLOCK);
                for (int y = 2; y <= 7; y++) context.setBlockState(x, y, z, Blocks.AIR);
            }
        HeronEntity heron = liveHeron(context, 24.5F, 2, 24.5F);
        Set<Byte> gestures = new HashSet<>();
        context.runAtEveryTick(() -> {
            byte phase = heron.getFishingPhase();
            gestures.add(phase);
            context.assertTrue(
                    phase != HeronEntity.STRIKING && !heron.isHoldingFish(),
                    "New grooming and watching must not claim a fish in an empty inland fixture");
        });
        context.runAtTick(820, () -> {
            context.assertTrue(
                    gestures.contains(HeronEntity.WATCHING) && gestures.contains(HeronEntity.BILL_WIPING),
                    "The live routine must actually select both new animations; phases=" + gestures);
            context.assertTrue(
                    gestures.contains(HeronEntity.PREENING)
                            && gestures.contains(HeronEntity.STRETCHING)
                            && gestures.contains(HeronEntity.SHAKING),
                    "The existing grooming repertoire must remain available");
            context.assertTrue(heron.isAlive(), "Varied routine preserves the existing bird");
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "heron_no_fish", tickLimit = 480)
    public void fishlessShallowsStillHaveLifeButNeverFakeAStrike(TestContext context) {
        containedPool(context);
        HeronEntity heron = liveHeron(context, 3.5F, 2.0F, 3.5F);
        boolean[] scanned = {false};
        boolean[] gestured = {false};
        context.runAtEveryTick(() -> {
            byte phase = heron.getFishingPhase();
            scanned[0] |= phase == HeronEntity.SCANNING;
            gestured[0] |=
                    phase == HeronEntity.PREENING || phase == HeronEntity.STRETCHING || phase == HeronEntity.SHAKING;
            context.assertTrue(
                    heron.getNearbyFishCount() == 0, "The no-fish fixture must remain isolated from living fish");
            context.assertTrue(
                    phase != HeronEntity.STRIKING,
                    "Animation variety must not turn an empty pool into a false fish-density cue");
        });
        context.runAtTick(440, () -> {
            context.assertTrue(scanned[0], "A fishless heron must still inspect its surroundings");
            context.assertTrue(gestured[0], "A fishless heron must also perform a visible idle gesture");
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "heron_with_fish", tickLimit = 540)
    public void liveFishTriggerACompleteSynchronizedFishingDisplay(TestContext context) {
        containedPool(context);
        HeronEntity heron = liveHeron(context, 4.5F, 2.0F, 4.5F);
        SalmonEntity fish = context.spawnEntity(EntityType.SALMON, 2.5F, 2.15F, 2.5F);
        fish.setAiDisabled(true);
        fish.setNoGravity(true);
        float fishHealth = fish.getHealth();
        boolean[] observedFish = {false};
        boolean[] scanned = {false};
        boolean[] struck = {false};
        boolean[] recovered = {false};
        byte[] previousPhase = {HeronEntity.IDLE};

        context.runAtEveryTick(() -> {
            observedFish[0] |= heron.getNearbyFishCount() > 0;
            byte phase = heron.getFishingPhase();
            if (phase != previousPhase[0]) {
                float phaseTime = heron.getPhaseTicks(0.0F);
                context.assertTrue(
                        phaseTime >= 0.0F && phaseTime <= 2.0F,
                        "A phase transition must expose a fresh synchronized animation clock; phase=" + phase
                                + ", time=" + phaseTime);
                previousPhase[0] = phase;
            }
            if (phase == HeronEntity.SCANNING) scanned[0] = true;
            if (phase == HeronEntity.STRIKING) {
                context.assertTrue(
                        scanned[0] && observedFish[0],
                        "A genuine fish strike must follow a scan that observed living fish");
                struck[0] = true;
            }
            if (phase == HeronEntity.RECOVERING && struck[0]) {
                context.assertTrue(
                        heron.hasRecoveryFromStrike(),
                        "The recovery pose must retain the actual strike origin rather than depend on changing fish counts");
                recovered[0] = true;
            }
            if (phase == HeronEntity.IDLE && recovered[0]) {
                context.assertTrue(
                        fish.isAlive() && fish.getHealth() == fishHealth,
                        "The cosmetic fishing display must leave the observed fish alive and unharmed");
                context.complete();
            }
        });
        context.runAtTick(
                500,
                () -> context.assertTrue(
                        recovered[0],
                        "A nearby live fish must produce a complete scan, strike, and recovery within the bounded activity cycle; scanned="
                                + scanned[0] + ", fish=" + observedFish[0] + ", struck=" + struck[0] + ", phase="
                                + heron.getFishingPhase()));
    }
}
