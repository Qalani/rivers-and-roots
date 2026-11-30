package dev.riversandroots.test;

import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.content.WetlandContent;
import dev.riversandroots.network.BeaverSurveyPayload;
import dev.riversandroots.network.RestorationActionPayload;
import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.network.RestorationTrackingPayload;
import dev.riversandroots.restoration.RestorationManager;
import dev.riversandroots.restoration.RestorationTier;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import dev.riversandroots.restoration.survey.RiverSection;
import dev.riversandroots.restoration.survey.SurveyChallenges;
import io.netty.buffer.Unpooled;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

public final class RestorationTableGameTests implements FabricGameTest {
    private static NbtCompound savedPlan(BlockPos seed) {
        NbtCompound root = new NbtCompound(), plan = new NbtCompound();
        root.putInt("SurveySchema", 2);
        root.putInt("SelectedRange", 50);
        plan.putLong("Seed", seed.asLong());
        plan.putInt("Range", 50);
        NbtList goals = new NbtList();
        for (var kind : List.of(
                SurveyChallenges.Kind.CHANNEL,
                SurveyChallenges.Kind.BIODIVERSITY,
                SurveyChallenges.Kind.RIFFLE,
                SurveyChallenges.Kind.DEEP_REFUGE,
                SurveyChallenges.Kind.SIDE_POOL,
                SurveyChallenges.Kind.BRUSHWOOD,
                SurveyChallenges.Kind.BALANCE)) {
            NbtCompound goal = new NbtCompound();
            goal.putString("Key", kind.name().toLowerCase());
            goal.putString("Kind", kind.name());
            goal.putLong("Anchor", seed.asLong());
            goal.putInt("Radius", 5);
            goal.putInt("Required", 1);
            goals.add(goal);
        }
        plan.put("Goals", goals);
        root.put("Plan", plan);
        return root;
    }

    private static RiverSection healthy(BlockPos seed, long time) {
        var water = new ArrayList<RiverSection.WaterCell>();
        for (int x = 0; x <= 20; x++)
            for (int z = 0; z <= 1; z++)
                water.add(new RiverSection.WaterCell(
                        seed.add(x, 0, z), Math.abs(x) + Math.abs(z), x % 3 == 0 ? 2 : 1, true, 15, true, 0, true));
        return new RiverSection(
                seed,
                water,
                List.of(
                        new RiverSection.BankCell(seed.add(-2, 1, 0), 8, true, false, true),
                        new RiverSection.BankCell(seed.add(2, 1, 0), 8, true, false, true)),
                false,
                false,
                time);
    }

