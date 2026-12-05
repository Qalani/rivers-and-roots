package dev.riversandroots.restoration.core;

import java.util.List;
import java.util.function.Predicate;
import net.minecraft.util.math.BlockPos;

/** Chooses, assesses and evidences an ecosystem's tasks, from already observed habitat only. */
public interface TaskPlanner {
    HabitatPlan createPlan(HabitatSection section, int range);

    HabitatAssessment assess(HabitatPlan plan, HabitatSection section);

    /** Rebuilds a saved plan; invalid values are clamped exactly as a freshly planned goal would be. */
    HabitatPlan plan(BlockPos seed, int range, List<PlannedGoal> goals);

    PlannedGoal goal(String key, TaskKind kind, BlockPos anchor, int radius, int required);

    /** Indexes one accepted survey for the receipts of all its completed goals. */
    TaskEvidence evidence(HabitatSection section);

    /** How much of a goal's evidence is not already paid; variety kinds count new groups instead of parts. */
    int newContribution(TaskKind kind, List<? extends EvidencePart> parts, Predicate<BlockPos> paid);

    /** The evidence a goal of this kind needs to pay; the whole-habitat goal needs the size's minimum columns. */
    int requiredEvidence(PlannedGoal goal, TierSpec tier);

    interface TaskEvidence {
        List<? extends EvidencePart> parts(PlannedGoal goal);
    }
}
