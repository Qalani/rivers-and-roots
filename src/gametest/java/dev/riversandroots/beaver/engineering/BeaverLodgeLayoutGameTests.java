package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.GameRules;

/** Exact legacy queue ownership, real block changes, bounded work and saved-world compatibility. */
public final class BeaverLodgeLayoutGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    private static final Set<BlockPos> DENIED = new HashSet<>();
    private static boolean permissionsRegistered;

    private static void installPermissionProbe() {
        if (permissionsRegistered) return;
        permissionsRegistered = true;
        BeaverEngineering.ALLOW_CHANGE.register((world, pos, colony) -> !DENIED.contains(pos));
    }

    private static BeaverEngineering.WorkTarget lodgeJob(BlockPos pos, Direction facing) {
        return new BeaverEngineering.WorkTarget(
                pos,
                BeaverEngineering.WorkKind.LODGE,
                BeaverStructures.LODGE.getDefaultState().with(BeaverLodgeBlock.FACING, facing));
    }

    private static BeaverEngineering.WorkTarget backingJob(BlockPos pos) {
        return new BeaverEngineering.WorkTarget(
                pos, BeaverEngineering.WorkKind.LODGE, BeaverStructures.DAM.getDefaultState());
    }

    private static BlockPos backing(BlockPos lodge, Direction facing, int offset) {
        return lodge.offset(facing.getOpposite()).offset(facing.rotateYClockwise(), offset);
    }

    private static BeaverEngineeringState.Colony record(
            ServerWorld world, BlockPos lodge, Direction facing, boolean completed) {
        var c = new BeaverEngineeringState.Colony(
                UUID.randomUUID(), lodge.north(4).down(3), null, world.getTime());
        c.lodge = lodge;
        c.surfaceY = lodge.getY() - 1;
        c.lodgeLayoutRevision = 0;
        c.phase = completed ? BeaverEngineeringState.Phase.ABANDONED : BeaverEngineeringState.Phase.BUILDING;
        c.work.add(lodgeJob(lodge, facing));
        for (int offset = -1; offset <= 1; offset++) c.work.add(backingJob(backing(lodge, facing, offset)));
        c.workIndex = completed ? c.work.size() : 0;
        c.engineeringStarted = completed;
        BeaverEngineering.state(world).colonies.put(c.id, c);
        return c;
    }

    private static void place(ServerWorld world, BeaverEngineeringState.Colony c, Direction facing, boolean completed) {
        for (int x = -1; x <= 1; x++)
            for (int z = -1; z <= 1; z++) {
                world.setBlockState(c.lodge.add(x, -1, z), Blocks.MUD.getDefaultState(), FLAGS);
                world.setBlockState(c.lodge.add(x, 0, z), Blocks.AIR.getDefaultState(), FLAGS);
            }
        if (completed) {
            world.setBlockState(c.lodge, lodgeJob(c.lodge, facing).state(), FLAGS);
            for (int offset = -1; offset <= 1; offset++)
                world.setBlockState(backing(c.lodge, facing, offset), BeaverStructures.DAM.getDefaultState(), FLAGS);
        }
    }

    private static BeaverEngineeringState.Colony fixture(
            ServerWorld world, BlockPos lodge, Direction facing, boolean completed) {
        var c = record(world, lodge, facing, completed);
        place(world, c, facing, completed);
        return c;
    }

    private static void resolve(TestContext context, BeaverEngineeringState.Colony c) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        for (int calls = 0; BeaverLodgeLayout.needsUpgrade(c) && calls < 1000; calls++) {
            int used = BeaverLodgeLayout.step(world, data, c, BeaverLodgeLayout.WORLD_BUDGET);
            context.assertTrue(
                    used > 0 && used <= BeaverLodgeLayout.SCAN_BUDGET + 4 && used <= BeaverLodgeLayout.WORLD_BUDGET,
                    "Each eligible correction call stays within its queue/position budget rather than scanning the whole history");
        }
        context.assertTrue(
                !BeaverLodgeLayout.needsUpgrade(c), "The eligible saved layout reaches a persistent resolved revision");
        BeaverColonyPreparation.step(world, data, c, 32);
    }

    private static BeaverEngineeringState.Colony roundTrip(
            ServerWorld world, BeaverEngineeringState.Colony c, boolean legacy) {
        var data = BeaverEngineering.state(world);
        NbtCompound nbt = data.writeNbt(new NbtCompound(), world.getRegistryManager());
        if (legacy)
            for (var value : nbt.getList("Colonies", NbtElement.COMPOUND_TYPE)) {
                var saved = (NbtCompound) value;
                if (saved.getUuid("Id").equals(c.id)) saved.remove("LodgeLayoutRevision");
            }
        var restored = BeaverEngineeringState.readNbt(nbt, world.getRegistryManager())
                .colonies
                .get(c.id);
        data.colonies.put(c.id, restored);
        return restored;
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_queued_layout",
            skyAccess = true,
            tickLimit = 40)
    public void legacyQueuedBackingRetiresInEveryFacingWithoutWaitingForProtectedCells(TestContext context) {
        installPermissionProbe();
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos center = context.getAbsolutePos(new BlockPos(20, 3, 20));
        var fresh = new BeaverEngineeringState.Colony(UUID.randomUUID(), center, null, world.getTime());
        context.assertTrue(
                fresh.lodgeLayoutRevision == BeaverLodgeLayout.CURRENT_REVISION,
                "New colony records do not enter legacy correction");
        for (Direction facing : List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)) {
            var c = fixture(world, center, facing, false);
            BlockPos playerCell = backing(center, facing, -1), deniedCell = backing(center, facing, 1);
            BlockPos realDam = center.north(4);
            var realJob = new BeaverEngineering.WorkTarget(
                    realDam, BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState());
            c.work.add(realJob);
            c.dam.add(realDam.asLong());
            data.playerPlaced.add(playerCell.asLong());
            DENIED.add(deniedCell);
            // An equal block at an uncompleted job is still not established colony ownership.
            world.setBlockState(playerCell, BeaverStructures.DAM.getDefaultState(), FLAGS);
            try {
                context.assertTrue(
                        BeaverEngineering.nextWork(world, c.id) == null && c.workIndex == 0 && c.work.size() == 5,
                        "A worker request before the correction tick cannot build an obsolete rear block");
                resolve(context, c);
                context.assertTrue(
                        c.work.equals(List.of(lodgeJob(center, facing), realJob)) && c.workIndex == 0,
                        "Only the three unbuilt decorative jobs retire; real dam and chamber work retain their order in "
                                + facing);
                context.assertTrue(
                        BeaverEngineering.nextWork(world, c.id).pos().equals(center),
                        "Protected obsolete rear cells cannot stall the remaining legitimate chamber job");
                context.assertTrue(
                        world.getBlockState(playerCell).equals(BeaverStructures.DAM.getDefaultState()),
                        "Queue-only retirement never removes a player block at the old planned cell");
                context.assertTrue(
                        c.phase == BeaverEngineeringState.Phase.BUILDING,
                        "Correction does not restart or advance the construction phase");
            } finally {
                DENIED.remove(deniedCell);
                data.playerPlaced.remove(playerCell.asLong());
                data.colonies.remove(c.id);
            }
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_partial_layout",
            skyAccess = true,
            tickLimit = 40)
    public void partialLegacyProgressKeepsNextLegitimateJobAndRemovesOnlyBuiltBacking(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos center = context.getAbsolutePos(new BlockPos(20, 3, 20));
        var c = fixture(world, center, Direction.WEST, false);
        BlockPos built = backing(center, Direction.WEST, -1), realDam = center.north(4);
        var realJob = new BeaverEngineering.WorkTarget(
                realDam, BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState());
        c.work.clear();
        c.work.add(realJob);
        c.work.add(backingJob(built));
        c.work.add(lodgeJob(center, Direction.WEST));
        c.work.add(backingJob(backing(center, Direction.WEST, 0)));
        c.work.add(backingJob(backing(center, Direction.WEST, 1)));
        c.workIndex = 2;
        c.engineeringStarted = true;
        c.dam.add(realDam.asLong());
        world.setBlockState(realDam, BeaverStructures.DAM.getDefaultState(), FLAGS);
        world.setBlockState(built, BeaverStructures.DAM.getDefaultState(), FLAGS);
        try {
            resolve(context, c);
            context.assertTrue(
                    c.work.equals(List.of(realJob, lodgeJob(center, Direction.WEST))) && c.workIndex == 1,
                    "Removing a completed backing and two future entries preserves the exact next legitimate job");
            context.assertTrue(
                    BeaverEngineering.nextWork(world, c.id).pos().equals(center)
                            && world.getBlockState(center).isAir(),
                    "The authoritative planned chamber remains unbuilt and is still the next worker target");
            context.assertTrue(
                    world.getBlockState(built).isAir()
                            && world.getBlockState(realDam).isOf(BeaverStructures.DAM),
                    "Only the backing proven completed by saved progress is physically removed");
            context.assertTrue(
                    c.engineeringStarted && c.phase == BeaverEngineeringState.Phase.BUILDING,
                    "Partial construction history and phase survive the queue correction");
        } finally {
            data.colonies.remove(c.id);
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_completed_layout",
            skyAccess = true,
            tickLimit = 40)
    public void completedLegacyColonyKeepsItsRealDamPoolPhaseAndChamber(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos center = context.getAbsolutePos(new BlockPos(20, 4, 20));
        var c = fixture(world, center, Direction.NORTH, true);
        c.phase = BeaverEngineeringState.Phase.ESTABLISHED;
        BlockPos realDam = center.north(5).down(), water = center.north(3).down(), floor = center.down();
        var realJob = new BeaverEngineering.WorkTarget(
                realDam, BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState());
        c.work.addFirst(realJob);
        c.workIndex++;
        c.dam.add(realDam.asLong());
        c.boundary.add(floor.asLong());
        c.fill.add(water.asLong());
        c.fillIndex = 1;
        c.addedWater.put(water.asLong(), Blocks.AIR.getDefaultState());
        world.setBlockState(realDam, BeaverStructures.DAM.getDefaultState(), FLAGS);
        world.setBlockState(water, BeaverStructures.POND_WATER.getDefaultState(), FLAGS);
        Map<Long, BlockState> ownedWater = Map.copyOf(c.addedWater);
        Set<Long> retaining = Set.copyOf(c.dam), boundary = Set.copyOf(c.boundary);
        try {
            for (int tick = 0; tick < 32 && BeaverLodgeLayout.needsUpgrade(c); tick++)
                BeaverEngineering.tickWorld(world);
            context.assertTrue(
                    !BeaverLodgeLayout.needsUpgrade(c), "Normal bounded world ticks resolve the old completed lodge");
            for (int offset = -1; offset <= 1; offset++)
                context.assertTrue(
                        world.getBlockState(backing(center, Direction.NORTH, offset))
                                .isAir(),
                        "The actual completed rear wall is removed, rather than merely hidden in its rendered model");
            context.assertTrue(
                    c.work.equals(List.of(realJob, lodgeJob(center, Direction.NORTH))) && c.workIndex == 2,
                    "Completed saved progress matches the shortened legitimate queue");
            context.assertTrue(
                    c.phase == BeaverEngineeringState.Phase.ESTABLISHED && c.engineeringStarted && c.fillIndex == 1,
                    "The established colony keeps its phase, fill progress and construction history");
            context.assertTrue(
                    c.addedWater.equals(ownedWater)
                            && c.dam.equals(retaining)
                            && c.boundary.equals(boundary)
                            && world.getBlockState(realDam).isOf(BeaverStructures.DAM)
                            && world.getBlockState(water).isOf(BeaverStructures.POND_WATER)
                            && world.getBlockState(floor).isOf(Blocks.MUD)
                            && world.getBlockState(center).isOf(BeaverStructures.LODGE),
                    "The genuine retaining dam, owned pool, support floor and chamber remain intact");
            System.out.println(
                    "RR_LODGE_LAYOUT_MIGRATION_SUCCESS completed=true retainingDamPreserved=true poolPreserved=true samePhase=true"
                            + " removedBacking=3 queueBudget=" + BeaverLodgeLayout.SCAN_BUDGET + " worldBudget="
                            + BeaverLodgeLayout.WORLD_BUDGET);
        } finally {
            data.colonies.remove(c.id);
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_layout_permission_retry",
            skyAccess = true,
            tickLimit = 160)
    public void temporaryPermissionDenialRetriesWithoutRemovingPlayerMarkedBacking(TestContext context) {
        installPermissionProbe();
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos center = context.getAbsolutePos(new BlockPos(20, 3, 20));
        var c = fixture(world, center, Direction.EAST, true);
        BlockPos playerCell = backing(center, Direction.EAST, -1),
                deniedCell = backing(center, Direction.EAST, 0),
                eligible = backing(center, Direction.EAST, 1);
        BlockPos realDam = center.north(4);
        world.setBlockState(realDam, BeaverStructures.DAM.getDefaultState(), FLAGS);
        c.work.addFirst(new BeaverEngineering.WorkTarget(
                realDam, BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState()));
        BlockPos legitimate = center.east(4);
        world.setBlockState(legitimate, Blocks.AIR.getDefaultState(), FLAGS);
        c.work.add(new BeaverEngineering.WorkTarget(
                legitimate, BeaverEngineering.WorkKind.BANK, Blocks.MUD.getDefaultState()));
        c.workIndex = 4;
        c.dam.add(realDam.asLong());
        c.phase = BeaverEngineeringState.Phase.BUILDING;
        world.setBlockState(eligible, Blocks.AIR.getDefaultState(), FLAGS);
        data.playerPlaced.add(playerCell.asLong());
        DENIED.add(deniedCell);
        var worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "The remaining legitimate work uses a real beaver entity");
        Runnable cleanup = () -> {
            worker.discard();
            DENIED.remove(deniedCell);
            data.playerPlaced.remove(playerCell.asLong());
            data.colonies.remove(c.id);
        };
        try {
            BeaverLodgeLayout.step(world, data, c, BeaverLodgeLayout.WORLD_BUDGET);
            BeaverColonyPreparation.step(world, data, c, 32);
            context.assertTrue(
                    BeaverLodgeLayout.needsUpgrade(c)
                            && c.work.size() == 5
                            && world.getBlockState(eligible).isAir()
                            && BeaverEngineering.nextWork(world, c.id).pos().equals(legitimate),
                    "An unbuilt backing retires and releases legitimate work even while a completed backing remains protected");
            BeaverLodgeLayout.step(world, data, c, BeaverLodgeLayout.WORLD_BUDGET);
            context.assertTrue(
                    BeaverLodgeLayout.needsUpgrade(c)
                            && world.getBlockState(deniedCell).isOf(BeaverStructures.DAM),
                    "Completed backing cleanup still waits for its own explicit permission");
            worker.refreshPositionAndAngles(legitimate.getX() + 2.4, legitimate.getY(), legitimate.getZ() + .5, 0, 0);
            context.assertTrue(
                    BeaverEngineering.work(world, c.id, worker)
                            && world.getBlockState(legitimate).isOf(Blocks.MUD)
                            && c.phase == BeaverEngineeringState.Phase.FILLING
                            && c.workIndex == c.work.size(),
                    "The actual worker finishes remaining construction and enters filling while old backing cleanup is denied");
            context.assertTrue(
                    BeaverLodgeLayout.step(world, data, c, BeaverLodgeLayout.WORLD_BUDGET) == 0,
                    "Permission retries are throttled rather than repeatedly checking every server tick");
            DENIED.remove(deniedCell);
            context.runAtTick(BeaverLodgeLayout.RETRY_TICKS + 2, () -> {
                try {
                    resolve(context, c);
                    context.assertTrue(
                            world.getBlockState(playerCell).isOf(BeaverStructures.DAM)
                                    && data.playerPlaced.contains(playerCell.asLong()),
                            "A player-replaced completed backing and its placement protection remain untouched");
                    context.assertTrue(
                            world.getBlockState(deniedCell).isAir()
                                    && world.getBlockState(eligible).isAir()
                                    && c.workIndex == c.work.size(),
                            "Once permission returns, the proven completed piece retires and the obsolete unbuilt cell stays empty");
                    context.complete();
                } finally {
                    cleanup.run();
                }
            });
        } catch (RuntimeException | Error failure) {
            cleanup.run();
            throw failure;
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_layout_ownership",
            skyAccess = true,
            tickLimit = 40)
    public void wetRetainingBoundaryAndUnrecordedDamBlocksArePreserved(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos center = context.getAbsolutePos(new BlockPos(20, 3, 20));
        for (boolean boundaryCase : List.of(false, true)) {
            var c = fixture(world, center, Direction.SOUTH, true);
            BlockPos wet = backing(center, Direction.SOUTH, -1),
                    own = backing(center, Direction.SOUTH, 0),
                    shared = backing(center, Direction.SOUTH, 1),
                    unrecorded = center.south();
            var other = new BeaverEngineeringState.Colony(UUID.randomUUID(), center.east(5), null, world.getTime());
            other.phase = BeaverEngineeringState.Phase.ABANDONED;
            other.dam.add(shared.asLong());
            data.colonies.put(other.id, other);
            if (boundaryCase) c.boundary.add(own.asLong());
            else c.dam.add(own.asLong());
            world.setBlockState(
                    wet, BeaverStructures.DAM.getDefaultState().with(BeaverDamBlock.WATERLOGGED, true), FLAGS);
            world.setBlockState(unrecorded, BeaverStructures.DAM.getDefaultState(), FLAGS);
            List<BeaverEngineering.WorkTarget> original = List.copyOf(c.work);
            try {
                resolve(context, c);
                context.assertTrue(
                        world.getBlockState(wet).get(BeaverDamBlock.WATERLOGGED)
                                && world.getBlockState(own).isOf(BeaverStructures.DAM)
                                && world.getBlockState(shared).isOf(BeaverStructures.DAM)
                                && world.getBlockState(unrecorded).isOf(BeaverStructures.DAM),
                        "Wet states, this colony's retaining " + (boundaryCase ? "boundary" : "dam")
                                + ", another colony's dam and unrecorded nearby blocks survive");
                context.assertTrue(
                        c.work.equals(original) && c.workIndex == original.size(),
                        "Unsafe or retaining identities keep their historical entries and progress");
            } finally {
                data.colonies.remove(c.id);
                data.colonies.remove(other.id);
            }
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_layout_ambiguity",
            skyAccess = true,
            tickLimit = 40)
    public void ambiguousMissingOrReplacedChambersCannotAuthorizeCleanup(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos center = context.getAbsolutePos(new BlockPos(20, 3, 20));
        for (String reason : List.of(
                "duplicate chamber",
                "missing chamber",
                "changed facing",
                "missing chamber job",
                "player chamber",
                "placement overflow",
                "duplicate backing")) {
            var c = fixture(world, center, Direction.NORTH, true);
            boolean overflow = data.placementOverflow;
            switch (reason) {
                case "duplicate chamber" -> {
                    c.work.add(lodgeJob(center, Direction.NORTH));
                    c.workIndex++;
                }
                case "missing chamber" -> world.setBlockState(center, Blocks.AIR.getDefaultState(), FLAGS);
                case "changed facing" -> world.setBlockState(
                        center, lodgeJob(center, Direction.WEST).state(), FLAGS);
                case "missing chamber job" -> {
                    c.work.removeFirst();
                    c.workIndex--;
                }
                case "player chamber" -> data.playerPlaced.add(center.asLong());
                case "placement overflow" -> data.placementOverflow = true;
                case "duplicate backing" -> {
                    c.work.add(backingJob(backing(center, Direction.NORTH, -1)));
                    c.workIndex++;
                }
            }
            try {
                resolve(context, c);
                for (int offset = -1; offset <= 1; offset++)
                    if (!reason.equals("duplicate backing") || offset == -1)
                        context.assertTrue(
                                world.getBlockState(backing(center, Direction.NORTH, offset))
                                        .isOf(BeaverStructures.DAM),
                                "Ownership uncertainty preserves the affected backing: " + reason);
            } finally {
                data.playerPlaced.remove(center.asLong());
                data.placementOverflow = overflow;
                data.colonies.remove(c.id);
            }
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_layout_persistence",
            skyAccess = true,
            tickLimit = 40)
    public void boundedQueueInspectionAndPersistedRevisionAreRestartSafe(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos center = context.getAbsolutePos(new BlockPos(20, 3, 20));
        var c = fixture(world, center, Direction.NORTH, true);
        List<BeaverEngineering.WorkTarget> padding = new ArrayList<>();
        for (int n = 0; n < 180; n++)
            padding.add(new BeaverEngineering.WorkTarget(
                    center.add(3 + n % 20, -1, -3 - n / 20),
                    BeaverEngineering.WorkKind.BANK,
                    Blocks.MUD.getDefaultState()));
        c.work.addAll(0, padding);
        c.workIndex = c.work.size();
        UUID id = c.id;
        try {
            c = roundTrip(world, c, true);
            context.assertTrue(
                    c.lodgeLayoutRevision == 0,
                    "A saved pre-update colony without the revision field is recognised as legacy");
            int used = BeaverLodgeLayout.step(world, data, c, 7);
            context.assertTrue(
                    used <= 7
                            && c.lodgeLayoutPending != null
                            && c.lodgeLayoutPending.cursor <= 7
                            && c.work.size() == 184
                            && world.getBlockState(backing(center, Direction.NORTH, -1))
                                    .isOf(BeaverStructures.DAM),
                    "A seven-entry budget cannot trigger a full scan or premature terrain edits");
            c = roundTrip(world, c, false);
            context.assertTrue(
                    c.lodgeLayoutPending == null && BeaverLodgeLayout.needsUpgrade(c),
                    "Reload safely restarts only the unfinished bounded inspection");
            resolve(context, c);
            context.assertTrue(
                    c.work.size() == 181
                            && c.workIndex == 181
                            && c.work.subList(0, 180).equals(padding),
                    "All unrelated queue entries and completed progress survive correction");
            BlockPos replacement = backing(center, Direction.NORTH, -1);
            world.setBlockState(replacement, BeaverStructures.DAM.getDefaultState(), FLAGS);
            c = roundTrip(world, c, false);
            context.assertTrue(
                    c.lodgeLayoutRevision == BeaverLodgeLayout.CURRENT_REVISION
                            && BeaverLodgeLayout.step(world, data, c, BeaverLodgeLayout.WORLD_BUDGET) == 0
                            && world.getBlockState(replacement).isOf(BeaverStructures.DAM),
                    "The persisted resolved marker prevents repeat cleanup of later blocks after reload");
        } finally {
            data.colonies.remove(id);
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_layout_loaded_retry",
            skyAccess = true,
            tickLimit = 180)
    public void unloadedChunksMobGriefingAndWorldBorderDeferWithoutForcedLoads(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos center = context.getAbsolutePos(new BlockPos(20, 3, 20));
        var local = fixture(world, center, Direction.NORTH, true);
        boolean oldRule = world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
        var border = world.getWorldBorder();
        double oldX = border.getCenterX(), oldZ = border.getCenterZ(), oldSize = border.getSize();
        try {
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(false, world.getServer());
            context.assertTrue(
                    BeaverLodgeLayout.step(world, data, local, BeaverLodgeLayout.WORLD_BUDGET) == 0
                            && local.lodgeLayoutPending == null,
                    "mobGriefing=false prevents both correction work and terrain edits");
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(true, world.getServer());
            border.setCenter(center.getX() + .5, center.getZ() + .5);
            border.setSize(1);
            BeaverLodgeLayout.step(world, data, local, BeaverLodgeLayout.WORLD_BUDGET);
            context.assertTrue(
                    BeaverLodgeLayout.needsUpgrade(local)
                            && world.getBlockState(backing(center, Direction.NORTH, 0))
                                    .isOf(BeaverStructures.DAM),
                    "Completed backing outside the current world border is retained for a later bounded retry");
        } catch (RuntimeException | Error failure) {
            data.colonies.remove(local.id);
            throw failure;
        } finally {
            border.setCenter(oldX, oldZ);
            border.setSize(oldSize);
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(oldRule, world.getServer());
        }
        BlockPos remoteCenter = new BlockPos(6_800_008, 80, 6_800_008);
        ChunkPos remoteChunk = new ChunkPos(remoteCenter);
        var remote = record(world, remoteCenter, Direction.NORTH, true);
        boolean forced = world.getForcedChunks().contains(remoteChunk.toLong());
        Runnable cleanup = () -> {
            data.colonies.remove(local.id);
            data.colonies.remove(remote.id);
            if (!forced) world.setChunkForced(remoteChunk.x, remoteChunk.z, false);
        };
        try {
            context.assertTrue(
                    world.getChunkManager().getWorldChunk(remoteChunk.x, remoteChunk.z) == null,
                    "The remote legacy fixture starts genuinely unloaded");
            var forcedBefore = world.getForcedChunks().toLongArray();
            BeaverLodgeLayout.step(world, data, remote, BeaverLodgeLayout.WORLD_BUDGET);
            context.assertTrue(
                    BeaverLodgeLayout.needsUpgrade(remote)
                            && world.getChunkManager().getWorldChunk(remoteChunk.x, remoteChunk.z) == null
                            && java.util.Arrays.equals(
                                    forcedBefore, world.getForcedChunks().toLongArray()),
                    "Correction defers unavailable terrain without requesting a chunk load or forced-chunk ticket");
            context.assertTrue(
                    BeaverLodgeLayout.step(world, data, remote, BeaverLodgeLayout.WORLD_BUDGET) == 0,
                    "Missing terrain retries are throttled");
            // Only the test now simulates the player loading this old colony's chunk.
            world.setChunkForced(remoteChunk.x, remoteChunk.z, true);
            world.getChunk(remoteChunk.x, remoteChunk.z);
            place(world, remote, Direction.NORTH, true);
            context.runAtTick(BeaverLodgeLayout.RETRY_TICKS + 2, () -> {
                try {
                    resolve(context, local);
                    resolve(context, remote);
                    for (BlockPos core : List.of(center, remoteCenter)) {
                        BlockPos oldBacking = backing(core, Direction.NORTH, 0);
                        var replacement = world.getBlockState(oldBacking);
                        context.assertTrue(
                                replacement.isAir()
                                        || replacement.isOf(BeaverStructures.LODGE)
                                                && replacement.get(BeaverLodgeBlock.ASSEMBLED)
                                                && BeaverLodgeBlock.corePos(replacement, oldBacking)
                                                        .equals(core),
                                "After loading, the obsolete solid dam is removed; only empty space or this lodge's actual fitted wall may replace it");
                    }
                    context.complete();
                } finally {
                    cleanup.run();
                }
            });
        } catch (RuntimeException | Error failure) {
            cleanup.run();
            throw failure;
        }
    }
}
