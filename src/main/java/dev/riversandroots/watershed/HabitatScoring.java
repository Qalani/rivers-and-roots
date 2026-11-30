package dev.riversandroots.watershed;

/** Pure ecological policy; thresholds intentionally have separate entry/exit bands. */
public final class HabitatScoring {
    private HabitatScoring() {}

    public record Outcome(WatershedState state, double score, boolean applicable) {}

    public static Outcome evaluate(HabitatMetrics metrics, WatershedState previous) {
        if (!metrics.applicable()) {
            // Dry land, oceans and incompletely observed water never acquire a fishing penalty.
            return new Outcome(WatershedState.NORMAL, 0.5, false);
        }
        double open = metrics.openWaterRatio();
        double greenery = metrics.vegetationRatio();
        double barriers = metrics.barrierRatio();
        double score = metrics.measuredEcologyScore() >= 0
                ? Math.clamp(metrics.measuredEcologyScore(), 0, 1)
                : Math.max(0.0, Math.min(1.0, 0.30 * open + 0.70 * greenery - 0.75 * barriers));

        // Filling an entire channel with plants is not a substitute for open water.
        if (open < 0.15 || barriers >= 0.45) {
            return new Outcome(WatershedState.SPARSE, score, true);
        }
        boolean canThrive = open >= 0.35 && barriers < 0.25;
        if (canThrive && (score >= 0.70 || previous == WatershedState.THRIVING && score >= 0.60)) {
            return new Outcome(WatershedState.THRIVING, score, true);
        }
        if (score <= 0.34 || previous == WatershedState.SPARSE && score < 0.44) {
            return new Outcome(WatershedState.SPARSE, score, true);
        }
        return new Outcome(WatershedState.NORMAL, score, true);
    }
}
