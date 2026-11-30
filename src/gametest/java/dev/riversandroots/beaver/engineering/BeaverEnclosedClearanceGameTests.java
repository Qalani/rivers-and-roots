package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.GnawedLogBlock;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;

/** Actual enclosed-area discovery, persisted progress and autonomous five-cut tree logistics. */
public final class BeaverEnclosedClearanceGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_enclosed_tree_domain",
            skyAccess = true,
            tickLimit = 60)
    public void dryIslandTreesAndTrunksAboveLowWorkBlockAllConstructionButExteriorWoodlandSurvives(
            TestContext context) {
        ground(context);
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos root = context.getAbsolutePos(new BlockPos(18, 3, 17)),
                high = context.getAbsolutePos(new BlockPos(26, 3, 17));
        BlockPos outside = context.getAbsolutePos(new BlockPos(26, 3, 10)),
                first = context.getAbsolutePos(new BlockPos(11, 3, 10));
        BlockPos store = context.getAbsolutePos(new BlockPos(6, 3, 16));
        tree(context, root);
        tree(context, high);
        tree(context, outside);
        var colony = colony(context, first, store, 96);
        ring(context, colony, 12, 24, 9, 25);
        // This job is below the tree: the old exact-cell test saw only natural dirt.
        colony.work.add(new BeaverEngineering.WorkTarget(
                high.down(), BeaverEngineering.WorkKind.BANK, BeaverStructures.REINFORCED_MUD.getDefaultState()));
        var worker = BeaverContent.BEAVER.create(world);
        worker.setColony(colony.id);
        worker.setPosition(Vec3d.ofCenter(first).add(1.8, 0, 0));
        try {
            scan(context, colony);
            context.assertTrue(
                    colony.clearanceColumns.contains(BeaverClearanceArea.column(root))
                            && colony.work.stream()
                                    .noneMatch(w -> w.pos().getX() == root.getX()
                                            && w.pos().getZ() == root.getZ())
                            && colony.fill.isEmpty(),
                    "A dry island is part of the actual enclosed outline even with no construction or fill target there");
            context.assertTrue(
                    colony.clearanceRoots.contains(root.asLong()) && colony.clearanceRoots.contains(high.asLong()),
                    "Both the interior island tree and trunk above a lower work cell are discovered");
            context.assertFalse(
                    colony.clearanceColumns.contains(BeaverClearanceArea.column(outside))
                            || colony.clearanceRoots.contains(outside.asLong())
                            || BeaverEngineering.work(world, colony.id, worker),
                    "Woodland in a concave exterior corner of the same bounding rectangle is excluded and all construction remains gated");
            for (int n = 0; n < 5; n++)
                context.assertTrue(GnawedLogBlock.gnaw(world, root), "The island tree uses all five normal gnaws");
            scan(context, colony);
            context.assertFalse(
                    BeaverEngineering.work(world, colony.id, worker),
                    "One standing required tree still blocks the first structural placement");
            for (int n = 0; n < 5; n++)
                context.assertTrue(GnawedLogBlock.gnaw(world, high), "The second required trunk is genuinely felled");
            scan(context, colony);
            worker.setPosition(Vec3d.ofCenter(store).add(2.2, 0, 0));
            context.assertTrue(
                    BeaverEngineering.collectConstructionTimber(world, colony.id, worker) > 0,
                    "The worker physically collects its construction supplies after clearance");
            worker.setPosition(Vec3d.ofCenter(first).add(1.8, 0, 0));
            context.assertTrue(
                    BeaverColonyPreparation.ready(colony) && BeaverEngineering.work(world, colony.id, worker),
                    "Felling every required tree releases actual construction through the normal executor");
            context.assertTrue(
                    world.getBlockState(outside).isOf(Blocks.BIRCH_LOG)
                            && BeaverEngineering.availableTimber(world, colony.id) + worker.constructionTimber() == 95,
                    "Exterior woodland remains standing and one successful placement spends exactly one carried unit");
            context.complete();
        } finally {
            worker.discard();
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_enclosure_saved_clearance",
            skyAccess = true,
            tickLimit = 60)
    public void enclosedColumnProgressAndOldSaveRescansSurviveReloadWithoutAFalseClearanceCertificate(
            TestContext context) {
        ground(context);
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos root = context.getAbsolutePos(new BlockPos(18, 3, 17));
        tree(context, root);
        var colony = colony(
                context,
                context.getAbsolutePos(new BlockPos(11, 3, 10)),
                context.getAbsolutePos(new BlockPos(6, 3, 16)),
                30);
        ring(context, colony, 12, 24, 9, 25);
        try {
            for (int n = 0; n < 5000 && colony.clearanceColumnIndex < 7; n++) {
                int used = BeaverColonyPreparation.step(world, data, colony, 1);
                context.assertTrue(used >= 0 && used <= 1, "Geometry and terrain advance under a one-unit budget");
            }
            context.assertTrue(
                    colony.clearanceColumnIndex >= 7 && colony.clearanceColumnIndex < colony.clearanceColumns.size(),
                    "The fixture checkpoints a partly scanned complete enclosure");
            NbtCompound saved = data.writeNbt(new NbtCompound(), world.getRegistryManager());
            var restored = BeaverEngineeringState.readNbt(saved, world.getRegistryManager())
                    .colonies
                    .get(colony.id);
            context.assertTrue(
                    restored != null
                            && restored.poolColumns.equals(colony.poolColumns)
                            && restored.clearanceColumns.equals(colony.clearanceColumns)
                            && restored.clearanceColumnIndex == colony.clearanceColumnIndex
                            && !BeaverColonyPreparation.ready(restored),
                    "The real water outline, enclosed dry columns and partial cursor persist without releasing work");
            data.colonies.put(colony.id, restored);
            scan(context, restored);
            context.assertTrue(
                    restored.clearanceRoots.contains(root.asLong()) && !BeaverColonyPreparation.ready(restored),
                    "The resumed scan still discovers the previously unvisited island tree");
            // An old version's exact-work success is not a whole-enclosure certificate.
            for (long column : restored.poolColumns)
                restored.boundary.add(
                        new BlockPos(BeaverClearanceArea.x(column), root.getY() - 1, BeaverClearanceArea.z(column))
                                .asLong());
            saved = data.writeNbt(new NbtCompound(), world.getRegistryManager());
            for (var element : saved.getList("Colonies", NbtElement.COMPOUND_TYPE)) {
                NbtCompound n = (NbtCompound) element;
                if (!n.getUuid("Id").equals(colony.id)) continue;
                n.remove("ClearanceAreaRevision");
                n.remove("ClearanceColumns");
                n.remove("ClearanceColumnIndex");
                n.remove("PoolColumns");
                n.putBoolean("ClearanceComplete", true);
                n.putInt("ClearanceScanIndex", restored.work.size());
                n.putLongArray("ClearanceRoots", new long[0]);
            }
            var legacy = BeaverEngineeringState.readNbt(saved, world.getRegistryManager())
                    .colonies
                    .get(colony.id);
            context.assertFalse(
                    BeaverColonyPreparation.ready(legacy),
                    "An older exact-work-only save must receive the expanded check");
            data.colonies.put(colony.id, legacy);
            scan(context, legacy);
            context.assertTrue(
                    legacy.clearanceRoots.contains(root.asLong()) && !BeaverColonyPreparation.ready(legacy),
                    "Migration reconstructs the actual retaining outline and rechecks its interior without deleting trees or resetting work");
            saved = data.writeNbt(new NbtCompound(), world.getRegistryManager());
            for (var element : saved.getList("Colonies", NbtElement.COMPOUND_TYPE)) {
                NbtCompound n = (NbtCompound) element;
                if (!n.getUuid("Id").equals(colony.id)) continue;
                n.putLongArray("PoolColumns", new long[BeaverClearanceArea.MAX_COLUMNS + 1]);
                n.putBoolean("ClearanceComplete", true);
            }
            var oversized = BeaverEngineeringState.readNbt(saved, world.getRegistryManager())
                    .colonies
                    .get(colony.id);
            context.assertTrue(
                    oversized.clearanceAreaInvalid && !BeaverColonyPreparation.ready(oversized),
                    "An oversized or malformed saved outline never silently truncates into a clearance certificate");
            context.complete();
        } finally {
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_enclosure_unloaded",
            skyAccess = true,
            tickLimit = 100)
    public void unloadedEnclosedColumnsPauseWithoutChunkLoadsAndResumeAfterRealTerrainArrives(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos root = new BlockPos(18_600_008, 65, 18_600_008);
        ChunkPos chunk = new ChunkPos(root);
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), root, null, world.getTime());
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        colony.poolColumns.add(BeaverClearanceArea.column(root));
        data.colonies.put(colony.id, colony);
        try {
            context.assertTrue(
                    world.getChunkManager().getWorldChunk(chunk.x, chunk.z) == null,
                    "The required remote terrain starts genuinely unloaded");
            for (int n = 0; n < 8; n++)
                context.assertTrue(
                        BeaverColonyPreparation.step(world, data, colony, 4) <= 4,
                        "Unavailable work respects the shared finite budget");
            context.assertTrue(
                    colony.clearanceColumnIndex == 0
                            && !BeaverColonyPreparation.ready(colony)
                            && world.getChunkManager().getWorldChunk(chunk.x, chunk.z) == null
                            && !world.getForcedChunks().contains(chunk.toLong()),
                    "Unknown interior columns neither count as empty nor acquire tickets or generate terrain");
            var reloaded = BeaverEngineeringState.readNbt(
                            data.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager())
                    .colonies
                    .get(colony.id);
            data.colonies.put(colony.id, reloaded);
            world.getChunk(chunk.x, chunk.z);
            for (int dx = -3; dx <= 3; dx++)
                for (int dz = -3; dz <= 3; dz++) {
                    world.setBlockState(root.add(dx, -1, dz), Blocks.DIRT.getDefaultState(), FLAGS);
                    for (int y = 0; y <= 8; y++)
                        world.setBlockState(root.add(dx, y, dz), Blocks.AIR.getDefaultState(), FLAGS);
                }
            tree(context, root);
            scan(context, reloaded);
            context.assertTrue(
                    reloaded.clearanceRoots.contains(root.asLong()) && !BeaverColonyPreparation.ready(reloaded),
                    "When the real chunk becomes available its living tree is discovered rather than overwritten");
            context.complete();
        } finally {
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_enclosed_autonomous_felling",
            skyAccess = true,
            tickLimit = 3000)
    public void aWorkerFellsAnInteriorTreeThroughFivePhysicalHaulsBeforePlacingTheFirstDamBlock(TestContext context) {
        ground(context);
        context.setTime(18000);
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos root = context.getAbsolutePos(new BlockPos(18, 3, 17)),
                first = context.getAbsolutePos(new BlockPos(12, 3, 10));
        BlockPos store = context.getAbsolutePos(new BlockPos(6, 3, 16)), blocked = first.north(3);
        tree(context, root);
        var colony = colony(context, first, store, 0);
        ring(context, colony, 12, 24, 9, 25);
        world.setBlockState(blocked, Blocks.OBSIDIAN.getDefaultState(), FLAGS);
        colony.work.add(new BeaverEngineering.WorkTarget(
                blocked, BeaverEngineering.WorkKind.DAM, BeaverDamLayout.solidState(false)));
        var worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "The full logistics fixture uses the registered living beaver");
        NbtCompound settings = new NbtCompound();
        settings.putInt("TreeCooldown", 10000);
        worker.readCustomDataFromNbt(settings);
        worker.refreshPositionAndAngles(root.getX() - 1.2, root.getY(), root.getZ() + .5, 90, 0);
        worker.setColony(colony.id);
        world.spawnEntity(worker);
        boolean[] seen = new boolean[6], finished = {false};
        Runnable cleanup = () -> {
            if (finished[0]) return;
            finished[0] = true;
            worker.discard();
            data.colonies.remove(colony.id);
        };
        context.runAtEveryTick(() -> {
            try {
                var state = world.getBlockState(root);
                if (state.isOf(BeaverContent.GNAWED_LOG)) {
                    int stage = state.get(GnawedLogBlock.STAGE);
                    seen[stage] = true;
                    context.assertTrue(
                            colony.workIndex == 0 && world.getBlockState(first).isAir(),
                            "No construction occurs after gnaw " + stage + " while the required tree is standing");
                    if (worker.haulingTimber())
                        context.assertFalse(
                                worker.draggingTimber(), "Cuts one through four carry only the proportional branch");
                }
                if (worker.draggingTimber()) {
                    seen[5] = true;
                    context.assertTrue(
                            state.isAir(), "Only actual fifth-cut felling produces the full-size dragged log");
                }
                if (colony.workIndex > 0 && !worker.haulingTimber()) {
                    for (int n = 1; n <= 5; n++)
                        context.assertTrue(
                                seen[n], "The autonomous worker displayed all required finite gnaw/haul stages: " + n);
                    context.assertTrue(
                            world.getBlockState(first).isOf(BeaverStructures.DAM)
                                    && world.getBlockState(root).isAir()
                                    && BeaverEngineering.availableTimber(world, colony.id) + worker.constructionTimber()
                                            == 71,
                            "Four 12-unit branches and one 24-unit fallen log are physically delivered; held plus stored timber is 71 after exactly one unit pays for the first dam block");
                    context.assertTrue(
                            world.getBlockState(blocked).isOf(Blocks.OBSIDIAN),
                            "The subsequent protected obstruction remains intact");
                    cleanup.run();
                    context.complete();
                }
            } catch (RuntimeException | Error e) {
                cleanup.run();
                throw e;
            }
        });
        context.runAtTick(2990, () -> {
            if (!finished[0]) {
                String status = colony.notice + ", stage=" + worker.activity() + ", pile="
                        + BeaverEngineering.availableTimber(world, colony.id) + ", worker=" + worker.getBlockPos();
                cleanup.run();
                context.assertTrue(false, "The autonomous enclosed-tree cycle must finish: " + status);
            }
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_enclosure_legacy_structure",
            skyAccess = true,
            tickLimit = 60)
    public void aPartBuiltColonysOwnRecordedWallDoesNotProtectAnUnclearedNaturalTree(TestContext context) {
        ground(context);
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos root = context.getAbsolutePos(new BlockPos(18, 3, 17)), wall = root.east(2);
        BlockPos target = context.getAbsolutePos(new BlockPos(12, 3, 10)),
                store = context.getAbsolutePos(new BlockPos(6, 3, 16));
        tree(context, root);
        var colony = colony(context, target, store, 30);
        ring(context, colony, 12, 24, 9, 25);
        world.setBlockState(wall, BeaverStructures.REINFORCED_MUD.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(wall.up(), BeaverStructures.REINFORCED_MUD.getDefaultState(), Block.NOTIFY_ALL);
        colony.work.add(
                0,
                new BeaverEngineering.WorkTarget(
                        wall.up(), BeaverEngineering.WorkKind.BANK, world.getBlockState(wall.up())));
        colony.work.add(
                0, new BeaverEngineering.WorkTarget(wall, BeaverEngineering.WorkKind.BANK, world.getBlockState(wall)));
        colony.workIndex = 2;
        var bottom = world.getBlockState(wall);
        var top = world.getBlockState(wall.up());
        try {
            scan(context, colony);
            context.assertTrue(
                    colony.clearanceRoots.contains(root.asLong()) && !BeaverColonyPreparation.ready(colony),
                    "A migrated colony finds its leftover interior tree despite its own already-built neighbouring timbers");
            for (int n = 0; n < 5; n++)
                context.assertTrue(
                        GnawedLogBlock.gnaw(world, root),
                        "Owned completed engineering does not turn a required natural tree into an ungnawable player building");
            scan(context, colony);
            context.assertTrue(
                    BeaverColonyPreparation.ready(colony)
                            && colony.workIndex == 2
                            && world.getBlockState(wall).equals(bottom)
                            && world.getBlockState(wall.up()).equals(top),
                    "Felling preserves the exact historical wall and work cursor while releasing the remaining build queue");
            context.complete();
        } finally {
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_enclosure_tall_tree",
            skyAccess = true,
            tickLimit = 60)
    public void aTallSupportedTreeIsClearedWhileAnIsolatedLeaflessLogDoesNotTrapTheColony(TestContext context) {
        ground(context);
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos root = context.getAbsolutePos(new BlockPos(18, 3, 17)),
                stump = context.getAbsolutePos(new BlockPos(14, 3, 12));
        for (int y = 0; y <= 13; y++) world.setBlockState(root.up(y), Blocks.SPRUCE_LOG.getDefaultState(), FLAGS);
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                if (x != 0 || z != 0)
                    world.setBlockState(
                            root.add(x, 13, z),
                            Blocks.SPRUCE_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                            FLAGS);
        world.setBlockState(stump, Blocks.OAK_LOG.getDefaultState(), FLAGS);
        var colony = colony(
                context,
                context.getAbsolutePos(new BlockPos(11, 3, 10)),
                context.getAbsolutePos(new BlockPos(6, 3, 16)),
                30);
        ring(context, colony, 12, 24, 9, 25);
        try {
            scan(context, colony);
            context.assertTrue(
                    colony.clearanceRoots.contains(root.asLong())
                            && !colony.clearanceRoots.contains(stump.asLong())
                            && GnawedLogBlock.eligible(world, root),
                    "A living canopy thirteen blocks up is detected within the supported felling height; one isolated deadwood log is not an imaginary tree");
            for (int n = 0; n < 5; n++)
                context.assertTrue(
                        GnawedLogBlock.gnaw(world, root),
                        "The supported tall spruce uses its normal five-cut felling sequence");
            scan(context, colony);
            context.assertTrue(
                    BeaverColonyPreparation.ready(colony)
                            && world.getBlockState(root).isAir()
                            && world.getBlockState(stump).isOf(Blocks.OAK_LOG),
                    "Actual tree clearance completes without deleting unrelated interior deadwood that obstructs no work");
            context.complete();
        } finally {
            data.colonies.remove(colony.id);
        }
    }

    private static BeaverEngineeringState.Colony colony(
            TestContext context, BlockPos first, BlockPos store, int timber) {
        var world = context.getWorld();
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), first, null, world.getTime());
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        colony.stockpile = store;
        colony.work.add(new BeaverEngineering.WorkTarget(
                first, BeaverEngineering.WorkKind.DAM, BeaverDamLayout.solidState(false)));
        BeaverEngineering.state(world).colonies.put(colony.id, colony);
        world.setBlockState(store, BeaverStructures.STOCKPILE.getDefaultState(), FLAGS);
        var pile = (BeaverStockpileBlockEntity) world.getBlockEntity(store);
        pile.bind(colony.id);
        pile.deposit(timber);
        return colony;
    }

    private static void ring(
            TestContext context, BeaverEngineeringState.Colony colony, int x0, int x1, int z0, int z1) {
        for (int x = x0; x <= x1; x++)
            for (int z = z0; z <= z1; z++)
                if (x == x0 || x == x1 || z == z0 || z == z1)
                    colony.poolColumns.add(BeaverClearanceArea.column(context.getAbsolutePos(new BlockPos(x, 3, z))));
    }

    private static void scan(TestContext context, BeaverEngineeringState.Colony colony) {
        for (int n = 0; n < 300; n++) {
            int used = BeaverColonyPreparation.step(
                    context.getWorld(), BeaverEngineering.state(context.getWorld()), colony, 16);
            context.assertTrue(used >= 0 && used <= 16, "Each enclosure scan obeys its caller's finite budget");
            if (colony.clearanceAreaRevision == BeaverClearanceArea.REVISION
                    && colony.clearanceColumnIndex == colony.clearanceColumns.size()) return;
        }
        context.assertTrue(false, "The loaded enclosure must complete its finite scan: " + colony.notice);
    }

    private static void ground(TestContext context) {
        for (int x = 3; x <= 43; x++)
            for (int z = 3; z <= 35; z++) {
                context.getWorld()
                        .setBlockState(
                                context.getAbsolutePos(new BlockPos(x, 2, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 3; y <= 18; y++)
                    context.getWorld()
                            .setBlockState(
                                    context.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
    }

    private static void tree(TestContext context, BlockPos root) {
        for (int y = 0; y < 5; y++)
            context.getWorld().setBlockState(root.up(y), Blocks.BIRCH_LOG.getDefaultState(), FLAGS);
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                if (x != 0 || z != 0)
                    context.getWorld()
                            .setBlockState(
                                    root.add(x, 4, z),
                                    Blocks.BIRCH_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                                    FLAGS);
    }
}
