package dev.riversandroots.restoration.core;

import net.minecraft.util.math.BlockPos;

/** Something a survey saw at a position; a negative time means "when the survey finished". */
public interface Observed {
    BlockPos pos();

    long observedAt();
}
