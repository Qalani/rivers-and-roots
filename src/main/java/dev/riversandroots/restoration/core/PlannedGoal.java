package dev.riversandroots.restoration.core;

import net.minecraft.util.math.BlockPos;

/** One goal of a survey plan. Its anchor and quantity never change on resurvey. */
public interface PlannedGoal {
    String key();

    TaskKind taskKind();

    BlockPos anchor();

    int radius();

    int required();
}
