package dev.riversandroots.test;

import dev.riversandroots.block.ModBlocks;
import dev.riversandroots.block.ReedBedBlock;
import dev.riversandroots.watershed.HabitatSnapshot;
import dev.riversandroots.watershed.WatershedManager;
import dev.riversandroots.watershed.WatershedPersistenceProbe;
import dev.riversandroots.watershed.WatershedState;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;

/** Tests the actual server-tick sampler and the production persistent-state codec. */
public final class WatershedGameTests implements FabricGameTest {
    // Reed and beaver restoration fixtures share the real, bounded scan queue.
    // In the expanded suite the initial assessment can arrive after 1,500 ticks,
    // with another queue of shoreline edits ahead of the restored assessment.
    // Keep the production 12-column budget and both ecological assertions;
    // allow the two real asynchronous assessments enough time to drain.
    @GameTest(templateName = "riversandroots-test:habitat", tickLimit = 4800)
    public void mixedPlantingAndRefugeDepthRestoreABareFreshwaterPool(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos templateOrigin = context.getAbsolutePos(BlockPos.ORIGIN);
        // A chunk-aligned pool leaves its entire eight-block sampling fringe
        // inside a 48x48 template, regardless of the template's chunk alignment.
        int poolX = Math.floorDiv(templateOrigin.getX() + 23, 16) * 16;
        int poolZ = Math.floorDiv(templateOrigin.getZ() + 23, 16) * 16;
        int waterY = templateOrigin.getY() + 3;
        int clearThroughY = (int) Math.ceil(context.getTestBox().maxY);
        BlockPos centre = new BlockPos(poolX + 8, waterY, poolZ + 8);

        for (int x = poolX - 8; x < poolX + 24; x++) {
            for (int z = poolZ - 8; z < poolZ + 24; z++) {
                world.setBlockState(
                        new BlockPos(x, waterY - 1, z), Blocks.STONE.getDefaultState(), Block.NOTIFY_LISTENERS);
                // GameTest surrounds structures with an artificial BARRIER
                // ceiling. This ecological fixture represents an open-air
                // river, so remove that roof over its sampling footprint too.
                for (int y = waterY; y <= clearThroughY; y++) {
                    world.setBlockState(new BlockPos(x, y, z), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                }
                // Stone is deliberately a natural, non-penalised material;
                // the initial sparse condition must come from missing plants.
                boolean pool = x >= poolX && x < poolX + 16 && z >= poolZ && z < poolZ + 16;
                world.setBlockState(
                        new BlockPos(x, waterY, z),
                        pool ? Blocks.WATER.getDefaultState() : Blocks.STONE.getDefaultState(),
                        Block.NOTIFY_LISTENERS);
            }
        }

        HabitatSnapshot previous = WatershedManager.inspect(world, centre);
        long[] lastAssessment = {previous.assessedAt()};
        int[] stage = {0};
        long startedAt = world.getTime();
        long[] worldTicks = {0};
        ServerTickEvents.END_WORLD_TICK.register(ticked -> {
            if (ticked == world) worldTicks[0]++;
        });
        if (previous.assessed()) WatershedManager.requestRescan(world, centre);

        context.runAtTick(4700, () -> {
            HabitatSnapshot snapshot = WatershedManager.inspect(world, centre);
            context.assertTrue(
                    false,
                    "Restoration scan made insufficient progress: stage=" + stage[0]
                            + ", worldTime=" + world.getTime() + ", startedAt=" + startedAt
                            + ", observedWorldTicks=" + worldTicks[0]
                            + ", loaded="
                            + (world.getChunkManager().getWorldChunk(centre.getX() >> 4, centre.getZ() >> 4) != null)
                            + ", queued=" + WatershedManager.isQueued(world, centre)
                            + ", previousAssessment=" + lastAssessment[0] + ", snapshot=" + snapshot);
        });

        context.runAtEveryTick(() -> {
            HabitatSnapshot snapshot = WatershedManager.inspect(world, centre);
            if (!snapshot.assessed()
                    || snapshot.assessedAt() == lastAssessment[0]
                    || WatershedManager.isQueued(world, centre)) return;
            context.assertTrue(
                    snapshot.applicable(),
                    "The loaded, chunk-centred freshwater fixture must be assessable: " + snapshot
                            + "; centre=" + centre + "; centreState=" + world.getBlockState(centre)
                            + "; surface="
                            + world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, centre.getX(), centre.getZ())
                            + "; template=" + context.getTestBox());
            if (stage[0] == 0) {
                context.assertTrue(
                        snapshot.state() == WatershedState.SPARSE,
                        "Open water without vegetation must initially be Sparse: " + snapshot);
                context.assertTrue(
                        snapshot.barrierSamples() == 0, "Natural stone banks must not count as constructed walls");
                context.assertTrue(
                        snapshot.vegetationSamples() == 0,
                        "The bare baseline must not borrow plants outside its sampled shoreline");
                lastAssessment[0] = snapshot.assessedAt();
                plantReedRows(world, poolX, waterY, poolZ);
                // The shared ecology policy rewards a real habitat mosaic:
                // reeds alone improve a bare pool, while flowers, aquatic
                // planting and refuge depth make it suitable for Thriving.
                for (int z = poolZ; z < poolZ + 16; z += 4) {
                    BlockPos iris = new BlockPos(poolX + 2, waterY, z);
                    world.setBlockState(iris.up(), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                    world.setBlockState(
                            iris,
                            dev.riversandroots.content.WetlandContent.MARSH_IRIS
                                    .getDefaultState()
                                    .with(dev.riversandroots.content.WetlandPlantBlock.WATERLOGGED, true),
                            Block.NOTIFY_LISTENERS);
                }
                for (int x = poolX + 7; x <= poolX + 9; x++)
                    for (int z = poolZ + 6; z <= poolZ + 8; z++) {
                        BlockPos bed = new BlockPos(x, waterY - 1, z);
                        world.setBlockState(bed.down(), Blocks.DIRT.getDefaultState(), Block.NOTIFY_LISTENERS);
                        world.setBlockState(bed, Blocks.SEAGRASS.getDefaultState(), Block.NOTIFY_LISTENERS);
                    }
                stage[0] = 1;
                WatershedManager.requestRescan(world, centre);
            } else {
                context.assertTrue(
                        snapshot.state() == WatershedState.THRIVING,
                        "Restoring mixed shoreline/aquatic plants and refuge depth while retaining open channels must become Thriving: "
                                + snapshot);
                context.assertTrue(
                        snapshot.openWaterSamples() > snapshot.waterSamples() / 2,
                        "The restoration fixture must retain predominantly open water");
                context.assertTrue(
                        snapshot.vegetationSamples() > snapshot.waterSamples() / 2,
                        "The real scan must detect shoreline/reed vegetation after restoration");
                context.assertTrue(
                        WatershedManager.getState(world, centre) == WatershedState.THRIVING,
                        "Gameplay queries must use the restored cached state");
                context.complete();
            }
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void habitatMetadataSurvivesCompressedNbtRoundTrip(TestContext context) {
        WatershedPersistenceProbe.verifyRoundTrip(context);
        context.complete();
    }

    private static void plantReedRows(ServerWorld world, int poolX, int y, int poolZ) {
        // One planted column in four: all remaining water lies within three
        // blocks of vegetation, and 75% of the water surface remains open.
        for (int x = poolX + 2; x < poolX + 16; x += 4) {
            for (int z = poolZ; z < poolZ + 16; z++) {
                BlockPos pos = new BlockPos(x, y, z);
                world.setBlockState(pos.down(), Blocks.DIRT.getDefaultState(), Block.NOTIFY_LISTENERS);
                world.setBlockState(
                        pos,
                        ModBlocks.REED_BED.getDefaultState().with(ReedBedBlock.WATERLOGGED, true),
                        Block.NOTIFY_LISTENERS);
                world.setBlockState(
                        pos.up(),
                        ModBlocks.REED_BED.getDefaultState().with(ReedBedBlock.HALF, DoubleBlockHalf.UPPER),
                        Block.NOTIFY_ALL);
            }
        }
    }
}
