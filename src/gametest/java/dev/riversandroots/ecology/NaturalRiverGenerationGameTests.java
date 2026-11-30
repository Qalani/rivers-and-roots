package dev.riversandroots.ecology;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.worldgen.ModWorldGeneration;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.collection.BoundedRegionArray;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.*;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.noise.NoiseConfig;

/** Runs the real registered features against vanilla normal noise terrain, isolated from flat game fixtures. */
public final class NaturalRiverGenerationGameTests implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "normal_river_generation", tickLimit = 1000)
    public void realNormalNoiseRiversReceivePhysicalTerrainAndDifferentMeasuredStartingQuality(TestContext context) {
        ServerWorld world = context.getWorld();
        NoiseChunkGenerator generator =
                (NoiseChunkGenerator) WorldPresets.getDefaultOverworldOptions(world.getRegistryManager())
                        .chunkGenerator();
        var riverBiome =
                world.getRegistryManager().get(RegistryKeys.BIOME).entryOf(net.minecraft.world.biome.BiomeKeys.RIVER);
        context.assertTrue(
                riverBiome.value().getGenerationSettings().getFeatures().stream()
                        .flatMap(e -> e.stream())
                        .anyMatch(e -> e.matchesKey(ModWorldGeneration.RIVER_TERRAIN)),
                "Vanilla river biomes must actually schedule the new terrain feature");
        context.assertTrue(
                riverBiome.value().getGenerationSettings().getFeatures().stream()
                        .flatMap(e -> e.stream())
                        .anyMatch(e -> e.matchesKey(ModWorldGeneration.RIVER_HABITAT)),
                "Vanilla river biomes must actually schedule their habitat feature");
        List<Integer> high = new ArrayList<>(), low = new ArrayList<>();
        int changedTotal = 0, plantedTotal = 0;
        for (long seed : new long[] {0L, 6142L}) {
            NoiseConfig noise = RiverEcology.generationNoise(world, generator, seed);
            for (var wanted :
                    new RiverLandscape.Condition[] {RiverLandscape.Condition.EXCELLENT, RiverLandscape.Condition.SEVERE
                    }) {
                ChunkPos center = findRiver(world, generator, noise, seed, wanted);
                context.assertTrue(
                        center != null, "A bounded normal-noise search finds a " + wanted + " river for seed " + seed);
                Fixture fixture = new Fixture(world, generator, noise, seed, center);
                fixture.populate();
                var chunk = fixture.chunk(center.x, center.z);
                var region = fixture.region(center.x, center.z);
                Set<Long> originalWater = new HashSet<>();
                for (int x = center.getStartX(); x < center.getStartX() + 16; x++)
                    for (int z = center.getStartZ(); z < center.getStartZ() + 16; z++) {
                        var p = new BlockPos(x, 62, z);
                        if (chunk.getBlockState(p).getFluidState().isIn(net.minecraft.registry.tag.FluidTags.WATER))
                            originalWater.add(p.asLong());
                    }
                long neighborsBefore = fixture.neighborFingerprint();
                long terrainBefore = fingerprint(chunk);
                var registry = world.getRegistryManager().get(RegistryKeys.PLACED_FEATURE);
                boolean terrain = registry.entryOf(ModWorldGeneration.RIVER_TERRAIN)
                        .value()
                        .generate(region, generator, Random.create(seed), center.getStartPos());
                context.assertTrue(terrain, "A real river column must be reshaped by the registered terrain feature");
                context.assertTrue(
                        terrainBefore != fingerprint(chunk), "Feature must modify actual original-noise blocks");
                context.assertTrue(
                        neighborsBefore == fixture.neighborFingerprint(), "Terrain writes stay in the owning chunk");
                changedTotal++;
                boolean habitat = registry.entryOf(ModWorldGeneration.RIVER_HABITAT)
                        .value()
                        .generate(region, generator, Random.create(seed), center.getStartPos());
                if (habitat) plantedTotal++;
                context.assertTrue(
                        neighborsBefore == fixture.neighborFingerprint(),
                        "Habitat decoration never writes across its chunk owner");
                Heightmap.populateHeightmaps(chunk, EnumSet.of(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES));
                var section = RiverEcology.sampleGeneratedChunk(world, chunk, generator, seed, noise);
                int quality = RiverEcology.quality(section);
                context.assertTrue(
                        section.water().size() >= 4, "Shaping retains measurable connected freshwater habitat");
                for (var c : section.water())
                    if (!originalWater.contains(c.pos().asLong()))
                        context.assertTrue(
                                !chunk.getBlockState(c.pos().down(c.depth()))
                                                .getFluidState()
                                                .isIn(net.minecraft.registry.tag.FluidTags.WATER)
                                        && !chunk.getBlockState(c.pos().down(c.depth()))
                                                .isAir(),
                                "Newly widened water has an actual containing bed");
                if (wanted == RiverLandscape.Condition.EXCELLENT) high.add(quality);
                else low.add(quality);
                RiversAndRoots.LOGGER.info(
                        "RIVER_WORLDGEN_PROBE seed={} x={} z={} condition={} water={} quality={} form={} plants={}",
                        seed,
                        center.x,
                        center.z,
                        wanted,
                        section.water().size(),
                        quality,
                        RiverEcology.dominantForm(section),
                        section.water().stream().filter(c -> c.plantMask() != 0).count());
                long preserved = fingerprint(chunk);
                var mineshaft = world.getRegistryManager()
                        .get(RegistryKeys.STRUCTURE)
                        .get(net.minecraft.util.Identifier.ofVanilla("mineshaft"));
                chunk.addStructureReference(mineshaft, center.toLong());
                context.assertTrue(
                        !registry.entryOf(ModWorldGeneration.RIVER_TERRAIN)
                                        .value()
                                        .generate(region, generator, Random.create(seed), center.getStartPos())
                                && preserved == fingerprint(chunk),
                        "Chunks referenced by a structure must be preserved by terrain reshaping");
            }
        }
        context.assertTrue(
                changedTotal == 4 && plantedTotal > 0, "Both seeds exercise actual terrain and plant generation");
        double highMean = high.stream().mapToInt(Integer::intValue).average().orElseThrow(),
                lowMean = low.stream().mapToInt(Integer::intValue).average().orElseThrow();
        context.assertTrue(
                highMean >= 70 && lowMean <= 45 && highMean - lowMean >= 25,
                "Physical initial conditions must produce distinctly different measured restoration quality: excellent="
                        + high + ", depleted=" + low);
        context.complete();
    }

    private static ChunkPos findRiver(
            ServerWorld world,
            NoiseChunkGenerator generator,
            NoiseConfig noise,
            long seed,
            RiverLandscape.Condition condition) {
        for (int z = -1536; z <= 1536; z += 32)
            for (int x = -1536; x <= 1536; x += 32) {
                int px = x + 8, pz = z + 8;
                if (RiverLandscape.condition(seed, px, pz) != condition) continue;
                double planting = RiverLandscape.planting(seed, px, pz);
                if (condition == RiverLandscape.Condition.EXCELLENT && planting < .82
                        || condition == RiverLandscape.Condition.SEVERE && planting > .005) continue;
                var biome =
                        generator.getBiomeSource().getBiome(px >> 2, 62 >> 2, pz >> 2, noise.getMultiNoiseSampler());
                if (!biome.isIn(BiomeTags.IS_RIVER)) continue;
                int floor = generator.getHeight(px, pz, Heightmap.Type.OCEAN_FLOOR_WG, world, noise);
                if (floor >= 54 && floor <= 61) return new ChunkPos(px >> 4, pz >> 4);
            }
        return null;
    }

    private static long fingerprint(Chunk chunk) {
        long hash = 0xcbf29ce484222325L;
        BlockPos.Mutable p = new BlockPos.Mutable();
        for (int x = chunk.getPos().getStartX(); x < chunk.getPos().getStartX() + 16; x++)
            for (int z = chunk.getPos().getStartZ(); z < chunk.getPos().getStartZ() + 16; z++)
                for (int y = 49; y <= 75; y++) {
                    hash ^= net.minecraft.block.Block.getRawIdFromState(chunk.getBlockState(p.set(x, y, z)));
                    hash *= 0x100000001b3L;
                }
        return hash;
    }

    private static final class Fixture {
        final ServerWorld world;
        final NoiseChunkGenerator generator;
        final NoiseConfig noise;
        final long seed;
        final ChunkPos center;
        final BoundedRegionArray<AbstractChunkHolder> holders;

        Fixture(ServerWorld world, NoiseChunkGenerator generator, NoiseConfig noise, long seed, ChunkPos center) {
            this.world = world;
            this.generator = generator;
            this.noise = noise;
            this.seed = seed;
            this.center = center;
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
            for (int x = center.x - 1; x <= center.x + 1; x++)
                for (int z = center.z - 1; z <= center.z + 1; z++) {
                    var c = chunk(x, z);
                    var region = region(x, z);
                    var structures = world.getStructureAccessor().forRegion(region);
                    generator
                            .populateBiomes(noise, Blender.getNoBlending(), structures, c)
                            .join();
                    generator
                            .populateNoise(Blender.getNoBlending(), noise, structures, c)
                            .join();
                }
            for (int x = center.x - 1; x <= center.x + 1; x++)
                for (int z = center.z - 1; z <= center.z + 1; z++) {
                    var region = region(x, z);
                    generator.buildSurface(region, world.getStructureAccessor().forRegion(region), noise, chunk(x, z));
                    Heightmap.populateHeightmaps(
                            chunk(x, z),
                            EnumSet.of(
                                    Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                                    Heightmap.Type.WORLD_SURFACE_WG,
                                    Heightmap.Type.OCEAN_FLOOR_WG));
                }
        }

        long neighborFingerprint() {
            long hash = 0;
            for (int x = center.x - 1; x <= center.x + 1; x++)
                for (int z = center.z - 1; z <= center.z + 1; z++)
                    if (x != center.x || z != center.z) hash = Long.rotateLeft(hash, 7) ^ fingerprint(chunk(x, z));
            return hash;
        }
    }
}
