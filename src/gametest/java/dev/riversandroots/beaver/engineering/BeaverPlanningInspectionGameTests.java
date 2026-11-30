package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.beaver.BeaverForageBlock;
import dev.riversandroots.beaver.BeaverForageBlockEntity;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Actual planning failure followed by status checks and a deliberate same-colony retry. */
public final class BeaverPlanningInspectionGameTests implements FabricGameTest {
    private static final Pattern STAGE = Pattern.compile("(?:^| · )([1-8])/8\\b");

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_planning_status_interaction",
            skyAccess = true,
            tickLimit = 5000)
    public void inspectingACompletedRejectedSurveyCannotRestartItAndExplicitRetryFinishes(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        BlockPos anchor = new BlockPos(1_800_008, 64, 1_800_015),
                cachePos = anchor.south(12).east(6).up();
        // This test isolates interaction from chunk residency, which has a separate real
        // unload/reload regression. All terrain preparation happens before the first tick.
        var chunks = BeaverPlanningChunks.footprint(anchor);
        Set<Long> alreadyForced = new HashSet<>();
        for (ChunkPos chunk : chunks) {
            if (world.getForcedChunks().contains(chunk.toLong())) alreadyForced.add(chunk.toLong());
            world.setChunkForced(chunk.x, chunk.z, true);
        }
        BeaverPlanningLifecycleGameTests.prepareRiver(world, anchor);
        BlockPos entrance = BeaverForageBlockEntity.findWater(world, cachePos, BeaverForageBlockEntity.WATER_RADIUS);
        context.assertTrue(entrance != null, "The inspection fixture has a real freshwater entrance");
        BeaverRiverConditionGameTests.restoreReach(context, entrance);
        ServerPlayerEntity player = context.createMockCreativeServerPlayerInWorld();
        player.refreshPositionAndAngles(cachePos.getX() + 2.5, cachePos.getY(), cachePos.getZ() + .5, 90, 30);
        player.setNoGravity(true);
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, player.getUuid(), world.getTime());
        colony.upstream = Direction.NORTH;
        colony.directionChosen = true;
        data.colonies.put(colony.id, colony);
        // One obstacle is now legitimately avoided by another dam layout. Put actual
        // player structures at every finite candidate, so this fixture still reaches a
        // genuine terminal protection failure. No test assigns ABANDONED.
        Set<BlockPos> protectedStructures = new HashSet<>();
        protectedStructures.add(anchor.up());
        for (var site : BeaverRiverSites.candidates(world, anchor, null))
            protectedStructures.add(site.pos().up());
        for (BlockPos p : protectedStructures) {
            world.setBlockState(p, Blocks.BARREL.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
            data.playerPlaced.add(p.asLong());
        }
        BeaverRiverCondition.invalidate(world, anchor);
        world.setBlockState(
                cachePos,
                BeaverContent.FORAGE_CACHE.getDefaultState().with(BeaverForageBlock.SPENT, true),
                Block.NOTIFY_ALL);
        var cache = (BeaverForageBlockEntity) world.getBlockEntity(cachePos);
        NbtCompound savedCache = cache.createNbt(world.getRegistryManager());
        savedCache.putUuid("Owner", player.getUuid());
        savedCache.putUuid("Colony", colony.id);
        cache.read(savedCache, world.getRegistryManager());
        BeaverEntity worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "The original worker exists");
        worker.refreshPositionAndAngles(anchor.getX() + 6.5, anchor.getY() + 1, anchor.getZ() + .5, 0, 0);
        worker.setColony(colony.id);
        worker.setAiDisabled(true);
        worker.setPersistent();
        context.assertTrue(world.spawnEntity(worker), "The original worker receives actual world ticks");
        UUID workerId = worker.getUuid(), colonyId = colony.id;
        long started = world.getTime();
        int[] stage = {0}, ordinaryChecks = {0}, lastPlanningStage = {0};
        long[] failedAt = {-1}, retriedAt = {-1}, builtAt = {-1};
        String[] failure = {""}, lastPlanningOption = {""};
        Set<Integer> seenPlanningStages = new HashSet<>();
        boolean[] cleaned = {false};
        Runnable cleanup = () -> {
            if (cleaned[0]) return;
            cleaned[0] = true;
            for (BlockPos p : protectedStructures) {
                data.playerPlaced.remove(p.asLong());
                world.setBlockState(p, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
            }
            data.colonies.remove(colonyId);
            worker.discard();
            for (ChunkPos chunk : chunks)
                if (!alreadyForced.contains(chunk.toLong())) world.setChunkForced(chunk.x, chunk.z, false);
            player.networkHandler.disconnect(Text.literal("Planning inspection fixture complete"));
        };
        context.runAtEveryTick(() -> {
            if (cleaned[0]) return;
            try {
                long now = world.getTime();
                context.assertTrue(
                        now - started < 4800,
                        "The finite alternative layouts and failure/inspection/retry lifecycle must finish: "
                                + colony.phase + " / " + colony.notice);
                if (stage[0] == 0) {
                    if (colony.phase == BeaverEngineeringState.Phase.PLANNING) {
                        use(world, cachePos, player, false);
                        context.assertTrue(
                                colony.planningRetries == 0, "Monitoring an initial plan does not replace its survey");
                        return;
                    }
                    context.assertTrue(
                            colony.phase == BeaverEngineeringState.Phase.ABANDONED
                                    && colony.notice
                                            .toLowerCase(java.util.Locale.ROOT)
                                            .contains("protect")
                                    && now > started,
                            "Real END_WORLD_TICK planning must finish and expose the protected dam rejection: "
                                    + colony.notice);
                    failure[0] = colony.notice;
                    failedAt[0] = now;
                    stage[0] = 1;
                    System.out.println("RR_PLANNING_INSPECTION_REJECTED elapsed=" + (now - started) + " phase="
                            + colony.phase + " notice=" + failure[0]);
                }
                if (stage[0] == 1) {
                    use(world, cachePos, player, false);
                    ordinaryChecks[0]++;
                    context.assertTrue(
                            colony.phase == BeaverEngineeringState.Phase.ABANDONED && colony.planningRetries == 0,
                            "An ordinary status click must preserve the completed rejection rather than restart column surveying: phase="
                                    + colony.phase + ", retries=" + colony.planningRetries + ", previousFailure="
                                    + failure[0] + ", notice=" + colony.notice);
                    context.assertTrue(
                            colony.notice.equals(failure[0]) && cache.status().contains(failure[0]),
                            "Repeated reads retain the actual reason the completed plan was rejected");
                    if (now - failedAt[0] <= BeaverEngineering.PLANNING_RETRY_COOLDOWN + 40) return;
                    context.assertTrue(
                            ordinaryChecks[0] > BeaverEngineering.PLANNING_RETRY_COOLDOWN,
                            "Status inspection remains harmless even after the entire retry cooldown has passed");
                    var restored = BeaverEngineeringState.readNbt(
                                    data.writeNbt(new NbtCompound(), world.getRegistryManager()),
                                    world.getRegistryManager())
                            .colonies
                            .get(colonyId);
                    context.assertTrue(
                            restored.phase == BeaverEngineeringState.Phase.ABANDONED
                                    && restored.planningRetries == 0
                                    && restored.notice.equals(failure[0])
                                    && restored.owner.equals(player.getUuid()),
                            "The unchanged failed result survives saving and loading its real persistent data");
                    for (BlockPos p : protectedStructures) {
                        data.playerPlaced.remove(p.asLong());
                        world.setBlockState(
                                p, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                    }
                    BeaverRiverCondition.invalidate(world, entrance);
                    stage[0] = 4;
                }
                if (stage[0] == 4) {
                    var condition = BeaverRiverCondition.request(world, entrance);
                    if (condition.pending()) return;
                    context.assertTrue(
                            condition.good(),
                            "Removing the structures leaves a freshly verified healthy river: " + condition.summary());
                    // Expire a genuinely Good observation just before the only retry
                    // gesture. The block must remember that gesture while the shared
                    // bounded condition manager obtains current evidence again.
                    BeaverRiverCondition.invalidate(world, entrance);
                    use(world, cachePos, player, true);
                    context.assertTrue(
                            colony.phase == BeaverEngineeringState.Phase.ABANDONED
                                    && colony.planningRetries == 0
                                    && BeaverRiverCondition.request(world, entrance)
                                            .pending()
                                    && cache.status().contains("queued"),
                            "One sneak-use queues the retry while fresh river evidence is pending; it cannot start planning prematurely");
                    stage[0] = 5;
                    return;
                }
                if (stage[0] == 5) {
                    use(world, cachePos, player, false);
                    if (colony.phase == BeaverEngineeringState.Phase.ABANDONED) {
                        context.assertTrue(
                                colony.planningRetries == 0,
                                "Waiting for the one queued retry does not repeatedly start plans");
                        return;
                    }
                    context.assertTrue(
                            colony.phase == BeaverEngineeringState.Phase.PLANNING && colony.planningRetries == 1,
                            "Ordinary world ticks fulfil the one earlier retry gesture without a second sneak-click");
                    context.assertTrue(
                            data.colonies.get(colonyId) == colony
                                    && colony.id.equals(colonyId)
                                    && colony.anchor.getSquaredDistance(anchor) <= 32 * 32
                                    && colony.owner.equals(player.getUuid()),
                            "The explicit retry preserves colony and owner while allowing an alternate bank on this river");
                    retriedAt[0] = now;
                    stage[0] = 2;
                    System.out.println("RR_PLANNING_INSPECTION_RETRY ordinaryChecks=" + ordinaryChecks[0] + " retries="
                            + colony.planningRetries);
                }
                if (stage[0] == 2) {
                    if (colony.phase == BeaverEngineeringState.Phase.PLANNING) {
                        var matcher = STAGE.matcher(colony.notice);
                        if (matcher.find()) {
                            int current = Integer.parseInt(matcher.group(1));
                            String option = colony.notice.substring(0, matcher.start());
                            if (option.equals(lastPlanningOption[0]))
                                context.assertTrue(
                                        current >= lastPlanningStage[0],
                                        "A single declared planning option must not silently restart its numbered passes: "
                                                + colony.notice);
                            lastPlanningOption[0] = option;
                            lastPlanningStage[0] = current;
                            seenPlanningStages.add(current);
                        }
                        use(world, cachePos, player, false);
                        context.assertTrue(
                                colony.planningRetries == 1,
                                "Ordinary monitoring cannot reset the one asynchronously requested retry");
                        return;
                    }
                    context.assertTrue(
                            colony.phase == BeaverEngineeringState.Phase.BUILDING && !colony.work.isEmpty(),
                            "The repaired site finishes its real-event retry and issues construction work: "
                                    + colony.notice);
                    context.assertTrue(
                            seenPlanningStages.contains(1)
                                    && seenPlanningStages.contains(2)
                                    && seenPlanningStages.size() >= 4,
                            "The successful survey exposes multiple ordered passes instead of an unexplained repeating column counter: "
                                    + seenPlanningStages);
                    context.assertTrue(
                            worker.isAlive()
                                    && worker.getUuid().equals(workerId)
                                    && colonyId.equals(worker.colonyId())
                                    && worker.age > 100,
                            "The original worker remains alive and ticking through both plans");
                    context.assertTrue(
                            !colony.engineeringStarted && colony.addedWater.isEmpty(),
                            "Status reads and planning itself do not build structures or add pond water");
                    builtAt[0] = now;
                    stage[0] = 3;
                    System.out.println("RR_PLANNING_INSPECTION_BUILDING elapsed=" + (now - retriedAt[0]) + " work="
                            + colony.work.size() + " stages=" + seenPlanningStages);
                }
                use(world, cachePos, player, false);
                use(world, cachePos, player, true);
                context.assertTrue(
                        colony.phase == BeaverEngineeringState.Phase.BUILDING
                                && colony.planningRetries == 1
                                && !colony.work.isEmpty(),
                        "Repeated inspection of a completed valid plan cannot send it back to column surveying");
                context.assertTrue(
                        cache.status().contains("building")
                                && !STAGE.matcher(colony.notice).matches(),
                        "Completion displays its construction status instead of stale numbered survey progress");
                if (now - builtAt[0] < 40) return;
                System.out.println("RR_PLANNING_INSPECTION_SUCCESS elapsed=" + (now - started)
                        + " ordinaryFailedChecks=" + ordinaryChecks[0] + " retries=" + colony.planningRetries
                        + " terminalPhase=" + colony.phase);
                cleanup.run();
                context.complete();
            } catch (RuntimeException | Error failureThrown) {
                cleanup.run();
                throw failureThrown;
            }
        });
    }

    private static void use(ServerWorld world, BlockPos pos, ServerPlayerEntity player, boolean sneaking) {
        player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
        player.setStackInHand(Hand.OFF_HAND, ItemStack.EMPTY);
        player.setSneaking(sneaking);
        try {
            player.interactionManager.interactBlock(
                    player,
                    world,
                    ItemStack.EMPTY,
                    Hand.MAIN_HAND,
                    new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false));
        } finally {
            player.setSneaking(false);
        }
    }
}
