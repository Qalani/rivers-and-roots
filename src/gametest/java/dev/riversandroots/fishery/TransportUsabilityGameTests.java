package dev.riversandroots.fishery;

import dev.riversandroots.block.ModBlocks;
import java.util.List;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.GameMode;

/** Setup, editing and throughput behaviour that keeps river deliveries easy to run. */
public final class TransportUsabilityGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    private record Fixture(RiverDeliveryLandingBlockEntity source, RiverDeliveryLandingBlockEntity target) {}

    /** The shared real river with two staffed landings; the source is linked but has no boat yet. */
    private static Fixture fixture(TestContext test) {
        SustainableFisheryGameTests.river(test, 1, false);
        var world = test.getWorld();
        BlockPos sourcePos = test.getAbsolutePos(new BlockPos(12, 5, 17)),
                targetPos = test.getAbsolutePos(new BlockPos(36, 5, 23));
        var source = landing(test, sourcePos, Direction.SOUTH);
        var target = landing(test, targetPos, Direction.NORTH);
        test.assertTrue(source.configureDestination(target), "Two staffed landings on one water level link");
        test.assertTrue(source.destinationMatches(target), "An idle fleet's link applies at once");
        return new Fixture(source, target);
    }

    private static RiverDeliveryLandingBlockEntity landing(TestContext test, BlockPos pos, Direction facing) {
        var world = test.getWorld();
        for (int y = 1; y <= 4; y++) world.setBlockState(pos.up(y), Blocks.AIR.getDefaultState(), FLAGS);
        world.setBlockState(
                pos,
                RiverDeliveryContent.LANDING
                        .getDefaultState()
                        .with(RiverDeliveryLandingBlock.FACING, facing)
                        .with(RiverDeliveryLandingBlock.WATERLOGGED, true),
                FLAGS);
        var landing = (RiverDeliveryLandingBlockEntity) world.getBlockEntity(pos);
        var player = test.createMockPlayer(GameMode.SURVIVAL);
        player.setStackInHand(Hand.MAIN_HAND, new ItemStack(FisheryContent.CREW_ITEM));
        player.setPosition(pos.toCenterPos().add(0, 1, 0));
        test.assertTrue(landing.installCrew(player, Hand.MAIN_HAND), "Each landing has its own crew");
        return landing;
    }

    private static void crane(TestContext test, RiverDeliveryLandingBlockEntity landing) {
        var world = test.getWorld();
        BlockPos rear = landing.getPos().offset(landing.launchFacing().getOpposite());
        world.setBlockState(
                rear,
                DeliveryUpgrades.STORAGE.getDefaultState().with(DeliveryUpgradeBlock.FACING, landing.launchFacing()),
                FLAGS);
        world.setBlockState(
                rear.up(),
                DeliveryUpgrades.CRANE.getDefaultState().with(DeliveryUpgradeBlock.FACING, landing.launchFacing()),
                FLAGS);
        landing.invalidateLayout();
        test.assertTrue(landing.upgrades().crane(), "The rear store and its crane connect to the landing");
    }

    private static int count(Inventory inventory, Item item) {
        int sum = 0;
        for (int i = 0; i < inventory.size(); i++)
            if (inventory.getStack(i).isOf(item)) sum += inventory.getStack(i).getCount();
        return sum;
    }

    private static int stored(TestContext test, RiverDeliveryLandingBlockEntity landing, Item item) {
        int sum = count(landing, item);
        BlockPos rear = landing.getPos().offset(landing.launchFacing().getOpposite());
        if (test.getWorld().getBlockEntity(rear) instanceof DeliveryCargoStoreBlockEntity store)
            sum += count(store, item);
        return sum;
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_sample_slots", skyAccess = true)
    public void sampleSlotsCopyTheCarriedItemIntoEitherFilterWithoutTakingIt(TestContext test) {
        Fixture f = fixture(test);
        var player = test.createMockCreativeServerPlayerInWorld();
        player.setPosition(f.source().getPos().toCenterPos().add(0, 1, 0));
        var menu = new RiverDeliveryScreenHandler(7, player.getInventory(), f.source());
        player.currentScreenHandler = menu;
        menu.setCursorStack(new ItemStack(Items.COD, 5));
        menu.onSlotClick(RiverDeliveryScreenHandler.FILTER_SLOT, 0, SlotActionType.PICKUP, player);
        menu.setCursorStack(new ItemStack(Items.SALMON, 3));
        menu.onSlotClick(RiverDeliveryScreenHandler.FILTER_SLOT + 4, 0, SlotActionType.PICKUP, player);
        test.assertTrue(
                menu.getCursorStack().isOf(Items.SALMON)
                        && menu.getCursorStack().getCount() == 3,
                "A sample is copied; the carried stack is never taken");
        test.assertTrue(
                f.source().cargoFilter().size() == 2
                        && f.source().cargoFilter().sample(0).isOf(Items.COD)
                        && f.source().cargoFilter().sample(1).isOf(Items.SALMON),
                "Samples pack into the outward filter in order: "
                        + f.source().cargoFilter().describe());
        menu.onSlotClick(RiverDeliveryScreenHandler.FILTER_SLOT + 2, 0, SlotActionType.PICKUP, player);
        test.assertTrue(f.source().cargoFilter().size() == 2, "The same item is never listed twice");
        menu.setCursorStack(new ItemStack(Items.STONE, 64));
        menu.onSlotClick(RiverDeliveryScreenHandler.RETURN_FILTER_SLOT, 0, SlotActionType.PICKUP, player);
        test.assertTrue(
                f.source().returnCargoFilter().first().isOf(Items.STONE)
                        && f.source().cargoFilter().size() == 2,
                "The Bring back grid edits only the return filter");
        menu.onSlotClick(RiverDeliveryScreenHandler.FILTER_SLOT, 1, SlotActionType.PICKUP, player);
        test.assertTrue(
                f.source().cargoFilter().size() == 1
                        && f.source().cargoFilter().first().isOf(Items.SALMON),
                "Right-clicking a sample removes it");
        menu.setCursorStack(ItemStack.EMPTY);
        menu.onSlotClick(RiverDeliveryScreenHandler.FILTER_SLOT, 0, SlotActionType.PICKUP, player);
        test.assertTrue(f.source().cargoFilter().any(), "An empty hand clears a sample; no samples means any cargo");
        test.assertTrue(
                menu.onButtonClick(player, 4) && f.source().returnCargoEnabled(), "The menu toggles return cargo");
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_filter_matching")
    public void plainSamplesMatchEveryStackOfAnItemAndNamedSamplesMatchExactly(TestContext test) {
        ItemStack worn = new ItemStack(Items.IRON_PICKAXE);
        worn.setDamage(100);
        ItemStack named = new ItemStack(Items.OAK_LOG);
        named.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Ship me"));
        CargoFilter plain = CargoFilter.of(new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.COD));
        test.assertTrue(plain.matches(worn), "A fresh pickaxe sample accepts a worn pickaxe");
        test.assertTrue(plain.matches(new ItemStack(Items.COD, 64)), "Several samples are alternatives");
        test.assertFalse(plain.matches(new ItemStack(Items.SALMON)), "Unlisted items are left behind");
        CargoFilter exact = CargoFilter.of(named);
        test.assertTrue(exact.matches(named.copyWithCount(10)), "A named sample accepts its own named stacks");
        test.assertFalse(exact.matches(new ItemStack(Items.OAK_LOG)), "A named sample rejects plain stacks");
        test.assertTrue(CargoFilter.ANY.matches(new ItemStack(Items.DIRT)), "No samples means any cargo");
        var lookup = test.getWorld().getRegistryManager();
        NbtCompound legacy = new NbtCompound();
        legacy.put("DeliveryFilter", new ItemStack(Items.COD).encode(lookup));
        test.assertTrue(
                CargoFilter.read(legacy, "DeliveryFilters", "DeliveryFilter", lookup)
                        .equals(CargoFilter.of(new ItemStack(Items.COD))),
                "A pre-1.30 single filter loads as one sample");
        NbtCompound saved = new NbtCompound();
        saved.put("DeliveryFilters", plain.write(lookup));
        test.assertTrue(
                CargoFilter.read(saved, "DeliveryFilters", "DeliveryFilter", lookup)
                        .equals(plain),
                "Multi-sample filters round-trip");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "transport_auto_adopt",
            skyAccess = true,
            tickLimit = 200)
    public void aCrewedSkiffAtALinkedLandingJoinsItsRouteWithoutTheHub(TestContext test) {
        Fixture f = fixture(test);
        var boat = FisheryTestProvisioning.placeTransportCrewed(
                test, f.source().launchWater(), f.source().launchFacing());
        var parked = FisheryTestProvisioning.placeTransportCrewed(
                test, f.target().launchWater(), f.target().launchFacing());
        test.runAtTick(120, () -> {
            test.assertTrue(
                    f.source().assignedSkiffs().contains(boat.getUuid()),
                    "The route's home landing takes on the launched, crewed boat");
            test.assertTrue(
                    f.target().assignedSkiffs().isEmpty() && parked.ownerPos() == null,
                    "A receiving landing without its own route never adopts a parked boat");
            test.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "transport_relink_while_away",
            skyAccess = true,
            tickLimit = 6000)
    public void aRouteChangeWhileBoatsAreAwayWaitsForThemThenApplies(TestContext test) {
        Fixture f = fixture(test);
        var third = landing(test, test.getAbsolutePos(new BlockPos(30, 5, 17)), Direction.SOUTH);
        var boat = FisheryTestProvisioning.placeTransportCrewed(
                test, f.source().launchWater(), f.source().launchFacing());
        test.assertTrue(f.source().assignSkiff(boat), "The boat belongs to the source");
        f.source().setStack(0, new ItemStack(Items.COD, 16));
        boolean[] requested = {false}, sawPending = {false};
        test.runAtEveryTick(() -> {
            test.assertTrue(
                    stored(test, f.source(), Items.COD)
                                    + stored(test, f.target(), Items.COD)
                                    + count(boat, Items.COD)
                                    + (f.source().loadedWorker().carriedStack().isOf(Items.COD)
                                            ? f.source()
                                                    .loadedWorker()
                                                    .carriedStack()
                                                    .getCount()
                                            : 0)
                                    + (f.target().loadedWorker().carriedStack().isOf(Items.COD)
                                            ? f.target()
                                                    .loadedWorker()
                                                    .carriedStack()
                                                    .getCount()
                                            : 0)
                            == 16,
                    "Every fish stays in exactly one inventory");
            if (!requested[0] && f.source().phaseName().equals("OUTBOUND")) {
                requested[0] = true;
                test.assertTrue(f.source().linkProblem(third) == null, "The third landing is a valid destination");
                test.assertTrue(f.source().configureDestination(third), "Linking is accepted while the boat is away");
                test.assertTrue(
                        f.source().routeChangePending() && f.source().destinationMatches(f.target()),
                        "The voyage under way keeps its destination");
            }
            if (requested[0] && f.source().routeChangePending()) sawPending[0] = true;
            if (requested[0] && f.source().destinationMatches(third)) {
                test.assertTrue(sawPending[0], "The change waited for the fleet");
                test.assertTrue(
                        stored(test, f.target(), Items.COD) == 16 && boat.isEmpty(),
                        "The voyage under way finished its delivery before the switch");
                test.assertFalse(f.source().routeChangePending(), "The queued change is applied once");
                test.complete();
            }
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "transport_crane_bulk",
            skyAccess = true,
            tickLimit = 3000)
    public void loadingCranesMoveWholeStacksBetweenStorageAndHold(TestContext test) {
        Fixture f = fixture(test);
        crane(test, f.source());
        crane(test, f.target());
        var boat = FisheryTestProvisioning.placeTransportCrewed(
                test, f.source().launchWater(), f.source().launchFacing());
        test.assertTrue(f.source().assignSkiff(boat), "The boat belongs to the source");
        // Two full stacks: more than the four-slot base hold takes.
        for (int i = 0; i < 2; i++) f.source().setStack(i, new ItemStack(Items.COBBLESTONE, 64));
        int hold = TransportSkiffModules.BASE_CARGO_SLOTS * TransportSkiffModules.STACK_LIMIT;
        int[] loadingStarted = {-1}, departed = {-1};
        test.runAtEveryTick(() -> {
            int total = stored(test, f.source(), Items.COBBLESTONE)
                    + stored(test, f.target(), Items.COBBLESTONE)
                    + count(boat, Items.COBBLESTONE);
            test.assertTrue(total == 128, "Crane transfers conserve every item: " + total);
            String phase = f.source().phaseName();
            if (loadingStarted[0] < 0 && phase.equals("LOADING")) loadingStarted[0] = (int) test.getTick();
            if (departed[0] < 0 && phase.equals("OUTBOUND")) {
                departed[0] = (int) test.getTick();
                test.assertTrue(count(boat, Items.COBBLESTONE) == hold, "The whole base hold was loaded");
                test.assertTrue(
                        departed[0] - loadingStarted[0] <= 160,
                        "The hold loads in a crane cycle or two, not a walk per parcel: "
                                + (departed[0] - loadingStarted[0]) + " ticks");
            }
            if (departed[0] >= 0 && stored(test, f.target(), Items.COBBLESTONE) == hold) {
                test.assertTrue(boat.isEmpty(), "The receiving crane emptied the hold into real storage");
                test.complete();
            }
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_soft_plants")
    public void softWaterPlantsLetSkiffsThroughButReedBedsAndSolidsDoNot(TestContext test) {
        var world = test.getWorld();
        BlockPos[] cells = new BlockPos[6];
        for (int i = 0; i < cells.length; i++) {
            cells[i] = test.getAbsolutePos(new BlockPos(i * 2 + 1, 2, 1));
            world.setBlockState(cells[i].down(), Blocks.STONE.getDefaultState(), FLAGS);
            world.setBlockState(cells[i], Blocks.WATER.getDefaultState(), FLAGS);
            for (int y = 1; y <= 3; y++) world.setBlockState(cells[i].up(y), Blocks.AIR.getDefaultState(), FLAGS);
        }
        world.setBlockState(cells[1], Blocks.SEAGRASS.getDefaultState(), FLAGS);
        world.setBlockState(cells[2], Blocks.KELP_PLANT.getDefaultState(), FLAGS);
        world.setBlockState(cells[3].up(), Blocks.LILY_PAD.getDefaultState(), FLAGS);
        world.setBlockState(cells[4], ModBlocks.REED_BED.getDefaultState(), FLAGS);
        world.setBlockState(cells[5].up(), Blocks.OAK_PLANKS.getDefaultState(), FLAGS);
        for (int i = 0; i <= 3; i++)
            test.assertTrue(
                    FisheryManager.navigableSurface(world, cells[i]),
                    "Open water and soft plants are navigable: " + FisheryManager.navigationProblem(world, cells[i]));
        test.assertFalse(FisheryManager.navigableSurface(world, cells[4]), "Reed beds stay solid to boats");
        test.assertTrue(
                FisheryManager.navigationProblem(world, cells[5]).contains("sits on the water"),
                "A block on the water is named in the reason");
        test.complete();
    }

    @GameTest(templateName = "riversandroots-test:habitat", batchId = "transport_link_reasons", skyAccess = true)
    public void linkingExplainsTheActualProblem(TestContext test) {
        Fixture f = fixture(test);
        var higher = landing(test, test.getAbsolutePos(new BlockPos(30, 6, 17)), Direction.SOUTH);
        String level = f.source().linkProblem(higher);
        test.assertTrue(
                level != null && level.contains("different water levels"), "A level mismatch is named: " + level);
        test.assertTrue(f.source().linkProblem(f.source()) != null, "A landing cannot link to itself");
        test.assertTrue(f.source().linkProblem(f.target()) == null, "A valid pair has no problem");
        test.assertTrue(
                f.source().maxRouteSteps() == RiverDeliveryRoute.BASE_STEPS && RiverDeliveryRoute.BASE_STEPS == 320,
                "An unupgraded landing reaches 320 water steps");
        test.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_delivery_cruise")
    public void cargoRunsCruiseAtWorkingSpeedWithoutSightseeingPauses(TestContext test) {
        BlockPos origin = new BlockPos(0, 64, 0);
        List<BlockPos> route =
                IntStream.rangeClosed(0, 100).mapToObj(origin::east).toList();
        var trip = FisheryTrip.delivery(route, 42L);
        test.assertTrue(trip.pauseTicks() == 0, "A delivery never stops mid-river to look around");
        test.assertTrue(trip.departure() <= 20, "Cast-off takes at most a second");
        test.assertTrue(
                trip.outwardTicks() >= 100 / .055 && trip.outwardTicks() <= 100 / .045,
                "One hundred blocks take about a hundred seconds: " + trip.outwardTicks() + " ticks");
        var charted = FisheryTrip.delivery(route, TransportRouteChart.survey(route, cell -> true), 42L);
        test.assertTrue(
                Math.abs(charted.outwardTicks() - 2000) <= 2 && charted.returnTicks() == charted.outwardTicks(),
                "A charted straight run cruises at one block a second each way: " + charted.outwardTicks() + " ticks");
        test.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "transport_stowed_voyage",
            skyAccess = true,
            tickLimit = 4000)
    public void aBoatCrossesUnwatchedRiverAsDataAndReappearsIntactAtTheDestination(TestContext test) {
        Fixture f = fixture(test);
        var boat = FisheryTestProvisioning.placeTransportCrewed(
                test, f.source().launchWater(), f.source().launchFacing());
        test.assertTrue(f.source().assignSkiff(boat), "The boat belongs to the source");
        java.util.UUID id = boat.getUuid();
        String nickname = boat.getCrewNickname();
        f.source().setStack(0, new ItemStack(Items.COD, 16));
        int fromX = test.getAbsolutePos(new BlockPos(18, 0, 0)).getX(),
                toX = test.getAbsolutePos(new BlockPos(30, 0, 0)).getX();
        RiverDeliveryLandingBlockEntity.unwatchedForTests =
                pos -> pos.getX() >= Math.min(fromX, toX) && pos.getX() <= Math.max(fromX, toX);
        boolean[] stowed = {false}, reloaded = {false};
        test.runAtEveryTick(() -> {
            var world = test.getWorld();
            var live = world.getEntity(id) instanceof FisherySkiffEntity hull && hull.isAlive() ? hull : null;
            int skiffs = world.getEntitiesByClass(
                            FisherySkiffEntity.class,
                            new net.minecraft.util.math.Box(f.source().getPos()).expand(48),
                            FisherySkiffEntity::isAlive)
                    .size();
            if (f.source().stowedBoats() > 0) {
                stowed[0] = true;
                test.assertTrue(live == null && skiffs == 0, "A stowed boat is not also in the world");
                test.assertTrue(
                        stored(test, f.source(), Items.COD) + stored(test, f.target(), Items.COD) == 0,
                        "The cargo travels with the stowed boat, not at either landing");
                if (!reloaded[0]) {
                    reloaded[0] = true;
                    var lookup = world.getRegistryManager();
                    f.source().read(f.source().createNbt(lookup), lookup);
                    test.assertTrue(f.source().stowedBoats() == 1, "A stowed boat survives saving and loading");
                }
            } else test.assertTrue(skiffs <= 1, "There is never a second copy of the boat");
            if (stowed[0] && live != null && stored(test, f.target(), Items.COD) == 16 && live.isEmpty()) {
                RiverDeliveryLandingBlockEntity.unwatchedForTests = null;
                test.assertTrue(
                        live.getCrewNickname().equals(nickname)
                                && f.source().assignedSkiffs().contains(id),
                        "The same hull and crew reappear and stay on the route");
                test.complete();
            }
        });
        test.runAtTick(3900, () -> RiverDeliveryLandingBlockEntity.unwatchedForTests = null);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "transport_chunk_hold",
            skyAccess = true,
            tickLimit = 200)
    public void aWorkingRouteHoldsBothLandingsAndReleasesThemWhenTheLandingIsRemoved(TestContext test) {
        Fixture f = fixture(test);
        var boat = FisheryTestProvisioning.placeTransportCrewed(
                test, f.source().launchWater(), f.source().launchFacing());
        test.assertTrue(f.source().assignSkiff(boat), "The boat belongs to the source");
        f.source().setStack(0, new ItemStack(Items.COD, 16));
        var loader = DeliveryChunkLoader.get(test.getWorld());
        dev.riversandroots.RiversAndRoots.CONFIG.deliveryChunkLoading = true;
        test.runAtTick(60, () -> {
            test.assertTrue(f.source().hasWork(), "A stocked route has work");
            test.assertTrue(loader.holding(f.source().getPos()), "A working route holds its landings' chunks");
            test.assertTrue(loader.loadedChunks() > 0, "The hold is backed by real forced-chunk tickets");
            test.getWorld().breakBlock(f.source().getPos(), false);
            test.assertFalse(loader.holding(f.source().getPos()), "Removing the landing releases its chunks at once");
            dev.riversandroots.RiversAndRoots.CONFIG.deliveryChunkLoading = false;
            test.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "transport_side_berth_reroute")
    public void anotherDestinationBerthReusesTheKnownRouteWithoutTheHub(TestContext test) {
        var world = test.getWorld();
        List<BlockPos> channel = IntStream.rangeClosed(0, 7)
                .mapToObj(x -> test.getAbsolutePos(new BlockPos(x, 2, 3)))
                .toList();
        for (BlockPos cell : channel) {
            world.setBlockState(cell.down(), Blocks.STONE.getDefaultState(), FLAGS);
            world.setBlockState(cell, Blocks.WATER.getDefaultState(), FLAGS);
            for (int y = 1; y <= 2; y++) world.setBlockState(cell.up(y), Blocks.AIR.getDefaultState(), FLAGS);
        }
        List<BlockPos> known = channel.subList(0, 5);
        var longer = RiverDeliveryLandingBlockEntity.rerouteToBerth(world, known, channel.get(7));
        test.assertTrue(longer.equals(channel), "A berth further along extends the route through open water");
        var shorter = RiverDeliveryLandingBlockEntity.rerouteToBerth(world, known, channel.get(2));
        test.assertTrue(shorter.equals(channel.subList(0, 3)), "A berth the route already passes trims it");
        var dry = RiverDeliveryLandingBlockEntity.rerouteToBerth(
                world, known, channel.get(4).north(2));
        test.assertTrue(dry.isEmpty(), "Unreachable water falls back to the hub's full planning");
        test.complete();
    }
}
