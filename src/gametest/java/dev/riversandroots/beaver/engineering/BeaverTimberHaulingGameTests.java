package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.beaver.GnawedLogBlock;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.ItemEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Real pickup, navigation, delivery and construction; pending loads survive interruption/reload. */
public final class BeaverTimberHaulingGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private record Fixture(
            BeaverEntity worker, BeaverEngineeringState.Colony colony, BlockPos tree, BlockPos dam, BlockPos pile) {}

    private static Fixture fixture(TestContext context, boolean full) {
        var world = context.getWorld();
        context.setTime(18000);
        world.resetWeather();
        for (int x = 5; x <= 43; x++)
            for (int z = 10; z <= 36; z++) {
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 1, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 2, z)), Blocks.GRASS_BLOCK.getDefaultState(), FLAGS);
                for (int y = 3; y <= 12; y++)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
        for (int x = 8; x <= 40; x++)
            for (int z = 27; z <= 30; z++)
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 2, z)), Blocks.WATER.getDefaultState(), FLAGS);
        BlockPos tree = context.getAbsolutePos(new BlockPos(34, 3, 22)),
                dam = context.getAbsolutePos(new BlockPos(13, 3, 24));
        for (int y = 0; y < 5; y++) world.setBlockState(tree.up(y), Blocks.OAK_LOG.getDefaultState(), FLAGS);
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                if (x != 0 || z != 0)
                    world.setBlockState(
                            tree.add(x, 4, z),
                            Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                            FLAGS);
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), dam, null, world.getTime());
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        colony.directionChosen = true;
        colony.work.add(new BeaverEngineering.WorkTarget(
                dam, BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState()));
        colony.dam.add(dam.asLong());
        BeaverEngineering.state(world).colonies.put(colony.id, colony);
        BlockPos pile = context.getAbsolutePos(new BlockPos(13, 3, 20));
        bindPile(context, colony, pile);
        if (full)
            for (int gnaw = 1; gnaw <= 4; gnaw++)
                context.assertTrue(
                        GnawedLogBlock.gnaw(world, tree), "The full-log fixture has four existing gnaw marks");
        var worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "The real beaver entity is registered");
        NbtCompound data = new NbtCompound();
        worker.writeCustomDataToNbt(data);
        data.putInt("Materials", 0);
        data.putInt("TreeCooldown", 10000);
        // Felled leaves drop sticks, saplings and apples, which are beaver food. Meals are covered by
        // BeaverMealsGameTests; here a randomly chosen four-portion meal and nap (one meal in four) would
        // otherwise stop the worker before it builds, failing these tests intermittently.
        data.putInt("MealSearchDelay", 2400);
        worker.readCustomDataFromNbt(data);
        worker.refreshPositionAndAngles(tree.getX() - 1.1, tree.getY(), tree.getZ() + .5, 90, 0);
        worker.setColony(colony.id);
        context.assertTrue(world.spawnEntity(worker), "The physical hauling worker is spawned");
        return new Fixture(worker, colony, tree, dam, pile);
    }

    private static void bindPile(TestContext context, BeaverEngineeringState.Colony colony, BlockPos pile) {
        var world = context.getWorld();
        colony.stockpile = pile;
        world.setBlockState(pile, BeaverStructures.STOCKPILE.getDefaultState(), FLAGS);
        context.assertTrue(
                world.getBlockEntity(pile) instanceof BeaverStockpileBlockEntity,
                "The shared pile owns its timber inventory");
        ((BeaverStockpileBlockEntity) world.getBlockEntity(pile)).bind(colony.id);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_branch_return",
            skyAccess = true,
            tickLimit = 1200)
    public void aGnawedBranchReturnsToTheDamBeforeItsWoodCanBeSpent(TestContext context) {
        var f = fixture(context, false);
        var worker = f.worker();
        var world = context.getWorld();
        context.assertTrue(worker.gnawNow(world, f.tree()), "Completing a real tree gnaw picks up one branch");
        context.assertTrue(
                worker.timberLoad() == BeaverEntity.BRANCH_TIMBER && worker.activity() == BeaverEntity.HAULING,
                "The actual synced state shows a proportional branch immediately after pickup");
        context.assertTrue(
                worker.materials() == 0 && worker.pendingTimberMaterials() == 12,
                "The gathered timber is pending until it reaches the colony");
        context.assertTrue(
                f.pile().equals(worker.timberDestination()), "The hauling destination is the real shared stockpile");
        context.assertFalse(
                worker.gnawNow(world, f.tree()), "A loaded worker cannot gnaw again and replace or duplicate its load");
        context.assertTrue(
                world.getBlockState(f.tree()).get(GnawedLogBlock.STAGE) == 1,
                "A rejected second pickup does not advance the tree's gnaw count");
        Vec3d start = worker.getPos();
        context.runAtTick(
                5,
                () -> context.assertTrue(
                        worker.haulingTimber() && worker.materials() == 0 && f.colony().workIndex == 0,
                        "An across-bank delivery cannot be completed or spent remotely"));
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    f.colony().workIndex == 1 && world.getBlockState(f.dam()).isOf(BeaverStructures.DAM),
                    "The same worker must return and actually place its dam timber: position=" + worker.getPos()
                            + ", activity=" + worker.activity() + ", pending=" + worker.pendingTimberMaterials());
            context.assertTrue(
                    !worker.haulingTimber()
                            && worker.pendingTimberMaterials() == 0
                            && worker.materials() == 0
                            && BeaverEngineering.availableTimber(world, f.colony().id) == 11
                            && !worker.carryingBranch(),
                    "One shared deposit credits the payload, construction consumes one unit, and the worker clears its carried log");
            context.assertTrue(
                    worker.getPos().squaredDistanceTo(start) > 15 * 15
                            && worker.squaredDistanceTo(Vec3d.ofCenter(f.dam())) < 9,
                    "Production navigation physically moves the worker more than fifteen blocks back to the dam");
            System.out.println("RR_BEAVER_HAUL_RETURN kind=branch moved="
                    + Math.sqrt(worker.getPos().squaredDistanceTo(start)) + " available="
                    + BeaverEngineering.availableTimber(world, f.colony().id) + " pending="
                    + worker.pendingTimberMaterials() + " realDam=true");
            worker.discard();
            BeaverEngineering.state(world).colonies.remove(f.colony().id);
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_log_return_reload",
            skyAccess = true,
            tickLimit = 1800)
    public void aFullTimberLoadSurvivesHurtAndReloadThenReturnsAndDepositsExactlyOnce(TestContext context) {
        var f = fixture(context, true);
        var world = context.getWorld();
        var original = f.worker();
        context.assertTrue(original.gnawNow(world, f.tree()), "The fifth actual gnaw fells the four-times-gnawed tree");
        context.assertTrue(
                original.draggingTimber()
                        && original.activity() == BeaverEntity.DRAGGING
                        && original.pendingTimberMaterials() == 24,
                "The full timber is represented by its own tracked state and larger undelivered payload");
        context.assertTrue(original.damage(world.getDamageSources().generic(), 1), "Actual damage interrupts hauling");
        context.assertTrue(
                original.draggingTimber() && original.activity() == BeaverEntity.FLEEING && original.materials() == 0,
                "Retreat changes the pose while retaining the full timber and withholding its stock");
        NbtCompound saved = new NbtCompound();
        original.writeCustomDataToNbt(saved);
        var restored = BeaverContent.BEAVER.create(world);
        context.assertTrue(restored != null, "Reload can recreate the registered beaver");
        restored.readCustomDataFromNbt(saved);
        restored.refreshPositionAndAngles(original.getX(), original.getY(), original.getZ(), original.getYaw(), 0);
        original.discard();
        context.assertTrue(world.spawnEntity(restored), "Only the reloaded worker remains in the world");
        context.assertTrue(
                restored.colonyId().equals(f.colony().id)
                        && restored.draggingTimber()
                        && restored.pendingTimberMaterials() == 24
                        && restored.materials() == 0
                        && f.pile().equals(restored.timberDestination()),
                "Entity NBT retains colony, full-size load, exact uncredited materials and real home destination");
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    f.colony().workIndex == 1 && world.getBlockState(f.dam()).isOf(BeaverStructures.DAM),
                    "After its retreat the reloaded worker must drag its load home and construct the dam: position="
                            + restored.getPos() + ", activity=" + restored.activity());
            context.assertTrue(
                    !restored.haulingTimber()
                            && restored.pendingTimberMaterials() == 0
                            && restored.materials() == 0
                            && BeaverEngineering.availableTimber(world, f.colony().id) == 23
                            && !restored.carryingBranch(),
                    "Reloading or interruption cannot credit the same full timber twice");
            NbtCompound delivered = new NbtCompound();
            restored.writeCustomDataToNbt(delivered);
            var check = BeaverContent.BEAVER.create(world);
            check.readCustomDataFromNbt(delivered);
            context.assertTrue(
                    !check.haulingTimber() && check.pendingTimberMaterials() == 0 && check.materials() == 0,
                    "A subsequent save after delivery has no pending timber to replay");
            System.out.println("RR_BEAVER_HAUL_RETURN kind=full retainedOnHurt=true reload=true available="
                    + BeaverEngineering.availableTimber(world, f.colony().id) + " pending=0 realDam=true");
            restored.discard();
            check.discard();
            BeaverEngineering.state(world).colonies.remove(f.colony().id);
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_haul_compatibility", tickLimit = 20)
    public void oldEntitySavesDoNotInventTimberAndInvalidEmptyPayloadsAreDiscarded(TestContext context) {
        var worker = BeaverContent.BEAVER.create(context.getWorld());
        context.assertTrue(worker != null, "The old-save fixture creates a beaver");
        NbtCompound old = new NbtCompound();
        old.putInt("Materials", 12);
        worker.readCustomDataFromNbt(old);
        context.assertTrue(
                worker.materials() == 12 && !worker.haulingTimber() && worker.pendingTimberMaterials() == 0,
                "Old private timber is held only for later physical migration; reading an old save cannot manufacture a second pending payload");
        old.putInt("TimberLoad", BeaverEntity.FULL_TIMBER);
        old.putInt("TimberMaterials", 0);
        old.putLong("TimberDestination", 0L);
        worker.readCustomDataFromNbt(old);
        context.assertTrue(
                !worker.haulingTimber() && worker.timberDestination() == null,
                "An empty or malformed payload cannot trap a worker in the hauling state");
        worker.discard();
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_haul_relocated_home",
            skyAccess = true,
            tickLimit = 1200)
    public void aSavedLoadRejectsItsOldDestinationAfterTheColonyCommitsAnotherSite(TestContext context) {
        var f = fixture(context, false);
        var world = context.getWorld();
        var original = f.worker();
        context.assertTrue(
                original.gnawNow(world, f.tree()),
                "The relocation fixture starts with a real gnawed branch and planned home");
        NbtCompound saved = new NbtCompound();
        original.writeCustomDataToNbt(saved);
        original.discard();
        BlockPos newDam = context.getAbsolutePos(new BlockPos(35, 3, 25)),
                newPile = context.getAbsolutePos(new BlockPos(34, 3, 18));
        world.setBlockState(f.pile(), Blocks.AIR.getDefaultState(), FLAGS);
        bindPile(context, f.colony(), newPile);
        var colony = f.colony();
        colony.anchor = newDam;
        colony.lodge = newDam;
        colony.dam.clear();
        colony.dam.add(newDam.asLong());
        colony.work.clear();
        colony.workIndex = 0;
        colony.work.add(new BeaverEngineering.WorkTarget(
                newDam, BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState()));
        var worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "A saved carrier can resume after a changed plan");
        worker.readCustomDataFromNbt(saved);
        // The old destination is already within reach on reload. A coordinate-only
        // deposit would credit this load before the beaver ever visits its new home.
        worker.refreshPositionAndAngles(
                f.pile().getX() + 1.5, f.pile().getY(), f.pile().getZ() + .5, 0, 0);
        world.spawnEntity(worker);
        context.assertFalse(
                f.pile().equals(BeaverEngineering.stockpile(world, colony.id)),
                "The discarded pile is no longer an authorised timber destination");
        context.runAtTick(
                5,
                () -> context.assertTrue(
                        worker.materials() == 0
                                && worker.pendingTimberMaterials() == 12
                                && newPile.equals(worker.timberDestination()),
                        "The live layout replaces the stale saved destination before any delivery credit"));
        context.runAtTick(
                25,
                () -> context.assertTrue(
                        worker.materials() == 0 && worker.haulingTimber(),
                        "Spending a deposit interval near the obsolete site cannot manufacture delivered timber"));
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    colony.workIndex == 1 && world.getBlockState(newDam).isOf(BeaverStructures.DAM),
                    "The saved worker actually reaches and builds at the newly committed site");
            context.assertTrue(
                    BeaverEngineering.availableTimber(world, colony.id) == 11
                            && worker.materials() == 0
                            && !worker.haulingTimber()
                            && world.getBlockState(f.dam()).isAir(),
                    "Only the new site receives the one delivery; the discarded site remains untouched");
            System.out.println(
                    "RR_BEAVER_HAUL_RELOCATED staleDestinationRejected=true newSiteBuilt=true savedPayloadCreditedOnce=true");
            worker.discard();
            BeaverEngineering.state(world).colonies.remove(colony.id);
        });
    }

    private static void replaceWork(BeaverEngineeringState.Colony colony, BlockPos target) {
        colony.anchor = target;
        colony.lodge = target;
        colony.work.clear();
        colony.workIndex = 0;
        colony.dam.clear();
        colony.work.add(new BeaverEngineering.WorkTarget(
                target, BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState()));
        colony.dam.add(target.asLong());
    }

    private static void rootedTree(TestContext context, BlockPos root, Block log) {
        var world = context.getWorld();
        world.setBlockState(root.down(), Blocks.DIRT.getDefaultState(), FLAGS);
        for (int y = 0; y < 5; y++) world.setBlockState(root.up(y), log.getDefaultState(), FLAGS);
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                if (x != 0 || z != 0)
                    world.setBlockState(
                            root.add(x, 4, z),
                            Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                            FLAGS);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_mud_corner_ascent",
            skyAccess = true,
            tickLimit = 1600)
    public void loadedWorkerClimbsTheActualMudLedgeBesideATree(TestContext context) {
        var f = fixture(context, false);
        var world = context.getWorld();
        var worker = f.worker();
        world.setBlockState(f.pile(), Blocks.AIR.getDefaultState(), FLAGS);
        for (int x = 5; x <= 20; x++)
            for (int z = 10; z <= 36; z++)
                world.setBlockState(context.getAbsolutePos(new BlockPos(x, 3, z)), Blocks.MUD.getDefaultState(), FLAGS);
        BlockPos pile = context.getAbsolutePos(new BlockPos(13, 4, 20)),
                dam = context.getAbsolutePos(new BlockPos(13, 4, 24));
        bindPile(context, f.colony(), pile);
        replaceWork(f.colony(), dam);
        BlockPos tree = context.getAbsolutePos(new BlockPos(21, 3, 21));
        rootedTree(context, tree, Blocks.BIRCH_LOG);
        worker.refreshPositionAndAngles(tree.getX() + .5, tree.getY(), tree.getZ() - .9, 90, 0);
        context.assertTrue(
                worker.gnawNow(world, tree), "The corner fixture starts with a real branch from the adjacent birch");
        Vec3d start = worker.getPos();
        BlockPos lip = context.getAbsolutePos(new BlockPos(20, 3, 20));
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    f.colony().workIndex == 1 && world.getBlockState(dam).isOf(BeaverStructures.DAM),
                    "The loaded worker climbs the 7/8 mud bank and builds beyond it: position=" + worker.getPos()
                            + ", activity=" + worker.activity());
            context.assertTrue(
                    worker.getY() > start.y + .75
                            && worker.getX()
                                    < context.getAbsolutePos(new BlockPos(20, 0, 0))
                                            .getX(),
                    "Real movement reaches the raised bank instead of pressing against the mud corner");
            context.assertTrue(
                    world.getBlockState(lip).isOf(Blocks.MUD)
                            && world.getBlockState(tree).isOf(BeaverContent.GNAWED_LOG),
                    "The bank and adjacent tree remain intact while the worker routes around their collision");
            context.assertTrue(
                    !worker.carryingBranch()
                            && !worker.haulingTimber()
                            && BeaverEngineering.availableTimber(world, f.colony().id) == 11,
                    "A bank ascent still performs exactly one shared deposit and clears the mouth model");
            System.out.println(
                    "RR_BEAVER_NAV mudCorner=true actualAscent=" + (worker.getY() - start.y) + " depositedOnce=true");
            worker.discard();
            BeaverEngineering.state(world).colonies.remove(f.colony().id);
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_two_workers_deep_steps",
            skyAccess = true,
            tickLimit = 2400)
    public void twoLoadedWorkersLeaveADeepSteppedBasinAndUseDifferentStockpileApproaches(TestContext context) {
        var f = fixture(context, false);
        var world = context.getWorld();
        var first = f.worker();
        world.setBlockState(f.pile(), Blocks.AIR.getDefaultState(), FLAGS);
        for (int x = 5; x <= 43; x++)
            for (int z = 10; z <= 36; z++) {
                int floor = x <= 19 ? 5 : x <= 23 ? 4 : x <= 27 ? 3 : 1;
                for (int y = 1; y <= 5; y++) {
                    Block block = y <= floor ? (y == floor ? Blocks.MUD : Blocks.DIRT) : Blocks.WATER;
                    world.setBlockState(context.getAbsolutePos(new BlockPos(x, y, z)), block.getDefaultState(), FLAGS);
                }
            }
        BlockPos pile = context.getAbsolutePos(new BlockPos(13, 6, 20)),
                dam = context.getAbsolutePos(new BlockPos(13, 6, 24));
        bindPile(context, f.colony(), pile);
        replaceWork(f.colony(), dam);
        rootedTree(context, f.tree(), Blocks.OAK_LOG);
        first.refreshPositionAndAngles(
                f.tree().getX() - 1.1, f.tree().getY(), f.tree().getZ() + .1, 90, 0);
        context.assertTrue(first.gnawNow(world, f.tree()), "The first submerged worker has a real branch");
        var second = BeaverContent.BEAVER.create(world);
        context.assertTrue(second != null, "The second worker is registered");
        NbtCompound data = new NbtCompound();
        data.putInt("TreeCooldown", 10000);
        second.readCustomDataFromNbt(data);
        second.setColony(f.colony().id);
        second.refreshPositionAndAngles(
                f.tree().getX() - 1.1, f.tree().getY(), f.tree().getZ() + 1.1, 90, 0);
        world.spawnEntity(second);
        context.assertTrue(
                second.gnawNow(world, f.tree()),
                "The neighbouring worker independently gathers the second small branch");
        Vec3d firstStart = first.getPos(), secondStart = second.getPos();
        context.runAtTick(
                5,
                () -> context.assertTrue(
                        first.haulingTimber()
                                && second.haulingTimber()
                                && BeaverEngineering.availableTimber(world, f.colony().id) == 0,
                        "Neither underwater load is credited remotely"));
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    f.colony().workIndex == 1 && world.getBlockState(dam).isOf(BeaverStructures.DAM),
                    "The colony builds after its actual workers climb out of the deep steps: first=" + first.getPos()
                            + ", second=" + second.getPos());
            context.assertTrue(
                    !first.haulingTimber()
                            && !second.haulingTimber()
                            && BeaverEngineering.availableTimber(world, f.colony().id) == 23,
                    "Both workers physically deposit their twelve-unit loads, with one shared unit spent");
            context.assertTrue(
                    first.getPos().squaredDistanceTo(firstStart) > 12 * 12
                            && second.getPos().squaredDistanceTo(secondStart) > 12 * 12,
                    "Both original animals travel across the basin instead of being replaced or moved by the test");
            context.assertTrue(
                    first.isAlive() && second.isAlive() && !first.carryingBranch() && !second.carryingBranch(),
                    "Workers survive the ascent and return to their ordinary model after delivery");
            System.out.println("RR_BEAVER_NAV deepSteppedWater=true workers=2 bothDeposited=true sharedTimber=23");
            first.discard();
            second.discard();
            BeaverEngineering.state(world).colonies.remove(f.colony().id);
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_repath_changed_bank",
            skyAccess = true,
            tickLimit = 1600)
    public void aLoadedWorkerRepathsWhenTheBankChangesWithoutBreakingTheBarrier(TestContext context) {
        var f = fixture(context, false);
        var world = context.getWorld();
        var worker = f.worker();
        context.assertTrue(worker.gnawNow(world, f.tree()), "A real branch begins its ordinary return route");
        BlockPos barrier = context.getAbsolutePos(new BlockPos(25, 3, 21));
        context.runAtTick(15, () -> {
            for (int z = -4; z <= 4; z++)
                for (int y = 0; y < 2; y++)
                    world.setBlockState(barrier.add(0, y, z), Blocks.COBBLESTONE.getDefaultState(), FLAGS);
        });
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    f.colony().workIndex == 1 && world.getBlockState(f.dam()).isOf(BeaverStructures.DAM),
                    "The live worker finds an alternate bank route after its old route closes: position="
                            + worker.getPos() + ", activity=" + worker.activity());
            for (int z = -4; z <= 4; z++)
                for (int y = 0; y < 2; y++)
                    context.assertTrue(
                            world.getBlockState(barrier.add(0, y, z)).isOf(Blocks.COBBLESTONE),
                            "Navigation leaves every high-resistance barrier block intact");
            context.assertTrue(
                    !worker.haulingTimber()
                            && !worker.carryingBranch()
                            && BeaverEngineering.availableTimber(world, f.colony().id) == 11,
                    "A blocked route cannot lose or duplicate the carried payload");
            System.out.println("RR_BEAVER_NAV changedGeometry=true protectedBarrierIntact=true actualDelivery=true");
            worker.discard();
            BeaverEngineering.state(world).colonies.remove(f.colony().id);
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_five_gnaws_actual_cycle",
            skyAccess = true,
            tickLimit = 15000)
    public void fourSmallBranchesAreDepositedBeforeTheFifthGnawFellsAndHaulsTheWholeTree(TestContext context) {
        var f = fixture(context, false);
        var world = context.getWorld();
        var worker = f.worker();
        // Moving the planned work onto this live tree makes it a required clearance
        // tree. The ordinary AI must repeatedly return, gnaw and deposit all five loads.
        replaceWork(f.colony(), f.tree());
        // The fallen tree now supplies real snacks: allow the original 6,000-tick
        // work budget, one maximum 6,000-tick nap, and bounded chewing/shore trips.
        // Every construction/material assertion below remains unchanged.
        boolean[] small = new boolean[4], full = {false};
        int[] mealTicks = {0};
        boolean[] slept = {false};
        context.runAtEveryTick(() -> {
            if (worker.activity() >= BeaverEntity.FORAGING && worker.activity() <= BeaverEntity.SLEEPING)
                mealTicks[0]++;
            slept[0] |= worker.isMealSleeping();
            var trunk = world.getBlockState(f.tree());
            if (trunk.isOf(BeaverContent.GNAWED_LOG) && worker.haulingTimber()) {
                int stage = trunk.get(GnawedLogBlock.STAGE);
                context.assertTrue(
                        worker.timberLoad() == BeaverEntity.BRANCH_TIMBER,
                        "Gnaw " + stage + " always yields the proportional small log");
                small[stage - 1] = true;
                context.assertTrue(
                        f.colony().workIndex == 0, "No construction can replace a tree before its fifth gnaw");
            }
            if (worker.draggingTimber()) {
                full[0] = true;
                context.assertFalse(
                        trunk.isOf(BeaverContent.GNAWED_LOG) || trunk.isOf(Blocks.OAK_LOG),
                        "The full log appears only after successful physical tree felling");
            }
        });
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    f.colony().workIndex == 1 && world.getBlockState(f.tree()).isOf(BeaverStructures.DAM),
                    "The real worker clears the whole tree, deposits its loads, then constructs the planned block: position="
                            + worker.getPos() + ", activity=" + worker.activity());
            for (int gnaw = 0; gnaw < 4; gnaw++)
                context.assertTrue(small[gnaw], "The actual AI visibly carried small branch " + (gnaw + 1));
            context.assertTrue(
                    full[0] && !worker.haulingTimber() && !worker.carryingBranch(),
                    "The fifth full log returns to the stockpile and the model clears afterward");
            context.assertTrue(
                    BeaverEngineering.availableTimber(world, f.colony().id) == 71,
                    "Four twelve-unit branches and one twenty-four-unit tree are deposited once, then one unit is spent");
            System.out.println(
                    "RR_BEAVER_FIVE_GNAWS smallLoads=4 fullLoads=1 actualTreeFelled=true sharedTimber=71 constructionAfterClearance=true mealTicks="
                            + mealTicks[0] + " slept=" + slept[0]);
            worker.discard();
            BeaverEngineering.state(world).colonies.remove(f.colony().id);
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_framed_dam_navigation",
            skyAccess = true,
            tickLimit = 2000)
    public void aLoadedBeaverPhysicallySwimsThroughTheFramedTwoByOneOpening(TestContext context) {
        var f = fixture(context, false);
        var world = context.getWorld();
        var worker = f.worker();
        // A bounded submerged channel has a sealed far end and a solid roof. Its
        // only route home passes through the actual 0.75-high framed aperture.
        for (int x = 17; x <= 39; x++)
            for (int z = 19; z <= 24; z++) {
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 2, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 3; y <= 6; y++) {
                    boolean wall = z == 19 || z == 24 || x == 39 || y == 6;
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)),
                            (wall ? Blocks.OBSIDIAN : Blocks.WATER).getDefaultState(),
                            FLAGS);
                }
            }
        rootedTree(context, f.tree(), Blocks.OAK_LOG);
        BlockPos dam = context.getAbsolutePos(new BlockPos(25, 4, 21));
        var aperture = new BeaverDamLayout.Aperture(0, dam.getY(), 2, 1);
        for (int z = 20; z <= 23; z++)
            for (int y = 3; y <= 5; y++) {
                BlockPos pos = context.getAbsolutePos(new BlockPos(25, y, z));
                var state = y == 4 && (z == 21 || z == 22)
                        ? BeaverDamLayout.openingState(Direction.EAST, aperture, z - 21, pos.getY())
                        : BeaverDamLayout.solidState(true);
                world.setBlockState(pos, state, FLAGS);
            }
        worker.refreshPositionAndAngles(
                f.tree().getX() - 1.1, f.tree().getY(), f.tree().getZ() + .5, 90, 0);
        context.assertTrue(worker.gnawNow(world, f.tree()), "The swimmer starts with an actual proportional branch");
        boolean[] passed = {false};
        for (int at : new int[] {100, 500, 1500})
            context.runAtTick(
                    at,
                    () -> System.out.println(
                            "RR_BEAVER_APERTURE_PROGRESS tick=" + at + " " + navigationDetail(worker, dam)));
        context.runAtEveryTick(() -> {
            if (worker.getX() > dam.getX() + .1 && worker.getX() < dam.getX() + .9) {
                context.assertTrue(
                        worker.getY() > dam.getY() + .10 && worker.getY() < dam.getY() + .30,
                        "The live animal fits between the lower and upper perimeter logs, without crossing solid dam timber");
                passed[0] = true;
            }
        });
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    passed[0]
                            && f.colony().workIndex == 1
                            && world.getBlockState(f.dam()).isOf(BeaverStructures.DAM),
                    "Production amphibious navigation physically crosses the 2x1 hole and then builds at home: "
                            + navigationDetail(worker, dam));
            context.assertTrue(
                    BeaverEngineering.availableTimber(world, f.colony().id) == 11 && !worker.haulingTimber(),
                    "The submerged trip deposits its one branch at the shared stockpile");
            context.assertTrue(
                    world.getBlockState(dam.down()).isOf(BeaverStructures.DAM)
                            && world.getBlockState(dam.up()).isOf(BeaverStructures.DAM),
                    "Solid timber above and below the opening stays intact");
            System.out.println("RR_BEAVER_NAV framedTwoByOne=true actualSwimThrough=true solidDamIntact=true");
            worker.discard();
            BeaverEngineering.state(world).colonies.remove(f.colony().id);
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_loaded_roof_surfacing",
            skyAccess = true,
            tickLimit = 2000)
    public void aLowAirLoadedWorkerLeavesTheRoofBreathesAndResumesDelivery(TestContext context) {
        var f = fixture(context, false);
        var world = context.getWorld();
        var worker = f.worker();
        // Deep water under a real roof cannot be solved by targeting air directly
        // above the animal. It must swim sideways to an exposed column, then rise.
        for (int x = 18; x <= 40; x++)
            for (int z = 16; z <= 28; z++) {
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 1, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 2; y <= 5; y++)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)), Blocks.WATER.getDefaultState(), FLAGS);
            }
        for (int x = 30; x <= 37; x++)
            for (int z = 19; z <= 25; z++)
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 6, z)), Blocks.OBSIDIAN.getDefaultState(), FLAGS);
        rootedTree(context, f.tree(), Blocks.OAK_LOG);
        worker.refreshPositionAndAngles(
                f.tree().getX() - 1.1, f.tree().getY(), f.tree().getZ() + .5, 90, 0);
        context.assertTrue(
                worker.getAir() == worker.getMaxAir(), "A newly spawned beaver starts with its actual lung capacity");
        context.assertTrue(worker.gnawNow(world, f.tree()), "The submerged worker holds a real newly gnawed branch");
        worker.setAir(120);
        float health = worker.getHealth();
        BlockPos roof = context.getAbsolutePos(new BlockPos(32, 6, 22));
        boolean[] submerged = {false}, breathing = {false}, refilled = {false};
        int[] lowestAir = {worker.getAir()};
        for (int at : new int[] {100, 300, 900})
            context.runAtTick(
                    at,
                    () -> System.out.println("RR_BEAVER_BREATH_PROGRESS tick=" + at + " health=" + worker.getHealth()
                            + " air=" + worker.getAir() + " submerged=" + worker.isSubmergedInWater() + " "
                            + navigationDetail(worker, roof)));
        context.runAtEveryTick(() -> {
            if (worker.isRemoved()) return;
            lowestAir[0] = Math.min(lowestAir[0], worker.getAir());
            submerged[0] |= worker.isSubmergedInWater();
            context.assertTrue(
                    worker.isAlive() && worker.getHealth() == health,
                    "Low-air recovery must physically surface before taking damage: air=" + worker.getAir()
                            + ", position=" + worker.getPos() + ", damage=" + worker.getRecentDamageSource());
            if (submerged[0] && !worker.isSubmergedInWater() && worker.isTouchingWater()) {
                breathing[0] = true;
                if (!refilled[0] && worker.getAir() >= worker.getMaxAir() - 20) {
                    refilled[0] = true;
                    context.assertTrue(
                            worker.haulingTimber() && worker.pendingTimberMaterials() == 12,
                            "A full natural breath retains the exact undelivered branch while work is paused");
                }
            }
        });
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    refilled[0]
                            && breathing[0]
                            && f.colony().workIndex == 1
                            && world.getBlockState(f.dam()).isOf(BeaverStructures.DAM),
                    "The loaded animal must leave the roof, refill its lungs, then physically return and build: air="
                            + worker.getAir() + ", " + navigationDetail(worker, roof));
            context.assertTrue(
                    worker.isAlive()
                            && worker.getHealth() == health
                            && !worker.haulingTimber()
                            && !worker.carryingBranch()
                            && worker.pendingTimberMaterials() == 0
                            && BeaverEngineering.availableTimber(world, f.colony().id) == 11,
                    "Breathing neither loses nor duplicates wood and the surviving animal resumes ordinary construction");
            context.assertTrue(
                    world.getBlockState(roof).isOf(Blocks.OBSIDIAN),
                    "Surfacing never removes the overhead obstruction");
            System.out.println("RR_BEAVER_BREATH loadedRoofEscape=true naturalFullBreath=true lowestAir=" + lowestAir[0]
                    + " health=" + worker.getHealth() + " deliveredOnce=true resumedConstruction=true");
            worker.discard();
            BeaverEngineering.state(world).colonies.remove(f.colony().id);
        });
    }

    private static String navigationDetail(BeaverEntity worker, BlockPos origin) {
        var navigation = worker.getNavigation();
        var path = navigation.getCurrentPath();
        var control = worker.getMoveControl();
        return "position=" + worker.getPos().subtract(Vec3d.of(origin)) + ", activity=" + worker.activity()
                + ", health=" + worker.getHealth() + ", air=" + worker.getAir() + ", velocity=" + worker.getVelocity()
                + ", collision=" + worker.horizontalCollision + ", idle=" + navigation.isIdle()
                + ", control="
                + new Vec3d(control.getTargetX(), control.getTargetY(), control.getTargetZ()).subtract(Vec3d.of(origin))
                + ", destination="
                + (worker.destination() == null ? "none" : worker.destination().subtract(origin))
                + ", path="
                + (path == null
                        ? "none"
                        : path.reachesTarget() + "/" + path.getLength() + "/"
                                + (path.isFinished()
                                        ? "done"
                                        : path.getCurrentNodePos().subtract(origin)))
                + ", holeType=" + navigation.getNodeMaker().getDefaultNodeType(worker, origin)
                + ", hole=" + worker.getWorld().getBlockState(origin);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_stockpile_saturation",
            skyAccess = true,
            tickLimit = 1600)
    public void saturatedStoresConserveSurplusAndLetAnActualCarrierResumeConstruction(TestContext context) {
        var f = fixture(context, false);
        var world = context.getWorld();
        var worker = f.worker();
        int capacity = BeaverStockpileBlockEntity.CAPACITY;
        var nearFull = (BeaverStockpileBlockEntity) world.getBlockEntity(f.pile());
        context.assertTrue(
                nearFull.deposit(capacity - 5) == capacity - 5,
                "The first pile has exactly five free units before a real delivery");

        // The second, separate store exercises zero remaining capacity through
        // the same public physical-delivery boundary, with a nearby live worker.
        BlockPos fullPos = context.getAbsolutePos(new BlockPos(37, 3, 15));
        var other = new BeaverEngineeringState.Colony(UUID.randomUUID(), fullPos, null, world.getTime());
        other.phase = BeaverEngineeringState.Phase.ABANDONED;
        BeaverEngineering.state(world).colonies.put(other.id, other);
        bindPile(context, other, fullPos);
        var full = (BeaverStockpileBlockEntity) world.getBlockEntity(fullPos);
        full.deposit(capacity);
        var nearby = BeaverContent.BEAVER.create(world);
        context.assertTrue(nearby != null, "The full-store delivery has a real physical worker");
        nearby.setColony(other.id);
        nearby.refreshPositionAndAngles(fullPos.getX() + 2.5, fullPos.getY(), fullPos.getZ() + .5, 90, 0);
        context.assertTrue(
                BeaverEngineering.depositTimber(world, other.id, nearby, 24) == 24,
                "A full pile accepts the handoff only after all twenty-four surplus units become a recoverable item");
        context.assertTrue(
                full.timber() == capacity && spilledTimber(context, fullPos) == 24,
                "A completely full store preserves its inventory and all delivered surplus exactly");
        nearby.discard();

        context.assertTrue(worker.gnawNow(world, f.tree()), "The active worker picks up a real twelve-unit branch");
        context.assertTrue(
                worker.pendingTimberMaterials() == 12 && nearFull.timber() == capacity - 5,
                "Capacity does not credit the actual load before the worker physically returns");
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    f.colony().workIndex == 1 && world.getBlockState(f.dam()).isOf(BeaverStructures.DAM),
                    "The returning animal finishes delivery despite saturation and resumes real construction: "
                            + navigationDetail(worker, f.pile()));
            context.assertTrue(
                    !worker.haulingTimber()
                            && !worker.carryingBranch()
                            && worker.pendingTimberMaterials() == 0
                            && worker.materials() == 0,
                    "A successful surplus handoff clears every carried-load state rather than trapping the worker at its pile");
            int partialSpill = spilledTimber(context, f.pile()), fullSpill = spilledTimber(context, fullPos);
            context.assertTrue(
                    nearFull.timber() == capacity - 1
                            && partialSpill == 7
                            && full.timber() == capacity
                            && fullSpill == 24,
                    "Five branch units fill the first pile, seven spill, one is spent; the second store spills all twenty-four");
            long initial = 2L * capacity - 5, delivered = 12 + 24, constructionSpent = 1;
            context.assertTrue(
                    (long) nearFull.timber() + full.timber() + partialSpill + fullSpill + constructionSpent
                            == initial + delivered,
                    "Stored units plus recoverable surplus plus actual construction equal the exact starting timber and both deliveries");
            System.out.println(
                    "RR_BEAVER_STOCKPILE_SATURATION partialSpill=7 fullSpill=24 totalConserved=true actualCarrierReleased=true realConstruction=true");
            worker.discard();
            BeaverEngineering.state(world).colonies.remove(f.colony().id);
            BeaverEngineering.state(world).colonies.remove(other.id);
        });
    }

    private static int spilledTimber(TestContext context, BlockPos pile) {
        int total = 0;
        for (var item : context.getWorld()
                .getEntitiesByClass(
                        ItemEntity.class,
                        new net.minecraft.util.math.Box(pile).expand(4),
                        e -> e.isAlive() && e.getStack().isOf(BeaverStructures.STOCKPILE.asItem()))) {
            var stack = item.getStack();
            var component = stack.get(DataComponentTypes.BLOCK_ENTITY_DATA);
            context.assertTrue(
                    stack.getCount() == 1 && stack.getMaxCount() == 1 && component != null,
                    "Overflow is a single recoverable inventory-bearing stockpile item");
            var payload = component.copyNbt();
            context.assertTrue(
                    !payload.contains("Colony") && payload.getInt("Timber") > 0,
                    "The surplus item retains its timber without carrying a stale colony binding");
            total += payload.getInt("Timber");
        }
        return total;
    }
}
