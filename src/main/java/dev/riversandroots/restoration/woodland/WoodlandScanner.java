package dev.riversandroots.restoration.woodland;

import static dev.riversandroots.util.Columns.column;
import static dev.riversandroots.util.Columns.columnX;
import static dev.riversandroots.util.Columns.columnZ;

import dev.riversandroots.restoration.core.HabitatScanner;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import org.jetbrains.annotations.Nullable;

/**
 * A bounded woodland survey over the fixed cell lattice. One unit of work reads one cell (at most about 120 block
 * reads), settles one cell of the search, or moves one remembered observation. Only loaded chunks are read; an
 * unloaded chunk is unknown terrain, filled from earlier observations where there are any. No chunk is loaded.
 */
public final class WoodlandScanner implements HabitatScanner {
    /** Where a survey reads its terrain: a loaded world, or generated chunks in a test. */
    public interface Terrain extends WoodlandReader.Access {
        /** The game time that observations are stamped with. */
        long time();

        /** The world's loaded chunks; an unloaded chunk is unknown ground. */
        static Terrain of(ServerWorld world) {
            return new Terrain() {
                @Override
                public @Nullable Chunk chunk(int chunkX, int chunkZ) {
                    return world.getChunkManager().getWorldChunk(chunkX, chunkZ);
                }

                @Override
                public int bottomY() {
                    return world.getBottomY();
                }

                @Override
                public long time() {
                    return world.getTime();
                }
            };
        }
    }

    /** Largest form gap, plus one: slack buckets run from 0 to this. */
    private static final int MAX_SLACK = 17;
    /** A crossing passes at most this many water cells. */
    private static final int CROSSING = 3;
    /** An enclosed clearing closes within this many cells. */
    private static final int CLEARING_CELLS = 256;
    /** Open land within this many lattice steps of the wood is edge context. */
    private static final int EDGE_STEPS = 3;

    private enum Phase {
        CACHE,
        SEED,
        WOOD,
        EDGE,
        CLEARINGS,
        ASSEMBLE,
        DONE
    }

    private sealed interface Probe permits Land, Water, Unknown, Outside {}

    private record Land(WoodlandSection.Cell cell, @Nullable WoodlandForm biomeForm, boolean retained)
            implements Probe {}

    private record Water(WoodlandSection.WaterCell cell) implements Probe {}

    private record Unknown() implements Probe {}

    private record Outside() implements Probe {}

    private static final Probe UNKNOWN = new Unknown(), OUTSIDE = new Outside();

    private final Terrain terrain;
    private final BlockPos anchor;
    private final int range, capacity;
    private final boolean window;
    private final int windowRadius;
    private final Set<Long> footprint = new HashSet<>();
    private final long priorSurveyTime;
    private final Iterator<WoodlandSection.Cell> priorCells;
    private final Iterator<WoodlandSection.EdgeCell> priorEdges;
    private final Iterator<WoodlandSection.WaterCell> priorWater;
    private final Map<Long, WoodlandSection.Cell> rememberedCells = new HashMap<>();
    private final Map<Long, WoodlandSection.EdgeCell> rememberedEdges = new HashMap<>();
    private final Map<Long, WoodlandSection.WaterCell> rememberedWater = new HashMap<>();
    private final Set<Long> priorClearings = new HashSet<>();
    private final ArrayDeque<Long> seedSearch = new ArrayDeque<>();
    private final List<Long> windowSeeds = new ArrayList<>();
    private final Map<Long, Probe> probes = new HashMap<>();
    private final Map<Long, Integer> slack = new HashMap<>();

    @SuppressWarnings("unchecked")
    private final ArrayDeque<Long>[] buckets = new ArrayDeque[MAX_SLACK + 1];

    private final Set<Long> wood = new LinkedHashSet<Long>();
    private final Set<Long> clearings = new HashSet<>();
    private final Map<Long, WoodlandSection.WaterCell> water = new LinkedHashMap<>();
    private final Map<Long, Integer> edgeSteps = new LinkedHashMap<>();
    private final ArrayDeque<Long> edgeQueue = new ArrayDeque<>();
    private final Map<Long, BlockPos> missing = new LinkedHashMap<>();
    private final Map<Long, Optional<WoodlandEcology.GeneratedBaseline>> baselines = new HashMap<>();
    private final Set<Long> open = new HashSet<>();
    private Iterator<Long> woodIterator;
    private Iterator<Long> clearingSeeds;
    private ArrayDeque<Long> fill;
    private Set<Long> filled;
    private boolean fillFailed;
    private final List<WoodlandSection.Cell> finalCells = new ArrayList<>();
    private Phase phase = Phase.CACHE;
    private boolean limited, capacityLimited;
    private int retained, reads;
    private WoodlandSection result;

