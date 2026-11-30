package dev.riversandroots.fishery;

import net.minecraft.util.math.Vec3d;

/** Exact textured rope geometry used by the client and the native geometry probe. */
public final class FisheryMooringGeometry {
    public static final int SEGMENTS = 18;

    @FunctionalInterface
    public interface QuadSink {
        void quad(Vec3d a, Vec3d b, Vec3d c, Vec3d d, Vec3d normal);
    }

    private FisheryMooringGeometry() {}
    /** Matches the renderer's positive Z roll followed by positive Y heading. */
    public static Vec3d cleatAttachment(float headingDegrees, float rollDegrees) {
        if (!Float.isFinite(headingDegrees) || !Float.isFinite(rollDegrees)) return new Vec3d(0, .15, .21);
        double roll = Math.toRadians(rollDegrees), yaw = Math.toRadians(headingDegrees);
        double x = -.15 * Math.sin(roll), y = .15 * Math.cos(roll), z = .21;
        return new Vec3d(x * Math.cos(yaw) + z * Math.sin(yaw), y, z * Math.cos(yaw) - x * Math.sin(yaw));
    }

    public static int emit(Vec3d start, Vec3d end, QuadSink sink) {
        double distance = start.distanceTo(end);
        if (!Double.isFinite(distance) || distance > 4 || distance < .05) return 0;
        double sag = Math.min(.30, .08 + distance * .045);
        for (int i = 0; i < SEGMENTS; i++) {
            double ta = i / (double) SEGMENTS, tb = (i + 1) / (double) SEGMENTS;
            Vec3d a = start.lerp(end, ta).add(0, -Math.sin(ta * Math.PI) * sag, 0);
            Vec3d b = start.lerp(end, tb).add(0, -Math.sin(tb * Math.PI) * sag, 0);
            Vec3d along = b.subtract(a).normalize();
            Vec3d side = new Vec3d(-along.z, 0, along.x).normalize();
            if (side.lengthSquared() < .01) side = new Vec3d(1, 0, 0);
            Vec3d up = along.crossProduct(side).normalize();
            side = side.multiply(.009);
            up = up.multiply(.009);
            Vec3d[] edge = {side.add(up), side.subtract(up), side.negate().subtract(up), up.subtract(side)};
            for (int face = 0; face < 4; face++) {
                int next = (face + 1) % 4;
                sink.quad(
                        a.add(edge[face]),
                        b.add(edge[face]),
                        b.add(edge[next]),
                        a.add(edge[next]),
                        edge[face].add(edge[next]).normalize());
            }
        }
        return SEGMENTS * 4;
    }
}
