package dev.riversandroots.beaver.engineering;

import dev.riversandroots.RiversAndRoots;
import dev.riversandroots.beaver.BeaverContent;
import dev.riversandroots.beaver.GnawedLogBlock;
import dev.riversandroots.beaver.GnawedLogItem;
import dev.riversandroots.content.RestorationContent;
import dev.riversandroots.content.RiverCreativeInventory;
import java.util.ArrayList;
import java.util.Collection;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.SlabBlock;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.resource.featuretoggle.FeatureFlags;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

/** Registered creative entries and genuine item placement, including technical water ownership. */
public final class BeaverCreativeInventoryGameTests implements FabricGameTest {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, batchId = "beaver_creative_catalogue", tickLimit = 20)
    public void creativeAndSearchContainEveryCustomBlockAndCurrentItemWithoutDuplicates(TestContext context) {
        ItemGroups.updateDisplayContext(
                FeatureFlags.VANILLA_FEATURES, true, context.getWorld().getRegistryManager());
        var group = Registries.ITEM_GROUP.get(RiverCreativeInventory.GROUP);
        context.assertTrue(group != null, "The dedicated Rivers and Roots tab is actually registered");
        var entries = new ArrayList<>(group.getDisplayStacks());
        var searchable = group.getSearchTabStacks();
        var allSearch = ItemGroups.getSearchGroup().getDisplayStacks();
        context.assertFalse(entries.isEmpty(), "The registered callback produces visible inventory entries");
        for (int i = 0; i < entries.size(); i++) {
            ItemStack entry = entries.get(i);
            context.assertFalse(entry.isEmpty(), "Creative entries cannot contain air or empty stacks");
            context.assertTrue(entry.getCount() == 1, "Every creative entry is a single pickable item");
            context.assertTrue(
                    contains(searchable, entry) && contains(allSearch, entry),
                    "Every visible item variant is also discoverable in the actual search inventory: " + entry);
            for (int j = 0; j < i; j++)
                context.assertFalse(
                        ItemStack.areItemsAndComponentsEqual(entry, entries.get(j)),
                        "The tab cannot contain duplicate item/component variants: " + entry);
        }
        int blockCount = 0;
        for (Block block : Registries.BLOCK) {
            if (!Registries.BLOCK.getId(block).getNamespace().equals(RiversAndRoots.MOD_ID)) continue;
            // The retired Boardwalk Corner stays registered only so old worlds load; it turns into a boardwalk.
            if (block == dev.riversandroots.riverkeeper.RiverkeeperBuildings.BOARDWALK_CORNER) {
                context.assertFalse(
                        containsItem(
                                entries, dev.riversandroots.riverkeeper.RiverkeeperBuildings.BOARDWALK_CORNER_ITEM),
                        "The retired Boardwalk Corner is not offered in the creative catalogue");
                continue;
            }
            // Worn ruts and footprints are traces traffic leaves in the ground, never items.
            if (block instanceof dev.riversandroots.fishery.PathWearBlock) continue;
            // Legs and arches under decks are put up by the decks themselves.
            if (block == dev.riversandroots.riverkeeper.RiverkeeperBuildings.DECK_SUPPORT) continue;
            blockCount++;
            Item item = RiverCreativeInventory.itemFor(block);
            context.assertTrue(
                    item != Items.AIR && containsItem(entries, item),
                    "Every registered custom block has a usable creative representative: "
                            + Registries.BLOCK.getId(block));
        }
        for (Item item : RiverCreativeInventory.currentItems())
            context.assertTrue(
                    containsItem(entries, item),
                    "Every current registered item remains available: " + Registries.ITEM.getId(item));
        context.assertFalse(
                containsItem(entries, RestorationContent.REED_PLANTER)
                        || containsItem(entries, RestorationContent.WATERSHED_STAFF),
                "The removed mass-planting reward stubs do not return to the creative catalogue");
        for (var wood : GnawedLogBlock.Wood.values())
            for (int stage = 1; stage <= 4; stage++)
                context.assertTrue(
                        contains(entries, GnawedLogItem.variant(wood, stage)),
                        "Every wood and gnaw stage is individually available: " + wood + " stage " + stage);
        context.assertTrue(
                containsItem(entries, BeaverStructures.POOL_WATER_BUCKET),
                "Bounded pool water has a usable bucket rather than a missing or empty fluid block item");
        System.out.println("RR_CREATIVE_INVENTORY blocks=" + blockCount + " items="
                + RiverCreativeInventory.currentItems().size() + " variants=" + entries.size() + " searchable=true");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_creative_log_placement",
            skyAccess = true,
            tickLimit = 20)
    public void allThirtyTwoGnawedVariantsPlaceTheirRealWoodAndStageWithoutFreeFragments(TestContext context) {
        var world = context.getWorld();
        var player = context.createMockPlayer(GameMode.CREATIVE);
        player.setPosition(Vec3d.ofCenter(context.getAbsolutePos(new BlockPos(5, 3, 5))));
        int placed = 0;
        for (var wood : GnawedLogBlock.Wood.values())
            for (int stage = 1; stage <= 4; stage++) {
                BlockPos target = context.getAbsolutePos(new BlockPos(10 + wood.ordinal() * 2, 3, 10 + stage * 2));
                prepareCell(context, target);
                ItemStack stack = GnawedLogItem.variant(wood, stage);
                context.assertTrue(
                        useOnTop(player, stack, target.down()).isAccepted(),
                        "The actual creative log item can be placed: " + wood + " stage " + stage);
                var state = world.getBlockState(target);
                context.assertTrue(
                        state.isOf(BeaverContent.GNAWED_LOG)
                                && state.get(GnawedLogBlock.WOOD) == wood
                                && state.get(GnawedLogBlock.STAGE) == stage
                                && !state.get(GnawedLogBlock.FRAGMENT),
                        "Real item use preserves the selected cut and wood without creating an unearned tooth fragment");
                context.assertTrue(
                        BeaverEngineering.wasPlayerPlaced(world, target),
                        "Placed gnawed logs receive normal player-built protection");
                placed++;
            }
        context.assertTrue(placed == 32, "All eight woods and four stages were exercised through ItemStack.useOnBlock");
        context.complete();
    }

    @GameTest(
            templateName = "riversandroots-test:habitat",
            batchId = "beaver_creative_pool_bucket",
            skyAccess = true,
            tickLimit = 60)
    public void poolBucketPlacesBoundedPlayerWaterRespectsPermissionsAndSurvivesColonyDrain(TestContext context) {
        var world = context.getWorld();
        var data = BeaverEngineering.state(world);
        var player = context.createMockPlayer(GameMode.SURVIVAL);
        player.setPosition(Vec3d.ofCenter(context.getAbsolutePos(new BlockPos(5, 3, 5))));
        BlockPos water = context.getAbsolutePos(new BlockPos(10, 3, 10));
        BlockPos slab = context.getAbsolutePos(new BlockPos(23, 3, 10));
        BlockPos denied = context.getAbsolutePos(new BlockPos(34, 3, 10));
        BlockPos reclaimed = context.getAbsolutePos(new BlockPos(10, 3, 24));
        for (BlockPos target : new BlockPos[] {water, slab, denied, reclaimed}) prepareCell(context, target);

        context.assertTrue(
                useOnTop(player, new ItemStack(BeaverStructures.POOL_WATER_BUCKET), water.down())
                        .isAccepted(),
                "The technical water block is accessible through actual bucket item use");
        context.assertTrue(
                world.getBlockState(water).isOf(BeaverStructures.POND_WATER)
                        && player.getStackInHand(Hand.MAIN_HAND).isOf(Items.BUCKET),
                "A survival placement produces bounded pool water and returns the empty bucket");
        context.assertTrue(
                BeaverEngineering.wasPlayerPlaced(world, water)
                        && data.colonies.values().stream().noneMatch(c -> c.addedWater.containsKey(water.asLong())),
                "Creative-access water is owned by the player and is never silently added to a colony's pool ledger");

        world.setBlockState(slab, Blocks.STONE_SLAB.getDefaultState(), FLAGS);
        for (Direction direction : Direction.Type.HORIZONTAL)
            world.setBlockState(slab.offset(direction), Blocks.STONE.getDefaultState(), FLAGS);
        context.assertTrue(
                useOnTop(player, new ItemStack(BeaverStructures.POOL_WATER_BUCKET), slab)
                        .isAccepted(),
                "The bucket retains vanilla waterlogging interaction");
        context.assertTrue(
                world.getBlockState(slab).isOf(Blocks.STONE_SLAB)
                        && world.getBlockState(slab).get(SlabBlock.WATERLOGGED),
                "Waterlogging leaves the actual slab intact instead of replacing it with a pool cell");

        var restricted = context.createMockPlayer(GameMode.ADVENTURE);
        // Minecraft's lightweight mock only overrides isCreative/isSpectator;
        // apply the real mode's abilities as the server game-mode manager does.
        GameMode.ADVENTURE.setAbilities(restricted.getAbilities());
        restricted.setPosition(player.getPos());
        context.assertFalse(restricted.canModifyBlocks(), "The permission fixture has actual Adventure-mode abilities");
        context.assertFalse(
                useOnTop(restricted, new ItemStack(BeaverStructures.POOL_WATER_BUCKET), denied.down())
                        .isAccepted(),
                "Adventure-mode permission checks reject the actual clicked-block placement path");
        context.assertTrue(
                world.getBlockState(denied).isAir()
                        && restricted.getStackInHand(Hand.MAIN_HAND).isOf(BeaverStructures.POOL_WATER_BUCKET),
                "Denied use changes neither the target nor the held bucket");

        var colony = new BeaverEngineeringState.Colony(UUID.randomUUID(), reclaimed, null, world.getTime());
        colony.phase = BeaverEngineeringState.Phase.DRAINING;
        colony.addedWater.put(reclaimed.asLong(), Blocks.AIR.getDefaultState());
        data.colonies.put(colony.id, colony);
        world.setBlockState(reclaimed, BeaverStructures.POND_WATER.getDefaultState(), FLAGS);
        try {
            context.assertTrue(
                    useOnTop(player, new ItemStack(BeaverStructures.POOL_WATER_BUCKET), reclaimed.down())
                            .isAccepted(),
                    "A player can replace an existing colony-water cell through the genuine bucket path");
            BeaverEngineering.drain(world, data, colony, 8);
            context.assertTrue(
                    world.getBlockState(reclaimed).isOf(BeaverStructures.POND_WATER)
                            && BeaverEngineering.wasPlayerPlaced(world, reclaimed)
                            && colony.addedWater.isEmpty(),
                    "Colony drainage retires the old ledger entry but preserves later player-placed bounded water");
        } finally {
            data.colonies.remove(colony.id);
        }
        context.runAtTick(30, () -> {
            context.assertTrue(
                    world.getBlockState(water).isOf(BeaverStructures.POND_WATER)
                            && world.getBlockState(reclaimed).isOf(BeaverStructures.POND_WATER),
                    "Both player-water cells remain present after scheduled water updates");
            for (Direction direction : Direction.Type.HORIZONTAL)
                context.assertTrue(
                        world.getBlockState(water.offset(direction)).isAir(),
                        "The creative pool bucket remains bounded and does not start uncontrolled outward water flow");
            context.complete();
        });
    }

    private static void prepareCell(TestContext context, BlockPos target) {
        var world = context.getWorld();
        for (int x = -1; x <= 1; x++)
            for (int z = -1; z <= 1; z++) {
                world.setBlockState(target.add(x, -1, z), Blocks.DIRT.getDefaultState(), FLAGS);
                for (int y = 0; y <= 2; y++)
                    world.setBlockState(target.add(x, y, z), Blocks.AIR.getDefaultState(), FLAGS);
            }
    }

    private static ActionResult useOnTop(PlayerEntity player, ItemStack stack, BlockPos clicked) {
        player.setStackInHand(Hand.MAIN_HAND, stack);
        return stack.useOnBlock(new ItemUsageContext(
                player,
                Hand.MAIN_HAND,
                new BlockHitResult(Vec3d.ofCenter(clicked).add(0, .5, 0), Direction.UP, clicked, false)));
    }

    private static boolean containsItem(Collection<ItemStack> stacks, Item item) {
        return stacks.stream().anyMatch(stack -> stack.isOf(item));
    }

    private static boolean contains(Collection<ItemStack> stacks, ItemStack expected) {
        return stacks.stream().anyMatch(stack -> ItemStack.areItemsAndComponentsEqual(stack, expected));
    }
}
