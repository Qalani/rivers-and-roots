package dev.riversandroots.beaver.engineering;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ChunkTicketType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;

/** Real planned and executed rises, including interrupted construction and save/resume. */
public final class BeaverPoolRiseGameTests implements FabricGameTest {
    static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    private static final ChunkTicketType<UUID> FIXTURE_TICKET =
            ChunkTicketType.create("riversandroots_test_pool_hydrology", UUID::compareTo, 1000);

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_pool_one_block_rise",
            skyAccess = true,
            tickLimit = 200)
    public void aPlannedOneBlockRiseWaitsForConstructionAndPlacesRealSourceWater(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos anchor = new BlockPos(4_740_000, 64, 4_740_000);
        prepare(world, anchor, 2, 1, false);
        var colony = plan(context, world, anchor, Direction.NORTH);
        context.assertTrue(
                colony.surfaceY == anchor.getY() + 1,
                "The normal compact river chooses the actual one-block-rise profile");
        var data = BeaverEngineering.state(world);
        context.assertTrue(
                BeaverEngineering.fill(world, data, colony, 7) == 0
                        && colony.addedWater.isEmpty()
                        && colony.fillIndex == 0,
                "A completely planned but unbuilt dam cannot start any water placement");
        int part = Math.min(7, colony.work.size());
        for (int n = 0; n < part; n++) {
            apply(context, world, colony.work.get(n));
            colony.workIndex++;
        }
        context.assertTrue(
                BeaverEngineering.fill(world, data, colony, 7) == 0 && colony.fillIndex == 0,
                "A partly constructed dam cannot start the fill queue either");
        build(context, world, colony);
        colony.phase = BeaverEngineeringState.Phase.FILLING;
        finishFill(context, world, data, colony, 7);
        assertFilled(context, world, colony);
        BlockPos sample = anchor.north(10).up();
        context.assertTrue(
                world.getBlockState(sample).isOf(BeaverStructures.POND_WATER)
                        && world.getFluidState(sample).isStill(),
                "The finished pool contains a real still source one block above the original river");
        context.assertTrue(
                world.getBlockState(sample.down()).isOf(Blocks.WATER)
                        && !colony.addedWater.containsKey(sample.down().asLong()),
                "Existing river water is preserved without being claimed as colony-added water");
        System.out.println(
                "RR_BEAVER_POOL_RISE_PASS rise=1 actualPlanner=true actualFill=true sourceLayers=1 partialConstructionGuard=true owned="
                        + colony.addedWater.size());
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_pool_two_block_rise",
            skyAccess = true,
            tickLimit = 200)
    public void aHighNaturalBankSelectsAndFillsTheRealTwoBlockProfile(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos anchor = new BlockPos(4_742_000, 64, 4_742_000);
        prepare(world, anchor, 2, 1, true);
        var colony = plan(context, world, anchor, Direction.NORTH);
        context.assertTrue(
                colony.surfaceY == anchor.getY() + 2,
                "A constrained tall natural bank selects a real two-block planning option, without changing the saved surface manually; actual rise="
                        + (colony.surfaceY - anchor.getY()));
        context.assertTrue(
                colony.work.stream().anyMatch(w -> w.kind() == BeaverEngineering.WorkKind.EXCAVATE),
                "The accepted higher profile includes concrete lodge access excavation into the tall bank");
        var data = BeaverEngineering.state(world);
        build(context, world, colony);
        colony.phase = BeaverEngineeringState.Phase.FILLING;
        for (int n = 0;
                n < 20000 && colony.addedWater.size() < 12 && colony.phase == BeaverEngineeringState.Phase.FILLING;
                n++) {
            int used = BeaverEngineering.fill(world, data, colony, 11);
            context.assertTrue(
                    used >= 0 && used <= 11, "Retaining verification and writes share the caller's finite budget");
        }
        context.assertTrue(
                !colony.addedWater.isEmpty() && colony.phase == BeaverEngineeringState.Phase.FILLING,
                "The two-block fill makes real gradual progress before the checkpoint");
        data.colonies.put(colony.id, colony);
        BeaverEngineeringState saved;
        try {
            saved = BeaverEngineeringState.readNbt(
                    data.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager());
        } finally {
            data.colonies.remove(colony.id);
        }
        var resumed = saved.colonies.get(colony.id);
        context.assertTrue(
                resumed != null
                        && resumed.surfaceY == anchor.getY() + 2
                        && resumed.fillIndex == colony.fillIndex
                        && resumed.addedWater.equals(colony.addedWater),
                "The partly filled higher pool saves its exact surface, cursor and original block states");
        finishFill(context, world, saved, resumed, 11);
        assertFilled(context, world, resumed);
        for (int rise = 1; rise <= 2; rise++) {
            BlockPos sample = anchor.north(10).up(rise);
            context.assertTrue(
                    world.getBlockState(sample).isOf(BeaverStructures.POND_WATER)
                            && world.getFluidState(sample).isStill(),
                    "Both physical new layers exist as still source water: rise " + rise);
        }
        context.assertTrue(
                world.getBlockState(anchor.north(10).up(3)).isAir(), "The same pool stops at two blocks of rise");
        BlockPos original = anchor.north(10);
        BlockPos laterPlayerWater = anchor.north(10).up(2);
        world.setBlockState(laterPlayerWater, Blocks.WATER.getDefaultState(), FLAGS);
        saved.playerPlaced.add(laterPlayerWater.asLong());
        BeaverEngineering.beginDrain(saved, resumed, "Regression test opens the dam after its two-block fill");
        for (int n = 0; n < 10000 && !resumed.addedWater.isEmpty(); n++) {
            int used = BeaverEngineering.drain(world, saved, resumed, 13);
            context.assertTrue(used >= 0 && used <= 13, "Two-block recession keeps the same bounded work policy");
        }
        context.assertTrue(
                resumed.addedWater.isEmpty()
                        && world.getBlockState(original).isOf(Blocks.WATER)
                        && world.getBlockState(laterPlayerWater).isOf(Blocks.WATER),
                "Recession removes the raised owned water while preserving original water and later player water");
        System.out.println(
                "RR_BEAVER_POOL_RISE_PASS rise=2 actualPlanner=true actualFill=true sourceLayers=2 partialFillReload=true exactRecession=true");
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_pool_obstruction_resume",
            skyAccess = true,
            tickLimit = 200)
    public void aChangedLowerFillCellPausesAndResumesAfterSaveWithoutFloatingUpperWater(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos anchor = new BlockPos(4_744_000, 64, 4_744_000);
        prepare(world, anchor, 2, 1, false);
        var colony = plan(context, world, anchor, Direction.NORTH);
        build(context, world, colony);
        colony.phase = BeaverEngineeringState.Phase.FILLING;
        context.assertFalse(colony.fill.isEmpty(), "The river has actual new water targets");
        BlockPos blocked = BlockPos.fromLong(colony.fill.getFirst());
        context.assertTrue(world.getBlockState(blocked).isAir(), "The first real fill target starts unobstructed");
        world.setBlockState(blocked, Blocks.OAK_PLANKS.getDefaultState(), FLAGS);
        var data = BeaverEngineering.state(world);
        for (int n = 0; n < 1000; n++) {
            int used = BeaverEngineering.fill(world, data, colony, 17);
            context.assertTrue(used >= 0 && used <= 17, "Verification cannot overrun the allotted work while blocked");
        }
        context.assertTrue(
                colony.phase == BeaverEngineeringState.Phase.FILLING
                        && colony.fillIndex == 0
                        && colony.addedWater.isEmpty(),
                "A player block in the lowest pending cell pauses the exact queue position rather than skipping it and filling above");
        context.assertTrue(world.getBlockState(blocked).isOf(Blocks.OAK_PLANKS), "The changed block remains untouched");
        data.colonies.put(colony.id, colony);
        BeaverEngineeringState saved;
        try {
            saved = BeaverEngineeringState.readNbt(
                    data.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager());
        } finally {
            data.colonies.remove(colony.id);
        }
        var resumed = saved.colonies.get(colony.id);
        context.assertTrue(
                resumed != null && resumed.phase == BeaverEngineeringState.Phase.FILLING && resumed.fillIndex == 0,
                "Saving preserves the paused fill without marking construction complete or losing the blocked position");
        world.setBlockState(blocked, Blocks.AIR.getDefaultState(), FLAGS);
        finishFill(context, world, saved, resumed, 17);
        assertFilled(context, world, resumed);
        context.assertTrue(
                world.getBlockState(blocked).isOf(BeaverStructures.POND_WATER),
                "Removing the obstruction allows this exact first cell to fill");
        System.out.println(
                "RR_BEAVER_POOL_OBSTRUCTION_RESUME_PASS protectedLowerCell=true unchangedCursor=true saveReload=true resumedSource=true");
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_pool_chunk_resume",
            skyAccess = true,
            tickLimit = 500)
    public void anUnloadedRetainingChunkPausesAnAlreadyVerifiedFillAndRevalidatesOnReturn(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos anchor = new BlockPos(4_750_008, 64, 4_750_008);
        prepare(world, anchor, 2, 1, false);
        var colony = plan(context, world, anchor, Direction.NORTH);
        build(context, world, colony);
        colony.phase = BeaverEngineeringState.Phase.FILLING;
        var data = BeaverEngineering.state(world);
        for (int n = 0;
                n < 10000 && colony.addedWater.size() < 4 && colony.phase == BeaverEngineeringState.Phase.FILLING;
                n++) {
            int used = BeaverEngineering.fill(world, data, colony, 13);
            context.assertTrue(used >= 0 && used <= 13, "The initial verified partial fill respects its caller budget");
        }
        context.assertTrue(
                !colony.addedWater.isEmpty() && colony.phase == BeaverEngineeringState.Phase.FILLING,
                "The real pond has previously verified its supports and placed water before terrain disappears");
        Set<ChunkPos> supportChunks = new LinkedHashSet<>(), retained = new LinkedHashSet<>();
        for (long value : colony.dam) supportChunks.add(new ChunkPos(BlockPos.fromLong(value)));
        for (long value : colony.boundary) supportChunks.add(new ChunkPos(BlockPos.fromLong(value)));
        ChunkPos nextTarget = new ChunkPos(BlockPos.fromLong(colony.fill.get(colony.fillIndex)));
        ChunkPos missing = supportChunks.stream()
                .filter(p -> !p.equals(nextTarget))
                .max(Comparator.comparingLong(p -> {
                    long dx = p.getCenterX() - anchor.getX(), dz = p.getCenterZ() - anchor.getZ();
                    return dx * dx + dz * dz;
                }))
                .orElseThrow();
        context.assertTrue(
                world.getChunkManager().getWorldChunk(missing.x, missing.z) != null,
                "The chosen retaining chunk starts physically present and was part of the completed verification");
        retained.add(new ChunkPos(anchor));
        retained.addAll(supportChunks);
        for (var work : colony.work) retained.add(new ChunkPos(work.pos()));
        for (long value : colony.fill) retained.add(new ChunkPos(BlockPos.fromLong(value)));
        retained.remove(missing);
        UUID residency = UUID.randomUUID();
        boolean[] finished = {false};
        Runnable cleanup = () -> {
            if (finished[0]) return;
            finished[0] = true;
            for (ChunkPos chunk : retained) world.getChunkManager().removeTicket(FIXTURE_TICKET, chunk, 0, residency);
        };
        try {
            // FULL-only fixture tickets hold the remaining structure without the
            // neighbouring FULL radius that a force-loaded ticking chunk adds.
            // The production fill itself may never request either kind of ticket.
            for (ChunkPos chunk : retained) {
                world.getChunkManager().addTicket(FIXTURE_TICKET, chunk, 0, residency);
                world.getChunk(chunk.x, chunk.z);
            }
            world.getChunkManager().save(false);
            long prepared = world.getTime();
            long[] absentSince = {-1};
            int savedCursor = colony.fillIndex;
            var savedWater = new LinkedHashMap<>(colony.addedWater);
            long[] forcedBefore = world.getForcedChunks().toLongArray();
            context.runAtEveryTick(() -> {
                if (finished[0]) return;
                try {
                    long now = world.getTime();
                    if (absentSince[0] < 0) {
                        if (now - prepared < 100
                                || world.getChunkManager().getWorldChunk(missing.x, missing.z) != null) {
                            context.assertTrue(
                                    now - prepared < 400,
                                    "The actual retaining chunk must unload once temporary fixture preparation tickets expire");
                            return;
                        }
                        absentSince[0] = now;
                    }
                    context.assertTrue(
                            world.getChunkManager().getWorldChunk(missing.x, missing.z) == null,
                            "The required retaining chunk stays genuinely absent while filling is attempted");
                    for (int attempt = 0; attempt < 3; attempt++) {
                        context.assertTrue(
                                BeaverEngineering.fill(world, data, colony, 17) == 0,
                                "No water work is charged or executed while a required support chunk is unavailable");
                        context.assertTrue(
                                colony.phase == BeaverEngineeringState.Phase.FILLING
                                        && colony.fillIndex == savedCursor
                                        && colony.addedWater.equals(savedWater),
                                "Missing terrain preserves the fill cursor and owned water without declaring a false breach");
                    }
                    context.assertTrue(
                            Arrays.equals(forcedBefore, world.getForcedChunks().toLongArray())
                                    && world.getChunkManager().getWorldChunk(missing.x, missing.z) == null,
                            "Production filling never force-loads or synchronously retrieves the absent support");
                    if (now - absentSince[0] < 40) return;
                    // Only the fixture now simulates the player returning to the
                    // saved bank. Its terrain is read back from the actual chunk.
                    retained.add(missing);
                    world.getChunkManager().addTicket(FIXTURE_TICKET, missing, 0, residency);
                    world.getChunk(missing.x, missing.z);
                    context.assertTrue(
                            world.getChunkManager().getWorldChunk(missing.x, missing.z) != null,
                            "The same saved support chunk has genuinely returned");
                    context.assertTrue(
                            BeaverEngineering.fill(world, data, colony, 1) == 1
                                    && colony.fillIndex == savedCursor
                                    && colony.addedWater.equals(savedWater),
                            "A bounded first slice revalidates the returned retaining structure before any source is placed");
                    finishFill(context, world, data, colony, 17);
                    assertFilled(context, world, colony);
                    context.assertTrue(
                            colony.addedWater.size() > savedWater.size(),
                            "The unchanged pending pool makes real water progress after its supports return");
                    System.out.println(
                            "RR_BEAVER_POOL_CHUNK_RESUME_PASS actualUnload=true noForcedLoads=true unchangedCursor=true noFalseBreach=true revalidated=true resumedSources=true");
                    cleanup.run();
                    context.complete();
                } catch (RuntimeException | Error failure) {
                    cleanup.run();
                    throw failure;
                }
            });
        } catch (RuntimeException | Error failure) {
            cleanup.run();
            throw failure;
        }
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_pool_drain_budget",
            skyAccess = true,
            tickLimit = 100)
    public void unavailableAndProtectedDrainEntriesConsumeBudgetAndResumeWithoutLosingOwnership(TestContext context) {
        ServerWorld world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos absent = new BlockPos(26_800_008, 80, 26_800_008), loaded = absent.east(32);
        ChunkPos missing = new ChunkPos(absent);
        context.assertTrue(
                world.getChunkManager().getWorldChunk(missing.x, missing.z) == null,
                "The remote saved-water chunk starts genuinely unavailable");
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), absent, null, world.getTime());
        colony.phase = BeaverEngineeringState.Phase.DRAINING;
        colony.addedWater.put(absent.asLong(), Blocks.AIR.getDefaultState());
        colony.addedWater.put(absent.south().asLong(), Blocks.AIR.getDefaultState());
        for (int n = 0; n < 3; n++) {
            BlockPos p = loaded.south(n);
            world.setBlockState(p.down(), Blocks.DIRT.getDefaultState(), FLAGS);
            world.setBlockState(p, BeaverStructures.POND_WATER.getDefaultState(), FLAGS);
            colony.addedWater.put(
                    p.asLong(), n == 0 ? Blocks.DANDELION.getDefaultState() : Blocks.AIR.getDefaultState());
        }
        BlockPos originalWater = loaded.west(2);
        world.setBlockState(originalWater, Blocks.WATER.getDefaultState(), FLAGS);
        context.assertTrue(
                world.getChunkManager().getWorldChunk(missing.x, missing.z) == null,
                "Preparing the loaded cells does not retrieve the separate unavailable chunk");
        boolean[] deny = {true};
        int[] protectionChecks = {0};
        UUID protectedColony = colony.id;
        BeaverEngineering.ALLOW_CHANGE.register((checkedWorld, pos, id) -> {
            if (deny[0] && protectedColony.equals(id)) {
                protectionChecks[0]++;
                return false;
            }
            return true;
        });
        try {
            var saved = new LinkedHashMap<>(colony.addedWater);
            long[] forcedBefore = world.getForcedChunks().toLongArray();
            int used = BeaverEngineering.drain(world, data, colony, 2);
            context.assertTrue(
                    used == 2 && protectionChecks[0] == 0,
                    "The first two unavailable entries spend the exact allowance before any later loaded protection hook can be reached");
            context.assertTrue(
                    colony.phase == BeaverEngineeringState.Phase.DRAINING
                            && colony.addedWater.equals(saved)
                            && java.util.List.copyOf(colony.addedWater.keySet())
                                    .equals(java.util.List.copyOf(saved.keySet()))
                            && world.getChunkManager().getWorldChunk(missing.x, missing.z) == null
                            && Arrays.equals(
                                    forcedBefore, world.getForcedChunks().toLongArray()),
                    "An unavailable drain slice preserves every owned entry and its order without loading or forcing terrain");
            for (int n = 0; n < 3; n++)
                context.assertTrue(
                        world.getBlockState(loaded.south(n)).isOf(BeaverStructures.POND_WATER),
                        "No loaded source later in the queue is changed by an exhausted unavailable slice");

            // Only the fixture loads the old chunk and restores its actual saved
            // managed source cells; production must resume from the same ledger.
            world.getChunk(missing.x, missing.z);
            for (BlockPos p : new BlockPos[] {absent, absent.south()}) {
                world.setBlockState(p.down(), Blocks.DIRT.getDefaultState(), FLAGS);
                world.setBlockState(p, BeaverStructures.POND_WATER.getDefaultState(), FLAGS);
            }
            deny[0] = false;
            context.assertTrue(
                    BeaverEngineering.drain(world, data, colony, 2) == 2
                            && colony.addedWater.size() == 3
                            && world.getBlockState(absent).isAir()
                            && world.getBlockState(absent.south()).isAir(),
                    "Returning terrain resumes exact original-state cleanup for the two pending owned sources");
            deny[0] = true;
            protectionChecks[0] = 0;
            saved = new LinkedHashMap<>(colony.addedWater);
            used = BeaverEngineering.drain(world, data, colony, 2);
            context.assertTrue(
                    used == 2
                            && protectionChecks[0] == 2
                            && colony.addedWater.equals(saved)
                            && java.util.List.copyOf(colony.addedWater.keySet())
                                    .equals(java.util.List.copyOf(saved.keySet())),
                    "Exactly two real permission checks exhaust the slice; the third denied entry is not scanned or retired");
            for (int n = 0; n < 3; n++)
                context.assertTrue(
                        world.getBlockState(loaded.south(n)).isOf(BeaverStructures.POND_WATER),
                        "Denied source water and its original restoration state remain untouched");
            deny[0] = false;
            context.assertTrue(
                    BeaverEngineering.drain(world, data, colony, 2) == 2 && colony.addedWater.size() == 1,
                    "Permission restoration resumes bounded cleanup without skipping preserved entries");
            context.assertTrue(
                    BeaverEngineering.drain(world, data, colony, 2) == 1
                            && colony.addedWater.isEmpty()
                            && colony.phase == BeaverEngineeringState.Phase.ABANDONED
                            && world.getBlockState(loaded).isOf(Blocks.DANDELION)
                            && world.getBlockState(loaded.south()).isAir()
                            && world.getBlockState(loaded.south(2)).isAir()
                            && world.getBlockState(originalWater).isOf(Blocks.WATER),
                    "Completed recession restores the real plant and air states, retires all ownership, and preserves unrelated original water");
            System.out.println(
                    "RR_BEAVER_POOL_DRAIN_BUDGET_PASS unavailableCharged=true protectionChecksBounded=true preservedOrder=true noForcedLoads=true resumedOwnershipCleanup=true");
            context.complete();
        } finally {
            deny[0] = false;
        }
    }

    static BeaverEngineeringState.Colony plan(
            TestContext context, ServerWorld world, BlockPos anchor, Direction upstream) {
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, null, world.getTime());
        colony.directionChosen = true;
        colony.upstream = upstream;
        var planner = new BeaverPondPlanner(world, colony);
        for (int n = 0; n < 12000 && !planner.done(); n++) {
            int used = planner.step(37);
            context.assertTrue(used >= 0 && used <= 37, "Every terrain planning slice is finite");
        }
        context.assertTrue(
                planner.done() && !planner.failed(),
                "This real terrain must produce a complete finite plan: " + planner.progressNotice() + "; "
                        + planner.reason());
        return colony;
    }

    static void prepare(ServerWorld world, BlockPos anchor, int halfWidth, int depth, boolean tallBank) {
        for (int dx = -49; dx <= 49; dx++)
            for (int dz = -49; dz <= 49; dz++) {
                boolean river = Math.abs(dx) <= halfWidth;
                int ground = river ? -depth : tallBank ? 12 : 0;
                // A narrow natural ascent reaches a high shoulder. It provides a real
                // route, but no three-wide low pad that the lower profile could use.
                if (tallBank && dx == 3 && dz <= -6 && dz >= -14) ground = -dz - 6;
                if (tallBank && dx == 4 && dz == -14) ground = 8;
                for (int dy = -13; dy <= 15; dy++) {
                    BlockState state = dy <= ground
                            ? Blocks.DIRT.getDefaultState()
                            : river && dy <= 0 ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState();
                    world.setBlockState(anchor.add(dx, dy, dz), state, FLAGS);
                }
            }
    }

    static void build(TestContext context, ServerWorld world, BeaverEngineeringState.Colony colony) {
        while (colony.workIndex < colony.work.size()) apply(context, world, colony.work.get(colony.workIndex++));
    }

    private static void apply(TestContext context, ServerWorld world, BeaverEngineering.WorkTarget work) {
        context.assertTrue(
                BeaverSettlementPlanner.canWork(work, world.getBlockState(work.pos())),
                "The physically executed ordered construction transition is allowed: " + work);
        world.setBlockState(work.pos(), work.state(), FLAGS);
    }

    static void finishFill(
            TestContext context,
            ServerWorld world,
            BeaverEngineeringState data,
            BeaverEngineeringState.Colony colony,
            int budget) {
        for (int n = 0; n < 30000 && colony.phase == BeaverEngineeringState.Phase.FILLING; n++) {
            int before = colony.addedWater.size(), used = BeaverEngineering.fill(world, data, colony, budget);
            context.assertTrue(
                    used >= 0 && used <= budget && colony.addedWater.size() - before <= budget,
                    "Every actual fill slice includes containment reads and at most the caller's allowance of water writes");
        }
        context.assertTrue(
                colony.phase == BeaverEngineeringState.Phase.ESTABLISHED && colony.fillIndex == colony.fill.size(),
                "A built contained pond reaches its exact final fill cursor: " + colony.notice + " " + colony.fillIndex
                        + "/" + colony.fill.size());
    }

    static void assertFilled(TestContext context, ServerWorld world, BeaverEngineeringState.Colony colony) {
        context.assertFalse(colony.addedWater.isEmpty(), "The impoundment has placed physical owned water");
        Set<Long> targets = new HashSet<>(colony.fill);
        for (long value : colony.addedWater.keySet()) {
            BlockPos p = BlockPos.fromLong(value);
            context.assertTrue(
                    targets.contains(value) && p.getY() <= colony.surfaceY && p.getY() <= colony.anchor.getY() + 2,
                    "Every newly placed source is inside the planned footprint and the two-block rise limit");
            context.assertTrue(
                    world.getBlockState(p).isOf(BeaverStructures.POND_WATER)
                            && world.getFluidState(p).isStill(),
                    "Every owned target is an actual still water source");
            BlockState below = world.getBlockState(p.down());
            context.assertTrue(
                    below.getFluidState().isIn(FluidTags.WATER)
                            || below.isSolidBlock(world, p.down())
                            || BeaverDamLayout.retainsWater(below),
                    "Bottom-up execution leaves no floating upper layer above an empty lower cell: " + p);
        }
        for (long value : colony.boundary) {
            BlockPos p = BlockPos.fromLong(value);
            BlockState block = world.getBlockState(p);
            context.assertTrue(
                    block.isSolidBlock(world, p) || BeaverDamLayout.retainsWater(block),
                    "Every wetted boundary row remains physically contained");
        }
    }
}
