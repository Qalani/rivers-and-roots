package dev.riversandroots.client.survey;

/** Shared annotation colours for the survey and transport views. */
public final class SurveyHighlightPalette {
    /** Surveyed river edge. */
    public static final int RIVER = 0x68D5D0;
    /** Survey "Blue": planned beaver pool edges, and available transport routes. */
    public static final int BLUE = 0x78BDEB;
    /** Focus rings on the selected survey target. */
    public static final int FOCUS = 0xF7F0CD;
    /** Beaver lodge highlight, and the selected transport route's bright core. */
    public static final int WARM_GLOW = 0xFFD98D;
    /** Fishing-patch gold, and the selected transport route's glow. */
    public static final int GOLD = 0xE6C879;
    /** Survey "Amber": beaver dams. */
    public static final int AMBER = 0xE7B66F;
    /** Available overland wagon routes: a deeper road amber, clearly apart from the gold selection. */
    public static final int ROAD = 0xE0904F;
    /** Carrier's Hut footpaths: a pale moss green, apart from both rivers and roads. */
    public static final int FOOTPATH = 0xB7D98A;

    private SurveyHighlightPalette() {}

    public static int alpha(int rgb, int alpha) {
        return (alpha << 24) | (rgb & 0xFFFFFF);
    }
}
