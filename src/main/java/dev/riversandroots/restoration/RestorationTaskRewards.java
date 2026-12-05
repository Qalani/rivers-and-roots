package dev.riversandroots.restoration;

import dev.riversandroots.journal.FieldJournalState;
import dev.riversandroots.journal.RiverJournal;
import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.restoration.core.Ecosystem;
import dev.riversandroots.restoration.core.Ecosystems;
import dev.riversandroots.restoration.core.EvidencePart;
import dev.riversandroots.restoration.core.HabitatSection;
import dev.riversandroots.restoration.core.PlannedGoal;
import dev.riversandroots.restoration.core.TaskKind;
import dev.riversandroots.restoration.core.TaskPlanner;
import dev.riversandroots.restoration.core.TierSpec;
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

/** Automatic task payments, separate from the quality-uplift bonus, for every ecosystem. */
public final class RestorationTaskRewards {
    public static final int LOCAL_MARKS = TaskKind.LOCAL_MARKS, LIVING_RIVER_MARKS = TaskKind.WHOLE_HABITAT_MARKS;

    private RestorationTaskRewards() {}

    public static int marks(SurveyChallenges.Kind kind) {
        return kind.taskKind().marks();
    }

    public static String receiptKey(String dimension, PlannedGoal goal) {
        // Neither the table, selected range, radius, arbitrary goal key nor height can reset a receipt.
        return dimension + ":" + goal.taskKind().saveName() + ":"
                + goal.anchor().getX() + ":" + goal.anchor().getZ();
    }

    private static String patchKey(String dimension, BlockPos pos) {
        return dimension + ":" + ChunkPos.toLong(pos.getX() >> 4, pos.getZ() >> 4);
    }

    /**
     * Whether this column already paid for this kind, or for any task of another ecosystem: one column is never
     * paid by two ecosystems' task ledgers.
     */
    private static boolean paid(
            FieldJournalState.Notes notes,
            FieldJournalState.Ledger ledger,
            String dimension,
            TaskKind kind,
            BlockPos pos) {
        String key = patchKey(dimension, pos);
        var patch = ledger.taskRewardPatches().get(key);
        if (patch != null && patch.contains(kind.saveName(), pos.getX(), pos.getZ())) return true;
        for (var other : notes.ledgers()) {
            if (other == ledger) continue;
            var elsewhere = other.taskRewardPatches().get(key);
            if (elsewhere != null && elsewhere.containsAny(pos.getX(), pos.getZ())) return true;
        }
        return false;
    }

    /** River receipt policy for an explicit size, kept for existing callers and checks. */
    public static int rewardState(
            FieldJournalState.Notes notes,
            String dimension,
            SurveyChallenges.Goal goal,
            RestorationTier tier,
            List<TaskRewardEvidence.Part> parts,
            int pendingMarks) {
        var river = Ecosystems.river();
        return rewardState(notes, river, dimension, goal, river.tier(tier), parts, pendingMarks);
    }

    /** Pure receipt policy, also used to explain already rewarded overlapping work in the UI. */
    public static int rewardState(
            FieldJournalState.Notes notes,
            Ecosystem ecosystem,
            String dimension,
            PlannedGoal goal,
            TierSpec tier,
            List<? extends EvidencePart> parts,
            int pendingMarks) {
        var ledger = notes.ledger(ecosystem);
        if (ledger.rewardedTasks().contains(receiptKey(dimension, goal))) return RestorationPayload.TASK_REWARD_EARNED;
        TaskKind kind = goal.taskKind();
        int contribution =
                ecosystem.planner().newContribution(kind, parts, p -> paid(notes, ledger, dimension, kind, p));
        if (contribution < ecosystem.planner().requiredEvidence(goal, tier))
            return RestorationPayload.TASK_REWARD_COVERED;
        if (notes.restorationMarks + pendingMarks > 1_000_000 - kind.marks())
            return RestorationPayload.TASK_REWARD_WALLET_FULL;
        var newPatches = new HashSet<String>();
        for (var part : parts) {
            if (!ledger.taskRewardPatches().containsKey(patchKey(dimension, part.pos())))
                newPatches.add(patchKey(dimension, part.pos()));
            for (var source : part.sources())
                if (!ledger.taskRewardPatches().containsKey(patchKey(dimension, source)))
                    newPatches.add(patchKey(dimension, source));
        }
        if (ledger.rewardedTasks().size() >= FieldJournalState.MAX_REWARDED_TASKS
                || ledger.taskRewardPatches().size() + newPatches.size() > FieldJournalState.MAX_TASK_REWARD_PATCHES)
            return RestorationPayload.TASK_REWARD_STORAGE_FULL;
        return RestorationPayload.TASK_REWARD_VERIFYING;
    }

    private static void credit(
            FieldJournalState.Ledger ledger, String dimension, PlannedGoal goal, List<? extends EvidencePart> parts) {
        for (var part : parts) {
            creditColumn(ledger, dimension, goal.taskKind(), part.pos());
            for (var source : part.sources()) creditColumn(ledger, dimension, goal.taskKind(), source);
        }
        ledger.rewardedTasks().add(receiptKey(dimension, goal));
    }

