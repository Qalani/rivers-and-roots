package dev.riversandroots.test;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.journal.FieldJournalState;
import dev.riversandroots.journal.RiverJournal;
import dev.riversandroots.restoration.RestorationManager;
import dev.riversandroots.restoration.RestorationTaskRewards;
import dev.riversandroots.restoration.RestorationTier;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import dev.riversandroots.restoration.RiverkeeperRewardService;
import dev.riversandroots.restoration.core.Ecosystems;
import dev.riversandroots.restoration.core.TierSpec;
import dev.riversandroots.restoration.survey.RiverSection;
import dev.riversandroots.restoration.woodland.WoodlandEcology;
import dev.riversandroots.restoration.woodland.WoodlandForms;
import dev.riversandroots.restoration.woodland.WoodlandScanner;
import dev.riversandroots.restoration.woodland.WoodlandSection;
import java.util.*;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.noise.NoiseConfig;
import org.jetbrains.annotations.Nullable;

/**
 * Woodland restoration in the game: a Huge survey of real generated forest, the four anti-exploit rules through the
 * real ledger, two players, saving, and the calibration measurement behind woodland's units per Mark.
 */
public final class WoodlandGameTests implements FabricGameTest {
    private static final BlockPos TABLE = new BlockPos(1, 2, 1);
    private static final String[] SPECIES = {"oak", "birch", "dark_oak"};

