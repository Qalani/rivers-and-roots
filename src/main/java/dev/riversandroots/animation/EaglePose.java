package dev.riversandroots.animation;

import net.minecraft.util.math.MathHelper;

/**
 * Joint angles for the white-tailed eagle, with no client classes so it can be tested and previewed on its own. The
 * model's rest pose has the wings spread flat and the legs hanging; this turns that into a bird upright on a perch with
 * its wings folded, gliding on flat wings with upturned fingers, beating slowly when it climbs, stooping with wings
 * swept back and talons forward, or mantling over a kill as it feeds.
 *
 * <p>Each wing is two plates and the fingers: the arm (forearm and secondaries) from the shoulder, the hand from the
 * wrist, the primaries from the hand. Folded, they lie in a Z down the flank as a real wing does: the arm points
 * forward from where the shoulder has slid back to (the elbow, which the model has no humerus for), upper side out and
 * leading edge up, and the hand folds back under it from the wrist so the primaries lie alongside the tail. In the air
 * the wrist works the hand: spread and twisted leading edge down on the downstroke, flexed back and turned up on the
 * upstroke, folded right back along the body in a stoop.
 *
 * <p>Angles are radians in the model's own space: positive pitch tips a part's front (toward -z) down, positive roll
 * dips a left-hand part's outer end. Right-hand parts mirror the left ones.
 */
public final class EaglePose {
    public enum Part {
        BODY,
        NECK,
        HEAD,
        JAW,
        TAIL,
        WING,
        HAND,
        FINGERS,
        LEG,
        SHANK,
        FOOT
    }

    /** Pitch, yaw, roll, then how far the part's pivot moves from rest. */
    public static final int PITCH = 0, YAW = 1, ROLL = 2, X = 3, Y = 4, Z = 5;

    /**
     * What the eagle is doing, each from 0 to 1 and eased by the entity: {@code flight} airborne, {@code dive} in a
     * stoop, {@code feed} tearing at a kill, {@code flap} beating rather than gliding. {@code phase} runs the wingbeat;
     * {@code bank} is the roll into a turn; head angles are in degrees as the renderer gives them; {@code time} in
     * ticks drives small idle motions.
     */
    public record Input(
            float flight,
            float dive,
            float feed,
            float flap,
            float phase,
            float bank,
            float headYaw,
            float headPitch,
            float bodyPitch,
            float time) {}

    private static final Part[] WING = {Part.WING, Part.HAND, Part.FINGERS};

    private EaglePose() {}

    /** Left-hand angles for every part; {@link #mirror} gives a right-hand part's from its left twin's. */
    public static float[][] pose(Input in) {
        float[][] perch = perched(in), air = flying(in);
        float[][] out = new float[Part.values().length][6];
        for (int part = 0; part < out.length; part++)
            for (int n = 0; n < 6; n++) out[part][n] = MathHelper.lerp(in.flight(), perch[part][n], air[part][n]);
        // The wings move ahead of the body: they open early on take-off and fold late on landing.
        for (Part part : WING) out[part.ordinal()] = perch[part.ordinal()].clone();
        unfold(out, air, Math.min(1, in.flight() / .4F));
        // However it is posed, the head turns to look about.
        float yaw = MathHelper.clamp(in.headYaw(), -110, 110) * MathHelper.RADIANS_PER_DEGREE;
        float pitch = MathHelper.clamp(in.headPitch(), -40, 50) * MathHelper.RADIANS_PER_DEGREE;
        out[Part.NECK.ordinal()][YAW] += yaw * .4F;
        out[Part.HEAD.ordinal()][YAW] += yaw * .6F;
        out[Part.HEAD.ordinal()][PITCH] += pitch * (1 - in.dive());
        return out;
    }

    /** A right-hand part's angles from its left twin's. */
    public static float[] mirror(float[] left) {
        return new float[] {left[PITCH], -left[YAW], -left[ROLL], -left[X], left[Y], left[Z]};
    }

    private static float[][] perched(Input in) {
        float[][] p = new float[Part.values().length][6];
        float breathe = MathHelper.sin(in.time() * .08F) * .02F;
        // Upright on the perch, head level.
        set(p, Part.BODY, -.85F + breathe, 0, 0);
        move(p, Part.BODY, 0, .5F, 0);
        set(p, Part.NECK, .35F, 0, 0);
        set(p, Part.HEAD, .5F - breathe, 0, 0);
        set(p, Part.TAIL, .3F + flick(in.time()), 0, 0);
        folded(p);
        // Legs stand straight under the tilted body.
        set(p, Part.LEG, .85F, 0, 0);
        set(p, Part.SHANK, 0, 0, 0);
        set(p, Part.FOOT, 0, 0, 0);
        if (in.feed() > 0) {
            float f = in.feed(), tear = Math.max(0, MathHelper.sin(in.time() * .45F));
            // Hunched over the kill, wings half open and drooping over it, tearing with the head.
            add(p, Part.BODY, f * .75F, 0, 0);
            add(p, Part.NECK, f * .55F, 0, 0);
            add(p, Part.HEAD, f * (.35F + tear * .35F), 0, 0);
            add(p, Part.JAW, f * tear * .35F, 0, 0);
            float[][] spread = new float[Part.values().length][6];
            mantle(spread);
            unfold(p, spread, f);
            add(p, Part.LEG, f * -.75F, 0, 0);
        }
        return p;
    }

