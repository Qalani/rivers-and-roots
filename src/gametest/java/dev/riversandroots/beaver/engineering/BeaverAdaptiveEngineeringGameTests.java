package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.worldgen.ModWorldGeneration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.collection.BoundedRegionArray;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.AbstractChunkHolder;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkGenerationSteps;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.noise.NoiseConfig;

/** Uses only 1.7.0 public/package APIs so the same source can reproduce the old rejection. */
public final class BeaverAdaptiveEngineeringGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "beaver_adaptive_real_workers",
            skyAccess = true,
            tickLimit = 18000)
    public void workersExcavateAnAbruptNaturalBankThenBuildAndEnterTheirOwnLodge(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos base = context.getAbsolutePos(BlockPos.ORIGIN);
        // Coordinate-dependent dam shoulders can already form a natural ascent at
        // some origins. Select a nearby real terrain case that still needs cuts;
        // keep every excavation, autonomous construction and entry assertion below.
        // GameTests run at a random origin each time, and at some origins none of
        // the original eight offsets needs cuts. Replaying three such recorded
        // failures found a working offset at indices 9, 10 and 12 of this list;
        // the extra offsets are only tried after the original eight.
        ExcavationFixture selected = null;
        for (BlockPos offset : excavationOffsets()) {
            BlockPos candidateOrigin = base.add(offset);
            prepare(world, candidateOrigin, Profile.ABRUPT_SOIL);
            List<BlockPos> candidateTrees = trees(world, candidateOrigin, Profile.ABRUPT_SOIL);
            var candidate = new BeaverEngineeringState.Colony(
                    UUID.randomUUID(), candidateOrigin.add(48, 2, 48), null, world.getTime());
            candidate.directionChosen = true;
            candidate.upstream = Direction.NORTH;
            var planned = finish(context, world, candidate);
            if (!planned.failed()
                    && candidate.work.stream().anyMatch(w -> w.kind() == BeaverEngineering.WorkKind.EXCAVATE)) {
                selected = new ExcavationFixture(candidateOrigin, candidateTrees, candidate, planned);
                break;
            }
        }
        context.assertTrue(
                selected != null,
                "The finite nearby terrain cases must include a supported plan that genuinely requires excavation");
        BlockPos origin = selected.origin(), anchor = origin.add(48, 2, 48);
        List<BlockPos> trees = selected.trees();
        var data = BeaverEngineering.state(world);
        var colony = selected.colony();
        var planner = selected.planner();
        context.assertTrue(
                !planner.failed() && colony.phase == BeaverEngineeringState.Phase.BUILDING,
                "Beavers must make a bounded stepped approach through this abrupt natural-soil bank: "
                        + planner.reason());
        List<BeaverEngineering.WorkTarget> cuts = colony.work.stream()
                .filter(w -> w.kind() == BeaverEngineering.WorkKind.EXCAVATE)
                .toList();
        context.assertTrue(
                !cuts.isEmpty(), "The accepted bank requires real excavation work rather than a relaxed green label");
        assertBoundedEarthwork(context, world, colony);
        for (var cut : cuts)
            context.assertTrue(
                    world.getBlockState(cut.pos()).isIn(BlockTags.DIRT),
                    "Planning leaves the actual ramp soil untouched until a worker removes it");
        System.out.println("RR_ADAPTIVE_WORKERS_PLAN lodge="
                + colony.lodge.subtract(anchor).toShortString()
                + " cuts="
                + cuts.stream()
                        .map(c -> c.pos().subtract(anchor).toShortString())
                        .toList()
                + " trees="
                + trees.stream().map(p -> p.subtract(anchor).toShortString()).toList()
                + " work=" + colony.work.size());
        data.colonies.put(colony.id, colony);
        // As with the read-only terrain planner above, finish the bounded staging
        // search before spawning workers so a failure distinguishes site selection
        // from the workers' later route to that selected site. No blocks are placed.
        for (int n = 0; n < 2048 && colony.stockpile == null; n++)
            BeaverColonyPreparation.step(world, data, colony, 32);
        BlockPos stagingProbe = anchor.east(9).up(3);
        context.assertTrue(
                colony.stockpile != null,
                "A natural supported staging bank exists: search=" + colony.stockpileSearchIndex
                        + ", next=" + colony.nextStockpileSearch + ", now=" + world.getTime() + ", probe="
                        + stagingProbe.subtract(anchor).toShortString()
                        + ", valid=" + BeaverColonyPreparation.validStockpileOrSite(world, colony, stagingProbe)
                        + ", alter=" + BeaverEngineering.canAlterNaturalBlock(world, stagingProbe, colony.id)
                        + ", state=" + world.getBlockState(stagingProbe) + ", support="
                        + world.getBlockState(stagingProbe.down())
                        + ", fluid=" + world.getFluidState(stagingProbe) + ", workColumn="
                        + colony.work.stream()
                                .anyMatch(w -> w.pos().getX() == stagingProbe.getX()
                                        && w.pos().getZ() == stagingProbe.getZ()));
        System.out.println("RR_ADAPTIVE_STAGING planned="
                + colony.stockpile.subtract(anchor).toShortString() + " search=" + colony.stockpileSearchIndex
                + " clearance=" + colony.clearanceScanIndex + "/" + colony.clearanceWorkSize + " roots="
                + colony.clearanceRoots.size() + " noInjectedConstruction=true");
        List<BeaverEntity> workers = new ArrayList<>();
        for (int x : new int[] {47, 49}) {
            BeaverEntity worker = BeaverContent.BEAVER.create(world);
            context.assertTrue(worker != null, "The adaptive project has a real worker");
            BlockPos p = origin.add(x, 2, 49);
            worker.refreshPositionAndAngles(p.getX() + .5, p.getY() + .4, p.getZ() + .5, 0, 0);
            worker.setColony(colony.id);
            worker.setPersistent();
            context.assertTrue(world.spawnEntity(worker), "The worker spawns in the existing river");
            workers.add(worker);
        }
        boolean[] resting = {false};
        for (int at : new int[] {3000, 7000, 12000, 17000})
            context.runAtTick(at, () -> {
                var next = BeaverEngineering.nextWork(world, colony.id);
                System.out.println("RR_ADAPTIVE_WORKERS_PROGRESS tick=" + at + " phase=" + colony.phase + " work="
                        + colony.workIndex + "/" + colony.work.size()
                        + " next="
                        + (next == null
                                ? "none"
                                : next.kind() + "@"
                                        + next.pos().subtract(anchor).toShortString())
                        + " lodge=" + colony.lodge.subtract(anchor).toShortString()
                        + " workers="
                        + workers.stream().map(w -> workerState(w, anchor)).toList());
            });
        context.addInstantFinalTask(() -> {
            String detail = "phase=" + colony.phase + ", work=" + colony.workIndex + "/" + colony.work.size()
                    + ", notice=" + colony.notice
                    + ", anchor=" + anchor.toShortString() + ", lodge="
                    + colony.lodge.subtract(anchor).toShortString()
                    + ", forage="
                    + (colony.forage == null
                            ? "none"
                            : colony.forage.subtract(anchor).toShortString())
                    + ", plannedPile="
                    + (colony.stockpile == null
                            ? "none"
                            : colony.stockpile.subtract(anchor).toShortString())
                    + ", actualPile="
                    + (BeaverEngineering.stockpile(world, colony.id) == null
                            ? "none"
                            : BeaverEngineering.stockpile(world, colony.id)
                                    .subtract(anchor)
                                    .toShortString())
                    + ", stagingSearch=" + colony.stockpileSearchIndex + " next=" + colony.nextStockpileSearch + " now="
                    + world.getTime()
                    + ", clearance=" + colony.clearanceScanIndex + "/" + colony.clearanceWorkSize + " roots="
                    + colony.clearanceRoots.size()
                    + ", testStaging="
                    + BeaverColonyPreparation.validStockpileOrSite(
                            world, colony, anchor.east(9).up(3))
                    + ", workers="
                    + workers.stream().map(w -> workerState(w, anchor)).toList();
            context.assertTrue(
                    colony.phase == BeaverEngineeringState.Phase.ESTABLISHED,
                    "Live AI must finish the additional engineering: " + detail);
            context.assertTrue(
                    colony.workIndex == colony.work.size()
                            && world.getBlockState(colony.lodge).isOf(BeaverStructures.LODGE),
                    "Workers, rather than the fixture, construct the complete usable home");
            context.assertTrue(
                    cuts.stream().allMatch(c -> !world.getBlockState(c.pos()).isIn(BlockTags.DIRT)),
                    "The original ramp soil has actually been removed by the colony");
            context.assertTrue(
                    colony.fill.isEmpty() || !colony.addedWater.isEmpty(),
                    "Every plan that raises water supports actual bounded filling; an existing usable pool may keep its level");
            context.assertTrue(
                    trees.stream()
                            .anyMatch(p -> world.getBlockState(p).isOf(BeaverContent.GNAWED_LOG)
                                    || world.getBlockState(p.up()).isOf(BeaverContent.GNAWED_LOG)
                                    || world.getBlockState(p).isAir()),
                    "The colony gathers its structural timber from natural trees, including completed felling");
            context.assertTrue(
                    workers.stream().allMatch(BeaverEntity::isAlive), "Both workers survive the additional earthworks");
            BeaverEntity resident = workers.getFirst();
            if (!resting[0]) {
                resident.setHealth(1);
                resting[0] = true;
            }
            double dx = resident.getX() - colony.lodge.getX() - .5, dz = resident.getZ() - colony.lodge.getZ() - .5;
            context.assertTrue(
                    dx * dx + dz * dz < .22 * .22
                            && resident.getY() >= colony.lodge.getY()
                            && resident.getY() < colony.lodge.getY() + .2,
                    "The newly engineered approach remains usable after filling: resident=" + resident.getPos()
                            + ", lodge=" + colony.lodge);
            context.assertTrue(
                    resident.activity() == BeaverEntity.RESTING
                            && resident.getHealth() > 1
                            && world.isSpaceEmpty(resident),
                    "The actual hollow lodge admits sheltered rest and recovery");
            System.out.println("RR_ADAPTIVE_WORKERS_SUCCESS cuts=" + cuts.size() + " work=" + colony.work.size()
                    + " water=" + colony.addedWater.size() + " lodge="
                    + colony.lodge.subtract(anchor).toShortString()
                    + " enteredAndResting=true noInjectedConstruction=true");
            workers.forEach(BeaverEntity::discard);
            colony.phase = BeaverEngineeringState.Phase.ABANDONED;
        });
    }

    private record ExcavationFixture(
            BlockPos origin, List<BlockPos> trees, BeaverEngineeringState.Colony colony, BeaverPondPlanner planner) {}

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_adaptive_rough_soil",
            skyAccess = true,
            tickLimit = 100)
    public void unevenSoftBanksKeepRealCutBeforeBuildWorkThroughSaveLoadAndPermissionChecks(TestContext context) {
        var world = context.getWorld();
        BlockPos origin = new BlockPos(4_000_000, 62, 4_000_000);
        prepare(world, origin, Profile.ROUGH_SOIL);
        BlockPos anchor = origin.add(48, 2, 48);
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, null, world.getTime());
        colony.directionChosen = true;
        var planner = finish(context, world, colony);
        context.assertTrue(
                !planner.failed(),
                "Small natural soil knobs can be graded into a supported pad and approach: " + planner.reason());
        assertBoundedEarthwork(context, world, colony);
        List<BeaverEngineering.WorkTarget> cuts = colony.work.stream()
                .filter(w -> w.kind() == BeaverEngineering.WorkKind.EXCAVATE)
                .toList();
        context.assertTrue(!cuts.isEmpty(), "Uneven banks require physical soil removal in their issued work queue");
        Map<Long, Integer> previousCutY = new HashMap<>();
        Set<BlockPos> builtPositions = new HashSet<>();
        for (var work : colony.work) {
            if (work.kind() == BeaverEngineering.WorkKind.EXCAVATE) {
                long column = ((long) work.pos().getX() << 32) ^ (work.pos().getZ() & 0xffffffffL);
                context.assertTrue(
                        !builtPositions.contains(work.pos())
                                && work.pos().getY() <= previousCutY.getOrDefault(column, Integer.MAX_VALUE),
                        "Each column is cut from its top down before later construction reuses the excavated cell");
                previousCutY.put(column, work.pos().getY());
            } else builtPositions.add(work.pos());
        }
        var data = BeaverEngineering.state(world);
        data.colonies.put(colony.id, colony);
        var restored = BeaverEngineeringState.readNbt(
                        data.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager())
                .colonies
                .get(colony.id);
        context.assertTrue(
                restored != null && restored.work.equals(colony.work),
                "Save/load retains every ordered cut and later build target, including shared positions");
        data.colonies.put(restored.id, restored);
        BeaverEntity worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "The real work API receives a living beaver");
        try {
            // This fixture tests real ordered soil transitions, not the independent
            // timber-gathering AI. Service the same prerequisite scan and provide
            // its bound shared store before invoking the construction executor.
            for (int n = 0; n < 2048 && (!BeaverColonyPreparation.ready(restored) || restored.stockpile == null); n++)
                BeaverColonyPreparation.step(world, data, restored, 32);
            context.assertTrue(
                    BeaverColonyPreparation.ready(restored) && restored.stockpile != null,
                    "The saved work footprint completes preparation and has a staging site");
            world.setBlockState(restored.stockpile, BeaverStructures.STOCKPILE.getDefaultState(), FLAGS);
            var pile = (BeaverStockpileBlockEntity) world.getBlockEntity(restored.stockpile);
            context.assertTrue(
                    pile != null && pile.bind(restored.id), "The fixture supplies the actual colony-bound stockpile");
            pile.deposit(BeaverEngineeringState.MAX_WORK);
            worker.setColony(restored.id);
            int actions = 0;
            boolean protectedCutChecked = false;
            Set<BlockPos> completedCuts = new HashSet<>();
            while (actions++ < colony.work.size() * 2 && completedCuts.size() < cuts.size()) {
                var target = BeaverEngineering.nextWork(world, restored.id);
                context.assertTrue(
                        target != null, "The saved construction queue reaches every required cut in its actual order");
                if (target.needsWood() && worker.constructionTimber() == 0) {
                    worker.refreshPositionAndAngles(
                            restored.stockpile.getX() + 2.7,
                            restored.stockpile.getY(),
                            restored.stockpile.getZ() + .5,
                            0,
                            0);
                    context.assertTrue(
                            BeaverEngineering.collectConstructionTimber(world, restored.id, worker) > 0,
                            "Structural jobs first receive physically collected personal supplies");
                }
                worker.refreshPositionAndAngles(
                        target.pos().getX() + 2.4,
                        target.pos().getY(),
                        target.pos().getZ() + .5,
                        0,
                        0);
                if (target.kind() == BeaverEngineering.WorkKind.EXCAVATE && !protectedCutChecked) {
                    BlockState original = world.getBlockState(target.pos());
                    int before = restored.workIndex;
                    // Simple placed restoration soil is now editable. A real building material
                    // occupying the queued cut still pauses the executor until it is removed.
                    world.setBlockState(target.pos(), Blocks.OAK_PLANKS.getDefaultState(), FLAGS);
                    data.playerPlaced.add(target.pos().asLong());
                    context.assertTrue(
                            !BeaverEngineering.work(world, restored.id, worker)
                                    && world.getBlockState(target.pos()).isOf(Blocks.OAK_PLANKS)
                                    && restored.workIndex == before,
                            "A newly protected construction target pauses actual work without removing a block or advancing progress");
                    world.setBlockState(target.pos(), original, FLAGS);
                    data.playerPlaced.remove(target.pos().asLong());
                    protectedCutChecked = true;
                }
                context.assertTrue(
                        BeaverEngineering.work(world, restored.id, worker),
                        "An authorised nearby worker executes each planned support or natural-soil cut");
                if (target.kind() == BeaverEngineering.WorkKind.EXCAVATE) {
                    context.assertTrue(
                            world.getBlockState(target.pos()).isAir(),
                            "Each soil cut becomes actual empty space before any later job reuses that cell");
                    completedCuts.add(target.pos());
                }
            }
            context.assertTrue(
                    protectedCutChecked && completedCuts.size() == cuts.size(),
                    "Every planned cut executes, including the cut paused by a new player placement");
            System.out.println("RR_ADAPTIVE_CUT_QUEUE_SUCCESS cuts=" + cuts.size() + " work=" + restored.work.size()
                    + " savedOrder=true protectedTargetPaused=true actualCuts=true");
            context.complete();
        } finally {
            worker.discard();
            for (var cut : cuts) data.playerPlaced.remove(cut.pos().asLong());
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_adaptive_hard_limits",
            skyAccess = true,
            tickLimit = 100)
    public void StoneCliffsProtectedWaterfrontsAndDeepUnsupportedGroundRemainUnsuitable(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        int index = 0;
        for (Profile profile : List.of(Profile.STONE_CLIFF, Profile.PROTECTED, Profile.VOID)) {
            BlockPos origin = new BlockPos(4_200_000 + index++ * 256, 62, 4_200_000);
            prepare(world, origin, profile);
            BlockPos anchor = origin.add(48, 2, 48);
            var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, null, world.getTime());
            colony.directionChosen = true;
            Set<BlockPos> protectedBlocks = new HashSet<>();
            if (profile == Profile.PROTECTED)
                for (int x = 0; x <= 96; x++)
                    for (int z = 0; z <= 96; z++)
                        if (!bayWater(x, z)) {
                            BlockPos p = origin.add(x, ground(x, z, profile), z);
                            data.playerPlaced.add(p.asLong());
                            protectedBlocks.add(p);
                        }
            int[] before = terrain(world, origin);
            try {
                var planner = finish(context, world, colony);
                context.assertTrue(
                        planner.failed() && colony.phase == BeaverEngineeringState.Phase.ABANDONED,
                        "Bounded ecosystem engineering must still reject " + profile
                                + " rather than approve arbitrary terrain");
                context.assertTrue(
                        colony.work.isEmpty() && colony.fill.isEmpty(),
                        "A rejected hard-limit case commits no construction or water queue");
                context.assertTrue(
                        java.util.Arrays.equals(before, terrain(world, origin)),
                        "Rejection does not demolish or reshape the unsuitable bank");
                System.out.println(
                        "RR_ADAPTIVE_REJECTED profile=" + profile + " reason=" + planner.reason() + " unchanged=true");
            } finally {
                protectedBlocks.forEach(p -> data.playerPlaced.remove(p.asLong()));
            }
        }
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_adaptive_generated_river",
            skyAccess = true,
            tickLimit = 1000)
    public void realNoiseGeneratedRiverBanksReceiveBoundedPhysicalPlansWithoutHandFlattening(TestContext context) {
        ServerWorld world = context.getWorld();
        long seed = 0;
        ChunkPos sourceCenter = new ChunkPos(40, -48);
        NoiseChunkGenerator generator =
                (NoiseChunkGenerator) WorldPresets.getDefaultOverworldOptions(world.getRegistryManager())
                        .chunkGenerator();
        var noise = RiverEcology.generationNoise(world, generator, seed);
        GeneratedReach reach = new GeneratedReach(world, generator, noise, seed, sourceCenter);
        reach.populate();
        // Copy the actual generated column states into an isolated, loaded server-world fixture.
        // The planner needs real ServerWorld collision/permission semantics; the terrain is not
        // a hand-shaped bay and is never smoothed into a prescribed lodge footprint.
        BlockPos destination = new BlockPos(4_400_000, 0, 4_400_000);
        int offsetX = destination.getX() - sourceCenter.getStartX(),
                offsetZ = destination.getZ() - sourceCenter.getStartZ();
        for (int cx = sourceCenter.x - 3; cx <= sourceCenter.x + 3; cx++)
            for (int cz = sourceCenter.z - 3; cz <= sourceCenter.z + 3; cz++) {
                var chunk = reach.chunk(cx, cz);
                for (int x = cx * 16; x < cx * 16 + 16; x++)
                    for (int z = cz * 16; z < cz * 16 + 16; z++)
                        for (int y = 49; y <= 84; y++) {
                            BlockPos source = new BlockPos(x, y, z);
                            world.setBlockState(
                                    new BlockPos(x + offsetX, y, z + offsetZ), chunk.getBlockState(source), FLAGS);
                        }
            }
        List<BlockPos> sampled = new ArrayList<>();
        for (int dx = 1; dx <= 14; dx += 3)
            for (int dz = 1; dz <= 14; dz += 3) {
                BlockPos source = new BlockPos(sourceCenter.getStartX() + dx, 62, sourceCenter.getStartZ() + dz);
                if (reach.chunk(sourceCenter.x, sourceCenter.z)
                                .getBlockState(source)
                                .getFluidState()
                                .isIn(FluidTags.WATER)
                        && !reach.chunk(sourceCenter.x, sourceCenter.z)
                                .getBlockState(source.up())
                                .getFluidState()
                                .isIn(FluidTags.WATER)) sampled.add(source.add(offsetX, 0, offsetZ));
            }
        context.assertTrue(
                sampled.size() >= 4,
                "The deterministic real-noise river supplies several independent physical anchor checks");
        // Even spacing through the fixed sample prevents choosing only a post-hoc successful cell.
        List<BlockPos> anchors = new ArrayList<>();
        int count = Math.min(8, sampled.size());
        for (int n = 0; n < count; n++) anchors.add(sampled.get(n * sampled.size() / count));
        int accepted = 0, adapted = 0;
        for (BlockPos anchor : anchors) {
            var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, null, world.getTime());
            var planner = finish(context, world, colony);
            long cuts = colony.work.stream()
                    .filter(w -> w.kind() == BeaverEngineering.WorkKind.EXCAVATE)
                    .count();
            if (!planner.failed()) {
                accepted++;
                if (cuts > 0) adapted++;
                assertBoundedEarthwork(context, world, colony);
                context.assertTrue(
                        !colony.dam.isEmpty()
                                && !colony.boundary.isEmpty()
                                && colony.work.stream().anyMatch(w -> w.state().isOf(BeaverStructures.LODGE)),
                        "A successful natural terrain result contains a retained connected habitat, actual dam and actual lodge work");
            }
            System.out.println("RR_ADAPTIVE_NATURAL_SAMPLE seed=" + seed + " source=" + (anchor.getX() - offsetX)
                    + ",62," + (anchor.getZ() - offsetZ) + " accepted=" + !planner.failed() + " cuts=" + cuts + " work="
                    + colony.work.size() + " reason=" + planner.reason());
        }
        System.out.println("RR_ADAPTIVE_NATURAL_RESULT seed=" + seed + " sourceChunk=" + sourceCenter + " accepted="
                + accepted + "/" + anchors.size() + " adaptive=" + adapted
                + " generatedChunks=49 copiedTerrainUnflattened=true");
        context.assertTrue(
                accepted > 0,
                "A sampled normal-noise river must offer at least one genuinely buildable bounded plan after adaptive engineering");
        context.complete();
    }

    private static final class GeneratedReach {
        final ServerWorld world;
        final NoiseChunkGenerator generator;
        final NoiseConfig noise;
        final long seed;
        final ChunkPos center;
        final BoundedRegionArray<AbstractChunkHolder> holders;

        GeneratedReach(
                ServerWorld world, NoiseChunkGenerator generator, NoiseConfig noise, long seed, ChunkPos center) {
            this.world = world;
            this.generator = generator;
            this.noise = noise;
            this.seed = seed;
            this.center = center;
            holders = BoundedRegionArray.create(center.x, center.z, 9, (x, z) -> {
                var chunk = new ProtoChunk(
                        new ChunkPos(x, z),
                        UpgradeData.NO_UPGRADE_DATA,
                        world,
                        world.getRegistryManager().get(RegistryKeys.BIOME),
                        null);
                chunk.setStatus(ChunkStatus.CARVERS);
                return new AbstractChunkHolder(chunk.getPos()) {
                    @Override
                    public int getLevel() {
                        return 0;
                    }

                    @Override
                    public int getCompletedLevel() {
                        return 0;
                    }

                    @Override
                    public Chunk getUncheckedOrNull(ChunkStatus status) {
                        return chunk;
                    }

                    @Override
                    public ChunkStatus getActualStatus() {
                        return chunk.getStatus();
                    }
                };
            });
        }

        ProtoChunk chunk(int x, int z) {
            return (ProtoChunk) holders.get(x, z).getUncheckedOrNull(ChunkStatus.CARVERS);
        }

        ChunkRegion region(int x, int z) {
            return new ChunkRegion(
                    world, holders, ChunkGenerationSteps.GENERATION.get(ChunkStatus.FEATURES), chunk(x, z)) {
                @Override
                public long getSeed() {
                    return seed;
                }

                @Override
                public int getSeaLevel() {
                    return generator.getSeaLevel();
                }
            };
        }

        void populate() {
            for (int x = center.x - 3; x <= center.x + 3; x++)
                for (int z = center.z - 3; z <= center.z + 3; z++) {
                    var chunk = chunk(x, z);
                    var region = region(x, z);
                    var structures = world.getStructureAccessor().forRegion(region);
                    generator
                            .populateBiomes(noise, Blender.getNoBlending(), structures, chunk)
                            .join();
                    generator
                            .populateNoise(Blender.getNoBlending(), noise, structures, chunk)
                            .join();
                }
            for (int x = center.x - 3; x <= center.x + 3; x++)
                for (int z = center.z - 3; z <= center.z + 3; z++) {
                    var region = region(x, z);
                    var chunk = chunk(x, z);
                    generator.buildSurface(region, world.getStructureAccessor().forRegion(region), noise, chunk);
                    Heightmap.populateHeightmaps(
                            chunk,
                            EnumSet.of(
                                    Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                                    Heightmap.Type.WORLD_SURFACE_WG,
                                    Heightmap.Type.OCEAN_FLOOR_WG));
                }
            var features = world.getRegistryManager().get(RegistryKeys.PLACED_FEATURE);
            for (int x = center.x - 3; x <= center.x + 3; x++)
                for (int z = center.z - 3; z <= center.z + 3; z++) {
                    var region = region(x, z);
                    var chunk = chunk(x, z);
                    long mixed = seed ^ new ChunkPos(x, z).toLong();
                    features.entryOf(ModWorldGeneration.RIVER_TERRAIN)
                            .value()
                            .generate(
                                    region,
                                    generator,
                                    Random.create(mixed),
                                    chunk.getPos().getStartPos());
                    features.entryOf(ModWorldGeneration.RIVER_HABITAT)
                            .value()
                            .generate(
                                    region,
                                    generator,
                                    Random.create(mixed + 1),
                                    chunk.getPos().getStartPos());
                }
        }
    }

    private static void assertBoundedEarthwork(
            TestContext context, ServerWorld world, BeaverEngineeringState.Colony colony) {
        Map<Long, Integer> cutsByColumn = new HashMap<>();
        for (var job : colony.work) {
            long x = (long) job.pos().getX() - colony.anchor.getX(),
                    z = (long) job.pos().getZ() - colony.anchor.getZ();
            context.assertTrue(
                    x * x + z * z <= 48L * 48, "Every adaptive work target stays within the original basin radius");
            context.assertTrue(
                    !BeaverEngineering.knownPlayerBuild(world, job.pos()),
                    "No proposed adaptive work targets player construction");
            if (job.kind() == BeaverEngineering.WorkKind.EXCAVATE) {
                BlockState old = world.getBlockState(job.pos());
                context.assertTrue(
                        job.state().isAir()
                                && (old.isIn(BlockTags.DIRT)
                                        || old.isOf(Blocks.MUD)
                                        || old.isOf(Blocks.SAND)
                                        || old.isOf(Blocks.GRAVEL)),
                        "Adaptive excavation removes eligible natural soil, never rock, logs or arbitrary construction");
                long key = ((long) job.pos().getX() << 32) ^ (job.pos().getZ() & 0xffffffffL);
                cutsByColumn.merge(key, 1, Integer::sum);
            }
        }
        context.assertTrue(
                cutsByColumn.values().stream().allMatch(n -> n <= 4),
                "No adaptive column is cut by more than the four-block soil grading allowance");
    }
    /** Read-only failure diagnostics; no navigation or private worker state is changed. */
    private static String workerState(BeaverEntity worker, BlockPos anchor) {
        String gnaw = "unavailable";
        try {
            var field = BeaverEntity.class.getDeclaredField("gnawTarget");
            field.setAccessible(true);
            Object value = field.get(worker);
            gnaw = value instanceof BlockPos pos ? pos.subtract(anchor).toShortString() : "none";
        } catch (ReflectiveOperationException ignored) {
        }
        var navigation = worker.getNavigation();
        var path = navigation.getCurrentPath();
        var control = worker.getMoveControl();
        return "{pos=" + worker.getPos().subtract(Vec3d.of(anchor)) + ",activity=" + worker.activity() + ",wood="
                + worker.materials()
                + ",gnaw=" + gnaw + ",destination="
                + (worker.destination() == null
                        ? "none"
                        : worker.destination().subtract(anchor).toShortString())
                + ",idle=" + navigation.isIdle() + ",path="
                + (path == null
                        ? "none"
                        : path.getTarget().subtract(anchor).toShortString()
                                + "/reaches=" + path.reachesTarget() + "/node=" + path.getCurrentNodeIndex() + "/"
                                + path.getLength()
                                + "/at="
                                + (path.isFinished()
                                        ? "done"
                                        : path.getCurrentNodePos()
                                                .subtract(anchor)
                                                .toShortString()))
                + ",collision=" + worker.horizontalCollision + ",grounded=" + worker.isOnGround()
                + ",control="
                + new Vec3d(control.getTargetX(), control.getTargetY(), control.getTargetZ()).subtract(Vec3d.of(anchor))
                + "}";
    }

    /** The original eight offsets in their original order, then every other offset up to two blocks away. */
    private static List<BlockPos> excavationOffsets() {
        List<BlockPos> offsets = new ArrayList<>(List.of(
                BlockPos.ORIGIN,
                new BlockPos(1, 0, 0),
                new BlockPos(0, 0, 1),
                new BlockPos(-1, 0, 0),
                new BlockPos(0, 0, -1),
                new BlockPos(1, 0, 1),
                new BlockPos(-1, 0, -1),
                new BlockPos(2, 0, -1)));
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++) {
                BlockPos offset = new BlockPos(dx, 0, dz);
                if (!offsets.contains(offset)) offsets.add(offset);
            }
        return offsets;
    }

    private static BeaverPondPlanner finish(
            TestContext context, ServerWorld world, BeaverEngineeringState.Colony colony) {
        for (var chunk : BeaverPlanningChunks.footprint(colony.anchor)) world.getChunk(chunk.x, chunk.z);
        BeaverPondPlanner planner = new BeaverPondPlanner(world, colony);
        for (int n = 0; n < 5000 && !planner.done(); n++) {
            int used = planner.step(37);
            context.assertTrue(used >= 0 && used <= 37, "Adaptive planning obeys the same finite caller work budget");
        }
        context.assertTrue(planner.done(), "Adaptive planning must finish within a finite work allowance");
        return planner;
    }

    private enum Profile {
        ABRUPT_SOIL,
        ROUGH_SOIL,
        STONE_CLIFF,
        PROTECTED,
        VOID
    }

    private static int ground(int x, int z, Profile profile) {
        if (bayWater(x, z)) return 1;
        // Keep the same abrupt shoreline as the autonomous test. Two local soil knobs
        // roughen the west-bank pad without making its short approach exceed the cut cap.
        return switch (profile) {
            case ROUGH_SOIL -> 4 + (z == 36 && x == 37 ? 2 : z == 36 && x == 38 ? 1 : 0);
            case STONE_CLIFF -> 8;
            case VOID -> -6;
            default -> 4;
        };
    }

    private static void prepare(ServerWorld world, BlockPos origin, Profile profile) {
        for (int x = -2; x <= 98; x++)
            for (int z = -2; z <= 98; z++) {
                int ground = ground(x, z, profile);
                boolean water = bayWater(x, z);
                for (int y = -5; y <= 14; y++) {
                    BlockState state = y <= ground
                            ? (profile == Profile.STONE_CLIFF
                                            ? Blocks.STONE
                                            : profile == Profile.PROTECTED && !water && y == ground
                                                    ? Blocks.OAK_PLANKS
                                                    : Blocks.DIRT)
                                    .getDefaultState()
                            : water && y == 2 ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState();
                    world.setBlockState(origin.add(x, y, z), state, FLAGS);
                }
            }
    }

    private static List<BlockPos> trees(ServerWorld world, BlockPos origin, Profile profile) {
        List<BlockPos> roots = new ArrayList<>();
        for (int[] p : new int[][] {{42, 48}, {54, 48}, {43, 54}, {53, 54}}) {
            BlockPos root = origin.add(p[0], ground(p[0], p[1], profile) + 1, p[1]);
            roots.add(root);
            for (int y = 0; y < 4; y++) world.setBlockState(root.up(y), Blocks.OAK_LOG.getDefaultState(), FLAGS);
            for (int x = -1; x <= 1; x++)
                for (int z = -1; z <= 1; z++)
                    world.setBlockState(
                            root.add(x, 4, z),
                            Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                            FLAGS);
        }
        return roots;
    }

    private static boolean bayWater(int x, int z) {
        return x >= 46 && x <= 50 && z >= 28 || x >= 42 && x <= 57 && z >= 30 && z <= 40;
    }

    private static int[] terrain(ServerWorld world, BlockPos origin) {
        int[] values = new int[101 * 101 * 20];
        int n = 0;
        for (int x = -2; x <= 98; x++)
            for (int z = -2; z <= 98; z++)
                for (int y = -5; y <= 14; y++)
                    values[n++] = Block.getRawIdFromState(world.getBlockState(origin.add(x, y, z)));
        return values;
    }
}
