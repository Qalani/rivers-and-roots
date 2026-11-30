package dev.riversandroots.test;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.journal.FieldJournalState;
import dev.riversandroots.journal.RiverJournal;
import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.restoration.RestorationManager;
import dev.riversandroots.restoration.RestorationTaskRewards;
import dev.riversandroots.restoration.RestorationTier;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import dev.riversandroots.restoration.survey.RiverSection;
import dev.riversandroots.restoration.survey.SurveyChallenges;
import dev.riversandroots.restoration.survey.TaskRewardEvidence;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

/** Reward policy on accepted evidence; the live-tracking suite also exercises actual placed gravel. */
public final class RestorationTaskRewardGameTests implements FabricGameTest {
    private static NbtCompound plan(BlockPos seed, int range, List<SurveyChallenges.Goal> entries) {
        NbtCompound saved = new NbtCompound(), plan = new NbtCompound();
        NbtList goals = new NbtList();
        saved.putInt("SurveySchema", 2);
        saved.putInt("SelectedRange", range);
        plan.putLong("Seed", seed.asLong());
        plan.putInt("Range", range);
        for (var entry : entries) {
            NbtCompound goal = new NbtCompound();
            goal.putString("Key", entry.key());
            goal.putString("Kind", entry.kind().name());
            goal.putLong("Anchor", entry.anchor().asLong());
            goal.putInt("Radius", entry.radius());
            goal.putInt("Required", entry.required());
            goals.add(goal);
        }
        plan.put("Goals", goals);
        saved.put("Plan", plan);
        return saved;
    }

    private static SurveyChallenges.Goal riffle(BlockPos seed) {
        return new SurveyChallenges.Goal("saved_riffle", SurveyChallenges.Kind.RIFFLE, seed.east(), 3, 8);
    }

    private static RiverSection riffleEvidence(BlockPos seed, long now, int length) {
        var water = new ArrayList<RiverSection.WaterCell>();
        for (int x = 0; x <= length; x++)
            for (int z = 0; z < 3; z++) {
                boolean riffle = x < 4 && z < 2;
                water.add(new RiverSection.WaterCell(
                        seed.add(x, 0, z), x + z, riffle ? 1 : 3, true, 0, false, 0, riffle, now));
            }
        return new RiverSection(seed, water, List.of(), false, false, now);
    }

    private static RiverSurveyTableBlockEntity table(TestContext context, BlockPos pos) {
        var world = context.getWorld();
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
        return (RiverSurveyTableBlockEntity) world.getBlockEntity(pos);
    }

    private static void nearby(ServerPlayerEntity player, BlockPos pos) {
        player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
    }

