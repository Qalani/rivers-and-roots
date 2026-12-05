package dev.riversandroots.fishery;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.block.ModBlocks;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.content.RiverCreativeInventory;
import dev.riversandroots.content.WetlandContent;
import dev.riversandroots.ecology.RiverEcology;
import dev.riversandroots.entity.ModEntities;
import dev.riversandroots.restoration.RiverSurveyTableBlockEntity;
import dev.riversandroots.restoration.survey.ConnectedRiverScanner;
import dev.riversandroots.restoration.survey.RiverSection;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.recipe.RecipeType;
import net.minecraft.recipe.input.CraftingRecipeInput;
import net.minecraft.registry.Registries;
import net.minecraft.resource.featuretoggle.FeatureFlags;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Real water, shared survey evidence, actual inventory commits and actual heron behaviour. */
public final class SustainableFisheryGameTests implements FabricGameTest {
    private static final int FLAGS = Block.FORCE_STATE | Block.NOTIFY_LISTENERS;

    record Fixture(RiverSurveyTableBlockEntity table, SustainableFisheryBlockEntity fishery, RiverSection section) {}

    private static int boatFish(SustainableFisheryBlockEntity station) {
        int count = 0;
        for (FisherySkiffEntity skiff : station.loadedSkiffs())
            for (int slot = 0; slot < skiff.size(); slot++)
                if (SustainableFisheryBlockEntity.isFish(skiff.getStack(slot)))
                    count += skiff.getStack(slot).getCount();
        return count;
    }

    private static int carriedFish(SustainableFisheryBlockEntity station) {
        var worker = station.dockhand();
        return worker == null ? 0 : worker.carriedStack().getCount();
    }

    private static int realFish(SustainableFisheryBlockEntity station) {
        return station.storedFish() + boatFish(station) + carriedFish(station);
    }

    private static String fleetTrace(SustainableFisheryBlockEntity station) {
        NbtCompound nbt = station.createNbt(station.getWorld().getRegistryManager());
        var members = nbt.getList("FleetMembers", 10);
        var details = new ArrayList<String>();
        for (int n = 0; n < members.size(); n++) {
            var member = members.getCompound(n);
            var berth = BlockPos.fromLong(member.getLong("Berth"));
            var skiff = station.loadedSkiffs().stream()
                    .filter(s -> s.getUuid().equals(member.getUuid("Entity")))
                    .findFirst()
                    .orElse(null);
            FisheryTrip trip = station.boatTrips().stream()
                    .filter(p -> p.seed() == member.getLong("PlanSeed"))
                    .findFirst()
                    .orElse(null);
            NbtCompound entity = new NbtCompound();
            if (skiff != null) skiff.writeNbt(entity);
            details.add("berth=" + berth.subtract(station.getPos()) + ",progress=" + member.getFloat("PlanProgress")
                    + "/" + (trip == null ? 0 : trip.returnEnd())
                    + ",settled=" + member.getBoolean("Settled") + ",pos="
                    + (skiff == null ? "absent" : skiff.getPos().subtract(Vec3d.of(station.getPos())))
                    + ",target="
                    + (trip == null
                            ? "none"
                            : FisheryAnimation.pose(trip, member.getFloat("PlanProgress") + 1)
                                    .position()
                                    .subtract(Vec3d.of(station.getPos())))
                    + ",offset=" + entity.getDouble("RouteOffsetX") + "/" + entity.getDouble("RouteOffsetZ")
                    + ",bump=" + entity.getInt("CollisionAge") + ",cooldown=" + entity.getInt("CollisionCooldown"));
        }
        return details.toString();
    }

    static Fixture river(TestContext context, int berths) {
        return river(context, berths, true);
    }

