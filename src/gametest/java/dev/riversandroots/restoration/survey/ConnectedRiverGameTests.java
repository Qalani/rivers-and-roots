package dev.riversandroots.restoration.survey;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

/** Physical terrain tests for connected selection and the saved dynamic task plan. */
public final class ConnectedRiverGameTests implements FabricGameTest {
    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "connected_river_bend",
            skyAccess = true,
            tickLimit = 300)
    public void surveyFollowsBentWaterForFiftyStepsAndLeavesDisconnectedPoolsOut(TestContext context) {
        BlockPos origin = prepare(context);
        ServerWorld world = context.getWorld();
        for (int x = 4; x <= 39; x++) water(world, origin.add(x, 3, 4), 1);
        for (int z = 5; z <= 39; z++) water(world, origin.add(39, 3, z), 1);
        for (int x = 15; x <= 18; x++) for (int z = 8; z <= 11; z++) water(world, origin.add(x, 3, z), 1);
        var scan = new ConnectedRiverScanner(world, origin.add(4, 4, 2), null, 50);
        context.assertTrue(scan.step(0) == 0 && !scan.isDone(), "Zero budget must not inspect terrain");
        RiverSection section = finish(context, scan, 3);
        context.assertTrue(
                section.water().size() == 51,
                "A one-cell-wide bend includes seed plus exactly fifty water steps: "
                        + section.water().size());
        context.assertTrue(has(section, origin.add(39, 3, 19)), "Water fifty steps around the bend remains selected");
        context.assertTrue(
                !has(section, origin.add(39, 3, 39)),
                "A point within fifty straight-line blocks but seventy water steps is outside the reach");
        context.assertTrue(
                !has(section, origin.add(16, 3, 9)), "A nearby disconnected pond must not join the selected river");
        context.assertTrue(section.limited(), "The map reports its path-length boundary");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "connected_river_evidence",
            skyAccess = true,
            tickLimit = 300)
    public void depthPlantGroupsAndWaterloggedSolidBedsAreReadFromRealTerrain(TestContext context) {
        BlockPos origin = prepare(context);
        ServerWorld world = context.getWorld();
        for (int x = 4; x <= 20; x++) water(world, origin.add(x, 3, 8), 2);
        Block riffle = Registries.BLOCK.get(Identifier.of("riversandroots", "riffle_gravel"));
        context.assertTrue(riffle != Blocks.AIR, "The thematic riffle block is registered");
        BlockState gravel = riffle.getDefaultState();
        if (gravel.contains(Properties.WATERLOGGED)) gravel = gravel.with(Properties.WATERLOGGED, true);
        set(world, origin.add(8, 2, 8), gravel);
        set(world, origin.add(7, 4, 7), Blocks.SUGAR_CANE.getDefaultState());
        set(world, origin.add(9, 4, 7), Blocks.DANDELION.getDefaultState());
        set(world, origin.add(11, 4, 7), Blocks.OAK_LEAVES.getDefaultState());
        set(world, origin.add(13, 4, 7), Blocks.OAK_LOG.getDefaultState());
        set(world, origin.add(12, 3, 8), Blocks.SEAGRASS.getDefaultState());
        var section = finish(context, new ConnectedRiverScanner(world, origin.add(4, 4, 6), null, 50), 5);
        var shallow = section.water().stream()
                .filter(c -> c.pos().equals(origin.add(8, 3, 8)))
                .findFirst()
                .orElseThrow();
        context.assertTrue(
                shallow.depth() == 1 && shallow.riffleBed(),
                "A waterlogged solid riffle bed stops depth counting and supports a one-block shallow");
        context.assertTrue(
                section.water().stream().anyMatch(c -> c.depth() == 2), "Unmodified water remains two blocks deep");
        int groups = 0;
        for (var c : section.water()) groups |= c.plantMask();
        context.assertTrue(
                (groups & 15) == 15,
                "Real cane, flowers, aquatic plants and woody growth form four distinct groups: " + groups);
        context.assertTrue(
                section.banks().stream().anyMatch(RiverSection.BankCell::woodyCover),
                "Natural bank logs count as existing shelter");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "connected_river_steps",
            skyAccess = true,
            tickLimit = 300)
    public void flowingStepsAndLowStoneBridgesKeepTheReachConnected(TestContext context) {
        BlockPos origin = prepare(context);
        ServerWorld world = context.getWorld();
        // Two successively higher water surfaces share wet vertical faces.
        for (int x = 4; x <= 7; x++) water(world, origin.add(x, 3, 8), 1);
        for (int x = 8; x <= 11; x++) water(world, origin.add(x, 4, 8), 2);
        // The first east face is solid, but an alternate wet route reaches
        // the same higher column. A failed approach must not mark it visited.
        set(world, origin.add(8, 3, 8), Blocks.DIRT.getDefaultState());
        water(world, origin.add(7, 4, 9), 2);
        water(world, origin.add(8, 4, 9), 1);
        for (int x = 12; x <= 16; x++) water(world, origin.add(x, 6, 8), 4);
        set(world, origin.add(6, 4, 8), Blocks.STONE.getDefaultState());
        var section = finish(context, new ConnectedRiverScanner(world, origin.add(4, 4, 6), null, 50), 2);
        context.assertTrue(
                has(section, origin.add(16, 6, 8)),
                "One- and two-level connected water steps must not split the river");
        var covered = section.water().stream()
                .filter(c -> c.pos().getX() == origin.getX() + 6)
                .findFirst()
                .orElseThrow();
        context.assertTrue(
                !covered.open(), "A low stone bridge stays connected but its covered water is not classified as open");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "connected_river_restored",
            skyAccess = true,
            tickLimit = 400)
    public void generatedDynamicGoalsCompleteAfterPhysicalRiverImprovements(TestContext context) {
        BlockPos origin = prepare(context);
        ServerWorld world = context.getWorld();
        for (int x = 6; x <= 22; x++) for (int z = 12; z <= 14; z++) water(world, origin.add(x, 3, z), 1);
        BlockPos table = origin.add(6, 4, 10);
        var baseline = finish(context, new ConnectedRiverScanner(world, table, null, 50), 7);
        var plan = SurveyChallenges.createPlan(baseline, 50);
        context.assertTrue(
                plan.goals().size() >= 2 && plan.goals().size() <= 5,
                "A Small reach receives a bounded series based on its actual deficiencies");
        context.assertTrue(
                !SurveyChallenges.assess(plan, baseline).complete(), "A bare shallow river does not start completed");
        Block riffle = Registries.BLOCK.get(Identifier.of("riversandroots", "riffle_gravel"));
        Block brush = Registries.BLOCK.get(Identifier.of("riversandroots", "brushwood_bundle"));
        context.assertTrue(riffle != Blocks.AIR && brush != Blocks.AIR, "Restoration materials are registered");
        for (var goal : plan.goals()) {
            if (goal.kind() == SurveyChallenges.Kind.RIFFLE) {
                baseline.water().stream()
                        .filter(c -> near(c.pos(), goal.anchor(), goal.radius()))
                        .limit(goal.required())
                        .forEach(c -> set(world, c.pos().down(), riffle.getDefaultState()));
            }
            if (goal.kind() == SurveyChallenges.Kind.DEEP_REFUGE) {
                baseline.water().stream()
                        .filter(c -> near(c.pos(), goal.anchor(), goal.radius()))
                        .limit(goal.required())
                        .forEach(c -> water(world, c.pos(), 2));
            }
            if (goal.kind() == SurveyChallenges.Kind.SIDE_POOL) {
                for (int dx = -1; dx <= 1; dx++)
                    for (int dz = -1; dz <= 1; dz++) water(world, goal.anchor().add(dx, 0, dz), 1);
                set(world, goal.anchor().add(0, 1, -2), brush.getDefaultState());
                set(world, goal.anchor().add(1, 1, -2), brush.getDefaultState());
            }
        }
        // Planted margins leave all three channel columns open and spread
        // habitat across the reach instead of piling plants in one corner.
        for (int x = 6; x <= 22; x++)
            set(
                    world,
                    origin.add(x, 4, 11),
                    x % 2 == 0 ? Blocks.DANDELION.getDefaultState() : Blocks.SUGAR_CANE.getDefaultState());
        set(world, origin.add(9, 4, 15), Blocks.OAK_LEAVES.getDefaultState());
        for (int x = 6; x <= 22; x++) {
            BlockPos aquatic = origin.add(x, 3, 13);
            if (world.getFluidState(aquatic.down()).isIn(net.minecraft.registry.tag.FluidTags.WATER))
                aquatic = aquatic.down();
            set(world, aquatic, Blocks.SEAGRASS.getDefaultState());
        }
        for (var goal : plan.goals())
            if (goal.kind() == SurveyChallenges.Kind.CANOPY) {
                baseline.water().stream()
                        .filter(c -> near(c.pos(), goal.anchor(), goal.radius()))
                        .limit(goal.required())
                        .forEach(c -> set(world, c.pos().up(4), Blocks.OAK_LEAVES.getDefaultState()));
            }
        for (var goal : plan.goals())
            if (goal.kind() == SurveyChallenges.Kind.BRUSHWOOD) {
                baseline.banks().stream()
                        .filter(b -> b.plantable() && !b.barrier() && near(b.pos(), goal.anchor(), goal.radius()))
                        .limit(goal.required())
                        .forEach(b -> set(world, b.pos(), brush.getDefaultState()));
            }
        var restored = finish(context, new ConnectedRiverScanner(world, table, plan.seed(), 50), 7);
        var assessment = SurveyChallenges.assess(plan, restored);
        context.assertTrue(
                assessment.complete(),
                "Physical plant/bed/pool/cover improvements complete the same saved dynamic goals: "
                        + assessment.tasks());
        context.assertTrue(assessment.quality() >= 70, "The restored connected reach passes its quality threshold");
        if (plan.goals().stream().anyMatch(g -> g.kind() == SurveyChallenges.Kind.SIDE_POOL))
            context.assertTrue(
                    restored.water().size() > baseline.water().size(),
                    "A selected new connected side pool is included on resurvey");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "connected_beaver_dam",
            skyAccess = true,
            tickLimit = 300)
    public void porousBeaverDamKeepsTheOriginalReachConnectedToItsRaisedPool(TestContext context) {
        BlockPos o = prepare(context);
        var world = context.getWorld();
        Block dam = Registries.BLOCK.get(Identifier.of("riversandroots", "beaver_dam"));
        Block pool = Registries.BLOCK.get(Identifier.of("riversandroots", "beaver_pool_water"));
        context.assertTrue(dam != Blocks.AIR && pool != Blocks.AIR, "Beaver engineering blocks are registered");
        for (int x = 4; x < 12; x++) water(world, o.add(x, 3, 8), 1);
        water(world, o.add(12, 3, 8), 1);
        set(world, o.add(12, 3, 8), dam.getDefaultState().with(Properties.WATERLOGGED, true));
        set(world, o.add(12, 4, 8), dam.getDefaultState().with(Properties.WATERLOGGED, false));
        set(world, o.add(12, 5, 8), dam.getDefaultState().with(Properties.WATERLOGGED, false));
        for (int x = 13; x <= 22; x++) {
            water(world, o.add(x, 5, 8), 3);
            set(world, o.add(x, 5, 8), pool.getDefaultState());
        }
        var downstream = finish(context, new ConnectedRiverScanner(world, o.add(4, 4, 6), o.add(4, 3, 8), 50), 3);
        context.assertTrue(
                has(downstream, o.add(22, 5, 8)),
                "The old river anchor remains connected through a genuinely wet dam into a pool raised by two blocks");
        var managed = downstream.water().stream()
                .filter(c -> c.pos().equals(o.add(22, 5, 8)))
                .findFirst()
                .orElseThrow();
        context.assertTrue(
                managed.open() && managed.depth() == 3,
                "Managed pond water is real open habitat with the raised depth");
        var upstream = finish(context, new ConnectedRiverScanner(world, o.add(22, 6, 6), o.add(22, 5, 8), 50), 3);
        context.assertTrue(
                has(upstream, o.add(4, 3, 8)), "The same physical connection can be surveyed in the reverse direction");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "connected_river_300",
            skyAccess = true,
            tickLimit = 400)
    public void aThreeHundredStepTierReallyTraversesThreeHundredWaterSteps(TestContext context) {
        BlockPos origin = prepare(context);
        var world = context.getWorld();
        for (int row = 0; row < 8; row++) {
            int z = 4 + row * 6;
            for (int x = 4; x <= 43; x++) water(world, origin.add(x, 3, z), 1);
            if (row < 7) {
                int end = row % 2 == 0 ? 43 : 4;
                for (int next = z + 1; next < z + 6; next++) water(world, origin.add(end, 3, next), 1);
            }
        }
        var small = finish(context, new ConnectedRiverScanner(world, origin.add(4, 4, 2), null, 50), 7);
        var huge = finish(context, new ConnectedRiverScanner(world, origin.add(4, 4, 2), null, 300), 7);
        context.assertTrue(small.water().size() == 51, "Small follows fifty water steps");
        context.assertTrue(
                huge.water().size() == 301 && huge.maxPathDistance() == 300,
                "Huge must traverse three hundred steps without a hidden fifty-block clamp: "
                        + huge.water().size());
        context.assertTrue(!huge.capacityLimited(), "A long narrow reach does not hit the cell cap");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "connected_river_wide",
            skyAccess = true,
            tickLimit = 500)
    public void aLargeSurveyIsNotSilentlyTruncatedAtFourThousandCells(TestContext context) {
        BlockPos o = context.getAbsolutePos(BlockPos.ORIGIN);
        var world = context.getWorld();
        for (int x = 0; x < 84; x++)
            for (int z = 0; z < 84; z++) {
                set(world, o.add(x, 2, z), Blocks.DIRT.getDefaultState());
                set(
                        world,
                        o.add(x, 3, z),
                        x >= 2 && x < 82 && z >= 2 && z < 82
                                ? Blocks.WATER.getDefaultState()
                                : Blocks.DIRT.getDefaultState());
                for (int y = 4; y <= 10; y++) set(world, o.add(x, y, z), Blocks.AIR.getDefaultState());
            }
        // This is a capacity fixture. On the outside rim, equally near water left by an
        // earlier test can legitimately win automatic seed selection. Start over our own
        // lake so layout-dependent neighbouring pools cannot change what is being measured.
        var result = finish(context, new ConnectedRiverScanner(world, o.add(42, 4, 42), null, 175), 32);
        context.assertTrue(
                result.seed().equals(o.add(42, 3, 42)),
                "The capacity scan starts in this fixture's own lake: " + result.seed());
        context.assertTrue(
                result.water().size() == 6400,
                "All 6400 connected water columns must be retained, beyond the old 4096 cap: "
                        + result.water().size());
        context.assertTrue(
                result.water().stream().allMatch(c -> {
                    BlockPos p = c.pos().subtract(o);
                    return p.getY() == 3 && p.getX() >= 2 && p.getX() < 82 && p.getZ() >= 2 && p.getZ() < 82;
                }),
                "Every retained column belongs to the complete 80 by 80 fixture lake");
        context.assertTrue(
                !result.capacityLimited(), "The Large tier has enough declared capacity for this real wetland");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "connected_river_retained",
            skyAccess = true,
            tickLimit = 400)
    public void retainedFieldworkCrossesUnloadedKnownWaterButLoadedChangesBreakTheOldConnection(TestContext context) {
        BlockPos origin = prepare(context);
        var world = context.getWorld();
        // The suite can have hundreds of surrounding blocks loaded already.
        // Find its real eastern boundary using read-only chunk probes, then
        // put the first twelve river cells on the loaded side of that edge.
        int chunkX = origin.getX() >> 4, chunkZ = origin.getZ() >> 4, probes = 0;
        while (world.getChunkManager().getWorldChunk(chunkX, chunkZ) != null && probes++ < 2048) chunkX++;
        context.assertTrue(probes < 2048, "The loaded test region must have a finite boundary");
        BlockPos seed = new BlockPos(chunkX * 16 - 12, origin.getY() + 3, chunkZ * 16 + 8);
        context.assertTrue(
                world.getChunkManager().getWorldChunk(seed.getX() >> 4, seed.getZ() >> 4) != null,
                "The fieldwork seed and later obstruction stay loaded");
        java.util.Set<Long> initiallyLoaded = new java.util.HashSet<>();
        var river = world.getRegistryManager()
                .get(net.minecraft.registry.RegistryKeys.BIOME)
                .entryOf(net.minecraft.world.biome.BiomeKeys.RIVER);
        for (int x = (seed.getX() - 3) >> 4; x <= (seed.getX() + 303) >> 4; x++) {
            var chunk = world.getChunkManager().getWorldChunk(x, chunkZ);
            if (chunk != null) {
                initiallyLoaded.add(net.minecraft.util.math.ChunkPos.toLong(x, chunkZ));
                // The frontier can lie outside prepare() and inside a previous
                // ocean fixture. Establish this fixture's freshwater premise
                // using only chunks which are already present.
                chunk.populateBiomes(
                        (xBiome, yBiome, zBiome, sampler) -> river,
                        world.getChunkManager().getNoiseConfig().getMultiNoiseSampler());
            }
        }
        java.util.List<RiverSection.WaterCell> oldWater = new java.util.ArrayList<>();
        java.util.List<RiverSection.BankCell> oldBanks = new java.util.ArrayList<>();
        long earlier = Math.max(0, world.getTime() - 20);
        for (int x = 0; x <= 300; x++) {
            BlockPos p = seed.add(x, 0, 0);
            oldWater.add(new RiverSection.WaterCell(
                    p,
                    x,
                    1,
                    true,
                    0,
                    false,
                    0,
                    false,
                    earlier,
                    dev.riversandroots.ecology.RiverForm.GRAVEL,
                    0,
                    37,
                    256));
            if (initiallyLoaded.contains(net.minecraft.util.math.ChunkPos.toLong(p.getX() >> 4, p.getZ() >> 4))) {
                // FORCE_STATE suppresses neighbour-shape updates which otherwise
                // load the next chunk and turn a fixture into a moving frontier.
                fixed(world, p.down(), Blocks.DIRT.getDefaultState());
                fixed(world, p, Blocks.WATER.getDefaultState());
                // Established seed lookup searches twelve blocks upwards; old
                // roofs or higher pools must not survive above the four-block
                // clearance previously used here. Include its top neighbour.
                for (int y = 1; y <= 13; y++) fixed(world, p.up(y), Blocks.AIR.getDefaultState());
            }
        }
        for (int x = -3; x <= 303; x++)
            for (int z = -3; z <= 3; z++) {
                if (x >= 0 && x <= 300 && z == 0) continue;
                BlockPos p = seed.add(x, 0, z);
                oldBanks.add(new RiverSection.BankCell(p.up(), 0, false, false, true, earlier));
                if (initiallyLoaded.contains(net.minecraft.util.math.ChunkPos.toLong(p.getX() >> 4, p.getZ() >> 4))) {
                    fixed(world, p, Blocks.DIRT.getDefaultState());
                    for (int y = 1; y <= 13; y++) fixed(world, p.up(y), Blocks.AIR.getDefaultState());
                }
            }
        assertRetainedFixtureChunksUnchanged(context, seed, initiallyLoaded);
        int unloaded = 0;
        for (int x = 0; x <= 300; x++) {
            BlockPos p = seed.add(x, 0, 0);
            if (world.getChunkManager().getWorldChunk(p.getX() >> 4, p.getZ() >> 4) == null) unloaded++;
        }
        context.assertTrue(unloaded > 0, "The fieldwork fixture must include genuinely unloaded chunks after setup");
        var old = new RiverSection(seed, oldWater, oldBanks, false, false, earlier);
        var remembered = finish(context, new ConnectedRiverScanner(world, seed.add(0, 1, -2), seed, 300, old), 16);
        boolean complete = remembered.water().size() == 301 && remembered.retainedWaterCells() > 0;
        context.assertTrue(
                complete,
                "Known unloaded water remains connected in the field notebook"
                        + (complete ? "" : retainedFixtureDiagnostics(world, seed, remembered, initiallyLoaded)));
        context.assertTrue(
                remembered.oldestObservedAt() == earlier, "A new scan must not freshen old observations' timestamps");
        context.assertTrue(
                remembered.water().stream()
                        .anyMatch(c -> c.generatedBaselineQuality() == 37
                                && c.generatedWaterColumns() == 256
                                && c.form() == dev.riversandroots.ecology.RiverForm.GRAVEL),
                "Unloaded fieldwork must retain generation evidence rather than become an unrecorded legacy patch");
        fixed(world, seed.add(5, 0, 0), Blocks.DIRT.getDefaultState());
        var changed = finish(context, new ConnectedRiverScanner(world, seed.add(0, 1, -2), seed, 300, remembered), 16);
        context.assertTrue(
                changed.water().size() == 5,
                "A freshly observed barrier drops disconnected old observations rather than blindly merging them: "
                        + changed.water().size());
        assertRetainedFixtureChunksUnchanged(context, seed, initiallyLoaded);
        context.complete();
    }

    private static void assertRetainedFixtureChunksUnchanged(
            TestContext context, BlockPos seed, java.util.Set<Long> initiallyLoaded) {
        int z = seed.getZ() >> 4;
        for (int x = (seed.getX() - 3) >> 4; x <= (seed.getX() + 303) >> 4; x++) {
            boolean wasLoaded = initiallyLoaded.contains(net.minecraft.util.math.ChunkPos.toLong(x, z));
            boolean isLoaded = context.getWorld().getChunkManager().getWorldChunk(x, z) != null;
            context.assertTrue(
                    wasLoaded == isLoaded,
                    "Fixture setup and connected scans must not move the loaded frontier: chunk=" + x + "," + z
                            + ", wasLoaded=" + wasLoaded + ", isLoaded=" + isLoaded);
        }
    }

    private static String retainedFixtureDiagnostics(
            ServerWorld world, BlockPos seed, RiverSection observed, java.util.Set<Long> initiallyLoaded) {
        StringBuilder detail = new StringBuilder(": water=")
                .append(observed.water().size())
                .append(", retained=")
                .append(observed.retainedWaterCells())
                .append(", fixtureSeed=")
                .append(seed)
                .append(", selectedSeed=")
                .append(observed.seed())
                .append(", missingColumns=")
                .append(observed.missingColumns());
        for (int x = 0; x <= 300; x++) {
            BlockPos p = seed.add(x, 0, 0);
            if (has(observed, p)) continue;
            var chunk = world.getChunkManager().getWorldChunk(p.getX() >> 4, p.getZ() >> 4);
            detail.append(", firstMissing=")
                    .append(p)
                    .append(", wasLoaded=")
                    .append(initiallyLoaded.contains(
                            net.minecraft.util.math.ChunkPos.toLong(p.getX() >> 4, p.getZ() >> 4)))
                    .append(", isLoaded=")
                    .append(chunk != null);
            if (chunk != null) {
                detail.append(", biome=")
                        .append(chunk.getBiomeForNoiseGen(p.getX() >> 2, p.getY() >> 2, p.getZ() >> 2)
                                .getKey()
                                .map(k -> k.getValue().toString())
                                .orElse("unregistered"))
                        .append(", column=");
                for (int y = 0; y <= 13; y++)
                    detail.append(y)
                            .append('=')
                            .append(Registries.BLOCK.getId(
                                    chunk.getBlockState(p.up(y)).getBlock()))
                            .append(';');
            }
            break;
        }
        return detail.toString();
    }

    private static RiverSection finish(TestContext context, ConnectedRiverScanner scanner, int budget) {
        int iterations = 0;
        while (!scanner.isDone() && iterations++ < 20000) {
            int used = scanner.step(budget);
            context.assertTrue(used >= 0 && used <= budget, "A scan step must obey its column budget");
        }
        context.assertTrue(scanner.isDone(), "The bounded connected survey must finish");
        return scanner.result();
    }

    private static BlockPos prepare(TestContext context) {
        BlockPos origin = context.getAbsolutePos(BlockPos.ORIGIN);
        ServerWorld world = context.getWorld();
        int roof = (int) Math.ceil(context.getTestBox().maxY) - origin.getY();
        for (int x = 0; x < 48; x++)
            for (int z = 0; z < 48; z++) {
                for (int y = 0; y <= 3; y++) set(world, origin.add(x, y, z), Blocks.DIRT.getDefaultState());
                for (int y = 4; y <= Math.max(8, roof); y++)
                    set(world, origin.add(x, y, z), Blocks.AIR.getDefaultState());
            }
        return origin;
    }

    private static void water(ServerWorld world, BlockPos p, int depth) {
        set(world, p.down(depth), Blocks.DIRT.getDefaultState());
        for (int d = 0; d < depth; d++) set(world, p.down(d), Blocks.WATER.getDefaultState());
    }

    private static void set(ServerWorld world, BlockPos p, BlockState state) {
        world.setBlockState(p, state, Block.NOTIFY_LISTENERS);
    }

    private static void fixed(ServerWorld world, BlockPos p, BlockState state) {
        world.setBlockState(p, state, Block.FORCE_STATE);
    }

    private static boolean has(RiverSection section, BlockPos pos) {
        return section.water().stream().anyMatch(c -> c.pos().equals(pos));
    }

    private static boolean near(BlockPos a, BlockPos b, int radius) {
        return Math.abs(a.getX() - b.getX()) <= radius && Math.abs(a.getZ() - b.getZ()) <= radius;
    }
}
