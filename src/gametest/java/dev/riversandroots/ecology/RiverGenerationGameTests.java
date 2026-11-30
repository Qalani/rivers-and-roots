package dev.riversandroots.ecology;

import dev.riversandroots.worldgen.RiverTerrainFeature;
import java.util.EnumSet;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtOps;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.ChunkSerializer;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.ProtoChunk;
import net.minecraft.world.chunk.UpgradeData;
import net.minecraft.world.gen.feature.DefaultFeatureConfig;

public final class RiverGenerationGameTests implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void generatedBaselineUsesActualBlocksAndCannotBeResetAfterRestoration(TestContext context) {
        var world = context.getWorld();
        ChunkPos pos = new ChunkPos(context.getAbsolutePos(BlockPos.ORIGIN));
        var chunk = new ProtoChunk(
                pos,
                UpgradeData.NO_UPGRADE_DATA,
                world,
                world.getRegistryManager().get(RegistryKeys.BIOME),
                null);
        chunk.setStatus(ChunkStatus.FEATURES);
        var river = world.getRegistryManager().get(RegistryKeys.BIOME).entryOf(BiomeKeys.RIVER);
        chunk.populateBiomes(
                (x, y, z, sampler) -> river,
                world.getChunkManager().getNoiseConfig().getMultiNoiseSampler());
        int y = world.getSeaLevel() - 1;
        for (int x = 0; x < 16; x++)
            for (int z = 0; z < 16; z++) {
                var p = new BlockPos(pos.getStartX() + x, y, pos.getStartZ() + z);
                chunk.setBlockState(p.down(), Blocks.DIRT.getDefaultState(), false);
                chunk.setBlockState(p, Blocks.WATER.getDefaultState(), false);
            }
        Heightmap.populateHeightmaps(chunk, EnumSet.of(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES));
        RiverEcology.captureGeneratedBaseline(world, chunk);
        var original = RiverEcology.generatedBaseline(chunk).orElseThrow();
        context.assertTrue(
                original.waterColumns() == 256, "Initial evidence measures all actual generated water columns");
        context.assertTrue(
                original.quality() < 55,
                "An unplanted uniform channel cannot receive an excellent baseline from its seed");
        for (int x = 0; x < 16; x += 2)
            for (int z = 0; z < 16; z++)
                chunk.setBlockState(
                        new BlockPos(pos.getStartX() + x, y, pos.getStartZ() + z),
                        Blocks.SEAGRASS.getDefaultState(),
                        false);
        RiverEcology.captureGeneratedBaseline(world, chunk);
        context.assertTrue(
                original.equals(RiverEcology.generatedBaseline(chunk).orElseThrow()),
                "A later edit must never overwrite original evidence");
        var encoded = RiverEcology.GeneratedBaseline.CODEC
                .encodeStart(NbtOps.INSTANCE, original)
                .getOrThrow();
        context.assertTrue(
                original.equals(RiverEcology.GeneratedBaseline.CODEC
                        .parse(NbtOps.INSTANCE, encoded)
                        .getOrThrow()),
                "Baseline codec retains version, score, water count and form");
        var serialized = ChunkSerializer.serialize(world, chunk);
        context.assertTrue(
                serialized.toString().contains("riversandroots:generated_river_baseline"),
                "The real chunk serializer must include the persistent Fabric attachment");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void existingLoadedTerrainIsNeverRebuiltByTheGenerationFeature(TestContext context) {
        var world = context.getWorld();
        var p = context.getAbsolutePos(new BlockPos(1, 1, 1));
        world.setBlockState(p, Blocks.DIAMOND_BLOCK.getDefaultState());
        boolean generated = new RiverTerrainFeature()
                .generateIfValid(
                        DefaultFeatureConfig.INSTANCE,
                        world,
                        world.getChunkManager().getChunkGenerator(),
                        Random.create(3),
                        p);
        context.assertTrue(!generated, "Terrain feature only accepts a new-generation ChunkRegion");
        context.assertTrue(
                world.getBlockState(p).isOf(Blocks.DIAMOND_BLOCK), "Player-built loaded terrain must remain intact");
        context.complete();
    }
}
