package dev.riversandroots.ecology;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RiverHealthPolicyTest {
    @Test
    void everyQualityImprovementPreservesOrRaisesPopulationAndReplenishment() {
        for (int maximum = 0; maximum <= 24; maximum++) {
            int before = 0;
            double chance = 0;
            for (int quality = 0; quality <= 100; quality++) {
                int population = RiverWildlifePolicy.fishCapacity(quality / 100.0, maximum);
                double nextChance = RiverWildlifePolicy.replenishmentChance(quality / 100.0);
                assertTrue(population >= before && population <= maximum);
                assertTrue(nextChance >= chance && nextChance < 1);
                before = population;
                chance = nextChance;
            }
        }
        assertEquals(2, RiverWildlifePolicy.fishCapacity(0, 12));
        assertEquals(7, RiverWildlifePolicy.fishCapacity(.5, 12));
        assertEquals(12, RiverWildlifePolicy.fishCapacity(1, 12));
    }

    @Test
    void schoolsNeverOverfillTheLocalCapOrTurnADisabledSettingOn() {
        assertEquals(0, RiverWildlifePolicy.schoolSize(1, 0, 0));
        assertEquals(2, RiverWildlifePolicy.schoolSize(1, 9, 12));
        assertEquals(1, RiverWildlifePolicy.schoolSize(1, 11, 12));
        assertEquals(0, RiverWildlifePolicy.schoolSize(1, 12, 12));
        assertEquals(0, RiverWildlifePolicy.schoolSize(0, 12, 12));
        assertEquals(1, RiverWildlifePolicy.schoolSize(.5, 0, 12));
        assertEquals(0, RiverWildlifePolicy.heronInterest(.4));
        assertTrue(RiverWildlifePolicy.heronInterest(1) > RiverWildlifePolicy.heronInterest(.8));
    }

    @Test
    void malformedScoresCannotCreateUnlimitedFishOrInvalidColors() {
        for (double value : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -10, 10}) {
            assertTrue(RiverWildlifePolicy.fishCapacity(value, Integer.MAX_VALUE) <= 24);
            int color = RiverHealthAppearance.waterColor(0x3F76E4, value);
            assertTrue(color >= 0 && color <= 0xFFFFFF);
        }
    }

    @Test
    void healthyAndSiltyWaterRetainTheOriginalBiomeContribution() {
        int river = 0x3F76E4, swamp = 0x617B64;
        assertEquals(river, RiverHealthAppearance.waterColor(river, .5));
        assertEquals(swamp, RiverHealthAppearance.waterColor(swamp, .5));
        assertNotEquals(RiverHealthAppearance.waterColor(river, 0), RiverHealthAppearance.waterColor(river, 1));
        assertNotEquals(RiverHealthAppearance.waterColor(river, 1), RiverHealthAppearance.waterColor(swamp, 1));
        assertNotEquals(RiverHealthAppearance.waterColor(river, 0), RiverHealthAppearance.waterColor(swamp, 0));
        int poor = RiverHealthAppearance.waterColor(river, .35);
        assertTrue(
                (poor & 255) < (river & 255) - 80,
                "Naturally poor rivers at 35 quality must visibly mute the bright blue channel");
        assertEquals(
                RiverHealthAppearance.waterColor(river, .5 - .000001),
                RiverHealthAppearance.waterColor(river, .5 + .000001),
                "The stronger murky palette must still approach ordinary water continuously at fifty");
    }

    @Test
    void interpolationCrossesChunkAndNegativeCoordinateBoundariesContinuously() {
        var field = new RiverHealthField(List.of(
                new RiverHealthField.Patch(-1, 0, 63, 0),
                new RiverHealthField.Patch(0, 0, 63, 1),
                new RiverHealthField.Patch(1, 0, 63, 0)));
        int biome = 0x3F76E4;
        assertChannelDistance(field.waterColor(-.00001, 63, 8, biome), field.waterColor(.00001, 63, 8, biome), 1);
        assertChannelDistance(field.waterColor(15.99999, 63, 8, biome), field.waterColor(16.00001, 63, 8, biome), 1);
        for (int x = -8; x < 24; x++)
            assertChannelDistance(field.waterColor(x, 63, 8, biome), field.waterColor(x + 1, 63, 8, biome), 12);
        assertEquals(RiverHealthAppearance.waterColor(biome, 1), field.waterColor(8, 63, 8, biome));
        assertEquals(RiverHealthAppearance.waterColor(biome, 0), field.waterColor(-8, 63, 8, biome));
    }

    @Test
    void unknownRemoteAndVerticallyUnrelatedWaterKeepsItsOwnColor() {
        var field = new RiverHealthField(List.of(new RiverHealthField.Patch(0, 0, 63, 1)));
        int biome = 0x617B64;
        assertEquals(biome, RiverHealthField.EMPTY.waterColor(8, 63, 8, biome));
        assertEquals(biome, field.waterColor(200, 63, 200, biome));
        assertEquals(biome, field.waterColor(8, 20, 8, biome));
        assertEquals(biome, field.waterColor(8, 90, 8, biome));
        int edge = field.waterColor(16, 63, 8, biome);
        assertNotEquals(biome, edge);
        assertNotEquals(RiverHealthAppearance.waterColor(biome, 1), edge);
    }

    @Test
    void renderFieldsAreImmutableBoundedAndDoNotRetainMutableInputs() {
        var source = new ArrayList<RiverHealthField.Patch>();
        source.add(new RiverHealthField.Patch(0, 0, 63, .8));
        var field = new RiverHealthField(source);
        source.clear();
        assertEquals(1, field.patches().size());
        assertThrows(UnsupportedOperationException.class, () -> field.patches().clear());
        assertThrows(
                IllegalArgumentException.class,
                () -> new RiverHealthField(
                        java.util.Collections.nCopies(26, new RiverHealthField.Patch(0, 0, 63, .8))));
        assertNotEquals(RiverHealthField.key(-1, 1), RiverHealthField.key(1, -1));
    }

    private static void assertChannelDistance(int first, int second, int limit) {
        // A continuous real-valued blend can cross one integer rounding boundary at an arbitrarily small delta.
        for (int shift : new int[] {16, 8, 0})
            assertTrue(
                    Math.abs((first >> shift & 255) - (second >> shift & 255)) <= limit,
                    "A chunk boundary must not cause an abrupt RGB-channel step");
    }
}
