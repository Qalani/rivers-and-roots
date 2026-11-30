package dev.riversandroots.fishery;

import net.minecraft.util.math.Vec3d;

/** A single continuous fish position shared by both actors, independent of inventory ownership. */
public final class FisheryHandoverGeometry {
    public record Frame(
            Vec3d fish,
            Vec3d boatShift,
            Vec3d workerShift,
            Vec3d meeting,
            float boatReach,
            float workerReach,
            float scale,
            float heading,
            float angle,
            float pitch) {}

    private FisheryHandoverGeometry() {}

    public static Frame frame(
            Vec3d boat, float boatHeading, float roll, Vec3d worker, float elapsed, int sourceSlot, boolean pair) {
        float age = Float.isFinite(elapsed) ? Math.clamp(elapsed, 0, 64) : 64;
        Vec3d towardWorker = horizontal(worker.subtract(boat));
        Vec3d towardBoat = towardWorker.negate();
        float reach = smooth(6, 22, age) * (1 - smooth(50, 64, age));
        Vec3d boatShift = towardWorker.multiply(.19 * reach).add(0, .035 * reach, 0);
        Vec3d workerShift = towardBoat.multiply(.11 * reach).add(0, -.055 * reach, 0);
        // Both sets of hands occupy this same point at the atomic server transfer (tick36).
        Vec3d meeting = boat.add(towardWorker.multiply(.19))
                .add(0, .300, 0)
                .lerp(worker.add(towardBoat.multiply(.11)).add(0, .165, 0), .5);
        var tray = FisheryCrewAnimation.cargo(sourceSlot, pair, 0);
        Vec3d source = boat.add(rotateHull(new Vec3d(tray.x(), tray.y(), tray.z()), boatHeading, roll));
        Vec3d boatHands = boat.add(boatShift).add(towardWorker.multiply(.13)).add(0, .29, 0);
        float workerHeading = heading(towardBoat);
        Vec3d receiverHands = carriedFishPosition(worker, workerHeading);
        Vec3d fish;
        if (age < 12) fish = source.lerp(boatHands, smooth(0, 12, age));
        else if (age <= 36) fish = boatHands.lerp(meeting, smooth(12, 36, age));
        else fish = meeting.lerp(receiverHands, smooth(36, 60, age));
        float turn = smooth(12, 60, age);
        float itemHeading = boatHeading + wrap(workerHeading - boatHeading) * turn;
        return new Frame(
                fish,
                boatShift,
                workerShift,
                meeting,
                smooth(0, 9, age) * (1 - smooth(38, 54, age)),
                smooth(16, 30, age),
                tray.scale() + (.216F - tray.scale()) * smooth(8, 56, age),
                itemHeading,
                tray.angle() + (25 - tray.angle()) * turn,
                90 * (1 - smooth(0, 20, age) + smooth(40, 64, age)));
    }

    public static Vec3d carriedFishPosition(Vec3d worker, float modelHeading) {
        return worker.add(rotateHull(new Vec3d(0, .204, -.144), modelHeading, 0));
    }

    public static Vec3d rotateHull(Vec3d point, float heading, float roll) {
        double r = Math.toRadians(roll), y = Math.toRadians(heading);
        double x = point.x * Math.cos(r) - point.y * Math.sin(r);
        double height = point.x * Math.sin(r) + point.y * Math.cos(r);
        return new Vec3d(x * Math.cos(y) + point.z * Math.sin(y), height, point.z * Math.cos(y) - x * Math.sin(y));
    }

    public static Vec3d horizontal(Vec3d vector) {
        double length = Math.hypot(vector.x, vector.z);
        return length < .00001 ? new Vec3d(0, 0, -1) : new Vec3d(vector.x / length, 0, vector.z / length);
    }

    public static float heading(Vec3d direction) {
        return (float) Math.toDegrees(Math.atan2(-direction.x, -direction.z));
    }

    private static float wrap(float angle) {
        return (float) ((angle % 360 + 540) % 360 - 180);
    }

    private static float smooth(float start, float end, float age) {
        return FisherySocialAnimation.smooth(start, end, age);
    }
}
