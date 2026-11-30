package dev.riversandroots.test;

import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.network.RestorationActionPayload;
import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.network.RestorationTrackingPayload;
import dev.riversandroots.restoration.RestorationManager;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import dev.riversandroots.restoration.survey.SurveyChallenges;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

/** Exercises normal Fabric channel negotiation and the production server action lifecycle. */
public final class RestorationTrackingGameTests implements FabricGameTest {
    private record Field(RiverSurveyTableBlockEntity table, BlockPos seed, List<BlockPos> wet) {}

    private static Field field(TestContext context, int depth) {
        var world = context.getWorld();
        BlockPos seed = context.getAbsolutePos(new BlockPos(7, 6, 7)),
                pos = seed.west(4).up();
        for (int x = -6; x <= 6; x++)
            for (int z = -6; z <= 6; z++) {
                for (int y = -3; y <= 0; y++)
                    world.setBlockState(seed.add(x, y, z), Blocks.DIRT.getDefaultState(), Block.NOTIFY_ALL);
                for (int y = 1; y <= 8; y++)
                    world.setBlockState(seed.add(x, y, z), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            }
        List<BlockPos> wet = new ArrayList<>();
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++) {
                BlockPos water = seed.add(x, 0, z);
                wet.add(water);
                for (int d = 0; d < depth; d++)
                    world.setBlockState(water.down(d), Blocks.WATER.getDefaultState(), Block.NOTIFY_ALL);
            }
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
        return new Field((RiverSurveyTableBlockEntity) world.getBlockEntity(pos), seed, wet);
    }

    private static void plan(TestContext context, Field field, List<SurveyChallenges.Goal> entries, boolean longScan) {
        var world = context.getWorld();
        NbtCompound saved = new NbtCompound(), plan = new NbtCompound();
        NbtList goals = new NbtList();
        saved.putInt("SurveySchema", 2);
        saved.putInt("SelectedRange", longScan ? 300 : 50);
        plan.putLong("Seed", field.seed.asLong());
        plan.putInt("Range", longScan ? 300 : 50);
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
        field.table.read(saved, world.getRegistryManager());
        var scanner = ConnectedRiverScanner.fromExactSurface(world, field.seed, 8);
        for (int n = 0; n < 500 && !scanner.isDone(); n++) scanner.step(256);
        context.assertTrue(scanner.isDone(), "Fixture water must be surveyed using the real habitat reader");
        RiverSection section = scanner.result();
        if (longScan) {
            var water = new ArrayList<>(section.water());
            // Cached distant observations reproduce a real large-basin indexing
            // backlog without requiring a 6,000-block artificial lake fixture.
            for (int x = 40; x < 140; x++)
                for (int z = 0; z < 60; z++)
                    water.add(new RiverSection.WaterCell(
                            field.seed.add(x, 0, z), x + z, 3, true, 0, false, 0, false, world.getTime()));
            section = new RiverSection(section.seed(), water, section.banks(), false, false, world.getTime());
        }
        field.table.accept(section, longScan ? 300 : 50);
        if (!longScan) field.table.beginScan(world.getTime());
    }

    private static RestorationPayload.TaskView task(Field field, String key) {
        return RestorationManager.taskViews(field.table).stream()
                .filter(t -> t.key().equals(key))
                .findFirst()
                .orElseThrow();
    }

