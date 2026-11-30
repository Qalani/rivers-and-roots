package dev.riversandroots.worldgen;

import dev.riversandroots.vole.WaterVoleBurrowBlock;
import dev.riversandroots.vole.WaterVoleContent;
import dev.riversandroots.vole.WaterVoleHabitat;
import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.collection.BoundedRegionArray;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.AbstractChunkHolder;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkGenerationSteps;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.feature.PlacedFeature;

/** Actual registered generation features on isolated protochunks, including a generation worker. */
public final class WaterVoleBurrowGenerationGameTests implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "vole_burrow_worldgen_worker", tickLimit = 100)
    public void newCoveredRiverBanksGainOneUsableBurrowWithoutWritingOrLoadingTheirNeighbours(TestContext test) {
        var world = test.getWorld();
        for (var biome : java.util.List.of(BiomeKeys.RIVER, BiomeKeys.SWAMP, BiomeKeys.MANGROVE_SWAMP)) {
            var entry = world.getRegistryManager().get(RegistryKeys.BIOME).entryOf(biome);
            test.assertTrue(
                    entry.value().getGenerationSettings().getFeatures().stream()
                            .flatMap(list -> list.stream())
                            .anyMatch(feature -> feature.matchesKey(ModWorldGeneration.WATER_VOLE_BURROW)),
                    "Covered river and wetland biomes actually schedule the registered burrow feature");
        }
        Fixture fixture = new Fixture(world, Blocks.SHORT_GRASS.getDefaultState());
        test.assertTrue(
                world.getChunkManager().getWorldChunk(fixture.center.x, fixture.center.z) == null,
                "The fixture has no live world chunk to hide an accidental server-world terrain query");
        long neighbours = fixture.neighbourFingerprint();
        boolean placed;
        try {
            placed = CompletableFuture.supplyAsync(() -> feature(world)
                            .generate(
                                    fixture.region,
                                    world.getChunkManager().getChunkGenerator(),
                                    Random.create(eligibleSeed()),
                                    fixture.center.getStartPos()))
                    .get(10, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw new AssertionError(
                    "The actual burrow feature must complete on a generation worker using only its supplied region",
                    failure);
        }
        test.assertTrue(
                placed && fixture.burrowCount() == 1,
                "A suitable new bank receives at most one sparse physical shelter");
        test.assertTrue(
                neighbours == fixture.neighbourFingerprint(),
                "No burrow or supporting soil is written across the owning chunk boundary");
        test.assertTrue(
                world.getChunkManager().getWorldChunk(fixture.center.x, fixture.center.z) == null,
                "Background decoration never synchronously loads that protochunk into the live world");
        BlockPos pos = fixture.burrowPosition();
        BlockState state = fixture.region.getBlockState(pos);
        test.assertTrue(
                (pos.getX() & 15) >= 4 && (pos.getX() & 15) <= 11 && (pos.getZ() & 15) >= 4 && (pos.getZ() & 15) <= 11,
                "The placed shelter retains the four-block generation safety margin");
        test.assertTrue(
                !state.get(WaterVoleBurrowBlock.WATERLOGGED)
                        && WaterVoleHabitat.isDryBank(fixture.region, WaterVoleBurrowBlock.entrance(state, pos))
                        && WaterVoleHabitat.connectedCover(fixture.region, pos, 4) >= 4,
                "A generated burrow has a dry accessible doorway and stays connected to covered freshwater bank habitat");
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "vole_burrow_worldgen_safety", tickLimit = 100)
    public void liveWorldsAndStructureReferencedChunksAreNeverExcavated(TestContext test) {
        var world = test.getWorld();
        BlockPos live = test.getAbsolutePos(new BlockPos(1, 1, 1));
        BlockState before = world.getBlockState(live);
        test.assertFalse(
                feature(world)
                        .generate(
                                world,
                                world.getChunkManager().getChunkGenerator(),
                                Random.create(eligibleSeed()),
                                live),
                "A command or live-world feature call cannot add a shelter to an existing player's bank");
        test.assertTrue(world.getBlockState(live).equals(before), "Live world blocks remain unchanged");
        Fixture fixture = new Fixture(world, Blocks.SHORT_GRASS.getDefaultState());
        long fingerprint = fixture.fingerprint(fixture.centerChunk());
        var mineshaft = world.getRegistryManager().get(RegistryKeys.STRUCTURE).get(Identifier.ofVanilla("mineshaft"));
        fixture.centerChunk().addStructureReference(mineshaft, fixture.center.toLong());
        test.assertFalse(
                feature(world)
                        .generate(
                                fixture.region,
                                world.getChunkManager().getChunkGenerator(),
                                Random.create(eligibleSeed()),
                                fixture.center.getStartPos()),
                "Existing structure references veto the new bank decoration");
        test.assertTrue(
                fingerprint == fixture.fingerprint(fixture.centerChunk()),
                "Protected chunk terrain and vegetation remain exact");
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "vole_burrow_worldgen_plants", tickLimit = 100)
    public void flowersAndDoublePlantsArePreservedAndRareChanceSkipsOtherwiseGoodBanks(TestContext test) {
        var world = test.getWorld();
        for (BlockState plant :
                new BlockState[] {Blocks.POPPY.getDefaultState(), Blocks.TALL_GRASS.getDefaultState()}) {
            Fixture fixture = new Fixture(world, plant);
            long before = fixture.fingerprint(fixture.centerChunk());
            test.assertFalse(
                    feature(world)
                            .generate(
                                    fixture.region,
                                    world.getChunkManager().getChunkGenerator(),
                                    Random.create(eligibleSeed()),
                                    fixture.center.getStartPos()),
                    "Only air, short grass and fern are replaceable by a newly generated burrow");
            test.assertTrue(
                    before == fixture.fingerprint(fixture.centerChunk()),
                    "Flowers and both parts of tall plants survive decoration");
        }
        Fixture fixture = new Fixture(world, Blocks.SHORT_GRASS.getDefaultState());
        long seed = 0;
        while (Random.create(seed).nextInt(5) == 0) seed++;
        test.assertFalse(
                feature(world)
                        .generate(
                                fixture.region,
                                world.getChunkManager().getChunkGenerator(),
                                Random.create(seed),
                                fixture.center.getStartPos()),
                "Even a good bank is skipped on the four ordinary rolls, keeping natural shelters sparse");
        test.assertTrue(fixture.burrowCount() == 0, "The rarity gate never creates an invisible or remote shelter");
        test.complete();
    }

    private static long eligibleSeed() {
        long seed = 0;
        while (Random.create(seed).nextInt(5) != 0) seed++;
        return seed;
    }

    private static PlacedFeature feature(ServerWorld world) {
        return world.getRegistryManager()
                .get(RegistryKeys.PLACED_FEATURE)
                .entryOf(ModWorldGeneration.WATER_VOLE_BURROW)
                .value();
    }

    private static final class Fixture {
        final ServerWorld world;
        final ChunkPos center = new ChunkPos(40000, 41000);
        final BoundedRegionArray<AbstractChunkHolder> holders;
        final ChunkRegion region;

        Fixture(ServerWorld world, BlockState plant) {
            this.world = world;
            holders = BoundedRegionArray.create(center.x, center.z, 9, (x, z) -> {
                var c = new ProtoChunk(
                        new ChunkPos(x, z),
                        UpgradeData.NO_UPGRADE_DATA,
                        world,
                        world.getRegistryManager().get(RegistryKeys.BIOME),
                        null);
                c.setStatus(ChunkStatus.CARVERS);
                return new AbstractChunkHolder(c.getPos()) {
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
                        return c;
                    }

                    @Override
                    public ChunkStatus getActualStatus() {
                        return c.getStatus();
                    }
                };
            });
            region = new ChunkRegion(
                    world, holders, ChunkGenerationSteps.GENERATION.get(ChunkStatus.FEATURES), centerChunk());
            for (int cx = center.x - 1; cx <= center.x + 1; cx++)
                for (int cz = center.z - 1; cz <= center.z + 1; cz++) {
                    ProtoChunk c = chunk(cx, cz);
                    for (int x = c.getPos().getStartX(); x < c.getPos().getEndX() + 1; x++)
                        for (int z = c.getPos().getStartZ(); z < c.getPos().getEndZ() + 1; z++) {
                            boolean water = x >= center.getStartX() + 9;
                            c.setBlockState(new BlockPos(x, 60, z), Blocks.DIRT.getDefaultState(), false);
                            c.setBlockState(
                                    new BlockPos(x, 61, z),
                                    water ? Blocks.WATER.getDefaultState() : Blocks.GRASS_BLOCK.getDefaultState(),
                                    false);
                            if (!water) {
                                c.setBlockState(new BlockPos(x, 62, z), plant, false);
                                if (plant.isOf(Blocks.TALL_GRASS))
                                    c.setBlockState(
                                            new BlockPos(x, 63, z),
                                            plant.with(
                                                    net.minecraft.block.TallPlantBlock.HALF,
                                                    net.minecraft.block.enums.DoubleBlockHalf.UPPER),
                                            false);
                            }
                        }
                    Heightmap.populateHeightmaps(
                            c,
                            EnumSet.of(
                                    Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                                    Heightmap.Type.WORLD_SURFACE_WG,
                                    Heightmap.Type.OCEAN_FLOOR_WG));
                }
        }

        ProtoChunk chunk(int x, int z) {
            return (ProtoChunk) holders.get(x, z).getUncheckedOrNull(ChunkStatus.CARVERS);
        }

        ProtoChunk centerChunk() {
            return chunk(center.x, center.z);
        }

        int burrowCount() {
            int count = 0;
            for (BlockPos p : BlockPos.iterate(
                    center.getStartX(), 61, center.getStartZ(), center.getEndX(), 64, center.getEndZ()))
                if (centerChunk().getBlockState(p).isOf(WaterVoleContent.BURROW)) count++;
            return count;
        }

        BlockPos burrowPosition() {
            for (BlockPos p : BlockPos.iterate(
                    center.getStartX(), 61, center.getStartZ(), center.getEndX(), 64, center.getEndZ()))
                if (centerChunk().getBlockState(p).isOf(WaterVoleContent.BURROW)) return p.toImmutable();
            throw new AssertionError("No burrow");
        }

        long fingerprint(Chunk c) {
            long hash = 0xcbf29ce484222325L;
            for (BlockPos p : BlockPos.iterate(
                    c.getPos().getStartX(),
                    60,
                    c.getPos().getStartZ(),
                    c.getPos().getEndX(),
                    64,
                    c.getPos().getEndZ())) {
                hash ^= Block.getRawIdFromState(c.getBlockState(p));
                hash *= 0x100000001b3L;
            }
            return hash;
        }

        long neighbourFingerprint() {
            long hash = 0;
            for (int x = center.x - 1; x <= center.x + 1; x++)
                for (int z = center.z - 1; z <= center.z + 1; z++)
                    if (x != center.x || z != center.z) hash = Long.rotateLeft(hash, 7) ^ fingerprint(chunk(x, z));
            return hash;
        }
    }
}
