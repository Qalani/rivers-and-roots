package dev.riversandroots.restoration;

/** Pure reward arithmetic. Fifty observed water-column quality points earn one Mark. */
public final class RestorationCredit {
    public static final int UNITS_PER_MARK = 50;

    private RestorationCredit() {}

    public static int uplift(int baseline, int current) {
        return Math.max(0, Math.clamp(current, 0, 100) - Math.clamp(baseline, 0, 100));
    }

    public static long entitlementUnits(int baseline, int current, int measuredWater) {
        return (long) uplift(baseline, current) * Math.clamp(measuredWater, 0, 256);
    }

    public static long unpaidUnits(int baseline, int current, int measuredWater, long alreadyCredited) {
        return Math.max(0, entitlementUnits(baseline, current, measuredWater) - Math.max(0, alreadyCredited));
    }

    public static int marks(long units, int remainder) {
        return (int) Math.min(
                1_000_000, (Math.max(0, units) + Math.clamp(remainder, 0, UNITS_PER_MARK - 1)) / UNITS_PER_MARK);
    }

    public static int forageAwards(int earnedBefore, int earnedAfter) {
        int before = Math.max(0, earnedBefore), after = Math.max(before, earnedAfter);
        return Math.min(64, after / 80 - before / 80 + (before < 10 && after >= 10 ? 1 : 0));
    }
}
