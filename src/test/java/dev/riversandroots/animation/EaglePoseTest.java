package dev.riversandroots.animation;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

final class EaglePoseTest {
    static final Map<String, EaglePose.Input> SAMPLES = new LinkedHashMap<>();

    static {
        SAMPLES.put("perched", new EaglePose.Input(0, 0, 0, 0, 0, 0, 0, 0, 0, 20));
        SAMPLES.put("feeding", new EaglePose.Input(0, 0, 1, 0, 0, 0, 0, 0, 0, 3.5F));
        SAMPLES.put("mantling", new EaglePose.Input(0, 0, .5F, 0, 0, 0, 0, 0, 0, 3.5F));
        SAMPLES.put("taking_off", new EaglePose.Input(.2F, 0, 0, .2F, .5F, 0, 0, 0, 0, 0));
        SAMPLES.put("gliding", new EaglePose.Input(1, 0, 0, 0, 0, 0, 0, 0, 0, 0));
        SAMPLES.put("banking", new EaglePose.Input(1, 0, 0, 0, 0, -.45F, 0, 0, 5, 0));
        SAMPLES.put("beat_top", new EaglePose.Input(1, 0, 0, 1, -1.57F, 0, 0, 0, -10, 0));
        SAMPLES.put("downstroke", new EaglePose.Input(1, 0, 0, 1, 0, 0, 0, 0, -10, 0));
        SAMPLES.put("beat_bottom", new EaglePose.Input(1, 0, 0, 1, 1.57F, 0, 0, 0, -10, 0));
        SAMPLES.put("upstroke", new EaglePose.Input(1, 0, 0, 1, 3.14F, 0, 0, 0, -10, 0));
        SAMPLES.put("stoop", new EaglePose.Input(1, 1, 0, 0, 0, 0, 0, 0, 45, 0));
    }

    private static final int WING = EaglePose.Part.WING.ordinal(), HAND = EaglePose.Part.HAND.ordinal();

    private static float[][] pose(String sample) {
        return EaglePose.pose(SAMPLES.get(sample));
    }

    @Test
    void everyPoseIsFiniteAndTheRightSideMirrorsTheLeft() {
        for (var sample : SAMPLES.entrySet()) {
            float[][] pose = EaglePose.pose(sample.getValue());
            for (float[] part : pose) {
                for (float value : part) assertTrue(Float.isFinite(value), sample.getKey());
                float[] right = EaglePose.mirror(part);
                assertEquals(part[EaglePose.PITCH], right[EaglePose.PITCH]);
                assertEquals(-part[EaglePose.YAW], right[EaglePose.YAW]);
                assertEquals(-part[EaglePose.ROLL], right[EaglePose.ROLL]);
            }
        }
    }

    @Test
    void theWingFoldsInAZWithItsUpperSideOut() {
        Skeleton perched = new Skeleton(pose("perched"));
        assertTrue(
                perched.inBody(EaglePose.Part.WING, 0, -1, 0).x > .9,
                "Folded, the arm shows its upper side, not its underside");
        assertTrue(perched.inBody(EaglePose.Part.WING, 1, 0, 0).z < -.9, "and points forward from the elbow");
        assertTrue(perched.inBody(EaglePose.Part.HAND, 1, 0, 0).z > .9, "while the hand folds back from the wrist");
        assertTrue(perched.inBody(EaglePose.Part.HAND, 0, -1, 0).x > .9, "upper side out too");
        for (Vector3f tip : perched.fingerTips()) {
            Vector3f inBody = perched.toBody(tip);
            assertTrue(inBody.z > 5, "so the primaries reach back past the body, alongside the tail: " + inBody);
            assertTrue(tip.y < Skeleton.GROUND, "clear of the ground: " + tip);
        }
    }

    @Test
    void wingsSpreadAndBeatWithTheWristInTheAir() {
        float[][] gliding = pose("gliding");
        assertTrue(Math.abs(gliding[WING][EaglePose.YAW]) < .05, "Gliding, the wings are spread straight out");
        assertTrue(Math.abs(gliding[WING][EaglePose.ROLL]) < .1, "and held flat, as white-tailed eagles soar");
        assertTrue(gliding[EaglePose.Part.FINGERS.ordinal()][EaglePose.ROLL] < 0, "with the fingers turned up");
        assertTrue(
                pose("beat_bottom")[WING][EaglePose.ROLL] - pose("beat_top")[WING][EaglePose.ROLL] > .8,
                "A climbing beat is slow and deep");
        float[][] down = pose("downstroke"), up = pose("upstroke");
        assertTrue(down[HAND][EaglePose.PITCH] > .1, "On the downstroke the hand twists leading edge down to pull");
        assertTrue(Math.abs(down[HAND][EaglePose.YAW]) < .15, "spread out from the wrist");
        assertTrue(up[HAND][EaglePose.YAW] < down[HAND][EaglePose.YAW] - .4, "On the upstroke the wrist flexes");
        assertTrue(new Skeleton(up).inBody(EaglePose.Part.HAND, 1, 0, 0).z > .5, "sweeping the hand back");
        assertTrue(up[HAND][EaglePose.PITCH] < 0, "and turning it up to slip the air");
        Skeleton stoop = new Skeleton(pose("stoop"));
        assertTrue(stoop.inBody(EaglePose.Part.WING, 1, 0, 0).z > .3, "In a stoop the arms sweep back");
        assertTrue(stoop.inBody(EaglePose.Part.HAND, 1, 0, 0).z > .6, "and the hands fold back along the body");
        assertTrue(pose("stoop")[EaglePose.Part.LEG.ordinal()][EaglePose.PITCH] < 0, "while the talons reach forward");
    }

