package dev.riversandroots.vole;

/** Stateless render interpolation. Decision cadence never limits movement, breathing or nibbling frames. */
public final class WaterVoleAnimation {
    public static final float TRANSITION_TICKS = 8;

    public record Weights(float sitting, float peeking, float hiding) {}

    private WaterVoleAnimation() {}

    public static Weights weights(int activity, int previous, float elapsed) {
        float n = Float.isFinite(elapsed) ? Math.clamp(elapsed / TRANSITION_TICKS, 0, 1) : 1;
        float t = n * n * (3 - 2 * n);
        return new Weights(
                weight(activity, previous, WaterVoleEntity.NIBBLING, t),
                weight(activity, previous, WaterVoleEntity.PEEKING, t),
                weight(activity, previous, WaterVoleEntity.HIDING, t));
    }

    private static float weight(int activity, int previous, int pose, float t) {
        float from = previous == pose ? 1 : 0, to = activity == pose ? 1 : 0;
        return from + (to - from) * t;
    }
}
