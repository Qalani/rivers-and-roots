package dev.riversandroots.worldgen;

import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.ecology.RiverForm;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.WrapperProtoChunk;
import net.minecraft.world.gen.chunk.NoiseChunkGenerator;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;
import net.minecraft.world.gen.feature.Feature;
import net.minecraft.world.gen.feature.util.FeatureContext;

/** New-generation-only riverbed excavation, deposition and connected bank widening. */
public final class RiverTerrainFeature extends Feature<DefaultFeatureConfig> {
    public RiverTerrainFeature() {
        super(DefaultFeatureConfig.CODEC);
    }

    @Override
    public boolean generate(FeatureContext<DefaultFeatureConfig> context) {
        var world = context.getWorld();
        var server = world.toServerWorld();
        if (!(world instanceof ChunkRegion)
                || server.getRegistryKey() != World.OVERWORLD
                || !(context.getGenerator() instanceof NoiseChunkGenerator)) return false;
        ChunkPos position = new ChunkPos(context.getOrigin());
        var chunk = world.getChunk(position.x, position.z);
        if (!(chunk instanceof ProtoChunk) || chunk instanceof WrapperProtoChunk || chunk.hasBelowZeroRetrogen())
            return false;
        // Structure references exist before features. Conservatively preserve their entire chunk footprint.
        if (chunk.hasStructureReferences()) return false;
        int waterY = world.getSeaLevel() - 1;
        var generator = context.getGenerator();
        var noise = RiverEcology.generationNoise(server, generator, world.getSeed());
        Map<Long, RiverTerrainPlanner.OriginalColumn> originals = new HashMap<>();
        Map<Long, RiverForm> forms = new HashMap<>();
        RiverTerrainPlanner.OriginalTerrain source =
                (x, z) -> originals.computeIfAbsent(((long) x << 32) ^ (z & 0xffffffffL), ignored -> {
                    var biome = generator
                            .getBiomeSource()
                            .getBiome(x >> 2, waterY >> 2, z >> 2, noise.getMultiNoiseSampler());
                    boolean river = biome.isIn(BiomeTags.IS_RIVER)
                            || biome.matchesKey(BiomeKeys.SWAMP)
                            || biome.matchesKey(BiomeKeys.MANGROVE_SWAMP);
                    return new RiverTerrainPlanner.OriginalColumn(
                            () -> generator.getHeight(x, z, Heightmap.Type.OCEAN_FLOOR_WG, world, noise), river, () -> {
                                BlockPos p = new BlockPos(x, waterY, z);
                                return forms.computeIfAbsent(
                                        RiverEcology.formKey(p),
                                        ignoredForm -> RiverEcology.form(world.getSeed(), p, generator, noise));
                            });
                });
        int changed = 0;
        for (int x = position.getStartX(); x < position.getStartX() + 16; x++)
            for (int z = position.getStartZ(); z < position.getStartZ() + 16; z++) {
                var plan = RiverTerrainPlanner.plan(world.getSeed(), x, z, waterY, source);
                if (plan == null) continue;
                int floor = source.at(x, z).floor(), bedY = waterY - plan.depth();
                int top = Math.min(waterY + 4, chunk.sampleHeightmap(Heightmap.Type.WORLD_SURFACE_WG, x & 15, z & 15));
                boolean safe = true;
                for (int y = Math.min(floor - 1, bedY); y <= top; y++)
                    if (!natural(chunk.getBlockState(new BlockPos(x, y, z)))) {
                        safe = false;
                        break;
                    }
                if (!safe) continue;
                BlockState bed =
                        switch (plan.bed()) {
                            case GRAVEL -> Blocks.GRAVEL.getDefaultState();
                            case SAND -> Blocks.SAND.getDefaultState();
                            case MUD -> Blocks.MUD.getDefaultState();
                            case EARTH -> Blocks.DIRT.getDefaultState();
                        };
                // Fill deposits down to the old natural bed: no floating bars or thin water roofs.
                for (int y = Math.min(floor - 1, bedY); y <= bedY; y++)
                    world.setBlockState(new BlockPos(x, y, z), bed, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                for (int y = bedY + 1; y <= Math.max(top, waterY); y++)
                    world.setBlockState(
                            new BlockPos(x, y, z),
                            y <= waterY ? Blocks.WATER.getDefaultState() : Blocks.AIR.getDefaultState(),
                            Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                changed++;
            }
        return changed > 0;
    }

    private static boolean natural(BlockState state) {
        return state.isAir()
                || state.getFluidState().isIn(FluidTags.WATER)
                || state.isIn(BlockTags.DIRT)
                || state.isIn(BlockTags.BASE_STONE_OVERWORLD)
                || state.isOf(Blocks.GRAVEL)
                || state.isOf(Blocks.SAND)
                || state.isOf(Blocks.RED_SAND)
                || state.isOf(Blocks.CLAY)
                || state.isOf(Blocks.MUD)
                || state.isOf(Blocks.ICE)
                || state.isOf(Blocks.SNOW)
                || state.isReplaceable();
    }
}
