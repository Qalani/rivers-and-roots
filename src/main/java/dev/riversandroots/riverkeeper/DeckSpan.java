package dev.riversandroots.riverkeeper;

import java.util.ArrayList;
import java.util.List;

/**
 * The shape of what holds a deck up, with no world access so it can be tested on its own. Over water up to three
 * blocks deep a deck stands on legs down to the bed. Over deeper water a lattice arch carries it from the nearest legs
 * on either side, or a lattice bracket from the legs on one side for a deck that ends out over the water. Arches and
 * brackets reach at most {@link #MAX_SPAN} blocks of deep water.
 */
public final class DeckSpan {
    /** Deepest water, in blocks under a deck, that its legs reach down through to the bed. */
    public static final int MAX_LEG = 3;
    /** Most decks in a row over deeper water: one arch, or one bracket out from the legs. */
    public static final int MAX_SPAN = 16;
    /** Arch rib depth in pixels, below the chord line that is its top. */
    public static final int RIB = 3;
    /** Chord heights are kept to quarter blocks, from a block below a support cell to a block above it. */
    public static final int STEP = 4, LOWEST = -16, HIGHEST = 32;

    /** Shape 0 is a plain leg, shape 1 lattice with the arch below it, and from 2 a cell the arch rib crosses. */
    public static final int LEG = 0, WEB = 1;

    private static final List<int[]> CHORDS = chords();

    private DeckSpan() {}

    /** Every chord a support cell can hold, as {west or north height, east or south height} in pixels. */
    private static List<int[]> chords() {
        List<int[]> result = new ArrayList<>();
        for (int a = LOWEST; a <= HIGHEST; a += STEP)
            for (int b = LOWEST; b <= HIGHEST; b += STEP)
                if (Math.abs(a - b) <= 16 && Math.max(a, b) > 0 && Math.min(a, b) - RIB < 16)
                    result.add(new int[] {a, b});
        return List.copyOf(result);
    }

    public static int shapes() {
        return 2 + CHORDS.size();
    }

    /** The chord in a cell of this shape, or null for a leg or lattice. */
    public static int[] chord(int shape) {
        return shape < 2 ? null : CHORDS.get(shape - 2).clone();
    }

    static int shapeOf(int a, int b) {
        if (Math.max(a, b) <= 0) return WEB;
        for (int n = 0; n < CHORDS.size(); n++) if (CHORDS.get(n)[0] == a && CHORDS.get(n)[1] == b) return n + 2;
        return -1;
    }

    /** The rise of an arch over {@code deep} deep cells: steep enough to read as an arch, never steeper than 45°. */
    public static double rise(int deep, boolean bracket) {
        double reach = bracket ? deep * 2.0 : deep;
        return Math.min(MAX_LEG, reach / 4);
    }

    /**
     * How far below the bottom of the deck the arch's top runs at {@code s}, in blocks. {@code s} runs from 0 where
     * the first deep cell meets its legs to {@code deep} at the far end. A bracket's legs are at 0 and its free end at
     * {@code deep}; an arch has legs at both ends and touches the deck in the middle.
     */
    public static double depth(double s, int deep, boolean bracket) {
        double rise = rise(deep, bracket);
        double t = bracket ? s / deep - 1 : 2 * s / deep - 1;
        return rise * t * t;
    }

    private static int quantize(double pixels) {
        return Math.clamp(Math.round(pixels / STEP) * STEP, LOWEST - 64, HIGHEST + 64);
    }

    /**
     * The support cells under one deep deck, top first: index {@code i} of {@code deep} deep cells counted from the
     * end with legs ({@code i = 0} next to them). The chord runs from the cell's legs side to its far side; the caller
     * orients it. A {@code -1} means the cell stays empty (the arch passes above it).
     */
    public static int[] column(int i, int deep, boolean bracket) {
        double near = depth(i, deep, bracket), far = depth(i + 1, deep, bracket);
        int cells = (int) Math.ceil(Math.max(near, far) + RIB / 16.0);
        int[] result = new int[Math.max(0, cells)];
        for (int k = 1; k <= cells; k++) {
            int a = quantize((k - near) * 16), b = quantize((k - far) * 16);
            if (Math.min(a, b) - RIB >= 16) result[k - 1] = -1;
            else if (Math.max(a, b) <= 0) result[k - 1] = WEB;
            else {
                int shape = shapeOf(Math.clamp(a, LOWEST, HIGHEST), Math.clamp(b, LOWEST, HIGHEST));
                if (shape < 0) throw new IllegalStateException("No rib cell for " + a + " to " + b);
                result[k - 1] = shape;
            }
        }
        return result;
    }

    /** The same chord seen from the other end: heights swapped. */
    public static int reversed(int shape) {
        if (shape < 2) return shape;
        int[] chord = chord(shape);
        return shapeOf(chord[1], chord[0]);
    }
}
