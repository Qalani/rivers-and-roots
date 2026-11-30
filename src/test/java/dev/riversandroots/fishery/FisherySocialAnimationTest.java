package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

final class FisherySocialAnimationTest {
    @Test
    void everySocialGestureHasAnIndependentReplyAndReturnsToItsOrdinaryPose() {
        var gestures = new HashSet<FisherySocialAnimation.Pose>();
        for (int type = FisherySocialState.WAVE; type <= FisherySocialState.SHOW_CATCH; type++) {
            int duration = FisherySocialState.duration(type, 0);
            var first = FisherySocialAnimation.pose(type, 0, 0, 24, duration, false);
            var reply = FisherySocialAnimation.pose(type, 1, 1, 24, FisherySocialState.duration(type, 1), false);
            assertNotEquals(first, reply, "A conversation cannot be a pair of mirrored identical loops");
            gestures.add(first);
            var end = FisherySocialAnimation.pose(type, 0, 0, duration, duration, false);
            assertEquals(0, end.attention(), .0001);
            assertEquals(0, end.annoyed(), .0001);
            assertEquals(32, end.leftArmPitch(), .0001);
            assertEquals(28, end.rightArmPitch(), .0001);
        }
        assertEquals(8, gestures.size());
    }

    @Test
    void conversationsStayFiniteAndDoNotSnapArmsBetweenAdjacentFrames() {
        for (int type = 1; type <= 9; type++)
            for (int v = 0; v < 4; v++)
                for (int role = 0; role < 2; role++) {
                    int duration = FisherySocialState.duration(type, v);
                    for (float t = 0; t < duration; t += .25F) {
                        var a = FisherySocialAnimation.pose(type, role, v, t, duration, true);
                        var b = FisherySocialAnimation.pose(type, role, v, t + .25F, duration, true);
                        assertTrue(Float.isFinite(a.leftArmPitch()) && Float.isFinite(a.headPitch()));
                        assertTrue(Math.abs(a.leftArmPitch() - b.leftArmPitch()) < 8);
                        assertTrue(Math.abs(a.rightArmRoll() - b.rightArmRoll()) < 8);
                    }
                    assertEquals(
                            0,
                            FisherySocialAnimation.pose(type, role, v, Float.NaN, duration, true)
                                    .attention(),
                            .0001);
                }
    }

    @Test
    void raisedGreetingHandsClearTheHeadInsteadOfDisappearingInsideIt() {
        for (int v = 0; v < 4; v++)
            for (int role = 0; role < 2; role++)
                for (float age : new float[] {18, 24, 30}) {
                    var wave = FisherySocialAnimation.pose(
                            FisherySocialState.WAVE,
                            role,
                            v,
                            age,
                            FisherySocialState.duration(FisherySocialState.WAVE, v),
                            false);
                    boolean left = (v & 1) != 0;
                    float pitch = left ? wave.leftArmPitch() : wave.rightArmPitch();
                    float roll = left ? wave.leftArmRoll() : wave.rightArmRoll();
                    double wristX = (left ? -1 : 1) * 3.05 / 16
                            + .225 * .94 * Math.cos(Math.toRadians(pitch)) * Math.sin(Math.toRadians(roll));
                    assertTrue(
                            Math.abs(wristX) > 3.4 / 16,
                            "The waving hand must be outside the copper head's half-width");
                }
    }

    @Test
    void fishCrossesInventoryOwnershipAtTheSharedHandPositionWithoutAJumpInAnyFacing() {
        for (float heading : new float[] {0, 90, 180, 270})
            for (int slot = 0; slot < 2; slot++) {
                Vec3d boat = new Vec3d(24.5, 61.91, 19.5);
                Vec3d worker = boat.add(FisheryHandoverGeometry.rotateHull(new Vec3d(0, .216, .60), heading, 0));
                var at = FisheryHandoverGeometry.frame(boat, heading, 0, worker, 36, slot, true);
                assertEquals(0, at.fish().distanceTo(at.meeting()), .000001);
                assertEquals(1, at.boatReach(), .0001);
                assertEquals(1, at.workerReach(), .0001);
                assertEquals(
                        0, at.pitch(), .0001, "Present the fish upright at contact so it is visible below the hat");
                var before = FisheryHandoverGeometry.frame(boat, heading, 0, worker, 35.99F, slot, true);
                var after = FisheryHandoverGeometry.frame(boat, heading, 0, worker, 36.01F, slot, true);
                assertTrue(
                        before.fish().distanceTo(after.fish()) < .001,
                        "Inventory transfer must not teleport its visual fish");
                var end = FisheryHandoverGeometry.frame(boat, heading, 0, worker, 64, slot, true);
                assertEquals(
                        0,
                        end.fish()
                                .distanceTo(FisheryHandoverGeometry.carriedFishPosition(
                                        worker, FisheryHandoverGeometry.heading(boat.subtract(worker)))),
                        .00001);
                assertEquals(0, end.boatShift().lengthSquared(), 1e-12);
                assertEquals(0, end.workerShift().lengthSquared(), 1e-12);
                for (float t = 0; t < 64; t += .25F) {
                    var a = FisheryHandoverGeometry.frame(boat, heading, 0, worker, t, slot, true);
                    var b = FisheryHandoverGeometry.frame(boat, heading, 0, worker, t + .25F, slot, true);
                    assertTrue(
                            a.fish().distanceTo(b.fish()) < .025,
                            "The visible catch must move smoothly throughout the lift");
                }
            }
    }
}
