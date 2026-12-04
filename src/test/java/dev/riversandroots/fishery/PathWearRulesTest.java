package dev.riversandroots.fishery;

import static dev.riversandroots.fishery.PathWearRules.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PathWearRulesTest {
    @Test
    void travelEitherWayAlongALineGivesThatLinesTrend() {
        assertEquals(Trend.EAST_WEST, trend(1, 0));
        assertEquals(Trend.EAST_WEST, trend(-1, .2));
        assertEquals(Trend.NORTH_SOUTH, trend(0, 1));
        assertEquals(Trend.NORTH_SOUTH, trend(.1, -1));
        // East and south together run north-west to south-east; so do west and north.
        assertEquals(Trend.NORTHWEST, trend(1, 1));
        assertEquals(Trend.NORTHWEST, trend(-1, -1));
        assertEquals(Trend.NORTHEAST, trend(-1, 1));
        assertEquals(Trend.NORTHEAST, trend(1, -1));
    }

    @Test
    void wearDeepensThroughFourStagesAndGrowsBackToWholeGround() {
        int packed = pack(1, 0);
        int steps = 0;
        while (packed != deepen(packed)) {
            packed = deepen(packed);
            steps++;
        }
        assertEquals(pack(STAGES, STEPS - 1), packed, "Wear stops at the deepest stage");
        assertEquals(pack(STAGES, STEPS - 1) - pack(1, 0), steps, "Every step between faint and deep is used");
        for (int n = 0; n < steps; n++) packed = regrow(packed);
        assertEquals(pack(1, 0), packed);
        assertEquals(0, regrow(packed), "The faintest mark grows over completely");
        for (int p = pack(1, 0); p <= pack(STAGES, STEPS - 1); p++) {
            assertTrue(stage(p) >= 1 && stage(p) <= STAGES);
            assertTrue(progress(p) >= 0 && progress(p) < STEPS);
        }
    }

    @Test
    void onlyRegularTrafficWearsDeepAndWheelsWearFasterThanFeet() {
        double wagon = passesToDeepest(RUT_START, RUT_DEEPEN), feet = passesToDeepest(FOOT_START, FOOT_DEEPEN);
        assertTrue(wagon > 15 && wagon < 30, "A wagon road wears deep in a few dozen trips: " + wagon);
        assertTrue(feet > wagon && feet < 40, "A footpath takes longer per pass: " + feet);
        // A random tick reaches a block about every 68 seconds, so a step grows back roughly every quarter hour.
        double minutesPerStep = 4096 / 3.0 / 20 / 60 / REGROW;
        assertTrue(minutesPerStep > 10 && minutesPerStep < 25, "Abandoned wear fades over hours: " + minutesPerStep);
    }

    @Test
    void aWornPathKeepsItsLineWhileAFreshMarkFollowsTraffic() {
        assertTrue(turns(pack(1, 2), Trend.NORTH_SOUTH, Trend.EAST_WEST));
        assertFalse(turns(pack(2, 0), Trend.NORTH_SOUTH, Trend.EAST_WEST));
        assertFalse(turns(pack(1, 0), Trend.EAST_WEST, Trend.EAST_WEST));
    }
}
