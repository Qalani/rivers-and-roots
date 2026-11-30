package dev.riversandroots.beaver.engineering;

import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.BeaverEntity;
import dev.riversandroots.beaver.BeaverForageBlockEntity;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;

/** Actual terrain, water ticks, placement mixins and persisted ownership—not mocked fluid results. */
public final class BeaverEngineeringGameTests implements FabricGameTest {
    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "beaver_placed_forage_plan",
            skyAccess = true,
            tickLimit = 30000)
    public void realPlacedForageLeadsToAnActualAiBuiltDamLodgeAndFilledPool(TestContext context) {
        var world = context.getWorld();
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        // A naturally contained headwater bay. One-block shelves connect the shallow river to
        // its dry banks, so workers can reach real trees and their lodge before the pool fills.
        for (int x = -1; x <= 96; x++)
            for (int z = -1; z <= 96; z++) {
                boolean water = fullAiFixtureWater(x, z);
                int distance = 3;
                for (int dx = -2; dx <= 2; dx++)
                    for (int dz = -2; dz <= 2; dz++)
                        if (fullAiFixtureWater(x + dx, z + dz))
                            distance = Math.min(distance, Math.max(Math.abs(dx), Math.abs(dz)));
                int ground = water ? 1 : Math.min(4, distance + 1);
                for (int y = 1; y <= 4; y++)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)),
                            (y <= ground ? Blocks.DIRT : water && y == 2 ? Blocks.WATER : Blocks.AIR).getDefaultState(),
                            flags);
            }
        BlockPos support = context.getAbsolutePos(new BlockPos(53, 4, 56));
        List<BlockPos> trees = List.of(
                        new BlockPos(55, 5, 58),
                        new BlockPos(42, 5, 56),
                        new BlockPos(55, 5, 53),
                        new BlockPos(42, 5, 51))
                .stream()
                .map(context::getAbsolutePos)
                .toList();
        for (BlockPos tree : trees) {
            for (int y = 0; y < 4; y++) world.setBlockState(tree.up(y), Blocks.OAK_LOG.getDefaultState(), flags);
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++)
                    world.setBlockState(
                            tree.add(dx, 4, dz),
                            Blocks.OAK_LEAVES.getDefaultState().with(net.minecraft.block.LeavesBlock.PERSISTENT, true),
                            flags);
        }
        var player = context.createMockCreativeServerPlayerInWorld();
        player.refreshPositionAndAngles(support.getX() + 2.5, support.getY() + 1, support.getZ() + .5, 90, 35);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(BeaverContent.FORAGE_BUNDLE));
        var placed = player.getMainHandStack()
                .useOnBlock(new ItemUsageContext(
                        player,
                        Hand.MAIN_HAND,
                        new BlockHitResult(Vec3d.ofCenter(support).add(0, .5, 0), Direction.UP, support, false)));
        context.assertTrue(
                placed.isAccepted() && world.getBlockEntity(support.up()) instanceof BeaverForageBlockEntity,
                "A real player places the forage cache beside a natural tree");
        var cache = (BeaverForageBlockEntity) world.getBlockEntity(support.up());
        context.assertTrue(
                BeaverEngineering.canGnaw(world, trees.getFirst()),
                "The owned forage cache does not make its neighbouring natural tree ineligible");
        BlockPos entrance =
                BeaverForageBlockEntity.findWater(world, support.up(), BeaverForageBlockEntity.WATER_RADIUS);
        context.assertTrue(entrance != null, "The restored bay has an accessible water entrance");
        BeaverRiverConditionGameTests.restoreReach(context, entrance);
        boolean spawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        try {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(true, world.getServer());
            context.assertTrue(cache.tryRecruit(world), "The placed forage recruits workers: " + cache.status());
        } finally {
            world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(spawning, world.getServer());
        }
        UUID id = BeaverEngineering.colonyAt(world, support.up());
        context.assertTrue(id != null, "Recruited habitat remains nearby");
        var c = BeaverEngineering.state(world).colonies.get(id);
        int projection = (support.getX() - c.anchor.getX()) * c.upstream.getOffsetX()
                + (support.getZ() - c.anchor.getZ()) * c.upstream.getOffsetZ();
        context.assertTrue(projection <= -2, "The protected forage bank lies downstream of the planned pool");
        // Fixture preparation only: the ordinary server's loaded region covers the small shifted planning window.
        for (int x = c.anchor.getX() - 48; x <= c.anchor.getX() + 48; x += 16)
            for (int z = c.anchor.getZ() - 48; z <= c.anchor.getZ() + 48; z += 16) world.getChunk(x >> 4, z >> 4);
        BeaverSettlementPlanner planner = new BeaverSettlementPlanner(world, c);
        for (int n = 0; n < 12000 && !planner.done(); n++) planner.step(64);
        context.assertTrue(
                planner.done() && !planner.failed(),
                "The player's actual lure produces a viable engineering plan: " + planner.reason());
        context.assertTrue(
                c.work.stream()
                        .noneMatch(
                                w -> w.pos().getX() == support.getX() && w.pos().getZ() == support.getZ()),
                "The plan preserves the entire forage-cache column");
        context.assertTrue(
                c.work.stream().filter(BeaverEngineering.WorkTarget::needsWood).count() > 0,
                "The plan contains structural jobs requiring actual timber");
        var recruited = List.copyOf(world.getEntitiesByClass(
                BeaverEntity.class,
                new net.minecraft.util.math.Box(c.anchor).expand(64, 16, 64),
                b -> id.equals(b.colonyId())));
        var reportedLosses = new HashSet<UUID>();
        var mealTicks = new HashMap<UUID, Integer>();
        // Organic bank contours depend on the fixture's absolute coordinates: this
        // same bay can require about 117 or 176 real construction jobs. Allow the
        // larger finite plan, but fail a genuine stall well before the overall bound.
        final long[] lastPhysicalProgress = {context.getTick()};
        final int[] observedProgress = {
            c.workIndex, c.fillIndex, c.clearanceScanIndex, BeaverEngineering.availableTimber(world, id)
        };
        final boolean[] cleared = {c.clearanceComplete};
        context.runAtEveryTick(() -> {
            int stock = BeaverEngineering.availableTimber(world, id);
            if (c.workIndex > observedProgress[0]
                    || c.fillIndex > observedProgress[1]
                    || c.clearanceScanIndex > observedProgress[2]
                    || stock > observedProgress[3]
                    || c.clearanceComplete && !cleared[0]) lastPhysicalProgress[0] = context.getTick();
            observedProgress[0] = Math.max(observedProgress[0], c.workIndex);
            observedProgress[1] = Math.max(observedProgress[1], c.fillIndex);
            observedProgress[2] = Math.max(observedProgress[2], c.clearanceScanIndex);
            observedProgress[3] = stock;
            cleared[0] |= c.clearanceComplete;
            if (c.phase == BeaverEngineeringState.Phase.BUILDING)
                context.assertTrue(
                        context.getTick() - lastPhysicalProgress[0] <= 4000,
                        "Recruited workers must make real construction, clearance or delivered-timber progress within 4000 ticks; movement alone is insufficient: work="
                                + c.workIndex + "/" + c.work.size() + ", clearance=" + c.clearanceScanIndex + "/"
                                + c.clearanceRoots.size() + ", stock=" + stock);
            else lastPhysicalProgress[0] = context.getTick();
            for (var worker : recruited)
                if (worker.activity() >= BeaverEntity.FORAGING && worker.activity() <= BeaverEntity.SLEEPING)
                    mealTicks.merge(worker.getUuid(), 1, Integer::sum);
            for (var worker : recruited)
                if ((!worker.isAlive() || worker.isRemoved()) && reportedLosses.add(worker.getUuid()))
                    dev.riversandroots.RiversAndRoots.LOGGER.error(
                            "Beaver full-AI worker lost age={} alive={} removed={} reason={} health={} air={} submerged={} position={} damage={}",
                            worker.age,
                            worker.isAlive(),
                            worker.isRemoved(),
                            worker.getRemovalReason(),
                            worker.getHealth(),
                            worker.getAir(),
                            worker.isSubmergedInWater(),
                            briefVector(worker.getPos().subtract(Vec3d.of(c.anchor))),
                            worker.getRecentDamageSource());
        });
        // Bounded checkpoints distinguish slow, finite timber gathering from a stationary route failure.
        for (int at : new int[] {1000, 3000, 6000, 9000, 11000, 14000, 17000, 20000, 23000, 26000, 29000})
            context.runAtTick(at, () -> {
                var workers = world.getEntitiesByClass(
                        BeaverEntity.class,
                        new net.minecraft.util.math.Box(c.anchor).expand(64, 16, 64),
                        b -> id.equals(b.colonyId()));
                var origin = Vec3d.of(c.anchor);
                var trunks = trees.stream()
                        .map(tree -> tree.subtract(c.anchor).toShortString() + "=" + world.getBlockState(tree) + "/"
                                + world.getBlockState(tree.up()))
                        .toList();
                var positions = workers.stream()
                        .map(b -> "{p=" + briefVector(b.getPos().subtract(origin)) + ",hp=" + b.getHealth() + ",air="
                                + b.getAir() + ",submerged=" + b.isSubmergedInWater() + ",act=" + b.activity()
                                + ",mealTicks=" + mealTicks.getOrDefault(b.getUuid(), 0) + ",goal="
                                + (b.destination() == null
                                        ? "none"
                                        : b.destination().subtract(c.anchor).toShortString())
                                + "}")
                        .toList();
                dev.riversandroots.RiversAndRoots.LOGGER.info(
                        "Beaver full-AI checkpoint tick={} phase={} work={}/{} woodHeld={} trunks={} workers={}",
                        at,
                        c.phase,
                        c.workIndex,
                        c.work.size(),
                        workers.stream().mapToInt(BeaverEntity::materials).sum(),
                        trunks,
                        positions);
            });
        // No construction, movement, material supply, or pond fill is injected into the workers.
        // The production entity AI and world tick manager must complete the entire sequence.
        context.addInstantFinalTask(() -> {
            var workers = world.getEntitiesByClass(
                    BeaverEntity.class,
                    new net.minecraft.util.math.Box(c.anchor).expand(64, 16, 64),
                    b -> id.equals(b.colonyId()));
            var origin = Vec3d.of(c.anchor);
            var next = c.workIndex < c.work.size() ? c.work.get(c.workIndex) : null;
            String detail = "phase=" + c.phase + ", notice=" + c.notice + ", anchor=" + c.anchor.toShortString()
                    + ", work=" + c.workIndex + "/" + c.work.size()
                    + ", pile="
                    + (c.stockpile == null
                            ? "none"
                            : c.stockpile.subtract(c.anchor).toShortString()) + ", clearance=" + c.clearanceScanIndex
                    + "/" + c.clearanceRoots.size() + ", stock=" + BeaverEngineering.availableTimber(world, id)
                    + ", next="
                    + (next == null
                            ? "none"
                            : next.kind() + "@" + next.pos().subtract(c.anchor).toShortString()) + ", fill="
                    + c.fillIndex + "/" + c.fill.size()
                    + ", workers="
                    + workers.stream()
                            .map(b -> {
                                var navigation = b.getNavigation();
                                var path = navigation.getCurrentPath();
                                var control = b.getMoveControl();
                                String nodes = "none";
                                if (path != null && !path.isFinished()) {
                                    BlockPos current = path.getCurrentNodePos();
                                    var state = world.getBlockState(current);
                                    nodes = current.subtract(c.anchor).toShortString() + "=" + state + " shape="
                                            + state.getCollisionShape(world, current)
                                                    .getBoundingBoxes();
                                    if (path.getCurrentNodeIndex() + 1 < path.getLength()) {
                                        BlockPos following = path.getNodePos(path.getCurrentNodeIndex() + 1);
                                        nodes += " next="
                                                + following.subtract(c.anchor).toShortString() + "="
                                                + world.getBlockState(following);
                                    }
                                }
                                return "{p=" + briefVector(b.getPos().subtract(origin)) + ",hp=" + b.getHealth()
                                        + ",air=" + b.getAir() + ",wood=" + b.materials() + ",act=" + b.activity()
                                        + ",mealTicks=" + mealTicks.getOrDefault(b.getUuid(), 0)
                                        + ",goal="
                                        + (b.destination() == null
                                                ? "none"
                                                : b.destination()
                                                        .subtract(c.anchor)
                                                        .toShortString())
                                        + ",idle=" + navigation.isIdle() + ",path="
                                        + (path == null
                                                ? "none"
                                                : path.reachesTarget() + "/"
                                                        + (path.isFinished()
                                                                ? "done"
                                                                : path.getCurrentNodePos()
                                                                        .subtract(c.anchor)
                                                                        .toShortString()))
                                        + ",hit=" + b.horizontalCollision + ",ground=" + b.isOnGround() + ",v="
                                        + briefVector(b.getVelocity())
                                        + ",ctl="
                                        + briefVector(new Vec3d(
                                                        control.getTargetX(),
                                                        control.getTargetY(),
                                                        control.getTargetZ())
                                                .subtract(origin))
                                        + ",block="
                                        + net.minecraft.registry.Registries.BLOCK
                                                .getId(world.getBlockState(b.getBlockPos())
                                                        .getBlock())
                                                .getPath()
                                        + "/"
                                        + net.minecraft.registry.Registries.BLOCK
                                                .getId(world.getBlockState(
                                                                b.getBlockPos().down())
                                                        .getBlock())
                                                .getPath()
                                        + ",nodes=" + nodes + "}";
                            })
                            .toList();
            if (detail.length() > 3000) detail = detail.substring(0, 2997) + "...";
            context.assertTrue(
                    c.phase == BeaverEngineeringState.Phase.ESTABLISHED,
                    "Actual recruited AI must finish its full project: " + detail);
            context.assertTrue(
                    c.workIndex == c.work.size()
                            && c.dam.stream()
                                    .allMatch(
                                            p -> BeaverDamLayout.structural(world.getBlockState(BlockPos.fromLong(p)))),
                    "Every structural dam block was built: " + detail);
            context.assertTrue(
                    world.getBlockState(c.lodge).isOf(BeaverStructures.LODGE),
                    "The colony built its separate usable lodge");
            if (c.surfaceY > c.anchor.getY()) {
                context.assertTrue(
                        !c.addedWater.isEmpty()
                                && c.addedWater.keySet().stream()
                                        .allMatch(p -> world.getBlockState(BlockPos.fromLong(p))
                                                .isOf(BeaverStructures.POND_WATER)),
                        "The raised-pool layout actually fills its bounded pond: rise=" + (c.surfaceY - c.anchor.getY())
                                + ", added=" + c.addedWater.size());
            } else {
                var existingPool = new ConnectedRiverScanner(world, entrance, entrance, 48);
                for (int step = 0; step < 5000 && !existingPool.isDone(); step++) existingPool.step(64);
                context.assertTrue(
                        existingPool.isDone() && existingPool.result().water().size() >= 8,
                        "The no-rise alternative retains a useful real connected pool after construction");
            }
            context.assertTrue(
                    trees.stream()
                            .anyMatch(p -> world.getBlockState(p).isOf(BeaverContent.GNAWED_LOG)
                                    || world.getBlockState(p.up()).isOf(BeaverContent.GNAWED_LOG)),
                    "Workers gathered their construction timber from actual natural trees");
            context.assertTrue(
                    workers.size() == 2 && workers.stream().allMatch(BeaverEntity::isAlive),
                    "Both recruited workers remain alive after completing the project");
            context.assertTrue(
                    world.getBlockState(support.up()).isOf(BeaverContent.FORAGE_CACHE),
                    "The owned forage cache survives the completed pond");
            System.out.println("RR_BEAVER_COMPLETE_AI work=" + c.workIndex + "/" + c.work.size() + " rise="
                    + (c.surfaceY - c.anchor.getY()) + " addedWater=" + c.addedWater.size() + " workers="
                    + workers.size() + " actualTreeGnaw=true noInjectedConstruction=true");
            workers.forEach(BeaverEntity::discard);
            c.phase = BeaverEngineeringState.Phase.ABANDONED;
            player.networkHandler.disconnect(Text.literal("Placed forage complete-AI fixture complete"));
        });
    }

    private static String briefVector(Vec3d p) {
        return String.format(Locale.ROOT, "%.2f,%.2f,%.2f", p.x, p.y, p.z);
    }

    private static boolean fullAiFixtureWater(int x, int z) {
        return x >= 46 && x <= 50 && z >= 28 || x >= 42 && x <= 57 && z >= 30 && z <= 40;
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_lodge_entry",
            skyAccess = true,
            tickLimit = 240)
    public void injuredBeaverActuallyEntersItsHollowLodgeAndRestsInside(TestContext context) {
        var world = context.getWorld();
        for (int x = 5; x <= 15; x++)
            for (int z = 4; z <= 15; z++)
                world.setBlockState(
                        context.getAbsolutePos(new BlockPos(x, 1, z)), Blocks.DIRT.getDefaultState(), Block.NOTIFY_ALL);
        BlockPos lodge = context.getAbsolutePos(new BlockPos(10, 2, 10)), water = lodge.south(3);
        world.setBlockState(water, Blocks.WATER.getDefaultState(), Block.NOTIFY_ALL);
        UUID id = BeaverEngineering.recruit(world, water, null);
        var c = BeaverEngineering.state(world).colonies.get(id);
        c.phase = BeaverEngineeringState.Phase.ABANDONED;
        c.lodge = lodge;
        world.setBlockState(
                lodge,
                BeaverStructures.LODGE.getDefaultState().with(BeaverLodgeBlock.FACING, Direction.NORTH),
                Block.NOTIFY_ALL);
        BeaverEntity beaver = BeaverContent.BEAVER.create(world);
        context.assertTrue(beaver != null, "Beaver entity fixture exists");
        beaver.refreshPositionAndAngles(lodge.getX() + .5, lodge.getY(), lodge.getZ() - 3.5, 0, 0);
        beaver.setColony(id);
        beaver.setHealth(1);
        world.spawnEntity(beaver);
        context.waitAndRun(180, () -> {
            try {
                double dx = beaver.getX() - lodge.getX() - .5, dz = beaver.getZ() - lodge.getZ() - .5;
                context.assertTrue(
                        dx * dx + dz * dz < .22 * .22,
                        "Injured beaver reaches the actual sleeping chamber, not a nearby outdoor block: delta=" + dx
                                + "," + (beaver.getY() - lodge.getY()) + "," + dz + " activity=" + beaver.activity()
                                + " target=" + beaver.destination());
                context.assertTrue(
                        beaver.getY() >= lodge.getY() && beaver.getY() < lodge.getY() + .2,
                        "The beaver rests on the chamber floor");
                context.assertTrue(
                        beaver.activity() == BeaverEntity.RESTING && beaver.getHealth() > 1,
                        "The sheltered beaver rests and recovers");
                context.assertTrue(
                        world.isSpaceEmpty(beaver), "The hollow lodge accommodates its physical bounding box");
                context.complete();
            } finally {
                beaver.discard();
            }
        });
    }

    @GameTest(
            templateName = "riversandroots-test:large_habitat",
            batchId = "beaver_contours",
            skyAccess = true,
            tickLimit = 300)
    public void terrainShapedPoolHasGradedNaturalBanksAndRecedesWithoutDeletingPlayerOrOriginalWater(
            TestContext context) {
        var world = context.getWorld();
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        // Prepare all touched chunks explicitly in the fixture; production never force-loads terrain.
        for (int x = -1; x <= 96; x++)
            for (int z = -1; z <= 96; z++) {
                BlockPos ground = context.getAbsolutePos(new BlockPos(x, 1, z));
                world.setBlockState(ground, Blocks.DIRT.getDefaultState(), flags);
                // The east floodplain has a one-block-low natural hollow. Even a modest
                // +1 pool must retain two wetted rows there, so this regression still tests
                // a real below-crest breach rather than assuming every colony raises +2.
                world.setBlockState(
                        ground.up(),
                        (x >= 45 && x <= 51 ? Blocks.WATER : x >= 52 && x <= 60 ? Blocks.AIR : Blocks.DIRT)
                                .getDefaultState(),
                        flags);
            }
        BlockPos anchor = context.getAbsolutePos(new BlockPos(48, 2, 48));
        var data = BeaverEngineering.state(world);
        UUID id = BeaverEngineering.recruit(world, anchor, null);
        context.assertTrue(id != null, "Natural river accepts a colony");
        var c = data.colonies.get(id);
        BeaverPondPlanner planner = new BeaverPondPlanner(world, c);
        for (int i = 0; i < 1000 && !planner.done(); i++)
            context.assertTrue(planner.step(64) <= 64, "Every terrain-planning step obeys its budget");
        context.assertTrue(
                planner.done() && !planner.failed(),
                "Broad natural basin produces a bounded plan: " + planner.reason());
        context.assertTrue(
                c.surfaceY == anchor.getY() + 1, "A suitable river first receives the more modest one-block rise");
        Set<Long> bankColumns = new HashSet<>();
        Set<Integer> bankHeights = new HashSet<>();
        for (var target : c.work) {
            long dx = (long) target.pos().getX() - anchor.getX(),
                    dz = (long) target.pos().getZ() - anchor.getZ();
            context.assertTrue(dx * dx + dz * dz <= 48 * 48, "Earthwork stays inside the 48-block natural footprint");
            if (target.kind() == BeaverEngineering.WorkKind.BANK) {
                context.assertTrue(
                        target.state().isOf(BeaverStructures.REINFORCED_MUD),
                        "Retaining shoulders use reinforced natural mud");
                bankColumns.add(
                        ((long) target.pos().getX() << 32) ^ (target.pos().getZ() & 0xffffffffL));
                bankHeights.add(target.pos().getY());
            }
            world.setBlockState(target.pos(), target.state(), flags);
        }
        context.assertTrue(
                bankColumns.size() > 12 && bankHeights.size() >= 2,
                "Retaining banks have a supported graded footprint at multiple elevations");
        c.workIndex = c.work.size();
        c.phase = BeaverEngineeringState.Phase.FILLING;
        for (int i = 0; i < 1000 && c.addedWater.size() < 100 && c.phase == BeaverEngineeringState.Phase.FILLING; i++)
            BeaverEngineering.fill(world, data, c, 8);
        context.assertTrue(!c.addedWater.isEmpty(), "There is real impounded water before the lower-bank breach");
        var lowerBank = c.boundary.stream()
                .map(BlockPos::fromLong)
                .filter(p -> p.getY() < c.surfaceY
                        && world.getBlockState(p).isOf(BeaverStructures.REINFORCED_MUD)
                        && world.getBlockState(p.up()).isOf(BeaverStructures.REINFORCED_MUD))
                .findFirst();
        context.assertTrue(lowerBank.isPresent(), "Containment records the wetted bank face below its crest");
        BlockPos breached = lowerBank.orElseThrow();
        var retainingState = world.getBlockState(breached);
        world.setBlockState(breached, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        context.assertTrue(
                world.getBlockState(breached.up()).isOf(BeaverStructures.REINFORCED_MUD),
                "The upper retaining row remains intact above the deliberate lower opening");
        BeaverEngineering.fill(world, data, c, 8);
        context.assertTrue(
                c.phase == BeaverEngineeringState.Phase.DRAINING,
                "An opening below an intact bank crest stops filling and begins recession");
        for (int i = 0; i < 5000 && c.phase == BeaverEngineeringState.Phase.DRAINING; i++)
            BeaverEngineering.drain(world, data, c, 16);
        context.assertTrue(c.addedWater.isEmpty(), "A lower-bank breach retires the actual water already impounded");
        // Reset this constructed terrain fixture to exercise the independent dam-removal case below.
        world.setBlockState(breached, retainingState, flags);
        c.fillIndex = 0;
        c.phase = BeaverEngineeringState.Phase.FILLING;
        for (int i = 0; i < 5000 && c.phase == BeaverEngineeringState.Phase.FILLING; i++)
            BeaverEngineering.fill(world, data, c, 8);
        context.assertTrue(
                c.phase == BeaverEngineeringState.Phase.ESTABLISHED && c.addedWater.size() > 12,
                "Actual owned water gradually fills a contained pool");
        BlockPos original = anchor.offset(c.upstream, 8);
        context.assertTrue(
                world.getBlockState(original).isOf(Blocks.WATER), "Original river source water remains vanilla water");
        BlockPos downstream = anchor.offset(c.upstream.getOpposite(), 8),
                beyondShoulder = anchor.offset(c.upstream, 46);
        for (BlockPos[] direction :
                List.of(new BlockPos[] {downstream, beyondShoulder}, new BlockPos[] {beyondShoulder, downstream})) {
            var survey = new ConnectedRiverScanner(world, direction[0].up(), direction[0], 100);
            for (int n = 0; n < 5000 && !survey.isDone(); n++) survey.step(128);
            context.assertTrue(survey.isDone(), "The bounded survey through the built basin finishes");
            List<String> missingRoute = new ArrayList<>();
            for (int t = -8; t <= 46 && missingRoute.size() < 8; t++) {
                BlockPos p = anchor.offset(c.upstream, t);
                if (survey.result().water().stream()
                        .noneMatch(cell ->
                                cell.pos().getX() == p.getX() && cell.pos().getZ() == p.getZ()))
                    missingRoute.add("along=" + t + " states=" + world.getBlockState(p) + " / "
                            + world.getBlockState(p.up()) + " / " + world.getBlockState(p.up(2)));
            }
            context.assertTrue(
                    survey.result().water().stream().anyMatch(cell -> cell.pos().equals(direction[1])),
                    "Actual connected-water scanning traverses both the primary dam and the far retaining shoulder: "
                            + direction[0] + " to " + direction[1] + "; first missing route columns=" + missingRoute);
        }
        BlockPos playerWater =
                BlockPos.fromLong(c.addedWater.keySet().iterator().next());
        var player = context.createMockCreativeServerPlayerInWorld();
        try {
            world.setBlockState(playerWater, Blocks.WATER.getDefaultState(), Block.NOTIFY_ALL);
            BeaverEngineering.recordPlayerPlacement(world, player, playerWater);
            NbtCompound saved = data.writeNbt(new NbtCompound(), world.getRegistryManager());
            var restored = BeaverEngineeringState.readNbt(saved, world.getRegistryManager());
            context.assertTrue(
                    restored.colonies.get(id).addedWater.size() == c.addedWater.size()
                            && restored.playerPlaced.contains(playerWater.asLong()),
                    "Pool ownership and later player water survive saving");
            BlockPos dam = BlockPos.fromLong(c.dam.iterator().next());
            world.setBlockState(dam, Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
            context.assertTrue(
                    c.phase == BeaverEngineeringState.Phase.DRAINING, "Removing the real dam begins recession");
            for (int i = 0; i < 5000 && c.phase == BeaverEngineeringState.Phase.DRAINING; i++)
                BeaverEngineering.drain(world, data, c, 16);
            context.assertTrue(
                    c.phase == BeaverEngineeringState.Phase.ABANDONED && c.addedWater.isEmpty(),
                    "All owned water is retired");
            context.assertTrue(
                    world.getBlockState(playerWater).isOf(Blocks.WATER)
                            && world.getBlockState(original).isOf(Blocks.WATER),
                    "Cleanup preserves both original and player-supplied water");
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Beaver pool fixture complete"));
        }
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_water", skyAccess = true, tickLimit = 80)
    public void managedWaterCannotSeedPermanentInfiniteSourcesOrEscapeItsFootprint(TestContext context) {
        var world = context.getWorld();
        BlockPos p = context.getAbsolutePos(new BlockPos(8, 3, 8));
        for (int dx = -3; dx <= 3; dx++)
            for (int dz = -3; dz <= 3; dz++)
                world.setBlockState(p.add(dx, -1, dz), Blocks.STONE.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(p.west(), BeaverStructures.POND_WATER.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(p.east(), BeaverStructures.POND_WATER.getDefaultState(), Block.NOTIFY_ALL);
        world.setBlockState(
                p, Blocks.WATER.getDefaultState().with(net.minecraft.block.FluidBlock.LEVEL, 7), Block.NOTIFY_ALL);
        world.scheduleFluidTick(p, net.minecraft.fluid.Fluids.FLOWING_WATER, 1);
        world.scheduleFluidTick(p.west(), net.minecraft.fluid.Fluids.WATER, 1);
        BlockPos passage = p.east(8);
        for (int x = -3; x <= 3; x++)
            for (int z = -3; z <= 3; z++) {
                world.setBlockState(passage.add(x, -1, z), Blocks.STONE.getDefaultState(), Block.NOTIFY_LISTENERS);
                for (int y = 0; y <= 2; y++)
                    world.setBlockState(passage.add(x, y, z), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            }
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++) {
                world.setBlockState(
                        passage.add(dx, 0, dz),
                        BeaverStructures.DAM.getDefaultState().with(BeaverDamBlock.WATERLOGGED, true),
                        Block.NOTIFY_LISTENERS);
                world.setBlockState(
                        passage.add(dx, 1, dz), BeaverStructures.DAM.getDefaultState(), Block.NOTIFY_LISTENERS);
            }
        var swimmer = BeaverContent.BEAVER.create(world);
        context.assertTrue(swimmer != null, "A real beaver must be available for the dam passage check");
        swimmer.setNoGravity(true);
        swimmer.setAiDisabled(true);
        for (var direction : List.of(Direction.EAST, Direction.SOUTH)) {
            double startX = passage.getX() + .5 - direction.getOffsetX() * 1.1,
                    startZ = passage.getZ() + .5 - direction.getOffsetZ() * 1.1;
            swimmer.refreshPositionAndAngles(startX, passage.getY() + .126, startZ, 0, 0);
            Vec3d travel = new Vec3d(direction.getOffsetX() * 2.2, 0, direction.getOffsetZ() * 2.2);
            Vec3d expected = swimmer.getPos().add(travel);
            swimmer.move(net.minecraft.entity.MovementType.SELF, travel);
            context.assertTrue(
                    swimmer.getPos().squaredDistanceTo(expected) < .00001,
                    "A full-size beaver must physically cross the wet dam along " + direction
                            + " beneath its dry crest");
        }
        swimmer.refreshPositionAndAngles(passage.getX() - .6, passage.getY() + .126, passage.getZ() + .2, 0, 0);
        for (Vec3d turn : List.of(new Vec3d(1.8, 0, 1.0), new Vec3d(-.8, 0, .2))) {
            Vec3d expected = swimmer.getPos().add(turn);
            swimmer.move(net.minecraft.entity.MovementType.SELF, turn);
            context.assertTrue(
                    swimmer.getPos().squaredDistanceTo(expected) < .00001,
                    "An off-centre swimmer can turn across adjoining wet dam cells without catching on decorative corners");
        }
        world.setBlockState(passage, BeaverStructures.DAM.getDefaultState(), Block.NOTIFY_LISTENERS);
        swimmer.refreshPositionAndAngles(passage.getX() - .6, passage.getY() + .126, passage.getZ() + .5, 0, 0);
        double before = swimmer.getX();
        swimmer.move(net.minecraft.entity.MovementType.SELF, new Vec3d(2.2, 0, 0));
        context.assertTrue(swimmer.getX() - before < .4, "Dry dam blocks must keep their solid crest collision");
        swimmer.discard();
        context.waitAndRun(20, () -> {
            context.assertTrue(
                    world.getFluidState(p).isEmpty() || !world.getFluidState(p).isStill(),
                    "Two owned neighbours do not create a permanent vanilla source");
            context.assertTrue(
                    world.getBlockState(p.west().north()).isAir(),
                    "Managed water does not spread outside its planned footprint");
            context.assertTrue(
                    world.getBlockState(p.west()).isOf(BeaverStructures.POND_WATER),
                    "Ordinary fluid ticks preserve managed ownership");
            context.complete();
        });
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_player_placement", skyAccess = true)
    public void actualPlayerPlacementIsRecordedAndHabitatWarningsAreDeduplicated(TestContext context) {
        var world = context.getWorld();
        BlockPos water = context.getAbsolutePos(new BlockPos(10, 3, 10));
        world.setBlockState(water, Blocks.WATER.getDefaultState(), Block.NOTIFY_ALL);
        UUID colony = BeaverEngineering.recruit(world, water, null);
        var player = context.createMockCreativeServerPlayerInWorld();
        BlockPos support = water.east(3);
        world.setBlockState(support, Blocks.DIRT.getDefaultState(), Block.NOTIFY_ALL);
        try {
            player.refreshPositionAndAngles(support.getX() + .5, support.getY() + 1, support.getZ() - 2, 0, 35);
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(Blocks.OAK_LOG));
            var result = player.getMainHandStack()
                    .useOnBlock(new ItemUsageContext(
                            player,
                            Hand.MAIN_HAND,
                            new BlockHitResult(Vec3d.ofCenter(support).add(0, .5, 0), Direction.UP, support, false)));
            context.assertTrue(
                    result.isAccepted() && world.getBlockState(support.up()).isOf(Blocks.OAK_LOG),
                    "Fixture performs a normal successful block-item use");
            context.assertTrue(
                    BeaverEngineering.state(world)
                            .playerPlaced
                            .contains(support.up().asLong()),
                    "Actual placement mixin records the player block");
            BlockPos bedSupport = support.south(3);
            world.setBlockState(bedSupport, Blocks.DIRT.getDefaultState(), Block.NOTIFY_ALL);
            world.setBlockState(bedSupport.south(), Blocks.DIRT.getDefaultState(), Block.NOTIFY_ALL);
            player.refreshPositionAndAngles(
                    bedSupport.getX() + .5, bedSupport.getY() + 1, bedSupport.getZ() - 2, 0, 35);
            player.setStackInHand(Hand.MAIN_HAND, new ItemStack(net.minecraft.item.Items.RED_BED));
            var bedResult = player.getMainHandStack()
                    .useOnBlock(new ItemUsageContext(
                            player,
                            Hand.MAIN_HAND,
                            new BlockHitResult(
                                    Vec3d.ofCenter(bedSupport).add(0, .5, 0), Direction.UP, bedSupport, false)));
            context.assertTrue(
                    bedResult.isAccepted()
                            && BeaverEngineering.state(world)
                                    .playerPlaced
                                    .contains(bedSupport.up().asLong()),
                    "BedItem's special placement override also records successful player construction");
            context.assertTrue(
                    !BeaverEngineering.shouldWarn(world, player.getUuid(), colony, world.getTime() + 50),
                    "A second placement within ten seconds does not repeat its habitat warning");
            context.assertTrue(
                    BeaverEngineering.shouldWarn(world, player.getUuid(), colony, world.getTime() + 201),
                    "The action-bar reminder becomes available after its cooldown");
            context.assertTrue(
                    !BeaverEngineering.canGnaw(world, support.up()),
                    "Recorded player logs are protected from ordinary foraging");
            context.complete();
        } finally {
            player.networkHandler.disconnect(Text.literal("Beaver placement fixture complete"));
        }
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "beaver_protection", skyAccess = true)
    public void mobGriefingAndPlayerOwnershipGateConstructionAndExcavation(TestContext context) {
        var world = context.getWorld();
        BlockPos water = context.getAbsolutePos(new BlockPos(10, 3, 10));
        world.setBlockState(water, Blocks.WATER.getDefaultState(), Block.NOTIFY_ALL);
        UUID id = BeaverEngineering.recruit(world, water, null);
        var data = BeaverEngineering.state(world);
        var c = data.colonies.get(id);
        BlockPos target = water.east(2);
        world.setBlockState(target, Blocks.DIRT.getDefaultState(), Block.NOTIFY_ALL);
        c.phase = BeaverEngineeringState.Phase.BUILDING;
        c.work.add(new BeaverEngineering.WorkTarget(
                target, BeaverEngineering.WorkKind.EXCAVATE, Blocks.AIR.getDefaultState()));
        BeaverColonyPreparation.step(world, data, c, 32);
        var pig = EntityType.PIG.create(world);
        context.assertTrue(pig != null, "Worker fixture exists");
        pig.refreshPositionAndAngles(target.getX() + .5, target.getY() + 1, target.getZ() + .5, 0, 0);
        boolean previous = world.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING);
        try {
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(false, world.getServer());
            context.assertTrue(
                    !BeaverEngineering.work(world, id, pig)
                            && world.getBlockState(target).isOf(Blocks.DIRT),
                    "Disabled mob griefing blocks excavation");
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(true, world.getServer());
            BlockPos building = target.north();
            var oldBuilding = world.getBlockState(building);
            world.setBlockState(building, Blocks.OAK_PLANKS.getDefaultState(), Block.NOTIFY_ALL);
            data.playerPlaced.add(target.asLong());
            context.assertTrue(
                    !BeaverEngineering.work(world, id, pig),
                    "Player soil supporting recognisable construction is not excavated");
            world.setBlockState(building, oldBuilding, Block.NOTIFY_ALL);
            context.assertTrue(
                    BeaverEngineering.work(world, id, pig)
                            && world.getBlockState(target).isAir(),
                    "A nearby worker can excavate restored natural substrate away from buildings");
            data.playerPlaced.remove(target.asLong());
            data.placementOverflow = true;
            context.assertTrue(
                    !BeaverEngineering.permitted(world, target, id), "Placement-ledger overflow fails closed");
            data.placementOverflow = false;
            context.complete();
        } finally {
            world.getGameRules().get(GameRules.DO_MOB_GRIEFING).set(previous, world.getServer());
            data.placementOverflow = false;
            pig.discard();
        }
    }
}