    static Fixture river(TestContext context, int berths, boolean provision) {
        var world = context.getWorld();
        for (int x = 5; x <= 45; x++)
            for (int z = 11; z <= 29; z++) {
                for (int y = 3; y <= 5; y++)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 6; y <= 11; y++)
                    world.setBlockState(
                            context.getAbsolutePos(new BlockPos(x, y, z)), Blocks.AIR.getDefaultState(), FLAGS);
            }
        for (int x = 10; x <= 39; x++)
            for (int z = 18; z <= 22; z++) {
                BlockPos water = context.getAbsolutePos(new BlockPos(x, 5, z));
                int depth = x % 3 == 0 ? 2 : 1;
                world.setBlockState(water.down(depth), Blocks.GRAVEL.getDefaultState(), FLAGS);
                for (int dy = 0; dy < depth; dy++)
                    world.setBlockState(water.down(dy), Blocks.WATER.getDefaultState(), FLAGS);
                if (depth == 2) world.setBlockState(water.down(), Blocks.SEAGRASS.getDefaultState(), FLAGS);
            }
        for (int x = 9; x <= 40; x++)
            for (int z : new int[] {17, 23}) {
                BlockPos plant = context.getAbsolutePos(new BlockPos(x, 6, z));
                world.setBlockState(
                        plant,
                        x % 2 == 0 ? Blocks.SUGAR_CANE.getDefaultState() : WetlandContent.MARSH_IRIS.getDefaultState(),
                        FLAGS);
                BlockPos woody = plant.add(0, 0, z == 17 ? -1 : 1);
                if (x % 3 == 0 && x != 15 && x != 18)
                    world.setBlockState(woody, Blocks.OAK_LOG.getDefaultState(), FLAGS);
                world.setBlockState(
                        woody.up(2), Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true), FLAGS);
            }
        BlockPos tablePos = context.getAbsolutePos(new BlockPos(12, 6, 14));
        BlockPos stationPos = context.getAbsolutePos(new BlockPos(16, 6, 17));
        world.setBlockState(tablePos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), FLAGS);
        world.setBlockState(
                stationPos,
                FisheryContent.FISHERIES
                        .getFirst()
                        .getDefaultState()
                        .with(SustainableFisheryBlock.FACING, Direction.SOUTH),
                FLAGS);
        placeBerths(context, stationPos, Direction.SOUTH, berths);
        world.setBlockState(stationPos.up(), Blocks.AIR.getDefaultState(), FLAGS);
        var table = (RiverSurveyTableBlockEntity) world.getBlockEntity(tablePos);
        var scanner = new ConnectedRiverScanner(world, tablePos, null, 50);
        for (int n = 0; n < 2000 && !scanner.isDone(); n++) scanner.step(256);
        context.assertTrue(scanner.isDone(), "The physical fixture finishes a bounded connected river survey");
        var section = scanner.result();
        context.assertTrue(
                RiverEcology.quality(section) >= 80,
                "Mixed real planting, woody banks and depth mosaic must qualify; score="
                        + RiverEcology.quality(section));
        table.accept(section, 50);
        context.assertTrue(table.assessment() != null, "The real thirty-block river satisfies a Small measured reach");
        var station = (SustainableFisheryBlockEntity) world.getBlockEntity(stationPos);
        if (provision) FisheryTestProvisioning.supply(context, station);
        return new Fixture(table, station, section);
    }

    private static void placeBerths(TestContext context, BlockPos core, Direction facing, int count) {
        var world = context.getWorld();
        BlockPos landing = core.offset(facing).down();
        world.setBlockState(
                landing,
                FisheryContent.LANDING
                        .getDefaultState()
                        .with(FisheryUpgradeBlock.FACING, facing)
                        .with(FisheryUpgradeBlock.WATERLOGGED, true),
                FLAGS);
        for (int n = 0; n < count - 1; n++) {
            Direction side = n < 2 ? facing.rotateYCounterclockwise() : facing.rotateYClockwise();
            world.setBlockState(
                    landing.offset(side, n % 2 + 1),
                    FisheryContent.DOCK
                            .getDefaultState()
                            .with(FisheryUpgradeBlock.FACING, facing)
                            .with(FisheryUpgradeBlock.WATERLOGGED, true),
                    FLAGS);
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_real_work",
            skyAccess = true,
            tickLimit = 10000)
    public void realSkiffTripsCatchFishWhileWorkingAndPoorQualityStopsTheNextTrip(TestContext context) {
        Fixture fixture = river(context, 2);
        context.runAtTick(100, () -> {
            context.assertTrue(
                    fixture.fishery.active(),
                    "A station beside a healthy surveyed river starts without commands or a special item interaction: "
                            + fixture.fishery.status());
            context.assertTrue(
                    fixture.fishery.waterRoute().size() >= 4, "Collectors receive an actual navigable water route");
            for (BlockPos point : fixture.fishery.waterRoute())
                context.assertTrue(
                        FisheryManager.navigableSurface(context.getWorld(), point),
                        "Every route cell is real loaded open water");
        });
        final boolean[] sawFishBeforeReturn = {false};
        final boolean[] revoked = {false};
        final int[] granted = {-1};
        final boolean[] sawCarriedCatch = {false};
        final java.util.Set<java.util.UUID> returnedClaims = new java.util.HashSet<>();
        context.runAtEveryTick(() -> {
            if (revoked[0]) return;
            sawCarriedCatch[0] |= carriedFish(fixture.fishery) > 0;
            sawFishBeforeReturn[0] |= fixture.fishery.loadedSkiffs().stream()
                    .anyMatch(h -> h.fishing() && !h.carriedFish().isEmpty());
            for (var skiff : fixture.fishery.loadedSkiffs())
                if (skiff.hasClaimedCatch() && returnedClaims.add(skiff.getUuid()))
                    context.assertTrue(
                            skiff.docked(),
                            "Each individual hull must physically return before its own catch is secured");
            if (granted[0] < 0 && fixture.fishery.awaitingCollection()) {
                granted[0] = realFish(fixture.fishery);
                context.assertTrue(
                        granted[0] >= 1 && granted[0] <= 2,
                        "The returned two-berth fleet conserves its measured catch across boat, worker and station inventories; got "
                                + granted[0]);
                context.assertTrue(
                        fixture.fishery.loadedSkiffs().stream().allMatch(FisherySkiffEntity::docked),
                        "Every real hull has moored before the next fleet can depart");
            }
            if (granted[0] < 0) return;
            context.assertTrue(
                    realFish(fixture.fishery) == granted[0],
                    "Every fish stays in exactly one real inventory while the dockhand collects the fleet");
            if (fixture.fishery.awaitingCollection()
                    || !fixture.fishery.active()
                    || fixture.fishery.storedFish() != granted[0]
                    || boatFish(fixture.fishery) != 0
                    || carriedFish(fixture.fishery) != 0) return;
            revoked[0] = true;
            int landed = fixture.fishery.storedFish();
            context.assertTrue(
                    sawCarriedCatch[0], "The dockhand visibly carries a real fish stack before storage receives it");
            context.assertTrue(
                    sawFishBeforeReturn[0],
                    "A working skiff holds its real caught fish while still fishing away from the dock");
            var poor = new RiverSection(
                    fixture.section.seed(),
                    fixture.section.water().stream()
                            .map(c -> new RiverSection.WaterCell(
                                    c.pos(),
                                    c.pathDistance(),
                                    1,
                                    true,
                                    0,
                                    false,
                                    0,
                                    false,
                                    context.getWorld().getTime()))
                            .toList(),
                    List.of(),
                    false,
                    false,
                    context.getWorld().getTime());
            fixture.table.accept(poor, 50);
            context.runAtTick(context.getTick() + 5, () -> {
                context.assertFalse(
                        fixture.fishery.active(), "A new sub-80 survey withdraws the production licence immediately");
                context.assertTrue(
                        realFish(fixture.fishery) == landed
                                && fixture.fishery.storedFish() == landed
                                && fixture.fishery.tripTicks() == 0,
                        "A cancelled trip awards no catch and keeps already landed fish");
                context.complete();
            });
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_measured_size",
            skyAccess = true,
            tickLimit = 220)
    public void selectingHugeOnASmallRiverCannotMultiplyOutput(TestContext context) {
        Fixture fixture = river(context, 4);
        context.runAtTick(100, () -> {
            context.assertTrue(
                    fixture.fishery.active() && fixture.fishery.zoneScale() == 1,
                    "A measured Small reach runs the four-berth fishery with only the Small size multiplier");
            fixture.table.selectRange(300);
            fixture.table.accept(fixture.section, 300);
        });
        context.runAtTick(140, () -> {
            context.assertFalse(
                    fixture.fishery.active(),
                    "A radius selection without the measured Huge river span and water count cannot issue catches");
            context.assertTrue(fixture.fishery.storedFish() == 0, "The size change cannot complete an unearned trip");
            context.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_exact_gate",
            skyAccess = true,
            tickLimit = 180)
    public void theServerStartsAtExactlyEightyButNeverAtSeventyNine(TestContext context) {
        Fixture fixture = river(context, 4);
        fixture.table.accept(qualityEvidence(context, fixture.section, 79), 50);
        fixture.table.beginScan(context.getWorld().getTime());
        context.runAtTick(50, () -> {
            context.assertTrue(
                    fixture.fishery.quality() == 79 && !fixture.fishery.active() && fixture.fishery.storedFish() == 0,
                    "The actual server station rejects a fresh, fully measured 79-point river");
            fixture.table.accept(qualityEvidence(context, fixture.section, 80), 50);
            fixture.table.beginScan(context.getWorld().getTime());
        });
        context.runAtTick(110, () -> {
            context.assertTrue(
                    fixture.fishery.quality() == 80 && fixture.fishery.active(),
                    "The same station starts when the shared ecology assessment is exactly 80, not only 81 or Thriving metadata");
            context.assertTrue(
                    fixture.fishery.pendingCatch() == 2,
                    "Four physical berths at 80 plan half of their four-fish Small catch");
            context.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_woodland_selector",
            skyAccess = true,
            tickLimit = 180)
    public void aRiverTableSetToWoodlandKeepsItsFisheryLicence(TestContext context) {
        Fixture fixture = river(context, 4);
        fixture.table.accept(qualityEvidence(context, fixture.section, 80), 50);
        fixture.table.beginScan(context.getWorld().getTime());
        fixture.table.select(dev.riversandroots.restoration.core.Ecosystems.woodland());
        context.runAtTick(110, () -> {
            context.assertTrue(
                    fixture.table.selected().ecosystem() == dev.riversandroots.restoration.core.Ecosystems.woodland(),
                    "The table shows its woodland project");
            context.assertTrue(
                    fixture.fishery.quality() == 80 && fixture.fishery.active(),
                    "The fishery still reads the river project and keeps its licence");
            context.complete();
        });
    }

    private static RiverSection qualityEvidence(TestContext context, RiverSection source, int wanted) {
        for (int green = 0; green <= source.water().size(); green++) {
            var water = new ArrayList<RiverSection.WaterCell>();
            for (int i = 0; i < source.water().size(); i++) {
                var c = source.water().get(i);
                water.add(new RiverSection.WaterCell(
                        c.pos(),
                        c.pathDistance(),
                        c.depth(),
                        true,
                        i < green ? 15 : 0,
                        false,
                        0,
                        false,
                        context.getWorld().getTime()));
            }
            var candidate = new RiverSection(
                    source.seed(),
                    water,
                    List.of(),
                    false,
                    false,
                    context.getWorld().getTime());
            if (RiverEcology.quality(candidate) == wanted) return candidate;
        }
        throw new AssertionError("The controlled ecology observations must express score " + wanted);
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_shared_water",
            skyAccess = true,
            tickLimit = 220)
    public void overlappingTablesShareTheSameRiverCatchQuota(TestContext context) {
        Fixture first = river(context, 4);
        var world = context.getWorld();
        BlockPos tablePos = context.getAbsolutePos(new BlockPos(30, 6, 26));
        BlockPos stationPos = context.getAbsolutePos(new BlockPos(26, 6, 23));
        world.setBlockState(tablePos, RestorationContent.RIVER_SURVEY_TABLE.getDefaultState(), FLAGS);
        var secondTable = (RiverSurveyTableBlockEntity) world.getBlockEntity(tablePos);
        secondTable.accept(first.section, 50);
        world.setBlockState(stationPos, FisheryContent.FISHERIES.getFirst().getDefaultState(), FLAGS);
        placeBerths(context, stationPos, Direction.NORTH, 4);
        world.setBlockState(stationPos.up(), Blocks.AIR.getDefaultState(), FLAGS);
        world.setBlockState(stationPos.up(2), Blocks.AIR.getDefaultState(), FLAGS);
        var second = (SustainableFisheryBlockEntity) world.getBlockEntity(stationPos);
        FisheryTestProvisioning.supply(context, second);
        context.runAtTick(140, () -> {
            context.assertTrue(
                    first.fishery.active() && second.active(),
                    "Both separately bound stations are eligible on the same physical river");
            context.assertTrue(
                    !first.fishery.boundTable().equals(second.boundTable()),
                    "The fixture uses distinct survey-table identities");
            long expected = FisheryPolicy.catchUnits(first.fishery.quality(), 1, 4, 2);
            context.assertTrue(
                    first.fishery.createNbt(world.getRegistryManager()).getLong("TripUnits") == expected
                            && second.createNbt(world.getRegistryManager()).getLong("TripUnits") == expected,
                    "Separate overlapping tables cannot duplicate one river's sustainable catch allowance");
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "fishery_real_recipes", tickLimit = 30)
    public void singleCoreAndPhysicalUpgradesHaveActualRecipesAndLegacyBlocksDropTheCore(TestContext context) {
        var world = context.getWorld();
        ItemGroups.updateDisplayContext(FeatureFlags.VANILLA_FEATURES, true, world.getRegistryManager());
        var group = Registries.ITEM_GROUP.get(RiverCreativeInventory.GROUP);
        Block[] outputs = {
            FisheryContent.FISHERIES.getFirst(),
            FisheryContent.LANDING,
            FisheryContent.DOCK,
            FisheryContent.SCANNER,
            FisheryContent.CATCH_STORE
        };
        net.minecraft.item.Item[][] inputs = {
            {
                Items.COPPER_INGOT,
                BeaverContent.TOOTH,
                Items.COPPER_INGOT,
                Items.STRING,
                Items.BARREL,
                Items.STRING,
                Items.OAK_LOG,
                ModBlocks.REED_BED.asItem(),
                Items.OAK_LOG
            },
            {
                Items.COPPER_INGOT,
                Items.STRING,
                Items.COPPER_INGOT,
                Items.OAK_LOG,
                FisheryContent.DOCK.asItem(),
                Items.OAK_LOG,
                Items.OAK_PLANKS,
                Items.OAK_PLANKS,
                Items.OAK_PLANKS
            },
            {
                Items.STRING,
                Items.COPPER_INGOT,
                Items.STRING,
                Items.OAK_LOG,
                BeaverContent.TOOTH,
                Items.OAK_LOG,
                Items.OAK_PLANKS,
                Items.OAK_PLANKS,
                Items.OAK_PLANKS
            },
            {
                WetlandContent.THATCH.asItem(),
                WetlandContent.THATCH.asItem(),
                WetlandContent.THATCH.asItem(),
                Items.COPPER_INGOT,
                Items.AMETHYST_SHARD,
                Items.COPPER_INGOT,
                Items.OAK_LOG,
                Items.SPYGLASS,
                Items.OAK_LOG
            },
            {
                ModBlocks.REED_BED.asItem(),
                Items.COPPER_INGOT,
                ModBlocks.REED_BED.asItem(),
                Items.OAK_LOG,
                Items.BARREL,
                Items.OAK_LOG,
                Items.OAK_PLANKS,
                Items.OAK_PLANKS,
                Items.OAK_PLANKS
            }
        };
        for (int n = 0; n < outputs.length; n++) {
            Block expected = outputs[n];
            var input = CraftingRecipeInput.create(
                    3, 3, java.util.Arrays.stream(inputs[n]).map(ItemStack::new).toList());
            var match = world.getRecipeManager().getFirstMatch(RecipeType.CRAFTING, input, world);
            context.assertTrue(
                    match.isPresent()
                            && match.get()
                                    .value()
                                    .craft(input, world.getRegistryManager())
                                    .isOf(expected.asItem()),
                    "The actual recipe manager produces the documented core or upgrade: " + expected);
            context.assertTrue(
                    group.getDisplayStacks().stream().anyMatch(stack -> stack.isOf(expected.asItem())),
                    "Every functional fishery block is visible in Creative");
        }
        for (int legacy = 0; legacy < 4; legacy++) {
            var block = FisheryContent.FISHERIES.get(legacy);
            BlockPos at = context.getAbsolutePos(new BlockPos(legacy + 1, 3, 2));
            world.setBlockState(at, block.getDefaultState(), FLAGS);
            var entity = (SustainableFisheryBlockEntity) world.getBlockEntity(at);
            entity.setStack(0, new ItemStack(Items.SALMON, legacy + 1));
            context.assertTrue(
                    entity.tier() == 1 && entity.boatCount() == 0 && entity.storedFish() == legacy + 1,
                    "Legacy IDs retain inventories but no longer grant a tier or implicit berth");
            var drops = Block.getDroppedStacks(block.getDefaultState(), world, at, entity);
            context.assertTrue(
                    drops.size() == 1
                            && drops.getFirst()
                                    .isOf(FisheryContent.FISHERIES.getFirst().asItem()),
                    "Every legacy building harvests as the single current core");
            if (legacy > 0) {
                context.assertFalse(
                        group.getDisplayStacks().stream().anyMatch(stack -> stack.isOf(block.asItem())),
                        "Obsolete tier items are hidden from the current catalogue");
                context.assertTrue(
                        world.getRecipeManager()
                                .get(dev.riversandroots.RiversAndRoots.id(FisheryContent.id(legacy + 1)))
                                .isEmpty(),
                        "Obsolete tier progression has no remaining crafting recipe");
            }
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_blocked_route",
            skyAccess = true,
            tickLimit = 220)
    public void skiffsNeverLaunchThroughADryBankOrContinueAlongBlockedWater(TestContext context) {
        Fixture fixture = river(context, 1);
        var world = context.getWorld();
        context.runAtTick(100, () -> {
            context.assertTrue(fixture.fishery.active(), "The initial open river has a working route");
            BlockPos station = fixture.fishery.getPos();
            for (int dx = -4; dx <= 4; dx++)
                for (int dz = -4; dz <= 4; dz++) {
                    BlockPos water = station.add(dx, -1, dz);
                    if (world.getFluidState(water).isIn(net.minecraft.registry.tag.FluidTags.WATER))
                        world.setBlockState(water, Blocks.STONE.getDefaultState(), FLAGS);
                }
        });
        context.runAtTick(145, () -> {
            context.assertFalse(
                    fixture.fishery.active(), "Actual obstruction stops the trip despite a previously healthy score");
            context.assertTrue(
                    fixture.fishery.storedFish() == 0 && fixture.fishery.tripTicks() == 0,
                    "No remotely generated catch is awarded across the new dry bank");
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "fishery_persistence", tickLimit = 80)
    public void savedFishAndFractionalCatchSurviveButCopiedOrUnverifiedProgressCannotProduce(TestContext context) {
        var world = context.getWorld();
        BlockPos pos = context.getAbsolutePos(new BlockPos(2, 3, 2));
        world.setBlockState(pos.down(), Blocks.DIRT.getDefaultState(), FLAGS);
        world.setBlockState(pos, FisheryContent.FISHERIES.getFirst().getDefaultState(), FLAGS);
        var original = (SustainableFisheryBlockEntity) world.getBlockEntity(pos);
        original.setStack(0, new ItemStack(Items.SALMON, 17));
        NbtCompound saved = original.createNbt(world.getRegistryManager());
        saved.putLong("FractionalCatch", 500_000);
        saved.putLong("TripUnits", 1_000_000);
        saved.putInt("TripTicks", 599);
        saved.putBoolean("Active", true);
        original.read(saved, world.getRegistryManager());
        context.assertTrue(
                original.storedFish() == 17
                        && original.createNbt(world.getRegistryManager()).getLong("FractionalCatch") == 500_000,
                "Inventory and a fractional previously earned catch are preserved exactly");
        var copied = saved.copy();
        original.removeFromCopiedStackNbt(copied);
        context.assertFalse(
                copied.contains("Items")
                        || copied.contains("FractionalCatch")
                        || copied.contains("TripTicks")
                        || copied.contains("SurveyTable"),
                "A copied block-item NBT cannot duplicate inventory, production credit or a saved licence");
        context.runAtTick(25, () -> {
            context.assertTrue(
                    original.storedFish() == 17 && !original.active(),
                    "Saved elapsed work cannot finish without a newly verified survey after reload");
            context.assertTrue(world.breakBlock(pos, true), "Normal block breaking removes the station");
            int dropped = world
                    .getEntitiesByClass(ItemEntity.class, new Box(pos).expand(2), e -> e.getStack()
                            .isOf(Items.SALMON))
                    .stream()
                    .mapToInt(e -> e.getStack().getCount())
                    .sum();
            context.assertTrue(dropped == 17, "Breaking storage scatters its seventeen real fish exactly once");
            context.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_moved_berth",
            skyAccess = true,
            tickLimit = 220)
    public void movingAWingWithoutChangingTheFleetCountInvalidatesItsOldMooring(TestContext context) {
        Fixture fixture = river(context, 2);
        var world = context.getWorld();
        var station = fixture.fishery;
        BlockPos landing = station.getPos().south().down(), oldWing = landing.east(), newWing = landing.west();
        final long[] oldSeed = {0};
        final java.util.UUID[] oldWingHull = {null}, centralHull = {null};
        final Vec3d[] centralAtMove = {Vec3d.ZERO};
        context.runAtTick(100, () -> {
            context.assertTrue(
                    station.active() && station.boatCount() == 2, "Initial physical berths dispatch two skiffs");
            oldSeed[0] = station.boatTrips().get(1).seed();
            var oldBoat = station.loadedSkiffs().stream()
                    .filter(skiff -> oldWing.equals(skiff.berthPos()))
                    .findFirst()
                    .orElseThrow();
            var central = station.loadedSkiffs().stream()
                    .filter(skiff -> landing.equals(skiff.berthPos()))
                    .findFirst()
                    .orElseThrow();
            oldWingHull[0] = oldBoat.getUuid();
            centralHull[0] = central.getUuid();
            centralAtMove[0] = central.getPos();
            world.setBlockState(oldWing, Blocks.WATER.getDefaultState(), FLAGS);
            world.setBlockState(
                    newWing,
                    FisheryContent.DOCK
                            .getDefaultState()
                            .with(FisheryUpgradeBlock.FACING, Direction.SOUTH)
                            .with(FisheryUpgradeBlock.WATERLOGGED, true),
                    FLAGS);
            FisheryTestProvisioning.placeCrewed(context, newWing.south(), Direction.SOUTH);
        });
        context.runAtTick(150, () -> {
            context.assertTrue(
                    station.boatCount() == 2 && station.loadedSkiffs().size() == 2,
                    "The equally sized physical fleet retains the central hull and associates a hull with the relocated wing: "
                            + station.status());
            context.assertTrue(
                    station.boatTrips().stream().noneMatch(trip -> trip.seed() == oldSeed[0])
                            && station.loadedSkiffs().stream().anyMatch(skiff -> newWing.equals(skiff.berthPos()))
                            && realFish(station) == 0,
                    "The old wing plan loses its unlanded credit; a relocated berth cannot complete the previous trip");
            var released = (FisherySkiffEntity) world.getEntity(oldWingHull[0]);
            context.assertTrue(
                    released != null && released.ownerPos() == null,
                    "The removed berth releases its actual old hull instead of cloning or teleporting it to the new mooring");
            var central = (FisherySkiffEntity) world.getEntity(centralHull[0]);
            context.assertTrue(
                    central != null && central.getPos().distanceTo(centralAtMove[0]) < 2.1,
                    "The surviving central hull sails home at the relaxed speed before the replacement fleet can launch");
            context.complete();
        });
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_scanner_dispatch",
            skyAccess = true,
            tickLimit = 10000)
    public void scannerDispatchesToSeparatedPatchesAndItsBonusRequiresTheRoofWhileFishing(TestContext context) {
        Fixture fixture = river(context, 4);
        var station = fixture.fishery;
        var world = context.getWorld();
        BlockPos roof = station.getPos().up();
        world.setBlockState(
                roof,
                FisheryContent.SCANNER.getDefaultState().with(FisheryUpgradeBlock.FACING, Direction.SOUTH),
                FLAGS);
        final boolean[] removed = {false};
        final int[] expectedBase = {0}, firstFishing = {Integer.MAX_VALUE};
        context.runAtTick(9990, () -> {
            RiversAndRoots.LOGGER.info("RR_FLEET_TIMEOUT {}", fleetTrace(station));
            context.assertTrue(
                    false,
                    "The scanner fleet must return and unload within the bounded fixture; stored="
                            + station.storedFish() + ", pending=" + station.pendingCatch());
        });
        context.runAtTick(100, () -> {
            context.assertTrue(
                    station.active() && station.hasScanner() && station.patchCount() >= 2,
                    "A real roof discovers several separated patches in this surveyed river: " + station.status());
            context.assertTrue(
                    station.catchBonusPermille() >= 1250 && station.catchBonusPermille() <= 1500,
                    "Dispatch to scanner habitat grants the documented bounded bonus");
            var ends = station.boatTrips().stream()
                    .map(trip -> trip.route().getLast())
                    .distinct()
                    .count();
            context.assertTrue(ends >= 2, "The scanner distributes its fleet across several patches");
            NbtCompound nbt = station.createNbt(world.getRegistryManager());
            long base = FisheryPolicy.catchUnits(station.quality(), station.zoneScale(), station.boatCount(), 1);
            context.assertTrue(
                    nbt.getLong("TripUnits") == FisheryPolicy.withPatchBonus(base, station.catchBonusPermille()),
                    "The actual production ledger includes the patch multiplier exactly once");
            expectedBase[0] = FisheryPolicy.earnedFish(nbt.getLong("FractionalCatch"), base);
            firstFishing[0] = station.boatTrips().stream()
                    .mapToInt(FisheryTrip::outwardEnd)
                    .min()
                    .orElseThrow();
        });
        context.runAtEveryTick(() -> {
            if (!removed[0] && station.active() && station.tripTicks() >= firstFishing[0] - 25) {
                context.assertTrue(
                        realFish(station) == 0,
                        "The roof is removed before the first fishing phase, while no bonus work has yet been earned");
                removed[0] = true;
                world.setBlockState(roof, Blocks.AIR.getDefaultState(), FLAGS);
            }
            if (removed[0] && (station.awaitingCollection() || realFish(station) > 0)) {
                context.assertTrue(
                        realFish(station) <= expectedBase[0],
                        "Each actual fishing pulse remains within the base catch allowance after the roof is removed");
                if (station.awaitingCollection())
                    context.assertTrue(
                            realFish(station) == expectedBase[0],
                            "The completed fleet grants exactly the base catch, without applying or removing the roof bonus twice");
                if (station.storedFish() == expectedBase[0] && boatFish(station) == 0 && carriedFish(station) == 0) {
                    context.assertTrue(expectedBase[0] > 0, "The physical scanner fixture earns a positive base catch");
                    context.complete();
                }
            }
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "fishery_old_fast_plan", tickLimit = 30)
    public void oldFastPlansRestartWhileRealInventoryAndEarnedFractionsSurvive(TestContext context) {
        var world = context.getWorld();
        BlockPos core = context.getAbsolutePos(new BlockPos(2, 4, 2));
        var state = FisheryContent.FISHERIES.get(3).getDefaultState();
        var station = new SustainableFisheryBlockEntity(core, state);
        station.setStack(0, new ItemStack(Items.COD, 13));
        NbtCompound saved = station.createNbt(world.getRegistryManager());
        saved.putInt("FisherySchema", 2);
        saved.putBoolean("Active", true);
        saved.putInt("TripTicks", 500);
        saved.putLong("FractionalCatch", 750000);
        saved.putLong("TripUnits", 4000000);
        var plans = new net.minecraft.nbt.NbtList();
        var plan = new NbtCompound();
        plan.putLongArray(
                "Route",
                java.util.stream.IntStream.range(0, 8)
                        .mapToLong(n -> core.north(n).down().asLong())
                        .toArray());
        plan.putLong("Seed", 88);
        plan.putInt("Departure", 0);
        plan.putInt("Outward", 100);
        plan.putInt("Fishing", 180);
        plan.putInt("Return", 100);
        plans.add(plan);
        saved.put("SkiffTrips", plans);
        for (int schema : new int[] {2, 3}) {
            saved.putInt("FisherySchema", schema);
            station.read(saved, world.getRegistryManager());
            context.assertTrue(
                    !station.active()
                            && !station.awaitingCollection()
                            && station.tripTicks() == 0
                            && station.boatTrips().isEmpty(),
                    "Schema " + schema + " virtual trips cannot be replayed as already-returned real entity catches");
            context.assertTrue(
                    station.storedFish() == 13
                            && station.createNbt(world.getRegistryManager()).getLong("FractionalCatch") == 750000,
                    "Both fast and relaxed virtual-fleet migrations preserve stored catches and previously earned fractions");
        }
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_real_heron",
            skyAccess = true,
            tickLimit = 3900)
    public void aNearbyHeronApproachesStrikesAndStealsOneRealStoredFish(TestContext context) {
        context.setTime(10000);
        context.getWorld().resetWeather();
        Fixture fixture = river(context, 1);
        var world = context.getWorld();
        world.setBlockState(fixture.table.getPos(), Blocks.AIR.getDefaultState(), FLAGS);
        fixture.fishery.setStack(0, new ItemStack(Items.SALMON, 16));
        var bird = ModEntities.HERON.create(world);
        bird.setUuid(java.util.UUID.fromString("fc61ff9e-d85b-4b70-9bef-aa788e2d0401"));
        bird.getRandom().setSeed(0xB17D);
        NbtCompound birdData = new NbtCompound();
        birdData.putInt("RRNextFlight", 6000);
        birdData.putInt("RRNextFisheryRaid", 20);
        bird.readCustomDataFromNbt(birdData);
        BlockPos start = fixture.fishery.getPos().south(2).down();
        bird.refreshPositionAndAngles(start.getX() + .5, start.getY(), start.getZ() + .5, 180, 0);
        bird.setPersistent();
        world.spawnEntity(bird);
        final boolean[] observedStrike = {false}, resumed = {false};
        final int[] stolenAt = {-1};
        final Vec3d[] theftPosition = {bird.getPos()};
        final StringBuilder raidTrace = new StringBuilder();
        final byte[] lastObservedPhase = {-1};
        for (int tick = 1; tick <= 3800; tick++) {
            final int observation = tick;
            context.runAtTick(tick, () -> {
                if (stolenAt[0] < 0
                        && (observation == 1
                                || observation % 200 == 0
                                || bird.getFishingPhase() == dev.riversandroots.entity.HeronEntity.STRIKING
                                        && lastObservedPhase[0] != bird.getFishingPhase())) {
                    var hit = world.raycast(new net.minecraft.world.RaycastContext(
                            bird.getEyePos(),
                            fixture.fishery.getPos().toCenterPos().add(0, .25, 0),
                            net.minecraft.world.RaycastContext.ShapeType.COLLIDER,
                            net.minecraft.world.RaycastContext.FluidHandling.NONE,
                            bird));
                    NbtCompound saved = new NbtCompound();
                    bird.writeCustomDataToNbt(saved);
                    var path = bird.getNavigation().getCurrentPath();
                    raidTrace
                            .append(" [t=")
                            .append(observation)
                            .append(" phase=")
                            .append(bird.getFishingPhase())
                            .append(" relative=")
                            .append(bird.getPos().subtract(Vec3d.of(fixture.fishery.getPos())))
                            .append(" eyeY=")
                            .append(bird.getEyeY() - fixture.fishery.getPos().getY())
                            .append(" next=")
                            .append(saved.getInt("RRNextFisheryRaid"))
                            .append(" raidable=")
                            .append(fixture.fishery.canBeRaided(world.getTime()))
                            .append(" submerged=")
                            .append(bird.isSubmergedInWater())
                            .append(" nav=")
                            .append(path == null ? "none" : path.getTarget().subtract(fixture.fishery.getPos()))
                            .append(" ray=")
                            .append(hit.getType())
                            .append(':')
                            .append(hit.getBlockPos().subtract(fixture.fishery.getPos()))
                            .append(']');
                }
                lastObservedPhase[0] = bird.getFishingPhase();
                if (bird.getFishingPhase() == dev.riversandroots.entity.HeronEntity.STRIKING) observedStrike[0] = true;
                if (fixture.fishery.storedFish() == 15 && stolenAt[0] < 0) {
                    context.assertTrue(
                            observedStrike[0] && bird.isHoldingFish(),
                            "A real visible beak strike precedes the fish leaving storage and appearing in the heron's beak");
                    context.assertTrue(
                            bird.squaredDistanceTo(fixture.fishery.getPos().toCenterPos()) <= 9,
                            "The thief physically reaches the station");
                    context.assertFalse(
                            fixture.fishery.canBeRaided(world.getTime()),
                            "The station receives a cooldown after the single theft");
                    stolenAt[0] = observation;
                    theftPosition[0] = bird.getPos();
                }
                if (stolenAt[0] >= 0 && observation > stolenAt[0] + 100) {
                    byte phase = bird.getFishingPhase();
                    resumed[0] |= bird.squaredDistanceTo(theftPosition[0]) > 1
                            || phase == dev.riversandroots.entity.HeronEntity.PREENING
                            || phase == dev.riversandroots.entity.HeronEntity.STRETCHING
                            || phase == dev.riversandroots.entity.HeronEntity.SHAKING
                            || phase == dev.riversandroots.entity.HeronEntity.SCANNING;
                    if (observation >= stolenAt[0] + 300) {
                        context.assertTrue(
                                resumed[0],
                                "After a real raid finishes, the same bird must return to wading/fishing/grooming rather than freeze");
                        context.assertTrue(bird.isAlive(), "The raid handoff preserves the existing entity");
                        bird.discard();
                        context.complete();
                    }
                } else if (observation == 3400 && stolenAt[0] < 0) {
                    bird.discard();
                    context.assertTrue(
                            false,
                            "A real nearby adult should eventually visit and steal from available storage" + raidTrace);
                }
            });
        }
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_far_heron",
            skyAccess = true,
            tickLimit = 3500)
    public void aFartherFractionalHeronPhysicallyApproachesAndStealsAtAnOccupiedDock(TestContext context) {
        context.setTime(10000);
        context.getWorld().resetWeather();
        Fixture fixture = river(context, 1);
        var world = context.getWorld();
        world.setBlockState(fixture.table.getPos(), Blocks.AIR.getDefaultState(), FLAGS);
        fixture.fishery.setStack(0, new ItemStack(Items.SALMON, 16));
        var bird = ModEntities.HERON.create(world);
        bird.setUuid(java.util.UUID.fromString("fc61ff9e-d85b-4b70-9bef-aa788e2d0401"));
        bird.getRandom().setSeed(0xB17D);
        NbtCompound data = new NbtCompound();
        data.putInt("RRNextFlight", 6000);
        data.putInt("RRNextFisheryRaid", 20);
        bird.readCustomDataFromNbt(data);
        BlockPos station = fixture.fishery.getPos();
        Vec3d start = Vec3d.of(station).add(.2740698196, -1, 4.1709771222);
        bird.refreshPositionAndAngles(start.x, start.y, start.z, 180, 0);
        bird.setPersistent();
        world.spawnEntity(bird);
        boolean[] visibleStrike = {false};
        context.runAtEveryTick(() -> {
            if (context.getTick() >= 3400) return;
            visibleStrike[0] |= bird.getFishingPhase() == dev.riversandroots.entity.HeronEntity.STRIKING;
            if (fixture.fishery.storedFish() == 15) {
                context.assertTrue(
                        visibleStrike[0] && bird.isHoldingFish(),
                        "A visible production beak strike transfers exactly one real fish");
                context.assertTrue(
                        bird.squaredDistanceTo(start) >= 1 && bird.squaredDistanceTo(station.toCenterPos()) <= 9,
                        "The farther bird must physically approach the occupied dock before stealing");
                context.assertTrue(
                        bird.isAlive() && !fixture.fishery.canBeRaided(world.getTime()),
                        "A successful ordinary raid leaves the same living bird and applies the real station cooldown");
                context.complete();
                return;
            }
            if (context.getTick() % 200 == 0) {
                Path path = bird.getNavigation().getCurrentPath();
                RiversAndRoots.LOGGER.info(
                        "RR_HERON_RAID_FAR t={} phase={} relative={} velocity={} collision={} path={} next={} boats={}",
                        context.getTick(),
                        bird.getFishingPhase(),
                        bird.getPos().subtract(Vec3d.of(station)),
                        bird.getVelocity(),
                        bird.horizontalCollision,
                        path == null ? "none" : path.getTarget().subtract(station),
                        path == null || path.isFinished()
                                ? "none"
                                : path.getCurrentNodePos().subtract(station),
                        fixture.fishery.loadedSkiffs().stream()
                                .map(skiff -> skiff.getPos().subtract(Vec3d.of(station)) + ":" + skiff.getBoundingBox())
                                .toList());
            }
        });
        context.runAtTick(
                3400,
                () -> context.assertTrue(
                        false,
                        "A farther fractional-position heron must reach a functional approach, visibly strike, and take exactly one fish; position="
                                + bird.getPos().subtract(Vec3d.of(station)) + ", phase=" + bird.getFishingPhase()));
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "fishery_independent_skiffs",
            skyAccess = true,
            tickLimit = 10000)
    public void independentSkiffsStayOnWaterSurviveSaveAndChooseFreshTrips(TestContext context) {
        Fixture fixture = river(context, 4);
        final Runnable[] observe = {() -> {}};
        context.runAtTick(100, () -> {
            var station = fixture.fishery;
            context.assertTrue(
                    station.active() && station.boatTrips().size() == 4,
                    "The real surveyed river must dispatch all four independently planned physical-berth skiffs: "
                            + station.status());
            var endpoints = new java.util.HashSet<BlockPos>();
            var seeds = new java.util.HashSet<Long>();
            for (FisheryTrip trip : station.boatTrips()) {
                endpoints.add(trip.route().getLast());
                seeds.add(trip.seed());
                context.assertTrue(
                        trip.route().size() >= 6 && trip.route().size() <= FisheryTrip.MAX_STEPS + 1,
                        "Each skiff receives its own bounded excursion of at least five reachable water steps");
                for (BlockPos water : trip.route())
                    context.assertTrue(
                            FisheryManager.navigableSurface(context.getWorld(), water),
                            "Every independent skiff remains over real open water");
                context.assertTrue(
                        trip.returnEnd() < station.tripDuration(),
                        "Every planned return is within the fleet's nominal duration");
            }
            context.assertTrue(
                    endpoints.size() == 4 && seeds.size() == 4,
                    "The boats choose separate fishing locations and private animation clocks");
            NbtCompound saved = station.createNbt(context.getWorld().getRegistryManager());
            var reloaded = new SustainableFisheryBlockEntity(station.getPos(), station.getCachedState());
            reloaded.read(saved, context.getWorld().getRegistryManager());
            context.assertTrue(
                    reloaded.boatTrips().equals(station.boatTrips())
                            && reloaded.tripDuration() == station.tripDuration(),
                    "Independent paths and timing survive a normal save/load without mirroring or truncation");
            var firstPlans = List.copyOf(station.boatTrips());
            int firstDuration = station.tripDuration();
            int untilFirstReturn = station.boatTrips().stream()
                            .mapToInt(FisheryTrip::returnEnd)
                            .min()
                            .orElseThrow()
                    - station.tripTicks();
            int licensedMaximum =
                    FisheryPolicy.earnedFish(saved.getLong("FractionalCatch"), saved.getLong("TripUnits"));
            final int[] previousTripTick = {station.tripTicks()}, pausedTicks = {0}, landedFish = {0};
            final int[] previouslyReal = {0};
            final long[] landedAt = {-1};
            final boolean[] sawWorkerCargo = {false};
            final java.util.Set<Long> claimedSeeds = new java.util.HashSet<>();
            java.util.function.Supplier<String> state = () -> "wallTick=" + context.getTick()
                    + ", trip=" + station.tripTicks() + "/" + station.tripDuration()
                    + ", originalDuration=" + firstDuration + ", previousTripTick=" + previousTripTick[0]
                    + ", pausedTicks=" + pausedTicks[0] + ", active=" + station.active()
                    + ", stored=" + station.storedFish() + ", pending=" + station.pendingCatch()
                    + ", hullCargo=" + boatFish(station) + ", workerCargo=" + carriedFish(station)
                    + ", collecting=" + station.awaitingCollection()
                    + ", quality=" + station.quality() + ", landedAt=" + landedAt[0]
                    + ", seeds="
                    + station.boatTrips().stream().map(FisheryTrip::seed).toList()
                    + ", status=" + station.status();
            context.runAtTick(
                    100 + untilFirstReturn - 2,
                    () -> context.assertTrue(
                            station.storedFish() == 0 && carriedFish(station) == 0,
                            "Fish already caught offshore cannot reach the worker or store before a physical return: "
                                    + state.get()));
            // Refreshing survey evidence pauses the production clock while bounded indexing catches up.
            // Observe that clock every tick, rather than treating elapsed wall time as earned travel.
            observe[0] = () -> {
                sawWorkerCargo[0] |= carriedFish(station) > 0;
                if (landedAt[0] < 0) {
                    for (var skiff : station.loadedSkiffs())
                        if (skiff.hasClaimedCatch()
                                && seeds.contains(skiff.lastClaimedSeed())
                                && claimedSeeds.add(skiff.lastClaimedSeed()))
                            context.assertTrue(
                                    skiff.docked(),
                                    "Each trip receipt is created only when that particular hull has physically docked: "
                                            + state.get());
                    context.assertTrue(
                            realFish(station) >= previouslyReal[0] && realFish(station) <= licensedMaximum,
                            "Independent returns only add licensed catches and transfers preserve already returned fish: "
                                    + state.get());
                    previouslyReal[0] = realFish(station);
                    if (!station.awaitingCollection()) {
                        context.assertTrue(
                                station.boatTrips().equals(firstPlans) && station.tripDuration() == firstDuration,
                                "Survey refreshes preserve the original independent fleet until its actual return: "
                                        + state.get());
                        context.assertTrue(
                                station.tripTicks() >= previousTripTick[0] && station.tripTicks() <= firstDuration,
                                "The fleet clock cannot reset while individual boats finish their paths or recover from bumps: "
                                        + state.get());
                        if (!station.active()) pausedTicks[0]++;
                        previousTripTick[0] = station.tripTicks();
                        return;
                    }
                    landedAt[0] = context.getTick();
                    landedFish[0] = realFish(station);
                    context.assertTrue(
                            landedFish[0] > 0
                                    && claimedSeeds.size() == 4
                                    && station.loadedSkiffs().stream().allMatch(FisherySkiffEntity::docked),
                            "All four physical returns have settled exactly once before the fleet completes; early catches may already be in storage: "
                                    + state.get());
                    dev.riversandroots.RiversAndRoots.LOGGER.info("Independent fleet completed: {}", state.get());
                }
                context.assertTrue(
                        realFish(station) == landedFish[0],
                        "The grant is conserved exactly between hulls, dockhand and storage during collection: "
                                + state.get());
                if (station.awaitingCollection()) {
                    context.assertTrue(
                            !station.active()
                                    && station.boatTrips().equals(firstPlans)
                                    && station.tripTicks() == firstDuration,
                            "All original route plans stay attached to their returned hulls until unloading is finished: "
                                    + state.get());
                    return;
                }
                if (!station.active() || station.boatTrips().size() != 4) return;
                context.assertTrue(
                        station.storedFish() == landedFish[0]
                                && boatFish(station) == 0
                                && carriedFish(station) == 0
                                && sawWorkerCargo[0],
                        "The physical dockhand has carried the whole catch into storage exactly once before relaunch: "
                                + state.get());
                context.assertTrue(
                        station.boatTrips().stream().noneMatch(trip -> seeds.contains(trip.seed()))
                                && station.boatTrips().stream()
                                                .map(FisheryTrip::seed)
                                                .distinct()
                                                .count()
                                        == 4,
                        "The next launch gets fresh independent decisions instead of replaying the previous trip: "
                                + state.get());
                context.complete();
            };
            context.runAtTick(9990, () -> {
                RiversAndRoots.LOGGER.info("RR_FLEET_TIMEOUT {}", fleetTrace(station));
                context.assertTrue(
                        false, "The original independent fleet must finish and dispatch fresh plans: " + state.get());
            });
        });
        context.runAtEveryTick(() -> observe[0].run());
    }
}