    /** A full survey of every chunk whose centre lies within {@code range} blocks of the anchor. */
    public WoodlandScanner(
            ServerWorld world,
            BlockPos table,
            @Nullable BlockPos previousSeed,
            int range,
            int capacity,
            @Nullable WoodlandSection retainedSection) {
        this(Terrain.of(world), table, previousSeed, range, capacity, retainedSection);
    }

    /** A full survey read from any terrain, such as generated chunks that are not in a world. */
    public WoodlandScanner(
            Terrain terrain,
            BlockPos table,
            @Nullable BlockPos previousSeed,
            int range,
            int capacity,
            @Nullable WoodlandSection retainedSection) {
        this(terrain, previousSeed == null ? table : previousSeed, range, capacity, retainedSection, false, 0);
        int cx = anchor.getX() >> 4, cz = anchor.getZ() >> 4, reach = (range >> 4) + 1;
        for (int x = cx - reach; x <= cx + reach; x++)
            for (int z = cz - reach; z <= cz + reach; z++) {
                long dx = x * 16L + 8 - anchor.getX(), dz = z * 16L + 8 - anchor.getZ();
                if (dx * dx + dz * dz <= (long) range * range) footprint.add(ChunkPos.toLong(x, z));
            }
        footprint.add(ChunkPos.toLong(cx, cz));
        List<Long> candidates = new ArrayList<>();
        for (int dz = -12; dz <= 12; dz++)
            for (int dx = -12; dx <= 12; dx++)
                if (dx * dx + dz * dz <= 144) candidates.add(cellKey(anchor.getX() + dx, anchor.getZ() + dz));
        candidates.stream()
                .distinct()
                .sorted((a, b) -> Long.compare(distanceSquared(a), distanceSquared(b)))
                .forEach(seedSearch::add);
    }

    /**
     * A small local check: every cell within {@code radius + 3} blocks of {@code center}. The wood is grown from
     * the accepted survey's cells there, so cells already in the wood stay in it while they are still land.
     */
    public static WoodlandScanner forFieldwork(ServerWorld world, BlockPos center, int radius, WoodlandSection base) {
        int reach = Math.clamp(radius, 1, 16) + EDGE_STEPS * 2;
        var scanner = new WoodlandScanner(Terrain.of(world), center, reach * 4, 4096, null, true, reach);
        for (var cell : base.cells())
            if (scanner.inWindow(cell.pos().getX(), cell.pos().getZ())) {
                long key = column(cell.pos());
                scanner.windowSeeds.add(key);
                if (cell.clearing()) scanner.priorClearings.add(key);
            }
        return scanner;
    }

    private WoodlandScanner(
            Terrain terrain,
            BlockPos anchor,
            int range,
            int capacity,
            @Nullable WoodlandSection retainedSection,
            boolean window,
            int windowRadius) {
        this.terrain = terrain;
        this.anchor = new BlockPos(anchor.getX() & ~1, anchor.getY(), anchor.getZ());
        this.range = Math.clamp(range, 8, 256);
        this.capacity = Math.clamp(capacity, 16, 16384);
        this.window = window;
        this.windowRadius = windowRadius;
        for (int i = 0; i <= MAX_SLACK; i++) buckets[i] = new ArrayDeque<>();
        priorSurveyTime = retainedSection == null ? terrain.time() : retainedSection.surveyedAt();
        priorCells = retainedSection == null
                ? java.util.Collections.emptyIterator()
                : retainedSection.cells().iterator();
        priorEdges = retainedSection == null
                ? java.util.Collections.emptyIterator()
                : retainedSection.edges().iterator();
        priorWater = retainedSection == null
                ? java.util.Collections.emptyIterator()
                : retainedSection.water().iterator();
        if (retainedSection != null)
            for (var c : retainedSection.cells()) if (c.clearing()) priorClearings.add(column(c.pos()));
    }

    private static long cellKey(int x, int z) {
        return column(x & ~1, z);
    }

