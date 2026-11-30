package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.GnawedLogBlock;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;

/** Real early-access excavation must unlock a staging route without bypassing tree-before-placement rules. */
public final class BeaverPreparationAccessGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_preparation_safe_cut",
            skyAccess = true,
            tickLimit = 40)
    public void approvedNaturalSoilCanBeCutBeforeThePileWhileARealFootprintTreeStillBlocksBankPlacement(
            TestContext context) {
        prepare(context);
        var world = context.getWorld();
        BlockPos cut = context.getAbsolutePos(new BlockPos(9, 3, 10));
        BlockPos bank = cut.east(3), root = context.getAbsolutePos(new BlockPos(23, 3, 21));
        tree(context, root);
        world.setBlockState(cut, Blocks.DIRT.getDefaultState(), FLAGS);
        var colony = colony(context, cut, bank, root, BeaverEngineering.WorkKind.BANK);
        var data = BeaverEngineering.state(world);
        var worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "The access cut receives an actual living beaver");
        worker.refreshPositionAndAngles(cut.getX() - 1.5, cut.getY(), cut.getZ() + .5, 0, 0);
        try {
            scan(context, colony);
            context.assertTrue(
                    colony.clearanceRoots.contains(root.asLong()) && !BeaverColonyPreparation.ready(colony),
                    "A real natural tree intersecting later work is still awaiting clearance");
            context.assertTrue(
                    BeaverEngineering.stockpile(world, colony.id) == null,
                    "No physical stockpile exists before the access cut");
            var offered = BeaverEngineering.nextWork(world, colony.id);
            context.assertTrue(
                    offered != null
                            && offered.kind() == BeaverEngineering.WorkKind.EXCAVATE
                            && offered.pos().equals(cut),
                    "The approved leading soil cut is offered despite the unfinished tree phase");
            context.assertTrue(
                    BeaverEngineering.work(world, colony.id, worker)
                            && world.getBlockState(cut).isAir()
                            && colony.workIndex == 1,
                    "The real executor removes that soil before staging without placing a block or spending nonexistent wood");
            context.assertTrue(
                    BeaverEngineering.nextWork(world, colony.id) == null
                            && !BeaverEngineering.work(world, colony.id, worker),
                    "The immediately following bank placement still waits for the footprint tree to fall");
            context.assertTrue(
                    world.getBlockState(bank).isAir()
                            && world.getBlockState(root).isOf(Blocks.OAK_LOG)
                            && BeaverEngineering.availableTimber(world, colony.id) == 0,
                    "Early access neither places construction nor damages the live tree nor invents timber");
            context.complete();
        } finally {
            worker.discard();
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_preparation_cleared_cut",
            skyAccess = true,
            tickLimit = 40)
    public void anAlreadyClearedCutAdvancesButTheFollowingDamWaitsUntilTheTreeIsActuallyFelled(TestContext context) {
        prepare(context);
        var world = context.getWorld();
        BlockPos cut = context.getAbsolutePos(new BlockPos(9, 3, 10));
        BlockPos dam = cut.east(3), root = context.getAbsolutePos(new BlockPos(23, 3, 21));
        tree(context, root);
        var colony = colony(context, cut, dam, root, BeaverEngineering.WorkKind.DAM);
        var data = BeaverEngineering.state(world);
        try {
            scan(context, colony);
            context.assertTrue(
                    world.getBlockState(cut).isAir()
                            && BeaverEngineering.stockpile(world, colony.id) == null
                            && colony.clearanceRoots.contains(root.asLong()),
                    "The approved cut is already empty while a real footprint tree and missing pile remain");
            context.assertTrue(
                    BeaverEngineering.nextWork(world, colony.id) == null && colony.workIndex == 1,
                    "AIR-to-AIR excavation advances exactly once, then stops at the gated dam job");
            context.assertTrue(
                    world.getBlockState(dam).isAir() && !BeaverColonyPreparation.ready(colony),
                    "Skipping an already cleared cut does not release construction");
            for (int n = 0; n < 4; n++)
                context.assertTrue(
                        GnawedLogBlock.gnaw(world, root), "The live tree receives its normal four branch gnaws");
            scan(context, colony);
            context.assertTrue(
                    BeaverEngineering.nextWork(world, colony.id) == null,
                    "Four gnaws still leave the tree-standing placement gate closed");
            context.assertTrue(GnawedLogBlock.gnaw(world, root), "The fifth real gnaw fells the tree");
            scan(context, colony);
            var offered = BeaverEngineering.nextWork(world, colony.id);
            context.assertTrue(
                    BeaverColonyPreparation.ready(colony)
                            && offered != null
                            && offered.pos().equals(dam),
                    "Only actual felling releases the next dam job; its separate stockpile cost still applies");
            context.assertTrue(
                    world.getBlockState(dam).isAir() && BeaverEngineering.stockpile(world, colony.id) == null,
                    "Completing clearance itself does not remotely construct a dam or staging pile");
            context.complete();
        } finally {
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_preparation_root_support",
            skyAccess = true,
            tickLimit = 40)
    public void aLeadingExcavationCannotUndercutTheLiveTreeStandingDirectlyAboveIt(TestContext context) {
        prepare(context);
        var world = context.getWorld();
        BlockPos root = context.getAbsolutePos(new BlockPos(19, 3, 19));
        tree(context, root);
        BlockPos cut = root.down(), bank = context.getAbsolutePos(new BlockPos(9, 3, 10));
        var colony = colony(context, cut, bank, root, BeaverEngineering.WorkKind.BANK);
        var data = BeaverEngineering.state(world);
        var worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "The support-cut fixture has a living worker");
        worker.refreshPositionAndAngles(cut.getX() - 1.5, cut.getY() + 1, cut.getZ() + .5, 0, 0);
        try {
            scan(context, colony);
            context.assertTrue(
                    colony.clearanceRoots.contains(root.asLong())
                            && BeaverEngineering.stockpile(world, colony.id) == null,
                    "The actual rooted tree still needs felling and has no staging pile");
            context.assertTrue(
                    BeaverEngineering.nextWork(world, colony.id) == null
                            && !BeaverEngineering.work(world, colony.id, worker),
                    "Early access refuses an otherwise natural-soil excavation beneath a living trunk");
            context.assertTrue(
                    colony.workIndex == 0
                            && world.getBlockState(cut).isOf(Blocks.DIRT)
                            && world.getBlockState(root).isOf(Blocks.OAK_LOG),
                    "The tree and its rooted support remain intact with no skipped work");
            context.complete();
        } finally {
            worker.discard();
            data.colonies.remove(colony.id);
        }
    }

    private static BeaverEngineeringState.Colony colony(
            TestContext context, BlockPos cut, BlockPos build, BlockPos root, BeaverEngineering.WorkKind kind) {
        var world = context.getWorld();
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), cut, null, world.getTime());
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        colony.work.add(new BeaverEngineering.WorkTarget(
                cut, BeaverEngineering.WorkKind.EXCAVATE, Blocks.AIR.getDefaultState()));
        colony.work.add(new BeaverEngineering.WorkTarget(
                build,
                kind,
                kind == BeaverEngineering.WorkKind.DAM
                        ? BeaverDamLayout.solidState(false)
                        : BeaverStructures.REINFORCED_MUD.getDefaultState()));
        colony.work.add(new BeaverEngineering.WorkTarget(
                root.up(2), BeaverEngineering.WorkKind.BANK, Blocks.AIR.getDefaultState()));
        BeaverEngineering.state(world).colonies.put(colony.id, colony);
        return colony;
    }

    private static void scan(TestContext context, BeaverEngineeringState.Colony colony) {
        for (int n = 0; n < 8; n++)
            BeaverColonyPreparation.step(context.getWorld(), BeaverEngineering.state(context.getWorld()), colony, 32);
    }

    private static void prepare(TestContext context) {
        for (int x = 4; x <= 29; x++)
            for (int z = 4; z <= 29; z++) {
                context.getWorld()
                        .setBlockState(
                                context.getAbsolutePos(new BlockPos(x, 2, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 3; y <= 30; y++)
                    context.getWorld()
                            .setBlockState(
                                    context.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
    }

    private static void tree(TestContext context, BlockPos root) {
        for (int y = 0; y < 4; y++)
            context.getWorld().setBlockState(root.up(y), Blocks.OAK_LOG.getDefaultState(), FLAGS);
        for (int x = -1; x <= 1; x++)
            for (int z = -1; z <= 1; z++)
                context.getWorld()
                        .setBlockState(
                                root.add(x, 4, z),
                                Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                                FLAGS);
    }
}
