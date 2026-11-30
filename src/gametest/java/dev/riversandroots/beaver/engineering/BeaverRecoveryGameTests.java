package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.beaver.BeaverForageBlock;
import dev.riversandroots.beaver.BeaverForageBlockEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;

/** Upgrade recovery uses actual cache interaction, persisted colonies and existing worker entities. */
public final class BeaverRecoveryGameTests implements FabricGameTest {
    private static BeaverEngineeringState.Colony failed(ServerWorld world, BlockPos anchor, UUID owner) {
        var c = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, owner, world.getTime());
        c.phase = BeaverEngineeringState.Phase.ABANDONED;
        c.notice = "No suitable natural bank for a lodge";
        c.upstream = Direction.NORTH;
        c.directionChosen = true;
        BeaverEngineering.state(world).colonies.put(c.id, c);
        return c;
    }

    private static BeaverForageBlockEntity cache(
            ServerWorld world, BlockPos pos, UUID owner, UUID colony, boolean spent) {
        world.setBlockState(pos.down(), Blocks.DIRT.getDefaultState(), Block.NOTIFY_LISTENERS);
        world.setBlockState(
                pos,
                BeaverContent.FORAGE_CACHE.getDefaultState().with(BeaverForageBlock.SPENT, spent),
                Block.NOTIFY_ALL);
        var cache = (BeaverForageBlockEntity) world.getBlockEntity(pos);
        NbtCompound nbt = cache.createNbt(world.getRegistryManager());
        nbt.putUuid("Owner", owner);
        if (colony != null) nbt.putUuid("Colony", colony);
        else nbt.remove("Colony");
        cache.read(nbt, world.getRegistryManager());
        return cache;
    }

    private static List<BeaverEntity> workers(TestContext context, BlockPos anchor, UUID colony, int count) {
        var world = context.getWorld();
        List<BeaverEntity> workers = new ArrayList<>();
        for (int n = 0; n < count; n++) {
            var beaver = BeaverContent.BEAVER.create(world);
            context.assertTrue(beaver != null, "Worker fixture exists");
            beaver.refreshPositionAndAngles(anchor.getX() + .5, anchor.getY() + .2, anchor.getZ() + n + 1.5, 0, 0);
            beaver.setColony(colony);
            beaver.setAiDisabled(true);
            beaver.setPersistent();
            context.assertTrue(world.spawnEntity(beaver), "Existing colony worker spawned for the saved-world fixture");
            workers.add(beaver);
        }
        return workers;
    }

    private static void use(ServerWorld world, BlockPos pos, PlayerEntity player) {
        world.getBlockState(pos)
                .onUse(world, player, new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false));
    }

    private static void retry(ServerWorld world, BlockPos pos, PlayerEntity player) {
        player.setSneaking(true);
        try {
            use(world, pos, player);
        } finally {
            player.setSneaking(false);
        }
    }

    private static BeaverEngineeringState.Colony roundTrip(ServerWorld world, UUID id, boolean legacy) {
        var data = BeaverEngineering.state(world);
        NbtCompound nbt = data.writeNbt(new NbtCompound(), world.getRegistryManager());
        if (legacy)
            for (var value : nbt.getList("Colonies", NbtElement.COMPOUND_TYPE)) {
                NbtCompound colony = (NbtCompound) value;
                if (!colony.getUuid("Id").equals(id)) continue;
                colony.remove("EngineeringStarted");
                colony.remove("PlanningRetries");
                colony.remove("LastPlanningRetry");
            }
        var restored = BeaverEngineeringState.readNbt(nbt, world.getRegistryManager())
                .colonies
                .get(id);
        data.colonies.put(id, restored);
        return restored;
    }

    private static void river(TestContext context, int extent) {
        var world = context.getWorld();
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        for (int x = -1; x <= extent; x++)
            for (int z = -1; z <= extent; z++) {
                boolean water = x >= 45 && x <= 51;
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 1, z)), Blocks.DIRT.getDefaultState(), flags);
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 2, z)),
                        (water ? Blocks.WATER : Blocks.DIRT).getDefaultState(),
                        flags);
                for (int y = 3; y <= 7; y++)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), flags);
            }
    }

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "beaver_legacy_cache_recovery",
            skyAccess = true,
            tickLimit = 40)
    public void spentLegacyCacheReplansWithSameIdentityAndExistingWorkers(TestContext context) {
        river(context, 96);
        var world = context.getWorld();
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        BlockPos anchor = context.getAbsolutePos(new BlockPos(48, 2, 48)),
                cachePos = anchor.south(12).east(6).up();
        // This identity/persistence fixture supplies ready terrain. The separate
        // lifecycle regression verifies real-event asynchronous chunk preparation.
        for (var chunk : BeaverPlanningChunks.footprint(anchor)) world.getChunk(chunk.x, chunk.z);
        var original = failed(world, anchor, player.getUuid());
        UUID id = original.id;
        var c = roundTrip(world, id, true);
        var cache = cache(world, cachePos, player.getUuid(), id, true);
        var workers = workers(context, anchor, id, 2);
        BlockPos entrance = BeaverForageBlockEntity.findWater(world, cachePos, BeaverForageBlockEntity.WATER_RADIUS);
        context.assertTrue(entrance != null, "The legacy cache remains near an accessible river");
        BeaverRiverConditionGameTests.restoreReach(context, entrance);
        int colonies = BeaverEngineering.state(world).colonies.size();
        Set<UUID> workerIds = workers.stream().map(BeaverEntity::getUuid).collect(Collectors.toSet());
        player.getInventory().setStack(9, new ItemStack(Items.DIAMOND, 3));
        long dropped = world.getEntitiesByClass(ItemEntity.class, new Box(anchor).expand(40), e -> true)
                .size();
        try {
            context.assertTrue(
                    cache.status().contains("retry"), "A pre-1.6.2 spent cache explains its recovery action");
            context.assertTrue(
                    player.getMainHandStack().isEmpty()
                            && player.getOffHandStack().isEmpty(),
                    "Both hands are empty for the deliberate retry gesture");
            retry(world, cachePos, player);
            context.assertTrue(
                    c.phase == BeaverEngineeringState.Phase.PLANNING && c.planningRetries == 1,
                    "Explicit sneaking cache use queues exactly one replacement survey");
            context.assertTrue(
                    c.id.equals(id)
                            && c.anchor.getSquaredDistance(anchor) <= 32 * 32
                            && c.owner.equals(player.getUuid()),
                    "Recovery retains identity and ownership while allowing a workable bank on the same river");
            context.assertTrue(
                    world.getBlockState(cachePos).get(BeaverForageBlock.SPENT),
                    "The original spent reward is never rearmed");
            use(world, cachePos, player);
            context.assertTrue(c.planningRetries == 1, "Repeated clicks do not restart an active survey");
            for (int n = 0; n < 5000 && c.phase == BeaverEngineeringState.Phase.PLANNING; n++)
                BeaverEngineering.tickWorld(world);
            context.assertTrue(
                    c.phase == BeaverEngineeringState.Phase.BUILDING && !c.work.isEmpty(),
                    "The normal bounded manager completes the recovered plan: " + c.notice);
            context.assertTrue(
                    c.addedWater.isEmpty() && !c.engineeringStarted, "Planning alone changes no terrain or pool water");
            var existing = world.getEntitiesByClass(
                    BeaverEntity.class, new Box(anchor).expand(40), b -> id.equals(b.colonyId()));
            context.assertTrue(
                    existing.stream()
                            .map(BeaverEntity::getUuid)
                            .collect(Collectors.toSet())
                            .equals(workerIds),
                    "Recovery retains exactly the original workers");
            context.assertTrue(
                    BeaverEngineering.state(world).colonies.size() == colonies,
                    "Recovery never creates another colony record");
            context.assertTrue(
                    player.getInventory().count(Items.DIAMOND) == 3
                            && player.getInventory().count(BeaverContent.FORAGE_BUNDLE) == 0
                            && world.getEntitiesByClass(ItemEntity.class, new Box(anchor).expand(40), e -> true)
                                            .size()
                                    == dropped,
                    "Recovery grants no items or extra forage");
            context.assertTrue(
                    cache.createNbt(world.getRegistryManager())
                            .getUuid("Colony")
                            .equals(id),
                    "The original cache retains its saved colony link");
        } finally {
            workers.forEach(BeaverEntity::discard);
            BeaverEngineering.state(world).colonies.remove(id);
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_replacement_cache_recovery",
            skyAccess = true,
            tickLimit = 30)
    public void replacementCacheReusesFullPopulationWithoutSpawningMoreBeavers(TestContext context) {
        var world = context.getWorld();
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        // This synchronous identity fixture needs an otherwise unclaimed site;
        // the separate permissions test exercises actual active-colony overlap.
        var data = BeaverEngineering.state(world);
        var unrelatedColonies = Map.copyOf(data.colonies);
        data.colonies.clear();
        smallRiver(context);
        BlockPos anchor = context.getAbsolutePos(new BlockPos(20, 3, 20));
        var c = failed(world, anchor, player.getUuid());
        var workers = workers(context, anchor, c.id, 6);
        BlockPos oldPos = anchor.east(6).up(),
                replacement = anchor.east(7).south(2).up();
        cache(world, oldPos, player.getUuid(), c.id, true);
        world.setBlockState(oldPos, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        var cache = cache(world, replacement, player.getUuid(), null, false);
        Set<UUID> ids = workers.stream().map(BeaverEntity::getUuid).collect(Collectors.toSet());
        boolean spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        try {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            BlockPos entrance =
                    BeaverForageBlockEntity.findWater(world, replacement, BeaverForageBlockEntity.WATER_RADIUS);
            context.assertTrue(entrance != null, "The replacement cache has a physical river entrance");
            context.assertFalse(
                    cache.tryRecruit(world), "A replacement cache waits for current river-condition evidence");
            context.assertFalse(
                    BeaverRiverConditionGameTests.awaitCondition(context, entrance)
                            .good(),
                    "The bare replacement-cache reach needs restoration");
            context.assertFalse(cache.tryRecruit(world), "Poor river condition cannot reuse stranded workers");
            context.assertTrue(
                    cache.status().contains("/100"),
                    "A stranded colony gives the same actionable quality requirement as a new settlement");
            context.assertTrue(
                    c.phase == BeaverEngineeringState.Phase.ABANDONED,
                    "Poor habitat cannot automatically restart a failed site");
            use(world, replacement, player);
            context.assertTrue(
                    c.phase == BeaverEngineeringState.Phase.ABANDONED && c.planningRetries == 0,
                    "Ordinary inspection of an unspent replacement cache cannot restart the failed colony");
            context.assertTrue(
                    !world.getBlockState(replacement).get(BeaverForageBlock.SPENT)
                            && !cache.createNbt(world.getRegistryManager()).containsUuid("Colony"),
                    "Inspecting the replacement reward neither consumes it nor binds it to a colony");
            BeaverRiverConditionGameTests.restoreReach(context, entrance);
            context.assertTrue(
                    cache.tryRecruit(world),
                    "A Good replacement site reuses the surviving population without another manual siting hurdle");
            context.assertTrue(
                    c.phase == BeaverEngineeringState.Phase.PLANNING && c.planningRetries == 1,
                    "The restored replacement cache restarts the same failed colony");
            context.assertTrue(
                    world.getBlockState(replacement).get(BeaverForageBlock.SPENT),
                    "Successful reassociation consumes only the placed replacement cache");
            context.assertTrue(
                    cache.createNbt(world.getRegistryManager())
                            .getUuid("Colony")
                            .equals(c.id),
                    "Replacement cache persists the original colony ID");
            context.assertTrue(
                    c.anchor.getSquaredDistance(anchor) <= 32 * 32 && c.owner.equals(player.getUuid()),
                    "Replacement may choose a practical bank on this river while preserving ownership");
            context.assertFalse(cache.tryRecruit(world), "A recovered spent cache cannot attract another population");
            var current = world.getEntitiesByClass(
                    BeaverEntity.class, new Box(anchor).expand(40), b -> c.id.equals(b.colonyId()));
            context.assertTrue(
                    current.stream()
                            .map(BeaverEntity::getUuid)
                            .collect(Collectors.toSet())
                            .equals(ids),
                    "All six original workers remain; no extra beavers spawned");
        } finally {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
            workers.forEach(BeaverEntity::discard);
            BeaverEngineering.state(world).colonies.remove(c.id);
            data.colonies.putAll(unrelatedColonies);
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_retry_permissions",
            skyAccess = true,
            tickLimit = 30)
    public void planningRetryRespectsOwnershipProtectionOverlapAndPersistedCooldown(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        UUID owner = UUID.randomUUID();
        smallRiver(context);
        BlockPos anchor = context.getAbsolutePos(new BlockPos(20, 3, 20));
        BeaverRiverConditionGameTests.restoreReach(context, anchor);
        var c = failed(world, anchor, owner);
        var other = failed(world, anchor.east(8), owner);
        BlockPos building = anchor.east(2);
        try {
            context.assertFalse(
                    BeaverEngineering.retryPlanning(world, c.id, UUID.randomUUID())
                            .queued(),
                    "Another player cannot restart an owned colony");
            world.setBlockState(building, Blocks.OAK_PLANKS.getDefaultState(), Block.NOTIFY_LISTENERS);
            data.playerPlaced.add(anchor.asLong());
            context.assertFalse(
                    BeaverEngineering.retryPlanning(world, c.id, owner).queued(),
                    "A player-protected original anchor inside a recognisable build cannot be reused");
            context.assertTrue(data.playerPlaced.contains(anchor.asLong()), "Retry never erases placement protection");
            data.playerPlaced.remove(anchor.asLong());
            world.setBlockState(building, Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
            other.phase = BeaverEngineeringState.Phase.PLANNING;
            context.assertFalse(
                    BeaverEngineering.retryPlanning(world, c.id, owner).queued(),
                    "A retry cannot create overlapping active project work");
            other.phase = BeaverEngineeringState.Phase.ABANDONED;
            context.assertTrue(
                    BeaverEngineering.retryPlanning(world, c.id, owner).queued(),
                    "Owner may explicitly retry once the safe site is available");
            c.phase = BeaverEngineeringState.Phase.ABANDONED;
            c.notice = "The new planning attempt found no suitable bank";
            c = roundTrip(world, c.id, false);
            context.assertTrue(
                    c.planningRetries == 1 && c.lastPlanningRetry == world.getTime(),
                    "Retry count and throttle survive save/reload");
            var retry = BeaverEngineering.retryPlanning(world, c.id, owner);
            context.assertFalse(retry.queued(), "Reload cannot bypass the retry cooldown");
            context.assertTrue(
                    retry.message().contains("Wait"), "Cooldown response explains when another request is possible");
            for (int n = 0; n < 5; n++) BeaverEngineering.tickWorld(world);
            context.assertTrue(
                    c.phase == BeaverEngineeringState.Phase.ABANDONED && c.planningRetries == 1,
                    "World ticks never silently repeat an abandoned planning job");
        } finally {
            world.setBlockState(building, Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
            data.playerPlaced.remove(anchor.asLong());
            data.colonies.remove(c.id);
            data.colonies.remove(other.id);
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_no_dismantled_restart",
            skyAccess = true,
            tickLimit = 30)
    public void dismantledAndPreviouslyEngineeredColoniesNeverBecomeFreshPlans(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        UUID owner = UUID.randomUUID();
        BlockPos anchor = context.getAbsolutePos(new BlockPos(20, 3, 20));
        world.setBlockState(anchor, Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
        var c = failed(world, anchor, owner);
        BlockPos dam = anchor.north(3);
        try {
            c.phase = BeaverEngineeringState.Phase.BUILDING;
            c.dam.add(dam.asLong());
            world.setBlockState(dam, BeaverStructures.DAM.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(dam, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            context.assertTrue(
                    c.phase == BeaverEngineeringState.Phase.DRAINING,
                    "Removing the actual dam records deliberate dismantling");
            BeaverEngineering.drain(world, data, c, 8);
            c = roundTrip(world, c.id, false);
            context.assertTrue(
                    c.engineeringStarted && c.phase == BeaverEngineeringState.Phase.ABANDONED,
                    "Dismantling history persists after the pond finishes draining");
            context.assertFalse(
                    BeaverEngineering.retryPlanning(world, c.id, owner).queued(),
                    "Forage cannot resurrect a deliberately dismantled habitat");
            c.dam.clear();
            c.work.clear();
            c.fill.clear();
            c.workIndex = 0;
            c.fillIndex = 0;
            context.assertFalse(
                    BeaverEngineering.canRetryPlanning(world, c.id),
                    "Permanent engineering history still blocks reset even without remaining queues");
            c.engineeringStarted = false;
            c.workIndex = 1;
            c = roundTrip(world, c.id, true);
            context.assertTrue(
                    c.engineeringStarted,
                    "Legacy raw construction progress is remembered even if its queue was missing and the index was clamped");
            context.assertFalse(
                    BeaverEngineering.retryPlanning(world, c.id, owner).queued(),
                    "Upgrading an old built colony never marks it as a never-built failure");
        } finally {
            data.colonies.remove(c.id);
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_plant_clearance",
            skyAccess = true,
            tickLimit = 30)
    public void lodgePlantClearanceRechecksWaterAndPlayerPlantingAtWorkTime(TestContext context) {
        var world = context.getWorld();
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        BlockPos target = context.getAbsolutePos(new BlockPos(20, 3, 20));
        world.setBlockState(target.down(), Blocks.DIRT.getDefaultState(), Block.NOTIFY_LISTENERS);
        var c = failed(world, target, player.getUuid());
        var workers = workers(context, target.west(2), c.id, 1);
        var beaver = workers.getFirst();
        beaver.refreshPositionAndAngles(target.getX() - 1.5, target.getY(), target.getZ() + .5, 0, 0);
        var data = BeaverEngineering.state(world);
        try {
            c.phase = BeaverEngineeringState.Phase.BUILDING;
            c.work.add(new BeaverEngineering.WorkTarget(
                    target, BeaverEngineering.WorkKind.BANK, Blocks.AIR.getDefaultState()));
            BeaverColonyPreparation.step(world, data, c, 32);
            world.setBlockState(target, Blocks.WATER.getDefaultState(), Block.NOTIFY_LISTENERS);
            context.assertFalse(
                    BeaverEngineering.work(world, c.id, beaver),
                    "A plant-clearance job cannot erase water that appeared after planning");
            context.assertTrue(
                    world.getBlockState(target).isOf(Blocks.WATER), "Stale clearance preserves the water block");
            // Flowers are not replaceable in vanilla 1.21.1. Use the same
            // replaceable vegetation accepted by the planner for both cases.
            world.setBlockState(target, Blocks.SHORT_GRASS.getDefaultState(), Block.NOTIFY_LISTENERS);
            data.playerPlaced.add(target.asLong());
            world.setBlockState(target.east(2), Blocks.OAK_PLANKS.getDefaultState(), Block.NOTIFY_LISTENERS);
            context.assertFalse(
                    BeaverEngineering.work(world, c.id, beaver),
                    "A later planting inside a recognisable player build remains protected from clearance");
            context.assertTrue(
                    world.getBlockState(target).isOf(Blocks.SHORT_GRASS), "The protected plant remains present");
            data.playerPlaced.remove(target.asLong());
            world.setBlockState(target.east(2), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            context.assertTrue(
                    BeaverEngineering.work(world, c.id, beaver),
                    "Eligible unprotected natural vegetation can be cleared before lodge construction");
            context.assertTrue(
                    world.getBlockState(target).isAir() && c.engineeringStarted,
                    "Actual clearance is recorded as engineering and prevents never-built recovery");
        } finally {
            data.playerPlaced.remove(target.asLong());
            workers.forEach(BeaverEntity::discard);
            data.colonies.remove(c.id);
        }
        context.complete();
    }

    private static void smallRiver(TestContext context) {
        var world = context.getWorld();
        BlockPos origin = context.getAbsolutePos(BlockPos.ORIGIN);
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        int roof = (int) Math.ceil(context.getTestBox().maxY) - origin.getY();
        for (int x = 0; x < 48; x++)
            for (int z = 0; z < 48; z++) {
                for (int y = 0; y <= 2; y++)
                    world.setBlockState(origin.add(x, y, z), Blocks.DIRT.getDefaultState(), flags);
                world.setBlockState(
                        origin.add(x, 3, z),
                        (x >= 17 && x <= 23 && z >= 5 && z <= 40 ? Blocks.WATER : Blocks.DIRT).getDefaultState(),
                        flags);
                for (int y = 4; y <= Math.max(12, roof); y++)
                    world.setBlockState(origin.add(x, y, z), Blocks.AIR.getDefaultState(), flags);
            }
        BeaverRiverCondition.invalidate(world, origin.add(24, 3, 24));
    }
}
