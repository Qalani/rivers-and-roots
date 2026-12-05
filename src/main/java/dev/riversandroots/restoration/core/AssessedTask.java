package dev.riversandroots.restoration.core;

import java.util.List;
import net.minecraft.util.math.BlockPos;

/** A goal's progress against one survey. */
public interface AssessedTask {
    PlannedGoal goal();

    String title();

    String instruction();

    int current();

    int required();

    boolean complete();

    List<BlockPos> targets();

    int color();
}
