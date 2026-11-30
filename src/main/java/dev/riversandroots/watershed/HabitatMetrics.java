package dev.riversandroots.watershed;

/**
 * Counts from a spatial sample. A vegetation sample is a WATER column with
 * plants within three blocks of its water surface, not arbitrary greenery
 * elsewhere in the chunk. Barrier edges have four possible directions per
 * water sample. Kept independent of Minecraft so the policy is testable.
 */
public record HabitatMetrics(
        int totalColumns,
        int loadedColumns,
        int waterSamples,
        int coreWaterSamples,
        int openWaterSamples,
        int vegetationSamples,
        int barrierEdges,
        int freshwaterSamples,
        int riverSamples,
        int reedSamples,
        double measuredEcologyScore) {
    public HabitatMetrics(
            int totalColumns,
            int loadedColumns,
            int waterSamples,
            int coreWaterSamples,
            int openWaterSamples,
            int vegetationSamples,
            int barrierEdges,
            int freshwaterSamples,
            int riverSamples,
            int reedSamples) {
        this(
                totalColumns,
                loadedColumns,
                waterSamples,
                coreWaterSamples,
                openWaterSamples,
                vegetationSamples,
                barrierEdges,
                freshwaterSamples,
                riverSamples,
                reedSamples,
                -1);
    }

    public double coverage() {
        return totalColumns <= 0 ? 0.0 : clamp((double) loadedColumns / totalColumns);
    }

    public double openWaterRatio() {
        return waterSamples <= 0 ? 0.0 : clamp((double) openWaterSamples / waterSamples);
    }

    public double vegetationRatio() {
        return waterSamples <= 0 ? 0.0 : clamp((double) vegetationSamples / waterSamples);
    }

    public double barrierRatio() {
        return waterSamples <= 0 ? 0.0 : clamp((double) barrierEdges / (4.0 * waterSamples));
    }

    public boolean applicable() {
        return totalColumns > 0
                && loadedColumns >= 0
                && coverage() >= 0.5
                && waterSamples >= 8
                && coreWaterSamples >= 4
                && freshwaterSamples >= waterSamples * 0.6
                && (riverSamples > 0 || reedSamples > 0 || waterSamples >= 12);
    }

    private static double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
