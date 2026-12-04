package dev.riversandroots.test;

import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.entity.HeronPopulation;
import dev.riversandroots.entity.ModEntities;
import dev.riversandroots.entity.WhiteTailedEagleEntity;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.item.Items;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

/** The white-tailed eagle takes surplus herons, and only those, then feeds on the bank. */
public final class WhiteTailedEagleGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static void set(TestContext c, int x, int y, int z, BlockState state) {
        c.getWorld().setBlockState(c.getAbsolutePos(new BlockPos(x, y, z)), state, FLAGS);
    }

    /** A shallow pond in grassland, open to the sky. */
    private static void pond(TestContext c) {
        c.setTime(6000);
        c.getWorld().resetWeather();
        for (int x = 4; x <= 27; x++)
            for (int z = 4; z <= 27; z++) {
                set(c, x, 1, z, Blocks.DIRT.getDefaultState());
                boolean water = x >= 13 && x <= 18 && z >= 13 && z <= 18;
                set(c, x, 2, z, water ? Blocks.WATER.getDefaultState() : Blocks.GRASS_BLOCK.getDefaultState());
                for (int y = 3; y <= 11; y++) set(c, x, y, z, Blocks.AIR.getDefaultState());
            }
    }

    /** A heron that stands still, so only the eagle decides what happens to it. */
    private static HeronEntity heron(TestContext c, int x, int z) {
        HeronEntity bird = ModEntities.HERON.create(c.getWorld());
        c.assertTrue(bird != null, "A heron is constructible");
        BlockPos feet = c.getAbsolutePos(new BlockPos(x, 2, z));
        bird.refreshPositionAndAngles(feet.getX() + .5, feet.getY(), feet.getZ() + .5, 0, 0);
        bird.setAiDisabled(true);
        c.getWorld().spawnEntity(bird);
        return bird;
    }

    private static WhiteTailedEagleEntity eagle(TestContext c) {
        WhiteTailedEagleEntity eagle = ModEntities.WHITE_TAILED_EAGLE.create(c.getWorld());
        c.assertTrue(eagle != null, "An eagle is constructible");
        BlockPos high = c.getAbsolutePos(new BlockPos(10, 9, 10));
        eagle.refreshPositionAndAngles(high.getX() + .5, high.getY(), high.getZ() + .5, 0, 0);
        eagle.settle(c.getAbsolutePos(new BlockPos(15, 2, 15)));
        eagle.initialize(c.getWorld(), c.getWorld().getLocalDifficulty(high), SpawnReason.SPAWN_EGG, null);
        c.getWorld().spawnEntity(eagle);
        return eagle;
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "eagle_hunt", skyAccess = true, tickLimit = 400)
    public void anEagleStrikesTheSurplusHeronDeadAndFeedsOnTheBank(TestContext c) {
        pond(c);
        int cap = HeronPopulation.neighbourhoodCap();
        List<HeronEntity> residents = new ArrayList<>();
        for (int i = 0; i < cap; i++) residents.add(heron(c, 13 + i, 14));
        HeronEntity[] late = {null};
        WhiteTailedEagleEntity[] eagle = {null};
        boolean[] fed = {false};
        c.runAtTick(5, () -> {
            for (HeronEntity bird : residents)
                c.assertFalse(WhiteTailedEagleEntity.isPrey(bird), "A river at its cap gives the eagle nothing");
        });
        c.runAtTick(10, () -> {
            // Arriving after the residents, this bird is one more than the river holds.
            late[0] = heron(c, 17, 17);
            eagle[0] = eagle(c);
        });
        c.runAtTick(
                14,
                () -> c.assertTrue(
                        WhiteTailedEagleEntity.isPrey(late[0]),
                        "The heron over the cap is the one the eagle may take"));
        c.runAtEveryTick(() -> fed[0] |= eagle[0] != null && eagle[0].is(WhiteTailedEagleEntity.Mode.FEEDING));
        c.runAtTick(380, () -> {
            c.assertTrue(
                    late[0].isRemoved() && late[0].getRemovalReason() == Entity.RemovalReason.KILLED,
                    "The surplus heron is struck dead: " + late[0].getRemovalReason() + ", eagle " + eagle[0].mode());
            c.assertTrue(residents.stream().allMatch(HeronEntity::isAlive), "Every heron the river holds is spared");
            c.assertTrue(eagle[0].isAlive() && eagle[0].resting(), "Having fed, the eagle rests from hunting");
            c.assertTrue(fed[0], "It went down to feed after the kill");
            BlockPos min = c.getAbsolutePos(new BlockPos(0, 0, 0)), max = c.getAbsolutePos(new BlockPos(32, 12, 32));
            c.assertTrue(
                    !c.getWorld()
                            .getEntitiesByClass(
                                    ItemEntity.class,
                                    new Box(min.toCenterPos(), max.toCenterPos()),
                                    item -> item.getStack().isOf(Items.FEATHER))
                            .isEmpty(),
                    "A feather or two is left where it struck");
            c.complete();
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "eagle_spare", skyAccess = true, tickLimit = 260)
    public void anEagleLeavesARiverWithinItsCapAloneAndFliesOffWhenHurt(TestContext c) {
        pond(c);
        int cap = HeronPopulation.neighbourhoodCap();
        List<HeronEntity> residents = new ArrayList<>();
        for (int i = 0; i < cap; i++) residents.add(heron(c, 13 + i, 14));
        WhiteTailedEagleEntity[] eagle = {null};
        boolean[] hunted = {false};
        c.runAtTick(5, () -> eagle[0] = eagle(c));
        c.runAtEveryTick(() -> hunted[0] |= eagle[0] != null
                && (eagle[0].is(WhiteTailedEagleEntity.Mode.HUNTING)
                        || eagle[0].is(WhiteTailedEagleEntity.Mode.DIVING)));
        c.runAtTick(200, () -> {
            c.assertTrue(residents.stream().allMatch(HeronEntity::isAlive), "No heron is taken while there is room");
            c.assertFalse(hunted[0], "The eagle never even starts a hunt");
            c.assertTrue(eagle[0].mode().airborne(), "It keeps circling over the river");
            var player = c.createMockCreativeServerPlayerInWorld();
            try {
                eagle[0].damage(c.getWorld().getDamageSources().playerAttack(player), 1);
                c.assertTrue(eagle[0].is(WhiteTailedEagleEntity.Mode.FLEEING), "Hurt, it flies off");
            } finally {
                c.getWorld().getServer().getPlayerManager().remove(player);
            }
            c.complete();
        });
    }
}
