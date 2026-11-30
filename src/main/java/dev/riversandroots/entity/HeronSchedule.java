package dev.riversandroots.entity;

/** Overworld clock windows; time-of-day wrapping also works after /time changes. */
public final class HeronSchedule {
    private HeronSchedule() {}

    public static boolean fishingHour(long time) {
        long day = Math.floorMod(time, 24000L);
        return day < 2000 || day >= 11000 && day < 13500 || day >= 22500;
    }

    public static boolean sleepingHour(long time) {
        long day = Math.floorMod(time, 24000L);
        return day >= 14000 && day < 22000;
    }

    public static boolean restingHour(long time) {
        long day = Math.floorMod(time, 24000L);
        return day >= 4000 && day < 10000;
    }
}
