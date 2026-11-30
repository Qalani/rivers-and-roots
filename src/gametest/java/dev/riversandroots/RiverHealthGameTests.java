package dev.riversandroots;

import dev.riversandroots.beaver.engineering.BeaverStructures;
import dev.riversandroots.ecology.RiverHealthSync;
import dev.riversandroots.ecology.RiverWaterSurface;
import dev.riversandroots.network.HabitatVisualPayload;
import dev.riversandroots.network.RiverHealthPayload;
import dev.riversandroots.watershed.HabitatSnapshot;
import dev.riversandroots.watershed.WatershedPersistenceProbe;
import dev.riversandroots.watershed.WatershedState;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.passive.FishEntity;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.GameRules;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;

/** Real loaded water, live salmon creation, bounded server snapshots and the production wire codec. */
public final class RiverHealthGameTests implements FabricGameTest {
    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "river_health_population",
            skyAccess = true,
            tickLimit = 80)
    public void healthyWaterReplenishesLargerRealSchoolsWithoutDeletingFishWhenItDegrades(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos poor = context.getAbsolutePos(new BlockPos(20, 4, 20)),
                healthy = context.getAbsolutePos(new BlockPos(76, 4, 76));
        makePool(context, poor);
        makePool(context, healthy);
        int previousCap = RiversAndRoots.CONFIG.maxNearbyFish;
        boolean previousEnabled = RiversAndRoots.CONFIG.thrivingWildlifeEnabled;
        boolean previousSpawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        try {
            RiversAndRoots.CONFIG.maxNearbyFish = 12;
            RiversAndRoots.CONFIG.thrivingWildlifeEnabled = true;
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            var low = habitat(world, poor, 0);
            var high = habitat(world, healthy, 1);
            context.assertTrue(
                    RiverWildlife.replenishFish(world, poor, low, .8) == 0,
                    "Poor habitat cannot pass a replenishment roll that healthy habitat passes");
            context.assertTrue(
                    RiverWildlife.replenishFish(world, healthy, high, .8) > 0,
                    "Healthy habitat really spawns salmon at the higher replenishment probability");
            for (int i = 0; i < 80; i++) {
                RiverWildlife.replenishFish(world, poor, low, 0);
                RiverWildlife.replenishFish(world, healthy, high, 0);
            }
            context.assertTrue(fish(world, poor).size() == 2, "The ruined reach stops at two nearby bonus fish");
            context.assertTrue(fish(world, healthy).size() == 12, "The excellent reach supports twelve real salmon");
            context.assertTrue(
                    RiverWildlife.replenishFish(world, healthy, high, 0) == 0,
                    "A later school cannot overfill its local cap");
            context.assertTrue(
                    RiverWildlife.replenishFish(world, healthy, habitat(world, healthy, 0), 0) == 0
                            && fish(world, healthy).size() == 12,
                    "A quality decline stops replenishment without deleting existing or player-stocked fish");
        } finally {
            fish(world, poor).forEach(FishEntity::discard);
            fish(world, healthy).forEach(FishEntity::discard);
            RiversAndRoots.CONFIG.maxNearbyFish = previousCap;
            RiversAndRoots.CONFIG.thrivingWildlifeEnabled = previousEnabled;
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(previousSpawning, world.getServer());
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "river_health_spawn_gates",
            skyAccess = true,
            tickLimit = 80)
    public void fishBonusHonoursDisabledSpawningUnknownWaterAndTheOceanBoundary(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos water = context.getAbsolutePos(new BlockPos(20, 4, 20));
        makePool(context, water);
        boolean spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        int cap = RiversAndRoots.CONFIG.maxNearbyFish;
        boolean enabled = RiversAndRoots.CONFIG.thrivingWildlifeEnabled;
        try {
            RiversAndRoots.CONFIG.thrivingWildlifeEnabled = true;
            RiversAndRoots.CONFIG.maxNearbyFish = 12;
            var healthy = habitat(world, water, 1);
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, world.getServer());
            context.assertTrue(
                    RiverWildlife.replenishFish(world, water, healthy, 0) == 0,
                    "doMobSpawning=false remains authoritative");
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            context.assertTrue(
                    RiverWildlife.replenishFish(world, water, HabitatSnapshot.unknown(), 0) == 0,
                    "Unassessed water does not gain a bonus");
            RiversAndRoots.CONFIG.maxNearbyFish = 0;
            context.assertTrue(
                    RiverWildlife.replenishFish(world, water, healthy, 0) == 0,
                    "A zero population setting disables fish additions");
            RiversAndRoots.CONFIG.maxNearbyFish = 12;
            // World.getBiome uses vanilla's jittered four-block biome corners,
            // which can borrow a neighbouring chunk even for this origin block.
            // Paint the complete 13x13 pool plus its five-block biome lookup
            // margin, independent of the randomized test origin. The actual
            // fish search uses +/-3 blocks and lies entirely inside this pool.
            paintBiomeArea(
                    world,
                    water,
                    11,
                    world.getRegistryManager().get(RegistryKeys.BIOME).entryOf(BiomeKeys.OCEAN));
            for (int x = -6; x <= 6; x++)
                for (int z = -6; z <= 6; z++)
                    for (int y = -1; y <= 0; y++)
                        context.assertTrue(
                                world.getBiome(water.add(x, y, z)).isIn(BiomeTags.IS_OCEAN),
                                "The ocean fixture must cover its entire pool, fish search and biome lookup positions");
            context.assertTrue(
                    RiverWildlife.replenishFish(world, water, healthy, 0) == 0,
                    "Even stale freshwater evidence cannot add river fish to an ocean");
            context.assertTrue(fish(world, water).isEmpty(), "All rejected attempts leave no fish entities behind");
        } finally {
            fish(world, water).forEach(FishEntity::discard);
            RiversAndRoots.CONFIG.maxNearbyFish = cap;
            RiversAndRoots.CONFIG.thrivingWildlifeEnabled = enabled;
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "river_health_surface",
            skyAccess = true,
            tickLimit = 80)
    public void visualEligibilityIncludesBeaverPoolsButRejectsRoofedPoolsAndOceanWater(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos water = context.getAbsolutePos(new BlockPos(20, 4, 20));
        makePool(context, water);
        var chunk = world.getChunkManager().getWorldChunk(water.getX() >> 4, water.getZ() >> 4);
        context.assertTrue(
                water.equals(RiverWaterSurface.exposedFreshwater(chunk, world, water.getX(), water.getZ())),
                "The actual surface-water height is eligible for the tint and particles");
        world.setBlockState(water, BeaverStructures.POND_WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
        context.assertTrue(
                water.equals(RiverWaterSurface.exposedFreshwater(chunk, world, water.getX(), water.getZ())),
                "Owned beaver source water uses the same colour and ambient effects");
        world.setBlockState(water.up(3), Blocks.GLASS.getDefaultState(), Block.NOTIFY_LISTENERS);
        context.assertTrue(
                RiverWaterSurface.exposedFreshwater(chunk, world, water.getX(), water.getZ()) == null,
                "A glass roof makes indoor water ineligible even inside a healthy river chunk");
        world.setBlockState(water.up(3), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
        paintBiomeArea(
                world,
                water,
                11,
                world.getRegistryManager().get(RegistryKeys.BIOME).entryOf(BiomeKeys.OCEAN));
        context.assertTrue(
                RiverWaterSurface.exposedFreshwater(chunk, world, water.getX(), water.getZ()) == null,
                "Ocean surface water keeps its original biome appearance");
        context.assertTrue(
                RiverWaterSurface.exposedFreshwater(null, world, water.getX(), water.getZ()) == null,
                "A missing chunk never causes a visual lookup to request terrain");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "river_health_sync",
            skyAccess = true,
            tickLimit = 80)
    public void visualSyncUsesAssessedLocalEvidenceAndDoesNotLoadAnUnknownReach(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos water = context.getAbsolutePos(new BlockPos(20, 4, 20));
        makePool(context, water);
        boolean previous = RiversAndRoots.CONFIG.habitatParticlesEnabled;
        try {
            RiversAndRoots.CONFIG.habitatParticlesEnabled = true;
            WatershedPersistenceProbe.seedSnapshot(world, water, habitat(world, water, .91));
            var packet = RiverHealthSync.snapshot(world, water);
            context.assertTrue(
                    packet.patches().stream()
                            .anyMatch(p -> p.surface().equals(water) && Math.abs(p.score() - .91) < .001),
                    "The visual field carries the same cached physical-habitat score used by wildlife");
            context.assertTrue(packet.patches().size() <= 25, "Only the fixed nearby 5-by-5 field is sent");
            int loaded = world.getChunkManager().getLoadedChunkCount();
            BlockPos unknown = new BlockPos(29_000_000, water.getY(), 29_000_000);
            context.assertTrue(
                    RiverHealthSync.snapshot(world, unknown).patches().isEmpty(),
                    "Unknown terrain contributes no invented health evidence");
            context.assertTrue(
                    world.getChunkManager().getLoadedChunkCount() == loaded,
                    "Syncing an unloaded reach does not generate or load any chunk");
            RiversAndRoots.CONFIG.habitatParticlesEnabled = false;
            context.assertTrue(
                    RiverHealthSync.snapshot(world, water).patches().isEmpty(),
                    "Disabling ambient appearance sends a complete empty replacement field");
        } finally {
            RiversAndRoots.CONFIG.habitatParticlesEnabled = previous;
        }
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "river_health_wire")
    public void completeVisualFieldsRoundTripAndRejectOversizedOrOutOfScopeData(TestContext context) {
        BlockPos origin = new BlockPos(-24, 63, 40);
        var patches = new ArrayList<HabitatVisualPayload>();
        for (int z = -2; z <= 2; z++)
            for (int x = -2; x <= 2; x++)
                patches.add(new HabitatVisualPayload(origin.add(x * 16, 0, z * 16), x < 0 ? 2 : 1, (x + 2) / 4f));
        var payload = new RiverHealthPayload(context.getWorld().getRegistryKey().getValue(), origin, patches);
        RegistryByteBuf buffer =
                new RegistryByteBuf(Unpooled.buffer(), context.getWorld().getRegistryManager());
        try {
            RiverHealthPayload.CODEC.encode(buffer, payload);
            context.assertTrue(
                    buffer.readableBytes() < 512, "All twenty-five assessed patches fit a small bounded packet");
            context.assertTrue(
                    payload.equals(RiverHealthPayload.CODEC.decode(buffer)),
                    "Dimension, position and all score patches survive the production codec");
            var filtered = new RiverHealthPayload(
                    payload.dimension(),
                    origin,
                    List.of(
                            patches.getFirst(),
                            patches.getFirst(),
                            new HabitatVisualPayload(origin.add(1600, 0, 0), 1, 1),
                            new HabitatVisualPayload(origin, 3, .5f)));
            context.assertTrue(
                    filtered.patches().size() == 1,
                    "Duplicates, clear markers and distant chunk injection cannot grow the field");
            buffer.clear();
            buffer.writeIdentifier(payload.dimension());
            buffer.writeBlockPos(origin);
            buffer.writeVarInt(26);
            boolean rejected = false;
            try {
                RiverHealthPayload.CODEC.decode(buffer);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            context.assertTrue(
                    rejected, "Oversized wire counts are rejected before allocating or reading patch records");
        } finally {
            buffer.release();
        }
        context.complete();
    }

    private static HabitatSnapshot habitat(ServerWorld world, BlockPos water, double score) {
        return new HabitatSnapshot(
                score >= .7 ? WatershedState.THRIVING : score <= .34 ? WatershedState.SPARSE : WatershedState.NORMAL,
                true,
                true,
                score,
                512,
                128,
                120,
                (int) (128 * score),
                0,
                1,
                world.getTime(),
                water.asLong());
    }

    private static List<FishEntity> fish(ServerWorld world, BlockPos water) {
        return world.getEntitiesByClass(FishEntity.class, new Box(water).expand(24, 8, 24), FishEntity::isAlive);
    }

    private static void makePool(TestContext context, BlockPos water) {
        ServerWorld world = context.getWorld();
        var river = world.getRegistryManager().get(RegistryKeys.BIOME).entryOf(BiomeKeys.RIVER);
        var painted = new java.util.HashSet<Long>();
        for (int x = -6; x <= 6; x++)
            for (int z = -6; z <= 6; z++) {
                BlockPos surface = water.add(x, 0, z);
                long key = net.minecraft.util.math.ChunkPos.toLong(surface.getX() >> 4, surface.getZ() >> 4);
                if (painted.add(key)) paintBiome(world, surface, river);
                world.setBlockState(surface.down(3), Blocks.DIRT.getDefaultState(), Block.NOTIFY_LISTENERS);
                for (int d = 0; d < 3; d++)
                    world.setBlockState(surface.down(d), Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
                for (int y = surface.getY() + 1; y <= (int) Math.ceil(context.getTestBox().maxY); y++)
                    world.setBlockState(
                            new BlockPos(surface.getX(), y, surface.getZ()),
                            Blocks.AIR.getDefaultState(),
                            Block.NOTIFY_LISTENERS);
            }
    }

    private static void paintBiome(ServerWorld world, BlockPos pos, RegistryEntry<Biome> biome) {
        var chunk = world.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk != null)
            chunk.populateBiomes(
                    (x, y, z, sampler) -> biome,
                    world.getChunkManager().getNoiseConfig().getMultiNoiseSampler());
    }

    private static void paintBiomeArea(ServerWorld world, BlockPos center, int radius, RegistryEntry<Biome> biome) {
        for (int x = (center.getX() - radius) >> 4; x <= (center.getX() + radius) >> 4; x++)
            for (int z = (center.getZ() - radius) >> 4; z <= (center.getZ() + radius) >> 4; z++)
                paintBiome(world, new BlockPos(x << 4, center.getY(), z << 4), biome);
    }
}