    private long distanceSquared(long key) {
        long dx = columnX(key) - anchor.getX(), dz = columnZ(key) - anchor.getZ();
        return dx * dx + dz * dz;
    }

    private boolean inWindow(int x, int z) {
        return Math.abs(x - anchor.getX()) <= windowRadius && Math.abs(z - anchor.getZ()) <= windowRadius;
    }

    private boolean inside(long key) {
        int x = columnX(key), z = columnZ(key);
        return window ? inWindow(x, z) : footprint.contains(ChunkPos.toLong(x >> 4, z >> 4));
    }

    @Override
    public int step(int budget) {
        int used = 0, allowed = Math.clamp(budget, 0, 256);
        while (phase != Phase.DONE && used < allowed) {
            // Every terrain read of a cell is one unit, on top of the search step that asked for it.
            used += reads;
            reads = 0;
            switch (phase) {
                case CACHE -> {
                    used++;
                    if (priorCells.hasNext()) {
                        var c = priorCells.next();
                        if (c.observedAt() < 0) c = c.withObservedAt(priorSurveyTime);
                        rememberedCells.put(column(c.pos()), c);
                    } else if (priorEdges.hasNext()) {
                        var e = priorEdges.next();
                        if (e.observedAt() < 0)
                            e = new WoodlandSection.EdgeCell(e.pos(), e.scrub(), e.barrier(), priorSurveyTime);
                        rememberedEdges.put(column(e.pos()), e);
                    } else if (priorWater.hasNext()) {
                        var w = priorWater.next();
                        if (w.observedAt() < 0) w = new WoodlandSection.WaterCell(w.pos(), priorSurveyTime);
                        rememberedWater.put(column(w.pos()), w);
                    } else phase = Phase.SEED;
                }
                case SEED -> {
                    used++;
                    if (window) {
                        for (long key : windowSeeds) if (probe(key) instanceof Land land) offer(key, land, 0);
                        phase = Phase.WOOD;
                        continue;
                    }
                    Long key = seedSearch.poll();
                    if (key == null) {
                        startAssembly();
                        continue;
                    }
                    if (probe(key) instanceof Land land && land.cell().hasCanopy()) {
                        offer(key, land, -1);
                        seedSearch.clear();
                        phase = Phase.WOOD;
                    }
                }
                case WOOD -> {
                    used++;
                    Long key = pollBucket();
                    if (key == null) {
                        woodIterator = new ArrayList<>(wood).iterator();
                        phase = Phase.EDGE;
                        continue;
                    }
                    if (wood.contains(key)) continue;
                    if (wood.size() >= capacity) {
                        capacityLimited = true;
                        continue;
                    }
                    wood.add(key);
                    int s = slack.get(key), x = columnX(key), z = columnZ(key);
                    for (int[] d : WoodlandEcology.LATTICE) {
                        long next = column(x + d[0], z + d[1]);
                        Probe probe = probe(next);
                        int cost = Math.abs(d[0]) + Math.abs(d[1]);
                        if (probe instanceof Water) {
                            // Cross a stream of up to three water cells; the far bank is reached as if adjacent.
                            for (int step = 2; step <= CROSSING + 1; step++) {
                                long beyond = column(x + d[0] * step, z + d[1] * step);
                                Probe far = probe(beyond);
                                if (far instanceof Water) continue;
                                if (far instanceof Land land) offer(beyond, land, s - cost);
                                break;
                            }
                        } else if (probe instanceof Land land) offer(next, land, s - cost);
                    }
                }
                case EDGE -> {
                    used++;
                    if (woodIterator.hasNext()) {
                        long key = woodIterator.next();
                        int x = columnX(key), z = columnZ(key);
                        for (int[] d : WoodlandEcology.LATTICE) {
                            long next = column(x + d[0], z + d[1]);
                            if (!wood.contains(next) && !edgeSteps.containsKey(next)) {
                                edgeSteps.put(next, 1);
                                edgeQueue.add(next);
                            }
                        }
                        continue;
                    }
                    Long key = edgeQueue.poll();
                    if (key == null) {
                        clearingSeeds = new ArrayList<>(edgeSteps.keySet()).iterator();
                        phase = window ? Phase.ASSEMBLE : Phase.CLEARINGS;
                        if (window) startAssembly();
                        continue;
                    }
                    int steps = edgeSteps.get(key);
                    if (!(probe(key) instanceof Land) || steps >= EDGE_STEPS) continue;
                    int x = columnX(key), z = columnZ(key);
                    for (int[] d : WoodlandEcology.LATTICE) {
                        long next = column(x + d[0], z + d[1]);
                        if (wood.contains(next) || edgeSteps.containsKey(next)) continue;
                        edgeSteps.put(next, steps + 1);
                        edgeQueue.add(next);
                    }
                }
                case CLEARINGS -> {
                    used++;
                    if (fill == null) {
                        if (!clearingSeeds.hasNext()) {
                            startAssembly();
                            continue;
                        }
                        long seed = clearingSeeds.next();
                        if (open.contains(seed) || clearings.contains(seed) || !(probe(seed) instanceof Land)) continue;
                        fill = new ArrayDeque<>();
                        filled = new LinkedHashSet<>();
                        fillFailed = false;
                        fill.add(seed);
                        filled.add(seed);
                        continue;
                    }
                    Long key = fill.poll();
                    if (key == null || fillFailed) {
                        if (fillFailed) open.addAll(filled);
                        else {
                            clearings.addAll(filled);
                            wood.addAll(filled);
                        }
                        fill = null;
                        continue;
                    }
                    int x = columnX(key), z = columnZ(key);
                    for (int[] d : WoodlandEcology.LATTICE) {
                        long next = column(x + d[0], z + d[1]);
                        if (wood.contains(next) || filled.contains(next)) continue;
                        Probe probe = probe(next);
                        if (probe instanceof Water) continue;
                        if (!(probe instanceof Land) || open.contains(next) || filled.size() >= CLEARING_CELLS) {
                            fillFailed = true;
                            break;
                        }
                        filled.add(next);
                        fill.add(next);
                    }
                }
                case ASSEMBLE -> {
                    used++;
                    if (woodIterator.hasNext()) {
                        long key = woodIterator.next();
                        if (probe(key) instanceof Land land) finalCells.add(place(key, land));
                    } else finish();
                }
                default -> throw new IllegalStateException("Unknown woodland scan phase");
            }
        }
        used += reads;
        reads = 0;
        return used;
    }

