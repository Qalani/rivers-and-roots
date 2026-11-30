package dev.riversandroots.journal;

/** Pure project rules; disconnected time and stale scans cannot earn hold time. */
public final class RestorationPolicy {
    private RestorationPolicy() {}

    public record Sample(
            boolean applicable,
            boolean thriving,
            int water,
            int open,
            int vegetation,
            int barrierEdges,
            long assessedAt) {}

    public record Progress(boolean greenBanks, boolean openChannel, int thrivingTicks, long lastObservedAt) {
        public static Progress begun(long now) {
            return new Progress(false, false, 0, -1);
        }
    }

    public static Progress paused(Progress old) {
        return new Progress(old.greenBanks, old.openChannel, old.thrivingTicks, -1);
    }

    public static Progress advance(Progress old, Sample sample, long now, int freshForTicks, int holdTicks) {
        long scanAge = now - sample.assessedAt;
        if (scanAge < 0 || scanAge > freshForTicks) {
            // Pause rather than fabricate evidence while the bounded scan queue catches up.
            return paused(old);
        }
        boolean green = sample.applicable
                && sample.water >= 8
                && sample.vegetation >= 4
                && sample.vegetation / (double) sample.water >= 0.65;
        boolean open = sample.applicable
                && sample.water >= 8
                && sample.open / (double) sample.water >= 0.35
                && sample.barrierEdges / (4.0 * sample.water) < 0.25;
        long elapsed = now - old.lastObservedAt;
        // Normal observation is every 100 ticks. Longer gaps are unloaded/offline time.
        int credit = old.lastObservedAt >= 0 && elapsed > 0 && elapsed <= 200 ? (int) elapsed : 0;
        boolean healthy = green && open && sample.thriving;
        int held = healthy ? (int) Math.min((long) holdTicks, (long) old.thrivingTicks + credit) : 0;
        return new Progress(old.greenBanks || green, old.openChannel || open, held, healthy ? now : -1);
    }
}
