package dev.riversandroots.restoration.woodland;

import dev.riversandroots.restoration.core.Ecosystem;
import dev.riversandroots.restoration.core.HabitatColumn;
import dev.riversandroots.restoration.core.HabitatSection;
import dev.riversandroots.restoration.core.Observed;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.math.BlockPos;

/**
 * Immutable evidence from one bounded woodland survey. Cells hold only their own evidence; influence, veteran cover
 * and edges are derived from the cell set when scored, so clipping a section is a filter.
 */
public record WoodlandSection(
        BlockPos seed,
        List<Cell> cells,
        List<EdgeCell> edges,
        List<WaterCell> water,
        boolean limited,
        boolean unloadedEdges,
        long surveyedAt,
        boolean capacityLimited,
        int retainedCells,
        int missingColumns,
        List<BlockPos> missingTargetPositions)
        implements HabitatSection {
    /** Understorey types. */
    public static final int AZALEA = 1, BERRY = 2, BUSH = 4, OTHER_SHRUB = 8;
    /** Field-layer types. */
    public static final int FERN = 1, FLOWER = 2, GRASS = 4;
    /** Dead-wood kinds; only the first three count as kinds for variety. */
    public static final int FALLEN = 1, SNAG = 2, FUNGI = 4, OTHER_DEAD = 8;

    public WoodlandSection {
        seed = seed.toImmutable();
        cells = List.copyOf(cells);
        edges = List.copyOf(edges);
        water = List.copyOf(water);
        retainedCells = Math.clamp(retainedCells, 0, cells.size());
        missingColumns = Math.max(0, missingColumns);
        missingTargetPositions = missingTargetPositions.stream()
                .limit(16)
                .map(BlockPos::toImmutable)
                .toList();
    }

    /** A synthetic or clipped section with no survey bookkeeping. */
    public WoodlandSection(
            BlockPos seed, List<Cell> cells, List<EdgeCell> edges, List<WaterCell> water, long surveyedAt) {
        this(seed, cells, edges, water, false, false, surveyedAt, false, 0, 0, List.of());
    }

    /**
     * One cell: the block columns (x, z) and (x + 1, z) with an even x, which never straddle a chunk boundary.
     *
     * @param pos the cell's even column, just above its ground (or at the water surface for water context)
     * @param distance blocks from the survey anchor
     * @param canopy leaf blocks in the sample column's canopy, or 0 when it has no canopy
     * @param species the sample column's canopy species, or empty
     * @param understorey {@link #AZALEA}, {@link #BERRY}, {@link #BUSH} and {@link #OTHER_SHRUB} bits
     * @param field {@link #FERN}, {@link #FLOWER} and {@link #GRASS} bits
     * @param deadWood {@link #FALLEN}, {@link #SNAG}, {@link #FUNGI} and {@link #OTHER_DEAD} bits
     * @param veteran a 2-by-2 trunk, or a trunk at least 11 logs tall, stands in the cell
     * @param clearing the cell joined the wood as part of an enclosed clearing
     * @param eligible the cell can register uplift: it is in its chunk's generated woodland mask, or, without one,
     *     its biome maps to a woodland form
     * @param generatedBaselineQuality the chunk's generated woodland quality, or -1 without one
     * @param generatedColumns the cells in the chunk's generated woodland mask
     */
    public record Cell(
            BlockPos pos,
            int distance,
            WoodlandForm form,
            int canopy,
            String species,
            int understorey,
            boolean sapling,
            int field,
            boolean groundLayer,
            int deadWood,
            boolean veteran,
            boolean barrier,
            boolean scrub,
            boolean clearing,
            boolean eligible,
            int generatedBaselineQuality,
            int generatedColumns,
            long observedAt)
            implements HabitatColumn {
        public Cell {
            pos = pos.toImmutable();
            species = species == null ? "" : species;
        }

        public boolean hasCanopy() {
            return canopy > 0;
        }

        public Cell withObservedAt(long time) {
            return new Cell(
                    pos,
                    distance,
                    form,
                    canopy,
                    species,
                    understorey,
                    sapling,
                    field,
                    groundLayer,
                    deadWood,
                    veteran,
                    barrier,
                    scrub,
                    clearing,
                    eligible,
                    generatedBaselineQuality,
                    generatedColumns,
                    time);
        }

        public Cell withPlacement(int distance, WoodlandForm form, boolean clearing) {
            return new Cell(
                    pos,
                    distance,
                    form,
                    canopy,
                    species,
                    understorey,
                    sapling,
                    field,
                    groundLayer,
                    deadWood,
                    veteran,
                    barrier,
                    scrub,
                    clearing,
                    eligible,
                    generatedBaselineQuality,
                    generatedColumns,
                    observedAt);
        }

        @Override
        public List<BlockPos> columnsCovered() {
            return List.of(pos, pos.east());
        }
    }

    /** Observed open land near the wood; a footprint, range or unknown-terrain boundary is never an edge. */
    public record EdgeCell(BlockPos pos, boolean scrub, boolean barrier, long observedAt) implements Observed {
        public EdgeCell {
            pos = pos.toImmutable();
        }
    }

    /** A water surface: context for streams and crossings, never woodland. */
    public record WaterCell(BlockPos pos, long observedAt) implements Observed {
        public WaterCell {
            pos = pos.toImmutable();
        }
    }

    @Override
    public Ecosystem ecosystem() {
        return WoodlandEcosystem.INSTANCE;
    }

    @Override
    public List<Cell> columns() {
        return cells;
    }

    @Override
    public List<Observed> context() {
        List<Observed> context = new ArrayList<>(edges.size() + water.size());
        context.addAll(edges);
        context.addAll(water);
        return context;
    }

    @Override
    public int retainedColumns() {
        return retainedCells;
    }

    @Override
    public int maxPathDistance() {
        return cells.stream().mapToInt(Cell::distance).max().orElse(0);
    }

    @Override
    public long oldestObservedAt() {
        long oldest = surveyedAt;
        for (var c : cells) oldest = Math.min(oldest, time(c.observedAt()));
        for (var e : edges) oldest = Math.min(oldest, time(e.observedAt()));
        for (var w : water) oldest = Math.min(oldest, time(w.observedAt()));
        return oldest;
    }

    @Override
    public long maxObservationAge(long now) {
        long oldest = oldestObservedAt();
        return now < oldest ? Long.MAX_VALUE : now - oldest;
    }

    @Override
    public boolean isFreshAt(BlockPos anchor, int radius, long now, long maxAge) {
        boolean found = false;
        for (var c : cells)
            if (near(c.pos(), anchor, radius)) {
                found = true;
                if (!fresh(c.observedAt(), now, maxAge)) return false;
            }
        for (var e : edges)
            if (near(e.pos(), anchor, radius)) {
                found = true;
                if (!fresh(e.observedAt(), now, maxAge)) return false;
            }
        for (var p : missingTargetPositions) if (near(p, anchor, radius)) return false;
        return found;
    }

    private long time(long observed) {
        return observed < 0 ? surveyedAt : observed;
    }

    private boolean fresh(long observed, long now, long age) {
        long time = time(observed);
        return now >= time && now - time <= age;
    }

    private static boolean near(BlockPos a, BlockPos b, int radius) {
        return Math.abs(a.getX() - b.getX()) <= radius && Math.abs(a.getZ() - b.getZ()) <= radius;
    }
}
