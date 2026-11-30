package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.beaver.BeaverForageBlock;
import dev.riversandroots.beaver.BeaverForageBlockEntity;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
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
import net.minecraft.world.GameRules;

/** Real server events and actual unload/reload with a physically healthy, currently observed river. */
public final class BeaverPlanningLifecycleGameTests implements FabricGameTest {
    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_retry_chunk_lifecycle",
            skyAccess = true,
            tickLimit = 2400)
    public void spentCacheRetryLoadsItsMissingTerrainAndFinishesThroughRealWorldTicks(TestContext context) {
        var world = context.getWorld();
        context.assertTrue(
                world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING),
                "The lifecycle fixture starts with engineering enabled");
        // Outside the GameTest structure's forced area and the server spawn region.
        BlockPos anchor = new BlockPos(1_000_008, 64, 1_000_015),
                cachePos = anchor.south(12).east(6).up();
        ChunkPos anchorChunk = new ChunkPos(anchor), outerChunk = new ChunkPos(anchor.west(48));
        world.setChunkForced(anchorChunk.x, anchorChunk.z, true);
        prepareRiver(world, anchor);
        // A real nearby client keeps its local river resident. This embedded player's
        // connection does not send watching updates, so retain only the healthy river
        // strip while the distant planning terrain is allowed to genuinely unload.
        Set<ChunkPos> healthChunks = new LinkedHashSet<>();
        for (int x = (anchor.getX() - 8) >> 4; x <= (anchor.getX() + 8) >> 4; x++)
            for (int z = (anchor.getZ() - 49) >> 4; z <= (anchor.getZ() + 49) >> 4; z++) {
                var chunk = new ChunkPos(x, z);
                healthChunks.add(chunk);
                world.setChunkForced(x, z, true);
            }
        context.assertTrue(
                world.getChunkManager().getWorldChunk(outerChunk.x, outerChunk.z) != null,
                "Fixture preparation initially creates the outer terrain that will be saved and unloaded");
        world.getChunkManager().save(false);
        ServerPlayerEntity player = context.createMockCreativeServerPlayerInWorld();
        // This embedded connection sends no simulated movement packets. The player is really
        // in world.getPlayers(), while ordinary client watching does not preload our survey.
        player.refreshPositionAndAngles(cachePos.getX() + 2.5, cachePos.getY(), cachePos.getZ() + .5, 90, 30);
        player.setNoGravity(true);
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, player.getUuid(), world.getTime());
        colony.phase = BeaverEngineeringState.Phase.ABANDONED;
        colony.notice = "No suitable natural bank for a lodge";
        colony.upstream = Direction.NORTH;
        colony.directionChosen = true;
        var data = BeaverEngineering.state(world);
        data.colonies.put(colony.id, colony);
        world.setBlockState(
                cachePos,
                BeaverContent.FORAGE_CACHE.getDefaultState().with(BeaverForageBlock.SPENT, true),
                Block.NOTIFY_ALL);
        var cache = (BeaverForageBlockEntity) world.getBlockEntity(cachePos);
        BlockPos entrance = BeaverForageBlockEntity.findWater(world, cachePos, BeaverForageBlockEntity.WATER_RADIUS);
        context.assertTrue(entrance != null, "The original forage cache reaches the existing river");
        BeaverRiverConditionGameTests.restoreReach(context, entrance);
        NbtCompound savedCache = cache.createNbt(world.getRegistryManager());
        savedCache.putUuid("Owner", player.getUuid());
        savedCache.putUuid("Colony", colony.id);
        cache.read(savedCache, world.getRegistryManager());
        BeaverEntity worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "The original colony has an existing worker");
        worker.refreshPositionAndAngles(anchor.getX() + 6.5, anchor.getY() + 1, anchor.getZ() + .5, 0, 0);
        worker.setColony(colony.id);
        worker.setAiDisabled(true);
        worker.setPersistent();
        context.assertTrue(world.spawnEntity(worker), "The original worker participates in actual entity ticks");
        UUID workerId = worker.getUuid(), colonyId = colony.id;
        long preparedAt = world.getTime();
        long[] clickedAt = {-1}, finishedAt = {-1};
        int[] stage = {0};
        boolean[] observedReload = {false};

        context.addInstantFinalTask(() -> {
            long now = world.getTime();
            if (stage[0] == 0) {
                context.assertTrue(
                        now - preparedAt >= 100,
                        "Wait for temporary preparation tickets to expire during actual server ticks");
                context.assertTrue(
                        world.getChunkManager().getWorldChunk(outerChunk.x, outerChunk.z) == null,
                        "The outer survey chunk must genuinely unload before the cache is clicked");
                context.assertTrue(
                        world.getPlayers().contains(player)
                                && player.squaredDistanceTo(Vec3d.ofCenter(anchor)) < 96 * 96,
                        "A real connected server player remains near the cache");
                context.assertTrue(
                        worker.age >= 50, "The anchor chunk has actually ticked its worker before the retry");
                context.assertTrue(
                        cache.status().contains("retry"), "The original spent cache advertises its manual retry");
                player.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
                player.setStackInHand(Hand.OFF_HAND, ItemStack.EMPTY);
                player.setSneaking(true);
                try {
                    player.interactionManager.interactBlock(
                            player,
                            world,
                            ItemStack.EMPTY,
                            Hand.MAIN_HAND,
                            new BlockHitResult(Vec3d.ofCenter(cachePos), Direction.UP, cachePos, false));
                } finally {
                    player.setSneaking(false);
                }
                context.assertTrue(
                        colony.phase == BeaverEngineeringState.Phase.PLANNING && colony.planningRetries == 1,
                        "Explicit sneaking block use queues the original colony's survey exactly once");
                clickedAt[0] = now;
                stage[0] = 1;
                System.out.println("RR_PLANNING_LIFECYCLE_BEGIN worldTick=" + now + " anchor=" + anchor.toShortString()
                        + " absentChunk=" + outerChunk + " workerAge=" + worker.age + " watchedPlayerChunk="
                        + player.getWatchedSection().toChunkPos());
            }
            if (stage[0] == 1) {
                if (world.getChunkManager().getWorldChunk(outerChunk.x, outerChunk.z) != null) observedReload[0] = true;
                context.assertTrue(
                        colony.phase == BeaverEngineeringState.Phase.BUILDING && !colony.work.isEmpty(),
                        "Real END_WORLD_TICK events must complete the queued survey without test-side chunk loads: elapsed="
                                + (now - clickedAt[0]) + ", phase=" + colony.phase + ", notice=" + colony.notice
                                + ", outerReady=" + observedReload[0] + ", workerAge=" + worker.age);
                context.assertTrue(
                        observedReload[0], "The previously absent outer chunk was made FULL by the production survey");
                context.assertTrue(
                        now > clickedAt[0]
                                && colony.id.equals(colonyId)
                                && data.colonies.get(colonyId) == colony
                                && colony.anchor.getSquaredDistance(entrance) <= 32 * 32
                                && colony.owner.equals(player.getUuid())
                                && colony.planningRetries == 1,
                        "Completion uses real elapsed world ticks, preserves identity/owner/retry count and chooses a local workable anchor");
                context.assertTrue(
                        worker.isAlive() && worker.getUuid().equals(workerId) && colonyId.equals(worker.colonyId()),
                        "The original worker survives the same-colony retry");
                context.assertTrue(
                        !colony.engineeringStarted && colony.addedWater.isEmpty(),
                        "Surveying alone does not perform construction or fill water");
                finishedAt[0] = now;
                stage[0] = 2;
                System.out.println("RR_PLANNING_LIFECYCLE_PLANNED elapsed=" + (now - clickedAt[0]) + " work="
                        + colony.work.size() + " workerAge=" + worker.age);
            }
            context.assertTrue(
                    now - finishedAt[0] >= 150,
                    "Allow completed-survey residency to release through ordinary server ticks");
            context.assertTrue(
                    world.getChunkManager().getWorldChunk(outerChunk.x, outerChunk.z) == null,
                    "The survey releases its temporary outer terrain after planning finishes");
            context.assertTrue(
                    !world.getForcedChunks().contains(outerChunk.toLong()),
                    "The production survey never adds permanent force-loaded chunks");
            context.assertTrue(
                    cache.createNbt(world.getRegistryManager())
                            .getUuid("Colony")
                            .equals(colonyId),
                    "The spent cache still names its original colony");
            System.out.println(
                    "RR_PLANNING_LIFECYCLE_SUCCESS elapsed=" + (now - clickedAt[0]) + " releasedChunk=" + outerChunk);
            worker.discard();
            data.colonies.remove(colonyId);
            world.setChunkForced(anchorChunk.x, anchorChunk.z, false);
            for (ChunkPos chunk : healthChunks) world.setChunkForced(chunk.x, chunk.z, false);
            player.networkHandler.disconnect(Text.literal("Survey lifecycle fixture complete"));
        });
    }

    static void prepareRiver(ServerWorld world, BlockPos anchor) {
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        for (int dx = -49; dx <= 49; dx++)
            for (int dz = -49; dz <= 49; dz++) {
                BlockPos base = anchor.add(dx, 0, dz);
                world.setBlockState(base.down(), Blocks.DIRT.getDefaultState(), flags);
                world.setBlockState(base, (Math.abs(dx) <= 3 ? Blocks.WATER : Blocks.DIRT).getDefaultState(), flags);
                for (int y = 1; y <= 7; y++) world.setBlockState(base.up(y), Blocks.AIR.getDefaultState(), flags);
            }
    }
}