    @Test
    void mantlingDroopsTheWingsForwardToTheGround() {
        Skeleton feeding = new Skeleton(pose("feeding"));
        assertTrue(feeding.inBody(EaglePose.Part.WING, 0, -1, 0).y < -.8, "The arms spread, upper side up");
        float lowest = feeding.lowestWingPoint();
        assertTrue(lowest > Skeleton.GROUND - 1.5F && lowest <= Skeleton.GROUND, "the primaries just touch down");
        for (Vector3f tip : feeding.fingerTips())
            assertTrue(tip.z < -3, "out in front, either side of the kill: " + tip);
    }

    /**
     * The wings open and close while the bird is still on the ground: on landing the body takes 14 ticks to settle
     * while the wingbeat dies away more slowly. Ticked as the entity ticks it, from every point in the beat.
     */
    @Test
    void wingsNeverGoThroughTheGroundTakingOffOrLanding() {
        for (int start = 0; start < 32; start++) {
            float phase0 = start * (float) (2 * Math.PI) / 32;
            for (int kind = 0; kind < 3; kind++) {
                boolean takingOff = kind == 0, toFeed = kind == 2;
                float flight = takingOff ? 0 : 1, flap = takingOff ? 0 : 1, feed = 0, phase = phase0;
                for (int tick = 0; tick < (takingOff ? 6 : 24); tick++) {
                    flight = takingOff ? Math.min(1, flight + .07F) : Math.max(0, flight - .07F);
                    flap = takingOff ? Math.min(1, flap + .05F) : Math.max(0, flap - .05F);
                    if (toFeed) feed = Math.min(1, feed + .08F);
                    phase += .3F + .12F * flap;
                    var in = new EaglePose.Input(flight, 0, feed, flap, phase, 0, 0, 0, 0, tick);
                    float lowest = new Skeleton(EaglePose.pose(in)).lowestWingPoint();
                    assertTrue(
                            lowest <= Skeleton.GROUND,
                            (takingOff ? "taking off" : toFeed ? "landing on a kill" : "landing") + ", tick " + tick
                                    + " from phase " + phase0 + ": a wing reaches " + (lowest - Skeleton.GROUND)
                                    + " below the ground");
                }
            }
        }
    }

    /**
     * Opening for take-off or folding after landing, the hand swings from along the tail to out at the side. It should
     * sweep level with the back or above it, never hang down below the body as a flat panel on the way.
     */
    @Test
    void theHandNeverHangsAsTheWingsOpenOrClose() {
        for (int step = 0; step <= 40; step++) {
            float flight = step / 100F;
            Skeleton s = new Skeleton(EaglePose.pose(new EaglePose.Input(flight, 0, 0, 0, 0, 0, 0, 0, 0, 0)));
            Vector3f hand = s.inBody(EaglePose.Part.HAND, 1, 0, 0);
            assertTrue(hand.y < .2F, "flight " + flight + ": the hand points " + hand + " in the body's frame");
            assertTrue(s.lowestWingPoint() <= Skeleton.GROUND, "flight " + flight + ": a wing is in the ground");
        }
    }

    /** Writes the sample poses where art previews can read them: build/eagle-poses.json. */
    @Test
    void samplesForPreviews() throws Exception {
        StringBuilder json = new StringBuilder("{\n");
        int n = 0;
        for (var sample : SAMPLES.entrySet()) {
            float[][] pose = EaglePose.pose(sample.getValue());
            json.append("  \"").append(sample.getKey()).append("\": {");
            for (EaglePose.Part part : EaglePose.Part.values()) {
                float[] p = pose[part.ordinal()];
                json.append('"').append(part.name().toLowerCase()).append("\": [");
                for (int i = 0; i < 6; i++) json.append(i > 0 ? ", " : "").append(p[i]);
                json.append(part.ordinal() + 1 < pose.length ? "], " : "]");
            }
            json.append(++n < SAMPLES.size() ? "},\n" : "}\n");
        }
        Path out = Path.of("build/eagle-poses.json");
        Files.createDirectories(out.getParent());
        Files.writeString(out, json.append("}\n").toString());
    }

