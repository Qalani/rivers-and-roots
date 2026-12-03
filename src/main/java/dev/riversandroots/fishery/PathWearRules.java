package dev.riversandroots.fishery;

/**
 * How traffic wears a path, with no world access so it can be tested on its own. Ground wears in four stages, each
 * filled by four steps of progress. A wheel or foot passing has a chance to add a step, and unused ground grows a
 * step back now and then, so only routes used regularly wear deep.
 */
public final class PathWearRules {
    public static final int STAGES = 4, STEPS = 4;
    /** Chances that a pass marks bare ground, and that it deepens marks already there. Wheels bite harder. */
    public static final float RUT_START = 1 / 3F, RUT_DEEPEN = 2 / 3F, FOOT_START = 1 / 4F, FOOT_DEEPEN = 1 / 2F;
    /** Chance per random tick that unused marks grow back by one step: about one step every quarter hour. */
    public static final float REGROW = 1 / 14F;

    /** Which way a worn path runs across a block, as the overlay is drawn. */
    public enum Trend implements net.minecraft.util.StringIdentifiable {
        NORTH_SOUTH,
        EAST_WEST,
        /** Diagonal from north-east to south-west. */
        NORTHEAST,
        /** Diagonal from north-west to south-east. */
        NORTHWEST;

        @Override
        public String asString() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private PathWearRules() {}

    /** The trend of travel along this horizontal direction, either way along it. */
    public static Trend trend(double dx, double dz) {
        double angle = Math.toDegrees(Math.atan2(dz, dx));
        if (angle < 0) angle += 180;
        if (angle >= 180) angle -= 180;
        if (angle < 22.5 || angle >= 157.5) return Trend.EAST_WEST;
        if (angle < 67.5) return Trend.NORTHWEST; // East and south together: north-west to south-east.
        if (angle < 112.5) return Trend.NORTH_SOUTH;
        return Trend.NORTHEAST;
    }

    /** Stage and progress packed as {@code stage * STEPS + progress}; stage 1 progress 0 is the faintest mark. */
    public static int pack(int stage, int progress) {
        return stage * STEPS + progress;
    }

    public static int stage(int packed) {
        return packed / STEPS;
    }

    public static int progress(int packed) {
        return packed % STEPS;
    }

    /** One step deeper, stopping at the deepest wear. */
    public static int deepen(int packed) {
        return Math.min(pack(STAGES, STEPS - 1), packed + 1);
    }

    /** One step shallower; below the faintest mark the ground is whole again (0). */
    public static int regrow(int packed) {
        return packed <= pack(1, 0) ? 0 : packed - 1;
    }

    /** How many passes it takes on average to wear bare ground to the deepest stage. */
    public static double passesToDeepest(float start, float deepen) {
        return 1 / start + (pack(STAGES, STEPS - 1) - pack(1, 0)) / deepen;
    }

    /**
     * A new trend only replaces a faint mark: once a path is worn it keeps its line, so a crossing or the odd
     * sideways step does not spin it round.
     */
    public static boolean turns(int packed, Trend current, Trend next) {
        return current != next && stage(packed) <= 1;
    }
}
