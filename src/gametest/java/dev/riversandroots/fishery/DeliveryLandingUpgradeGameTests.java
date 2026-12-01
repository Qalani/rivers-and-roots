package dev.riversandroots.fishery;

import java.util.*;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Native physical modules, bounded fleets and real parcel conservation across concurrent trips. */
public final class DeliveryLandingUpgradeGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private record Fixture(
            RiverDeliveryLandingBlockEntity source,
            RiverDeliveryLandingBlockEntity target,
            List<FisherySkiffEntity> boats) {}

    private static RiverDeliveryLandingBlockEntity landing(
            TestContext test, BlockPos relative, Direction front, int berths) {
        var world = test.getWorld();
        BlockPos pos = test.getAbsolutePos(relative);
        for (int dx = -3; dx <= 3; dx++)
            for (int y = 1; y <= 4; y++) world.setBlockState(pos.add(dx, y, 0), Blocks.AIR.getDefaultState(), FLAGS);
        world.setBlockState(
                pos,
                RiverDeliveryContent.LANDING
                        .getDefaultState()
                        .with(RiverDeliveryLandingBlock.FACING, front)
                        .with(RiverDeliveryLandingBlock.WATERLOGGED, true),
                FLAGS);
        for (int n = 0; n < berths - 1; n++) {
            Direction side = n % 2 == 0 ? front.rotateYClockwise() : front.rotateYCounterclockwise();
            int distance = n / 2 + 1;
            world.setBlockState(
                    pos.offset(side, distance),
                    FisheryContent.DOCK
                            .getDefaultState()
                            .with(FisheryUpgradeBlock.FACING, front)
                            .with(FisheryUpgradeBlock.WATERLOGGED, true),
                    FLAGS);
        }
        var result = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(pos);
        result.invalidateLayout();
        return result;
    }

    private static Fixture fixture(TestContext test, int count) {
        SustainableFisheryGameTests.river(test, 1, false);
        var source = landing(test, new BlockPos(12, 5, 17), Direction.SOUTH, count);
        var target = landing(test, new BlockPos(36, 5, 23), Direction.NORTH, count);
        var player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.CREW_ITEM, 2));
        player.setPosition(source.getPos().toCenterPos().add(0, 1, 0));
        test.assertTrue(source.installCrew(player, Hand.MAIN_HAND), "A real source worker is hired");
        player.setPosition(target.getPos().toCenterPos().add(0, 1, 0));
        test.assertTrue(target.installCrew(player, Hand.MAIN_HAND), "A real receiving worker is hired");
        test.assertTrue(source.configureDestination(target), "The route links distinct physical landings");
        List<FisherySkiffEntity> boats = new ArrayList<>();
        for (BlockPos berth : source.berthPositions()) {
            var boat = FisheryTestProvisioning.placeTransportCrewed(
                    test, berth.offset(source.launchFacing()), source.launchFacing());
            test.assertTrue(
                    source.assignSkiff(boat), "Every real connected dock accepts a separately crafted transport boat");
            boats.add(boat);
        }
        return new Fixture(source, target, List.copyOf(boats));
    }

    private static int logs(net.minecraft.inventory.Inventory inv) {
        int n = 0;
        for (int i = 0; i < inv.size(); i++)
            if (inv.getStack(i).isOf(Items.OAK_LOG)) n += inv.getStack(i).getCount();
        return n;
    }

    private static int total(Fixture f) {
        int n = logs(f.source) + logs(f.target);
        for (var boat : f.boats) n += logs(boat);
        for (var worker : new FisheryDockhandEntity[] {f.source.loadedWorker(), f.target.loadedWorker()})
            if (worker != null && worker.carriedStack().isOf(Items.OAK_LOG))
                n += worker.carriedStack().getCount();
        return n;
    }

    private static String trace(Fixture f) {
        Vec3d base = Vec3d.of(f.source.getPos());
        List<String> states = new ArrayList<>();
        for (var view : f.source.boatViews()) {
            var boat = f.boats.stream()
                    .filter(b -> b.getUuid().equals(view.id()))
                    .findFirst()
                    .orElse(null);
            states.add(view.berth().subtract(f.source.getPos()) + ":" + view.phase() + "/" + view.status() + "@"
                    + (int) view.travel()
                    + (boat == null
                            ? " absent"
                            : " cargo=" + logs(boat) + " pos=" + boat.getPos().subtract(base)));
        }
        return states + " worker="
                + (f.source.loadedWorker() == null
                        ? "absent"
                        : f.source.loadedWorker().getPos().subtract(base)) + " receiver="
                + (f.target.loadedWorker() == null
                        ? "absent"
                        : f.target.loadedWorker().getPos().subtract(Vec3d.of(f.target.getPos())));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_upgrade_fleet",
            skyAccess = true,
            tickLimit = 6500)
    public void threeSuppliedSkiffsUseSeparateDocksAndConcurrentSavedJourneysWithOneWorker(TestContext test) {
        Fixture f = fixture(test, 3);
        f.source.setStack(0, new ItemStack(Items.OAK_LOG, 64));
        Set<UUID> worked = new HashSet<>();
        boolean[] concurrent = {false}, restored = {false}, returning = {false};
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    total(f) == 64,
                    "All sixty-four logs remain in exactly one real inventory throughout concurrent voyages: "
                            + trace(f));
            int away = 0;
            for (var boat : f.boats)
                if (!boat.isEmpty()
                        && boat.getPos()
                                        .squaredDistanceTo(f.source.mooringPosition(
                                                boat.berthPos() == null
                                                        ? f.source.getPos()
                                                        : f.source.boatViews().stream()
                                                                .filter(v -> v.id().equals(boat.getUuid()))
                                                                .findFirst()
                                                                .orElseThrow()
                                                                .berth()))
                                > 9) {
                    worked.add(boat.getUuid());
                    away++;
                }
            concurrent[0] |= away >= 2;
            if (concurrent[0] && !restored[0]) {
                NbtCompound saved = f.source.createNbt(test.getWorld().getRegistryManager());
                test.assertTrue(
                        saved.getList("DeliveryFleet", 10).size() == 3,
                        "Every active hull has an independent saved journey");
                f.source.read(saved, test.getWorld().getRegistryManager());
                restored[0] = true;
            }
            if (!returning[0] && worked.size() == 3 && logs(f.target) >= 48) {
                f.source.requestReturn();
                returning[0] = true;
            }
            if (returning[0]
                    && f.source.paused()
                    && f.source.loadedBoats().stream().allMatch(FisherySkiffEntity::isEmpty)) {
                test.assertTrue(
                        concurrent[0] && restored[0] && worked.size() == 3,
                        "All three boats perform useful work, with overlapping journeys and a fleet reload");
                test.assertTrue(total(f) == 64, "Requesting every boat home does not duplicate a completed delivery");
                test.complete();
            }
        });
        test.runAtTick(
                6400,
                () -> test.assertTrue(false, "The multi-boat fleet must complete useful work and return: " + trace(f)));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_upgrade_slots",
            skyAccess = true,
            tickLimit = 100)
    public void onlyConnectedPhysicalModulesIncreaseRangeStorageAndHandlingSpeed(TestContext test) {
        Fixture f = fixture(test, 1);
        var world = test.getWorld();
        var source = f.source;
        source.togglePaused();
        test.assertTrue(
                source.maxRouteSteps() == RiverDeliveryRoute.BASE_STEPS && source.handlingTicks() == 20,
                "An unupgraded landing has its original range and handling rate");
        BlockPos roof = source.getPos().up(),
                rear = source.getPos().offset(source.launchFacing().getOpposite());
        world.setBlockState(
                roof.east(3),
                DeliveryUpgrades.RANGE.getDefaultState().with(DeliveryUpgradeBlock.FACING, source.launchFacing()),
                FLAGS);
        source.invalidateLayout();
        test.assertTrue(
                source.maxRouteSteps() == RiverDeliveryRoute.BASE_STEPS,
                "An unconnected tower is decorative and cannot extend a route");
        world.setBlockState(
                roof,
                DeliveryUpgrades.RANGE.getDefaultState().with(DeliveryUpgradeBlock.FACING, source.launchFacing()),
                FLAGS);
        test.assertTrue(
                source.maxRouteSteps() == RiverDeliveryRoute.MAX_STEPS
                        && source.upgrades().range(),
                "The turret roof at the exact physical slot doubles route allowance");
        test.assertTrue(
                world.isSpaceEmpty(source.loadedWorker()), "The roof preserves the same-sized worker's real headroom");
        world.setBlockState(
                rear,
                DeliveryUpgrades.STORAGE.getDefaultState().with(DeliveryUpgradeBlock.FACING, source.launchFacing()),
                FLAGS);
        world.setBlockState(
                rear.up(),
                DeliveryUpgrades.CRANE.getDefaultState().with(DeliveryUpgradeBlock.FACING, source.launchFacing()),
                FLAGS);
        test.assertTrue(
                source.upgrades().storage() && source.handlingTicks() == 10,
                "The connected rear crate and its crane provide storage and faster actual handling");
        for (int i = 0; i < source.size(); i++) source.setStack(i, new ItemStack(Items.STONE, 64));
        test.assertTrue(
                source.insertCargo(new ItemStack(Items.OAK_LOG, 32)).isEmpty(),
                "Overflow enters actual rear-store inventory");
        var store = (DeliveryCargoStoreBlockEntity) world.getBlockEntity(rear);
        test.assertTrue(
                logs(store) == 32 && logs(source) == 0,
                "The additional thirty-two logs are in the separate store, not a virtual capacity number");
        world.setBlockState(rear, Blocks.AIR.getDefaultState(), FLAGS);
        source.invalidateLayout();
        int dropped = world
                .getEntitiesByClass(ItemEntity.class, new Box(rear).expand(2), e -> e.getStack()
                        .isOf(Items.OAK_LOG))
                .stream()
                .mapToInt(e -> e.getStack().getCount())
                .sum();
        test.assertTrue(
                dropped == 32
                        && source.handlingTicks() == 20
                        && !source.upgrades().storage(),
                "Removing the crate drops its exact inventory and disconnects the crane");
        world.setBlockState(roof, Blocks.AIR.getDefaultState(), FLAGS);
        test.assertTrue(
                source.maxRouteSteps() == RiverDeliveryRoute.BASE_STEPS,
                "Removing the roof immediately removes its range benefit");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_shared_dock_removal",
            skyAccess = true,
            tickLimit = 100)
    public void fiveSharedDockBerthsDoNotCreateBoatsAndBrokenInnerDocksReleaseRealCargoSafely(TestContext test) {
        Fixture f = fixture(test, 5);
        var source = f.source;
        var world = test.getWorld();
        source.togglePaused();
        test.assertTrue(
                source.berthPositions().size() == 5 && source.assignedSkiffs().size() == 5,
                "Four connected existing fishery dock blocks increase boat capacity to five supplied hulls");
        for (BlockPos berth : source.berthPositions())
            if (!berth.equals(source.getPos()))
                test.assertTrue(
                        source.getPos().equals(FisheryUpgrades.owner(world, berth, world.getBlockState(berth))),
                        "Each shared dock has exactly this transport owner");
        var extra = FisheryTestProvisioning.placeTransportCrewed(
                test, source.launchWater().south(2), source.launchFacing());
        test.assertFalse(source.assignSkiff(extra), "A sixth supplied hull cannot exceed physical berth capacity");
        Direction side = source.launchFacing().rotateYClockwise();
        Set<UUID> released = new HashSet<>();
        Map<UUID, Vec3d> positions = new HashMap<>();
        for (var view : source.boatViews())
            if (view.berth().equals(source.getPos().offset(side))
                    || view.berth().equals(source.getPos().offset(side, 2))) {
                var boat = f.boats.stream()
                        .filter(b -> b.getUuid().equals(view.id()))
                        .findFirst()
                        .orElseThrow();
                boat.setStack(0, new ItemStack(Items.OAK_LOG, 7));
                released.add(boat.getUuid());
                positions.put(boat.getUuid(), boat.getPos());
            }
        world.setBlockState(source.getPos().offset(side), Blocks.WATER.getDefaultState(), FLAGS);
        source.invalidateLayout();
        RiverDeliveryLandingBlockEntity.tick(world, source.getPos(), source.getCachedState(), source);
        test.assertTrue(
                source.assignedSkiffs().size() == 3 && source.berthPositions().size() == 3,
                "Breaking an inner dock disconnects that wing's two berths");
        for (var boat : f.boats)
            if (released.contains(boat.getUuid()))
                test.assertTrue(
                        boat.ownerPos() == null
                                && logs(boat) == 7
                                && boat.getPos().equals(positions.get(boat.getUuid())),
                        "Released craft retains its exact cargo and physical location");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_upgrade_legacy",
            skyAccess = true,
            tickLimit = 100)
    public void legacySingleBoatSaveMigratesToOneFleetMemberWithoutCopyingItsCargo(TestContext test) {
        Fixture f = fixture(test, 1);
        f.source.togglePaused();
        f.boats.getFirst().setStack(0, new ItemStack(Items.OAK_LOG, 11));
        var saved = f.source.createNbt(test.getWorld().getRegistryManager());
        saved.remove("DeliveryFleet");
        saved.remove("IncomingBoats");
        f.source.read(saved, test.getWorld().getRegistryManager());
        test.assertTrue(
                f.source.assignedSkiffs().equals(List.of(f.boats.getFirst().getUuid()))
                        && f.source.loadedBoat() == f.boats.getFirst(),
                "The old controller UUID becomes exactly one fleet member");
        test.assertTrue(
                logs(f.boats.getFirst()) == 11 && logs(f.source) == 0,
                "Migration retains the one real onboard inventory");
        var modern = f.source.createNbt(test.getWorld().getRegistryManager());
        f.source.read(modern, test.getWorld().getRegistryManager());
        test.assertTrue(
                modern.getList("DeliveryFleet", 10).size() == 1 && logs(f.boats.getFirst()) == 11,
                "Re-reading the new fleet state neither creates a hull nor copies its cargo");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "delivery_range_boundary",
            skyAccess = true,
            tickLimit = 600)
    public void rangeAllowanceRequiresTheRoofAndRejectsOverlongDestinationBeforeSearching(TestContext test) {
        Fixture f = fixture(test, 1);
        f.source.togglePaused();
        var far = new RiverDeliveryLandingBlockEntity(f.source.getPos().east(338), f.source.getCachedState());
        far.setWorld(test.getWorld());
        test.assertFalse(
                f.source.configureDestination(far),
                "A destination beyond the base allowance cannot be linked without a range tower");
        test.getWorld()
                .setBlockState(
                        f.source.getPos().up(),
                        DeliveryUpgrades.RANGE
                                .getDefaultState()
                                .with(DeliveryUpgradeBlock.FACING, f.source.launchFacing()),
                        FLAGS);
        test.assertTrue(
                f.source.configureDestination(far),
                "The installed physical range tower permits a 338-block endpoint candidate");
        var tooFar = new RiverDeliveryLandingBlockEntity(f.source.getPos().east(658), f.source.getCachedState());
        tooFar.setWorld(test.getWorld());
        test.assertFalse(
                f.source.configureDestination(tooFar),
                "Even an upgraded source rejects endpoints beyond its bounded maximum");
        test.assertTrue(f.source.route().isEmpty(), "Linking endpoints alone never invents a navigable river route");
        test.assertTrue(
                f.source.configureDestination(f.target),
                "Restore the real nearby endpoint for failed-search reservation coverage");
        for (int z = 18; z <= 22; z++)
            for (int y = 5; y <= 7; y++)
                test.getWorld()
                        .setBlockState(
                                test.getAbsolutePos(new BlockPos(25, y, z)), Blocks.STONE.getDefaultState(), FLAGS);
        f.source.setStack(0, new ItemStack(Items.OAK_LOG, 16));
        f.source.togglePaused();
        int[] stage = {0};
        test.runAtEveryTick(() -> {
            int claims = f.target
                    .createNbt(test.getWorld().getRegistryManager())
                    .getList("IncomingBoats", 10)
                    .size();
            if (stage[0] == 0 && claims > 0 && f.source.phaseName().equals("HOME")) {
                f.source.togglePaused();
                test.assertTrue(
                        f.target
                                .createNbt(test.getWorld().getRegistryManager())
                                .getList("IncomingBoats", 10)
                                .isEmpty(),
                        "Pausing an unused planner releases its destination berth");
                f.source.togglePaused();
                stage[0] = 1;
            } else if (stage[0] == 1 && claims > 0 && f.source.phaseName().equals("HOME")) {
                test.assertTrue(
                        f.source.configureDestination(far), "An idle planner can be linked to another endpoint");
                test.assertTrue(
                        f.target
                                .createNbt(test.getWorld().getRegistryManager())
                                .getList("IncomingBoats", 10)
                                .isEmpty(),
                        "Relinking releases the previous endpoint's unused berth immediately");
                test.assertTrue(
                        f.source.configureDestination(f.target),
                        "Restore the real endpoint for a live blocked-water search");
                stage[0] = 2;
            } else if (stage[0] == 2
                    && f.source.status() == RiverDeliveryLandingBlockEntity.Status.NO_SURVEY
                    && claims == 0) {
                test.assertTrue(
                        f.boats.getFirst().isEmpty() && logs(f.source) == 16,
                        "A failed physical route retains all source cargo and releases its unused destination reservation");
                test.getWorld()
                        .setBlockState(
                                test.getAbsolutePos(new BlockPos(12, 6, 14)), Blocks.AIR.getDefaultState(), FLAGS);
                test.assertTrue(
                        f.source.configureDestination(f.target), "Reset the planner after its survey table is removed");
                stage[0] = 3;
            } else if (stage[0] == 3 && f.source.status() == RiverDeliveryLandingBlockEntity.Status.NO_SURVEY) {
                test.assertTrue(
                        claims == 0 && f.boats.getFirst().isEmpty() && logs(f.source) == 16,
                        "Missing survey evidence also releases an unused destination berth without taking cargo");
                test.complete();
            }
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "delivery_unloaded_side_dock", tickLimit = 60)
    public void savedSideDockAssignmentsAndIncomingClaimsSurviveARealUnloadedChunkBoundary(TestContext test) {
        var world = test.getWorld();
        BlockPos origin = test.getAbsolutePos(BlockPos.ORIGIN);
        int cx = origin.getX() >> 4, cz = origin.getZ() >> 4, probes = 0;
        while (world.getChunkManager().getWorldChunk(cx, cz) != null && probes++ < 2048) cx++;
        test.assertTrue(
                probes > 0 && probes < 2048,
                "The fixture locates the actual loaded frontier without requesting terrain");
        BlockPos core = new BlockPos(cx * 16 - 1, origin.getY() + 3, cz * 16 + 8), peerPos = core.west(4);
        for (int dx = -7; dx <= 0; dx++)
            for (int dz = -2; dz <= 3; dz++) {
                BlockPos water = core.add(dx, 0, dz);
                world.setBlockState(water.down(), Blocks.DIRT.getDefaultState(), FLAGS);
                world.setBlockState(water, Blocks.WATER.getDefaultState(), FLAGS);
                for (int y = 1; y <= 4; y++) world.setBlockState(water.up(y), Blocks.AIR.getDefaultState(), FLAGS);
            }
        var state = RiverDeliveryContent.LANDING
                .getDefaultState()
                .with(RiverDeliveryLandingBlock.FACING, Direction.SOUTH)
                .with(RiverDeliveryLandingBlock.WATERLOGGED, true);
        world.setBlockState(core, state, FLAGS);
        world.setBlockState(peerPos, state, FLAGS);
        var landing = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(core);
        var peer = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(peerPos);
        landing.togglePaused();
        peer.togglePaused();
        test.assertTrue(peer.configureDestination(landing), "The incoming voyage belongs to a real loaded source");
        var ownBoat = FisheryTestProvisioning.placeTransportCrewed(test, landing.launchWater(), Direction.SOUTH);
        var incomingBoat = FisheryTestProvisioning.placeTransportCrewed(test, peer.launchWater(), Direction.SOUTH);
        test.assertTrue(
                landing.assignSkiff(ownBoat) && peer.assignSkiff(incomingBoat),
                "Two original physical hulls acquire their real controller identities");
        ownBoat.setStack(0, new ItemStack(Items.OAK_LOG, 7));
        BlockPos hiddenInner = core.east(), hiddenOuter = core.east(2);
        // Restore a prior save whose side berths have not loaded yet; the real hulls keep their inventories.
        var ownSaved = landing.createNbt(world.getRegistryManager());
        var peerSaved = peer.createNbt(world.getRegistryManager());
        ownSaved.getList("DeliveryFleet", 10).getCompound(0).putLong("HomeBerth", hiddenInner.asLong());
        peerSaved.getList("DeliveryFleet", 10).getCompound(0).putLong("ArrivalBerth", hiddenOuter.asLong());
        var claim = new NbtCompound();
        claim.putUuid("Boat", incomingBoat.getUuid());
        claim.putLong("Source", peerPos.asLong());
        claim.putUuid("Generation", peer.generationId());
        claim.putLong("Berth", hiddenOuter.asLong());
        var claims = new NbtList();
        claims.add(claim);
        ownSaved.put("IncomingBoats", claims);
        peer.read(peerSaved, world.getRegistryManager());
        landing.read(ownSaved, world.getRegistryManager());
        test.assertTrue(
                world.getChunkManager().getWorldChunk(cx, cz) == null,
                "Both expected side docks are genuinely in an unloaded chunk");
        int unloadedX = cx, unloadedZ = cz;
        boolean[] finishing = {false};
        test.runAtEveryTick(() -> {
            if (finishing[0]) return;
            RiverDeliveryLandingBlockEntity.tick(world, core, state, landing);
            RiverDeliveryLandingBlockEntity.tick(world, peerPos, state, peer);
            test.assertTrue(
                    landing.ownsSkiff(ownBoat.getUuid()) && core.equals(ownBoat.ownerPos()) && logs(ownBoat) == 7,
                    "An unobserved dock is not treated as a demolished dock or a lost cargo inventory");
            test.assertTrue(
                    landing.createNbt(world.getRegistryManager())
                                    .getList("IncomingBoats", 10)
                                    .size()
                            == 1,
                    "Periodic cleanup preserves the incoming berth until its chunk can be inspected");
            test.assertTrue(
                    world.getChunkManager().getWorldChunk(unloadedX, unloadedZ) == null,
                    "Reconciliation and reservation cleanup never load the adjacent dock chunk");
        });
        test.runAtTick(25, () -> {
            finishing[0] = true;
            var saved = landing.createNbt(world.getRegistryManager());
            landing.read(saved, world.getRegistryManager());
            test.assertTrue(
                    landing.ownsSkiff(ownBoat.getUuid())
                            && saved.getList("IncomingBoats", 10).size() == 1,
                    "A second save retains both the assigned hull and the pending arrival");
            // The fixture now explicitly loads the saved dock blocks, simulating the player returning.
            var dock = FisheryContent.DOCK
                    .getDefaultState()
                    .with(FisheryUpgradeBlock.FACING, Direction.SOUTH)
                    .with(FisheryUpgradeBlock.WATERLOGGED, true);
            world.setBlockState(hiddenInner, dock, FLAGS);
            world.setBlockState(hiddenOuter, dock, FLAGS);
            landing.invalidateLayout();
            RiverDeliveryLandingBlockEntity.tick(world, core, state, landing);
            test.assertTrue(
                    landing.berthPositions().size() == 3 && landing.ownsSkiff(ownBoat.getUuid()) && logs(ownBoat) == 7,
                    "Loading the real connected docks restores their capacity without replacing the saved boat or cargo");
            world.setBlockState(hiddenInner, Blocks.WATER.getDefaultState(), FLAGS);
            landing.invalidateLayout();
            RiverDeliveryLandingBlockEntity.tick(world, core, state, landing);
            test.assertTrue(
                    !landing.ownsSkiff(ownBoat.getUuid()) && ownBoat.ownerPos() == null && logs(ownBoat) == 7,
                    "An actually removed, loaded dock still releases the original cargo-carrying hull");
            ownBoat.discard();
            incomingBoat.discard();
            world.setBlockState(core, Blocks.AIR.getDefaultState(), FLAGS);
            world.setBlockState(peerPos, Blocks.AIR.getDefaultState(), FLAGS);
            test.complete();
        });
    }
}
