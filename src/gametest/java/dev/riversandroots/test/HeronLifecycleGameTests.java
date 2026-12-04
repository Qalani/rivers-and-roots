package dev.riversandroots.test;

import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.entity.HeronHabitat;
import dev.riversandroots.entity.ModEntities;
import dev.riversandroots.nesting.HeronNestBlock;
import dev.riversandroots.nesting.HeronNestBlockEntity;
import dev.riversandroots.nesting.Nesting;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.SalmonEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;

/** Real entity ticks and block entities, isolated from neighbouring test habitats. */
public final class HeronLifecycleGameTests implements FabricGameTest {
    private static void river(TestContext context) {
        context.setTime(6000);
        context.getWorld().resetWeather();
        for (int x = 10; x <= 38; x++)
            for (int z = 10; z <= 38; z++) {
                context.setBlockState(x, 0, z, Blocks.STONE);
                context.setBlockState(x, 1, z, Blocks.GRASS_BLOCK);
                context.setBlockState(x, 2, z, Blocks.GRASS_BLOCK);
                for (int y = 3; y <= 8; y++) context.setBlockState(x, y, z, Blocks.AIR);
            }
        for (int x = 12; x <= 36; x++) for (int z = 22; z <= 26; z++) context.setBlockState(x, 2, z, Blocks.WATER);
    }

    private static HeronEntity bird(TestContext context, float x, float z) {
        // spawnMob strips goals. These checks deliberately retain production AI.
        float y = x >= 12 && x < 37 && z >= 22 && z < 27 ? 2 : 3;
        HeronEntity bird = context.spawnEntity(ModEntities.HERON, x, y, z);
        bird.getRandom().setSeed(0xB17D);
        return bird;
    }

    private static BlockPos nest(TestContext context) {
        return nest(context, 21);
    }

    private static BlockPos nest(TestContext context, int z) {
        BlockPos relative = new BlockPos(24, 3, z);
        context.setBlockState(relative, Nesting.HERON_NEST);
        return context.getAbsolutePos(relative);
    }

