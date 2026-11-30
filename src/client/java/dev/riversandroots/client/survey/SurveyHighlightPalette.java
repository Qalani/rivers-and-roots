package dev.riversandroots.client.survey;

/** Shared annotation colours for the survey and transport views. */
public final class SurveyHighlightPalette {
    public static final int RIVER = 0x68D5D0;
    public static final int FOCUS = 0xF7F0CD;
    public static final int WARM_GLOW = 0xFFD98D;

    private SurveyHighlightPalette() {}

    public static int alpha(int rgb, int alpha) {
        return (alpha << 24) | (rgb & 0xFFFFFF);
    }
}
