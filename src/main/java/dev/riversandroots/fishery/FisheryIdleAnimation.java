package dev.riversandroots.fishery;

import static dev.riversandroots.fishery.FisherySocialAnimation.smooth;

import java.util.UUID;

/**
 * What a Cogling dockhand does with itself while it waits: shading its eyes to look down the river, peering about
 * with its hands behind its back, tapping a foot, folding its arms, yawning, stretching, whistling, dozing off and
 * more. The schedule is decided only by the worker's identity and the world clock, so the server and every client
 * agree on which gesture plays and when, and the server can voice it in time without any extra network data.
 *
 * <p>Pose angles use the renderer's conventions: body and head pitch above zero lean back and look up, roll above
 * zero tilts to the worker's own left, yaw above zero turns to its own left. Arms hang at pitch 0 with rolls of -8
 * (left) and 8 (right); pitch 90 points an arm forward and 180 straight up. Leg pitch above zero swings a foot
 * forward and leg lift raises it, in model pixels.
 */
public final class FisheryIdleAnimation {
    public static final int NONE = 0,
            LOOKOUT = 1,
            PEER = 2,
            FOOT_TAP = 3,
            ARMS_CROSSED = 4,
            YAWN = 5,
            STRETCH = 6,
            HEAD_SCRATCH = 7,
            HUM = 8,
            DOZE = 9,
            CHECK_RAIN = 10,
            RELAX = 11,
            KICK_PEBBLE = 12,
            TWIDDLE = 13,
            SIT = 14,
            WIND_KEY = 15,
            SNEEZE = 16,
            SWAT_FLY = 17,
            JIG = 18,
            STARGAZE = 19;
    public static final int FIRST = LOOKOUT, LAST = STARGAZE;

    /** The tick of a sneeze's "atchoo", when a puff of dust flies. */
    public static final int SNEEZE_TICK = 34;

    /** Sound beats inside a gesture. The server plays them; nothing here touches the world. */
    public static final int CUE_NONE = 0,
            CUE_RUSTLE = 1,
            CUE_TAP = 2,
            CUE_YAWN = 3,
            CUE_STARTLE = 4,
            CUE_HUM = 5,
            CUE_CHUCKLE = 6,
            CUE_GRUMBLE = 7,
            CUE_WHISTLE = 8;

    /** Each worker has one chance at a gesture in every 12-second slot, offset per worker. */
    static final int SLOT = 240;
    /** A gesture only starts once the worker has stood idle this long, so short waits stay still. */
    static final int SETTLE = 40;
    /** The arm pitch of the folded-arms pose; the renderer swings the folded part to the same angle. */
    public static final float FOLD_PITCH = 36;

