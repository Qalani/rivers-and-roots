package dev.riversandroots.restoration.core;

import java.util.List;
import net.minecraft.util.math.BlockPos;

/** A plan chosen once from real deficiencies, then kept on resurvey. */
public interface HabitatPlan {
    BlockPos seed();

    int range();

    List<? extends PlannedGoal> goals();
}
