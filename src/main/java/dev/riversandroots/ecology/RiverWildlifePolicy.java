package dev.riversandroots.ecology;

/** Continuous habitat policy for the locally capped addition to vanilla fish spawning. */
public final class RiverWildlifePolicy {
    private RiverWildlifePolicy() { }

    public static double quality(double score) {
        return Double.isFinite(score) ? Math.clamp(score, 0.0, 1.0) : 0.0;
    }

    /** At the default maximum of twelve: 2 at zero quality, 7 at fifty, 12 at one hundred. */
    public static int fishCapacity(double score, int configuredMaximum) {
        int maximum = Math.clamp(configuredMaximum, 0, 24);
        if (maximum == 0) return 0;
        return Math.clamp((int) Math.round(maximum * (1.0 / 6.0 + quality(score) * 5.0 / 6.0)), 1, maximum);
    }

    /** The replenishment chance also rises continuously; it does not change vanilla mob caps. */
    public static double replenishmentChance(double score) {
        return .12 + .78 * quality(score);
    }

    public static int schoolSize(double score, int population, int configuredMaximum) {
        int vacancies = Math.max(0, fishCapacity(score, configuredMaximum) - Math.max(0, population));
        return Math.min(vacancies, quality(score) >= .75 ? 2 : 1);
    }

    public static double heronInterest(double score) {
        return quality(score) < .60 ? 0 : (quality(score) - .60) * .75;
    }
}