    private static RiverSection poor(RiverSection source) {
        var water = source.water().stream()
                .map(c -> new RiverSection.WaterCell(c.pos(), c.pathDistance(), 1, true, 0, false, 0, false))
                .toList();
        return new RiverSection(source.seed(), water, List.of(), false, false, source.surveyedAt());
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void fixedGoalsSurviveCompressedSavingButEvidenceIsReassessed(TestContext context) throws Exception {
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        var world = context.getWorld();
        RiverSurveyTableBlockEntity original =
                new RiverSurveyTableBlockEntity(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState());
        original.read(savedPlan(seed), world.getRegistryManager());
        original.accept(healthy(seed, world.getTime()), 50);
        var first = original.plan();
        context.assertTrue(original.assessment().complete(), "Every challenge kind can feed the completion consumer");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(original.createNbt(world.getRegistryManager()), bytes);
        var saved =
                NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()), NbtSizeTracker.ofUnlimitedBytes());
        var restored = new RiverSurveyTableBlockEntity(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState());
        restored.read(saved, world.getRegistryManager());
        context.assertTrue(
                restored.plan().equals(first),
                "The original seed, seven anchors, radii and required totals must survive saving");
        context.assertTrue(
                restored.section() == null && restored.assessment() == null,
                "Old habitat evidence cannot authorize a reward after loading");
        restored.accept(new RiverSection(seed, List.of(), List.of(), false, false, world.getTime()), 50);
        context.assertTrue(
                restored.plan().equals(first) && restored.assessment() == null,
                "Draining the river keeps its fixed objectives and removes completion");
        saved.putInt("SurveySchema", 99);
        restored.read(saved, world.getRegistryManager());
        context.assertTrue(restored.plan() == null, "Unknown survey schemas must be surveyed afresh");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void liveSurveyAndActionPacketsKeepSessionAndWorldTargets(TestContext context) {
        RegistryByteBuf buffer =
                new RegistryByteBuf(Unpooled.buffer(), context.getWorld().getRegistryManager());
        try {
            UUID session = UUID.randomUUID();
            BlockPos table = new BlockPos(-42, 63, 120);
            var task = new RestorationPayload.TaskView(
                    "riffle",
                    "Shallow riffle",
                    "Place Riffle Gravel beneath the marked water.",
                    5,
                    5,
                    true,
                    0xE5C76F,
                    List.of(table.east().down()),
                    5,
                    RestorationPayload.TASK_REWARD_EARNED);
            var view = new RestorationPayload(
                    session,
                    table,
                    table.east(),
                    300,
                    RestorationPayload.READY,
                    100,
                    76,
                    9,
                    true,
                    false,
                    false,
                    false,
                    "Connected river",
                    List.of(table.east(), table.east(299)),
                    List.of(task),
                    true,
                    "Huge reach measured",
                    "Restoration Marks",
                    "Verified habitat uplift",
                    task.key(),
                    40,
                    33,
                    43,
                    22);
            RestorationPayload.CODEC.encode(buffer, view);
            context.assertTrue(
                    RestorationPayload.CODEC.decode(buffer).equals(view),
                    "The live view must retain its session, exact world positions and measurable objectives");
            buffer.clear();
            var action =
                    new RestorationActionPayload(session, table, RestorationActionPayload.SET_RANGE, 300, task.key());
            RestorationActionPayload.CODEC.encode(buffer, action);
            context.assertTrue(
                    RestorationActionPayload.CODEC.decode(buffer).equals(action),
                    "Camera actions retain their size and task key");
            buffer.clear();
            var tracked = new RestorationTrackingPayload(
                    session,
                    table,
                    Identifier.of("minecraft", "overworld"),
                    300,
                    RestorationTrackingPayload.ACTIVE,
                    91,
                    "Work at the highlighted blocks",
                    task);
            RestorationTrackingPayload.CODEC.encode(buffer, tracked);
            context.assertTrue(
                    RestorationTrackingPayload.CODEC.decode(buffer).equals(tracked),
                    "The independent normal-view task retains dimension, progress and highlights");
            buffer.clear();
            var cleared = new RestorationTrackingPayload(
                    session,
                    table,
                    Identifier.of("minecraft", "overworld"),
                    50,
                    RestorationTrackingPayload.CLEARED,
                    Long.MAX_VALUE,
                    "Cleared",
                    null);
            RestorationTrackingPayload.CODEC.encode(buffer, cleared);
            context.assertTrue(
                    RestorationTrackingPayload.CODEC.decode(buffer).equals(cleared),
                    "A clear packet safely carries no task");
            buffer.clear();
            var colony = new BeaverSurveyPayload.ColonyView(
                    table.east(12),
                    table.east(10),
                    "building",
                    "Packing the retaining bank",
                    43,
                    0,
                    List.of(table.north(24).up(2), table.north(25).up(2)),
                    List.of(table.east(12).north()));
            var engineering = new BeaverSurveyPayload(session, List.of(colony));
            BeaverSurveyPayload.CODEC.encode(buffer, engineering);
            context.assertTrue(
                    BeaverSurveyPayload.CODEC.decode(buffer).equals(engineering),
                    "Engineering annotations retain their authorised camera session and actual world positions");
            buffer.clear();
            buffer.writeUuid(session);
            buffer.writeVarInt(5);
            boolean rejected = false;
            try {
                BeaverSurveyPayload.CODEC.decode(buffer);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            context.assertTrue(
                    rejected, "An oversized engineering packet must be rejected before reading unbounded colony data");
        } finally {
            buffer.release();
        }
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "survey_reward")
    public void actualUpliftRewardRequiresNearbyFreshEvidenceAndCannotRepeat(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1));
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
        var table = (RiverSurveyTableBlockEntity) world.getBlockEntity(pos);
        BlockPos seed = pos.east(3);
        table.read(savedPlan(seed), world.getRegistryManager());
        table.accept(poor(healthy(seed, world.getTime())), 50);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            RestorationManager.rewardPreview(player, table);
            table.accept(healthy(seed, world.getTime()), 50);
            player.refreshPositionAndAngles(pos.getX() + 40, pos.getY(), pos.getZ(), 0, 0);
            context.assertTrue(
                    !RestorationManager.claimReward(player, table), "A remote player cannot claim a table reward");
            player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
            table.beginScan(world.getTime());
            context.assertTrue(
                    !RestorationManager.claimReward(player, table),
                    "A pending scan cannot award against old completion");
            table.accept(healthy(seed, world.getTime()), 50);
            RestorationManager.handleAction(
                    player, new RestorationActionPayload(UUID.randomUUID(), pos, RestorationActionPayload.CLAIM));
            context.assertTrue(
                    player.getInventory().count(WetlandContent.RIVER_STEWARD_PLAQUE.asItem()) == 0,
                    "An unrecognized camera session cannot claim rewards");
            context.assertTrue(
                    RestorationManager.claimReward(player, table),
                    "A nearby player can collect fresh verified habitat uplift");
            context.assertTrue(
                    !RestorationManager.claimReward(player, table),
                    "The same already credited quality gain cannot pay twice");
            context.assertTrue(
                    player.getInventory().count(WetlandContent.RIVER_STEWARD_PLAQUE.asItem()) == 1,
                    "Exactly one real plaque must reach inventory");
            context.assertTrue(
                    RestorationManager.marks(player) > 0
                            && player.getInventory().count(RestorationContent.REED_PLANTER) == 0,
                    "Uplift grants Marks rather than a retired planting tool");
            context.assertTrue(
                    player.getInventory().count(dev.riversandroots.beaver.BeaverContent.FORAGE_BUNDLE) > 0,
                    "A meaningful early restoration supplies its first beaver attractant");
            var award = world.getServer()
                    .getAdvancementLoader()
                    .get(dev.riversandroots.RiversAndRoots.id("restoration/living_river"));
            context.assertTrue(
                    award != null
                            && player.getAdvancementTracker().getProgress(award).isDone(),
                    "The Living River advancement is awarded");
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Survey fixture complete"));
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void sizePersistsAndLegacyGoalsMigrateWithoutMovingTheirAnchor(TestContext context) {
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        var world = context.getWorld();
        var table = new RiverSurveyTableBlockEntity(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState());
        NbtCompound legacy = savedPlan(seed);
        legacy.putInt("SurveySchema", 1);
        table.read(legacy, world.getRegistryManager());
        context.assertTrue(
                table.plan() == null && seed.equals(table.seed()),
                "The former fixed seven-goal plan migrates to local generation while preserving its river");
        table.selectRange(300);
        var saved = table.createNbt(world.getRegistryManager());
        var restored = new RiverSurveyTableBlockEntity(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState());
        restored.read(saved, world.getRegistryManager());
        context.assertTrue(
                restored.selectedRange() == 300 && restored.seed().equals(seed) && restored.plan() == null,
                "A huge pending survey keeps its selected tier and anchor across saves");
        context.assertTrue(
                restored.section() == null, "Field observations never become trusted completion evidence through NBT");
        context.complete();
    }

