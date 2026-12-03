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
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.SpawnReason;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/** Heron numbers level off: births stop when a stretch of river is full and the birds that came last move on. */
public final class HeronBalanceGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static void set(TestContext c, int x, int y, int z, BlockState state) {
        c.getWorld().setBlockState(c.getAbsolutePos(new BlockPos(x, y, z)), state, FLAGS);
    }

    /** A shallow pond on its own: no river leads anywhere, so a crowded bird has no free stretch to move on to. */
    private static void pond(TestContext c) {
        c.setTime(6000);
        c.getWorld().resetWeather();
        for (int x = 4; x <= 27; x++)
            for (int z = 4; z <= 27; z++) {
                set(c, x, 1, z, Blocks.DIRT.getDefaultState());
                boolean water = x >= 13 && x <= 18 && z >= 13 && z <= 18;
                set(c, x, 2, z, water ? Blocks.WATER.getDefaultState() : Blocks.GRASS_BLOCK.getDefaultState());
                for (int y = 3; y <= 9; y++) set(c, x, y, z, Blocks.AIR.getDefaultState());
            }
    }

    private static void river(TestContext c) {
        c.setTime(6000);
        c.getWorld().resetWeather();
        for (int x = 8; x <= 87; x++)
            for (int z = 39; z <= 53; z++) {
                set(c, x, 1, z, Blocks.DIRT.getDefaultState());
                set(
                        c,
                        x,
                        2,
                        z,
                        z >= 44 && z <= 48 ? Blocks.WATER.getDefaultState() : Blocks.GRASS_BLOCK.getDefaultState());
                for (int y = 3; y <= 9; y++) set(c, x, y, z, Blocks.AIR.getDefaultState());
            }
    }

    private static HeronEntity at(TestContext c, BlockPos feet, boolean inert) {
        HeronEntity bird = ModEntities.HERON.create(c.getWorld());
        c.assertTrue(bird != null, "A heron is constructible");
        bird.refreshPositionAndAngles(feet.getX() + .5, feet.getY(), feet.getZ() + .5, 0, 0);
        bird.setAiDisabled(inert);
        c.getWorld().spawnEntity(bird);
        return bird;
    }

    private static List<HeronEntity> herons(TestContext c) {
        BlockPos min = c.getAbsolutePos(new BlockPos(0, 0, 0)), max = c.getAbsolutePos(new BlockPos(32, 32, 32));
        return c.getWorld()
                .getEntitiesByClass(
                        HeronEntity.class, new Box(min.toCenterPos(), max.toCenterPos()), HeronEntity::isAlive);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_balance_crowd",
            skyAccess = true,
            tickLimit = 900)
    public void aCrowdedPondShedsItsLatestBirdsAndKeepsItsCap(TestContext c) {
        pond(c);
        int cap = HeronPopulation.neighbourhoodCap();
        List<HeronEntity> birds = new ArrayList<>();
        for (int i = 0; i < cap + 3; i++)
            birds.add(at(c, c.getAbsolutePos(new BlockPos(13 + i % 6, 2, 13 + 2 * (i / 6) + i % 2)), false));
        HeronEntity named = birds.get(cap + 2), placed = birds.get(cap + 1);
        named.setCustomName(Text.literal("Grey"));
        placed.initialize(
                c.getWorld(), c.getWorld().getLocalDifficulty(placed.getBlockPos()), SpawnReason.SPAWN_EGG, null);
        c.assertTrue(named.anchored() && placed.anchored(), "Named and egg-placed birds keep their place");
        c.assertFalse(birds.getFirst().anchored(), "An ordinary adult can be moved on");

        int[] fewest = {Integer.MAX_VALUE};
        c.runAtEveryTick(() -> fewest[0] = Math.min(fewest[0], herons(c).size()));
        c.runAtTick(800, () -> {
            List<HeronEntity> left = herons(c);
            c.assertTrue(left.size() == cap, "The pond settles at its cap of " + cap + ", not " + left.size());
            c.assertTrue(fewest[0] == cap, "Crowding moves birds on only down to the cap, never below it");
            c.assertTrue(named.isAlive() && placed.isAlive(), "Named and placed birds stay");
            for (HeronEntity bird : birds)
                if (!bird.isAlive())
                    c.assertTrue(
                            bird.getRemovalReason() == Entity.RemovalReason.DISCARDED,
                            "A surplus bird leaves the area; it is not killed");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "heron_balance_departure",
            skyAccess = true,
            tickLimit = 900)
    public void aWatchedSurplusHeronFliesAwayRatherThanVanishing(TestContext c) {
        pond(c);
        int cap = HeronPopulation.neighbourhoodCap();
        List<HeronEntity> residents = new ArrayList<>();
        for (int i = 0; i < cap; i++) residents.add(at(c, c.getAbsolutePos(new BlockPos(13 + i, 2, 13)), true));
        var player = c.createMockCreativeServerPlayerInWorld();
        player.setPosition(c.getAbsolutePos(new BlockPos(10, 3, 22)).toBottomCenterPos());
        HeronEntity[] late = {null};
        Vec3d[] start = {null}, previous = {null};
        boolean[] flew = {false};
        double[] largestStep = {0}, highest = {0};
        c.runAtTick(10, () -> {
            // Arriving after the residents, this bird is the one too many.
            late[0] = at(c, c.getAbsolutePos(new BlockPos(17, 2, 17)), false);
            start[0] = previous[0] = late[0].getPos();
        });
        c.runAtEveryTick(() -> {
            HeronEntity bird = late[0];
            if (bird == null || bird.isRemoved()) return;
            flew[0] |= bird.isFlying();
            if (bird.isFlying()) {
                largestStep[0] = Math.max(largestStep[0], bird.getPos().distanceTo(previous[0]));
                highest[0] = Math.max(highest[0], bird.getY() - start[0].y);
            }
            previous[0] = bird.getPos();
        });
        c.runAtTick(850, () -> {
            HeronEntity bird = late[0];
            try {
                c.assertTrue(
                        bird.isRemoved() && bird.getRemovalReason() == Entity.RemovalReason.DISCARDED,
                        "The surplus bird has left; departing=" + bird.isDeparting() + ", flew=" + flew[0]);
                c.assertTrue(flew[0] && highest[0] > 3, "In sight of a player it is seen to take off and climb away");
                c.assertTrue(largestStep[0] < .5, "It flies in ordinary steps, never jumping: " + largestStep[0]);
                c.assertTrue(
                        previous[0].horizontalLength() > 0
                                && previous[0].subtract(player.getPos()).horizontalLengthSquared()
                                        > start[0].subtract(player.getPos()).horizontalLengthSquared(),
                        "It flies away from the player");
                c.assertTrue(residents.stream().allMatch(HeronEntity::isAlive), "The settled birds stay");
            } finally {
                c.getWorld().getServer().getPlayerManager().remove(player);
            }
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "heron_balance_nesting",
            skyAccess = true,
            tickLimit = 40)
    public void nestingWaitsForRoomAndClutchesFitTheRiver(TestContext c) {
        river(c);
        BlockPos sample = c.getAbsolutePos(new BlockPos(28, 2, 46));
        BlockPos origin = new BlockPos(((sample.getX() >> 4) << 4) + 6, sample.getY(), sample.getZ());
        int bankZ = sample.getZ() + ((sample.getZ() & 15) >= 3 ? -3 : 3);
        HeronEntity a = at(c, origin, true), b = at(c, origin.east(), true);
        // A neighbour in the next chunk shares this stretch of river, though not the chunk.
        HeronEntity neighbour = at(c, origin.add(16, 0, 0), true);
        int cap = HeronPopulation.neighbourhoodCap();
        for (int i = 3; i < cap - 1; i++) at(c, origin.add(16, 0, i - 2), true);

        BlockPos home = new BlockPos(origin.getX(), sample.getY() + 1, bankZ);
        c.getWorld().setBlockState(home, Nesting.HERON_NEST.getDefaultState(), FLAGS);
        HeronNestBlockEntity nest = Nesting.nest(c.getWorld(), home);
        c.assertTrue(nest != null && nest.layClutch(a, b), "A pair nests while the river has room");
        c.assertTrue(
                c.getWorld().getBlockState(home).get(HeronNestBlock.EGGS) == 1,
                "With one place left on this stretch of river the clutch is a single egg");
        c.assertTrue(a.anchored() && b.anchored(), "Parents with eggs keep their place");
        c.assertFalse(neighbour.anchored(), "A bird with no family can be moved on");

        HeronEntity crowd = at(c, origin.add(18, 0, 0), true);
        BlockPos second = new BlockPos(origin.getX() + 16, sample.getY() + 1, bankZ);
        c.getWorld().setBlockState(second, Nesting.HERON_NEST.getDefaultState(), FLAGS);
        HeronNestBlockEntity full = Nesting.nest(c.getWorld(), second);
        c.assertTrue(
                !HeronPopulation.canAdd(c.getWorld(), second) && full != null && !full.layClutch(neighbour, crowd),
                "A full stretch of river lays no more eggs, even in a chunk with room");

        // One over the cap: exactly one bird without a family is surplus, and never a named one.
        HeronEntity extra = at(c, origin.add(17, 0, 1), true);
        extra.setCustomName(Text.literal("Stays"));
        List<HeronEntity> all =
                c.getWorld().getEntitiesByClass(HeronEntity.class, new Box(home).expand(24, 16, 24), e -> true);
        long surplus = all.stream().filter(HeronPopulation::surplus).count();
        c.assertTrue(
                surplus == all.size() - cap, "Every bird beyond the cap is surplus: " + surplus + " of " + all.size());
        c.assertTrue(
                !HeronPopulation.surplus(a) && !HeronPopulation.surplus(b) && !HeronPopulation.surplus(extra),
                "Parents and named birds are never surplus");

        // Egg-placed birds remember it through a save.
        HeronEntity egg = ModEntities.HERON.create(c.getWorld());
        egg.initialize(c.getWorld(), c.getWorld().getLocalDifficulty(origin), SpawnReason.DISPENSER, null);
        NbtCompound saved = new NbtCompound();
        egg.writeCustomDataToNbt(saved);
        HeronEntity loaded = ModEntities.HERON.create(c.getWorld());
        loaded.readCustomDataFromNbt(saved);
        c.assertTrue(saved.getBoolean("RRPlaced") && loaded.anchored(), "A placed bird stays placed after a reload");
        c.complete();
    }
}