    /**
     * The body and left wing as WhiteTailedEagleModelData builds them, posed as ModelPart poses them: each part
     * turned by roll, then yaw, then pitch about its pivot, its pivot moved in its parent's frame. Model units: x the
     * bird's left, y down, -z forward, the feet standing at y = 24.
     */
    private static final class Skeleton {
        static final float GROUND = 24;
        private static final float[][] PIVOTS = {
            {0, 24 - 8.5F, 0}, // body, under the model's root at y 24
            {3, -2, -2.5F}, // wing, on the body
            {8, 0, 0}, // hand, on the wing
            {7, 0, 0} // fingers, on the hand
        };
        private static final EaglePose.Part[] CHAIN = {
            EaglePose.Part.BODY, EaglePose.Part.WING, EaglePose.Part.HAND, EaglePose.Part.FINGERS
        };
        /** Each wing part's cubes: corner, then size. */
        private static final Map<EaglePose.Part, float[][]> CUBES = Map.of(
                EaglePose.Part.WING, new float[][] {{0, -.5F, -.5F, 8, 1, 7}},
                EaglePose.Part.HAND, new float[][] {{0, -.5F, -.5F, 7, 1, 6}},
                EaglePose.Part.FINGERS,
                        new float[][] {
                            {0, -.5F, -.5F, 4, 1, 1},
                            {0, -.5F, 1, 5, 1, 1},
                            {0, -.5F, 2.5F, 4, 1, 1},
                            {0, -.5F, 4, 3, 1, 1}
                        });

        private final Map<EaglePose.Part, Matrix3f> turn = new EnumMap<>(EaglePose.Part.class);
        private final Map<EaglePose.Part, Vector3f> origin = new EnumMap<>(EaglePose.Part.class);

        Skeleton(float[][] pose) {
            Matrix3f parentTurn = new Matrix3f();
            Vector3f parentOrigin = new Vector3f();
            for (int i = 0; i < CHAIN.length; i++) {
                float[] p = pose[CHAIN[i].ordinal()];
                Vector3f pivot = new Vector3f(
                        PIVOTS[i][0] + p[EaglePose.X], PIVOTS[i][1] + p[EaglePose.Y], PIVOTS[i][2] + p[EaglePose.Z]);
                Vector3f at = parentTurn.transform(pivot).add(parentOrigin);
                Matrix3f local = new Matrix3f().rotationZYX(p[EaglePose.ROLL], p[EaglePose.YAW], p[EaglePose.PITCH]);
                Matrix3f world = new Matrix3f(parentTurn).mul(local);
                turn.put(CHAIN[i], world);
                origin.put(CHAIN[i], at);
                parentTurn = world;
                parentOrigin = at;
            }
        }

        /** A direction given in a part's own frame, seen in the body's frame. */
        Vector3f inBody(EaglePose.Part part, float x, float y, float z) {
            Matrix3f bodyToWorld = turn.get(EaglePose.Part.BODY);
            return new Matrix3f(bodyToWorld)
                    .transpose()
                    .transform(turn.get(part).transform(new Vector3f(x, y, z)));
        }

        /** A point in the model, in the body's frame (from the body's pivot). */
        Vector3f toBody(Vector3f point) {
            Matrix3f bodyToWorld = turn.get(EaglePose.Part.BODY);
            return new Matrix3f(bodyToWorld)
                    .transpose()
                    .transform(new Vector3f(point).sub(origin.get(EaglePose.Part.BODY)));
        }

        /** Where a point given in a part's own frame is in the model. */
        Vector3f point(EaglePose.Part part, float x, float y, float z) {
            return turn.get(part).transform(new Vector3f(x, y, z)).add(origin.get(part));
        }

        /** The ends of the four primaries, in the model. */
        Vector3f[] fingerTips() {
            float[][] cubes = CUBES.get(EaglePose.Part.FINGERS);
            Vector3f[] tips = new Vector3f[cubes.length];
            for (int i = 0; i < cubes.length; i++)
                tips[i] = point(EaglePose.Part.FINGERS, cubes[i][3], 0, cubes[i][2] + cubes[i][5] / 2);
            return tips;
        }

        /** The greatest y (the lowest point) of any corner of the arm, hand or fingers. */
        float lowestWingPoint() {
            float lowest = Float.NEGATIVE_INFINITY;
            for (var part : CUBES.entrySet())
                for (float[] c : part.getValue())
                    for (int corner = 0; corner < 8; corner++) {
                        Vector3f at = point(
                                part.getKey(),
                                c[0] + ((corner & 1) == 0 ? 0 : c[3]),
                                c[1] + ((corner & 2) == 0 ? 0 : c[4]),
                                c[2] + ((corner & 4) == 0 ? 0 : c[5]));
                        lowest = Math.max(lowest, at.y);
                    }
            return lowest;
        }
    }
}
