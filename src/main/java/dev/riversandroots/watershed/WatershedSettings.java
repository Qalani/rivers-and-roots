package dev.riversandroots.watershed;

/** All limits are per loaded server dimension; no scan creates chunk tickets. */
public record WatershedSettings(
        int columnsPerTick,
        int rescanIntervalTicks,
        int playerChunkRadius,
        int maxQueuedChunks,
        int maxSavedChunks) {

    public static final WatershedSettings DEFAULTS = new WatershedSettings(12, 1200, 1, 512, 8192);

    public WatershedSettings {
        if (columnsPerTick < 1 || columnsPerTick > 128) {
            throw new IllegalArgumentException("watershed columnsPerTick must be between 1 and 128");
        }
        if (rescanIntervalTicks < 100 || rescanIntervalTicks > 72000) {
            throw new IllegalArgumentException("watershed rescanIntervalTicks must be between 100 and 72000");
        }
        if (playerChunkRadius < 0 || playerChunkRadius > 4) {
            throw new IllegalArgumentException("watershed playerChunkRadius must be between 0 and 4");
        }
        if (maxQueuedChunks < 16 || maxQueuedChunks > 4096) {
            throw new IllegalArgumentException("watershed maxQueuedChunks must be between 16 and 4096");
        }
        if (maxSavedChunks < 64 || maxSavedChunks > 32768) {
            throw new IllegalArgumentException("watershed maxSavedChunks must be between 64 and 32768");
        }
    }
}
