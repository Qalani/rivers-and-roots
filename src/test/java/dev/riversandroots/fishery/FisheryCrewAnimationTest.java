package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import org.junit.jupiter.api.Test;

final class FisheryCrewAnimationTest {
    @Test
    void fourReactionsActuallyFallRecoverAndShowDifferentAnnoyedGestures() {
        var fallen = new HashSet<FisheryCrewAnimation.Pose>();
        var annoyed = new HashSet<FisheryCrewAnimation.Pose>();
        for (int variant = 0; variant < 4; variant++) {
            int duration = 68 + variant * 4;
            var down = FisheryCrewAnimation.reaction(12, duration, variant, 1);
            assertTrue(Math.abs(down.pitch()) + Math.abs(down.roll()) > 50);
            fallen.add(down);
            var reaction = FisheryCrewAnimation.reaction(53, duration, variant, 1);
            annoyed.add(reaction);
            assertEquals(0, reaction.pitch(), .001);
            assertEquals(0, reaction.roll(), .001);
            assertTrue(reaction.annoyed() > .9 && Math.abs(reaction.headYaw()) > 20);
            var end = FisheryCrewAnimation.reaction(duration, duration, variant, 1);
            assertEquals(0, end.pitch(), .0001);
            assertEquals(0, end.roll(), .0001);
            assertEquals(0, end.yaw(), .0001);
            assertEquals(0, end.annoyed(), .0001);
        }
        assertEquals(4, fallen.size());
        assertEquals(4, annoyed.size());
    }

    @Test
    void pairedCrewsLeanApartAndPoseCurvesStayContinuousAndFinite() {
        for (int v = 0; v < 4; v++) {
            int duration = 68 + v * 4;
            for (float t = 0; t < duration; t += .25F) {
                var left = FisheryCrewAnimation.reaction(t, duration, v, -1);
                var right = FisheryCrewAnimation.reaction(t, duration, v, 1);
                var next = FisheryCrewAnimation.reaction(t + .25F, duration, v, 1);
                assertEquals(-left.roll(), right.roll(), .0001);
                assertTrue(Float.isFinite(right.pitch()) && Float.isFinite(right.headYaw()));
                assertTrue(
                        Math.abs(next.roll() - right.roll()) < 4,
                        "A quarter-frame sample cannot snap the operator across the deck");
            }
            assertEquals(
                    0, FisheryCrewAnimation.reaction(Float.NaN, duration, v, 1).annoyed(), .0001);
        }
    }

    @Test
    void mixedCargoHasSeparatedFootprintsAndOnlyOneLiftedCatch() {
        var port = FisheryCrewAnimation.cargo(0, true, 0);
        var starboard = FisheryCrewAnimation.cargo(1, true, 0);
        double portWidth = port.scale()
                * (Math.abs(Math.cos(Math.toRadians(port.angle()))) + Math.abs(Math.sin(Math.toRadians(port.angle()))));
        double starboardWidth = starboard.scale()
                * (Math.abs(Math.cos(Math.toRadians(starboard.angle())))
                        + Math.abs(Math.sin(Math.toRadians(starboard.angle()))));
        assertTrue(
                starboard.x() - port.x() > (portWidth + starboardWidth) / 2,
                "The full rotated item squares have distinct tray footprints");
        assertEquals(starboard, FisheryCrewAnimation.cargo(1, true, 1));
        assertTrue(FisheryCrewAnimation.cargo(0, true, 1).y() > port.y() + .2);
    }
}
