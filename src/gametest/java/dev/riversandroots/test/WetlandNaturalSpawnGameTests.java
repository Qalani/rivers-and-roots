package dev.riversandroots.test;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.entity.HeronEntity;
import dev.riversandroots.entity.ModEntities;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.SpawnRestriction;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.collection.BoundedRegionArray;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.GameRules;
import net.minecraft.world.Heightmap;
import net.minecraft.world.SpawnHelper;
import net.minecraft.world.biome.Biome;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.*;

/** Exercises vanilla spawning after its registered predicate and on a generation worker. */
public final class WetlandNaturalSpawnGameTests implements FabricGameTest {
    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "wetland_natural_spawn",
            skyAccess = true,
            tickLimit = 80)
    public void vanillaSpawnHelperCreatesBothWildlifeSpeciesInActualShallowWater(TestContext context) {
        ServerWorld world = context.getWorld();
        context.setTime(6000);
        world.resetWeather();
        var river = world.getRegistryManager().get(RegistryKeys.BIOME).entryOf(BiomeKeys.RIVER);
        BlockPos low = context.getAbsolutePos(new BlockPos(8, 1, 8)),
                high = context.getAbsolutePos(new BlockPos(87, 1, 87));
        for (int cx = low.getX() >> 4; cx <= high.getX() >> 4; cx++)
            for (int cz = low.getZ() >> 4; cz <= high.getZ() >> 4; cz++) {
                var chunk = world.getChunkManager().getWorldChunk(cx, cz);
                context.assertTrue(chunk != null, "The natural-spawn fixture terrain is already loaded");
                chunk.populateBiomes(
                        (x, y, z, sampler) -> river,
                        world.getChunkManager().getNoiseConfig().getMultiNoiseSampler());
            }
        for (int x = 8; x <= 87; x++)
            for (int z = 8; z <= 87; z++) {
                BlockPos bed = context.getAbsolutePos(new BlockPos(x, 1, z));
                world.setBlockState(bed, Blocks.DIRT.getDefaultState(), Block.NOTIFY_LISTENERS);
                world.setBlockState(bed.up(), Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
                for (int y = 2; y <= 8; y++)
                    world.setBlockState(bed.up(y), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            }
        BlockPos seed = context.getAbsolutePos(new BlockPos(48, 2, 48));
        var entries = world.getBiome(seed)
                .value()
                .getSpawnSettings()
                .getSpawnEntries(SpawnGroup.CREATURE)
                .getEntries();
        context.assertTrue(
                entries.stream().anyMatch(e -> e.type == ModEntities.HERON)
                        && entries.stream().anyMatch(e -> e.type == BeaverContent.BEAVER),
                "The real river biome's CREATURE table registers herons and beavers");
        var player = context.createMockCreativeServerPlayerInWorld();
        BlockPos observer = context.getAbsolutePos(new BlockPos(5, 3, 5));
        player.refreshPositionAndAngles(observer.getX() + .5, observer.getY(), observer.getZ() + .5, 0, 0);
        List<MobEntity> spawned = new ArrayList<>();
        int[] wetCounts = {0, 0};
        boolean prior = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        context.runAtTick(2, () -> {
            try {
                world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
                for (int attempt = 0; attempt < 64 && (wetCounts[0] == 0 || wetCounts[1] == 0); attempt++) {
                    SpawnHelper.spawnEntitiesInChunk(
                            SpawnGroup.CREATURE,
                            world,
                            world.getChunk(seed),
                            seed,
                            (type, pos, chunk) -> type == ModEntities.HERON || type == BeaverContent.BEAVER,
                            (entity, chunk) -> {
                                spawned.add(entity);
                                if (world.containsFluid(entity.getBoundingBox())) {
                                    if (entity instanceof HeronEntity) wetCounts[0]++;
                                    if (entity instanceof BeaverEntity) wetCounts[1]++;
                                }
                            });
                }
                context.assertTrue(
                        wetCounts[0] > 0 && wetCounts[1] > 0,
                        "Vanilla SpawnHelper must pass its final entity check and spawn both species in water; herons="
                                + wetCounts[0] + ", beavers=" + wetCounts[1]);
                long heartbeat = world.getTime();
                context.runAtTick(5, () -> {
                    context.assertTrue(
                            world.getTime() > heartbeat,
                            "The server continues ticking after actual natural spawn attempts");
                    context.complete();
                });
            } finally {
                spawned.forEach(MobEntity::discard);
                player.networkHandler.disconnect(Text.literal("Natural wildlife spawn fixture complete"));
                world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(prior, world.getServer());
            }
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "wetland_generation_spawn", tickLimit = 400)
    public void generationSpawnPipelineKeepsItsRegionAndServerHeartbeat(TestContext context) {
        ServerWorld world = context.getWorld();
        ChunkPos nearby = new ChunkPos(context.getAbsolutePos(BlockPos.ORIGIN));
        PendingRegion fixture = new PendingRegion(world, new ChunkPos(nearby.x + 256, nearby.z + 256));
        AtomicInteger heartbeats = new AtomicInteger();
        context.runAtTick(1, heartbeats::incrementAndGet);
        context.runAtTick(5, heartbeats::incrementAndGet);
        CompletableFuture<List<NbtCompound>> population = CompletableFuture.supplyAsync(() -> {
            for (int attempt = 0; attempt < 192; attempt++) {
                SpawnHelper.populateEntities(
                        fixture.region, fixture.biome, fixture.center, Random.create(5300L + attempt));
                List<NbtCompound> entities = fixture.centerChunk().getEntities();
                if (has(entities, "riversandroots:heron") && has(entities, "riversandroots:beaver"))
                    return List.copyOf(entities);
            }
            return List.copyOf(fixture.centerChunk().getEntities());
        });
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    heartbeats.get() == 2,
                    "The main server heartbeat advances while the generation worker populates wildlife");
            context.assertTrue(
                    population.isDone(),
                    "The generation worker finishes without waiting for the still-pending FULL chunk");
            List<NbtCompound> generated = population.join();
            context.assertTrue(
                    !fixture.pendingFull.isDone(),
                    "Generation completed while its modelled FULL dependency remains unresolved");
            context.assertTrue(
                    fixture.forbiddenServerAccess.get() == 0,
                    "Spawn predicates never enter the generation region's backing live world");
            context.assertTrue(
                    has(generated, "riversandroots:heron") && has(generated, "riversandroots:beaver"),
                    "Actual SpawnHelper chunk population persists both species into the supplied protochunk; produced="
                            + generated.stream()
                                    .map(n -> n.getString("id"))
                                    .distinct()
                                    .toList());
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "wetland_spawn_clearance", skyAccess = true)
    public void amphibiousFinalValidationAllowsWaterButRejectsLavaAndSolidBlocks(TestContext context) {
        ServerWorld world = context.getWorld();
        BlockPos feet = context.getAbsolutePos(new BlockPos(20, 3, 20));
        world.setBlockState(feet.down(), Blocks.DIRT.getDefaultState(), Block.NOTIFY_LISTENERS);
        for (EntityType<? extends MobEntity> type : List.of(ModEntities.HERON, BeaverContent.BEAVER)) {
            MobEntity mob = type.create(world);
            context.assertTrue(mob != null, "Wildlife entity can be constructed");
            mob.refreshPositionAndAngles(feet.getX() + .5, feet.getY(), feet.getZ() + .5, 0, 0);
            world.setBlockState(feet, Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
            context.assertTrue(mob.canSpawn(world), "Amphibious final validation accepts unobstructed water");
            world.setBlockState(feet, Blocks.LAVA.getDefaultState(), Block.NOTIFY_LISTENERS);
            context.assertTrue(!mob.canSpawn(world), "Allowing water must not allow lava");
            world.setBlockState(feet, Blocks.STONE.getDefaultState(), Block.NOTIFY_LISTENERS);
            context.assertTrue(!mob.canSpawn(world), "Allowing water must retain solid-body clearance");
            mob.discard();
        }
        world.setBlockState(feet, Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
        world.setBlockState(feet.up(), Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
        BlockPos deepCandidate = new BlockPos(
                feet.getX(),
                world.getTopY(SpawnRestriction.getHeightmapType(ModEntities.HERON), feet.getX(), feet.getZ()),
                feet.getZ());
        context.assertTrue(
                deepCandidate.equals(feet), "The heron generation heightmap selects the water cell above the bed");
        context.assertTrue(
                !SpawnRestriction.canSpawn(
                        ModEntities.HERON, world, SpawnReason.CHUNK_GENERATION, deepCandidate, Random.create(0)),
                "The existing shallow-water rule rejects a submerged deep-bed heron spawn even with the aquatic heightmap");
        context.complete();
    }

    private static boolean has(List<NbtCompound> entities, String id) {
        return entities.stream().anyMatch(n -> n.getString("id").equals(id));
    }

    /** Real protochunks/ChunkRegion; an attempted predicate escape fails rather than deadlocking the suite. */
    private static final class PendingRegion {
        final ChunkPos center;
        final RegistryEntry<Biome> biome;
        final CompletableFuture<Chunk> pendingFull = new CompletableFuture<>();
        final AtomicInteger forbiddenServerAccess = new AtomicInteger();
        final BoundedRegionArray<AbstractChunkHolder> holders;
        final ChunkRegion region;

        PendingRegion(ServerWorld world, ChunkPos center) {
            this.center = center;
            biome = world.getRegistryManager().get(RegistryKeys.BIOME).entryOf(BiomeKeys.RIVER);
            holders = BoundedRegionArray.create(center.x, center.z, 1, (cx, cz) -> {
                ProtoChunk chunk = new ProtoChunk(
                        new ChunkPos(cx, cz),
                        UpgradeData.NO_UPGRADE_DATA,
                        world,
                        world.getRegistryManager().get(RegistryKeys.BIOME),
                        null);
                chunk.populateBiomes(
                        (x, y, z, sampler) -> biome,
                        world.getChunkManager().getNoiseConfig().getMultiNoiseSampler());
                for (int x = cx * 16; x < cx * 16 + 16; x++)
                    for (int z = cz * 16; z < cz * 16 + 16; z++) {
                        chunk.setBlockState(new BlockPos(x, 63, z), Blocks.DIRT.getDefaultState(), false);
                        chunk.setBlockState(new BlockPos(x, 64, z), Blocks.WATER.getDefaultState(), false);
                    }
                Heightmap.populateHeightmaps(
                        chunk,
                        EnumSet.of(
                                Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,
                                Heightmap.Type.WORLD_SURFACE_WG,
                                Heightmap.Type.OCEAN_FLOOR_WG,
                                Heightmap.Type.OCEAN_FLOOR));
                chunk.setStatus(ChunkStatus.LIGHT);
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
                        return status == ChunkStatus.FULL ? pendingFull.getNow(null) : chunk;
                    }

                    @Override
                    public ChunkStatus getActualStatus() {
                        return chunk.getStatus();
                    }
                };
            });
            region =
                    new ChunkRegion(
                            world, holders, ChunkGenerationSteps.GENERATION.get(ChunkStatus.SPAWN), centerChunk()) {
                        @Override
                        public int getLightLevel(BlockPos pos) {
                            return 15;
                        }

                        @Override
                        public boolean isSkyVisible(BlockPos pos) {
                            return pos.getY() >= 65;
                        }

                        @Override
                        public RegistryEntry<Biome> getGeneratorStoredBiome(int x, int y, int z) {
                            return biome;
                        }

                        @Override
                        public ServerWorld toServerWorld() {
                            boolean predicate = StackWalker.getInstance()
                                    .walk(frames -> frames.anyMatch(
                                            f -> f.getClassName().equals(SpawnRestriction.class.getName())));
                            if (predicate) {
                                forbiddenServerAccess.incrementAndGet();
                                throw new IllegalStateException(
                                        "A spawn predicate entered the live world while its FULL future was pending");
                            }
                            // Vanilla entity construction needs the server object, without reading its blocks.
                            return super.toServerWorld();
                        }
                    };
        }

        ProtoChunk centerChunk() {
            return (ProtoChunk) holders.get(center.x, center.z).getUncheckedOrNull(ChunkStatus.LIGHT);
        }
    }
}
