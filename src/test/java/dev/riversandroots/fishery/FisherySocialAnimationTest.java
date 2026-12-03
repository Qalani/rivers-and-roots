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
    void doorwayAndCompanyGesturesMoveSmoothlyAndTouchOnlyWhenTheyShould() {
        for (int type = FisherySocialState.MAKE_WAY; type <= FisherySocialState.LAST; type++)
            for (int v = 0; v < 4; v++)
                for (int role = 0; role < 2; role++) {
                    int duration = FisherySocialState.duration(type, v);
                    float most = 0;
                    for (float t = 0; t < duration; t += .25F) {
                        var a = FisherySocialAnimation.pose(type, role, v, t, duration, true);
                        var b = FisherySocialAnimation.pose(type, role, v, t + .25F, duration, true);
                        String at = "type " + type + " variant " + v + " role " + role + " at " + t;
                        assertTrue(Float.isFinite(a.leftArmPitch()) && Float.isFinite(a.rightArmPitch()), at);
                        assertTrue(Float.isFinite(a.headPitch()) && Float.isFinite(a.heightPixels()), at);
                        assertTrue(Math.abs(a.leftArmPitch() - b.leftArmPitch()) < 8, at);
                        assertTrue(Math.abs(a.rightArmPitch() - b.rightArmPitch()) < 8, at);
                        assertTrue(Math.abs(a.leftArmRoll() - b.leftArmRoll()) < 8, at);
                        assertTrue(Math.abs(a.rightArmRoll() - b.rightArmRoll()) < 8, at);
                        assertTrue(Math.abs(a.contact() - b.contact()) < .1F, "Hands meet gradually: " + at);
                        most = Math.max(most, a.contact());
                    }
                    var start = FisherySocialAnimation.pose(type, role, v, 0, duration, true);
                    var end = FisherySocialAnimation.pose(type, role, v, duration, duration, true);
                    assertEquals(0, start.contact(), 1e-4);
                    assertEquals(0, end.contact(), 1e-4, "Hands part before the gesture ends");
                    if (FisherySocialState.contact(type) && type != FisherySocialState.HAND_GAME)
                        assertTrue(most > .9F, "Type " + type + " brings the hands together");
                    else assertEquals(0, most, 1e-4, "Type " + type + " never reaches for the partner");
                }
    }

    @Test
    void bothPartnersAgreeWhereTheirHandsMeet() {
        int[] types = {
            FisherySocialState.HUG,
            FisherySocialState.HIGH_FIVE,
            FisherySocialState.HANDSHAKE,
            FisherySocialState.PASS_LOAD
        };
        Vec3d one = new Vec3d(10.5, 64, 10.5), two = new Vec3d(10.86, 64, 10.62);
        for (int type : types) {
            int duration = FisherySocialState.duration(type, 0);
            float peak = 0, best = -1;
            for (float t = 0; t < duration; t += .25F) {
                float contact = FisherySocialAnimation.pose(type, 0, 0, t, duration, true)
                        .contact();
                if (contact > best) {
                    best = contact;
                    peak = t;
                }
            }
            var a = FisheryContactGeometry.of(
                    type, FisherySocialAnimation.pose(type, 0, 0, peak, duration, true), one, two);
            var b = FisheryContactGeometry.of(
                    type, FisherySocialAnimation.pose(type, 1, 0, peak, duration, true), two, one);
            assertNotNull(a, "Type " + type);
            assertNotNull(b, "Type " + type);
            assertEquals(0, a.meeting().distanceTo(b.meeting()), 1e-9, "Type " + type + " meets in one place");
            assertEquals(0, a.shift().add(b.shift()).length(), 1e-9, "Each leans the same way in");
            assertTrue(a.shift().length() <= FisheryContactGeometry.MAX_LEAN + 1e-9);
            assertTrue(a.shift().dotProduct(two.subtract(one)) >= 0, "Leans towards the partner");
        }
        assertNull(
                FisheryContactGeometry.of(
                        FisherySocialState.HUG,
                        FisherySocialAnimation.pose(FisherySocialState.HUG, 0, 0, 30, 66, true),
                        one,
                        one.add(3, 0, 0)),
                "Too far apart to touch");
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
