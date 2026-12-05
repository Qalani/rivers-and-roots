package dev.riversandroots.test;

import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.restoration.woodland.WoodlandEcology;
import dev.riversandroots.restoration.woodland.WoodlandScanner;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.collection.BoundedRegionArray;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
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
import org.jetbrains.annotations.Nullable;

/**
 * Vanilla normal-noise terrain with every registered feature, generated chunk by chunk on demand, apart from the
 * test world. A chunk is handed out only once all its neighbours have run their features, as at the SPAWN stage, and
 * the woodland baseline is captured then. Carvers and structures are skipped, as in the river generation tests.
 */
final class GeneratedTerrain implements WoodlandScanner.Terrain {
    private static final int NOISE = 1, SURFACE = 2, FEATURES = 3, FINISHED = 4;
    private static final EnumSet<Heightmap.Type> AFTER_SURFACE = EnumSet.of(
            Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, Heightmap.Type.WORLD_SURFACE_WG, Heightmap.Type.OCEAN_FLOOR_WG);
    private static final EnumSet<Heightmap.Type> AFTER_FEATURES = EnumSet.of(
            Heightmap.Type.MOTION_BLOCKING,
            Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
            Heightmap.Type.OCEAN_FLOOR,
            Heightmap.Type.WORLD_SURFACE);

    final ServerWorld world;
    final NoiseChunkGenerator generator;
    final NoiseConfig noise;
    final long seed;
    private final ChunkPos center;
    private final int radius;
    private final Map<Long, ProtoChunk> chunks = new HashMap<>();
    private final Map<Long, Integer> stages = new HashMap<>();
    private int finished;

    /** Terrain for {@code seed}; only chunks within {@code radius} of {@code center} are ever finished. */
    GeneratedTerrain(ServerWorld world, long seed, ChunkPos center, int radius) {
        this.world = world;
        this.generator = overworld(world);
        this.noise = RiverEcology.generationNoise(world, generator, seed);
        this.seed = seed;
        this.center = center;
        this.radius = radius;
    }

    static NoiseChunkGenerator overworld(ServerWorld world) {
        return (NoiseChunkGenerator) WorldPresets.getDefaultOverworldOptions(world.getRegistryManager())
                .chunkGenerator();
    }

    /** How many chunks have been finished so far. */
    int finished() {
        return finished;
    }

    /** A finished chunk, or a chunk whose own features have run near the edge, or nothing beyond the bound. */
    @Override
    public @Nullable Chunk chunk(int chunkX, int chunkZ) {
        int distance = Math.max(Math.abs(chunkX - center.x), Math.abs(chunkZ - center.z));
        if (distance <= radius) {
            advance(chunkX, chunkZ, FINISHED);
            return raw(chunkX, chunkZ);
        }
        return stage(chunkX, chunkZ) >= FEATURES ? raw(chunkX, chunkZ) : null;
    }

    @Override
    public int bottomY() {
        return world.getBottomY();
    }

    @Override
    public long time() {
        return world.getTime();
    }

    /** Writes a block straight into a finished chunk, as a player would before a survey. */
    void set(BlockPos pos, net.minecraft.block.BlockState state) {
        var chunk = chunk(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) throw new IllegalStateException("Outside the generated terrain: " + pos);
        chunk.setBlockState(pos, state, false);
    }

    /** Recomputes the heightmaps of every finished chunk after blocks were written into them. */
    void settle() {
        for (var entry : stages.entrySet())
            if (entry.getValue() == FINISHED) Heightmap.populateHeightmaps(chunks.get(entry.getKey()), AFTER_FEATURES);
    }

    private int stage(int x, int z) {
        return stages.getOrDefault(ChunkPos.toLong(x, z), 0);
    }

    private ProtoChunk raw(int x, int z) {
        return chunks.computeIfAbsent(ChunkPos.toLong(x, z), ignored -> {
            var chunk = new ProtoChunk(
                    new ChunkPos(x, z),
                    UpgradeData.NO_UPGRADE_DATA,
                    world,
                    world.getRegistryManager().get(RegistryKeys.BIOME),
                    null);
            chunk.setStatus(ChunkStatus.CARVERS);
            return chunk;
        });
    }

    private ChunkRegion region(int x, int z) {
        BoundedRegionArray<AbstractChunkHolder> holders =
                BoundedRegionArray.create(x, z, 1, (hx, hz) -> holder(raw(hx, hz)));
        return new ChunkRegion(world, holders, ChunkGenerationSteps.GENERATION.get(ChunkStatus.FEATURES), raw(x, z)) {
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

    private static AbstractChunkHolder holder(ProtoChunk chunk) {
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
    }

    private void advance(int x, int z, int wanted) {
        for (int next = stage(x, z) + 1; next <= wanted; next = stage(x, z) + 1) {
            // Surfaces read neighbouring biomes, features write into neighbours, and a finished chunk waits for both.
            if (next >= SURFACE)
                for (int dx = -1; dx <= 1; dx++)
                    for (int dz = -1; dz <= 1; dz++) if (dx != 0 || dz != 0) advance(x + dx, z + dz, next - 1);
            var chunk = raw(x, z);
            var region = region(x, z);
            var structures = world.getStructureAccessor().forRegion(region);
            switch (next) {
                case NOISE -> {
                    generator
                            .populateBiomes(noise, Blender.getNoBlending(), structures, chunk)
                            .join();
                    generator
                            .populateNoise(Blender.getNoBlending(), noise, structures, chunk)
                            .join();
                }
                case SURFACE -> {
                    generator.buildSurface(region, structures, noise, chunk);
                    Heightmap.populateHeightmaps(chunk, AFTER_SURFACE);
                }
                case FEATURES -> {
                    chunk.setStatus(ChunkStatus.FEATURES);
                    Heightmap.populateHeightmaps(chunk, AFTER_FEATURES);
                    generator.generateFeatures(region, chunk, structures);
                }
                case FINISHED -> {
                    Heightmap.populateHeightmaps(chunk, AFTER_FEATURES);
                    WoodlandEcology.captureGeneratedBaseline(world, chunk);
                    finished++;
                }
                default -> throw new IllegalStateException("Unknown stage " + next);
            }
            stages.put(ChunkPos.toLong(x, z), next);
        }
    }
}
