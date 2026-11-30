package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.beaver.GnawedLogBlock;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Existing-colony access repairs are bounded, persisted, paid and physically traversable. */
public final class BeaverAccessRepairGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private static String navigation(TestContext context, BeaverEntity worker) {
        BlockPos origin = context.getAbsolutePos(BlockPos.ORIGIN);
        Path path = worker.getNavigation().getCurrentPath();
        var control = worker.getMoveControl();
        String nodes = "none";
        if (path != null && !path.isFinished()) {
            BlockPos node = path.getCurrentNodePos();
            nodes = node.subtract(origin).toShortString() + "="
                    + context.getWorld().getBlockState(node) + " below="
                    + context.getWorld().getBlockState(node.down());
            if (path.getCurrentNodeIndex() + 1 < path.getLength()) {
                BlockPos next = path.getNodePos(path.getCurrentNodeIndex() + 1);
                nodes += " next=" + next.subtract(origin).toShortString() + "="
                        + context.getWorld().getBlockState(next);
            }
        }
        return "pos=" + worker.getPos().subtract(Vec3d.of(origin)) + ", activity=" + worker.activity() + ", pending="
                + worker.pendingTimberMaterials()
                + ", hit=" + worker.horizontalCollision + ", ground=" + worker.isOnGround() + ", velocity="
                + worker.getVelocity()
                + ", ctl="
                + new Vec3d(control.getTargetX(), control.getTargetY(), control.getTargetZ()).subtract(Vec3d.of(origin))
                + ", path="
                + (path == null
                        ? "none"
                        : path.getCurrentNodeIndex() + "/" + path.getLength() + " complete=" + path.reachesTarget())
                + ", nodes=" + nodes;
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_access_fit_safety",
            skyAccess = true,
            tickLimit = 20)
    public void accessRampsRejectWetUnsupportedProtectedReservedAndObstructedBanks(TestContext context) {
        var world = context.getWorld();
        BlockPos upper = context.getAbsolutePos(new BlockPos(20, 4, 20));
        for (int x = -3; x <= 5; x++)
            for (int z = -3; z <= 3; z++) {
                world.setBlockState(upper.add(x, -2, z), Blocks.GRASS_BLOCK.getDefaultState(), FLAGS);
                for (int y = -1; y <= 3; y++)
                    world.setBlockState(upper.add(x, y, z), Blocks.AIR.getDefaultState(), FLAGS);
            }
        world.setBlockState(upper, BeaverStructures.REINFORCED_MUD.getDefaultState(), FLAGS);
        world.setBlockState(upper.down(), BeaverStructures.REINFORCED_MUD.getDefaultState(), FLAGS);
        BlockPos low = upper.east(2).down(), brace = upper.east().down(), high = upper.east();
        var good = BeaverAccessRamps.fit(world, upper, Direction.EAST, world::getBlockState, p -> true, p -> false);
        context.assertTrue(
                good.size() == 3
                        && good.stream()
                                .allMatch(job -> job.kind() == BeaverEngineering.WorkKind.ACCESS && job.needsWood()),
                "A supported dry two-high bank receives exactly one brace and two paid access steps");
        context.assertTrue(
                good.stream()
                                .filter(job -> job.state().isOf(BeaverStructures.ACCESS_RAMP))
                                .count()
                        == 2,
                "The usable bank uses the actual quarter-step ramp block");
        world.setBlockState(low, Blocks.WATER.getDefaultState(), FLAGS);
        context.assertTrue(
                BeaverAccessRamps.fit(world, upper, Direction.EAST, world::getBlockState, p -> true, p -> false)
                        .isEmpty(),
                "An access repair cannot displace wet river cells or alter the pool seal");
        world.setBlockState(low, Blocks.AIR.getDefaultState(), FLAGS);
        world.setBlockState(low.down(), Blocks.AIR.getDefaultState(), FLAGS);
        context.assertTrue(
                BeaverAccessRamps.fit(world, upper, Direction.EAST, world::getBlockState, p -> true, p -> false)
                        .isEmpty(),
                "A ramp is rejected when its low tread would have no actual support");
        world.setBlockState(low.down(), Blocks.GRASS_BLOCK.getDefaultState(), FLAGS);
        context.assertTrue(
                BeaverAccessRamps.fit(
                                world, upper, Direction.EAST, world::getBlockState, p -> !p.equals(brace), p -> false)
                        .isEmpty(),
                "A denied protection callback for any required cell rejects the whole repair");
        context.assertTrue(
                BeaverAccessRamps.fit(world, upper, Direction.EAST, world::getBlockState, p -> true, p -> p.equals(low))
                        .isEmpty(),
                "Reserved pool, passage or future work cells are never reused for access");
        world.setBlockState(high.up(), Blocks.COBBLESTONE.getDefaultState(), FLAGS);
        context.assertTrue(
                BeaverAccessRamps.fit(world, upper, Direction.EAST, world::getBlockState, p -> true, p -> false)
                        .isEmpty(),
                "An obstructed upper landing cannot become a false route");
        world.setBlockState(high.up(), Blocks.AIR.getDefaultState(), FLAGS);
        world.setBlockState(brace, Blocks.COBBLESTONE.getDefaultState(), FLAGS);
        var supported = BeaverAccessRamps.fit(
                world, upper, Direction.EAST, world::getBlockState, p -> !p.equals(brace), p -> false);
        context.assertTrue(
                supported.size() == 2
                        && supported.stream().noneMatch(job -> job.pos().equals(brace)),
                "A sound existing foundation can support two new steps without replacing its protected cobblestone");
        for (var job : supported)
            context.assertTrue(
                    world.getBlockState(job.pos()).isAir(), "Fitting only proposes work; it never places a block");
        context.assertTrue(
                world.getBlockState(upper).isOf(BeaverStructures.REINFORCED_MUD)
                        && world.getBlockState(upper.down()).isOf(BeaverStructures.REINFORCED_MUD),
                "The water-retaining wall is never cut into a staircase");
        System.out.println(
                "RR_BEAVER_ACCESS_REPAIR dryFit=3 wetRejected=true unsupportedRejected=true protection=true reserved=true headroom=true existingFoundationPreserved=true");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_existing_colony_access",
            skyAccess = true,
            tickLimit = 2400)
    public void aStalledLoadedWorkerBuildsASavedPaidRepairAndClimbsTheExistingBank(TestContext context) {
        var world = context.getWorld();
        context.setTime(18000);
        world.resetWeather();
        for (int x = 5; x <= 43; x++)
            for (int z = 5; z <= 43; z++) {
                for (int y = 1; y <= 2; y++)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 3; y <= 10; y++)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)),
                            x <= 28 && y <= 4
                                    ? (x == 28 ? BeaverStructures.REINFORCED_MUD : Blocks.DIRT).getDefaultState()
                                    : Blocks.AIR.getDefaultState(),
                            FLAGS);
            }
        BlockPos pile = context.getAbsolutePos(new BlockPos(13, 5, 22)),
                dam = context.getAbsolutePos(new BlockPos(13, 5, 26)),
                tree = context.getAbsolutePos(new BlockPos(34, 3, 22));
        for (int y = 0; y < 5; y++) world.setBlockState(tree.up(y), Blocks.OAK_LOG.getDefaultState(), FLAGS);
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++)
                if (dx != 0 || dz != 0)
                    world.setBlockState(
                            tree.add(dx, 4, dz),
                            Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                            FLAGS);
        var data = BeaverEngineering.state(world);
        var initial = new BeaverEngineeringState.Colony(UUID.randomUUID(), dam, null, world.getTime());
        initial.phase = BeaverEngineeringState.Phase.BUILDING;
        initial.directionChosen = true;
        initial.stockpile = pile;
        initial.work.add(new BeaverEngineering.WorkTarget(
                dam, BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState()));
        initial.dam.add(dam.asLong());
        // The test controls the scanner's budget after a real movement stall, rather
        // than depending on which END_WORLD_TICK happens to request a repair first.
        initial.nextAccessRepair = Long.MAX_VALUE;
        data.colonies.put(initial.id, initial);
        world.setBlockState(pile, BeaverStructures.STOCKPILE.getDefaultState(), FLAGS);
        var stock = (BeaverStockpileBlockEntity) world.getBlockEntity(pile);
        context.assertTrue(stock != null, "The existing colony has a real shared pile");
        stock.bind(initial.id);
        stock.deposit(3);
        for (int n = 0; n < 4; n++)
            context.assertTrue(GnawedLogBlock.gnaw(world, tree), "Four prior gnaws prepare a full-size haul");
        var worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "A live colony worker is registered");
        NbtCompound workerData = new NbtCompound();
        workerData.putInt("TreeCooldown", 10000);
        worker.readCustomDataFromNbt(workerData);
        worker.refreshPositionAndAngles(tree.getX() - 1.5, tree.getY(), tree.getZ() + .5, 90, 0);
        worker.setColony(initial.id);
        world.spawnEntity(worker);
        context.assertTrue(
                worker.gnawNow(world, tree) && worker.pendingTimberMaterials() == 24,
                "The fifth real gnaw begins one undelivered full timber load");
        Vec3d start = worker.getPos();
        BeaverEngineeringState.Colony[] active = {initial};
        boolean[] repaired = {false}, sawPendingDuringBuild = {false}, crossedRamp = {false};
        @SuppressWarnings("unchecked")
        List<BeaverEngineering.WorkTarget>[] savedJobs = new List[] {List.of()};
        int[] checks = {0};
        for (int at : new int[] {180, 400, 900, 1500})
            context.runAtTick(
                    at,
                    () -> System.out.println("RR_BEAVER_REPAIR_PROGRESS tick=" + at
                            + " repaired=" + repaired[0] + " index=" + active[0].workIndex + " jobs="
                            + savedJobs[0].stream()
                                    .map(job ->
                                            job.pos()
                                                            .subtract(context.getAbsolutePos(BlockPos.ORIGIN))
                                                            .toShortString() + "=" + job.state())
                                    .toList()
                            + " " + navigation(context, worker)));
        context.runAtEveryTick(() -> {
            var colony = active[0];
            if (!repaired[0] && worker.stalledWorkTarget() != null) {
                context.assertTrue(
                        worker.pendingTimberMaterials() == 24
                                && BeaverEngineering.availableTimber(world, colony.id) == 3,
                        "A genuine bank stall leaves both the carried payload and existing shared supply intact");
                colony.accessRampSearch =
                        new BeaverAccessRamps.RepairSearch(colony, worker, worker.stalledWorkTarget());
                int before = colony.accessRampSearch.cursor;
                context.assertTrue(
                        BeaverAccessRamps.repairStep(world, data, colony, 0) == 0
                                && colony.accessRampSearch.cursor == before,
                        "A zero budget cannot scan any wall cell or queue a repair");
                while (colony.accessRampSearch != null && checks[0] < 400) {
                    int used = BeaverAccessRamps.repairStep(world, data, colony, 1);
                    checks[0]++;
                    context.assertTrue(
                            used >= 0 && used <= 1, "Every actual repair search call respects its one-column budget");
                }
                context.assertTrue(
                        colony.accessRepairs == 1 && colony.work.size() == 4,
                        "The bounded search queues one three-piece ramp in front of the existing job");
                savedJobs[0] = List.copyOf(colony.work.subList(0, 3));
                context.assertTrue(
                        savedJobs[0].stream().allMatch(job -> job.kind() == BeaverEngineering.WorkKind.ACCESS)
                                && worker.pendingTimberMaterials() == 24
                                && BeaverEngineering.availableTimber(world, colony.id) == 3,
                        "Planning access consumes neither deposited nor carried timber");
                var reloaded = BeaverEngineeringState.readNbt(
                                data.writeNbt(new NbtCompound(), world.getRegistryManager()),
                                world.getRegistryManager())
                        .colonies
                        .get(colony.id);
                context.assertTrue(
                        reloaded != null
                                && reloaded.accessRepairs == 1
                                && reloaded.work.equals(colony.work)
                                && reloaded.workIndex == 0
                                && reloaded.nextAccessRepair == colony.nextAccessRepair,
                        "Queued access work, repair count, ordinary work order and retry timing survive world-state save/reload");
                data.colonies.put(colony.id, reloaded);
                active[0] = reloaded;
                repaired[0] = true;
            }
            if (repaired[0]) {
                // The brace's cap is physically absent until the final upper tread
                // covers it; that intermediate visual state is still one paid block.
                int placed = (int) savedJobs[0].stream()
                        .filter(job -> world.getBlockState(job.pos())
                                .equals(
                                        job.state().isOf(BeaverStructures.REINFORCED_MUD)
                                                ? BeaverReinforcedMudBlock.withCover(job.state(), world, job.pos())
                                                : job.state()))
                        .count();
                int damPlaced = world.getBlockState(dam).isOf(BeaverStructures.DAM) ? 1 : 0;
                context.assertTrue(
                        BeaverEngineering.availableTimber(world, colony.id)
                                        + worker.pendingTimberMaterials()
                                        + worker.constructionTimber()
                                        + placed
                                        + damPlaced
                                == 27,
                        "Every tick conserves the original3 shared plus24 carried units across actual construction and physical deliveries: shared="
                                + BeaverEngineering.availableTimber(world, colony.id) + ", raw="
                                + worker.pendingTimberMaterials() + ", held=" + worker.constructionTimber()
                                + ", placed=" + placed + ", dam=" + damPlaced + ", workIndex=" + colony.workIndex
                                + ", actual="
                                + savedJobs[0].stream()
                                        .map(job -> world.getBlockState(job.pos()) + " expected=" + job.state())
                                        .toList());
                if (placed > 0 && worker.haulingTimber()) {
                    context.assertTrue(
                            worker.pendingTimberMaterials() + worker.constructionTimber() + placed == 24
                                    && BeaverEngineering.availableTimber(world, colony.id) == 3,
                            "Repair timber comes from the real held load; the unreachable shared pile stays untouched until physical arrival");
                    sawPendingDuringBuild[0] = true;
                }
                for (var job : savedJobs[0])
                    if (job.state().isOf(BeaverStructures.ACCESS_RAMP)
                            && Math.abs(worker.getX() - (job.pos().getX() + .5)) < 1
                            && Math.abs(worker.getZ() - (job.pos().getZ() + .5)) < 1
                            && worker.getY() > start.y + .65) crossedRamp[0] = true;
            }
        });
        context.addInstantFinalTask(() -> {
            var colony = active[0];
            context.assertTrue(
                    repaired[0] && colony.workIndex == 4 && !worker.haulingTimber(),
                    "The original worker must build access, climb the bank, deposit, and complete its dam: index="
                            + colony.workIndex + ", " + navigation(context, worker));
            context.assertTrue(
                    sawPendingDuringBuild[0]
                            && crossedRamp[0]
                            && worker.getY() > start.y + 1.5
                            && worker.getX() < start.x - 12,
                    "The same beaver physically climbs the paid ramp while its remaining timber load is still undelivered");
            context.assertTrue(
                    BeaverEngineering.availableTimber(world, colony.id) == 23
                            && worker.pendingTimberMaterials() == 0
                            && !worker.carryingBranch(),
                    "Three held units pay for access, the remaining21 join the original3, and one locally collected unit pays the dam, leaving23");
            for (var job : savedJobs[0])
                context.assertTrue(
                        world.getBlockState(job.pos()).equals(job.state()),
                        "All three saved repair pieces were physically constructed");
            context.assertTrue(
                    colony.accessRepairs == 1, "An already usable access route does not repeatedly enqueue more ramps");
            System.out.println(
                    "RR_BEAVER_ACCESS_REPAIR actualStall=true boundedChecks=" + checks[0]
                            + " persisted=true physicalAscent=true localPayloadPaidAccess=3 remainingDelivery=21 conservedTotal=27 sharedTimber=23");
            worker.discard();
            data.colonies.remove(colony.id);
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_mud_ramp_traversal",
            skyAccess = true,
            tickLimit = 1600)
    public void aLoadedWorkerClimbsBothQuarterStepRampsFromTheLowerMudSurface(TestContext context) {
        var world = context.getWorld();
        context.setTime(18000);
        world.resetWeather();
        for (int x = 5; x <= 43; x++)
            for (int z = 5; z <= 43; z++) {
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 1, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                world.setBlockState(context.getAbsolutePos(new BlockPos(x, 2, z)), Blocks.MUD.getDefaultState(), FLAGS);
                for (int y = 3; y <= 10; y++)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)),
                            x <= 31 && y <= 4 ? Blocks.DIRT.getDefaultState() : Blocks.AIR.getDefaultState(),
                            FLAGS);
            }
        BlockPos pile = context.getAbsolutePos(new BlockPos(15, 5, 22)),
                dam = context.getAbsolutePos(new BlockPos(15, 5, 26)),
                tree = context.getAbsolutePos(new BlockPos(35, 3, 22));
        for (int y = 0; y < 5; y++) world.setBlockState(tree.up(y), Blocks.OAK_LOG.getDefaultState(), FLAGS);
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -2; dz <= 2; dz++)
                if (dx != 0 || dz != 0)
                    world.setBlockState(
                            tree.add(dx, 4, dz),
                            Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true),
                            FLAGS);
        var data = BeaverEngineering.state(world);
        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), dam, null, world.getTime());
        colony.phase = BeaverEngineeringState.Phase.BUILDING;
        colony.directionChosen = true;
        colony.stockpile = pile;
        colony.accessRepairs = BeaverAccessRamps.MAX_REPAIRS;
        colony.work.add(new BeaverEngineering.WorkTarget(
                dam, BeaverEngineering.WorkKind.DAM, BeaverStructures.DAM.getDefaultState()));
        colony.dam.add(dam.asLong());
        data.colonies.put(colony.id, colony);
        world.setBlockState(pile, BeaverStructures.STOCKPILE.getDefaultState(), FLAGS);
        ((BeaverStockpileBlockEntity) world.getBlockEntity(pile)).bind(colony.id);
        var worker = BeaverContent.BEAVER.create(world);
        context.assertTrue(worker != null, "The mud-entry worker is registered");
        NbtCompound saved = new NbtCompound();
        saved.putInt("TreeCooldown", 10000);
        worker.readCustomDataFromNbt(saved);
        worker.refreshPositionAndAngles(tree.getX() - .5, tree.getY() - .125, tree.getZ() + .5, 90, 0);
        worker.setColony(colony.id);
        world.spawnEntity(worker);
        context.assertTrue(
                worker.gnawNow(world, tree), "An actual branch is picked up before this corridor is enclosed");
        BlockPos low = context.getAbsolutePos(new BlockPos(33, 3, 22)),
                high = context.getAbsolutePos(new BlockPos(32, 4, 22)),
                upper = context.getAbsolutePos(new BlockPos(31, 4, 22));
        world.setBlockState(
                low,
                BeaverStructures.ACCESS_RAMP.getDefaultState().with(BeaverAccessRampBlock.FACING, Direction.WEST),
                FLAGS);
        world.setBlockState(
                high,
                BeaverStructures.ACCESS_RAMP.getDefaultState().with(BeaverAccessRampBlock.FACING, Direction.WEST),
                FLAGS);
        world.setBlockState(high.down(), BeaverStructures.REINFORCED_MUD.getDefaultState(), FLAGS);
        world.setBlockState(upper, BeaverStructures.REINFORCED_MUD.getDefaultState(), FLAGS);
        world.setBlockState(upper.down(), BeaverStructures.REINFORCED_MUD.getDefaultState(), FLAGS);
        for (int x = 31; x <= 43; x++)
            for (int y = 3; y <= 6; y++)
                for (int z : new int[] {21, 23})
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)), Blocks.COBBLESTONE.getDefaultState(), FLAGS);
        for (int y = 3; y <= 6; y++)
            world.setBlockState(
                    context.getAbsolutePos(new BlockPos(43, y, 22)), Blocks.COBBLESTONE.getDefaultState(), FLAGS);
        boolean[] lowerCrossed = {false}, upperCrossed = {false};
        double startY = worker.getY();
        context.runAtEveryTick(() -> {
            if (Math.abs(worker.getX() - (low.getX() + .5)) < .75 && worker.getY() > low.getY() + .7)
                lowerCrossed[0] = true;
            if (Math.abs(worker.getX() - (high.getX() + .5)) < .75 && worker.getY() > high.getY() + .7)
                upperCrossed[0] = true;
        });
        context.addInstantFinalTask(() -> {
            context.assertTrue(
                    colony.workIndex == 1 && !worker.haulingTimber(),
                    "The loaded beaver must traverse the actual paired ramps from7/8-height mud: "
                            + navigation(context, worker));
            context.assertTrue(
                    lowerCrossed[0] && upperCrossed[0] && worker.getY() > startY + 1.9,
                    "Physical movement climbs both quarter-step blocks and reaches the raised bank");
            context.assertTrue(
                    BeaverEngineering.availableTimber(world, colony.id) == 11
                            && worker.pendingTimberMaterials() == 0
                            && !worker.carryingBranch(),
                    "The original branch is delivered once and its model clears after ordinary construction");
            context.assertTrue(
                    world.getBlockState(context.getAbsolutePos(new BlockPos(33, 3, 21)))
                            .isOf(Blocks.COBBLESTONE),
                    "The route never opens the protected corridor wall");
            System.out.println(
                    "RR_BEAVER_ACCESS_REPAIR mudEntry=0.125 actualQuarterSteps=2 physicalAscent=true sharedTimber=11");
            worker.discard();
            data.colonies.remove(colony.id);
        });
    }
}
