package dev.riversandroots.restoration.survey;

import dev.riversandroots.ecology.RiverForm;
import dev.riversandroots.restoration.core.Ecosystem;
import dev.riversandroots.restoration.core.HabitatColumn;
import dev.riversandroots.restoration.core.HabitatSection;
import dev.riversandroots.restoration.core.Observed;
import dev.riversandroots.restoration.river.RiverEcosystem;
import java.util.List;
import net.minecraft.util.math.BlockPos;

/** Immutable evidence from one bounded, connected-water survey. */
public record RiverSection(
        BlockPos seed,
        List<WaterCell> water,
        List<BankCell> banks,
        boolean limited,
        boolean unloadedEdges,
        long surveyedAt,
        boolean capacityLimited,
        int retainedWaterCells,
        int retainedBankCells,
        int missingColumns,
        List<BlockPos> missingTargetPositions)
        implements HabitatSection {
    public RiverSection {
        seed = seed.toImmutable();
        water = List.copyOf(water);
        banks = List.copyOf(banks);
        retainedWaterCells = Math.clamp(retainedWaterCells, 0, water.size());
        retainedBankCells = Math.clamp(retainedBankCells, 0, banks.size());
        missingColumns = Math.max(0, missingColumns);
        missingTargetPositions = missingTargetPositions.stream()
                .limit(16)
                .map(BlockPos::toImmutable)
                .toList();
    }
    /** Compatibility for legacy/synthetic sections that contain only current observations. */
    public RiverSection(
            BlockPos seed,
            List<WaterCell> water,
            List<BankCell> banks,
            boolean limited,
            boolean unloadedEdges,
            long surveyedAt) {
        this(seed, water, banks, limited, unloadedEdges, surveyedAt, false, 0, 0, unloadedEdges ? 1 : 0, List.of());
    }
    /** Plant groups: reeds/rushes, flowers, aquatic plants, and woody bank growth. */
    public static final int REEDS = 1, FLOWERS = 2, AQUATIC = 4, WOODY = 8;
    /** Separate evidence bit; the biodiversity group count always masks with15. */
    public static final int CANOPY = 16;
    /** Position is the uppermost passable water cell; depth excludes a solid waterlogged bed. */
    public record WaterCell(
            BlockPos pos,
            int pathDistance,
            int depth,
            boolean open,
            int plantMask,
            boolean woodyCover,
            int barrierEdges,
            boolean riffleBed,
            long observedAt,
            RiverForm form,
            int intrinsicPlantMask,
            int generatedBaselineQuality,
            int generatedWaterColumns)
            implements HabitatColumn {
        public WaterCell {
            pos = pos.toImmutable();
            form = form == null ? RiverForm.MEADOW : form;
        }

        public WaterCell(
                BlockPos pos,
                int pathDistance,
                int depth,
                boolean open,
                int plantMask,
                boolean woodyCover,
                int barrierEdges,
                boolean riffleBed,
                long observedAt) {
            this(
                    pos,
                    pathDistance,
                    depth,
                    open,
                    plantMask,
                    woodyCover,
                    barrierEdges,
                    riffleBed,
                    observedAt,
                    RiverForm.MEADOW,
                    plantMask,
                    -1,
                    0);
        }

        public WaterCell(
                BlockPos pos,
                int pathDistance,
                int depth,
                boolean open,
                int plantMask,
                boolean woodyCover,
                int barrierEdges,
                boolean riffleBed) {
            this(pos, pathDistance, depth, open, plantMask, woodyCover, barrierEdges, riffleBed, -1);
        }

        @Override
        public int generatedColumns() {
            return generatedWaterColumns;
        }

        public WaterCell observedAt(long time) {
            return new WaterCell(
                    pos,
                    pathDistance,
                    depth,
                    open,
                    plantMask,
                    woodyCover,
                    barrierEdges,
                    riffleBed,
                    time,
                    form,
                    intrinsicPlantMask,
                    generatedBaselineQuality,
                    generatedWaterColumns);
        }

        public WaterCell pathDistance(int distance) {
            return new WaterCell(
                    pos,
                    distance,
                    depth,
                    open,
                    plantMask,
                    woodyCover,
                    barrierEdges,
                    riffleBed,
                    observedAt,
                    form,
                    intrinsicPlantMask,
                    generatedBaselineQuality,
                    generatedWaterColumns);
        }
    }
    /** Position is the exposed bank surface/planting cell, above its supporting ground. */
    public record BankCell(
            BlockPos pos, int plantMask, boolean woodyCover, boolean barrier, boolean plantable, long observedAt)
            implements Observed {
        public BankCell {
            pos = pos.toImmutable();
        }

        public BankCell(BlockPos pos, int plantMask, boolean woodyCover, boolean barrier, boolean plantable) {
            this(pos, plantMask, woodyCover, barrier, plantable, -1);
        }
    }

    @Override
    public Ecosystem ecosystem() {
        return RiverEcosystem.INSTANCE;
    }

    /** Measured water columns. */
    @Override
    public List<WaterCell> columns() {
        return water;
    }

    /** Bank cells inform scoring but are never measured or paid as uplift. */
    @Override
    public List<BankCell> context() {
        return banks;
    }

    @Override
    public int retainedColumns() {
        return retainedWaterCells;
    }

    @Override
    public int maxPathDistance() {
        return water.stream().mapToInt(WaterCell::pathDistance).max().orElse(0);
    }

    public int measuredWaterCount() {
        return water.size();
    }

    @Override
    public long oldestObservedAt() {
        long oldest = surveyedAt;
        for (var c : water) oldest = Math.min(oldest, c.observedAt() < 0 ? surveyedAt : c.observedAt());
        for (var b : banks) oldest = Math.min(oldest, b.observedAt() < 0 ? surveyedAt : b.observedAt());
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
        for (var c : water)
            if (near(c.pos(), anchor, radius)) {
                found = true;
                if (!fresh(c.observedAt(), now, maxAge)) return false;
            }
        for (var b : banks)
            if (near(b.pos(), anchor, radius)) {
                found = true;
                if (!fresh(b.observedAt(), now, maxAge)) return false;
            }
        for (var p : missingTargetPositions) if (near(p, anchor, radius)) return false;
        return found;
    }

    private boolean fresh(long observed, long now, long age) {
        long time = observed < 0 ? surveyedAt : observed;
        return now >= time && now - time <= age;
    }

    private static boolean near(BlockPos a, BlockPos b, int radius) {
        return Math.abs(a.getX() - b.getX()) <= radius && Math.abs(a.getZ() - b.getZ()) <= radius;
    }
}
