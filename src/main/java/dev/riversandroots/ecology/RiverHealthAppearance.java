package dev.riversandroots.ecology;

/** The same plain RGB policy is used by the real fluid-colour hook and its visual proofs. */
public final class RiverHealthAppearance {
    public static final int SILTY_WATER = 0x74734B;
    public static final int HEALTHY_WATER = 0x38B9BC;
    private RiverHealthAppearance() { }

    /** Keep the original biome colour at fifty quality and retain it in both endpoint palettes. */
    public static int waterColor(int biomeColor, double score) {
        double quality = RiverWildlifePolicy.quality(score);
        if (quality < .5) return blend(biomeColor, SILTY_WATER, Math.min(.9, (.5 - quality) * 4.0));
        return blend(biomeColor, HEALTHY_WATER, (quality - .5) * 1.2);
    }

    public static int blend(int a, int b, double fraction) {
        double f = Double.isFinite(fraction) ? Math.clamp(fraction, 0, 1) : 0;
        int r = (int) Math.round((a >> 16 & 255) * (1 - f) + (b >> 16 & 255) * f);
        int g = (int) Math.round((a >> 8 & 255) * (1 - f) + (b >> 8 & 255) * f);
        int blue = (int) Math.round((a & 255) * (1 - f) + (b & 255) * f);
        return r << 16 | g << 8 | blue;
    }
}
