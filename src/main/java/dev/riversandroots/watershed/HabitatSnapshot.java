package dev.riversandroots.watershed;

/** A completed, cached scan. representativeWater is a packed BlockPos or Long.MIN_VALUE. */
public record HabitatSnapshot(
        WatershedState state,
        boolean assessed,
        boolean applicable,
        double score,
        int sampledColumns,
        int waterSamples,
        int openWaterSamples,
        int vegetationSamples,
        int barrierSamples,
        double coverage,
        long assessedAt,
        long representativeWater) {

    public static HabitatSnapshot unknown() {
        return new HabitatSnapshot(WatershedState.NORMAL, false, false, 0.5,
                0, 0, 0, 0, 0, 0.0, -1L, Long.MIN_VALUE);
    }

    public boolean isStale(long worldTime, int interval) {
        long age = worldTime - assessedAt;
        return !assessed || age < 0 || age >= interval;
    }
}