    private static void creditColumn(FieldJournalState.Ledger ledger, String dimension, TaskKind kind, BlockPos pos) {
        ledger.taskRewardPatches()
                .computeIfAbsent(patchKey(dimension, pos), ignored -> new FieldJournalState.TaskRewardPatch())
                .credit(kind.saveName(), pos.getX(), pos.getZ());
    }

    private static boolean fullEvidenceReady(SurveyProject project) {
        var section = project.section();
        return !project.scanning()
                && section != null
                && !section.capacityLimited()
                && section.missingColumns() == 0
                && project.eligibility(section).eligible()
                && project.world() != null
                && RestorationManager.sufficientlyRecent(
                        project, project.world().getTime());
    }

    @Nullable
    private static HabitatSection evidence(SurveyProject project, PlannedGoal goal, boolean fullReady) {
        if (!goal.taskKind().wholeHabitat() && LiveFieldwork.watching(project, goal.key()))
            return LiveFieldwork.verified(project, goal.key());
        return fullReady ? project.section() : null;
    }

    private static boolean verifiedComplete(SurveyProject project, PlannedGoal goal, HabitatSection evidence) {
        if (evidence == project.section() && project.assessment() != null)
            return project.assessment().tasks().stream().anyMatch(t -> t.goal().equals(goal) && t.complete());
        var planner = project.ecosystem().planner();
        return planner.assess(planner.plan(goal.anchor(), project.range(), List.of(goal)), evidence)
                .complete();
    }

    /** Caller must first validate a real nearby table or that player's authorized field-tracking session. */
    static int awardVerified(ServerPlayerEntity player, RiverSurveyTableBlockEntity table) {
        return awardVerified(player, table.river());
    }

    static int awardVerified(ServerPlayerEntity player, SurveyProject project) {
        if (project.plan() == null || project.section() == null) return 0;
        var saved = RiverJournal.state(player.getServerWorld());
        var notes = saved.notes(player.getUuid());
        if (notes == null) return 0;
        var ecosystem = project.ecosystem();
        var ledger = notes.ledger(ecosystem);
        String dimension = player.getServerWorld().getRegistryKey().getValue().toString();
        boolean fullReady = fullEvidenceReady(project);
        Map<HabitatSection, TaskPlanner.TaskEvidence> indices = new IdentityHashMap<>();
        int awarded = 0, tasks = 0;
        String title = "";
        for (var goal : project.plan().goals()) {
            if (ledger.rewardedTasks().contains(receiptKey(dimension, goal))) continue;
            HabitatSection evidence = evidence(project, goal, fullReady);
            if (evidence == null || !verifiedComplete(project, goal, evidence)) continue;
            var parts = indices.computeIfAbsent(evidence, ecosystem.planner()::evidence)
                    .parts(goal);
            if (rewardState(notes, ecosystem, dimension, goal, project.tier(), parts, awarded)
                    != RestorationPayload.TASK_REWARD_VERIFYING) continue;
            credit(ledger, dimension, goal, parts);
            awarded += goal.taskKind().marks();
            tasks++;
            if (project.assessment() != null)
                title = project.assessment().tasks().stream()
                        .filter(t -> t.goal().equals(goal))
                        .map(t -> t.title())
                        .findFirst()
                        .orElse("");
        }
        if (awarded > 0) {
            RiverkeeperRewardService.creditTaskMarks(player, awarded, tasks, title);
            // Both an open table and its field HUD receive the new receipt immediately.
            project.fieldProgressChanged();
        }
        return awarded;
    }

    public static List<RestorationPayload.TaskView> decorate(
            ServerPlayerEntity player, RiverSurveyTableBlockEntity table, List<RestorationPayload.TaskView> tasks) {
        return decorate(player, table.river(), tasks);
    }

    public static List<RestorationPayload.TaskView> decorate(
            ServerPlayerEntity player, SurveyProject project, List<RestorationPayload.TaskView> tasks) {
        if (project.plan() == null) return tasks;
        var notes = RiverJournal.state(player.getServerWorld()).existing(player.getUuid());
        var ecosystem = project.ecosystem();
        String dimension = player.getServerWorld().getRegistryKey().getValue().toString();
        boolean fullReady = fullEvidenceReady(project);
        Map<HabitatSection, TaskPlanner.TaskEvidence> indices = new IdentityHashMap<>();
        return tasks.stream()
                .map(task -> {
                    PlannedGoal goal = project.plan().goals().stream()
                            .filter(g -> g.key().equals(task.key()))
                            .findFirst()
                            .orElse(null);
                    if (goal == null) return task;
                    int state = task.complete()
                            ? RestorationPayload.TASK_REWARD_VERIFYING
                            : RestorationPayload.TASK_REWARD_PENDING;
                    if (notes != null && notes.ledger(ecosystem).rewardedTasks().contains(receiptKey(dimension, goal)))
                        state = RestorationPayload.TASK_REWARD_EARNED;
                    else if (notes != null && task.complete()) {
                        var evidence = evidence(project, goal, fullReady);
                        if (evidence != null && verifiedComplete(project, goal, evidence))
                            state = rewardState(
                                    notes,
                                    ecosystem,
                                    dimension,
                                    goal,
                                    project.tier(),
                                    indices.computeIfAbsent(evidence, ecosystem.planner()::evidence)
                                            .parts(goal),
                                    0);
                    }
                    return task.withReward(goal.taskKind().marks(), state);
                })
                .toList();
    }
}
