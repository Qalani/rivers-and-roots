package dev.riversandroots.restoration;

import dev.riversandroots.journal.FieldJournalState;
import dev.riversandroots.journal.RiverJournal;
import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.restoration.survey.RiverSection;
import dev.riversandroots.restoration.survey.SurveyChallenges;
import dev.riversandroots.restoration.survey.TaskRewardEvidence;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import org.jetbrains.annotations.Nullable;

/** Automatic task payments, separate from the existing quality-uplift bonus. */
public final class RestorationTaskRewards {
    public static final int LOCAL_MARKS = 5, LIVING_RIVER_MARKS = 10;

    private RestorationTaskRewards() {}

    public static int marks(SurveyChallenges.Kind kind) {
        return kind == SurveyChallenges.Kind.BALANCE ? LIVING_RIVER_MARKS : LOCAL_MARKS;
    }

    public static String receiptKey(String dimension, SurveyChallenges.Goal goal) {
        // Neither the table, selected range, radius, arbitrary goal key nor height can reset a receipt.
        return dimension + ":" + goal.kind().name() + ":" + goal.anchor().getX() + ":"
                + goal.anchor().getZ();
    }

    private static String patchKey(String dimension, BlockPos pos) {
        return dimension + ":" + ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static boolean paid(
            FieldJournalState.Notes notes, String dimension, SurveyChallenges.Kind kind, BlockPos pos) {
        var patch = notes.taskRewardPatches.get(patchKey(dimension, pos));
        return patch != null && patch.contains(kind.name(), pos.getX(), pos.getZ());
    }

    private static int required(SurveyChallenges.Goal goal, RestorationTier tier) {
        return goal.kind() == SurveyChallenges.Kind.BALANCE ? tier.minWater() : goal.required();
    }

    /** Pure receipt policy, also used to explain already rewarded overlapping work in the UI. */
    public static int rewardState(
            FieldJournalState.Notes notes,
            String dimension,
            SurveyChallenges.Goal goal,
            RestorationTier tier,
            List<TaskRewardEvidence.Part> parts,
            int pendingMarks) {
        if (notes.rewardedTasks.contains(receiptKey(dimension, goal))) return RestorationPayload.TASK_REWARD_EARNED;
        int contribution =
                TaskRewardEvidence.newContribution(goal.kind(), parts, p -> paid(notes, dimension, goal.kind(), p));
        if (contribution < required(goal, tier)) return RestorationPayload.TASK_REWARD_COVERED;
        if (notes.restorationMarks + pendingMarks > 1_000_000 - marks(goal.kind()))
            return RestorationPayload.TASK_REWARD_WALLET_FULL;
        var newPatches = new HashSet<String>();
        for (var part : parts) {
            if (!notes.taskRewardPatches.containsKey(patchKey(dimension, part.pos())))
                newPatches.add(patchKey(dimension, part.pos()));
            for (var source : part.sources())
                if (!notes.taskRewardPatches.containsKey(patchKey(dimension, source)))
                    newPatches.add(patchKey(dimension, source));
        }
        if (notes.rewardedTasks.size() >= FieldJournalState.MAX_REWARDED_TASKS
                || notes.taskRewardPatches.size() + newPatches.size() > FieldJournalState.MAX_TASK_REWARD_PATCHES)
            return RestorationPayload.TASK_REWARD_STORAGE_FULL;
        return RestorationPayload.TASK_REWARD_VERIFYING;
    }

    private static void credit(
            FieldJournalState.Notes notes,
            String dimension,
            SurveyChallenges.Goal goal,
            List<TaskRewardEvidence.Part> parts) {
        for (var part : parts) {
            creditColumn(notes, dimension, goal.kind(), part.pos());
            for (var source : part.sources()) creditColumn(notes, dimension, goal.kind(), source);
        }
        notes.rewardedTasks.add(receiptKey(dimension, goal));
    }

    private static void creditColumn(
            FieldJournalState.Notes notes, String dimension, SurveyChallenges.Kind kind, BlockPos pos) {
        notes.taskRewardPatches
                .computeIfAbsent(patchKey(dimension, pos), ignored -> new FieldJournalState.TaskRewardPatch())
                .credit(kind.name(), pos.getX(), pos.getZ());
    }

    private static boolean fullEvidenceReady(RiverSurveyTableBlockEntity table) {
        var section = table.section();
        return !table.scanning()
                && section != null
                && !section.capacityLimited()
                && section.missingColumns() == 0
                && table.tier().eligibility(section).eligible()
                && table.getWorld() != null
                && RestorationManager.sufficientlyRecent(table, table.getWorld().getTime());
    }

    @Nullable
    private static RiverSection evidence(
            RiverSurveyTableBlockEntity table, SurveyChallenges.Goal goal, boolean fullReady) {
        if (goal.kind() != SurveyChallenges.Kind.BALANCE && LiveFieldwork.watching(table, goal.key()))
            return LiveFieldwork.verified(table, goal.key());
        return fullReady ? table.section() : null;
    }

    private static boolean verifiedComplete(
            RiverSurveyTableBlockEntity table, SurveyChallenges.Goal goal, RiverSection evidence) {
        if (evidence == table.section() && table.assessment() != null)
            return table.assessment().tasks().stream().anyMatch(t -> t.goal().equals(goal) && t.complete());
        return SurveyChallenges.assess(
                        new SurveyChallenges.Plan(goal.anchor(), table.selectedRange(), List.of(goal)), evidence)
                .complete();
    }

    /** Caller must first validate a real nearby table or that player's authorized field-tracking session. */
    static int awardVerified(ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        if (table.plan() == null || table.section() == null) return 0;
        var saved = RiverJournal.state(player.getServerWorld());
        var notes = saved.notes(player.getUuid());
        if (notes == null) return 0;
        String dimension = player.getServerWorld().getRegistryKey().getValue().toString();
        boolean fullReady = fullEvidenceReady(table);
        Map<RiverSection, TaskRewardEvidence> indices = new IdentityHashMap<>();
        int awarded = 0, tasks = 0;
        String title = "";
        for (var goal : table.plan().goals()) {
            if (notes.rewardedTasks.contains(receiptKey(dimension, goal))) continue;
            RiverSection evidence = evidence(table, goal, fullReady);
            if (evidence == null || !verifiedComplete(table, goal, evidence)) continue;
            var parts =
                    indices.computeIfAbsent(evidence, TaskRewardEvidence::new).parts(goal);
            if (rewardState(notes, dimension, goal, table.tier(), parts, awarded)
                    != RestorationPayload.TASK_REWARD_VERIFYING) continue;
            credit(notes, dimension, goal, parts);
            awarded += marks(goal.kind());
            tasks++;
            if (table.assessment() != null)
                title = table.assessment().tasks().stream()
                        .filter(t -> t.goal().equals(goal))
                        .map(SurveyChallenges.Task::title)
                        .findFirst()
                        .orElse("");
        }
        if (awarded > 0) {
            RiverkeeperRewardService.creditTaskMarks(player, awarded, tasks, title);
            // Both an open table and its field HUD receive the new receipt immediately.
            table.fieldProgressChanged();
        }
        return awarded;
    }

    public static List<RestorationPayload.TaskView> decorate(
            ServerPlayerEntity player, RiverSurveyTableBlockEntity table, List<RestorationPayload.TaskView> tasks) {
        if (table.plan() == null) return tasks;
        var notes = RiverJournal.state(player.getServerWorld()).existing(player.getUuid());
        String dimension = player.getServerWorld().getRegistryKey().getValue().toString();
        boolean fullReady = fullEvidenceReady(table);
        Map<RiverSection, TaskRewardEvidence> indices = new IdentityHashMap<>();
        return tasks.stream()
                .map(task -> {
                    var goal = table.plan().goals().stream()
                            .filter(g -> g.key().equals(task.key()))
                            .findFirst()
                            .orElse(null);
                    if (goal == null) return task;
                    int state = task.complete()
                            ? RestorationPayload.TASK_REWARD_VERIFYING
                            : RestorationPayload.TASK_REWARD_PENDING;
                    if (notes != null && notes.rewardedTasks.contains(receiptKey(dimension, goal)))
                        state = RestorationPayload.TASK_REWARD_EARNED;
                    else if (notes != null && task.complete()) {
                        var evidence = evidence(table, goal, fullReady);
                        if (evidence != null && verifiedComplete(table, goal, evidence))
                            state = rewardState(
                                    notes,
                                    dimension,
                                    goal,
                                    table.tier(),
                                    indices.computeIfAbsent(evidence, TaskRewardEvidence::new)
                                            .parts(goal),
                                    0);
                    }
                    return task.withReward(marks(goal.kind()), state);
                })
                .toList();
    }
}
