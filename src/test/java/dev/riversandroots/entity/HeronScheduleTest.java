package dev.riversandroots.entity;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class HeronScheduleTest {
    @Test
    void DawnAndDuskFishingLeaveMiddayForOtherActivity() {
        for (long time : new long[] {0, 1999, 11000, 13499, 22500, 23999}) assertTrue(HeronSchedule.fishingHour(time));
        for (long time : new long[] {2000, 6000, 10000, 14000, 18000, 22000})
            assertFalse(HeronSchedule.fishingHour(time));
    }

    @Test
    void SleepingAndBriefMiddayRestCannotOverlapFishingHours() {
        for (int time = 0; time < 24000; time++) {
            if (HeronSchedule.sleepingHour(time))
                assertFalse(HeronSchedule.fishingHour(time) || HeronSchedule.restingHour(time));
            if (HeronSchedule.restingHour(time)) assertFalse(HeronSchedule.fishingHour(time));
            assertEquals(HeronSchedule.sleepingHour(time), HeronSchedule.sleepingHour(time + 24000L * 80000));
            assertEquals(HeronSchedule.fishingHour(time), HeronSchedule.fishingHour(time - 24000L));
        }
        assertTrue(HeronSchedule.sleepingHour(18000));
        assertFalse(HeronSchedule.sleepingHour(22000));
    }
}