    private void startAssembly() {
        woodIterator = new ArrayList<>(wood).iterator();
        phase = Phase.ASSEMBLE;
    }

    /** Offers a land cell to the search: canopy restarts the slack at its form's gap. */
    private void offer(long key, Land land, int inherited) {
        if (wood.contains(key)) return;
        int s = land.cell().hasCanopy() ? gap(land) : inherited;
        if (s < 0 || slack.getOrDefault(key, -1) >= s) return;
        slack.put(key, s);
        buckets[Math.min(MAX_SLACK, s)].add(key);
    }

    private int gap(Land land) {
        return (land.biomeForm() == null ? WoodlandForms.fallback() : land.biomeForm()).connectionGap();
    }

    @Nullable
    private Long pollBucket() {
        for (int s = MAX_SLACK; s >= 0; s--) {
            Long key = buckets[s].poll();
            if (key != null) {
                if (slack.getOrDefault(key, -1) != s) {
                    s++;
                    continue;
                }
                return key;
            }
        }
        return null;
    }

    private Probe probe(long key) {
        Probe known = probes.get(key);
        if (known != null) return known;
        reads++;
        Probe probe = read(key);
        probes.put(key, probe);
        return probe;
    }

    private Probe read(long key) {
        int x = columnX(key), z = columnZ(key);
        if (!inside(key)) {
            limited = true;
            return OUTSIDE;
        }
        Chunk chunk = terrain.chunk(x >> 4, z >> 4);
        if (chunk == null) {
            var cell = rememberedCells.get(key);
            if (cell != null) return new Land(cell, cell.eligible() ? cell.form() : null, true);
            var edge = rememberedEdges.get(key);
            if (edge != null)
                return new Land(
                        new WoodlandSection.Cell(
                                edge.pos(),
                                0,
                                WoodlandForms.fallback(),
                                0,
                                "",
                                0,
                                false,
                                0,
                                false,
                                0,
                                false,
                                edge.barrier(),
                                edge.scrub(),
                                false,
                                false,
                                -1,
                                0,
                                edge.observedAt()),
                        null,
                        true);
            var wet = rememberedWater.get(key);
            if (wet != null) return new Water(wet);
            missing.putIfAbsent(key, new BlockPos(x, anchor.getY(), z));
            return UNKNOWN;
        }
        var reading = WoodlandReader.read(terrain, x, z);
        if (reading == null) return UNKNOWN;
        long now = terrain.time();
        if (reading.water()) return new Water(new WoodlandSection.WaterCell(new BlockPos(x, reading.y(), z), now));
        var form = WoodlandForms.classify(reading.biome()).orElse(null);
        var generated = baselines.computeIfAbsent(
                ChunkPos.toLong(x >> 4, z >> 4), ignored -> WoodlandEcology.generatedBaseline(chunk));
        boolean eligible = generated.map(g -> g.contains(x, z)).orElse(form != null);
        var cell = WoodlandEcology.cell(
                new BlockPos(x, reading.y(), z),
                0,
                form == null ? WoodlandForms.fallback() : form,
                reading,
                false,
                eligible,
                generated.map(WoodlandEcology.GeneratedBaseline::quality).orElse(-1),
                generated.map(WoodlandEcology.GeneratedBaseline::cells).orElse(0),
                now);
        return new Land(cell, form, false);
    }