    private static List<HeronEntity> chicks(TestContext context, BlockPos nest) {
        return context.getWorld()
                .getEntitiesByClass(
                        HeronEntity.class,
                        new Box(nest).expand(8, 4, 8),
                        chick -> chick.isBaby() && nest.equals(chick.getNestPos()));
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "heron_flight", skyAccess = true, tickLimit = 280)
    public void flightActuallyTakesOffTravelsAndLandsWithoutTeleporting(TestContext context) {
        river(context);
        HeronEntity heron = bird(context, 16.5F, 24.5F);
        BlockPos destination = context.getAbsolutePos(new BlockPos(29, 2, 24));
        Vec3d start = heron.getPos();
        Vec3d[] previous = {start};
        Set<Byte> phases = new HashSet<>();
        int[] movingTicks = {0};
        double[] highest = {start.y};
        boolean[] airborne = {false};
        float[] touchdown = {-1};
        // How far across the bird is when 1.5 blocks up on the climb, and 1.5 blocks above the landing on the descent.
        double[] climbAcross = {-1}, descentShort = {-1};
        Vec3d landing = destination.toBottomCenterPos();
        context.runAtTick(
                5,
                () -> context.assertTrue(
                        heron.requestFlightTo(destination), "An open shore-to-shore route must be accepted"));
        context.runAtEveryTick(() -> {
            if (context.getTick() < 6) {
                previous[0] = heron.getPos();
                return;
            }
            double step = heron.getPos().distanceTo(previous[0]);
            context.assertTrue(
                    step < .45, "Flight must use bounded physical steps rather than teleporting; step=" + step);
            if (step > .01) movingTicks[0]++;
            previous[0] = heron.getPos();
            highest[0] = Math.max(highest[0], heron.getY());
            if (climbAcross[0] < 0 && heron.getY() - start.y >= 1.5)
                climbAcross[0] = heron.getPos().subtract(start).horizontalLength();
            if (descentShort[0] < 0 && highest[0] - landing.y > 1.8 && heron.getY() - landing.y <= 1.5)
                descentShort[0] = heron.getPos().subtract(landing).horizontalLength();
            phases.add(heron.getFishingPhase());
            airborne[0] |= heron.isFlying();
            if (touchdown[0] < 0
                    && heron.getFishingPhase() == HeronEntity.LANDING
                    && heron.getY() - destination.getY() < .03) touchdown[0] = heron.getPhaseTicks(0);
            if (airborne[0] && !heron.isFlying()) {
                // The landing animation plants the feet halfway through (HeronAnimation): the braking descent
                // must put the bird on the ground then, not hover above it or arrive after the legs have landed.
                context.assertTrue(
                        touchdown[0] >= 8 && touchdown[0] <= 12,
                        "Touchdown must come as the landing legs reach the ground; landing tick " + touchdown[0]);
                context.assertTrue(
                        heron.getY() - destination.getY() < .03, "The bird must stand on the ground, not above it");
                context.assertFalse(heron.hasNoGravity(), "Landing must always restore normal gravity");
                context.assertTrue(
                        phases.contains(HeronEntity.TAKEOFF)
                                && phases.contains(HeronEntity.FLYING)
                                && phases.contains(HeronEntity.LANDING),
                        "The visible takeoff, flight and landing phases must all run");
                context.assertTrue(
                        highest[0] > start.y + 1.8 && movingTicks[0] > 30,
                        "Flight must visibly rise and move for many ticks");
                // An open route is flown as a heron flies it: a leap forward into an angled climb and an angled
                // glide in, not straight up, across and straight down.
                context.assertTrue(
                        climbAcross[0] > .8,
                        "The bird must climb forward at an angle, not straight up; across " + climbAcross[0]);
                context.assertTrue(
                        descentShort[0] > .8,
                        "The bird must glide in at an angle, not drop straight down; short " + descentShort[0]);
                context.assertTrue(
                        heron.getPos().squaredDistanceTo(destination.toBottomCenterPos()) < 1,
                        "The bird must finish at its checked landing site");
                context.assertTrue(
                        HeronHabitat.isWadingCell(context.getWorld(), heron.getBlockPos()),
                        "Landing must return to a safe shore cell");
                context.complete();
            }
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_defence_landing",
            skyAccess = true,
            tickLimit = 300)
    public void aerialNestDefenceEndsWithALandingBesideTheNest(TestContext context) {
        river(context);
        BlockPos home = nest(context);
        HeronEntity parent = bird(context, 23.5F, 21.5F);
        parent.claimNest(home);
        // The vandal stands on a stump, so the parent swoops a couple of blocks above the bank: a drop from there
        // would be a fall.
        context.setBlockState(24, 3, 16, Blocks.STONE);
        context.setBlockState(24, 4, 16, Blocks.STONE);
        ServerPlayerEntity player = context.createMockCreativeServerPlayerInWorld();
        player.changeGameMode(GameMode.SURVIVAL);
        Vec3d stump = context.getAbsolute(new Vec3d(24.5, 5, 16.5));
        player.refreshPositionAndAngles(stump.x, stump.y, stump.z, 0, 0);
        int ground = home.getY();
        int leaves = 70;
        List<Byte> phases = new ArrayList<>();
        double[] previousY = {0};
        float[] touchdown = {-1};
        long[] stopped = {-1};
        context.runAtTick(5, () -> parent.defendNest(player, home));
        context.runAtTick(leaves, () -> {
            // The vandal leaves, which ends the defence.
            context.getWorld().getServer().getPlayerManager().remove(player);
            context.assertTrue(
                    parent.isFlying() && parent.getFishingPhase() == HeronEntity.FLYING,
                    "The parent must be swooping at the vandal when the defence ends; phase="
                            + parent.getFishingPhase());
            context.assertTrue(
                    parent.getY() - ground > 1.5,
                    "The parent must be well above the bank when the defence ends; y=" + parent.getY());
        });
        context.runAtEveryTick(() -> {
            long tick = context.getTick();
            if (tick > leaves) {
                byte phase = parent.getFishingPhase();
                if (phases.isEmpty() || phases.getLast() != phase) phases.add(phase);
                if (touchdown[0] < 0 && phase == HeronEntity.LANDING && parent.getY() - ground < .03)
                    touchdown[0] = parent.getPhaseTicks(0);
                if (stopped[0] < 0 && !parent.isFlying()) {
                    stopped[0] = tick;
                    context.assertTrue(
                            phases.size() >= 2
                                    && phases.get(phases.size() - 2) == HeronEntity.LANDING
                                    && phase == HeronEntity.IDLE,
                            "An aerial defence must end with the landing animation, then idle; phases=" + phases);
                    // As in flight: the braking descent puts the feet down halfway through the landing animation.
                    context.assertTrue(
                            touchdown[0] >= 8 && touchdown[0] <= 12,
                            "Touchdown must come as the landing legs reach the ground; landing tick " + touchdown[0]);
                    context.assertFalse(parent.hasNoGravity(), "Landing must restore normal gravity");
                    context.assertTrue(
                            parent.getBlockPos().getSquaredDistance(home) <= 16
                                    && HeronHabitat.isWadingCell(context.getWorld(), parent.getBlockPos()),
                            "The parent must land on a bank beside its nest, not at " + parent.getBlockPos());
                }
                if (stopped[0] >= 0) {
                    double fall = previousY[0] - parent.getY();
                    context.assertTrue(
                            fall < .2, "After the defence the parent must not fall; it dropped " + fall + " in a tick");
                    if (tick >= stopped[0] + 10) {
                        context.assertTrue(
                                Math.abs(parent.getY() - ground) < .03,
                                "The parent must stand on the ground; y=" + parent.getY() + ", ground=" + ground);
                        context.complete();
                    }
                }
            }
            previousY[0] = parent.getY();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_flight_obstruction",
            skyAccess = true,
            tickLimit = 90)
    public void obstructedRoutesAreRejectedAndInterruptedFlightRestoresGravity(TestContext context) {
        river(context);
        HeronEntity heron = bird(context, 16.5F, 24.5F);
        BlockPos destination = context.getAbsolutePos(new BlockPos(29, 2, 24));
        for (int z = 20; z <= 28; z++) for (int y = 2; y <= 8; y++) context.setBlockState(22, y, z, Blocks.STONE);
        context.runAtTick(5, () -> {
            context.assertFalse(
                    heron.requestFlightTo(destination),
                    "A wall crossing the whole flight corridor must reject the route");
            context.assertFalse(heron.hasNoGravity(), "A rejected route must not disable gravity");
            for (int z = 20; z <= 28; z++) for (int y = 3; y <= 8; y++) context.setBlockState(22, y, z, Blocks.AIR);
            context.assertTrue(
                    heron.requestFlightTo(destination),
                    "The route must become available when the aerial corridor opens");
        });
        context.runAtTick(30, () -> {
            context.assertTrue(heron.isFlying(), "The bird must be in real flight before the interruption");
            NbtCompound saved = new NbtCompound();
            heron.writeCustomDataToNbt(saved);
            context.assertFalse(saved.getBoolean("NoGravity"), "A mid-flight save must never persist disabled gravity");
            HeronEntity reloaded = ModEntities.HERON.create(context.getWorld());
            context.assertTrue(reloaded != null, "A reload fixture must be created");
            reloaded.setNoGravity(true);
            reloaded.readCustomDataFromNbt(saved);
            context.assertFalse(
                    reloaded.isFlying() || reloaded.hasNoGravity(), "Loading must restore a safe ground AI state");
            heron.setAiDisabled(true);
        });
        context.runAtTick(35, () -> {
            context.assertFalse(
                    heron.isFlying() || heron.hasNoGravity(),
                    "Disabling AI mid-flight must immediately restore gravity");
            context.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_player_nesting",
            skyAccess = true,
            tickLimit = 300)
    public void FeedingTwoAdultsUsesAPlayerNestEvenWithMobGriefingDisabled(TestContext context) {
        river(context);
        // The full documented four-block setback must still have a usable
        // shoreline approach without permitting ordinary inland wandering.
        BlockPos home = nest(context, 18);
        HeronEntity first = bird(context, 23.5F, 21.5F);
        HeronEntity second = bird(context, 25.5F, 21.5F);
        boolean griefing = context.getWorld().getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
        context.getWorld()
                .getGameRules()
                .get(GameRules.DO_MOB_GRIEFING)
                .set(false, context.getWorld().getServer());
        PlayerEntity player = context.createMockPlayer(GameMode.SURVIVAL);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.COD, 2));
        first.interact(player, Hand.MAIN_HAND);
        second.interact(player, Hand.MAIN_HAND);
        context.assertTrue(
                player.getStackInHand(Hand.MAIN_HAND).isEmpty(),
                "Breeding must consume exactly one raw fish per adult");
        context.runAtTick(260, () -> {
            context.getWorld()
                    .getGameRules()
                    .get(GameRules.DO_MOB_GRIEFING)
                    .set(griefing, context.getWorld().getServer());
            HeronNestBlockEntity nest = Nesting.nest(context.getWorld(), home);
            context.assertTrue(
                    nest != null && nest.getCachedState().get(HeronNestBlock.EGGS) == 2,
                    "A pair fed raw fish must lay two visible eggs in the nest four blocks from water; state="
                            + context.getWorld().getBlockState(home) + ", phases=" + first.getFishingPhase() + "/"
                            + second.getFishingPhase());
            context.assertTrue(
                    home.equals(first.getNestPos()) && home.equals(second.getNestPos()),
                    "Both parents must remember their nest");
            context.assertTrue(
                    nest.isParent(first) && nest.isParent(second), "The nest must remember both parent identities");
            NbtCompound saved = nest.createNbt(context.getWorld().getRegistryManager());
            HeronNestBlockEntity loaded = new HeronNestBlockEntity(home, nest.getCachedState());
            loaded.readComponentlessNbt(saved, context.getWorld().getRegistryManager());
            context.assertTrue(
                    loaded.isParent(first)
                            && loaded.isParent(second)
                            && loaded.getIncubationTicks() == nest.getIncubationTicks(),
                    "Parent ownership and incubation must survive saving");
            context.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_incubation",
            skyAccess = true,
            tickLimit = 170)
    public void EggsWaitForAttendanceThenHatchIntoLivingChicks(TestContext context) {
        river(context);
        BlockPos home = nest(context);
        context.getWorld()
                .setBlockState(
                        home,
                        Nesting.HERON_NEST
                                .getDefaultState()
                                .with(HeronNestBlock.EGGS, 2)
                                .with(HeronNestBlock.HATCH, 2));
        HeronNestBlockEntity nest = Nesting.nest(context.getWorld(), home);
        NbtCompound almostReady = new NbtCompound();
        almostReady.putInt("IncubationTicks", Math.max(0, Nesting.hatchTicks() - 40));
        nest.readComponentlessNbt(almostReady, context.getWorld().getRegistryManager());
        int savedProgress = nest.getIncubationTicks();
        context.runAtTick(60, () -> {
            context.assertTrue(
                    nest.getIncubationTicks() == savedProgress
                            && chicks(context, home).isEmpty(),
                    "Unattended eggs must pause incubation rather than create wildlife from nothing");
            HeronEntity attendant = bird(context, 23.5F, 21.5F);
            attendant.setAiDisabled(true);
        });
        context.runAtTick(140, () -> {
            List<HeronEntity> chicks = chicks(context, home);
            context.assertTrue(
                    chicks.size() == 2,
                    "Two attended eggs must hatch into two actual heron entities; found=" + chicks.size()
                            + ", progress=" + nest.getIncubationTicks() + ", siteValid="
                            + Nesting.validSite(context.getWorld(), home));
            context.assertTrue(
                    nest.getCachedState().get(HeronNestBlock.EGGS) == 0, "Hatched eggs must disappear from the nest");
            for (HeronEntity chick : chicks) {
                context.assertTrue(
                        chick.isAlive() && chick.getHeight() < 1.1 && chick.getChickProgress() < .05,
                        "A newly hatched chick must have a small physical body and juvenile growth state");
                context.assertFalse(chick.isFlying(), "Newborn chicks must remain near the nest");
            }
            context.complete();
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "heron_growth", skyAccess = true, tickLimit = 100)
    public void ChickGrowthAndHomeSurviveSavingAndReachAdultSize(TestContext context) {
        river(context);
        BlockPos home = nest(context);
        HeronEntity chick = bird(context, 23.5F, 21.5F);
        chick.initializeChick(home);
        float smallHeight = chick.getHeight();
        context.assertTrue(smallHeight < 1, "Newborn hitboxes must be scaled with the visible chick");
        NbtCompound saved = new NbtCompound();
        chick.writeCustomDataToNbt(saved);
        saved.putInt("RRChickAge", 40);
        saved.putInt("RRBreedingCooldown", 400);
        saved.putInt("RRChickTotal", 144000);
        chick.readCustomDataFromNbt(saved);
        NbtCompound secondSave = new NbtCompound();
        chick.writeCustomDataToNbt(secondSave);
        context.assertTrue(
                chick.isBaby()
                        && home.equals(chick.getNestPos())
                        && secondSave.getInt("RRChickAge") == 40
                        && secondSave.getInt("RRBreedingCooldown") == 400
                        && secondSave.getInt("RRChickTotal") == 144000,
                "Growth, the maximum configured duration, home and breeding cooldown must survive a round trip");
        context.runAtTick(60, () -> {
            context.assertFalse(chick.isBaby(), "The final loaded growth ticks must produce an adult");
            context.assertTrue(
                    chick.getHeight() > smallHeight * 1.7 && Math.abs(chick.getChickProgress() - 1) < .001,
                    "Maturing must restore both adult dimensions and adult rendering progress");
            NbtCompound adult = new NbtCompound();
            chick.writeCustomDataToNbt(adult);
            context.assertTrue(
                    adult.getInt("RRBreedingCooldown") > 11000,
                    "Newly grown chicks must have a breeding cooldown to prevent instant population growth");
            HeronEntity legacy = ModEntities.HERON.create(context.getWorld());
            legacy.readCustomDataFromNbt(new NbtCompound());
            context.assertFalse(
                    legacy.isBaby() || legacy.hasNoGravity(),
                    "Existing herons without new NBT must load as ordinary adults");
            context.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_parent_delivery",
            skyAccess = true,
            tickLimit = 800)
    public void ParentCarriesACosmeticCatchHomeAndFeedsTheChick(TestContext context) {
        river(context);
        BlockPos home = nest(context);
        HeronEntity parent = bird(context, 24.5F, 23.5F);
        parent.claimNest(home);
        HeronEntity chick = bird(context, 23.5F, 21.5F);
        chick.initializeChick(home);
        int total = Nesting.growthTicks();
        SalmonEntity fish = context.spawnEntity(EntityType.SALMON, 24.5F, 2.1F, 24.5F);
        fish.setAiDisabled(true);
        fish.setNoGravity(true);
        float fishHealth = fish.getHealth();
        boolean[] carried = {false};
        boolean[] feeding = {false};
        context.runAtEveryTick(() -> {
            carried[0] |= parent.isHoldingFish() && parent.isCarryingFishToNest();
            feeding[0] |= parent.getFishingPhase() == HeronEntity.FEEDING;
            NbtCompound growth = new NbtCompound();
            chick.writeCustomDataToNbt(growth);
            int extraGrowth = total - growth.getInt("RRChickAge") - chick.age;
            if (feeding[0] && extraGrowth >= 190) {
                context.assertTrue(
                        carried[0], "A parent must visibly carry its caught fish before the feeding display");
                context.assertTrue(
                        fish.isAlive() && fish.getHealth() == fishHealth,
                        "The visible catch must leave the real fish unharmed and create no farmable item");
                context.assertFalse(parent.isHoldingFish(), "The cosmetic fish must disappear when delivered");
                context.complete();
            }
        });
        context.runAtTick(
                760,
                () -> context.assertTrue(
                        feeding[0],
                        "A parent with nearby fish and a hungry chick must complete a feeding visit; carrying="
                                + carried[0]
                                + ", phase=" + parent.getFishingPhase() + ", fish=" + parent.getNearbyFishCount()
                                + ", nest=" + parent.getNestPos() + ", chick=" + chick.getBlockPos()));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_day_night",
            skyAccess = true,
            tickLimit = 400)
    public void HeronSleepsAtNightAndResumesActivityAtDawn(TestContext context) {
        river(context);
        context.setTime(18000);
        HeronEntity heron = bird(context, 24.5F, 24.5F);
        context.runAtTick(220, () -> {
            context.assertTrue(
                    heron.getFishingPhase() == HeronEntity.SLEEPING,
                    "The real AI must settle into its sleeping pose at night; phase=" + heron.getFishingPhase());
            context.setTime(0);
        });
        context.runAtTick(300, () -> {
            context.setTime(6000);
            context.assertTrue(
                    heron.getFishingPhase() != HeronEntity.SLEEPING && !heron.isFlying(),
                    "Dawn must wake the bird and release the daytime activity goals");
            context.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_storm_shelter",
            skyAccess = true,
            tickLimit = 360)
    public void StormSendsTheHeronUnderAvailableBankShelter(TestContext context) {
        river(context);
        for (int x = 22; x <= 27; x++)
            for (int z = 20; z <= 22; z++)
                context.setBlockState(
                        x,
                        5,
                        z,
                        Blocks.OAK_LEAVES
                                .getDefaultState()
                                .with(net.minecraft.state.property.Properties.PERSISTENT, true));
        HeronEntity heron = bird(context, 24.5F, 24.5F);
        context.getWorld().setWeather(0, 1200, true, true);
        context.runAtTick(300, () -> {
            boolean sheltered = heron.getFishingPhase() == HeronEntity.SHELTERING;
            boolean covered = !context.getWorld().isSkyVisible(BlockPos.ofFloored(heron.getEyePos()));
            context.getWorld().resetWeather();
            context.assertTrue(
                    sheltered && covered,
                    "A storm must produce a sheltering pose under the reachable canopy; phase="
                            + heron.getFishingPhase() + ", covered=" + covered);
            context.complete();
        });
    }
}