    private static RiverSection tierEvidence(BlockPos seed, long time, RestorationTier tier) {
        var water = new ArrayList<RiverSection.WaterCell>();
        for (int x = 0; x <= tier.minSpan(); x++)
            for (int z = 0; z < 4; z++)
                water.add(
                        new RiverSection.WaterCell(seed.add(x, 0, z), x, x % 3 == 0 ? 2 : 1, true, 15, true, 0, true));
        return new RiverSection(
                seed,
                water,
                List.of(new RiverSection.BankCell(seed.add(0, 1, -1), 8, true, false, true)),
                false,
                false,
                time);
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "tier_rewards")
    public void expandingAMeasuredReachOnlyPaysForNewQualityGain(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
        var table = (RiverSurveyTableBlockEntity) world.getBlockEntity(pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
            int previous = 0;
            for (var tier : RestorationTier.values()) {
                NbtCompound saved = savedPlan(seed);
                saved.getCompound("Plan").putInt("Range", tier.range());
                saved.putInt("SelectedRange", tier.range());
                table.read(saved, world.getRegistryManager());
                var restored = tierEvidence(seed, world.getTime(), tier);
                table.accept(poor(restored), tier.range());
                RestorationManager.rewardPreview(player, table);
                RestorationManager.awardTaskMarks(player, table);
                previous = RestorationManager.marks(player);
                context.assertFalse(
                        RestorationManager.claimReward(player, table),
                        "Changing the size without improvement must not grant a reward");
                table.accept(restored, tier.range());
                context.assertTrue(
                        RestorationManager.claimReward(player, table),
                        "Improving newly measured river habitat must earn incremental Marks");
                context.assertTrue(
                        RestorationManager.marks(player) > previous,
                        "Additional restored extent must increase the useful reward");
                previous = RestorationManager.marks(player);
                context.assertFalse(
                        RestorationManager.claimReward(player, table),
                        "A repeat claim cannot pay for the same improvement");
            }
            for (String key : List.of("hood", "coat", "trousers", "waders", "spade"))
                context.assertTrue(
                        RestorationManager.redeemReward(player, table, key),
                        "A substantially restored river should fund the functional equipment set");
            for (var item : List.of(
                    RestorationContent.HOOD,
                    RestorationContent.COAT,
                    RestorationContent.TROUSERS,
                    RestorationContent.WADERS,
                    RestorationContent.RIVERBED_SPADE))
                context.assertTrue(
                        player.getInventory().count(item) == 1,
                        "Shop redemptions deliver one copy of each requested item");
            context.assertTrue(
                    player.getInventory().count(WetlandContent.RIVER_STEWARD_PLAQUE.asItem()) == 1,
                    "Project expansion retains a single completion plaque");
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Uplift reward fixture complete"));
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "uplift_overlap")
    public void movingAnchorAndRepairingSelfDamageCannotDuplicateSpatialCredit(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
        var table = (RiverSurveyTableBlockEntity) world.getBlockEntity(pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
            var good = healthy(seed, world.getTime());
            var original = savedPlan(seed);
            // This fixture isolates the existing whole-reach uplift/plaque ledger.
            // Spatial receipts for local tasks, including genuinely new subpatches, have their own regression suite.
            var balance = new NbtList();
            balance.add(original.getCompound("Plan").getList("Goals", 10).getCompound(6));
            original.getCompound("Plan").put("Goals", balance);
            table.read(original, world.getRegistryManager());
            table.accept(poor(good), 50);
            RestorationManager.rewardPreview(player, table);
            table.accept(good, 50);
            context.assertTrue(RestorationManager.claimReward(player, table), "The initial real improvement must pay");
            int paid = RestorationManager.marks(player);
            BlockPos moved = new BlockPos(((seed.getX() >> 4) + 1) << 4, seed.getY(), seed.getZ());
            context.assertTrue(
                    (moved.getX() >> 4) != (seed.getX() >> 4), "The moved anchor must enter a different chunk");
            var movedPlan = savedPlan(moved);
            var movedBalance = new NbtList();
            movedBalance.add(movedPlan.getCompound("Plan").getList("Goals", 10).getCompound(6));
            movedPlan.getCompound("Plan").put("Goals", movedBalance);
            table.read(movedPlan, world.getRegistryManager());
            var overlapping = new RiverSection(moved, good.water(), good.banks(), false, false, world.getTime());
            table.accept(overlapping, 50);
            context.assertFalse(
                    RestorationManager.claimReward(player, table),
                    "A different table anchor over the same habitat cannot reset spatial rewards");
            table.accept(poor(overlapping), 50);
            context.assertFalse(
                    RestorationManager.claimReward(player, table), "Degrading measured habitat must not pay");
            table.accept(overlapping, 50);
            context.assertFalse(
                    RestorationManager.claimReward(player, table),
                    "Repairing the same degradation cannot earn a second payment");
            context.assertTrue(
                    RestorationManager.marks(player) == paid,
                    "The wallet must retain precisely its first verified payment");
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Spatial credit fixture complete"));
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "uplift_baseline")
    public void excellentAndPreviouslyDamagedGeneratedRiversCannotCreateFreeCredit(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        var table = new RiverSurveyTableBlockEntity(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState());
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            table.read(savedPlan(seed), world.getRegistryManager());
            table.accept(healthy(seed, world.getTime()), 50);
            var first = RestorationManager.rewardPreview(player, table);
            context.assertTrue(
                    first.availableMarks() == 0 && first.uplift() == 0,
                    "An already healthy first observation is a baseline, not earned restoration");
            var other = context.createMockCreativeServerPlayerInWorld();
            try {
                var poor = poor(healthy(seed, world.getTime()));
                java.util.Map<Long, Integer> counts = new java.util.HashMap<>();
                for (var c : poor.water())
                    counts.merge(
                            net.minecraft.util.math.ChunkPos.toLong(
                                    c.pos().getX() >> 4, c.pos().getZ() >> 4),
                            1,
                            Integer::sum);
                var damaged = poor.water().stream()
                        .map(c -> new RiverSection.WaterCell(
                                c.pos(),
                                c.pathDistance(),
                                c.depth(),
                                c.open(),
                                c.plantMask(),
                                c.woodyCover(),
                                c.barrierEdges(),
                                c.riffleBed(),
                                world.getTime(),
                                c.form(),
                                c.intrinsicPlantMask(),
                                90,
                                counts.get(net.minecraft.util.math.ChunkPos.toLong(
                                        c.pos().getX() >> 4, c.pos().getZ() >> 4))))
                        .toList();
                table.accept(new RiverSection(seed, damaged, List.of(), false, false, world.getTime()), 50);
                var protectedBaseline = RestorationManager.rewardPreview(other, table);
                context.assertTrue(
                        protectedBaseline.baselineQuality() >= 90 && protectedBaseline.availableMarks() == 0,
                        "Generated original quality remains the floor after damage before a first survey");
            } finally {
                other.networkHandler.disconnect(Text.literal("Generated baseline fixture complete"));
            }
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Baseline fixture complete"));
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "uplift_completion")
    public void completingAfterIncrementalPaymentStillAwardsThePlaqueExactlyOnce(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
        var table = (RiverSurveyTableBlockEntity) world.getBlockEntity(pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
            var saved = savedPlan(seed);
            var goal = new NbtCompound();
            goal.putString("Key", "last_flowering_bank");
            goal.putString("Kind", SurveyChallenges.Kind.FLOWER_BANK.name());
            goal.putLong("Anchor", seed.asLong());
            goal.putInt("Radius", 5);
            goal.putInt("Required", 1);
            saved.getCompound("Plan").getList("Goals", 10).add(goal);
            table.read(saved, world.getRegistryManager());
            var habitat = healthy(seed, world.getTime());
            table.accept(poor(habitat), 50);
            RestorationManager.rewardPreview(player, table);
            table.accept(habitat, 50);
            context.assertFalse(
                    table.assessment().complete(), "One local flower-bank objective should still be outstanding");
            context.assertTrue(
                    RestorationManager.claimReward(player, table),
                    "Real quality uplift is claimable before every task completes");
            int marks = RestorationManager.marks(player);
            context.assertTrue(
                    player.getInventory().count(WetlandContent.RIVER_STEWARD_PLAQUE.asItem()) == 0,
                    "Incomplete plans cannot award their plaque");
            var banks = habitat.banks().stream()
                    .map(b -> new RiverSection.BankCell(
                            b.pos(), b.plantMask() | RiverSection.FLOWERS, b.woodyCover(), b.barrier(), b.plantable()))
                    .toList();
            table.accept(new RiverSection(seed, habitat.water(), banks, false, false, world.getTime()), 50);
            context.assertTrue(table.assessment().complete(), "The last local planting objective is now fulfilled");
            context.assertTrue(
                    RestorationManager.rewardPreview(player, table).availableMarks() == 0,
                    "Already represented plant groups must not invent another whole quality payment");
            context.assertTrue(
                    RestorationManager.claimReward(player, table),
                    "A completed plan must award its plaque even after incremental Marks were collected");
            context.assertTrue(
                    RestorationManager.marks(player) == marks + 5,
                    "The newly completed flower task pays its five Marks even when quality uplift is already exhausted");
            context.assertTrue(
                    player.getInventory().count(WetlandContent.RIVER_STEWARD_PLAQUE.asItem()) == 1,
                    "Completion grants exactly one plaque");
            String site = world.getRegistryKey().getValue() + ":" + new net.minecraft.util.math.ChunkPos(seed).toLong();
            context.assertTrue(
                    dev.riversandroots.restoration.RiverkeeperRewardService.completionClaimed(player, table, site),
                    "The survey UI must be told when its completion reward is already claimed");
            context.assertFalse(RestorationManager.claimReward(player, table), "The plaque-only claim cannot replay");
            var award = world.getServer()
                    .getAdvancementLoader()
                    .get(dev.riversandroots.RiversAndRoots.id("restoration/living_river"));
            context.assertTrue(
                    award != null
                            && player.getAdvancementTracker().getProgress(award).isDone(),
                    "The final completion also awards its advancement");
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Incremental completion fixture complete"));
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void aLongScanDoesNotExpireItsOwnFreshFieldworkButCannotRenewOldEvidence(TestContext context) {
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        var world = context.getWorld();
        var table = new RiverSurveyTableBlockEntity(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState());
        table.read(savedPlan(seed), world.getRegistryManager());
        var original = healthy(seed, 20000);
        var fresh = original.water().stream()
                .map(c -> new RiverSection.WaterCell(
                        c.pos(),
                        c.pathDistance(),
                        c.depth(),
                        c.open(),
                        c.plantMask(),
                        c.woodyCover(),
                        c.barrierEdges(),
                        c.riffleBed(),
                        5000))
                .toList();
        table.beginScan(10000);
        table.accept(new RiverSection(seed, fresh, original.banks(), false, false, 20000), 50);
        context.assertTrue(
                table.acceptedScanDuration() == 10000 && RestorationManager.sufficientlyRecent(table, 20000),
                "Observations recent at scan start remain eligible after a long bounded scan");
        context.assertTrue(
                !RestorationManager.sufficientlyRecent(table, 20201),
                "A completed scan still expires after the normal claim window");
        var old = original.water().stream()
                .map(c -> new RiverSection.WaterCell(
                        c.pos(),
                        c.pathDistance(),
                        c.depth(),
                        c.open(),
                        c.plantMask(),
                        c.woodyCover(),
                        c.barrierEdges(),
                        c.riffleBed(),
                        3000))
                .toList();
        table.beginScan(10000);
        table.accept(new RiverSection(seed, old, original.banks(), false, false, 20000), 50);
        context.assertTrue(
                !RestorationManager.sufficientlyRecent(table, 20000),
                "Rescanning cannot refresh the timestamp of retained old evidence");
        context.assertTrue(
                !RestorationManager.sufficientlyRecent(table, 19999),
                "Future-dated assessments cannot authorize rewards");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void aSavedPlanKeepsItsTasksAndOffersExplorationWhenCoverageIsLost(TestContext context) {
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1)), seed = pos.east(3);
        var world = context.getWorld();
        var table = new RiverSurveyTableBlockEntity(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState());
        table.read(savedPlan(seed), world.getRegistryManager());
        var full = healthy(seed, world.getTime());
        table.accept(
                new RiverSection(
                        seed,
                        full.water(),
                        full.banks(),
                        false,
                        true,
                        world.getTime(),
                        false,
                        0,
                        0,
                        2,
                        List.of(seed.east(21))),
                50);
        var tasks = RestorationManager.taskViews(table);
        var explore = tasks.stream()
                .filter(t -> t.key().equals(RestorationManager.EXPLORATION_KEY))
                .findFirst();
        context.assertTrue(
                explore.isPresent()
                        && !explore.get().complete()
                        && explore.get().targets().contains(seed.east(21)),
                "A saved plan must expose the real unknown frontier for selection and tracking");
        context.assertTrue(
                tasks.size() == table.plan().goals().size() + 1,
                "Exploration must not replace the original restoration goals");
        table.accept(full, 50);
        context.assertTrue(
                RestorationManager.taskViews(table).stream()
                        .noneMatch(t -> t.key().equals(RestorationManager.EXPLORATION_KEY)),
                "Known eligible coverage removes the extra exploration prompt");
        context.complete();
    }
}
