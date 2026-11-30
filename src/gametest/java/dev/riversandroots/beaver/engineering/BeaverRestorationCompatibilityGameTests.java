package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;

/** Restoration planting must help settlers, and a workable plan must not stall for want of timber. */
public final class BeaverRestorationCompatibilityGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_restoration_compatibility",
            skyAccess = true)
    public void plantedTreesAndRestoredSoilAreUsableButStructuralLogsStayProtected(TestContext context) {
        var world = context.getWorld();
        var player = context.createMockCreativeServerPlayerInWorld();
        BlockPos root = context.getAbsolutePos(new BlockPos(7, 3, 7));
        BlockPos built = context.getAbsolutePos(new BlockPos(20, 3, 7));
        BlockPos soil = context.getAbsolutePos(new BlockPos(7, 2, 20));
        try {
            world.setBlockState(root.down(), Blocks.DIRT.getDefaultState(), FLAGS);
            world.setBlockState(root, Blocks.OAK_SAPLING.getDefaultState(), FLAGS);
            BeaverEngineering.recordPlayerPlacement(world, player, root);
            growFixtureTree(context, root);
            context.assertTrue(
                    BeaverEngineering.canGnaw(world, root),
                    "A player-planted tree remains natural forage after the sapling grows");
            world.setBlockState(built.down(), Blocks.DIRT.getDefaultState(), FLAGS);
            growFixtureTree(context, built);
            BeaverEngineering.recordPlayerPlacement(world, player, built);
            context.assertFalse(
                    BeaverEngineering.canGnaw(world, built),
                    "A deliberately placed structural log is protected even under leaves");
            world.setBlockState(soil, Blocks.MUD.getDefaultState(), FLAGS);
            BeaverEngineering.recordPlayerPlacement(world, player, soil);
            context.assertFalse(
                    BeaverEngineering.knownPlayerBuild(world, soil), "Restored mud banks can be shaped by beavers");
            world.setBlockState(soil.east(), Blocks.OAK_PLANKS.getDefaultState(), FLAGS);
            context.assertTrue(
                    BeaverEngineering.knownPlayerBuild(world, soil),
                    "The same mud is protected when it supports a recognisable player building");
            var original = BeaverEngineering.state(world);
            var restored = BeaverEngineeringState.readNbt(
                    original.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager());
            context.assertTrue(
                    restored.plantedRoots.contains(root.asLong()), "Planted-tree provenance survives restart");
            context.assertTrue(
                    restored.placedLogs.contains(built.asLong()), "Structural-log provenance survives restart");
            context.assertFalse(
                    restored.placedLogs.contains(root.asLong()),
                    "A grown tree is not converted into a placed construction log on reload");
            context.complete();
        } finally {
            BeaverEngineering.recordPlayerBreak(world, root);
            BeaverEngineering.recordPlayerBreak(world, built);
            BeaverEngineering.recordPlayerBreak(world, soil);
            player.networkHandler.disconnect(
                    net.minecraft.text.Text.literal("Restoration compatibility fixture complete"));
        }
    }

    private static void growFixtureTree(TestContext context, BlockPos root) {
        for (int y = 0; y < 4; y++)
            context.getWorld().setBlockState(root.up(y), Blocks.OAK_LOG.getDefaultState(), FLAGS);
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                context.getWorld()
                        .setBlockState(
                                root.add(dx, 4, dz),
                                Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                                FLAGS);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_restoration_plant_clearance",
            skyAccess = true)
    public void restoredFlowersAndCaneCanBeClearedByActualColonyWork(TestContext context) {
        var world = context.getWorld();
        BlockPos water = context.getAbsolutePos(new BlockPos(12, 3, 12));
        BlockPos flowers = water.east(2), cane = water.south(2);
        var player = context.createMockPlayer(net.minecraft.world.GameMode.SURVIVAL);
        world.setBlockState(water, Blocks.WATER.getDefaultState(), FLAGS);
        world.setBlockState(cane.north(), Blocks.WATER.getDefaultState(), FLAGS);
        for (BlockPos p : java.util.List.of(flowers, cane))
            world.setBlockState(p.down(), Blocks.DIRT.getDefaultState(), FLAGS);
        world.setBlockState(flowers, Blocks.DANDELION.getDefaultState(), FLAGS);
        world.setBlockState(cane, Blocks.SUGAR_CANE.getDefaultState(), FLAGS);
        BeaverEngineering.recordPlayerPlacement(world, player, flowers);
        BeaverEngineering.recordPlayerPlacement(world, player, cane);
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), water, player.getUuid(), world.getTime());
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        for (BlockPos p : java.util.List.of(flowers, cane))
            colony.work.add(
                    new BeaverEngineering.WorkTarget(p, BeaverEngineering.WorkKind.BANK, Blocks.AIR.getDefaultState()));
        var data = BeaverEngineering.state(world);
        data.colonies.put(colony.id, colony);
        var worker = net.minecraft.entity.EntityType.PIG.create(world);
        context.assertTrue(worker != null, "Physical work fixture exists");
        worker.refreshPositionAndAngles(water.getX() + .5, water.getY() + .5, water.getZ() + .5, 0, 0);
        try {
            context.assertFalse(
                    BeaverEngineering.knownPlayerBuild(world, flowers)
                            || BeaverEngineering.knownPlayerBuild(world, cane),
                    "Planting flowers and cane for river quality does not turn them into protected structures");
            BeaverColonyPreparation.step(world, data, colony, 32);
            context.assertTrue(
                    BeaverColonyPreparation.ready(colony),
                    "The actual two-cell footprint has passed the new tree-clearance check");
            context.assertTrue(
                    BeaverEngineering.work(world, colony.id, worker),
                    "The real construction executor can clear dry habitat plants");
            context.assertTrue(
                    colony.workIndex == 2
                            && world.getBlockState(flowers).isAir()
                            && world.getBlockState(cane).isAir(),
                    "Both recorded planted cells were actually cleared in the ordered bank work");
            context.assertFalse(
                    data.playerPlaced.contains(flowers.asLong()) || data.playerPlaced.contains(cane.asLong()),
                    "Beaver replacements retire old planting records so later pond cleanup does not mistake them for newer player blocks");
            context.assertFalse(
                    BeaverEngineering.isLightVegetation(Blocks.OAK_LOG.getDefaultState())
                            || BeaverEngineering.isLightVegetation(Blocks.WATER.getDefaultState())
                            || BeaverEngineering.isLightVegetation(Blocks.BARREL.getDefaultState()),
                    "Light plant clearance excludes timber, fluid and block entities");
            world.setBlockState(flowers, Blocks.DANDELION.getDefaultState(), FLAGS);
            BeaverEngineering.recordPlayerPlacement(world, player, flowers);
            BlockPos dam = water.west(3);
            world.setBlockState(dam, BeaverStructures.DAM.getDefaultState(), FLAGS);
            colony.dam.add(dam.asLong());
            colony.fill.add(flowers.asLong());
            colony.phase = BeaverEngineeringState.Phase.FILLING;
            BeaverEngineering.fill(world, data, colony, 8);
            context.assertTrue(
                    world.getBlockState(flowers).isOf(BeaverStructures.POND_WATER)
                            && colony.addedWater.containsKey(flowers.asLong())
                            && !data.playerPlaced.contains(flowers.asLong()),
                    "Actual pond filling can replace a planted flower and records water ownership without a stale planting flag");
            colony.phase = BeaverEngineeringState.Phase.DRAINING;
            BeaverEngineering.drain(world, data, colony, 8);
            context.assertTrue(
                    world.getBlockState(flowers).isOf(Blocks.DANDELION) && colony.addedWater.isEmpty(),
                    "Recession restores the plant instead of leaving permanent water at an old player-planted position");
            context.complete();
        } finally {
            worker.discard();
            data.colonies.remove(colony.id);
            BeaverEngineering.recordPlayerBreak(world, flowers);
            BeaverEngineering.recordPlayerBreak(world, cane);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_driftwood_worker",
            skyAccess = true,
            tickLimit = 1200)
    public void ASettledWorkerCollectsRiverDriftwoodAndActuallyBuildsWithoutTrees(TestContext context) {
        var world = context.getWorld();
        BlockPos center = context.getAbsolutePos(new BlockPos(12, 3, 12));
        for (int dx = -5; dx <= 5; dx++)
            for (int dz = -5; dz <= 5; dz++) {
                world.setBlockState(center.add(dx, -1, dz), Blocks.DIRT.getDefaultState(), FLAGS);
                world.setBlockState(
                        center.add(dx, 0, dz),
                        (Math.abs(dx) < 5 && Math.abs(dz) < 5 ? Blocks.WATER : Blocks.DIRT).getDefaultState(),
                        FLAGS);
                for (int dy = 1; dy <= 5; dy++)
                    world.setBlockState(center.add(dx, dy, dz), Blocks.AIR.getDefaultState(), FLAGS);
            }
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), center, null, world.getTime());
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        colony.directionChosen = true;
        BlockPos target = center.east(2);
        colony.work.add(new BeaverEngineering.WorkTarget(
                target, BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState()));
        colony.dam.add(target.asLong());
        BeaverEngineering.state(world).colonies.put(colony.id, colony);
        BeaverEntity worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "Worker fixture exists");
        NbtCompound nbt = new NbtCompound();
        worker.writeCustomDataToNbt(nbt);
        nbt.putInt("Materials", 0);
        worker.readCustomDataFromNbt(nbt);
        worker.refreshPositionAndAngles(center.getX() + .5, center.getY() + .5, center.getZ() + .5, 0, 0);
        worker.setColony(colony.id);
        world.spawnEntity(worker);
        context.assertTrue(worker.materials() == 0, "The worker begins with no supplied construction material");
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    colony.workIndex == 1 && world.getBlockState(target).isOf(BeaverStructures.DAM),
                    "Real entity AI gathers, deposits driftwood, then builds: phase=" + colony.phase + ", wood="
                            + BeaverEngineering.availableTimber(world, colony.id)
                            + ", activity=" + worker.activity() + ", worker=" + worker.getPos() + ", pile="
                            + BeaverEngineering.stockpile(world, colony.id)
                            + ", planned=" + BeaverEngineering.plannedStockpile(world, colony.id) + ", goal="
                            + worker.destination()
                            + ", idle=" + worker.getNavigation().isIdle() + ", collision=" + worker.horizontalCollision
                            + ", target=" + worker.getMoveControl().getTargetX() + ","
                            + worker.getMoveControl().getTargetY() + ","
                            + worker.getMoveControl().getTargetZ());
            context.assertTrue(
                    BeaverEngineering.stockpile(world, colony.id) != null
                            && BeaverEngineering.availableTimber(world, colony.id) == 7,
                    "The eight gathered driftwood units reach the shared pile and construction consumes exactly one");
            context.assertTrue(
                    worker.materials() == 0 && !worker.haulingTimber() && !worker.carryingBranch(),
                    "The worker has no private construction reserve or stale carried log after placing its block");
            context.assertTrue(worker.isAlive(), "The worker remains alive after gathering and building");
            worker.discard();
            BeaverEngineering.state(world).colonies.remove(colony.id);
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_adaptive_save", skyAccess = true)
    public void selectedEntranceDeepFootingsAndLargerBoundaryPersistWithoutLosingWork(TestContext context) {
        var world = context.getWorld();
        var state = new BeaverEngineeringState();
        BlockPos anchor = context.getAbsolutePos(new BlockPos(12, 20, 12));
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, UUID.randomUUID(), world.getTime());
        colony.forage = anchor.east(7);
        colony.entrance = anchor.south(3);
        colony.surfaceY = anchor.getY() + 1;
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        colony.work.add(new BeaverEngineering.WorkTarget(
                anchor.down(10), BeaverEngineering.WorkKind.BANK, Blocks.MUD.getDefaultState()));
        for (int x = -20; x <= 20; x++)
            for (int z = -20; z <= 20; z++)
                colony.boundary.add(anchor.add(x, -8, z).asLong());
        state.colonies.put(colony.id, colony);
        var copy = BeaverEngineeringState.readNbt(
                        state.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager())
                .colonies
                .get(colony.id);
        context.assertTrue(
                copy != null && copy.forage.equals(colony.forage) && copy.entrance.equals(colony.entrance),
                "The selected water entrance and forage position survive restart");
        context.assertTrue(
                copy.work.equals(colony.work) && copy.boundary.equals(colony.boundary),
                "Deep repairs and all 1,681 retaining-boundary cells survive restart intact");
        context.assertTrue(
                copy.surfaceY == colony.surfaceY && copy.phase == BeaverEngineeringState.Phase.BUILDING,
                "Reload retains the committed compact pool and construction phase");
        context.complete();
    }
}
