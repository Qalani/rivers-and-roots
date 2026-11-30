package dev.riversandroots.beaver.engineering;

import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/** Saved porous dams upgrade through a finite read-only plan, retaining progress and pool ownership. */
public final class BeaverDamUpgradeGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_dam_legacy_established",
            skyAccess = true)
    public void establishedPorousDamGetsOneOpeningWithoutDrainingOrLosingItsSavedPool(TestContext context) {
        var world = context.getWorld();
        var colony = fixture(context, new BlockPos(4_740_000, 64, 4_740_000), 2, true);
        var data = BeaverEngineering.state(world);
        data.colonies.put(colony.id, colony);
        try {
            var oldWork = List.copyOf(colony.work);
            var oldWater = new java.util.LinkedHashMap<>(colony.addedWater);
            var upgrade = finish(context, new BeaverDamUpgrade(world, colony));
            context.assertFalse(
                    upgrade.failed(), "An intact recorded old dam has a verified migration: " + upgrade.reason());
            var plan = upgrade.plan();
            context.assertTrue(
                    colony.work.equals(oldWork) && colony.addedWater.equals(oldWater),
                    "Planning the upgrade changes no saved queue or owned pool water");
            context.assertTrue(
                    plan.workIndex() == colony.workIndex
                            && plan.fillIndex() == colony.fillIndex
                            && plan.boundaryIndex() == colony.boundaryIndex,
                    "The immutable migration retains all completed-work cursors");
            boolean solidSeen = false;
            int openings = 0;
            for (var change : plan.changes()) {
                boolean opening = change.after().isOf(BeaverStructures.DAM_OPENING);
                if (opening) {
                    context.assertFalse(
                            solidSeen, "The complete opening is installed before any old porous row is made solid");
                    openings++;
                } else solidSeen = true;
                context.assertTrue(
                        world.getBlockState(change.pos()).equals(change.before()),
                        "Every physical conversion carries its exact expected original state");
            }
            context.assertTrue(
                    openings == 12, "This medium, two-deep dam receives exactly one 2x2 opening through three layers");
            for (int n = 0; n < 2048 && BeaverDamMigration.needed(colony); n++) {
                int used = BeaverDamMigration.step(world, data, colony, 7);
                context.assertTrue(
                        used >= 0 && used <= 7, "The actual migration coordinator respects its bounded caller budget");
            }
            context.assertFalse(
                    BeaverDamMigration.needed(colony),
                    "The real bounded migration coordinator completes the prepared upgrade");
            for (var expected : plan.passage().entrySet())
                context.assertTrue(
                        world.getBlockState(BlockPos.fromLong(expected.getKey()))
                                .equals(expected.getValue()),
                        "The whole passage and both mouths remain clear after actual incremental application");
            context.assertTrue(
                    colony.phase == BeaverEngineeringState.Phase.ESTABLISHED && colony.addedWater.equals(oldWater),
                    "A safe DAM-to-opening conversion does not trigger the dismantling/draining callback");
            context.assertTrue(
                    colony.work.equals(plan.work()) && colony.dam.equals(plan.dam()),
                    "The real coordinator commits the complete normalized queue and structural ownership");
            var saved = BeaverEngineeringState.readNbt(
                            data.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager())
                    .colonies
                    .get(colony.id);
            context.assertTrue(
                    saved != null
                            && saved.work.equals(colony.work)
                            && saved.dam.equals(colony.dam)
                            && saved.addedWater.equals(oldWater)
                            && saved.workIndex == colony.workIndex
                            && saved.fillIndex == colony.fillIndex
                            && saved.damLayoutRevision == 1,
                    "The new opening, exact queue, water provenance and progress survive a normal saved-state round trip");
            context.complete();
        } finally {
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_dam_legacy_pending", skyAccess = true)
    public void aPartBuiltQueueKeepsItsOrderAndConvertsAnUnsafeOldMudTarget(TestContext context) {
        var world = context.getWorld();
        var colony = fixture(context, new BlockPos(4_742_000, 64, 4_742_000), 3, false);
        BlockPos deepBank = colony.anchor.north(4).up();
        var oldMud = new BeaverEngineering.WorkTarget(
                deepBank, BeaverEngineering.WorkKind.BANK, Blocks.MUD.getDefaultState());
        colony.work.add(oldMud);
        var original = List.copyOf(colony.work);
        int oldIndex = colony.workIndex;
        var upgrade = finish(context, new BeaverDamUpgrade(world, colony));
        context.assertFalse(
                upgrade.failed(),
                "The partly constructed old queue can be normalized without restarting: " + upgrade.reason());
        var plan = upgrade.plan();
        context.assertTrue(
                plan.work().size() == original.size() && plan.workIndex() == oldIndex,
                "No queued action or completed progress is dropped");
        for (int i = 0; i < original.size(); i++)
            context.assertTrue(
                    plan.work().get(i).pos().equals(original.get(i).pos()),
                    "Every saved work position keeps its original order");
        var changed = plan.work().getLast();
        context.assertTrue(
                changed.kind() == BeaverEngineering.WorkKind.DAM
                        && changed.state().isOf(BeaverStructures.DAM)
                        && changed.state().get(BeaverDamBlock.SOLID)
                        && plan.dam().contains(deepBank.asLong()),
                "A queued mud block above deep/offshore original water becomes a tracked solid timber footing");
        context.assertTrue(
                world.getBlockState(deepBank).isAir() && colony.work.equals(original),
                "A proposal does not construct an unbuilt job or mutate the saved original queue");
        context.assertTrue(
                plan.changes().stream().allMatch(c -> original.subList(0, oldIndex).stream()
                        .anyMatch(w -> w.pos().equals(c.pos()))),
                "Physical migration touches only already built, recorded colony blocks");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_dam_legacy_protected", skyAccess = true)
    public void anEditedDamStopsMigrationWithoutDestroyingThePlayerBlockOrDiscardingTheQueue(TestContext context) {
        var world = context.getWorld();
        var colony = fixture(context, new BlockPos(4_744_000, 64, 4_744_000), 2, true);
        var data = BeaverEngineering.state(world);
        BlockPos edited = colony.anchor.west(3).up();
        data.playerPlaced.add(edited.asLong());
        BlockState original = world.getBlockState(edited);
        var work = List.copyOf(colony.work);
        try {
            var upgrade = finish(context, new BeaverDamUpgrade(world, colony));
            context.assertTrue(
                    upgrade.failed() && upgrade.plan() == null,
                    "Player-owned recorded dam cells prevent a blind legacy conversion");
            context.assertTrue(
                    world.getBlockState(edited).equals(original) && colony.work.equals(work),
                    "A rejected upgrade leaves player blocks, the old passage and its saved queue untouched");
            context.assertTrue(
                    upgrade.step(13) == 0 && upgrade.done(),
                    "A completed migration rejection does not restart its scan indefinitely");
            context.complete();
        } finally {
            data.playerPlaced.remove(edited.asLong());
        }
    }

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "beaver_dam_legacy_graded_basin",
            skyAccess = true,
            tickLimit = 400)
    public void anActualReleased110GradedBasinKeepsItsUpstreamRiverConnectedAfterSavedStateUpgrade(
            TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        // Exactly the released 1.10.0 terrainShapedPool fixture: a seven-wide
        // river and a lower east floodplain, with its authentic old planner frozen
        // in LegacyBeaverPondPlanner110 rather than deriving an old-looking new plan.
        for (int x = -1; x <= 96; x++)
            for (int z = -1; z <= 96; z++) {
                BlockPos ground = context.getAbsolutePos(new BlockPos(x, 1, z));
                world.setBlockState(ground, Blocks.DIRT.getDefaultState(), FLAGS);
                world.setBlockState(
                        ground.up(),
                        (x >= 45 && x <= 51 ? Blocks.WATER : x >= 52 && x <= 60 ? Blocks.AIR : Blocks.DIRT)
                                .getDefaultState(),
                        FLAGS);
            }
        BlockPos anchor = context.getAbsolutePos(new BlockPos(48, 2, 48));
        var original = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, null, world.getTime());
        var legacy = new LegacyBeaverPondPlanner110(world, original);
        for (int n = 0; n < 8000 && !legacy.done(); n++)
            context.assertTrue(legacy.step(37) <= 37, "Frozen 1.10 planning uses its original finite budget");
        context.assertTrue(
                legacy.done() && !legacy.failed(),
                "The exact released planner produces its real graded basin: " + legacy.reason());
        context.assertTrue(
                original.work.stream().anyMatch(w -> w.state().isOf(Blocks.MUD))
                        && original.work.stream()
                                .filter(w -> w.state().isOf(BeaverStructures.DAM))
                                .allMatch(w -> !w.state().get(BeaverDamBlock.SOLID)),
                "The fixture has authentic old vanilla mud and full-width porous wet timber rows");
        for (var work : original.work) world.setBlockState(work.pos(), work.state(), FLAGS);
        original.workIndex = original.work.size();
        original.phase = BeaverEngineeringState.Phase.FILLING;
        original.engineeringStarted = true;
        original.damLayoutRevision = 0;
        data.colonies.put(original.id, original);
        try {
            for (int n = 0; n < 5000 && original.phase == BeaverEngineeringState.Phase.FILLING; n++)
                BeaverEngineering.fill(world, data, original, 32);
            context.assertTrue(
                    original.phase == BeaverEngineeringState.Phase.ESTABLISHED && !original.addedWater.isEmpty(),
                    "The genuine legacy terrain is physically built and its owned pool is fully filled");
            BlockPos downstream = anchor.offset(original.upstream.getOpposite(), 8),
                    upstream = anchor.offset(original.upstream, 46);
            assertConnected(
                    context,
                    downstream,
                    upstream,
                    "The authentic old porous layout connects the river before migration");
            var isolated = new BeaverEngineeringState();
            isolated.colonies.put(original.id, original);
            NbtCompound nbt = isolated.writeNbt(new NbtCompound(), world.getRegistryManager());
            NbtCompound oldRecord =
                    nbt.getList("Colonies", NbtElement.COMPOUND_TYPE).getCompound(0);
            for (String field : List.of(
                    "DamLayoutRevision",
                    "Stockpile",
                    "StockpileSearchIndex",
                    "ClearanceScanIndex",
                    "ClearanceWorkSize",
                    "ClearanceComplete",
                    "ClearanceRoots")) oldRecord.remove(field);
            var oldJobs = oldRecord.getList("Work", NbtElement.COMPOUND_TYPE);
            for (int i = 0; i < oldJobs.size(); i++) {
                var state = oldJobs.getCompound(i).getCompound("State");
                if ("riversandroots:beaver_dam".equals(state.getString("Name")))
                    for (String property : List.of("solid", "border", "facing"))
                        state.getCompound("Properties").remove(property);
            }
            var saved = BeaverEngineeringState.readNbt(nbt, world.getRegistryManager())
                    .colonies
                    .get(original.id);
            context.assertTrue(
                    saved != null && saved.damLayoutRevision == 0,
                    "Missing pre-1.11 metadata selects the real legacy migration path");
            data.colonies.put(saved.id, saved);
            var water = new java.util.LinkedHashMap<>(saved.addedWater);
            int far = saved.dam.stream()
                    .map(BlockPos::fromLong)
                    .filter(p -> p.getY() == anchor.getY()
                            && world.getBlockState(p).getFluidState().isIn(net.minecraft.registry.tag.FluidTags.WATER))
                    .mapToInt(p -> (p.getX() - anchor.getX()) * saved.upstream.getOffsetX()
                            + (p.getZ() - anchor.getZ()) * saved.upstream.getOffsetZ())
                    .max()
                    .orElse(0);
            var narrowed = new java.util.LinkedHashMap<BlockPos, BlockState>();
            Direction cross = saved.upstream.rotateYClockwise();
            for (int side = -3; side <= 3; side++)
                if (side != 0) {
                    BlockPos pos = anchor.offset(saved.upstream, far + 1).offset(cross, side);
                    narrowed.put(pos, world.getBlockState(pos));
                    world.setBlockState(pos, Blocks.DIRT.getDefaultState(), FLAGS);
                }
            var blocked = finish(context, new BeaverDamUpgrade(world, saved));
            context.assertTrue(
                    blocked.failed() && blocked.plan() == null,
                    "A now-one-wide original outlet retains its legacy passage when a safe framed opening cannot fit");
            context.assertTrue(
                    saved.work.equals(original.work) && saved.addedWater.equals(water),
                    "Rejected outlet engineering discards no saved work or owned water");
            for (var entry : narrowed.entrySet()) world.setBlockState(entry.getKey(), entry.getValue(), FLAGS);
            var proposal = finish(context, new BeaverDamUpgrade(world, saved));
            context.assertFalse(
                    proposal.failed(),
                    "The established old graded basin has a finite safe upgrade: " + proposal.reason());
            context.assertTrue(
                    proposal.plan().changes().stream()
                            .anyMatch(change -> change.after().isOf(BeaverStructures.DAM_OPENING)
                                    && Math.abs((change.pos().getX() - anchor.getX()) * saved.upstream.getOffsetX()
                                                    + (change.pos().getZ() - anchor.getZ())
                                                            * saved.upstream.getOffsetZ())
                                            > 1),
                    "Migration plans a real underwater passage through the far retaining shoulder as well as the main dam");
            for (int n = 0; n < 8192 && BeaverDamMigration.needed(saved); n++)
                context.assertTrue(
                        BeaverDamMigration.step(world, data, saved, 32) <= 32,
                        "Saved-basin conversion remains incremental");
            context.assertTrue(
                    !BeaverDamMigration.needed(saved)
                            && saved.phase == BeaverEngineeringState.Phase.ESTABLISHED
                            && saved.addedWater.equals(water)
                            && saved.workIndex == original.workIndex
                            && saved.fillIndex == original.fillIndex,
                    "Converting an actual legacy basin preserves its completed progress and all owned water: "
                            + saved.notice);
            assertConnected(
                    context,
                    downstream,
                    upstream,
                    "The upgraded main dam and far retaining shoulder both retain a physical river passage");
            assertConnected(
                    context,
                    upstream,
                    downstream,
                    "The preserved upstream passage is usable in both survey directions");
            context.complete();
        } finally {
            data.colonies.remove(original.id);
        }
    }

    private static void assertConnected(TestContext context, BlockPos from, BlockPos to, String message) {
        var scan = new ConnectedRiverScanner(context.getWorld(), from.up(), from, 100);
        for (int n = 0; n < 5000 && !scan.isDone(); n++) scan.step(128);
        context.assertTrue(
                scan.isDone()
                        && scan.result().water().stream()
                                .anyMatch(cell -> cell.pos().equals(to)),
                message);
    }

    private static BeaverDamUpgrade finish(TestContext context, BeaverDamUpgrade upgrade) {
        for (int n = 0; n < 2048 && !upgrade.done(); n++) {
            int used = upgrade.step(7);
            context.assertTrue(
                    used >= 0 && used <= 7, "Legacy conversion respects its caller's finite per-step budget");
        }
        context.assertTrue(
                upgrade.done(), "A loaded legacy habitat produces one finite conversion plan or one finite rejection");
        return upgrade;
    }

    private static BeaverEngineeringState.Colony fixture(
            TestContext context, BlockPos anchor, int depth, boolean complete) {
        var world = context.getWorld();
        for (int x = -6; x <= 6; x++)
            for (int z = -6; z <= 6; z++)
                for (int y = -13; y <= 12; y++) {
                    boolean river = Math.abs(x) <= 3;
                    var state = y <= -depth || !river && y <= 0
                            ? Blocks.DIRT.getDefaultState()
                            : river && y <= 0 ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState();
                    world.setBlockState(anchor.add(x, y, z), state, FLAGS);
                }
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, null, world.getTime());
        colony.upstream = Direction.NORTH;
        colony.directionChosen = true;
        colony.surfaceY = anchor.getY() + 1;
        colony.phase = complete ? BeaverEngineeringState.Phase.ESTABLISHED : BeaverEngineeringState.Phase.BUILDING;
        colony.damLayoutRevision = 0;
        colony.engineeringStarted = true;
        for (int x = -3; x <= 3; x++)
            for (int along = -1; along <= 1; along++)
                for (int y = anchor.getY() - depth + 1; y <= anchor.getY() + 1; y++) {
                    BlockPos pos = BeaverDamLayout.position(anchor, colony.upstream, x, along, y);
                    BlockState state = BeaverStructures.DAM
                            .getDefaultState()
                            .with(BeaverDamBlock.WATERLOGGED, y <= anchor.getY())
                            .with(BeaverDamBlock.SOLID, false);
                    colony.work.add(new BeaverEngineering.WorkTarget(pos, BeaverEngineering.WorkKind.DAM, state));
                    colony.dam.add(pos.asLong());
                }
        colony.workIndex = complete ? colony.work.size() : 12;
        for (int i = 0; i < colony.workIndex; i++) {
            var work = colony.work.get(i);
            world.setBlockState(work.pos(), work.state(), FLAGS);
        }
        BlockPos pool = anchor.north(5).up();
        colony.fill.add(pool.asLong());
        if (complete) {
            colony.fillIndex = 1;
            colony.addedWater.put(pool.asLong(), Blocks.AIR.getDefaultState());
            world.setBlockState(pool, BeaverStructures.POND_WATER.getDefaultState(), FLAGS);
        }
        return colony;
    }
}
