package dev.riversandroots.fishery;

/** Deterministic paired gestures. Only decisions are scheduled; every pose remains interpolated. */
public final class FisherySocialAnimation {
    public record Pose(
            float pitch,
            float roll,
            float yaw,
            float heightPixels,
            float headPitch,
            float headYaw,
            float headRoll,
            float leftArmPitch,
            float rightArmPitch,
            float leftArmRoll,
            float rightArmRoll,
            float annoyed,
            float attention) {}

    private FisherySocialAnimation() {}

    public static Pose pose(int type, int role, int variant, float elapsed, int duration, boolean dockhand) {
        float age = Float.isFinite(elapsed) ? Math.clamp(elapsed, 0, Math.max(1, duration)) : duration;
        int v = Math.floorMod(variant, 4);
        boolean response = role == FisherySocialState.RESPONDER;
        float e = smooth(0, 8, age) * (1 - smooth(duration - 10, duration, age));
        float t = age - (response ? 7 : 0), phase = v * .71F;
        float pulse = (float) Math.sin(t * (.22 + v * .018) + phase);
        float slow = (float) Math.sin(t * .10 + phase);
        float pitch = 0, roll = 0, yaw = 0, height = 0, headPitch = 0, headYaw = 0, headRoll = 0;
        float baseLeft = dockhand ? 0 : 32, baseRight = dockhand ? 0 : 28;
        float left = baseLeft, right = baseRight, leftRoll = -8, rightRoll = 8, annoyed = 0;
        switch (type) {
            case FisherySocialState.WAVE -> {
                right = 146 + pulse * 7;
                rightRoll = -40 - pulse * 18;
                headRoll = response ? -7 : 5;
                headYaw = slow * 5;
            }
            case FisherySocialState.HAT_TIP -> {
                float touch = smooth(7, 16, t) * (1 - smooth(26, 38, t));
                right = 70 + touch * 88;
                rightRoll = -16 - touch * 12;
                headPitch = 16 * touch;
                pitch = -touch * 5;
                headRoll = v % 2 == 0 ? 3 : -3;
            }
            case FisherySocialState.NOD -> {
                headPitch = 8 + Math.max(-.4F, pulse) * (response ? 11 : 15);
                right = 28 + pulse * 5;
                headRoll = v - 1.5F;
            }
            case FisherySocialState.CHEER -> {
                left = 146 + pulse * 15;
                right = 155 - pulse * 12;
                leftRoll = 38 + pulse * 10;
                rightRoll = -40 + pulse * 10;
                height = Math.max(0, pulse) * .35F;
                headPitch = -9;
                headRoll = slow * 7;
            }
            case FisherySocialState.CHAT -> {
                float speaking = .5F + .5F * (float) Math.sin((t + (response ? 20 : 0)) * .10);
                left = 27 + speaking * (35 + pulse * 16);
                right = 22 + (1 - speaking) * (52 - pulse * 16);
                leftRoll = -13 - speaking * 17;
                rightRoll = 13 + (1 - speaking) * 19;
                headPitch = (1 - speaking) * (5 + pulse * 5);
                headYaw = slow * 7;
            }
            case FisherySocialState.BANTER -> {
                // The listener shrugs while the speaker counts out an indignant argument, then both settle.
                float speaking = smooth(-.25F, .25F, (float) Math.sin(t * .13 + (response ? Math.PI : 0)));
                float settle = 1 - smooth(duration * .70F, duration * .88F, age);
                left = 35 + settle * (speaking * (49 + pulse * 20) + (1 - speaking) * 14);
                right = 39 + settle * (speaking * (32 - pulse * 25) + (1 - speaking) * 10);
                leftRoll = -12 - settle * (1 - speaking) * 48;
                rightRoll = 12 + settle * (1 - speaking) * 48;
                annoyed = settle * (.35F + speaking * .45F);
                headYaw = settle * pulse * 13;
                headRoll = settle * (1 - speaking) * (response ? -10 : 10);
                headPitch = (1 - settle) * (5 + pulse * 6);
                pitch = -speaking * settle * 4;
            }
            case FisherySocialState.SHRUG -> {
                left = 43 + slow * 5;
                right = 41 - slow * 5;
                leftRoll = -62;
                rightRoll = 62;
                headRoll = response ? 11 : -9;
                height = .22F;
                headPitch = 4;
            }
            case FisherySocialState.SHOW_CATCH -> {
                if (response) {
                    headPitch = 10 + pulse * 7;
                    right = 70 + pulse * 10;
                    rightRoll = 25;
                } else {
                    left = 79 + pulse * 6;
                    right = 53 + pulse * 12;
                    leftRoll = -16;
                    headYaw = slow * 12;
                }
            }
            case FisherySocialState.HANDOFF -> {
                // Hands are placed on the actual shared fish by the renderer's reach solver.
                left = right = 65;
                leftRoll = -8;
                rightRoll = 8;
                headPitch = 12;
            }
            default -> e = 0;
        }
        if ((v & 1) != 0 && type != FisherySocialState.HANDOFF) {
            float tmp = left;
            left = right;
            right = tmp;
            tmp = leftRoll;
            leftRoll = -rightRoll;
            rightRoll = -tmp;
            headRoll = -headRoll;
            headYaw = -headYaw;
        }
        return new Pose(
                pitch * e,
                roll * e,
                yaw * e,
                height * e,
                -headPitch * e,
                headYaw * e,
                headRoll * e,
                baseLeft + (left - baseLeft) * e,
                baseRight + (right - baseRight) * e,
                -8 + (leftRoll + 8) * e,
                8 + (rightRoll - 8) * e,
                annoyed * e,
                e);
    }

    public static float smooth(float from, float to, float value) {
        if (!Float.isFinite(value)) return 0;
        float t = Math.clamp((value - from) / Math.max(.001F, to - from), 0, 1);
        return t * t * (3 - 2 * t);
    }
}
