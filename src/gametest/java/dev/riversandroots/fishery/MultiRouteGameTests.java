package dev.riversandroots.fishery;

import static dev.riversandroots.fishery.CarrierHutGameTests.arena;
import static dev.riversandroots.fishery.CarrierHutGameTests.carried;
import static dev.riversandroots.fishery.CarrierHutGameTests.count;
import static dev.riversandroots.fishery.CarrierHutGameTests.hirer;
import static dev.riversandroots.fishery.CarrierHutGameTests.hut;
import static dev.riversandroots.fishery.CarrierHutGameTests.set;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/** Several routes from one stop: a Porter Hut with a Cogling per route, and a depot widened by a Hitching Post. */
public final class MultiRouteGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private static RiverDeliveryLandingBlockEntity depot(TestContext test, int x, int z, Direction facing) {
        BlockPos pos = test.getAbsolutePos(new BlockPos(x, 2, z));
        test.getWorld()
                .setBlockState(
                        pos,
                        RiverDeliveryContent.DEPOT.getDefaultState().with(RiverDeliveryLandingBlock.FACING, facing),
                        FLAGS);
        var depot = (RiverDeliveryLandingBlockEntity) test.getWorld().getBlockEntity(pos);
        TransportHubManager.touch(test.getWorld(), depot);
        return depot;
    }

    @SuppressWarnings("unchecked")
    private static <T extends BlockEntity> T reload(TestContext test, T entity, NbtCompound saved) {
        var registries = test.getWorld().getRegistryManager();
        return (T) BlockEntity.createFromNbt(entity.getPos(), entity.getCachedState(), saved, registries);
    }

    @GameTest(
            templateName = FabricGameTest.EMPTY_STRUCTURE,
            batchId = "porter_hut_routes",
            skyAccess = true,
            tickLimit = 2400)
    public void aPorterHutRunsOneRoutePerCoglingAndKeepsEveryRouteOnReload(TestContext test) {
        var world = test.getWorld();
        arena(test);
        var depotA = depot(test, 1, 1, Direction.EAST);
        var depotB = depot(test, 6, 1, Direction.EAST);
        var depotC = depot(test, 6, 6, Direction.EAST);
        var a = hut(test, 1, 2, Direction.SOUTH);
        var b = hut(test, 6, 2, Direction.SOUTH);
        var c = hut(test, 6, 5, Direction.NORTH);
        test.assertTrue(a.storage() != null && b.storage() != null && c.storage() != null, "Each hut serves a depot");
        test.assertTrue(a.name().equals("Porter Hut"), "A new hut is called a Porter Hut: " + a.name());

        test.assertTrue(a.link(0, world, b) == null, "Route 1 carries to B");
        String twice = a.link(1, world, b);
        test.assertTrue(
                twice != null && twice.contains("already carries to"), "A second route to the same hut is refused");
        test.assertTrue(a.link(1, world, c) == null, "Route 2 carries to C");
        test.assertTrue(a.linkedRoutes() == 2 && a.freeRoute() == 2, "Two routes are linked and the third is free");
        test.assertTrue(a.routeTo(c.getPos(), c.generationId()) == 1, "The hut knows which route goes to C");
        test.assertTrue(
                a.path(1).getFirst().equals(a.door()) && a.path(1).getLast().equals(c.door()),
                "Route 2 has its own footpath, door to door");

        a.setFilter(0, CargoFilter.of(new ItemStack(Items.OAK_LOG)));
        a.setFilter(1, CargoFilter.of(new ItemStack(Items.COBBLESTONE)));
        depotA.setStack(0, new ItemStack(Items.OAK_LOG, 8));
        depotA.setStack(1, new ItemStack(Items.COBBLESTONE, 8));

        // One Cogling staffs only the first linked route; the second waits for a Cogling of its own.
        test.assertTrue(a.installCrew(hirer(test, a, 1), Hand.MAIN_HAND), "The hut hires a first Cogling");
        test.assertTrue(a.staffed(0) && !a.staffed(1), "One Cogling staffs route 1 only");

        boolean[] waited = {false}, hired = {false}, saved = {false};
        test.runAtEveryTick(() -> {
            var crew = a.loadedPorters(world);
            int logs = count(depotA, Items.OAK_LOG)
                    + count(depotB, Items.OAK_LOG)
                    + count(depotC, Items.OAK_LOG)
                    + carried(crew, Items.OAK_LOG);
            int stone = count(depotA, Items.COBBLESTONE)
                    + count(depotB, Items.COBBLESTONE)
                    + count(depotC, Items.COBBLESTONE)
                    + carried(crew, Items.COBBLESTONE);
            test.assertTrue(logs == 8 && stone == 8, "Nothing is lost or doubled across two routes");
            test.assertTrue(count(depotC, Items.OAK_LOG) == 0, "Logs only travel route 1, to B");
            test.assertTrue(count(depotB, Items.COBBLESTONE) == 0, "Cobblestone only travels route 2, to C");
            if (!hired[0]) {
                test.assertTrue(count(depotC, Items.COBBLESTONE) == 0, "An unstaffed route carries nothing");
                if (a.status(1) == CarrierHutBlockEntity.Status.NEEDS_PORTER) waited[0] = true;
                if (waited[0] && count(depotB, Items.OAK_LOG) == 8) {
                    test.assertTrue(a.installCrew(hirer(test, a, 1), Hand.MAIN_HAND), "A second Cogling is hired");
                    test.assertTrue(a.staffed(1), "The second Cogling staffs route 2");
                    hired[0] = true;
                }
                return;
            }
            if (!saved[0]
                    && count(depotC, Items.COBBLESTONE) == 8
                    && crew.stream().allMatch(w -> w.porter().atHome() && !w.hasCargo())) {
                saved[0] = true;
                var registries = world.getRegistryManager();
                NbtCompound nbt = a.createNbtWithIdentifyingData(registries);
                var copy = reload(test, a, nbt);
                test.assertTrue(copy.linkedRoutes() == 2, "Both routes survive a reload");
                test.assertTrue(
                        copy.routeTo(c.getPos(), c.generationId()) == 1
                                && copy.path(1).equals(a.path(1))
                                && copy.cargoFilter(1).matches(new ItemStack(Items.COBBLESTONE))
                                && !copy.cargoFilter(1).matches(new ItemStack(Items.OAK_LOG)),
                        "Route 2 reloads with its destination, footpath and samples");

                // A hut saved before huts had several routes keeps its one route as route 1.
                NbtCompound legacy = nbt.copy();
                NbtCompound first =
                        legacy.getList("Routes", NbtElement.COMPOUND_TYPE).getCompound(0);
                legacy.remove("Routes");
                for (String key : first.getKeys())
                    legacy.put(key, first.get(key).copy());
                var old = reload(test, a, legacy);
                test.assertTrue(
                        old.linkedRoutes() == 1
                                && old.routeTo(b.getPos(), b.generationId()) == 0
                                && old.path(0).equals(a.path(0)),
                        "An older single-route hut loads its route as route 1");
                test.assertTrue(a.clearRoute(1) && a.linkedRoutes() == 1, "Route 2 can be cleared on its own");
                test.assertTrue(a.routeTo(b.getPos(), b.generationId()) == 0, "Route 1 is untouched by that");
                test.complete();
            }
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "depot_routes", skyAccess = true)
    public void eachHitchingPostOpensAnotherDepotRoute(TestContext test) {
        arena(test);
        var a = depot(test, 3, 1, Direction.SOUTH);
        var b = depot(test, 1, 6, Direction.NORTH);
        var c = depot(test, 6, 6, Direction.NORTH);
        test.assertTrue(a.routeCapacity() == 1 && a.visibleRoutes() == 1, "A bare depot runs one route");
        test.assertTrue(a.configureDestination(0, b), "Route 1 links to B");
        String full = a.linkProblem(1, c);
        test.assertTrue(
                full != null && full.contains("Hitching Post"), "A second route needs a Hitching Post: " + full);
        test.assertTrue(a.freeRoute() < 0, "With one berth and route 1 linked nothing is free");

        var hitch =
                RiverDeliveryContent.HITCHING_POST.getDefaultState().with(HitchingPostBlock.FACING, Direction.SOUTH);
        set(test, 2, 2, 1, hitch);
        a.invalidateLayout();
        test.assertTrue(a.routeCapacity() == 2, "A Hitching Post opens a second route");
        test.assertTrue(a.freeRoute() == 1, "Route 2 is free");
        String duplicate = a.linkProblem(1, b);
        test.assertTrue(
                duplicate != null && duplicate.contains("already goes to"), "Two routes never share a destination");
        test.assertTrue(a.configureDestination(1, c), "Route 2 links to C");
        test.assertTrue(
                a.linkedRoutes() == 2
                        && a.routeTo(b.getPos(), b.generationId()) == 0
                        && a.routeTo(c.getPos(), c.generationId()) == 1
                        && c.getPos().equals(a.destination(1)),
                "Each route keeps its own destination");
        a.setFilter(1, CargoFilter.of(new ItemStack(Items.COBBLESTONE)));
        test.assertTrue(a.cargoFilter(0).any(), "Route 1's samples are its own");

        var copy =
                reload(test, a, a.createNbtWithIdentifyingData(test.getWorld().getRegistryManager()));
        test.assertTrue(
                copy.linkedRoutes() == 2
                        && c.getPos().equals(copy.destination(1))
                        && copy.cargoFilter(1).matches(new ItemStack(Items.COBBLESTONE))
                        && copy.cargoFilter(0).any(),
                "Both routes and their samples survive a reload");

        // Taking the post away keeps route 2 visible so it can still be seen and cleared.
        set(test, 2, 2, 1, net.minecraft.block.Blocks.AIR.getDefaultState());
        a.invalidateLayout();
        test.assertTrue(a.routeCapacity() == 1 && a.visibleRoutes() == 2, "A stranded route is still shown");
        test.assertTrue(a.canClearRoute(1) && a.clearRoute(1), "The stranded route can be cleared");
        test.assertTrue(a.visibleRoutes() == 1 && a.linkedRoutes() == 1, "Then only route 1 is left");
        test.complete();
    }
}
