package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.ItemEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/** Real pickup, finite personal supplies, physical delivery and exact save/death accounting. */
public final class BeaverConstructionInventoryGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private record Fixture(
            BeaverEntity worker,
            BeaverEngineeringState.Colony colony,
            BeaverStockpileBlockEntity pile,
            BlockPos store,
            BlockPos work) {}

    private static Fixture fixture(TestContext context, int jobs) {
        var world = context.getWorld();
        context.setTime(18000);
        world.resetWeather();
        for (int x = 5; x <= 42; x++)
            for (int z = 5; z <= 37; z++) {
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 2, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 3; y <= 8; y++)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
        BlockPos store = context.getAbsolutePos(new BlockPos(11, 3, 20)),
                work = context.getAbsolutePos(new BlockPos(29, 3, 18));
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), work, null, world.getTime());
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        colony.stockpile = store;
        colony.directionChosen = true;
        for (int n = 0; n < jobs; n++) {
            BlockPos target = work.add(n % 4, 0, n / 4);
            colony.work.add(new BeaverEngineering.WorkTarget(
                    target,
                    BeaverEngineering.WorkKind.DAM,
                    BeaverStructures.DAM.getDefaultState().with(BeaverDamBlock.SOLID, true)));
            colony.dam.add(target.asLong());
        }
        var data = BeaverEngineering.state(world);
        data.colonies.put(colony.id, colony);
        world.setBlockState(store, BeaverStructures.STOCKPILE.getDefaultState(), FLAGS);
        var pile = (BeaverStockpileBlockEntity) world.getBlockEntity(store);
        pile.bind(colony.id);
        pile.deposit(24);
        for (int n = 0; n < 100 && !BeaverColonyPreparation.ready(colony); n++)
            BeaverColonyPreparation.step(world, data, colony, 32);
        context.assertTrue(
                BeaverColonyPreparation.ready(colony), "The real fixture completes ordinary construction preparation");
        var worker = BeaverContent.BEAVER.create(world);
        worker.setColony(colony.id);
        worker.refreshPositionAndAngles(work.getX() + .5, work.getY(), work.getZ() - 2, 0, 0);
        return new Fixture(worker, colony, pile, store, work);
    }

    private static void besidePile(Fixture f) {
        f.worker.refreshPositionAndAngles(f.store.getX() + 2.7, f.store.getY(), f.store.getZ() + .5, 90, 0);
    }

    private static void cleanup(TestContext context, Fixture f) {
        f.worker.discard();
        BeaverEngineering.state(context.getWorld()).colonies.remove(f.colony.id);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_personal_inventory",
            skyAccess = true,
            tickLimit = 40)
    public void remoteWorkCannotSpendStockAndOnlyNearbyUnobstructedPickupTransfersTimber(TestContext context) {
        var f = fixture(context, 2);
        var world = context.getWorld();
        try {
            context.assertFalse(
                    BeaverEngineering.work(world, f.colony.id, f.worker),
                    "A worker beside a job cannot spend distant stockpile timber");
            context.assertTrue(
                    BeaverEngineering.collectConstructionTimber(world, f.colony.id, f.worker) == 0
                            && f.pile.timber() == 24
                            && f.worker.constructionTimber() == 0,
                    "Remote pickup transfers no stock and creates no carried wood");
            f.worker.refreshPositionAndAngles(f.store.getX() + 3.4, f.store.getY(), f.store.getZ() + .5, 90, 0);
            BlockPos wall = f.store.east(2);
            world.setBlockState(wall, Blocks.STONE.getDefaultState(), FLAGS);
            world.setBlockState(wall.up(), Blocks.STONE.getDefaultState(), FLAGS);
            context.assertTrue(
                    BeaverEngineering.collectConstructionTimber(world, f.colony.id, f.worker) == 0,
                    "Even a nearby animal cannot collect through a solid intervening wall");
            world.setBlockState(wall, Blocks.AIR.getDefaultState(), FLAGS);
            world.setBlockState(wall.up(), Blocks.AIR.getDefaultState(), FLAGS);
            besidePile(f);
            context.assertTrue(
                    BeaverEngineering.collectConstructionTimber(world, f.colony.id, f.worker) == 2
                            && f.pile.timber() == 22
                            && f.worker.constructionTimber() == 2
                            && f.worker.carryingBranch(),
                    "The physical handoff transfers exactly the two required units into the animal's visible inventory");
            f.worker.refreshPositionAndAngles(f.work.getX() + .5, f.work.getY(), f.work.getZ() - 2, 0, 0);
            context.assertTrue(
                    BeaverEngineering.work(world, f.colony.id, f.worker)
                            && f.pile.timber() == 22
                            && f.worker.constructionTimber() == 1
                            && world.getBlockState(f.work).isOf(BeaverStructures.DAM),
                    "Distant building consumes the held unit while the stockpile remains unchanged");
            world.setBlockState(f.work.east(), Blocks.OBSIDIAN.getDefaultState(), FLAGS);
            context.assertFalse(
                    BeaverEngineering.work(world, f.colony.id, f.worker),
                    "A protected replacement rejects the next job");
            context.assertTrue(
                    f.worker.constructionTimber() == 1 && f.pile.timber() == 22,
                    "Failed placement spends neither carried nor stored timber");
            System.out.println(
                    "RR_BEAVER_PERSONAL_STOCK remoteWithdrawal=false obstructedWithdrawal=false pickedUp=2 placed=1 held=1 stored=22");
            context.complete();
        } finally {
            cleanup(context, f);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_physical_supply_journey",
            skyAccess = true,
            tickLimit = 1000)
    public void autonomousBuilderWalksToThePileThenCarriesSuppliesBackWithoutRemoteDeductions(TestContext context) {
        var f = fixture(context, 4);
        var world = context.getWorld();
        Vec3d start = f.worker.getPos();
        context.assertTrue(world.spawnEntity(f.worker), "The autonomous production worker spawns in the actual world");
        int[] previous = {24}, pickups = {0};
        boolean[] sawCarryingAway = {false}, finished = {false};
        for (int t = 1; t < 1000; t++)
            context.runAtTick(t, () -> {
                if (finished[0]) return;
                int count = f.pile.timber();
                if (count < previous[0]) {
                    context.assertTrue(
                            f.worker.squaredDistanceTo(Vec3d.ofCenter(f.store)) < 9.5,
                            "Every decrease occurs beside the actual stockpile, never at the distant construction site");
                    pickups[0]++;
                }
                previous[0] = count;
                if (f.worker.constructionTimber() > 0 && f.worker.squaredDistanceTo(Vec3d.ofCenter(f.store)) > 16)
                    sawCarryingAway[0] = true;
            });
        context.runAtTick(
                5,
                () -> context.assertTrue(
                        f.pile.timber() == 24 && f.colony.workIndex == 0,
                        "A builder initially beside the distant dam has not teleported any timber into the job"));
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    f.colony.workIndex == 4 && f.pile.timber() == 20 && f.worker.constructionTimber() == 0,
                    "The worker obtains four real units and places all four planned blocks: pos=" + f.worker.getPos()
                            + ", activity=" + f.worker.activity() + ", held=" + f.worker.constructionTimber());
            context.assertTrue(
                    pickups[0] == 1 && sawCarryingAway[0],
                    "One visible bundle travels between the stockpile and the works");
            context.assertTrue(
                    f.worker.getPos().distanceTo(start) < 8,
                    "The worker returns to the construction side after visiting the far pile");
            for (int n = 0; n < 4; n++)
                context.assertTrue(
                        world.getBlockState(f.work.east(n)).isOf(BeaverStructures.DAM),
                        "All four blocks exist in the world");
            finished[0] = true;
            System.out.println("RR_BEAVER_PHYSICAL_SUPPLY pickups=1 placed=4 stock=20 carried=0 remoteDeductions=0");
            cleanup(context, f);
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_carried_supply_persistence",
            skyAccess = true,
            tickLimit = 40)
    public void personalCapacityDamageReloadAndDeathConserveEachTimberUnit(TestContext context) {
        var f = fixture(context, 10);
        var world = context.getWorld();
        BeaverEntity restored = null;
        try {
            besidePile(f);
            context.assertTrue(
                    BeaverEngineering.collectConstructionTimber(world, f.colony.id, f.worker) == 8
                            && BeaverEngineering.collectConstructionTimber(world, f.colony.id, f.worker) == 0,
                    "The personal inventory is bounded at eight and a repeated pickup cannot overfill it");
            context.assertTrue(
                    f.worker.damage(world.getDamageSources().generic(), 1) && f.worker.constructionTimber() == 8,
                    "Damage changes behavior while retaining all physical supplies");
            NbtCompound saved = new NbtCompound();
            f.worker.writeCustomDataToNbt(saved);
            restored = BeaverContent.BEAVER.create(world);
            restored.readCustomDataFromNbt(saved);
            restored.refreshPositionAndAngles(f.worker.getX(), f.worker.getY(), f.worker.getZ(), 0, 0);
            f.worker.discard();
            context.assertTrue(
                    restored.constructionTimber() == 8 && restored.carryingBranch() && f.pile.timber() == 16,
                    "Reload restores the same carried units without another stockpile withdrawal");
            context.assertTrue(world.spawnEntity(restored), "The saved worker resumes as one actual animal");
            BlockPos death = restored.getBlockPos();
            context.assertTrue(
                    restored.damage(world.getDamageSources().generic(), 100),
                    "Actual lethal damage invokes the normal death handoff");
            int recovered = 0;
            for (var item : world.getEntitiesByClass(
                    ItemEntity.class,
                    new Box(death).expand(4),
                    e -> e.isAlive() && e.getStack().isOf(BeaverStructures.STOCKPILE.asItem()))) {
                var component = item.getStack().get(DataComponentTypes.BLOCK_ENTITY_DATA);
                if (component != null) recovered += component.copyNbt().getInt("Timber");
                item.discard();
            }
            context.assertTrue(
                    recovered == 8 && restored.constructionTimber() == 0 && f.pile.timber() == 16,
                    "Death creates exactly one recoverable eight-unit bundle while shared timber stays at sixteen");
            context.assertTrue(
                    recovered + f.pile.timber() == 24,
                    "Carried plus stored timber is exactly conserved across pickup, damage, reload and death");
            System.out.println(
                    "RR_BEAVER_CARRIED_SUPPLIES capacity=8 damageRetained=true reloadRetained=true recovered=8 stock=16 conserved=24");
            context.complete();
        } finally {
            if (restored != null) restored.discard();
            cleanup(context, f);
        }
    }
}