    private static void negotiate(ServerPlayerEntity player) {
        ServerNetworkingImpl.getAddon(player.networkHandler)
                .handle(new RegistrationPayload(
                        RegistrationPayload.REGISTER,
                        List.of(RestorationPayload.ID.id(), RestorationTrackingPayload.ID.id())));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "survey_tracking", tickLimit = 100)
    public void closingTheCameraKeepsTrackingAndRemoteUntrackNeedsItsOwnSession(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1));
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
        var table = (RiverSurveyTableBlockEntity) world.getBlockEntity(pos);
        BlockPos seed = pos.east(3);
        NbtCompound saved = new NbtCompound(), plan = new NbtCompound(), goal = new NbtCompound();
        NbtList goals = new NbtList();
        saved.putInt("SurveySchema", 2);
        saved.putInt("SelectedRange", 50);
        plan.putLong("Seed", seed.asLong());
        plan.putInt("Range", 50);
        goal.putString("Key", "field_channel");
        goal.putString("Kind", "CHANNEL");
        goal.putLong("Anchor", seed.asLong());
        goal.putInt("Radius", 3);
        goal.putInt("Required", 2);
        goals.add(goal);
        plan.put("Goals", goals);
        saved.put("Plan", plan);
        table.read(saved, world.getRegistryManager());
        table.accept(
                new RiverSection(
                        seed,
                        List.of(
                                new RiverSection.WaterCell(seed, 0, 1, false, 0, false, 2, false),
                                new RiverSection.WaterCell(seed.east(), 1, 1, false, 0, false, 2, false),
                                new RiverSection.WaterCell(seed.east(2), 2, 1, false, 0, false, 2, false),
                                new RiverSection.WaterCell(seed.east(3), 3, 1, false, 0, false, 2, false)),
                        List.of(),
                        false,
                        false,
                        world.getTime()),
                50);
        var player = context.createMockCreativeServerPlayerInWorld();
        negotiate(player);
        player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
        UUID session = RestorationManager.open(player, pos);
        context.assertTrue(session != null, "The mock client advertises the real survey channels");
        RestorationManager.handleAction(
                player,
                new RestorationActionPayload(
                        UUID.randomUUID(), pos, RestorationActionPayload.TRACK, 0, "field_channel"));
        context.assertTrue(
                RestorationManager.trackedTaskKey(player) == null, "A forged view session cannot select a field task");
        RestorationManager.handleAction(
                player, new RestorationActionPayload(session, pos, RestorationActionPayload.TRACK, 0, "field_channel"));
        RestorationManager.handleAction(
                player, new RestorationActionPayload(session, pos, RestorationActionPayload.CLOSE));
        player.refreshPositionAndAngles(pos.getX() + 30, pos.getY() + 1, pos.getZ() + .5, 0, 0);
        context.waitAndRun(3, () -> {
            try {
                context.assertTrue(
                        "field_channel".equals(RestorationManager.trackedTaskKey(player)),
                        "Closing the camera and walking away keeps the original work task even when excavation temporarily removes its water");
                RestorationManager.handleAction(
                        player, new RestorationActionPayload(UUID.randomUUID(), pos, RestorationActionPayload.UNTRACK));
                context.assertTrue(
                        RestorationManager.trackedTaskKey(player) != null,
                        "An unrelated token cannot clear the tracked task");
                RestorationManager.handleAction(
                        player, new RestorationActionPayload(session, pos, RestorationActionPayload.UNTRACK));
                context.assertTrue(
                        RestorationManager.trackedTaskKey(player) == null,
                        "The fieldwork session can clear itself remotely without an open camera");
                context.complete();
            } finally {
                player.networkHandler.disconnect(Text.literal("Tracking fixture complete"));
            }
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "survey_resize")
    public void sizeChangesClearOldTrackingAndRejectUnlistedSizes(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(1, 2, 1));
        world.setBlockState(pos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
        var table = (RiverSurveyTableBlockEntity) world.getBlockEntity(pos);
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            negotiate(player);
            player.refreshPositionAndAngles(pos.getX() + .5, pos.getY() + 1, pos.getZ() + .5, 0, 0);
            UUID session = RestorationManager.open(player, pos);
            RestorationManager.handleAction(
                    player, new RestorationActionPayload(session, pos, RestorationActionPayload.SET_RANGE, 999, ""));
            context.assertTrue(
                    table.selectedRange() == 50, "Client ranges outside the four offered tiers are rejected");
            session = RestorationManager.open(player, pos);
            RestorationManager.handleAction(
                    player,
                    new RestorationActionPayload(
                            session, pos, RestorationActionPayload.TRACK, 0, RestorationManager.EXPLORATION_KEY));
            RestorationManager.handleAction(
                    player, new RestorationActionPayload(session, pos, RestorationActionPayload.SET_RANGE, 300, ""));
            context.assertTrue(
                    table.selectedRange() == 300 && table.plan() == null,
                    "The huge project starts a new condition-based plan at the existing table");
            context.assertTrue(
                    RestorationManager.trackedTaskKey(player) == null,
                    "Changing a project's footprint clears obsolete work markers");
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Resize fixture complete"));
        }
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "survey_live_riffle", tickLimit = 100)
    public void rifflePlacementAndRemovalReachTableAndHudBeforeTheBasinRescanFinishes(TestContext context) {
        Field field = field(context, 3);
        var world = context.getWorld();
        plan(
                context,
                field,
                List.of(new SurveyChallenges.Goal("live_riffle", SurveyChallenges.Kind.RIFFLE, field.seed, 2, 8)),
                true);
        RiverSection accepted = field.table.section();
        var player = context.createMockCreativeServerPlayerInWorld();
        negotiate(player);
        player.refreshPositionAndAngles(
                field.table.getPos().getX() + .5,
                field.table.getPos().getY() + 1,
                field.table.getPos().getZ() + .5,
                0,
                0);
        UUID session = RestorationManager.open(player, field.table.getPos());
        RestorationManager.handleAction(
                player,
                new RestorationActionPayload(
                        session, field.table.getPos(), RestorationActionPayload.TRACK, 0, "live_riffle"));
        RestorationManager.handleAction(
                player, new RestorationActionPayload(session, field.table.getPos(), RestorationActionPayload.CLOSE));
        world.setBlockState(
                field.wet.get(12).down(3), RestorationContent.RIFFLE_GRAVEL.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(field.seed.east(3).up(), Blocks.GRAVEL.getDefaultState(), Block.NOTIFY_ALL);
        context.waitAndRun(8, () -> {
            context.assertTrue(
                    task(field, "live_riffle").current() == 0,
                    "Gravel on a deep bed or a dry bank must not falsely satisfy a one-block riffle");
            for (int n = 0; n < 8; n++) {
                // Vanilla gravel obeys gravity: build up from the real bottom,
                // exactly as a player must, instead of suspending it in water.
                world.setBlockState(field.wet.get(n).down(2), Blocks.GRAVEL.getDefaultState(), Block.NOTIFY_ALL);
                world.setBlockState(
                        field.wet.get(n).down(),
                        n % 2 == 0
                                ? RestorationContent.RIFFLE_GRAVEL.getDefaultState()
                                : Blocks.GRAVEL.getDefaultState(),
                        Block.NOTIFY_ALL);
            }
        });
        context.waitAndRun(22, () -> {
            var hud = RestorationManager.trackingView(player);
            context.assertTrue(
                    field.table.scanning() && field.table.section() == accepted,
                    "The large original survey must still be indexing while field progress responds");
            context.assertTrue(
                    task(field, "live_riffle").current() == 8
                            && task(field, "live_riffle").complete(),
                    "All eight real one-block-deep gravel columns update the table immediately; actual="
                            + task(field, "live_riffle").current());
            context.assertTrue(
                    hud != null
                            && hud.status() == RestorationTrackingPayload.ACTIVE
                            && hud.task().complete()
                            && hud.task().current() == 8,
                    "The exact HUD snapshot shares completed live progress instead of the old 0/8 scan snapshot");
            context.assertTrue(
                    hud.message().contains("complete"),
                    "The top-right status reports completion even while the whole basin scan runs");
            context.assertTrue(
                    RestorationManager.marks(player) == 5
                            && hud.task().rewardState() == RestorationPayload.TASK_REWARD_EARNED
                            && hud.task().rewardText().equals("+5 Marks awarded"),
                    "A verified tracked 8/8 task pays immediately and the HUD shows its permanent receipt, even with no full quality claim");
            context.assertTrue(
                    field.table.assessment().tasks().getFirst().current() == 0
                            && !RestorationManager.claimReward(player, field.table),
                    "Local task payment does not authorize a whole-reach quality-uplift or plaque claim");
            world.setBlockState(field.wet.getFirst().down(), Blocks.WATER.getDefaultState(), Block.NOTIFY_ALL);
        });
        context.waitAndRun(36, () -> {
            var hud = RestorationManager.trackingView(player);
            context.assertTrue(
                    task(field, "live_riffle").current() == 7
                            && !task(field, "live_riffle").complete(),
                    "Breaking a restored bed reverses the live condition count");
            context.assertTrue(
                    hud != null && hud.task().current() == 7 && !hud.task().complete(),
                    "HUD completion reverses with the real terrain");
            context.assertTrue(
                    RestorationManager.marks(player) == 5
                            && hud.task().rewardState() == RestorationPayload.TASK_REWARD_EARNED,
                    "Habitat regression changes the count, but never resets its paid receipt");
            world.setBlockState(
                    field.wet.getFirst().down(), RestorationContent.RIFFLE_GRAVEL.getDefaultState(), Block.NOTIFY_ALL);
        });
        context.waitAndRun(52, () -> {
            try {
                var hud = RestorationManager.trackingView(player);
                context.assertTrue(
                        hud != null && hud.task().complete() && RestorationManager.marks(player) == 5,
                        "Replacing the same gravel restores habitat without minting a second reward");
                context.complete();
            } finally {
                player.networkHandler.disconnect(Text.literal("Live riffle fixture complete"));
            }
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "survey_live_habitat", tickLimit = 100)
    public void liveFieldChangesReevaluatePlantGroupsDepthShelterAndConnectedPools(TestContext context) {
        Field field = field(context, 1);
        var world = context.getWorld();
        var goals = new ArrayList<SurveyChallenges.Goal>();
        for (var kind : SurveyChallenges.Kind.values())
            goals.add(new SurveyChallenges.Goal(
                    kind.name(),
                    kind,
                    kind == SurveyChallenges.Kind.SIDE_POOL ? field.seed.east(4) : field.seed,
                    kind == SurveyChallenges.Kind.SIDE_POOL ? 1 : 6,
                    kind == SurveyChallenges.Kind.BIODIVERSITY
                            ? 4
                            : kind == SurveyChallenges.Kind.SIDE_POOL
                                    ? 6
                                    : kind == SurveyChallenges.Kind.CHANNEL
                                            ? 40
                                            : kind == SurveyChallenges.Kind.BALANCE ? 100 : 1));
        plan(context, field, goals, false);
        RiverSection accepted = field.table.section();
        int originalQuality = field.table.assessment().quality();
        var player = context.createMockCreativeServerPlayerInWorld();
        negotiate(player);
        player.refreshPositionAndAngles(
                field.table.getPos().getX() + .5,
                field.table.getPos().getY() + 1,
                field.table.getPos().getZ() + .5,
                0,
                0);
        UUID session = RestorationManager.open(player, field.table.getPos());
        RestorationManager.handleAction(
                player,
                new RestorationActionPayload(
                        session,
                        field.table.getPos(),
                        RestorationActionPayload.TRACK,
                        0,
                        SurveyChallenges.Kind.FLOWER_BANK.name()));
        world.setBlockState(field.seed.west(3).up(), Blocks.DANDELION.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(field.seed.west(3).south().up(), Blocks.SUGAR_CANE.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(field.seed.west(3).north(2).up(), Blocks.OAK_LOG.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(field.seed.south().up(), Blocks.LILY_PAD.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(
                field.seed.up(4),
                Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                Block.NOTIFY_ALL);
        world.setBlockState(field.seed.down(), Blocks.WATER.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(
                field.seed.north().down(), RestorationContent.RIFFLE_GRAVEL.getDefaultState(), Block.NOTIFY_ALL);
        for (int x = 3; x <= 4; x++)
            for (int z = -1; z <= 1; z++)
                world.setBlockState(field.seed.add(x, 0, z), Blocks.WATER.getDefaultState(), Block.NOTIFY_ALL);
        context.waitAndRun(24, () -> {
            for (var kind : List.of(
                    SurveyChallenges.Kind.FLOWER_BANK,
                    SurveyChallenges.Kind.BIODIVERSITY,
                    SurveyChallenges.Kind.BRUSHWOOD,
                    SurveyChallenges.Kind.AQUATIC_PLANTS,
                    SurveyChallenges.Kind.CANOPY,
                    SurveyChallenges.Kind.PLANTED_MARGIN,
                    SurveyChallenges.Kind.DEEP_REFUGE,
                    SurveyChallenges.Kind.RIFFLE,
                    SurveyChallenges.Kind.SIDE_POOL))
                context.assertTrue(
                        task(field, kind.name()).complete(),
                        "Live field changes must satisfy " + kind + " from its actual terrain conditions");
            context.assertTrue(
                    task(field, "BALANCE").current() > originalQuality,
                    "The living-reach quality objective also reflects the rechecked local habitat");
            context.assertTrue(
                    field.table.section() == accepted, "Live checks do not silently replace accepted reward evidence");
            world.setBlockState(field.seed.north(2).up(), Blocks.STONE.getDefaultState(), Block.NOTIFY_ALL);
        });
        context.waitAndRun(40, () -> {
            try {
                context.assertTrue(
                        task(field, "CHANNEL").current() == 30,
                        "Blocking one of 31 surveyed water columns changes open-channel progress live");
                var hud = RestorationManager.trackingView(player);
                context.assertTrue(
                        hud != null && hud.task().complete(),
                        "Tracked flower completion remains synchronized alongside related habitat changes");
                context.complete();
            } finally {
                player.networkHandler.disconnect(Text.literal("Live habitat fixture complete"));
            }
        });
    }
}
