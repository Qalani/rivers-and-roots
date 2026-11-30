package dev.riversandroots.ecology;

/** Pure coordinate sampling. Adjacent chunks agree without reading each other's edits. */
public final class RiverLandscape {
    public static final int CONDITION_SCALE = 192;

    public enum Condition {
        EXCELLENT("Excellent", .88),
        MIXED("Mixed", .20),
        POOR("Poor", .035),
        SEVERE("Severely depleted", 0);
        private final String title;
        private final double planting;

        Condition(String title, double planting) {
            this.title = title;
            this.planting = planting;
        }

        public String title() {
            return title;
        }

        public double planting() {
            return planting;
        }
    }

    private RiverLandscape() {}

    public static Condition condition(long seed, int x, int z) {
        int cellX = Math.floorDiv(x, CONDITION_SCALE), cellZ = Math.floorDiv(z, CONDITION_SCALE);
        double n = unit(seed ^ 0x2cb437a1b45d8f61L, cellX, cellZ);
        return n < .25 ? Condition.EXCELLENT : n < .70 ? Condition.MIXED : n < .95 ? Condition.POOR : Condition.SEVERE;
    }
    /** Blend the planting density across a24-block transition at region edges. */
    public static double planting(long seed, int x, int z) {
        double cx = (x + 12.0) / CONDITION_SCALE, cz = (z + 12.0) / CONDITION_SCALE;
        int ix = (int) Math.floor(cx), iz = (int) Math.floor(cz);
        double fx = Math.min(1, (cx - ix) * CONDITION_SCALE / 24.0),
                fz = Math.min(1, (cz - iz) * CONDITION_SCALE / 24.0);
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        double a = condition(seed, (ix - 1) * CONDITION_SCALE, (iz - 1) * CONDITION_SCALE)
                .planting();
        double b = condition(seed, ix * CONDITION_SCALE, (iz - 1) * CONDITION_SCALE)
                .planting();
        double c = condition(seed, (ix - 1) * CONDITION_SCALE, iz * CONDITION_SCALE)
                .planting();
        double d = condition(seed, ix * CONDITION_SCALE, iz * CONDITION_SCALE).planting();
        return lerp(lerp(a, b, fx), lerp(c, d, fx), fz);
    }

    public static RiverForm temperateForm(long seed, int x, int z) {
        int regionX = Math.floorDiv(x, 256), regionZ = Math.floorDiv(z, 256);
        double n = unit(seed ^ 0x1ce4e5b9d7f30861L, regionX, regionZ);
        return n < .32
                ? RiverForm.MEADOW
                : n < .58 ? RiverForm.WOODLAND : n < .81 ? RiverForm.GRAVEL : RiverForm.WETLAND;
    }

    public static double smooth(long seed, double x, double z, int scale) {
        double px = x / scale, pz = z / scale;
        int ix = (int) Math.floor(px), iz = (int) Math.floor(pz);
        double fx = px - ix, fz = pz - iz;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        return lerp(
                lerp(unit(seed, ix, iz), unit(seed, ix + 1, iz), fx),
                lerp(unit(seed, ix, iz + 1), unit(seed, ix + 1, iz + 1), fx),
                fz);
    }

    public static double unit(long seed, int x, int z) {
        long n = seed ^ ((long) x * 0x9e3779b97f4a7c15L) ^ ((long) z * 0xc2b2ae3d27d4eb4fL);
        n = (n ^ (n >>> 30)) * 0xbf58476d1ce4e5b9L;
        n = (n ^ (n >>> 27)) * 0x94d049bb133111ebL;
        n ^= n >>> 31;
        return (n >>> 11) * 0x1.0p-53;
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }
}