    private static float[][] flying(Input in) {
        float[][] p = new float[Part.values().length][6];
        float flap = in.flap() * (1 - in.dive()), dive = in.dive();
        // The tip is lowest at phase pi/2 and highest at 3pi/2: it falls on the downstroke, while the cosine is
        // positive, and rises on the upstroke.
        float down = MathHelper.sin(in.phase()), cos = MathHelper.cos(in.phase());
        float falling = Math.max(0, cos), rising = Math.max(0, -cos);
        float pitch = MathHelper.clamp(in.bodyPitch(), -35, 40) * MathHelper.RADIANS_PER_DEGREE;
        set(p, Part.BODY, pitch, 0, in.bank());
        set(p, Part.NECK, -.08F, 0, 0);
        set(p, Part.HEAD, .2F, 0, -in.bank() * .6F);
        set(p, Part.TAIL, -.05F - flap * .1F, 0, in.bank() * .3F);
        // Flat wings, primaries upturned at the tips; a slow, deep beat when climbing. On the downstroke the wing is
        // spread and reaches a little forward, the hand twisted leading edge down to pull; on the upstroke the wrist
        // flexes, sweeping the hand back and turning it leading edge up to slip the air. The hand trails the arm
        // through the beat, so the tip whips.
        set(p, Part.WING, 0, flap * (.1F * falling - .15F * rising), -.03F + flap * .5F * down);
        set(
                p,
                Part.HAND,
                flap * (.2F * falling - .15F * rising),
                -.08F - flap * .6F * rising,
                -.1F + flap * .3F * MathHelper.sin(in.phase() - .7F));
        set(p, Part.FINGERS, 0, -.04F - flap * .15F * rising, -.16F + flap * .25F * MathHelper.sin(in.phase() - 1.2F));
        // Legs tucked back under the tail.
        set(p, Part.LEG, 1.3F, 0, 0);
        set(p, Part.SHANK, .35F, 0, 0);
        set(p, Part.FOOT, .5F, 0, 0);
        if (dive > 0) {
            // The stoop: arms swept back, hands folded right back along the body, talons thrown forward.
            add(p, Part.WING, 0, dive * -.45F, dive * -.15F);
            add(p, Part.HAND, 0, dive * -1.75F, dive * .1F);
            add(p, Part.FINGERS, 0, dive * -.35F, dive * .1F);
            add(p, Part.LEG, dive * -2.3F, 0, 0);
            add(p, Part.SHANK, dive * -.5F, 0, 0);
            add(p, Part.FOOT, dive * -.9F, 0, 0);
            add(p, Part.HEAD, dive * .3F, 0, 0);
        }
        return p;
    }

    /**
     * The wing folded in a Z down the flank. The arm turns a quarter about its own length, leading edge up, then a
     * quarter forward, so it points forward with its upper side out; its root slides back and up to where the elbow
     * would be. The hand folds back from the wrist (a little past straight back, so the primaries cross toward the
     * tail rather than the ground) and tucks in under the arm.
     */
    private static void folded(float[][] p) {
        set(p, Part.WING, -MathHelper.HALF_PI, MathHelper.HALF_PI, 0);
        move(p, Part.WING, 1, -1, 7);
        set(p, Part.HAND, 0, -3.25F, 0);
        move(p, Part.HAND, 0, .9F, 6);
        set(p, Part.FINGERS, 0, 0, 0);
        move(p, Part.FINGERS, 0, 0, 0);
    }

    /** Mantling: wings half open and drooped forward over a kill, the primaries down at the ground around it. */
    private static void mantle(float[][] p) {
        set(p, Part.WING, .2F, .5F, .35F);
        set(p, Part.HAND, 0, -.1F, .35F);
        set(p, Part.FINGERS, 0, -.15F, .2F);
    }

    /**
     * Blends the wing in {@code p} toward the one in {@code open}, {@code t} from 0 to 1, the way a bird opens its
     * wing. First the folded wing rolls up off the flank about the forearm, hinged at its leading edge, so the hand
     * folded under it comes to lie level, pointing back. Then the arm swings out, lifting, and the hand opens with it,
     * sweeping from back to out without ever hanging below the body. Run backwards it folds the wing the same way.
     */
    private static void unfold(float[][] p, float[][] open, float t) {
        float turn = smooth(t / .45F), spread = smooth((t - .2F) / .8F);
        for (Part part : WING) {
            float[] from = p[part.ordinal()], to = open[part.ordinal()];
            for (int n = 0; n < 6; n++)
                from[n] = MathHelper.lerp(part == Part.WING && n == PITCH ? turn : spread, from[n], to[n]);
        }
        p[Part.WING.ordinal()][ROLL] -= .5F * MathHelper.sin(MathHelper.PI * spread);
    }

    private static float smooth(float t) {
        t = MathHelper.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Now and then a quick flick of the tail. */
    private static float flick(float time) {
        float cycle = time % 160;
        return cycle < 8 ? MathHelper.sin(cycle / 8 * MathHelper.PI) * -.18F : 0;
    }

    private static void set(float[][] p, Part part, float pitch, float yaw, float roll) {
        p[part.ordinal()][PITCH] = pitch;
        p[part.ordinal()][YAW] = yaw;
        p[part.ordinal()][ROLL] = roll;
    }

    private static void add(float[][] p, Part part, float pitch, float yaw, float roll) {
        p[part.ordinal()][PITCH] += pitch;
        p[part.ordinal()][YAW] += yaw;
        p[part.ordinal()][ROLL] += roll;
    }

    private static void move(float[][] p, Part part, float x, float y, float z) {
        p[part.ordinal()][X] = x;
        p[part.ordinal()][Y] = y;
        p[part.ordinal()][Z] = z;
    }
}
