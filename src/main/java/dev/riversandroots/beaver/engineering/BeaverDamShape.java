package dev.riversandroots.beaver.engineering;

import net.minecraft.util.math.BlockPos;

/** Small, coordinate-stable contour changes; never lower the functional water-retaining crest. */
final class BeaverDamShape {
    private BeaverDamShape() {}

    private static double phase(BlockPos anchor) {
        long mixed = (long) anchor.getX() * 73428767L ^ (long) anchor.getZ() * 912931L;
        return Math.floorMod(mixed, 4096) * (Math.PI * 2 / 4096.0);
    }

    /** A gentle one-column meander follows the river rather than making a rectangular margin. */
    static int contourOffset(BlockPos anchor, int along, int across) {
        double p = phase(anchor);
        return (int) Math.round(.72 * Math.sin(along * .27 + p) + .24 * Math.sin(across * .39 - p * .6));
    }

    /** A two-column maximum toe gives the dam different widths along its length. */
    static int toeReach(BlockPos anchor, int across, boolean upstream) {
        double p = phase(anchor) + (upstream ? 1.3 : 0);
        return Math.clamp((int) Math.round(1 + .9 * Math.sin(across * .57 + p)), 0, 2);
    }

    /** Banks curve gently upstream while the complete opening and its abutments remain straight. */
    static int coreShift(BeaverDamLayout.Aperture aperture, int across) {
        int outside = Math.max(aperture.left() - 1 - across, across - (aperture.left() + aperture.width()));
        return outside <= 0 ? 0 : Math.min(2, 1 + (outside - 1) / 4);
    }

    /** Raised knots break up the skyline. These are additions above, never notches below, the seal. */
    static boolean raisedCrest(BlockPos anchor, int along, int across) {
        double p = phase(anchor);
        return Math.sin(across * .67 + p) + .4 * Math.cos(along * .83 - p) > .48;
    }

    /** Low toes extend farther out than the upper bank, giving a true stepped cross-section. */
    static int toeCrest(int surfaceY, int reach, int layer) {
        return surfaceY - (layer == 1 && reach == 2 ? 0 : layer);
    }
}
