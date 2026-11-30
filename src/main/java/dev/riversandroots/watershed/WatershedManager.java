package dev.riversandroots.watershed;

import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.ecology.RiverForm;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.biome.BiomeKeys;
import net.minecraft.world.chunk.WorldChunk;

/**
 * Server-thread-only habitat service. Cached queries are O(1). Scans inspect a
 * 32 x 32 square centred on the chunk, using a staggered checkerboard. A fixed
 * number of columns is processed per world tick; every column has a bounded
 * vertical search and bounded shoreline checks. All reads go through already
 * loaded WorldChunks and never load or generate adjacent terrain.
 */
public final class WatershedManager {
    private static final String SAVE_KEY = "riversandroots_watersheds";
    private static final int SAMPLE_COLUMNS_PER_ROW = 16;
    private static final int SAMPLE_ROWS = 32;
    private static final int TOTAL_COLUMNS = SAMPLE_COLUMNS_PER_ROW * SAMPLE_ROWS;
    private static final int MAX_SURFACE_SEARCH = 32;
    private static final Identifier REED_ID = Identifier.of("riversandroots", "reed_bed");
    private static final TagKey<Block> VEGETATION =
            TagKey.of(RegistryKeys.BLOCK, Identifier.of("riversandroots", "watershed_vegetation"));
    private static final TagKey<Block> BARRIERS =
            TagKey.of(RegistryKeys.BLOCK, Identifier.of("riversandroots", "watershed_barriers"));
    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final Map<ServerWorld, RuntimeState> WORLDS = new IdentityHashMap<>();
    private static WatershedSettings settings = WatershedSettings.DEFAULTS;
    private static boolean registered;

    private WatershedManager() {}

    public static void configure(WatershedSettings newSettings) {
        if (newSettings == null) throw new IllegalArgumentException("watershed settings cannot be null");
        settings = newSettings;
    }

    public static WatershedSettings settings() {
        return settings;
    }

