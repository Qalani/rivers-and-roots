package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.beaver.GnawedLogBlock;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.state.property.Properties;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Real movement, timber accounting and recovery beside tall walls; no scripted worker movement after setup. */
public final class BeaverRouteRecoveryGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private record Fixture(BeaverEngineeringState.Colony colony, BlockPos tree, BlockPos dam, BlockPos pile) {}

    private static Fixture fixture(TestContext context, BlockPos relativeTree) {
        var world = context.getWorld();
        context.setTime(18000);
        world.resetWeather();
        for (int x = 5; x <= 43; x++)
            for (int z = 5; z <= 43; z++) {
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 1, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 2, z)), Blocks.GRASS_BLOCK.getDefaultState(), FLAGS);
                for (int y = 3; y <= 10; y++)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
        BlockPos tree = context.getAbsolutePos(relativeTree), dam = context.getAbsolutePos(new BlockPos(13, 3, 26));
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
        BlockPos pile = context.getAbsolutePos(new BlockPos(13, 3, 22));
        colony.stockpile = pile;
        world.setBlockState(pile, BeaverStructures.STOCKPILE.getDefaultState(), FLAGS);
        context.assertTrue(
                world.getBlockEntity(pile) instanceof BeaverStockpileBlockEntity,
                "A real stockpile stores the colony's delivered timber");
        ((BeaverStockpileBlockEntity) world.getBlockEntity(pile)).bind(colony.id);
        return new Fixture(colony, tree, dam, pile);
    }

    private static BeaverEntity worker(TestContext context, Fixture f, double x, double z) {
        var worker = BeaverContent.BEAVER.create(context.getWorld());
        context.assertTrue(worker != null, "The real worker entity is registered");
        NbtCompound saved = new NbtCompound();
        saved.putInt("TreeCooldown", 10000);
        worker.readCustomDataFromNbt(saved);
        BlockPos origin = context.getAbsolutePos(BlockPos.ORIGIN);
        worker.refreshPositionAndAngles(origin.getX() + x, origin.getY() + 3, origin.getZ() + z, 90, 0);
        worker.setColony(f.colony.id);
        context.assertTrue(context.getWorld().spawnEntity(worker), "The initial physical worker is spawned");
        return worker;
    }

    private static String detail(BeaverEntity worker, BlockPos origin) {
        Path path = worker.getNavigation().getCurrentPath();
        return "pos=" + worker.getPos().subtract(Vec3d.of(origin)) + ", activity=" + worker.activity() + ", pending="
                + worker.pendingTimberMaterials()
                + ", collision=" + worker.horizontalCollision + ", stalled=" + worker.stalledWorkTarget()
                + ", path="
                + (path == null
                        ? "none"
                        : path.getCurrentNodeIndex() + "/" + path.getLength() + " complete=" + path.reachesTarget());
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_long_wall_detour",
            skyAccess = true,
            tickLimit = 2400)
    public void twoLoadedWorkersKeepTheirBankDetourInsteadOfCyclingAtTheWaterLedge(TestContext context) {
        var f = fixture(context, new BlockPos(27, 3, 24));
        var world = context.getWorld();
        for (int x = 27; x <= 31; x++)
            for (int z = 12; z <= 35; z++)
                if (x != 27 || z != 24)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, 2, z)), Blocks.WATER.getDefaultState(), FLAGS);
        var first = worker(context, f, 26.5, 22.7);
        var second = worker(context, f, 26.5, 25.3);
        context.assertTrue(
                first.gnawNow(world, f.tree) && second.gnawNow(world, f.tree),
                "Both workers collect distinct real branches beside the narrow bank");
        // Work elsewhere in the colony raises this wall after the branches are
        // collected. Trees beside an existing engineered wall correctly stay protected.
        for (int z = 12; z <= 35; z++)
            for (int y = 3; y <= 4; y++)
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(25, y, z)),
                        BeaverStructures.REINFORCED_MUD.getDefaultState(),
                        FLAGS);
        var workers = new BeaverEntity[] {first, second};
        Path[] lastPath = new Path[2];
        int[] consecutive = new int[2], longest = new int[2];
        boolean[] roundedEnd = new boolean[2];
        Vec3d[] start = new Vec3d[] {first.getPos(), second.getPos()};
        BlockPos origin = context.getAbsolutePos(BlockPos.ORIGIN);
        context.runAtEveryTick(() -> {
            for (int i = 0; i < 2; i++) {
                BeaverEntity b = workers[i];
                Path path = b.getNavigation().getCurrentPath();
                if (b.haulingTimber() && path != null && !path.isFinished()) {
                    consecutive[i] = path == lastPath[i] ? consecutive[i] + 1 : 1;
                    longest[i] = Math.max(longest[i], consecutive[i]);
                } else consecutive[i] = 0;
                lastPath[i] = path;
                double x = b.getX() - origin.getX(), z = b.getZ() - origin.getZ();
                if (x < 25 && x > 23.5 && (z < 12 || z > 36)) roundedEnd[i] = true;
            }
        });
        context.runAtTick(
                20,
                () -> context.assertTrue(
                        first.haulingTimber()
                                && second.haulingTimber()
                                && BeaverEngineering.availableTimber(world, f.colony.id) == 0,
                        "The blocked bank cannot receive timber remotely"));
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    f.colony.workIndex == 1 && !first.haulingTimber() && !second.haulingTimber(),
                    "Both original workers must physically round the tall wall and deliver: " + detail(first, origin)
                            + "; " + detail(second, origin));
            context.assertTrue(
                    roundedEnd[0] && roundedEnd[1],
                    "Each beaver actually travels around a wall end instead of crossing its solid side");
            context.assertTrue(
                    Math.max(longest[0], longest[1]) >= 50,
                    "A productive long route survives the old40tick cancellation boundary: " + longest[0] + ","
                            + longest[1]);
            context.assertTrue(
                    first.getPos().squaredDistanceTo(start[0]) > 10 * 10
                            && second.getPos().squaredDistanceTo(start[1]) > 10 * 10,
                    "The original loaded entities make real progress across the bank");
            context.assertTrue(
                    BeaverEngineering.availableTimber(world, f.colony.id) == 23
                            && !first.carryingBranch()
                            && !second.carryingBranch(),
                    "Two twelve-unit payloads are each credited once, one dam unit is spent, and both carried models clear");
            for (int z = 12; z <= 35; z++)
                for (int y = 3; y <= 4; y++)
                    context.assertTrue(
                            world.getBlockState(context.getAbsolutePos(new BlockPos(25, y, z)))
                                    .isOf(BeaverStructures.REINFORCED_MUD),
                            "Escaping the bank never removes the retaining wall");
            System.out.println("RR_BEAVER_ROUTE_RECOVERY tallWall=true workers=2 physicalDetour=true longestStablePath="
                    + Math.max(longest[0], longest[1]) + " sharedTimber=23");
            first.discard();
            second.discard();
            BeaverEngineering.state(world).colonies.remove(f.colony.id);
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_blocked_route_reload",
            skyAccess = true,
            tickLimit = 1800)
    public void aBlockedFullLoadSurvivesReloadAndUsesTheOpeningWhenItBecomesAvailable(TestContext context) {
        var f = fixture(context, new BlockPos(34, 3, 22));
        var world = context.getWorld();
        for (int n = 0; n < 4; n++)
            context.assertTrue(GnawedLogBlock.gnaw(world, f.tree), "The full-log fixture has four real gnaws");
        var original = worker(context, f, 32.5, 22.5);
        context.assertTrue(original.gnawNow(world, f.tree), "The fifth gnaw creates exactly one full timber payload");
        BlockPos pocket = context.getAbsolutePos(new BlockPos(32, 3, 22));
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                if (dx != 0 || dz != 0)
                    for (int dy = 0; dy < 2; dy++)
                        world.setBlockState(pocket.add(dx, dy, dz), Blocks.COBBLESTONE.getDefaultState(), FLAGS);
        BeaverEntity[] current = {original};
        boolean[] sawStall = {false};
        BlockPos origin = context.getAbsolutePos(BlockPos.ORIGIN);
        context.runAtEveryTick(() -> {
            if (f.pile.equals(current[0].stalledWorkTarget())) sawStall[0] = true;
        });
        context.runAtTick(180, () -> {
            context.assertTrue(
                    sawStall[0] && current[0].draggingTimber() && current[0].pendingTimberMaterials() == 24,
                    "A genuinely blocked route requests access help without discarding its full load");
            context.assertTrue(
                    BeaverEngineering.availableTimber(world, f.colony.id) == 0 && f.colony.workIndex == 0,
                    "No movement failure credits or spends undelivered timber");
            NbtCompound saved = new NbtCompound();
            current[0].writeCustomDataToNbt(saved);
            Vec3d position = current[0].getPos();
            var restored = BeaverContent.BEAVER.create(world);
            context.assertTrue(restored != null, "The blocked saved carrier can be recreated");
            restored.readCustomDataFromNbt(saved);
            restored.refreshPositionAndAngles(position.x, position.y, position.z, current[0].getYaw(), 0);
            current[0].discard();
            world.spawnEntity(restored);
            current[0] = restored;
        });
        context.runAtTick(260, () -> {
            context.assertTrue(
                    current[0].pendingTimberMaterials() == 24
                            && BeaverEngineering.availableTimber(world, f.colony.id) == 0,
                    "A reload does not credit a trapped full log or duplicate its inventory");
            // A player opens one actual two-high doorway; all worker movement is AI driven.
            for (int dy = 0; dy < 2; dy++)
                world.setBlockState(pocket.add(-1, dy, 0), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        });
        context.addInstantFinalTask(() -> {
            BeaverEntity b = current[0];
            context.assertTrue(
                    sawStall[0] && f.colony.workIndex == 1 && !b.haulingTimber(),
                    "The resumed worker must leave through the real opening and build at its stockpile: "
                            + detail(b, origin));
            context.assertTrue(
                    b.getX() < pocket.getX() - 10
                            && b.pendingTimberMaterials() == 0
                            && BeaverEngineering.availableTimber(world, f.colony.id) == 23,
                    "Actual travel and exactly one24unit deposit follow the changed geometry");
            context.assertTrue(
                    world.getBlockState(pocket.east()).isOf(Blocks.COBBLESTONE)
                            && world.getBlockState(pocket.north().up()).isOf(Blocks.COBBLESTONE),
                    "Protected solid walls survive all route retries");
            System.out.println(
                    "RR_BEAVER_ROUTE_RECOVERY blocked=true accessSignal=true reload=true realOpening=true sharedTimber=23");
            b.discard();
            BeaverEngineering.state(world).colonies.remove(f.colony.id);
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_loaded_access_work",
            skyAccess = true,
            tickLimit = 1600)
    public void aLoadedWorkerBuildsAccessFromItsHeldWoodThenPhysicallyDepositsTheRemainder(TestContext context) {
        var f = fixture(context, new BlockPos(34, 3, 22));
        var world = context.getWorld();
        var pile = (BeaverStockpileBlockEntity) world.getBlockEntity(f.pile);
        pile.deposit(4);
        BlockPos ramp = context.getAbsolutePos(new BlockPos(31, 3, 22));
        f.colony.work.add(
                0,
                new BeaverEngineering.WorkTarget(
                        ramp,
                        BeaverEngineering.WorkKind.ACCESS,
                        BeaverStructures.ACCESS_RAMP
                                .getDefaultState()
                                .with(Properties.HORIZONTAL_FACING, Direction.WEST)));
        var worker = worker(context, f, 32.7, 22.5);
        context.assertTrue(worker.gnawNow(world, f.tree), "An access helper starts with a real twelve-unit branch");
        boolean[] sawRetainedPayload = {false};
        BlockPos origin = context.getAbsolutePos(BlockPos.ORIGIN);
        context.runAtEveryTick(() -> {
            int placed = (world.getBlockState(ramp).isOf(BeaverStructures.ACCESS_RAMP) ? 1 : 0)
                    + (world.getBlockState(f.dam).isOf(BeaverStructures.DAM) ? 1 : 0);
            context.assertTrue(
                    BeaverEngineering.availableTimber(world, f.colony.id)
                                    + worker.pendingTimberMaterials()
                                    + worker.constructionTimber()
                                    + placed
                            == 16,
                    "The original4 shared and12 held units are conserved across physical work and deliveries on every tick");
            if (!sawRetainedPayload[0] && world.getBlockState(ramp).isOf(BeaverStructures.ACCESS_RAMP)) {
                context.assertTrue(
                        worker.haulingTimber()
                                && worker.carryingBranch()
                                && worker.pendingTimberMaterials() == 11
                                && worker.constructionTimber() == 0
                                && BeaverEngineering.availableTimber(world, f.colony.id) == 4,
                        "A visible access job consumes one real held unit and leaves the unreachable shared pile unchanged");
                sawRetainedPayload[0] = true;
            }
        });
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    sawRetainedPayload[0] && f.colony.workIndex == 2 && !worker.haulingTimber(),
                    "The access helper then physically returns, deposits and constructs the ordinary dam job: "
                            + detail(worker, origin));
            context.assertTrue(
                    BeaverEngineering.availableTimber(world, f.colony.id) == 14
                            && !worker.carryingBranch()
                            && worker.pendingTimberMaterials() == 0,
                    "Four shared units plus twelve delivered units minus two actual placements leave fourteen, with no carried wood replay");
            context.assertTrue(
                    world.getBlockState(ramp).isOf(BeaverStructures.ACCESS_RAMP)
                            && world.getBlockState(f.dam).isOf(BeaverStructures.DAM),
                    "Both the real access ramp and dam exist after the worker's actions");
            System.out.println(
                    "RR_BEAVER_ROUTE_RECOVERY loadedAccess=true heldUnitPaysAccess=true remainingDelivery=11 conservedTotal=16 sharedTimber=14 realRamp=true");
            worker.discard();
            BeaverEngineering.state(world).colonies.remove(f.colony.id);
        });
    }
}
