package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.beaver.BeaverForageBlockEntity;
import dev.riversandroots.network.BeaverSitesPayload;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.GameRules;

/** Regression coverage for the actual entrance and finite alternative-bank selection. */
public final class BeaverSettlementSelectionGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_selection_water",
            skyAccess = true,
            tickLimit = 100)
    public void selectedReachWaterWinsUnderABridgeAndBelowATallBank(TestContext context) {
        var world = context.getWorld();
        BlockPos cache = context.getAbsolutePos(new BlockPos(4, 12, 4));
        BlockPos river = cache.add(10, -7, 0), puddle = cache.add(1, -2, 0);
        for (BlockPos water : Set.of(river, puddle)) {
            world.setBlockState(water.down(), Blocks.DIRT.getDefaultState(), FLAGS);
            world.setBlockState(water, Blocks.WATER.getDefaultState(), FLAGS);
            world.setBlockState(water.up(), Blocks.AIR.getDefaultState(), FLAGS);
        }
        world.setBlockState(river.up(3), Blocks.OAK_PLANKS.getDefaultState(), FLAGS);
        context.assertTrue(
                puddle.equals(BeaverForageBlockEntity.findWater(world, cache, 12)),
                "The disconnected puddle really is closer to this cache");
        Set<Long> selected = Set.of(ChunkPos.toLong(river.getX(), river.getZ()));
        context.assertTrue(
                river.equals(BeaverForageBlockEntity.findWater(world, cache, 12, selected)),
                "Selected connected columns beat a nearer puddle and remain valid seven blocks below a bank under a bridge");
        context.assertTrue(
                BeaverForageBlockEntity.usableWater(world, river),
                "A bridge or canopy does not require literal sky exposure");
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_selection_persistence",
            skyAccess = true,
            tickLimit = 100)
    public void reviewedEntranceSurvivesPlacementAndBlockEntityReload(TestContext context) {
        var world = context.getWorld();
        BlockPos cachePos = context.getAbsolutePos(new BlockPos(5, 5, 5));
        BlockPos selected = cachePos.add(8, -2, 0), puddle = cachePos.add(1, -1, 0);
        UUID owner = UUID.randomUUID();
        for (BlockPos water : Set.of(selected, puddle)) {
            world.setBlockState(water, Blocks.WATER.getDefaultState(), FLAGS);
            world.setBlockState(water.up(), Blocks.AIR.getDefaultState(), FLAGS);
        }
        world.setBlockState(cachePos.down(), Blocks.DIRT.getDefaultState(), FLAGS);
        BeaverForageBlockEntity.recommendEntrance(world, cachePos, owner, selected);
        BeaverForageBlockEntity.recommendEntrance(world, cachePos, UUID.randomUUID(), puddle);
        world.setBlockState(cachePos, BeaverContent.FORAGE_CACHE.getDefaultState(), FLAGS);
        var cache = (BeaverForageBlockEntity) world.getBlockEntity(cachePos);
        context.assertTrue(cache != null, "An actual cache receives the preview hint");
        cache.setOwner(owner);
        NbtCompound saved = cache.createNbt(world.getRegistryManager());
        context.assertTrue(
                saved.getLong("EntranceWater") == selected.asLong(),
                "Placing the reviewed cache persists its selected river entrance even after another player's different review");
        var restored = new BeaverForageBlockEntity(cachePos, cache.getCachedState());
        restored.setWorld(world);
        restored.read(saved, world.getRegistryManager());
        restored.status();
        context.assertTrue(
                restored.createNbt(world.getRegistryManager()).getLong("EntranceWater") == selected.asLong(),
                "Reload and ordinary inspection preserve the reviewed entrance instead of silently choosing the closer disconnected puddle");
        world.setBlockState(cachePos, Blocks.AIR.getDefaultState(), FLAGS);
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_selection_anchors",
            skyAccess = true,
            tickLimit = 100)
    public void alternativeAnchorsStayConnectedAndUnusedCachesDoNotVetoThem(TestContext context) {
        var world = context.getWorld();
        BlockPos origin = context.getAbsolutePos(BlockPos.ORIGIN),
                water = origin.add(24, 3, 24),
                forage = origin.add(24, 4, 21);
        for (int x = 5; x <= 43; x++)
            for (int z = 23; z <= 25; z++) {
                BlockPos p = origin.add(x, 3, z);
                world.setBlockState(p.down(), Blocks.DIRT.getDefaultState(), FLAGS);
                world.setBlockState(p, Blocks.WATER.getDefaultState(), FLAGS);
                world.setBlockState(p.up(), Blocks.AIR.getDefaultState(), FLAGS);
            }
        BlockPos isolated = water.north(6);
        world.setBlockState(isolated, Blocks.WATER.getDefaultState(), FLAGS);
        world.setBlockState(isolated.up(), Blocks.AIR.getDefaultState(), FLAGS);
        var before = BeaverRiverSites.candidates(world, water, forage);
        context.assertTrue(
                before.size() >= 4 && before.size() <= BeaverRiverSites.MAX_ANCHORS,
                "A normal channel offers several bounded alternatives");
        context.assertTrue(
                before.stream().allMatch(s -> Math.abs(s.pos().getZ() - water.getZ()) <= 1),
                "Every proposed anchor remains in the healthy entrance's connected river; the isolated pond is never eligible");
        context.assertTrue(
                before.stream().anyMatch(s -> Math.abs(s.pos().getX() - water.getX()) <= 5),
                "Close and odd-offset dam positions are considered");
        Set<BlockPos> caches = Set.of(forage.east(5), forage.west(5), forage.east(10));
        for (BlockPos p : caches) {
            world.setBlockState(p.down(), Blocks.DIRT.getDefaultState(), FLAGS);
            world.setBlockState(p, BeaverContent.FORAGE_CACHE.getDefaultState(), FLAGS);
        }
        context.assertTrue(
                before.equals(BeaverRiverSites.candidates(world, water, forage)),
                "Unrelated unused caches on the bank cannot poison the whole river's anchor search");
        for (BlockPos p : caches) world.setBlockState(p, Blocks.AIR.getDefaultState(), FLAGS);
        context.complete();
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_selection_fallback",
            skyAccess = true,
            tickLimit = 100)
    public void aProtectedFirstDamTriesAnotherAnchorAndOnlyPersistsTheSuccessfulPlan(TestContext context) {
        var world = context.getWorld();
        var fixture = BeaverSiteSurveyGameTests.prepare(context, 4_800_000, false);
        var data = BeaverEngineering.state(world);
        BlockPos water =
                BeaverForageBlockEntity.findWater(world, fixture.cache(), BeaverForageBlockEntity.WATER_RADIUS);
        var options = BeaverRiverSites.candidates(world, water, fixture.cache());
        context.assertTrue(options.size() > 1, "The fixture offers real alternate dam positions");
        BlockPos first = options.getFirst().pos();
        Set<Long> protectedCells = new HashSet<>();
        BlockPos obstruction = first.up();
        BlockState previous = world.getBlockState(obstruction);
        world.setBlockState(obstruction, Blocks.OAK_PLANKS.getDefaultState(), FLAGS);
        if (data.playerPlaced.add(obstruction.asLong())) protectedCells.add(obstruction.asLong());
        context.assertTrue(
                BeaverEngineering.knownPlayerBuild(world, obstruction),
                "The first dam column has a real protected wooden structure, not only restoration metadata");
        UUID id = UUID.randomUUID();
        var colony = new BeaverEngineeringState.Colony(id, water, UUID.randomUUID(), world.getTime());
        colony.entrance = water;
        colony.forage = fixture.cache();
        try {
            var planner = new BeaverSettlementPlanner(world, colony, fixture.cache());
            int steps = 0;
            while (!planner.done() && steps++ < 30000) {
                int spent = planner.step(37);
                context.assertTrue(
                        spent >= 0 && spent <= 37, "Alternate-anchor planning respects each bounded work allowance");
                if (!planner.done())
                    context.assertTrue(
                            colony.anchor.equals(water)
                                    && colony.work.isEmpty()
                                    && colony.fill.isEmpty()
                                    && colony.dam.isEmpty()
                                    && colony.phase == BeaverEngineeringState.Phase.PLANNING,
                            "Rejected partial proposals never alter the registered colony's anchor, queue or phase");
            }
            context.assertTrue(
                    planner.done() && !planner.failed() && planner.attempts() > 1,
                    "A failed first dam is followed by a successful different bank, rather than restarting the same survey: "
                            + planner.reason() + " progress=" + planner.diagnostics());
            context.assertTrue(
                    !colony.anchor.equals(first)
                            && colony.phase == BeaverEngineeringState.Phase.BUILDING
                            && !colony.work.isEmpty(),
                    "Only the complete validated alternative becomes committed construction work");
            context.assertTrue(
                    colony.work.stream()
                                    .noneMatch(
                                            w -> protectedCells.contains(w.pos().asLong()))
                            && protectedCells.stream().allMatch(data.playerPlaced::contains),
                    "The fallback routes around the protected obstruction without removing it");
            data.colonies.put(id, colony);
            var saved = BeaverEngineeringState.readNbt(
                            data.writeNbt(new NbtCompound(), world.getRegistryManager()), world.getRegistryManager())
                    .colonies
                    .get(id);
            context.assertTrue(
                    saved != null
                            && saved.phase == BeaverEngineeringState.Phase.BUILDING
                            && saved.anchor.equals(colony.anchor)
                            && saved.entrance.equals(water)
                            && saved.forage.equals(fixture.cache())
                            && saved.work.equals(colony.work),
                    "Reload preserves the final alternative and construction phase instead of returning to a discarded first proposal");
            System.out.println("RR_BEAVER_SELECTION_FALLBACK steps=" + steps + " attempts=" + planner.attempts()
                    + " first=" + first.toShortString() + " chosen=" + colony.anchor.toShortString() + " work="
                    + colony.work.size() + " atomicCommit=true saved=true");
            context.complete();
        } finally {
            data.colonies.remove(id);
            data.playerPlaced.removeAll(protectedCells);
            world.setBlockState(obstruction, previous, FLAGS);
        }
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "beaver_selection_separate_colony",
            skyAccess = true,
            tickLimit = 100)
    public void reviewedSeparateForageDoesNotSilentlyJoinANearbyExistingColony(TestContext context) {
        var world = context.getWorld();
        var fixture = BeaverSiteSurveyGameTests.prepare(context, 5_000_000, false);
        var data = BeaverEngineering.state(world);
        UUID owner = UUID.randomUUID(), oldId = UUID.randomUUID();
        UUID[] added = {null};
        BlockPos
                entrance =
                        BeaverForageBlockEntity.findWater(world, fixture.cache(), BeaverForageBlockEntity.WATER_RADIUS),
                oldAnchor = entrance.east(26);
        var old = new BeaverEngineeringState.Colony(oldId, oldAnchor, owner, world.getTime() - 1000);
        old.phase = BeaverEngineeringState.Phase.ESTABLISHED;
        old.engineeringStarted = true;
        old.lodge = oldAnchor.east(3).up(3);
        BlockPos oldDam = oldAnchor.south();
        old.dam.add(oldDam.asLong());
        old.work.add(new BeaverEngineering.WorkTarget(
                oldDam, BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState()));
        old.workIndex = old.work.size();
        for (int x = -1; x <= 1; x++)
            for (int z = -1; z <= 1; z++) {
                BlockPos p = oldAnchor.add(x, 0, z);
                world.setBlockState(p, Blocks.WATER.getDefaultState(), FLAGS);
                for (int y = 1; y <= 3; y++) world.setBlockState(p.up(y), Blocks.AIR.getDefaultState(), FLAGS);
            }
        world.setBlockState(oldDam, BeaverStructures.DAM.getDefaultState(), FLAGS);
        world.setBlockState(old.lodge, BeaverStructures.LODGE.getDefaultState(), FLAGS);
        data.colonies.put(oldId, old);
        boolean spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        try {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            var survey =
                    BeaverSiteSurveyGameTests.finish(context, new BeaverSiteSurvey(world, owner, fixture.section()));
            context.assertTrue(
                    survey.sites().size() == 1
                            && survey.sites().getFirst().suitability() == BeaverSitesPayload.SUITABLE,
                    "A Good river with a disjoint nearby existing colony can receive a separate checked plan: "
                            + survey.sites());
            var site = survey.sites().getFirst();
            context.assertTrue(
                    entrance.getSquaredDistance(oldAnchor) < 32 * 32,
                    "The fixture specifically exercises the former nearby-colony joining radius");
            world.setBlockState(fixture.cache(), BeaverContent.FORAGE_CACHE.getDefaultState(), FLAGS);
            var cache = (BeaverForageBlockEntity) world.getBlockEntity(fixture.cache());
            cache.setOwner(owner);
            BeaverRiverConditionGameTests.awaitCondition(context, entrance);
            context.assertTrue(
                    cache.tryRecruit(world), "The actual reviewed cache attracts its own colony: " + cache.status());
            added[0] = cache.createNbt(world.getRegistryManager()).getUuid("Colony");
            context.assertTrue(
                    !added[0].equals(oldId) && data.colonies.containsKey(oldId),
                    "Explicit fresh forage registers a separate UUID instead of silently assigning its arrivals to the old habitat");
            var colony = data.colonies.get(added[0]);
            var planner = new BeaverSettlementPlanner(world, colony);
            for (int n = 0; n < 30000 && !planner.done(); n++) planner.step(37);
            context.assertTrue(
                    planner.done()
                            && !planner.failed()
                            && colony.anchor.equals(site.anchor())
                            && colony.lodge.equals(site.lodge()),
                    "The separate real colony builds exactly the disjoint plan shown by the table: "
                            + planner.progressNotice());
            context.assertTrue(
                    !BeaverEngineering.planOverlaps(world, colony, colony.id)
                            && old.phase == BeaverEngineeringState.Phase.ESTABLISHED
                            && world.getBlockState(oldDam).isOf(BeaverStructures.DAM),
                    "The existing colony and its actual footprint remain intact");
            System.out.println(
                    "RR_BEAVER_SEPARATE_COLONY preview=" + site.anchor().toShortString() + " old="
                            + oldAnchor.toShortString() + " separateId=true disjoint=true");
            context.complete();
        } finally {
            if (added[0] != null) {
                UUID id = added[0];
                world.getEntitiesByClass(BeaverEntity.class, new Box(entrance).expand(80), b -> id.equals(b.colonyId()))
                        .forEach(BeaverEntity::discard);
                data.colonies.remove(id);
            }
            data.colonies.remove(oldId);
            world.setBlockState(fixture.cache(), Blocks.AIR.getDefaultState(), FLAGS);
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
        }
    }
}
