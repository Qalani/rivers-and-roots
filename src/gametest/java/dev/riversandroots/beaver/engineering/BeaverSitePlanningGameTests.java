package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Regressions for real bank contours and usable homes, without prescribing a lodge coordinate. */
public final class BeaverSitePlanningGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "beaver_raised_bank_ai",
            skyAccess = true,
            tickLimit = 14000)
    public void workersBuildAndActuallyEnterALodgeOnRaisedSteppedNaturalBanks(TestContext context) {
        var world = context.getWorld();
        prepareBay(context, 6, false);
        BlockPos anchor = context.getAbsolutePos(new BlockPos(48, 2, 48));
        List<BlockPos> trees = new ArrayList<>();
        for (int[] location : new int[][] {{42, 48}, {54, 48}, {43, 54}, {53, 54}}) {
            int ground = bayGround(location[0], location[1], 6);
            BlockPos root = context.getAbsolutePos(new BlockPos(location[0], ground + 1, location[1]));
            trees.add(root);
            for (int y = 0; y < 4; y++) world.setBlockState(root.up(y), Blocks.OAK_LOG.getDefaultState(), FLAGS);
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++)
                    world.setBlockState(
                            root.add(dx, 4, dz),
                            Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                            FLAGS);
        }
        var colony = recruit(context, anchor);
        plan(context, colony);
        context.assertTrue(
                colony.work.stream().anyMatch(w -> w.state().isOf(BeaverStructures.LODGE)),
                "A raised riverbank receives an actual lodge construction job");
        context.assertTrue(
                colony.work.stream()
                                .filter(BeaverEngineering.WorkTarget::needsWood)
                                .count()
                        > 8,
                "The project requires real timber gathering beyond the workers' initial supply");
        List<BeaverEntity> workers = new ArrayList<>();
        for (int x : new int[] {47, 49}) {
            var beaver = BeaverContent.BEAVER.create(world);
            context.assertTrue(beaver != null, "A real worker is available");
            BlockPos p = context.getAbsolutePos(new BlockPos(x, 2, 49));
            beaver.refreshPositionAndAngles(p.getX() + .5, p.getY() + .4, p.getZ() + .5, 0, 0);
            beaver.setColony(colony.id);
            beaver.setPersistent();
            context.assertTrue(world.spawnEntity(beaver), "The live worker spawns");
            workers.add(beaver);
        }
        boolean[] recoveryStarted = {false};
        for (int at : new int[] {2000, 6000, 10000, 13000})
            context.runAtTick(at, () -> {
                System.out.println("RR_RAISED_BANK_AI tick=" + at + " phase=" + colony.phase + " work="
                        + colony.workIndex + "/" + colony.work.size()
                        + " lodge=" + colony.lodge.subtract(anchor).toShortString() + " workers="
                        + workers.stream()
                                .map(b -> b.getPos().subtract(Vec3d.of(anchor)) + "/wood=" + b.materials()
                                        + "/activity=" + b.activity() + "/goal=" + b.destination())
                                .toList());
            });
        context.addInstantFinalTask(() -> {
            String details = "phase=" + colony.phase + ", notice=" + colony.notice + ", work=" + colony.workIndex + "/"
                    + colony.work.size() + ", lodge="
                    + colony.lodge.subtract(anchor).toShortString();
            context.assertTrue(
                    colony.phase == BeaverEngineeringState.Phase.ESTABLISHED,
                    "Actual AI must finish the raised-bank project: " + details);
            context.assertTrue(
                    world.getBlockState(colony.lodge).isOf(BeaverStructures.LODGE)
                            && colony.workIndex == colony.work.size(),
                    "Workers construct every issued part, including their hollow lodge");
            context.assertTrue(
                    colony.fill.isEmpty() || !colony.addedWater.isEmpty(),
                    "A plan with new pool cells holds actual added water; a valid existing-pool option may keep its level");
            context.assertTrue(
                    trees.stream()
                            .anyMatch(p -> world.getBlockState(p).isOf(BeaverContent.GNAWED_LOG)
                                    || world.getBlockState(p.up()).isOf(BeaverContent.GNAWED_LOG)),
                    "Natural trees supplied real construction timber");
            context.assertTrue(
                    workers.stream().allMatch(BeaverEntity::isAlive), "Both workers survive building their new home");
            BeaverEntity resident = workers.getFirst();
            if (!recoveryStarted[0]) {
                resident.setHealth(1);
                recoveryStarted[0] = true;
            }
            double dx = resident.getX() - colony.lodge.getX() - .5, dz = resident.getZ() - colony.lodge.getZ() - .5;
            context.assertTrue(
                    dx * dx + dz * dz < .22 * .22
                            && resident.getY() >= colony.lodge.getY()
                            && resident.getY() < colony.lodge.getY() + .2,
                    "A worker must reach its own completed chamber using ordinary AI: actual=" + resident.getPos()
                            + ", " + details);
            context.assertTrue(
                    resident.activity() == BeaverEntity.RESTING
                            && resident.getHealth() > 1
                            && world.isSpaceEmpty(resident),
                    "The reachable home supports real sheltered rest and recovery");
            workers.forEach(BeaverEntity::discard);
            colony.phase = BeaverEngineeringState.Phase.ABANDONED;
        });
    }

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "beaver_vegetated_bank",
            skyAccess = true,
            tickLimit = 100)
    public void replaceableTallGrassDoesNotMakeAnOtherwiseUsableNaturalBankUnsuitable(TestContext context) {
        prepareBay(context, 4, true);
        var world = context.getWorld();
        var colony = recruit(context, context.getAbsolutePos(new BlockPos(48, 2, 48)));
        plan(context, colony);
        for (var work : colony.work)
            context.assertTrue(
                    !world.getBlockState(work.pos()).isSolidBlock(world, work.pos()),
                    "A lodge on this gentle bank does not require deleting solid natural terrain");
        for (var work : colony.work) world.setBlockState(work.pos(), work.state(), FLAGS);
        var resident = BeaverContent.BEAVER.create(world);
        context.assertTrue(resident != null, "A real beaver has its ordinary collision box");
        resident.refreshPositionAndAngles(
                colony.lodge.getX() + .5, colony.lodge.getY() + 1.0 / 16, colony.lodge.getZ() + .5, 0, 0);
        context.assertTrue(
                world.getBlockState(colony.lodge).isOf(BeaverStructures.LODGE) && world.isSpaceEmpty(resident),
                "The vegetated bank plan produces a physical hollow chamber that fits its resident");
        resident.discard();
        colony.phase = BeaverEngineeringState.Phase.ABANDONED;
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "beaver_alternate_bank",
            skyAccess = true,
            tickLimit = 100)
    public void NaturalTreeClustersLeaveOtherShorelineSitesAvailable(TestContext context) {
        prepareBay(context, 4, false);
        var world = context.getWorld();
        // Broad groves occupy both mid-bay shoulders, while lower and upper shorelines stay open.
        Set<BlockPos> trunks = new HashSet<>();
        for (int x = 29; x <= 67; x++)
            for (int z = 30; z <= 39; z++)
                if ((x <= 40 || x >= 59) && (x + z) % 3 == 0) {
                    int ground = bayGround(x, z, 4);
                    BlockPos root = context.getAbsolutePos(new BlockPos(x, ground + 1, z));
                    trunks.add(root);
                    for (int y = 0; y < 4; y++)
                        world.setBlockState(root.up(y), Blocks.OAK_LOG.getDefaultState(), FLAGS);
                }
        var colony = recruit(context, context.getAbsolutePos(new BlockPos(48, 2, 48)));
        plan(context, colony);
        context.assertTrue(
                colony.work.stream().noneMatch(w -> trunks.contains(w.pos())),
                "A valid alternative lodge location preserves the natural trunk obstructions");
        context.assertTrue(
                colony.work.stream().anyMatch(w -> w.state().isOf(BeaverStructures.LODGE)),
                "A crowded patch does not condemn the entire connected river bank");
        colony.phase = BeaverEngineeringState.Phase.ABANDONED;
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "beaver_protected_bank_sites",
            skyAccess = true,
            tickLimit = 100)
    public void APlayerBuiltWaterfrontIsStillRejectedAndNeverProposedForDemolition(TestContext context) {
        prepareBay(context, 4, false);
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        Set<BlockPos> protectedBlocks = new HashSet<>();
        for (int x = 0; x <= 95; x++)
            for (int z = 0; z <= 47; z++)
                if (!bayWater(x, z)) {
                    int ground = bayGround(x, z, 4);
                    BlockPos p = context.getAbsolutePos(new BlockPos(x, ground, z));
                    world.setBlockState(p, Blocks.OAK_PLANKS.getDefaultState(), FLAGS);
                    data.playerPlaced.add(p.asLong());
                    protectedBlocks.add(p);
                }
        var colony = recruit(context, context.getAbsolutePos(new BlockPos(48, 2, 48)));
        BeaverPondPlanner planner = finish(world, colony);
        context.assertTrue(
                planner.done() && planner.failed(),
                "A fully constructed waterfront must remain unsuitable for autonomous engineering");
        context.assertTrue(
                colony.work.stream().noneMatch(w -> protectedBlocks.contains(w.pos())),
                "Rejected planning never schedules player construction for replacement");
        context.assertTrue(
                protectedBlocks.stream().allMatch(p -> world.getBlockState(p).isOf(Blocks.OAK_PLANKS)),
                "Every player-built bank block remains intact");
        protectedBlocks.forEach(p -> data.playerPlaced.remove(p.asLong()));
        colony.phase = BeaverEngineeringState.Phase.ABANDONED;
        context.complete();
    }

    private static BeaverEngineeringState.Colony recruit(TestContext context, BlockPos anchor) {
        var world = context.getWorld();
        for (int x = (anchor.getX() - 48) >> 4; x <= (anchor.getX() + 48) >> 4; x++)
            for (int z = (anchor.getZ() - 48) >> 4; z <= (anchor.getZ() + 48) >> 4; z++) world.getChunk(x, z);
        UUID id = BeaverEngineering.recruit(world, anchor, null);
        context.assertTrue(id != null, "The natural river admits a bounded planning job");
        return BeaverEngineering.state(world).colonies.get(id);
    }

    private static void plan(TestContext context, BeaverEngineeringState.Colony colony) {
        var planner = finish(context.getWorld(), colony);
        context.assertTrue(
                planner.done() && !planner.failed(),
                "The real bank contour must yield a usable plan: " + planner.reason());
    }

    private static BeaverPondPlanner finish(
            net.minecraft.server.world.ServerWorld world, BeaverEngineeringState.Colony colony) {
        var planner = new BeaverPondPlanner(world, colony);
        for (int n = 0; n < 1500 && !planner.done(); n++) planner.step(64);
        return planner;
    }

    private static void prepareBay(TestContext context, int plateau, boolean tallGrass) {
        var world = context.getWorld();
        for (int x = -1; x <= 96; x++)
            for (int z = -1; z <= 96; z++) {
                int ground = bayGround(x, z, plateau);
                boolean water = bayWater(x, z);
                for (int y = 1; y <= 9; y++) {
                    BlockState state = y <= ground
                            ? Blocks.DIRT.getDefaultState()
                            : water && y == 2 ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState();
                    world.setBlockState(context.getAbsolutePos(new BlockPos(x, y, z)), state, FLAGS);
                }
                if (tallGrass && !water) {
                    BlockPos p = context.getAbsolutePos(new BlockPos(x, ground + 1, z));
                    world.setBlockState(
                            p,
                            Blocks.TALL_GRASS
                                    .getDefaultState()
                                    .with(Properties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER),
                            FLAGS);
                    world.setBlockState(
                            p.up(),
                            Blocks.TALL_GRASS
                                    .getDefaultState()
                                    .with(Properties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER),
                            FLAGS);
                }
            }
    }

    private static boolean bayWater(int x, int z) {
        return x >= 46 && x <= 50 && z >= 28 || x >= 42 && x <= 57 && z >= 30 && z <= 40;
    }

    private static int bayGround(int x, int z, int plateau) {
        if (bayWater(x, z)) return 1;
        int distance = plateau;
        for (int dx = -plateau; dx <= plateau; dx++)
            for (int dz = -plateau; dz <= plateau; dz++)
                if (bayWater(x + dx, z + dz)) distance = Math.min(distance, Math.max(Math.abs(dx), Math.abs(dz)));
        return Math.min(plateau, distance + 1);
    }
}
