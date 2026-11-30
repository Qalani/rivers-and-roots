package dev.riversandroots.ecology;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class RiverLandscapeTest {
    @Test
    void conditionRegionsMeetTheConfiguredWorldDistribution() {
        int[] counts = new int[4];
        int total = 0;
        for (int x = -100; x < 100; x++)
            for (int z = -100; z < 100; z++) {
                counts[
                        RiverLandscape.condition(623019L, x * 192 + 96, z * 192 + 96)
                                .ordinal()]++;
                total++;
            }
        double[] target = {.25, .45, .25, .05};
        for (int n = 0; n < counts.length; n++)
            assertEquals(
                    target[n],
                    counts[n] / (double) total,
                    .015,
                    "Distribution for " + RiverLandscape.Condition.values()[n]);
    }

    @Test
    void neighboringTerrainGetsSmoothPlantingTransitionsAcrossNegativeAndPositiveBoundaries() {
        for (int x = -600; x < 600; x++)
            for (int z = -600; z < 600; z += 23) {
                double here = RiverLandscape.planting(8371, x, z);
                assertTrue(here >= -1e-12 && here <= .88 + 1e-12);
                assertTrue(
                        Math.abs(here - RiverLandscape.planting(8371, x + 1, z)) < .06, "No per-chunk condition seam");
            }
    }

    @Test
    void aConditionDescribesALongCoherentStretchRatherThanEveryChunkIndependently() {
        var condition = RiverLandscape.condition(43, 24, 24);
        for (int x = 24; x <= 168; x += 16)
            for (int z = 24; z <= 168; z += 16) assertEquals(condition, RiverLandscape.condition(43, x, z));
        assertNotEquals(RiverLandscape.unit(1, -50, 91), RiverLandscape.unit(2, -50, 91));
    }
}
