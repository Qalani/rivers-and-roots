package dev.riversandroots.test;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.*;
import dev.riversandroots.beaver.engineering.BeaverEngineering;
import dev.riversandroots.beaver.engineering.BeaverRiverCondition;
import dev.riversandroots.beaver.engineering.BeaverRiverConditionGameTests;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;

/** Actual world mutations, item collection, capped arrivals and production amphibious AI. */
public final class BeaverWildlifeGameTests implements FabricGameTest {
    private static void habitat(TestContext c) {
        c.setTime(6000);
        c.getWorld().resetWeather();
        for (int x = 10; x <= 38; x++)
            for (int z = 10; z <= 38; z++) {
                c.setBlockState(x, 0, z, Blocks.STONE);
                c.setBlockState(x, 1, z, Blocks.DIRT);
                c.setBlockState(x, 2, z, Blocks.GRASS_BLOCK);
                for (int y = 3; y <= 12; y++) c.setBlockState(x, y, z, Blocks.AIR);
            }
        for (int x = 12; x <= 36; x++) for (int z = 23; z <= 27; z++) c.setBlockState(x, 2, z, Blocks.WATER);
    }

    private static BlockPos tree(TestContext c) {
        BlockPos p = c.getAbsolutePos(new BlockPos(24, 3, 20));
        for (int y = 0; y < 5; y++)
            c.getWorld().setBlockState(p.up(y), Blocks.BIRCH_LOG.getDefaultState(), Block.NOTIFY_LISTENERS);
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++)
                if (dx != 0 || dz != 0)
                    c.getWorld()
                            .setBlockState(
                                    p.add(dx, 4, dz),
                                    Blocks.BIRCH_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                                    Block.NOTIFY_LISTENERS);
        return p;
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_collection",
            skyAccess = true,
            tickLimit = 40)
    public void freshGnawYieldsOneFragmentAndMinedWoodCannotResetIt(TestContext c) {
        habitat(c);
        BlockPos p = tree(c);
        var world = c.getWorld();
        c.assertTrue(GnawedLogBlock.gnaw(world, p), "A rooted natural birch must support an initial gnaw");
        var state = world.getBlockState(p);
        c.assertTrue(
                state.isOf(BeaverContent.GNAWED_LOG) && state.get(GnawedLogBlock.WOOD) == GnawedLogBlock.Wood.BIRCH,
                "Gnawing must retain wood identity in a partly stripped block");
        c.assertTrue(
                GnawedLogBlock.gnaw(world, p),
                "Further autonomous gnawing must not wait for a player to collect the tooth fragment");
        state = world.getBlockState(p);
        PlayerEntity player = c.createMockPlayer(GameMode.SURVIVAL);
        player.refreshPositionAndAngles(p.getX() + 1, p.getY(), p.getZ() + 1, 0, 0);
        BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(p), Direction.SOUTH, p, false);
        state.onUse(world, player, hit);
        world.getBlockState(p).onUse(world, player, hit);
        c.assertTrue(
                player.getInventory().count(BeaverContent.TOOTH_FRAGMENT) == 1,
                "Repeated gnawing and two clicks must collect only the one uncollected fragment");
        c.assertFalse(
                world.getBlockState(p).get(GnawedLogBlock.FRAGMENT),
                "Collected state must persist in the actual log block");
        world.breakBlock(p, true);
        c.runAtTick(2, () -> {
            int logs = world
                    .getEntitiesByClass(ItemEntity.class, new Box(p).expand(2), e -> e.getStack()
                            .isOf(Items.STRIPPED_BIRCH_LOG))
                    .stream()
                    .mapToInt(e -> e.getStack().getCount())
                    .sum();
            c.assertTrue(
                    logs == 1,
                    "Mining a collected gnaw must return ordinary stripped wood, not a rearmed fragment source");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_protection",
            skyAccess = true,
            tickLimit = 30)
    public void noGriefingAndKnownPlayerLogsAreRespected(TestContext c) {
        habitat(c);
        BlockPos p = tree(c);
        var world = c.getWorld();
        boolean old = world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
        try {
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(false, world.getServer());
            c.assertFalse(
                    GnawedLogBlock.gnaw(world, p),
                    "Disabled mobGriefing must prevent even a perfect natural gnaw target");
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(true, world.getServer());
            var player = c.createMockPlayer(GameMode.SURVIVAL);
            BeaverEngineering.recordPlayerPlacement(world, player, p);
            c.assertFalse(
                    GnawedLogBlock.gnaw(world, p),
                    "A known player log must not be collected as ordinary tree material");
            c.assertTrue(world.getBlockState(p).isOf(Blocks.BIRCH_LOG), "Protection must preserve the actual block");
        } finally {
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(old, world.getServer());
        }
        c.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_arrivals",
            skyAccess = true,
            tickLimit = 40)
    public void forageRecruitsCappedColonyAndSpentCacheSurvivesReload(TestContext c) {
        habitat(c);
        tree(c);
        var world = c.getWorld();
        BlockPos p = c.getAbsolutePos(new BlockPos(24, 3, 22));
        world.setBlockState(p, BeaverContent.FORAGE_CACHE.getDefaultState(), Block.NOTIFY_ALL);
        var cache = (BeaverForageBlockEntity) world.getBlockEntity(p);
        cache.setOwner(java.util.UUID.randomUUID());
        BlockPos entrance = BeaverForageBlockEntity.findWater(world, p, BeaverForageBlockEntity.WATER_RADIUS);
        c.assertTrue(entrance != null, "The forage fixture offers an accessible freshwater entrance");
        BeaverRiverCondition.invalidate(world, entrance);
        boolean spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        java.util.List<BeaverEntity> capWorkers = new java.util.ArrayList<>();
        BlockPos secondPos = p.east(2);
        try {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            c.assertFalse(cache.tryRecruit(world), "Attraction waits for the bounded local condition assessment");
            c.assertFalse(
                    world.getBlockState(p).get(BeaverForageBlock.SPENT),
                    "Pending evidence never spends the forage reward");
            BeaverRiverConditionGameTests.restoreReach(c, entrance);
            c.assertTrue(
                    cache.tryRecruit(world), "A physically restored Good river permits recruitment: " + cache.status());
            c.assertTrue(
                    world.getBlockState(p).get(BeaverForageBlock.SPENT),
                    "Successful arrivals must consume the placed reward");
            var beavers = world.getEntitiesByClass(BeaverEntity.class, new Box(p).expand(20), e -> e.isAlive());
            c.assertTrue(
                    beavers.size() >= 1
                            && beavers.size() <= 2
                            && beavers.stream().allMatch(e -> e.colonyId() != null),
                    "Arrivals must be a small persistent colony");
            var loaded = new BeaverForageBlockEntity(p, world.getBlockState(p));
            loaded.read(cache.createNbt(world.getRegistryManager()), world.getRegistryManager());
            c.assertFalse(loaded.tryRecruit(world), "A spent cache must remain spent after a block entity reload");
            NbtCompound nbt = new NbtCompound();
            beavers.getFirst().writeCustomDataToNbt(nbt);
            var restored = BeaverContent.BEAVER.create(world);
            restored.readCustomDataFromNbt(nbt);
            c.assertTrue(
                    beavers.getFirst().colonyId().equals(restored.colonyId()),
                    "Entity reload must retain colony membership");

            int cap = RiversAndRoots.CONFIG.beaverLocalPopulationCap;
            int current = world.getEntitiesByClass(
                            BeaverEntity.class, new Box(entrance).expand(64, 16, 64), e -> e.isAlive())
                    .size();
            for (int n = current; n < cap; n++) {
                var beaver = BeaverContent.BEAVER.create(world);
                c.assertTrue(beaver != null, "The full-population fixture creates a real worker");
                beaver.refreshPositionAndAngles(
                        entrance.getX() + .5 + (n % 5), entrance.getY() + .5, entrance.getZ() + .5 + (n / 5), 0, 0);
                beaver.setColony(beavers.getFirst().colonyId());
                beaver.setAiDisabled(true);
                beaver.setPersistent();
                c.assertTrue(world.spawnEntity(beaver), "The population-cap fixture worker is actually present");
                capWorkers.add(beaver);
            }
            world.setBlockState(secondPos, BeaverContent.FORAGE_CACHE.getDefaultState(), Block.NOTIFY_ALL);
            var second = (BeaverForageBlockEntity) world.getBlockEntity(secondPos);
            BlockPos secondWater =
                    BeaverForageBlockEntity.findWater(world, secondPos, BeaverForageBlockEntity.WATER_RADIUS);
            c.assertTrue(secondWater != null, "The second population-cap cache has an actual water entrance");
            c.assertTrue(
                    BeaverRiverConditionGameTests.awaitCondition(c, secondWater).good(),
                    "The second cache has independently current Good habitat");
            int before = world.getEntitiesByClass(
                            BeaverEntity.class, new Box(secondWater).expand(64, 16, 64), e -> e.isAlive())
                    .size();
            c.assertTrue(before >= cap, "The test fills the configured local population cap");
            c.assertFalse(
                    second.tryRecruit(world), "A Good river still respects the configured local population limit");
            c.assertTrue(
                    !world.getBlockState(secondPos).get(BeaverForageBlock.SPENT)
                            && world.getEntitiesByClass(
                                                    BeaverEntity.class,
                                                    new Box(secondWater).expand(64, 16, 64),
                                                    e -> e.isAlive())
                                            .size()
                                    == before,
                    "A capped arrival leaves the second cache unspent and never adds more beavers");
            c.complete();
        } finally {
            capWorkers.forEach(BeaverEntity::discard);
            world.setBlockState(secondPos, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_retreat",
            skyAccess = true,
            tickLimit = 180)
    public void injuredBeaverUsesProductionNavigationToReachWater(TestContext c) {
        habitat(c);
        tree(c);
        var world = c.getWorld();
        BeaverEntity beaver = c.spawnEntity(BeaverContent.BEAVER, 18.5f, 3, 19.5f);
        beaver.setHealth(5);
        double initial = beaver.getPos()
                .squaredDistanceTo(c.getAbsolutePos(new BlockPos(18, 2, 23)).toBottomCenterPos());
        c.runAtTick(120, () -> {
            c.assertTrue(
                    beaver.activity() == BeaverEntity.FLEEING, "Low health must prioritise retreat over construction");
            c.assertTrue(
                    beaver.isTouchingWater()
                            || beaver.getPos()
                                            .squaredDistanceTo(c.getAbsolutePos(new BlockPos(18, 2, 23))
                                                    .toBottomCenterPos())
                                    < initial * .6,
                    "The production amphibious navigation must physically approach water");
            c.complete();
        });
    }
}
