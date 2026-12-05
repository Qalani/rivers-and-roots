package dev.riversandroots.restoration.river;

import static dev.riversandroots.util.Columns.column;

import dev.riversandroots.restoration.core.FieldOverlay;
import dev.riversandroots.restoration.core.HabitatScanner;
import dev.riversandroots.restoration.core.HabitatSection;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/** Water and bank observations from local river checks, merged over a table's accepted river survey. */
final class RiverFieldOverlay implements FieldOverlay {
    private record Observation(
            @Nullable RiverSection.WaterCell water, @Nullable RiverSection.BankCell bank, long time) {}

    private final Map<Long, RiverSection.WaterCell> water = new LinkedHashMap<>();
    private final Map<Long, RiverSection.BankCell> banks = new LinkedHashMap<>();
    private final Map<Long, Observation> observations = new LinkedHashMap<>();
    private RiverSection base;

    @Override
    public void clearObservations() {
        observations.clear();
    }

    @Override
    public void reset(@Nullable HabitatSection section, long acceptedScanDuration) {
        base = (RiverSection) section;
        water.clear();
        banks.clear();
        if (base == null) return;
        for (var cell : base.water()) water.put(column(cell.pos()), cell);
        for (var bank : base.banks()) banks.put(column(bank.pos()), bank);
        // A large in-flight survey may finish after a newer local observation.
        // Do not let its older column samples roll the visible count backwards.
        observations.entrySet().removeIf(e -> {
            var observation = e.getValue();
            var cell = water.get(e.getKey());
            var bank = banks.get(e.getKey());
            long sampled = Math.max(
                    cell == null ? Long.MIN_VALUE : observed(cell.observedAt(), base),
                    bank == null ? Long.MIN_VALUE : observed(bank.observedAt(), base));
            if (sampled >= observation.time || base.surveyedAt() - acceptedScanDuration > observation.time) {
                return true;
            }
            apply(e.getKey(), observation);
            return false;
        });
    }

    private void apply(long key, Observation observation) {
        if (observation.water == null) water.remove(key);
        else water.put(key, observation.water);
        if (observation.bank == null) banks.remove(key);
        else banks.put(key, observation.bank);
    }

    @Override
    public HabitatSection display() {
        return new RiverSection(
                base.seed(),
                new ArrayList<>(water.values()),
                new ArrayList<>(banks.values()),
                base.limited(),
                base.unloadedEdges(),
                base.surveyedAt(),
                base.capacityLimited(),
                0,
                0,
                base.missingColumns(),
                base.missingTargetPositions());
    }

    @Override
    public HabitatScanner scanner(ServerWorld world, BlockPos center, int radius) {
        List<BlockPos> entrances = new ArrayList<>();
        for (int x = center.getX() - radius - 3; x <= center.getX() + radius + 3; x++)
            for (int z = center.getZ() - radius - 3; z <= center.getZ() + radius + 3; z++) {
                var cell = water.get(column(x, z));
                if (cell != null) entrances.add(cell.pos());
            }
        // Excavating every old water cell must not permanently lose its entrances.
        // Saved physical river positions remain candidates on the next local check.
        if (entrances.isEmpty())
            for (var cell : base.water()) if (near(cell.pos(), center, radius + 3)) entrances.add(cell.pos());
        return ConnectedRiverScanner.forFieldwork(world, center, radius, entrances);
    }

    @Override
    public Merge merge(ServerWorld world, HabitatSection fresh, BlockPos center, int radius, long now) {
        var result = (RiverSection) fresh;
        Map<Long, RiverSection.WaterCell> freshWater = new HashMap<>();
        Map<Long, RiverSection.BankCell> freshBanks = new HashMap<>();
        result.water().forEach(c -> freshWater.put(column(c.pos()), c));
        result.banks().forEach(b -> freshBanks.put(column(b.pos()), b));
        boolean loaded = true, changed = false;
        for (int x = center.getX() - radius; x <= center.getX() + radius; x++)
            for (int z = center.getZ() - radius; z <= center.getZ() + radius; z++) {
                if (world.getChunkManager().getWorldChunk(x >> 4, z >> 4) == null) {
                    loaded = false;
                    continue;
                }
                long key = column(x, z);
                var cell = freshWater.get(key);
                var bank = freshBanks.get(key);
                if (cell == null && bank == null && !water.containsKey(key) && !banks.containsKey(key)) continue;
                changed |= !sameHabitat(water.get(key), cell) || !sameHabitat(banks.get(key), bank);
                // The outer context ring is intentionally not applied: its own context
                // may lie outside this small survey. Inner columns have all three neighbours.
                Observation observation = new Observation(cell, bank, now);
                apply(key, observation);
                observations.put(key, observation);
            }
        while (observations.size() > 8192)
            observations.remove(observations.keySet().iterator().next());
        return new Merge(loaded, changed);
    }

    private static long observed(long time, RiverSection section) {
        return time < 0 ? section.surveyedAt() : time;
    }

    private static boolean sameHabitat(@Nullable RiverSection.WaterCell a, @Nullable RiverSection.WaterCell b) {
        if (a == null || b == null) return a == b;
        return a.pos().equals(b.pos())
                && a.depth() == b.depth()
                && a.open() == b.open()
                && a.plantMask() == b.plantMask()
                && a.woodyCover() == b.woodyCover()
                && a.barrierEdges() == b.barrierEdges()
                && a.riffleBed() == b.riffleBed()
                && a.form() == b.form()
                && a.intrinsicPlantMask() == b.intrinsicPlantMask();
    }

    private static boolean sameHabitat(@Nullable RiverSection.BankCell a, @Nullable RiverSection.BankCell b) {
        if (a == null || b == null) return a == b;
        return a.pos().equals(b.pos())
                && a.plantMask() == b.plantMask()
                && a.woodyCover() == b.woodyCover()
                && a.barrier() == b.barrier()
                && a.plantable() == b.plantable();
    }

    private static boolean near(BlockPos a, BlockPos b, int radius) {
        return Math.abs(a.getX() - b.getX()) <= radius && Math.abs(a.getZ() - b.getZ()) <= radius;
    }
}
