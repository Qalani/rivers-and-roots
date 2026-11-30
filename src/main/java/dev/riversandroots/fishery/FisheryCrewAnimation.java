package dev.riversandroots.fishery;

/** Pure pose curves shared by the renderer and deterministic animation checks. Angles are degrees. */
public final class FisheryCrewAnimation {
    public record Pose(
            float pitch,
            float roll,
            float yaw,
            float heightPixels,
            float headYaw,
            float headRoll,
            float leftArmPitch,
            float rightArmPitch,
            float leftArmRoll,
            float rightArmRoll,
            float annoyed) {}

    public record CargoPose(float x, float y, float z, float scale, float angle) {}

    private FisheryCrewAnimation() {}

    public static Pose idle(float age, long personality) {
        float time = Float.isFinite(age) ? age : 0;
        double phase = (personality & 1023) * .031;
        return new Pose(
                0,
                0,
                0,
                0,
                (float) Math.sin(time * .021 + phase) * 7,
                0,
                32 + (float) Math.sin(time * .035 + phase) * 3,
                28,
                -8,
                8,
                0);
    }

    public static Pose reaction(float elapsed, int duration, int variant, int side) {
        if (!Float.isFinite(elapsed)) elapsed = duration;
        int v = Math.floorMod(variant, 4), sign = side < 0 ? -1 : 1;
        float age = Math.clamp(elapsed, 0, Math.max(50, duration));
        float down = smooth(0, 8, age) * (1 - smooth(18, 40, age));
        float annoyed = smooth(40, 48, age) * (1 - smooth(duration - 10, duration, age));
        float flail = (float) Math.sin(age * .85 + v) * smooth(0, 3, age) * (1 - smooth(9, 18, age));
        float stand = smooth(18, 25, age) * (1 - smooth(32, 40, age));
        float pitch =
                switch (v) {
                    case 0 -> -68;
                    case 1 -> 24;
                    case 2 -> 48;
                    default -> -45;
                };
        float roll =
                switch (v) {
                    case 0 -> 28;
                    case 1 -> 73;
                    case 2 -> -34;
                    default -> -66;
                };
        float left = 32 + down * 65 + flail * 23 - stand * 45, right = 28 + down * 85 - flail * 35 - stand * 30;
        float leftRoll = -8 - down * 36, rightRoll = 8 + down * 42;
        switch (v) {
            case 0 -> {
                left -= annoyed * 22;
                right -= annoyed * 18;
                leftRoll -= annoyed * 32;
                rightRoll += annoyed * 32;
            }
            case 1 -> {
                right += annoyed * 117;
                leftRoll -= annoyed * 14;
            }
            case 2 -> {
                left += annoyed * (58 + (float) Math.sin(age * .7) * 16);
                right -= annoyed * 8;
            }
            default -> {
                leftRoll -= annoyed * 65;
                rightRoll += annoyed * 65;
                left += annoyed * 18;
                right += annoyed * 18;
            }
        }
        return new Pose(
                pitch * down,
                sign * roll * down,
                sign * annoyed * (v == 2 ? 12 : 6),
                -.45F * down,
                sign * annoyed * (32 + (float) Math.sin(age * .4 + v) * 9),
                annoyed * (v == 3 ? 9 : -4),
                left,
                right,
                leftRoll,
                rightRoll,
                annoyed);
    }
    /** Distinct slots never occupy the same plane/position, including a raised freshly landed fish. */
    public static CargoPose cargo(int slot, boolean pair, float lift) {
        float raised = Float.isFinite(lift) ? Math.clamp(lift, 0, 1) : 0;
        if (slot != 0) return new CargoPose(.09F, .17F, -.15F, .145F, -12);
        return new CargoPose(
                pair ? -.09F : 0, .17F + raised * .24F, -.15F - raised * .20F, pair ? .145F : .20F, 12 + raised * 50);
    }

    private static float smooth(float start, float end, float value) {
        float t = Math.clamp((value - start) / Math.max(.001F, end - start), 0, 1);
        return t * t * (3 - 2 * t);
    }
}
