package dev.riversandroots.restoration;

import dev.riversandroots.restoration.core.CreditPolicy;

/**
 * Pure reward arithmetic, shared by every ecosystem through its {@link CreditPolicy}. The methods without a policy
 * are the river's: fifty observed water-column quality points earn one Mark.
 */
public final class RestorationCredit {
    public static final int UNITS_PER_MARK = 50;
    /** Rivers: 50 units per Mark, up to 256 water columns per chunk, and a patch scores 0 while water is missing. */
    public static final CreditPolicy RIVER = new CreditPolicy(UNITS_PER_MARK, 256, true);

    private RestorationCredit() {}

    public static int uplift(int baseline, int current) {
        return Math.max(0, Math.clamp(current, 0, 100) - Math.clamp(baseline, 0, 100));
    }

    public static long entitlementUnits(int baseline, int current, int measuredWater) {
        return entitlementUnits(RIVER, baseline, current, measuredWater);
    }

    public static long entitlementUnits(CreditPolicy policy, int baseline, int current, int measuredColumns) {
        return (long) uplift(baseline, current) * Math.clamp(measuredColumns, 0, policy.maxColumnsPerPatch());
    }

    public static long unpaidUnits(int baseline, int current, int measuredWater, long alreadyCredited) {
        return unpaidUnits(RIVER, baseline, current, measuredWater, alreadyCredited);
    }

    public static long unpaidUnits(
            CreditPolicy policy, int baseline, int current, int measuredColumns, long alreadyCredited) {
        return Math.max(0, entitlementUnits(policy, baseline, current, measuredColumns) - Math.max(0, alreadyCredited));
    }

    public static int marks(long units, int remainder) {
        return marks(RIVER, units, remainder);
    }

    public static int marks(CreditPolicy policy, long units, int remainder) {
        return (int) Math.min(
                1_000_000,
                (Math.max(0, units) + Math.clamp(remainder, 0, policy.maxRemainder())) / policy.unitsPerMark());
    }

    /** Beaver Forage Bundles follow Marks earned from every ecosystem: the first at 10, then every 80. */
    public static int forageAwards(int earnedBefore, int earnedAfter) {
        int before = Math.max(0, earnedBefore), after = Math.max(before, earnedAfter);
        return Math.min(64, after / 80 - before / 80 + (before < 10 && after >= 10 ? 1 : 0));
    }
}
