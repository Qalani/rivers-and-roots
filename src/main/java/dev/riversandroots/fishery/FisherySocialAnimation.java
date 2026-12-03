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
            float attention,
            float contact,
            int contactHands,
            float contactLift) {
        /** Hands that reach for the partner while {@link #contact()} is above zero. */
        public static final int RIGHT_HAND = 1, LEFT_HAND = 2, BOTH_HANDS = 3;
    }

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
        float contact = 0, lift = 0;
        int hands = 0;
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
            case FisherySocialState.MAKE_WAY -> {
                switch (v) {
                    case 0 -> {
                        // Shoo, shoo: both hands flap outward from the wrists.
                        float flick = Math.max(0, (float) Math.sin(t * .55F));
                        left = 62 + pulse * 10;
                        right = 66 - pulse * 10;
                        leftRoll = -18 - flick * 30;
                        rightRoll = 18 + flick * 30;
                        headYaw = (float) Math.sin(t * .31F) * 9;
                        pitch = 3;
                    }
                    case 1 -> {
                        // Points firmly off to one side, jabbing twice, head turned the same way.
                        float jab = smooth(6, 12, t) * (1 + .12F * Math.max(0, (float) Math.sin(t * .42F)));
                        right = 84 * jab;
                        rightRoll = 68 * jab;
                        left = 36;
                        leftRoll = -14;
                        headYaw = -22 * smooth(4, 12, t);
                        headRoll = 4;
                    }
                    case 2 -> {
                        // "Pardon me": a small bow over an open palm, then a hopeful look up.
                        float bow = smooth(4, 14, t) * (1 - smooth(26, 38, t));
                        pitch = 13 * bow;
                        headPitch = 10 * bow - 6 * smooth(30, 40, t);
                        right = 58 + 6 * slow;
                        rightRoll = 14;
                        left = 22;
                        leftRoll = -6;
                    }
                    default -> {
                        // "Coming through!": bouncing on its toes, arms waving overhead.
                        left = 140 + pulse * 18;
                        right = 140 - pulse * 18;
                        leftRoll = 30 + pulse * 12;
                        rightRoll = -30 + pulse * 12;
                        height = Math.abs((float) Math.sin(t * .36F)) * .55F;
                        headPitch = -8;
                    }
                }
            }
            case FisherySocialState.STEP_ASIDE -> {
                switch (v) {
                    case 0 -> {
                        // A startled little double hop out of the way.
                        float hop = (float) Math.abs(Math.sin(t * .30F)) * (1 - smooth(18, 30, t));
                        height = hop * .9F;
                        left = 30 + hop * 50;
                        right = 30 + hop * 50;
                        leftRoll = -20 - hop * 25;
                        rightRoll = 20 + hop * 25;
                        headRoll = slow * 8;
                    }
                    case 1 -> {
                        // After you: a deep bow and a sweep of the arm towards the way through.
                        float bow = smooth(4, 16, t) * (1 - smooth(30, 42, t));
                        pitch = 20 * bow;
                        headPitch = 12 * bow;
                        right = 20 + 85 * bow;
                        rightRoll = 10 + 48 * bow;
                        left = 18;
                        leftRoll = -10 - 10 * bow;
                    }
                    case 2 -> {
                        // Shuffles off with folded arms, muttering, head shaking.
                        left = right = 72;
                        leftRoll = 38;
                        rightRoll = -38;
                        annoyed = .8F;
                        headYaw = (float) Math.sin(t * .27F) * 14;
                        roll = slow * 3;
                        headPitch = 5;
                    }
                    default -> {
                        // A smart salute, standing tall.
                        float up = smooth(5, 12, t) * (1 - smooth(30, 40, t));
                        right = 28 + 122 * up;
                        rightRoll = 8 - 64 * up;
                        height = .35F * up;
                        headPitch = -6 * up;
                        pitch = -4 * up;
                    }
                }
            }
            case FisherySocialState.HUG -> {
                // Both arms open, wrap round and squeeze with a happy sway; hands reach for the partner's sides.
                contact = smooth(6, 16, age) * (1 - smooth(52, 62, age));
                hands = Pose.BOTH_HANDS;
                left = right = 78;
                leftRoll = 28;
                rightRoll = -28;
                pitch = 7 * contact;
                roll = (float) Math.sin(age * .2F) * 6 * contact;
                height = Math.max(0, (float) Math.sin(age * .2F)) * .3F * contact;
                headRoll = (response ? -10 : 10) * contact;
                headPitch = 6;
            }
            case FisherySocialState.HIGH_FIVE -> {
                // Wind up, slap on tick 18 with a little jump, then a pleased shake of the hand.
                float raise = smooth(2, 12, age) * (1 - smooth(28, 38, age));
                contact = smooth(13, 18, age) * (1 - smooth(20, 25, age));
                hands = Pose.RIGHT_HAND;
                right = 28 + 124 * raise;
                rightRoll = 8 - 36 * raise;
                left = 30 + 12 * raise;
                height = smooth(14, 18, age) * (1 - smooth(18, 26, age)) * .8F;
                headPitch = -10 * raise;
                headRoll = (float) Math.sin(age * .5F) * 6 * smooth(22, 30, age) * (1 - smooth(30, 38, age));
            }
            case FisherySocialState.HANDSHAKE -> {
                // Right hands meet and pump three times; a small bow on the first shake.
                contact = smooth(6, 14, age) * (1 - smooth(42, 50, age));
                hands = Pose.RIGHT_HAND;
                lift = (float) Math.sin((age - 14) * .55F) * .035F * smooth(14, 18, age) * (1 - smooth(36, 42, age));
                right = 58;
                rightRoll = 6;
                left = 24;
                pitch = 8 * smooth(10, 16, age) * (1 - smooth(22, 30, age));
                headPitch = 8 * smooth(10, 16, age) * (1 - smooth(22, 30, age));
                headRoll = response ? -4 : 4;
            }
            case FisherySocialState.SQUABBLE -> {
                // A proper argument: turns at speaking, arms flung about, stamping, then the loser huffs off.
                float speaking = smooth(-.8F, .8F, (float) Math.sin(t * .17 + (response ? Math.PI : 0)));
                float settle = 1 - smooth(duration * .74F, duration * .9F, age);
                float fling = (float) Math.sin(t * .3F + phase);
                left = 30 + settle * speaking * (70 + fling * 35);
                right = 30 + settle * speaking * (90 - fling * 35);
                leftRoll = -10 - settle * (speaking * 30 + (1 - speaking) * 34);
                rightRoll = 10 + settle * (speaking * 30 + (1 - speaking) * 34);
                annoyed = .55F + .45F * settle;
                pitch = settle * speaking * 9;
                height = settle * speaking * Math.max(0, (float) Math.sin(t * .62F)) * .4F;
                headYaw = settle * (1 - speaking) * (float) Math.sin(t * .35F) * 16;
                headRoll = (1 - settle) * (response ? 12 : -12);
                headPitch = (1 - settle) * -8;
            }
            case FisherySocialState.PASS_LOAD -> {
                // "Here, let me": both reach for the load, which changes hands at the contact tick.
                contact = smooth(8, FisherySocialState.PASS_CONTACT_TICK, age)
                        * (1
                                - smooth(
                                        FisherySocialState.PASS_CONTACT_TICK + 4,
                                        FisherySocialState.PASS_CONTACT_TICK + 18,
                                        age));
                hands = Pose.BOTH_HANDS;
                left = right = 64;
                leftRoll = -6;
                rightRoll = 6;
                pitch = 6 * contact;
                headPitch = 10 * contact;
                headRoll = (float) Math.sin(age * .3F) * 3 * smooth(38, 46, age);
            }
            case FisherySocialState.HAND_GAME -> {
                // Rock, paper, scissors: three pumps of the fist, the throw, then the winner cheers.
                boolean won = (v & 2) != 0;
                float pump = age < 36 ? (1 - (float) Math.cos(age * Math.PI / 6)) * .5F : 0;
                float shown = smooth(38, 44, age);
                float result = smooth(56, 64, age);
                right = 40 + pump * 55 + shown * 32 * (1 - result);
                rightRoll = 6 + shown * (v & 1) * 40 * (1 - result);
                left = 28;
                headPitch = 8 * shown * (1 - result);
                if (won) {
                    left += 118 * result;
                    leftRoll = -8 + 40 * result;
                    right += 100 * result;
                    rightRoll -= 34 * result;
                    height = result * Math.max(0, (float) Math.sin(age * .45F)) * .5F;
                    headPitch -= 8 * result;
                } else {
                    leftRoll = -8 - 52 * result;
                    rightRoll += 52 * result;
                    pitch = 6 * result;
                    headRoll = 9 * result;
                    annoyed = .35F * result;
                }
            }
            default -> e = 0;
        }
        // Mirrored variants swap hands, except where two partners' hands must meet.
        if ((v & 1) != 0 && type != FisherySocialState.HANDOFF && !FisherySocialState.contact(type)) {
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
                e,
                contact * e,
                hands,
                lift * e);
    }

    public static float smooth(float from, float to, float value) {
        if (!Float.isFinite(value)) return 0;
        float t = Math.clamp((value - from) / Math.max(.001F, to - from), 0, 1);
        return t * t * (3 - 2 * t);
    }
}
