package dev.riversandroots.watershed;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class HabitatScoringTest {
    private static HabitatMetrics habitat(int water, int open, int green, int blockedEdges) {
        return new HabitatMetrics(256, 256, water, water / 2, open, green, blockedEdges, water, water, 0);
    }

    @Test
    void restoringVegetatedBanksImprovesTheSameOpenRiver() {
        assertEquals(
                WatershedState.SPARSE,
                HabitatScoring.evaluate(habitat(100, 100, 0, 0), WatershedState.NORMAL)
                        .state());
        assertEquals(
                WatershedState.NORMAL,
                HabitatScoring.evaluate(habitat(100, 100, 30, 0), WatershedState.NORMAL)
                        .state());
        assertEquals(
                WatershedState.THRIVING,
                HabitatScoring.evaluate(habitat(100, 100, 65, 0), WatershedState.NORMAL)
                        .state());
    }

    @Test
    void enclosingEvenAVegetatedRiverMakesItSparse() {
        assertEquals(
                WatershedState.SPARSE,
                HabitatScoring.evaluate(habitat(100, 100, 100, 200), WatershedState.THRIVING)
                        .state());
    }

    @Test
    void reedsNeedOpenWaterRatherThanUnlimitedPlantSpam() {
        assertEquals(
                WatershedState.SPARSE,
                HabitatScoring.evaluate(habitat(100, 5, 100, 0), WatershedState.NORMAL)
                        .state());
        assertEquals(
                WatershedState.THRIVING,
                HabitatScoring.evaluate(habitat(100, 70, 80, 0), WatershedState.NORMAL)
                        .state());
    }

    @Test
    void lushOceanSamplesAreExcludedInsteadOfReceivingRiverBonuses() {
        var ocean = new HabitatMetrics(256, 256, 100, 50, 100, 100, 0, 0, 0, 50);
        var outcome = HabitatScoring.evaluate(ocean, WatershedState.THRIVING);
        assertFalse(outcome.applicable());
        assertEquals(WatershedState.NORMAL, outcome.state());
    }

    @Test
    void incompleteBordersAndDryCoreDoNotPenaliseFishing() {
        var partial = new HabitatMetrics(256, 64, 20, 10, 20, 0, 20, 20, 20, 0);
        var fringeOnly = new HabitatMetrics(256, 256, 100, 0, 100, 0, 100, 100, 100, 0);
        assertFalse(HabitatScoring.evaluate(partial, WatershedState.SPARSE).applicable());
        assertEquals(
                WatershedState.NORMAL,
                HabitatScoring.evaluate(partial, WatershedState.SPARSE).state());
        assertFalse(HabitatScoring.evaluate(fringeOnly, WatershedState.SPARSE).applicable());
    }

    @Test
    void thresholdsHaveHysteresisToAvoidStateFlicker() {
        var nearThriving = habitat(100, 100, 50, 0); // 0.65
        assertEquals(
                WatershedState.NORMAL,
                HabitatScoring.evaluate(nearThriving, WatershedState.NORMAL).state());
        assertEquals(
                WatershedState.THRIVING,
                HabitatScoring.evaluate(nearThriving, WatershedState.THRIVING).state());
        var nearSparse = habitat(100, 100, 15, 0); // 0.405
        assertEquals(
                WatershedState.NORMAL,
                HabitatScoring.evaluate(nearSparse, WatershedState.NORMAL).state());
        assertEquals(
                WatershedState.SPARSE,
                HabitatScoring.evaluate(nearSparse, WatershedState.SPARSE).state());
    }

    @Test
    void sufficientPlayerMadeFreshwaterWorksOutsideRiverBiomes() {
        var pond = new HabitatMetrics(256, 256, 40, 25, 30, 32, 0, 40, 0, 0);
        assertTrue(HabitatScoring.evaluate(pond, WatershedState.NORMAL).applicable());
        assertEquals(
                WatershedState.THRIVING,
                HabitatScoring.evaluate(pond, WatershedState.NORMAL).state());
    }

    @Test
    void unknownAndTimeRollbackAreAlwaysRescheduled() {
        assertTrue(HabitatSnapshot.unknown().isStale(100, 1200));
        var snapshot = new HabitatSnapshot(
                WatershedState.NORMAL, true, true, 0.5, 256, 40, 40, 10, 0, 1.0, 5000, Long.MIN_VALUE);
        assertFalse(snapshot.isStale(5100, 1200));
        assertTrue(snapshot.isStale(6200, 1200));
        assertTrue(snapshot.isStale(10, 1200));
    }

    @Test
    void invalidPerformanceLimitsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new WatershedSettings(0, 1200, 1, 512, 8192));
        assertThrows(IllegalArgumentException.class, () -> new WatershedSettings(12, 0, 1, 512, 8192));
        assertThrows(IllegalArgumentException.class, () -> new WatershedSettings(12, 1200, 50, 512, 8192));
        assertThrows(IllegalArgumentException.class, () -> new WatershedSettings(12, 1200, 1, 100000, 8192));
        assertThrows(IllegalArgumentException.class, () -> new WatershedSettings(12, 1200, 1, 512, 1000000));
    }
}