    private static void close(ServerPlayerEntity player) {
        player.networkHandler.disconnect(Text.literal("Task reward fixture complete"));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "task_reward_migration")
    public void aSavedHealthyEightOfEightPaysOnceDespiteZeroQualityUplift(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        var table = table(context, pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            nearby(player, pos);
            var goal = riffle(seed);
            table.read(plan(seed, 50, List.of(goal)), world.getRegistryManager());
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0,
                    "Loading an old saved completed plan cannot pay without current field evidence");
            table.accept(riffleEvidence(seed, world.getTime(), 22), 50);
            context.assertTrue(
                    table.assessment().tasks().getFirst().complete()
                            && table.assessment().tasks().getFirst().current() == 8,
                    "The migration fixture reproduces the healthy 8/8 task");
            var preview = RestorationManager.rewardPreview(player, table);
            context.assertTrue(
                    preview.availableMarks() == 0 && preview.uplift() == 0,
                    "Already completed work has no new quality uplift to claim");
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 5 && RestorationManager.marks(player) == 5,
                    "Freshly verified existing task completion must pay five Marks independently of the quality baseline");
            var view = RestorationManager.taskViews(player, table).getFirst();
            context.assertTrue(
                    view.rewardMarks() == 5
                            && view.rewardState() == RestorationPayload.TASK_REWARD_EARNED
                            && view.rewardText().equals("+5 Marks awarded"),
                    "The task card must clearly distinguish its paid reward from a zero uplift bonus");
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0,
                    "Repeated automatic checks cannot repeat migration awards");
            var saved = table.createNbt(world.getRegistryManager());
            table.read(saved, world.getRegistryManager());
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0,
                    "Reloaded tables cannot use saved completion as evidence");
            table.accept(riffleEvidence(seed, world.getTime(), 22), 50);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0 && RestorationManager.marks(player) == 5,
                    "Fresh evidence after reload retains the same once-only receipt");
            context.complete();
        } finally {
            close(player);
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "task_reward_overlap")
    public void movingTablesShrinkingRangesAndShiftingGoalsCannotReuseEightGravelColumns(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        var table = table(context, pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            nearby(player, pos);
            table.read(plan(seed, 300, List.of(riffle(seed))), world.getRegistryManager());
            table.accept(riffleEvidence(seed, world.getTime(), 240), 300);
            context.assertTrue(
                    table.tier().eligibility(table.section()).eligible()
                            && RestorationManager.awardTaskMarks(player, table) == 5,
                    "The original huge selection has genuinely sufficient measured coverage");
            BlockPos moved = pos.north(2);
            var second = table(context, moved);
            nearby(player, moved);
            var shifted = new SurveyChallenges.Goal(
                    "different_saved_key",
                    SurveyChallenges.Kind.RIFFLE,
                    seed.east(2).up(),
                    4,
                    8);
            second.read(plan(seed.east(), 50, List.of(shifted)), world.getRegistryManager());
            second.accept(riffleEvidence(seed, world.getTime(), 22), 50);
            context.assertTrue(
                    second.assessment().complete()
                            && second.tier().eligibility(second.section()).eligible(),
                    "The moved, vertically shifted and subdivided task must still really be 8/8");
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, second) == 0 && RestorationManager.marks(player) == 5,
                    "The same physical gravel cannot pay through a new table, range, radius, key or anchor");
            context.assertTrue(
                    RestorationManager.taskViews(player, second).getFirst().rewardState()
                            == RestorationPayload.TASK_REWARD_COVERED,
                    "Overlapping work explains that this habitat has already paid");
            var dry = second.section().water().stream()
                    .map(c -> new RiverSection.WaterCell(
                            c.pos(), c.pathDistance(), 3, true, 0, false, 0, false, world.getTime()))
                    .toList();
            second.accept(new RiverSection(seed, dry, List.of(), false, false, world.getTime()), 50);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, second) == 0,
                    "Destroying the features cannot reset credit");
            second.accept(riffleEvidence(seed, world.getTime(), 22), 50);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, second) == 0 && RestorationManager.marks(player) == 5,
                    "Repairing identical horizontal columns still cannot repay them");
            context.complete();
        } finally {
            close(player);
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "task_reward_persistence")
    public void spatialReceiptsAndWalletSurviveJournalRoundTripAndRemainPerPlayer(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        var table = table(context, pos);
        var first = context.createMockCreativeServerPlayerInWorld();
        var second = context.createMockCreativeServerPlayerInWorld();
        try {
            nearby(first, pos);
            nearby(second, pos);
            var goal = riffle(seed);
            table.read(plan(seed, 50, List.of(goal)), world.getRegistryManager());
            table.accept(riffleEvidence(seed, world.getTime(), 22), 50);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(first, table) == 5
                            && RestorationManager.awardTaskMarks(second, table) == 5,
                    "Collaborating players receive independent once-only task progression");
            var journal = RiverJournal.state(world);
            var reloaded = FieldJournalState.readNbt(
                    journal.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager());
            var notes = reloaded.existing(first.getUuid());
            String dimension = world.getRegistryKey().getValue().toString();
            context.assertTrue(
                    notes != null && notes.restorationMarks == 5 && notes.restorationMarksEarned == 5,
                    "Spendable and lifetime earned Marks survive saving");
            var parts = new TaskRewardEvidence(table.section()).parts(goal);
            context.assertTrue(
                    RestorationTaskRewards.rewardState(notes, dimension, goal, RestorationTier.SMALL, parts, 0)
                            == RestorationPayload.TASK_REWARD_EARNED,
                    "The original goal receipt survives journal serialization");
            var shifted = new SurveyChallenges.Goal(
                    "shifted", goal.kind(), goal.anchor().east(), 4, 8);
            context.assertTrue(
                    RestorationTaskRewards.rewardState(notes, dimension, shifted, RestorationTier.SMALL, parts, 0)
                            == RestorationPayload.TASK_REWARD_COVERED,
                    "The physical anti-replay mask survives independently of the goal key");
            context.assertTrue(
                    RestorationTaskRewards.rewardState(
                                    notes,
                                    "riversandroots:test_other_dimension",
                                    shifted,
                                    RestorationTier.SMALL,
                                    parts,
                                    0)
                            == RestorationPayload.TASK_REWARD_VERIFYING,
                    "Identical coordinates in another dimension do not share receipts");
            context.assertTrue(
                    RestorationManager.awardTaskMarks(first, table) == 0
                            && RestorationManager.awardTaskMarks(second, table) == 0,
                    "Neither participant can repeat a cooperative completion");
            context.complete();
        } finally {
            close(first);
            close(second);
        }
    }

    private static RiverSection aquaticEvidence(BlockPos seed, long now, boolean newPlant) {
        var water = new ArrayList<RiverSection.WaterCell>();
        for (int x = 0; x <= 22; x++)
            for (int z = 0; z < 2; z++) {
                boolean intrinsic = z == 0 && (x == 0 || newPlant && x == 4);
                boolean green = x == 0 || z == 0 && (x <= 3 || newPlant && x <= 7);
                water.add(new RiverSection.WaterCell(
                        seed.add(x, 0, z),
                        x + z,
                        1,
                        true,
                        green ? RiverSection.AQUATIC : 0,
                        false,
                        0,
                        false,
                        now,
                        dev.riversandroots.ecology.RiverForm.MEADOW,
                        intrinsic ? RiverSection.AQUATIC : 0,
                        -1,
                        0));
            }
        return new RiverSection(seed, water, List.of(), false, false, now);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "task_reward_sources")
    public void aSharedPlantSourceCannotRepayShiftedWaterButNewPlantingCan(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        var table = table(context, pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            nearby(player, pos);
            var first = new SurveyChallenges.Goal("aquatic_a", SurveyChallenges.Kind.AQUATIC_PLANTS, seed.east(), 1, 2);
            table.read(plan(seed, 50, List.of(first)), world.getRegistryManager());
            table.accept(aquaticEvidence(seed, world.getTime(), false), 50);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 5, "The first established aquatic patch pays");
            var shifted =
                    new SurveyChallenges.Goal("aquatic_b", SurveyChallenges.Kind.AQUATIC_PLANTS, seed.east(3), 1, 1);
            table.read(plan(seed, 50, List.of(shifted)), world.getRegistryManager());
            table.accept(aquaticEvidence(seed, world.getTime(), false), 50);
            context.assertTrue(
                    table.assessment().complete(), "The original plant also supports a new viewing footprint");
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0,
                    "Previously uncredited water influenced by the same paid plant cannot mint another task reward");
            table.accept(aquaticEvidence(seed, world.getTime(), true), 50);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 5 && RestorationManager.marks(player) == 10,
                    "Actual new planting supporting new columns can fund a distinct local task");
            context.complete();
        } finally {
            close(player);
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "task_reward_progression")
    public void twoLocalTasksFundAHoodAndEarlyForageWithoutAnyQualityBonus(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        var table = table(context, pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            nearby(player, pos);
            var flower = new SurveyChallenges.Goal("flower", SurveyChallenges.Kind.FLOWER_BANK, seed, 3, 2);
            table.read(plan(seed, 50, List.of(riffle(seed), flower)), world.getRegistryManager());
            var section = riffleEvidence(seed, world.getTime(), 22);
            table.accept(
                    new RiverSection(
                            seed,
                            section.water(),
                            List.of(
                                    new RiverSection.BankCell(
                                            seed.north().up(),
                                            RiverSection.FLOWERS,
                                            false,
                                            false,
                                            true,
                                            world.getTime()),
                                    new RiverSection.BankCell(
                                            seed.north().east().up(),
                                            RiverSection.FLOWERS,
                                            false,
                                            false,
                                            true,
                                            world.getTime())),
                            false,
                            false,
                            world.getTime()),
                    50);
            context.assertTrue(
                    RestorationManager.rewardPreview(player, table).availableMarks() == 0,
                    "The example has no hidden quality credit");
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 10 && RestorationManager.marks(player) == 10,
                    "Two ordinary completed tasks provide ten spendable Marks");
            context.assertTrue(
                    player.getInventory().count(BeaverContent.FORAGE_BUNDLE) == 1,
                    "The first ten task-earned Marks grant early forage");
            context.assertTrue(
                    RestorationManager.redeemReward(player, table, "hood")
                            && RestorationManager.marks(player) == 0
                            && player.getInventory().count(RestorationContent.HOOD) == 1,
                    "A useful equipment reward is reachable after two local tasks");
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0
                            && player.getInventory().count(BeaverContent.FORAGE_BUNDLE) == 1,
                    "Spending Marks cannot reset completion or forage milestones");
            context.complete();
        } finally {
            close(player);
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "task_reward_verification")
    public void remotePendingIncompleteAndOldEvidenceCannotAuthorizeTaskAwards(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        var table = table(context, pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            table.read(plan(seed, 50, List.of(riffle(seed))), world.getRegistryManager());
            var section = riffleEvidence(seed, world.getTime(), 22);
            table.accept(section, 50);
            nearby(player, pos.east(40));
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0, "An arbitrary remote table cannot pay");
            nearby(player, pos);
            table.beginScan(world.getTime());
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0,
                    "An in-flight whole survey cannot pay from its old completion");
            table.accept(
                    new RiverSection(
                            seed,
                            section.water(),
                            section.banks(),
                            false,
                            true,
                            world.getTime(),
                            false,
                            0,
                            0,
                            1,
                            List.of(seed.east(23))),
                    50);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0,
                    "Incomplete coverage cannot authorize a full-survey award");
            table.accept(riffleEvidence(seed, world.getTime() - 201, 22), 50);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0,
                    "Expired accepted evidence cannot pay after reopening a table");
            table.accept(riffleEvidence(seed, world.getTime() + 1, 22), 50);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0,
                    "Future-dated observations cannot authorize payment");
            table.accept(riffleEvidence(seed, world.getTime(), 22), 50);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 5,
                    "Fresh complete evidence is still accepted after all rejected attempts");
            context.complete();
        } finally {
            close(player);
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "task_reward_limits")
    public void fullWalletDefersReceiptAndBoundedHistoryNeverEvictsOldClaims(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        var table = table(context, pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            nearby(player, pos);
            var goal = riffle(seed);
            table.read(plan(seed, 50, List.of(goal)), world.getRegistryManager());
            table.accept(riffleEvidence(seed, world.getTime(), 22), 50);
            var notes = RiverJournal.state(world).notes(player.getUuid());
            notes.restorationMarks = 999_998;
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0 && notes.rewardedTasks.isEmpty(),
                    "A full wallet must not consume an unpaid completion receipt");
            context.assertTrue(
                    RestorationManager.taskViews(player, table).getFirst().rewardState()
                            == RestorationPayload.TASK_REWARD_WALLET_FULL,
                    "The UI explains how to receive a deferred task payment");
            context.assertTrue(
                    RestorationManager.redeemReward(player, table, "forage"),
                    "The player can free wallet space by buying useful supplies");
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 5 && notes.restorationMarks == 999_999,
                    "The entire deferred task amount arrives after room is available");
            notes.restorationMarks = 0;
            int original = notes.rewardedTasks.size();
            for (int n = original; n < FieldJournalState.MAX_REWARDED_TASKS; n++)
                notes.rewardedTasks.add("fixture:" + n);
            var freshGoal =
                    new SurveyChallenges.Goal("new_goal", SurveyChallenges.Kind.DEEP_REFUGE, seed.east(10), 3, 2);
            table.read(plan(seed, 50, List.of(freshGoal)), world.getRegistryManager());
            table.accept(riffleEvidence(seed, world.getTime(), 22), 50);
            context.assertTrue(
                    RestorationManager.awardTaskMarks(player, table) == 0
                            && notes.rewardedTasks.size() == FieldJournalState.MAX_REWARDED_TASKS,
                    "The explicit bound stops new claims instead of evicting exploitable old receipts");
            String dimension = world.getRegistryKey().getValue().toString();
            context.assertTrue(
                    notes.rewardedTasks.contains(RestorationTaskRewards.receiptKey(dimension, goal)),
                    "The original anti-replay receipt survives a full ledger");
            context.complete();
        } finally {
            close(player);
        }
    }
}