    private static final float FADE_IN = 1 / 8F, FADE_OUT = 1 / 5F;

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
            float leftLegPitch,
            float rightLegPitch,
            float leftLegLift,
            float rightLegLift,
            boolean folded,
            float eyelids,
            float weight) {
        public static final Pose REST = new Pose(0, 0, 0, 0, 0, 0, 0, 0, 0, -8, 8, 0, 0, 0, 0, false, 0, 0);
    }

    /** One planned gesture inside a slot: what, which mirror/variation, when it starts and how long it lasts. */
    public record Plan(int fidget, int variant, int start, int duration) {
        public static final Plan NONE = new Plan(FisheryIdleAnimation.NONE, 0, 0, 0);
    }

    /** The gesture playing at one instant. */
    public record Moment(int fidget, int variant, float elapsed, int duration) {
        public static final Moment NONE = new Moment(FisheryIdleAnimation.NONE, 0, 0, 0);

        public boolean active() {
            return fidget != FisheryIdleAnimation.NONE;
        }
    }

    private FisheryIdleAnimation() {}

    public static int duration(int fidget, int variant) {
        int v = Math.floorMod(variant, 4);
        return switch (fidget) {
            case LOOKOUT -> 96 + v * 4;
            case PEER -> 110 + v * 4;
            case FOOT_TAP -> 102 + (v >> 1) * 16;
            case ARMS_CROSSED -> 120 + v * 4;
            case YAWN -> 84;
            case STRETCH -> 86;
            case HEAD_SCRATCH -> 64 + v * 3;
            case HUM -> 110;
            case DOZE -> 150;
            case CHECK_RAIN -> 88;
            case RELAX -> 96 + v * 3;
            case KICK_PEBBLE -> 72;
            case TWIDDLE -> 80 + v * 4;
            case SIT -> 150 + (v >> 1) * 20;
            case WIND_KEY -> 100;
            case SNEEZE -> 72;
            case SWAT_FLY -> 112;
            case JIG -> 120;
            case STARGAZE -> 140 + (v >> 1) * 10;
            default -> 0;
        };
    }

    /** Relative likelihood of each gesture: a tendency, so every personality still does everything sometimes. */
    static int weight(int fidget, FisheryCrewPersonality personality, boolean night, boolean rain) {
        int[] table =
                switch (personality) {
                        // LOOKOUT PEER TAP CROSSED YAWN STRETCH SCRATCH HUM DOZE RAIN RELAX KICK TWIDDLE
                        // SIT WIND SNEEZE SWAT JIG STARGAZE
                    case SHY -> new int[] {3, 6, 1, 1, 3, 2, 4, 3, 2, 2, 1, 6, 7, 3, 3, 2, 2, 1, 4};
                    case SHOW_OFF -> new int[] {7, 3, 2, 2, 2, 6, 1, 4, 1, 2, 8, 2, 1, 1, 4, 2, 3, 8, 2};
                    case GRUMBLER -> new int[] {3, 3, 8, 8, 4, 2, 3, 1, 3, 3, 2, 2, 1, 6, 2, 3, 6, 1, 1};
                    case STORYTELLER -> new int[] {5, 5, 1, 1, 4, 3, 4, 7, 3, 2, 2, 2, 2, 4, 2, 2, 2, 3, 6};
                };
        if (fidget < FIRST || fidget > LAST) return 0;
        int w = table[fidget - FIRST] * 4;
        return switch (fidget) {
                // Nobody shades their eyes from a sun that has set, or checks for rain under a clear sky.
            case LOOKOUT -> night ? 0 : w;
            case CHECK_RAIN -> rain ? w * 3 : 0;
            case DOZE -> night ? w * 3 : w / 4;
            case YAWN -> night ? w * 2 : w;
            case HUM, JIG -> rain ? w / 2 : w;
                // Stars only come out at night, and nobody sits down in the rain.
            case STARGAZE -> night && !rain ? w * 3 : 0;
            case SIT -> rain ? 0 : w;
            default -> w;
        };
    }

    /** Chance, out of 100, that a slot holds a gesture at all. */
    static int liveliness(FisheryCrewPersonality personality) {
        return switch (personality) {
            case SHY -> 55;
            case SHOW_OFF -> 80;
            case GRUMBLER -> 62;
            case STORYTELLER -> 70;
        };
    }

    static boolean night(long timeOfDay) {
        long t = Math.floorMod(timeOfDay, 24000L);
        return t >= 12600 && t < 23400;
    }

    static int phase(UUID identity) {
        return FisheryCrewAudio.variation(identity, 4049, SLOT);
    }

    public static Plan plan(UUID identity, long slot, FisheryCrewPersonality personality, boolean night, boolean rain) {
        if (FisheryCrewAudio.variation(identity, slot * 7 + 1, 100) >= liveliness(personality)) return Plan.NONE;
        int total = 0;
        for (int f = FIRST; f <= LAST; f++) total += weight(f, personality, night, rain);
        if (total <= 0) return Plan.NONE;
        int choice = FisheryCrewAudio.variation(identity, slot * 7 + 2, total), fidget = FIRST;
        for (int f = FIRST; f <= LAST; f++) {
            choice -= weight(f, personality, night, rain);
            if (choice < 0) {
                fidget = f;
                break;
            }
        }
        int variant = FisheryCrewAudio.variation(identity, slot * 7 + 3, 4);
        int duration = duration(fidget, variant);
        int start = 12 + FisheryCrewAudio.variation(identity, slot * 7 + 4, Math.max(1, SLOT - duration - 24));
        return new Plan(fidget, variant, start, duration);
    }

    /** Per-worker state on each side: this slot's plan, how long the worker has stood idle and the fade weight. */
    public static final class Clock {
        private long slot = Long.MIN_VALUE, idleSince = -1;
        private Plan plan = Plan.NONE;
        private float blend, previousBlend;

        /**
         * Once per tick. The plan is chosen once per slot, so a change of weather or time never swaps a gesture
         * part-way. With {@code fade} the pose eases in and out (client); without it, idling starts and stops at
         * once (server).
         */
        public void tick(
                UUID identity,
                long time,
                boolean idle,
                FisheryCrewPersonality personality,
                long timeOfDay,
                boolean rain,
                boolean fade) {
            long current = Math.floorDiv(time + phase(identity), SLOT);
            if (current != slot) {
                slot = current;
                plan = FisheryIdleAnimation.plan(identity, current, personality, night(timeOfDay), rain);
            }
            previousBlend = blend;
            if (idle) {
                if (idleSince < 0 || idleSince > time) idleSince = time;
                blend = fade ? Math.min(1, blend + FADE_IN) : 1;
            } else {
                blend = fade ? Math.max(0, blend - FADE_OUT) : 0;
                if (blend <= 0) idleSince = -1;
            }
        }

        public float blend(float partial) {
            return previousBlend + (blend - previousBlend) * Math.clamp(partial, 0, 1);
        }

        public Moment moment(UUID identity, long time, float partial) {
            if (idleSince < 0 || plan.fidget() == NONE) return Moment.NONE;
            float elapsed = Math.floorMod(time + phase(identity), SLOT) + partial - plan.start();
            if (elapsed < 0 || elapsed >= plan.duration()) return Moment.NONE;
            // Only a worker already settled when the gesture was due starts it; an interrupted one fades out.
            if (time - idleSince + partial < elapsed + SETTLE) return Moment.NONE;
            return new Moment(plan.fidget(), plan.variant(), elapsed, plan.duration());
        }
    }

    /** A short blink every few seconds at an individual rhythm: 0 open, 1 shut. */
    public static float blink(UUID identity, float time) {
        if (!Float.isFinite(time)) return 0;
        long window = (long) Math.floor(time / 90);
        float at = time - window * 90 - (10 + FisheryCrewAudio.variation(identity, window, 70));
        return bump(0, 5, at);
    }

    public static Pose pose(Moment moment) {
        return pose(moment.fidget(), moment.variant(), moment.elapsed(), moment.duration());
    }

    public static Pose pose(int fidget, int variant, float elapsed, int duration) {
        if (fidget < FIRST || fidget > LAST || duration <= 0) return Pose.REST;
        float t = Float.isFinite(elapsed) ? Math.clamp(elapsed, 0, duration) : duration;
        int v = Math.floorMod(variant, 4);
        float size = 1 + (v - 1.5F) * .05F;
        float e = smooth(0, 10, t) * (1 - smooth(duration - 12, duration, t));
        float pitch = 0, roll = 0, yaw = 0, height = 0, headPitch = 0, headYaw = 0, headRoll = 0;
        // The right arm and leg lead every gesture; odd variants mirror it to the left.
        float left = 0, right = 0, leftRoll = -8, rightRoll = 8;
        float leftLeg = 0, rightLeg = 0, leftLift = 0, rightLift = 0, lids = 0;
        boolean folded = false;
        switch (fidget) {
            case LOOKOUT -> {
                // A hand up to the hat brim, gazing down the river and slowly sweeping the horizon.
                e = smooth(0, 12, t) * (1 - smooth(duration - 14, duration, t));
                float sweep = 20 * size - 40 * size * smooth(30, 30 + duration * .36F, t);
                right = 128 + bump(16, 24, t) * 4;
                rightRoll = 18;
                left = -6;
                leftRoll = -10;
                yaw = sweep * .8F;
                headYaw = sweep * .3F;
                headPitch = 5;
                headRoll = -3;
                pitch = -3;
                height = .25F;
            }
            case PEER -> {
                // Hands clasped behind its back, it looks one way, then the other, then back.
                float amount = 32 + v * 3;
                float look = amount * smooth(8, 20, t)
                        - 2 * amount * smooth(44, 58, t)
                        + amount * smooth(duration - 32, duration - 22, t);
                left = -30;
                right = -30;
                leftRoll = 16;
                rightRoll = -16;
                headYaw = look;
                yaw = look * .25F;
                headPitch = -3 - 3 * (bump(20, 44, t) + bump(58, duration - 32, t));
                pitch = -4;
            }
            case FOOT_TAP -> {
                // Arms folded, head tilted, one foot tapping: hurry up, boat.
                folded = true;
                rightLift = tap(t, 14, duration - 16);
                rightLeg = rightLift * 16;
                roll = 3;
                headRoll = 9;
                headPitch = -2 - 2 * tapContact(t, 14, duration - 16);
                left = right = FOLD_PITCH;
                leftRoll = rightRoll = 0;
                lids = (v & 2) != 0 ? .45F : .3F;
            }
            case ARMS_CROSSED -> {
                // Arms folded and leaning back, a slow sideways look and a firm little nod.
                folded = true;
                left = right = FOLD_PITCH;
                leftRoll = rightRoll = 0;
                pitch = 4;
                roll = 2 * (float) Math.sin(t * .05);
                headYaw = 18 * size * (smooth(26, 40, t) - smooth(76, 90, t));
                headPitch = -9 * bump(54, 70, t) + 2;
                lids = .3F;
            }
            case YAWN -> {
                // A big two-armed yawn on tiptoe, eyes squeezed shut, then a sleepy shake of the head.
                float up = smooth(2, 20, t) * (1 - smooth(44, 60, t));
                float tremble = bump(20, 46, t) * (float) Math.sin(t * 1.3);
                e = smooth(0, 6, t) * (1 - smooth(duration - 14, duration, t));
                left = right = 165 * up + tremble * 3;
                leftRoll = -8 + 30 * up;
                rightRoll = 8 - 30 * up;
                headPitch = 20 * up - 6 * bump(52, 66, t);
                headRoll = 3 * tremble;
                headYaw = 7 * bump(64, 80, t) * (float) Math.sin(t * .7);
                pitch = 6 * up;
                height = .3F * up;
                lids = Math.max(smooth(6, 16, t) * (1 - smooth(52, 62, t)), .4F * bump(64, 78, t));
            }
            case STRETCH -> {
                // Both arms pushed out in front, leaning back, then a slow twist one way and the other.
                float reach = smooth(4, 16, t) * (1 - smooth(62, 74, t));
                float twist = 24 * size * (float) Math.sin(Math.PI * smooth(20, 60, t) * 2) * reach;
                left = right = 94 * reach;
                leftRoll = -8 + 18 * reach;
                rightRoll = 8 - 18 * reach;
                pitch = 5 * reach;
                height = .15F * reach;
                yaw = twist;
                headYaw = -.45F * twist;
                headPitch = 6 * reach;
                lids = .55F * reach;
            }
            case HEAD_SCRATCH -> {
                // A puzzled scratch under the hat with the head tilted.
                float scratch = bump(12, duration - 12, t);
                right = 142 + 4 * scratch * (float) Math.sin(t * 2.2);
                rightRoll = -4 + 5 * scratch * (float) Math.sin(t * 2.2 + 1);
                left = 10;
                leftRoll = -14;
                headRoll = 9;
                headPitch = -4;
                height = .1F * bump(14, 26, t);
            }
            case HUM -> {
                // Rocking from foot to foot, whistling a tune, eyes half closed.
                double beat = 2 * Math.PI * t / 40;
                float sway = (float) Math.sin(beat);
                roll = 4 * sway;
                headRoll = -6 * (float) Math.sin(beat + .6);
                headPitch = 4;
                right = 8 * sway;
                left = -8 * sway;
                rightLift = .35F * Math.max(0, sway);
                leftLift = .35F * Math.max(0, -sway);
                height = .1F * Math.abs((float) Math.sin(beat * 2));
                lids = .45F;
            }
            case DOZE -> {
                // Nodding off on its feet, then a jolt awake and a quick look round to see if anyone noticed.
                float drift = smooth(20, 85, t) * (1 - smooth(90, 94, t));
                float jolt = bump(90, 104, t);
                float glance = bump(98, 132, t);
                headPitch = -24 * drift + 8 * size * bump(46, 60, t) * drift + 8 * jolt;
                headYaw = 22 * size * glance * (float) Math.sin((t - 98) * .35);
                pitch = -4 * drift;
                height = -.15F * drift + .35F * jolt;
                left = -3 * drift;
                right = -3 * drift;
                leftRoll = -8 + 4 * drift - 18 * jolt;
                rightRoll = 8 - 4 * drift + 18 * jolt;
                lids = Math.max(0, smooth(4, 40, t) * .85F * (1 - smooth(90, 93, t)) + .1F * bump(50, 70, t));
            }
            case CHECK_RAIN -> {
                // A palm held out to feel the rain, a look up at the clouds, then a wet little shiver.
                float out = smooth(4, 16, t) * (1 - smooth(46, 58, t));
                float shiver = bump(52, 72, t);
                right = 78 * out + 3 * out * (float) Math.sin(t * .9);
                rightRoll = 8;
                headPitch = 26 * smooth(2, 14, t) - 34 * bump(30, 50, t) * out;
                headPitch *= 1 - smooth(56, 70, t);
                roll = 2.5F * shiver * (float) Math.sin(t * 2.4);
                headRoll = -2 * shiver * (float) Math.sin(t * 2.4);
                height = .05F * shiver;
            }
            case RELAX -> {
                // Hands laced behind its head, leaning back to admire its dock, with a satisfied nod.
                float up = smooth(2, 16, t) * (1 - smooth(duration - 18, duration - 4, t));
                left = right = -150 * up;
                leftRoll = -8 - 10 * up;
                rightRoll = 8 + 10 * up;
                pitch = 6;
                height = .15F;
                headPitch = 8 - 9 * bump(48, 62, t);
                headYaw = 10 * size * (float) Math.sin(t * .06);
                roll = 2 * (float) Math.sin(t * .09);
                lids = .3F;
            }
            case KICK_PEBBLE -> {
                // Eyes on the deck, a little kick, then watching the pebble skip away.
                float wind = bump(14, 26, t), kick = bump(24, 36, t);
                rightLeg = -18 * wind + 32 * kick;
                rightLift = .2F * (wind + kick);
                roll = 3 * (wind + kick);
                pitch = 3 * kick;
                left = 18 * kick;
                right = -12 * kick;
                float follow = smooth(30, 50, t);
                headPitch = -16 * (1 - follow) - 4 * follow;
                headYaw = -18 * size * follow;
            }
            case TWIDDLE -> {
                // Shy: hands together in front, twiddling, glancing about.
                float twiddle = 4 * (float) Math.sin(t * 1.1);
                left = 34 + twiddle;
                right = 34 - twiddle;
                leftRoll = 24;
                rightRoll = -24;
                headPitch = -8;
                headYaw = 10 * (float) Math.sin(t * .12);
                headRoll = 5;
                yaw = 6 * (float) Math.sin(2 * Math.PI * t / 50);
            }
            case SIT -> {
                // Plonks down on the step, legs out in front, swings its feet a while, then hops back up.
                float down = smooth(4, 20, t) * (1 - smooth(duration - 24, duration - 8, t));
                height = -3.6F * down;
                leftLift = rightLift = -3.6F * down;
                float swing = 7
                        * (float) Math.sin(t * .16)
                        * smooth(24, 34, t)
                        * (1 - smooth(duration - 34, duration - 24, t));
                leftLeg = 82 * down + swing;
                rightLeg = 82 * down - swing;
                left = right = 30 * down;
                leftRoll = -8 - 14 * down;
                rightRoll = 8 + 14 * down;
                pitch = -6 * down;
                headYaw = 16 * size * (float) Math.sin(t * .045);
                headPitch = 4 * down + 3 * (float) Math.sin(t * .07);
            }
            case WIND_KEY -> {
                // Reaches over its shoulder for its own wind-up key and gives it three turns, then a happy shiver.
                float reach = smooth(6, 18, t) * (1 - smooth(66, 78, t));
                float turns = (float) Math.sin(Math.max(0, t - 18) * Math.PI / 16)
                        * smooth(18, 24, t)
                        * (1 - smooth(62, 68, t));
                right = -48 * reach;
                rightRoll = 8 + (30 + 18 * turns) * reach;
                left = 12 * reach;
                headRoll = -10 * reach;
                headPitch = 6 * reach;
                float shiver = bump(72, 92, t);
                roll = 4 * (float) Math.sin(t * 1.1) * shiver;
                height = .5F * shiver;
                lids = .5F * bump(70, 90, t);
            }
            case SNEEZE -> {
                // A tickle, a wind-up with eyes screwed shut, a fierce "atchoo" forward, and a dazed shake.
                float build = smooth(6, SNEEZE_TICK - 2, t) * (1 - smooth(SNEEZE_TICK - 2, SNEEZE_TICK + 1, t));
                float burst = smooth(SNEEZE_TICK - 2, SNEEZE_TICK + 1, t)
                        * (1 - smooth(SNEEZE_TICK + 4, SNEEZE_TICK + 18, t));
                headPitch = -18 * build + 16 * burst;
                pitch = -6 * build + 9 * burst;
                left = right = 34 * build + 20 * burst;
                leftRoll = -8 - 12 * build;
                rightRoll = 8 + 12 * build;
                lids = Math.max(build, burst * .8F);
                float daze = bump(SNEEZE_TICK + 8, duration - 10, t);
                headYaw = 12 * (float) Math.sin(t * .55) * daze;
                height = -.3F * burst;
            }
            case SWAT_FLY -> {
                // Follows a buzzing fly with its eyes, swats at it twice, then peers into its cupped hands.
                float track = smooth(4, 14, t) * (1 - smooth(46, 52, t));
                headYaw = 22 * size * (float) Math.sin(t * .19) * track;
                headPitch = (-10 + 6 * (float) Math.sin(t * .31)) * track;
                float swat = bump(46, 60, t), again = bump(64, 78, t);
                right = 120 * swat + 60 * again;
                rightRoll = 8 - 30 * swat + 22 * again;
                left = 20 * swat + 110 * again;
                leftRoll = -8 - 26 * again;
                float look = smooth(78, 86, t) * (1 - smooth(duration - 16, duration - 6, t));
                left += 46 * look;
                right += 46 * look;
                leftRoll += 22 * look;
                rightRoll -= 22 * look;
                headPitch += 16 * look;
                pitch = 4 * look + 3 * swat;
                height = .25F * again;
            }
            case JIG -> {
                // A little clockwork jig: hop from foot to foot, arms swinging, a twirl of the head.
                float dance = smooth(8, 16, t) * (1 - smooth(duration - 20, duration - 10, t));
                float beat = (float) Math.sin((t - 8) * Math.PI / 10);
                leftLift = Math.max(0, beat) * 1.6F * dance;
                rightLift = Math.max(0, -beat) * 1.6F * dance;
                leftLeg = 18 * Math.max(0, beat) * dance;
                rightLeg = 18 * Math.max(0, -beat) * dance;
                height = Math.abs(beat) * .45F * dance;
                left = (30 + 40 * beat) * dance;
                right = (30 - 40 * beat) * dance;
                leftRoll = -8 - 20 * dance;
                rightRoll = 8 + 20 * dance;
                roll = 5 * beat * dance;
                yaw = 10 * (float) Math.sin(t * .08) * dance;
                headRoll = -6 * beat * dance;
            }
            case STARGAZE -> {
                // Leans back to the night sky, traces a constellation with one finger, and lets out a happy sigh.
                float back = smooth(4, 20, t) * (1 - smooth(duration - 22, duration - 8, t));
                pitch = -8 * back;
                headPitch = -30 * back;
                float trace = smooth(24, 34, t) * (1 - smooth(duration - 44, duration - 32, t));
                right = (150 + 12 * (float) Math.sin(t * .09)) * trace;
                rightRoll = 8 + (-20 + 16 * (float) Math.sin(t * .13)) * trace;
                headYaw = 14 * size * (float) Math.sin(t * .05) * back;
                left = 10 * back;
                lids = .2F * bump(duration - 40, duration - 16, t);
            }
            default -> e = 0;
        }
        if ((v & 1) != 0) {
            float tmp = left;
            left = right;
            right = tmp;
            tmp = leftRoll;
            leftRoll = -rightRoll;
            rightRoll = -tmp;
            tmp = leftLeg;
            leftLeg = rightLeg;
            rightLeg = tmp;
            tmp = leftLift;
            leftLift = rightLift;
            rightLift = tmp;
            roll = -roll;
            yaw = -yaw;
            headYaw = -headYaw;
            headRoll = -headRoll;
        }
        return new Pose(
                pitch * e,
                roll * e,
                yaw * e,
                height * e,
                headPitch * e,
                headYaw * e,
                headRoll * e,
                left * e,
                right * e,
                -8 + (leftRoll + 8) * e,
                8 + (rightRoll - 8) * e,
                leftLeg * e,
                rightLeg * e,
                leftLift * e,
                rightLift * e,
                folded && e > .97F,
                lids * e,
                e);
    }

    /** Sound beats: arm movements rustle, taps tap, yawns and jolts are voiced. */
    public static int cue(int fidget, int variant, int elapsed) {
        int v = Math.floorMod(variant, 4), duration = duration(fidget, variant);
        if (elapsed < 0 || elapsed >= duration) return CUE_NONE;
        return switch (fidget) {
            case LOOKOUT, PEER, ARMS_CROSSED, HEAD_SCRATCH, TWIDDLE -> elapsed == 5
                    ? CUE_RUSTLE
                    : fidget == ARMS_CROSSED && elapsed == 62 + v ? CUE_GRUMBLE : CUE_NONE;
            case FOOT_TAP -> elapsed == 5
                    ? CUE_RUSTLE
                    : elapsed >= 14 && elapsed < duration - 16 && (elapsed - 14) % 8 == 5 ? CUE_TAP : CUE_NONE;
            case YAWN -> elapsed == 4 ? CUE_RUSTLE : elapsed == 18 ? CUE_YAWN : CUE_NONE;
            case STRETCH -> elapsed == 8 || elapsed == 44 ? CUE_RUSTLE : CUE_NONE;
                // Two whistled phrases of under two seconds each, with the notes drifting up during them.
            case HUM -> elapsed == 14 || elapsed == 62 ? CUE_WHISTLE : CUE_NONE;
            case DOZE -> elapsed == 92 ? CUE_STARTLE : elapsed == 100 ? CUE_TAP : CUE_NONE;
            case CHECK_RAIN -> elapsed == 6 || elapsed == 54 ? CUE_RUSTLE : CUE_NONE;
            case RELAX -> elapsed == 5 ? CUE_RUSTLE : elapsed == 52 ? CUE_CHUCKLE : CUE_NONE;
            case KICK_PEBBLE -> elapsed == 16 ? CUE_RUSTLE : elapsed == 28 ? CUE_TAP : CUE_NONE;
            case SIT -> elapsed == 14 || elapsed == duration - 12 ? CUE_TAP : elapsed == 6 ? CUE_RUSTLE : CUE_NONE;
            case WIND_KEY -> elapsed == 10
                    ? CUE_RUSTLE
                    : elapsed == 26 || elapsed == 42 || elapsed == 58
                            ? CUE_TAP
                            : elapsed == 76 ? CUE_CHUCKLE : CUE_NONE;
            case SNEEZE -> elapsed == 12 ? CUE_RUSTLE : elapsed == SNEEZE_TICK ? CUE_STARTLE : CUE_NONE;
            case SWAT_FLY -> elapsed == 52 || elapsed == 70
                    ? CUE_TAP
                    : elapsed == 90 ? (v >> 1 == 0 ? CUE_CHUCKLE : CUE_GRUMBLE) : CUE_NONE;
            case JIG -> elapsed >= 18 && elapsed < duration - 20 && (elapsed - 18) % 10 == 0 ? CUE_TAP : CUE_NONE;
            case STARGAZE -> elapsed == 8 ? CUE_RUSTLE : elapsed == duration - 30 ? CUE_HUM : CUE_NONE;
            default -> CUE_NONE;
        };
    }

    /** Ticks at which a whistling worker lets a musical note drift up. */
    public static boolean humNote(int fidget, int elapsed) {
        return fidget == HUM && (elapsed == 20 || elapsed == 50 || elapsed == 80);
    }

    /** The lift of a tapping foot: up briskly, down on the beat, eight ticks a tap. */
    private static float tap(float t, float from, float to) {
        if (t < from || t >= to) return 0;
        float p = ((t - from) % 8) / 8;
        return p < .62F ? .8F * (float) Math.pow(Math.sin(Math.PI * p / .62F), 2) : 0;
    }

    private static float tapContact(float t, float from, float to) {
        if (t < from || t >= to) return 0;
        float p = ((t - from) % 8) / 8;
        return bump(.55F, .9F, p);
    }

    static float bump(float from, float to, float value) {
        float middle = (from + to) / 2;
        return smooth(from, middle, value) * (1 - smooth(middle, to, value));
    }
}
