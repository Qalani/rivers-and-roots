package dev.riversandroots.fishery;

/** Pure integer accounting: berth capacity and surveyed habitat license each completed loaded trip. */
public final class FisheryPolicy {
    public static final int MIN_QUALITY = 80;
    public static final int TRIP_TICKS = 600;
    public static final long UNIT = 1_000_000L;
    public static final long MAX_TRIP_UNITS = 30 * UNIT;

    private FisheryPolicy() {}

    /** At 80 the quality multiplier is one half; it reaches one at 100. */
    public static long catchUnits(int quality, int measuredZoneScale, int berths, int sharingStations) {
        if (quality < MIN_QUALITY || measuredZoneScale < 1 || berths < 1 || sharingStations < 1) return 0;
        long qualityUnits = UNIT / 2 + (long) (Math.min(100, quality) - MIN_QUALITY) * UNIT / 40;
        return qualityUnits
                * Math.clamp(measuredZoneScale, 1, 4)
                * Math.clamp(berths, 1, 5)
                / Math.clamp(sharingStations, 1, 512);
    }

    public static long withPatchBonus(long baseUnits, int multiplierPermille) {
        return Math.clamp(baseUnits, 0, 20 * UNIT) * Math.clamp(multiplierPermille, 1000, 1500) / 1000;
    }

    public static int earnedFish(long carry, long tripUnits) {
        return (int) ((Math.clamp(carry, 0, UNIT - 1) + Math.clamp(tripUnits, 0, MAX_TRIP_UNITS)) / UNIT);
    }

    public static long remainingUnits(long carry, long tripUnits) {
        return (Math.clamp(carry, 0, UNIT - 1) + Math.clamp(tripUnits, 0, MAX_TRIP_UNITS)) % UNIT;
    }
}
