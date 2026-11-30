package dev.riversandroots.fishery;

import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.network.FisherySurveyPayload;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

public final class FisherySurveyGameTests implements FabricGameTest {
    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_live_survey",
            skyAccess = true,
            tickLimit = 240)
    public void surveyShowsActualScannerPatchesAndRemovesThemWhenRoofIsRemoved(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 2);
        var station = fixture.fishery();
        var world = test.getWorld();
        world.setBlockState(
                station.getPos().up(),
                FisheryContent.SCANNER.getDefaultState().with(FisheryUpgradeBlock.FACING, Direction.SOUTH),
                Block.NOTIFY_ALL);
        UUID session = UUID.randomUUID();
        test.runAtTick(100, () -> {
            var payload = FisherySurveyPayload.snapshot(session, fixture.table());
            test.assertTrue(
                    payload.session().equals(session)
                            && payload.revision() == fixture.table().revision(),
                    "The patch snapshot is scoped to the live table session and revision");
            test.assertTrue(
                    payload.stations() == 1
                            && payload.scanners() == 1
                            && !payload.patches().isEmpty(),
                    "A real attached scanner publishes the actual charted fishery patches: " + payload.notice() + " / "
                            + station.status());
            var actual = station.fishingPatches();
            for (var patch : payload.patches())
                test.assertTrue(
                        actual.stream()
                                .anyMatch(p -> p.pos().equals(patch.pos())
                                        && p.radius() == patch.radius()
                                        && p.score() == patch.score()
                                        && p.multiplierPermille() == patch.multiplierPermille()),
                        "Displayed position, footprint, abundance and catch bonus come from the same patches used by boats");
            var buffer = new RegistryByteBuf(Unpooled.buffer(), world.getRegistryManager());
            try {
                FisherySurveyPayload.CODEC.encode(buffer, payload);
                test.assertTrue(
                        payload.equals(FisherySurveyPayload.CODEC.decode(buffer)),
                        "All scanner details survive the real network codec");
            } finally {
                buffer.release();
            }
            BlockPos otherPos = test.getAbsolutePos(new BlockPos(42, 6, 14));
            world.setBlockState(otherPos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), Block.NOTIFY_ALL);
            var other = (RiverSurveyTableBlockEntity) world.getBlockEntity(otherPos);
            test.assertTrue(
                    FisherySurveyPayload.snapshot(UUID.randomUUID(), other)
                            .patches()
                            .isEmpty(),
                    "A different table cannot inherit this station's patch list");
            world.setBlockState(station.getPos().up(), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        });
        test.runAtTick(160, () -> {
            var after = FisherySurveyPayload.snapshot(session, fixture.table());
            test.assertTrue(
                    after.scanners() == 0 && after.patches().isEmpty(),
                    "Removing the scanner clears abundance markers without restarting the world");
            test.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_survey_scope_change",
            skyAccess = true,
            tickLimit = 260)
    public void changingSurveyScopeCannotRelabelOldPatchesAndFreshAssessmentRecovers(TestContext test) {
        var fixture = SustainableFisheryGameTests.river(test, 2);
        var station = fixture.fishery();
        var world = test.getWorld();
        world.setBlockState(
                station.getPos().up(),
                FisheryContent.SCANNER.getDefaultState().with(FisheryUpgradeBlock.FACING, Direction.SOUTH),
                Block.NOTIFY_ALL);
        UUID session = UUID.randomUUID();
        test.runAtTick(100, () -> {
            test.assertTrue(
                    !FisherySurveyPayload.snapshot(session, fixture.table())
                            .patches()
                            .isEmpty(),
                    "The original assessed scope has real scanner patches before it changes");
            var previousSection = fixture.table().section();
            fixture.table().selectRange(100);
            var changed = FisherySurveyPayload.snapshot(session, fixture.table());
            test.assertTrue(
                    changed.range() == 100
                            && changed.revision() == fixture.table().revision()
                            && changed.patches().isEmpty(),
                    "Changing range must hide prior patches on the same tick, before the station can re-service");
            // This short physical river only qualifies for Small. Returning to
            // that size with a fresh assessment of the same section exercises
            // assessment identity as well as the range gate.
            fixture.table().selectRange(50);
            fixture.table().accept(previousSection, 50);
            test.assertTrue(
                    FisherySurveyPayload.snapshot(session, fixture.table())
                            .patches()
                            .isEmpty(),
                    "An old assessment cannot be stamped with a new revision even when range and section match again");
        });
        test.runAtTick(220, () -> {
            var recovered = FisherySurveyPayload.snapshot(session, fixture.table());
            test.assertTrue(
                    recovered.range() == 50
                            && recovered.revision() == fixture.table().revision()
                            && !recovered.patches().isEmpty(),
                    "The normal bounded station service rebinds current assessed evidence and restores actual patches: "
                            + station.status());
            for (var patch : recovered.patches())
                test.assertTrue(
                        station.fishingPatches().stream().anyMatch(p -> p.pos().equals(patch.pos())),
                        "Recovered markers still describe the station's actual fishing patches");
            test.complete();
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "fishery_survey_codec", tickLimit = 40)
    public void fishPatchPacketsAreBoundedAndCannotPretendMoreScannersThanStations(TestContext test) {
        var buffer = new RegistryByteBuf(Unpooled.buffer(), test.getWorld().getRegistryManager());
        try {
            UUID session = UUID.randomUUID();
            buffer.writeUuid(session);
            buffer.writeLong(1);
            buffer.writeVarInt(50);
            buffer.writeVarInt(0);
            buffer.writeVarInt(1);
            buffer.writeString("");
            buffer.writeVarInt(0);
            boolean rejected = false;
            try {
                FisherySurveyPayload.CODEC.decode(buffer);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            test.assertTrue(rejected, "Malformed station/scanner counts are rejected before any allocation");
            buffer.clear();
            buffer.writeUuid(session);
            buffer.writeLong(1);
            buffer.writeVarInt(50);
            buffer.writeVarInt(1);
            buffer.writeVarInt(1);
            buffer.writeString("");
            buffer.writeVarInt(33);
            rejected = false;
            try {
                FisherySurveyPayload.CODEC.decode(buffer);
            } catch (IllegalArgumentException expected) {
                rejected = true;
            }
            test.assertTrue(rejected, "The wire rejects more than32 patches instead of allocating an unbounded list");
            var empty = new FisherySurveyPayload(session, 2, 50, 0, 0, "Add a scanner roof.", List.of());
            buffer.clear();
            FisherySurveyPayload.CODEC.encode(buffer, empty);
            test.assertTrue(
                    empty.equals(FisherySurveyPayload.CODEC.decode(buffer)),
                    "Empty and waiting survey states are valid packets");
        } finally {
            buffer.release();
        }
        test.complete();
    }
}
