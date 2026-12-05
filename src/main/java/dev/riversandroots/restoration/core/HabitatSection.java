package dev.riversandroots.restoration.core;

import java.util.List;
import net.minecraft.util.math.BlockPos;

/** Immutable evidence from one bounded survey of a single ecosystem. */
public interface HabitatSection {
    Ecosystem ecosystem();

    BlockPos seed();

    /** The measured columns: the only positions that can earn uplift. */
    List<? extends HabitatColumn> columns();

    /** Observed positions that inform scoring but are never measured or paid, such as river banks. */
    List<? extends Observed> context();

    boolean limited();

    boolean unloadedEdges();

    long surveyedAt();

    boolean capacityLimited();

    /** Measured columns carried over from earlier fieldwork rather than seen by this scan. */
    int retainedColumns();

    int missingColumns();

    List<BlockPos> missingTargetPositions();

    int maxPathDistance();

    long oldestObservedAt();

    long maxObservationAge(long now);

    boolean isFreshAt(BlockPos anchor, int radius, long now, long maxAge);
}
