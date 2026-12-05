package dev.riversandroots.restoration.woodland;

import static dev.riversandroots.util.Columns.column;

import dev.riversandroots.restoration.core.FieldOverlay;
import dev.riversandroots.restoration.core.HabitatScanner;
import dev.riversandroots.restoration.core.HabitatSection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/** Woodland cell, edge and water observations from local checks, merged over a table's accepted woodland survey. */
final class WoodlandFieldOverlay implements FieldOverlay {
    private record Observation(
            @Nullable WoodlandSection.Cell cell,
            @Nullable WoodlandSection.EdgeCell edge,
            @Nullable WoodlandSection.WaterCell water,
            long time) {}

    private final Map<Long, WoodlandSection.Cell> cells = new LinkedHashMap<>();
    private final Map<Long, WoodlandSection.EdgeCell> edges = new LinkedHashMap<>();
    private final Map<Long, WoodlandSection.WaterCell> water = new LinkedHashMap<>();
    private final Map<Long, Observation> observations = new LinkedHashMap<>();
    private WoodlandSection base;

    @Override
    public void clearObservations() {
        observations.clear();
    }

    @Override
    public void reset(@Nullable HabitatSection section, long acceptedScanDuration) {
        base = (WoodlandSection) section;
        cells.clear();
        edges.clear();
        water.clear();
        if (base == null) return;
        for (var c : base.cells()) cells.put(column(c.pos()), c);
        for (var e : base.edges()) edges.put(column(e.pos()), e);
        for (var w : base.water()) water.put(column(w.pos()), w);
        // A survey that finishes after a newer local observation must not roll the visible count back.
        observations.entrySet().removeIf(entry -> {
            var observation = entry.getValue();
            long key = entry.getKey();
            long sampled = Math.max(
                    time(
                            cells.get(key) == null
                                    ? Long.MIN_VALUE
                                    : cells.get(key).observedAt()),
                    time(
                            edges.get(key) == null
                                    ? Long.MIN_VALUE
                                    : edges.get(key).observedAt()));
            if (sampled >= observation.time || base.surveyedAt() - acceptedScanDuration > observation.time) return true;
            apply(key, observation);
            return false;
        });
    }

    private long time(long observed) {
        return observed == Long.MIN_VALUE ? observed : observed < 0 ? base.surveyedAt() : observed;
    }

    private void apply(long key, Observation observation) {
        if (observation.cell == null) cells.remove(key);
        else cells.put(key, observation.cell);
        if (observation.edge == null) edges.remove(key);
        else edges.put(key, observation.edge);
        if (observation.water == null) water.remove(key);
        else water.put(key, observation.water);
    }

    @Override
    public HabitatSection display() {
        return new WoodlandSection(
                base.seed(),
                new ArrayList<>(cells.values()),
                new ArrayList<>(edges.values()),
                new ArrayList<>(water.values()),
                base.limited(),
                base.unloadedEdges(),
                base.surveyedAt(),
                base.capacityLimited(),
                0,
                base.missingColumns(),
                base.missingTargetPositions());
    }

    @Override
    public HabitatScanner scanner(ServerWorld world, BlockPos center, int radius) {
        return WoodlandScanner.forFieldwork(world, center, radius, (WoodlandSection) display());
    }

    @Override
    public Merge merge(ServerWorld world, HabitatSection fresh, BlockPos center, int radius, long now) {
        var result = (WoodlandSection) fresh;
        Map<Long, WoodlandSection.Cell> freshCells = new HashMap<>();
        Map<Long, WoodlandSection.EdgeCell> freshEdges = new HashMap<>();
        Map<Long, WoodlandSection.WaterCell> freshWater = new HashMap<>();
        result.cells().forEach(c -> freshCells.put(column(c.pos()), c));
        result.edges().forEach(e -> freshEdges.put(column(e.pos()), e));
        result.water().forEach(w -> freshWater.put(column(w.pos()), w));
        boolean loaded = true, changed = false;
        // Only the inner square is applied: its cells have their full edge context inside the local check.
        for (int z = center.getZ() - radius; z <= center.getZ() + radius; z++)
            for (int x = (center.getX() - radius) & ~1; x <= center.getX() + radius; x += 2) {
                if (world.getChunkManager().getWorldChunk(x >> 4, z >> 4) == null) {
                    loaded = false;
                    continue;
                }
                long key = column(x, z);
                var cell = freshCells.get(key);
                var edge = freshEdges.get(key);
                var wet = freshWater.get(key);
                if (cell == null && edge == null && wet == null && !cells.containsKey(key) && !edges.containsKey(key))
                    continue;
                if (cell != null) {
                    var old = cells.get(key);
                    int distance = old != null
                            ? old.distance()
                            : (int) Math.round(Math.sqrt(WoodlandPlanner.horizontal(cell.pos(), base.seed())));
                    cell = cell.withPlacement(
                            distance,
                            cell.form(),
                            cell.clearing() || old != null && old.clearing() && !cell.hasCanopy());
                }
                changed |=
                        !sameCell(cells.get(key), cell) || !Objects.equals(stripTime(edges.get(key)), stripTime(edge));
                Observation observation = new Observation(cell, edge, wet, now);
                apply(key, observation);
                observations.put(key, observation);
            }
        while (observations.size() > 8192)
            observations.remove(observations.keySet().iterator().next());
        return new Merge(loaded, changed);
    }

    @Nullable
    private static WoodlandSection.EdgeCell stripTime(@Nullable WoodlandSection.EdgeCell e) {
        return e == null ? null : new WoodlandSection.EdgeCell(e.pos(), e.scrub(), e.barrier(), 0);
    }

    private static boolean sameCell(@Nullable WoodlandSection.Cell a, @Nullable WoodlandSection.Cell b) {
        if (a == null || b == null) return a == b;
        return a.pos().equals(b.pos())
                && a.form().id().equals(b.form().id())
                && a.canopy() == b.canopy()
                && a.species().equals(b.species())
                && a.understorey() == b.understorey()
                && a.sapling() == b.sapling()
                && a.field() == b.field()
                && a.groundLayer() == b.groundLayer()
                && a.deadWood() == b.deadWood()
                && a.veteran() == b.veteran()
                && a.barrier() == b.barrier()
                && a.scrub() == b.scrub()
                && a.clearing() == b.clearing();
    }
}
