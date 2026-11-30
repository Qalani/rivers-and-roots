package dev.riversandroots.beaver.engineering;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.GameRules;

/** Bounded temporary residency, real-event pauses and safe restart of an unfinished saved survey. */
public final class BeaverPlanningSafetyGameTests implements FabricGameTest {
    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_survey_lease_lifecycle",
            skyAccess = true,
            tickLimit = 1600)
    public void realWorldTicksBoundSurveyResidencyAndReleaseItWhenDisabledOrPlayersLeave(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        boolean originalRule = world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
        context.assertTrue(originalRule, "Engineering begins enabled for the lease lifecycle");
        List<ServerPlayerEntity> players = new ArrayList<>();
        List<BeaverEngineeringState.Colony> colonies = new ArrayList<>();
        for (int n = 0; n < 3; n++) {
            BlockPos anchor = new BlockPos(2_000_008 + n * 256, 64, 2_000_015);
            ChunkPos chunk = new ChunkPos(anchor);
            world.setChunkForced(chunk.x, chunk.z, true);
            world.setBlockState(anchor.down(), Blocks.DIRT.getDefaultState(), Block.NOTIFY_LISTENERS);
            world.setBlockState(anchor, Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
            var player = context.createMockCreativeServerPlayerInWorld();
            player.setNoGravity(true);
            player.refreshPositionAndAngles(anchor.getX() + 6.5, anchor.getY() + 1, anchor.getZ() + .5, 0, 0);
            players.add(player);
            var colony =
                    new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, player.getUuid(), world.getTime());
            colony.upstream = Direction.NORTH;
            colony.directionChosen = true;
            data.colonies.put(colony.id, colony);
            colonies.add(colony);
        }
        int[] stage = {0};
        long[] changedAt = {world.getTime()};
        context.addInstantFinalTask(() -> {
            long now = world.getTime();
            context.assertTrue(
                    BeaverPlanningChunks.activeSurveyCount(world) <= 2, "At most two surveys pin terrain in one world");
            context.assertTrue(
                    BeaverPlanningChunks.newRequestsThisTick(world) <= 2,
                    "Real event processing adds at most two survey chunk requests per world tick");
            if (stage[0] == 0) {
                context.assertTrue(
                        BeaverPlanningChunks.activeSurveyCount(world) == 2
                                && BeaverPlanningChunks.activeTicketCount(world) > 0,
                        "Three nearby players with incomplete surveys obtain only two bounded active leases");
                context.assertTrue(
                        colonies.stream().allMatch(c -> c.phase == BeaverEngineeringState.Phase.PLANNING),
                        "All three queued colonies retain their survey identity");
                world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(false, world.getServer());
                changedAt[0] = now;
                stage[0] = 1;
            }
            if (stage[0] == 1) {
                context.assertTrue(now - changedAt[0] >= 2, "Let real world events observe the disabled rule");
                context.assertTrue(
                        BeaverPlanningChunks.activeSurveyCount(world) == 0
                                && BeaverPlanningChunks.activeTicketCount(world) == 0
                                && BeaverPlanningChunks.newRequestsThisTick(world) == 0,
                        "Disabling mobGriefing releases every survey lease and stops new terrain requests");
                context.assertTrue(
                        colonies.stream()
                                .allMatch(
                                        c -> c.phase == BeaverEngineeringState.Phase.PLANNING && !c.engineeringStarted),
                        "A rule pause preserves unbuilt surveys rather than abandoning or constructing them");
                context.assertTrue(now - changedAt[0] >= 120, "Allow released outer terrain to unload before resuming");
                context.assertTrue(
                        colonies.stream().allMatch(c -> {
                            var p = new ChunkPos(c.anchor.west(48));
                            return world.getChunkManager().getWorldChunk(p.x, p.z) == null;
                        }),
                        "Rule-off cleanup releases real outer chunks, not merely bookkeeping entries");
                world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(true, world.getServer());
                stage[0] = 2;
                changedAt[0] = now;
            }
            if (stage[0] == 2) {
                context.assertTrue(
                        now > changedAt[0]
                                && BeaverPlanningChunks.activeSurveyCount(world) == 2
                                && BeaverPlanningChunks.activeTicketCount(world) > 0,
                        "The same pending surveys automatically resume bounded loading when engineering is enabled again");
                BlockPos away = world.getSpawnPos().up(2);
                for (var player : players)
                    player.refreshPositionAndAngles(away.getX() + .5, away.getY(), away.getZ() + .5, 0, 0);
                changedAt[0] = now;
                stage[0] = 3;
            }
            if (stage[0] == 3) {
                context.assertTrue(now - changedAt[0] >= 2, "Let real world events observe the players leaving");
                context.assertTrue(
                        BeaverPlanningChunks.activeSurveyCount(world) == 0
                                && BeaverPlanningChunks.activeTicketCount(world) == 0
                                && BeaverPlanningChunks.newRequestsThisTick(world) == 0,
                        "Leaving the 96-block working range releases all survey-owned chunk tickets");
                context.assertTrue(
                        now - changedAt[0] >= 120, "Allow proximity-released chunks to unload before returning");
                for (int n = 0; n < players.size(); n++) {
                    BlockPos anchor = colonies.get(n).anchor;
                    players.get(n)
                            .refreshPositionAndAngles(anchor.getX() + 6.5, anchor.getY() + 1, anchor.getZ() + .5, 0, 0);
                }
                changedAt[0] = now;
                stage[0] = 4;
            }
            if (stage[0] == 4) {
                context.assertTrue(
                        now > changedAt[0]
                                && BeaverPlanningChunks.activeSurveyCount(world) == 2
                                && BeaverPlanningChunks.activeTicketCount(world) > 0,
                        "Returning players resume the original queued surveys without a new colony or retry");
                context.assertTrue(
                        colonies.stream()
                                .allMatch(c -> data.colonies.get(c.id) == c
                                        && c.phase == BeaverEngineeringState.Phase.PLANNING),
                        "Pause/resume retains all three original colony objects");
                for (var colony : colonies) data.colonies.remove(colony.id);
                changedAt[0] = now;
                stage[0] = 5;
            }
            context.assertTrue(
                    now - changedAt[0] >= 2, "Let final real event cleanup run after the fixture colonies are removed");
            context.assertTrue(
                    BeaverPlanningChunks.activeSurveyCount(world) == 0
                            && BeaverPlanningChunks.activeTicketCount(world) == 0,
                    "Removed survey records leave no leases or tickets behind");
            for (var colony : colonies) {
                var chunk = new ChunkPos(colony.anchor);
                world.setChunkForced(chunk.x, chunk.z, false);
            }
            for (var player : players) player.networkHandler.disconnect(Text.literal("Survey lease fixture complete"));
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(originalRule, world.getServer());
        });
    }

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "beaver_pending_survey_reload",
            skyAccess = true,
            tickLimit = 100)
    public void savedUntouchedSurveyMarkersRestartSafelyWhileBuiltHistoryRemainsIntact(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos anchor = context.getAbsolutePos(new BlockPos(48, 2, 48));
        BeaverPlanningLifecycleGameTests.prepareRiver(world, anchor);
        var pending = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, null, world.getTime());
        pending.upstream = Direction.NORTH;
        pending.directionChosen = true;
        BlockPos oldDam = anchor.east(19).north(7),
                oldBoundary = anchor.east(21).north(8),
                oldLodge = anchor.east(25).north(11).up(3);
        pending.dam.add(oldDam.asLong());
        pending.boundary.add(oldBoundary.asLong());
        pending.lodge = oldLodge;
        data.colonies.put(pending.id, pending);
        NbtCompound nbt = data.writeNbt(new NbtCompound(), world.getRegistryManager());
        var restored = BeaverEngineeringState.readNbt(nbt, world.getRegistryManager())
                .colonies
                .get(pending.id);
        data.colonies.put(restored.id, restored);
        Map<BlockPos, BlockState> original = Map.of(
                oldDam,
                world.getBlockState(oldDam),
                oldBoundary,
                world.getBlockState(oldBoundary),
                oldLodge,
                world.getBlockState(oldLodge));
        var planner = new BeaverPondPlanner(world, restored);
        context.assertTrue(
                restored.phase == BeaverEngineeringState.Phase.PLANNING
                        && !restored.engineeringStarted
                        && restored.dam.isEmpty()
                        && restored.boundary.isEmpty()
                        && restored.lodge.equals(anchor),
                "Only uncommitted markers of an untouched saved survey are reset before resampling");
        context.assertTrue(
                original.entrySet().stream()
                        .allMatch(e -> world.getBlockState(e.getKey()).equals(e.getValue())),
                "Restarting pending metadata changes no actual terrain or structures");
        for (int n = 0; n < 1500 && !planner.done(); n++) planner.step(64);
        context.assertTrue(
                planner.done() && !planner.failed() && restored.phase == BeaverEngineeringState.Phase.BUILDING,
                "A stale saved marker cannot poison a freshly completed plan: " + planner.reason());
        Map<Long, BlockState> issued = restored.work.stream()
                .collect(Collectors.toMap(w -> w.pos().asLong(), BeaverEngineering.WorkTarget::state));
        context.assertTrue(
                !restored.dam.contains(oldDam.asLong())
                        && restored.dam.stream()
                                .allMatch(p -> issued.containsKey(p) && BeaverDamLayout.structural(issued.get(p))),
                "The committed dam registry contains only actual work from the new completed plan");

        var history = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, null, world.getTime());
        history.engineeringStarted = true;
        history.dam.add(oldDam.asLong());
        history.boundary.add(oldBoundary.asLong());
        history.lodge = oldLodge;
        world.setBlockState(oldDam, BeaverStructures.DAM.getDefaultState(), Block.NOTIFY_LISTENERS);
        world.setBlockState(oldLodge, BeaverStructures.LODGE.getDefaultState(), Block.NOTIFY_LISTENERS);
        data.colonies.put(history.id, history);
        var savedHistory = BeaverEngineeringState.readNbt(
                        data.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager())
                .colonies
                .get(history.id);
        new BeaverPondPlanner(world, savedHistory);
        context.assertTrue(
                savedHistory.engineeringStarted
                        && savedHistory.dam.contains(oldDam.asLong())
                        && savedHistory.boundary.contains(oldBoundary.asLong())
                        && savedHistory.lodge.equals(oldLodge),
                "A constructor never discards history-bearing structure ownership");
        context.assertTrue(
                world.getBlockState(oldDam).isOf(BeaverStructures.DAM)
                        && world.getBlockState(oldLodge).isOf(BeaverStructures.LODGE),
                "Actual built structures survive pending-state inspection");
        data.colonies.remove(restored.id);
        data.colonies.remove(history.id);
        context.complete();
    }
}