    public static void register() {
        if (registered) return;
        registered = true;
        ServerTickEvents.END_WORLD_TICK.register(WatershedManager::tick);
        ServerWorldEvents.UNLOAD.register((server, world) -> WORLDS.remove(world));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> WORLDS.clear());
    }

    /** No scans are performed synchronously by this method. */
    public static WatershedState getState(ServerWorld world, BlockPos pos) {
        HabitatSnapshot snapshot = inspect(world, pos);
        return snapshot.assessed() && snapshot.applicable() ? snapshot.state() : WatershedState.NORMAL;
    }

    /** Suitable for commands, a field guide, fishing and spawn rules. */
    public static HabitatSnapshot inspect(ServerWorld world, BlockPos pos) {
        RuntimeState runtime = runtime(world);
        long key = ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4);
        HabitatSnapshot snapshot = runtime.saved.get(key);
        if (snapshot.isStale(world.getTime(), settings.rescanIntervalTicks())) {
            enqueue(world, runtime, key, false);
        }
        return snapshot;
    }

    public static boolean isQueued(ServerWorld world, BlockPos pos) {
        RuntimeState runtime = WORLDS.get(world);
        if (runtime == null) return false;
        long key = ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4);
        return runtime.queue.contains(key) || runtime.active != null && runtime.active.key == key;
    }

    /**
     * Queue an updated assessment of this chunk and its neighbours: shoreline
     * edits may affect both sides of a chunk boundary. Returns newly queued jobs.
     * Repeated calls coalesce and do not reset an in-progress scan.
     */
    public static int requestRescan(ServerWorld world, BlockPos pos) {
        RuntimeState runtime = runtime(world);
        int added = 0;
        int chunkX = pos.getX() >> 4;
        int chunkZ = pos.getZ() >> 4;
        for (int z = -1; z <= 1; z++) {
            for (int x = -1; x <= 1; x++) {
                if (enqueue(world, runtime, ChunkPos.toLong(chunkX + x, chunkZ + z), true)) added++;
            }
        }
        return added;
    }

    private static RuntimeState runtime(ServerWorld world) {
        return WORLDS.computeIfAbsent(
                world,
                ignored -> new RuntimeState(
                        world.getPersistentStateManager().getOrCreate(WatershedPersistentState.TYPE, SAVE_KEY)));
    }

    private static boolean enqueue(ServerWorld world, RuntimeState runtime, long key, boolean force) {
        ChunkPos pos = new ChunkPos(key);
        if (world.getChunkManager().getWorldChunk(pos.x, pos.z) == null) return false;
        if (runtime.active != null && runtime.active.key == key) return false;
        if (runtime.queue.contains(key) || runtime.queue.size() >= settings.maxQueuedChunks()) return false;
        if (!force && !runtime.saved.get(key).isStale(world.getTime(), settings.rescanIntervalTicks())) {
            return false;
        }
        return runtime.queue.add(key);
    }

    private static void tick(ServerWorld world) {
        // A world without players and without an explicit query need not create
        // a saved-data file or perform ecological work.
        if (world.getPlayers().isEmpty() && !WORLDS.containsKey(world)) return;
        RuntimeState runtime = runtime(world);
        if (world.getTime() % 40L == 0L) discoverAroundPlayers(world, runtime);
        int budget = settings.columnsPerTick();
        while (budget > 0) {
            if (runtime.active == null) {
                if (runtime.queue.isEmpty()) return;
                Iterator<Long> iterator = runtime.queue.iterator();
                long key = iterator.next();
                iterator.remove();
                ChunkPos pos = new ChunkPos(key);
                if (world.getChunkManager().getWorldChunk(pos.x, pos.z) == null) {
                    // Even dropping stale jobs consumes budget, bounding work
                    // after mass teleportation or chunk unloads.
                    budget--;
                    continue;
                }
                runtime.active = new ScanTask(key);
            }
            ScanTask task = runtime.active;
            task.sampleNext(world);
            budget--;
            if (task.cursor == TOTAL_COLUMNS) {
                HabitatSnapshot previous = runtime.saved.get(task.key);
                runtime.saved.put(task.key, task.finish(previous.state(), world.getTime()), settings.maxSavedChunks());
                runtime.active = null;
            }
        }
    }

    private static void discoverAroundPlayers(ServerWorld world, RuntimeState runtime) {
        List<ServerPlayerEntity> players = world.getPlayers();
        if (players.isEmpty()) return;
        // Round-robin batches prevent large servers from scanning every player
        // in one tick or permanently starving players late in the list.
        int count = Math.min(4, players.size());
        for (int i = 0; i < count; i++) {
            ServerPlayerEntity player = players.get(Math.floorMod(runtime.playerCursor++, players.size()));
            if (player.isSpectator()) continue;
            ChunkPos centre = player.getChunkPos();
            int radius = settings.playerChunkRadius();
            enqueue(world, runtime, centre.toLong(), false);
            for (int z = -radius; z <= radius; z++) {
                for (int x = -radius; x <= radius; x++) {
                    enqueue(world, runtime, ChunkPos.toLong(centre.x + x, centre.z + z), false);
                }
            }
        }
    }

    /** Null is deliberately different from air: unknown chunks provide no evidence. */
    private static BlockState loadedBlock(ServerWorld world, int x, int y, int z) {
        if (y < world.getBottomY() || y >= world.getBottomY() + world.getHeight()) return null;
        WorldChunk chunk = world.getChunkManager().getWorldChunk(x >> 4, z >> 4);
        return chunk == null ? null : chunk.getBlockState(new BlockPos(x, y, z));
    }

    private static boolean isVegetation(BlockState state) {
        return state != null && state.isIn(VEGETATION);
    }

    private static boolean isReed(BlockState state) {
        return state != null && Registries.BLOCK.getId(state.getBlock()).equals(REED_ID);
    }

    private static final class RuntimeState {
        final WatershedPersistentState saved;
        final LinkedHashSet<Long> queue = new LinkedHashSet<>();
        ScanTask active;
        int playerCursor;

        RuntimeState(WatershedPersistentState saved) {
            this.saved = saved;
        }
    }

    private static final class ScanTask {
        final long key;
        final int chunkX;
        final int chunkZ;
        int cursor;
        int loadedColumns;
        int water;
        int coreWater;
        int openWater;
        int vegetation;
        int barriers;
        int freshwater;
        int river;
        int reeds;
        long representativeWater = Long.MIN_VALUE;
        boolean representativeIsOpen;
        final List<RiverSection.WaterCell> ecologicalCells = new ArrayList<>();
        final Map<Long, RiverForm> forms = new java.util.HashMap<>();

        ScanTask(long key) {
            this.key = key;
            ChunkPos pos = new ChunkPos(key);
            this.chunkX = pos.x;
            this.chunkZ = pos.z;
        }

        void sampleNext(ServerWorld world) {
            int row = cursor / SAMPLE_COLUMNS_PER_ROW;
            // Alternate X parity on every Z row so a one-block-wide straight
            // canal is never permanently invisible between fixed sample lines.
            int x = (chunkX << 4) - 8 + (cursor % SAMPLE_COLUMNS_PER_ROW) * 2 + (row & 1);
            int z = (chunkZ << 4) - 8 + row;
            cursor++;
            WorldChunk chunk = world.getChunkManager().getWorldChunk(x >> 4, z >> 4);
            if (chunk == null) return;
            loadedColumns++;

            int top =
                    chunk.getHeightmap(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES).get(x & 15, z & 15);
            int bottom = Math.max(world.getBottomY(), top - MAX_SURFACE_SEARCH);
            boolean coveredByStructure = false;
            for (int y = Math.min(top, world.getBottomY() + world.getHeight() - 1); y >= bottom; y--) {
                BlockState state = chunk.getBlockState(new BlockPos(x, y, z));
                if (state.getFluidState().isIn(FluidTags.WATER)) {
                    sampleWater(world, chunk, x, y, z, state, coveredByStructure);
                    return;
                }
                if (state.isIn(BARRIERS)) {
                    coveredByStructure = true;
                    continue;
                }
                if (state.isOf(Blocks.ICE) || state.isOf(Blocks.SNOW)) continue;
                if (!state.isAir() && !isVegetation(state) && !state.isIn(BlockTags.LEAVES)) {
                    // Stop at the first natural solid surface: underground lakes
                    // and distant cave plants do not represent this watershed.
                    return;
                }
            }
        }

        private void sampleWater(
                ServerWorld world, WorldChunk chunk, int x, int y, int z, BlockState state, boolean covered) {
            water++;
            boolean core = (x >> 4) == chunkX && (z >> 4) == chunkZ;
            if (core) coreWater++;
            var biome = chunk.getBiomeForNoiseGen(x >> 2, y >> 2, z >> 2);
            if (!biome.isIn(BiomeTags.IS_OCEAN) && !biome.isIn(BiomeTags.IS_NETHER) && !biome.isIn(BiomeTags.IS_END))
                freshwater++;
            if (biome.isIn(BiomeTags.IS_RIVER)
                    || biome.matchesKey(BiomeKeys.SWAMP)
                    || biome.matchesKey(BiomeKeys.MANGROVE_SWAMP)) river++;

            BlockState above = loadedBlock(world, x, y + 1, z);
            boolean open = above != null && RiverEcology.openWater(state, above, covered);
            if (open) openWater++;
            if (core && (representativeWater == Long.MIN_VALUE || open && !representativeIsOpen)) {
                representativeWater = BlockPos.asLong(x, y, z);
                representativeIsOpen = open;
            }
            boolean green = isVegetation(state)
                    || isVegetation(above)
                    || isVegetation(loadedBlock(world, x, y - 1, z))
                    || isVegetation(loadedBlock(world, x, y - 2, z));
            boolean hasReed = isReed(state) || isReed(above);
            int plantMask = RiverEcology.plantMask(state) | (above == null ? 0 : RiverEcology.plantMask(above));
            int depth = 0, localBarriers = 0;
            boolean wood = false;
            for (int d = 0; d < 8; d++) {
                BlockState wet = loadedBlock(world, x, y - d, z);
                if (wet == null || !wet.getFluidState().isIn(FluidTags.WATER)) break;
                depth++;
                plantMask |= RiverEcology.plantMask(wet);
            }
            for (int up = 2; up <= 8; up++) {
                BlockState canopy = loadedBlock(world, x, y + up, z);
                if (canopy != null) plantMask |= RiverEcology.plantMask(canopy);
            }
            int intrinsicMask = plantMask;

            for (int[] direction : DIRECTIONS) {
                boolean edgeBlocked = false;
                for (int distance = 1; distance <= 3; distance++) {
                    for (int dy = -1; dy <= 2; dy++) {
                        BlockState bank =
                                loadedBlock(world, x + direction[0] * distance, y + dy, z + direction[1] * distance);
                        green |= isVegetation(bank);
                        hasReed |= isReed(bank);
                        if (bank != null) {
                            plantMask |= RiverEcology.plantMask(bank);
                            wood |= RiverEcology.woody(bank);
                        }
                        if (distance <= 2 && dy >= 0 && dy <= 1 && bank != null && bank.isIn(BARRIERS))
                            edgeBlocked = true;
                    }
                }
                if (edgeBlocked) {
                    barriers++;
                    localBarriers++;
                }
            }
            if (green) vegetation++;
            if (hasReed) reeds++;
            BlockPos p = new BlockPos(x, y, z);
            BlockState bed = loadedBlock(world, x, y - Math.max(1, depth), z);
            RiverForm form = forms.computeIfAbsent(RiverEcology.formKey(p), ignored -> RiverEcology.form(world, p));
            ecologicalCells.add(new RiverSection.WaterCell(
                    p,
                    0,
                    Math.max(1, depth),
                    open,
                    plantMask,
                    wood,
                    localBarriers,
                    bed != null && bed.isOf(Blocks.GRAVEL),
                    world.getTime(),
                    form,
                    intrinsicMask,
                    -1,
                    0));
        }

        HabitatSnapshot finish(WatershedState previous, long time) {
            HabitatMetrics metrics = new HabitatMetrics(
                    TOTAL_COLUMNS,
                    loadedColumns,
                    water,
                    coreWater,
                    openWater,
                    vegetation,
                    barriers,
                    freshwater,
                    river,
                    reeds,
                    RiverEcology.quality(new RiverSection(
                                    new BlockPos(chunkX << 4, 0, chunkZ << 4),
                                    ecologicalCells,
                                    List.of(),
                                    false,
                                    false,
                                    time))
                            / 100.0);
            HabitatScoring.Outcome outcome = HabitatScoring.evaluate(metrics, previous);
            return new HabitatSnapshot(
                    outcome.state(),
                    true,
                    outcome.applicable(),
                    outcome.score(),
                    loadedColumns,
                    water,
                    openWater,
                    vegetation,
                    barriers,
                    metrics.coverage(),
                    time,
                    representativeWater);
        }
    }
}
