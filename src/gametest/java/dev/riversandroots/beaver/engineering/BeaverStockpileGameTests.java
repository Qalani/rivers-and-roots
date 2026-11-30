package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.beaver.GnawedLogBlock;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Shared inventory, real construction, persisted clearance, and physical staging prerequisites. */
public final class BeaverStockpileGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    private static final Set<BlockPos> DENIED = new HashSet<>();
    private static boolean permissionsRegistered;

    private static void permissions() {
        if (permissionsRegistered) return;
        permissionsRegistered = true;
        BeaverEngineering.ALLOW_CHANGE.register((world, pos, colony) -> !DENIED.contains(pos));
    }

    private static void ground(TestContext c) {
        for (int x = 3; x < 46; x++)
            for (int z = 3; z < 40; z++) {
                c.getWorld()
                        .setBlockState(c.getAbsolutePos(new BlockPos(x, 2, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 3; y < 16; y++)
                    c.getWorld()
                            .setBlockState(
                                    c.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
    }

    private static void tree(TestContext c, BlockPos root) {
        for (int y = 0; y < 5; y++) c.getWorld().setBlockState(root.up(y), Blocks.BIRCH_LOG.getDefaultState(), FLAGS);
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                if (x != 0 || z != 0)
                    c.getWorld()
                            .setBlockState(
                                    root.add(x, 4, z),
                                    Blocks.BIRCH_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                                    FLAGS);
    }

    private static BeaverEngineeringState.Colony colony(TestContext c, BlockPos target, BlockPos store, int amount) {
        var world = c.getWorld();
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), target, null, world.getTime());
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        colony.stockpile = store;
        BeaverEngineering.state(world).colonies.put(colony.id, colony);
        world.setBlockState(store, BeaverStructures.STOCKPILE.getDefaultState(), FLAGS);
        var pile = (BeaverStockpileBlockEntity) world.getBlockEntity(store);
        pile.bind(colony.id);
        pile.deposit(amount);
        return colony;
    }

    private static void collect(TestContext c, BeaverEntity worker, BeaverEngineeringState.Colony colony) {
        Vec3d workPosition = worker.getPos();
        worker.setColony(colony.id);
        worker.setPosition(Vec3d.ofCenter(colony.stockpile).add(2.2, 0, 0));
        c.assertTrue(
                BeaverEngineering.collectConstructionTimber(c.getWorld(), colony.id, worker) > 0,
                "A real nearby worker withdraws its finite construction bundle");
        worker.setPosition(workPosition);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_clear_before_earthworks",
            skyAccess = true,
            tickLimit = 40)
    public void allIntersectingTreesMustFallBeforeAnyEarthworkAndTheQueueSurvivesReload(TestContext c) {
        ground(c);
        var world = c.getWorld();
        BlockPos a = c.getAbsolutePos(new BlockPos(23, 3, 19)), b = c.getAbsolutePos(new BlockPos(34, 3, 19));
        BlockPos unrelated = c.getAbsolutePos(new BlockPos(34, 3, 31));
        tree(c, a);
        tree(c, b);
        tree(c, unrelated);
        BlockPos work = c.getAbsolutePos(new BlockPos(12, 3, 12)), store = c.getAbsolutePos(new BlockPos(7, 3, 12));
        var colony = colony(c, work, store, 96);
        var data = BeaverEngineering.state(world);
        colony.work.add(new BeaverEngineering.WorkTarget(
                work, BeaverEngineering.WorkKind.BANK, BeaverStructures.REINFORCED_MUD.getDefaultState()));
        colony.work.add(new BeaverEngineering.WorkTarget(
                a.up(2), BeaverEngineering.WorkKind.EXCAVATE, Blocks.AIR.getDefaultState()));
        colony.work.add(new BeaverEngineering.WorkTarget(
                b.add(1, 4, 0), BeaverEngineering.WorkKind.BANK, Blocks.AIR.getDefaultState()));
        var worker = BeaverContent.BEAVER.create(world);
        worker.setColony(colony.id);
        worker.setPosition(Vec3d.ofCenter(work).add(2, 0, 0));
        try {
            BeaverColonyPreparation.step(world, data, colony, 32);
            c.assertTrue(
                    colony.clearanceRoots.size() == 2 && !colony.clearanceRoots.contains(unrelated.asLong()),
                    "Only trees actually intersecting the work queue are selected, including a canopy intersection");
            c.assertFalse(
                    BeaverEngineering.work(world, colony.id, worker),
                    "Bank construction is blocked even though it comes before both tree cells in the job list");
            for (int n = 0; n < 4; n++)
                c.assertTrue(GnawedLogBlock.gnaw(world, a), "The first tree keeps all four finite branch cuts");
            c.assertFalse(
                    BeaverEngineering.work(world, colony.id, worker),
                    "Four gnaws cannot unlock earthworks while the tree still stands");
            c.assertTrue(GnawedLogBlock.gnaw(world, a), "Only the fifth gnaw fells the first actual tree");
            BeaverColonyPreparation.step(world, data, colony, 32);
            var saved = data.writeNbt(new NbtCompound(), world.getRegistryManager());
            var loaded = BeaverEngineeringState.readNbt(saved, world.getRegistryManager())
                    .colonies
                    .get(colony.id);
            c.assertTrue(
                    loaded != null
                            && store.equals(loaded.stockpile)
                            && loaded.clearanceRoots.contains(b.asLong())
                            && !loaded.clearanceComplete,
                    "Mid-clearance reload retains the stockpile and the remaining tree gate");
            c.assertFalse(
                    BeaverEngineering.work(world, colony.id, worker),
                    "Felling one of two intersecting trees cannot release the build phase");
            for (int n = 0; n < 5; n++)
                c.assertTrue(
                        GnawedLogBlock.gnaw(world, b), "The second tree is fully felled through its normal five gnaws");
            BeaverColonyPreparation.step(world, data, colony, 32);
            collect(c, worker, colony);
            c.assertTrue(
                    BeaverEngineering.work(world, colony.id, worker)
                            && world.getBlockState(work).isOf(BeaverStructures.REINFORCED_MUD),
                    "The first actual reinforced bank block is placed only after both trees fall");
            c.assertTrue(
                    BeaverEngineering.availableTimber(world, colony.id) + worker.constructionTimber() == 95,
                    "Successful construction consumes exactly one physically collected unit; the remaining carried and stored timber is conserved");
            c.assertTrue(
                    world.getBlockState(unrelated).isOf(Blocks.BIRCH_LOG),
                    "Nearby woodland outside the actual footprint remains untouched");
            c.complete();
        } finally {
            worker.discard();
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_shared_stock_accounting",
            skyAccess = true,
            tickLimit = 20)
    public void stockpileTiersAndReloadFollowOneSharedCountAndFailedWorkDoesNotSpendIt(TestContext c) {
        ground(c);
        var world = c.getWorld();
        BlockPos work = c.getAbsolutePos(new BlockPos(16, 3, 15)), store = work.west(6);
        var colony = colony(c, work, store, 0);
        var data = BeaverEngineering.state(world);
        var pile = (BeaverStockpileBlockEntity) world.getBlockEntity(store);
        var worker = BeaverContent.BEAVER.create(world);
        worker.setColony(colony.id);
        worker.setPosition(Vec3d.ofCenter(work).add(1.8, 0, 0));
        try {
            for (int amount : new int[] {0, 1, 32, 96}) {
                pile.deposit(amount - pile.timber());
                c.assertTrue(
                        world.getBlockState(store).get(BeaverStockpileBlock.LEVEL)
                                == BeaverStockpileBlockEntity.levelFor(amount),
                        "The placed model tier follows the actual timber count " + amount);
            }
            var saved = pile.createNbt(world.getRegistryManager());
            var restored = new BeaverStockpileBlockEntity(store, world.getBlockState(store));
            restored.readNbt(saved, world.getRegistryManager());
            c.assertTrue(
                    restored.timber() == 96 && colony.id.equals(restored.colony()),
                    "Block-entity reload retains exact stock and its owning colony");
            pile.consume(95);
            colony.work.add(new BeaverEngineering.WorkTarget(
                    work,
                    BeaverEngineering.WorkKind.DAM,
                    BeaverStructures.DAM.getDefaultState().with(BeaverDamBlock.SOLID, true)));
            colony.work.add(new BeaverEngineering.WorkTarget(
                    work.north(),
                    BeaverEngineering.WorkKind.DAM,
                    BeaverStructures.DAM.getDefaultState().with(BeaverDamBlock.SOLID, true)));
            BeaverColonyPreparation.step(world, data, colony, 32);
            collect(c, worker, colony);
            c.assertTrue(
                    BeaverEngineering.work(world, colony.id, worker)
                            && pile.timber() == 0
                            && worker.constructionTimber() == 0,
                    "One successful block spends the last physically collected unit");
            c.assertFalse(
                    BeaverEngineering.work(world, colony.id, worker),
                    "A second worker/job cannot spend an already consumed unit");
            c.assertTrue(
                    colony.workIndex == 1 && world.getBlockState(work.north()).isAir(),
                    "Insufficient wood leaves the real work position and progress unchanged");
            pile.deposit(3);
            collect(c, worker, colony);
            world.setBlockState(work.north(), Blocks.OBSIDIAN.getDefaultState(), FLAGS);
            c.assertFalse(
                    BeaverEngineering.work(world, colony.id, worker), "A newly protected target rejects construction");
            c.assertTrue(
                    pile.timber() == 2 && worker.constructionTimber() == 1,
                    "Rejected placement never consumes held timber or further changes the shared pile");
            c.complete();
        } finally {
            worker.discard();
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_staging_setup",
            skyAccess = true,
            tickLimit = 20)
    public void stagingNeedsARealNearbyWorkerAndNeverOverlapsTheEarthworkFootprint(TestContext c) {
        ground(c);
        var world = c.getWorld();
        BlockPos anchor = c.getAbsolutePos(new BlockPos(25, 3, 22));
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), anchor, null, world.getTime());
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        colony.work.add(new BeaverEngineering.WorkTarget(
                anchor, BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState()));
        var data = BeaverEngineering.state(world);
        data.colonies.put(colony.id, colony);
        var worker = BeaverContent.BEAVER.create(world);
        try {
            for (int n = 0; n < 40 && colony.stockpile == null; n++)
                BeaverColonyPreparation.step(world, data, colony, 32);
            BlockPos store = colony.stockpile;
            c.assertTrue(store != null, "A clear ordinary bank provides a bounded staging location");
            c.assertTrue(
                    Math.abs(store.getX() - anchor.getX()) > 1 || Math.abs(store.getZ() - anchor.getZ()) > 1,
                    "The full three-by-three stockpile clearance avoids the actual works");
            worker.setColony(colony.id);
            worker.setPosition(Vec3d.ofCenter(store).add(10, 0, 0));
            c.assertFalse(
                    BeaverEngineering.prepareStockpile(world, colony.id, worker),
                    "Stockpile setup cannot occur remotely");
            worker.setPosition(Vec3d.ofCenter(store).add(2.2, 0, 0));
            c.assertTrue(
                    BeaverEngineering.prepareStockpile(world, colony.id, worker),
                    "A worker outside the pile collision can set up the physical staging block");
            c.assertTrue(
                    BeaverEngineering.stockpile(world, colony.id).equals(store)
                            && BeaverEngineering.depositTimber(world, colony.id, worker, 12) == 12,
                    "Only a real nearby owned pile accepts the gathered payload");
            worker.setPosition(Vec3d.ofCenter(store).add(10, 0, 0));
            c.assertTrue(
                    BeaverEngineering.depositTimber(world, colony.id, worker, 12) == 0
                            && BeaverEngineering.availableTimber(world, colony.id) == 12,
                    "A remote repeated deposit does not create extra wood");
            c.complete();
        } finally {
            worker.discard();
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_stockpile_moving",
            skyAccess = true,
            tickLimit = 20)
    public void breakingAndReplacingAStockpilePreservesItsTimberExactlyOnce(TestContext c) {
        ground(c);
        var world = c.getWorld();
        BlockPos store = c.getAbsolutePos(new BlockPos(14, 3, 15));
        var colony = colony(c, store.east(6), store, 123);
        var data = BeaverEngineering.state(world);
        try {
            c.assertTrue(
                    world.breakBlock(store, true), "The actual stockpile can be collected by normal block breaking");
            var dropped = world.getEntitiesByClass(ItemEntity.class, new Box(store).expand(2), e -> e.getStack()
                    .isOf(BeaverStructures.STOCKPILE.asItem()));
            c.assertTrue(
                    dropped.size() == 1 && dropped.getFirst().getStack().getCount() == 1,
                    "One broken store creates one movable stockpile item");
            ItemStack saved = dropped.getFirst().getStack().copy();
            dropped.getFirst().discard();
            c.assertTrue(
                    saved.get(DataComponentTypes.BLOCK_ENTITY_DATA) != null
                            && saved.get(DataComponentTypes.BLOCK_ENTITY_DATA)
                                            .copyNbt()
                                            .getInt("Timber")
                                    == 123,
                    "The actual dropped item carries its finite shared inventory");
            BlockPos destination = store.south(5);
            var player = c.createMockPlayer(net.minecraft.world.GameMode.SURVIVAL);
            player.setPosition(Vec3d.ofCenter(destination).add(3, 0, 0));
            player.setStackInHand(Hand.MAIN_HAND, saved);
            var used = saved.useOnBlock(new ItemUsageContext(
                    player,
                    Hand.MAIN_HAND,
                    new BlockHitResult(
                            Vec3d.ofCenter(destination.down()).add(0, .5, 0),
                            Direction.UP,
                            destination.down(),
                            false)));
            c.assertTrue(
                    used.isAccepted() && world.getBlockEntity(destination) instanceof BeaverStockpileBlockEntity,
                    "Normal item use places the collected stockpile");
            var pile = (BeaverStockpileBlockEntity) world.getBlockEntity(destination);
            c.assertTrue(
                    pile.timber() == 123 && world.getBlockState(destination).get(BeaverStockpileBlock.LEVEL) == 3,
                    "Replacement restores the count and overflowing model through the vanilla item placement path");
            c.assertTrue(
                    saved.isEmpty() && BeaverEngineering.availableTimber(world, colony.id) == 0,
                    "The consumed item and removed former pile cannot both provide the same timber");
            c.complete();
        } finally {
            data.colonies.remove(colony.id);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_stockpile_approach",
            skyAccess = true,
            tickLimit = 20)
    public void stagingRejectsAnIsolatedPillarButKeepsUnevenAndSafelyExcavatedApproaches(TestContext c) {
        ground(c);
        permissions();
        var world = c.getWorld();
        BlockPos store = c.getAbsolutePos(new BlockPos(16, 8, 20)), cut = store.east(2);
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), store.west(6), null, world.getTime());
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        var data = BeaverEngineering.state(world);
        data.colonies.put(colony.id, colony);
        try {
            world.setBlockState(store.down(), Blocks.DIRT.getDefaultState(), FLAGS);
            c.assertFalse(
                    BeaverColonyPreparation.validStockpileOrSite(world, colony, store),
                    "A dry pillar with no supported worker stand-off cannot reserve staging forever");
            // A single muddy ledge with a real descending soil approach is enough.
            // The surrounding three-by-three footprint deliberately has no flat floor.
            for (int step = 0; step <= 5; step++) {
                BlockPos top = store.add(2 + step, -1 - step, 0);
                for (int y = c.getAbsolutePos(new BlockPos(0, 3, 0)).getY(); y <= top.getY(); y++)
                    world.setBlockState(new BlockPos(top.getX(), y, top.getZ()), Blocks.DIRT.getDefaultState(), FLAGS);
                world.setBlockState(
                        top, step == 0 ? Blocks.MUD.getDefaultState() : Blocks.DIRT.getDefaultState(), FLAGS);
            }
            c.assertTrue(
                    BeaverColonyPreparation.validStockpileOrSite(world, colony, store),
                    "An uneven bank with a fractional-height mud ledge remains suitable");
            for (int y = 0; y < 4; y++) world.setBlockState(cut.up(y), Blocks.DIRT.getDefaultState(), FLAGS);
            c.assertFalse(
                    BeaverColonyPreparation.validStockpileOrSite(world, colony, store),
                    "A blocked ledge without an approved access cut is unsuitable");
            colony.work.add(new BeaverEngineering.WorkTarget(
                    cut, BeaverEngineering.WorkKind.EXCAVATE, Blocks.AIR.getDefaultState()));
            c.assertTrue(
                    BeaverColonyPreparation.validStockpileOrSite(world, colony, store),
                    "The leading approved soft-ground excavation can supply the missing stand-off");
            DENIED.add(cut);
            c.assertFalse(
                    BeaverColonyPreparation.validStockpileOrSite(world, colony, store),
                    "A protected excavation cannot be assumed to disappear");
            DENIED.remove(cut);
            world.setBlockState(cut.up(4), Blocks.BIRCH_LOG.getDefaultState(), FLAGS);
            c.assertFalse(
                    BeaverColonyPreparation.validStockpileOrSite(world, colony, store),
                    "Staging cannot rely on removing the support beneath a live trunk");
            for (int y = 0; y <= 4; y++) world.setBlockState(cut.up(y), Blocks.AIR.getDefaultState(), FLAGS);
            world.setBlockState(store, BeaverStructures.STOCKPILE.getDefaultState(), FLAGS);
            var pile = (BeaverStockpileBlockEntity) world.getBlockEntity(store);
            pile.deposit(17);
            DENIED.add(store);
            c.assertFalse(
                    BeaverColonyPreparation.validStockpileOrSite(world, colony, store),
                    "An unbound protected player pile cannot be selected for adoption");
            pile.bind(colony.id);
            colony.stockpile = store;
            BeaverColonyPreparation.step(world, data, colony, 32);
            c.assertTrue(
                    store.equals(colony.stockpile) && pile.timber() == 17,
                    "Later protection preserves an already owned physical pile and its exact inventory");
            c.complete();
        } finally {
            DENIED.remove(cut);
            DENIED.remove(store);
            data.colonies.remove(colony.id);
        }
    }
}
