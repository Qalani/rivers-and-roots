package dev.riversandroots.animation;

import net.minecraft.util.math.MathHelper;

/**
 * Joint angles for the white-tailed eagle, with no client classes so it can be tested and previewed on its own. The
 * model's rest pose has the wings spread flat and the legs hanging; this turns that into a bird upright on a perch with
 * its wings folded, gliding on flat wings with upturned fingers, beating slowly when it climbs, stooping with wings
 * swept back and talons forward, or mantling over a kill as it feeds.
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

    private EaglePose() {}

    /** Left-hand angles for every part; {@link #mirror} gives a right-hand part's from its left twin's. */
    public static float[][] pose(Input in) {
        float[][] perch = perched(in), air = flying(in);
        float[][] out = new float[Part.values().length][6];
        for (int part = 0; part < out.length; part++)
            for (int n = 0; n < 6; n++) out[part][n] = MathHelper.lerp(in.flight(), perch[part][n], air[part][n]);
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
        // Wings folded down the flanks, the primaries slid back over the secondaries to lie along the tail.
        set(p, Part.WING, -1.12F, -1.62F, -.05F);
        set(p, Part.HAND, 0, 0, 0);
        move(p, Part.HAND, -8.4F, .9F, .2F);
        set(p, Part.FINGERS, 0, -.04F, 0);
        move(p, Part.FINGERS, -2.5F, 0, 0);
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
            add(p, Part.WING, f * .55F, f * .7F, f * .45F);
            add(p, Part.HAND, 0, f * -.2F, f * .3F);
            add(p, Part.LEG, f * -.75F, 0, 0);
        }
        return p;
    }

    private static float[][] flying(Input in) {
        float[][] p = new float[Part.values().length][6];
        float down = MathHelper.sin(in.phase()), lag = MathHelper.sin(in.phase() - .7F);
        float flap = in.flap() * (1 - in.dive()), dive = in.dive();
        float pitch = MathHelper.clamp(in.bodyPitch(), -35, 40) * MathHelper.RADIANS_PER_DEGREE;
        set(p, Part.BODY, pitch, 0, in.bank());
        set(p, Part.NECK, -.08F, 0, 0);
        set(p, Part.HEAD, .2F, 0, -in.bank() * .6F);
        set(p, Part.TAIL, -.05F - flap * .1F, 0, in.bank() * .3F);
        // Flat wings, primaries upturned at the tips; a slow, deep beat when climbing.
        set(p, Part.WING, 0, flap * .18F * Math.max(0, -down), -.03F + flap * .5F * down);
        set(p, Part.HAND, 0, 0, -.1F + flap * .3F * lag);
        set(p, Part.FINGERS, 0, 0, -.16F + flap * .25F * MathHelper.sin(in.phase() - 1.2F));
        // Legs tucked back under the tail.
        set(p, Part.LEG, 1.3F, 0, 0);
        set(p, Part.SHANK, .35F, 0, 0);
        set(p, Part.FOOT, .5F, 0, 0);
        if (dive > 0) {
            // The stoop: wings swept back and half closed, talons thrown forward.
            add(p, Part.WING, 0, dive * -.85F, dive * -.2F);
            add(p, Part.HAND, 0, dive * -.6F, 0);
            add(p, Part.FINGERS, 0, dive * -.2F, dive * .1F);
            add(p, Part.LEG, dive * -2.3F, 0, 0);
            add(p, Part.SHANK, dive * -.5F, 0, 0);
            add(p, Part.FOOT, dive * -.9F, 0, 0);
            add(p, Part.HEAD, dive * .3F, 0, 0);
        }
        return p;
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
