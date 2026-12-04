package dev.riversandroots.fishery;

import dev.riversandroots.network.TransportHubPayload;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Overland deliveries: real depots, a placed and crewed Cargo Wagon, drivable ground and hub roads. */
public final class WagonDeliveryGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    /** A stone floor whose top is at relative y 2, so open ground cells sit at relative y 2. */
    private static void floor(TestContext test) {
        for (int x = 0; x < 8; x++)
            for (int z = 0; z < 8; z++) {
                test.getWorld()
                        .setBlockState(
                                test.getAbsolutePos(new BlockPos(x, 1, z)), Blocks.STONE.getDefaultState(), FLAGS);
                for (int y = 2; y < 6; y++)
                    test.getWorld()
                            .setBlockState(
                                    test.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
    }

    /**
     * The same floor walled in by two-high stone on its edge, so searches stay inside the test area: wagons
     * cannot climb two blocks. The playground is relative x and z 1 to 6.
     */
    private static void arena(TestContext test) {
        floor(test);
        for (int x = 0; x < 8; x++)
            for (int z = 0; z < 8; z++)
                if (x == 0 || x == 7 || z == 0 || z == 7)
                    for (int y = 2; y <= 3; y++) set(test, x, y, z, Blocks.STONE.getDefaultState());
    }

    private static void set(TestContext test, int x, int y, int z, net.minecraft.block.BlockState state) {
        test.getWorld().setBlockState(test.getAbsolutePos(new BlockPos(x, y, z)), state, FLAGS);
    }

    private static RiverDeliveryLandingBlockEntity depot(TestContext test, BlockPos relative, Direction facing) {
        BlockPos pos = test.getAbsolutePos(relative);
        test.getWorld()
                .setBlockState(
                        pos,
                        RiverDeliveryContent.DEPOT.getDefaultState().with(RiverDeliveryLandingBlock.FACING, facing),
                        FLAGS);
        var depot = (RiverDeliveryLandingBlockEntity) test.getWorld().getBlockEntity(pos);
        TransportHubManager.touch(test.getWorld(), depot);
        return depot;
    }

    private static int count(Inventory inventory, Item item) {
        int n = 0;
        for (int i = 0; i < inventory.size(); i++)
            if (inventory.getStack(i).isOf(item)) n += inventory.getStack(i).getCount();
        return n;
    }

    private static int carried(FisheryDockhandEntity worker, Item item) {
        return worker != null && worker.carriedStack().isOf(item)
                ? worker.carriedStack().getCount()
                : 0;
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "wagon_roundtrip_over_rise",
            skyAccess = true,
            tickLimit = 2600)
    public void wagonDeliversOverARiseAndComesHomeWithEveryLogAccountedFor(TestContext test) {
        var world = test.getWorld();
        arena(test);
        // A one-block rise across the whole area: the wagon must climb it and come down the far side.
        for (int z = 1; z < 7; z++) set(test, 3, 2, z, Blocks.STONE.getDefaultState());
        var source = depot(test, new BlockPos(1, 2, 1), Direction.SOUTH);
        var target = depot(test, new BlockPos(6, 2, 1), Direction.SOUTH);
        test.assertTrue(source.land() && target.land(), "Both stops are Wagon Depots");
        test.assertTrue(source.linkProblem(target) == null, "Two depots on open ground can be linked");
        PlayerEntity player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.CREW_ITEM, 2));
        player.setPosition(source.getPos().toCenterPos().add(0, 1, 0));
        test.assertTrue(source.installCrew(player, Hand.MAIN_HAND), "The sending depot hires a worker");
        player.setPosition(target.getPos().toCenterPos().add(0, 1, 0));
        test.assertTrue(target.installCrew(player, Hand.MAIN_HAND), "The receiving depot hires a worker");
        var sender = source.loadedWorker();
        var receiver = target.loadedWorker();
        test.assertTrue(
                Math.abs(sender.getY() - (source.getPos().getY() + LandRoutes.DEPOT_DECK)) < .01,
                "A depot worker stands on the low depot deck, not at landing height");
        test.assertTrue(source.configureDestination(target), "The depots link");
        // Use the wagon item on the depot itself: it parks the wagon in that depot's bay.
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.CARGO_WAGON_ITEM));
        player.setPosition(source.getPos().toCenterPos().add(0, 1, -1.5));
        var placed = FisheryContent.CARGO_WAGON_ITEM.useOnBlock(new ItemUsageContext(
                player,
                Hand.MAIN_HAND,
                new BlockHitResult(source.getPos().toCenterPos(), Direction.UP, source.getPos(), false)));
        test.assertTrue(placed.isAccepted(), "The wagon is set down in the depot's bay");
        var wagons = world.getEntitiesByClass(
                FisherySkiffEntity.class,
                new net.minecraft.util.math.Box(source.launchWater()).expand(1),
                FisherySkiffEntity::isWagon);
        test.assertTrue(wagons.size() == 1, "Exactly one Cargo Wagon was placed");
        var wagon = wagons.getFirst();
        test.assertTrue(!wagon.hasCrew(), "A placed wagon starts with an empty driver's seat");
        test.assertTrue(
                wagon.getPos().squaredDistanceTo(source.mooringPosition(source.getPos())) < .01,
                "The wagon rests on the ground in front of the depot at its ride height");
        test.assertTrue(wagon.installCrew(new ItemStack(FisheryContent.CREW_ITEM)), "A Cogling drives the wagon");
        source.setStack(0, new ItemStack(Items.OAK_LOG, 20));
        int total = 20;
        double[] highest = {wagon.getY()};
        boolean[] adopted = {false};
        test.runAtEveryTick(() -> {
            int logs = count(source, Items.OAK_LOG)
                    + count(target, Items.OAK_LOG)
                    + count(wagon, Items.OAK_LOG)
                    + carried(sender, Items.OAK_LOG)
                    + carried(receiver, Items.OAK_LOG);
            test.assertTrue(logs == total, "Every log is always held by a depot, a worker or the wagon: " + logs);
            highest[0] = Math.max(highest[0], wagon.getY());
            adopted[0] |= source.ownsSkiff(wagon.getUuid());
            if (source.completedDeliveries() >= 1
                    && source.phaseName().equals("HOME")
                    && count(target, Items.OAK_LOG) == total
                    && wagon.isEmpty()) {
                test.assertTrue(adopted[0], "The depot took on the crewed wagon in its bay by itself");
                var route = source.route();
                test.assertTrue(
                        route.isEmpty()
                                || route.getFirst().equals(source.launchWater())
                                        && route.getLast().equals(target.launchWater()),
                        "The road runs from bay to bay");
                test.assertTrue(
                        highest[0] > source.mooringPosition(source.getPos()).y + .9,
                        "The wagon climbed the one-block rise on the way: " + highest[0]);
                test.complete();
            }
        });
        test.runAtTick(
                2500,
                () -> test.assertTrue(
                        false,
                        "The overland round trip must finish: phase=" + source.phaseName() + " status="
                                + source.status() + " wagon=" + wagon.getPos()));
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "wagon_road_diagonal",
            skyAccess = true,
            tickLimit = 2600)
    public void aWagonCutsDiagonallyAcrossOpenGroundWithoutBlockByBlockTurns(TestContext test) {
        var world = test.getWorld();
        arena(test);
        // A one-block rise across the field: the straight road climbs it at an angle.
        for (int z = 1; z < 7; z++) set(test, 4, 2, z, Blocks.STONE.getDefaultState());
        var source = depot(test, new BlockPos(1, 2, 1), Direction.SOUTH);
        var target = depot(test, new BlockPos(6, 2, 6), Direction.NORTH);
        PlayerEntity player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.CREW_ITEM, 2));
        player.setPosition(source.getPos().toCenterPos().add(0, 1, 0));
        test.assertTrue(source.installCrew(player, Hand.MAIN_HAND), "The sending depot hires a worker");
        player.setPosition(target.getPos().toCenterPos().add(0, 1, 0));
        test.assertTrue(target.installCrew(player, Hand.MAIN_HAND), "The receiving depot hires a worker");
        test.assertTrue(source.configureDestination(target), "The depots link");
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.CARGO_WAGON_ITEM));
        player.setPosition(source.getPos().toCenterPos().add(0, 1, -1.5));
        FisheryContent.CARGO_WAGON_ITEM.useOnBlock(new ItemUsageContext(
                player,
                Hand.MAIN_HAND,
                new BlockHitResult(source.getPos().toCenterPos(), Direction.UP, source.getPos(), false)));
        var wagon = world.getEntitiesByClass(
                        FisherySkiffEntity.class,
                        new net.minecraft.util.math.Box(source.launchWater()).expand(1),
                        FisherySkiffEntity::isWagon)
                .getFirst();
        test.assertTrue(wagon.installCrew(new ItemStack(FisheryContent.CREW_ITEM)), "A Cogling drives the wagon");
        source.setStack(0, new ItemStack(Items.OAK_LOG, 12));
        float[] lastYaw = {wagon.getYaw()}, sharpest = {0}, underWay = {0};
        boolean[] saved = {false}, paved = {false};
        Vec3d[] lastPos = {wagon.getPos()};
        test.runAtEveryTick(() -> {
            // Every tick, docked or driving: arriving, unloading and pulling away are where headings used to snap.
            float turn = Math.abs(MathHelper.wrapDegrees(wagon.getYaw() - lastYaw[0]));
            sharpest[0] = Math.max(sharpest[0], turn);
            lastYaw[0] = wagon.getYaw();
            // Rolling along it, the road alone steers: it never needs the swing-round limit at all.
            boolean rolling = wagon.getPos().subtract(lastPos[0]).horizontalLength() > .04;
            lastPos[0] = wagon.getPos();
            if (rolling && source.phaseName().equals("OUTBOUND")) underWay[0] = Math.max(underWay[0], turn);
            var road = source.road();
            if (!road.isEmpty()) {
                paved[0] = true;
                // Start, pull-out, one bend and the berth: the staircase pulled taut.
                test.assertTrue(
                        road.size() <= Math.max(4, source.route().size() / 2),
                        "The road pulls the staircase taut into a few corners: " + road.size() + " for "
                                + source.route().size() + " cells");
            }
            if (!saved[0] && source.phaseName().equals("OUTBOUND") && source.travelTicks() > 30) {
                saved[0] = true;
                var registries = world.getRegistryManager();
                var copy = (RiverDeliveryLandingBlockEntity) net.minecraft.block.entity.BlockEntity.createFromNbt(
                        source.getPos(),
                        source.getCachedState(),
                        source.createNbtWithIdentifyingData(registries),
                        registries);
                test.assertTrue(
                        source.route().stream()
                                .anyMatch(cell ->
                                        cell.getY() > source.launchWater().getY()),
                        "The route climbs the rise");
                test.assertTrue(
                        copy != null && copy.route().equals(source.route()),
                        "A saved wagon route that climbs survives a reload");
                test.assertTrue(copy.road().equals(source.road()), "So does the road it is driving");
                test.assertTrue(copy.phaseName().equals("OUTBOUND"), "And the trip carries on rather than pausing");
            }
            if (source.completedDeliveries() >= 1
                    && source.phaseName().equals("HOME")
                    && count(target, Items.OAK_LOG) == 12) {
                test.assertTrue(paved[0] && saved[0], "The trip drove a planned road and was saved mid-way");
                test.assertTrue(
                        sharpest[0] <= FisherySkiffEntity.WAGON_TURN_RATE + .01F,
                        "The wagon never snaps round: sharpest " + sharpest[0] + " degrees in a tick");
                test.assertTrue(
                        underWay[0] > 0 && underWay[0] < FisherySkiffEntity.WAGON_TURN_RATE - .5F,
                        "Driving its road, the wagon turns gently by itself: " + underWay[0] + " degrees in a tick");
                test.complete();
            }
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "wagon_drivable_ground")
    public void drivableGroundFollowsFirmFootingHeadroomAndNoFluids(TestContext test) {
        var world = test.getWorld();
        floor(test);
        BlockPos open = test.getAbsolutePos(new BlockPos(0, 2, 0));
        test.assertTrue(LandRoutes.floor(world, open) == open.getY(), "Open ground over stone is drivable at its top");
        set(test, 1, 1, 0, Blocks.DIRT_PATH.getDefaultState());
        BlockPos path = test.getAbsolutePos(new BlockPos(1, 2, 0));
        test.assertTrue(
                Math.abs(LandRoutes.floor(world, path) - (path.getY() - 1 / 16.0)) < 1e-6,
                "A dirt path is ridden at its own slightly lower top");
        set(test, 2, 2, 0, Blocks.OAK_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM));
        BlockPos slab = test.getAbsolutePos(new BlockPos(2, 2, 0));
        test.assertTrue(
                Math.abs(LandRoutes.floor(world, slab) - (slab.getY() + .5)) < 1e-6,
                "A bottom slab is ridden from its own cell, on its top");
        test.assertTrue(!LandRoutes.drivable(world, slab.up()), "The cell above a slab is not a second route cell");
        set(test, 3, 1, 0, Blocks.WATER.getDefaultState());
        test.assertTrue(
                !LandRoutes.drivable(world, test.getAbsolutePos(new BlockPos(3, 2, 0))),
                "Open water is not firm ground");
        set(test, 4, 2, 0, Blocks.WATER.getDefaultState());
        test.assertTrue(
                !LandRoutes.drivable(world, test.getAbsolutePos(new BlockPos(4, 2, 0))), "Wagons do not ford water");
        set(test, 5, 1, 0, Blocks.OAK_LEAVES.getDefaultState());
        test.assertTrue(
                !LandRoutes.drivable(world, test.getAbsolutePos(new BlockPos(5, 2, 0))), "Treetops are not a road");
        set(test, 6, 2, 0, Blocks.OAK_FENCE.getDefaultState());
        test.assertTrue(
                !LandRoutes.drivable(world, test.getAbsolutePos(new BlockPos(6, 2, 0))), "A fence blocks the way");
        test.assertTrue(
                !LandRoutes.drivable(world, test.getAbsolutePos(new BlockPos(6, 3, 0))),
                "A fence is too tall to roll over");
        set(test, 7, 3, 0, Blocks.STONE.getDefaultState());
        test.assertTrue(
                !LandRoutes.drivable(world, test.getAbsolutePos(new BlockPos(7, 2, 0))),
                "One block of headroom is too little for a wagon");
        set(test, 0, 2, 1, Blocks.SHORT_GRASS.getDefaultState());
        test.assertTrue(
                LandRoutes.drivable(world, test.getAbsolutePos(new BlockPos(0, 2, 1))),
                "Grass and flowers are rolled through");
        set(test, 1, 2, 1, Blocks.CACTUS.getDefaultState());
        test.assertTrue(
                LandRoutes.problem(world, test.getAbsolutePos(new BlockPos(1, 2, 1))) != null,
                "Unsafe blocks explain why a wagon cannot stand there");
        test.assertTrue(
                LandRoutes.step(0, 1) && !LandRoutes.step(0, 1.5), "Neighbouring cells differ by one block at most");
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "wagon_route_search")
    public void routeSearchClimbsSingleStepsGoesAroundWallsAndRespectsRange(TestContext test) {
        var world = test.getWorld();
        arena(test);
        // A two-high wall with a gap at the far end: too tall to climb, so the road must go around.
        for (int z = 1; z < 6; z++) {
            set(test, 3, 2, z, Blocks.STONE.getDefaultState());
            set(test, 3, 3, z, Blocks.STONE.getDefaultState());
        }
        BlockPos start = test.getAbsolutePos(new BlockPos(1, 2, 1)), end = test.getAbsolutePos(new BlockPos(5, 2, 1));
        var search = new LandRouteSearch(start, end, 64);
        while (!search.done()) search.step(world, 512);
        var route = search.result();
        test.assertTrue(route.size() > 1, "A road around the wall is found");
        test.assertTrue(
                route.stream()
                        .anyMatch(p -> p.getZ()
                                == test.getAbsolutePos(new BlockPos(0, 0, 6)).getZ()),
                "The road goes through the gap rather than over the two-high wall");
        for (int i = 1; i < route.size(); i++)
            test.assertTrue(LandRoutes.connected(world, route.get(i - 1), route.get(i)), "Every step is drivable");
        var short_ = new LandRouteSearch(start, end, 6);
        while (!short_.done()) short_.step(world, 512);
        test.assertTrue(short_.result().isEmpty(), "A route longer than the allowed range is not returned");
        // Lowering the wall to one block lets the wagon climb straight over it.
        for (int z = 1; z < 6; z++) set(test, 3, 3, z, Blocks.AIR.getDefaultState());
        var climb = new LandRouteSearch(start, end, 64);
        while (!climb.done()) climb.step(world, 512);
        test.assertTrue(
                climb.result().size() == 5 && climb.result().get(2).getY() == start.getY() + 1,
                "Over a one-block wall the road climbs and drops back: " + climb.result());
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "wagon_depot_rules")
    public void depotsTakeHitchingPostsAndOnlyWagons(TestContext test) {
        var world = test.getWorld();
        floor(test);
        var depot = depot(test, new BlockPos(3, 2, 1), Direction.SOUTH);
        var hitch =
                RiverDeliveryContent.HITCHING_POST.getDefaultState().with(HitchingPostBlock.FACING, Direction.SOUTH);
        set(test, 2, 2, 1, hitch);
        set(test, 1, 2, 1, hitch);
        set(test, 4, 2, 1, hitch.with(HitchingPostBlock.FACING, Direction.NORTH));
        depot.invalidateLayout();
        test.assertTrue(
                depot.berthPositions().size() == 3,
                "Two connected posts on one side add two bays; a post facing the other way adds none: "
                        + depot.berthPositions());
        test.assertTrue(
                HitchingPostBlock.owner(world, test.getAbsolutePos(new BlockPos(1, 2, 1)), hitch)
                        .equals(depot.getPos()),
                "The outer post belongs to the depot through the inner one");
        set(test, 4, 2, 1, hitch);
        depot.invalidateLayout();
        test.assertTrue(depot.berthPositions().size() == 4, "A matching post on the other side adds a bay");
        // A river landing and a skiff are refused, with reasons.
        set(test, 6, 1, 6, Blocks.WATER.getDefaultState());
        BlockPos landingPos = test.getAbsolutePos(new BlockPos(6, 1, 5));
        world.setBlockState(
                landingPos,
                RiverDeliveryContent.LANDING
                        .getDefaultState()
                        .with(RiverDeliveryLandingBlock.FACING, Direction.SOUTH)
                        .with(RiverDeliveryLandingBlock.WATERLOGGED, true),
                FLAGS);
        var landing = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(landingPos);
        test.assertTrue(!landing.land(), "A Delivery Landing is not a depot");
        test.assertTrue(depot.linkProblem(landing) != null, "A depot cannot route to a river landing");
        test.assertTrue(landing.linkProblem(depot) != null, "A landing cannot route to a depot");
        var skiff = FisheryEntities.TRANSPORT_SKIFF.create(world);
        skiff.refreshPositionAndAngles(Vec3d.of(depot.launchWater()).add(.5, LandRoutes.RIDE, .5), 0, 0);
        test.assertTrue(
                depot.checkAssignment(skiff).status() == RiverDeliveryLandingBlockEntity.AssignmentStatus.WRONG_HULL,
                "A depot refuses a Transport Skiff");
        var wagon = FisheryEntities.CARGO_WAGON.create(world);
        test.assertTrue(
                wagon.isWagon() && wagon.isTransportSkiff() && wagon.availableCargoSlots() == 18,
                "A Cargo Wagon is a cargo hull with the Transport Skiff's hold and module sockets");
        test.assertTrue(
                landing.checkAssignment(wagon).status() == RiverDeliveryLandingBlockEntity.AssignmentStatus.WRONG_HULL,
                "A river landing refuses a Cargo Wagon");
        test.assertTrue(
                RiverSkiffItem.recovered(wagon).isOf(FisheryContent.CARGO_WAGON_ITEM),
                "A packed-up wagon returns a Cargo Wagon item");
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "wagon_hub_roads", tickLimit = 400)
    public void hubFindsRoadsBetweenDepotsAndSendsTheirClimbs(TestContext test) {
        var world = test.getWorld();
        arena(test);
        for (int z = 1; z < 7; z++) set(test, 3, 2, z, Blocks.STONE.getDefaultState());
        var a = depot(test, new BlockPos(1, 2, 1), Direction.SOUTH);
        var b = depot(test, new BlockPos(6, 2, 1), Direction.SOUTH);
        BlockPos hubPos = test.getAbsolutePos(new BlockPos(5, 2, 5));
        world.setBlockState(hubPos, RiverDeliveryContent.HUB.getDefaultState(), FLAGS);
        var hub = (TransportHubBlockEntity) world.getBlockEntity(hubPos);
        test.runAtEveryTick(() -> {
            TransportHubManager.touch(world, a);
            TransportHubManager.touch(world, b);
            hub.planNetwork(TransportHubManager.terminals(world, hubPos));
            hub.stepPlanning(512);
            // Earlier batches leave landings and depots within the hub's radius, and the shared river cache can
            // publish their routes first, so look for this pair's road among all the candidates.
            var route = hub.candidateRoutes().stream()
                    .filter(r -> r.start().equals(a.getPos()) && r.end().equals(b.getPos())
                            || r.start().equals(b.getPos()) && r.end().equals(a.getPos()))
                    .findFirst()
                    .orElse(null);
            if (route == null) return;
            BlockPos from = route.start().equals(a.getPos()) ? a.launchWater() : b.launchWater(),
                    to = route.start().equals(a.getPos()) ? b.launchWater() : a.launchWater();
            test.assertTrue(
                    route.path().getFirst().equals(from)
                            && route.path().getLast().equals(to),
                    "The hub's road joins the two depot bays");
            test.assertTrue(
                    route.path().stream()
                            .anyMatch(p -> p.getY() == a.launchWater().getY() + 1),
                    "The road climbs over the rise");
            test.assertTrue(
                    !hub.plannedRoute(a.launchWater(), b.launchWater(), a.maxRouteSteps(), true)
                            .isEmpty(),
                    "A depot's journey reuses the hub's road");
            // The road and the depots' land flag survive the client message, climbs included.
            var landings = List.of(
                    new TransportHubPayload.LandingView(
                            a.getPos(),
                            a.generationId(),
                            "A",
                            0,
                            320,
                            1,
                            0,
                            false,
                            false,
                            true,
                            false,
                            BlockPos.ORIGIN,
                            "Any",
                            List.of(),
                            false,
                            "Any",
                            true),
                    new TransportHubPayload.LandingView(
                            b.getPos(),
                            b.generationId(),
                            "B",
                            0,
                            320,
                            1,
                            0,
                            false,
                            false,
                            true,
                            false,
                            BlockPos.ORIGIN,
                            "Any",
                            List.of(),
                            false,
                            "Any",
                            true));
            var payload = new TransportHubPayload(
                    UUID.randomUUID(),
                    hubPos,
                    hub.generationId(),
                    1,
                    true,
                    false,
                    100,
                    "",
                    List.of(),
                    landings,
                    List.of(),
                    List.of(route),
                    1,
                    1,
                    false,
                    1);
            RegistryByteBuf buffer = new RegistryByteBuf(Unpooled.buffer(), world.getRegistryManager());
            TransportHubPayload.CODEC.encode(buffer, payload);
            test.assertTrue(
                    payload.equals(TransportHubPayload.CODEC.decode(buffer)) && buffer.readableBytes() == 0,
                    "A climbing road and the depot flag round-trip through the hub message");
            test.complete();
        });
        test.runAtTick(
                380,
                () -> test.assertTrue(
                        false,
                        "The hub must find the road between this test's depots: "
                                + hub.candidateRoutes().size() + " other candidates"));
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "wagon_placement")
    public void wagonsAreOnlySetDownOnDrivableGround(TestContext test) {
        var world = test.getWorld();
        floor(test);
        set(test, 4, 2, 4, Blocks.WATER.getDefaultState());
        PlayerEntity player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.CARGO_WAGON_ITEM, 1));
        BlockPos wet = test.getAbsolutePos(new BlockPos(4, 1, 4));
        ActionResult refused = FisheryContent.CARGO_WAGON_ITEM.useOnBlock(new ItemUsageContext(
                player, Hand.MAIN_HAND, new BlockHitResult(wet.toCenterPos(), Direction.UP, wet, false)));
        test.assertTrue(!refused.isAccepted(), "A wagon is not set down in water");
        BlockPos dry = test.getAbsolutePos(new BlockPos(1, 1, 1));
        ActionResult accepted = FisheryContent.CARGO_WAGON_ITEM.useOnBlock(new ItemUsageContext(
                player, Hand.MAIN_HAND, new BlockHitResult(dry.toCenterPos(), Direction.UP, dry, false)));
        test.assertTrue(
                accepted.isAccepted() && player.getMainHandStack().isEmpty(),
                "A wagon is set down on firm ground, using the item");
        var wagon = world.getEntitiesByClass(
                        FisherySkiffEntity.class, new net.minecraft.util.math.Box(dry.up()).expand(1), w -> true)
                .getFirst();
        test.assertTrue(
                Math.abs(wagon.getY() - (dry.getY() + 1 + LandRoutes.RIDE)) < 1e-6,
                "The wagon stands at its ride height above the ground");
        test.complete();
    }
}