    private WoodlandSection.Cell place(long key, Land land) {
        if (land.retained()) retained++;
        var cell = land.cell();
        int distance = (int) Math.round(Math.sqrt(distanceSquared(key)));
        boolean clearing = clearings.contains(key) || window && priorClearings.contains(key) && !cell.hasCanopy();
        return cell.withPlacement(distance, cell.form(), clearing);
    }

    private void finish() {
        // Cells on land whose biome is not woodland take the wood's dominant form; they are scored, never paid.
        List<WoodlandForm> classified = new ArrayList<>();
        for (var cell : finalCells)
            if (probes.get(column(cell.pos())) instanceof Land land && land.biomeForm() != null)
                classified.add(land.biomeForm());
        WoodlandForm dominant = WoodlandEcology.dominant(classified);
        List<WoodlandSection.Cell> cells = new ArrayList<>(finalCells.size());
        for (var cell : finalCells) {
            boolean classifiedCell = probes.get(column(cell.pos())) instanceof Land land && land.biomeForm() != null;
            cells.add(classifiedCell ? cell : cell.withPlacement(cell.distance(), dominant, cell.clearing()));
        }
        List<WoodlandSection.EdgeCell> edges = new ArrayList<>();
        for (long key : edgeSteps.keySet()) {
            if (wood.contains(key)) continue;
            if (probe(key) instanceof Land land) {
                var c = land.cell();
                edges.add(new WoodlandSection.EdgeCell(c.pos(), c.scrub(), c.barrier(), c.observedAt()));
            } else if (probe(key) instanceof Water w) water.putIfAbsent(key, w.cell());
        }
        for (var entry : probes.entrySet())
            if (entry.getValue() instanceof Water w && nearWood(entry.getKey()))
                water.putIfAbsent(entry.getKey(), w.cell());
        List<BlockPos> targets = new ArrayList<>();
        Set<Long> targetChunks = new HashSet<>();
        for (var pos : missing.values())
            if (targets.size() < 16 && targetChunks.add(ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4)))
                targets.add(pos);
        BlockPos seed = window
                ? anchor
                : new BlockPos(anchor.getX(), cells.isEmpty() ? anchor.getY() : seedY(cells), anchor.getZ());
        result = new WoodlandSection(
                seed,
                cells,
                edges,
                new ArrayList<>(water.values()),
                limited,
                !missing.isEmpty(),
                terrain.time(),
                capacityLimited,
                retained,
                missing.size(),
                targets);
        phase = Phase.DONE;
    }

    private int seedY(List<WoodlandSection.Cell> cells) {
        var nearest = cells.stream()
                .min((a, b) -> Long.compare(distanceSquared(column(a.pos())), distanceSquared(column(b.pos()))))
                .orElseThrow();
        return nearest.pos().getY();
    }

    private boolean nearWood(long key) {
        int x = columnX(key), z = columnZ(key);
        for (int[] d : WoodlandEcology.LATTICE) if (wood.contains(column(x + d[0], z + d[1]))) return true;
        return false;
    }

    @Override
    public boolean isDone() {
        return phase == Phase.DONE;
    }

    @Override
    public WoodlandSection result() {
        if (!isDone()) throw new IllegalStateException("Woodland survey is still running");
        return result;
    }

    @Override
    public String phaseName() {
        return phase.name().toLowerCase(Locale.ROOT);
    }
}