    // A Huge survey of generated forest, and rule 1 on that real terrain

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "woodland_generated_0", tickLimit = 400)
    public void aHugeSurveyOfGeneratedForestOnSeedZeroAndClearFellingBeforeTheFirstSurvey(TestContext context) {
        forestSurvey(context, 0L, true);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "woodland_generated_6142", tickLimit = 400)
    public void aHugeSurveyOfGeneratedForestOnSeed6142(TestContext context) {
        forestSurvey(context, 6142L, false);
    }

    private static void forestSurvey(TestContext context, long seed, boolean fellAndReplant) {
        ServerWorld world = context.getWorld();
        long started = System.nanoTime();
        NoiseChunkGenerator generator = GeneratedTerrain.overworld(world);
        NoiseConfig noise = RiverEcology.generationNoise(world, generator, seed);
        BlockPos anchor = findForest(world, generator, noise);
        context.assertTrue(anchor != null, "A bounded search finds broadleaf forest for seed " + seed);
        ChunkPos center = new ChunkPos(anchor);
        var terrain = new GeneratedTerrain(world, seed, center, 4);
        TierSpec huge = Ecosystems.woodland().tier(RestorationTier.HUGE);
        WoodlandSection section = survey(terrain, anchor, huge);

        context.assertTrue(
                section.missingColumns() == 0 && !section.capacityLimited(),
                "Every footprint chunk was generated and the survey stayed within capacity");
        context.assertTrue(section.cells().size() >= 1500, "A Huge forest survey measures thousands of cells");
        context.assertTrue(
                WoodlandEcology.dominantForm(section).id().equals(WoodlandForms.BROADLEAF),
                "A forest is broadleaf woodland");

        // Every forest chunk carries its generated baseline, and the survey reads it cell by cell.
        int registeredChunks = 0, registeredCells = 0, footprintCells = 0, generatedCells = 0;
        long generatedWeighted = 0;
        List<ChunkPos> registrable = new ArrayList<>();
        for (int dx = -4; dx <= 4; dx++)
            for (int dz = -4; dz <= 4; dz++) {
                if (dx * dx + dz * dz > 16) continue;
                ChunkPos pos = new ChunkPos(center.x + dx, center.z + dz);
                Chunk chunk = terrain.chunk(pos.x, pos.z);
                var baseline = WoodlandEcology.generatedBaseline(chunk);
                context.assertTrue(
                        baseline.isPresent() == WoodlandEcology.woodlandBiome(chunk),
                        "A chunk has a generated woodland baseline exactly when its biome is woodland: " + pos);
                var cells = cellsIn(section, pos);
                footprintCells += cells.size();
                if (baseline.isEmpty()) continue;
                generatedCells += baseline.get().cells();
                generatedWeighted +=
                        (long) baseline.get().quality() * baseline.get().cells();
                for (var c : cells)
                    context.assertTrue(
                            c.eligible()
                                            == baseline.get()
                                                    .contains(
                                                            c.pos().getX(),
                                                            c.pos().getZ())
                                    && c.generatedBaselineQuality()
                                            == baseline.get().quality(),
                            "A surveyed cell is eligible exactly when its chunk's generated mask holds it");
                var registration = Ecosystems.woodland().register(world, section, pos, cells);
                if (registration == null) continue;
                context.assertTrue(
                        registration.baseline() >= baseline.get().quality(),
                        "A registered patch never starts below its generated quality");
                registeredChunks++;
                registeredCells += registration.columns().size();
                if (Math.abs(dx) + Math.abs(dz) == 2 && (dx == 0 || dz == 0)) registrable.add(pos);
            }
        context.assertTrue(registeredChunks >= 10, "Most of an untouched forest registers: " + registeredChunks);
        int quality = WoodlandEcology.quality(section);
        int generatedQuality = generatedCells == 0 ? 0 : (int) Math.round(generatedWeighted / (double) generatedCells);
        RiversAndRoots.LOGGER.info(
                "WOODLAND_CALIBRATION seed={} anchor={} cells={} footprintCells={} registeredChunks={}"
                        + " registeredCells={} quality={} generatedQuality={} form={} chunksGenerated={} ms={}",
                seed,
                anchor.toShortString(),
                section.cells().size(),
                footprintCells,
                registeredChunks,
                registeredCells,
                quality,
                generatedQuality,
                WoodlandEcology.dominantForm(section).id(),
                terrain.finished(),
                (System.nanoTime() - started) / 1_000_000);
        context.assertTrue(
                quality >= 15 && quality <= 70, "Vanilla forest starts well below the Huge target: " + quality);
        if (fellAndReplant) clearFellBeforeTheFirstSurvey(context, terrain, anchor, huge, registrable);
        context.complete();
    }

    /**
     * Rule 1: a chunk clear-felled before anyone surveyed it cannot register, and replanting the original wood pays no
     * uplift.
     */
    private static void clearFellBeforeTheFirstSurvey(
            TestContext context, GeneratedTerrain terrain, BlockPos anchor, TierSpec huge, List<ChunkPos> candidates) {
        context.assertTrue(!candidates.isEmpty(), "A registrable chunk two chunks from the anchor exists");
        ChunkPos felled = candidates.getFirst();
        Map<BlockPos, BlockState> original = new HashMap<>();
        BlockPos.Mutable p = new BlockPos.Mutable();
        for (int x = felled.getStartX() - 6; x <= felled.getEndX() + 6; x++)
            for (int z = felled.getStartZ() - 6; z <= felled.getEndZ() + 6; z++)
                for (int y = 50; y <= 170; y++) {
                    p.set(x, y, z);
                    Chunk chunk = terrain.chunk(x >> 4, z >> 4);
                    BlockState state = chunk.getBlockState(p);
                    if (state.isIn(BlockTags.LOGS) || state.isIn(BlockTags.LEAVES)) {
                        original.put(p.toImmutable(), state);
                        terrain.set(p, Blocks.AIR.getDefaultState());
                    }
                }
        context.assertTrue(original.size() > 200, "The clear-fell removed real trees: " + original.size());
        terrain.settle();
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            var table = new RiverSurveyTableBlockEntity(
                    context.getAbsolutePos(TABLE), RestorationContent.RIVER_SURVEY_TABLE.getDefaultState());
            table.select(Ecosystems.woodland());
            var project = table.selected();
            var felledSurvey = survey(terrain, anchor, huge);
            context.assertTrue(
                    Ecosystems.woodland()
                                    .register(context.getWorld(), felledSurvey, felled, cellsIn(felledSurvey, felled))
                            == null,
                    "A clear-felled chunk no longer covers its generated mask and cannot register");
            project.accept(felledSurvey);
            RiverkeeperRewardService.preview(player, project);
            var ledger = ledger(player);
            context.assertTrue(
                    patch(player, ledger, felled) == null, "The felled chunk has no uplift record after the survey");
            int registeredWhileFelled = ledger.rewardPatches().size();
            context.assertTrue(registeredWhileFelled > 0, "The rest of the forest registers");

            original.forEach(terrain::set);
            terrain.settle();
            var replanted = survey(terrain, anchor, huge);
            project.accept(replanted);
            var preview = RiverkeeperRewardService.preview(player, project);
            var record = patch(player, ledger, felled);
            context.assertTrue(record != null, "The replanted chunk covers its generated mask again and registers");
            var generated = WoodlandEcology.generatedBaseline(terrain.chunk(felled.x, felled.z))
                    .orElseThrow();
            context.assertTrue(
                    record.baselineQuality >= generated.quality(),
                    "Its baseline is at least the generated quality: " + record.baselineQuality + " < "
                            + generated.quality());
            context.assertTrue(
                    preview.availableMarks() == 0,
                    "Replanting the original wood pays no uplift: " + preview.availableMarks() + " Marks, uplift "
                            + preview.uplift());
        } finally {
            player.networkHandler.disconnect(Text.literal("Woodland felling fixture complete"));
        }
    }

    // The calibration measurement for rivers

    /** Set to run the river reach measurements, which take several minutes each. */
    private static final boolean CALIBRATION = System.getenv("RR_CALIBRATION") != null;

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "woodland_calibration_river_0", tickLimit = 1200)
    public void aHugeRiverReachOnSeedZeroIsMeasuredForCalibration(TestContext context) {
        riverReach(context, 0L);
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "woodland_calibration_river_6142",
            tickLimit = 1200)
    public void aHugeRiverReachOnSeed6142IsMeasuredForCalibration(TestContext context) {
        riverReach(context, 6142L);
    }

    /**
     * The water columns a Huge river survey would measure from a river on normal noise: surface water connected
     * by the river scanner's rule (four neighbours, at most 2 blocks of height between them, no ocean), within 300
     * blocks of path and 300 blocks of the start. It follows generated chunks, not the scanner itself, and works a
     * few seconds per tick until the reach is complete. It runs only when {@code RR_CALIBRATION} is set.
     */
    private static void riverReach(TestContext context, long seed) {
        if (!CALIBRATION) {
            context.complete();
            return;
        }
        ServerWorld world = context.getWorld();
        NoiseChunkGenerator generator = GeneratedTerrain.overworld(world);
        NoiseConfig noise = RiverEcology.generationNoise(world, generator, seed);
        ChunkPos start = findRiver(world, generator, noise);
        context.assertTrue(start != null, "A bounded search finds a river for seed " + seed);
        var reach = new RiverReach(new GeneratedTerrain(world, seed, start, 21), start);
        context.assertTrue(reach.origin != null, "The river chunk holds surface water");
        continueReach(context, reach, seed, generator, noise);
    }

    private static void continueReach(
            TestContext context, RiverReach reach, long seed, NoiseChunkGenerator generator, NoiseConfig noise) {
        if (!reach.advance(System.nanoTime() + 4_000_000_000L)) {
            context.waitAndRun(1, () -> continueReach(context, reach, seed, generator, noise));
            return;
        }
        ServerWorld world = context.getWorld();
        Map<Long, Integer> perChunk = new HashMap<>();
        for (BlockPos column : reach.columns.values())
            perChunk.merge(ChunkPos.toLong(column.getX() >> 4, column.getZ() >> 4), 1, Integer::sum);
        long weighted = 0;
        for (var entry : perChunk.entrySet()) {
            ChunkPos pos = new ChunkPos(entry.getKey());
            var sample =
                    RiverEcology.sampleGeneratedChunk(world, reach.terrain.chunk(pos.x, pos.z), generator, seed, noise);
            weighted += (long) RiverEcology.quality(sample) * entry.getValue();
        }
        int quality = (int) Math.round(weighted / (double) reach.columns.size());
        RiversAndRoots.LOGGER.info(
                "RIVER_CALIBRATION seed={} start={} columns={} chunks={} quality={} farthestPath={} limited={}"
                        + " chunksGenerated={} ms={}",
                seed,
                reach.origin.toShortString(),
                reach.columns.size(),
                perChunk.size(),
                quality,
                reach.farthest,
                reach.limited,
                reach.terrain.finished(),
                (System.nanoTime() - reach.started) / 1_000_000);
        context.assertTrue(reach.columns.size() >= 300, "A river reach of real size is measured");
        context.complete();
    }

    /** A breadth-first walk of connected surface water that can stop and resume between ticks. */
    private static final class RiverReach {
        private static final int[][] STEPS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        final GeneratedTerrain terrain;
        final long started = System.nanoTime();
        final Map<Long, BlockPos> columns = new HashMap<>();
        private final Map<Long, Integer> distance = new HashMap<>();
        private final ArrayDeque<BlockPos> queue = new ArrayDeque<>();

        @Nullable
        final BlockPos origin;

        boolean limited;
        int farthest;

        RiverReach(GeneratedTerrain terrain, ChunkPos start) {
            this.terrain = terrain;
            BlockPos found = null;
            for (int r = 0; r < 8 && found == null; r++)
                for (int dx = -r; dx <= r && found == null; dx++)
                    for (int dz = -r; dz <= r && found == null; dz++)
                        found = waterSurface(terrain, start.getCenterX() + dx, start.getCenterZ() + dz);
            origin = found;
            if (found != null) {
                columns.put(BlockPos.asLong(found.getX(), 0, found.getZ()), found);
                distance.put(BlockPos.asLong(found.getX(), 0, found.getZ()), 0);
                queue.add(found);
            }
        }

        /** Works until the deadline; true once the reach is complete or the safety limit stops it. */
        boolean advance(long deadline) {
            while (!queue.isEmpty()) {
                if (terrain.finished() > 1200) {
                    limited = true;
                    return true;
                }
                if (System.nanoTime() > deadline) return false;
                BlockPos from = queue.poll();
                int d = distance.get(BlockPos.asLong(from.getX(), 0, from.getZ())) + 1;
                if (d > 300) continue;
                for (int[] s : STEPS) {
                    int x = from.getX() + s[0], z = from.getZ() + s[1];
                    long key = BlockPos.asLong(x, 0, z);
                    if (distance.containsKey(key)) continue;
                    long ox = x - origin.getX(), oz = z - origin.getZ();
                    if (ox * ox + oz * oz > 300L * 300) continue;
                    BlockPos next = waterSurface(terrain, x, z);
                    if (next == null || Math.abs(next.getY() - from.getY()) > 2) continue;
                    distance.put(key, d);
                    columns.put(key, next);
                    farthest = Math.max(farthest, d);
                    queue.add(next);
                }
            }
            return true;
        }
    }

    @Nullable
    private static BlockPos waterSurface(GeneratedTerrain terrain, int x, int z) {
        Chunk chunk = terrain.chunk(x >> 4, z >> 4);
        if (chunk == null) return null;
        int y = chunk.sampleHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
        BlockPos pos = new BlockPos(x, y, z);
        if (!chunk.getBlockState(pos).getFluidState().isIn(FluidTags.WATER)) return null;
        if (chunk.getBiomeForNoiseGen(x >> 2, y >> 2, z >> 2).isIn(BiomeTags.IS_OCEAN)) return null;
        return pos;
    }

    @Nullable
    private static ChunkPos findRiver(ServerWorld world, NoiseChunkGenerator generator, NoiseConfig noise) {
        for (int z = -1536; z <= 1536; z += 32)
            for (int x = -1536; x <= 1536; x += 32) {
                int px = x + 8, pz = z + 8;
                var biome =
                        generator.getBiomeSource().getBiome(px >> 2, 62 >> 2, pz >> 2, noise.getMultiNoiseSampler());
                if (!biome.isIn(BiomeTags.IS_RIVER)) continue;
                int floor = generator.getHeight(px, pz, Heightmap.Type.OCEAN_FLOOR_WG, world, noise);
                if (floor >= 54 && floor <= 60) return new ChunkPos(px >> 4, pz >> 4);
            }
        return null;
    }

    /** A chunk centre in plain forest whose surroundings out to a Huge range are broadleaf woodland. */
    @Nullable
    private static BlockPos findForest(ServerWorld world, NoiseChunkGenerator generator, NoiseConfig noise) {
        var forest = world.getRegistryManager().get(RegistryKeys.BIOME).getEntry(BiomeKeys.FOREST);
        for (int z = -3072; z <= 3072; z += 96)
            for (int x = -3072; x <= 3072; x += 96) {
                int px = (x & ~15) + 8, pz = (z & ~15) + 8;
                int y = generator.getHeight(px, pz, Heightmap.Type.WORLD_SURFACE_WG, world, noise);
                if (y <= generator.getSeaLevel() + 1 || y > generator.getSeaLevel() + 40) continue;
                var biome = generator.getBiomeSource().getBiome(px >> 2, y >> 2, pz >> 2, noise.getMultiNoiseSampler());
                if (forest.isEmpty() || !biome.matchesKey(BiomeKeys.FOREST)) continue;
                boolean surrounded = true;
                for (int ring : new int[] {32, 60})
                    for (int a = 0; a < 8 && surrounded; a++) {
                        int qx = px + (int) Math.round(ring * Math.cos(a * Math.PI / 4)),
                                qz = pz + (int) Math.round(ring * Math.sin(a * Math.PI / 4));
                        var around = generator
                                .getBiomeSource()
                                .getBiome(qx >> 2, y >> 2, qz >> 2, noise.getMultiNoiseSampler());
                        surrounded = WoodlandForms.classify(around)
                                .map(f -> f.id().equals(WoodlandForms.BROADLEAF))
                                .orElse(false);
                    }
                if (surrounded) return new BlockPos(px, y, pz);
            }
        return null;
    }

    private static WoodlandSection survey(WoodlandScanner.Terrain terrain, BlockPos anchor, TierSpec tier) {
        var scanner = new WoodlandScanner(terrain, anchor, null, tier.range(), tier.maxColumns(), null);
        for (int i = 0; i < 1_000_000 && !scanner.isDone(); i++) scanner.step(256);
        return scanner.result();
    }

    private static List<WoodlandSection.Cell> cellsIn(WoodlandSection section, ChunkPos chunk) {
        return section.cells().stream()
                .filter(c -> c.pos().getX() >> 4 == chunk.x && c.pos().getZ() >> 4 == chunk.z)
                .toList();
    }

    // Rule 2: cutting down and replanting paid work does not pay again

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "woodland_rule_replant")
    public void removingAndReplacingPaidDeadWoodOrFellingAndReplantingCannotPayAgain(TestContext context) {
        var world = context.getWorld();
        var table = placedTable(context);
        BlockPos origin = stand0(context);
        BlockPos anchor = origin.add(10, 0, 10);
        Set<Long> logs = logsAround(anchor);
        loadPlan(context, table, origin, RestorationTier.SMALL, goal("deadwood_1", "woodland:deadwood", anchor, 5, 3));
        var player = playerAtTable(context);
        try {
            var project = table.selected();
            context.assertTrue(project.ecosystem() == Ecosystems.woodland(), "The saved selection is woodland");
            project.accept(stand(origin, false, Set.of(), c -> true, world.getTime()));
            RestorationManager.rewardPreview(player, table);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0, "Nothing is paid before the work");
            project.accept(stand(origin, false, logs, c -> true, world.getTime()));
            int paid = RestorationManager.awardTaskMarks(player, table);
            context.assertTrue(paid > 0, "Leaving dead wood pays once it is verified");
            context.assertTrue(
                    ledger(player).rewardedTasks().stream().anyMatch(k -> k.contains("woodland:deadwood")),
                    "The receipt is in the woodland ledger");
            project.accept(stand(origin, false, Set.of(), c -> true, world.getTime()));
            context.assertTrue(RestorationManager.awardTaskMarks(player, table) == 0, "Removing the logs pays nothing");
            project.accept(stand(origin, false, logs, c -> true, world.getTime()));
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0,
                    "Putting the same logs back cannot satisfy the task again");
            loadPlan(
                    context,
                    table,
                    origin,
                    RestorationTier.SMALL,
                    goal("deadwood_moved", "woodland:deadwood", anchor.add(2, 0, 1), 5, 3));
            project = table.selected();
            project.accept(stand(origin, false, logs, c -> true, world.getTime()));
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0,
                    "A goal moved over the same logs cannot pay for them again");
            context.assertTrue(
                    RestorationManager.marks(player) == paid, "Only the first task payment reached the wallet");

            project.accept(stand(origin, true, logs, c -> true, world.getTime()));
            context.assertTrue(RestorationManager.claimReward(player, project), "Real improvement pays uplift");
            int afterUplift = RestorationManager.marks(player);
            context.assertTrue(afterUplift > paid, "The uplift added Marks");
            var award = world.getServer().getAdvancementLoader().get(RiversAndRoots.id("restoration/living_wood"));
            context.assertTrue(
                    award != null
                            && player.getAdvancementTracker().getProgress(award).isDone(),
                    "Completing the woodland plan grants Living Wood");
            context.assertTrue(ledger(player).completedSites().size() == 1, "The completed site is recorded");
            project.accept(stand(origin, false, logs, c -> true, world.getTime()));
            context.assertFalse(RestorationManager.claimReward(player, project), "Felling the work pays nothing");
            project.accept(stand(origin, true, logs, c -> true, world.getTime()));
            context.assertFalse(
                    RestorationManager.claimReward(player, project), "Replanting what was already paid pays nothing");
            context.assertTrue(RestorationManager.marks(player) == afterUplift, "The wallet kept only real gains");
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Woodland replanting fixture complete"));
        }
    }

    // Rule 3: planting outside the original woodland does not enlarge the area

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "woodland_rule_area")
    public void plantingNewWoodNeverEnlargesARegisteredPatchOrRegistersPlains(TestContext context) {
        var world = context.getWorld();
        var table = detachedTable(context);
        int baseX = (new ChunkPos(context.getAbsolutePos(TABLE)).x + 2) * 16;
        int baseZ = new ChunkPos(context.getAbsolutePos(TABLE)).getStartZ();
        int y = context.getAbsolutePos(TABLE).getY();
        ChunkPos first = new ChunkPos(baseX >> 4, baseZ >> 4), plains = new ChunkPos(first.x + 3, first.z);
        var player = playerAtTable(context);
        try {
            var project = table.selected();
            // Three chunks of wood; the first is wooded only on its northern ten rows.
            project.accept(new WoodlandSection(
                    new BlockPos(baseX, y, baseZ),
                    chunkCells(baseX, y, baseZ, 3, (cx, row) -> cx > 0 || row < 10, cx -> true, world.getTime()),
                    List.of(),
                    List.of(),
                    world.getTime()));
            RiverkeeperRewardService.preview(player, project);
            var record = patch(player, ledger(player), first);
            context.assertTrue(record != null && record.columnCount() == 160, "The first patch is its 80 cells");
            // New trees fill the first chunk's open rows and a plains chunk beyond the wood.
            project.accept(new WoodlandSection(
                    new BlockPos(baseX, y, baseZ),
                    chunkCells(baseX, y, baseZ, 4, (cx, row) -> true, cx -> cx < 3, world.getTime()),
                    List.of(),
                    List.of(),
                    world.getTime()));
            RiverkeeperRewardService.preview(player, project);
            context.assertTrue(
                    patch(player, ledger(player), first).columnCount() == 160,
                    "A registered mask never grows: N stays at 80 cells");
            context.assertTrue(
                    patch(player, ledger(player), plains) == null, "New wood on plains never registers by area");
            context.assertTrue(ledger(player).rewardPatches().size() == 3, "Only the three original patches exist");
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Woodland area fixture complete"));
        }
    }

    // Rule 4: a column is paid by at most one ecosystem's ledger

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "woodland_rule_columns")
    public void aColumnPaidByTheRiverLedgerIsNeverPaidByTheWoodlandLedger(TestContext context) {
        var world = context.getWorld();
        var table = detachedTable(context);
        BlockPos seed = stand0(context);
        var player = playerAtTable(context);
        try {
            // Uplift: the river registers its water first; later woodland on the same columns is left out.
            var river = riverWater(seed, world.getTime());
            table.river().accept(river);
            RiverkeeperRewardService.preview(player, table.river());
            var notes = RiverJournal.state(world).notes(player.getUuid());
            context.assertTrue(!notes.rewardPatches.isEmpty(), "The river registered its water columns");
            var woodland = table.project(Ecosystems.woodland());
            woodland.accept(stand(seed, false, Set.of(), c -> true, world.getTime()));
            RiverkeeperRewardService.preview(player, woodland);
            var wood = ledger(player);
            context.assertTrue(!wood.rewardPatches().isEmpty(), "The woodland registered its own cells");
            for (var water : river.water()) {
                var riverPatch = notes.rewardPatches.get(key(player, new ChunkPos(water.pos())));
                var woodPatch = wood.rewardPatches().get(key(player, new ChunkPos(water.pos())));
                int even = water.pos().getX() & ~1;
                context.assertTrue(
                        riverPatch != null
                                && riverPatch.contains(
                                        water.pos().getX(), water.pos().getZ()),
                        "The river mask holds its water");
                context.assertTrue(
                        woodPatch == null
                                || !woodPatch.contains(even, water.pos().getZ())
                                        && !woodPatch.contains(
                                                even + 1, water.pos().getZ()),
                        "No woodland cell over a river column joins the woodland mask");
            }
            BlockPos dry = seed.add(4, 0, 10);
            var dryPatch = wood.rewardPatches().get(key(player, new ChunkPos(dry)));
            context.assertTrue(
                    dryPatch != null && dryPatch.contains(dry.getX(), dry.getZ()),
                    "Cells away from the river still register");

            // Tasks: a column credited to a river task kind is not new evidence for a woodland task.
            BlockPos anchor = seed.add(10, 0, 10);
            String dimension = world.getRegistryKey().getValue().toString();
            var riverKind = Ecosystems.river().taskKinds().getFirst().saveName();
            var riverTasks = notes.ledger(Ecosystems.river()).taskRewardPatches();
            for (long column : logsAround(anchor)) {
                BlockPos log = BlockPos.fromLong(column);
                // Only the cell's odd column was paid: the whole cell still counts as paid.
                riverTasks
                        .computeIfAbsent(
                                dimension + ":" + ChunkPos.toLong(log.getX() >> 4, log.getZ() >> 4),
                                ignored -> new FieldJournalState.TaskRewardPatch())
                        .credit(riverKind, log.getX() + 1, log.getZ());
            }
            var planner = Ecosystems.woodland().planner();
            var goal =
                    planner.goal("deadwood_1", Ecosystems.woodland().taskKinds().getFirst(), anchor, 5, 3);
            context.assertTrue(
                    goal.taskKind().saveName().equals("woodland:deadwood"), "The first woodland task is dead wood");
            var withLogs = stand(seed, false, logsAround(anchor), c -> true, world.getTime());
            var parts = planner.evidence(withLogs).parts(goal);
            var tier = Ecosystems.woodland().tier(RestorationTier.SMALL);
            context.assertTrue(parts.size() == 4, "Four logs are four parts of evidence");
            context.assertTrue(
                    RestorationTaskRewards.rewardState(notes, Ecosystems.woodland(), dimension, goal, tier, parts, 0)
                            == dev.riversandroots.network.RestorationPayload.TASK_REWARD_COVERED,
                    "Logs on columns the river already paid do not count");
            var elsewhere =
                    planner.goal("deadwood_2", Ecosystems.woodland().taskKinds().getFirst(), seed.add(30, 0, 4), 5, 3);
            var freshParts = planner.evidence(stand(seed, false, logsAround(seed.add(30, 0, 4)), c -> true, 0))
                    .parts(elsewhere);
            context.assertTrue(
                    RestorationTaskRewards.rewardState(
                                    notes, Ecosystems.woodland(), dimension, elsewhere, tier, freshParts, 0)
                            == dev.riversandroots.network.RestorationPayload.TASK_REWARD_VERIFYING,
                    "Logs on unpaid columns still pay");
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Woodland column fixture complete"));
        }
    }

    // Two players

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "woodland_two_players")
    public void twoPlayersRestoringTheSameWoodEachProgressOnTheirOwnLedger(TestContext context) {
        var world = context.getWorld();
        var table = placedTable(context);
        BlockPos origin = stand0(context);
        BlockPos anchor = origin.add(10, 0, 10);
        loadPlan(context, table, origin, RestorationTier.SMALL, goal("deadwood_1", "woodland:deadwood", anchor, 5, 3));
        var first = playerAtTable(context);
        var second = playerAtTable(context);
        try {
            var project = table.selected();
            project.accept(stand(origin, false, Set.of(), c -> true, world.getTime()));
            RestorationManager.rewardPreview(first, table);
            RestorationManager.rewardPreview(second, table);
            project.accept(stand(origin, true, logsAround(anchor), c -> true, world.getTime()));
            context.assertTrue(RestorationManager.claimReward(first, project), "The first player is paid");
            int paid = RestorationManager.marks(first);
            context.assertTrue(paid > 0 && RestorationManager.marks(second) == 0, "Wallets are separate");
            context.assertTrue(
                    RestorationManager.rewardPreview(second, table).availableMarks() > 0,
                    "The second player's uplift is still waiting for them");
            context.assertTrue(RestorationManager.claimReward(second, project), "The second player is paid too");
            context.assertTrue(
                    RestorationManager.marks(second) == paid, "Each player earns the same for the same work");
            context.assertFalse(RestorationManager.claimReward(first, project), "Neither can claim twice");
            context.assertTrue(RestorationManager.marks(first) == paid, "The first wallet is unchanged");
            context.complete();
        } finally {
            first.networkHandler.disconnect(Text.literal("Woodland first player done"));
            second.networkHandler.disconnect(Text.literal("Woodland second player done"));
        }
    }

    // Saving

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "woodland_save")
    public void theWoodlandLedgerAndTheTablesWoodlandSlotSurviveSaveAndReload(TestContext context) {
        var world = context.getWorld();
        var lookup = world.getRegistryManager();
        var table = detachedTable(context);
        BlockPos origin = stand0(context);
        var player = playerAtTable(context);
        try {
            var project = table.selected();
            project.selectSize(RestorationTier.SMALL);
            project.accept(stand(origin, false, Set.of(), c -> true, world.getTime()));
            context.assertTrue(project.plan() != null, "The woodland project planned from its survey");
            RiverkeeperRewardService.preview(player, project);
            var goals = project.plan().goals().stream()
                    .map(g -> g.key() + "|" + g.taskKind().saveName() + "|" + g.anchor())
                    .toList();

            NbtCompound saved = table.createNbt(lookup);
            context.assertTrue(
                    saved.getString("Ecosystem").equals("woodland"), "The selection is saved: " + saved.getKeys());
            var reloaded = new RiverSurveyTableBlockEntity(
                    context.getAbsolutePos(TABLE), RestorationContent.RIVER_SURVEY_TABLE.getDefaultState());
            reloaded.read(saved, lookup);
            var again = reloaded.selected();
            context.assertTrue(again.ecosystem() == Ecosystems.woodland(), "The table reopens on woodland");
            context.assertTrue(again.size() == RestorationTier.SMALL, "The woodland size is kept");
            context.assertTrue(origin.equals(again.seed()), "The woodland seed is kept");
            context.assertTrue(
                    again.plan() != null
                            && goals.equals(again.plan().goals().stream()
                                    .map(g -> g.key() + "|" + g.taskKind().saveName() + "|" + g.anchor())
                                    .toList()),
                    "The woodland plan's goals are kept exactly");
            context.assertTrue(
                    reloaded.river().plan() == null && reloaded.river().seed() == null, "The river slot stays empty");

            var journal = RiverJournal.state(world);
            var before = journal.existing(player.getUuid()).ledger(Ecosystems.woodland());
            var loaded = FieldJournalState.readNbt(journal.writeNbt(new NbtCompound(), lookup), lookup)
                    .existing(player.getUuid())
                    .ledger(Ecosystems.woodland());
            context.assertTrue(
                    !before.rewardPatches().isEmpty()
                            && before.rewardPatches()
                                    .keySet()
                                    .equals(loaded.rewardPatches().keySet()),
                    "Every woodland patch is reloaded");
            for (var entry : before.rewardPatches().entrySet()) {
                var copy = loaded.rewardPatches().get(entry.getKey());
                context.assertTrue(
                        copy.baselineQuality == entry.getValue().baselineQuality
                                && Arrays.equals(copy.waterMask, entry.getValue().waterMask),
                        "A reloaded patch keeps its baseline and mask");
            }
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Woodland save fixture complete"));
        }
    }

    // Fixtures

    private static RiverSurveyTableBlockEntity placedTable(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(TABLE);
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
        var table = (RiverSurveyTableBlockEntity) world.getBlockEntity(pos);
        table.select(Ecosystems.woodland());
        table.selected().selectSize(RestorationTier.SMALL);
        return table;
    }

    private static RiverSurveyTableBlockEntity detachedTable(TestContext context) {
        var table = new RiverSurveyTableBlockEntity(
                context.getAbsolutePos(TABLE), RestorationContent.RIVER_SURVEY_TABLE.getDefaultState());
        table.select(Ecosystems.woodland());
        table.selected().selectSize(RestorationTier.SMALL);
        return table;
    }

    private static ServerPlayerEntity playerAtTable(TestContext context) {
        var player = context.createMockCreativeServerPlayerInWorld();
        BlockPos pos = context.getAbsolutePos(TABLE);
        player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
        return player;
    }

    /** The corner of the synthetic stand: east of the table, on an even column. */
    private static BlockPos stand0(TestContext context) {
        BlockPos table = context.getAbsolutePos(TABLE);
        return new BlockPos((table.getX() + 4) & ~1, table.getY(), table.getZ() + 2);
    }

    private static FieldJournalState.Ledger ledger(ServerPlayerEntity player) {
        return RiverJournal.state(player.getServerWorld())
                .notes(player.getUuid())
                .ledger(Ecosystems.woodland());
    }

    private static String key(ServerPlayerEntity player, ChunkPos chunk) {
        return player.getServerWorld().getRegistryKey().getValue() + ":" + chunk.toLong();
    }

    @Nullable
    private static FieldJournalState.RewardPatch patch(
            ServerPlayerEntity player, FieldJournalState.Ledger ledger, ChunkPos chunk) {
        return ledger.rewardPatches().get(key(player, chunk));
    }

    private static NbtCompound goal(String key, String kind, BlockPos anchor, int radius, int required) {
        NbtCompound goal = new NbtCompound();
        goal.putString("Key", key);
        goal.putString("Kind", kind);
        goal.putLong("Anchor", anchor.asLong());
        goal.putInt("Radius", radius);
        goal.putInt("Required", required);
        return goal;
    }

    /** Loads a fixed woodland plan into the table, as a saved table would, and selects woodland. */
    private static void loadPlan(
            TestContext context,
            RiverSurveyTableBlockEntity table,
            BlockPos seed,
            RestorationTier size,
            NbtCompound... goals) {
        var lookup = context.getWorld().getRegistryManager();
        NbtCompound root = table.createNbt(lookup);
        NbtCompound woodland = new NbtCompound(), plan = new NbtCompound();
        woodland.putString("Tier", size.id());
        woodland.putLong("Seed", seed.asLong());
        plan.putLong("Seed", seed.asLong());
        NbtList list = new NbtList();
        list.addAll(Arrays.asList(goals));
        plan.put("Goals", list);
        woodland.put("Plan", plan);
        NbtCompound projects = new NbtCompound();
        projects.put("woodland", woodland);
        root.put("Projects", projects);
        root.putString("Ecosystem", "woodland");
        table.read(root, lookup);
    }

    /** Four cells of fallen logs around a point. */
    private static Set<Long> logsAround(BlockPos anchor) {
        int x = anchor.getX() & ~1, z = anchor.getZ();
        Set<Long> logs = new LinkedHashSet<>();
        for (int[] d : new int[][] {{-2, 0}, {2, 0}, {0, 1}, {0, -1}})
            logs.add(BlockPos.asLong(x + d[0], anchor.getY(), z + d[1]));
        return logs;
    }

    private static boolean share(int index, double share) {
        return Math.floor((index + 1) * share) > Math.floor(index * share);
    }

    private static int nth(int index, double share) {
        return (int) Math.floor((index + 1) * share);
    }

    /**
     * A 20 by 20 cell broadleaf stand. A poor stand is a plain oak wood with some grass; a rich one meets every
     * broadleaf target but dead wood. Dead wood lies only where {@code logs} says.
     */
    private static WoodlandSection stand(
            BlockPos origin, boolean rich, Set<Long> logs, Predicate<BlockPos> eligible, long time) {
        int cols = 20, rows = 20, n = cols * rows;
        var form = WoodlandForms.get(WoodlandForms.BROADLEAF);
        List<WoodlandSection.Cell> cells = new ArrayList<>();
        for (int row = 0; row < rows; row++)
            for (int col = 0; col < cols; col++) {
                int i = row * cols + col;
                BlockPos pos = new BlockPos((origin.getX() & ~1) + col * 2, origin.getY(), origin.getZ() + row);
                int canopy = 0, field = 0, understorey = 0;
                String species = "";
                boolean ground = false, veteran = false, sapling = false, clearing = false;
                if (!rich) {
                    if (share(i, .75)) {
                        canopy = 3;
                        species = "oak";
                    }
                    if (share(i + 1, .30)) field = WoodlandSection.GRASS;
                } else {
                    if (share(i, .05)) {
                        clearing = true;
                        field = WoodlandSection.FLOWER;
                    } else if (share(i, .75 / .95)) {
                        canopy = 3;
                        species = SPECIES[i % 3];
                    }
                    if (share(i + 1, .40))
                        field |= nth(i + 1, .40) % 2 == 0 ? WoodlandSection.GRASS : WoodlandSection.FERN;
                    if (share(i + 2, .15))
                        understorey = nth(i + 2, .15) % 2 == 0 ? WoodlandSection.AZALEA : WoodlandSection.BUSH;
                    ground = share(i + 3, .20);
                    veteran = share(i + 5, .05);
                    sapling = share(i + 6, .02);
                }
                int dead =
                        logs.contains(BlockPos.asLong(pos.getX(), pos.getY(), pos.getZ())) ? WoodlandSection.FALLEN : 0;
                cells.add(new WoodlandSection.Cell(
                        pos,
                        col * 2 + row,
                        form,
                        canopy,
                        species,
                        understorey,
                        sapling,
                        field,
                        ground,
                        dead,
                        veteran,
                        false,
                        false,
                        clearing,
                        eligible.test(pos),
                        -1,
                        0,
                        time));
            }
        return new WoodlandSection(origin, cells, List.of(), List.of(), time);
    }

    private interface Wooded {
        boolean test(int chunk, int row);
    }

    private interface Eligible {
        boolean test(int chunk);
    }

    /** Plain oak cells filling whole chunks eastward from a chunk corner. */
    private static List<WoodlandSection.Cell> chunkCells(
            int startX, int y, int startZ, int chunks, Wooded wooded, Eligible eligible, long time) {
        var form = WoodlandForms.get(WoodlandForms.BROADLEAF);
        List<WoodlandSection.Cell> cells = new ArrayList<>();
        for (int chunk = 0; chunk < chunks; chunk++)
            for (int row = 0; row < 16; row++)
                for (int col = 0; col < 8; col++) {
                    if (!wooded.test(chunk, row)) continue;
                    int x = startX + chunk * 16 + col * 2;
                    cells.add(new WoodlandSection.Cell(
                            new BlockPos(x, y, startZ + row),
                            x - startX + row,
                            form,
                            3,
                            "oak",
                            0,
                            false,
                            0,
                            false,
                            0,
                            false,
                            false,
                            false,
                            false,
                            eligible.test(chunk),
                            -1,
                            0,
                            time));
                }
        return cells;
    }

    /** Healthy synthetic river water: 21 by 2 columns from the seed. */
    private static RiverSection riverWater(BlockPos seed, long time) {
        var water = new ArrayList<RiverSection.WaterCell>();
        for (int x = 0; x <= 20; x++)
            for (int z = 0; z <= 1; z++)
                water.add(new RiverSection.WaterCell(
                        seed.add(x, 0, z), x + z, x % 3 == 0 ? 2 : 1, true, 15, true, 0, true, time));
        return new RiverSection(seed, water, List.of(), false, false, time);
    }
}
