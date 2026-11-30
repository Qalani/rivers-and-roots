package dev.riversandroots.journal;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class RestorationPolicyTest {
    private static RestorationPolicy.Sample healthy(long time) {
        return new RestorationPolicy.Sample(true, true, 100, 75, 90, 0, time);
    }

    @Test
    void restorationRequiresPlantsAndAnOpenUnenclosedChannel() {
        var start = RestorationPolicy.Progress.begun(0);
        var bare = new RestorationPolicy.Sample(true, false, 100, 100, 0, 0, 100);
        var afterBare = RestorationPolicy.advance(start, bare, 100, 2400, 6000);
        assertFalse(afterBare.greenBanks());
        assertTrue(afterBare.openChannel());
        assertEquals(0, afterBare.thrivingTicks());
        var walls = new RestorationPolicy.Sample(true, false, 100, 75, 90, 200, 200);
        var enclosed = RestorationPolicy.advance(start, walls, 200, 2400, 6000);
        assertTrue(enclosed.greenBanks());
        assertFalse(enclosed.openChannel());
        assertEquals(0, enclosed.thrivingTicks());
    }

    @Test
    void onlyObservedHealthyTimeCompletesTheHold() {
        var progress = RestorationPolicy.advance(RestorationPolicy.Progress.begun(0), healthy(0), 0, 2400, 6000);
        for (int tick = 100; tick <= 6000; tick += 100)
            progress = RestorationPolicy.advance(progress, healthy(tick), tick, 2400, 6000);
        assertTrue(progress.greenBanks());
        assertTrue(progress.openChannel());
        assertEquals(6000, progress.thrivingTicks());
        var capped = RestorationPolicy.advance(progress, healthy(6100), 6100, 2400, 6000);
        assertEquals(6000, capped.thrivingTicks());
    }

    @Test
    void leavingTheAreaOrLoggingOutDoesNotAddOfflineTime() {
        var progress = new RestorationPolicy.Progress(true, true, 1500, 1000);
        var resumed = RestorationPolicy.advance(progress, healthy(25000), 25000, 2400, 6000);
        assertEquals(1500, resumed.thrivingTicks());
        assertEquals(
                1600,
                RestorationPolicy.advance(resumed, healthy(25100), 25100, 2400, 6000)
                        .thrivingTicks());
    }

    @Test
    void aFreshDeteriorationResetsTheHoldButRetainsCompletedMilestones() {
        var progress = new RestorationPolicy.Progress(true, true, 5000, 1000);
        var sparse = new RestorationPolicy.Sample(true, false, 100, 100, 0, 0, 1100);
        var next = RestorationPolicy.advance(progress, sparse, 1100, 2400, 6000);
        assertEquals(0, next.thrivingTicks());
        assertTrue(next.greenBanks());
        assertTrue(next.openChannel());
    }

    @Test
    void staleOrFutureAssessmentsPauseWithoutInventingProgress() {
        var progress = new RestorationPolicy.Progress(true, true, 1000, 4900);
        assertEquals(
                1000,
                RestorationPolicy.advance(progress, healthy(1000), 5000, 2400, 6000)
                        .thrivingTicks());
        assertEquals(
                1000,
                RestorationPolicy.advance(progress, healthy(5100), 5000, 2400, 6000)
                        .thrivingTicks());
    }

    @Test
    void drainingTheRiverCannotCompleteAProject() {
        var progress = new RestorationPolicy.Progress(true, true, 5900, 1000);
        var dry = new RestorationPolicy.Sample(false, true, 0, 0, 0, 0, 1100);
        assertEquals(
                0, RestorationPolicy.advance(progress, dry, 1100, 2400, 6000).thrivingTicks());
    }

    @Test
    void worldTimeRollbackNeverSubtractsOrAwardsTime() {
        var progress = new RestorationPolicy.Progress(true, true, 1000, 5000);
        var next = RestorationPolicy.advance(progress, healthy(4000), 4000, 2400, 6000);
        assertEquals(1000, next.thrivingTicks());
        assertEquals(4000, next.lastObservedAt());
    }

    @Test
    void aShortObservedPauseCannotBeCreditedOnReturn() {
        var progress = new RestorationPolicy.Progress(true, true, 1000, 1000);
        var paused = RestorationPolicy.paused(progress);
        var back = RestorationPolicy.advance(paused, healthy(1200), 1200, 2400, 6000);
        assertEquals(
                1000, back.thrivingTicks(), "The observed away interval must not count, even when the gap is short");
        assertEquals(
                1100,
                RestorationPolicy.advance(back, healthy(1300), 1300, 2400, 6000).thrivingTicks());
    }

    @Test
    void theFirstHealthyAssessmentStartsAClockWithoutBackdatingIt() {
        var initial = RestorationPolicy.Progress.begun(0);
        var healthy = RestorationPolicy.advance(initial, healthy(100), 100, 2400, 6000);
        assertEquals(0, healthy.thrivingTicks());
        assertEquals(
                100,
                RestorationPolicy.advance(healthy, healthy(200), 200, 2400, 6000)
                        .thrivingTicks());
    }
}
