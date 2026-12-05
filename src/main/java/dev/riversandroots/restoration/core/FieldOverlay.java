package dev.riversandroots.restoration.core;

import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * Small local checks merged over one table's accepted survey while a player tracks a task. The shared fieldwork
 * scheduler owns timing, budgets and verification; an overlay owns only its ecosystem's evidence.
 */
public interface FieldOverlay {
    /** Forget every local observation, as when the plan changes. */
    void clearObservations();

    /**
     * Rebuild from a newly accepted survey (or nothing), replaying only local observations newer than it. An
     * observation made before {@code acceptedScanDuration} ticks ahead of the survey's end is dropped.
     */
    void reset(@Nullable HabitatSection base, long acceptedScanDuration);

    /** The accepted survey with every retained local observation applied. */
    HabitatSection display();

    /** A bounded scan of the loaded square around {@code center}. */
    HabitatScanner scanner(ServerWorld world, BlockPos center, int radius);

    /** Applies a finished local check of the square around {@code center}. */
    Merge merge(ServerWorld world, HabitatSection fresh, BlockPos center, int radius, long now);

    /** Whether every chunk of the square was loaded, and whether any habitat in it changed. */
    record Merge(boolean loaded, boolean changed) {}
}
