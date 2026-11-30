package dev.riversandroots.test;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverTreeFelling;
import dev.riversandroots.beaver.FallingTimberEntity;
import dev.riversandroots.beaver.GnawedLogBlock;
import dev.riversandroots.beaver.engineering.BeaverEngineering;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.entity.ItemEntity;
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

/** Real source blocks, falling entities, finite loot and persisted state; no simulated gnaw counters. */
public final class BeaverTreeFellingGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private static BlockPos tree(TestContext c) {
        var w = c.getWorld();
        BlockPos root = c.getAbsolutePos(new BlockPos(24, 3, 24));
        for (int x = -10; x <= 10; x++)
            for (int z = -10; z <= 10; z++) {
                w.setBlockState(root.add(x, -1, z), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 0; y < 30; y++) w.setBlockState(root.add(x, y, z), Blocks.AIR.getDefaultState(), FLAGS);
            }
        for (int y = 0; y < 5; y++) w.setBlockState(root.up(y), Blocks.BIRCH_LOG.getDefaultState(), FLAGS);
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                if (x != 0 || z != 0)
                    w.setBlockState(
                            root.add(x, 4, z),
                            Blocks.BIRCH_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                            FLAGS);
        return root;
    }

    private static void four(TestContext c, BlockPos root) {
        for (int gnaw = 1; gnaw <= 4; gnaw++) {
            c.assertTrue(
                    GnawedLogBlock.gnaw(c.getWorld(), root),
                    "Gnaw " + gnaw + " must succeed while the rooted tree remains standing");
            c.assertTrue(
                    c.getWorld().getBlockState(root).isOf(BeaverContent.GNAWED_LOG)
                            && c.getWorld().getBlockState(root).get(GnawedLogBlock.STAGE) == gnaw,
                    "The real block must store exactly the completed gnaw count " + gnaw);
        }
    }

    private static List<FallingTimberEntity> falling(TestContext c, BlockPos root) {
        return c.getWorld().getEntitiesByClass(FallingTimberEntity.class, new Box(root).expand(40), e -> e.isAlive());
    }

    private static int woodItems(TestContext c, BlockPos root) {
        return c
                .getWorld()
                .getEntitiesByClass(
                        ItemEntity.class,
                        new Box(root).expand(40),
                        e -> e.getStack().isOf(Items.BIRCH_LOG) || e.getStack().isOf(Items.STRIPPED_BIRCH_LOG))
                .stream()
                .mapToInt(e -> e.getStack().getCount())
                .sum();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_five_gnaws",
            skyAccess = true,
            tickLimit = 70)
    public void fourCollectibleGnawsThenFifthAnimatesWholeTreeAndDropsEachLogOnce(TestContext c) {
        BlockPos root = tree(c);
        var world = c.getWorld();
        var player = c.createMockPlayer(GameMode.SURVIVAL);
        var hit = new BlockHitResult(Vec3d.ofCenter(root), Direction.NORTH, root, false);
        for (int n = 1; n <= 4; n++) {
            c.assertTrue(
                    GnawedLogBlock.gnaw(world, root), "The first four gnaws cut a branch without felling the trunk");
            c.assertTrue(
                    world.getBlockState(root).get(GnawedLogBlock.STAGE) == n
                            && world.getBlockState(root.up(4)).isOf(Blocks.BIRCH_LOG),
                    "The fourth gnaw still leaves the actual tree upright");
            world.getBlockState(root).onUse(world, player, hit);
            world.getBlockState(root).onUse(world, player, hit);
            c.assertTrue(
                    player.getInventory().count(BeaverContent.TOOTH_FRAGMENT) == n,
                    "Each fresh cut exposes at most one collectible fragment");
        }
        c.assertTrue(
                falling(c, root).isEmpty() && woodItems(c, root) == 0,
                "The first four gnaws never create fallen trunk entities or wood drops");
        c.assertTrue(GnawedLogBlock.gnaw(world, root), "The fifth gnaw commits a real bounded tree fall");
        c.assertTrue(
                world.getBlockState(root).isAir()
                        && world.getBlockState(root.up(4)).isAir(),
                "Felling removes both the gnawed base and the upper connected trunk");
        List<FallingTimberEntity> parts = falling(c, root);
        c.assertTrue(
                parts.size() > 5
                        && parts.stream()
                                        .filter(e -> e.timberState().isIn(net.minecraft.registry.tag.BlockTags.LOGS))
                                        .count()
                                == 5,
                "Both all five trunk blocks and the eligible canopy are represented by actual falling display entities");
        c.assertTrue(woodItems(c, root) == 0, "Ordinary wood loot waits for the fall animation to finish");
        c.assertFalse(
                GnawedLogBlock.gnaw(world, root),
                "An empty felled position cannot produce another branch or second tree");
        Vec3d initial = parts.stream()
                .filter(e -> e.timberState().isOf(Blocks.BIRCH_LOG))
                .findFirst()
                .orElseThrow()
                .partCenter();
        c.runAtTick(12, () -> {
            c.assertTrue(
                    falling(c, root).stream()
                            .allMatch(e -> e.fallTicks() > 0 && e.fallTicks() < FallingTimberEntity.FALL_DURATION),
                    "The production entities advance their finite animation during normal world ticks");
            c.assertTrue(
                    parts.stream()
                                    .filter(e -> e.timberState().isOf(Blocks.BIRCH_LOG))
                                    .findFirst()
                                    .orElseThrow()
                                    .partCenter()
                                    .distanceTo(initial)
                            > .1,
                    "An upper log physically follows the falling arc rather than remaining an upright static display");
        });
        c.runAtTick(42, () -> {
            c.assertTrue(
                    falling(c, root).isEmpty(), "All falling visuals clean themselves up after their bounded lifetime");
            c.assertTrue(
                    woodItems(c, root) == 5,
                    "Each of the five removed trunk blocks produces exactly one ordinary wood item");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_felling_reload",
            skyAccess = true,
            tickLimit = 70)
    public void midFallSaveReloadRetainsPoseCountdownAndPendingLootExactlyOnce(TestContext c) {
        BlockPos root = tree(c);
        four(c, root);
        c.assertTrue(GnawedLogBlock.gnaw(c.getWorld(), root), "A fifth gnaw starts the save fixture");
        c.runAtTick(10, () -> {
            for (FallingTimberEntity original : new ArrayList<>(falling(c, root))) {
                NbtCompound nbt = new NbtCompound();
                original.writeCustomDataToNbt(nbt);
                Vec3d position = original.getPos();
                int elapsed = original.fallTicks(), loot = original.pendingItemCount();
                Vec3d arc = original.partCenter();
                original.discard();
                var loaded = BeaverContent.FALLING_TIMBER.create(c.getWorld());
                c.assertTrue(loaded != null, "Falling timber remains registered and constructible after reload");
                loaded.setPosition(position);
                loaded.readCustomDataFromNbt(nbt);
                c.assertTrue(
                        loaded.fallTicks() == elapsed
                                && loaded.pendingItemCount() == loot
                                && loaded.partCenter().squaredDistanceTo(arc) < .0001,
                        "Reload retains the actual mid-fall pose, elapsed time and undelivered loot");
                c.assertTrue(
                        c.getWorld().spawnEntity(loaded), "The restored display entity is present in the real world");
            }
        });
        c.runAtTick(42, () -> {
            c.assertTrue(
                    falling(c, root).isEmpty(),
                    "Reload resumes the remaining lifetime instead of leaving permanent displays");
            c.assertTrue(
                    woodItems(c, root) == 5,
                    "Saving in flight neither loses timber nor duplicates the original log loot");
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_felling_second_log",
            skyAccess = true,
            tickLimit = 60)
    public void secondLogGnawLeavesOneRootStumpAndPreservesPlacedCanopy(TestContext c) {
        BlockPos root = tree(c), cut = root.up(), leaf = root.add(1, 4, 0);
        var world = c.getWorld();
        var player = c.createMockPlayer(GameMode.SURVIVAL);
        BeaverEngineering.recordPlayerPlacement(world, player, leaf);
        four(c, cut);
        c.assertTrue(
                GnawedLogBlock.gnaw(world, cut), "The fifth gnaw on the second log also fells the tree above its cut");
        c.assertTrue(
                world.getBlockState(root).isOf(Blocks.BIRCH_LOG),
                "The rooted block below a second-height cut remains a stump");
        c.assertTrue(
                world.getBlockState(cut).isAir()
                        && world.getBlockState(root.up(4)).isAir(),
                "Every trunk block above the cut belongs to the fall");
        c.assertTrue(
                world.getBlockState(leaf).isOf(Blocks.BIRCH_LEAVES),
                "Recorded player canopy is preserved rather than hidden inside the falling tree");
        c.runAtTick(42, () -> {
            c.assertTrue(
                    woodItems(c, root) == 4 && falling(c, root).isEmpty(),
                    "Only the four removed logs are dropped, once");
            BeaverEngineering.recordPlayerBreak(world, leaf);
            c.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_felling_protected_tree",
            skyAccess = true,
            tickLimit = 30)
    public void protectedUpperTimberOrConnectedSecondRootRejectsTheWholeFall(TestContext c) {
        BlockPos root = tree(c);
        var world = c.getWorld();
        for (int y = 5; y <= 12; y++) world.setBlockState(root.up(y), Blocks.BIRCH_LOG.getDefaultState(), FLAGS);
        four(c, root);
        var player = c.createMockPlayer(GameMode.SURVIVAL);
        BeaverEngineering.recordPlayerPlacement(world, player, root.up(12));
        c.assertFalse(
                GnawedLogBlock.gnaw(world, root),
                "An explicitly placed upper trunk outside the ordinary root scan prevents the entire tree fall");
        c.assertTrue(
                world.getBlockState(root).get(GnawedLogBlock.STAGE) == 4
                        && world.getBlockState(root.up(11)).isOf(Blocks.BIRCH_LOG)
                        && falling(c, root).isEmpty(),
                "A protected tree keeps its fourth cut and all real upper blocks, without partial removal or ghost displays");
        BeaverEngineering.recordPlayerBreak(world, root.up(12));
        // Two rooted trees touch through a branch, but are not one selectable tree.
        BlockPos neighbor = root.east(5);
        world.setBlockState(neighbor.down(), Blocks.DIRT.getDefaultState(), FLAGS);
        for (int y = 0; y <= 4; y++) world.setBlockState(neighbor.up(y), Blocks.BIRCH_LOG.getDefaultState(), FLAGS);
        for (int x = 1; x < 5; x++) world.setBlockState(root.add(x, 4, 0), Blocks.BIRCH_LOG.getDefaultState(), FLAGS);
        c.assertFalse(
                GnawedLogBlock.gnaw(world, root),
                "Touching branches must not let one fifth gnaw chain-fell a separately rooted neighbour");
        c.assertTrue(
                world.getBlockState(neighbor).isOf(Blocks.BIRCH_LOG)
                        && world.getBlockState(root).get(GnawedLogBlock.STAGE) == 4,
                "Both ambiguous trees remain standing when the complete fall cannot be isolated safely");
        c.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_felling_limits",
            skyAccess = true,
            tickLimit = 30)
    public void giantTrunkAndActiveVisualBudgetFailBeforeAnyTreeMutation(TestContext c) {
        BlockPos root = tree(c);
        var world = c.getWorld();
        for (int y = 5; y <= BeaverTreeFelling.MAX_HEIGHT + 1; y++)
            world.setBlockState(root.up(y), Blocks.BIRCH_LOG.getDefaultState(), FLAGS);
        four(c, root);
        c.assertFalse(GnawedLogBlock.gnaw(world, root), "A tree beyond the configured height bound is deferred whole");
        c.assertTrue(
                world.getBlockState(root).get(GnawedLogBlock.STAGE) == 4
                        && world.getBlockState(root.up(BeaverTreeFelling.MAX_HEIGHT + 1))
                                .isOf(Blocks.BIRCH_LOG),
                "The bounded collector never deletes the base of a tree it could not finish collecting");
        for (int y = 5; y <= BeaverTreeFelling.MAX_HEIGHT + 1; y++)
            world.setBlockState(root.up(y), Blocks.AIR.getDefaultState(), FLAGS);
        List<FallingTimberEntity> budget = new ArrayList<>();
        try {
            for (int n = 0; n < BeaverTreeFelling.MAX_ACTIVE_PARTS; n++) {
                var entity = BeaverContent.FALLING_TIMBER.create(world);
                c.assertTrue(entity != null, "The capacity fixture uses real registered entities");
                entity.setPosition(Vec3d.ofCenter(root));
                c.assertTrue(world.spawnEntity(entity), "Each budget fixture entity is present");
                budget.add(entity);
            }
            c.assertFalse(
                    GnawedLogBlock.gnaw(world, root),
                    "The per-world visual cap defers a new fall before spawning or removing anything");
            c.assertTrue(
                    world.getBlockState(root).get(GnawedLogBlock.STAGE) == 4
                            && world.getBlockState(root.up(4)).isOf(Blocks.BIRCH_LOG),
                    "Hitting a temporary effect budget does not erase the tree or spend its fifth cut");
        } finally {
            budget.forEach(FallingTimberEntity::discard);
        }
        c.assertTrue(
                GnawedLogBlock.gnaw(world, root),
                "The same fourth-cut tree can retry once transient visual capacity is available");
        falling(c, root).forEach(FallingTimberEntity::discard);
        c.complete();
    }
}
