package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.content.RestorationContent;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Survey equipment is neutral to habitat planning, while actual strong blocks remain immutable. */
public final class BeaverMaterialProtectionGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_survey_equipment", skyAccess = true)
    public void actualSurveyTablePlacementIsNeutralAndOldPlacementRecordsDoNotPoisonTheBank(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos root = context.getAbsolutePos(new BlockPos(12, 3, 12)), table = root.east(2), soil = table.south();
        for (int dx = -4; dx <= 5; dx++)
            for (int dz = -4; dz <= 4; dz++) {
                world.setBlockState(root.add(dx, -1, dz), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int dy = 0; dy <= 7; dy++)
                    world.setBlockState(root.add(dx, dy, dz), Blocks.AIR.getDefaultState(), FLAGS);
            }
        for (int y = 0; y < 4; y++) world.setBlockState(root.up(y), Blocks.OAK_LOG.getDefaultState(), FLAGS);
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                world.setBlockState(
                        root.add(dx, 4, dz),
                        Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                        FLAGS);
        var player = context.createMockCreativeServerPlayerInWorld();
        var colony =
                new BeaverEngineeringState.Colony(UUID.randomUUID(), root.west(6), player.getUuid(), world.getTime());
        colony.phase = BeaverEngineeringState.Phase.ESTABLISHED;
        data.colonies.put(colony.id, colony);
        try {
            // Old metadata at a replaced cell must also be retired by real item placement.
            data.playerPlaced.add(table.asLong());
            data.placedLogs.add(table.asLong());
            player.refreshPositionAndAngles(table.getX() + .5, table.getY(), table.getZ() - 2, 0, 35);
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(RestorationContent.RIVER_SURVEY_TABLE));
            var result = player.getMainHandStack()
                    .useOnBlock(new ItemUsageContext(
                            player,
                            Hand.MAIN_HAND,
                            new BlockHitResult(
                                    Vec3d.ofCenter(table.down()).add(0, .5, 0), Direction.UP, table.down(), false)));
            context.assertTrue(
                    result.isAccepted() && world.getBlockState(table).isOf(RestorationContent.RIVER_SURVEY_TABLE),
                    "A real BlockItem placement creates the survey table and runs the placement mixin");
            context.assertFalse(
                    data.playerPlaced.contains(table.asLong())
                            || data.placedLogs.contains(table.asLong())
                            || data.plantedRoots.contains(table.asLong()),
                    "Survey equipment is absent from all player-construction provenance sets");
            context.assertTrue(
                    BeaverEngineering.shouldWarn(world, player.getUuid(), colony.id, world.getTime()),
                    "Placing an invulnerable table does not consume the habitat-damage warning cooldown");
            context.assertTrue(
                    BeaverEngineering.canGnaw(world, root),
                    "A table beside a natural tree no longer makes that tree a player building");
            world.setBlockState(soil, Blocks.MUD.getDefaultState(), FLAGS);
            BeaverEngineering.recordPlayerPlacement(world, player, soil);
            context.assertFalse(
                    BeaverEngineering.knownPlayerBuild(world, soil),
                    "Nearby restored mud is still workable beside the survey equipment");
            // Emulate a loaded pre-upgrade ledger without rewriting the table or its block entity.
            data.playerPlaced.add(table.asLong());
            data.placedLogs.add(table.asLong());
            context.assertFalse(
                    BeaverEngineering.knownPlayerBuild(world, table) || BeaverEngineering.wasPlayerPlaced(world, table),
                    "An existing table remains neutral even when a prior release recorded it as player construction");
            context.assertTrue(
                    BeaverEngineering.canGnaw(world, root) && !BeaverEngineering.knownPlayerBuild(world, soil),
                    "Stale table provenance cannot poison adjacent foraging or restoration soil");
            context.assertFalse(
                    BeaverEngineering.canAlterNaturalBlock(world, table, colony.id)
                            || BeaverEngineering.canFellTreePart(world, table),
                    "Neutral planning never grants permission to destroy the actual table");
            var saved = BeaverEngineeringState.readNbt(
                    data.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager());
            context.assertTrue(
                    saved.playerPlaced.contains(soil.asLong()),
                    "Ignoring survey equipment preserves unrelated placement records across save and reload");
            context.complete();
        } finally {
            data.colonies.remove(colony.id);
            BeaverEngineering.recordPlayerBreak(world, table);
            BeaverEngineering.recordPlayerBreak(world, soil);
            player.networkHandler.disconnect(Text.literal("Survey equipment fixture complete"));
        }
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_survey_table_plan",
            skyAccess = true,
            tickLimit = 200)
    public void surveyEquipmentAndTheRestoredSoilBesideItStillAllowAnActualColonyPlan(TestContext context) {
        var world = context.getWorld();
        BlockPos anchor = new BlockPos(4_730_000, 64, 4_730_000);
        BeaverPlanningLifecycleGameTests.prepareRiver(world, anchor);
        BlockPos table = anchor.east(8).north(6).up();
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        var data = BeaverEngineering.state(world);
        world.setBlockState(table, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), FLAGS);
        data.playerPlaced.add(table.asLong()); // A table already present when the old world is upgraded.
        for (int x = 5; x <= 8; x++) {
            BlockPos bank = anchor.east(x).north(6);
            BeaverEngineering.recordPlayerPlacement(world, player, bank);
            context.assertFalse(
                    BeaverEngineering.knownPlayerBuild(world, bank),
                    "Survey equipment must not turn restored bank soil into a protected building");
        }
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, null, world.getTime());
        colony.directionChosen = true;
        colony.upstream = Direction.NORTH;
        var planner = new BeaverSettlementPlanner(world, colony);
        try {
            for (int n = 0; n < 12000 && !planner.done(); n++) {
                int used = planner.step(37);
                context.assertTrue(used >= 0 && used <= 37, "Neutral table handling preserves bounded planning work");
            }
            context.assertTrue(
                    planner.done() && !planner.failed() && colony.phase == BeaverEngineeringState.Phase.BUILDING,
                    "A real planner commits a usable colony beside the old table and restored bank: "
                            + planner.reason());
            context.assertTrue(
                    !colony.work.isEmpty() && !colony.dam.isEmpty(),
                    "Acceptance contains actual construction jobs and a dam footprint");
            context.assertFalse(
                    colony.work.stream().anyMatch(w -> w.pos().equals(table)) || colony.fill.contains(table.asLong()),
                    "The actual table cell is never included in the work or pool footprint");
            context.assertTrue(
                    world.getBlockState(table).isOf(RestorationContent.RIVER_SURVEY_TABLE)
                            && world.getBlockEntity(table) != null,
                    "Planning preserves the physical workstation and its block entity");
            context.complete();
        } finally {
            BeaverEngineering.recordPlayerBreak(world, table);
            for (int x = 5; x <= 8; x++)
                BeaverEngineering.recordPlayerBreak(world, anchor.east(x).north(6));
        }
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_material_immunity", skyAccess = true)
    public void tablesAndStrongMaterialsSurviveEveryAutonomousMutationRoute(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos anchor = context.getAbsolutePos(new BlockPos(12, 3, 12)),
                target = anchor.east(2),
                dam = anchor.west(3);
        world.setBlockState(dam, BeaverStructures.DAM.getDefaultState(), FLAGS);
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, null, world.getTime());
        colony.dam.add(dam.asLong());
        colony.lastAccessClear = world.getTime() - 200;
        data.colonies.put(colony.id, colony);
        var worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "An actual supplied beaver exercises the production mutation executor");
        worker.setColony(colony.id);
        worker.receiveConstructionTimber(8);
        worker.refreshPositionAndAngles(anchor.getX() + .5, anchor.getY() + .5, anchor.getZ() + .5, 0, 0);
        try {
            for (Block block : List.of(
                    RestorationContent.RIVER_SURVEY_TABLE,
                    Blocks.OBSIDIAN,
                    Blocks.COBBLESTONE,
                    Blocks.NETHER_BRICK_FENCE,
                    Blocks.CHEST)) {
                BlockState original = block.getDefaultState();
                world.setBlockState(target, original, FLAGS);
                context.assertTrue(
                        BeaverEngineering.isProtectedMaterial(original),
                        "Protected material recognized independently of placement metadata: " + block);
                context.assertFalse(
                        BeaverEngineering.canFellTreePart(world, target)
                                || BeaverEngineering.canAlterNaturalBlock(world, target, colony.id),
                        "Tree harvesting and generic natural work both reject the protected material: " + block);
                for (var kind : BeaverEngineering.WorkKind.values()) {
                    colony.phase = BeaverEngineeringState.Phase.BUILDING;
                    colony.work.clear();
                    colony.workIndex = 0;
                    colony.work.add(new BeaverEngineering.WorkTarget(
                            target,
                            kind,
                            kind == BeaverEngineering.WorkKind.EXCAVATE
                                    ? Blocks.AIR.getDefaultState()
                                    : BeaverStructures.DAM.getDefaultState()));
                    colony.clearanceWorkSize = -1;
                    BeaverColonyPreparation.step(world, data, colony, 32);
                    context.assertFalse(
                            BeaverEngineering.work(world, colony.id, worker),
                            "No construction or excavation action replaces " + block + " through " + kind);
                    context.assertTrue(
                            world.getBlockState(target).equals(original),
                            "Rejected work preserves the exact original state");
                }
                colony.phase = BeaverEngineeringState.Phase.BUILDING;
                colony.work.clear();
                colony.workIndex = 0;
                colony.work.add(new BeaverEngineering.WorkTarget(
                        target.east(), BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState()));
                context.assertFalse(
                        BeaverEngineering.tryClearAccess(world, colony.id, worker, target, 12),
                        "Even repeated failed routes cannot clear protected material, including a high-resistance fence: "
                                + block);
                colony.phase = BeaverEngineeringState.Phase.FILLING;
                colony.fill.clear();
                colony.fill.add(target.asLong());
                colony.fillIndex = 0;
                BeaverEngineering.fill(world, data, colony, 8);
                context.assertTrue(
                        world.getBlockState(target).equals(original) && !colony.addedWater.containsKey(target.asLong()),
                        "Pond fill preserves the actual protected block and never acquires its ownership");
                colony.phase = BeaverEngineeringState.Phase.DRAINING;
                colony.addedWater.put(target.asLong(), Blocks.AIR.getDefaultState());
                BeaverEngineering.drain(world, data, colony, 8);
                context.assertTrue(
                        world.getBlockState(target).equals(original)
                                && colony.addedWater.isEmpty()
                                && colony.phase == BeaverEngineeringState.Phase.ABANDONED,
                        "A protected replacement of old pond water survives recession without trapping the colony in draining forever");
            }
            context.assertTrue(
                    !BeaverEngineering.isProtectedMaterial(Blocks.WATER.getDefaultState())
                            && !BeaverEngineering.isProtectedMaterial(BeaverStructures.POND_WATER.getDefaultState())
                            && !BeaverEngineering.isProtectedMaterial(Blocks.OAK_LOG.getDefaultState())
                            && !BeaverEngineering.isProtectedMaterial(Blocks.MUD.getDefaultState()),
                    "The material cutoff preserves water management, normal timber and mud engineering");
            context.assertFalse(
                    BeaverEngineering.isLightVegetation(Blocks.NETHER_BRICK_FENCE.getDefaultState())
                            || BeaverSettlementPlanner.canWork(
                                    new BeaverEngineering.WorkTarget(
                                            target, BeaverEngineering.WorkKind.BANK, Blocks.AIR.getDefaultState()),
                                    Blocks.NETHER_BRICK_FENCE.getDefaultState()),
                    "A real high-resistance fence is never classified as ordinary light bank clearance");
            context.complete();
        } finally {
            worker.discard();
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_felling_provenance", skyAccess = true)
    public void fellingProtectsPlacedLeavesAndStructuralLogsWithoutBlockingNaturalUpperTrunks(TestContext context) {
        var world = context.getWorld();
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        BlockPos trunk = context.getAbsolutePos(new BlockPos(8, 3, 8)),
                leaves = trunk.east(6),
                ordinary = trunk.south(6);
        world.setBlockState(trunk, Blocks.OAK_LOG.getDefaultState(), FLAGS);
        world.setBlockState(leaves, Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true), FLAGS);
        world.setBlockState(ordinary, Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true), FLAGS);
        BeaverEngineering.recordPlayerPlacement(world, player, leaves);
        try {
            context.assertTrue(
                    BeaverEngineering.canFellTreePart(world, trunk),
                    "A natural upper trunk is allowed without pretending it is a separate rooted gnaw position");
            context.assertTrue(
                    BeaverEngineering.canFellTreePart(world, ordinary), "Unrecorded canopy can fall with its own tree");
            context.assertFalse(
                    BeaverEngineering.canFellTreePart(world, leaves),
                    "Individually placed decorative foliage stays outside a falling-tree harvest");
            BeaverEngineering.recordPlayerPlacement(world, player, trunk);
            context.assertFalse(
                    BeaverEngineering.canFellTreePart(world, trunk),
                    "An explicitly placed construction log is protected at every tree height");
            world.setBlockState(trunk, Blocks.AIR.getDefaultState(), FLAGS);
            BeaverEngineering.recordBeaverRemoval(world, trunk);
            context.assertFalse(
                    BeaverEngineering.state(world).playerPlaced.contains(trunk.asLong())
                            || BeaverEngineering.state(world).placedLogs.contains(trunk.asLong()),
                    "Successful authorised removal retires both placement and structural-log provenance");
            context.complete();
        } finally {
            BeaverEngineering.recordPlayerBreak(world, trunk);
            BeaverEngineering.recordPlayerBreak(world, leaves);
        }
    }
}
